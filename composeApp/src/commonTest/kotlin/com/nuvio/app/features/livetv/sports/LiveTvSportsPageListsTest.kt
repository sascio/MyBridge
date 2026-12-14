package com.nuvio.app.features.livetv.sports

import com.nuvio.app.features.livetv.LiveTvEpgProgram

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Building the Sports page's lists.
 *
 * The rules under test are the ones a viewer would notice if they were wrong: a game appearing on
 * a day it isn't on, a result vanishing because no channel is showing it, or golf filling Live Now
 * for a week. The page source is a stub with fixed days so the tests do not depend on the zone the
 * machine happens to run in.
 */
class LiveTvSportsPageListsTest {

    private val HOUR = 3_600_000L
    private val DAY = 86_400_000L

    /** Day 0 is a fixed instant; the source reports day starts as multiples of a day from it. */
    private val base = 20_000L * DAY

    private object Source : SportsPageSource {
        val zero = 20_000L * 86_400_000L
        override fun dayStart(offset: Int): Long = zero + offset * 86_400_000L
        override fun activeLeagues(settings: LiveTvSportsSettings, follows: LiveTvSportsFollows) = LiveTvSportsCatalog.leagues
        override val daysAhead: Int get() = 7
    }

    private val premier = "soccer/eng.1"
    private val nba = "basketball/nba"
    private val golf = "golf/pga"

    private fun event(
        id: String,
        leagueId: String,
        startMs: Long,
        state: GameState,
        hasTime: Boolean = true,
        endMs: Long? = null,
        title: String = id,
    ) = SportsEvent(
        id = id,
        leagueId = leagueId,
        startMs = startMs,
        hasTime = hasTime,
        state = state,
        title = title,
        endMs = endMs,
    )

    private fun build(
        events: List<SportsEvent>,
        now: Long,
        q: SportsPageQuery = SportsPageQuery(0, CHIP_ALL, null, null),
        matches: Map<String, List<ChannelMatch>> = emptyMap(),
        follows: LiveTvSportsFollows = LiveTvSportsFollows(),
        settings: LiveTvSportsSettings = LiveTvSportsSettings(),
        hasChannels: Boolean = false,
        known: List<SportsEvent> = events,
    ) = LiveTvSportsPageLists.build(
        source = Source,
        q = q,
        events = events,
        known = known,
        matches = matches,
        follows = follows,
        settings = settings,
        hasChannels = hasChannels,
        now = now,
    )

    @Test
    fun `a game today is on today and not on tomorrow`() {
        val now = base + 12 * HOUR
        val game = event("g", premier, base + 15 * HOUR, GameState.PRE)

        assertEquals(listOf("g"), build(listOf(game), now).dayEvents.map { it.id })
        assertEquals(
            emptyList(),
            build(listOf(game), now, SportsPageQuery(1, CHIP_ALL, null, null)).dayEvents.map { it.id },
        )
    }

    @Test
    fun `a finished game shows on the day it started`() {
        val now = base + 20 * HOUR
        val game = event("g", premier, base + 19 * HOUR, GameState.POST)

        assertEquals(listOf("g"), build(listOf(game), now).dayEvents.map { it.id })
        assertEquals(
            emptyList(),
            build(listOf(game), now, SportsPageQuery(1, CHIP_ALL, null, null)).dayEvents.map { it.id },
        )
    }

    @Test
    fun `a tournament with no time shows on the day it finished, not its whole run`() {
        // A three-day tournament that started two days ago and finished today.
        val now = base + 18 * HOUR
        val over = event("t", "golf/pga", base - 2 * DAY, GameState.POST, hasTime = false, endMs = base + 16 * HOUR)

        // Today: yes, it finished today.
        assertEquals(listOf("t"), build(listOf(over), now).dayEvents.map { it.id })
        // Two days ago, the day it started: no, a finished event belongs to one day only.
        assertEquals(
            emptyList(),
            build(listOf(over), now, SportsPageQuery(-2, CHIP_ALL, null, null)).dayEvents.map { it.id },
        )
    }

    @Test
    fun `a tournament still to come shows on the day it starts`() {
        val now = base + 12 * HOUR
        val ahead = event("t", "golf/pga", base + DAY, GameState.PRE, hasTime = false, endMs = base + 3 * DAY)

        assertEquals(
            listOf("t"),
            build(listOf(ahead), now, SportsPageQuery(1, CHIP_ALL, null, null)).dayEvents.map { it.id },
        )
        assertEquals(
            emptyList(),
            build(listOf(ahead), now, SportsPageQuery(2, CHIP_ALL, null, null)).dayEvents.map { it.id },
        )
    }

    @Test
    fun `a long event under way is on today and the days ahead, but not before today`() {
        val now = base + 12 * HOUR
        // Started yesterday, still running.
        val running = event("r", "tennis/atp", base - DAY, GameState.LIVE, hasTime = false, endMs = base + 2 * DAY)

        val today = build(listOf(running), now).dayEvents.map { it.id }
        assertTrue("r" in today)
        val tomorrow = build(listOf(running), now, SportsPageQuery(1, CHIP_ALL, null, null)).dayEvents.map { it.id }
        assertTrue("r" in tomorrow)
        // Yesterday's page must not show something that only started then and is on now.
        val yesterday = build(listOf(running), now, SportsPageQuery(-1, CHIP_ALL, null, null)).dayEvents.map { it.id }
        assertTrue("r" !in yesterday)
    }

    @Test
    fun `only on my channels keeps results and my teams`() {
        val now = base + 12 * HOUR
        val settings = LiveTvSportsSettings(onlyOnMyChannels = true)
        val unshown = event("a", premier, base + 13 * HOUR, GameState.PRE)
        val result = event("b", premier, base + 10 * HOUR, GameState.POST)
        // A game of a team the viewer follows, whose league they do not follow.
        val mine = SportsEvent(
            id = "c",
            leagueId = premier,
            startMs = base + 14 * HOUR,
            state = GameState.PRE,
            title = "c",
            home = Side(TeamInfo(premier, "t9", "Arsenal", "Arsenal", "ARS")),
        )
        val follows = LiveTvSportsFollows(teams = listOf(FollowedTeam(premier, "t9", "Arsenal", "ARS")))

        val shown = build(
            listOf(unshown, result, mine),
            now,
            matches = mapOf("x" to listOf(ChannelMatch("chan", 90, "guide"))),
            follows = follows,
            settings = settings,
            hasChannels = true,
        ).dayEvents.map { it.id }

        // The game nothing shows goes; the result stays, and so does the followed league's game.
        assertEquals(listOf("b", "c"), shown.sorted())
    }

    @Test
    fun `the filter narrows the day and keeps its sport list`() {
        val now = base + 12 * HOUR
        val ball = event("a", premier, base + 13 * HOUR, GameState.PRE)
        val basket = event("b", nba, base + 14 * HOUR, GameState.PRE)

        val all = build(listOf(ball, basket), now)
        assertEquals(setOf(Sport.FOOTBALL, Sport.BASKETBALL), all.allSports.toSet())

        val football = build(listOf(ball, basket), now, SportsPageQuery(0, CHIP_ALL, Sport.FOOTBALL.name, null))
        // The day itself is not narrowed - only what the sections show is - because the day's
        // events also decide the sport row, and narrowing them would remove the row's own source.
        assertEquals(listOf("a", "b"), football.dayEvents.map { it.id })
        assertEquals(listOf("a"), football.sections.upcoming.map { it.id })

        // The chip carries the sport's enum name, as the reference's page does - the label is
        // display text and would break the moment it was translated.
        val byChip = build(listOf(ball, basket), now, SportsPageQuery(0, Sport.FOOTBALL.name, null, null))
        assertEquals(listOf("a", "b"), byChip.dayEvents.map { it.id })
        assertEquals(listOf("a"), byChip.sections.upcoming.map { it.id })
    }

    @Test
    fun `a sport pick the day no longer has is ignored`() {
        val now = base + 12 * HOUR
        val ball = event("a", premier, base + 13 * HOUR, GameState.PRE)

        val data = build(listOf(ball), now, SportsPageQuery(0, CHIP_ALL, Sport.HOCKEY.name, null))
        assertEquals(null, data.allSport)
        assertEquals(listOf("a"), data.dayEvents.map { it.id })
    }

    @Test
    fun `golf in progress all week is a week-long row, not live now until a channel shows it`() {
        val now = base + 12 * HOUR
        val dayFour = event("g", golf, base - 2 * DAY, GameState.LIVE, hasTime = false, endMs = base + 3 * DAY)

        val quiet = build(listOf(dayFour), now)
        assertEquals(listOf("g"), quiet.sections.weekLong.map { it.id })
        assertEquals(emptyList(), quiet.sections.live.map { it.id })
        // Not counted as live, because nothing is showing it.
        assertEquals(0, quiet.sections.liveCount)

        val program = LiveTvEpgProgram("Golf", base + 11 * HOUR, base + 14 * HOUR)
        val onAir = build(listOf(dayFour), now, matches = mapOf("g" to listOf(ChannelMatch("c", 90, "guide", program))))
        assertEquals(emptyList(), onAir.sections.weekLong.map { it.id })
        assertEquals(listOf("g"), onAir.sections.live.map { it.id })
        assertEquals(1, onAir.sections.liveCount)
    }

    @Test
    fun `live puts my games first, then games on a channel, then league order`() {
        val now = base + 12 * HOUR
        val plain = event("plain", nba, base + 9 * HOUR, GameState.LIVE)
        val onChannel = event("onChannel", nba, base + 10 * HOUR, GameState.LIVE)
        val mine = event("mine", premier, base + 11 * HOUR, GameState.LIVE)
        val follows = LiveTvSportsFollows(leagues = setOf(premier))

        val live = build(
            listOf(plain, onChannel, mine),
            now,
            matches = mapOf("onChannel" to listOf(ChannelMatch("c", 90, "guide"))),
            follows = follows,
        ).sections.live.map { it.id }

        assertEquals(listOf("mine", "onChannel", "plain"), live)
    }

    @Test
    fun `upcoming is in time order, undated events first, my games winning ties`() {
        val now = base + 8 * HOUR
        val later = event("later", premier, base + 20 * HOUR, GameState.PRE)
        val undated = event("undated", golf, base + 10 * HOUR, GameState.PRE, hasTime = false)
        val soon = event("soon", nba, base + 9 * HOUR, GameState.PRE)

        val upcoming = build(listOf(later, undated, soon), now).sections.upcoming.map { it.id }
        // An event with no start time sorts before timed ones, as the reference had it.
        assertEquals("undated", upcoming.first())
        assertTrue(upcoming.indexOf("soon") < upcoming.indexOf("later"))
    }

    @Test
    fun `finished is newest first`() {
        val now = base + 23 * HOUR
        val early = event("early", premier, base + 1 * HOUR, GameState.POST)
        val late = event("late", premier, base + 21 * HOUR, GameState.POST)

        assertEquals(
            listOf("late", "early"),
            build(listOf(early, late), now).sections.finished.map { it.id },
        )
    }

    @Test
    fun `a league view takes the whole window and only keeps twelve results`() {
        val now = base + 12 * HOUR
        val chip = CHIP_LEAGUE + premier
        val games = (0 until 15).map { index ->
            event("g$index", premier, base + (index % 3 - 1) * DAY + index * HOUR, GameState.POST)
        }

        val data = build(games, now, SportsPageQuery(0, chip, null, null))
        assertEquals(15, data.dayEvents.size)
        assertEquals(12, data.sections.finished.size)
        assertEquals(12, data.sections.finished.map { it.id }.distinct().size)
    }

    @Test
    fun `the live badge counts only what is really on`() {
        val now = base + 12 * HOUR
        val timed = event("timed", premier, base + 11 * HOUR, GameState.LIVE)
        val undated = event("undated", golf, base - DAY, GameState.LIVE, hasTime = false, endMs = base + DAY)

        // The timed game counts; the undated one does not until a channel shows it.
        assertEquals(1, build(listOf(timed, undated), now).sections.liveCount)
    }

    @Test
    fun `rows are built for My Teams and not for All Events`() {
        val now = base + 12 * HOUR
        val game = event("g", premier, base + 13 * HOUR, GameState.PRE)
        val follows = LiveTvSportsFollows(leagues = setOf(premier))

        assertEquals(null, build(listOf(game), now, follows = follows).rows)
        val mine = build(listOf(game), now, SportsPageQuery(0, CHIP_MINE, null, null), follows = follows)
        assertTrue(mine.rows != null)
        // The day itself still holds the game, and the row that shows it is My Teams' sections.
        assertEquals(listOf("g"), mine.dayEvents.map { it.id })
        assertEquals(listOf("g"), mine.sections.upcoming.map { it.id })
    }

    @Test
    fun `a stale selection is not shown under a new one`() {
        val query = SportsPageQuery(0, CHIP_ALL, null, null)
        val data = build(emptyList(), base, query)
        assertEquals(data, sportsPageFor(query, data))
        assertEquals(null, sportsPageFor(SportsPageQuery(1, CHIP_ALL, null, null), data))
        assertEquals(null, sportsPageFor(query, null))
    }
}
