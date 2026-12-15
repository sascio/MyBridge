package com.nuvio.app.features.livetv

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.call.body
import io.ktor.http.HttpHeaders

/**
 * Downloads for the addresses the viewer typed in themselves - playlists and guides.
 *
 * A separate client from the addon one: the addon client asks for `application/json`,
 * gives up after sixty seconds and is tuned for small manifest responses. A playlist is
 * a whole catalogue, often behind a plain web server that wants a browser's User-Agent,
 * and a slow IPTV panel can take much longer to send it.
 *
 * On iOS the system's own TLS stack backs the Darwin engine, so a provider whose
 * certificate chain the system does not know is judged by the same rules Safari uses.
 * The body is read without a size cap: a `m3u_plus` catalogue is legitimately large, and
 * a cut-off playlist is worse than a slow one.
 */
private fun playlistHttpClient(): HttpClient =
    HttpClient(Darwin) {
        // Isolated per download: redirect cookies are available for this request,
        // without reusing one profile's provider session for another playlist.
        install(HttpCookies)
        engine {
            configureSession {
                // The default Foundation store is process-wide. Keep cookies in the
                // per-download Ktor jar instead, including across redirect hops.
                HTTPCookieStorage = null
                HTTPShouldSetCookies = false
            }
        }
        install(HttpTimeout) {
            connectTimeoutMillis = 20_000
            socketTimeoutMillis = 90_000
            requestTimeoutMillis = 10 * 60_000
        }
        followRedirects = true
        expectSuccess = false
    }

internal actual suspend fun liveTvFetchPlaylist(
    url: String,
    userAgent: String?,
    etag: String?,
    lastModified: String?,
    referer: String?,
    extraHeaders: Map<String, String>,
): LiveTvPlaylistDownload {
    val client = playlistHttpClient()
    try {
        val response = client.get(url) {
            header(HttpHeaders.UserAgent, userAgent?.takeIf { it.isNotBlank() } ?: LIVE_TV_PLAYLIST_DEFAULT_USER_AGENT)
            header(HttpHeaders.Accept, "*/*")
            etag?.takeIf { it.isNotBlank() }?.let { header("If-None-Match", it) }
            lastModified?.takeIf { it.isNotBlank() }?.let { header("If-Modified-Since", it) }
            referer?.takeIf { it.isNotBlank() }?.let { header("Referer", it) }
            extraHeaders.forEach { (key, value) ->
                if (key.isNotBlank() && value.isNotBlank()) header(key, value)
            }
        }
        val bytes = response.body<ByteArray>()
        if (response.status.value == 304) {
            return LiveTvPlaylistDownload(
                body = "",
                status = 304,
                finalUrl = response.call.request.url.toString(),
                etag = etag,
                lastModified = lastModified,
                notModified = true,
            )
        }
        if (response.status.value !in 200..299) {
            throw LiveTvPlaylistHttpException(response.status.value)
        }
        return LiveTvPlaylistDownload(
            body = decodeLiveTvPlaylistBytes(bytes, response.headers["Content-Type"]),
            status = response.status.value,
            finalUrl = response.call.request.url.toString(),
            etag = response.headers["ETag"],
            lastModified = response.headers["Last-Modified"],
        )
    } finally {
        client.close()
    }
}
