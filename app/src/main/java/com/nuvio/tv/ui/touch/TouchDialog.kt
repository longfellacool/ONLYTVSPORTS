package com.nuvio.tv.ui.touch

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider

/**
 * The Compose Dialog, plus touch support in the Game Finder phone/tablet app
 * (see [TouchTapAdapter]). The same as androidx.compose.ui.window.Dialog in the TV app.
 */
@Composable
fun Dialog(
    onDismissRequest: () -> Unit,
    properties: DialogProperties = DialogProperties(),
    content: @Composable () -> Unit
) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismissRequest, properties = properties) {
        if (TouchTapAdapter.enabled) {
            val view = LocalView.current
            DisposableEffect(view) {
                (view.parent as? DialogWindowProvider)?.window?.let(TouchTapAdapter::install)
                onDispose { }
            }
        }
        content()
    }
}
