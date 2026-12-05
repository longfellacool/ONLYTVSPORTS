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

/**
 * @param logoPath the ESPN league whose logo is shown on this sport's tab.
 * @param fallbackLogo used until ESPN's feed has supplied a logo.
 */
enum class Sport(
    val label: String,
    val espnPaths: List<String>,
    val logoPath: String? = espnPaths.firstOrNull(),
    val fallbackLogo: String? = null
) {
    NFL("NFL", listOf("football/nfl"), fallbackLogo = "https://a.espncdn.com/i/teamlogos/leagues/500/nfl.png"),
    NBA("NBA", listOf("basketball/nba"), fallbackLogo = "https://a.espncdn.com/i/teamlogos/leagues/500/nba.png"),
    MLB("MLB", listOf("baseball/mlb"), fallbackLogo = "https://a.espncdn.com/i/teamlogos/leagues/500/mlb.png"),
    NHL("Hockey", listOf("hockey/nhl"), fallbackLogo = "https://a.espncdn.com/i/teamlogos/leagues/500/nhl.png"),
    SOCCER(
        "Soccer",
        listOf(
            "soccer/eng.1",          // Premier League
            "soccer/usa.1",          // MLS
            "soccer/uefa.champions", // Champions League
            "soccer/esp.1",          // LaLiga
            "soccer/mex.1"           // Liga MX
        ),
        logoPath = "soccer/usa.1",       // MLS logo on the Soccer tab
        fallbackLogo = "https://a.espncdn.com/i/leaguelogos/soccer/500/19.png"
    ),
    // UFC plus the other major MMA promotions ESPN covers.
    UFC(
        "UFC/MMA",
        listOf(
            "mma/ufc",
            "mma/pfl",
            "mma/bellator",
            "mma/cage-warriors",
            "mma/lfa",
            "mma/ksw",
            "mma/rizin"
        ),
        logoPath = "mma/ufc"
    ),
    BOXING("Boxing", emptyList()) // from TheSportsDB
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
    val broadcasts: List<String> = emptyList(), // TV networks carrying it, e.g. "ESPN", "FOX"
    val homeAbbr: String? = null,   // short team name for the scoreboard, e.g. "PHX"
    val awayAbbr: String? = null,
    val league: String? = null      // e.g. "Premier League" for soccer
) {
    val title: String get() = if (away.isBlank()) home else "$away at $home"
    val key: String get() = "${sport.name}:$id"
}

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

/** Games plus the league logos found in ESPN's feeds. */
data class ScoresResult(val games: List<GameCard>, val leagueLogos: Map<Sport, String>)

class SportsScoresSource(
    private val client: OkHttpClient,
    private val sportsDbKey: String = "123" // TheSportsDB free key; swap in your own
) {
    private val logos = java.util.concurrent.ConcurrentHashMap<Sport, String>()

    suspend fun fetchAll(): ScoresResult = coroutineScope {
        val games = Sport.entries.map { sport ->
            async { runCatching { fetch(sport) }.getOrDefault(emptyList()) }
        }.awaitAll().flatten()
        ScoresResult(games, logos.toMap())
    }

    private suspend fun fetch(sport: Sport): List<GameCard> = coroutineScope {
        if (sport.espnPaths.isEmpty()) return@coroutineScope fetchBoxing()
        sport.espnPaths.map { path ->
            async { runCatching { fetchEspn(sport, path) }.getOrDefault(emptyList()) }
        }.awaitAll().flatten()
    }

    private suspend fun fetchEspn(sport: Sport, path: String): List<GameCard> {
        val url = "https://site.api.espn.com/apis/site/v2/sports/$path/scoreboard"
        val root = client.getJson(url) as? JsonObject ?: return emptyList()
        val league = (root["leagues"] as? JsonArray)?.firstOrNull() as? JsonObject
        val leagueName = league?.let { it.str("abbreviation") ?: it.str("name") }
        if (path == sport.logoPath) {
            ((league?.get("logos") as? JsonArray)?.firstOrNull() as? JsonObject)?.str("href")
                ?.let { logos[sport] = it }
        }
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
                    broadcasts = comp.broadcastNetworks(),
                    homeAbbr = (home["team"] as? JsonObject)?.str("abbreviation"),
                    awayAbbr = (away["team"] as? JsonObject)?.str("abbreviation"),
                    league = if (sport.espnPaths.size > 1) leagueName else null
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

private val TWO_WORD_NICKNAMES = setOf(
    "red sox", "white sox", "blue jays", "trail blazers",
    "maple leafs", "red wings", "blue jackets", "golden knights"
)

/** "Arizona Cardinals" -> "Cardinals"; keeps two-word nicknames like "Red Sox". */
internal fun String.teamNickname(): String {
    val words = trim().split(" ").filter { it.isNotBlank() }
    if (words.isEmpty()) return this
    val lastTwo = words.takeLast(2).joinToString(" ")
    return if (lastTwo.lowercase() in TWO_WORD_NICKNAMES) lastTwo else words.last()
}

/**
 * Words to look for in channel names and TV guides for this game. Soccer clubs keep
 * their full name ("Manchester United", not "United"); other sports use the nickname.
 */
internal fun GameCard.matchTerms(): List<String> =
    listOf(home, away).filter { it.isNotBlank() }.map { name ->
        if (sport == Sport.SOCCER) {
            name.replace(Regex("\\b(FC|CF|SC|AFC)\\b"), "").trim().replace(Regex("\\s+"), " ")
        } else {
            name.teamNickname()
        }
    }
