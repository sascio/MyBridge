package com.nuvio.android

import android.graphics.Bitmap
import android.content.ContentValues
import android.provider.MediaStore
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.app.MainActivity
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.livetv.LiveTvChannel
import com.nuvio.app.features.livetv.LiveTvRepository
import com.nuvio.app.features.livetv.LiveTvScreen
import com.nuvio.app.features.livetv.LiveTvSportsRepository
import com.nuvio.app.features.livetv.sports.LiveTvSportsScreen
import com.nuvio.app.features.player.AndroidPlaybackEngine
import com.nuvio.app.features.player.PlatformPlayerSurface
import com.nuvio.app.features.player.PlayerPlaybackSnapshot
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/** Controlled fixture: exercises the real repository, Compose channel list, and player surface. */
@RunWith(AndroidJUnit4::class)
class LiveTvFixturePlaybackTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun playlistLoadsAndTwoChannelsPlayInTheRealPlayerSurface() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val video = instrumentation.context.assets.open("subtitles/video.mp4").use { it.readBytes() }
        FixtureServer(video).use { server ->
            var selected by mutableStateOf<LiveTvChannel?>(null)
            var snapshot = PlayerPlaybackSnapshot()
            var playbackError: String? = null
            val playlistUrl = "http://127.0.0.1:${server.port}/list.m3u?fixture=1"
            try {
                compose.runOnUiThread {
                    LiveTvRepository.addPlaylistUrl(name = "Fixture", url = playlistUrl)
                    compose.activity.setContent {
                        NuvioTheme {
                            val channel = selected
                            if (channel == null) {
                                LiveTvScreen(onChannelClick = { selected = it })
                            } else {
                                PlatformPlayerSurface(
                                    sourceUrl = channel.streamUrl,
                                    sourceHeaders = channel.headers,
                                    modifier = Modifier.fillMaxSize(),
                                    playbackEngine = AndroidPlaybackEngine.ExoPlayer,
                                    liveStream = true,
                                    onControllerReady = {},
                                    onSnapshot = { snapshot = it },
                                    onError = { playbackError = it },
                                )
                            }
                        }
                    }
                }
                compose.waitUntil(60_000) {
                    LiveTvRepository.uiState.value.channels.count { it.playlistName == "Fixture" } == 2
                }
                compose.onNodeWithText("Fixture News").assertIsDisplayed()
                compose.onNodeWithText("Fixture Sport").assertIsDisplayed()
                screenshot("channels.png")

                fun play(name: String, path: String, capture: String) {
                    compose.runOnUiThread { snapshot = PlayerPlaybackSnapshot(); playbackError = null }
                    compose.onNodeWithText(name).performClick()
                    compose.waitUntil(40_000) {
                        path in server.requests && compose.runOnIdle { snapshot.videoWidth > 0 && snapshot.positionMs > 500 }
                    }
                    compose.runOnIdle { assertNull(playbackError) }
                    screenshot(capture)
                }
                play("Fixture News", "/news.mp4", "player-news.png")
                compose.runOnUiThread { selected = null }
                compose.onNodeWithText("Fixture Sport").assertIsDisplayed()
                play("Fixture Sport", "/sport.mp4", "player-sport.png")
            } finally {
                compose.runOnUiThread {
                    selected = null
                    LiveTvRepository.uiState.value.playlists
                        .firstOrNull { it.source == playlistUrl }
                        ?.let { LiveTvRepository.removePlaylist(it.id) }
                }
            }
        }
    }

    @Test
    fun sportsSettingsUpdateTheRealSportsRepository() {
        compose.runOnUiThread { LiveTvSportsRepository.refreshIfStale() }
        val original = LiveTvSportsRepository.settings.value
        try {
            compose.runOnUiThread {
                compose.activity.setContent { NuvioTheme { LiveTvSportsScreen(onWatchChannel = {}, onBack = {}) } }
            }
            compose.onNodeWithContentDescription("Sports settings").performClick()
            compose.onNodeWithText("Sports settings").assertIsDisplayed()
            screenshot("sports-settings.png")
            compose.onNodeWithContentDescription("Hide scores on event cards").performClick()
            compose.runOnIdle { org.junit.Assert.assertEquals(!original.hideScores, LiveTvSportsRepository.settings.value.hideScores) }
        } finally {
            compose.runOnUiThread { LiveTvSportsRepository.updateSettings { original } }
        }
    }

    private fun screenshot(name: String) {
        compose.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        // Gradle uninstalls the tested package before the shell can pull evidence,
        // deleting app-specific external files. MediaStore images survive uninstall.
        val resolver = instrumentation.targetContext.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/StreamBridgeLiveTvFixture")
        }
        val uri = checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        try {
            checkNotNull(resolver.openOutputStream(uri)).use { stream ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
            }
        } finally {
            bitmap.recycle()
        }
    }

    private class FixtureServer(private val video: ByteArray) : AutoCloseable {
        private val socket = ServerSocket(0)
        private val running = AtomicBoolean(true)
        val port: Int get() = socket.localPort
        val requests: MutableSet<String> = ConcurrentHashMap.newKeySet()
        private val listener = thread(name = "live-tv-fixture-server") {
            while (running.get()) {
                val connection = try { socket.accept() } catch (_: Exception) { break }
                thread { runCatching { respond(connection) } }
            }
        }

        private fun respond(connection: Socket) = connection.use { client ->
            val input = client.getInputStream().bufferedReader()
            val request = input.readLine() ?: return@use
            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = input.readLine() ?: break
                if (line.isBlank()) break
                headers[line.substringBefore(':').trim().lowercase()] = line.substringAfter(':', "").trim()
            }
            val path = request.split(' ').getOrNull(1).orEmpty().substringBefore('?')
            requests.add(path)
            val body = when (path) {
                "/list.m3u" -> ("#EXTM3U\n" +
                    "#EXTINF:-1 group-title=\"News\",Fixture News\n/news.mp4\n" +
                    "#EXTINF:-1 group-title=\"Sport\",Fixture Sport\n/sport.mp4\n").encodeToByteArray()
                "/news.mp4", "/sport.mp4" -> video
                else -> ByteArray(0)
            }
            val rangeStart = headers["range"]?.substringAfter("bytes=", "")?.substringBefore('-')?.toIntOrNull()
                ?.takeIf { it in body.indices }
            val start = rangeStart ?: 0
            val status = if (body.isEmpty()) "404 Not Found" else if (rangeStart != null) "206 Partial Content" else "200 OK"
            val output = client.getOutputStream()
            val range = if (rangeStart != null) "Content-Range: bytes $start-${body.lastIndex}/${body.size}\r\n" else ""
            val contentType = if (path.endsWith(".m3u")) "audio/x-mpegurl" else "video/mp4"
            output.write(("HTTP/1.1 $status\r\nContent-Type: $contentType\r\nContent-Length: ${body.size - start}\r\n" +
                "Accept-Ranges: bytes\r\n${range}Connection: close\r\n\r\n").encodeToByteArray())
            output.write(body, start, body.size - start)
            output.flush()
        }

        override fun close() {
            running.set(false)
            socket.close()
            listener.join(5_000)
        }
    }
}
