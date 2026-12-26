package com.nuvio.app.features.livetv.recording

import com.nuvio.app.features.livetv.resolveLiveTvPlaylistReference
import io.ktor.client.HttpClient
import io.ktor.client.request.head
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.utils.io.readAvailable
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.http.contentLength
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.math.ceil

/** A recording owns its network session and its on-disk HLS bundle. */
internal class LiveTvHlsCapture(
    private val bundle: String,
    private val sourceUrl: String,
    private val headers: Map<String, String>,
    private val archiveDuration: Double? = null,
    private val progress: (bytes: Long, hasGaps: Boolean) -> Unit,
) {
    private data class Data(val url: String, val bytes: ByteArray)
    private data class Range(val length: Long, val start: Long)
    private data class Key(val url: String, val iv: String?, val declaration: Int)
    private data class Init(val url: String, val range: Range?, val key: Key?)
    private class UnsupportedEncryption : IllegalArgumentException("This HLS encryption format cannot be recorded")
    private data class Part(val sequence: Long, val url: String, val duration: Double, val discontinuity: Boolean, val range: Range?, val map: Init?, val key: Key?, val missing: Boolean)
    private data class Media(val target: Int, val parts: List<Part>, val ended: Boolean)
    private data class Saved(val name: String, val duration: Double, val discontinuity: Boolean, val map: String?)
    private data class Choice(val video: String, val audio: String?, val attributes: String)
    private var totalBytes = 0L
    private var hasGaps = false
    private val client = liveTvHlsHttpClient()

    private suspend fun fetch(url: String, range: Range? = null, maxBytes: Int = 128 * 1024 * 1024): Data {
        return client.prepareGet(url) {
            this@LiveTvHlsCapture.headers.forEach { (key, value) ->
                if (!key.equals("Range", true) && !key.equals("Accept-Encoding", true)) header(key, value)
            }
            header(HttpHeaders.AcceptEncoding, "identity")
            if (range != null) header(HttpHeaders.Range, "bytes=${range.start}-${range.start + range.length - 1}")
        }.execute { response ->
            if (response.status.value !in 200..299 || (range != null && response.status.value != 206)) {
                error("HLS request failed (HTTP ${response.status.value})")
            }
            if (range != null) {
                val contentRange = response.headers[HttpHeaders.ContentRange].orEmpty()
                val match = Regex("bytes (\\d+)-(\\d+)/(?:\\d+|\\*)", RegexOption.IGNORE_CASE).matchEntire(contentRange.trim())
                check(match?.groupValues?.get(1)?.toLongOrNull() == range.start &&
                    match?.groupValues?.get(2)?.toLongOrNull() == range.start + range.length - 1) { "Invalid HLS byte range response" }
            }
            val length = response.contentLength()
            require(length == null || length <= maxBytes) { "HLS response is too large" }
            val input = response.bodyAsChannel()
            val chunks = mutableListOf<ByteArray>()
            var count = 0
            while (true) {
                val buffer = ByteArray(minOf(64 * 1024, maxBytes - count + 1))
                val read = input.readAvailable(buffer, 0, buffer.size)
                if (read < 0) break
                if (read == 0) continue
                count += read
                require(count <= maxBytes) { "HLS response is too large" }
                chunks += buffer.copyOf(read)
            }
            if (range != null && count.toLong() != range.length) error("Incomplete HLS byte range")
            val bytes = ByteArray(count)
            var offset = 0
            chunks.forEach { chunk -> chunk.copyInto(bytes, offset); offset += chunk.size }
            Data(response.call.request.url.toString(), bytes)
        }
    }

    private fun attribute(line: String, name: String): String? =
        Regex("(?:^|[,:])${name}=(\"([^\"]*)\"|[^,]*)").find(line)?.let {
            it.groupValues[2].ifEmpty { it.groupValues[1] }
        }?.takeIf { it.isNotEmpty() }

    private fun choose(url: String, text: String): Choice? {
        val lines = text.lineSequence().map(String::trim).toList()
        val variants = lines.mapIndexedNotNull { index, line ->
            if (!line.startsWith("#EXT-X-STREAM-INF:")) null else {
                val uri = lines.drop(index + 1).firstOrNull { it.isNotEmpty() && !it.startsWith('#') }
                uri?.let { Triple(attribute(line, "BANDWIDTH")?.toLongOrNull() ?: 0L, line, it) }
            }
        }
        val best = variants.maxByOrNull { it.first } ?: return null
        val group = attribute(best.second, "AUDIO")
        val audios = lines.filter { it.startsWith("#EXT-X-MEDIA:") && attribute(it, "TYPE") == "AUDIO" && attribute(it, "GROUP-ID") == group }
        val audio = (audios.firstOrNull { attribute(it, "DEFAULT") == "YES" } ?: audios.firstOrNull())
            ?.let { attribute(it, "URI") }?.let { resolveLiveTvPlaylistReference(url, it) }
        val attrs = buildList {
            add("BANDWIDTH=${best.first.coerceAtLeast(1)}")
            attribute(best.second, "CODECS")?.let { add("CODECS=\"$it\"") }
            attribute(best.second, "RESOLUTION")?.let { add("RESOLUTION=$it") }
            attribute(best.second, "FRAME-RATE")?.let { add("FRAME-RATE=$it") }
        }.joinToString(",")
        return Choice(resolveLiveTvPlaylistReference(url, best.third), audio, attrs)
    }

    private fun parseRange(value: String, next: Long): Range {
        val length = value.substringBefore('@').toLongOrNull()?.takeIf { it > 0 } ?: error("Invalid HLS byte range")
        val start = value.substringAfter('@', "").toLongOrNull() ?: next
        require(start >= 0 && start <= Long.MAX_VALUE - length)
        return Range(length, start)
    }

    private fun parse(url: String, text: String): Media {
        require(text.trimStart('\uFEFF', ' ', '\n', '\r', '\t').startsWith("#EXTM3U")) { "Invalid HLS playlist" }
        val lines = text.lineSequence().map(String::trim).toList()
        val target = lines.firstOrNull { it.startsWith("#EXT-X-TARGETDURATION:") }?.substringAfter(':')?.toIntOrNull()?.coerceIn(1, 3600) ?: 6
        var sequence = lines.firstOrNull { it.startsWith("#EXT-X-MEDIA-SEQUENCE:") }?.substringAfter(':')?.toLongOrNull() ?: 0L
        val skipped = lines.firstOrNull { it.startsWith("#EXT-X-SKIP:") }
            ?.let { attribute(it, "SKIPPED-SEGMENTS")?.toLongOrNull() } ?: 0L
        require(sequence >= 0 && skipped >= 0 && sequence <= Long.MAX_VALUE - skipped - lines.size) {
            "Invalid HLS media sequence"
        }
        sequence += skipped
        var missing = false
        var duration = target.toDouble()
        var disc = false
        var rangeSpec: String? = null
        var previousEnd = 0L
        var previousUrl: String? = null
        var map: Init? = null
        var key: Key? = null
        var declaration = 0
        val parts = mutableListOf<Part>()
        for (line in lines) when {
            line.startsWith("#EXT-X-KEY:") -> {
                key = when (attribute(line, "METHOD")) {
                    "NONE" -> null
                    "AES-128" -> {
                        if ((attribute(line, "KEYFORMAT") ?: "identity") != "identity") throw UnsupportedEncryption()
                        val keyUrl = attribute(line, "URI")?.let { resolveLiveTvPlaylistReference(url, it) }
                            ?: error("Missing HLS AES-128 key URI")
                        Key(keyUrl, attribute(line, "IV"), declaration++)
                    }
                    else -> throw UnsupportedEncryption()
                }
            }
            line.startsWith("#EXT-X-MAP:") -> {
                val mapUrl = attribute(line, "URI")?.let { resolveLiveTvPlaylistReference(url, it) } ?: error("Missing HLS initialization segment")
                require(key == null || key.iv != null) { "Encrypted HLS initialization segment requires an IV" }
                map = Init(mapUrl, attribute(line, "BYTERANGE")?.let { parseRange(it, 0) }, key)
            }
            line.startsWith("#EXTINF:") -> duration = line.substringAfter(':').substringBefore(',').toDoubleOrNull()?.takeIf { it > 0 } ?: target.toDouble()
            line.startsWith("#EXT-X-BYTERANGE:") -> rangeSpec = line.substringAfter(':')
            line == "#EXT-X-DISCONTINUITY" -> disc = true
            line == "#EXT-X-GAP" -> missing = true
            line.isNotBlank() && !line.startsWith('#') -> {
                val segmentUrl = resolveLiveTvPlaylistReference(url, line)
                val range = rangeSpec?.let { parseRange(it, if (segmentUrl == previousUrl) previousEnd else 0L) }
                parts += Part(sequence++, segmentUrl, duration, disc, range, map, key, missing)
                previousUrl = segmentUrl; previousEnd = range?.let { it.start + it.length } ?: 0L
                rangeSpec = null; disc = false; missing = false; duration = target.toDouble()
            }
        }
        return Media(target, parts, lines.any { it == "#EXT-X-ENDLIST" })
    }

    private inner class Track(var url: String, private val prefix: String, private val playlist: String) {
        private val saved = mutableListOf<Saved>()
        private var lastSequence: Long? = null
        private var gap = false
        private var mapKey: Init? = null
        private var mapName: String? = null
        private var target = 6
        private var fileIndex = 0
        private var savedDuration = 0.0
        val reachedArchiveEnd: Boolean get() = archiveDuration?.let { savedDuration >= it } == true
        val hasSegments: Boolean get() = saved.isNotEmpty()

        suspend fun read(): Media {
            val data = fetch(url, maxBytes = 4 * 1024 * 1024)
            url = data.url
            return parse(data.url, data.bytes.decodeToString())
        }
        suspend fun save(media: Media) {
            target = media.target
            if (lastSequence != null && media.parts.lastOrNull()?.sequence?.let { it < lastSequence!! } == true) {
                lastSequence = null; gap = saved.isNotEmpty()
                hasGaps = hasGaps || gap
            }
            val parts = if (archiveDuration == null && lastSequence == null && saved.isEmpty() && !media.ended) media.parts.takeLast(3) else media.parts
            // A new poll can rotate keys at the same URI. Keep keys only for this media snapshot.
            val keys = mutableMapOf<Key, ByteArray>()
            suspend fun segment(url: String, range: Range?, encryption: Key?, sequence: Long): ByteArray {
                val keyBytes = encryption?.let { key ->
                    keys[key] ?: fetch(key.url, maxBytes = 16).bytes.also {
                        require(it.size == 16) { "Invalid HLS AES-128 key" }
                        keys[key] = it
                    }
                }
                val data = fetch(url, range).bytes
                require(data.isNotEmpty()) { "Empty HLS segment" }
                return if (encryption != null && keyBytes != null) {
                    decryptLiveTvHlsAes128(data, keyBytes, hlsAes128Iv(encryption.iv, sequence))
                } else data
            }
            for (part in parts) {
                if (!media.ended && reachedArchiveEnd) break
                if (lastSequence != null && part.sequence <= lastSequence!!) continue
                if (lastSequence != null && part.sequence > lastSequence!! + 1) {
                    gap = true
                    hasGaps = true
                }
                if (part.missing) {
                    lastSequence = part.sequence
                    gap = true
                    hasGaps = true
                    progress(totalBytes, hasGaps)
                    continue
                }
                if (part.map != mapKey) {
                    mapName = part.map?.let { map ->
                        val name = "${prefix}init${fileIndex++}.mp4"
                        val data = segment(map.url, map.range, map.key, part.sequence)
                        check(LiveTvHlsStorage.write(bundle, name, data)) { "Cannot write HLS initialization segment" }
                        totalBytes += data.size
                        name
                    }
                    mapKey = part.map
                }
                val data = segment(part.url, part.range, part.key, part.sequence)
                val ext = part.url.substringBefore('?').substringAfterLast('.', "").lowercase()
                    .takeIf { it in setOf("ts", "m4s", "mp4", "aac", "mp3", "vtt") }
                    ?: when {
                        part.map != null -> "m4s"
                        data.size > 188 && data[0] == 0x47.toByte() && data[188] == 0x47.toByte() -> "ts"
                        else -> "bin"
                    }
                val name = "$prefix${fileIndex++}.$ext"
                check(LiveTvHlsStorage.write(bundle, name, data)) { "Cannot write HLS segment" }
                totalBytes += data.size
                saved += Saved(name, part.duration, part.discontinuity || gap, mapName)
                savedDuration += part.duration
                gap = false; lastSequence = part.sequence
                write(false)
                progress(totalBytes, hasGaps)
            }
        }
        fun write(ended: Boolean) {
            if (saved.isEmpty()) return
            val text = buildString {
                append("#EXTM3U\n#EXT-X-VERSION:6\n#EXT-X-TARGETDURATION:")
                append(maxOf(target, ceil(saved.maxOf { it.duration }).toInt())).append("\n#EXT-X-MEDIA-SEQUENCE:0\n#EXT-X-PLAYLIST-TYPE:EVENT\n")
                var lastMap: String? = null
                saved.forEach { part ->
                    if (part.discontinuity) append("#EXT-X-DISCONTINUITY\n")
                    if (part.map != lastMap && part.map != null) append("#EXT-X-MAP:URI=\"").append(part.map).append("\"\n")
                    lastMap = part.map
                    append("#EXTINF:").append(part.duration).append(",\n").append(part.name).append('\n')
                }
                if (ended) append("#EXT-X-ENDLIST\n")
            }
            check(LiveTvHlsStorage.write(bundle, playlist, text.encodeToByteArray())) { "Cannot write HLS recording playlist" }
        }
    }

    data class Result(val bytes: Long, val hasGaps: Boolean)

    suspend fun capture(): Result = withContext(Dispatchers.Default) {
        var video: Track? = null
        var audio: Track? = null
        try {
            suspend fun firstResponse(): Data {
                var failures = 0
                while (true) {
                    try {
                        return fetch(sourceUrl, maxBytes = 4 * 1024 * 1024)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        if (++failures > 20) throw error
                        delay((failures * 2_000L).coerceAtMost(15_000))
                    }
                }
            }
            val first = firstResponse()
            val text = first.bytes.decodeToString()
            val choice = if (text.contains("#EXT-X-STREAM-INF:")) choose(first.url, text) ?: error("HLS master has no playable variant") else null
            val videoTrack = Track(choice?.video ?: first.url, "v", if (choice?.audio == null) "index.m3u8" else "video.m3u8")
            val audioTrack = choice?.audio?.let { Track(it, "a", "audio.m3u8") }
            video = videoTrack
            audio = audioTrack
            val master = choice?.takeIf { it.audio != null }?.let {
                "#EXTM3U\n#EXT-X-VERSION:6\n#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"aud\",NAME=\"Audio\",DEFAULT=YES,AUTOSELECT=YES,URI=\"audio.m3u8\"\n#EXT-X-STREAM-INF:${it.attributes},AUDIO=\"aud\"\nvideo.m3u8\n"
            }
            var masterWritten = false
            // Use the first media response itself. A short live window can move before a second GET.
            var initialMedia = if (choice == null) parse(first.url, text) else null
            var failures = 0
            while (true) {
                try {
                    val media = initialMedia ?: videoTrack.read()
                    initialMedia = null
                    videoTrack.save(media)
                    audioTrack?.let { it.save(it.read()) }
                    if (!masterWritten && master != null && videoTrack.hasSegments && audioTrack?.hasSegments == true) {
                        check(LiveTvHlsStorage.write(bundle, "index.m3u8", master.encodeToByteArray()))
                        masterWritten = true
                        progress(totalBytes, hasGaps)
                    }
                    failures = 0
                    if (media.ended || (videoTrack.reachedArchiveEnd && (audioTrack == null || audioTrack.reachedArchiveEnd))) break
                    delay((media.target * 500L).coerceIn(1_000, 6_000))
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (error: Exception) {
                    if (error is UnsupportedEncryption || ++failures > 20) throw error
                    delay((failures * 2_000L).coerceAtMost(15_000))
                }
            }
        } finally {
            withContext(NonCancellable) {
                try { video?.write(true); audio?.write(true) } finally { client.close() }
            }
        }
        Result(totalBytes, hasGaps)
    }
}

internal expect fun liveTvHlsHttpClient(): HttpClient

/** Some providers expose HLS at extensionless addresses. A bounded HEAD never consumes a live stream. */
internal suspend fun probeLiveTvHls(url: String, headers: Map<String, String>): Boolean {
    if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return false
    val client = liveTvHlsHttpClient()
    val sourceHeaders = headers
    return try {
        withTimeout(8_000) {
            fun isPlaylist(type: String, finalUrl: String): Boolean =
                type.substringBefore(';').trim().lowercase() in setOf(
                    "application/vnd.apple.mpegurl", "application/x-mpegurl", "audio/mpegurl", "audio/x-mpegurl",
                ) || finalUrl.substringBefore('?').endsWith(".m3u8", true)
            val head = client.head(url) {
                sourceHeaders.forEach { (key, value) -> header(key, value) }
            }
            val type = head.headers[HttpHeaders.ContentType].orEmpty()
            if (head.status.value in 200..299 && isPlaylist(type, head.call.request.url.toString())) {
                true
            } else {
                // Some IPTV servers reject HEAD or mislabel playlists (including as
                // text/plain or video types), so an unfamiliar MIME type is not proof
                // that this is a raw stream.
                // Inspect only the beginning and close the response even if it is a live TS stream.
                client.prepareGet(url) {
                    sourceHeaders.forEach { (key, value) ->
                        if (!key.equals("Range", true) && !key.equals("Accept-Encoding", true)) header(key, value)
                    }
                    header(HttpHeaders.Range, "bytes=0-511")
                    header(HttpHeaders.AcceptEncoding, "identity")
                }.execute { response ->
                    if (response.status.value !in 200..299) false else {
                        val bytes = ByteArray(16)
                        val channel = response.bodyAsChannel()
                        var count = 0
                        while (count < bytes.size) {
                            val n = channel.readAvailable(bytes, count, bytes.size - count)
                            if (n < 0) break
                            if (n > 0) count += n
                            if (count >= 10) break
                        }
                        bytes.decodeToString(0, count).trimStart('\uFEFF', ' ', '\r', '\n', '\t').startsWith("#EXTM3U")
                    }
                }
            }
        }
    } catch (cancelled: kotlinx.coroutines.TimeoutCancellationException) {
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        false
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    } finally { client.close() }
}
