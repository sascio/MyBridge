package com.nuvio.app.features.livetv.sports

import com.nuvio.app.features.livetv.recording.ChannelSnapshot
import com.nuvio.app.features.livetv.recording.RecordingSchedule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveTvSportsRecordingsTest {
    private val channel = ChannelSnapshot(key = "c1", name = "Sky Sports", url = "http://x")

    private fun recording(
        title: String,
        startMs: Long,
    ) = RecordingSchedule(
        id = "r1",
        channel = channel,
        title = title,
        startMs = startMs,
        stopMs = startMs + 120 * 60_000L,
    )

    private fun game(
        title: String = "Arsenal v Spurs",
        startMs: Long = 1_000_000_000L,
        state: GameState = GameState.PRE,
        hasTime: Boolean = true,
    ) = SportsEvent(
        id = "e1",
        leagueId = "soccer/eng.1",
        title = title,
        startMs = startMs,
        state = state,
        hasTime = hasTime,
    )

    @Test
    fun `a title is cleaned the way recordings clean it`() {
        assertEquals("Arsenal v Spurs", LiveTvSportsRecordings.titleKey("LIVE: Arsenal v Spurs"))
        assertEquals("Arsenal v Spurs", LiveTvSportsRecordings.titleKey("  Arsenal v Spurs (New) "))
    }

    @Test
    fun `a recording of the same title at the same time is found`() {
        val ev = game()
        val list = listOf(recording("Arsenal v Spurs", ev.startMs))
        assertNotNull(LiveTvSportsRecordings.forEvent(ev, list))
    }

    @Test
    fun `a recording a week later is not this game`() {
        val ev = game()
        val list = listOf(recording("Arsenal v Spurs", ev.startMs + 7 * 24 * 60 * 60_000L))
        assertNull(LiveTvSportsRecordings.forEvent(ev, list))
    }

    @Test
    fun `a recording a few minutes early still counts`() {
        val ev = game()
        // Recordings start a few minutes before kick-off, so the stored start is a little earlier.
        val list = listOf(recording("Arsenal v Spurs", ev.startMs - 4 * 60_000L))
        assertNotNull(LiveTvSportsRecordings.forEvent(ev, list))
    }

    @Test
    fun `a recording is keyed by the cleaned title`() {
        val ev = game(title = "LIVE: Arsenal v Spurs")
        val list = listOf(recording("Arsenal v Spurs", ev.startMs))
        assertNotNull(LiveTvSportsRecordings.forEvent(ev, list))
    }

    @Test
    fun `a game that is over is never recording`() {
        val ev = game(state = GameState.POST)
        val list = listOf(recording("Arsenal v Spurs", ev.startMs))
        assertFalse(LiveTvSportsRecordings.isRecording(ev, list))
    }

    @Test
    fun `a game with no start time is never recording`() {
        val ev = game(hasTime = false)
        val list = listOf(recording("Arsenal v Spurs", ev.startMs))
        assertFalse(LiveTvSportsRecordings.isRecording(ev, list))
    }

    @Test
    fun `a game still to come is recording when it has a recording`() {
        val ev = game()
        assertTrue(LiveTvSportsRecordings.isRecording(ev, listOf(recording("Arsenal v Spurs", ev.startMs))))
        assertFalse(LiveTvSportsRecordings.isRecording(ev, emptyList()))
    }

    @Test
    fun `a football match defaults to two hours`() {
        // The Premier League's minutes are 115, which rounds up to the half hour: 120.
        assertEquals(120, LiveTvSportsRecordings.defaultLength(game()))
    }

    @Test
    fun `an unknown league defaults to three hours`() {
        assertEquals(180, LiveTvSportsRecordings.defaultLength(game().copy(leagueId = "nope/x")))
    }

    @Test
    fun `a length is never outside the picker's range`() {
        for (minutes in LiveTvSportsRecordings.LENGTHS) {
            assertTrue(minutes in 60..360)
        }
        assertEquals(listOf(60, 90, 120, 150, 180, 210, 240, 270, 300, 330, 360), LiveTvSportsRecordings.LENGTHS)
    }

    @Test
    fun `a length is shown as hours and minutes`() {
        assertEquals("2:00", LiveTvSportsRecordings.label(120))
        assertEquals("1:30", LiveTvSportsRecordings.label(90))
        assertEquals("0:45", LiveTvSportsRecordings.label(45))
        assertEquals("5:05", LiveTvSportsRecordings.label(305))
    }
}
