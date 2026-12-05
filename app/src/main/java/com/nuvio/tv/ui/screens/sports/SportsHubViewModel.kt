package com.nuvio.tv.ui.screens.sports

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.domain.repository.AddonRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import javax.inject.Inject

data class WatchState(
    val game: GameCard,
    val searchingIptv: Boolean = true,
    val iptvOptions: List<IptvOption> = emptyList(),
    val searchingAddons: Boolean = true,
    val addonMatch: AddonMatch? = null
)

data class SportsHubUiState(
    val selectedSport: Sport? = null, // null = All
    val games: List<GameCard> = emptyList(),
    val scoreChanges: Set<String> = emptySet(), // game keys whose score just changed
    val leagueLogos: Map<Sport, String> = emptyMap(),
    val lastUpdatedMs: Long? = null,
    val favoriteTeams: Set<String> = emptySet(),
    val isLoading: Boolean = true,
    val error: String? = null,
    val iptvLoggedIn: Boolean = false,
    val iptvStatus: String? = null,
    val iptvBusy: Boolean = false,
    val watch: WatchState? = null
) {
    private val visibleGames: List<GameCard>
        get() = if (selectedSport == null) games else games.filter { it.sport == selectedSport }

    private fun GameCard.pinned() = home in favoriteTeams || away in favoriteTeams

    val liveNow: List<GameCard>
        get() = visibleGames.filter { it.state == GameState.LIVE }.sortedByDescending { it.pinned() }

    val myTeams: List<GameCard>
        get() = visibleGames.filter { it.pinned() && it.state != GameState.FINAL }

    val schedule: List<GameCard>
        get() = visibleGames.filter { it.state == GameState.UPCOMING }
            .sortedWith(compareByDescending<GameCard> { it.pinned() }.thenBy { it.startTime })

    val finals: List<GameCard>
        get() = visibleGames.filter { it.state == GameState.FINAL }

    /** Every live game across all sports, for the scoreboard. */
    val scoreboardGames: List<GameCard>
        get() = games.filter { it.state == GameState.LIVE }
            .sortedWith(compareByDescending<GameCard> { it.pinned() }.thenBy { it.sport.ordinal })

    /** The next game to start, shown on the scoreboard when nothing is live. */
    val nextUp: GameCard?
        get() = games.filter { it.state == GameState.UPCOMING && it.startTime != null }.minByOrNull { it.startTime!! }

    fun isFavorite(game: GameCard) = game.pinned()
}

@HiltViewModel
class SportsHubViewModel @Inject constructor(
    @ApplicationContext context: Context,
    okHttpClient: OkHttpClient,
    addonRepository: AddonRepository
) : ViewModel() {

    private val store = SportsHubStore(context)
    private val scores = SportsScoresSource(okHttpClient)
    private val xtream = XtreamSource(okHttpClient)
    private val addonMatcher = AddonGameMatcher(okHttpClient, addonRepository)

    private val _uiState = MutableStateFlow(
        SportsHubUiState(
            favoriteTeams = store.loadFavorites(),
            iptvLoggedIn = store.loadXtream() != null
        )
    )
    val uiState: StateFlow<SportsHubUiState> = _uiState.asStateFlow()

    private var pollJob: Job? = null
    private var watchJob: Job? = null
    private var clearChangesJob: Job? = null

    /**
     * Called while the screen is visible. Scores refresh every 15 seconds while any game is
     * live, and every 60 seconds otherwise.
     */
    fun startPolling() {
        if (pollJob?.isActive == true) return
        pollJob = viewModelScope.launch {
            while (isActive) {
                runCatching { scores.fetchAll() }
                    .onSuccess { result ->
                        _uiState.update { it.copy(leagueLogos = it.leagueLogos + result.leagueLogos) }
                        applyScores(result.games)
                    }
                    .onFailure { e -> _uiState.update { it.copy(isLoading = false, error = e.message) } }
                val anyLive = _uiState.value.games.any { it.state == GameState.LIVE }
                delay(if (anyLive) 15_000 else 60_000)
            }
        }
    }

    private fun applyScores(games: List<GameCard>) {
        val previous = _uiState.value.games.associateBy { it.key }
        val changed = games.filter { g ->
            val old = previous[g.key] ?: return@filter false
            g.state == GameState.LIVE &&
                (old.homeScore != g.homeScore || old.awayScore != g.awayScore) &&
                old.homeScore != null && old.awayScore != null
        }.map { it.key }.toSet()

        _uiState.update {
            it.copy(
                games = games,
                isLoading = false,
                error = null,
                lastUpdatedMs = System.currentTimeMillis(),
                scoreChanges = it.scoreChanges + changed
            )
        }
        if (changed.isNotEmpty()) {
            // Keep the "just scored" flash on for a few seconds.
            clearChangesJob = viewModelScope.launch {
                delay(8_000)
                _uiState.update { s -> s.copy(scoreChanges = s.scoreChanges - changed) }
            }
        }
    }

    fun stopPolling() {
        pollJob?.cancel()
        pollJob = null
    }

    fun selectSport(sport: Sport?) = _uiState.update { it.copy(selectedSport = sport) }

    /** Pins the home team, or unpins both teams if either is already pinned. */
    fun toggleFavorite(game: GameCard) = _uiState.update { state ->
        val favs = state.favoriteTeams.toMutableSet()
        if (game.home in favs || game.away in favs) {
            favs.remove(game.home); favs.remove(game.away)
        } else {
            favs.add(game.home)
        }
        store.saveFavorites(favs)
        state.copy(favoriteTeams = favs)
    }

    // ---------------- Watch dialog ----------------

    fun openWatch(game: GameCard) {
        watchJob?.cancel()
        _uiState.update { it.copy(watch = WatchState(game)) }
        watchJob = viewModelScope.launch {
            val iptv = async {
                val login = store.loadXtream() ?: return@async emptyList<IptvOption>()
                val usual = store.loadUsualChannels().toSet()
                runCatching { xtream.findGame(login, game, usual) }.getOrDefault(emptyList())
            }
            val addon = async { addonMatcher.find(game) }

            val iptvResult = iptv.await()
            _uiState.update { s ->
                s.copy(watch = s.watch?.takeIf { it.game == game }
                    ?.copy(searchingIptv = false, iptvOptions = iptvResult))
            }
            val addonResult = addon.await()
            _uiState.update { s ->
                s.copy(watch = s.watch?.takeIf { it.game == game }
                    ?.copy(searchingAddons = false, addonMatch = addonResult))
            }
        }
    }

    /** Remembers the channel so it's listed first (as "Your usual") next time. */
    fun channelChosen(option: IptvOption) = store.rememberChannel(option.channelName)

    fun closeWatch() {
        watchJob?.cancel()
        _uiState.update { it.copy(watch = null) }
    }

    // ---------------- IPTV login ----------------

    fun savedLogin(): XtreamLogin? = store.loadXtream()

    fun loginIptv(server: String, username: String, password: String) {
        val login = XtreamLogin(server.trim(), username.trim(), password)
        _uiState.update { it.copy(iptvBusy = true, iptvStatus = null) }
        viewModelScope.launch {
            val account = runCatching { xtream.login(login) }.getOrNull()
            val status = when {
                account == null -> "Couldn't log in. Check the server URL, username and password."
                !account.active -> "Logged in, but the account says: ${account.status}."
                else -> {
                    store.saveXtream(login)
                    xtream.clearCache()
                    "Connected. Status: ${account.status}" +
                        (account.maxConnections?.let { ", $it connection(s) allowed" } ?: "")
                }
            }
            _uiState.update {
                it.copy(iptvBusy = false, iptvStatus = status, iptvLoggedIn = store.loadXtream() != null)
            }
        }
    }

    fun logoutIptv() {
        store.clearXtream()
        xtream.clearCache()
        _uiState.update { it.copy(iptvLoggedIn = false, iptvStatus = "Logged out.") }
    }

    fun clearIptvStatus() = _uiState.update { it.copy(iptvStatus = null) }

    /** Call after installing or removing Stremio addons. */
    fun refreshAddonMatches() = addonMatcher.clearCache()
}
