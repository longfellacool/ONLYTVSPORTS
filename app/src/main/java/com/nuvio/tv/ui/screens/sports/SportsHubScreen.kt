package com.nuvio.tv.ui.screens.sports

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.theme.NuvioTheme

/**
 * Sports hub for Google TV / Android TV.
 *
 * D-pad: OK on a game opens the Watch dialog. Long-press OK pins (or unpins) the team.
 *
 * @param onPlayUrl plays a direct stream URL (IPTV channel) in Nuvio's player.
 * @param onOpenAddonStreams opens Nuvio's stream screen for an item from your Stremio addons.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun SportsHubScreen(
    viewModel: SportsHubViewModel = hiltViewModel(),
    showBuiltInHeader: Boolean = true,
    onPlayUrl: (url: String, title: String, channelName: String) -> Unit,
    onOpenAddonStreams: (videoId: String, contentType: String, title: String) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showIptvSettings by remember { mutableStateOf(false) }
    val firstFocus = remember { FocusRequester() }

    // Only refresh scores while this screen is showing.
    DisposableEffect(Unit) {
        viewModel.startPolling()
        onDispose { viewModel.stopPolling() }
    }
    LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(NuvioTheme.colors.Background),
        contentPadding = PaddingValues(top = 24.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 48.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Sports",
                    color = if (showBuiltInHeader) NuvioTheme.colors.TextPrimary else Color.Transparent,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = { viewModel.clearIptvStatus(); showIptvSettings = true },
                    colors = chipColors(selected = false)
                ) {
                    Text(if (state.iptvLoggedIn) "My IPTV: connected" else "Connect my IPTV")
                }
            }
        }

        item {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 48.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val options = listOf<Sport?>(null) + Sport.entries
                items(options, key = { it?.name ?: "ALL" }) { sport ->
                    val selected = sport == state.selectedSport
                    val accent = SportsAccent.of(sport)
                    Button(
                        onClick = { viewModel.selectSport(sport) },
                        colors = ButtonDefaults.colors(
                            containerColor = if (selected) accent else NuvioTheme.colors.BackgroundCard,
                            contentColor = Color.White,
                            focusedContainerColor = if (selected) accent else Color.White,
                            focusedContentColor = if (selected) Color.White else Color(0xFF111111)
                        ),
                        modifier = if (sport == null) Modifier.focusRequester(firstFocus) else Modifier
                    ) {
                        val logo = sport?.let { state.leagueLogos[it] ?: it.fallbackLogo }
                        if (logo != null) {
                            // White badge so dark league logos (NHL, UFC) still show up.
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color.White),
                                contentAlignment = Alignment.Center
                            ) {
                                AsyncImage(
                                    model = logo,
                                    contentDescription = sport?.label,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                        } else if (!selected) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(accent))
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(sport?.label ?: "All", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        item {
            LiveScoreboard(
                games = state.scoreboardGames,
                nextUp = state.nextUp,
                scoreChanges = state.scoreChanges,
                lastUpdatedMs = state.lastUpdatedMs
            )
        }

        when {
            state.isLoading && state.games.isEmpty() -> item { Note("Loading scores…") }
            state.error != null && state.games.isEmpty() -> item { Note("Couldn't load scores. Trying again shortly.") }
            else -> {
                item {
                    GameRow(
                        title = "Live Now",
                        accent = Color(0xFFE53935),
                        games = state.liveNow,
                        emptyText = "Nothing live right now",
                        isFavorite = { state.isFavorite(it) },
                        onOpen = viewModel::openWatch,
                        onToggleFavorite = viewModel::toggleFavorite,
                        scoreChanges = state.scoreChanges
                    )
                }
                if (state.myTeams.isNotEmpty()) item {
                    GameRow(
                        title = "My Teams",
                        accent = Color(0xFFFFB300),
                        games = state.myTeams,
                        emptyText = "",
                        isFavorite = { state.isFavorite(it) },
                        onOpen = viewModel::openWatch,
                        onToggleFavorite = viewModel::toggleFavorite,
                        scoreChanges = state.scoreChanges
                    )
                }
                item {
                    GameRow(
                        title = "Coming Up",
                        accent = SportsAccent.of(state.selectedSport),
                        games = state.schedule,
                        emptyText = "No upcoming games",
                        isFavorite = { state.isFavorite(it) },
                        onOpen = viewModel::openWatch,
                        onToggleFavorite = viewModel::toggleFavorite,
                        scoreChanges = state.scoreChanges
                    )
                }
                if (state.finals.isNotEmpty()) item {
                    GameRow(
                        title = "Final Scores",
                        accent = Color(0xFF78909C),
                        games = state.finals,
                        emptyText = "",
                        isFavorite = { state.isFavorite(it) },
                        onOpen = viewModel::openWatch,
                        onToggleFavorite = viewModel::toggleFavorite,
                        scoreChanges = state.scoreChanges
                    )
                }
            }
        }

        item { Note("Tip: hold OK on a game to pin or unpin that team.") }
    }

    state.watch?.let { watch ->
        WatchDialog(
            watch = watch,
            iptvConnected = state.iptvLoggedIn,
            onDismiss = viewModel::closeWatch,
            onPlayIptv = { option ->
                viewModel.channelChosen(option)
                viewModel.closeWatch()
                onPlayUrl(option.url, watch.game.title, option.channelName)
            },
            onOpenAddon = { match ->
                viewModel.closeWatch()
                onOpenAddonStreams(match.videoId, match.contentType, watch.game.title)
            },
            onOpenGamePage = { url -> context.openUrl(url) },
            onConnectIptv = {
                viewModel.closeWatch()
                viewModel.clearIptvStatus()
                showIptvSettings = true
            }
        )
    }

    if (showIptvSettings) {
        IptvLoginDialog(
            saved = viewModel.savedLogin(),
            loggedIn = state.iptvLoggedIn,
            busy = state.iptvBusy,
            status = state.iptvStatus,
            onLogin = viewModel::loginIptv,
            onLogout = viewModel::logoutIptv,
            onDismiss = { showIptvSettings = false }
        )
    }
}

// ---------------------------------------------------------------------------
// Rows and cards
// ---------------------------------------------------------------------------

@Composable
private fun Section(title: String, accent: Color = SportsAccent.ALL, content: @Composable () -> Unit) {
    Column {
        Row(
            modifier = Modifier.padding(start = 48.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .width(5.dp)
                    .height(24.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(accent)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = title,
                color = NuvioTheme.colors.TextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        content()
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text = text,
        color = NuvioTheme.colors.TextSecondary,
        fontSize = 16.sp,
        modifier = Modifier.padding(horizontal = 48.dp)
    )
}

@Composable
private fun GameRow(
    title: String,
    accent: Color = SportsAccent.ALL,
    games: List<GameCard>,
    emptyText: String,
    isFavorite: (GameCard) -> Boolean,
    onOpen: (GameCard) -> Unit,
    onToggleFavorite: (GameCard) -> Unit,
    scoreChanges: Set<String> = emptySet()
) {
    Section(title, accent) {
        if (games.isEmpty()) {
            Note(emptyText)
        } else {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 48.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                items(games, key = { "$title:${it.key}" }) { game ->
                    GameTile(
                        game = game,
                        favorite = isFavorite(game),
                        justScored = game.key in scoreChanges,
                        onClick = { onOpen(game) },
                        onLongClick = { onToggleFavorite(game) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun GameTile(
    game: GameCard,
    favorite: Boolean,
    justScored: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val accent = SportsAccent.of(game.sport)
    // Away team's color on the left fading into the home team's color on the right.
    val left = game.awayColor?.let { Color(it) } ?: accent
    val right = game.homeColor?.let { Color(it) } ?: accent.copy(alpha = 0.7f)
    val shape = RoundedCornerShape(18.dp)

    Card(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = Modifier.width(340.dp).height(184.dp),
        shape = CardDefaults.shape(shape = shape),
        border = CardDefaults.border(
            focusedBorder = Border(border = BorderStroke(3.dp, Color.White), shape = shape)
        ),
        colors = CardDefaults.colors(containerColor = NuvioTheme.colors.BackgroundCard)
    ) {
        Box(Modifier.fillMaxSize()) {
            // Team-color background, darkened so white text stays readable.
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Brush.horizontalGradient(listOf(left.darken(0.35f), right.darken(0.35f))))
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.05f), Color.Black.copy(alpha = 0.55f)))
                    )
            )
            game.eventImage?.let { art ->
                AsyncImage(
                    model = art,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alpha = 0.35f,
                    modifier = Modifier.fillMaxSize()
                )
            }

            Column(Modifier.fillMaxSize().padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Pill(text = game.league ?: game.sport.label, background = accent)
                    if (game.state == GameState.LIVE) {
                        Spacer(Modifier.width(6.dp))
                        Pill(text = "● LIVE", background = Color(0xFFE53935))
                    }
                    if (favorite) {
                        Spacer(Modifier.width(6.dp))
                        Text("★", color = Color(0xFFFFD54F), fontSize = 18.sp)
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = game.statusText,
                        color = Color.White.copy(alpha = 0.9f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.weight(1f))
                val awayWins = game.isWinner(game.awayScore, game.homeScore)
                val homeWins = game.isWinner(game.homeScore, game.awayScore)
                if (justScored) {
                    Pill(text = "SCORE UPDATE", background = Color(0xFFFFB300))
                    Spacer(Modifier.height(6.dp))
                }
                if (game.away.isNotBlank()) {
                    TeamLine(game.away, game.awayLogo, game.awayScore, dim = homeWins)
                    Spacer(Modifier.height(8.dp))
                }
                TeamLine(game.home, game.homeLogo, game.homeScore, dim = awayWins)
            }
        }
    }
}

@Composable
private fun TeamLine(name: String, logo: String?, score: String?, dim: Boolean) {
    val textColor = if (dim) Color.White.copy(alpha = 0.6f) else Color.White
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        // White disc so dark logos still show up on dark team colors.
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.92f)),
            contentAlignment = Alignment.Center
        ) {
            if (logo != null) {
                AsyncImage(
                    model = logo,
                    contentDescription = name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(32.dp)
                )
            } else {
                Text(
                    text = name.initials(),
                    color = Color(0xFF222222),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = name,
            color = textColor,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = score.orEmpty(),
            color = textColor,
            fontSize = 24.sp,
            fontWeight = FontWeight.Black
        )
    }
}

@Composable
private fun Pill(text: String, background: Color) {
    Text(
        text = text,
        color = Color.White,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(background)
            .padding(horizontal = 10.dp, vertical = 3.dp)
    )
}

/** Accent colors per sport, used for chips, section bars and fallbacks. */
private object SportsAccent {
    val ALL = Color(0xFF7C4DFF)
    fun of(sport: Sport?): Color = when (sport) {
        null -> ALL
        Sport.NFL -> Color(0xFF1E5BC6)
        Sport.MLB -> Color(0xFFD50032)
        Sport.NBA -> Color(0xFFF2711C)
        Sport.UFC -> Color(0xFFC62828)
        Sport.NHL -> Color(0xFF00A3E0)
        Sport.SOCCER -> Color(0xFF2E9E44)
        Sport.BOXING -> Color(0xFFC9A227)
    }
}

private fun Color.darken(amount: Float): Color = lerp(this, Color.Black, amount)

private fun GameCard.isWinner(mine: String?, theirs: String?): Boolean {
    if (state != GameState.FINAL) return false
    val a = mine?.toIntOrNull() ?: return false
    val b = theirs?.toIntOrNull() ?: return false
    return a > b
}

private fun String.initials(): String =
    split(" ").filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }

@Composable
private fun chipColors(selected: Boolean) = ButtonDefaults.colors(
    containerColor = if (selected) NuvioTheme.colors.FocusBackground else NuvioTheme.colors.BackgroundCard,
    contentColor = NuvioTheme.colors.TextPrimary
)

// ---------------------------------------------------------------------------
// Live scoreboard
// ---------------------------------------------------------------------------

private val ScoreboardAmber = Color(0xFFFFB300)

/**
 * Arena-style scoreboard with every live game. It scrolls on its own when there are more
 * games than fit, and a score flashes amber for a few seconds when it changes.
 */
@Composable
private fun LiveScoreboard(
    games: List<GameCard>,
    nextUp: GameCard?,
    scoreChanges: Set<String>,
    lastUpdatedMs: Long?
) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .padding(horizontal = 48.dp)
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xFF0D1220), Color(0xFF05070C))))
            .border(2.dp, ScoreboardAmber.copy(alpha = 0.55f), shape)
            .padding(vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(Color(0xFFE53935)))
            Spacer(Modifier.width(8.dp))
            Text(
                text = "LIVE SCOREBOARD",
                color = ScoreboardAmber,
                fontSize = 16.sp,
                fontWeight = FontWeight.Black,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 2.sp
            )
            Spacer(Modifier.weight(1f))
            lastUpdatedMs?.let { ms ->
                val time = remember(ms) {
                    java.text.SimpleDateFormat("h:mm:ss a", java.util.Locale.getDefault()).format(java.util.Date(ms))
                }
                Text(
                    text = "Updated $time" + if (games.isNotEmpty()) " · every 15s" else "",
                    color = Color.White.copy(alpha = 0.6f),
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
        Spacer(Modifier.height(10.dp))

        if (games.isEmpty()) {
            Text(
                text = buildString {
                    append("No games live right now")
                    nextUp?.let { append("  ·  Next: ${it.title}  ${it.statusText}") }
                },
                color = Color.White.copy(alpha = 0.8f),
                fontSize = 15.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .basicMarquee(iterations = Int.MAX_VALUE, velocity = 40.dp)
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                games.forEach { game -> ScoreBox(game, flash = game.key in scoreChanges) }
            }
        }
    }
}

@Composable
private fun ScoreBox(game: GameCard, flash: Boolean) {
    val accent = SportsAccent.of(game.sport)
    Column(
        modifier = Modifier
            .width(220.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (flash) ScoreboardAmber.copy(alpha = 0.25f) else Color(0xFF141B2B))
            .border(
                width = if (flash) 2.dp else 1.dp,
                color = if (flash) ScoreboardAmber else accent.copy(alpha = 0.6f),
                shape = RoundedCornerShape(10.dp)
            )
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = (game.league ?: game.sport.label).uppercase(),
                color = accent,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = game.statusText,
                color = Color(0xFFFF5252),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                maxLines = 1
            )
        }
        Spacer(Modifier.height(6.dp))
        if (game.away.isNotBlank()) {
            ScoreBoxLine(game.awayAbbr ?: game.away.initials(), game.awayLogo, game.awayScore, flash)
            Spacer(Modifier.height(4.dp))
        }
        ScoreBoxLine(game.homeAbbr ?: game.home.initials(), game.homeLogo, game.homeScore, flash)
    }
}

@Composable
private fun ScoreBoxLine(abbr: String, logo: String?, score: String?, flash: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (logo != null) {
            AsyncImage(
                model = logo,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = abbr,
            color = Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = score ?: "-",
            color = if (flash) Color.White else ScoreboardAmber,
            fontSize = 22.sp,
            fontWeight = FontWeight.Black,
            fontFamily = FontFamily.Monospace
        )
    }
}

// ---------------------------------------------------------------------------
// Watch dialog
// ---------------------------------------------------------------------------

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun WatchDialog(
    watch: WatchState,
    iptvConnected: Boolean,
    onDismiss: () -> Unit,
    onPlayIptv: (IptvOption) -> Unit,
    onOpenAddon: (AddonMatch) -> Unit,
    onOpenGamePage: (String) -> Unit,
    onConnectIptv: () -> Unit
) {
    val game = watch.game
    val firstRow = remember { FocusRequester() }
    val subtitle = buildString {
        append(game.sport.label)
        if (game.statusText.isNotBlank()) append(" · ").append(game.statusText)
        if (game.broadcasts.isNotEmpty()) append(" · On ").append(game.broadcasts.take(3).joinToString(", "))
    }

    NuvioDialog(
        onDismiss = onDismiss,
        title = "Choose a channel: ${game.title}",
        subtitle = subtitle,
        width = 680.dp
    ) {
        val options = watch.iptvOptions
        val addon = watch.addonMatch
        val nothingFound = !watch.searchingIptv && options.isEmpty() &&
            !watch.searchingAddons && addon == null

        LaunchedEffect(watch.searchingIptv, options.size, addon) {
            if (options.isNotEmpty() || addon != null) runCatching { firstRow.requestFocus() }
        }

        Column(
            modifier = Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when {
                !iptvConnected -> {
                    DialogNote("Connect your IPTV subscription to see the channels showing this game.")
                    Button(onClick = onConnectIptv, modifier = Modifier.focusRequester(firstRow)) {
                        Text("Connect my IPTV")
                    }
                }
                watch.searchingIptv -> DialogNote("Finding the channels showing this game…")
                options.isEmpty() && !nothingFound -> Unit
                options.isEmpty() -> DialogNote("No channel in your lineup is showing this game right now.")
                else -> options.forEachIndexed { index, option ->
                    ChannelRow(
                        option = option,
                        onClick = { onPlayIptv(option) },
                        modifier = if (index == 0) Modifier.focusRequester(firstRow) else Modifier
                    )
                }
            }

            // Extra sources from Stremio addons, only when one actually has this game.
            if (addon != null) {
                ChannelRow(
                    title = "More sources: ${addon.itemName}",
                    detail = "From your addon ${addon.addonName}",
                    logo = null,
                    badge = "Addon",
                    badgeColor = SportsAccent.ALL,
                    onClick = { onOpenAddon(addon) },
                    modifier = if (options.isEmpty() && iptvConnected) Modifier.focusRequester(firstRow) else Modifier
                )
            }

            if (nothingFound && iptvConnected) {
                game.detailsUrl?.let { url ->
                    Button(onClick = { onOpenGamePage(url) }, modifier = Modifier.focusRequester(firstRow)) {
                        Text("Open game page")
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelRow(option: IptvOption, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val detail = when {
        option.nowPlaying != null -> "Now: ${option.nowPlaying}"
        option.reason == MatchReason.GAME_NAME -> "Game channel"
        option.network != null -> "Official broadcaster (${option.network})"
        else -> option.category.orEmpty()
    }
    val (badge, color) = when (option.reason) {
        MatchReason.GAME_NAME -> "Game channel" to Color(0xFF2E7D32)
        MatchReason.GUIDE -> "On now" to Color(0xFFE53935)
        MatchReason.BROADCASTER -> (option.network ?: "Broadcaster") to Color(0xFF1E5BC6)
    }
    ChannelRow(
        title = option.channelName,
        detail = detail,
        logo = option.logo,
        badge = if (option.usual) "Your usual" else badge,
        badgeColor = if (option.usual) Color(0xFFFFB300) else color,
        onClick = onClick,
        modifier = modifier
    )
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ChannelRow(
    title: String,
    detail: String,
    logo: String?,
    badge: String,
    badgeColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(12.dp)
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = NuvioTheme.colors.BackgroundCard,
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color(0xFF111111)
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(width = 64.dp, height = 40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF1C1C22)),
                contentAlignment = Alignment.Center
            ) {
                if (logo != null) {
                    AsyncImage(
                        model = logo,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().padding(4.dp)
                    )
                } else {
                    Text("TV", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (detail.isNotBlank()) {
                    Text(detail, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.width(10.dp))
            Pill(text = badge, background = badgeColor)
        }
    }
}

@Composable
private fun DialogNote(text: String) {
    Text(text = text, color = NuvioTheme.colors.TextPrimary, fontSize = 15.sp)
}

// ---------------------------------------------------------------------------
// IPTV login dialog
// ---------------------------------------------------------------------------

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun IptvLoginDialog(
    saved: XtreamLogin?,
    loggedIn: Boolean,
    busy: Boolean,
    status: String?,
    onLogin: (String, String, String) -> Unit,
    onLogout: () -> Unit,
    onDismiss: () -> Unit
) {
    var server by remember { mutableStateOf(saved?.server.orEmpty()) }
    var username by remember { mutableStateOf(saved?.username.orEmpty()) }
    var password by remember { mutableStateOf(saved?.password.orEmpty()) }

    NuvioDialog(
        onDismiss = onDismiss,
        title = "My IPTV subscription",
        subtitle = "Enter the Xtream Codes login your provider gave you.",
        width = 620.dp
    ) {
        TvTextField("Server URL", server, { server = it }, KeyboardType.Uri)
        TvTextField("Username", username, { username = it }, KeyboardType.Text)
        TvTextField("Password", password, { password = it }, KeyboardType.Password, isPassword = true)

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = { onLogin(server, username, password) },
                enabled = !busy && server.isNotBlank() && username.isNotBlank() && password.isNotBlank()
            ) { Text(if (busy) "Checking…" else "Log in") }

            if (loggedIn) {
                Button(onClick = {
                    onLogout(); server = ""; username = ""; password = ""
                }) { Text("Log out") }
            }
            Button(onClick = onDismiss) { Text("Close") }
        }
        status?.let { DialogNote(it) }
    }
}

/**
 * D-pad friendly text field: OK opens the on-screen keyboard, Done (or Back) closes it,
 * and left/right keep moving between controls instead of the text cursor.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    keyboardType: KeyboardType,
    isPassword: Boolean = false
) {
    val fieldRequester = remember { FocusRequester() }
    val surfaceRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var editing by remember { mutableStateOf(false) }

    LaunchedEffect(editing) {
        if (editing) {
            runCatching { fieldRequester.requestFocus() }
            keyboard?.show()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, color = NuvioTheme.colors.TextSecondary, fontSize = 13.sp)
        Surface(
            onClick = { editing = true },
            modifier = Modifier.fillMaxWidth().focusRequester(surfaceRequester),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = NuvioTheme.colors.BackgroundCard,
                focusedContainerColor = NuvioTheme.colors.FocusBackground
            ),
            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f)
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                enabled = editing,
                singleLine = true,
                textStyle = TextStyle(color = NuvioTheme.colors.TextPrimary, fontSize = 17.sp),
                cursorBrush = SolidColor(NuvioTheme.colors.TextPrimary),
                visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = {
                    keyboard?.hide()
                    editing = false
                    runCatching { surfaceRequester.requestFocus() }
                }),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp)
                    .focusRequester(fieldRequester)
                    .onFocusChanged { if (!it.isFocused && editing) editing = false },
                decorationBox = { inner ->
                    Box {
                        if (value.isEmpty() && !editing) {
                            Text("Press OK to type", color = NuvioTheme.colors.TextSecondary, fontSize = 17.sp)
                        }
                        inner()
                    }
                }
            )
        }
    }
}

// ---------------------------------------------------------------------------

private fun Context.openUrl(url: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(this, "No app on this TV can open that link.", Toast.LENGTH_SHORT).show()
    }
}
