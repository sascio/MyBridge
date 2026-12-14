package com.nuvio.app.features.livetv

private const val LIVE_TV_PLAYLIST_GUNZIP_MAX_BYTES = 256 * 1024 * 1024

/**
 * Says what [body] is, when it is not a playlist after all.
 *
 * A provider that has moved, or a link typed with a typo, usually answers 200 with a
 * web page, a login form or an error document. Reading that as an empty playlist left
 * the viewer with a blank grid and no idea why, so the reason is worked out here and
 * shown against the playlist instead.
 *
 * Returns null when the body does look like a playlist, or when it is simply empty -
 * an empty answer is a different problem (the server sent nothing) and is reported as
 * such by the caller.
 */
internal fun liveTvPlaylistRejection(body: String): String? {
    if (body.isBlank()) return null
    if (body.contains("#EXTM3U", ignoreCase = true) || body.contains("#EXTINF", ignoreCase = true)) return null
    val binary = body.take(1024).any { char -> char.code == 0 || char.code < 0x09 }
    if (binary) return "a video or other file"
    val trimmed = body.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
    if (trimmed.startsWith("<")) return "a web page"
    return null
}

/**
 * Turns downloaded bytes into text.
 *
 * A playlist is not always plain: a provider may serve a gzipped document without a
 * Content-Encoding header (curl-mode panels do this), so the gzip magic is checked here
 * before decoding. A byte-order mark is stripped, since a BOM would otherwise sit in
 * front of `#EXTM3U` and hide the file's first line.
 */
internal fun decodeLiveTvPlaylistBytes(bytes: ByteArray): String {
    val decoded = if (bytes.size >= 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()) {
        runCatching { liveTvGunzip(bytes, LIVE_TV_PLAYLIST_GUNZIP_MAX_BYTES) }.getOrNull() ?: bytes
    } else {
        bytes
    }
    return decoded.decodeToString().removePrefix("\uFEFF")
}

/** An HLS media or master manifest is one playable stream, not a channel catalogue. */
internal fun isLiveTvHlsManifest(body: String): Boolean = body.lineSequence().any { line ->
    val tag = line.trim()
    tag.startsWith("#EXT-X-STREAM-INF:", ignoreCase = true) ||
        tag.startsWith("#EXT-X-TARGETDURATION:", ignoreCase = true) ||
        tag.startsWith("#EXT-X-MEDIA-SEQUENCE:", ignoreCase = true)
}

/** HTTP status without a URL: playlist URLs commonly contain credentials. */
internal class LiveTvPlaylistHttpException(val status: Int) : IllegalStateException("HTTP $status while downloading playlist")

internal data class LiveTvPlaylistFetchResult(val body: String, val usedFallback: Boolean)

/** Retry only provider refusals and non-playlist replies, never an explicit user agent. */
internal suspend fun fetchLiveTvPlaylistWithFallback(
    firstAgent: String,
    fallbackAgent: String?,
    fetch: suspend (String) -> String,
): LiveTvPlaylistFetchResult {
    val failure = try {
        val body = fetch(firstAgent)
        val rejection = liveTvPlaylistRejection(body)
        if (rejection == null && hasLiveTvPlaylistContent(body)) return LiveTvPlaylistFetchResult(body, false)
        val reason = rejection ?: if (body.isBlank()) "an empty response" else "unrecognised text"
        IllegalStateException("The link sent $reason instead of a channel list.")
    } catch (error: LiveTvPlaylistHttpException) {
        if (error.status != 403 && error.status != 406) throw error
        error
    }
    if (fallbackAgent.isNullOrBlank() || fallbackAgent == firstAgent) throw failure
    val fallback = try {
        fetch(fallbackAgent)
    } catch (error: kotlinx.coroutines.CancellationException) {
        throw error
    } catch (_: Exception) {
        throw failure
    }
    if (liveTvPlaylistRejection(fallback) != null || !hasLiveTvPlaylistContent(fallback)) throw failure
    return LiveTvPlaylistFetchResult(fallback, true)
}

private fun hasLiveTvPlaylistContent(body: String): Boolean = body.lineSequence().any { line ->
    val trimmed = line.trim().removePrefix("\uFEFF")
    trimmed.startsWith("#EXTM3U", ignoreCase = true) ||
        trimmed.startsWith("#EXTINF", ignoreCase = true) ||
        trimmed.startsWith("http://", ignoreCase = true) ||
        trimmed.startsWith("https://", ignoreCase = true) ||
        trimmed.startsWith("rtsp://", ignoreCase = true)
}
