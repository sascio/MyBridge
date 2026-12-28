package com.nuvio.android

import android.graphics.Bitmap
import android.content.ContentValues
import android.provider.MediaStore
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.app.MainActivity
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.livetv.LiveTvChannel
import com.nuvio.app.features.livetv.multiview.LiveTvMultiviewRepository
import com.nuvio.app.features.livetv.multiview.LiveTvMultiviewScreen
import com.nuvio.app.features.livetv.LiveTvEpgProgram
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.livetv.LiveTvRepository
import com.nuvio.app.features.livetv.LiveTvScreen
import com.nuvio.app.features.livetv.LiveTvSportsRepository
import com.nuvio.app.features.livetv.recording.LiveTvRecorder
import com.nuvio.app.features.livetv.recording.LiveTvRecordingStatus
import com.nuvio.app.features.livetv.sports.LiveTvSportsScreen
import com.nuvio.app.features.player.AndroidPlaybackEngine
import com.nuvio.app.features.player.PlayerEngineController
import com.nuvio.app.features.player.PlayerLiveProgrammeControls
import com.nuvio.app.features.player.PlatformPlayerSurface
import com.nuvio.app.features.player.PlayerPlaybackSnapshot
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.URI
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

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
            val playlistUrl = "http://127.0.0.1:${server.port}/?fixture=1"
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
                org.junit.Assert.assertTrue("/entry/catalog" in server.requests)
                org.junit.Assert.assertEquals("fixture_session=one", server.requestHeaders["/entry/list.m3u"]?.get("cookie"))
                compose.onNodeWithText("Fixture News").assertIsDisplayed()
                compose.onNodeWithText("Fixture Sport").assertIsDisplayed()
                screenshot("channels.png")

                fun play(name: String, path: String, capture: String) {
                    compose.runOnUiThread { snapshot = PlayerPlaybackSnapshot(); playbackError = null }
                    // Real UI click on the channel title must tune, not open a sibling action.
                    compose.onNodeWithText(name).performScrollTo().performClick()
                    compose.waitUntil(5_000) { compose.runOnIdle { selected?.name == name } }
                    compose.waitUntil(40_000) {
                        compose.runOnIdle { playbackError != null || (path in server.requests && snapshot.videoWidth > 0 && snapshot.positionMs > 500) }
                    }
                    compose.runOnIdle { assertNull(playbackError); org.junit.Assert.assertTrue(path in server.requests && snapshot.videoWidth > 0 && snapshot.positionMs > 500) }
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
    fun alternateCatalogueFormatsImportAndPlayWithTheirHeaders() {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        FixtureServer(assets.open("subtitles/video.mp4").use { it.readBytes() }).use { server ->
            val urls = listOf("/format.xspf", "/format.otc", "/format.txt", "/direct-channel").map { "http://127.0.0.1:${server.port}$it" }
            var selected by mutableStateOf<LiveTvChannel?>(null)
            var snapshot = PlayerPlaybackSnapshot()
            var error: String? = null
            try {
                compose.runOnUiThread {
                    urls.dropLast(1).forEachIndexed { i, url -> LiveTvRepository.addPlaylistUrl("Format fixture $i", url) }
                    LiveTvRepository.addDirectStream("Format fixture direct", urls.last())
                    compose.activity.setContent {
                        NuvioTheme {
                            val channel = selected
                            if (channel == null) LiveTvScreen(onChannelClick = { selected = it })
                            else PlatformPlayerSurface(
                                sourceUrl = channel.streamUrl, sourceHeaders = channel.headers,
                                streamType = channel.streamType, modifier = Modifier.fillMaxSize(),
                                playbackEngine = AndroidPlaybackEngine.ExoPlayer, liveStream = true,
                                onControllerReady = {}, onSnapshot = { snapshot = it }, onError = { error = it },
                            )
                        }
                    }
                }
                compose.waitUntil(60_000) {
                    LiveTvRepository.uiState.value.channels.count { it.playlistName?.startsWith("Format fixture") == true } == 4
                }
                assertFalse("/direct-channel" in server.requests)
                val fixtures = listOf("XSPF Fixture" to "/news.mp4", "OTC Fixture" to "/sport.mp4", "Text Fixture" to "/spare.mp4", "Format fixture direct" to "/direct-channel")
                for ((name, path) in fixtures) {
                    compose.runOnUiThread { snapshot = PlayerPlaybackSnapshot(); error = null }
                    compose.onNodeWithText(name).performScrollTo().performClick()
                    compose.waitUntil(5_000) { compose.runOnIdle { selected?.name == name } }
                    compose.waitUntil(40_000) {
                        compose.runOnIdle { error != null || (path in server.requests && snapshot.videoWidth > 0 && snapshot.positionMs > 500) }
                    }
                    compose.runOnIdle { assertNull(error); org.junit.Assert.assertTrue(path in server.requests && snapshot.videoWidth > 0 && snapshot.positionMs > 500) }
                    if (name == "OTC Fixture") assertEquals("fixture+token", server.requestHeaders[path]?.get("x-fixture-token"))
                    compose.runOnUiThread { selected = null }
                }
            } finally {
                compose.runOnUiThread {
                    selected = null
                    LiveTvRepository.uiState.value.playlists.filter { it.source in urls }.forEach { LiveTvRepository.removePlaylist(it.id) }
                }
            }
        }
    }

    @Test
    fun kodiClearKeyPlaylistDecodesProtectedVideo() {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val video = assets.open("livetv/clear-key.mp4").use { it.readBytes() }
        FixtureServer(video).use { server ->
            val url = "http://127.0.0.1:${server.port}/protected.m3u"
            var selected by mutableStateOf<LiveTvChannel?>(null)
            var snapshot by mutableStateOf(PlayerPlaybackSnapshot())
            var error: String? = null
            try {
                compose.runOnUiThread {
                    LiveTvRepository.addPlaylistUrl("Protected fixture", url)
                    compose.activity.setContent {
                        NuvioTheme {
                            val channel = selected
                            if (channel == null) LiveTvScreen(onChannelClick = { selected = it })
                            else PlatformPlayerSurface(channel.streamUrl, sourceHeaders = channel.headers,
                                liveStream = true, modifier = Modifier.fillMaxSize(), playbackDrm = channel.drm,
                                onControllerReady = {}, onSnapshot = { snapshot = it }, onError = { error = it })
                        }
                    }
                }
                compose.waitUntil(45_000) { LiveTvRepository.uiState.value.channels.any { it.playlistName == "Protected fixture" } }
                compose.onNodeWithText("Protected Fixture Channel").performScrollTo().performClick()
                compose.waitUntil(5_000) { compose.runOnIdle { selected?.name == "Protected Fixture Channel" } }
                compose.waitUntil(35_000) { compose.runOnIdle { error != null || (snapshot.videoWidth > 0 && snapshot.positionMs > 500L) } }
                compose.runOnIdle { assertNull(error); org.junit.Assert.assertTrue(snapshot.videoWidth > 0) }
            } finally {
                compose.runOnUiThread {
                    LiveTvRepository.uiState.value.playlists.firstOrNull { it.source == url }?.let { LiveTvRepository.removePlaylist(it.id) }
                }
            }
        }
    }

    @Test
    fun addonChannelsLoadAcrossPagesStayVisibleOnFailureAndTuneWithHeaders() {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val video = assets.open("subtitles/video.mp4").use { it.readBytes() }
        FixtureServer(video).use { server ->
            val url = "http://127.0.0.1:${server.port}/fixture-addon/manifest.json"
            var selected by mutableStateOf<LiveTvChannel?>(null)
            var snapshot by mutableStateOf(PlayerPlaybackSnapshot())
            var tuneAttempts = 0
            try {
                runBlocking { AddonRepository.addAddon(url) }
                compose.runOnUiThread {
                    compose.activity.setContent {
                        NuvioTheme {
                            val scope = rememberCoroutineScope()
                            val channel = selected
                            if (channel == null) {
                                LiveTvScreen(onChannelClick = { picked ->
                                    tuneAttempts++
                                    scope.launch { LiveTvRepository.prepareForPlayback(picked).takeIf { it.streamUrl.isNotBlank() }?.let { selected = it } }
                                })
                            } else {
                                PlatformPlayerSurface(channel.streamUrl, sourceHeaders = channel.headers,
                                    modifier = Modifier.fillMaxSize(), playbackEngine = AndroidPlaybackEngine.ExoPlayer,
                                    liveStream = true, onControllerReady = {}, onSnapshot = { snapshot = it }, onError = {})
                            }
                        }
                    }
                }
                compose.waitUntil(60_000) { LiveTvRepository.uiState.value.channels.any { it.name == "Addon Fixture Two" } }
                org.junit.Assert.assertTrue("/fixture-addon/catalog/tv/news/skip=1.json" in server.requests)
                server.failAddonCatalog.set(true)
                compose.runOnUiThread { LiveTvRepository.refresh() }
                compose.waitUntil(30_000) { LiveTvRepository.uiState.value.addonChannelErrors.isNotEmpty() }
                val owner = ProfileRepository.activeProfileId
                val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
                    .resolve("nuvio_file_cache/live_tv/profile_$owner/addon-channels.json")
                compose.waitUntil(15_000) { runCatching { cache.readText().contains("Addon Fixture Two") }.getOrDefault(false) }
                server.failAddonManifest.set(true)
                compose.runOnUiThread {
                    AddonRepository.clearLocalState()
                    AddonRepository.initialize()
                    LiveTvRepository.onProfileChanged()
                }
                compose.waitUntil(40_000) {
                    val state = LiveTvRepository.uiState.value
                    state.channels.any { it.name == "Addon Fixture Two" } &&
                        state.addonChannelErrors.any { it.contains("manifest is unavailable") }
                }
                val sourceId = requireNotNull(LiveTvRepository.uiState.value.channels.first { it.name == "Addon Fixture Two" }.playlistId)
                compose.runOnUiThread { LiveTvRepository.setAddonChannelSourceEnabled(sourceId, false) }
                compose.waitUntil(20_000) { LiveTvRepository.uiState.value.channels.none { it.playlistId == sourceId } }
                compose.runOnUiThread { LiveTvRepository.setAddonChannelSourceEnabled(sourceId, true) }
                compose.waitUntil(20_000) { LiveTvRepository.uiState.value.channels.any { it.name == "Addon Fixture Two" } }
                compose.onNodeWithText("Addon Fixture Two").performScrollTo().assertIsDisplayed()
                // An empty stream response is stable, including on the cached second tune.
                repeat(2) { attempt ->
                    compose.onNodeWithText("Addon Fixture One").performScrollTo().performClick()
                    compose.waitUntil(5_000) { compose.runOnIdle { tuneAttempts == attempt + 1 } }
                    compose.waitUntil(20_000) { LiveTvRepository.uiState.value.addonChannelErrors.any { it.contains("no playable stream") } }
                }
                compose.onNodeWithText("Addon Fixture Two").performScrollTo().performClick()
                compose.waitUntil(5_000) { compose.runOnIdle { tuneAttempts == 3 } }
                compose.waitUntil(40_000) { compose.runOnIdle { snapshot.videoWidth > 0 && snapshot.positionMs > 500L } }
                assertEquals("addon-fixture", server.requestHeaders["/addon-video.mp4"]?.get("x-fixture-token"))
                screenshot("addon-channel-player.png")
                compose.runOnUiThread { AddonRepository.removeAddon(url) }
                compose.waitUntil(20_000) { LiveTvRepository.uiState.value.channels.none { it.playlistId == sourceId } }
            } finally {
                compose.runOnUiThread { AddonRepository.removeAddon(url) }
            }
        }
    }

    @Test
    fun multiviewChangesLayoutAndAudioWithoutLosingATileAfterRemoval() {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val video = assets.open("subtitles/video.mp4").use { it.readBytes() }
        FixtureServer(video).use { server ->
            val base = "http://127.0.0.1:${server.port}"
            val news = LiveTvChannel("multi-news", "Multi News", "$base/news.mp4")
            val sport = LiveTvChannel("multi-sport", "Multi Sport", "$base/sport.mp4")
            val spare = LiveTvChannel("multi-spare", "Multi Spare", "$base/spare.mp4")
            val levels = mutableMapOf<Int, PlayerEngineController>()
            try {
                compose.runOnUiThread {
                    LiveTvMultiviewRepository.start(news)
                    LiveTvMultiviewRepository.add(sport)
                    LiveTvMultiviewRepository.add(spare)
                    compose.activity.setContent {
                        val state by LiveTvMultiviewRepository.state.collectAsState()
                        NuvioTheme {
                            LiveTvMultiviewScreen(state, LiveTvMultiviewRepository::requestAudio, {}, LiveTvMultiviewRepository::remove,
                                onTileControllerReady = { slot, controller -> levels[slot] = controller })
                        }
                    }
                }
                compose.waitUntil(45_000) { server.requests.containsAll(listOf("/news.mp4", "/sport.mp4", "/spare.mp4")) }
                compose.runOnIdle {
                    assertEquals(3, levels.size)
                    assertEquals(false, requireNotNull(levels[0]?.currentPlayerVolume()).isMuted)
                    assertEquals(true, requireNotNull(levels[1]?.currentPlayerVolume()).isMuted)
                    assertEquals(true, requireNotNull(levels[2]?.currentPlayerVolume()).isMuted)
                }
                compose.onNodeWithContentDescription("Listen to Multi Sport").performClick()
                compose.runOnIdle {
                    assertEquals(true, requireNotNull(levels[0]?.currentPlayerVolume()).isMuted)
                    assertEquals(false, requireNotNull(levels[1]?.currentPlayerVolume()).isMuted)
                    assertEquals(true, requireNotNull(levels[2]?.currentPlayerVolume()).isMuted)
                }
                compose.onNodeWithContentDescription("Listening to Multi Sport").assertIsDisplayed()
                compose.onNodeWithText("Layout").performClick()
                compose.onNodeWithText("Large tile on left").performClick()
                compose.onNodeWithContentDescription("Actions for Multi News").performClick()
                compose.onNodeWithText("Remove from grid").performClick()
                compose.onNodeWithContentDescription("Listening to Multi Sport").assertIsDisplayed()
                compose.onNodeWithText("Multi Spare").assertIsDisplayed()
                screenshot("multiview-audio-layout.png")
            } finally {
                compose.runOnUiThread { LiveTvMultiviewRepository.clear() }
            }
        }
    }

    @Test
    fun whiteThemeSectionTabsAndFreshMultiviewShortcutAreUsable() {
        FixtureServer(ByteArray(0)).use { server ->
            val url = "http://127.0.0.1:${server.port}/list.m3u?multiview=1"
            var openCount = 0
            var stagedCount = 0
            try {
                compose.runOnUiThread {
                    LiveTvMultiviewRepository.clear()
                    LiveTvRepository.addPlaylistUrl("Multiview shortcut fixture", url)
                    compose.activity.setContent {
                        NuvioTheme {
                            LiveTvScreen(
                                onChannelClick = {},
                                onAddToMultiview = { stagedCount++ },
                                onOpenMultiview = { openCount++ },
                            )
                        }
                    }
                }
                compose.waitUntil(60_000) {
                    LiveTvRepository.uiState.value.channels.count { it.playlistName == "Multiview shortcut fixture" } == 2
                }
                // Sample inside the rounded control, away from its external corners.
                // White theme must contain both a light fill and dark foreground pixels.
                fun assertContrast(tag: String) {
                    val pixels = compose.onNodeWithTag(tag).captureToImage().toPixelMap()
                    var dark = 0
                    var light = 0
                    for (y in pixels.height / 4 until pixels.height * 3 / 4) {
                        for (x in pixels.width / 4 until pixels.width * 3 / 4) {
                            val luminance = pixels[x, y].luminance()
                            if (luminance < 0.2f) dark++
                            if (luminance > 0.8f) light++
                        }
                    }
                    org.junit.Assert.assertTrue("No readable dark foreground in $tag", dark > 4)
                    org.junit.Assert.assertTrue("No light accent fill in $tag", light > 4)
                }
                val channels = "live-tv-section:channels"
                val guide = "live-tv-section:guide"
                val sports = "live-tv-section:sports"
                val shortcut = "live-tv-multiview-open"
                compose.onNodeWithTag(channels).assertIsSelected()
                assertContrast(channels)
                assertContrast(shortcut)
                compose.onNodeWithTag(guide).performScrollTo().performClick()
                compose.onNodeWithTag(guide).assertIsSelected()
                assertContrast(guide)
                compose.onNodeWithTag(sports).performScrollTo().performClick()
                compose.onNodeWithTag(sports).assertIsSelected()
                assertContrast(sports)
                compose.onNodeWithTag(channels).performScrollTo().performClick()
                screenshot("live-tv-white-theme-controls.png")
                // No tiles exist: an explicit open must navigate immediately, not
                // silently stage the same fallback channel again.
                compose.onNodeWithTag(shortcut).performClick()
                compose.runOnIdle {
                    assertEquals(1, openCount)
                    assertEquals(0, stagedCount)
                    assertEquals(0, LiveTvMultiviewRepository.state.value.size)
                }
            } finally {
                compose.runOnUiThread {
                    LiveTvMultiviewRepository.clear()
                    LiveTvRepository.uiState.value.playlists.firstOrNull { it.source == url }
                        ?.let { LiveTvRepository.removePlaylist(it.id) }
                }
            }
        }
    }

    @Test
    fun referenceCategoryChipsAndInlineSportsKeepAdvancedActionsReachable() {
        FixtureServer(ByteArray(0)).use { server ->
            val url = "http://127.0.0.1:${server.port}/list.m3u?groups=1"
            var sportsHubOpened = 0
            var recordingsOpened = 0
            try {
                compose.runOnUiThread {
                    LiveTvRepository.addPlaylistUrl("Reference navigation fixture", url)
                    compose.activity.setContent {
                        NuvioTheme {
                            LiveTvScreen(onChannelClick = {},
                                onOpenRecordings = { recordingsOpened++ },
                                onOpenSports = { sportsHubOpened++ })
                        }
                    }
                }
                compose.waitUntil(60_000) {
                    LiveTvRepository.uiState.value.channels.count { it.playlistName == "Reference navigation fixture" } == 2
                }
                compose.onNodeWithTag("live-tv-category:sport").performScrollTo().performClick()
                compose.onNodeWithText("Fixture Sport").assertIsDisplayed()
                compose.onNodeWithText("Fixture News").assertDoesNotExist()
                screenshot("live-tv-inline-category.png")

                compose.onNodeWithTag("live-tv-section:sports").performScrollTo().performClick()
                compose.runOnIdle { assertEquals(0, sportsHubOpened) }
                compose.onNodeWithContentDescription("More Live TV actions").performClick()
                compose.onNodeWithText("Sports hub").performClick()
                compose.runOnIdle { assertEquals(1, sportsHubOpened) }
                compose.onNodeWithContentDescription("More Live TV actions").performClick()
                compose.onNodeWithText("Recordings").performClick()
                compose.runOnIdle { assertEquals(1, recordingsOpened) }
                compose.onNodeWithTag("live-tv-section:channels").performScrollTo().performClick()
                compose.onNodeWithText("Fixture Sport").assertIsDisplayed()
            } finally {
                compose.runOnUiThread {
                    LiveTvRepository.uiState.value.playlists.firstOrNull { it.source == url }
                        ?.let { LiveTvRepository.removePlaylist(it.id) }
                }
            }
        }
    }

    @Test
    fun customGroupCanShowAChannelFromAHiddenProviderGroup() {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val video = assets.open("subtitles/video.mp4").use { it.readBytes() }
        FixtureServer(video).use { server ->
            val url = "http://127.0.0.1:${server.port}/list.m3u?groups=1"
            var hiddenGroup = ""
            try {
                compose.runOnUiThread {
                    LiveTvRepository.addPlaylistUrl("Group fixture", url)
                    compose.activity.setContent { NuvioTheme { LiveTvScreen(onChannelClick = {}) } }
                }
                compose.waitUntil(60_000) {
                    LiveTvRepository.uiState.value.channels.count { it.playlistName == "Group fixture" } == 2
                }
                compose.runOnUiThread {
                    val playlist = LiveTvRepository.uiState.value.playlists.first { it.source == url }
                    hiddenGroup = "${playlist.id}::Sport"
                    LiveTvRepository.setGroupHidden(hiddenGroup, true)
                }
                compose.onNodeWithText("Fixture Sport").assertDoesNotExist()
                compose.onNodeWithText("Custom groups").performScrollTo().performClick()
                compose.onNodeWithText("New group").performClick()
                val nameField = compose.onNode(hasSetTextAction() and hasText("Group name"))
                nameField.performTextInput("My sports")
                nameField.performImeAction()
                val sportSearch = compose.onNode(hasSetTextAction() and hasText("Search channels"))
                sportSearch.performTextInput("Fixture Sport")
                sportSearch.performImeAction()
                val sportRow = hasText("Fixture Sport") and isToggleable()
                compose.onNodeWithTag("live-tv-custom-group-editor").performScrollToNode(sportRow)
                compose.onNode(sportRow).performClick()
                compose.onNodeWithText("Save").performClick()
                compose.runOnIdle {
                    val state = LiveTvRepository.uiState.value
                    org.junit.Assert.assertEquals(listOf(state.channels.first { it.name == "Fixture Sport" }.id),
                        state.customGroups.first { it.name == "My sports" }.channelIds)
                }
                // The larger accessible controls may place the selected channel below
                // the sticky filter header on a short emulator; prove it is reachable.
                compose.onNodeWithText("Fixture Sport").performScrollTo().assertIsDisplayed()
                compose.onNodeWithText("Fixture News").assertDoesNotExist()
                compose.onNodeWithText("Custom groups").performScrollTo().performClick()
                compose.onNodeWithContentDescription("Edit group").performClick()
                val newsSearch = compose.onNode(hasSetTextAction() and hasText("Search channels"))
                newsSearch.performTextInput("Fixture News")
                newsSearch.performImeAction()
                compose.onNodeWithTag("live-tv-custom-group-editor").performScrollToNode(hasText("Select shown channels"))
                compose.onNodeWithText("Select shown channels").performClick()
                compose.onNodeWithText("Clear shown selection").assertIsDisplayed()
                compose.onNodeWithTag("live-tv-custom-group-editor").performScrollToNode(hasText("Channel order"))
                compose.onNodeWithText("Channel order").performClick()
                compose.onNodeWithContentDescription("Drag to reorder Fixture News").performTouchInput {
                    swipe(start = center, end = center - Offset(0f, height * 1.6f), durationMillis = 650)
                }
                compose.onNodeWithText("Save").performClick()
                val expectedOrder = compose.runOnIdle {
                    val byName = LiveTvRepository.uiState.value.channels.associateBy { it.name }
                    listOf(byName.getValue("Fixture News").id, byName.getValue("Fixture Sport").id)
                }
                compose.runOnUiThread { LiveTvRepository.onProfileChanged() }
                compose.runOnIdle {
                    org.junit.Assert.assertEquals(expectedOrder,
                        LiveTvRepository.uiState.value.customGroups.single { it.name == "My sports" }.channelIds)
                }
            } finally {
                compose.runOnUiThread {
                    LiveTvRepository.uiState.value.customGroups.filter { it.name == "My sports" }
                        .forEach { LiveTvRepository.removeCustomGroup(it.id) }
                    if (hiddenGroup.isNotBlank()) LiveTvRepository.setGroupHidden(hiddenGroup, false)
                    LiveTvRepository.uiState.value.playlists.firstOrNull { it.source == url }
                        ?.let { LiveTvRepository.removePlaylist(it.id) }
                }
            }
        }
    }

    @Test
    fun unmatchedChannelCanUseAManualGuideAndResetIt() {
        FixtureServer(ByteArray(0)).use { server ->
            val url = "http://127.0.0.1:${server.port}/guide-unmatched.m3u"
            var channelId: String? = null
            try {
                compose.runOnUiThread {
                    LiveTvRepository.addPlaylistUrl("Manual guide fixture", url)
                    compose.activity.setContent { NuvioTheme { LiveTvScreen(onChannelClick = {}) } }
                }
                compose.waitUntil(60_000) {
                    val state = LiveTvRepository.uiState.value
                    state.channels.any { it.name == "Unmatched Fixture" } && state.epgChoices.any { it.xmltvId == "fixture.guide" }
                }
                val id = LiveTvRepository.uiState.value.channels.first { it.name == "Unmatched Fixture" }.id
                channelId = id
                compose.onNodeWithContentDescription("Guide for Unmatched Fixture").performScrollTo().performClick()
                compose.onNodeWithContentDescription("Channel actions").performClick()
                compose.onNodeWithText("Assign programme guide").performClick()
                compose.onNodeWithText("Fixture Guide").performClick()
                compose.waitUntil(25_000) { LiveTvRepository.uiState.value.epgPrograms[id]?.any { it.title == "Future programme" } == true }
                org.junit.Assert.assertTrue(id in LiveTvRepository.uiState.value.displayOverrides.channelEpgAssignments)
                compose.onNodeWithContentDescription("Channel actions").performClick()
                compose.onNodeWithText("Assign programme guide").performClick()
                compose.onNodeWithText("Use automatic match").performClick()
                compose.waitUntil(25_000) { id !in LiveTvRepository.uiState.value.epgPrograms }
            } finally {
                compose.runOnUiThread {
                    channelId?.let { LiveTvRepository.setChannelEpgAssignment(it, null) }
                    LiveTvRepository.uiState.value.playlists.firstOrNull { it.source == url }?.let { LiveTvRepository.removePlaylist(it.id) }
                }
            }
        }
    }

    @Test
    fun guideNavigatesToFutureListingsAndOpensProgrammeDetails() {
        FixtureServer(ByteArray(0)).use { server ->
            val url = "http://127.0.0.1:${server.port}/guide-list.m3u"
            try {
                compose.runOnUiThread {
                    LiveTvRepository.addPlaylistUrl("Guide navigation fixture", url)
                    compose.activity.setContent { NuvioTheme { LiveTvScreen(onChannelClick = {}) } }
                }
                compose.waitUntil(60_000) {
                    LiveTvRepository.uiState.value.epgPrograms.values.any { entries -> entries.any { it.title == "Future programme" } }
                }
                compose.onNodeWithText("Guide", ignoreCase = true).performClick()
                compose.onNodeWithText("Later").performClick()
                compose.onNodeWithText("Future programme", substring = true).assertIsDisplayed().performClick()
                compose.onNodeWithText("Future episode details").assertIsDisplayed()
                screenshot("guide-programme-details.png")
                compose.onNodeWithText("Close").performClick()
                compose.onNodeWithText("Earlier").performClick()
                compose.onNodeWithText("Future programme", substring = true).assertDoesNotExist()
            } finally {
                compose.runOnUiThread {
                    LiveTvRepository.uiState.value.playlists.firstOrNull { it.source == url }?.let { LiveTvRepository.removePlaylist(it.id) }
                }
            }
        }
    }

    @Test
    fun hlsRecordingSavesSegmentsAndPlaysTheLocalRecording() {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val video = assets.open("subtitles/video.mp4").use { it.readBytes() }
        val segment = assets.open("livetv/segment.ts").use { it.readBytes() }
        FixtureServer(video, segment).use { server ->
            var recordingId = ""
            var snapshot = PlayerPlaybackSnapshot()
            var playbackError: String? = null
            try {
                compose.runOnUiThread {
                    recordingId = LiveTvRecorder.startManual(LiveTvChannel(
                        id = "fixture-hls-recording", name = "Fixture HLS",
                        streamUrl = "http://127.0.0.1:${server.port}/recording",
                        headers = mapOf("X-Fixture-Token" to "fixture"),
                    )).id
                }
                compose.waitUntil(60_000) {
                    LiveTvRecorder.recordings.value.firstOrNull { it.id == recordingId }?.status?.isTerminal == true
                }
                val recording = LiveTvRecorder.recordings.value.first { it.id == recordingId }
                org.junit.Assert.assertEquals(LiveTvRecordingStatus.DONE, recording.status)
                org.junit.Assert.assertTrue(recording.isPlayable)
                org.junit.Assert.assertTrue("/segment0.ts" in server.requests && "/segment1.ts" in server.requests)
                org.junit.Assert.assertTrue("HEAD /recording" in server.methods)
                org.junit.Assert.assertEquals("fixture", server.requestHeaders["/segment0.ts"]?.get("x-fixture-token"))
                val index = File(URI(checkNotNull(recording.fileId)))
                org.junit.Assert.assertTrue(index.readText().contains("#EXT-X-DISCONTINUITY"))
                org.junit.Assert.assertTrue(index.readText().contains("#EXT-X-ENDLIST"))
                compose.runOnUiThread {
                    compose.activity.setContent {
                        NuvioTheme {
                            PlatformPlayerSurface(
                                sourceUrl = checkNotNull(recording.fileId), sourceHeaders = emptyMap(),
                                modifier = Modifier.fillMaxSize(), playbackEngine = AndroidPlaybackEngine.ExoPlayer,
                                liveStream = false, onControllerReady = {}, onSnapshot = { snapshot = it },
                                onError = { playbackError = it },
                            )
                        }
                    }
                }
                compose.waitUntil(40_000) { compose.runOnIdle { snapshot.videoWidth > 0 && snapshot.positionMs > 500 } }
                compose.runOnIdle { assertNull(playbackError) }
                screenshot("recording-hls.png")
            } finally {
                compose.runOnUiThread { if (recordingId.isNotBlank()) LiveTvRecorder.remove(recordingId) }
            }
        }
    }

    @Test
    fun lowLatencyWindowSkipsIncompletePartsAndRecoversAByteRange() {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val segment = assets.open("livetv/segment.ts").use { it.readBytes() }
        FixtureServer(ByteArray(0), segment).use { server ->
            var recordingId = ""
            try {
                compose.runOnUiThread {
                    recordingId = LiveTvRecorder.startManual(LiveTvChannel(
                        id = "rolling-hls", name = "Rolling fixture",
                        streamUrl = "http://127.0.0.1:${server.port}/rolling.m3u8",
                    )).id
                }
                compose.waitUntil(60_000) {
                    LiveTvRecorder.recordings.value.firstOrNull { it.id == recordingId }?.status?.isTerminal == true
                }
                val saved = LiveTvRecorder.recordings.value.first { it.id == recordingId }
                org.junit.Assert.assertEquals("$saved", LiveTvRecordingStatus.PARTIAL, saved.status)
                org.junit.Assert.assertTrue(saved.isPlayable)
                val playlist = File(URI(checkNotNull(saved.fileId)))
                val content = playlist.readText()
                val files = content.lineSequence().filter { it.isNotBlank() && !it.startsWith('#') }.toList()
                org.junit.Assert.assertEquals(2, files.size)
                files.forEach { org.junit.Assert.assertArrayEquals(segment, File(playlist.parentFile, it).readBytes()) }
                org.junit.Assert.assertTrue(content.contains("#EXT-X-DISCONTINUITY"))
                org.junit.Assert.assertTrue(content.contains("#EXT-X-ENDLIST"))
                org.junit.Assert.assertEquals("bytes=4-${segment.size + 3}", server.requestHeaders["/packed.ts"]?.get("range"))
                org.junit.Assert.assertTrue("/incomplete.ts" !in server.requests && "/missing.ts" !in server.requests)
                org.junit.Assert.assertEquals(2, server.rangeAttempts.get())
            } finally {
                compose.runOnUiThread { if (recordingId.isNotBlank()) LiveTvRecorder.remove(recordingId) }
            }
        }
    }

    @Test
    fun encryptedHlsUsesSequenceIvAndStoresOnlyPlayableMedia() {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val segment = assets.open("livetv/segment.ts").use { it.readBytes() }
        FixtureServer(ByteArray(0), segment).use { server ->
            var recordingId = ""
            try {
                compose.runOnUiThread {
                    recordingId = LiveTvRecorder.startManual(LiveTvChannel(
                        id = "encrypted-hls", name = "Encrypted fixture",
                        streamUrl = "http://127.0.0.1:${server.port}/encrypted.m3u8",
                        headers = mapOf("X-Fixture" to "encrypted"),
                    )).id
                }
                compose.waitUntil(60_000) {
                    LiveTvRecorder.recordings.value.firstOrNull { it.id == recordingId }?.status?.isTerminal == true
                }
                val saved = LiveTvRecorder.recordings.value.first { it.id == recordingId }
                org.junit.Assert.assertTrue("$saved", saved.isPlayable)
                val playlist = File(URI(checkNotNull(saved.fileId)))
                val content = playlist.readText()
                org.junit.Assert.assertFalse(content.contains("#EXT-X-KEY"))
                val files = content.lineSequence().filter { it.isNotBlank() && !it.startsWith('#') }.toList()
                org.junit.Assert.assertEquals(3, files.size)
                files.forEach { org.junit.Assert.assertArrayEquals(segment, File(playlist.parentFile, it).readBytes()) }
                org.junit.Assert.assertEquals("encrypted", server.requestHeaders["/key-one"]?.get("x-fixture"))
                org.junit.Assert.assertEquals("encrypted", server.requestHeaders["/key-two"]?.get("x-fixture"))
            } finally {
                compose.runOnUiThread { if (recordingId.isNotBlank()) LiveTvRecorder.remove(recordingId) }
            }
        }
    }

    @Test
    fun extensionlessMislabelledHlsIsRecordedAsSegments() {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val video = assets.open("subtitles/video.mp4").use { it.readBytes() }
        val segment = assets.open("livetv/segment.ts").use { it.readBytes() }
        FixtureServer(video, segment).use { server ->
            var recordingId = ""
            try {
                compose.runOnUiThread {
                    recordingId = LiveTvRecorder.startManual(LiveTvChannel(
                        id = "mislabelled-hls", name = "Mislabelled fixture",
                        streamUrl = "http://127.0.0.1:${server.port}/mislabelled",
                    )).id
                }
                compose.waitUntil(60_000) {
                    LiveTvRecorder.recordings.value.firstOrNull { it.id == recordingId }?.status?.isTerminal == true
                }
                val recording = LiveTvRecorder.recordings.value.first { it.id == recordingId }
                org.junit.Assert.assertTrue(recording.isPlayable)
                org.junit.Assert.assertTrue("/segment0.ts" in server.requests)
                org.junit.Assert.assertTrue(File(URI(checkNotNull(recording.fileId))).readText().startsWith("#EXTM3U"))
            } finally {
                compose.runOnUiThread { if (recordingId.isNotBlank()) LiveTvRecorder.remove(recordingId) }
            }
        }
    }

    @Test
    fun stoppingLiveHlsSealsAPlayablePlaylist() {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val video = assets.open("subtitles/video.mp4").use { it.readBytes() }
        val segment = assets.open("livetv/segment.ts").use { it.readBytes() }
        FixtureServer(video, segment).use { server ->
            val channel = LiveTvChannel(id = "fixture-live-stop", name = "Live fixture",
                streamUrl = "http://127.0.0.1:${server.port}/live.m3u8")
            val now = System.currentTimeMillis()
            val programme = LiveTvEpgProgram("Fixture programme", now - 60_000L, now + 600_000L)
            try {
                compose.runOnUiThread {
                    LiveTvRecorder.ensureLoaded()
                    compose.activity.setContent {
                        NuvioTheme {
                            PlayerLiveProgrammeControls(channel, programme, ProfileRepository.activeProfileId, {}, {}, {})
                        }
                    }
                }
                compose.onNodeWithText("Fixture programme").assertIsDisplayed()
                compose.onNodeWithText("Record", ignoreCase = true).performClick()
                val recordingId = LiveTvRecorder.recordings.value.first { it.channelId == channel.id }.id
                compose.waitUntil(60_000) {
                    LiveTvRecorder.recordings.value.firstOrNull { it.id == recordingId }?.isPlayable == true
                }
                compose.onNodeWithText("Stop recording", ignoreCase = true).performClick()
                compose.waitUntil(30_000) {
                    LiveTvRecorder.recordings.value.firstOrNull { it.id == recordingId }?.status?.isTerminal == true
                }
                val saved = LiveTvRecorder.recordings.value.first { it.id == recordingId }
                org.junit.Assert.assertTrue(saved.isPlayable)
                val playlist = File(URI(checkNotNull(saved.fileId)))
                org.junit.Assert.assertTrue(playlist.readText().contains("#EXT-X-ENDLIST"))
                compose.onNodeWithText("Record", ignoreCase = true).assertIsDisplayed()
            } finally {
                compose.runOnUiThread {
                    LiveTvRecorder.recordings.value.filter { it.channelId == channel.id }.forEach { LiveTvRecorder.remove(it.id) }
                }
            }
        }
    }

    @Test
    fun savingAnArchiveCapturesTheReplayInsteadOfTheLiveChannel() {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val segment = assets.open("livetv/segment.ts").use { it.readBytes() }
        FixtureServer(ByteArray(0), segment).use { server ->
            var id = ""
            try {
                compose.runOnUiThread {
                    val base = "http://127.0.0.1:${server.port}"
                    val channel = LiveTvChannel("archive-fixture", "Archive fixture", "$base/live.m3u8",
                        headers = mapOf("User-Agent" to "Fixture archive recorder"),
                        catchup = com.nuvio.app.features.livetv.LiveTvCatchup("default", "$base/recording.m3u8?start={utc}"))
                    val now = System.currentTimeMillis()
                    val programme = LiveTvEpgProgram("Earlier programme", now - 120_000, now - 100_000)
                    id = checkNotNull(LiveTvRecorder.saveArchive(channel, programme)).id
                }
                compose.waitUntil(60_000) { LiveTvRecorder.recordings.value.any { it.id == id && it.status.isTerminal } }
                val saved = LiveTvRecorder.recordings.value.single { it.id == id }
                org.junit.Assert.assertTrue(saved.isPlayable)
                org.junit.Assert.assertTrue("/recording.m3u8" in server.requests)
                org.junit.Assert.assertEquals("Fixture archive recorder", server.requestHeaders["/recording.m3u8"]?.get("user-agent"))
                org.junit.Assert.assertFalse("/live.m3u8" in server.requests)
                org.junit.Assert.assertTrue(File(URI(checkNotNull(saved.fileId))).readText().contains("#EXT-X-ENDLIST"))
            } finally {
                compose.runOnUiThread { if (id.isNotBlank()) LiveTvRecorder.remove(id) }
            }
        }
    }

    @Test
    fun interruptedWindowKeepsASealedPartAndStartsASeparateCapture() {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val segment = assets.open("livetv/segment.ts").use { it.readBytes() }
        FixtureServer(ByteArray(0), segment).use { server ->
            val owner = ProfileRepository.activeProfileId
            var recordingId = ""
            try {
                compose.runOnUiThread {
                    val now = System.currentTimeMillis()
                    val channel = LiveTvChannel("interrupted-fixture", "Interrupted fixture", "http://127.0.0.1:${server.port}/live.m3u8")
                    recordingId = checkNotNull(LiveTvRecorder.scheduleManual(channel, "Interrupted window", now - 1_000, now + 120_000)).id
                }
                compose.waitUntil(60_000) { LiveTvRecorder.recordings.value.any { it.id == recordingId && it.isPlayable } }
                val firstFile = checkNotNull(LiveTvRecorder.recordings.value.first { it.id == recordingId }.fileId)
                compose.runOnUiThread { LiveTvRecorder.interruptBackgroundRecording(owner, recordingId, System.currentTimeMillis()) }
                compose.waitUntil(30_000) {
                    LiveTvRecorder.recordings.value.any { it.id == recordingId && it.status.isTerminal } ||
                        LiveTvRecorder.recordings.value.any { it.id.startsWith("$recordingId-interrupted-") }
                }
                compose.runOnUiThread { LiveTvRecorder.startScheduledFromBackground(owner, recordingId, System.currentTimeMillis()) }
                compose.waitUntil(60_000) {
                    LiveTvRecorder.recordings.value.any { it.id == recordingId && it.isPlayable && it.fileId != firstFile }
                }
                val archived = LiveTvRecorder.recordings.value.single { it.id.startsWith("$recordingId-interrupted-") }
                org.junit.Assert.assertEquals(firstFile, archived.fileId)
                org.junit.Assert.assertTrue(File(URI(firstFile)).readText().contains("#EXT-X-ENDLIST"))
            } finally {
                compose.runOnUiThread {
                    if (recordingId.isNotBlank()) LiveTvRecorder.recordings.value.filter { it.id == recordingId || it.id.startsWith("$recordingId-interrupted-") }
                        .forEach { LiveTvRecorder.remove(it.id) }
                }
            }
        }
    }

    @Test
    fun scheduledRecordingStartsForItsOwnerAfterProfileSwitch() {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val video = assets.open("subtitles/video.mp4").use { it.readBytes() }
        val segment = assets.open("livetv/segment.ts").use { it.readBytes() }
        FixtureServer(video, segment).use { server ->
            val originalProfile = ProfileRepository.activeProfileId
            val otherProfile = if (originalProfile == 1) 2 else 1
            var recordingId = ""
            try {
                val now = System.currentTimeMillis()
                compose.runOnUiThread {
                    val channel = LiveTvChannel(id = "scheduled-hls-fixture", name = "Scheduled fixture",
                        streamUrl = "http://127.0.0.1:${server.port}/recording.m3u8")
                    val program = LiveTvEpgProgram("Fixture programme", now + 124_000L, now + 140_000L)
                    recordingId = checkNotNull(LiveTvRecorder.schedule(channel, program)).id
                    ProfileRepository.selectProfile(otherProfile)
                }
                // The foreground tick only considers the selected profile. A capture for
                // the previous owner therefore has to be started by durable OS work.
                compose.waitUntil(90_000) {
                    compose.runOnIdle {
                        LiveTvRecorder.backgroundRecording(originalProfile, recordingId)?.status?.isTerminal == true
                    }
                }
                compose.runOnIdle {
                    val saved = checkNotNull(LiveTvRecorder.backgroundRecording(originalProfile, recordingId))
                    // The finite fixture ends before the padded programme window.
                    org.junit.Assert.assertEquals(LiveTvRecordingStatus.PARTIAL, saved.status)
                    org.junit.Assert.assertTrue(saved.isPlayable)
                    org.junit.Assert.assertTrue(LiveTvRecorder.recordings.value.none { it.id == recordingId })
                }
                org.junit.Assert.assertTrue("/segment0.ts" in server.requests)
            } finally {
                compose.runOnUiThread {
                    ProfileRepository.selectProfile(originalProfile)
                    if (recordingId.isNotBlank()) LiveTvRecorder.remove(recordingId)
                }
            }
        }
    }

    @Test
    fun manualTimeWindowStopsAtItsEndAndCanBeRemoved() {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val segment = assets.open("livetv/segment.ts").use { it.readBytes() }
        FixtureServer(ByteArray(0), segment).use { server ->
            var recordingId = ""
            try {
                compose.runOnUiThread {
                    val now = System.currentTimeMillis()
                    val channel = LiveTvChannel(id = "manual-window", name = "Manual window",
                        streamUrl = "http://127.0.0.1:${server.port}/live.m3u8")
                    val scheduled = checkNotNull(LiveTvRecorder.scheduleManual(channel, "Exact window", now + 3_000, now + 12_000))
                    recordingId = scheduled.id
                    org.junit.Assert.assertEquals(LiveTvRecordingStatus.SCHEDULED, scheduled.status)
                    org.junit.Assert.assertEquals(now + 3_000, scheduled.startedAtMillis)
                    org.junit.Assert.assertEquals(now + 12_000, scheduled.stopAtMillis)
                }
                compose.waitUntil(60_000) {
                    LiveTvRecorder.recordings.value.firstOrNull { it.id == recordingId }?.status?.isTerminal == true
                }
                val saved = LiveTvRecorder.recordings.value.first { it.id == recordingId }
                org.junit.Assert.assertTrue("$saved", saved.isPlayable)
                val playlist = File(URI(checkNotNull(saved.fileId)))
                org.junit.Assert.assertTrue(playlist.readText().contains("#EXT-X-ENDLIST"))
                compose.runOnUiThread { LiveTvRecorder.remove(recordingId) }
                compose.waitUntil(10_000) { !playlist.exists() }
            } finally {
                compose.runOnUiThread { if (recordingId.isNotBlank()) LiveTvRecorder.remove(recordingId) }
            }
        }
    }

    @Test
    fun repeatingRecordingQueuesItsNextOccurrenceFromTheBackgroundEntryPoint() {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val segment = assets.open("livetv/segment.ts").use { it.readBytes() }
        FixtureServer(ByteArray(0), segment).use { server ->
            var ruleId = ""
            var firstId = ""
            try {
                compose.runOnUiThread {
                    val channel = LiveTvChannel(id = "repeat-fixture", name = "Recurring fixture",
                        streamUrl = "http://127.0.0.1:${server.port}/recording.m3u8")
                    org.junit.Assert.assertTrue(LiveTvRecorder.scheduleRepeat(channel, "Daily fixture", 20 * 60, 30, (1..7).toSet()))
                    ruleId = LiveTvRecorder.repeatRules.value.single { it.channel.key == channel.id }.id
                    val first = LiveTvRecorder.recordings.value.single { it.repeatRuleId == ruleId }
                    firstId = first.id
                    org.junit.Assert.assertEquals(LiveTvRecordingStatus.SCHEDULED, first.status)
                    org.junit.Assert.assertTrue(LiveTvRecorder.startScheduledFromBackground(
                        ProfileRepository.activeProfileId, firstId, first.startedAtMillis))
                    val next = LiveTvRecorder.recordings.value.single { it.repeatRuleId == ruleId && it.id != firstId }
                    org.junit.Assert.assertTrue(next.startedAtMillis > first.startedAtMillis)
                    org.junit.Assert.assertEquals(30 * 60_000L, next.stopAtMillis - next.startedAtMillis)
                    LiveTvRecorder.removeRepeat(ruleId)
                    org.junit.Assert.assertFalse(LiveTvRecorder.recordings.value.any { it.id == next.id })
                }
                compose.waitUntil(60_000) {
                    LiveTvRecorder.recordings.value.firstOrNull { it.id == firstId }?.status?.isTerminal == true
                }
                org.junit.Assert.assertTrue(LiveTvRecorder.recordings.value.first { it.id == firstId }.isPlayable)
            } finally {
                compose.runOnUiThread {
                    if (ruleId.isNotBlank()) LiveTvRecorder.removeRepeat(ruleId)
                    if (firstId.isNotBlank()) LiveTvRecorder.remove(firstId)
                }
            }
        }
    }

    @Test
    fun seriesRuleSchedulesNewEpisodesAndCancellationRemovesFutureOccurrences() {
        val now = System.currentTimeMillis()
        val channel = LiveTvChannel(id = "series-fixture", name = "Series fixture", streamUrl = "http://127.0.0.1:1/never.m3u8")
        val first = LiveTvEpgProgram("NEW: Fixture drama", now + 3_600_000, now + 5_400_000, episode = "S1 E1")
        val repeat = first.copy(startMillis = now + 7_200_000, endMillis = now + 9_000_000)
        val second = repeat.copy(title = "Fixture drama", isNew = true, episode = "S1 E2")
        val rerun = second.copy(episode = "S1 E3", isNew = false)
        compose.runOnUiThread {
            var ruleId = ""
            try {
                LiveTvRecorder.scheduleSeries(channel, first, newOnly = true, keepLast = 3)
                ruleId = LiveTvRecorder.seriesRules.value.single { it.channel.key == channel.id }.id
                LiveTvRecorder.syncSeries(mapOf(channel.id to listOf(second, first, repeat, rerun)))
                val queued = LiveTvRecorder.recordings.value.filter { it.seriesRuleId == ruleId }
                org.junit.Assert.assertEquals(setOf(first.startMillis, second.startMillis), queued.map { it.programmeStartMillis }.toSet())
                org.junit.Assert.assertEquals(2, queued.size)
                LiveTvRecorder.removeSeries(ruleId)
                org.junit.Assert.assertTrue(LiveTvRecorder.recordings.value.none { it.seriesRuleId == ruleId })
            } finally {
                if (ruleId.isNotBlank()) LiveTvRecorder.removeSeries(ruleId)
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
            compose.onNodeWithContentDescription("Show score in the live player").performScrollTo().performClick()
            compose.runOnIdle { assertEquals(!original.scoreOnInfoBar, LiveTvSportsRepository.settings.value.scoreOnInfoBar) }
            compose.onNodeWithContentDescription("Pinned scoreboards in player").performScrollTo().performClick()
            compose.runOnIdle { assertEquals(!original.pinnedScores, LiveTvSportsRepository.settings.value.pinnedScores) }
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

    private class FixtureServer(private val video: ByteArray, private val segment: ByteArray = ByteArray(0)) : AutoCloseable {
        private val socket = ServerSocket(0)
        private val running = AtomicBoolean(true)
        val port: Int get() = socket.localPort
        val requests: MutableSet<String> = ConcurrentHashMap.newKeySet()
        val requestHeaders = ConcurrentHashMap<String, Map<String, String>>()
        val methods: MutableSet<String> = ConcurrentHashMap.newKeySet()
        val rangeAttempts = java.util.concurrent.atomic.AtomicInteger()
        val failAddonCatalog = AtomicBoolean(false)
        val failAddonManifest = AtomicBoolean(false)
        private val guideAnchor = (System.currentTimeMillis() / 1_800_000L) * 1_800_000L - 1_800_000L

        private fun guideXml(): ByteArray {
            val format = java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmss '+0000'", java.util.Locale.ROOT)
                .withZone(java.time.ZoneOffset.UTC)
            fun at(ms: Long) = format.format(java.time.Instant.ofEpochMilli(ms))
            val future = guideAnchor + 12 * 3_600_000L + 5 * 60_000L
            return ("<tv><channel id='fixture.guide'><display-name>Fixture Guide</display-name></channel>" +
                "<programme channel='fixture.guide' start='${at(guideAnchor)}' stop='${at(guideAnchor + 2 * 3_600_000L)}'><title>Current programme</title></programme>" +
                "<programme channel='fixture.guide' start='${at(future)}' stop='${at(future + 3_600_000L)}'>" +
                "<title>Future programme</title><desc>Future episode details</desc></programme></tv>").encodeToByteArray()
        }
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
            methods.add("${request.substringBefore(' ')} $path")
            requestHeaders[path] = headers.toMap()
            if (path == "/") {
                client.getOutputStream().apply {
                    write("HTTP/1.1 302 Found\r\nLocation: /entry/catalog\r\nSet-Cookie: fixture_session=one; Path=/entry\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".encodeToByteArray())
                    flush()
                }
                return@use
            }
            val body = when (path) {
                "/fixture-addon/manifest.json" -> if (failAddonManifest.get()) ByteArray(0) else """{"id":"org.streambridge.fixture.livetv","version":"1.0.0","name":"Live fixture addon","types":["tv"],"resources":["catalog","stream"],"catalogs":[{"type":"tv","id":"news","name":"Channels","extra":[{"name":"skip"}]}]}""".encodeToByteArray()
                "/fixture-addon/catalog/tv/news.json" -> if (failAddonCatalog.get()) ByteArray(0) else
                    """{"metas":[{"id":"fixture-one","name":"Addon Fixture One","type":"tv"}]}""".encodeToByteArray()
                "/fixture-addon/catalog/tv/news/skip=1.json" ->
                    """{"metas":[{"id":"fixture-two","name":"Addon Fixture Two","type":"tv"}]}""".encodeToByteArray()
                "/fixture-addon/catalog/tv/news/skip=2.json" -> """{"metas":[]}""".encodeToByteArray()
                "/fixture-addon/stream/tv/fixture-one.json" -> """{"streams":[]}""".encodeToByteArray()
                "/fixture-addon/stream/tv/fixture-two.json" ->
                    """{"streams":[{"name":"720p","url":"http://127.0.0.1:$port/addon-video.mp4","behaviorHints":{"proxyHeaders":{"request":{"X-Fixture-Token":"addon-fixture"}}}}]}""".encodeToByteArray()
                "/protected.m3u" -> ("#EXTM3U\n#EXTINF:-1,Protected Fixture Channel\n" +
                    "#KODIPROP:inputstream.adaptive.license_type=org.w3.clearkey\n" +
                    "#KODIPROP:inputstream.adaptive.license_key=0123456789abcdef0123456789abcdef:fedcba9876543210fedcba9876543210\n" +
                    "/protected.mp4\n").encodeToByteArray()
                "/protected.mp4", "/addon-video.mp4" -> video
                "/entry/catalog" -> "<html><a href='list.m3u'>Open playlist</a></html>".encodeToByteArray()
                "/entry/list.m3u" -> if (headers["cookie"] == "fixture_session=one") {
                    ("#EXTM3U\n#EXTINF:-1 group-title=\"News\",Fixture News\n../news.mp4\n" +
                        "#EXTINF:-1 group-title=\"Sport\",Fixture Sport\n../sport.mp4\n").encodeToByteArray()
                } else ByteArray(0)
                "/list.m3u" -> ("#EXTM3U\n" +
                    "#EXTINF:-1 group-title=\"News\",Fixture News\n/news.mp4\n" +
                    "#EXTINF:-1 group-title=\"Sport\",Fixture Sport\n/sport.mp4\n").encodeToByteArray()
                "/format.xspf" -> """<playlist xmlns="http://xspf.org/ns/0/"><trackList><track><title>XSPF Fixture</title><location>/news.mp4</location></track></trackList></playlist>""".encodeToByteArray()
                "/format.otc" -> """{"provider":{},"categories":{},"channels":[{"name":"OTC Fixture","url":"/sport.mp4","headers":{"X-Fixture-Token":"fixture+token"}}]}""".encodeToByteArray()
                "/format.txt" -> "Text Fixture,http://127.0.0.1:$port/spare.mp4".encodeToByteArray()
                "/guide-list.m3u" -> ("#EXTM3U url-tvg=\"http://127.0.0.1:$port/fixture-guide.xml\"\n" +
                    "#EXTINF:-1 tvg-id=\"fixture.guide\",Fixture Guide\n/news.mp4\n").encodeToByteArray()
                "/guide-unmatched.m3u" -> ("#EXTM3U url-tvg=\"http://127.0.0.1:$port/fixture-guide.xml\"\n" +
                    "#EXTINF:-1,Unmatched Fixture\n/news.mp4\n").encodeToByteArray()
                "/fixture-guide.xml" -> guideXml()
                "/news.mp4", "/sport.mp4", "/spare.mp4", "/direct-channel" -> video
                "/recording", "/recording.m3u8", "/mislabelled" -> ("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:10\n" +
                    "#EXT-X-MEDIA-SEQUENCE:40\n#EXTINF:10,\n/segment0.ts\n" +
                    "#EXT-X-DISCONTINUITY\n#EXTINF:10,\n/segment1.ts\n#EXT-X-ENDLIST\n").encodeToByteArray()
                "/live.m3u8" -> ("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:10\n" +
                    "#EXT-X-MEDIA-SEQUENCE:40\n#EXTINF:10,\n/segment0.ts\n").encodeToByteArray()
                "/rolling.m3u8" -> {
                    val base = "#EXTM3U\n#EXT-X-VERSION:9\n#EXT-X-TARGETDURATION:2\n#EXT-X-MEDIA-SEQUENCE:40\n"
                    if ("/segment0.ts" !in requests) {
                        (base + "#EXT-X-PART-INF:PART-TARGET=0.5\n#EXTINF:2,\n/segment0.ts\n" +
                            "#EXT-X-PART:DURATION=0.5,URI=\"/incomplete.ts\"\n" +
                            "#EXT-X-PRELOAD-HINT:TYPE=PART,URI=\"/incomplete.ts\"\n").encodeToByteArray()
                    } else {
                        (base + "#EXT-X-SKIP:SKIPPED-SEGMENTS=1\n#EXT-X-GAP\n#EXTINF:2,\n/missing.ts\n" +
                            "#EXTINF:2,\n#EXT-X-BYTERANGE:${segment.size}@4\n/packed.ts\n#EXT-X-ENDLIST\n").encodeToByteArray()
                    }
                }
                "/packed.ts" -> ByteArray(4) + segment + ByteArray(4)
                "/encrypted.m3u8" -> ("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:10\n" +
                    "#EXT-X-MEDIA-SEQUENCE:40\n#EXT-X-KEY:METHOD=AES-128,URI=\"/key-one\"\n#EXTINF:10,\n/enc1.ts\n" +
                    "#EXT-X-KEY:METHOD=AES-128,URI=\"/key-two\",IV=0x83\n#EXTINF:10,\n/enc2.ts\n" +
                    "#EXT-X-KEY:METHOD=NONE\n#EXTINF:10,\n/segment0.ts\n#EXT-X-ENDLIST\n").encodeToByteArray()
                "/key-one" -> ByteArray(16) { it.toByte() }
                "/key-two" -> ByteArray(16) { (it + 16).toByte() }
                "/enc1.ts", "/enc2.ts" -> {
                    val first = path == "/enc1.ts"
                    val key = javax.crypto.spec.SecretKeySpec(ByteArray(16) { (it + if (first) 0 else 16).toByte() }, "AES")
                    val iv = javax.crypto.spec.IvParameterSpec(ByteArray(16).also { it[15] = if (first) 40 else 0x83.toByte() })
                    javax.crypto.Cipher.getInstance("AES/CBC/PKCS5Padding").run {
                        init(javax.crypto.Cipher.ENCRYPT_MODE, key, iv)
                        doFinal(segment)
                    }
                }
                "/segment0.ts", "/segment1.ts" -> segment
                else -> ByteArray(0)
            }
            val rangeStart = headers["range"]?.substringAfter("bytes=", "")?.substringBefore('-')?.toIntOrNull()
                ?.takeIf { it in body.indices }
            val start = rangeStart ?: 0
            val end = if (rangeStart == null) body.lastIndex else headers["range"]?.substringAfter('-', "")
                ?.toIntOrNull()?.coerceIn(start, body.lastIndex) ?: body.lastIndex
            val firstPackedRequest = path == "/packed.ts" && rangeAttempts.incrementAndGet() == 1
            val status = if (firstPackedRequest) "503 Service Unavailable" else if (path == "/recording" && request.startsWith("HEAD ")) "405 Method Not Allowed"
                else if (body.isEmpty()) "404 Not Found" else if (rangeStart != null) "206 Partial Content" else "200 OK"
            val output = client.getOutputStream()
            val range = if (rangeStart != null && !firstPackedRequest) "Content-Range: bytes $start-$end/${body.size}\r\n" else ""
            val contentType = if (path.endsWith(".json")) "application/json" else if (path == "/mislabelled") "text/plain" else if (path.endsWith(".m3u") || path.endsWith(".m3u8") || path == "/recording") "audio/x-mpegurl" else "video/mp4"
            val length = if (firstPackedRequest) 0 else end - start + 1
            output.write(("HTTP/1.1 $status\r\nContent-Type: $contentType\r\nContent-Length: $length\r\n" +
                "Accept-Ranges: bytes\r\n${range}Connection: close\r\n\r\n").encodeToByteArray())
            if (!request.startsWith("HEAD ")) output.write(body, start, length)
            output.flush()
        }

        override fun close() {
            running.set(false)
            socket.close()
            listener.join(5_000)
        }
    }
}
