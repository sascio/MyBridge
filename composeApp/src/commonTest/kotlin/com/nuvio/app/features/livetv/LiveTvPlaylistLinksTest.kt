package com.nuvio.app.features.livetv

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Playlist link handling, ported from the reference `PlaylistSource` companion.
 *
 * These are the failures a viewer reports as "the playlist doesn't work": a dash that looked
 * fine on their phone, a pasted URL with an invisible character, or a provider whose HLS-only
 * links need rewriting before the app can play them.
 */
class LiveTvPlaylistLinksTest {

    // ---- tidying what a keyboard or chat app produced ----

    @Test
    fun `long dashes become a real hyphen`() {
        // U+2010 hyphen, U+2013 en dash, U+2212 minus, U+FF0D fullwidth hyphen.
        assertEquals("my-server.tv", LiveTvPlaylistLinks.tidyLink("my\u2010server.tv"))
        assertEquals("my-server.tv", LiveTvPlaylistLinks.tidyLink("my\u2013server.tv"))
        assertEquals("my-server.tv", LiveTvPlaylistLinks.tidyLink("my\u2212server.tv"))
        assertEquals("my-server.tv", LiveTvPlaylistLinks.tidyLink("my\uFF0Dserver.tv"))
    }

    @Test
    fun `invisible paste characters are dropped`() {
        assertEquals("http://a.tv/x", LiveTvPlaylistLinks.tidyLink("http://a.tv/x\u200B"))
        assertEquals("http://a.tv/x", LiveTvPlaylistLinks.tidyLink(" http://a.tv/x "))
        assertEquals("http://a.tv/x", LiveTvPlaylistLinks.tidyLink("http://a.tv/x\uFEFF"))
    }

    // ---- switching a live link between TS and HLS ----

    @Test
    fun `an xtream style link has its ending switched`() {
        val ts = "http://host:8080/live/user/pass/1234.ts"
        assertEquals("http://host:8080/live/user/pass/1234.m3u8", LiveTvPlaylistLinks.streamLinkAs(ts, "m3u8"))
        assertEquals(ts, LiveTvPlaylistLinks.streamLinkAs(ts, "ts"))
    }

    @Test
    fun `a link already in the wanted format is unchanged`() {
        val hls = "http://host/live/u/p/99.m3u8"
        assertEquals(hls, LiveTvPlaylistLinks.streamLinkAs(hls, "m3u8"))
    }

    @Test
    fun `a dispatcharr proxy link takes the format as a parameter`() {
        val link = "http://host/proxy/ts/stream/abc"
        assertEquals(
            "http://host/proxy/ts/stream/abc?output_format=hls",
            LiveTvPlaylistLinks.streamLinkAs(link, "m3u8"),
        )
        assertEquals(
            "http://host/proxy/ts/stream/abc?output_format=mpegts",
            LiveTvPlaylistLinks.streamLinkAs(link, "ts"),
        )
    }

    @Test
    fun `an existing format parameter is replaced, not duplicated`() {
        val link = "http://host/x/y?output_format=mpegts&token=1"
        assertEquals(
            "http://host/x/y?token=1&output_format=hls",
            LiveTvPlaylistLinks.streamLinkAs(link, "m3u8"),
        )
    }

    @Test
    fun `a link of an unknown shape is left alone`() {
        // Guessing at a provider's URL would break a link that already worked.
        val odd = "http://host/some/other/live.ts"
        assertEquals(odd, LiveTvPlaylistLinks.streamLinkAs(odd, "m3u8"))
    }

    @Test
    fun `a query string is preserved when the ending changes`() {
        val link = "http://host/live/u/p/7.ts?token=abc"
        assertEquals(
            "http://host/live/u/p/7.m3u8?token=abc",
            LiveTvPlaylistLinks.streamLinkAs(link, "m3u8"),
        )
    }

    @Test
    fun `hls requested through a parameter is recognised`() {
        assertTrue(LiveTvPlaylistLinks.asksForHls("http://h/x?output_format=hls"))
        assertTrue(LiveTvPlaylistLinks.asksForHls("http://h/x?a=1&output_format=m3u8"))
        assertFalse(LiveTvPlaylistLinks.asksForHls("http://h/x?output_format=mpegts"))
        assertFalse(LiveTvPlaylistLinks.asksForHls("http://h/x/1.m3u8"))
    }

    // ---- cleaning the server box ----

    @Test
    fun `a bare host and port gets a scheme`() {
        assertEquals("http://my.tv:8080", LiveTvPlaylistLinks.cleanXtreamServer("my.tv:8080"))
    }

    @Test
    fun `a pasted api url is reduced to its origin`() {
        assertEquals(
            "http://my.tv:8080",
            LiveTvPlaylistLinks.cleanXtreamServer("http://my.tv:8080/player_api.php?username=a&password=b"),
        )
        assertEquals(
            "https://my.tv",
            LiveTvPlaylistLinks.cleanXtreamServer("https://my.tv/get.php?username=a"),
        )
    }

    @Test
    fun `a dash the keyboard mangled is repaired in the hostname`() {
        // This is not cosmetic: the hostname itself is wrong without it.
        assertEquals("http://my-server.tv:8080", LiveTvPlaylistLinks.cleanXtreamServer("my\u2010server.tv:8080"))
    }

    @Test
    fun `a non-ascii hostname character becomes a hyphen rather than breaking the url`() {
        assertEquals("http://my-server.tv", LiveTvPlaylistLinks.cleanXtreamServer("my\u00FCserver.tv"))
    }

    @Test
    fun `user info in a pasted link is dropped`() {
        assertEquals(
            "http://my.tv:8080",
            LiveTvPlaylistLinks.cleanXtreamServer("http://user:pass@my.tv:8080/live"),
        )
    }

    @Test
    fun `an empty server stays empty`() {
        assertEquals("", LiveTvPlaylistLinks.cleanXtreamServer("   "))
    }

    // ---- recognising an M3U link that is really an Xtream login ----

    @Test
    fun `a login in the link itself is found`() {
        val found = assertNotNull(
            LiveTvPlaylistLinks.credentialsFromLink("http://h/get.php?username=alice&password=s3cret"),
        )
        assertEquals("alice", found.first)
        assertEquals("s3cret", found.second)
    }

    @Test
    fun `a partially encoded password is decoded`() {
        val found = assertNotNull(
            LiveTvPlaylistLinks.credentialsFromLink("http://h/get.php?username=a%40b&password=p%26q"),
        )
        assertEquals("a@b", found.first)
        assertEquals("p&q", found.second)
    }

    @Test
    fun `a link without a login yields nothing`() {
        assertNull(LiveTvPlaylistLinks.credentialsFromLink("http://h/get.php"))
        assertNull(LiveTvPlaylistLinks.credentialsFromLink("http://h/get.php?username=only"))
    }

    @Test
    fun `a get php link becomes a login with a cleaned server`() {
        val login = assertNotNull(
            LiveTvPlaylistLinks.loginInLink("https://my.tv:8080/get.php?username=u&password=p&type=m3u_plus"),
        )
        assertEquals("https://my.tv:8080", login.first)
        assertEquals("u", login.second)
    }

    @Test
    fun `a plain playlist link is not treated as a login`() {
        assertNull(LiveTvPlaylistLinks.loginInLink("https://my.tv/list.m3u"))
    }

    // ---- the URLs an Xtream account is read from ----

    @Test
    fun `the derived urls all use the cleaned origin`() {
        assertEquals(
            "http://my.tv:8080/get.php?username=u&password=p&type=m3u_plus&output=ts",
            LiveTvPlaylistLinks.xtreamPlaylistUrl("http://my.tv:8080/player_api.php", "u", "p"),
        )
        assertEquals(
            "http://my.tv:8080/xmltv.php?username=u&password=p",
            LiveTvPlaylistLinks.xtreamEpgUrl("my.tv:8080", "u", "p"),
        )
        assertEquals(
            "http://my.tv:8080/player_api.php?username=u&password=p",
            LiveTvPlaylistLinks.xtreamApiUrl("http://my.tv:8080/c/", "u", "p"),
        )
    }

    @Test
    fun `an awkward password is percent encoded`() {
        assertEquals("p%26q%3Dr", LiveTvPlaylistLinks.encodeUrlComponent("p&q=r"))
        assertEquals("a%20b", LiveTvPlaylistLinks.encodeUrlComponent("a b"))
        assertEquals("plain-._~", LiveTvPlaylistLinks.encodeUrlComponent("plain-._~"))
    }

    @Test
    fun `a stray percent sign is passed through rather than losing the login`() {
        assertEquals("100%free", LiveTvPlaylistLinks.decodeUrlComponent("100%free"))
        assertEquals("a b", LiveTvPlaylistLinks.decodeUrlComponent("a+b"))
        assertEquals("a b", LiveTvPlaylistLinks.decodeUrlComponent("a%20b"))
    }

    @Test
    fun `a built-in guide key is stable`() {
        assertEquals("playlist:abc", LiveTvPlaylistLinks.builtInGuideKey("abc"))
    }
}
