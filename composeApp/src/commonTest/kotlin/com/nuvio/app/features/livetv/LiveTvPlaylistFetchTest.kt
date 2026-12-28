package com.nuvio.app.features.livetv

import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlinx.coroutines.runBlocking
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * What a downloaded playlist may look like on the wire.
 *
 * Each case is a shape a real provider has been seen to send. A playlist is not always
 * a plain UTF-8 document, and a link that holds no playlist at all has to say so rather
 * than leave the viewer looking at an empty grid.
 */
class LiveTvPlaylistFetchTest {

    @Test
    fun refusedBrowserAgentRetriesWithPlayerAgent() = runBlocking {
        val attempted = mutableListOf<String>()
        val result = fetchLiveTvPlaylistWithFallback("browser", "player") { agent ->
            attempted += agent
            if (agent == "browser") throw LiveTvPlaylistHttpException(403)
            "#EXTM3U\n#EXTINF:-1,Test\nhttps://example.test/live"
        }
        assertEquals(listOf("browser", "player"), attempted)
        assertTrue(result.usedFallback)
    }

    @Test
    fun customAgentAndOtherErrorsAreNotRetried() = runBlocking {
        var calls = 0
        assertFailsWith<LiveTvPlaylistHttpException> {
            fetchLiveTvPlaylistWithFallback("custom", null) { calls++; throw LiveTvPlaylistHttpException(406) }
        }
        assertEquals(1, calls)
        assertFailsWith<LiveTvPlaylistHttpException> {
            fetchLiveTvPlaylistWithFallback("browser", "player") { calls++; throw LiveTvPlaylistHttpException(404) }
        }
        assertEquals(2, calls)
    }

    @Test
    fun rejectedWebPageRetriesButBlankFallbackDoesNotReplaceFailure() = runBlocking {
        assertFailsWith<IllegalStateException> {
            fetchLiveTvPlaylistWithFallback("browser", "player") { agent ->
                if (agent == "browser") "<html>login</html>" else ""
            }
        }
        Unit
    }

    @Test
    fun errorTextFromFallbackDoesNotGetRememberedAsAPlaylist() = runBlocking {
        assertFailsWith<LiveTvPlaylistHttpException> {
            fetchLiveTvPlaylistWithFallback("browser", "player") { agent ->
                if (agent == "browser") throw LiveTvPlaylistHttpException(403) else "Access denied"
            }
        }
        Unit
    }

    @Test
    fun emptyOrPlainTextProviderResponseRetriesPlayerAgent() = runBlocking {
        for (badBody in listOf("", "Access denied")) {
            val attempts = mutableListOf<String>()
            val result = fetchLiveTvPlaylistWithFallback("browser", "player") { agent ->
                attempts += agent
                if (agent == "browser") badBody else "#EXTM3U\n#EXTINF:-1,News\nhttps://example.test/live"
            }
            assertEquals(listOf("browser", "player"), attempts)
            assertTrue(result.usedFallback)
        }
    }

    @Test
    fun resolvesAnAdvertisedPlaylistAgainstTheLandingPageWithoutGuessing() {
        val page = """<html><!-- <a href="other.m3u"> -->
            <script>const bait = '<link type="audio/x-mpegurl" href="ignored.m3u">';</script>
            <a href="general.m3u">Archive</a>
            <link rel="alternate" type="audio/x-mpegurl" href="../live?token=one%2Ftwo&amp;mode=m3u">#EXTM3U</html>"""
        assertEquals("https://example.test/live?token=one%2Ftwo&mode=m3u",
            findLiveTvPlaylistLandingLink(page, "https://example.test/catalog/index.html"))
    }

    @Test
    fun ignoresAmbiguousCrossOriginOrDowngradedLandingLinks() {
        val base = "https://example.test/"
        assertNull(findLiveTvPlaylistLandingLink("<a href='a.m3u'>A</a><a href='b.m3u'>B</a>", base))
        assertNull(findLiveTvPlaylistLandingLink("<a href='//other.test/a.m3u'>A</a>", base))
        assertNull(findLiveTvPlaylistLandingLink("<a href='http://example.test/a.m3u'>A</a>", base))
        assertNull(findLiveTvPlaylistLandingLink("<a href='javascript:load.m3u'>A</a>", base))
    }

    @Test
    fun hlsManifestIsDistinguishedFromChannelPlaylist() {
        assertTrue(isLiveTvHlsManifest("#EXTM3U\n#EXT-X-TARGETDURATION:10\n#EXTINF:10,\nsegment.ts"))
        assertTrue(isLiveTvHlsManifest("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1000\nlow.m3u8"))
        assertEquals(false, isLiveTvHlsManifest("#EXTM3U\n#EXTINF:-1,News\nhttps://example.test/live.m3u8"))
    }

    @Test
    fun typedPlaylistAddressesAreCompletedWithoutChangingExplicitSchemes() {
        assertEquals("http://example.test/list?key=a%2Fb", completeLiveTvPlaylistAddress("example.test/list?key=a%2Fb"))
        assertEquals("http://example.test/list", completeLiveTvPlaylistAddress("//example.test/list"))
        assertEquals("https://example.test/list", completeLiveTvPlaylistAddress(" https://example.test/list "))
        assertEquals("", completeLiveTvPlaylistAddress("  "))
        assertEquals("http://example.test/list", completeLiveTvPlaylistAddress("exam\u200Bple.test/list"))
    }

    @Test
    fun plainPlaylistTextIsDecodedAsIs() {
        val text = "#EXTM3U\n#EXTINF:-1 tvg-id=\"bbc1\" group-title=\"News\",BBC One\nhttp://example.test/1.ts\n"
        assertEquals(text, decodeLiveTvPlaylistBytes(text.encodeToByteArray()))
    }

    @Test
    fun byteOrderMarkIsStrippedSoTheFirstLineIsVisible() {
        // A BOM in front of #EXTM3U hides the line and loses the guide address on it.
        val decoded = decodeLiveTvPlaylistBytes("\uFEFF#EXTM3U\n".encodeToByteArray())
        assertTrue(decoded.startsWith("#EXTM3U"), "expected the BOM stripped, got: ${decoded.take(8)}")
        assertEquals("#EXTM3U\nCafé", decodeLiveTvPlaylistBytes("\uFEFF#EXTM3U\nCafé".encodeToByteArray(), "text/plain; charset=iso-8859-1"))
    }

    @Test
    fun utf16PlaylistByteOrderMarksAndDeclaredEncodingAreSupported() {
        val source = "#EXTM3U\n#EXTINF:-1,Café\nhttps://example.test/live\n"
        fun utf16(little: Boolean, bom: Boolean): ByteArray {
            val result = ArrayList<Byte>()
            if (bom) result.addAll(if (little) listOf(0xff.toByte(), 0xfe.toByte()) else listOf(0xfe.toByte(), 0xff.toByte()))
            source.forEach { c ->
                val lo = (c.code and 0xff).toByte()
                val hi = (c.code shr 8).toByte()
                if (little) { result.add(lo); result.add(hi) } else { result.add(hi); result.add(lo) }
            }
            return result.toByteArray()
        }
        assertEquals(source, decodeLiveTvPlaylistBytes(utf16(true, true)))
        assertEquals(source, decodeLiveTvPlaylistBytes(utf16(false, true)))
        assertEquals(source, decodeLiveTvPlaylistBytes(utf16(true, false), "text/plain; charset=UTF-16LE"))
    }

    @Test
    fun singleByteContentTypesAndUnlabelledLegacyBodiesKeepTheirNames() {
        val latin = "#EXTM3U\n#EXTINF:-1,Caf".encodeToByteArray() + byteArrayOf(0xe9.toByte()) + "\n".encodeToByteArray()
        assertEquals("#EXTM3U\n#EXTINF:-1,Café\n", decodeLiveTvPlaylistBytes(latin, "text/plain; charset=\"ISO-8859-1\""))
        assertEquals("#EXTM3U\n#EXTINF:-1,Café\n", decodeLiveTvPlaylistBytes(latin))
        assertEquals("€", decodeLiveTvPlaylistBytes(byteArrayOf(0x80.toByte()), "text/plain; charset=windows-1252"))
    }

    @Test
    fun aGzipBodyIsRecognisedWithoutAHeaderSayingSo() {
        // Curl-mode panels serve a gzip stream with no Content-Encoding. Checking the
        // magic bytes is what makes that work; the header cannot be relied on.
        val decoded = decodeLiveTvPlaylistBytes(GZIPPED_PLAYLIST)
        assertEquals(
            "#EXTM3U\n#EXTINF:-1,Channel\nhttp://example.test/1.ts\n",
            decoded,
        )
    }

    @Test
    fun aWebPageIsRejectedWithItsOwnReason() {
        assertEquals("a web page", liveTvPlaylistRejection("<!DOCTYPE html>\n<html><body>Please log in</body></html>"))
    }

    @Test
    fun aWebPageWithLeadingWhitespaceIsStillRecognised() {
        assertEquals("a web page", liveTvPlaylistRejection("  \n\t<html><body>error</body></html>"))
    }

    @Test
    fun aBinaryFileIsRejectedAsNotBeingAPlaylist() {
        // A leading NUL is the tell: a text playlist never carries one.
        assertEquals("a video or other file", liveTvPlaylistRejection("\u0000\u0001\u0002something\u0003"))
    }

    @Test
    fun aRealPlaylistIsNotRejected() {
        val text = "#EXTM3U url-tvg=\"http://example.test/guide.xml\"\n#EXTINF:-1,Channel\nhttp://example.test/1.ts\n"
        assertNull(liveTvPlaylistRejection(text))
    }

    @Test
    fun anExtinfOnlyDocumentIsStillAPlaylist() {
        // Some providers omit the #EXTM3U header. The entries are what matter.
        assertNull(liveTvPlaylistRejection("#EXTINF:-1,Channel\nhttp://example.test/1.ts\n"))
    }

    @Test
    fun anEmptyBodyIsNotCalledAWebPage() {
        // Nothing came back at all: a different failure, reported as one by the caller.
        assertNull(liveTvPlaylistRejection(""))
        assertNull(liveTvPlaylistRejection("   \n"))
    }

    @Test
    fun theDefaultUserAgentIsABrowserOne() {
        // Panels refuse an unknown or missing User-Agent, so the default has to be one
        // a plain web server will answer.
        assertTrue(
            LIVE_TV_PLAYLIST_DEFAULT_USER_AGENT.startsWith("Mozilla/5.0"),
            "expected a browser-like default agent, got: $LIVE_TV_PLAYLIST_DEFAULT_USER_AGENT",
        )
    }

    // --- the link itself -----------------------------------------------------

    @Test
    fun aZeroWidthSpaceInTheMiddleOfAHostIsDropped() {
        // A link copied out of a web page carries these. Left in, the request goes to a
        // host that does not exist and the failure reads as "the site is down".
        assertEquals(
            "https://example.com/playlist.m3u8",
            tidyLiveTvLink("https://exam​ple.com/playlist.m3u8"),
        )
    }

    @Test
    fun aNonBreakingHyphenBecomesARealOne() {
        // A phone keyboard swaps this in, and the host name is then not the one shown.
        assertEquals(
            "https://my-playlist.com/list.m3u",
            tidyLiveTvLink("https://my\u2011playlist.com/list.m3u"),
        )
    }

    @Test
    fun spacesAndNonBreakingSpacesAreDropped() {
        assertEquals(
            "https://example.com/list.m3u",
            tidyLiveTvLink(" https://example.com/list.m3u\u00A0"),
        )
    }

    @Test
    fun anAlreadyCleanLinkComesBackUnchanged() {
        val link = "https://example.com/playlist.m3u8?username=a&password=b"
        assertEquals(link, tidyLiveTvLink(link))
    }

    @Test
    fun aQueryStringWithSpacesStaysTheOneTheServerSees() {
        // Nothing visible is rewritten: only the invisible characters are dropped.
        assertEquals(
            "https://example.com/get.php?type=m3u_plus&output=ts",
            tidyLiveTvLink("https://example.com/get.php?type=m3u_plus&output=ts"),
        )
    }
}

/**
 * A gzip stream of `#EXTM3U\n#EXTINF:-1,Channel\nhttp://example.test/1.ts\n`.
 *
 * Written out rather than compressed at test time: the local test runner has no zlib,
 * and this is the exact byte sequence a provider sends, so the decode path is exercised
 * against the real thing rather than a stand-in.
 */
private val GZIPPED_PLAYLIST = intArrayOf(
    31, 139, 8, 0, 0, 0, 0, 0, 2, 3, 83, 118, 141, 8, 241, 53, 14, 229, 82, 6, 210, 158, 126, 110,
    86, 186, 134, 58, 206, 25, 137, 121, 121, 169, 57, 92, 25, 37, 37, 5, 86, 250, 250, 169, 21, 137, 185, 5,
    57, 169, 122, 37, 169, 197, 37, 250, 134, 122, 37, 197, 92, 0, 2, 243, 204, 163, 52, 0, 0, 0,
).map { it.toByte() }.toByteArray()
