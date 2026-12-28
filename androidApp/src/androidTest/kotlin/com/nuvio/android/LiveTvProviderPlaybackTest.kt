package com.nuvio.android

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.app.MainActivity
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.livetv.LiveTvChannel
import com.nuvio.app.features.livetv.LiveTvRepository
import com.nuvio.app.features.livetv.LiveTvScreen
import com.nuvio.app.features.player.PlatformPlayerSurface
import com.nuvio.app.features.player.PlayerPlaybackSnapshot
import kotlinx.coroutines.launch
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Runs only when an operator supplies a public provider address to the emulator workflow. */
@RunWith(AndroidJUnit4::class)
class LiveTvProviderPlaybackTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun publicPlaylistImportsAndPlaysInTheRealAppSurface() {
        val url = InstrumentationRegistry.getArguments().getString("liveTvPublicPlaylist")
        org.junit.Assume.assumeTrue("An operator must supply a public playlist address", !url.isNullOrBlank())
        val playlistUrl = requireNotNull(url)
        val label = "External playlist verification"
        var selected by mutableStateOf<LiveTvChannel?>(null)
        var snapshot by mutableStateOf(PlayerPlaybackSnapshot())
        var playbackFailed by mutableStateOf(false)
        fun imported() = LiveTvRepository.uiState.value.channels.filter { it.playlistName == label }
        try {
            compose.runOnUiThread {
                LiveTvRepository.addPlaylistUrl(label, playlistUrl)
                compose.activity.setContent {
                    NuvioTheme {
                        val channel = selected
                        if (channel == null) {
                            val scope = rememberCoroutineScope()
                            LiveTvScreen(onChannelClick = { picked ->
                                scope.launch {
                                    val prepared = LiveTvRepository.prepareForPlayback(picked)
                                    if (prepared.streamUrl.isBlank()) playbackFailed = true else selected = prepared
                                }
                            })
                        } else {
                            PlatformPlayerSurface(channel.streamUrl, sourceHeaders = channel.headers, streamType = channel.streamType,
                                modifier = Modifier.fillMaxSize(), liveStream = true, playbackDrm = channel.drm, onControllerReady = {},
                                onSnapshot = { snapshot = it }, onError = { playbackFailed = it != null })
                        }
                    }
                }
            }
            val loaded = runCatching {
                compose.waitUntil(110_000) {
                    val state = LiveTvRepository.uiState.value
                    imported().isNotEmpty() || (!state.isLoading && state.errorMessage != null)
                }
            }.isSuccess
            val channels = imported()
            val error = LiveTvRepository.uiState.value.errorMessage.orEmpty().lowercase()
            val kind = when {
                !loaded -> "timeout"
                "ssl" in error || "tls" in error || "certificate" in error || "handshake" in error -> "TLS"
                "resolve" in error || "unknownhost" in error -> "DNS"
                "http 403" in error || "http 401" in error -> "HTTP access refused"
                "a web page" in error -> "HTML instead of playlist"
                else -> "no playable channel list returned"
            }
            assertTrue("Provider import did not return channels: $kind", channels.isNotEmpty())
            // Try several displayed channels: one dead stream should not invalidate a working catalogue.
            var attempted = 0
            for (channel in channels.distinctBy { it.name }.take(16)) {
                val clicked = runCatching {
                    compose.onNodeWithContentDescription("Search channels").performClick()
                    compose.onNode(hasSetTextAction()).performTextReplacement(channel.name)
                    compose.onNodeWithText(channel.name).performScrollTo().performClick()
                }.isSuccess
                if (!clicked) {
                    runCatching { compose.onNodeWithContentDescription("Search channels").performClick() }
                    continue
                }
                attempted++
                runCatching { compose.waitUntil(23_000) {
                    compose.runOnIdle { playbackFailed || (snapshot.videoWidth > 0 && snapshot.positionMs > 500L) }
                } }
                if (compose.runOnIdle { snapshot.videoWidth > 0 && snapshot.positionMs > 500L && !playbackFailed }) return
                val openedPlayer = compose.runOnUiThread {
                    val opened = selected != null
                    selected = null; snapshot = PlayerPlaybackSnapshot(); playbackFailed = false
                    opened
                }
                if (!openedPlayer) compose.onNodeWithContentDescription("Search channels").performClick()
                if (attempted >= 4) break
            }
            throw AssertionError(if (attempted == 0) "Imported channels were not available in the Live TV UI"
                else "Imported channels appeared, but no tested stream decoded video")
        } finally {
            compose.runOnUiThread {
                LiveTvRepository.uiState.value.playlists.firstOrNull { it.name == label }?.let { LiveTvRepository.removePlaylist(it.id) }
            }
        }
    }
}
