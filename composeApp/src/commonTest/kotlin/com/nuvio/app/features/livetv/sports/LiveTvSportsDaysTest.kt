package com.nuvio.app.features.livetv.sports

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Day boundaries and ESPN's dates.
 *
 * These tests run under the JVM's default zone, whatever the machine is set to, so they assert
 * the properties that hold everywhere rather than a fixed millisecond value: a day start is a
 * multiple of the offset away from a UTC midnight, it is never after the moment inside it, and it
 * comes back to itself. The ESPN dates are pinned to US Eastern, so those can be checked exactly.
 */
class LiveTvSportsDaysTest {

    private fun utc(day: Long, hour: Int = 0) = day * 86_400_000L + hour * 3_600_000L

    @Test
    fun `a day start is never after the moment and the next one is never before it`() {
        val moments = listOf(
            utc(20_700, 0), utc(20_700, 11), utc(20_700, 23),
            utc(20_701, 5), utc(19_500, 13), utc(21_000, 21),
        )
        for (moment in moments) {
            val start = LiveTvSportsDays.dayOf(moment)
            assertTrue(start <= moment, "day start $start is after $moment")
            assertTrue(start + 86_400_000L > moment, "the next day ($start) has already begun by $moment")
        }
    }

    @Test
    fun `asking twice gives the same day`() {
        val moment = utc(20_700, 9)
        assertEquals(LiveTvSportsDays.dayOf(moment), LiveTvSportsDays.dayOf(LiveTvSportsDays.dayOf(moment)))
    }

    @Test
    fun `today is day zero and the neighbours are a day apart`() {
        val now = utc(20_700, 12)
        val today = LiveTvSportsDays.dayStart(0, now)
        val yesterday = LiveTvSportsDays.dayStart(-1, now)
        val tomorrow = LiveTvSportsDays.dayStart(1, now)

        assertEquals(LiveTvSportsDays.dayOf(now), today)
        assertTrue(yesterday < today && today < tomorrow)
        // Around a clock change a day is 23 or 25 hours, never anything else.
        assertTrue(today - yesterday in 23 * 3_600_000L..25 * 3_600_000L)
        assertTrue(tomorrow - today in 23 * 3_600_000L..25 * 3_600_000L)
    }

    @Test
    fun `a scroll across a clock change keeps to whole days`() {
        // Walk a week around the two changeovers; every step must land on its own midnight.
        val starts = (-4..4).map { LiveTvSportsDays.dayStart(it, utc(20_700, 12)) }
        assertEquals(starts.size, starts.distinct().size)
        for (index in 1 until starts.size) {
            assertTrue(starts[index] > starts[index - 1])
            assertTrue(starts[index] - starts[index - 1] in 23 * 3_600_000L..25 * 3_600_000L)
        }
    }

    @Test
    fun `a day number moves by one with the day`() {
        val a = LiveTvSportsDays.dayNumber(utc(20_700, 12))
        val b = LiveTvSportsDays.dayNumber(utc(20_701, 12))
        assertEquals(a + 1, b)
    }

    @Test
    fun `day starts use the offset at each midnight across both DST changes`() {
        val hour = 3_600_000L
        val springDay = LiveTvSportsTime.daysFromCivil(2026, 3, 8)
        val springTransition = springDay * 86_400_000L + 7 * hour
        val springOffset: (Long) -> Long = { if (it < springTransition) -5 * hour else -4 * hour }
        val springNow = (springDay - 1) * 86_400_000L + 18 * hour
        assertEquals(springDay * 86_400_000L + 5 * hour, sportsLocalDayStart(springNow, 1, springOffset))
        assertEquals((springDay + 1) * 86_400_000L + 4 * hour, sportsLocalDayStart(springNow, 2, springOffset))

        val autumnDay = LiveTvSportsTime.daysFromCivil(2026, 11, 1)
        val autumnTransition = autumnDay * 86_400_000L + 6 * hour
        val autumnOffset: (Long) -> Long = { if (it < autumnTransition) -4 * hour else -5 * hour }
        val autumnNow = (autumnDay - 1) * 86_400_000L + 18 * hour
        assertEquals(autumnDay * 86_400_000L + 4 * hour, sportsLocalDayStart(autumnNow, 1, autumnOffset))
        assertEquals((autumnDay + 1) * 86_400_000L + 5 * hour, sportsLocalDayStart(autumnNow, 2, autumnOffset))
    }

    @Test
    fun `ESPN dates are US Eastern, not the viewer's`() {
        // 2026-01-06 04:30 UTC is 2026-01-05 23:30 in New York: still the 5th for ESPN,
        // even though it is already the 6th in UTC.
        assertEquals("20260105", LiveTvSportsDays.espnDayKey(utc(20_459, 4) + 30 * 60_000L))
        // A day later, 2026-01-07 04:30 UTC, is 23:30 on the 6th there.
        assertEquals("20260106", LiveTvSportsDays.espnDayKey(utc(20_460, 4) + 30 * 60_000L))
    }

    @Test
    fun `ESPN dates follow daylight saving`() {
        // July: New York is UTC-4, so 03:30 UTC on 7 July is still 23:30 on the 6th.
        // A fixed UTC-5 would have said the 7th, which is the bug this avoids.
        assertEquals("20260706", LiveTvSportsDays.espnDayKey(utc(20_641, 3) + 30 * 60_000L))
        // January: UTC-5, so 04:30 UTC on the 6th is 23:30 on the 5th.
        assertEquals("20260105", LiveTvSportsDays.espnDayKey(utc(20_459, 4) + 30 * 60_000L))
    }

    @Test
    fun `ESPN's range is yesterday to tomorrow`() {
        val now = utc(20_459, 17)
        val days = LiveTvSportsDays.espnDays(now)
        assertEquals(3, days.size)
        assertEquals(days.first() + "-" + days.last(), LiveTvSportsDays.espnRange(now))
        // Consecutive dates: the middle is today.
        assertEquals("20260106", days[1])
        assertEquals("20260105", days[0])
        assertEquals("20260107", days[2])
    }
}
