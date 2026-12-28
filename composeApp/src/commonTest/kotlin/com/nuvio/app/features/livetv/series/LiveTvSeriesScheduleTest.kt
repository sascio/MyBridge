package com.nuvio.app.features.livetv.series

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class LiveTvSeriesScheduleTest {
    private val sampleEpisodes = listOf(
        LiveTvSeriesEpisode("tt1:1:1", 1, 1, "Pilot", 30 * 60_000L, "series", "tt1", "Sample Show"),
        LiveTvSeriesEpisode("tt1:1:2", 1, 2, "Second", 30 * 60_000L, "series", "tt1", "Sample Show"),
        LiveTvSeriesEpisode("tt1:1:3", 1, 3, "Third", 30 * 60_000L, "series", "tt1", "Sample Show"),
    )

    @Test
    fun loopWrapsAcrossCyclesAndHandlesNegativeElapsed() {
        val schedule = LiveTvSeriesSchedule(anchorMs = 1_000_000L, episodes = sampleEpisodes)
        val first = assertNotNull(schedule.at(1_000_000L + 5_000L))
        assertEquals("tt1:1:1", first.episode.videoId)
        assertEquals(5_000L, first.offsetMs)

        val wrapped = assertNotNull(schedule.at(1_000_000L + 90 * 60_000L + 30 * 60_000L + 1_000L))
        assertEquals("tt1:1:2", wrapped.episode.videoId)
        assertEquals(1_000L, wrapped.offsetMs)

        val beforeAnchor = assertNotNull(schedule.at(1_000_000L - 10_000L))
        assertEquals("tt1:1:3", beforeAnchor.episode.videoId)
        assertEquals(30 * 60_000L - 10_000L, beforeAnchor.offsetMs)
    }

    @Test
    fun shuffleBagPlaysEachEpisodeOncePerCycleDeterministically() {
        val a = LiveTvSeriesSchedule(anchorMs = 0L, episodes = sampleEpisodes, shuffle = true, seed = 42L)
        val b = LiveTvSeriesSchedule(anchorMs = 0L, episodes = sampleEpisodes, shuffle = true, seed = 42L)
        val windowA = a.programsInWindow(0L, 90 * 60_000L, "Sample Show")
        val windowB = b.programsInWindow(0L, 90 * 60_000L, "Sample Show")
        assertEquals(windowA, windowB)
        assertEquals(setOf("S01E01", "S01E02", "S01E03"), windowA.mapNotNull { it.episode }.toSet())
    }

    @Test
    fun nowNextReturnsCurrentAndFollowingProgramme() {
        val schedule = LiveTvSeriesSchedule(anchorMs = 0L, episodes = sampleEpisodes)
        val items = schedule.nowNextAt(10 * 60_000L, "Fallback")
        assertEquals(2, items.size)
        assertEquals("Sample Show", items[0].title)
        assertEquals("S01E01", items[0].episode)
        assertEquals("Pilot", items[0].description)
        assertEquals("S01E02", items[1].episode)
    }

    @Test
    fun runtimeParserHandlesCommonFormats() {
        assertEquals(90, LiveTvSeriesSchedule.parseRuntimeMinutes("1 h 30 m"))
        assertEquals(90, LiveTvSeriesSchedule.parseRuntimeMinutes("1:30"))
        assertEquals(45, LiveTvSeriesSchedule.parseRuntimeMinutes("45 min"))
        assertEquals(22, LiveTvSeriesSchedule.parseRuntimeMinutes("22"))
        assertEquals(45 * 60_000L, LiveTvSeriesSchedule.durationMsOrDefault(null, null))
        assertEquals(60 * 60_000L, LiveTvSeriesSchedule.durationMsOrDefault(60, "22 min"))
    }
}

class LiveTvSeriesPlaybackPolicyTest {
    private val ep = LiveTvSeriesEpisode(
        videoId = "tt1234567:2:5",
        season = 2,
        episode = 5,
        title = "Episode Five",
        durationMs = 45 * 60_000L,
        parentType = "series",
        parentId = "tt1234567",
        parentTitle = "Breaking Code",
    )

    @Test
    fun stallRecoveryTriesSameLinkFirstThenOtherSourcesThenGivesUp() {
        assertEquals(LiveTvSeriesPlaybackPolicy.Recovery.SAME_LINK, LiveTvSeriesPlaybackPolicy.recovery(tries = 0, refused = false))
        assertEquals(LiveTvSeriesPlaybackPolicy.Recovery.OTHER_SOURCE, LiveTvSeriesPlaybackPolicy.recovery(tries = 0, refused = true))
        assertEquals(LiveTvSeriesPlaybackPolicy.Recovery.OTHER_SOURCE, LiveTvSeriesPlaybackPolicy.recovery(tries = 1, refused = false))
        assertEquals(LiveTvSeriesPlaybackPolicy.Recovery.OTHER_SOURCE, LiveTvSeriesPlaybackPolicy.recovery(tries = 3, refused = false))
        assertEquals(LiveTvSeriesPlaybackPolicy.Recovery.GIVE_UP, LiveTvSeriesPlaybackPolicy.recovery(tries = 4, refused = false))
    }

    @Test
    fun stallLimitTightensOncePlaybackHasStartedOrReconnecting() {
        assertEquals(
            LiveTvSeriesPlaybackPolicy.STALL_MS,
            LiveTvSeriesPlaybackPolicy.stallLimit(hasPlayed = true, reconnecting = false, dataIdleMs = 6_000L, slowMs = 20_000L),
        )
        assertEquals(
            LiveTvSeriesPlaybackPolicy.RECONNECT_MS,
            LiveTvSeriesPlaybackPolicy.stallLimit(hasPlayed = false, reconnecting = true, dataIdleMs = 8_000L, slowMs = 20_000L),
        )
        assertEquals(
            20_000L,
            LiveTvSeriesPlaybackPolicy.stallLimit(hasPlayed = false, reconnecting = false, dataIdleMs = 5_000L, slowMs = 20_000L),
        )
    }

    @Test
    fun chooseLinkAvoidsFailedSourcesUntilNoneRemain() {
        val urls = listOf("a", "b", "c")
        assertEquals("b", LiveTvSeriesPlaybackPolicy.chooseLink(urls, attempt = 0, avoidUrls = setOf("a")) { it })
        assertEquals("b", LiveTvSeriesPlaybackPolicy.chooseLink(urls, attempt = 1, avoidUrls = setOf("a", "b", "c")) { it })
    }

    @Test
    fun queueNextTriggersInFinalMinuteWhenOnTime() {
        assertTrue(
            LiveTvSeriesPlaybackPolicy.queueNext(
                positionMs = 550_000L,
                durationMs = 600_000L,
                now = 1_000_000L,
                nextStartsMs = 1_050_000L,
                nextEndsMs = 1_650_000L,
            ),
        )
        assertFalse(
            LiveTvSeriesPlaybackPolicy.queueNext(
                positionMs = 500_000L,
                durationMs = 600_000L,
                now = 1_000_000L,
                nextStartsMs = 1_100_000L,
                nextEndsMs = 1_700_000L,
            ),
        )
    }

    @Test
    fun identityMatchingPrefersExactEpisodeAndRejectsConflicts() {
        val match = LiveTvSeriesStreamCandidate(
            url = "https://example.com/Breaking.Code.S02E05.1080p.mkv",
            title = "Breaking Code S02E05 1080p",
        )
        val wrongEpisode = LiveTvSeriesStreamCandidate(
            url = "https://example.com/Breaking.Code.S02E06.1080p.mkv",
            title = "Breaking Code S02E06 1080p",
        )
        val wrongShow = LiveTvSeriesStreamCandidate(
            url = "https://example.com/other.mkv",
            mediaId = "tt9999999",
            title = "Other Show S02E05",
        )
        val unknown = LiveTvSeriesStreamCandidate(url = "https://example.com/stream.m3u8", title = "1080p WEB")

        assertEquals(LiveTvSeriesPlaybackPolicy.Identity.MATCHING_EPISODE, LiveTvSeriesPlaybackPolicy.identity(ep, match))
        assertEquals(LiveTvSeriesPlaybackPolicy.Identity.CONFLICT, LiveTvSeriesPlaybackPolicy.identity(ep, wrongEpisode))
        assertEquals(LiveTvSeriesPlaybackPolicy.Identity.CONFLICT, LiveTvSeriesPlaybackPolicy.identity(ep, wrongShow))
        assertEquals(LiveTvSeriesPlaybackPolicy.Identity.UNKNOWN, LiveTvSeriesPlaybackPolicy.identity(ep, unknown))
        assertEquals(listOf(match, unknown), LiveTvSeriesPlaybackPolicy.filterAndRank(ep, listOf(wrongShow, unknown, wrongEpisode, match)))
    }
}
