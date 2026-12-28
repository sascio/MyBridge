package com.nuvio.app.features.livetv.multiview

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.nuvio.app.features.player.PlayerAudioFocus

@Composable
internal actual fun rememberMultiviewCanPlayAudio(): Boolean {
    val context = LocalContext.current
    var permitted by remember { mutableStateOf(true) }
    DisposableEffect(context) {
        val focus = PlayerAudioFocus(context, playWhenReady = { permitted }, pause = { permitted = false }, resume = { permitted = true })
        focus.request()
        onDispose { focus.abandon() }
    }
    return permitted
}
