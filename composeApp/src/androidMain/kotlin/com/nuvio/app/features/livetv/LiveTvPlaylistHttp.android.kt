package com.nuvio.app.features.livetv

import com.nuvio.app.core.network.NuvioDns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Downloads for the addresses the viewer typed in themselves - playlists and guides.
 *
 * Not the addon client. That one is built for JSON manifest calls: it asks for
 * `application/json`, gives up after a minute, and caps the answer at a size suited to
 * metadata. A playlist is the opposite kind of download - it is the whole catalogue, it
 * is often behind a plain web server that insists on a browser's User-Agent, and a slow
 * IPTV provider can take far longer than a minute to send it.
 *
 * So this is its own client, built the way other IPTV players build theirs:
 *
 * - a browser User-Agent, because panels reject unrecognised clients with a 403 or hand
 *   back an empty document;
 * - generous timeouts (20s to connect, 90s per read, 10 minutes overall) so a large
 *   playlist over a slow link is not cut off mid-download;
 * - redirects followed, including HTTPS-to-HTTP, which is what playlist servers do;
 * - retries on a flaky connection;
 * - the system TLS trust and hostname checks, so credentials cannot be sent to a
 *   server with an untrusted certificate;
 * - the body read straight from the stream with no size cap and no truncation marker:
 *   a `m3u_plus` catalogue is legitimately large, and a cut-off playlist is worse than
 *   a slow one.
 */
internal object LiveTvPlaylistHttp {

    private const val CONNECT_TIMEOUT_SECONDS = 20L
    private const val READ_TIMEOUT_SECONDS = 90L
    private const val WRITE_TIMEOUT_SECONDS = 30L
    private const val CALL_TIMEOUT_MINUTES = 10L

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(NuvioDns)
            .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(CALL_TIMEOUT_MINUTES, TimeUnit.MINUTES)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .connectionPool(ConnectionPool(8, 5, TimeUnit.MINUTES))
            .dispatcher(
                Dispatcher().apply {
                    maxRequests = 24
                    maxRequestsPerHost = 4
                },
            )
            .build()
    }

    private data class LandingOrigin(val url: HttpUrl)

    internal suspend fun fetch(
        url: String,
        userAgent: String? = null,
        etag: String? = null,
        lastModified: String? = null,
        referer: String? = null,
        extraHeaders: Map<String, String> = emptyMap(),
        followLandingLink: Boolean = false,
        httpClient: OkHttpClient = client,
    ): LiveTvPlaylistDownload = withContext(Dispatchers.IO) {
        val requestClient = httpClient.newBuilder().cookieJar(PlaylistRedirectCookieJar())
            .addNetworkInterceptor { chain ->
                val request = chain.request()
                val origin = request.tag(LandingOrigin::class.java)?.url
                val target = request.url
                val crossOrigin = origin != null && (origin.scheme != target.scheme || origin.host != target.host || origin.port != target.port)
                chain.proceed(if (crossOrigin) request.newBuilder().removeHeader("Referer").build() else request)
            }.build()
        loadLiveTvPlaylistDocument(url, followLandingLink) { target, landingReferer ->
            val request = Request.Builder().url(target)
                .header("User-Agent", userAgent?.takeIf { it.isNotBlank() } ?: LIVE_TV_PLAYLIST_DEFAULT_USER_AGENT)
                .header("Accept", "*/*")
                .apply {
                    if (landingReferer != null) {
                        tag(LandingOrigin::class.java, LandingOrigin(landingReferer.toHttpUrl()))
                    } else {
                        etag?.takeIf { it.isNotBlank() }?.let { header("If-None-Match", it) }
                        lastModified?.takeIf { it.isNotBlank() }?.let { header("If-Modified-Since", it) }
                    }
                    (landingReferer ?: referer)?.takeIf { it.isNotBlank() }?.let { header("Referer", it) }
                    extraHeaders.forEach { (key, value) ->
                        if (key.isNotBlank() && value.isNotBlank()) header(key, value)
                    }
                }.build()
            requestClient.newCall(request).execute().use { response ->
                val status = response.code
                if (status == 304) {
                    LiveTvPlaylistDownload("", status, response.request.url.toString(), etag, lastModified, notModified = true)
                } else {
                    if (!response.isSuccessful) throw LiveTvPlaylistHttpException(status)
                    val stream = response.body?.byteStream() ?: throw IOException("Empty response while downloading playlist")
                    // Never truncate a legitimate catalogue partway through an entry.
                    val bytes = ByteArrayOutputStream(1 shl 16).use { buffer ->
                        val chunk = ByteArray(1 shl 16)
                        while (true) {
                            val read = stream.read(chunk)
                            if (read <= 0) break
                            buffer.write(chunk, 0, read)
                        }
                        buffer.toByteArray()
                    }
                    LiveTvPlaylistDownload(
                        body = decodeLiveTvPlaylistBytes(bytes, response.headers["Content-Type"]),
                        status = status,
                        finalUrl = response.request.url.toString(),
                        etag = response.header("ETag"),
                        lastModified = response.header("Last-Modified"),
                    )
                }
            }
        }
    }

}

/** Session cookies are isolated to one download and matched by domain/path by OkHttp. */
private class PlaylistRedirectCookieJar : CookieJar {
    private val cookies = mutableListOf<Cookie>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) = synchronized(this.cookies) {
        val now = System.currentTimeMillis()
        this.cookies.removeAll { it.expiresAt <= now }
        cookies.forEach { cookie ->
            this.cookies.removeAll { it.name == cookie.name && it.domain == cookie.domain && it.path == cookie.path }
            if (cookie.expiresAt > now) this.cookies.add(cookie)
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> = synchronized(cookies) {
        val now = System.currentTimeMillis()
        cookies.removeAll { it.expiresAt <= now }
        cookies.filter { it.matches(url) }
    }
}

internal actual suspend fun liveTvFetchPlaylist(
    url: String,
    userAgent: String?,
    etag: String?,
    lastModified: String?,
    referer: String?,
    extraHeaders: Map<String, String>,
    followLandingLink: Boolean,
): LiveTvPlaylistDownload = LiveTvPlaylistHttp.fetch(
    url = url,
    userAgent = userAgent,
    etag = etag,
    lastModified = lastModified,
    referer = referer,
    extraHeaders = extraHeaders,
    followLandingLink = followLandingLink,
)
