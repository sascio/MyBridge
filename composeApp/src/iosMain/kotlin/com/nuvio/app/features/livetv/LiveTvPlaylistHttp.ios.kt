package com.nuvio.app.features.livetv

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.api.SendingRequest
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.call.body
import io.ktor.http.HttpHeaders
import io.ktor.http.Url
import io.ktor.util.AttributeKey

private val landingOrigin = AttributeKey<Url>("LiveTvLandingOrigin")
private val limitLandingReferer = createClientPlugin("LimitLiveTvLandingReferer") {
    on(SendingRequest) { request, _ ->
        val origin = request.attributes.getOrNull(landingOrigin)
        if (origin != null) {
            val target = request.url.build()
            if (origin.protocol != target.protocol || !origin.host.equals(target.host, ignoreCase = true) || origin.port != target.port) {
                request.headers.remove("Referer")
            }
        }
    }
}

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
        install(limitLandingReferer)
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
    followLandingLink: Boolean,
): LiveTvPlaylistDownload {
    val client = playlistHttpClient()
    try {
        return loadLiveTvPlaylistDocument(url, followLandingLink) { target, landingReferer ->
            val response = client.get(target) {
                header(HttpHeaders.UserAgent, userAgent?.takeIf { it.isNotBlank() } ?: LIVE_TV_PLAYLIST_DEFAULT_USER_AGENT)
                header(HttpHeaders.Accept, "*/*")
                if (landingReferer != null) {
                    attributes.put(landingOrigin, Url(landingReferer))
                } else {
                    etag?.takeIf { it.isNotBlank() }?.let { header("If-None-Match", it) }
                    lastModified?.takeIf { it.isNotBlank() }?.let { header("If-Modified-Since", it) }
                }
                (landingReferer ?: referer)?.takeIf { it.isNotBlank() }?.let { header("Referer", it) }
                extraHeaders.forEach { (key, value) ->
                    if (key.isNotBlank() && value.isNotBlank()) header(key, value)
                }
            }
            val status = response.status.value
            val finalUrl = response.call.request.url.toString()
            if (status == 304) {
                LiveTvPlaylistDownload("", status, finalUrl, etag, lastModified, notModified = true)
            } else {
                if (status !in 200..299) throw LiveTvPlaylistHttpException(status)
                LiveTvPlaylistDownload(
                    body = decodeLiveTvPlaylistBytes(response.body<ByteArray>(), response.headers["Content-Type"]),
                    status = status,
                    finalUrl = finalUrl,
                    etag = response.headers["ETag"],
                    lastModified = response.headers["Last-Modified"],
                )
            }
        }
    } finally {
        client.close()
    }
}
