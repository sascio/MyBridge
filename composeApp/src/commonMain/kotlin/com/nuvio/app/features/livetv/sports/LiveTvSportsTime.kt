package com.nuvio.app.features.livetv.sports

import kotlin.math.abs

/**
 * Time handling for the Sports feeds.
 *
 * The reference used three fixed `SimpleDateFormat` patterns pinned to UTC. commonMain has no
 * date formatter at all, so this reads the digits directly and handles the forms ESPN and the
 * other feeds actually send — including ones the reference's three patterns would have rejected
 * (`+01:00` offsets, fractional seconds of any length, a missing `Z`).
 *
 * Being more permissive is safe here: a feed time is either understood or refused. Refusing a
 * valid time would drop a game from the page, which is the failure this widens against.
 */
internal object LiveTvSportsTime {

    /**
     * Reads an ISO-8601 date-time into epoch milliseconds, or null when it cannot be read.
     *
     * Accepted: `2026-01-01T15:00Z`, `2026-01-01T15:00:00Z`, `2026-01-01T15:00:00.000Z`,
     * `2026-01-01T15:00:00+01:00`, `2026-01-01T15:00:00`, and a space instead of `T`.
     * A time with no zone is read as UTC, which is what the reference's formatters did.
     */
    fun parseIso(value: String?): Long? {
        if (value.isNullOrBlank()) return null
        val text = value.trim()

        // Date part: exactly yyyy-MM-dd.
        if (text.length < 10) return null
        val year = text.substring(0, 4).toIntOrNull() ?: return null
        if (text[4] != '-' || text[7] != '-') return null
        val month = text.substring(5, 7).toIntOrNull()?.takeIf { it in 1..12 } ?: return null
        val day = text.substring(8, 10).toIntOrNull()?.takeIf { it in 1..31 } ?: return null

        // Optional time part.
        var index = 10
        var hour = 0
        var minute = 0
        var second = 0
        var millis = 0
        var offsetMinutes = 0
        if (index < text.length) {
            val separator = text[index]
            if (separator != 'T' && separator != 't' && separator != ' ') return null
            index++
            fun readNumber(count: Int): Int? {
                if (index + count > text.length) return null
                val slice = text.substring(index, index + count)
                if (!slice.all { it.isDigit() }) return null
                index += count
                return slice.toIntOrNull()
            }
            hour = readNumber(2)?.takeIf { it in 0..23 } ?: return null
            if (index >= text.length || text[index] != ':') return null
            index++
            minute = readNumber(2)?.takeIf { it in 0..59 } ?: return null
            if (index < text.length && text[index] == ':') {
                index++
                second = readNumber(2)?.takeIf { it in 0..60 } ?: return null
                // Fractional seconds, of any length; only millisecond precision is kept.
                if (index < text.length && (text[index] == '.' || text[index] == ',')) {
                    index++
                    val start = index
                    while (index < text.length && text[index].isDigit()) index++
                    val fraction = text.substring(start, index)
                    millis = when {
                        fraction.isEmpty() -> 0
                        fraction.length <= 3 -> fraction.padEnd(3, '0').toIntOrNull() ?: 0
                        else -> fraction.substring(0, 3).toIntOrNull() ?: 0
                    }
                }
            }
            // Zone: Z, or +/-HH:mm / +/-HHmm / +/-HH.
            if (index < text.length) {
                when (val zone = text[index]) {
                    'Z', 'z' -> index++
                    '+', '-' -> {
                        val sign = if (zone == '-') -1 else 1
                        index++
                        val hourOffset = readNumber(2)?.takeIf { it in 0..23 } ?: return null
                        var minuteOffset = 0
                        if (index < text.length && text[index] == ':') index++
                        if (index < text.length && text[index].isDigit()) {
                            minuteOffset = readNumber(2)?.takeIf { it in 0..59 } ?: 0
                        }
                        offsetMinutes = sign * (hourOffset * 60 + minuteOffset)
                    }
                    else -> return null
                }
            }
        }

        val epochDays = daysFromCivil(year, month, day)
        val epochSeconds = epochDays * 86_400L + hour * 3_600L + minute * 60L + second - offsetMinutes * 60L
        return epochSeconds * 1000L + millis
    }

    /** Days since 1970-01-01 for a plain `yyyy-MM-dd`, or null when it is not one. */
    fun parseEpochDays(value: String): Long? {
        if (value.length != 10) return null
        val year = value.substring(0, 4).toIntOrNull() ?: return null
        if (value[4] != '-' || value[7] != '-') return null
        val month = value.substring(5, 7).toIntOrNull()?.takeIf { it in 1..12 } ?: return null
        val day = value.substring(8, 10).toIntOrNull()?.takeIf { it in 1..31 } ?: return null
        return daysFromCivil(year, month, day)
    }

    /** Floor division: for a negative dividend `/` truncates toward zero, which is not a day count. */
    fun floorDiv(a: Long, b: Long): Long {
        val q = a / b
        return if ((a xor b) < 0 && q * b != a) q - 1 else q
    }

    /**
     * Days since 1970-01-01 for a proleptic Gregorian date.
     *
     * The same algorithm the guide's XMLTV parser uses, so a feed time and a guide time agree
     * exactly rather than drifting by a day at a century boundary.
     */
    fun daysFromCivil(year: Int, month: Int, day: Int): Long {
        val y = if (month <= 2) year - 1 else year
        val era = (if (y >= 0) y else y - 399) / 400
        val yearOfEra = y - era * 400
        val dayOfYear = (153 * (if (month > 2) month - 3 else month + 9) + 2) / 5 + day - 1
        val dayOfEra = yearOfEra * 365 + yearOfEra / 4 - yearOfEra / 100 + dayOfYear
        return era.toLong() * 146_097L + dayOfEra - 719_468L
    }

    /** The Gregorian date for a count of days since 1970-01-01 (Hinnant's inverse). */
    fun civilFromDays(days: Long): Triple<Int, Int, Int> {
        val z = days + 719_468L
        val era = (if (z >= 0) z else z - 146_096L) / 146_097L
        val dayOfEra = z - era * 146_097L
        val yearOfEra = (dayOfEra - dayOfEra / 1460 + dayOfEra / 36_524 - dayOfEra / 146_096) / 365
        val y = yearOfEra + era * 400
        val dayOfYear = dayOfEra - (365 * yearOfEra + yearOfEra / 4 - yearOfEra / 100)
        val mp = (5 * dayOfYear + 2) / 153
        val day = dayOfYear - (153 * mp + 2) / 5 + 1
        val month = if (mp < 10) mp + 3 else mp - 9
        return Triple((if (month <= 2) y + 1 else y).toInt(), month.toInt(), day.toInt())
    }

    /** `yyyyMMdd` for a day count, which is the shape ESPN's scoreboard URLs want. */
    fun dayKey(days: Long): String {
        val (year, month, day) = civilFromDays(days)
        return year.toString().padStart(4, '0') +
            month.toString().padStart(2, '0') +
            day.toString().padStart(2, '0')
    }

    /** The day count an epoch millisecond value falls on, in UTC. */
    fun daysOf(epochMillis: Long): Long {
        val day = 86_400_000L
        return if (epochMillis >= 0) epochMillis / day else -((-epochMillis + day - 1) / day)
    }

    /** A "6" colour from a feed ("#1d428a" or "1d428a") as an opaque ARGB long. */
    fun hexColor(value: String?): Long? {
        val hex = value?.trim()?.removePrefix("#") ?: return null
        if (hex.length != 6) return null
        return hex.toLongOrNull(16)?.let { 0xFF000000L or it }
    }

    /**
     * The ESPN status name turned into a game state.
     *
     * `OFF_STATUS` in the reference is a regex over the status *name*, because ESPN reports a
     * postponed or cancelled game with a phrase rather than a flag.
     */
    fun stateOf(statusName: String?, state: String?, offStatus: Regex): GameState = when {
        statusName != null && offStatus.containsMatchIn(statusName) -> GameState.OFF
        state == "in" -> GameState.LIVE
        state == "post" -> GameState.POST
        state == "pre" -> GameState.PRE
        else -> GameState.PRE
    }

    /** Minutes between two instants, never negative. */
    fun minutesBetween(fromMillis: Long, toMillis: Long): Int {
        val diff = toMillis - fromMillis
        return (if (diff <= 0) 0 else diff / 60_000L).toInt()
    }

    /** True when the two instants are within [toleranceMillis] of each other. */
    fun closeTo(a: Long, b: Long, toleranceMillis: Long): Boolean = abs(a - b) <= toleranceMillis
}
