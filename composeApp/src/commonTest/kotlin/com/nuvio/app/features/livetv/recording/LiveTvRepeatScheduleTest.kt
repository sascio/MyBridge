@file:OptIn(kotlin.time.ExperimentalTime::class)

package com.nuvio.app.features.livetv.recording

import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant

class LiveTvRepeatScheduleTest {
    private val rule = RepeatRule("fixture", ChannelSnapshot("id", name = "Channel", url = "https://example.test/live.m3u8"),
        "Recurring show", 20 * 60, 120, setOf(7))
    private fun ms(time: String) = Instant.parse(time).toEpochMilliseconds()

    @Test
    fun advancesByLocalCalendarDaysAcrossDaylightSaving() {
        val zone = TimeZone.of("America/New_York")
        val before = ms("2026-03-02T01:00:00Z") // Sunday at 20:00 EST
        assertEquals(ms("2026-03-09T00:00:00Z"), nextLiveTvRepeatStart(rule, before, zone)) // EDT
    }

    @Test
    fun aCancelledAiringDoesNotGetScheduledAgain() {
        val first = ms("2026-12-06T20:00:00Z")
        val start = ms("2026-12-01T00:00:00Z")
        assertEquals(first, nextLiveTvRepeatStart(rule, start, TimeZone.UTC))
        assertEquals(ms("2026-12-13T20:00:00Z"), nextLiveTvRepeatStart(rule.copy(skipped = listOf(first)), start, TimeZone.UTC))
        assertNull(nextLiveTvRepeatStart(rule.copy(days = emptySet()), start, TimeZone.UTC))
    }
}
