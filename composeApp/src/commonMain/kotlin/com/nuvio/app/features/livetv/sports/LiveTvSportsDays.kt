package com.nuvio.app.features.livetv.sports

import kotlin.time.Clock

/** Local calendar day boundaries for the Sports page. */
object LiveTvSportsDays {

    private const val DAY_MS = 86_400_000L

    /** Local midnight [offset] calendar days from today, including DST transitions. */
    fun dayStart(offset: Int, now: Long = Clock.System.now().toEpochMilliseconds()): Long =
        sportsLocalDayStart(now, offset, ::liveTvUtcOffsetMillis)

    /** Local midnight of the date containing [epochMillis]. */
    fun dayOf(epochMillis: Long, zoneAt: Long = epochMillis): Long {
        val localDay = LiveTvSportsTime.daysOf(epochMillis + liveTvUtcOffsetMillis(zoneAt))
        return sportsMidnightForLocalDay(localDay, liveTvUtcOffsetMillis(zoneAt), ::liveTvUtcOffsetMillis)
    }

    /** The day number a moment falls on in local time, for comparing days. */
    fun dayNumber(epochMillis: Long, zoneAt: Long = epochMillis): Long {
        val local = epochMillis + liveTvUtcOffsetMillis(zoneAt)
        return if (local >= 0) local / DAY_MS else -((-local + DAY_MS - 1) / DAY_MS)
    }

    /**
     * `yyyyMMdd` in the viewer's zone, which is the shape ESPN's scoreboard URLs want.
     *
     * ESPN groups its games by US Eastern days, not local ones, so callers that are talking to
     * ESPN use [espnDayKey] instead; this is for the places the page itself needs a local date.
     */
    fun localDayKey(epochMillis: Long): String =
        LiveTvSportsTime.dayKey(dayNumber(epochMillis))

    /**
     * ESPN's own dates, which are US Eastern irrespective of where the viewer is: a game at 10pm
     * Eastern is tomorrow's date in ESPN's index even for a viewer in London.
     *
     * The reference pinned the offset to a flat UTC-5, which is an hour out for the seven months
     * of daylight saving. That hour only moves the window's edges, but it moves them across
     * midnight, which is where a game's date changes — so the real Eastern offset is used here.
     */
    fun espnDayKey(epochMillis: Long): String =
        LiveTvSportsTime.dayKey(LiveTvSportsTime.daysOf(epochMillis + easternOffset(epochMillis)))

    /** Yesterday, today and tomorrow as ESPN dates. */
    fun espnDays(now: Long): List<String> = listOf(now - DAY_MS, now, now + DAY_MS).map { espnDayKey(it) }

    /** ESPN's window: yesterday to tomorrow, as their `dates` parameter wants it. */
    fun espnRange(now: Long): String {
        val days = espnDays(now)
        return "${days.first()}-${days.last()}"
    }

    /**
     * US Eastern's offset from UTC, with daylight saving.
     *
     * Eastern is UTC-5, and UTC-4 from the second Sunday in March to the first Sunday in November.
     * Computing it beats a fixed -5 because the result is rounded to a day boundary, and being an
     * hour out is exactly what breaks a boundary.
     */
    private fun easternOffset(epochMillis: Long): Long {
        val year = LiveTvSportsTime.civilFromDays(LiveTvSportsTime.daysOf(epochMillis)).first
        return if (epochMillis >= daylightStart(year) && epochMillis < daylightEnd(year)) -4L * 3_600_000L
        else -5L * 3_600_000L
    }

    /** 2am EST on the second Sunday in March, as an epoch moment: 07:00 UTC. */
    private fun daylightStart(year: Int): Long = secondSundayUtc(year, 3) * DAY_MS + 7L * 3_600_000L

    /** 2am EDT on the first Sunday in November, as an epoch moment: 06:00 UTC. */
    private fun daylightEnd(year: Int): Long = firstSundayUtc(year, 11) * DAY_MS + 6L * 3_600_000L

    private fun secondSundayUtc(year: Int, month: Int): Long {
        val first = LiveTvSportsTime.daysFromCivil(year, month, 1)
        // Day of week: 1970-01-01 was a Thursday (4).
        val weekday = ((first + 4) % 7).let { if (it < 0) it + 7 else it }
        // The first Sunday, then a week later.
        val firstSunday = first + ((7 - weekday) % 7)
        return firstSunday + 7
    }

    private fun firstSundayUtc(year: Int, month: Int): Long {
        val first = LiveTvSportsTime.daysFromCivil(year, month, 1)
        val weekday = ((first + 4) % 7).let { if (it < 0) it + 7 else it }
        return first + ((7 - weekday) % 7)
    }
}

/** Offset lookup is injectable so clock-change boundaries can be tested in any system zone. */
internal fun sportsLocalDayStart(now: Long, dayOffset: Int, offsetAt: (Long) -> Long): Long {
    val initialOffset = offsetAt(now)
    val day = LiveTvSportsTime.daysOf(now + initialOffset) + dayOffset
    return sportsMidnightForLocalDay(day, initialOffset, offsetAt)
}

private fun sportsMidnightForLocalDay(day: Long, initialOffset: Long, offsetAt: (Long) -> Long): Long {
    val localMidnight = day * 86_400_000L
    var result = localMidnight - initialOffset
    // Re-evaluate at the target midnight, not at today's offset. This handles
    // the usual 23/25-hour days without assuming every day lasts 24 hours.
    repeat(3) { result = localMidnight - offsetAt(result) }
    return result
}
