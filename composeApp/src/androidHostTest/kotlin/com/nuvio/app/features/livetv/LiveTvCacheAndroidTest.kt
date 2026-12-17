package com.nuvio.app.features.livetv

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nuvio.app.core.storage.AppFileCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LiveTvCacheAndroidTest {
    @Before
    fun setUp() {
        AppFileCache.initialize(ApplicationProvider.getApplicationContext<Context>())
    }

    @Test
    fun channelMetadataSurvivesCacheRoundTrip() {
        val channel = LiveTvChannel(
            id = "channel-1",
            name = "Example News",
            streamUrl = "https://example.test/live?token=abc",
            logoUrl = "https://example.test/logo.png",
            group = "News",
            playlistId = "source",
            playlistName = "Example",
            headers = mapOf("User-Agent" to "Example player", "Referer" to "https://example.test/"),
            streamType = "hls",
            epgId = "example.news",
            channelNumber = 101,
            catchup = LiveTvCatchup(type = "append", source = "?utc={utc}", days = 7, correctionHours = 1.0),
        )
        LiveTvCacheStore.saveChannels(
            profileId = 1,
            signature = "test-signature",
            savedAtMillis = 123L,
            epgUrls = listOf("https://example.test/guide.xml"),
            channels = listOf(channel),
        )
        val cached = requireNotNull(LiveTvCacheStore.loadChannels(profileId = 1))
        assertEquals("test-signature", cached.signature)
        assertEquals(123L, cached.savedAtMillis)
        assertEquals(listOf("https://example.test/guide.xml"), cached.epgUrls)
        assertEquals(listOf(channel), cached.channels)
    }

    @Test
    fun channelCacheIsInvalidatedWhenSourceChanges() {
        val base = LiveTvUiState(playlists = listOf(LiveTvPlaylist(
            id = "source", name = "Source", type = LiveTvPlaylistType.Url, source = "https://example.test/a.m3u",
        )))
        val changed = base.copy(playlists = base.playlists.map { it.copy(source = "https://example.test/b.m3u") })
        assertNotEquals(liveTvChannelSourceSignature(base), liveTvChannelSourceSignature(changed))
    }
}
