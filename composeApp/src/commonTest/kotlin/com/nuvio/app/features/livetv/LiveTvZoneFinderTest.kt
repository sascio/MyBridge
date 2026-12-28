package com.nuvio.app.features.livetv

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Working out a provider's server clock so catch-up replays land on the right time.
 *
 * Ported from the reference `ZoneFinder.kt`. A catch-up link carries a wall-clock time with no
 * zone, so a zone that is an hour wrong makes every replay an hour wrong — and, because the
 * times still look plausible, nothing else reports a fault.
 */
class LiveTvZoneFinderTest {

    // ---- gap to a fixed zone ----

    @Test
    fun `whole hours become a fixed zone`() {
        assertEquals("GMT+01:00", LiveTvZoneFinder.gapToZone(3_600_000L))
        assertEquals("GMT-05:00", LiveTvZoneFinder.gapToZone(-5 * 3_600_000L))
        assertEquals("GMT+00:00", LiveTvZoneFinder.gapToZone(0L))
    }

    @Test
    fun `a half hour zone is kept rather than truncated`() {
        // India is +05:30 and Newfoundland -03:30; both are real and both are half-hour zones.
        assertEquals("GMT+05:30", LiveTvZoneFinder.gapToZone(5 * 3_600_000L + 30 * 60_000L))
        assertEquals("GMT-03:30", LiveTvZoneFinder.gapToZone(-(3 * 3_600_000L + 30 * 60_000L)))
    }

    @Test
    fun `a gap is rounded to the nearest quarter hour`() {
        // A clock reading carries a few minutes of drift; that must not invent a zone.
        assertEquals("GMT+00:00", LiveTvZoneFinder.gapToZone(7 * 60_000L))
        // Past the halfway point it rounds up to the next quarter hour.
        assertEquals("GMT+00:15", LiveTvZoneFinder.gapToZone(8 * 60_000L))
        assertEquals("GMT+00:15", LiveTvZoneFinder.gapToZone(14 * 60_000L))
        assertEquals("GMT+00:15", LiveTvZoneFinder.gapToZone(16 * 60_000L))
    }

    @Test
    fun `an implausible gap yields nothing`() {
        assertNull(LiveTvZoneFinder.gapToZone(15 * 3_600_000L))
        assertNull(LiveTvZoneFinder.gapToZone(-15 * 3_600_000L))
        assertNull(LiveTvZoneFinder.gapToZone(Long.MAX_VALUE / 4))
    }

    @Test
    fun `a worked out zone is recognised and a named one is not`() {
        assertTrue(LiveTvZoneFinder.isWorkedOut("GMT+05:30"))
        assertTrue(LiveTvZoneFinder.isWorkedOut("GMT-03:00"))
        assertFalse(LiveTvZoneFinder.isWorkedOut("Europe/London"))
        assertFalse(LiveTvZoneFinder.isWorkedOut("UTC"))
    }

    // ---- from the provider's own guide ----

    @Test
    fun `the guide's own offset is read`() {
        val guide = """<programme start="20261108150000 +0100" stop="20261108160000 +0100">"""
        val found = assertNotNull(LiveTvZoneFinder.fromGuide(guide))
        assertEquals("GMT+01:00", found.first)
        assertEquals("from the provider's own guide", found.second)
    }

    @Test
    fun `a negative offset in the guide is read`() {
        val guide = """<programme start="20261108150000 -0500" stop="20261108160000 -0500">"""
        val found = assertNotNull(LiveTvZoneFinder.fromGuide(guide))
        assertEquals("GMT-05:00", found.first)
    }

    @Test
    fun `a guide without an offset yields nothing`() {
        assertNull(LiveTvZoneFinder.fromGuide("""<programme start="20261108150000""" + "\""))
        assertNull(LiveTvZoneFinder.fromGuide("<tv></tv>"))
    }

    // ---- from an Xtream server reply ----

    @Test
    fun `a named zone is preferred and says where it came from`() {
        val info = LiveTvXtreamServerInfo(timezone = "Europe/London")
        val found = assertNotNull(LiveTvZoneFinder.fromServerInfo(info))
        assertEquals("Europe/London", found.first)
        assertEquals("reported by the server", found.second)
    }

    @Test
    fun `without a name the server's clock is used`() {
        // The server believes it is 12:00 when the real time is 11:00 UTC, so it is an hour ahead.
        val epoch11Utc = 1_762_599_600L // 2025-11-08T11:00:00Z
        val info = LiveTvXtreamServerInfo(timeNow = "2025-11-08 12:00:00", timestampNow = epoch11Utc)
        val found = assertNotNull(LiveTvZoneFinder.fromServerInfo(info))
        assertEquals("GMT+01:00", found.first)
        assertEquals("worked out from the server's clock", found.second)
    }

    @Test
    fun `an unusable server reply yields nothing`() {
        assertNull(LiveTvZoneFinder.fromServerInfo(null))
        assertNull(LiveTvZoneFinder.fromServerInfo(LiveTvXtreamServerInfo()))
        // A time with no anchor to compare against cannot give a gap.
        assertNull(LiveTvZoneFinder.fromServerInfo(LiveTvXtreamServerInfo(timeNow = "2025-11-08 12:00:00")))
        // A nonsense timestamp is ignored rather than treated as zero.
        assertNull(
            LiveTvZoneFinder.fromServerInfo(
                LiveTvXtreamServerInfo(timeNow = "2025-11-08 12:00:00", timestampNow = 0L),
            ),
        )
    }

    @Test
    fun `a timezone name that would silently become UTC is refused`() {
        // Most runtimes turn an unknown name into UTC, which would make every replay look right
        // and be wrong. Such a name must fall through to the clock reading instead.
        val info = LiveTvXtreamServerInfo(
            timezone = "Not A Real Zone",
            timeNow = "2025-11-08 12:00:00",
            timestampNow = 1_762_599_600L,
        )
        val found = assertNotNull(LiveTvZoneFinder.fromServerInfo(info))
        assertEquals("GMT+01:00", found.first)
        assertEquals("worked out from the server's clock", found.second)
    }

    @Test
    fun `the server clock is read from the fixed format regardless of separators`() {
        val epoch11Utc = 1_762_599_600L
        // Some panels use a T separator; the digits are what matter.
        val info = LiveTvXtreamServerInfo(timeNow = "2025-11-08T12:00:00", timestampNow = epoch11Utc)
        assertEquals("GMT+01:00", assertNotNull(LiveTvZoneFinder.fromServerInfo(info)).first)
    }
}
