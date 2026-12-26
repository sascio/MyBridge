package com.nuvio.app.features.livetv.sports

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Who a game belongs to, ported from the reference `SportsUi.isMine`.
 *
 * One predicate decides what appears under My Teams and which leagues the repository keeps
 * refreshed. Getting it too narrow hides a viewer's own team; too wide, and My Teams fills with
 * every game in the world.
 */
class LiveTvSportsMineTest {

    private fun team(name: String, leagueId: String = "soccer/eng.1") =
        TeamInfo(leagueId = leagueId, id = name, name = name, fullName = name, abbr = name.take(3))

    private fun game(
        leagueId: String = "soccer/eng.1",
        home: String = "Arsenal",
        away: String = "Chelsea",
        word: String? = null,
        id: String = "g1",
        endMs: Long? = null,
    ) = SportsEvent(
        id = id,
        leagueId = leagueId,
        startMs = 1_000L,
        state = GameState.PRE,
        title = "$home v $away",
        home = Side(team = team(home, leagueId)),
        away = Side(team = team(away, leagueId)),
        word = word,
        endMs = endMs,
    )

    private fun follows(
        teams: List<FollowedTeam> = emptyList(),
        leagues: Set<String> = emptySet(),
        pins: List<String> = emptyList(),
        words: List<String> = emptyList(),
        reminders: List<SportsReminderJson> = emptyList(),
    ) = LiveTvSportsFollows(
        teams = teams,
        leagues = leagues,
        pins = pins,
        words = words,
        reminders = reminders,
    )

    @Test
    fun `a followed league makes every game its own`() {
        assertTrue(isMine(game(), follows(leagues = setOf("soccer/eng.1"))))
    }

    @Test
    fun `a followed team makes its games its own`() {
        val arsenal = FollowedTeam("soccer/eng.1", "Arsenal", "Arsenal", "ARS")
        assertTrue(isMine(game(), follows(teams = listOf(arsenal))))
        // A game with neither side followed is not: the default game has Arsenal at home, so both
        // sides have to change for this to say anything.
        assertFalse(isMine(game(home = "Chelsea", away = "Tottenham"), follows(teams = listOf(arsenal))))
        // Following a club covers its away games too, which is the point of the predicate.
        assertTrue(isMine(game(home = "Tottenham", away = "Arsenal"), follows(teams = listOf(arsenal))))
    }

    @Test
    fun `a followed name makes a matched game its own`() {
        assertTrue(isMine(game(word = "littler"), follows(words = listOf("Littler"))))
    }

    @Test
    fun `a reminder makes its game its own even with nothing followed`() {
        // This is deliberate: a viewer who set one reminder cares about that game.
        assertTrue(isMine(game(id = "g1"), follows(reminders = listOf(SportsReminderJson("g1", "A game", 1_000L)))))
    }

    @Test
    fun `a followed event sport fills my teams with its events`() {
        // There is no team to pick for a race or a fight card, so a followed league has to count.
        val race = game(leagueId = "racing/f1", home = "Bahrain", away = "Bahrain")
        assertTrue(isMine(race, follows(pins = listOf("racing/f1"))))
    }

    @Test
    fun `a pinned team league does not make every game its own`() {
        // Pinning the NFL to the top bar is not the same as following it: it should not put
        // every NFL game under My Teams.
        assertFalse(isMine(game(leagueId = "football/nfl", home = "Packers", away = "Bears"), follows(pins = listOf("football/nfl"))))
    }

    @Test
    fun `an unrelated game is not mine`() {
        assertFalse(isMine(game(), follows(leagues = setOf("football/nfl"))))
    }

    // ---- when a game ends ----

    @Test
    fun `a game's end uses the feed's own end when it has one`() {
        val event = game(endMs = 5_000L)
        assertEquals(5_000L, endOf(event))
    }

    @Test
    fun `a multiday event ignores its end for the card`() {
        // A tournament's end is the start of its last day, which is not when the card's progress
        // should stop; the league's length is used instead.
        val event = game(endMs = 5_000L).copy(hasTime = false)
        val league = LiveTvSportsCatalog.league("soccer/eng.1")!!
        assertEquals(1_000L + league.minutes * 60_000L, endOf(event))
    }

    @Test
    fun `a game with no end uses its league's length`() {
        val event = game()
        val league = LiveTvSportsCatalog.league("soccer/eng.1")!!
        assertEquals(1_000L + league.minutes * 60_000L, endOf(event))
    }

    @Test
    fun `an unknown league falls back to two hours`() {
        val event = game(leagueId = "not/a/league")
        assertEquals(1_000L + 120 * 60_000L, endOf(event))
    }
}
