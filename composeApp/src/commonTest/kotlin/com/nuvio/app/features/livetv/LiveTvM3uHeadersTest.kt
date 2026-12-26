package com.nuvio.app.features.livetv

import kotlin.test.Test
import kotlin.test.assertEquals

class LiveTvM3uHeadersTest {

    @Test
    fun channelsWithoutOptionsAreOpenedWithVlcUserAgent() {
        val channel = parseM3uPlaylist(
            """
            #EXTM3U
            #EXTINF:-1 tvg-id="news" group-title="News",News HD
            http://example.com/live/1.ts
            """.trimIndent(),
        ).single()

        assertEquals("http://example.com/live/1.ts", channel.streamUrl)
        assertEquals(mapOf("User-Agent" to LIVE_TV_STREAM_USER_AGENT), channel.headers)
    }

    @Test
    fun kodiOptionsAreHeadersNotPartOfTheLink() {
        val channel = parseM3uPlaylist(
            """
            #EXTM3U
            #EXTINF:-1,Sports
            https://example.com/hls/sports.m3u8|User-Agent=Mozilla%2F5.0%20(SMART-TV)&Referer=https://example.com/
            """.trimIndent(),
        ).single()

        assertEquals("https://example.com/hls/sports.m3u8", channel.streamUrl)
        assertEquals("Mozilla/5.0 (SMART-TV)", channel.headers["User-Agent"])
        assertEquals("https://example.com/", channel.headers["Referer"])
    }

    @Test
    fun vlcOptionsApplyToTheNextChannelOnly() {
        val channels = parseM3uPlaylist(
            """
            #EXTM3U
            #EXTINF:-1,First
            #EXTVLCOPT:http-user-agent=CustomAgent/1.0
            #EXTVLCOPT:http-referrer=https://ref.example/
            #EXTHTTP:{"Origin":"https://origin.example"}
            http://example.com/first.ts
            #EXTINF:-1,Second
            http://example.com/second.ts
            """.trimIndent(),
        )

        assertEquals(
            mapOf(
                "User-Agent" to "CustomAgent/1.0",
                "Referer" to "https://ref.example/",
                "Origin" to "https://origin.example",
            ),
            channels[0].headers,
        )
        assertEquals(mapOf("User-Agent" to LIVE_TV_STREAM_USER_AGENT), channels[1].headers)
    }

    @Test
    fun aPlaylistAgentIsUsedForChannelsThatHaveNoneOfTheirOwn() {
        // A panel configured for one player only serves its streams to that player, so
        // the agent typed against the playlist has to reach the channels it declares.
        val playlist = LiveTvPlaylist(
            id = "p1",
            name = "Provider",
            type = LiveTvPlaylistType.Url,
            source = "https://example.com/list.m3u",
            userAgent = "TiviMate/4.7.0",
        )
        val channels = parseM3uPlaylist(
            """
            #EXTM3U
            #EXTINF:-1,First
            http://example.com/first.ts
            #EXTINF:-1,Second
            #EXTVLCOPT:http-user-agent=OwnAgent/1.0
            http://example.com/second.ts
            """.trimIndent(),
            playlist,
        )

        assertEquals(mapOf("User-Agent" to "TiviMate/4.7.0"), channels[0].headers)
        // The channel's own agent wins over the playlist's.
        assertEquals(mapOf("User-Agent" to "OwnAgent/1.0"), channels[1].headers)
    }

    @Test
    fun aPlaylistWithNoAgentLeavesTheDefaultStreamAgentInPlace() {
        // Not the browser agent the download uses: that would replace the player agent
        // every channel already opens with, for every playlist.
        val playlist = LiveTvPlaylist(
            id = "p1",
            name = "Provider",
            type = LiveTvPlaylistType.Url,
            source = "https://example.com/list.m3u",
        )
        val channel = parseM3uPlaylist(
            """
            #EXTM3U
            #EXTINF:-1,First
            http://example.com/first.ts
            """.trimIndent(),
            playlist,
        ).single()

        assertEquals(mapOf("User-Agent" to LIVE_TV_STREAM_USER_AGENT), channel.headers)
    }

    @Test
    fun aPlaylistsAgentIsNotTheBrowserAgent() {
        assertEquals("", LiveTvPlaylist("p", "n", LiveTvPlaylistType.Url, "u").effectiveUserAgent)
        assertEquals(
            "SomeAgent/1.0",
            LiveTvPlaylist("p", "n", LiveTvPlaylistType.Url, "u", userAgent = "  SomeAgent/1.0 ").effectiveUserAgent,
        )
    }
    @Test
    fun sharedUrlWithDifferentGroupsAndHeadersKeepsBothChannels() {
        val channels = parseM3uPlaylist(
            """
            #EXTM3U
            #EXTINF:-1 group-title="News",One
            #EXTVLCOPT:http-user-agent=First
            https://example.test/live
            #EXTINF:-1 group-title="Sports",Two
            #EXTVLCOPT:http-user-agent=Second
            https://example.test/live
            """.trimIndent(),
        )
        assertEquals(listOf("News", "Sports"), channels.map { it.group })
        assertEquals(listOf("First", "Second"), channels.map { it.headers["User-Agent"] })
        assertEquals(2, channels.map { it.id }.toSet().size)
    }

}
