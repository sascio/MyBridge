package com.nuvio.app.features.livetv

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LiveTvGuideTimelineTest {
    private val hour = 3_600_000L
    private val now = 100 * hour + hour / 2
    private val channel = LiveTvChannel(id = "fixture", name = "Channel", streamUrl = "https://example.test/live",
        catchup = LiveTvCatchup("shift", days = 2))

    @Test
    fun archiveFillsGapsWithoutHidingListingsOrInventingFutureReplays() {
        val listing = LiveTvEpgProgram("News", 99 * hour + hour / 2, 100 * hour)
        val blocks = liveTvGuideBlocks(channel, listOf(listing), 99 * hour, now, "No guide") { true }
        assertEquals(listOf(99 * hour, listing.startMillis, listing.endMillis), blocks.map { it.programme.startMillis })
        assertEquals(listOf(listing.startMillis, listing.endMillis, now), blocks.map { it.programme.endMillis })
        assertEquals(listOf(true, false, true), blocks.map { it.archiveOnly })
        assertEquals(listing, blocks[1].programme)
    }

    @Test
    fun archiveDoesNotOfferExpiredRangesOrUnsupportedStreams() {
        val earliest = now - 48 * hour
        val blocks = liveTvGuideBlocks(channel, emptyList(), earliest - hour, now, "No guide") { true }
        assertEquals(earliest, blocks.first().programme.startMillis)
        assertTrue(blocks.last().programme.endMillis <= earliest - hour + LIVE_TV_GUIDE_WINDOW_MILLIS)
        assertTrue(liveTvGuideBlocks(channel, emptyList(), earliest, now, "No guide") { false }.isEmpty())
        assertTrue(liveTvGuideBlocks(channel.copy(catchup = null), emptyList(), earliest, now, "No guide") { true }.isEmpty())
    }

    @Test
    fun intersectingListingsKeepTheirOriginalTimesForPlaybackAndRecording() {
        val start = liveTvGuideWindowStart(now)
        val programme = LiveTvEpgProgram("Movie", start - hour, start + hour)
        val only = liveTvGuideBlocks(channel, listOf(programme), start, now, "No guide") { false }.single()
        assertFalse(only.archiveOnly)
        assertEquals(programme, only.programme)
    }
}
