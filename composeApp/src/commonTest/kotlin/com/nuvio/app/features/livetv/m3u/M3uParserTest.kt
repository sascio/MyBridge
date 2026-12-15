package com.nuvio.app.features.livetv.m3u

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Playlist-format compatibility.
 *
 * Each case here stands for something a real provider does that a naive reader gets
 * wrong. They are deliberately about *shapes* rather than any one website: the point
 * is that a playlist built from these pieces loads correctly, not that a particular
 * host is special-cased.
 */
class M3uParserTest {
    @Test
    fun relativeLinksResolveAgainstRedirectedPlaylistWithoutLeakingItsQuery() {
        val parsed = M3uParser.parse(
            "#EXTM3U url-tvg=\"../guide.xml\"\n" +
                "#EXTINF:-1 tvg-logo=\"/logos/one.png\" group-title=\"News\",One\n" +
                "../live/one.m3u8?token=stream\n",
            baseUrl = "https://example.test/dir/lists/index?token=playlist",
        )
        assertEquals(listOf("https://example.test/dir/guide.xml"), parsed.epgUrls)
        val channel = parsed.channels.single()
        assertEquals("https://example.test/dir/live/one.m3u8?token=stream", channel.streamUrl)
        assertEquals("https://example.test/logos/one.png", channel.logoUrl)
        assertEquals("News", channel.group)
    }

    @Test
    fun relativePathsKeepMeaningfulRepeatedSlashes() {
        val parsed = M3uParser.parse("#EXTM3U\n#EXTINF:-1,One\n../live//one.ts\n", baseUrl = "https://example.test/dir/list")
        assertEquals("https://example.test/live//one.ts", parsed.channels.single().streamUrl)
    }

    @Test
    fun queryAndFragmentReferencesRetainTheBasePathCorrectly() {
        val parsed = M3uParser.parse(
            "#EXTM3U\n#EXTINF:-1,Query\n?other=2\n#EXTINF:-1,Fragment\n#section\n",
            baseUrl = "https://example.test/a/list?token=1",
        )
        assertEquals("https://example.test/a/list?other=2", parsed.channels.first().streamUrl)
        // A fragment-only line is an M3U comment, not a playable channel.
        assertEquals(1, parsed.channels.size)
    }

    @Test
    fun basicM3uWithoutExtinfStillImportsUrls() {
        val parsed = M3uParser.parse("#EXTM3U\nhttps://example.test/live/one.ts\nhttps://example.test/live/two.ts\n")
        assertEquals(listOf("one.ts", "two.ts"), parsed.channels.map { it.name })
        assertEquals(2, parsed.channels.size)
    }

    @Test
    fun protocolRelativeAndAbsoluteLinksKeepTheirOwnHosts() {
        val parsed = M3uParser.parse(
            "#EXTM3U\n#EXTINF:-1,One\n//cdn.test/live\n#EXTINF:-1,Two\nrtsp://stream.test/live\n",
            baseUrl = "https://user:pass@example.test/catalog/index.m3u?secret=x",
        )
        assertEquals("https://cdn.test/live", parsed.channels[0].streamUrl)
        assertEquals("rtsp://stream.test/live", parsed.channels[1].streamUrl)
    }

    private fun one(extinf: String, url: String = "http://example.test/stream/1.ts"): ParsedM3uChannel {
        val playlist = M3uParser.parse("#EXTM3U\n$extinf\n$url\n")
        assertEquals(1, playlist.channels.size, "expected exactly one channel from:\n$extinf")
        return playlist.channels.single()
    }

    // --- attributes ---------------------------------------------------------

    @Test
    fun unquotedAttributesAreRead() {
        // A quoted-value-only reader loses every one of these.
        val channel = one("#EXTINF:-1 tvg-id=bbc1 tvg-logo=http://logo.test/1.png group-title=News, BBC One")
        assertEquals("BBC One", channel.name)
        assertEquals("bbc1", channel.epgId)
        assertEquals("http://logo.test/1.png", channel.logoUrl)
        assertEquals("News", channel.group)
    }

    @Test
    fun spacesAroundTheEqualsSignAreTolerated() {
        val channel = one("#EXTINF:-1 tvg-id = \"bbc1\" group-title = \"News\" , BBC One")
        assertEquals("bbc1", channel.epgId)
        assertEquals("News", channel.group)
        assertEquals("BBC One", channel.name)
    }

    @Test
    fun singleQuotedValuesAreRead() {
        val channel = one("#EXTINF:-1 tvg-id='bbc1' group-title='News', BBC One")
        assertEquals("bbc1", channel.epgId)
        assertEquals("News", channel.group)
    }

    @Test
    fun aKeyInsideAnotherValueIsNotMistakenForTheAttribute() {
        // The channel is literally called 'group-title="Fake"'. A substring search for
        // `group-title="` finds it in the *name* and reports the wrong group.
        val channel = one("#EXTINF:-1 group-title=\"Real\", A show about group-title=\"Fake\"")
        assertEquals("Real", channel.group)
        assertEquals("A show about group-title=\"Fake\"", channel.name)
    }

    @Test
    fun anUnterminatedQuoteDoesNotBreakTheRestOfThePlaylist() {
        // There is no way to know where an unterminated value ends, so this line is
        // genuinely lossy - but it must stay lossy for *that line only* and never
        // throw, because one malformed entry in a 100k-entry playlist would otherwise
        // cost every channel after it. The name falls back rather than being dropped.
        val playlist = M3uParser.parse(
            """
            #EXTM3U
            #EXTINF:-1 group-title="News, Broken
            http://example.test/1.ts
            #EXTINF:-1 tvg-id="good", Intact
            http://example.test/2.ts
            """.trimIndent(),
        )
        assertEquals(2, playlist.channels.size)
        assertEquals("good", playlist.channels[1].epgId)
        assertEquals("Intact", playlist.channels[1].name)
    }

    @Test
    fun aChannelNameContainingACommaSurvives() {
        val channel = one("#EXTINF:-1 tvg-id=\"nws\", News, Weather & Sport")
        assertEquals("News, Weather & Sport", channel.name)
    }

    @Test
    fun theDisplayNameFollowsTheFirstCommaOutsideQuotes() {
        assertEquals("BBC One", M3uAttributes.displayName("#EXTINF:-1 tvg-id=\"a,b\", BBC One"))
        assertEquals("", M3uAttributes.displayName("#EXTINF:-1 tvg-id=\"a,b\""))
    }

    @Test
    fun aNameFallsBackToTvgNameThenToAPlaceholder() {
        assertEquals("Fallback", one("#EXTINF:-1 tvg-name=\"Fallback\",").name)
        assertEquals("Channel", one("#EXTINF:-1,").name)
    }

    // --- #EXTM3U header -----------------------------------------------------

    @Test
    fun guideAddressesAreReadFromTheHeaderInEveryForm() {
        val playlist = M3uParser.parse(
            """
            #EXTM3U x-tvg-url="http://epg.test/a.xml,http://epg.test/b.xml" url-tvg=http://epg.test/c.xml
            #EXTINF:-1,One
            http://example.test/1.ts
            """.trimIndent(),
        )
        assertEquals(
            listOf("http://epg.test/a.xml", "http://epg.test/b.xml", "http://epg.test/c.xml"),
            playlist.epgUrls,
        )
    }

    @Test
    fun aByteOrderMarkDoesNotHideTheHeader() {
        val playlist = M3uParser.parse(
            "\uFEFF#EXTM3U url-tvg=\"http://epg.test/a.xml\"\n#EXTINF:-1,One\nhttp://example.test/1.ts\n",
        )
        assertEquals(listOf("http://epg.test/a.xml"), playlist.epgUrls)
        assertEquals(1, playlist.channels.size)
    }

    @Test
    fun playlistWideCatchupIsAHeaderDefaultThatAChannelOverrides() {
        val playlist = M3uParser.parse(
            """
            #EXTM3U catchup="append" catchup-days="7" catchup-source="?utc={utc}"
            #EXTINF:-1,Inherits
            http://example.test/1.ts
            #EXTINF:-1 catchup-days="2" catchup-source="?start={utc}", Overrides
            http://example.test/2.ts
            """.trimIndent(),
        )
        val inherits = playlist.channels[0].catchup
        assertNotNull(inherits)
        assertEquals("append", inherits.type)
        assertEquals(7, inherits.days)
        assertEquals("?utc={utc}", inherits.source)

        val overrides = playlist.channels[1].catchup
        assertNotNull(overrides)
        assertEquals(2, overrides.days)
        assertEquals("?start={utc}", overrides.source)
    }

    // --- groups -------------------------------------------------------------

    @Test
    fun extGrpSuppliesTheGroupWhenGroupTitleIsAbsent() {
        val playlist = M3uParser.parse("#EXTM3U\n#EXTINF:-1,One\n#EXTGRP:Sport\nhttp://example.test/1.ts\n")
        assertEquals("Sport", playlist.channels.single().group)
    }

    @Test
    fun groupTitleWinsOverExtGrp() {
        val playlist = M3uParser.parse(
            "#EXTM3U\n#EXTINF:-1 group-title=\"News\", One\n#EXTGRP:Sport\nhttp://example.test/1.ts\n",
        )
        assertEquals("News", playlist.channels.single().group)
    }

    @Test
    fun onlyTheFirstOfSemicolonSeparatedGroupsIsUsed() {
        assertEquals("News", one("#EXTINF:-1 group-title=\"News;Sport\" , One").group)
    }

    // --- request headers ----------------------------------------------------

    @Test
    fun vlcOptionsBeforeExtinfStillApply() {
        // Header directives written *above* #EXTINF used to be discarded, so those
        // channels were requested without their User-Agent and refused.
        val channel = one(
            "#EXTVLCOPT:http-user-agent=Mozilla/5.0\n#EXTINF:-1,One",
        )
        assertEquals("Mozilla/5.0", channel.headers["User-Agent"])
    }

    @Test
    fun vlcOptionsAfterExtinfApply() {
        val channel = one("#EXTINF:-1,One\n#EXTVLCOPT:http-referrer=http://ref.test/")
        assertEquals("http://ref.test/", channel.headers["Referer"])
    }

    @Test
    fun exthttpJsonHeadersAreRead() {
        val channel = one("#EXTINF:-1,One\n#EXTHTTP:{\"User-Agent\":\"Agent/1.0\",\"Referer\":\"http://ref.test/\"}")
        assertEquals("Agent/1.0", channel.headers["User-Agent"])
        assertEquals("http://ref.test/", channel.headers["Referer"])
    }

    @Test
    fun inlinePipeHeadersAreReadAndStrippedFromTheUrl() {
        val channel = one(
            "#EXTINF:-1,One",
            "http://example.test/1.ts|User-Agent=Agent%2F1.0&Referer=http%3A%2F%2Fref.test%2F",
        )
        assertEquals("http://example.test/1.ts", channel.streamUrl)
        assertEquals("Agent/1.0", channel.headers["User-Agent"])
        assertEquals("http://ref.test/", channel.headers["Referer"])
    }

    @Test
    fun headerValuesDecodeUtf8BytesAndPreserveMalformedEscapes() {
        assertEquals("café 東京", percentDecode("caf%C3%A9+%E6%9D%B1%E4%BA%AC"))
        assertEquals("é%ZZ", percentDecode("%C3%A9%ZZ"))
        assertEquals("café", percentDecode("caf%E9"))
        val parsed = M3uParser.parse(
            "#EXTM3U\n#EXTINF:-1,One\nhttps://example.test/live|X-Name=caf%C3%A9\n",
        )
        assertEquals("café", parsed.channels.single().headers["X-Name"])
    }

    @Test
    fun headerStringsDecodeAsFormEncoding() {
        // Kodi/TiviMate write header strings form-urlencoded, so '+' is a space. A
        // literal '+' in a User-Agent is far rarer than '+'-for-space, and decoding it
        // the other way leaves every header from such a playlist visibly wrong.
        assertEquals("Mozilla/5.0 (X11; Linux) Chrome/120", percentDecode("Mozilla%2F5.0+%28X11%3B+Linux%29+Chrome%2F120"))
    }

    @Test
    fun aMalformedEscapeIsLeftAloneRatherThanLost() {
        // Throwing here would discard the whole header; keeping it raw is recoverable.
        assertEquals("100% sold", percentDecode("100% sold"))
        assertEquals("a%ZZb", percentDecode("a%ZZb"))
    }

    @Test
    fun kodiStreamHeadersAreHeadersNotDrm() {
        val channel = one(
            "#KODIPROP:inputstream.adaptive.stream_headers=User-Agent=Agent/1.0&Referer=http://ref.test/\n" +
                "#EXTINF:-1,One",
        )
        assertEquals("Agent/1.0", channel.headers["User-Agent"])
        assertEquals("http://ref.test/", channel.headers["Referer"])
        assertNull(channel.drm, "stream_headers must not be read as a DRM scheme")
    }

    @Test
    fun aHeaderDirectiveWithNoEntryFollowingItProducesNoChannel() {
        // A directive is not a channel: a trailing #KODIPROP at the end of a playlist
        // must not materialise a phantom entry with no stream.
        val playlist = M3uParser.parse(
            "#EXTM3U\n#EXTINF:-1,One\nhttp://example.test/1.ts\n#KODIPROP:inputstream.adaptive.stream_headers=User-Agent=x\n",
        )
        assertEquals(1, playlist.channels.size)
    }

    // --- DRM ----------------------------------------------------------------

    @Test
    fun aWidevineLicenceIsCarriedThrough() {
        val channel = one(
            "#KODIPROP:inputstream.adaptive.license_type=com.widevine.alpha\n" +
                "#KODIPROP:inputstream.adaptive.license_key=https://lic.test/wv|Authorization=Bearer%20abc|R{SSM}|\n" +
                "#EXTINF:-1,Protected Channel",
        )
        val drm = assertNotNull(channel.drm)
        assertEquals("widevine", drm.scheme)
        assertEquals("https://lic.test/wv", drm.license)
        assertEquals("Bearer abc", drm.licenseHeaders["Authorization"])
    }

    @Test
    fun clearKeyKeepsItsKeyMaterial() {
        val channel = one(
            "#KODIPROP:inputstream.adaptive.license_type=clearkey\n" +
                "#KODIPROP:inputstream.adaptive.license_key=abc123:def456\n" +
                "#EXTINF:-1,ClearKey Channel",
        )
        val drm = assertNotNull(channel.drm)
        assertEquals("clearkey", drm.scheme)
        assertEquals("abc123:def456", drm.license)
    }

    @Test
    fun aLicencelessWidevineEntryCannotFallBackToClearPlayback() {
        val channel = one(
            "#KODIPROP:inputstream.adaptive.license_type=com.widevine.alpha\n" +
                "#EXTINF:-1,Protected Channel",
        )
        val playback = assertNotNull(channel.drm).toPlaybackDrm()
        assertEquals(com.nuvio.app.features.player.PlaybackDrmScheme.Unsupported, playback.scheme)
    }

    // --- structure ----------------------------------------------------------

    @Test
    fun headersDoNotLeakFromOneChannelToTheNext() {
        val playlist = M3uParser.parse(
            """
            #EXTM3U
            #EXTINF:-1,With
            #EXTVLCOPT:http-user-agent=Agent/1.0
            http://example.test/1.ts
            #EXTINF:-1,Without
            http://example.test/2.ts
            """.trimIndent(),
        )
        assertEquals("Agent/1.0", playlist.channels[0].headers["User-Agent"])
        assertTrue(playlist.channels[1].headers.isEmpty(), "the next channel must not inherit headers")
    }

    @Test
    fun unknownDirectivesAreIgnoredRatherThanBecomingChannels() {
        val playlist = M3uParser.parse(
            """
            #EXTM3U
            #EXTVLCOPT:http-user-agent=Agent/1.0
            #PLAYLIST:Something
            #EXTINF:-1,One
            http://example.test/1.ts
            """.trimIndent(),
        )
        assertEquals(1, playlist.channels.size)
        assertEquals("http://example.test/1.ts", playlist.channels.single().streamUrl)
    }

    @Test
    fun aStreamUrlWithAQueryStringIsKeptIntact() {
        val channel = one("#EXTINF:-1,One", "http://example.test/live/1.m3u8?token=abc&exp=123")
        assertEquals("http://example.test/live/1.m3u8?token=abc&exp=123", channel.streamUrl)
    }

    @Test
    fun channelNumbersAndShiftAreRead() {
        val channel = one("#EXTINF:-1 tvg-chno=\"101\" tvg-shift=\"+2\", One")
        assertEquals(101, channel.channelNumber)
        assertEquals(120, channel.shiftMinutes)
    }

    @Test
    fun anAbsurdShiftIsIgnoredRatherThanApplied() {
        // A misread attribute must not shift a guide by days.
        assertEquals(0, one("#EXTINF:-1 tvg-shift=\"500\", One").shiftMinutes)
    }

    @Test
    fun theSkipHookCanDropEntriesBeforeTheyAreBuilt() {
        var consulted = 0
        val playlist = M3uParser.parse(
            """
            #EXTM3U
            #EXTINF:-1,Movie
            http://example.test/movie/1.mp4
            #EXTINF:-1,Live
            http://example.test/live/1.ts
            """.trimIndent(),
            skip = { url -> consulted++; url.contains("/movie/") },
        )
        assertEquals(2, consulted)
        assertEquals(listOf("Live"), playlist.channels.map { it.name })
    }

    // --- whole-playlist -----------------------------------------------------

    @Test
    fun aPlaylistMixingEveryShapeParsesCompletely() {
        val playlist = M3uParser.parse(
            """
            #EXTM3U url-tvg="http://epg.test/a.xml" catchup-days="3"
            #EXTINF:-1 tvg-id="one" tvg-logo="http://logo.test/1.png" group-title="News", One
            #EXTVLCOPT:http-user-agent=Agent/1.0
            http://example.test/1.ts
            #EXTINF:-1 tvg-id=two group-title = Sport , Two
            http://example.test/2.m3u8|Referer=http%3A%2F%2Fref.test%2F
            #EXTINF:-1 tvg-id='three', Three, with a comma
            http://example.test/3.ts
            """.trimIndent(),
        )
        assertEquals(3, playlist.channels.size)
        assertEquals(listOf("One", "Two", "Three, with a comma"), playlist.channels.map { it.name })
        assertEquals(listOf("News", "Sport", null), playlist.channels.map { it.group })
        assertEquals("http://ref.test/", playlist.channels[1].headers["Referer"])
        assertEquals(listOf("http://epg.test/a.xml"), playlist.epgUrls)
        // The playlist-wide archive applies to every channel.
        assertTrue(playlist.channels.all { it.catchup?.days == 3 })
    }

    @Test
    fun anEmptyPlaylistYieldsNothingRatherThanFailing() {
        val playlist = M3uParser.parse("")
        assertTrue(playlist.channels.isEmpty())
        assertTrue(playlist.epgUrls.isEmpty())
    }

    @Test
    fun aPlaylistWithNoHeaderStillParsesItsChannels() {
        val playlist = M3uParser.parse("#EXTINF:-1,One\nhttp://example.test/1.ts\n")
        assertEquals(1, playlist.channels.size)
    }
}
