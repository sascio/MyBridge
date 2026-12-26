package com.nuvio.app.features.livetv.sports

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Score Delay, ported from the reference `SportsScoreDelay`.
 *
 * This exists to stop a goal appearing in the app before it happens on the viewer's screen. The
 * tests are written from that point of view: the score a viewer sees must never run ahead of the
 * delay, while the things that are not a result must always be current.
 */
class LiveTvSportsScoreDelayTest {

    private fun game(
        id: String = "g1",
        state: GameState = GameState.LIVE,
        startMs: Long = 0L,
        home: String? = "0",
        away: String? = "0",
        status: String? = null,
        note: String? = null,
        broadcasts: List<String> = emptyList(),
    ) = SportsEvent(
        id = id,
        leagueId = "soccer/eng.1",
        startMs = startMs,
        state = state,
        title = "Arsenal v Chelsea",
        status = status,
        home = Side(team = team("Arsenal"), score = home),
        away = Side(team = team("Chelsea"), score = away),
        note = note,
        broadcasts = broadcasts,
    )

    private fun team(name: String) = TeamInfo(
        leagueId = "soccer/eng.1",
        id = name,
        name = name,
        fullName = name,
        abbr = name.take(3).uppercase(),
    )

    private val minute = 60_000L

    @Test
    fun `off shows the newest data`() {
        val delay = LiveTvSportsScoreDelay()
        val raw = listOf(game(home = "1"))
        val out = delay.apply(raw, delayMs = 0, now = 10 * minute)
        assertEquals(raw, out)
        assertTrue(delay.shown.isEmpty(), "with the delay off nothing is held back")
        assertNull(delay.nextChangeAt.value)
    }

    @Test
    fun `a goal is held back until the delay has passed`() {
        val delay = LiveTvSportsScoreDelay()
        val start = 10 * minute

        // Kick-off, 0-0.
        delay.apply(listOf(game(home = "0", startMs = start, status = "1st")), 30_000, start)
        // A goal arrives.
        val atGoal = start + minute
        val justAfter = delay.apply(
            listOf(game(home = "1", startMs = start, status = "1st")),
            30_000,
            atGoal,
        )
        // Still 0-0 to the viewer, because the goal is only 0 seconds old.
        assertEquals("0", justAfter.single().home?.score)

        // 20 seconds later: still held.
        val held = delay.apply(listOf(game(home = "1", startMs = start, status = "1st")), 30_000, atGoal + 20_000)
        assertEquals("0", held.single().home?.score)

        // 31 seconds later: the goal shows.
        val revealed = delay.apply(
            listOf(game(home = "1", startMs = start, status = "1st")),
            30_000,
            atGoal + 31_000,
        )
        assertEquals("1", revealed.single().home?.score)
    }

    @Test
    fun `a game seen for the first time shows as it is`() {
        // A delay is not a reason to show an empty card to someone opening the app.
        val delay = LiveTvSportsScoreDelay()
        val out = delay.apply(listOf(game(home = "2", away = "1")), 60_000, 10 * minute)
        assertEquals("2", out.single().home?.score)
    }

    @Test
    fun `the channels and notes stay current while the score waits`() {
        val delay = LiveTvSportsScoreDelay()
        val start = 10 * minute
        delay.apply(listOf(game(home = "0", startMs = start, broadcasts = listOf("Sky"))), 30_000, start)
        val out = delay.apply(
            listOf(game(home = "1", startMs = start, note = "Delayed to 20:15", broadcasts = listOf("Sky", "TNT"))),
            30_000,
            start + minute,
        ).single()
        // The result waits...
        assertEquals("0", out.home?.score)
        // ...but what is on and when does not, because holding those back makes the app feel broken.
        assertEquals(listOf("Sky", "TNT"), out.broadcasts)
        assertEquals("Delayed to 20:15", out.note)
    }

    @Test
    fun `a game far from now is not tracked`() {
        val delay = LiveTvSportsScoreDelay()
        val now = 10 * 60 * minute
        // A game next week has nothing to hold back.
        val out = delay.apply(
            listOf(game(state = GameState.PRE, startMs = now + 7 * 24 * 60 * minute, home = null, away = null)),
            60_000,
            now,
        )
        assertEquals(1, out.size)
        assertTrue(delay.shown.isEmpty(), "an untracked game is not held back at all")
    }

    @Test
    fun `a cancelled game is never tracked`() {
        val delay = LiveTvSportsScoreDelay()
        val now = 10 * minute
        delay.apply(listOf(game(state = GameState.OFF, startMs = now, home = null, away = null)), 60_000, now)
        assertTrue(delay.shown.isEmpty())
    }

    @Test
    fun `a game that drops out of the feed is forgotten`() {
        val delay = LiveTvSportsScoreDelay()
        val start = 10 * minute
        delay.apply(listOf(game(id = "g1", startMs = start)), 30_000, start)
        assertTrue(delay.shown.containsKey("g1"))
        // Next refresh the feed no longer carries it.
        delay.apply(listOf(game(id = "g2", startMs = start)), 30_000, start + minute)
        assertTrue(!delay.shown.containsKey("g1"), "a game that left the feed must not keep its history")
        assertTrue(delay.shown.containsKey("g2"))
    }

    @Test
    fun `the next change time is when the held change becomes due`() {
        val delay = LiveTvSportsScoreDelay()
        val start = 10 * minute
        delay.apply(listOf(game(home = "0", startMs = start)), 30_000, start)
        val goalAt = start + minute
        delay.apply(listOf(game(home = "1", startMs = start)), 30_000, goalAt)
        assertEquals(goalAt + 30_000, delay.nextChangeAt.value)
    }

    @Test
    fun `settings labels read the way a viewer expects`() {
        assertEquals("Off", LiveTvSportsScoreDelay.label(0))
        assertEquals("15 seconds", LiveTvSportsScoreDelay.label(15))
        assertEquals("1 minute", LiveTvSportsScoreDelay.label(60))
        assertEquals("2 minutes", LiveTvSportsScoreDelay.label(120))
        assertEquals("5 minutes", LiveTvSportsScoreDelay.label(300))
        // And the choices are the reference's own set.
        assertEquals(listOf(0, 15, 30, 60, 120, 180, 300), LiveTvSportsScoreDelay.CHOICES)
    }

    // ---- the scoring plays the delayed score has reached ----

    private fun play(away: String?, home: String?) =
        ScoringPlay(clock = "10:00", teamAbbr = "ARS", text = "Goal", awayScore = away, homeScore = home)

    @Test
    fun `plays past the shown score wait`() {
        val event = game(home = "1", away = "0")
        val plays = listOf(
            play(away = "0", home = "1"), // reached
            play(away = "0", home = "2"), // not yet: the viewer still shows 1
        )
        val upTo = LiveTvSportsScoreDelay.playsUpTo(plays, event)
        assertEquals(1, upTo.size)
        assertEquals("1", upTo.single().homeScore)
    }

    @Test
    fun `a play with no score is kept when the game shows one`() {
        val event = game(home = "1", away = "0")
        val upTo = LiveTvSportsScoreDelay.playsUpTo(listOf(play(away = null, home = null)), event)
        assertEquals(1, upTo.size)
    }

    @Test
    fun `a game with no score yet shows every play it is given`() {
        // Deliberately not filtered: with no score to compare against, withholding the plays
        // would hide the game's whole history because the feed omitted one field. A play that
        // does carry scores is still compared, so nothing is shown ahead of the delay point.
        val event = game(home = null, away = null)
        assertNotNull(event.home)
        assertEquals(1, LiveTvSportsScoreDelay.playsUpTo(listOf(play("0", "1")), event).size)
    }

    @Test
    fun `a game that has not started shows no plays`() {
        val event = game(state = GameState.PRE, home = null, away = null)
        assertTrue(LiveTvSportsScoreDelay.playsUpTo(listOf(play("1", "0")), event).isEmpty())
    }

    @Test
    fun `scores are compared as numbers not text`() {
        // "10" must not be treated as less than "9" by string comparison.
        val event = game(home = "10", away = "0")
        val plays = listOf(play(away = "0", home = "9"), play(away = "0", home = "11"))
        val upTo = LiveTvSportsScoreDelay.playsUpTo(plays, event)
        assertEquals(1, upTo.size)
        assertEquals("9", upTo.single().homeScore)
    }
}
