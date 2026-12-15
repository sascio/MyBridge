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
    val trimmed = body.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
    if (trimmed.startsWith("<")) return "a web page"
    val binary = body.take(1024).any { char -> char.code == 0 || char.code < 0x09 }
    if (binary) return "a video or other file"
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
internal fun decodeLiveTvPlaylistBytes(bytes: ByteArray, contentType: String? = null): String {
    val decoded = if (bytes.size >= 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()) {
        runCatching { liveTvGunzip(bytes, LIVE_TV_PLAYLIST_GUNZIP_MAX_BYTES) }.getOrNull() ?: bytes
    } else bytes
    val charset = contentType?.split(';')?.drop(1)?.firstNotNullOfOrNull { parameter ->
        val parts = parameter.split('=', limit = 2)
        if (parts.size == 2 && parts[0].trim().equals("charset", ignoreCase = true)) {
            parts[1].trim().trim('\"', '\'').lowercase()
        } else null
    }
    fun startsWith(a: Int, b: Int) = decoded.size >= 2 &&
        decoded[0].toInt() and 0xff == a && decoded[1].toInt() and 0xff == b
    val text = when {
        decoded.size >= 3 && decoded[0] == 0xef.toByte() && decoded[1] == 0xbb.toByte() && decoded[2] == 0xbf.toByte() ->
            decoded.decodeToString()
        startsWith(0xff, 0xfe) -> decodeLiveTvUtf16(decoded, littleEndian = true, start = 2)
        startsWith(0xfe, 0xff) -> decodeLiveTvUtf16(decoded, littleEndian = false, start = 2)
        charset == "utf-16le" -> decodeLiveTvUtf16(decoded, littleEndian = true, start = 0)
        charset == "utf-16" || charset == "utf-16be" -> decodeLiveTvUtf16(decoded, littleEndian = false, start = 0)
        charset in setOf("iso-8859-1", "iso8859-1", "latin1", "latin-1") -> decodeLiveTvSingleByte(decoded, windows = false)
        charset in setOf("windows-1252", "cp1252") -> decodeLiveTvSingleByte(decoded, windows = true)
        else -> runCatching { decoded.decodeToString(throwOnInvalidSequence = true) }
            .getOrElse { decodeLiveTvSingleByte(decoded, windows = true) }
    }
    return text.removePrefix("\uFEFF")
}

private fun decodeLiveTvUtf16(bytes: ByteArray, littleEndian: Boolean, start: Int): String = buildString {
    var index = start
    while (index + 1 < bytes.size) {
        val first = bytes[index].toInt() and 0xff
        val second = bytes[index + 1].toInt() and 0xff
        append((if (littleEndian) first or (second shl 8) else (first shl 8) or second).toChar())
        index += 2
    }
    if (index < bytes.size) append('\uFFFD')
}

private fun decodeLiveTvSingleByte(bytes: ByteArray, windows: Boolean): String {
    // Windows-1252 differs from Latin-1 only at 0x80-0x9F.
    val special = charArrayOf(
        '\u20AC', '\u0081', '\u201A', '\u0192', '\u201E', '\u2026', '\u2020', '\u2021',
        '\u02C6', '\u2030', '\u0160', '\u2039', '\u0152', '\u008D', '\u017D', '\u008F',
        '\u0090', '\u2018', '\u2019', '\u201C', '\u201D', '\u2022', '\u2013', '\u2014',
        '\u02DC', '\u2122', '\u0161', '\u203A', '\u0153', '\u009D', '\u017E', '\u0178',
    )
    return buildString(bytes.size) {
        bytes.forEach { byte ->
            val value = byte.toInt() and 0xff
            append(if (windows && value in 0x80..0x9f) special[value - 0x80] else value.toChar())
        }
    }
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

private val playlistLandingTags = Regex("""<(a|link)\b([^<>]{0,4096})>""", RegexOption.IGNORE_CASE)
private val playlistLandingAttributes = Regex("""([\w:-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'`=<>]+))""")
private val playlistLandingIgnore = Regex("""<!--.*?-->|<(script|style)\b[^>]*>.*?</\1\s*>""",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val playlistLandingOrigin = Regex("""^(https?)://([^/?#\\]+)(?:[/?#]|$)""", RegexOption.IGNORE_CASE)

/**
 * A provider's landing page can advertise a playlist instead of redirecting to it. Follow an
 * unambiguous same-origin M3U link, not JavaScript, login forms, arbitrary links or other hosts.
 */
internal fun findLiveTvPlaylistLandingLink(html: String, baseUrl: String): String? {
    if (liveTvPlaylistRejection(html) != "a web page") return null
    fun origin(url: String): String? {
        val match = playlistLandingOrigin.find(url) ?: return null
        val scheme = match.groupValues[1].lowercase()
        val authority = match.groupValues[2].lowercase()
        if ('@' in authority) return null
        return "$scheme://${authority.removeSuffix(if (scheme == "https") ":443" else ":80")}"
    }
    val sameOrigin = origin(baseUrl) ?: return null
    val named = linkedSetOf<String>()
    val advertised = linkedSetOf<String>()
    val document = playlistLandingIgnore.replace(html.take(128 * 1024), "")
    for (tag in playlistLandingTags.findAll(document)) {
        val attrs = playlistLandingAttributes.findAll(tag.groupValues[2]).associate { match ->
            match.groupValues[1].lowercase() to match.groupValues.drop(2).firstOrNull { it.isNotEmpty() }.orEmpty()
        }
        val raw = attrs["href"]?.trim()?.takeIf { it.isNotEmpty() && it.none { c -> c.isWhitespace() || c == '\\' || (c.code < 32 || c.code == 127) } } ?: continue
        val href = raw.replace(Regex("&(?:amp|#38|#x26);", RegexOption.IGNORE_CASE), "&")
        val target = resolveLiveTvPlaylistReference(baseUrl, href).substringBefore('#')
        if (origin(target) != sameOrigin || target == baseUrl.substringBefore('#')) continue
        val mediaType = attrs["type"]?.substringBefore(';')?.trim()?.lowercase()
        val isPlaylistType = mediaType in setOf("application/x-mpegurl", "application/vnd.apple.mpegurl", "audio/x-mpegurl", "audio/mpegurl")
        val path = target.substringBefore('?').lowercase()
        if (isPlaylistType) advertised += target
        else if (path.endsWith(".m3u") || path.endsWith(".m3u8") || path.endsWith(".m3u.gz") || path.endsWith(".m3u8.gz")) named += target
    }
    return if (advertised.isNotEmpty()) advertised.singleOrNull() else named.singleOrNull()
}
