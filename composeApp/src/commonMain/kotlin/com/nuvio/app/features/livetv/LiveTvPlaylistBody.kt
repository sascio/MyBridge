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
