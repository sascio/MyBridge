package com.nuvio.app.features.livetv.sports

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * What stays warm while a film is playing.
 *
 * The rule is "something will be said about it", not "the viewer follows it" — so the cases that
 * matter are the ones where those two differ.
 */
class LiveTvSportsPlaybackPolicyTest {

    private val now = 100 * 86_400_000L

    private fun event(id: String, leagueId: String) = SportsEvent(
        id = id,
        leagueId = leagueId,
        startMs = now,
        state = GameState.PRE,
        title = id,
    )

    @Test
    fun `nothing is kept warm when no alert is on`() {
        val settings = LiveTvSportsSettings(scoringAlerts = false, remindMyTeams = false)
        val follows = LiveTvSportsFollows(
            teams = listOf(FollowedTeam("football/nfl", "1", "Arsenal", "ARS")),
            leagues = setOf("soccer/eng.1"),
        )
        val required = LiveTvSportsPlaybackPolicy.requiredLeagues(
            settings, follows, emptyList(), emptyList(), now,
        )
        assertTrue(required.isEmpty(), "a followed team with alerts off needs nothing: $required")
    }

    @Test
    fun `a followed team brings its league and the cups it plays in`() {
        val settings = LiveTvSportsSettings(scoringAlerts = true, remindMyTeams = false)
        val follows = LiveTvSportsFollows(
            teams = listOf(FollowedTeam("soccer/eng.1", "359", "Arsenal", "ARS")),
        )
        val required = LiveTvSportsPlaybackPolicy.requiredLeagues(
            settings, follows, emptyList(), emptyList(), now,
        )
        assertTrue("soccer/eng.1" in required)
        // Its cup games are separate feeds, so following the club means following those too.
        assertTrue("soccer/eng.fa" in required, "the FA Cup should be warm: $required")
        assertTrue("soccer/uefa.champions" in required)
    }

    @Test
    fun `an old game alert no longer keeps its league warm`() {
        val settings = LiveTvSportsSettings()
        val stale = GameAlertPickJson(eventId = "e1", leagueId = "soccer/esp.1", startMs = now - 13 * 60 * 60_000L)
        val fresh = GameAlertPickJson(eventId = "e2", leagueId = "soccer/ita.1", startMs = now - 60 * 60_000L)
        val follows = LiveTvSportsFollows(alertGames = listOf(stale, fresh))

        val required = LiveTvSportsPlaybackPolicy.requiredLeagues(
            settings, follows, emptyList(), emptyList(), now,
        )
        assertFalse("soccer/esp.1" in required, "a game that started 13 hours ago is over")
        assertTrue("soccer/ita.1" in required)
    }

    @Test
    fun `a per-game alert works even with team reminders off`() {
        // The reference has this as its own line for exactly this reason.
        val settings = LiveTvSportsSettings(scoringAlerts = false, remindMyTeams = false)
        val follows = LiveTvSportsFollows(
            alertGames = listOf(GameAlertPickJson(eventId = "e3", leagueId = "basketball/nba", startMs = now)),
        )
        val required = LiveTvSportsPlaybackPolicy.requiredLeagues(
            settings, follows, emptyList(), emptyList(), now,
        )
        assertTrue("basketball/nba" in required)
    }

    @Test
    fun `pinned scores keep the pinned games' leagues warm only when they are shown`() {
        val events = listOf(event("e4", "hockey/nhl"), event("e5", "baseball/mlb"))
        val shown = LiveTvSportsSettings(showInSidebar = true, pinnedScores = true, hideScores = false)
        val on = LiveTvSportsPlaybackPolicy.requiredLeagues(
            shown, LiveTvSportsFollows(), events, listOf("e4"), now,
        )
        assertEquals(setOf("hockey/nhl"), on)

        // Scores hidden: nothing to keep current for them.
        val hidden = shown.copy(hideScores = true)
        assertTrue(
            LiveTvSportsPlaybackPolicy.requiredLeagues(hidden, LiveTvSportsFollows(), events, listOf("e4"), now).isEmpty(),
        )
        // Sidebar off: same.
        val noSidebar = shown.copy(showInSidebar = false)
        assertTrue(
            LiveTvSportsPlaybackPolicy.requiredLeagues(noSidebar, LiveTvSportsFollows(), events, listOf("e4"), now).isEmpty(),
        )
    }

    @Test
    fun `a reminder keeps its game's league warm`() {
        val reminders = listOf(SportsReminderJson(eventId = "e6", title = "Arsenal v Chelsea", startMs = now))
        val follows = LiveTvSportsFollows(reminders = reminders)
        val required = LiveTvSportsPlaybackPolicy.requiredLeagues(
            LiveTvSportsSettings(showInSidebar = false),
            follows,
            listOf(event("e6", "soccer/eng.1")),
            emptyList(),
            now,
        )
        assertTrue("soccer/eng.1" in required)
    }

    @Test
    fun `a pinned competition is kept warm only when team reminders are on`() {
        val follows = LiveTvSportsFollows(pins = listOf("racing/f1", "soccer/eng.1"))
        val on = LiveTvSportsPlaybackPolicy.requiredLeagues(
            LiveTvSportsSettings(remindMyTeams = true), follows, emptyList(), emptyList(), now,
        )
        // Formula 1 is an event kind, so it is a calendar rather than a game.
        assertTrue("racing/f1" in on)

        val off = LiveTvSportsPlaybackPolicy.requiredLeagues(
            LiveTvSportsSettings(remindMyTeams = false), follows, emptyList(), emptyList(), now,
        )
        assertFalse("racing/f1" in off)
    }

    @Test
    fun `sportsCatching lets a cancellation through`() {
        // A deferred guide search must not look like an empty result.
        assertFailsWith<LiveTvSportsMatchDeferred> {
            sportsCatching { throw LiveTvSportsMatchDeferred() }
        }
    }

    @Test
    fun `sportsCatching turns a failure into a Result`() {
        val result = sportsCatching { error("boom") }
        assertTrue(result.isFailure)
        assertEquals("boom", result.exceptionOrNull()?.message)
        assertEquals("ok", sportsCatching { "ok" }.getOrNull())
    }
}
