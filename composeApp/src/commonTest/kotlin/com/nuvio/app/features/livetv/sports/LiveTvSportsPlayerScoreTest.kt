package com.nuvio.app.features.livetv.sports

import com.nuvio.app.features.livetv.LiveTvChannel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LiveTvSportsPlayerScoreTest {
    private val channel = LiveTvChannel("network", "Network", "https://example.test/live")
    private val other = channel.copy(id = "other")
    private val game = SportsEvent("game", "nba", 1L, state = GameState.LIVE, title = "Game",
        away = Side(TeamInfo("nba", "a", "Away", "Away", "AWY"), score = "12"),
        home = Side(TeamInfo("nba", "b", "Home", "Home", "HME"), score = "16"))
    private val competingGame = game.copy(id = "another")
    private fun match(score: Int, channel: LiveTvChannel = this.channel, catchup: Boolean = false) =
        listOf(LiveTvSportsMatcher.Match(channel, score, "Fixture", catchup = catchup))

    @Test
    fun unclearNetworkMatchesDoNotReplaceTheScoreFromASureMatch() {
        val events = listOf(game, competingGame)
        assertNull(liveTvSportsPlayerEvent(channel.id, events, mapOf(game.id to match(60), competingGame.id to match(58))))
        assertEquals(game, liveTvSportsPlayerEvent(channel.id, events, mapOf(game.id to match(100), competingGame.id to match(58))))
        assertNull(liveTvSportsPlayerEvent(channel.id, events, mapOf(game.id to match(100), competingGame.id to match(100))))
    }

    @Test
    fun scoreRequiresTheCurrentChannelAndAnActiveGameWithScores() {
        assertEquals(game, liveTvSportsPlayerEvent(channel.id, listOf(game), mapOf(game.id to match(52))))
        assertNull(liveTvSportsPlayerEvent(channel.id, listOf(game), mapOf(game.id to match(90, other))))
        assertNull(liveTvSportsPlayerEvent(channel.id, listOf(game), mapOf(game.id to match(90, catchup = true))))
        assertNull(liveTvSportsPlayerEvent(channel.id, listOf(game.copy(state = GameState.POST)), mapOf(game.id to match(90))))
        assertNull(liveTvSportsPlayerEvent(channel.id, listOf(game.copy(home = null)), mapOf(game.id to match(90))))
    }
}
