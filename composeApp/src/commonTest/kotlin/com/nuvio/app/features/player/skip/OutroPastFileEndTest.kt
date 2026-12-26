package com.nuvio.app.features.player.skip

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A provider can report an outro that starts after the file ends — a timestamp
 * for a longer cut, or plain bad data. The only way the next-episode card is ever
 * shown is at the outro start, so an outro past the end pins the card to a moment
 * the viewer can never reach and it silently stops appearing.
 *
 * When the outro is rejected, the configured percentage/minutes threshold takes
 * over, which is what a viewer with no usable outro data would get anyway.
 */
class OutroPastFileEndTest {

    private val outroAfterFileEnd = listOf(
        SkipInterval(
            startTime = 2_506.0,
            endTime = 2_531.0,
            type = "outro",
            provider = "introdb",
        ),
    )

    private fun shouldShow(
        positionMs: Long,
        durationMs: Long,
        intervals: List<SkipInterval> = outroAfterFileEnd,
        mode: NextEpisodeThresholdMode = NextEpisodeThresholdMode.MINUTES_BEFORE_END,
    ) = PlayerNextEpisodeRules.shouldShowNextEpisodeCard(
        positionMs = positionMs,
        durationMs = durationMs,
        skipIntervals = intervals,
        thresholdMode = mode,
        thresholdPercent = 99f,
        thresholdMinutesBeforeEnd = 1f,
    )

    @Test
    fun anOutroStartingAfterTheFileEndFallsBackToThePercentageThreshold() {
        val mode = NextEpisodeThresholdMode.PERCENTAGE
        // 99% of 2_428s is 2_403.7s: before it, no card.
        assertFalse(shouldShow(positionMs = 2_403_000L, durationMs = 2_428_000L, mode = mode))
        assertTrue(shouldShow(positionMs = 2_404_000L, durationMs = 2_428_000L, mode = mode))
    }

    @Test
    fun anOutroStartingAfterTheFileEndFallsBackToTheMinutesThreshold() {
        // One minute before the end of a 2_428s file is 2_368s.
        assertFalse(shouldShow(positionMs = 2_367_000L, durationMs = 2_428_000L))
        assertTrue(shouldShow(positionMs = 2_368_000L, durationMs = 2_428_000L))
    }

    @Test
    fun anOutroEndingPastTheFileEndButStartingBeforeItStillFires() {
        val straddling = listOf(
            SkipInterval(startTime = 2_506.0, endTime = 2_531.0, type = "outro", provider = "introdb"),
        )
        // Only the start matters: an outro that begins inside the file is real.
        assertFalse(shouldShow(positionMs = 2_505_000L, durationMs = 2_533_000L, intervals = straddling))
        assertTrue(shouldShow(positionMs = 2_506_000L, durationMs = 2_533_000L, intervals = straddling))
    }

    @Test
    fun aShortHeuristicTailAfterAnOutroShowsTheCardOnceTheOutroEnds() {
        // Under PR #3111, a short heuristic tail after an outro shows the card
        // once the outro ends rather than suppressing it.
        assertFalse(shouldShow(positionMs = 2_530_999L, durationMs = 2_550_000L))
        assertTrue(shouldShow(positionMs = 2_531_000L, durationMs = 2_550_000L))
        assertTrue(shouldShow(positionMs = 2_540_000L, durationMs = 2_550_000L))
    }

    @Test
    fun anUnknownDurationKeepsEveryOutro() {
        // With no duration there is nothing to compare against, so the outro is
        // kept rather than discarded on a guess.
        assertFalse(shouldShow(positionMs = 0L, durationMs = 0L))
    }
}
