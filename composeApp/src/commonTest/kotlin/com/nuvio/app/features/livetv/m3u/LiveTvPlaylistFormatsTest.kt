package com.nuvio.app.features.livetv.m3u

import com.nuvio.app.features.livetv.liveTvPlaylistRejection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveTvPlaylistFormatsTest {
    @Test
    fun directMediaLinksAreNotTreatedAsChannelCatalogues() {
        assertTrue(LiveTvPlaylistFormats.isDirectMediaAddress("udp://@239.1.2.3:1234"))
        assertTrue(LiveTvPlaylistFormats.isDirectMediaAddress("https://example.test/live.mpd?token=1"))
        assertTrue(LiveTvPlaylistFormats.isDirectMediaAddress("https://example.test/live.ts"))
        assertFalse(LiveTvPlaylistFormats.isDirectMediaAddress("https://example.test/get.php?output=ts"))
        assertFalse(LiveTvPlaylistFormats.isDirectMediaAddress("https://example.test/channels.m3u8"))
        val entry = LiveTvPlaylistFormats.directMedia("https://example.test/extensionless|X-Token=a%2Bb", "Fixture").channels.single()
        assertEquals("https://example.test/extensionless", entry.streamUrl)
        assertEquals("a+b", entry.headers["X-Token"])
        assertTrue(LiveTvPlaylistFormats.directMedia("file:///etc/passwd", "Invalid").channels.isEmpty())
    }

    @Test
    fun textCatalogueAndMulticastUrisImportWithoutM3uHeader() {
        val body = """
            News,#genre#
            Fixture TV,https://example.test/live?token=a,b
            Local feed,udp://@239.1.2.3:1234
            Radio,rtsp://example.test/live
        """.trimIndent()
        assertTrue(LiveTvPlaylistFormats.hasContent(body))
        val parsed = LiveTvPlaylistFormats.parse(body)
        assertEquals(listOf("Fixture TV", "Local feed", "Radio"), parsed.channels.map { it.name })
        assertEquals(listOf("News", "News", "News"), parsed.channels.map { it.group })
        assertEquals("https://example.test/live?token=a,b", parsed.channels.first().streamUrl)
    }

    @Test
    fun xspfUsesFinalBaseUrlAndXmlEntities() {
        val body = """<?xml version="1.0"?>
            <playlist xmlns="http://xspf.org/ns/0/"><trackList><track>
            <title>News &amp; Weather</title><location>../live?id=1&amp;q=2</location>
            <image>logo.png</image><album>News</album></track></trackList></playlist>"""
        assertNull(liveTvPlaylistRejection(body))
        val track = LiveTvPlaylistFormats.parse(body, "https://example.test/lists/current.xspf").channels.single()
        assertEquals("News & Weather", track.name)
        assertEquals("https://example.test/live?id=1&q=2", track.streamUrl)
        assertEquals("https://example.test/lists/logo.png", track.logoUrl)
        assertEquals("News", track.group)
    }

    @Test
    fun xspfDoesNotExpandXmlEntitiesOrTreatHtmlAsCatalogue() {
        val body = """<!DOCTYPE playlist [<!ENTITY data SYSTEM "file:///etc/passwd">]>
            <playlist><trackList><track><title>&data;</title><location>https://example.test/live</location></track></trackList></playlist>"""
        assertTrue(LiveTvPlaylistFormats.parse(body).channels.isEmpty())
        assertFalse(LiveTvPlaylistFormats.hasContent("<html>Not a playlist</html>"))
    }

    @Test
    fun otcPreservesMetadataHeadersDrmAndExplicitSourceFormat() {
        val body = """{
          "provider":{"epg":["guide.xml"],"archive_days":3,"archive_type":"shift"},
          "categories":{"news":{"name":"News"}},
          "channels":[{"name":"Fixture","url":"stream?id=1","category":"news","number":7,
          "epg_id":"feed","icon":"logo.png","headers":{"Authorization":"Bearer abc+xyz","Origin":"https://example.test"},
          "source_format":"dash","drm_type":"widevine","drm_url":"https://license.test/wv"}]
        }"""
        assertTrue(LiveTvPlaylistFormats.hasContent(body))
        val catalogue = LiveTvPlaylistFormats.parse(body, "https://example.test/list.otc")
        val channel = catalogue.channels.single()
        assertEquals(listOf("https://example.test/guide.xml"), catalogue.epgUrls)
        assertEquals("https://example.test/stream?id=1", channel.streamUrl)
        assertEquals("News", channel.group)
        assertEquals(7, channel.channelNumber)
        assertEquals("Bearer abc+xyz", channel.headers["Authorization"])
        assertEquals("dash", channel.streamType)
        assertEquals("widevine", channel.drm?.scheme)
        assertEquals(3, channel.catchup?.days)
    }

    @Test
    fun otcBase64AndInvalidTransportAreHandled() {
        val body = """{"provider":{"base64":"name,url"},"categories":{},"channels":[
          {"name":"VGVzdA","url":"aHR0cHM6Ly9leGFtcGxlLnRlc3QvbGl2ZQ"},
          {"name":"QQ","url":"ZmlsZTovLy9ldGMvcGFzc3dk"}]}"""
        val channel = LiveTvPlaylistFormats.parse(body).channels.single()
        assertEquals("Test", channel.name)
        assertEquals("https://example.test/live", channel.streamUrl)
    }

    @Test
    fun enigma2BouquetPreservesEncodedQueryAndDescription() {
        val body = """
            #NAME Test bouquet
            #SERVICE 4097:0:1:0:0:0:0:0:0:0:https%3a//example.test/live%3ftoken%3da%252fb:Service
            #DESCRIPTION My channel
        """.trimIndent()
        val entry = LiveTvPlaylistFormats.parse(body).channels.single()
        assertEquals("https://example.test/live?token=a%2fb", entry.streamUrl)
        assertEquals("My channel", entry.name)
        assertEquals("Test bouquet", entry.group)
    }

    @Test
    fun m3uExtendedHeadersLogoSourceFormatAndCatchupDisableAreMapped() {
        val body = """
            #EXTM3U url-tvg="one.xml;two.xml" url-logo="https://example.test/icons" catchup="shift" catchup-days="4"
            #EXTINF:-1 ch-number="15" ch-id="news" tvg-logo="news.png" http-cookie="session=x" source-format="hls" catchup-enable="0",News
            #EXTHTTP:{"Authorization":"Bearer a+b%2F","X-Test":"line\r\nreject"}
            https://example.test/live
        """.trimIndent()
        val list = LiveTvPlaylistFormats.parse(body, "https://example.test/list")
        val channel = list.channels.single()
        assertEquals(2, list.epgUrls.size)
        assertEquals("https://example.test/icons/news.png", channel.logoUrl)
        assertEquals("session=x", channel.headers["Cookie"])
        assertEquals("Bearer a+b%2F", channel.headers["Authorization"])
        assertFalse("X-Test" in channel.headers)
        assertEquals(15, channel.channelNumber)
        assertEquals("news", channel.epgId)
        assertEquals("hls", channel.streamType)
        assertNull(channel.catchup)
    }
}
