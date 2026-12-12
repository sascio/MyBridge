package com.nuvio.app.features.player.skip

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * When the credits are followed by a scene, the skip button jumps to that scene
 * and the next-episode card only appears after it. Waiting for the card to start
 * preloading means the fetch begins while the scene is already playing, so the
 * preload has to key off the skip button's start instead.
 *
 * The rule only answers "where does the post-credits skip begin", so it can be
 * checked without a player.
 */
class PostCreditsPreloadTest {

    private fun outro(startSec: Double, endSec: Double) =
        SkipInterval(startTime = startSec, endTime = endSec, type = "outro", provider = "introdb")

    @Test
    fun theSkipStartsAtTheOutroFollowedByAnExplicitScene() {
        val intervals = listOf(
            outro(startSec = 2_400.0, endSec = 2_520.0),
            SkipInterval(
                startTime = 2_525.0,
                endTime = 2_580.0,
                type = "post-credits",
                provider = "introdb",
            ),
        )
        assertEquals(2_400_000L, PlayerNextEpisodeRules.postCreditsSkipStartMs(intervals, 2_600_000L))
    }

    @Test
    fun theSkipStartsAtTheOutroFollowedByALongTail() {
        val intervals = listOf(outro(startSec = 2_400.0, endSec = 2_520.0))
        assertEquals(2_400_000L, PlayerNextEpisodeRules.postCreditsSkipStartMs(intervals, 2_600_000L))
    }

    @Test
    fun anOutroThatEndsAtTheFileEndSkipsNowhere() {
        // No tail means no scene, so there is no post-credits jump to preload for.
        val intervals = listOf(outro(startSec = 2_400.0, endSec = 2_598.0))
        assertNull(PlayerNextEpisodeRules.postCreditsSkipStartMs(intervals, 2_600_000L))
    }

    @Test
    fun withoutCreditsIntervalsThereIsNoSkip() {
        val intervals = listOf(
            SkipInterval(startTime = 60.0, endTime = 150.0, type = "intro", provider = "introdb"),
        )
        assertNull(PlayerNextEpisodeRules.postCreditsSkipStartMs(intervals, 2_600_000L))
    }

    @Test
    fun theEarliestJumpIsTheOneThatMatters() {
        // A malformed provider can report the credits twice; the earliest is what
        // the viewer actually reaches first.
        val intervals = listOf(
            outro(startSec = 2_500.0, endSec = 2_560.0),
            outro(startSec = 2_400.0, endSec = 2_520.0),
        )
        assertEquals(2_400_000L, PlayerNextEpisodeRules.postCreditsSkipStartMs(intervals, 2_600_000L))
    }

    @Test
    fun anOutroPastTheEndOfTheFileIsNotASkipPoint() {
        // A provider timestamp beyond the duration gives no tail inside the file,
        // so it is not a post-credits jump and must not trigger a preload.
        val intervals = listOf(outro(startSec = 2_700.0, endSec = 2_760.0))
        assertNull(PlayerNextEpisodeRules.postCreditsSkipStartMs(intervals, 2_600_000L))
    }
}
