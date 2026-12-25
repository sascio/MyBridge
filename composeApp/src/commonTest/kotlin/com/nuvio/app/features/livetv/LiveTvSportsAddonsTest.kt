package com.nuvio.app.features.livetv

import com.nuvio.app.features.livetv.sports.GameState
import com.nuvio.app.features.livetv.sports.Side
import com.nuvio.app.features.livetv.sports.SportsEvent
import com.nuvio.app.features.livetv.sports.TeamInfo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LiveTvSportsAddonsTest {
    private val catalog = LiveTvSportsAddonCatalog("https://example.invalid/manifest.json", "Fixture", "sports", "events", "Sports")
    private fun side(name: String, abbr: String, home: Boolean) =
        Side(TeamInfo("test", abbr, name, name, abbr), home = home)

    @Test
    fun parsesCatalogAndRejectsNonEvents() {
        val events = parseSportsAddonCatalog(
            """{"metas":[{"id":"event-a","name":"LIVE: City FC vs United FC","type":"sports","landscapePoster":"https://example.invalid/poster.jpg"},{"id":"bad","name":"News channel"}]}""",
            catalog,
        )
        assertEquals(1, events.size)
        assertEquals(listOf("City FC", "United FC"), events[0].teams)
        assertTrue(events[0].landscape)
        assertEquals("event-a", events[0].toPreview().id)
    }

    @Test
    fun matchesBothTeamsInEitherOrderInDedicatedSportsHub() {
        val event = SportsEvent(
            id = "game", leagueId = "test", startMs = 0L, state = GameState.LIVE,
            title = "Manchester City vs Manchester United",
            away = side("Manchester City", "MCI", false), home = side("Manchester United", "MUN", true),
        )
        val reversed = LiveTvSportsAddonEvent("Fixture", "sports", "game", "Game", null, false, listOf("Manchester United FC", "Manchester City FC"))
        val other = reversed.copy(addonName = "Other", id = "other", teams = listOf("Manchester City FC", "Liverpool"))
        assertEquals(listOf(reversed), matchSportsAddonEvents(event, listOf(other, reversed)))
        assertTrue(matchSportsAddonEvents(event.copy(away = null), listOf(reversed)).isEmpty())
    }
}
