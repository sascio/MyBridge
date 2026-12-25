package com.nuvio.app.features.livetv

import com.nuvio.app.features.livetv.multiview.LiveTvMultiviewInitialChannels
import com.nuvio.app.features.livetv.multiview.LiveTvMultiviewLayout
import com.nuvio.app.features.livetv.sports.LiveTvSportsChannelIndex
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LiveTvMemoryAndSupportTest {
    @Test
    fun memoryPolicyTightensOnLowHeapLargePlaylists() {
        val constrained = LiveTvMemoryPolicy.limits(heapMb = 256L, channelCount = 60_000)
        assertTrue(constrained.lowHeap)
        assertTrue(constrained.largePlaylist)
        assertTrue(constrained.constrained)
        assertEquals(LiveTvMemoryPolicy.CONSTRAINED_GUIDE_CHANNELS, constrained.guideRangeChannels)
        assertEquals(LiveTvMemoryPolicy.CONSTRAINED_BACKGROUND_GUIDE_CHANNELS, constrained.backgroundGuideChannels)
        assertEquals(LiveTvMemoryPolicy.LOW_HEAP_IMAGE_CACHE_PERCENT, constrained.imageCachePercent)

        val normal = LiveTvMemoryPolicy.limits(heapMb = 1024L, channelCount = 5_000)
        assertFalse(normal.lowHeap)
        assertFalse(normal.constrained)
        assertEquals(LiveTvMemoryPolicy.NORMAL_GUIDE_CHANNELS, normal.guideRangeChannels)
    }

    @Test
    fun guideMemoryGateTriggersBoundedCleanup() {
        var used = 900L
        var cleanups = 0
        val gate = LiveTvGuideMemoryGate(
            maxBytes = 1000L,
            usedBytes = { used },
            cleanUp = {
                cleanups++
                used = 700L
            },
        )
        assertTrue(gate.roomToStart())
        assertEquals(1, cleanups)

        used = 950L
        val stuck = LiveTvGuideMemoryGate(maxBytes = 1000L, usedBytes = { 950L }, cleanUp = { cleanups++ })
        assertFalse(stuck.roomToContinue())
        assertEquals(2, cleanups)
    }

    @Test
    fun workPacerRestsOnlyWhenPacedAndBudgetElapsed() = runTest {
        var now = 0L
        val rests = mutableListOf<Long>()
        val pacer = LiveTvWorkPacer(workMs = 20L, restMs = 80L, nowMs = { now }, rest = { rests += it })
        pacer.step(paced = true)
        now = 10L
        pacer.step(paced = true)
        assertTrue(rests.isEmpty())
        now = 25L
        pacer.step(paced = true)
        assertEquals(listOf(80L), rests)
        pacer.step(paced = false)
        now = 200L
        pacer.step(paced = true)
        assertEquals(listOf(80L), rests)
    }

    @Test
    fun retryPolicyBacksOffBetweenFiveAndSixtyMinutes() {
        assertEquals(5, LiveTvPlaylistRetryPolicy.nextMinutes(0))
        assertEquals(10, LiveTvPlaylistRetryPolicy.nextMinutes(5))
        assertEquals(60, LiveTvPlaylistRetryPolicy.nextMinutes(40))
        assertTrue(LiveTvPlaylistRetryPolicy.active(failedAtMs = 1_000L, minutes = 5, nowMs = 1_000L + 60_000L))
        assertFalse(LiveTvPlaylistRetryPolicy.active(failedAtMs = 1_000L, minutes = 5, nowMs = 1_000L + 300_000L))
    }

    @Test
    fun multiviewInitialChannelsDeduplicatesAndCancels() {
        val init = LiveTvMultiviewInitialChannels(primary = "c1", queued = listOf("c1", "c2", "c3", "c4", "c5"))
        assertEquals(listOf("c1", "c2", "c3", "c4"), init.keys)
        assertEquals(LiveTvMultiviewLayout.forPaneCount(4), init.layout(LiveTvMultiviewLayout.forPaneCount(2), minimumPanes = 2))
        init.cancel(2)
        val assigned = init.assignReady { _, key -> key != "c4" }
        assertEquals(setOf(0, 1), assigned)
    }

    @Test
    fun sportsChannelIndexBudgetEnforcesRowAndByteLimits() {
        val budget = LiveTvSportsChannelIndex.Budget(LiveTvSportsChannelIndex.Limits(rows = 2, textBytes = 10L))
        assertTrue(budget.add(4L))
        assertTrue(budget.add(6L))
        assertFalse(budget.add(1L))
    }
}
