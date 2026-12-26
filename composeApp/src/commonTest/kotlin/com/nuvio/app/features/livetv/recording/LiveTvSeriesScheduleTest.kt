package com.nuvio.app.features.livetv.recording

import com.nuvio.app.features.livetv.LiveTvEpgProgram
import kotlin.test.Test
import kotlin.test.assertEquals

class LiveTvSeriesScheduleTest {
    private val channel = ChannelSnapshot("channel", name = "Fixture", url = "https://example.test/live.m3u8")
    private val rule = SeriesRule("series", channel, "Evening Drama")
    private val now = 1_800_000_000_000L

    private fun episode(offset: Long, number: String, title: String = "Evening Drama", isNew: Boolean = false) =
        LiveTvEpgProgram(title, now + offset, now + offset + 1000, episode = number, isNew = isNew)

    @Test
    fun choosesEarliestAiringAndRecognizesDecoratedTitles() {
        val first = episode(100, "S1 E1", "NEW: Evening Drama")
        val second = episode(300, "S1 E2")
        val repeat = episode(200, "S1 E1")
        val other = episode(50, "S1 E1", "Evening News")
        val programs = listOf(second, repeat, first, other)
        assertEquals(listOf(first, second), liveTvSeriesAirings(rule, programs, emptyList(), now))
        assertEquals(listOf(first), liveTvSeriesAirings(rule.copy(newOnly = true), programs, emptyList(), now))
        assertEquals(listOf(repeat, second), liveTvSeriesAirings(rule.copy(skippedStarts = setOf(first.startMillis)), programs, emptyList(), now))
    }

    @Test
    fun ignoresEpisodesAlreadySavedOrScheduledForThisChannel() {
        val first = episode(100, "S1 E1")
        val second = episode(200, "S1 E2")
        val repeat = episode(300, "S1 E1")
        val plan = planLiveTvRecording(channel.toChannel(), first, now)
        assertEquals(listOf(second), liveTvSeriesAirings(rule, listOf(first, second, repeat), listOf(plan), now))
        assertEquals(listOf(second), liveTvSeriesAirings(rule.copy(seen = listOf(liveTvSeriesEpisodeId(first))), listOf(second, repeat), emptyList(), now))
    }
}
