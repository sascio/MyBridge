package com.nuvio.app.features.livetv.multiview

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import kotlinx.cinterop.ExperimentalForeignApi
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayback
// setActive:error: is declared in the AVAudioSession (Activation) Objective-C
// category, so Kotlin/Native imports it as a package-level extension rather
// than a member; setCategory:error: is on the main interface and needs no
// import. Without this import `session.setActive(...)` is unresolved.
import platform.AVFAudio.setActive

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
