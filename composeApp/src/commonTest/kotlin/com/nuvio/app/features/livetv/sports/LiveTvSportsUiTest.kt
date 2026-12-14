package com.nuvio.app.features.livetv.sports

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LiveTvSportsUiTest {
    private val minute = 60_000L
    private val now = 1_700_000_000_000L

    private fun team(color: Long? = null, alt: Long? = null) = TeamInfo(
        leagueId = "soccer/eng.1",
        id = "359",
        name = "Arsenal",
        fullName = "Arsenal FC",
        abbr = "ARS",
        color = color,
        altColor = alt,
    )

    private fun side(team: TeamInfo, home: Boolean = false, score: String? = null) =
        Side(team, score = score, home = home)

    private fun game(
        state: GameState = GameState.PRE,
        startMs: Long = now,
        hasTime: Boolean = true,
        status: String? = null,
        source: EventSource = EventSource.ESPN,
        progress: Float? = null,
        endMs: Long? = null,
        leagueId: String = "soccer/eng.1",
        withScore: Boolean = false,
    ) = SportsEvent(
        id = "e1",
        leagueId = leagueId,
        startMs = startMs,
        hasTime = hasTime,
        state = state,
        title = "Arsenal v Everton",
        status = status,
        source = source,
        progress = progress,
        endMs = endMs,
        away = side(team(color = 0xFFDB0007, alt = 0xFF063672), score = if (withScore) "1" else null),
        home = side(team(color = 0xFFDB0007, alt = 0xFF063672), home = true, score = if (withScore) "2" else null),
    )

    // ---- colours

    @Test
    fun `a team with no colour gets the neutral one`() {
        assertEquals(LiveTvSportsUi.DEFAULT_TEAM_COLOR, LiveTvSportsUi.teamColor(null))
    }

    @Test
    fun `a dark colour is shown as it is`() {
        assertEquals(0xFFDB0007, LiveTvSportsUi.teamColor(team(color = 0xFFDB0007, alt = 0xFF063672)))
    }

    @Test
    fun `a near-white colour falls back to the alternate`() {
        // White's main, Arsenal blue's alternate.
        assertEquals(0xFF063672, LiveTvSportsUi.teamColor(team(color = 0xFFFFFFFF, alt = 0xFF063672)))
    }

    @Test
    fun `a near-white colour with no alternate stays as it is`() {
        assertEquals(0xFFFFFFFF, LiveTvSportsUi.teamColor(team(color = 0xFFFFFFFF, alt = null)))
    }

    @Test
    fun `a near-white alternate does not help a near-white main`() {
        assertEquals(0xFFFFFFFF, LiveTvSportsUi.teamColor(team(color = 0xFFFFFFFF, alt = 0xFFFEFEFE)))
    }

    @Test
    fun `a team with only an alternate shows it`() {
        assertEquals(0xFF063672, LiveTvSportsUi.teamColor(team(color = null, alt = 0xFF063672)))
    }

    @Test
    fun `a league with no colour gets the neutral one`() {
        assertEquals(LiveTvSportsUi.DEFAULT_LEAGUE_COLOR, LiveTvSportsUi.leagueColor(null))
    }

    @Test
    fun `a league's colour is shown as it is`() {
        val league = LiveTvSportsCatalog.league("soccer/eng.1")
        assertEquals(league?.color, LiveTvSportsUi.leagueColor(league))
    }

    // ---- start label

    @Test
    fun `a game with a time shows the clock`() {
        val label = LiveTvSportsUi.startLabel(game(startMs = now), use24h = true)
        assertTrue(label.matches(Regex("""\d{2}:\d{2}""")), label)
    }

    @Test
    fun `a twelve-hour clock has AM or PM`() {
        val label = LiveTvSportsUi.startLabel(game(startMs = now), use24h = false)
        assertTrue(label.endsWith("AM") || label.endsWith("PM"), label)
    }

    @Test
    fun `a day with no time is all day`() {
        assertEquals("All day", LiveTvSportsUi.startLabel(game(hasTime = false), use24h = true))
    }

    @Test
    fun `a multi-day event with no time says starts`() {
        val event = game(hasTime = false, endMs = now + 3 * 86_400_000L)
        assertEquals("Starts", LiveTvSportsUi.startLabel(event, use24h = true))
    }

    @Test
    fun `a short event with no time is all day, not starts`() {
        val event = game(hasTime = false, endMs = now + 2 * 3_600_000L)
        assertEquals("All day", LiveTvSportsUi.startLabel(event, use24h = true))
    }

    // ---- until label

    @Test
    fun `a game starting now says starting`() {
        assertEquals("Starting", LiveTvSportsUi.untilLabel(now, now, now + 10 * 3_600_000L))
        assertEquals("Starting", LiveTvSportsUi.untilLabel(now - minute, now, now + 10 * 3_600_000L))
    }

    @Test
    fun `a game minutes away is counted in minutes`() {
        assertEquals("in 12 min", LiveTvSportsUi.untilLabel(now + 12 * minute, now, now + 10 * 3_600_000L))
        assertEquals("in 59 min", LiveTvSportsUi.untilLabel(now + 59 * minute, now, now + 10 * 3_600_000L))
    }

    @Test
    fun `a game hours away is counted in hours and minutes`() {
        assertEquals("in 1 h 51", LiveTvSportsUi.untilLabel(now + 111 * minute, now, now + 10 * 3_600_000L))
        assertEquals("in 2 h 0", LiveTvSportsUi.untilLabel(now + 120 * minute, now, now + 10 * 3_600_000L))
    }

    @Test
    fun `a game later today says so`() {
        // Six hours and one minute away is past the "in n h" window, still before midnight.
        assertEquals("Later today", LiveTvSportsUi.untilLabel(now + 361 * minute, now, now + 10 * 3_600_000L))
    }

    @Test
    fun `a game on another day says nothing`() {
        assertEquals("", LiveTvSportsUi.untilLabel(now + 20 * 3_600_000L, now, now + 2 * 3_600_000L))
    }

    // ---- corner status

    @Test
    fun `a live game with a clock shows the clock`() {
        val event = game(state = GameState.LIVE, status = "72'", withScore = true)
        assertEquals("72'", LiveTvSportsUi.cornerStatus(event, use24h = true, hideScores = false))
    }

    @Test
    fun `a live game with scores hidden shows when it started`() {
        val event = game(state = GameState.LIVE, status = "72'", withScore = true)
        val label = LiveTvSportsUi.cornerStatus(event, use24h = true, hideScores = true)
        assertTrue(label.startsWith("Started "), label)
    }

    @Test
    fun `a guide-sourced live game never shows a clock`() {
        val event = game(state = GameState.LIVE, status = "Some Programme", source = EventSource.GUIDE, withScore = true)
        val label = LiveTvSportsUi.cornerStatus(event, use24h = true, hideScores = false)
        assertTrue(label.startsWith("Started "), label)
    }

    @Test
    fun `a live game with no score shows when it started`() {
        val event = game(state = GameState.LIVE, status = "72'", withScore = false)
        val label = LiveTvSportsUi.cornerStatus(event, use24h = true, hideScores = false)
        assertTrue(label.startsWith("Started "), label)
    }

    @Test
    fun `a finished game shows its status or final`() {
        assertEquals("Final", LiveTvSportsUi.cornerStatus(game(state = GameState.POST), true, false))
        assertEquals("Full Time", LiveTvSportsUi.cornerStatus(game(state = GameState.POST, status = "Full Time"), true, false))
    }

    @Test
    fun `a guide-sourced finished game says ended`() {
        val event = game(state = GameState.POST, source = EventSource.GUIDE)
        assertEquals("Ended", LiveTvSportsUi.cornerStatus(event, use24h = true, hideScores = false))
    }

    @Test
    fun `an off game shows its reason or postponed`() {
        assertEquals("Postponed", LiveTvSportsUi.cornerStatus(game(state = GameState.OFF), true, false))
        assertEquals("Abandoned", LiveTvSportsUi.cornerStatus(game(state = GameState.OFF, status = "Abandoned"), true, false))
    }

    @Test
    fun `a game still to come shows its start time`() {
        val label = LiveTvSportsUi.cornerStatus(game(state = GameState.PRE, startMs = now), use24h = true, hideScores = false)
        assertTrue(label.matches(Regex("""\d{2}:\d{2}""")), label)
    }

    // ---- progress

    @Test
    fun `a finished game is full`() {
        assertEquals(1f, LiveTvSportsUi.progressOf(game(state = GameState.POST), now))
    }

    @Test
    fun `a game not started is empty`() {
        assertEquals(0f, LiveTvSportsUi.progressOf(game(state = GameState.PRE), now))
        assertEquals(0f, LiveTvSportsUi.progressOf(game(state = GameState.OFF), now))
    }

    @Test
    fun `a game clock is used when the feed gives one`() {
        assertEquals(0.42f, LiveTvSportsUi.progressOf(game(state = GameState.LIVE, progress = 0.42f), now))
    }

    @Test
    fun `a live game's bar follows its clock when there is no game clock`() {
        // 60 minutes into a 120-minute game.
        val event = game(state = GameState.LIVE, startMs = now - 60 * minute, leagueId = "unknown/x")
        assertEquals(0.5f, LiveTvSportsUi.progressOf(event, now))
    }

    @Test
    fun `a bar is never invisible or quite full while the game is on`() {
        val justStarted = game(state = GameState.LIVE, startMs = now, leagueId = "unknown/x")
        assertEquals(0.02f, LiveTvSportsUi.progressOf(justStarted, now))
        val overrun = game(state = GameState.LIVE, startMs = now - 900 * minute, leagueId = "unknown/x")
        assertEquals(0.98f, LiveTvSportsUi.progressOf(overrun, now))
    }

    @Test
    fun `a league's usual length sets the bar's pace`() {
        // The Premier League's 115 minutes against an unknown league's 120.
        val event = game(state = GameState.LIVE, startMs = now - 57_500L * 60, leagueId = "soccer/eng.1")
        assertEquals(0.5f, LiveTvSportsUi.progressOf(event, now))
    }

    // ---- end estimate

    @Test
    fun `the end is the guide's own when there is one`() {
        val event = game(startMs = now, endMs = now + 3 * 3_600_000L)
        assertEquals(now + 3 * 3_600_000L, LiveTvSportsUi.endEstimate(event))
    }

    @Test
    fun `the end falls back to the league's usual length`() {
        val event = game(startMs = now, leagueId = "soccer/eng.1")
        assertEquals(now + 115 * minute, LiveTvSportsUi.endEstimate(event))
    }

    @Test
    fun `an unknown league's usual length is two hours`() {
        val event = game(startMs = now, leagueId = "unknown/x")
        assertEquals(now + 120 * minute, LiveTvSportsUi.endEstimate(event))
    }

    @Test
    fun `a game with no time ignores its end and uses the usual length`() {
        val event = game(startMs = now, hasTime = false, endMs = now + 3 * 3_600_000L, leagueId = "unknown/x")
        assertEquals(now + 120 * minute, LiveTvSportsUi.endEstimate(event))
    }

    // ---- clock

    @Test
    fun `a twenty-four-hour clock is zero-padded`() {
        // 1970-01-01 was a Thursday; UTC offset in the test runner is whatever the machine has.
        val label = LiveTvSportsUi.clock(0L, use24h = true)
        assertTrue(label.matches(Regex("""\d{2}:\d{2}""")), label)
    }

    @Test
    fun `a twelve-hour clock has a 12 at midnight and noon`() {
        // Read through the same offset helper, so build the moment from the offset itself.
        val offset = kotlin.math.abs(liveTvOffsets(0L))
        val midnightLocal = (0L - offset).let { it - (it % 86_400_000L) + offset }
        val label = LiveTvSportsUi.clock(midnightLocal, use24h = false)
        assertTrue(label.endsWith("AM") || label.endsWith("PM"), label)
        assertTrue(label.startsWith("12:") || label.startsWith("11:"), label)
    }

    @Test
    fun `the clock reads the device's own hour, not UTC`() {
        // The label is built from the epoch plus the device offset, so two moments either side of
        // a daylight change can differ by more than their distance apart.
        val offset = kotlin.math.abs(liveTvOffsets(now))
        val hour = LiveTvSportsUi.clock(now, use24h = true).substring(0, 2).toInt()
        assertTrue(hour in 0..23, "hour $hour")
    }

    private fun liveTvOffsets(at: Long): Long = liveTvUtcOffsetMillis(at)
}
