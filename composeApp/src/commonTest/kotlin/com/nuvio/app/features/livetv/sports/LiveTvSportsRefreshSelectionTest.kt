package com.nuvio.app.features.livetv.sports

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LiveTvSportsRefreshSelectionTest {
    private val available = LiveTvSportsCatalog.leagues.filter { it.espnPath != null }.take(35)

    @Test
    fun followsBeyondDefaultBudgetAreAllSelected() {
        val followed = available.takeLast(30).map { it.id }.toSet()
        val selected = selectSportsRefreshLeagues(available, followed, 24)
        assertEquals(30, selected.size)
        assertEquals(followed, selected.map { it.id }.toSet())
    }

    @Test
    fun followedLeaguesTakePriorityAndRemainingSlotsKeepCatalogueOrder() {
        val followed = setOf(available.last().id)
        val selected = selectSportsRefreshLeagues(available, followed, 3)
        assertEquals(listOf(available.last().id, available[0].id, available[1].id), selected.map { it.id })
        assertTrue(selectSportsRefreshLeagues(available, emptySet(), 0).isEmpty())
    }
}
