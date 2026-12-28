@file:OptIn(kotlin.time.ExperimentalTime::class)

package com.nuvio.app.features.livetv.recording

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/** Find the next local airing, stepping by calendar days rather than 24-hour intervals across DST. */
internal fun nextLiveTvRepeatStart(rule: RepeatRule, afterMillis: Long, zone: TimeZone): Long? {
    if (rule.days.none { it in 1..7 } || rule.minuteOfDay !in 0 until 24 * 60 || rule.lengthMin !in 1..1440) return null
    val today = Instant.fromEpochMilliseconds(afterMillis).toLocalDateTime(zone).date
    val skipped = rule.skipped.toHashSet()
    return (0..(7 * (skipped.size + 1))).firstNotNullOfOrNull { offset ->
        val day = today.plus(offset, DateTimeUnit.DAY)
        if (day.dayOfWeek.isoDayNumber !in rule.days) return@firstNotNullOfOrNull null
        val start = LocalDateTime(day.year, day.monthNumber, day.dayOfMonth, rule.minuteOfDay / 60, rule.minuteOfDay % 60)
            .toInstant(zone).toEpochMilliseconds()
        start.takeIf { it > afterMillis && it !in skipped }
    }
}
