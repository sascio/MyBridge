package com.nuvio.app.features.livetv.calendar

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * US network air-time shifting, ported from the reference `CalendarAirTimes`.
 *
 * The rule is small but easy to get subtly wrong, and getting it wrong fires a reminder or a
 * recording one to three hours off — which looks like the guide is broken rather than the shift.
 */
class LiveTvCalendarAirTimesTest {

    @Test
    fun `pacific and further west shift by no hours`() {
        // Their feed is the same wall clock as Eastern, so the listing time already applies.
        assertEquals(0, LiveTvCalendarAirTimes.westShiftHours(-8))
        assertEquals(0, LiveTvCalendarAirTimes.westShiftHours(-9))
        assertEquals(0, LiveTvCalendarAirTimes.westShiftHours(-10))
        assertEquals(0, LiveTvCalendarAirTimes.westShiftHours(-11))
    }

    @Test
    fun `mountain shifts by one hour`() {
        assertEquals(1, LiveTvCalendarAirTimes.westShiftHours(-7))
    }

    @Test
    fun `east of mountain does not shift`() {
        assertNull(LiveTvCalendarAirTimes.westShiftHours(-5))
        assertNull(LiveTvCalendarAirTimes.westShiftHours(0))
        assertNull(LiveTvCalendarAirTimes.westShiftHours(1))
        assertNull(LiveTvCalendarAirTimes.westShiftHours(null))
        assertNull(LiveTvCalendarAirTimes.westShiftHours(-12))
    }

    @Test
    fun `west of central is true only where a shift exists`() {
        assertTrue(LiveTvCalendarAirTimes.westOfCentral(-8))
        assertTrue(LiveTvCalendarAirTimes.westOfCentral(-7))
        assertFalse(LiveTvCalendarAirTimes.westOfCentral(-5))
        assertFalse(LiveTvCalendarAirTimes.westOfCentral(null))
    }

    @Test
    fun `a streaming service is never shifted`() {
        assertFalse(
            LiveTvCalendarAirTimes.applies(
                listedMs = 1_000L,
                networkZone = "America/New_York",
                scheduleMatchesEastern = true,
                streaming = true,
                zoneOffsetHours = -8,
            ),
        )
    }

    @Test
    fun `a viewer east of the shift is never shifted`() {
        assertFalse(
            LiveTvCalendarAirTimes.applies(
                listedMs = 1_000L,
                networkZone = "America/New_York",
                scheduleMatchesEastern = true,
                streaming = false,
                zoneOffsetHours = -5,
            ),
        )
    }

    @Test
    fun `an eastern network shifts for a western viewer`() {
        assertTrue(
            LiveTvCalendarAirTimes.applies(
                listedMs = 1_000L,
                networkZone = "America/New_York",
                scheduleMatchesEastern = false,
                streaming = false,
                zoneOffsetHours = -8,
            ),
        )
    }

    @Test
    fun `an unknown network shifts only when the time matches the eastern schedule`() {
        // This is the reference's fallback: a show with no network zone is shifted only when its
        // listed time lines up with the Eastern schedule time, which is evidence enough.
        assertTrue(
            LiveTvCalendarAirTimes.applies(
                listedMs = 1_000L,
                networkZone = null,
                scheduleMatchesEastern = true,
                streaming = false,
                zoneOffsetHours = -8,
            ),
        )
        assertFalse(
            LiveTvCalendarAirTimes.applies(
                listedMs = 1_000L,
                networkZone = null,
                scheduleMatchesEastern = false,
                streaming = false,
                zoneOffsetHours = -8,
            ),
        )
    }

    @Test
    fun `a missing listing time is never shifted`() {
        assertFalse(
            LiveTvCalendarAirTimes.applies(
                listedMs = null,
                networkZone = "America/New_York",
                scheduleMatchesEastern = true,
                streaming = false,
                zoneOffsetHours = -8,
            ),
        )
    }

    @Test
    fun `shifting subtracts whole hours`() {
        val hour = 3_600_000L
        assertEquals(1_000L - hour, LiveTvCalendarAirTimes.shift(1_000L, 1))
        // Zero hours and no shift are both unchanged.
        assertEquals(1_000L, LiveTvCalendarAirTimes.shift(1_000L, 0))
        assertEquals(1_000L, LiveTvCalendarAirTimes.shift(1_000L, null))
        assertNull(LiveTvCalendarAirTimes.shift(null, 1))
    }

    @Test
    fun `american networks are recognised by any of their prefixes`() {
        assertTrue(LiveTvCalendarAirTimes.isAmericanNetwork("America/New_York"))
        assertTrue(LiveTvCalendarAirTimes.isAmericanNetwork("US/Eastern"))
        assertTrue(LiveTvCalendarAirTimes.isAmericanNetwork("Canada/Eastern"))
        assertFalse(LiveTvCalendarAirTimes.isAmericanNetwork("Europe/London"))
        assertFalse(LiveTvCalendarAirTimes.isAmericanNetwork(null))
    }
}
