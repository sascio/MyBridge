package com.nuvio.app.features.livetv.sports

import com.nuvio.app.features.livetv.LiveTvChannel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveTvSportsChannelPicksTest {
    private val event = SportsEvent("game", "football/nfl", 900_000, state = GameState.PRE, title = "Game",
        broadcasts = listOf("ESPN+"), home = Side(TeamInfo("football/nfl", "1", "Club", "Club", "CLB")))
    private val channel = LiveTvChannel("playlist|channel", "Fixture channel", "https://example.test/live")

    @Test
    fun explicitGamePickCreatesARealMatchAndReportingItRemovesTheMatch() {
        val game = sportsChannelPicks(event).first { it.scope == SportsChannelScope.Game }
        val picked = LiveTvSportsSettings().withChannelPick(event, game, channel.id)
        assertEquals(channel.id, picked.channelFor(game))
        fun matched(settings: LiveTvSportsSettings) = LiveTvSportsMatcher.match(LiveTvSportsMatcher.Input(
            events = listOf(event), channels = listOf(channel), settings = settings, now = event.startMs, readGuide = false,
        )).matches[event.id].orEmpty()
        assertEquals(channel, matched(picked).single().channel)
        val rejected = picked.blockGameChannel(event.id, channel.id)
        assertTrue(matched(rejected).isEmpty())
        assertNull(rejected.channelFor(game))
        assertEquals(channel, matched(rejected.withChannelPick(event, game, channel.id)).single().channel)
    }

    @Test
    fun teamLeagueAndNetworkAssignmentsUseMatcherKeysAndCanBeClearedIndependently() {
        val candidates = sportsChannelPicks(event)
        val team = candidates.first { it.scope == SportsChannelScope.Team }
        val league = candidates.first { it.scope == SportsChannelScope.League }
        val network = candidates.first { it.scope == SportsChannelScope.Network }
        val updated = LiveTvSportsSettings().withChannelPick(event, team, "one")
            .withChannelPick(event, league, "two").withChannelPick(event, network, "three")
        assertEquals("one", updated.teamChannels[teamChannelKey(event.leagueId, "1")])
        assertEquals("two", updated.leagueChannels[event.leagueId])
        assertEquals("three", updated.networkChannels["espn plus"])
        val cleared = updated.withChannelPick(event, network, null)
        assertNull(cleared.channelFor(network))
        assertEquals("one", cleared.channelFor(team))
        assertEquals("two", cleared.channelFor(league))
        assertEquals("UK", LiveTvSportsCatalog.deviceRegion("GB"))
        assertEquals("AU", LiveTvSportsCatalog.deviceRegion("NZ"))
        assertEquals("OTHER", LiveTvSportsCatalog.deviceRegion("IN"))
    }
}
