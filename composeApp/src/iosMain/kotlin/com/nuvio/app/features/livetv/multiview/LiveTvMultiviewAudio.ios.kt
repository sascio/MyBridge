package com.nuvio.app.features.livetv.multiview

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import kotlinx.cinterop.ExperimentalForeignApi
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayback

@OptIn(ExperimentalForeignApi::class)
@Composable
internal actual fun rememberMultiviewCanPlayAudio(): Boolean {
    DisposableEffect(Unit) {
        val session = AVAudioSession.sharedInstance()
        session.setCategory(AVAudioSessionCategoryPlayback, error = null)
        session.setActive(true, error = null)
        // Do not deactivate the process-wide session while a full-screen player
        // may be taking ownership during the navigation transition.
        onDispose { }
    }
    return true
}
