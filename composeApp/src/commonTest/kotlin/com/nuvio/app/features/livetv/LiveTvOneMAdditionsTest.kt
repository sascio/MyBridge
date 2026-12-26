package com.nuvio.app.features.livetv

import com.nuvio.app.features.livetv.recording.LiveTvRecordingResumeCodec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveTvOneMAdditionsTest {
    @Test
    fun qualityBadgeDetectsWholeWordTagsOnly() {
        assertEquals("4K", liveTvQualityBadge("ESPN 4K"))
        assertEquals("4K", liveTvQualityBadge("Sky Sports UHD"))
        assertEquals("FHD", liveTvQualityBadge("BBC One [FHD]"))
        assertEquals("HD", liveTvQualityBadge("HBO HD"))
        assertEquals("SD", liveTvQualityBadge("News (SD)"))
        assertNull(liveTvQualityBadge("XHD Channel"))
        assertNull(liveTvQualityBadge("4KIDS TV"))
        assertNull(liveTvQualityBadge("Classic Movies"))
    }

    @Test
    fun catchupDaysCapClampsOnlyWhenPositiveAndSmaller() {
        val base = LiveTvCatchup(type = "default", source = "https://example.test/{utc}", days = 7)
        assertNull(applyLiveTvCatchupDaysCap(null, 3))
        assertEquals(7, applyLiveTvCatchupDaysCap(base, 0)?.days)
        assertEquals(7, applyLiveTvCatchupDaysCap(base, 10)?.days)
        assertEquals(3, applyLiveTvCatchupDaysCap(base, 3)?.days)
        assertEquals("default", applyLiveTvCatchupDaysCap(base, 3)?.type)
    }

    @Test
    fun recordingResumeCodecMergesNewestAndTombstones() {
        val now = 1_766_000_000_000L
        val older = LiveTvRecordingResumeCodec.encodeSave(120_000L, 3_600_000L, now - 60_000L)
        val newer = LiveTvRecordingResumeCodec.encodeSave(300_000L, 3_600_000L, now - 10_000L)
        val cleared = LiveTvRecordingResumeCodec.encodeCleared(now - 5_000L)

        assertEquals(120_000L to 3_600_000L, LiveTvRecordingResumeCodec.decodeResume(older))
        assertTrue(LiveTvRecordingResumeCodec.isWatched(LiveTvRecordingResumeCodec.encodeSave(3_550_000L, 3_600_000L, now)))

        val local = LiveTvRecordingResumeCodec.encodeBlob(mapOf("rec1" to older, "rec2" to newer))
        val remote = LiveTvRecordingResumeCodec.encodeBlob(mapOf("rec1" to newer, "rec2" to cleared))
        val merged = LiveTvRecordingResumeCodec.decodeBlob(LiveTvRecordingResumeCodec.mergeSyncedBlob(local, remote, now))

        assertEquals(newer, merged["rec1"])
        assertEquals(cleared, merged["rec2"])
        assertNull(LiveTvRecordingResumeCodec.decodeResume(merged["rec2"]))
    }
}
