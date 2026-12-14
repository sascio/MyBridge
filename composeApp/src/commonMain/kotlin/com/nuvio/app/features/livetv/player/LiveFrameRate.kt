package com.nuvio.app.features.livetv.player

import kotlinx.coroutines.sync.withLock
import kotlin.concurrent.Volatile
import kotlin.math.abs
import kotlin.math.round
import kotlin.math.roundToInt
import kotlinx.coroutines.sync.Mutex

/**
 * Working out the real frame rate of a live stream, so the display can match it.
 *
 * Live channels carry poor or missing frame-rate metadata, and a stream shown at the wrong
 * rate judders: 24 fps content on a 60 Hz panel visibly stutters, and a TV asked to switch
 * to 50 Hz for 60 fps content is worse still. The only measurement that means anything is
 * the presentation timestamps themselves - not render speed, and not network throughput.
 *
 * Ported from the reference implementation, whose comments record several traps worth
 * keeping, because each one silently produces a wrong rate rather than an obvious bug.
 */

/**
 * The rate to use for a session.
 *
 * A stopped or released player's last timing must never stand in for the stream now on
 * screen: the value is negative when there is nothing measured, which callers read as
 * "no opinion".
 */
internal fun liveFrameRateForSession(active: Boolean, measured: Float, metadata: Float): Float = when {
    !active -> -1f
    measured.isFinite() && measured > 0f -> measured
    metadata.isFinite() && metadata > 0f -> metadata
    else -> -1f
}

/**
 * Estimates the frame rate from presentation timestamps.
 *
 * @synchronized in the reference, because the estimate is reset from the main thread while
 * metadata callbacks arrive on the playback thread. Replaced with a [Mutex] here, since
 * `@Synchronized` does not exist on Kotlin/Native; the call sites must therefore be
 * suspending.
 */
internal class LiveFrameRateEstimator {

    private val mutex = Mutex()
    private val deltas = LongArray(WINDOW_SAMPLES)
    private var head = 0
    private var size = 0
    private var durationUs = 0L
    private var lastUs = Long.MIN_VALUE
    private var framesUntilEstimate = FRAMES_BETWEEN_ESTIMATES
    private var observedFrames = 0L
    private var duplicateFrames = 0L
    private var discontinuities = 0L

    @Volatile
    var framesPerSecond: Float = -1f
        private set

    suspend fun reset() = mutex.withLock {
        clearSamples()
        lastUs = Long.MIN_VALUE
        framesPerSecond = -1f
        observedFrames = 0L
        duplicateFrames = 0L
        discontinuities = 0L
    }

    suspend fun onFrame(presentationTimeUs: Long) = mutex.withLock {
        observedFrames++
        val previous = lastUs
        // Some decoders report both fields, or repeat output, with the same timestamp. That
        // carries no new timing information and must not erase several seconds of valid
        // samples.
        if (previous != Long.MIN_VALUE && presentationTimeUs == previous) {
            duplicateFrames++
            return@withLock
        }
        lastUs = presentationTimeUs
        if (previous == Long.MIN_VALUE) return@withLock
        val delta = presentationTimeUs - previous
        if (delta !in MIN_FRAME_DELTA_US..MAX_FRAME_DELTA_US) {
            // A seek, a timestamp discontinuity or a decoder restart must not join two
            // different timelines into one measurement.
            clearSamples()
            framesPerSecond = -1f
            discontinuities++
            return@withLock
        }
        if (size == deltas.size) removeOldest()
        deltas[(head + size) % deltas.size] = delta
        size++
        durationUs += delta
        while (size > 1 && durationUs - deltas[head] >= WINDOW_US) removeOldest()
        if (--framesUntilEstimate > 0) return@withLock
        framesUntilEstimate = FRAMES_BETWEEN_ESTIMATES
        if (durationUs < MIN_DURATION_US) return@withLock

        val samples = LongArray(size) { deltas[(head + it) % deltas.size] }
        samples.sort()
        val median = samples[size / 2]

        // Millisecond timestamps quantise 60 fps to 16/17 ms. Fitting a long dropped-frame
        // gap against the median (17 ms) can reject exactly the 133 ms gaps and bias the
        // result toward 59.94. Average the single-gap cluster first, then account for whole
        // missing frames.
        var baseUs = 0L
        var baseCount = 0
        for (sample in samples) {
            if (abs(sample - median) <= median / 4) {
                baseUs += sample
                baseCount++
            }
        }
        if (baseCount < MIN_CLUSTER_SAMPLES) {
            estimateFromStandardSteps(samples)
            return@withLock
        }
        val cadenceUs = baseUs.toDouble() / baseCount
        var acceptedUs = 0L
        var acceptedCount = 0
        var intervals = 0L
        var directIntervals = 0
        for (sample in samples) {
            // Count missing frames as whole multiples of the observed cadence. Discarding
            // those gaps means a busy decoder can never supply three accepted seconds inside
            // the four-second window, even after playing for several minutes.
            val multiple = (sample / cadenceUs).roundToInt()
            if (multiple in 1..MAX_FRAME_MULTIPLE &&
                abs(sample - cadenceUs * multiple) <= maxOf(2_000.0, cadenceUs * multiple / 8)
            ) {
                acceptedUs += sample
                acceptedCount++
                intervals += multiple
                if (multiple == 1) directIntervals++
            }
        }
        val confident = acceptedUs >= MIN_DURATION_US &&
            acceptedCount >= MIN_ACCEPTED_SAMPLES &&
            directIntervals >= MIN_DIRECT_INTERVALS &&
            acceptedCount * 4 >= size * 3
        if (confident) {
            val estimate = (1_000_000.0 * intervals / acceptedUs).toFloat()
            framesPerSecond = if (estimate in VALID_RATE_RANGE) estimate else -1f
            // Some gaps did not fit that cadence: a steady skip pattern (50 fps on a 24 Hz
            // screen looks like 25 fps with odd gaps). A standard step that fits them all
            // wins.
            if (acceptedCount < size) estimateFromStandardSteps(samples)
        } else {
            estimateFromStandardSteps(samples)
        }
    }

    /**
     * When the screen is already set to a lower refresh rate than the video (60 fps shown at
     * 24 or 50 Hz), the player has to skip frames in a steady pattern, so there may be no run
     * of evenly spaced frames to measure. Every gap is still a whole number of the video's own
     * frame steps, though: the lowest standard rate whose step fits almost every gap is the
     * video's rate, and the exact rate (59.94 or 60) then comes from the total time covered.
     */
    private fun estimateFromStandardSteps(samples: LongArray) {
        if (samples.size < MIN_ACCEPTED_SAMPLES) return
        for (rate in STEP_RATES) {
            val stepUs = 1_000_000.0 / rate
            var acceptedUs = 0L
            var acceptedCount = 0
            var intervals = 0L
            for (sample in samples) {
                val multiple = (sample / stepUs).roundToInt()
                if (multiple in 1..MAX_FRAME_MULTIPLE &&
                    abs(sample - stepUs * multiple) <= STEP_TOLERANCE_US
                ) {
                    acceptedUs += sample
                    acceptedCount++
                    intervals += multiple
                }
            }
            if (acceptedUs >= MIN_DURATION_US && acceptedCount * 100 >= samples.size * 97) {
                val estimate = (1_000_000.0 * intervals / acceptedUs).toFloat()
                if (estimate in VALID_RATE_RANGE) framesPerSecond = estimate
                return
            }
        }
    }

    /** Small diagnostics that do not identify the stream, for devices missing frame-rate metadata. */
    suspend fun diagnostics(): String = mutex.withLock {
        "$observedFrames frame callbacks, $duplicateFrames repeated timestamps, " +
            "$discontinuities discontinuities, ${durationUs / 1000} ms in measurement window"
    }

    private fun removeOldest() {
        durationUs -= deltas[head]
        head = (head + 1) % deltas.size
        size--
    }

    private fun clearSamples() {
        head = 0
        size = 0
        durationUs = 0L
        framesUntilEstimate = FRAMES_BETWEEN_ESTIMATES
    }

    private companion object {
        // A 48-frame window can measure a steady 59.94 stream as either 59.925 or 60 FPS when
        // timestamps have millisecond precision. Three seconds distinguishes the rates; a
        // rolling four-second window keeps that precision without retaining a whole stream.
        const val MIN_DURATION_US = 3_000_000L
        const val WINDOW_US = 4_000_000L
        const val WINDOW_SAMPLES = 512
        const val FRAMES_BETWEEN_ESTIMATES = 24
        const val MIN_CLUSTER_SAMPLES = 12
        const val MIN_ACCEPTED_SAMPLES = 24
        const val MIN_DIRECT_INTERVALS = 12
        const val MAX_FRAME_MULTIPLE = 12
        const val MIN_FRAME_DELTA_US = 5_000L
        const val MAX_FRAME_DELTA_US = 250_000L
        val VALID_RATE_RANGE = 10f..120.1f

        // Lowest first; 23.976/29.97/59.94 share a step with 24/30/60 within the tolerance.
        val STEP_RATES = doubleArrayOf(24.0, 25.0, 30.0, 48.0, 50.0, 60.0, 100.0, 120.0)

        // Millisecond timestamps can be up to 1 ms off at each end of a gap.
        const val STEP_TOLERANCE_US = 1_200.0
    }
}

/**
 * Keeps the reported rate from flickering.
 *
 * One instance per channel or catch-up session. A small change in the estimate must not
 * renegotiate the display mode: an HDMI renegotiation blanks the screen, so reacting to
 * noise would be far worse than being briefly wrong. A real change is therefore confirmed
 * for several seconds before it is acted on.
 */
internal class LiveFrameRateStabilizer {

    private var current = -1f
    private var pending = -1f
    private var pendingSinceMs = 0L

    fun update(fps: Float, nowMs: Long): Float {
        val candidate = standardRate(fps)
        if (candidate <= 0f || candidate == current) {
            pending = -1f
            return current
        }
        if (current <= 0f) {
            current = candidate
        } else if (pending != candidate) {
            pending = candidate
            pendingSinceMs = nowMs
        } else if (nowMs - pendingSinceMs >= CONFIRM_CHANGE_MS) {
            current = candidate
            pending = -1f
        }
        return current
    }

    companion object {
        private const val CONFIRM_CHANGE_MS = 6_000L

        private val STANDARD_RATES = floatArrayOf(
            23.976f, 24f, 25f, 29.97f, 30f, 47.952f, 48f, 50f, 59.94f, 60f, 100f, 119.88f, 120f,
        )

        /**
         * Snaps a measured rate to the standard rate it is within one frame-step of.
         *
         * A measurement of 59.93 is 59.94, not an unusual rate; reporting it raw would make
         * the display switch hunt between neighbouring modes. Anything further from a
         * standard rate is rounded to a tenth rather than discarded, because a genuinely
         * odd rate is still better than none.
         */
        fun standardRate(fps: Float): Float {
            if (!fps.isFinite() || fps !in 10f..120.1f) return -1f
            val nearest = STANDARD_RATES.minBy { abs(it - fps) }
            return if (abs(nearest - fps) <= 0.04f) nearest else round(fps * 10f) / 10f
        }
    }
}

/**
 * A display refresh rate the screen can actually be put into, and how much it differs from
 * what the panel is showing now.
 *
 * [modeId] is opaque to this file: it is the platform's own handle for the mode, so nothing
 * here has to know whether the screen is an HDMI TV, a phone panel or a simulator.
 */
internal class LiveDisplayMode(
    val modeId: Int,
    val refreshRate: Float,
    val isCurrent: Boolean,
)

/**
 * What the display should do about [requestedFps].
 *
 * Returning `null` for the mode id means "leave the screen alone", and that is the answer in
 * every case where switching is not clearly right:
 *
 * - the rate is unknown (negative, as [liveFrameRateForSession] reports when it has no
 *   opinion), so there is nothing to match;
 * - the panel already refreshes at that rate, in which case a switch would blank the screen
 *   and achieve nothing;
 * - the panel offers no mode near enough to be a real match.
 *
 * A switch is only worth its cost when the panel is showing something materially different
 * from the content's own rate: an imperfect match (a 50 Hz channel on a 60 Hz panel) still
 * beats a blank screen and a renegotiation that may not be honoured.
 *
 * Matching prefers, in order: the closest rate, then an exact mode rather than a scaled one
 * (60 fps content on a 120 Hz panel in "120 Hz" mode is the panel doubling it, which is what
 * the panel wants anyway), then the higher mode id so the choice is stable across launches.
 */
internal fun chooseDisplayMode(
    requestedFps: Float,
    modes: List<LiveDisplayMode>,
    tolerance: Float = DISPLAY_MATCH_TOLERANCE,
): Int? {
    if (!requestedFps.isFinite() || requestedFps <= 0f) return null
    val usable = modes.filter { it.refreshRate.isFinite() && it.refreshRate > 0f }
    if (usable.isEmpty()) return null
    val current = usable.firstOrNull { it.isCurrent }
    val target = usable
        .filter { abs(it.refreshRate - requestedFps) <= tolerance }
        // Closest rate wins; exact multiples are preferred over near-misses.
        .minWithOrNull(
            compareBy<LiveDisplayMode> { abs(it.refreshRate - requestedFps) }
                .thenBy { scaledMultiple(it.refreshRate, requestedFps) }
                .thenByDescending { it.modeId },
        )
        ?: return null
    // Already there: a renegotiation here is pure cost.
    if (current != null && abs(current.refreshRate - target.refreshRate) < 0.01f) return null
    // The content matches the panel closely enough that a switch would be felt, not seen.
    if (current != null && abs(current.refreshRate - requestedFps) <= tolerance) return null
    return target.modeId
}

/** How many multiples of the content rate a panel rate is (1 = native, 2 = doubled, ...). */
private fun scaledMultiple(panelRate: Float, contentRate: Float): Int {
    val ratio = panelRate / contentRate
    val rounded = round(ratio)
    return if (abs(ratio - rounded) < 0.02f) rounded.toInt() else Int.MAX_VALUE
}

/**
 * A refresh rate is only worth matching within a couple of frames a second: rates inside this
 * band look the same to the eye, and the switch costs a blank screen.
 */
internal const val DISPLAY_MATCH_TOLERANCE = 2.0f
