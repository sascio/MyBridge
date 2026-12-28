package com.nuvio.app.features.livetv

import kotlin.math.abs
import kotlin.math.round

/**
 * Works out the time zone a provider's server keeps its catch-up in.
 *
 * Ported from the reference `ZoneFinder.kt`. Catch-up links name the start time in the server's
 * own clock with no zone attached, so a replay is hours off unless the app writes that time in
 * the server's clock. The reference gets the zone from two independent places and reports which
 * one answered; a named zone is preferred, and a fixed offset is derived only when no name is
 * available.
 */
internal object LiveTvZoneFinder {

    /** True for a zone this app worked out (a fixed offset), not one the server named. */
    private val workedOut = Regex("""^GMT[+-]\d{2}:\d{2}$""")

    /** The offset written with the first show time of a guide ("20261108150000 +0100"). */
    private val guideTime = Regex("""start\s*=\s*["'](\d{12,14})\s*([+-]\d{4})["']""")

    fun isWorkedOut(zone: String): Boolean = workedOut.matches(zone)

    /**
     * A gap from UTC, rounded to the nearest quarter hour, as a fixed zone ("GMT+01:00").
     *
     * Rounds rather than truncates because the clock reading the gap is only accurate to the
     * second; a provider half an hour off would otherwise come out an hour wrong. An implausible
     * gap — more than 14 hours either way — returns null rather than inventing a zone.
     */
    fun gapToZone(gapMillis: Long): String? {
        val quarter = 15 * 60_000L
        val rounded = round(gapMillis.toDouble() / quarter) * quarter
        if (abs(rounded) > 14 * 3_600_000.0) return null
        val sign = if (rounded < 0) "-" else "+"
        val totalMinutes = (abs(rounded) / 60_000.0).toLong()
        val hours = totalMinutes / 60
        val minutes = totalMinutes % 60
        return "GMT$sign" + hours.toString().padStart(2, '0') + ":" + minutes.toString().padStart(2, '0')
    }

    /**
     * From the "server_info" part of an Xtream account reply: the zone it names, else the gap
     * between its clock (`time_now`, server time) and the real time (`timestamp_now`).
     *
     * Returns the zone and a short explanation, which the start-up report shows so a wrong
     * catch-up time can be traced to which source was believed.
     */
    fun fromServerInfo(info: LiveTvXtreamServerInfo?): Pair<String, String>? {
        if (info == null) return null
        val name = info.timezone?.trim().orEmpty()
        if (name.isNotEmpty() && isPlausibleZoneName(name)) return name to "reported by the server"

        val clock = info.timeNow?.trim().orEmpty()
        val epoch = info.timestampNow
        if (clock.isNotEmpty() && epoch != null && epoch > 0) {
            val asUtc = parseServerClock(clock)
            if (asUtc != null) {
                gapToZone(asUtc - epoch * 1000L)?.let { return it to "worked out from the server's clock" }
            }
        }
        return null
    }

    /**
     * From the start of an XMLTV guide: the offset written with its first show time.
     *
     * This is the provider's own statement of its clock, so it is used in preference to
     * guessing.
     */
    fun fromGuide(text: String): Pair<String, String>? {
        val match = guideTime.find(text) ?: return null
        val offset = match.groupValues[2]
        val sign = if (offset[0] == '-') -1 else 1
        val hours = offset.substring(1, 3).toIntOrNull() ?: return null
        val minutes = offset.substring(3, 5).toIntOrNull() ?: return null
        val millis = sign * (hours * 3_600_000L + minutes * 60_000L)
        return gapToZone(millis)?.let { it to "from the provider's own guide" }
    }

    /**
     * "yyyy-MM-dd HH:mm:ss" read as if it were UTC, returning milliseconds.
     *
     * Implemented directly rather than through a date formatter: commonMain has no SimpleDateFormat,
     * and the format is fixed and trivial to read.
     */
    private fun parseServerClock(value: String): Long? {
        val digits = value.filter(Char::isDigit)
        if (digits.length < 14) return null
        val year = digits.substring(0, 4).toIntOrNull() ?: return null
        val month = digits.substring(4, 6).toIntOrNull()?.takeIf { it in 1..12 } ?: return null
        val day = digits.substring(6, 8).toIntOrNull()?.takeIf { it in 1..31 } ?: return null
        val hour = digits.substring(8, 10).toIntOrNull()?.takeIf { it in 0..23 } ?: return null
        val minute = digits.substring(10, 12).toIntOrNull()?.takeIf { it in 0..59 } ?: return null
        val second = digits.substring(12, 14).toIntOrNull()?.coerceIn(0, 59) ?: 0
        val epochDays = daysFromCivil(year, month, day)
        return (epochDays * 86_400L + hour * 3_600L + minute * 60L + second) * 1000L
    }

    /** Days since 1970-01-01 for a proleptic Gregorian date (Howard Hinnant's algorithm). */
    private fun daysFromCivil(year: Int, month: Int, day: Int): Long {
        val y = if (month <= 2) year - 1 else year
        val era = (if (y >= 0) y else y - 399) / 400
        val yearOfEra = y - era * 400
        val dayOfYear = (153 * (if (month > 2) month - 3 else month + 9) + 2) / 5 + day - 1
        val dayOfEra = yearOfEra * 365 + yearOfEra / 4 - yearOfEra / 100 + dayOfYear
        return era * 146_097L + dayOfEra - 719_468L
    }

    /**
     * True for a zone name worth passing to a platform clock.
     *
     * An unknown name silently becomes UTC in most runtimes, which would be worse than having
     * no answer at all: the catch-up times would look plausible and be wrong.
     */
    private fun isPlausibleZoneName(name: String): Boolean {
        if (name.equals("UTC", ignoreCase = true) || name.equals("GMT", ignoreCase = true)) return true
        // Region/City or a bare abbreviation of letters; anything else is not a zone name we
        // can hand to a platform clock without risking a silent UTC fallback.
        val looksRegional = name.contains('/') && name.split('/').all { it.isNotBlank() }
        val looksAbbreviated = name.length in 2..5 && name.all { it.isLetter() }
        return looksRegional || looksAbbreviated
    }
}

/**
 * The fields of an Xtream `server_info` reply that matter here.
 *
 * Kept as a plain data class rather than coupling to a JSON library, so this logic can be
 * exercised without a network or a parser.
 */
data class LiveTvXtreamServerInfo(
    val timezone: String? = null,
    /** The server's own wall clock, "yyyy-MM-dd HH:mm:ss". */
    val timeNow: String? = null,
    /** The real time at the moment of the reply, in seconds. */
    val timestampNow: Long? = null,
)
