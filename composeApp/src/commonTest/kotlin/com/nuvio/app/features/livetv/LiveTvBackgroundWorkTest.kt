package com.nuvio.app.features.livetv

import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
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

    // The gate is a singleton, so a test that leaves the player open would hang every
    // later test that waits on it. Reset on both sides rather than trusting each test to
    // clean up after itself.
    @BeforeTest
    fun closePlayer() = LiveTvBackgroundWork.setPlayerOpen(false)

    @AfterTest
    fun reopenPlayer() = LiveTvBackgroundWork.setPlayerOpen(false)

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
        // runCurrent drains what is already runnable without advancing virtual time, so
        // this observes "has not started" rather than racing a timer.
        runCurrent()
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
        runCurrent()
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
