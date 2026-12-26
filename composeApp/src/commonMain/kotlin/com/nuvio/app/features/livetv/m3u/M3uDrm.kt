package com.nuvio.app.features.livetv.m3u

import com.nuvio.app.features.player.PlaybackDrm
import com.nuvio.app.features.player.PlaybackDrmScheme
import com.nuvio.app.features.player.parseKodiDrm
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** A resolved request header set, capitalised the way HTTP servers expect. */
internal fun normalizeHeaderName(key: String): String = when (key.trim().lowercase()) {
    "user-agent", "useragent", "ua" -> "User-Agent"
    "referer", "referrer" -> "Referer"
    "origin" -> "Origin"
    "cookie" -> "Cookie"
    "authorization" -> "Authorization"
    else -> key.trim()
}

/**
 * Percent-decodes a header value.
 *
 * Kodi and TiviMate put headers in a URL-ish `key=value&key=value` form, where a
 * User-Agent containing spaces or `&` arrives percent-encoded. A decoding failure is
 * not worth discarding the value over, so the raw text is kept.
 */
internal fun decodeHeaderValue(raw: String): String =
    runCatching { percentDecode(raw) }.getOrDefault(raw)

/**
 * Decodes one `key=value` header value out of a Kodi/TiviMate header string.
 *
 * These strings are form-urlencoded, so `+` is a space and `%XX` is a byte. A
 * literal `+` in a User-Agent is vanishingly rare, while `+`-for-space is common, so
 * decoding `+` is the choice that breaks fewer playlists.
 *
 * `java.net.URLDecoder` would do this, but it is unavailable in common code and would
 * also throw on a malformed escape, losing the header entirely; a bad escape here is
 * left as-is instead.
 */
internal fun percentDecode(value: String): String {
    if (value.indexOf('%') < 0 && value.indexOf('+') < 0) return value
    val out = StringBuilder(value.length)
    var i = 0
    while (i < value.length) {
        when {
            value[i] == '+' -> {
                out.append(' ')
                i++
            }
            value[i] == '%' && i + 2 < value.length &&
                hexDigit(value[i + 1]) >= 0 && hexDigit(value[i + 2]) >= 0 -> {
                // Consecutive escapes represent bytes, not independent Unicode characters.
                // Decode them together so UTF-8 credentials and referrers survive.
                val bytes = ArrayList<Byte>()
                while (i + 2 < value.length && value[i] == '%') {
                    val hi = hexDigit(value[i + 1])
                    val lo = hexDigit(value[i + 2])
                    if (hi < 0 || lo < 0) break
                    bytes.add(((hi shl 4) or lo).toByte())
                    i += 3
                }
                val decoded = bytes.toByteArray()
                out.append(runCatching { decoded.decodeToString(throwOnInvalidSequence = true) }
                    .getOrElse { decoded.map { (it.toInt() and 0xff).toChar() }.joinToString("") })
            }
            else -> out.append(value[i++])
        }
    }
    return out.toString()
}

private fun hexDigit(c: Char): Int = when (c) {
    in '0'..'9' -> c - '0'
    in 'a'..'f' -> c - 'a' + 10
    in 'A'..'F' -> c - 'A' + 10
    else -> -1
}

/** Parses a `key=value&key=value` header list, percent-decoding each value. */
internal fun parseHeaderPairs(raw: String, into: MutableMap<String, String>) {
    raw.split('&').forEach { part ->
        val key = part.substringBefore('=', "").trim()
        if (key.isEmpty()) return@forEach
        into[normalizeHeaderName(key)] = decodeHeaderValue(part.substringAfter('=', ""))
    }
}

/**
 * DRM advertised by `#KODIPROP` lines.
 *
 * Carried through so a channel opened in a DRM playlist is not silently requested
 * without its licence and then reported as a dead stream.
 */
internal data class M3uDrm(
    val scheme: String,
    val license: String,
    val licenseHeaders: Map<String, String> = emptyMap(),
    val manifestType: String? = null,
) {
    fun toPlaybackDrm(): PlaybackDrm = parseKodiDrm(scheme, license)?.copy(licenseHeaders = licenseHeaders)
        ?: PlaybackDrm(PlaybackDrmScheme.Unsupported)
}

/**
 * Reads the DRM out of collected `#KODIPROP` values, or null when the channel is not
 * DRM-protected.
 *
 * `license_type` names the scheme; `license_key` is either a URL, a URL with a
 * `|Header=value&...` tail, or ClearKey `kid:key` pairs. Retain an unusable
 * declaration so protected channels cannot fall through to clear playback.
 */
internal fun drmFromKodiProps(props: Map<String, String>): M3uDrm? {
    val legacy = props["drm_legacy"]?.split('|', limit = 2)
    val drmProp = props["drm"]?.trim()
    val drmJson = drmProp?.takeIf { it.startsWith("{") }
    val raw = (props["license_key"]?.takeIf { it.isNotBlank() }
        ?: legacy?.getOrNull(1)
        ?: drmJson).orEmpty().trim()
    val type = (props["license_type"] ?: drmProp?.takeUnless { it.startsWith("{") } ?: legacy?.firstOrNull())?.lowercase()
        ?: when {
            raw.isBlank() -> return null
            drmJson != null && drmJson.contains("clearkey", ignoreCase = true) -> "clearkey"
            raw.startsWith("http://", true) || raw.startsWith("https://", true) -> "unsupported"
            else -> "clearkey"
        }
    val scheme = when {
        type in setOf("clearkey", "org.w3.clearkey") -> "clearkey"
        type in setOf("widevine", "com.widevine.alpha") -> "widevine"
        type in setOf("playready", "com.microsoft.playready") -> "playready"
        else -> "unsupported"
    }
    // "url|Header=value&Header2=value|R{SSM}|" - the URL, then optional headers.
    val parts = raw.split('|')
    val license = parts.firstOrNull().orEmpty().trim()
    val headers = LinkedHashMap<String, String>()
    parts.getOrNull(1)?.takeIf { it.contains('=') }?.let { parseHeaderPairs(it, headers) }
    props["license_headers"]?.takeIf { it.isNotBlank() }?.let { parseHeaderPairs(it, headers) }
    return M3uDrm(
        scheme = scheme,
        // ClearKey keeps raw "kid:key" pairs, JWK sets, or extracts pairs from Kodi's JSON keyids form.
        license = if (scheme == "clearkey") {
            clearKeyLicense(if (raw.startsWith("{")) raw else license)
        } else {
            license
        },
        licenseHeaders = headers,
        manifestType = props["manifest_type"]?.lowercase(),
    )
}

/**
 * Normalizes ClearKey declarations: `"kid:key"` pairs (kept as-is), JWK key sets
 * (`{"keys":[...]}` kept as-is), or Kodi's `{"org.w3.clearkey":{"license":{"keyids":{kid:key}}}}`
 * (converted to `"kid:key"` pairs).
 */
private fun clearKeyLicense(raw: String): String {
    if (!raw.startsWith("{")) return raw
    val root = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return raw
    if (root.containsKey("keys")) return raw
    val keyids = ((root["org.w3.clearkey"] as? JsonObject)?.get("license") as? JsonObject)
        ?.get("keyids") as? JsonObject
        ?: (root["license"] as? JsonObject)?.get("keyids") as? JsonObject
        ?: root["keyids"] as? JsonObject
        ?: return raw
    val pairs = keyids.entries.mapNotNull { (kid, value) ->
        val key = (value as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        if (kid.isNotBlank() && key != null) "$kid:$key" else null
    }
    return pairs.joinToString(",").ifBlank { raw }
}
