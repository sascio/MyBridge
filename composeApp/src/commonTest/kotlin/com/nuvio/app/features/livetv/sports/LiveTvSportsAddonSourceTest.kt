package com.nuvio.app.features.livetv.sports

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveTvSportsAddonSourceTest {

    // ---- words and sport naming

    @Test
    fun `a list's words lose punctuation and become single-spaced`() {
        assertEquals("today s replays", LiveTvSportsAddonSource.words("📅 Today's Replays"))
        assertEquals("nba games", LiveTvSportsAddonSource.words("  NBA   Games!  "))
    }

    @Test
    fun `a list naming a sport names that sport`() {
        assertEquals(setOf(Sport.BASKETBALL), LiveTvSportsAddonSource.sportsNamed(" nba games "))
        assertEquals(setOf(Sport.FOOTBALL), LiveTvSportsAddonSource.sportsNamed(" premier league "))
    }

    @Test
    fun `american football is not also football`() {
        // "american football" is taken out before "football" is looked for.
        assertEquals(setOf(Sport.AMERICAN_FOOTBALL), LiveTvSportsAddonSource.sportsNamed(" american football "))
    }

    @Test
    fun `a list naming two sports names both`() {
        assertEquals(
            setOf(Sport.BASKETBALL, Sport.HOCKEY),
            LiveTvSportsAddonSource.sportsNamed(" nba and nhl "),
        )
    }

    @Test
    fun `a list naming no sport names none`() {
        assertTrue(LiveTvSportsAddonSource.sportsNamed(" live events ").isEmpty())
    }

    // ---- catalog rank

    @Test
    fun `a list naming the game's sport fits it`() {
        // "nba" is both a sport word (+4) and a league hint (-3), so the net is +1.
        assertEquals(1, LiveTvSportsAddonSource.catalogRank("nba", "NBA Games", Sport.BASKETBALL, emptyList(), null))
        // A list naming the sport only gains its four.
        assertEquals(4, LiveTvSportsAddonSource.catalogRank("bball", "Basketball Games", Sport.BASKETBALL, emptyList(), null))
    }

    @Test
    fun `a list naming another sport cannot have the game`() {
        assertEquals(-1, LiveTvSportsAddonSource.catalogRank("nhl", "NHL Games", Sport.BASKETBALL, emptyList(), null))
    }

    @Test
    fun `a list naming no sport is still usable`() {
        assertEquals(0, LiveTvSportsAddonSource.catalogRank("all", "All Sports", Sport.BASKETBALL, emptyList(), null))
    }

    @Test
    fun `a list for this game's league comes before the sport's general one`() {
        val league = LiveTvSportsAddonSource.catalogRank("epl", "Premier League", Sport.FOOTBALL, listOf("epl"), null)
        val general = LiveTvSportsAddonSource.catalogRank("football", "Football", Sport.FOOTBALL, listOf("epl"), null)
        assertTrue(league > general, "$league vs $general")
    }

    @Test
    fun `another league's list is ranked below the sport's general one`() {
        val other = LiveTvSportsAddonSource.catalogRank("seriea", "Serie A", Sport.FOOTBALL, listOf("epl"), null)
        val general = LiveTvSportsAddonSource.catalogRank("football", "Football", Sport.FOOTBALL, listOf("epl"), null)
        assertTrue(other < general, "$other vs $general")
    }

    @Test
    fun `a today list cannot have a game from yesterday`() {
        assertEquals(-1, LiveTvSportsAddonSource.catalogRank("today", "Today's Games", Sport.BASKETBALL, emptyList(), 1))
        assertTrue(LiveTvSportsAddonSource.catalogRank("today", "Today's Games", Sport.BASKETBALL, emptyList(), 0) > 0)
    }

    @Test
    fun `a yesterday list can have yesterday's game`() {
        assertTrue(LiveTvSportsAddonSource.catalogRank("yday", "Yesterday's Games", Sport.BASKETBALL, emptyList(), 1) > 0)
        assertEquals(-1, LiveTvSportsAddonSource.catalogRank("yday", "Yesterday's Games", Sport.BASKETBALL, emptyList(), 5))
    }

    @Test
    fun `a week list cannot have a game from a month ago`() {
        assertEquals(-1, LiveTvSportsAddonSource.catalogRank("week", "This Week", Sport.BASKETBALL, emptyList(), 30))
        assertTrue(LiveTvSportsAddonSource.catalogRank("week", "This Week", Sport.BASKETBALL, emptyList(), 3) > 0)
    }

    @Test
    fun `an archive list only suits an older game`() {
        assertTrue(LiveTvSportsAddonSource.catalogRank("old", "Archive", Sport.BASKETBALL, emptyList(), 5) > 0)
        assertEquals(0, LiveTvSportsAddonSource.catalogRank("old", "Archive", Sport.BASKETBALL, emptyList(), 0))
    }

    @Test
    fun `with no time to judge by, a dated list is neither refused nor preferred`() {
        // With no day to compare against, "today" neither adds nor refuses: a today list ranks
        // the same as any other undated list that names the sport.
        assertEquals(
            LiveTvSportsAddonSource.catalogRank("x", "Today's Basketball", Sport.BASKETBALL, emptyList(), null),
            LiveTvSportsAddonSource.catalogRank("x", "Basketball", Sport.BASKETBALL, emptyList(), null),
        )
        assertEquals(0, LiveTvSportsAddonSource.catalogRank("today", "Today's Games", Sport.BASKETBALL, emptyList(), null))
        // With a day, "today" does refuse a game from yesterday.
        assertEquals(-1, LiveTvSportsAddonSource.catalogRank("today", "Today's Games", Sport.BASKETBALL, emptyList(), 1))
    }

    // ---- genre

    @Test
    fun `a list needing a genre gets the sport's own word`() {
        assertEquals(
            "Football",
            LiveTvSportsAddonSource.pickGenre(listOf("News", "Football", "Basketball"), Sport.FOOTBALL),
        )
    }

    @Test
    fun `a genre from another sport is not picked`() {
        assertNull(LiveTvSportsAddonSource.pickGenre(listOf("News", "Basketball"), Sport.FOOTBALL))
    }

    @Test
    fun `a sport with no genre words asks for none`() {
        assertNull(LiveTvSportsAddonSource.pickGenre(listOf("Anything"), Sport.SNOOKER))
    }

    // ---- live words

    @Test
    fun `a live list is recognised by its words`() {
        assertTrue(LiveTvSportsAddonSource.isLiveWords("Live Events"))
        assertTrue(LiveTvSportsAddonSource.isLiveWords("Today's Games"))
    }

    @Test
    fun `a replay list is not a live list`() {
        assertTrue(!LiveTvSportsAddonSource.isLiveWords("Replays"))
    }

    // ---- time parsing

    @Test
    fun `a stamped time in UTC is read as UTC`() {
        // 2026-11-06T01:15Z
        val expected = 1793927700000L
        assertEquals(expected, LiveTvSportsAddonSource.parseTime(listOf("06 Nov 2026 · 01:15 UTC")))
    }

    @Test
    fun `a stamped time in a named zone is converted`() {
        val utc = LiveTvSportsAddonSource.parseTime(listOf("06 Nov 2026 · 01:15 UTC"))!!
        val est = LiveTvSportsAddonSource.parseTime(listOf("06 Nov 2026 · 01:15 EST"))!!
        // EST is five hours behind UTC, so 01:15 EST is 06:15 UTC.
        assertEquals(utc + 5 * 3_600_000L, est)
    }

    @Test
    fun `an iso date with a time is read as UTC`() {
        assertEquals(
            LiveTvSportsAddonSource.parseTime(listOf("06 Nov 2026 · 01:15 UTC")),
            LiveTvSportsAddonSource.parseTime(listOf("2026-11-06T01:15")),
        )
    }

    @Test
    fun `a zone we cannot be sure of is refused`() {
        assertNull(LiveTvSportsAddonSource.zonedToUtc(2026, 10, 6, 1, 15, "IST"))
        assertNull(LiveTvSportsAddonSource.zonedToUtc(2026, 10, 6, 1, 15, "America/New_York"))
    }

    @Test
    fun `a time in no recognisable form is not a time`() {
        assertNull(LiveTvSportsAddonSource.parseTime(listOf("Replay (Nov 8, 2026)")))
        assertNull(LiveTvSportsAddonSource.parseTime(emptyList()))
    }

    @Test
    fun `a date with no time is noon UTC that day`() {
        val noon = LiveTvSportsAddonSource.parseDay(listOf("Replay (Nov 8, 2026)"))!!
        val nine = LiveTvSportsAddonSource.parseTime(listOf("2026-11-08T09:00"))!!
        assertEquals(nine + 3 * 3_600_000L, noon)
    }

    @Test
    fun `a day-first date reads the same as a month-first one`() {
        assertEquals(
            LiveTvSportsAddonSource.parseDay(listOf("Nov 8, 2026")),
            LiveTvSportsAddonSource.parseDay(listOf("8 Nov 2026")),
        )
    }

    @Test
    fun `an iso date with no time is that day at noon`() {
        assertEquals(
            LiveTvSportsAddonSource.parseDay(listOf("Nov 8, 2026")),
            LiveTvSportsAddonSource.parseDay(listOf("2026-11-08")),
        )
    }

    @Test
    fun `a date that is not a date is not a day`() {
        assertNull(LiveTvSportsAddonSource.parseDay(listOf("no date here")))
    }

    // ---- game score

    private val home = TeamInfo("soccer/eng.1", "359", "Arsenal", "Arsenal FC", "ARS")
    private val away = TeamInfo("soccer/eng.1", "368", "Everton", "Everton", "EVE")
    private val nowMs = 1_700_000_000_000L

    private fun game(startMs: Long = nowMs, hasTime: Boolean = true) = SportsEvent(
        id = "e1",
        leagueId = "soccer/eng.1",
        startMs = startMs,
        hasTime = hasTime,
        state = GameState.PRE,
        title = "Arsenal v Everton",
        home = Side(home, home = true),
        away = Side(away),
    )

    private fun normalised(raw: String) = LiveTvSportsCatalog.norm(raw) + " "

    @Test
    fun `an add-on game with both teams and the right time fits`() {
        val score = LiveTvSportsAddonSource.gameScore(
            game(),
            normalised("Arsenal vs Everton"),
            timeMs = nowMs + 600_000L,
            dayOnly = false,
            replay = false,
            nowMs = nowMs,
        )
        assertEquals(100, score)
    }

    @Test
    fun `the teams in the other order still fit`() {
        val score = LiveTvSportsAddonSource.gameScore(
            game(),
            normalised("Everton vs Arsenal"),
            timeMs = nowMs,
            dayOnly = false,
            replay = false,
            nowMs = nowMs,
        )
        assertEquals(100, score)
    }

    @Test
    fun `a different game does not fit`() {
        val score = LiveTvSportsAddonSource.gameScore(
            game(),
            normalised("Liverpool vs Chelsea"),
            timeMs = nowMs,
            dayOnly = false,
            replay = false,
            nowMs = nowMs,
        )
        assertEquals(0, score)
    }

    @Test
    fun `a game six hours off does not fit a live game`() {
        val score = LiveTvSportsAddonSource.gameScore(
            game(),
            normalised("Arsenal vs Everton"),
            timeMs = nowMs + 6 * 3_600_000L,
            dayOnly = false,
            replay = false,
            nowMs = nowMs,
        )
        assertEquals(0, score)
    }

    @Test
    fun `a replay two days later still fits the same game`() {
        val score = LiveTvSportsAddonSource.gameScore(
            game(),
            normalised("Arsenal vs Everton"),
            timeMs = null,
            dayOnly = false,
            replay = true,
            nowMs = nowMs + 2 * 24 * 3_600_000L,
        )
        assertEquals(60, score)
    }

    @Test
    fun `a live game with no time on one side only fits around now`() {
        // 30 hours since start: beyond the 20-hour live window.
        assertEquals(
            0,
            LiveTvSportsAddonSource.gameScore(
                game(),
                normalised("Arsenal vs Everton"),
                timeMs = null,
                dayOnly = false,
                replay = false,
                nowMs = nowMs + 30 * 3_600_000L,
            ),
        )
    }

    @Test
    fun `a date-only listing gets a day either side`() {
        assertEquals(
            100,
            LiveTvSportsAddonSource.gameScore(
                game(),
                normalised("Arsenal vs Everton"),
                timeMs = nowMs + 20 * 3_600_000L,
                dayOnly = true,
                replay = false,
                nowMs = nowMs,
            ),
        )
    }

    @Test
    fun `a game with a nicknamed side still fits`() {
        // "Leeds" is Leeds United: the short form inside the full name.
        val team = TeamInfo("soccer/eng.1", "1", "Leeds", "Leeds United", "LEE")
        val event = game().copy(
            home = Side(team, home = true),
            away = Side(TeamInfo("soccer/eng.1", "2", "Bristol", "Bristol City", "BRI")),
        )
        assertEquals(
            100,
            LiveTvSportsAddonSource.gameScore(
                event,
                normalised("Leeds vs Bristol"),
                timeMs = nowMs,
                dayOnly = false,
                replay = false,
                nowMs = nowMs,
            ),
        )
    }

    @Test
    fun `a one-word event fits when most of its words are there`() {
        val event = SportsEvent(
            id = "e2",
            leagueId = "racing/f1",
            startMs = nowMs,
            state = GameState.PRE,
            title = "Abu Dhabi Grand Prix",
        )
        assertNotNull(
            LiveTvSportsAddonSource.gameScore(
                event,
                normalised("F1 Abu Dhabi Grand Prix"),
                timeMs = nowMs,
                dayOnly = false,
                replay = false,
                nowMs = nowMs,
            ).takeIf { it > 0 },
        )
    }

    @Test
    fun `a one-word event with only one word in common does not fit`() {
        val event = SportsEvent(
            id = "e2",
            leagueId = "racing/f1",
            startMs = nowMs,
            state = GameState.PRE,
            title = "Abu Dhabi Grand Prix",
        )
        assertEquals(
            0,
            LiveTvSportsAddonSource.gameScore(
                event,
                normalised("Grand Something"),
                timeMs = nowMs,
                dayOnly = false,
                replay = false,
                nowMs = nowMs,
            ),
        )
    }

    @Test
    fun `an event with a too-short title never fits`() {
        val event = SportsEvent(id = "e3", leagueId = "racing/f1", startMs = nowMs, state = GameState.PRE, title = "F1")
        assertEquals(
            0,
            LiveTvSportsAddonSource.gameScore(event, normalised("F1"), nowMs, false, false, nowMs),
        )
    }
}
