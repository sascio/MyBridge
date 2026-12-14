package com.nuvio.app.features.livetv.sports

import kotlin.test.Test
import kotlin.test.assertEquals

class LiveTvSportsRefreshMergeTest {
    private fun event(id: String, league: String, time: Long = 0) =
        SportsEvent(id = id, leagueId = league, startMs = time, state = GameState.PRE, title = id)

    @Test
    fun failedLeagueKeepsItsPriorEventsButSuccessfulAndRemovedLeaguesDoNot() {
        val previous = listOf(event("old-a", "a"), event("old-b", "b"), event("removed", "c"))
        val fresh = event("new-a", "a", 2)
        val merged = mergeSportsRefreshEvents(previous, listOf("a", "b"), listOf(Result.success(listOf(fresh)), Result.failure(Exception())))
        assertEquals(listOf("old-b", "new-a"), merged.map { it.id })
    }

    @Test
    fun successfullyEmptyFeedRemovesItsOldEvents() {
        assertEquals(emptyList(), mergeSportsRefreshEvents(listOf(event("old", "a")), listOf("a"), listOf(Result.success(emptyList()))))
    }
}
