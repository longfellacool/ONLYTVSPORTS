package com.nuvio.tv.ui.screens.sports

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request

// ---------------------------------------------------------------------------
// Models
// ---------------------------------------------------------------------------

enum class Sport(val label: String, val espnPath: String?) {
    NFL("NFL", "football/nfl"),
    MLB("MLB", "baseball/mlb"),
    NBA("NBA", "basketball/nba"),
    UFC("UFC", "mma/ufc"),
    BOXING("Boxing", null) // from TheSportsDB
}

enum class GameState { UPCOMING, LIVE, FINAL }

data class GameCard(
    val id: String,
    val sport: Sport,
    val home: String,
    val away: String,
    val homeScore: String?,
    val awayScore: String?,
    val state: GameState,
    val statusText: String,
    val startTime: String?,
    val detailsUrl: String? = null,
    val homeLogo: String? = null,   // team logo, or fighter photo for UFC
    val awayLogo: String? = null,
    val homeColor: Long? = null,    // team color as 0xFFRRGGBB
    val awayColor: Long? = null,
    val eventImage: String? = null, // fight-card artwork (boxing)
    val broadcasts: List<String> = emptyList() // TV networks carrying it, e.g. "ESPN", "FOX"
) {
    val title: String get() = if (away.isBlank()) home else "$away at $home"
    val key: String get() = "${sport.name}:$id"
}

data class Highlight(
    val videoId: String,
    val title: String,
    val sport: Sport,
    val channel: String,
    val published: String
) {
    val thumbnailUrl: String get() = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
    val watchUrl: String get() = "https://www.youtube.com/watch?v=$videoId"
}

/**
 * Official YouTube channels per sport. Double-check each ID before shipping:
 * open the channel on YouTube, then Share channel > Copy channel ID.
 */
val HIGHLIGHT_CHANNELS: Map<Sport, List<Pair<String, String>>> = mapOf(
    Sport.NFL to listOf("NFL" to "UCDVYQ4Zhbm3S2dlz7P1GBDg"),
    Sport.MLB to listOf("MLB" to "UCoLrcjPV5PbUrUyXq5mjc_A"),
    Sport.NBA to listOf("NBA" to "UCWJ2lWNubArHWmf3FIHbfcQ"),
    Sport.UFC to listOf("UFC" to "UCvgfXK4nTYKudb0rFR6noLA"),
    Sport.BOXING to listOf(
        "Top Rank" to "UCbzRzJNHx7ZLlJML9BjZQVQ",
        // Matchroom Boxing: paste its full channel ID (it starts with "UC7LReVje9"),
        // then remove the // at the start of the next line.
        // "Matchroom" to "PASTE_MATCHROOM_CHANNEL_ID",
    )
)

// ---------------------------------------------------------------------------
// Network helpers
// ---------------------------------------------------------------------------

internal val sportsJson = Json { ignoreUnknownKeys = true; isLenient = true }

/** Live data must never come from the shared HTTP disk cache. */
internal suspend fun OkHttpClient.getText(url: String): String = withContext(Dispatchers.IO) {
    val request = Request.Builder()
        .url(url)
        .cacheControl(CacheControl.FORCE_NETWORK)
        .build()
    newCall(request).execute().use { response ->
        check(response.isSuccessful) { "HTTP ${response.code} for $url" }
        response.body?.string().orEmpty()
    }
}

internal suspend fun OkHttpClient.getJson(url: String): JsonElement =
    sportsJson.parseToJsonElement(getText(url))

internal fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

// ---------------------------------------------------------------------------
// Scores: ESPN (NFL, MLB, NBA, UFC) + TheSportsDB (boxing)
// Note: ESPN's scoreboard feeds are public but undocumented and can change.
// ---------------------------------------------------------------------------

class SportsScoresSource(
    private val client: OkHttpClient,
    private val sportsDbKey: String = "123" // TheSportsDB free key; swap in your own
) {
    suspend fun fetchAll(): List<GameCard> = coroutineScope {
        Sport.entries.map { sport ->
            async { runCatching { fetch(sport) }.getOrDefault(emptyList()) }
        }.awaitAll().flatten()
    }

    private suspend fun fetch(sport: Sport): List<GameCard> =
        if (sport.espnPath != null) fetchEspn(sport) else fetchBoxing()

    private suspend fun fetchEspn(sport: Sport): List<GameCard> {
        val url = "https://site.api.espn.com/apis/site/v2/sports/${sport.espnPath}/scoreboard"
        val root = client.getJson(url) as? JsonObject ?: return emptyList()
        val events = root["events"] as? JsonArray ?: return emptyList()

        return events.flatMap { eventEl ->
            val event = eventEl as? JsonObject ?: return@flatMap emptyList()
            val competitions = event["competitions"] as? JsonArray ?: return@flatMap emptyList()
            val eventLink = ((event["links"] as? JsonArray)?.firstOrNull() as? JsonObject)?.str("href")

            // A UFC card has many bouts (competitions); a game has one.
            competitions.mapNotNull { compEl ->
                val comp = compEl as? JsonObject ?: return@mapNotNull null
                val competitors = (comp["competitors"] as? JsonArray)
                    ?.mapNotNull { it as? JsonObject } ?: return@mapNotNull null
                if (competitors.size < 2) return@mapNotNull null

                val home = competitors.firstOrNull { it.str("homeAway") == "home" } ?: competitors[0]
                val away = competitors.firstOrNull { it.str("homeAway") == "away" } ?: competitors[1]

                val status = (comp["status"] ?: event["status"]) as? JsonObject
                val type = status?.get("type") as? JsonObject
                val state = when (type?.str("state")) {
                    "in" -> GameState.LIVE
                    "post" -> GameState.FINAL
                    else -> GameState.UPCOMING
                }

                GameCard(
                    id = comp.str("id") ?: event.str("id") ?: return@mapNotNull null,
                    sport = sport,
                    home = home.competitorName(),
                    away = away.competitorName(),
                    homeScore = home.str("score"),
                    awayScore = away.str("score"),
                    state = state,
                    statusText = type?.str("shortDetail").orEmpty(),
                    startTime = comp.str("date") ?: event.str("date"),
                    detailsUrl = eventLink,
                    homeLogo = home.competitorImage(),
                    awayLogo = away.competitorImage(),
                    homeColor = home.competitorColor(),
                    awayColor = away.competitorColor(),
                    broadcasts = comp.broadcastNetworks()
                )
            }
        }
    }

    /** TV networks ESPN lists for a game, from "broadcasts" and "geoBroadcasts". */
    private fun JsonObject.broadcastNetworks(): List<String> {
        val names = mutableListOf<String>()
        (this["broadcasts"] as? JsonArray)?.forEach { b ->
            ((b as? JsonObject)?.get("names") as? JsonArray)?.forEach { n ->
                (n as? JsonPrimitive)?.contentOrNull?.let(names::add)
            }
        }
        (this["geoBroadcasts"] as? JsonArray)?.forEach { g ->
            val geo = g as? JsonObject ?: return@forEach
            val type = ((geo["type"] as? JsonObject)?.str("shortName")).orEmpty()
            if (type.isNotEmpty() && !type.equals("TV", ignoreCase = true)) return@forEach // skip radio/streaming-only
            (geo["media"] as? JsonObject)?.str("shortName")?.let(names::add)
        }
        return names.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
    }

    /** Team logo, or a fighter's headshot (falling back to their country flag). */
    private fun JsonObject.competitorImage(): String? {
        val team = this["team"] as? JsonObject
        team?.str("logo")?.let { return it }
        ((team?.get("logos") as? JsonArray)?.firstOrNull() as? JsonObject)?.str("href")?.let { return it }
        val athlete = this["athlete"] as? JsonObject ?: return null
        (athlete["headshot"] as? JsonObject)?.str("href")?.let { return it }
        athlete.str("headshot")?.let { return it }
        return (athlete["flag"] as? JsonObject)?.str("href")
    }

    /** ESPN gives team colors as hex like "97233f". */
    private fun JsonObject.competitorColor(): Long? {
        val team = this["team"] as? JsonObject ?: return null
        val hex = (team.str("color") ?: team.str("alternateColor"))
            ?.removePrefix("#")?.takeIf { it.length == 6 } ?: return null
        return hex.toLongOrNull(16)?.let { 0xFF000000L or it }
    }

    private fun JsonObject.competitorName(): String =
        (this["team"] as? JsonObject)?.str("displayName")
            ?: (this["athlete"] as? JsonObject)?.str("displayName")
            ?: "TBD"

    private suspend fun fetchBoxing(): List<GameCard> {
        val url = "https://www.thesportsdb.com/api/v1/json/$sportsDbKey/eventsnextleague.php?id=4445"
        val root = client.getJson(url) as? JsonObject ?: return emptyList()
        val events = root["events"] as? JsonArray ?: return emptyList()

        return events.mapNotNull { el ->
            val e = el as? JsonObject ?: return@mapNotNull null
            val title = e.str("strEvent") ?: "Boxing"
            val parts = title.split(" vs. ", " vs ", ignoreCase = true)
            GameCard(
                id = e.str("idEvent") ?: title,
                sport = Sport.BOXING,
                home = parts.getOrNull(0)?.trim() ?: title,
                away = parts.getOrNull(1)?.trim().orEmpty(),
                homeScore = null,
                awayScore = null,
                state = if (e.str("strStatus")?.contains("Finished", ignoreCase = true) == true)
                    GameState.FINAL else GameState.UPCOMING,
                statusText = listOfNotNull(e.str("dateEvent"), e.str("strTime")).joinToString(" "),
                startTime = e.str("strTimestamp"),
                eventImage = e.str("strThumb") ?: e.str("strPoster")
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Highlights: YouTube channel RSS feeds (no API key, no quota)
// ---------------------------------------------------------------------------

class SportsHighlightsSource(private val client: OkHttpClient) {

    suspend fun fetchAll(): List<Highlight> = coroutineScope {
        HIGHLIGHT_CHANNELS.flatMap { (sport, channels) ->
            channels.map { (name, id) ->
                async { runCatching { fetchChannel(sport, name, id) }.getOrDefault(emptyList()) }
            }
        }.awaitAll().flatten().sortedByDescending { it.published }
    }

    private suspend fun fetchChannel(sport: Sport, name: String, channelId: String): List<Highlight> {
        val xml = client.getText("https://www.youtube.com/feeds/videos.xml?channel_id=$channelId")
        return ENTRY.findAll(xml).mapNotNull { m ->
            val entry = m.groupValues[1]
            val id = VIDEO_ID.find(entry)?.groupValues?.get(1) ?: return@mapNotNull null
            val title = TITLE.find(entry)?.groupValues?.get(1)?.unescapeXml() ?: return@mapNotNull null
            Highlight(id, title, sport, name, PUBLISHED.find(entry)?.groupValues?.get(1).orEmpty())
        }.filter { it.looksLikeHighlight() }.toList()
    }

    // Keeps the row about games, not podcasts or press conferences.
    private fun Highlight.looksLikeHighlight(): Boolean {
        val t = title.lowercase()
        return listOf("podcast", "press conference", "live stream", "full show").none { it in t }
    }

    private companion object {
        val ENTRY = Regex("<entry>(.*?)</entry>", RegexOption.DOT_MATCHES_ALL)
        val VIDEO_ID = Regex("<yt:videoId>(.*?)</yt:videoId>")
        val TITLE = Regex("<title>(.*?)</title>", RegexOption.DOT_MATCHES_ALL)
        val PUBLISHED = Regex("<published>(.*?)</published>")

        fun String.unescapeXml() = replace("&amp;", "&").replace("&quot;", "\"")
            .replace("&#39;", "'").replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">")
    }
}

/** "Arizona Cardinals" -> "Cardinals"; keeps two-word nicknames like "Red Sox". */
internal fun String.teamNickname(): String {
    val words = trim().split(" ").filter { it.isNotBlank() }
    if (words.isEmpty()) return this
    val lastTwo = words.takeLast(2).joinToString(" ")
    return if (lastTwo.lowercase() in setOf("red sox", "white sox", "blue jays", "trail blazers")) lastTwo
    else words.last()
}
