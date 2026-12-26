package com.nuvio.app.features.livetv

/**
 * Memory choices for Live TV on small-heap devices.
 *
 * Ported from Nuvio-One `LiveTvMemoryPolicy.kt` and `GuideMemoryGate.kt` (1.2.0-beta.7.5)
 * for Compose Multiplatform `commonMain`.
 */
internal object LiveTvMemoryPolicy {
    const val LOW_HEAP_MAX_MB = 512L
    const val LARGE_PLAYLIST_CHANNELS = 50_000
    const val LOW_HEAP_GUIDE_CHANNELS = 64
    const val LOW_HEAP_GUIDE_PROGRAMS = 6_000
    const val CONSTRAINED_GUIDE_CHANNELS = 64
    const val CONSTRAINED_GUIDE_PROGRAMS = 6_000
    const val CONSTRAINED_BACKGROUND_GUIDE_CHANNELS = 1_024
    const val NORMAL_GUIDE_CHANNELS = 400
    const val NORMAL_GUIDE_PROGRAMS = 80_000
    const val LOW_HEAP_IMAGE_CACHE_PERCENT = 0.10

    fun isSmallHeap(maxBytes: Long): Boolean =
        maxBytes in 1L until (LOW_HEAP_MAX_MB shl 20)

    // Leave more headroom before a retry than the 85% stop threshold during parsing.
    fun deferGuideRetry(usedBytes: Long, maxBytes: Long, channelCount: Int): Boolean =
        isSmallHeap(maxBytes) && channelCount >= LARGE_PLAYLIST_CHANNELS && usedBytes >= maxBytes * 0.75

    data class Limits(
        val lowHeap: Boolean,
        val largePlaylist: Boolean,
        val constrained: Boolean,
        /** Channels whose whole guide window may be prefetched for the open group. */
        val guidePrefetchChannels: Int,
        /** Channels of extra browsed hours kept in memory. */
        val guideRangeChannels: Int,
        /** Programs of extra browsed hours kept in memory. */
        val guideRangePrograms: Int,
        /** Channels filled with now/next in the background; the rest load as they come on screen. */
        val backgroundGuideChannels: Int,
        /** Image memory-cache share for low-heap devices; null keeps the device-RAM choice. */
        val imageCachePercent: Double?,
    )

    fun limits(heapMb: Long, channelCount: Int): Limits {
        val lowHeap = heapMb in 1L until LOW_HEAP_MAX_MB
        val largePlaylist = channelCount >= LARGE_PLAYLIST_CHANNELS
        val constrained = lowHeap && largePlaylist
        val rangeChannels = when {
            constrained -> CONSTRAINED_GUIDE_CHANNELS
            lowHeap -> LOW_HEAP_GUIDE_CHANNELS
            else -> NORMAL_GUIDE_CHANNELS
        }
        val rangePrograms = when {
            constrained -> CONSTRAINED_GUIDE_PROGRAMS
            lowHeap -> LOW_HEAP_GUIDE_PROGRAMS
            else -> NORMAL_GUIDE_PROGRAMS
        }
        return Limits(
            lowHeap = lowHeap,
            largePlaylist = largePlaylist,
            constrained = constrained,
            guidePrefetchChannels = when {
                constrained -> CONSTRAINED_GUIDE_CHANNELS
                lowHeap -> 128
                else -> NORMAL_GUIDE_CHANNELS
            },
            guideRangeChannels = rangeChannels,
            guideRangePrograms = rangePrograms,
            backgroundGuideChannels = if (constrained) CONSTRAINED_BACKGROUND_GUIDE_CHANNELS else Int.MAX_VALUE,
            imageCachePercent = if (lowHeap) LOW_HEAP_IMAGE_CACHE_PERCENT else null,
        )
    }
}

/**
 * Memory gate checked before and during large EPG/guide file reads.
 * Clean-ups are bounded per guide file so a genuinely full heap stops cleanly rather than thrashing.
 */
internal class LiveTvGuideMemoryGate(
    private val maxBytes: Long,
    private val usedBytes: () -> Long,
    private val cleanUp: () -> Unit,
    private val report: (String) -> Unit = {},
) {
    private var cleanUps = 0

    /** Room to begin reading a guide file. */
    fun roomToStart(): Boolean = usedBytes() <= maxBytes * START_SHARE || freed("before reading")

    /** Room to carry on with a guide file that is being read. */
    fun roomToContinue(): Boolean = usedBytes() < maxBytes * STOP_SHARE || freed("while reading")

    private fun freed(stage: String): Boolean {
        if (cleanUps >= MAX_CLEAN_UPS) return false
        cleanUps++
        val before = usedBytes()
        cleanUp()
        val after = usedBytes()
        report("memory clean-up $stage: ${before shr 20} -> ${after shr 20} of ${maxBytes shr 20} MB")
        return after <= maxBytes * START_SHARE
    }

    companion object {
        const val START_SHARE = 0.85
        const val STOP_SHARE = 0.92
        const val MAX_CLEAN_UPS = 4
    }
}

/**
 * Cooperative pacer that spreads long background Live TV indexing/matching jobs out while playback
 * is active: after [workMs] of work, it yields via [rest] for [restMs].
 */
internal class LiveTvWorkPacer(
    private val workMs: Long = 20L,
    private val restMs: Long = 80L,
    private val nowMs: () -> Long,
    private val rest: suspend (Long) -> Unit,
) {
    private var workingSince: Long? = null

    suspend fun step(paced: Boolean) {
        if (!paced) {
            workingSince = null
            return
        }
        val now = nowMs()
        val since = workingSince
        if (since == null) {
            workingSince = now
        } else if (now - since >= workMs) {
            rest(restMs)
            workingSince = nowMs()
        }
    }
}
