package com.nuvio.tv.ui.screens.sports

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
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
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Card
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
                    Button(
                        onClick = { viewModel.selectSport(sport) },
                        colors = chipColors(selected),
                        modifier = if (sport == null) Modifier.focusRequester(firstFocus) else Modifier
                    ) { Text(sport?.label ?: "All") }
                }
            }
        }

        when {
            state.isLoading && state.games.isEmpty() -> item { Note("Loading scores…") }
            state.error != null && state.games.isEmpty() -> item { Note("Couldn't load scores. Trying again shortly.") }
            else -> {
                item {
                    GameRow(
                        title = "Live Now",
                        games = state.liveNow,
                        emptyText = "Nothing live right now",
                        isFavorite = { state.isFavorite(it) },
                        onOpen = viewModel::openWatch,
                        onToggleFavorite = viewModel::toggleFavorite
                    )
                }
                if (state.myTeams.isNotEmpty()) item {
                    GameRow(
                        title = "My Teams",
                        games = state.myTeams,
                        emptyText = "",
                        isFavorite = { state.isFavorite(it) },
                        onOpen = viewModel::openWatch,
                        onToggleFavorite = viewModel::toggleFavorite
                    )
                }
                item {
                    GameRow(
                        title = "Coming Up",
                        games = state.schedule,
                        emptyText = "No upcoming games",
                        isFavorite = { state.isFavorite(it) },
                        onOpen = viewModel::openWatch,
                        onToggleFavorite = viewModel::toggleFavorite
                    )
                }
                if (state.finals.isNotEmpty()) item {
                    GameRow(
                        title = "Final Scores",
                        games = state.finals,
                        emptyText = "",
                        isFavorite = { state.isFavorite(it) },
                        onOpen = viewModel::openWatch,
                        onToggleFavorite = viewModel::toggleFavorite
                    )
                }
            }
        }

        item {
            Section("Highlights") {
                if (state.visibleHighlights.isEmpty()) {
                    Note("No highlights yet")
                } else {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 48.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        items(state.visibleHighlights, key = { it.videoId }) { h ->
                            HighlightCard(h) { context.openUrl(h.watchUrl) }
                        }
                    }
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
                viewModel.closeWatch()
                onPlayUrl(option.url, watch.game.title, option.channelName)
            },
            onOpenAddon = { match ->
                viewModel.closeWatch()
                onOpenAddonStreams(match.videoId, match.contentType, watch.game.title)
            },
            onOpenGamePage = { url -> context.openUrl(url) }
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
private fun Section(title: String, content: @Composable () -> Unit) {
    Column {
        Text(
            text = title,
            color = NuvioTheme.colors.TextPrimary,
            fontSize = 22.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 48.dp, bottom = 12.dp)
        )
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
    games: List<GameCard>,
    emptyText: String,
    isFavorite: (GameCard) -> Boolean,
    onOpen: (GameCard) -> Unit,
    onToggleFavorite: (GameCard) -> Unit
) {
    Section(title) {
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
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Card(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = Modifier.width(280.dp)
    ) {
        Column(
            modifier = Modifier
                .background(NuvioTheme.colors.BackgroundCard)
                .padding(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (game.state == GameState.LIVE) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(Color(0xFFE53935)))
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    text = buildString {
                        if (game.state == GameState.LIVE) append("LIVE · ")
                        append(game.sport.label)
                        if (favorite) append(" · ★")
                    },
                    color = NuvioTheme.colors.TextSecondary,
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = game.statusText,
                    color = NuvioTheme.colors.TextSecondary,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(12.dp))
            if (game.away.isNotBlank()) ScoreLine(game.away, game.awayScore)
            ScoreLine(game.home, game.homeScore)
        }
    }
}

@Composable
private fun ScoreLine(name: String, score: String?) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = name,
            color = NuvioTheme.colors.TextPrimary,
            fontSize = 17.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = score.orEmpty(),
            color = NuvioTheme.colors.TextPrimary,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun HighlightCard(h: Highlight, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.width(320.dp)) {
        Column(Modifier.background(NuvioTheme.colors.BackgroundCard)) {
            AsyncImage(
                model = h.thumbnailUrl,
                contentDescription = h.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f)
            )
            Column(Modifier.padding(12.dp)) {
                Text(
                    text = h.title,
                    color = NuvioTheme.colors.TextPrimary,
                    fontSize = 15.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${h.sport.label} · ${h.channel}",
                    color = NuvioTheme.colors.TextSecondary,
                    fontSize = 13.sp
                )
            }
        }
    }
}

@Composable
private fun chipColors(selected: Boolean) = ButtonDefaults.colors(
    containerColor = if (selected) NuvioTheme.colors.FocusBackground else NuvioTheme.colors.BackgroundCard,
    contentColor = NuvioTheme.colors.TextPrimary
)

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
    onOpenGamePage: (String) -> Unit
) {
    val game = watch.game
    NuvioDialog(
        onDismiss = onDismiss,
        title = game.title,
        subtitle = "${game.sport.label} · ${game.statusText}",
        width = 620.dp
    ) {
        Column(
            modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // IPTV channels
            Text("My IPTV", color = NuvioTheme.colors.TextSecondary, fontSize = 14.sp)
            when {
                !iptvConnected -> DialogNote("Not connected. Use \"Connect my IPTV\" at the top of Sports.")
                watch.searchingIptv -> DialogNote("Looking through your channels…")
                watch.iptvOptions.isEmpty() -> DialogNote("No channel found for this game.")
                else -> watch.iptvOptions.forEach { option ->
                    Button(onClick = { onPlayIptv(option) }, modifier = Modifier.fillMaxWidth()) {
                        Column {
                            Text(option.channelName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            option.category?.let { Text(it, fontSize = 12.sp) }
                        }
                    }
                }
            }

            Spacer(Modifier.height(6.dp))

            // Stremio addons
            Text("My addons", color = NuvioTheme.colors.TextSecondary, fontSize = 14.sp)
            val match = watch.addonMatch
            when {
                watch.searchingAddons -> DialogNote("Searching your addons…")
                match == null -> DialogNote("None of your addons list this game.")
                else -> Button(onClick = { onOpenAddon(match) }, modifier = Modifier.fillMaxWidth()) {
                    Column {
                        Text("Find streams: ${match.itemName}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("from ${match.addonName}", fontSize = 12.sp)
                    }
                }
            }

            game.detailsUrl?.let { url ->
                Spacer(Modifier.height(6.dp))
                Button(onClick = { onOpenGamePage(url) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Open game page")
                }
            }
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
