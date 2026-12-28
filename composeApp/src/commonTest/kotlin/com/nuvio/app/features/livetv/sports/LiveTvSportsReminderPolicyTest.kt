package com.nuvio.app.features.livetv.sports

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LiveTvSportsReminderPolicyTest {
    private val future = SportsEvent("game", "nfl", 60_000, state = GameState.PRE, title = "Game")

    @Test
    fun manualRemindersSurviveMissingFeedAndUseUpdatedStartWhenItReturns() {
        val follows = LiveTvSportsFollows(reminders = listOf(SportsReminderJson("game", "Game", 40_000)))
        val settings = LiveTvSportsSettings(remindMyTeams = false)
        assertEquals(40_000L, liveTvSportsReminderEvents(emptyList(), follows, settings).single().startMs)
        assertEquals(future, liveTvSportsReminderEvents(listOf(future), follows, settings).single())
        assertTrue(liveTvSportsReminderEvents(listOf(future), follows, settings.copy(showInSidebar = false)).isEmpty())
    }

    @Test
    fun automaticRemindersNeedAPregameFeedEventWithAnExactTime() {
        val follows = LiveTvSportsFollows(leagues = setOf("nfl"), reminders = listOf(SportsReminderJson("game", "Game", 40_000)))
        val events = listOf(future, future.copy(id = "live", state = GameState.LIVE),
            future.copy(id = "date-only", hasTime = false), future.copy(id = "guide", source = EventSource.GUIDE),
            future.copy(id = "earlier", startMs = 45_000))
        assertEquals(listOf("earlier", "game"), liveTvSportsReminderEvents(events, follows, LiveTvSportsSettings()).map { it.id })
    }
}
