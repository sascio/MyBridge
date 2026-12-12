package com.nuvio.app.features.livetv.player

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Measuring a live stream's frame rate from its own presentation timestamps.
 *
 * Live channels carry poor metadata, and content shown at the wrong rate visibly judders.
 * The estimator has to be right about the common rates and honest when it does not know -
 * a confident wrong answer causes a display-mode switch, which blanks the screen.
 */
class LiveFrameRateTest {

    private fun timestamps(fps: Double, count: Int): List<Long> =
        (0 until count).map { (it * 1_000_000.0 / fps).toLong() }

    private suspend fun estimate(frames: List<Long>): Float {
        val estimator = LiveFrameRateEstimator()
        frames.forEach { estimator.onFrame(it) }
        return estimator.framesPerSecond
    }

    @Test
    fun aSteadyStreamIsMeasuredAtItsOwnRate() = runTest {
        assertEquals(25f, estimate(timestamps(25.0, 400)), 0.15f)
        assertEquals(30f, estimate(timestamps(30.0, 400)), 0.15f)
        assertEquals(24f, estimate(timestamps(24.0, 500)), 0.15f)
    }

    @Test
    fun theBroadcastRatesAreDistinguishedFromTheirRoundedNeighbours() = runTest {
        // 59.94 and 60 are different display modes; this is the case the three-second
        // measurement window exists for.
        assertEquals(59.94f, estimate(timestamps(59.94, 500)), 0.15f)
        assertEquals(23.976f, estimate(timestamps(23.976, 500)), 0.15f)
    }

    @Test
    fun wholeMissingFramesDoNotDragTheEstimateDown() = runTest {
        // A busy decoder drops frames; the gaps are whole multiples of the cadence, so the
        // rate must still come out right rather than being reported as a slower stream.
        val all = timestamps(60.0, 600)
        val withDrops = all.filterIndexed { index, _ -> index % 5 != 0 }
        assertEquals(60f, estimate(withDrops), 0.15f)
    }

    @Test
    fun tooFewSamplesYieldsNoOpinion() = runTest {
        // Better to say nothing than to switch display mode on four frames of evidence.
        assertEquals(-1f, estimate(timestamps(30.0, 5)))
    }

    @Test
    fun repeatedTimestampsCarryNoInformationAndAreIgnored() = runTest {
        // Some decoders report the same timestamp twice; those must not erase the valid
        // samples gathered so far.
        val frames = timestamps(25.0, 400).flatMap { listOf(it, it) }
        assertEquals(25f, estimate(frames), 0.15f)
    }

    @Test
    fun aSeekIsNotMeasuredAsASlowStream() = runTest {
        // Two timelines joined by a seek gap would otherwise average out to nonsense.
        val frames = timestamps(30.0, 200) + timestamps(30.0, 200).drop(1).map { it + 5_000_000_000L }
        assertEquals(30f, estimate(frames), 0.15f)
    }

    @Test
    fun anInactiveSessionReportsNoRate() {
        // A stopped player's old timing must never stand in for the stream now on screen.
        assertEquals(-1f, liveFrameRateForSession(active = false, measured = 50f, metadata = 50f))
        assertEquals(50f, liveFrameRateForSession(active = true, measured = 50f, metadata = 25f))
    }

    @Test
    fun metadataIsUsedOnlyWhenNothingHasBeenMeasured() {
        assertEquals(25f, liveFrameRateForSession(active = true, measured = -1f, metadata = 25f))
        assertEquals(-1f, liveFrameRateForSession(active = true, measured = -1f, metadata = -1f))
    }

    @Test
    fun aMeasuredRateSnapsToTheStandardRateItIsWithinAFrameStepOf() {
        // 59.93 is 59.94; reporting it raw makes the display mode hunt.
        assertEquals(59.94f, LiveFrameRateStabilizer.standardRate(59.93f))
        assertEquals(23.976f, LiveFrameRateStabilizer.standardRate(23.98f))
    }

    @Test
    fun anUnusualRateIsRoundedRatherThanDiscarded() {
        // A genuinely odd rate is still better than none.
        assertEquals(31.4f, LiveFrameRateStabilizer.standardRate(31.43f))
        assertEquals(-1f, LiveFrameRateStabilizer.standardRate(Float.NaN))
        assertEquals(-1f, LiveFrameRateStabilizer.standardRate(0f))
    }

    @Test
    fun aChangeMustPersistBeforeItIsReported() {
        // Reacting immediately would renegotiate HDMI on noise, blanking the screen.
        val stabilizer = LiveFrameRateStabilizer()
        assertEquals(50f, stabilizer.update(50f, nowMs = 0))
        // A one-off different reading is held back...
        assertEquals(50f, stabilizer.update(25f, nowMs = 1_000))
        // ...and, having gone away, is forgotten.
        assertEquals(50f, stabilizer.update(50f, nowMs = 2_000))
        assertEquals(50f, stabilizer.update(25f, nowMs = 3_000))
    }

    @Test
    fun aSustainedChangeIsAdopted() {
        val stabilizer = LiveFrameRateStabilizer()
        stabilizer.update(50f, nowMs = 0)
        assertEquals(50f, stabilizer.update(25f, nowMs = 1_000))
        // Still 25 six seconds later: this is a real change, not noise.
        assertEquals(25f, stabilizer.update(25f, nowMs = 7_500))
    }

    @Test
    fun theFirstReadingIsAdoptedImmediately() {
        // Waiting would leave the display in whatever mode it happened to be in.
        val stabilizer = LiveFrameRateStabilizer()
        assertEquals(59.94f, stabilizer.update(59.94f, nowMs = 0))
    }

    @Test
    fun diagnosticsDoNotIdentifyTheStream() = runTest {
        val estimator = LiveFrameRateEstimator()
        timestamps(30.0, 100).forEach { estimator.onFrame(it) }
        val text = estimator.diagnostics()
        assertTrue(text.contains("frame callbacks"))
        assertTrue(!text.contains("http"))
    }
}
