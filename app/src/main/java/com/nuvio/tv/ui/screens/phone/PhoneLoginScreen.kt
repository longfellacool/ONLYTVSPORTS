package com.nuvio.tv.ui.screens.phone

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.R
import com.nuvio.tv.livetv.data.LiveTvRepository
import com.nuvio.tv.livetv.ondemand.OnDemandRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

private val Black = Color(0xFF080808)
private val Panel = Color(0xFF141414)
private val Yellow = Color(0xFFFFCC00)
private val YellowDeep = Color(0xFFFFB000)
private val TextMain = Color(0xFFF5F5F5)
private val TextSoft = Color(0xFFB8B8B8)
private val ErrorRed = Color(0xFFFF6B5E)

/** A yellow ring while a button has the TV remote's highlight. */
@Composable
private fun Modifier.focusRing(shape: androidx.compose.ui.graphics.Shape): Modifier {
    var focused by androidx.compose.runtime.remember { mutableStateOf(false) }
    return this
        .onFocusChanged { focused = it.isFocused }
        .border(if (focused) 3.dp else 0.dp, if (focused) Color.White else Color.Transparent, shape)
}

data class PhoneLoginState(
    val checking: Boolean = false,
    val error: String? = null
)

/** Game Finder (phone and TV): the Xtream Codes login on the first page. */
@HiltViewModel
class PhoneLoginViewModel @Inject constructor(
    private val repository: LiveTvRepository,
    private val onDemand: OnDemandRepository
) : ViewModel() {

    private val _state = MutableStateFlow(PhoneLoginState())
    val state: StateFlow<PhoneLoginState> = _state

    fun logIn(server: String, username: String, password: String, onLoggedIn: () -> Unit) {
        if (_state.value.checking) return
        _state.value = PhoneLoginState(checking = true)
        viewModelScope.launch {
            val problem = runCatching { repository.checkXtreamLogin(server, username, password) }
                .getOrElse { it.message ?: "Couldn't log in. Try again." }
            if (problem != null) {
                _state.value = PhoneLoginState(error = problem)
                return@launch
            }
            runCatching {
                val host = runCatching { java.net.URI(com.nuvio.tv.livetv.model.PlaylistSource.cleanXtreamServer(server)).host }
                    .getOrNull().orEmpty()
                repository.addXtream(
                    name = if (com.nuvio.tv.BuildConfig.XTREAM_SERVER.isNotBlank()) "GAME FINDER + TV" else host.ifBlank { "My TV" },
                    server = server,
                    username = username,
                    password = password
                )
                onDemand.refreshSoon()
            }.onFailure {
                _state.value = PhoneLoginState(error = it.message ?: "Couldn't save your login. Try again.")
                return@launch
            }
            _state.value = PhoneLoginState()
            onLoggedIn()
        }
    }

    fun clearError() {
        if (_state.value.error != null) _state.value = _state.value.copy(error = null)
    }
}

/**
 * Game Finder phone app first page: welcome, with the Xtream Codes login ("Login here") on the
 * same page. Logging in (or skipping) goes on to the app.
 */
@Composable
fun PhoneLoginScreen(
    onDone: () -> Unit,
    viewModel: PhoneLoginViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsState()
    // The built-in server (BuildConfig.XTREAM_SERVER): then only a username and password are asked.
    val builtInServer = com.nuvio.tv.BuildConfig.XTREAM_SERVER
    var server by rememberSaveable { mutableStateOf(builtInServer) }
    var username by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var showPassword by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val firstField = androidx.compose.runtime.remember { FocusRequester() }
    if (!com.nuvio.tv.BuildConfig.IS_PHONE_BUILD) {
        // TV: start with the remote's highlight on the first box.
        androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { firstField.requestFocus() } }
    }
    val canSubmit = server.isNotBlank() && username.isNotBlank() && password.isNotBlank() && !state.checking

    fun submit() {
        if (!canSubmit) return
        keyboard?.hide()
        focus.clearFocus()
        viewModel.logIn(server, username, password, onDone)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.horizontalGradient(listOf(Black, Color(0xFF15120A), Black)))
            .imePadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 40.dp, vertical = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(40.dp)
        ) {
            // Welcome side
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.Center
            ) {
                Image(
                    painter = painterResource(R.drawable.app_logo_mark),
                    contentDescription = null,
                    modifier = Modifier.size(84.dp)
                )
                Spacer(Modifier.height(18.dp))
                Text(
                    "Welcome to",
                    color = TextSoft,
                    fontSize = 20.sp
                )
                Text(
                    "GAME FINDER + TV",
                    color = Yellow,
                    fontSize = 36.sp,
                    fontWeight = FontWeight.ExtraBold,
                    lineHeight = 40.sp
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    "Every game, every channel, in one place. Log in with your TV provider's details to watch live channels, then find today's games.",
                    color = TextSoft,
                    fontSize = 16.sp,
                    lineHeight = 23.sp
                )
            }

            // Login side
            Column(
                modifier = Modifier
                    .weight(1f)
                    .background(Panel, RoundedCornerShape(22.dp))
                    .border(1.dp, Yellow.copy(alpha = 0.35f), RoundedCornerShape(22.dp))
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 26.dp, vertical = 22.dp)
            ) {
                Text(
                    "Login here",
                    color = Yellow,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    if (builtInServer.isNotBlank()) "Enter the username and password you were given."
                    else "Use the Xtream Codes login from your provider.",
                    color = TextSoft,
                    fontSize = 14.sp
                )
                Spacer(Modifier.height(14.dp))

                if (builtInServer.isBlank()) {
                    LoginField(
                        value = server,
                        onValueChange = { server = it; viewModel.clearError() },
                        label = "Server URL",
                        placeholder = "http://example.com:8080",
                        keyboardType = KeyboardType.Uri,
                        onNext = { focus.moveFocus(FocusDirection.Down) }
                    )
                    Spacer(Modifier.height(10.dp))
                }
                LoginField(
                    modifier = Modifier.focusRequester(firstField),
                    value = username,
                    onValueChange = { username = it; viewModel.clearError() },
                    label = "Username",
                    keyboardType = KeyboardType.Text,
                    onNext = { focus.moveFocus(FocusDirection.Down) }
                )
                Spacer(Modifier.height(10.dp))
                LoginField(
                    value = password,
                    onValueChange = { password = it; viewModel.clearError() },
                    label = "Password",
                    keyboardType = KeyboardType.Password,
                    isLast = true,
                    onNext = { submit() },
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    trailing = {
                        IconButton(onClick = { showPassword = !showPassword }) {
                            Icon(
                                if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = if (showPassword) "Hide password" else "Show password",
                                tint = TextSoft
                            )
                        }
                    }
                )

                state.error?.let {
                    Spacer(Modifier.height(10.dp))
                    Text(it, color = ErrorRed, fontSize = 14.sp, lineHeight = 19.sp)
                }

                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = { submit() },
                    enabled = canSubmit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .focusRing(RoundedCornerShape(26.dp)),
                    shape = RoundedCornerShape(26.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Yellow,
                        contentColor = Black,
                        disabledContainerColor = YellowDeep.copy(alpha = 0.35f),
                        disabledContentColor = Black.copy(alpha = 0.6f)
                    )
                ) {
                    if (state.checking) {
                        CircularProgressIndicator(
                            color = Black,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Text("Checking your login…", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    } else {
                        Text("Log in", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(6.dp))
                TextButton(
                    onClick = onDone,
                    enabled = !state.checking,
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .focusRing(RoundedCornerShape(20.dp))
                ) {
                    Text("Skip for now", color = TextSoft, fontSize = 15.sp)
                }
            }
        }
    }
}

@Composable
private fun LoginField(
    value: String,
    modifier: Modifier = Modifier,
    onValueChange: (String) -> Unit,
    label: String,
    keyboardType: KeyboardType,
    onNext: () -> Unit,
    placeholder: String? = null,
    isLast: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailing: (@Composable () -> Unit)? = null
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it, color = TextSoft.copy(alpha = 0.6f)) } },
        singleLine = true,
        visualTransformation = visualTransformation,
        trailingIcon = trailing,
        keyboardOptions = KeyboardOptions(
            keyboardType = keyboardType,
            imeAction = if (isLast) ImeAction.Go else ImeAction.Next,
            autoCorrectEnabled = false
        ),
        keyboardActions = KeyboardActions(onNext = { onNext() }, onGo = { onNext() }),
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = TextMain,
            unfocusedTextColor = TextMain,
            focusedBorderColor = Yellow,
            unfocusedBorderColor = Color(0xFF3A3A3A),
            focusedLabelColor = Yellow,
            unfocusedLabelColor = TextSoft,
            cursorColor = Yellow,
            focusedContainerColor = Color(0xFF0E0E0E),
            unfocusedContainerColor = Color(0xFF0E0E0E)
        ),
        modifier = modifier.fillMaxWidth()
    )
}
