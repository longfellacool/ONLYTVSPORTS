package com.nuvio.tv.ui.screens.sports

import android.content.Context
import android.util.Base64
import com.nuvio.tv.domain.model.enabledAddons
import com.nuvio.tv.domain.repository.AddonRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import java.net.URLEncoder

// ---------------------------------------------------------------------------
// Saved settings (pinned teams + IPTV login)
// ---------------------------------------------------------------------------

/**
 * Note: SharedPreferences is plain text. Before sharing the app, move the IPTV login to
 * encrypted storage (for example EncryptedSharedPreferences from androidx.security).
 */
class SportsHubStore(context: Context) {
    private val prefs = context.getSharedPreferences("sports_hub", Context.MODE_PRIVATE)

    fun loadFavorites(): Set<String> = prefs.getStringSet("favorite_teams", emptySet())?.toSet().orEmpty()

    fun saveFavorites(teams: Set<String>) {
        prefs.edit().putStringSet("favorite_teams", HashSet(teams)).apply()
    }

    fun loadXtream(): XtreamLogin? {
        val server = prefs.getString("xt_server", null) ?: return null
        val user = prefs.getString("xt_user", null) ?: return null
        val pass = prefs.getString("xt_pass", null) ?: return null
        return XtreamLogin(server, user, pass)
    }

    fun saveXtream(login: XtreamLogin) {
        prefs.edit()
            .putString("xt_server", login.server)
            .putString("xt_user", login.username)
            .putString("xt_pass", login.password)
            .apply()
    }

    fun clearXtream() {
        prefs.edit().remove("xt_server").remove("xt_user").remove("xt_pass").apply()
    }
}

// ---------------------------------------------------------------------------
// Xtream Codes (your own IPTV subscription)
// ---------------------------------------------------------------------------

data class XtreamLogin(val server: String, val username: String, val password: String) {
    val base: String
        get() = server.trim().trimEnd('/').let {
            if (it.startsWith("http://") || it.startsWith("https://")) it else "http://$it"
        }
}

data class XtreamAccount(
    val active: Boolean,
    val status: String,
    val maxConnections: Int?,
    val outputFormats: List<String>
)

data class XtreamChannel(
    val streamId: Int,
    val name: String,
    val categoryName: String?
)

/** A channel from the IPTV subscription that is showing the game. */
data class IptvOption(val channelName: String, val category: String?, val url: String)

class XtreamSource(private val client: OkHttpClient) {

    private var cachedFor: XtreamLogin? = null
    private var cachedAccount: XtreamAccount? = null
    private var cachedChannels: List<XtreamChannel>? = null

    fun clearCache() {
        cachedFor = null; cachedAccount = null; cachedChannels = null
    }

    private fun enc(v: String) = URLEncoder.encode(v, "UTF-8")
    private fun encPath(v: String) = URLEncoder.encode(v, "UTF-8").replace("+", "%20")

    private fun api(login: XtreamLogin, action: String? = null, extra: String = ""): String =
        "${login.base}/player_api.php?username=${enc(login.username)}&password=${enc(login.password)}" +
            (action?.let { "&action=$it" } ?: "") + extra

    /** Returns null when the server rejects the login. */
    suspend fun login(login: XtreamLogin): XtreamAccount? {
        val root = client.getJson(api(login)) as? JsonObject ?: return null
        val info = root["user_info"] as? JsonObject ?: return null
        if (info.str("auth") != "1") return null
        return XtreamAccount(
            active = info.str("status").equals("Active", ignoreCase = true),
            status = info.str("status") ?: "Unknown",
            maxConnections = info.str("max_connections")?.toIntOrNull(),
            outputFormats = (info["allowed_output_formats"] as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
        )
    }

    private suspend fun channels(login: XtreamLogin): List<XtreamChannel> {
        if (cachedFor == login) cachedChannels?.let { return it }
        val categories = (client.getJson(api(login, "get_live_categories")) as? JsonArray).orEmpty()
            .mapNotNull { it as? JsonObject }
            .mapNotNull { o -> o.str("category_id")?.let { it to o.str("category_name").orEmpty() } }
            .toMap()
        val streams = (client.getJson(api(login, "get_live_streams")) as? JsonArray).orEmpty()
            .mapNotNull { it as? JsonObject }
            .mapNotNull { o ->
                val id = o.str("stream_id")?.toIntOrNull() ?: return@mapNotNull null
                XtreamChannel(id, o.str("name") ?: "Channel $id", o.str("category_id")?.let { categories[it] })
            }
        cachedFor = login
        cachedChannels = streams
        return streams
    }

    private suspend fun nowAndNext(login: XtreamLogin, streamId: Int): List<String> {
        val root = client.getJson(api(login, "get_short_epg", "&stream_id=$streamId&limit=3")) as? JsonObject
            ?: return emptyList()
        return (root["epg_listings"] as? JsonArray).orEmpty().mapNotNull { el ->
            (el as? JsonObject)?.str("title")?.let { title ->
                runCatching { String(Base64.decode(title, Base64.DEFAULT)) }.getOrDefault(title)
            }
        }
    }

    /** Channels in the subscription that are showing this game, by name or by guide (EPG). */
    suspend fun findGame(login: XtreamLogin, game: GameCard, maxGuideChecks: Int = 40): List<IptvOption> =
        coroutineScope {
            val account = (if (cachedFor == login) cachedAccount else null)
                ?: this@XtreamSource.login(login)?.also { cachedAccount = it }
                ?: return@coroutineScope emptyList()
            if (!account.active) return@coroutineScope emptyList()

            val teams = listOf(game.home, game.away).filter { it.isNotBlank() }.map { it.teamNickname() }
            if (teams.isEmpty()) return@coroutineScope emptyList()
            val sportsChannels = channels(login).filter { it.looksLikeSports(game.sport) }

            // 1) Event channels often name the game, like "NBA 01: Lakers vs Suns".
            val byName = sportsChannels.filter { ch -> teams.all { ch.name.contains(it, ignoreCase = true) } }

            // 2) Otherwise check what's on now in the guide.
            val byGuide = if (byName.isNotEmpty()) emptyList() else {
                val gate = Semaphore(6) // don't hammer the provider
                sportsChannels.take(maxGuideChecks).map { ch ->
                    async {
                        gate.withPermit {
                            val titles = runCatching { nowAndNext(login, ch.streamId) }.getOrDefault(emptyList())
                            ch.takeIf { titles.any { t -> teams.all { t.contains(it, ignoreCase = true) } } }
                        }
                    }
                }.awaitAll().filterNotNull()
            }

            val ext = if (account.outputFormats.isEmpty() || "m3u8" in account.outputFormats) "m3u8" else "ts"
            (byName + byGuide).distinctBy { it.streamId }.map { ch ->
                IptvOption(
                    channelName = ch.name,
                    category = ch.categoryName,
                    url = "${login.base}/live/${encPath(login.username)}/${encPath(login.password)}/${ch.streamId}.$ext"
                )
            }
        }

    private fun XtreamChannel.looksLikeSports(sport: Sport): Boolean {
        val text = "${categoryName.orEmpty()} $name".lowercase()
        val general = listOf("sport", "espn", "ppv", "event", "fox sports", "tnt", "dazn", "bally")
        val specific = when (sport) {
            Sport.NFL -> listOf("nfl", "football", "redzone")
            Sport.MLB -> listOf("mlb", "baseball")
            Sport.NBA -> listOf("nba", "basketball")
            Sport.UFC -> listOf("ufc", "mma")
            Sport.BOXING -> listOf("boxing")
        }
        return (general + specific).any { it in text }
    }
}

// ---------------------------------------------------------------------------
// Stremio addons: find the game in your installed addons' catalogs
// ---------------------------------------------------------------------------

/** The addon item that stands for a game; Nuvio's stream screen takes it from here. */
data class AddonMatch(val contentType: String, val videoId: String, val addonName: String, val itemName: String)

class AddonGameMatcher(
    private val client: OkHttpClient,
    private val addonRepository: AddonRepository
) {
    private val cache = mutableMapOf<String, AddonMatch?>()

    // Series need a season/episode, which live games don't have.
    private val skipTypes = setOf("series", "anime")

    suspend fun find(game: GameCard): AddonMatch? {
        if (cache.containsKey(game.key)) return cache[game.key]
        val result = runCatching { search(game) }.getOrNull()
        cache[game.key] = result
        return result
    }

    fun clearCache() = cache.clear()

    private suspend fun search(game: GameCard): AddonMatch? = coroutineScope {
        val teams = listOf(game.home, game.away).filter { it.isNotBlank() }.map { it.teamNickname() }
        if (teams.isEmpty()) return@coroutineScope null

        val addons = addonRepository.getInstalledAddons().first().enabledAddons()
        val gate = Semaphore(4)
        addons.map { addon ->
            async { gate.withPermit { runCatching { searchAddon(addon, teams) }.getOrNull() } }
        }.awaitAll().firstOrNull { it != null }
    }

    private suspend fun searchAddon(
        addon: com.nuvio.tv.domain.model.Addon,
        teams: List<String>
    ): AddonMatch? {
        val base = addon.baseUrl.substringBefore("?").trimEnd('/').removeSuffix("/manifest.json")
        for (catalog in addon.catalogs) {
            val type = catalog.apiType
            if (type.lowercase() in skipTypes) continue

            val required = catalog.extra.filter { it.isRequired }.map { it.name.lowercase() }
            val canSearch = catalog.extra.any { it.name.equals("search", ignoreCase = true) }
            // Catalogs that need a genre or similar can't be opened blind; skip them.
            if (required.any { it != "search" }) continue

            val urls = buildList {
                if (canSearch) {
                    teams.forEach { add("$base/catalog/$type/${catalog.id}/search=${encPath(it)}.json") }
                }
                if (!catalog.isSearchOnlyCatalog()) add("$base/catalog/$type/${catalog.id}.json")
            }

            for (url in urls) {
                val metas = ((runCatching { client.getJson(url) }.getOrNull() as? JsonObject)
                    ?.get("metas") as? JsonArray).orEmpty()
                val match = metas.mapNotNull { it as? JsonObject }.firstOrNull { meta ->
                    val name = meta.str("name").orEmpty()
                    teams.all { name.contains(it, ignoreCase = true) }
                } ?: continue
                val id = match.str("id") ?: continue
                val metaType = match.str("type") ?: type
                if (metaType.lowercase() in skipTypes) continue
                return AddonMatch(metaType, id, addon.displayName, match.str("name").orEmpty())
            }
        }
        return null
    }

    private fun encPath(v: String) = URLEncoder.encode(v, "UTF-8").replace("+", "%20")
}
