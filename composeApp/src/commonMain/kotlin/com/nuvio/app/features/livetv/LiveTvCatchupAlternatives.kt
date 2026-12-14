@file:OptIn(kotlin.time.ExperimentalTime::class)

package com.nuvio.app.features.livetv

import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/**
 * Other ways to ask the same panel for the same archive programme.
 *
 * A single Xtream replay link is often refused by a panel that would happily serve the
 * same programme through a slightly different request, and the difference is invisible
 * in the playlist. The variants below are the ones panels actually distinguish:
 *
 * - **Transport**: an HLS request answered with a non-video body (panels that only
 *   replay as TS), or the reverse.
 * - **Window length**: a window longer than the programme is refused by some panels.
 * - **A programme still on air**: a window that reaches into the future is refused, so
 *   only the part that has already aired can be asked for.
 * - **The older `timeshift.php` form**, which some panels answer when the path form is
 *   refused.
 * - **Which clock the timestamp is written in**, when the panel's own zone is unknown.
 *
 * Ordering matters and is deliberate: the alternatives are tried in turn, so the ones
 * most likely to be right come first. In particular the "other clock" guess comes last,
 * because if the server's zone was in fact correct it lands on a *different programme* -
 * a failure that looks like success.
 */
internal fun catchupUrlAlternatives(
    url: String,
    /** The programme's own length in minutes; some panels refuse a longer window. */
    showMinutes: Long? = null,
    /** Minutes of a still-airing programme that have aired; panels refuse a future window. */
    airedMinutes: Long? = null,
    /** The panel's own zone when known; null means "unknown", which allows the clock guess. */
    serverTimeZone: String? = null,
    /**
     * The clock the "other clock" guess is written in - normally the device's own.
     *
     * Passed in rather than read inside so the guess is a function of its inputs. When it
     * was read from the platform, the same link produced a different set of alternatives
     * on every machine: on a device already on UTC the guess is the link's own stamp, so
     * the variant does not exist at all, and nothing about the link said why.
     */
    deviceTimeZone: TimeZone = TimeZone.currentSystemDefault(),
): List<String> {
    val path = url.substringBefore('?')
    val query = url.substring(path.length)
    val match = TIMESHIFT_PATH.matchEntire(path)
        ?: return listOfNotNull(transportSwapForNonTimeshift(url))

    // Named groups rather than positional ones: an index that does not exist throws
    // IndexOutOfBoundsException at runtime, which surfaces as an unexplained crash in
    // playback instead of a channel that simply has no alternatives. Named lookups cannot
    // go out of bounds, and they keep the code readable next to the pattern.
    fun part(name: String): String = match.groups[name]?.value.orEmpty()

    val host = part("host")
    val user = part("user")
    val pass = part("pass")
    val minutes = part("minutes")
    val stamp = part("stamp")
    val id = part("id")
    val extension = part("ext")
    val requested = LinkedHashSet<String>()

    fun add(link: String) {
        if (link != url) requested += link
    }

    // 1. The other transport. A panel that refuses HLS may still replay as TS.
    val otherExtension = if (extension.equals(".m3u8", ignoreCase = true)) ".ts" else ".m3u8"
    add("$host/timeshift/$user/$pass/$minutes/$stamp/$id$otherExtension$query")

    val declaredMinutes = minutes.toLongOrNull() ?: 0L

    // 2. A shorter window. Some panels refuse a request longer than the programme itself.
    val shorter = listOfNotNull(
        airedMinutes?.coerceAtLeast(1)?.takeIf { it < declaredMinutes },
        showMinutes?.coerceAtLeast(1)?.takeIf { it < declaredMinutes },
    ).distinct()
    shorter.forEach { length ->
        add("$host/timeshift/$user/$pass/$length/$stamp/$id${extension.ifEmpty { ".ts" }}$query")
        add("$host/timeshift/$user/$pass/$length/$stamp/$id$otherExtension$query")
    }

    // 3. The older form, which a few panels answer when nothing else works.
    add(
        "$host/streaming/timeshift.php?username=$user&password=$pass&stream=$id" +
            "&start=$stamp&duration=$minutes",
    )

    // 4. Last: the same time written in the other clock. Only when the panel's own zone
    //    is unknown - with it known, the first link already has the right time and this
    //    one could only land on an earlier or later programme.
    if (serverTimeZone.isNullOrBlank()) {
        otherClockStamp(stamp, deviceTimeZone)?.let { other ->
            add("$host/timeshift/$user/$pass/$minutes/$other/$id${extension.ifEmpty { ".ts" }}$query")
        }
    }

    return requested.toList()
}

/**
 * The timestamp of a timeshift link reinterpreted in the other clock, or null when the
 * link carries no recognisable timestamp.
 *
 * The stamp is wall-clock text with no zone attached, so the same characters mean
 * different instants depending on which clock wrote them. Reading them as UTC and
 * rewriting them as the device's local time (and vice versa) is what produces the
 * "other clock" variant.
 */
internal fun otherClockStamp(stamp: String, clock: TimeZone): String? {
    val parsed = parseCatchupStamp(stamp, TimeZone.UTC) ?: return null
    val local = Instant.fromEpochMilliseconds(parsed)
        .toLocalDateTime(clock)
    fun two(value: Int) = value.toString().padStart(2, '0')
    val rewritten = "${local.year}-${two(local.monthNumber)}-${two(local.dayOfMonth)}:" +
        "${two(local.hour)}-${two(local.minute)}"
    return rewritten.takeIf { it != stamp }
}

/** The start time written into a catch-up link, or null when it does not carry one. */
internal fun catchupAskedStamp(url: String): String? = STAMP.find(url)?.value

/**
 * Whether a replay link names a whole minute.
 *
 * Xtream writes `9:10`, never `9:10:45`, and the replay genuinely starts at the start of
 * that minute - so a resume position has to be aligned, or it seeks into the previous
 * programme.
 */
internal fun catchupUrlNamesWholeMinutes(url: String): Boolean {
    val path = url.substringBefore('?')
    return TIMESHIFT_PATH.containsMatchIn(path) || path.endsWith("timeshift.php", ignoreCase = true)
}

/**
 * Parses `yyyy-MM-dd:HH-mm` in [zone], or null when [stamp] is not that shape.
 *
 * Local rather than delegated to a platform date parser so the bytes are identical on
 * Android and iOS.
 */
private fun parseCatchupStamp(stamp: String, zone: TimeZone): Long? {
    val match = STAMP.matchEntire(stamp) ?: return null
    fun part(name: String): Int? = match.groups[name]?.value?.toIntOrNull()
    val year = part("year") ?: return null
    val month = part("month") ?: return null
    val day = part("day") ?: return null
    val hour = part("hour") ?: return null
    val minute = part("minute") ?: return null
    // Reject impossible calendar values rather than letting a normalising constructor
    // roll 2026-02-30 over into March and produce a confident wrong answer.
    if (month !in 1..12 || day !in 1..31 || hour !in 0..23 || minute !in 0..59) return null
    return runCatching<Long?> {
        LocalDateTime(year, month, day, hour, minute)
            .toInstant(zone)
            .toEpochMilliseconds()
    }.getOrNull()
}

/**
 * A non-`/timeshift/` link whose transport can be swapped.
 *
 * Flussonic panels serve the same archive window as `.m3u8` or `.ts`, and a panel that
 * refuses one often answers the other - so the link the playlist gave us is not the only
 * way to ask.
 */
private fun transportSwapForNonTimeshift(url: String): String? {
    val path = url.substringBefore('?')
    val query = url.substring(path.length)
    return when {
        path.endsWith(".m3u8", ignoreCase = true) -> path.removeSuffix(".m3u8") + ".ts" + query
        path.endsWith(".ts", ignoreCase = true) -> path.removeSuffix(".ts") + ".m3u8" + query
        else -> null
    }
}

/** The transport extension of a link, inferred from its path. */
internal fun catchupUrlKind(url: String): String {
    val path = url.substringBefore('?')
    val extension = when {
        path.endsWith(".m3u8", ignoreCase = true) -> "hls"
        path.endsWith(".ts", ignoreCase = true) -> "ts"
        else -> ""
    }
    val php = if (path.endsWith("timeshift.php", ignoreCase = true)) "+php" else ""
    return extension + php
}

private val TIMESHIFT_PATH = Regex(
    """^(?<host>https?://[^/]+)/timeshift/(?<user>[^/]+)/(?<pass>[^/]+)/(?<minutes>\d+)/""" +
        """(?<stamp>\d{4}-\d{2}-\d{2}:\d{2}-\d{2})/(?<id>\d+)(?<ext>\.[a-z0-9]+)?$""",
    RegexOption.IGNORE_CASE,
)

// Named groups, and they must stay here: parseCatchupStamp reads these five parts,
// and a pattern without them throws IndexOutOfBoundsException the moment a link
// carries a timestamp - which is every Xtream link, so it took the whole function down.
private val STAMP = Regex(
    """(?<year>\d{4})-(?<month>\d{2})-(?<day>\d{2}):(?<hour>\d{2})-(?<minute>\d{2})""",
)
