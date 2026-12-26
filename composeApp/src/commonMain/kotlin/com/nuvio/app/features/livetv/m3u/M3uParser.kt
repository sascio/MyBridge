package com.nuvio.app.features.livetv.m3u

import com.nuvio.app.features.livetv.LiveTvCatchup
import com.nuvio.app.features.livetv.resolveLiveTvPlaylistReference
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** One channel read from a playlist, before it is given an identity or deduplicated. */
internal data class ParsedM3uChannel(
    val name: String,
    val streamUrl: String,
    val logoUrl: String? = null,
    val group: String? = null,
    val epgId: String? = null,
    val channelNumber: Int? = null,
    val headers: Map<String, String> = emptyMap(),
    val catchup: LiveTvCatchup? = null,
    val drm: M3uDrm? = null,
    /** `tvg-shift` in minutes: hours the provider's clock is off, if given per channel. */
    val shiftMinutes: Int = 0,
    val streamType: String? = null,
)

internal data class ParsedM3uPlaylist(
    val epgUrls: List<String>,
    val channels: List<ParsedM3uChannel>,
)

/**
 * Extended M3U / M3U8 playlist reader.
 *
 * Covers the attributes IPTV providers actually emit:
 *
 * - `tvg-id`, `tvg-name`, `tvg-logo` (and the `logo` alias), `group-title`,
 *   `tvg-chno` / `channel-number` / `tvg-num`, `tvg-shift`
 * - `catchup`, `catchup-type`, `catchup-source`, `catchup-days`, `catchup-correction`,
 *   `tvg-rec`, `timeshift` — per channel, and as playlist-wide defaults on `#EXTM3U`
 *   (TiviMate writes them there), where a channel's own value wins
 * - `#EXTGRP:` for the group when `group-title` is absent
 * - `#EXTVLCOPT:` user agent / referrer / origin / cookie, before *or* after `#EXTINF`
 * - `#EXTHTTP:` JSON header blocks (TiviMate)
 * - `#KODIPROP:` DRM properties, including Kodi's `stream_headers` / `common_headers`
 * - `url|User-Agent=...&Referer=...` inline headers (Kodi/perfect-player style)
 * - `#EXTM3U url-tvg=` / `x-tvg-url=` / `tvg-url=` guide addresses, comma separated
 *
 * Playing a playlist is not enough on its own: an entry has to be read the way the
 * provider meant it, which is why unknown lines are skipped rather than treated as
 * URLs and why a line that is a header directive is never mistaken for a stream.
 */
internal object M3uParser {

    private val KODI_HEADER_PROPS = listOf("stream_headers", "manifest_headers", "common_headers")

    /** Catch-up keys that may be set once for the whole playlist on its `#EXTM3U` line. */
    private val PLAYLIST_CATCHUP_KEYS = listOf(
        "catchup", "catchup-type", "catchup-source", "catchup-days",
        "catchup-correction", "tvg-rec", "timeshift", "tvg-shift", "catchup-enable", "catchup-time",
    )

    private val EPG_KEYS = listOf("url-tvg", "x-tvg-url", "tvg-url")

    /**
     * Reads [payload].
     *
     * [skip] is consulted with each entry's link before the entry is built, so a
     * provider returning an enormous VOD catalogue (`m3u_plus` links routinely exceed
     * 100,000 entries) can be filtered without first materialising every channel.
     */
    fun parse(payload: String, skip: ((String) -> Boolean)? = null, baseUrl: String? = null): ParsedM3uPlaylist {
        val epgUrls = mutableListOf<String>()
        val channels = ArrayList<ParsedM3uChannel>(1024)

        var logoPrefix: String? = null
        var pendingInfo: String? = null
        var pendingGroup: String? = null
        val pendingHeaders = LinkedHashMap<String, String>()
        val pendingProps = LinkedHashMap<String, String>()
        val playlistCatchup = HashMap<String, String>(8)

        payload.lineSequence().forEach { rawLine ->
            // A byte-order mark on the first line would otherwise hide #EXTM3U, and
            // some providers serve the playlist with one.
            val line = rawLine.trim().removePrefix("\uFEFF")
            if (line.isEmpty()) return@forEach
            when {
                line.startsWith("#EXTM3U", ignoreCase = true) -> {
                    val attrs = M3uAttributes.scan(line)
                    logoPrefix = attrs["url-logo"]?.takeIf(String::isNotBlank)?.let { resolveLiveTvPlaylistReference(baseUrl, it) }
                    PLAYLIST_CATCHUP_KEYS.forEach { key ->
                        attrs[key]?.takeIf { it.isNotBlank() }?.let { playlistCatchup[key] = it }
                    }
                    // Ordered by where each key appears on the line, not by key name, so
                    // the guide list keeps the order the playlist declared - the same
                    // order the reference implementation and every other client show.
                    EPG_KEYS
                        .withIndex()
                        .sortedBy { (_, key) ->
                            line.indexOf(key, ignoreCase = true).let { if (it < 0) Int.MAX_VALUE else it }
                        }
                        .forEach { (_, key) ->
                            attrs[key]?.split(',', ';')
                                ?.map(String::trim)
                                ?.filter(String::isNotBlank)
                                ?.map { resolveLiveTvPlaylistReference(baseUrl, it) }
                                ?.filter {
                                    it.startsWith("http://", ignoreCase = true) ||
                                        it.startsWith("https://", ignoreCase = true)
                                }
                                ?.let(epgUrls::addAll)
                        }
                }

                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    if (pendingInfo != null) pendingGroup = null
                    pendingInfo = line
                    // Header directives may appear before or after #EXTINF. They are
                    // cleared when the entry's link is read, not here, so a playlist
                    // that writes them first does not lose them.
                }

                line.startsWith("#EXTGRP", ignoreCase = true) -> {
                    pendingGroup = line.substringAfter(':', "").trim().ifEmpty { null }
                }

                line.startsWith("#EXTVLCOPT", ignoreCase = true) -> {
                    val opt = line.substringAfter(':', "")
                    val key = opt.substringBefore('=').trim().lowercase()
                    val value = opt.substringAfter('=', "").trim().trim('"')
                    if (value.isNotBlank()) {
                        when (key) {
                            "http-user-agent" -> pendingHeaders["User-Agent"] = value
                            "http-referrer", "http-referer" -> pendingHeaders["Referer"] = value
                            "http-origin" -> pendingHeaders["Origin"] = value
                            "http-cookie" -> pendingHeaders["Cookie"] = value
                        }
                    }
                }

                line.startsWith("#KODIPROP", ignoreCase = true) -> {
                    val prop = line.substringAfter(':', "")
                    val key = prop.substringBefore('=').trim().lowercase()
                        .removePrefix("inputstream.adaptive.")
                        .removePrefix("inputstream.")
                    if (key.isNotEmpty()) pendingProps[key] = prop.substringAfter('=', "").trim()
                }

                // TiviMate-style request headers: #EXTHTTP:{"User-Agent":"...","Referer":"..."}
                // Matched before the bare '#' case below, which would otherwise swallow it.
                line.startsWith("#EXTHTTP", ignoreCase = true) -> {
                    parseExtHttp(line.substringAfter(':', ""))
                        .forEach { (key, value) -> pendingHeaders[normalizeHeaderName(key)] = value }
                }

                line.startsWith("#") -> Unit

                else -> {
                    val info = pendingInfo
                    val pipe = line.indexOf('|')
                    val target = if (pipe > 0) line.substring(0, pipe).trim() else line
                    val plainUrl = isPlaylistStreamUrl(target)
                    if ((info != null || plainUrl) && target.isNotBlank() && skip?.invoke(target) != true) {
                        // A basic M3U may be a list of URLs without extended metadata.
                        val effectiveInfo = info ?: "#EXTINF:-1," + target.substringBefore('?').substringAfterLast('/').ifBlank { "Channel" }
                        // Kodi header properties are headers, not DRM settings.
                        KODI_HEADER_PROPS.forEach { key ->
                            val value = pendingProps[key]
                            if (!value.isNullOrBlank()) parseHeaderPairs(value, pendingHeaders)
                        }
                        val channel = buildChannel(
                            info = effectiveInfo,
                            extGroup = pendingGroup,
                            urlLine = line,
                            directiveHeaders = pendingHeaders,
                            playlistCatchup = playlistCatchup,
                            drm = if (pendingProps.isEmpty()) null else drmFromKodiProps(pendingProps),
                        )
                        channels += channel.copy(
                            streamUrl = resolveLiveTvPlaylistReference(baseUrl, channel.streamUrl),
                            logoUrl = channel.logoUrl?.let { logo ->
                                resolveLiveTvPlaylistReference(logoPrefix?.trimEnd('/')?.plus("/") ?: baseUrl, logo)
                            },
                            streamType = (pendingProps["manifest_type"] ?: channel.streamType)?.lowercase()?.takeIf { it.isNotBlank() },
                        )
                    }
                    pendingInfo = null
                    pendingGroup = null
                    pendingHeaders.clear()
                    pendingProps.clear()
                }
            }
        }

        return ParsedM3uPlaylist(epgUrls = epgUrls.distinct(), channels = channels)
    }

    private fun buildChannel(
        info: String,
        extGroup: String?,
        urlLine: String,
        directiveHeaders: Map<String, String>,
        playlistCatchup: Map<String, String>,
        drm: M3uDrm?,
    ): ParsedM3uChannel {
        // A channel's own attributes win over the playlist-wide defaults.
        // stopAtName: everything after the display-name comma is the channel's name,
        // not attribute space.
        val attrs = if (playlistCatchup.isEmpty()) {
            M3uAttributes.scan(info, stopAtName = true)
        } else {
            HashMap(playlistCatchup).apply { putAll(M3uAttributes.scan(info, stopAtName = true)) }
        }

        val name = M3uAttributes.displayName(info)
            .ifBlank { attrs["tvg-name"].orEmpty().trim() }
            .ifBlank { "Channel" }

        // Only build a header map when something actually contributes to it: the vast
        // majority of channels carry no headers at all, and an empty map per channel is
        // not worth the allocations in a 100k-entry playlist.
        val pipe = urlLine.indexOf('|')
        val hasOwnHeaders = pipe > 0 ||
            "user-agent" in attrs || "http-user-agent" in attrs ||
            "http-referrer" in attrs || "http-referer" in attrs || "referrer" in attrs || "referer" in attrs ||
            "http-origin" in attrs || "http-cookie" in attrs || "http-authorization" in attrs
        val headers = if (hasOwnHeaders) LinkedHashMap(directiveHeaders) else null
        var url = urlLine
        if (headers != null) {
            if (pipe > 0) {
                url = urlLine.substring(0, pipe)
                parseHeaderPairs(urlLine.substring(pipe + 1), headers)
            }
            (attrs["user-agent"] ?: attrs["http-user-agent"])?.let { headers["User-Agent"] = it }
            (attrs["http-referrer"] ?: attrs["http-referer"] ?: attrs["referrer"] ?: attrs["referer"])
                ?.let { headers["Referer"] = it }
            attrs["http-origin"]?.let { headers["Origin"] = it }
            attrs["http-cookie"]?.let { headers["Cookie"] = it }
            attrs["http-authorization"]?.let { headers["Authorization"] = it }
        }

        val catchupType = attrs["catchup"] ?: attrs["catchup-type"]
        val catchupDays = (attrs["catchup-days"] ?: attrs["tvg-rec"] ?: attrs["timeshift"])
            ?.trim()
            ?.toIntOrNull() ?: attrs["catchup-time"]?.toLongOrNull()?.takeIf { it > 0 }?.let { (it / 86400L + if (it % 86400L != 0L) 1L else 0L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt() }
        val catchup = if (attrs["catchup-enable"]?.lowercase() !in setOf("0", "false") && (catchupType != null || (catchupDays ?: 0) > 0)) {
            LiveTvCatchup(
                type = (catchupType ?: "default").trim().lowercase(),
                source = attrs["catchup-source"]?.trim()?.ifEmpty { null },
                days = catchupDays ?: 1,
                // Some providers write "2,5" with a comma for a decimal point.
                correctionHours = attrs["catchup-correction"]?.trim()?.replace(',', '.')?.toDoubleOrNull()
                    ?: 0.0,
            )
        } else {
            null
        }

        return ParsedM3uChannel(
            name = name.trim().ifEmpty { "Channel" },
            streamUrl = url.trim(),
            logoUrl = (attrs["tvg-logo"] ?: attrs["logo"])?.trim()?.ifEmpty { null },
            // "group-title" may list several groups separated by ';'; the first is the
            // channel's group, which is what the reference does.
            group = (attrs["group-title"]?.trim()?.ifEmpty { null } ?: extGroup)
                ?.split(';')?.firstOrNull()?.trim()?.ifEmpty { null },
            epgId = (attrs["tvg-id"] ?: attrs["ch-id"] ?: attrs["tvg-name"])?.trim()?.ifEmpty { null },
            channelNumber = (attrs["tvg-chno"] ?: attrs["channel-number"] ?: attrs["tvg-num"] ?: attrs["ch-number"])
                ?.trim()
                ?.toIntOrNull(),
            // Copy: the caller clears pendingHeaders as soon as this entry is built, so
            // handing the live map out would empty every channel's headers one line later.
            headers = (headers ?: LinkedHashMap(directiveHeaders)).filter { (key, value) ->
                key.matches(Regex("[!#$%&'*+.^_`|~0-9A-Za-z-]+")) && '\r' !in value && '\n' !in value
            },
            streamType = attrs["source-format"] ?: attrs["source_format"],
            catchup = catchup,
            drm = drm,
            shiftMinutes = attrs["tvg-shift"]
                ?.trim()
                ?.removePrefix("+")
                ?.replace(',', '.')
                ?.toDoubleOrNull()
                // Beyond a day of shift is a misread attribute, not a real offset.
                ?.takeIf { it.isFinite() && it > -25.0 && it < 25.0 }
                ?.let { (it * 60).toInt() }
                ?: 0,
        )
    }

    /**
     * Reads `#EXTHTTP:` values.
     *
     * TiviMate writes a JSON object here. Rather than pull in a JSON parser for one
     * directive, this reads the flat `"key":"value"` shape it actually emits and
     * ignores anything it does not understand, which is the safe failure direction:
     * a channel without a Referer still plays, whereas a malformed parse that threw
     * would lose every channel after it.
     */
    private fun parseExtHttp(raw: String): Map<String, String> {
        val strict = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
        if (strict != null) return strict.mapNotNull { (key, element) ->
            (element as? JsonPrimitive)?.contentOrNull?.let { normalizeHeaderName(key) to it }
        }.toMap()
        val body = raw.trim().removeSurrounding("{", "}").trim()
        if (body.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        val pattern = Regex("""["']([^"']+)["']\s*:\s*["']([^"']*)["']""")
        pattern.findAll(body).forEach { match ->
            val key = match.groupValues[1]
            val value = match.groupValues[2]
            if (key.isNotBlank()) out[normalizeHeaderName(key)] = decodeHeaderValue(value)
        }
        return out
    }
}
