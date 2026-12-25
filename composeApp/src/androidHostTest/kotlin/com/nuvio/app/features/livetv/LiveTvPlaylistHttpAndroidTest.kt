package com.nuvio.app.features.livetv

import kotlinx.coroutines.runBlocking
import com.nuvio.app.features.livetv.m3u.M3uParser
import okio.Buffer
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.util.zip.GZIPOutputStream
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import javax.net.ssl.SSLException
import kotlin.test.assertFailsWith
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveTvPlaylistHttpAndroidTest {
    // Bind the HTTPS fixtures to IPv4 loopback and connect by address: `localhost` can resolve
    // to ::1 while the mock server is listening on 127.0.0.1, which fails as ConnectException
    // before TLS is ever attempted.
    private companion object {
        const val LOOPBACK_ADDRESS = "127.0.0.1"
        val loopbackAddress: InetAddress = InetAddress.getByName(LOOPBACK_ADDRESS)

        // Address the loopback literal directly: server.url() takes its host from a reverse
        // lookup of the bound address, which can hand back "localhost" and put the test back
        // on whichever address family DNS happens to prefer.
        fun MockWebServer.loopbackUrl(path: String): HttpUrl =
            url(path).newBuilder().host(LOOPBACK_ADDRESS).build()
    }

    // A block body keeps the method Unit: assertFailsWith returns the caught exception and
    // runBlocking returns its block's value, so an expression body would make this a non-void
    // @Test, which JUnit4 reports as an initializationError instead of running it.
    @Test
    fun selfSignedPlaylistCertificatesAreRejected() {
        runBlocking {
            val serverIdentity = HeldCertificate.Builder().addSubjectAlternativeName(LOOPBACK_ADDRESS).build()
            val certificates = HandshakeCertificates.Builder().heldCertificate(serverIdentity).build()
            MockWebServer().use { server ->
                server.useHttps(certificates.sslSocketFactory(), false)
                server.enqueue(MockResponse().setBody("#EXTM3U\n"))
                server.start(loopbackAddress, 0)
                assertFailsWith<SSLException> { LiveTvPlaylistHttp.fetch(server.loopbackUrl("/list").toString()) }
            }
        }
    }

    @Test
    fun trustedHttpsLandingCanAdvertiseAnExtensionlessCatalogueUsingSessionCookie() = runBlocking {
        val identity = HeldCertificate.Builder().addSubjectAlternativeName(LOOPBACK_ADDRESS).build()
        val serverCertificates = HandshakeCertificates.Builder().heldCertificate(identity).build()
        val trusted = HandshakeCertificates.Builder().addTrustedCertificate(identity.certificate).build()
        val client = OkHttpClient.Builder().sslSocketFactory(trusted.sslSocketFactory(), trusted.trustManager).build()
        MockWebServer().use { server ->
            server.useHttps(serverCertificates.sslSocketFactory(), false)
            server.enqueue(MockResponse().setHeader("Set-Cookie", "session=fixture; Secure; Path=/")
                .setBody("<html><link rel='alternate' type='application/vnd.apple.mpegurl' href='/feed?part=one&amp;kind=m3u'></html>"))
            server.enqueue(MockResponse().setBody("#EXTM3U\n#EXTINF:-1,Fixture News\n/v/live.m3u8"))
            server.start(loopbackAddress, 0)
            val result = LiveTvPlaylistHttp.fetch(server.loopbackUrl("/").toString(), followLandingLink = true, httpClient = client)
            assertEquals("/", server.takeRequest().path)
            val feed = server.takeRequest()
            assertEquals("/feed?part=one&kind=m3u", feed.path)
            assertEquals("session=fixture", feed.getHeader("Cookie"))
            assertEquals(server.loopbackUrl("/").toString(), feed.getHeader("Referer"))
            val channel = M3uParser.parse(result.body, baseUrl = result.finalUrl).channels.single()
            assertEquals("Fixture News", channel.name)
            assertEquals(server.loopbackUrl("/v/live.m3u8").toString(), channel.streamUrl)
        }
    }

    @Test
    fun landingRefererStaysOnItsOwnOrigin() = runBlocking {
        MockWebServer().use { destination ->
            destination.start()
            destination.enqueue(MockResponse().setBody("#EXTM3U\n"))
            MockWebServer().use { origin ->
                origin.start()
                origin.enqueue(MockResponse().setBody("<html><a href='/list.m3u'>Playlist</a></html>"))
                origin.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/same-origin"))
                origin.enqueue(MockResponse().setResponseCode(302).setHeader("Location", destination.url("/catalogue").toString()))
                val result = LiveTvPlaylistHttp.fetch(origin.url("/private?query=secret").toString(), followLandingLink = true)
                assertEquals(destination.url("/catalogue").toString(), result.finalUrl)
                assertNull(origin.takeRequest().getHeader("Referer"))
                assertEquals(origin.url("/").toString(), origin.takeRequest().getHeader("Referer"))
                assertEquals(origin.url("/").toString(), origin.takeRequest().getHeader("Referer"))
                assertNull(destination.takeRequest().getHeader("Referer"))
            }
        }
    }

    @Test
    fun phpAndQueryOnlyPlaylistEndpointsAreParsedByContent() = runBlocking {
        MockWebServer().use { server ->
            server.start(loopbackAddress, 0)
            for (path in listOf("/playlist.php", "/nested/feed.php?playlist", "/")) {
                server.enqueue(MockResponse().setHeader("Content-Type", "text/plain")
                    .setBody("#EXTM3U\n#EXTINF:-1,Fixture Channel\n/live.m3u8"))
                val url = server.loopbackUrl(path).toString()
                val result = LiveTvPlaylistHttp.fetch(url, followLandingLink = true)
                assertEquals(path, server.takeRequest().path)
                val channel = M3uParser.parse(result.body, baseUrl = result.finalUrl).channels.single()
                assertEquals("Fixture Channel", channel.name)
                assertEquals(server.loopbackUrl("/live.m3u8").toString(), channel.streamUrl)
            }
        }
    }

    @Test
    fun redirectedGzipPlaylistCarriesHeadersAndResolvesItsMetadata() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/catalog/list.m3u?ticket=two%2Fthree"))
            val body = "#EXTM3U url-tvg=\"guide.xml\"\n" +
                "#EXTINF:-1 tvg-logo=\"logo.png\" group-title=\"News\",Café\n" +
                "../live.m3u8?stream=one\n"
            val gzip = ByteArrayOutputStream().use { output ->
                GZIPOutputStream(output).use { it.write(body.encodeToByteArray()) }
                output.toByteArray()
            }
            server.enqueue(MockResponse().setHeader("Content-Encoding", "gzip")
                .setHeader("Content-Type", "audio/x-mpegurl; charset=utf-8")
                .setBody(Buffer().write(gzip)))
            server.start()
            val download = LiveTvPlaylistHttp.fetch(
                url = server.url("/start?ticket=one%2Ftwo").toString(),
                userAgent = "FixturePlayer/1.0",
                referer = "https://example.test/ref",
            )
            val first = server.takeRequest()
            val second = server.takeRequest()
            assertEquals("/start?ticket=one%2Ftwo", first.path)
            assertEquals("/catalog/list.m3u?ticket=two%2Fthree", second.path)
            assertEquals("FixturePlayer/1.0", second.getHeader("User-Agent"))
            assertEquals("https://example.test/ref", second.getHeader("Referer"))
            val parsed = M3uParser.parse(download.body, baseUrl = download.finalUrl)
            assertEquals(listOf(server.url("/catalog/guide.xml").toString()), parsed.epgUrls)
            assertEquals("Café", parsed.channels.single().name)
            assertEquals("News", parsed.channels.single().group)
            assertEquals(server.url("/catalog/logo.png").toString(), parsed.channels.single().logoUrl)
            assertEquals(server.url("/live.m3u8?stream=one").toString(), parsed.channels.single().streamUrl)
        }
    }

    @Test
    fun declaredLegacyCharsetIsUsedForPlaylistNames() = runBlocking {
        MockWebServer().use { server ->
            val bytes = "#EXTM3U\n#EXTINF:-1,Caf".encodeToByteArray() + byteArrayOf(0xe9.toByte()) + "\nhttps://example.test/live\n".encodeToByteArray()
            server.enqueue(MockResponse().setHeader("Content-Type", "audio/x-mpegurl; charset=iso-8859-1")
                .setBody(Buffer().write(bytes)))
            server.start()
            val result = LiveTvPlaylistHttp.fetch(server.url("/list").toString())
            assertEquals("Café", M3uParser.parse(result.body).channels.single().name)
        }
    }

    @Test
    fun redirectDoesNotSendHostOnlyCookiesToAnotherHost() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val original = server.url("/start").newBuilder().host("127.0.0.1").build()
            val redirect = server.url("/list").newBuilder().host("localhost").build()
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", redirect.toString())
                .addHeader("Set-Cookie", "session=example; Path=/; HttpOnly"))
            server.enqueue(MockResponse().setBody("#EXTM3U\n"))

            LiveTvPlaylistHttp.fetch(original.toString())
            assertNull(server.takeRequest().getHeader("Cookie"))
            assertNull(server.takeRequest().getHeader("Cookie"))
        }
    }

    @Test
    fun redirectReceivesSessionCookieButSeparateDownloadsDoNot() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/list")
                .addHeader("Set-Cookie", "session=example; Path=/; HttpOnly"))
            server.enqueue(MockResponse().setBody("#EXTM3U\n#EXTINF:-1,News\nhttps://example.test/live"))
            server.enqueue(MockResponse().setBody("#EXTM3U\n"))
            server.start()

            val result = LiveTvPlaylistHttp.fetch(server.url("/start").toString())
            assertTrue(result.body.startsWith("#EXTM3U"))
            assertEquals(server.url("/list").toString(), result.finalUrl)
            assertNull(server.takeRequest().getHeader("Cookie"))
            assertEquals("session=example", server.takeRequest().getHeader("Cookie"))

            LiveTvPlaylistHttp.fetch(server.url("/independent").toString())
            assertNull(server.takeRequest().getHeader("Cookie"))
        }
    }
}
