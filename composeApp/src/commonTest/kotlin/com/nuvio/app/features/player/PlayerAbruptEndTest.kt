package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A stream that cannot be reopened at the paused position reports end-of-file at
 * once. That was saved as a finished watch, so the position was lost. The guard
 * has to tell that apart from a genuine ending without ever discarding a real
 * one — showing "keep going?" over a title that really finished would be worse
 * than the bug.
 */
class PlayerAbruptEndTest {

    private val tenMinutes = 10 * 60_000L

    @Test
    fun endingRightAfterASeekIsTreatedAsAFailure() {
        // Reopening at 2:00 failed; the engine jumped straight to "ended".
        assertTrue(endedBeforeTheEnd(durationMs = tenMinutes, lastPositionMs = 120_000L))
    }

    @Test
    fun endingNearTheRollCreditsIsARealEnding() {
        // 20 seconds from the end is an ending, not a dead link.
        assertFalse(endedBeforeTheEnd(durationMs = tenMinutes, lastPositionMs = tenMinutes - 20_000L))
    }

    @Test
    fun exactlyOneMinuteFromTheEndIsNotEnoughToCallItAFailure() {
        // The threshold is "more than a minute left", so exactly one minute is a real end.
        assertFalse(endedBeforeTheEnd(durationMs = tenMinutes, lastPositionMs = tenMinutes - 60_000L))
    }

    @Test
    fun aClipTooShortToJudgeIsNeverGuarded() {
        // Placeholder/short durations (teasers, live stubs) carry no meaningful progress.
        assertFalse(endedBeforeTheEnd(durationMs = 30_000L, lastPositionMs = 0L))
        assertFalse(endedBeforeTheEnd(durationMs = 120_000L, lastPositionMs = 0L))
    }

    @Test
    fun anUnknownDurationCannotBeJudged() {
        assertFalse(endedBeforeTheEnd(durationMs = 0L, lastPositionMs = 0L))
        assertFalse(endedBeforeTheEnd(durationMs = -1L, lastPositionMs = 0L))
    }

    @Test
    fun aTitleThatNeverStartedHasNoPositionToKeep() {
        // Reached by the existing completion path: an item is opened and ends with
        // no position ever recorded. There is nothing to preserve, so this must not
        // be treated as a failure or it would block a genuine completion.
        assertFalse(endedBeforeTheEnd(durationMs = 121_000L, lastPositionMs = 0L))
        assertFalse(endedBeforeTheEnd(durationMs = tenMinutes, lastPositionMs = 0L))
    }

    @Test
    fun aPositionPastTheEndIsNotAFailure() {
        // Some engines overshoot slightly; that is an ending.
        assertFalse(endedBeforeTheEnd(durationMs = tenMinutes, lastPositionMs = tenMinutes + 5_000L))
    }
}
