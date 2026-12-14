package com.nuvio.app.features.livetv.sports

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Feed time parsing for the Sports page.
 *
 * The reference used three fixed `SimpleDateFormat` patterns pinned to UTC. commonMain has no
 * date formatter, so this reads the digits directly — and, being written by hand, it needs the
 * boundary cases pinned down. A wrong parse does not throw: a game silently moves to the wrong
 * time or disappears from the page.
 */
class LiveTvSportsTimeTest {

    /** 2026-01-01T15:00:00Z, confirmed against an independent date library. */
    private val expected = 1_767_279_600_000L

    @Test
    fun `the reference's three patterns all parse`() {
        assertEquals(expected, LiveTvSportsTime.parseIso("2026-01-01T15:00Z"))
        assertEquals(expected, LiveTvSportsTime.parseIso("2026-01-01T15:00:00Z"))
        assertEquals(expected, LiveTvSportsTime.parseIso("2026-01-01T15:00:00.000Z"))
    }

    @Test
    fun `a zone offset is applied`() {
        // 15:00 at +01:00 is 14:00 UTC, one hour earlier than 15:00Z.
        assertEquals(1_767_276_000_000L, LiveTvSportsTime.parseIso("2026-01-01T15:00:00+01:00"))
        // And -05:00 is five hours later in UTC terms.
        assertEquals(expected + 5 * 3_600_000L, LiveTvSportsTime.parseIso("2026-01-01T15:00:00-05:00"))
    }

    @Test
    fun `a time with no zone is read as UTC`() {
        assertEquals(expected, LiveTvSportsTime.parseIso("2026-01-01T15:00:00"))
    }

    @Test
    fun `a space may stand in for the T`() {
        assertEquals(expected, LiveTvSportsTime.parseIso("2026-01-01 15:00:00Z"))
    }

    @Test
    fun `fractional seconds of any length are kept to milliseconds`() {
        assertEquals(expected + 500, LiveTvSportsTime.parseIso("2026-01-01T15:00:00.5Z"))
        // Truncated to milliseconds, not rounded: .123456 is 123 ms.
        assertEquals(expected + 123, LiveTvSportsTime.parseIso("2026-01-01T15:00:00.123456Z"))
    }

    @Test
    fun `a bare date reads as midnight UTC`() {
        val midnight = expected - 15 * 3_600_000L
        assertEquals(midnight, LiveTvSportsTime.parseIso("2026-01-01"))
    }

    @Test
    fun `nonsense is refused rather than guessed`() {
        assertNull(LiveTvSportsTime.parseIso(null))
        assertNull(LiveTvSportsTime.parseIso(""))
        assertNull(LiveTvSportsTime.parseIso("   "))
        assertNull(LiveTvSportsTime.parseIso("not a date"))
        assertNull(LiveTvSportsTime.parseIso("2026-13-01T00:00Z")) // month 13
        assertNull(LiveTvSportsTime.parseIso("2026-01-32T00:00Z")) // day 32
        assertNull(LiveTvSportsTime.parseIso("2026-01-01T25:00Z")) // hour 25
        assertNull(LiveTvSportsTime.parseIso("2026-01-01T15:99Z")) // minute 99
    }

    @Test
    fun `the civil date round trips`() {
        for (epochDays in listOf(0L, 1L, 20_000L, -1L, 21_000L)) {
            val (year, month, day) = LiveTvSportsTime.civilFromDays(epochDays)
            assertEquals(
                epochDays,
                LiveTvSportsTime.daysFromCivil(year, month, day),
                "round trip for day $epochDays",
            )
        }
    }

    @Test
    fun `the epoch is day zero`() {
        assertEquals(Triple(1970, 1, 1), LiveTvSportsTime.civilFromDays(0))
    }

    @Test
    fun `a leap day round trips`() {
        // 2024-02-29 exists; 2023-02-29 does not, so only the real one is checked here.
        val days = LiveTvSportsTime.daysFromCivil(2024, 2, 29)
        assertEquals(Triple(2024, 2, 29), LiveTvSportsTime.civilFromDays(days))
    }

    @Test
    fun `a day key is the scoreboard url shape`() {
        val days = LiveTvSportsTime.daysFromCivil(2026, 1, 1)
        assertEquals("20260101", LiveTvSportsTime.dayKey(days))
        // Single-digit months and days are padded, or the URL is wrong for most of the year.
        val early = LiveTvSportsTime.daysFromCivil(2026, 3, 5)
        assertEquals("20260305", LiveTvSportsTime.dayKey(early))
    }

    @Test
    fun `a negative epoch falls on the day before`() {
        // -1 ms is 1969-12-31, not 1970-01-01: truncation would put it on the wrong day.
        assertEquals(-1L, LiveTvSportsTime.daysOf(-1L))
        assertEquals(0L, LiveTvSportsTime.daysOf(0L))
        assertEquals(1L, LiveTvSportsTime.daysOf(86_400_000L))
    }

    @Test
    fun `a feed colour becomes opaque argb`() {
        assertEquals(0xFF1D428AL, LiveTvSportsTime.hexColor("#1d428a"))
        assertEquals(0xFF1D428AL, LiveTvSportsTime.hexColor("1d428a"))
        assertEquals(0xFF1D428AL, LiveTvSportsTime.hexColor("  #1D428A "))
        // Not a six-digit colour: refused rather than invented.
        assertNull(LiveTvSportsTime.hexColor("#fff"))
        assertNull(LiveTvSportsTime.hexColor("#zzzzzz"))
        assertNull(LiveTvSportsTime.hexColor(null))
    }

    @Test
    fun `a postponed game is off rather than pre`() {
        val offStatus = Regex("(?i)postponed|canceled|cancelled|suspended|delayed")
        assertEquals(
            GameState.OFF,
            LiveTvSportsTime.stateOf("Postponed", "pre", offStatus),
        )
        assertEquals(GameState.LIVE, LiveTvSportsTime.stateOf("In Progress", "in", offStatus))
        assertEquals(GameState.POST, LiveTvSportsTime.stateOf("Final", "post", offStatus))
        assertEquals(GameState.PRE, LiveTvSportsTime.stateOf("Scheduled", "pre", offStatus))
        // An unknown state defaults to pre, so a new value does not hide a game.
        assertEquals(GameState.PRE, LiveTvSportsTime.stateOf("Whatever", null, offStatus))
    }

    @Test
    fun `minutes between never goes negative`() {
        assertEquals(30, LiveTvSportsTime.minutesBetween(0L, 30 * 60_000L))
        assertEquals(0, LiveTvSportsTime.minutesBetween(1000L, 0L))
    }

    @Test
    fun `closeness has a tolerance both ways`() {
        assertTrue(LiveTvSportsTime.closeTo(1000L, 1500L, 600L))
        assertTrue(LiveTvSportsTime.closeTo(1500L, 1000L, 600L))
        assertTrue(!LiveTvSportsTime.closeTo(1000L, 2000L, 600L))
    }
}
