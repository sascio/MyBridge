@file:OptIn(kotlin.time.ExperimentalTime::class)

package com.nuvio.app.features.livetv

import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/**
 * Archive ("catch-up") playback support for the playlists that provide it.
 *
 * Many IPTV providers keep a few days of a channel's past, and the M3U entry says
 * how to ask for it through `catchup*` / `timeshift` attributes. Without this, an
 * EPG programme that has already finished is history the user can read but not
 * watch — which is most of what an EPG is for.
 *
 * The formats here are the ones panels actually emit: a template in
 * `catchup-source`, Xtream's `/timeshift/` paths, the older `timeshift.php`
 * form, Flussonic's `-start-duration` path, and the plain `?utc=&lutc=` shift.
 */
data class LiveTvCatchup(
    val type: String,
    val source: String? = null,
    val days: Int = 1,
    /** `catchup-correction` from the playlist: hours the provider's clock is off. */
    val correctionHours: Double = 0.0,
) {
    /** The archive window in milliseconds; at least one day, as providers treat it. */
    val windowMillis: Long get() = days.coerceAtLeast(1) * 86_400_000L
}

/**
 * Clamps [catchup]'s archive retention window to [capDays] when [capDays] is positive
 * and smaller than the playlist's declared days (ported from Nuvio-One-M 1.1.0-beta11).
 */
internal fun applyLiveTvCatchupDaysCap(
    catchup: LiveTvCatchup?,
    capDays: Int,
): LiveTvCatchup? {
    if (catchup == null || capDays <= 0 || catchup.days <= capDays) return catchup
    return catchup.copy(days = capDays)
}

/**
 * Whether [programme] can still be replayed from [channel]'s archive at [nowMillis].
 *
 * A programme that has not finished is live, not archived — its end is in the
 * future, so there is nothing to replay yet.
 */
internal fun liveTvCatchupAvailable(
    channel: LiveTvChannel,
    programme: LiveTvEpgProgram,
    nowMillis: Long,
): Boolean {
    val catchup = channel.catchup ?: return false
    if (programme.startMillis >= nowMillis) return false
    return nowMillis - programme.startMillis <= catchup.windowMillis
}

/**
 * Builds the archive URL for [programme] on [channel], or null when the channel
 * has no archive or the provider's format cannot be expressed.
 *
 * @param preferHls ask Xtream panels for HLS rather than TS; HLS replays carry a
 *   duration, so the seek bar and skipping work instead of being a live edge.
 * @param serverTimeZone the panel's own zone when known, because Xtream writes
 *   times in server time and a wrong zone replays a programme hours off.
 */
internal fun buildLiveTvCatchupUrl(
    channel: LiveTvChannel,
    programme: LiveTvEpgProgram,
    nowMillis: Long,
    preferHls: Boolean = false,
    serverTimeZone: String? = null,
): String? {
    val catchup = channel.catchup ?: return null
    if (!liveTvCatchupAvailable(channel, programme, nowMillis)) return null
    return buildLiveTvCatchupUrl(
        liveUrl = channel.streamUrl,
        catchup = catchup,
        startMillis = programme.startMillis,
        endMillis = programme.endMillis,
        nowMillis = nowMillis,
        preferHls = preferHls,
        serverTimeZone = serverTimeZone,
    )
}

internal fun buildLiveTvCatchupUrl(
    liveUrl: String,
    catchup: LiveTvCatchup,
    startMillis: Long,
    endMillis: Long,
    nowMillis: Long,
    preferHls: Boolean = false,
    serverTimeZone: String? = null,
): String? {
    val correctionMillis = (catchup.correctionHours * 3_600_000.0).toLong()
    val startC = startMillis + correctionMillis
    val start = startC / 1000
    val end = (endMillis + correctionMillis) / 1000
    val now = nowMillis / 1000
    val duration = (end - start).coerceAtLeast(60)
    val xtreamGuess = { xtreamCatchupUrl(liveUrl, startC, duration, preferHls, serverTimeZone) }
    // Templates supplied by the playlist: times are written in the server's clock
    // when it is known, since that is the clock the panel reads them in.
    val fillIn = { template: String ->
        fillCatchupTemplate(template, start, end, now, duration, serverTimeZone)
    }
    return when (catchup.type.lowercase()) {
        "append" -> catchup.source?.let { liveUrl + fillIn(it) }
        "default" -> {
            val source = catchup.source
            when {
                source.isNullOrBlank() -> xtreamGuess() ?: shiftedCatchupUrl(liveUrl, start, now)
                source.startsWith("http", ignoreCase = true) -> fillIn(source)
                else -> liveUrl + fillIn(source)
            }
        }
        // `shift` means the server takes ?utc=&lutc=, and says so explicitly. Only
        // fall back to an Xtream path when the live URL does not even accept a
        // query string, which would make the shift URL unplayable.
        "shift", "timeshift" ->
            if (liveUrl.contains('?')) {
                shiftedCatchupUrl(liveUrl, start, now)
            } else {
                xtreamGuess() ?: shiftedCatchupUrl(liveUrl, start, now)
            }
        "flussonic", "flussonic-hls", "flussonic-ts", "fs" ->
            flussonicCatchupUrl(liveUrl, start, duration)
        "xc", "xtream" -> xtreamCatchupUrl(liveUrl, startC, duration, preferHls, serverTimeZone)
        else -> catchup.source?.let { fillIn(it) }
    }
}

/** `?utc=<start>&lutc=<now>`: the plainest form a panel accepts. */
private fun shiftedCatchupUrl(url: String, startSeconds: Long, nowSeconds: Long): String {
    val separator = if (url.contains('?')) '&' else '?'
    return "$url${separator}utc=$startSeconds&lutc=$nowSeconds"
}

/** Flussonic keeps archives at `<host>/<path>/<index>-<start>-<duration>.m3u8`. */
private fun flussonicCatchupUrl(url: String, startSeconds: Long, durationSeconds: Long): String? {
    val match = Regex("""^(https?://[^/]+)/(.*)/([^/?]*)(\?.*)?$""").find(url) ?: return null
    val host = match.groupValues[1]
    val stream = match.groupValues[2]
    val file = match.groupValues[3]
    val query = match.groupValues[4]
    return if (file.endsWith(".m3u8") || file.isEmpty()) {
        val base = file.removeSuffix(".m3u8").ifEmpty { "index" }
        "$host/$stream/$base-$startSeconds-$durationSeconds.m3u8$query"
    } else {
        "$host/$stream/timeshift_abs-$startSeconds.ts$query"
    }
}

/** Xtream's `/timeshift/<user>/<pass>/<minutes>/<yyyy-MM-dd:HH-mm>/<id>` paths. */
private fun xtreamCatchupUrl(
    url: String,
    startMillis: Long,
    durationSeconds: Long,
    preferHls: Boolean,
    serverTimeZone: String?,
): String? {
    val match = Regex(
        """^(https?://[^/]+)/(?:live/)?([^/]+)/([^/]+)/(\d+)(\.[a-z0-9]+)?(\?.*)?$""",
        RegexOption.IGNORE_CASE,
    ).find(url) ?: return null
    val query = match.groupValues[6]
    val host = match.groupValues[1]
    val user = match.groupValues[2]
    val pass = match.groupValues[3]
    val id = match.groupValues[4]
    // HLS replays come with a length, so seeking works rather than being live-only.
    val extension = if (preferHls) ".m3u8" else match.groupValues[5].ifEmpty { ".ts" }
    val minutes = (durationSeconds / 60).coerceAtLeast(1)
    val stamp = formatCatchupStamp(startMillis, serverTimeZone)
    return "$host/timeshift/$user/$pass/$minutes/$stamp/$id$extension$query"
}

/**
 * `yyyy-MM-dd:HH-mm` in [zoneId] (UTC when unknown).
 *
 * Written out rather than formatted with a platform date library so the same
 * code produces the same bytes on Android and iOS.
 */
internal fun formatCatchupStamp(epochMillis: Long, zoneId: String?): String {
    val zone = timeZoneOrUtc(zoneId)
    val local = Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(zone)
    fun two(value: Int) = value.toString().padStart(2, '0')
    return "${local.year}-${two(local.monthNumber)}-${two(local.dayOfMonth)}:" +
        "${two(local.hour)}-${two(local.minute)}"
}

private fun timeZoneOrUtc(zoneId: String?): TimeZone =
    zoneId?.takeIf { it.isNotBlank() }?.let { runCatching { TimeZone.of(it) }.getOrNull() }
        ?: TimeZone.UTC

/**
 * Substitutes the placeholders a `catchup-source` template may contain.
 *
 * Supported: `${utc}`/`{utc}`, `{start}`, `{utcend}`/`{end}`, `{lutc}`/`{now}`/
 * `{timestamp}`, `{duration}`, `{offset}`, their `:pattern` forms
 * (`{utc:YmdHMS}`), and the bare `{Y}{m}{d}{H}{M}{S}` fields of the programme
 * start. Unknown placeholders are left alone rather than silently emptied.
 */
internal fun fillCatchupTemplate(
    template: String,
    startSeconds: Long,
    endSeconds: Long,
    nowSeconds: Long,
    durationSeconds: Long,
    serverTimeZone: String? = null,
): String {
    val zone = timeZoneOrUtc(serverTimeZone)
    val isXtreamLink = template.contains("/timeshift/", ignoreCase = true) ||
        template.contains("timeshift.php", ignoreCase = true)
    // Xtream links name the start in server time; other forms keep UTC.
    val formatZone = if (isXtreamLink) zone else TimeZone.UTC

    var out = Regex("""\$?\{(utc|start|utcend|end|lutc|now|timestamp):([^}]+)\}""").replace(template) { match ->
        val epoch = when (match.groupValues[1]) {
            "utcend", "end" -> endSeconds
            "lutc", "now", "timestamp" -> nowSeconds
            else -> startSeconds
        }
        formatCatchupPattern(match.groupValues[2], epoch, formatZone)
    }
    out = Regex("""\$?\{duration:(\d+)\}""").replace(out) { match ->
        val divisor = match.groupValues[1].toLongOrNull()?.coerceAtLeast(1) ?: 1
        (durationSeconds / divisor).toString()
    }
    out = Regex("""\$?\{offset:(\d+)\}""").replace(out) { match ->
        val divisor = match.groupValues[1].toLongOrNull()?.coerceAtLeast(1) ?: 1
        ((nowSeconds - startSeconds) / divisor).toString()
    }

    val simple = mapOf(
        "utc" to startSeconds, "start" to startSeconds, "timestamp" to nowSeconds,
        "utcend" to endSeconds, "end" to endSeconds,
        "lutc" to nowSeconds, "now" to nowSeconds,
        "duration" to durationSeconds, "offset" to (nowSeconds - startSeconds),
    )
    simple.forEach { (key, value) ->
        out = out.replace("\${$key}", value.toString()).replace("{$key}", value.toString())
    }

    // Bare single-letter fields describe the programme start in the server's zone
    // when it is known, because that is the clock the panel reads them in.
    val local = Instant.fromEpochMilliseconds(startSeconds * 1000)
        .toLocalDateTime(zone)
    fun two(value: Int) = value.toString().padStart(2, '0')
    out = out
        .replace("{Y}", local.year.toString().padStart(4, '0'))
        .replace("{m}", two(local.monthNumber))
        .replace("{d}", two(local.dayOfMonth))
        .replace("{H}", two(local.hour))
        .replace("{M}", two(local.minute))
        .replace("{S}", two(local.second))
    return out
}

/** Expands a `{utc:YmdHMS}`-style pattern; unknown letters are kept literally. */
private fun formatCatchupPattern(pattern: String, epochSeconds: Long, zone: TimeZone): String {
    val local = Instant.fromEpochMilliseconds(epochSeconds * 1000)
        .toLocalDateTime(zone)
    fun two(value: Int) = value.toString().padStart(2, '0')
    return buildString {
        pattern.forEach { char ->
            when (char) {
                'Y' -> append(local.year.toString().padStart(4, '0'))
                'm' -> append(two(local.monthNumber))
                'd' -> append(two(local.dayOfMonth))
                'H' -> append(two(local.hour))
                'M' -> append(two(local.minute))
                'S' -> append(two(local.second))
                else -> append(char)
            }
        }
    }
}
