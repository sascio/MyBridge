package com.nuvio.app.features.livetv

import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Deferring optional downloads while something is playing.
 *
 * The failure this prevents is a stutter in the film the viewer chose, caused by a guide
 * download they did not ask for. The failure it must *not* cause is work that never runs.
 */
class LiveTvBackgroundWorkTest {

    @Test
    fun optionalWorkRunsImmediatelyWhenNothingIsPlaying() = runTest {
        LiveTvBackgroundWork.setPlayerOpen(false)
        var ran = false
        val result = LiveTvBackgroundWork.optional { ran = true; "done" }
        assertTrue(ran)
        assertEquals("done", result)
    }

    @Test
    fun optionalWorkWaitsWhileThePlayerIsOpen() = runTest {
        // The player is open, so the work must not start - but it must start once the
        // player closes, rather than being dropped.
        LiveTvBackgroundWork.setPlayerOpen(true)
        var ran = false
        val job = async { LiveTvBackgroundWork.optional { ran = true } }
        delay(50)
        assertFalse(ran, "work ran while the player was open")
        LiveTvBackgroundWork.setPlayerOpen(false)
        job.await()
        assertTrue(ran, "work never ran after the player closed")
    }

    @Test
    fun workThatOverlapsPlaybackIsDiscardedRatherThanPublished() = runTest {
        // Starting just before the player opens is the awkward case: a half-finished parse
        // published as complete is worse than one that never ran, so the result is thrown
        // away and the block repeats.
        LiveTvBackgroundWork.setPlayerOpen(false)
        var attempts = 0
        val job = async {
            LiveTvBackgroundWork.optional {
                attempts++
                if (attempts == 1) {
                    // The player opens in the middle of this attempt.
                    LiveTvBackgroundWork.setPlayerOpen(true)
                }
                "result-$attempts"
            }
        }
        delay(50)
        LiveTvBackgroundWork.setPlayerOpen(false)
        val result = job.await()
        assertEquals(2, attempts, "the overlapping attempt was not retried")
        assertEquals("result-2", result)
    }

    @Test
    fun theGateReportsThePlayersActualState() {
        LiveTvBackgroundWork.setPlayerOpen(true)
        assertTrue(LiveTvBackgroundWork.isPlayerOpen)
        LiveTvBackgroundWork.setPlayerOpen(false)
        assertFalse(LiveTvBackgroundWork.isPlayerOpen)
    }
}
