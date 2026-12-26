package com.nuvio.app.features.mdblist

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpMethod
import io.ktor.http.URLBuilder
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import io.ktor.http.contentLength
import io.ktor.http.encodedPath
import io.ktor.http.formUrlEncode
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.errors.IOException
import io.ktor.utils.io.readAvailable

internal class MdbListNetworkEngine(
    /**
     * Resolved on every request rather than captured once.
     *
     * The client id is a mutable developer credential: the user can replace it in
     * Settings, and the build can supply one from CI. Holding a snapshot here meant
     * a value entered after startup was silently ignored until the process was
     * killed, so a "MDBList connection is unavailable in this build" card could not
     * be cured from inside the app. Resolving per request costs two cheap reads.
     */
    private val currentConfiguration: () -> MdbListConfiguration,
    private val client: HttpClient = createMdbListHttpClient(),
) : MdbListHttpEngine {
    /** Fixed configuration, for callers that never see a credential change. */
    constructor(
        configuration: MdbListConfiguration,
        client: HttpClient = createMdbListHttpClient(),
    ) : this({ configuration }, client)

    override suspend fun execute(request: MdbListHttpRequest): MdbListHttpResponse {
        // One read per request, so the URL, User-Agent and any future header all
        // come from the same credential generation.
        val configuration = currentConfiguration()
        val prepared = client.prepareRequest(mdbListRequestUrl(configuration, request)) {
            method = HttpMethod.parse(request.method.name)
            header("Accept", "application/json")
            header("User-Agent", "StreamBridge/${configuration.appVersion.ifBlank { "dev" }}")
            request.accessToken?.let { header("Authorization", "Bearer $it") }
            if (request.method == MdbListHttpMethod.POST || request.method == MdbListHttpMethod.PUT) {
                header("Content-Type", if (request.form == null) "application/json" else "application/x-www-form-urlencoded")
                setBody(request.form?.toList()?.formUrlEncode() ?: request.body)
            }
        }
        return prepared.execute { response ->
            MdbListHttpResponse(
                response.status.value,
                readMdbListResponseBody(response.bodyAsChannel(), response.contentLength()),
                response.headers.entries().associate { (key, values) -> key to values.joinToString(",") },
            )
        }
    }
}

internal fun mdbListRequestUrl(configuration: MdbListConfiguration, request: MdbListHttpRequest): String {
    require(request.path.startsWith('/') && !request.path.startsWith("//"))
    require(request.path.none { it == '?' || it == '#' || it == '\\' })
    val base = Url(configuration.baseUrl)
    require(base.protocol == URLProtocol.HTTPS || base.host in setOf("localhost", "127.0.0.1", "::1"))
    require(base.user.isNullOrEmpty() && base.password.isNullOrEmpty())
    return URLBuilder(base).apply {
        encodedPath = request.path
        parameters.clear()
        fragment = ""
        request.query.forEach { (key, value) -> parameters.append(key, value) }
    }.buildString()
}

internal suspend fun readMdbListResponseBody(
    channel: ByteReadChannel,
    contentLength: Long?,
    maxBytes: Int = 16 * 1024 * 1024,
): String {
    if (contentLength != null && contentLength > maxBytes) throw IOException("MDBList response exceeds size limit")
    val chunks = mutableListOf<ByteArray>()
    var total = 0
    while (true) {
        val buffer = ByteArray(minOf(8_192, maxBytes - total + 1))
        val count = channel.readAvailable(buffer, 0, buffer.size)
        if (count == -1) break
        if (count == 0) continue
        total += count
        if (total > maxBytes) throw IOException("MDBList response exceeds size limit")
        chunks += buffer.copyOf(count)
    }
    val bytes = ByteArray(total)
    var offset = 0
    chunks.forEach { chunk ->
        chunk.copyInto(bytes, offset)
        offset += chunk.size
    }
    return bytes.decodeToString()
}
