package com.nuvio.app.features.livetv.m3u

import com.nuvio.app.features.livetv.LiveTvCatchup
import com.nuvio.app.features.livetv.decodeXmlEntities
import com.nuvio.app.features.livetv.resolveLiveTvPlaylistReference
import kotlin.io.encoding.Base64
import kotlinx.serialization.json.*

/** Accept only actual media transports; never treat a script, web page or executable as a channel. */
private val streamUrlPattern = Regex("^(https?|rtsp|rtsps|rtmp|rtmps|udp|rtp)://[^\\s]+$", RegexOption.IGNORE_CASE)
internal fun isPlaylistStreamUrl(value: String): Boolean = streamUrlPattern.matches(value.trim())

/**
 * Format detection is content based, so PHP endpoints and extensionless URLs work just like files.
 * Other catalog formats are normalized into the same channel model used by the M3U importer.
 * No recursive network fetches, XML external entities, or automatic credential forwarding.
 */
internal object LiveTvPlaylistFormats {
    private val xspfRoot = Regex("<(?:[\\w.-]+:)?playlist\\b", RegexOption.IGNORE_CASE)
    private val xspfTrackList = Regex("<(?:[\\w.-]+:)?trackList\\b", RegexOption.IGNORE_CASE)
    private val m3uRoot = Regex("^\\s*#EXT(?:M3U|INF)\\b", RegexOption.IGNORE_CASE)
    private val splitText = Regex("^(.+?)[,\\t]\\s*((?:https?|rtsp|rtsps|rtmp|rtmps|udp|rtp)://.+)$", RegexOption.IGNORE_CASE)
    private val serviceUrl = Regex("(?:https?|rtsp|rtsps|rtmp|rtmps|udp|rtp)(?:%3a|:)(?://|%2f%2f)", RegexOption.IGNORE_CASE)

    /** Known direct media addresses must not be downloaded as an entire channel catalogue. */
    fun isDirectMediaAddress(address: String): Boolean {
        val target = address.substringBefore('|')
        if (!isPlaylistStreamUrl(target)) return false
        val scheme = target.substringBefore(':').lowercase()
        val path = target.substringBefore('?').substringBefore('#').lowercase()
        return scheme !in setOf("http", "https") || path.endsWith(".mpd") ||
            path.endsWith(".ts") || path.endsWith(".mp4") || path.endsWith(".flv") ||
            path.endsWith(".ism/manifest") || path.endsWith(".isml/manifest")
    }

    /** Explicit stream mode also allows extensionless HTTP URLs, without probing or buffering the body. */
    fun directMedia(address: String, name: String): ParsedM3uPlaylist {
        val entry = channel(name, address, null, null) ?: return ParsedM3uPlaylist(emptyList(), emptyList())
        val path = entry.streamUrl.substringBefore('?').substringBefore('#').lowercase()
        val type = when {
            path.endsWith(".m3u8") -> "hls"
            path.endsWith(".mpd") -> "dash"
            path.endsWith(".ism/manifest") || path.endsWith(".isml/manifest") -> "ss"
            path.endsWith(".ts") -> "ts"
            else -> null
        }
        return ParsedM3uPlaylist(emptyList(), listOf(entry.copy(streamType = type)))
    }

    fun isXspf(body: String): Boolean = !body.contains("<!DOCTYPE", true) && !body.contains("<!ENTITY", true) &&
        xspfRoot.find(body)?.range?.first?.let { start -> body.substring(0, start).trim().let { it.isEmpty() || it.startsWith("<?xml", true) && it.endsWith("?>") } } == true &&
        xspfTrackList.containsMatchIn(body)
    fun isOtc(body: String): Boolean {
        if (!body.trimStart().startsWith("{")) return false
        val root = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return false
        return root["channels"] is JsonArray && (root["provider"] is JsonObject || root["categories"] is JsonObject)
    }

    fun hasContent(body: String): Boolean {
        val trimmed = body.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        if (trimmed.startsWith("<")) return isXspf(trimmed)
        if (trimmed.startsWith("{")) return isOtc(trimmed)
        return trimmed.lineSequence().any { raw ->
            val line = raw.trim()
            m3uRoot.containsMatchIn(line) || isPlaylistStreamUrl(line.substringBefore('|')) ||
                splitText.matches(line) || (line.startsWith("#SERVICE ", true) && serviceUrl.containsMatchIn(line))
        }
    }

    fun parse(body: String, baseUrl: String? = null): ParsedM3uPlaylist {
        val trimmed = body.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        return when {
            isXspf(trimmed) -> parseXspf(trimmed, baseUrl)
            trimmed.startsWith("{") -> parseOtc(trimmed, baseUrl)
            trimmed.lineSequence().any { line -> m3uRoot.containsMatchIn(line.trim()) ||
                listOf("#EXTVLCOPT", "#EXTHTTP", "#KODIPROP", "#EXTGRP").any { line.trim().startsWith(it, true) } } -> M3uParser.parse(trimmed, baseUrl = baseUrl)
            else -> parseSimple(trimmed, baseUrl)
        }
    }

    private fun parseSimple(body: String, baseUrl: String?): ParsedM3uPlaylist {
        val entries = mutableListOf<ParsedM3uChannel>()
        var group: String? = null
        var pendingService: ParsedM3uChannel? = null
        fun flush() { pendingService?.let(entries::add); pendingService = null }
        body.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.isBlank()) return@forEach
            if (line.startsWith("#DESCRIPTION ", true)) {
                pendingService = pendingService?.let { it.copy(name = line.substringAfter(' ').trim().ifBlank { it.name }) }
                return@forEach
            }
            flush()
            if (line.startsWith("#NAME ", true)) {
                group = line.substringAfter(' ').trim().ifBlank { null }
                return@forEach
            }
            if (line.startsWith("#SERVICE ", true)) {
                val match = serviceUrl.find(line) ?: return@forEach
                val tail = line.substring(match.range.first)
                val escaped = Regex("^[a-z]+%3a", RegexOption.IGNORE_CASE).containsMatchIn(tail)
                val url = if (escaped) percentDecode(tail.substringBefore(':').replace("+", "%2B")) else tail
                pendingService = channel("Channel", url, group, baseUrl)
                return@forEach
            }
            if (line.startsWith("#")) return@forEach
            if (line.endsWith(",#genre#", ignoreCase = true)) {
                group = line.substringBeforeLast(',').trim().ifBlank { null }
                return@forEach
            }
            val pair = splitText.matchEntire(line)
            if (pair != null) {
                channel(pair.groupValues[1].trim(), pair.groupValues[2], group, baseUrl)?.let(entries::add)
            } else if (isPlaylistStreamUrl(line.substringBefore('|'))) {
                val name = line.substringBefore('|').substringBefore('?').substringAfterLast('/').ifBlank { "Channel" }
                // Use the same pipe-header parser as extended M3U.
                M3uParser.parse("#EXTINF:-1,$name\n$line", baseUrl = baseUrl).channels
                    .map { it.copy(group = group) }.let(entries::addAll)
            }
        }
        flush()
        return ParsedM3uPlaylist(emptyList(), entries)
    }

    private fun channel(name: String, url: String, group: String?, base: String?): ParsedM3uChannel? {
        val stream = resolveLiveTvPlaylistReference(base, url.trim())
        if (!isPlaylistStreamUrl(stream.substringBefore('|'))) return null
        val headers = linkedMapOf<String, String>()
        if ('|' in stream) parseHeaderPairs(stream.substringAfter('|'), headers)
        return ParsedM3uChannel(name.ifBlank { "Channel" }, stream.substringBefore('|'), group = group, headers = headers)
    }

    private fun parseXspf(body: String, baseUrl: String?): ParsedM3uPlaylist {
        // This is flat tag extraction, not an XML entity-expanding parser. DTDs are rejected.
        if (body.contains("<!DOCTYPE", true) || body.contains("<!ENTITY", true)) return ParsedM3uPlaylist(emptyList(), emptyList())
        fun tags(name: String, source: String) = Regex("<(?:[\\w.-]+:)?$name(?:\\s[^>]*)?>(.*?)</(?:[\\w.-]+:)?$name\\s*>",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .findAll(source).map { it.groupValues[1] }
        fun value(name: String, source: String): String? = tags(name, source).firstOrNull()
            ?.let { raw -> if (raw.startsWith("<![CDATA[") && raw.endsWith("]]>")) raw.removePrefix("<![CDATA[").removeSuffix("]]>") else decodeXmlEntities(raw) }
            ?.trim()?.ifBlank { null }
        val entries = tags("track", body).mapNotNull { track ->
            val location = value("location", track) ?: return@mapNotNull null
            val entry = channel(value("title", track) ?: "Channel", location, value("album", track), baseUrl)
                ?: return@mapNotNull null
            entry.copy(logoUrl = value("image", track)?.let { resolveLiveTvPlaylistReference(baseUrl, it) })
        }.toList()
        return ParsedM3uPlaylist(emptyList(), entries)
    }

    private fun parseOtc(body: String, baseUrl: String?): ParsedM3uPlaylist {
        val root = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull()
            ?: return ParsedM3uPlaylist(emptyList(), emptyList())
        val provider = root["provider"] as? JsonObject ?: JsonObject(emptyMap())
        val categories = root["categories"] as? JsonObject ?: JsonObject(emptyMap())
        val channels = root["channels"] as? JsonArray ?: return ParsedM3uPlaylist(emptyList(), emptyList())
        val encoded = (provider["base64"] as? JsonPrimitive)?.contentOrNull.orEmpty().split(',').map(String::trim).toSet()
        fun decoded(key: String, value: String): String? =
            if (key !in encoded && "*" !in encoded) value else runCatching {
                Base64.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL).decode(value).decodeToString(throwOnInvalidSequence = true)
            }.getOrNull()
        fun str(obj: JsonObject, key: String) = (obj[key] as? JsonPrimitive)?.contentOrNull
            ?.let { value -> if ((obj[key] as? JsonPrimitive)?.isString == true) decoded(key, value) else value }?.takeIf(String::isNotBlank)
        val epg = when (val guides = provider["epg"]) {
            is JsonArray -> guides.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.let { s -> decoded("epg", s) } }
            is JsonPrimitive -> str(provider, "epg")?.split(';', ',').orEmpty()
            else -> emptyList()
        }.map { resolveLiveTvPlaylistReference(baseUrl, it) }.filter { it.startsWith("http://", true) || it.startsWith("https://", true) }
        val entries = channels.mapNotNull { json ->
            val obj = json as? JsonObject ?: return@mapNotNull null
            val name = str(obj, "name") ?: return@mapNotNull null
            val url = str(obj, "url") ?: return@mapNotNull null
            val categoryId = str(obj, "category")
            val cat = categoryId?.let { categories[it] as? JsonObject }
            val categoryName = cat?.let { str(it, "name") } ?: categoryId
            val adult = (cat?.get("adult") as? JsonPrimitive)?.contentOrNull in setOf("true", "1")
            val group = if (adult) "Adult · ${categoryName.orEmpty()}" else categoryName
            val entry = channel(name, url, group, baseUrl) ?: return@mapNotNull null
            val headers = entry.headers.toMutableMap()
            str(obj, "user_agent")?.let { headers["User-Agent"] = it }
            str(obj, "referrer")?.let { headers["Referer"] = it }
            when (val raw = obj["headers"]) {
                is JsonObject -> raw.forEach { (key, value) ->
                    (value as? JsonPrimitive)?.contentOrNull?.let { headers[normalizeHeaderName(key)] = it }
                }
                is JsonPrimitive -> str(obj, "headers")?.let { parseHeaderPairs(it, headers) }
                else -> Unit
            }
            val props = mutableMapOf<String, String>()
            str(obj, "drm_type")?.let { props["license_type"] = it }
            (str(obj, "drm_key") ?: str(obj, "drm_url"))?.let { props["license_key"] = it }
            val streamType = str(obj, "source_format")?.lowercase()
            streamType?.let { props["manifest_type"] = it }
            val days = (str(obj, "archive_days") ?: str(provider, "archive_days"))?.toIntOrNull()
            val archive = (str(obj, "archive_type") ?: str(provider, "archive_type"))?.lowercase()
            entry.copy(
                logoUrl = str(obj, "icon")?.let { resolveLiveTvPlaylistReference(baseUrl, it) },
                epgId = str(obj, "epg_id") ?: str(obj, "epg_name"),
                channelNumber = str(obj, "number")?.toIntOrNull(),
                headers = headers.filter { (k,v) -> k.matches(Regex("[!#$%&'*+.^_`|~0-9A-Za-z-]+")) && '\r' !in v && '\n' !in v },
                streamType = streamType,
                drm = drmFromKodiProps(props),
                catchup = if ((days ?: 0) > 0) LiveTvCatchup(archive ?: "default", str(obj, "archive_source"), days!!) else null,
            )
        }
        return ParsedM3uPlaylist(epg.distinct(), entries)
    }
}
