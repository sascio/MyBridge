package com.nuvio.app.features.livetv

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveTvPlaylistHttpAndroidTest {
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
