package com.nuvio.app.features.livetv.sports

import kotlin.time.Clock

/**
 * Day boundaries in the viewer's own zone, ported from the reference `SportsRepository.dayStart`.
 *
 * The Sports page is built around days — a strip of them, and the games on the one selected — so
 * everything downstream turns on where midnight is. The reference cleared the clock fields of a
 * `Calendar` in the device zone. This does the same arithmetic on the offset: shift into local
 * time, cut the day off a whole number of days, shift back. The subtlety is that the two ends of a
 * day can have different offsets (clocks change at 2am), so the offset used is the one in force at
 * the moment being asked about, not the current one.
 *
 * A day that has a clock change is 23 or 25 hours long, and the reference's `Calendar` handled
 * that by construction. Cutting the day number off the local time does too: the day still starts at
 * local midnight, whatever the length of the day.
 */
object LiveTvSportsDays {

    private const val DAY_MS = 86_400_000L

    /** Local midnight [offset] days from today: 0 today, -1 yesterday, 1 tomorrow. */
    fun dayStart(offset: Int, now: Long = Clock.System.now().toEpochMilliseconds()): Long =
        dayOf(now + offset * DAY_MS, now)

    /**
     * Local midnight of the day [epochMillis] falls on.
     *
     * [zoneAt] is the moment to read the offset at, defaulting to the moment itself; the page
     * passes its `now` so a row asked about at one moment does not shift by an hour mid-build.
     */
    fun dayOf(epochMillis: Long, zoneAt: Long = epochMillis): Long {
        val offset = liveTvUtcOffsetMillis(zoneAt)
        val local = epochMillis + offset
        // Floor division: a negative epoch would otherwise round toward zero and land a day late.
        val day = if (local >= 0) local / DAY_MS else -((-local + DAY_MS - 1) / DAY_MS)
        return day * DAY_MS - offset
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
