package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

interface PlayerGestureController {
    fun currentBrightness(): Float?
    fun setBrightness(level: Float): Float?
    fun currentVolume(): PlayerAudioLevel?
    fun setVolume(level: Float): PlayerAudioLevel?
}

data class PlayerAudioLevel(
    val fraction: Float,
    val isMuted: Boolean,
)

object PlayerOrientationPreference {
    private val _portrait = MutableStateFlow(false)
    val portrait: StateFlow<Boolean> = _portrait.asStateFlow()

    fun toggle() {
        _portrait.value = !_portrait.value
    }

    internal fun reset() {
        _portrait.value = false
    }
}

@Composable
expect fun LockPlayerToLandscape()

@Composable
expect fun rememberPlayerOrientationToggleSupported(): Boolean

@Composable
expect fun FullscreenPlayerDialog(
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
)

@Composable
expect fun HidePlayerSystemBars()

@Composable
expect fun EnterImmersivePlayerMode(keepScreenAwake: Boolean)

@Composable
expect fun ManagePlayerPictureInPicture(
    isPlaying: Boolean,
    videoSize: IntSize,
)

@Composable
expect fun rememberIsInPictureInPicture(): Boolean

/**
 * Key of the output media audio plays on (speaker, wired or Bluetooth headphones…), updated when
 * the output changes. Null while [enabled] is false or when the platform cannot tell.
 */
@Composable
internal expect fun rememberAudioOutputKey(enabled: Boolean): String?

@Composable
fun rememberPlayerGestureController(
    touchGesturesEnabled: Boolean,
    rememberBrightness: Boolean,
): PlayerGestureController? {
    val controller = rememberPlatformPlayerGestureController() ?: return null
    if (touchGesturesEnabled && rememberBrightness) {
        DisposableEffect(controller) {
            PlayerSettingsStorage.loadPlaybackBrightness()
                ?.takeIf { it in 0f..1f }
                ?.let(controller::setBrightness)
            onDispose {}
        }
    }
    return remember(controller, rememberBrightness) {
        object : PlayerGestureController by controller {
            override fun setBrightness(level: Float): Float? {
                if (!level.isFinite()) return null
                return controller.setBrightness(level.coerceIn(0f, 1f))?.also {
                    if (rememberBrightness) PlayerSettingsStorage.savePlaybackBrightness(it)
                }
            }
        }
    }
}

@Composable
internal expect fun rememberPlatformPlayerGestureController(): PlayerGestureController?

/**
 * Ask the display to refresh at [framesPerSecond] for as long as this is in the composition,
 * and restore the user's own display mode when it leaves.
 *
 * A negative or non-finite rate means "no opinion" and does nothing, so a player that has not
 * measured anything yet never disturbs the screen. Platforms that cannot change the refresh
 * rate (iOS simulators, most phones) implement this as a no-op rather than pretending.
 *
 * The switch is best-effort by design: an HDMI renegotiation blanks the screen and can be
 * refused, so failing to switch is not an error worth surfacing to the viewer.
 */
@Composable
internal expect fun ApplyDisplayRefreshRate(framesPerSecond: Float)

/**
 * Apply [framesPerSecond] to the display, polling the engine for a measured rate when none was
 * supplied.
 *
 * Live channels report no usable frame rate in their metadata, so the only trustworthy source
 * is the engine's own measurement - but that costs a call into the player, so it is only asked
 * for while a rate is actually wanted. A negative [framesPerSecond] means "no opinion": the
 * screen is left alone and nothing is polled.
 */
@Composable
internal fun ControlledDisplayRefreshRate(
    framesPerSecond: Float,
    measure: (suspend () -> Float?)? = null,
) {
    var measured by remember { mutableStateOf(-1f) }
    val wanted = framesPerSecond.isFinite() && framesPerSecond > 0f
    // Callers build the probe inline, so it is a new instance on every recomposition.
    // Keying the effect on it would restart the probe on each pass - and since the probe
    // writes state, that restarts itself forever. Keep the latest one instead of keying.
    val currentMeasure by rememberUpdatedState(measure)
    // Both the effect and the state write live inside it: a composable may not be called
    // from a branch, and state must not be written during composition.
    LaunchedEffect(framesPerSecond, wanted) {
        measured = if (wanted) {
            currentMeasure?.invoke()?.takeIf { it.isFinite() && it > 0f } ?: -1f
        } else {
            -1f
        }
    }
    ApplyDisplayRefreshRate(if (measured > 0f) measured else framesPerSecond)
}
