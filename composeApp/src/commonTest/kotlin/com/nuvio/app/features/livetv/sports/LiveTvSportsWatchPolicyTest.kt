package com.nuvio.app.features.livetv.sports

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveTvSportsWatchPolicyTest {
    private val minute = 60_000L
    private val now = 1_700_000_000_000L

    private fun event(
        id: String = "e1",
        leagueId: String = "soccer/eng.1",
        startMs: Long = now,
        state: GameState = GameState.PRE,
        hasTime: Boolean = true,
    ) = SportsEvent(
        id = id,
        leagueId = leagueId,
        startMs = startMs,
        state = state,
        hasTime = hasTime,
        title = "A v B",
    )

    private fun match(key: String) = ChannelMatch(channelKey = key, score = 90, how = "show")

    // ---- liveEvent

    @Test
    fun `a game in progress is live`() {
        assertTrue(LiveTvSportsWatchPolicy.liveEvent(event(state = GameState.LIVE, startMs = now - 90 * minute), now))
    }

    @Test
    fun `a game about to start is worth showing`() {
        assertTrue(LiveTvSportsWatchPolicy.liveEvent(event(startMs = now + 10 * minute), now))
    }

    @Test
    fun `a game half an hour away is the boundary and still shown`() {
        assertTrue(LiveTvSportsWatchPolicy.liveEvent(event(startMs = now + 30 * minute), now))
        assertFalse(LiveTvSportsWatchPolicy.liveEvent(event(startMs = now + 31 * minute), now))
    }

    @Test
    fun `a game late in its grace period is still soon`() {
        assertTrue(LiveTvSportsWatchPolicy.liveEvent(event(startMs = now - 15 * minute), now))
        assertFalse(LiveTvSportsWatchPolicy.liveEvent(event(startMs = now - 16 * minute), now))
    }

    @Test
    fun `a game with no start time is never about to start`() {
        assertFalse(LiveTvSportsWatchPolicy.liveEvent(event(startMs = now, hasTime = false), now))
    }

    @Test
    fun `a finished or off game is never live`() {
        assertFalse(LiveTvSportsWatchPolicy.liveEvent(event(state = GameState.POST), now))
        assertFalse(LiveTvSportsWatchPolicy.liveEvent(event(state = GameState.OFF), now))
    }

    // ---- filters

    @Test
    fun `the chips are My Sports, All Events, Live Now and then the sports on`() {
        val games = listOf(
            LiveTvSportsWatchPolicy.Game(event(id = "a", leagueId = "soccer/eng.1"), emptyList()),
            LiveTvSportsWatchPolicy.Game(event(id = "b", leagueId = "basketball/nba"), emptyList()),
        )
        val follows = LiveTvSportsFollows(teams = listOf(FollowedTeam("soccer/eng.1", "359", "Arsenal", "ARS")))
        val filters = LiveTvSportsWatchPolicy.filters(games, follows, LiveTvSportsSettings())
        assertEquals(
            listOf("mine", "all", "live", "sport:BASKETBALL", "sport:FOOTBALL"),
            filters.map { it.key },
        )
        assertEquals("My Sports", filters[0].label)
    }

    @Test
    fun `My Sports is not offered when nothing is followed`() {
        val games = listOf(LiveTvSportsWatchPolicy.Game(event(), emptyList()))
        val filters = LiveTvSportsWatchPolicy.filters(games, LiveTvSportsFollows(), LiveTvSportsSettings())
        assertEquals(listOf("all", "live", "sport:FOOTBALL"), filters.map { it.key })
    }

    @Test
    fun `a sport appears once however many of its games are on`() {
        val games = listOf(
            LiveTvSportsWatchPolicy.Game(event(id = "a", leagueId = "soccer/eng.1"), emptyList()),
            LiveTvSportsWatchPolicy.Game(event(id = "b", leagueId = "soccer/esp.1"), emptyList()),
            LiveTvSportsWatchPolicy.Game(event(id = "c", leagueId = "soccer/ita.1"), emptyList()),
        )
        val filters = LiveTvSportsWatchPolicy.filters(games, LiveTvSportsFollows(), LiveTvSportsSettings())
        assertEquals(1, filters.count { it.key == "sport:FOOTBALL" })
    }

    @Test
    fun `a game in a league the catalogue does not know suggests no sport chip`() {
        val games = listOf(LiveTvSportsWatchPolicy.Game(event(leagueId = "nope/x"), emptyList()))
        val filters = LiveTvSportsWatchPolicy.filters(games, LiveTvSportsFollows(), LiveTvSportsSettings())
        assertEquals(listOf("all", "live"), filters.map { it.key })
    }

    // ---- chips and queries

    @Test
    fun `My Sports is a chip only when no sport narrows it`() {
        assertEquals("mine", LiveTvSportsWatchPolicy.filterKey(SportsPageQuery(0, CHIP_MINE, null, null)))
        assertNull(LiveTvSportsWatchPolicy.filterKey(SportsPageQuery(0, CHIP_MINE, null, Sport.FOOTBALL)))
    }

    @Test
    fun `Live Now and All Events map to their chips`() {
        assertEquals("live", LiveTvSportsWatchPolicy.filterKey(SportsPageQuery(0, CHIP_LIVE, null, null)))
        assertEquals("all", LiveTvSportsWatchPolicy.filterKey(SportsPageQuery(0, CHIP_ALL, null, null)))
    }

    @Test
    fun `a sport picked under All Events is that sport's chip`() {
        assertEquals(
            "sport:FOOTBALL",
            LiveTvSportsWatchPolicy.filterKey(SportsPageQuery(0, CHIP_ALL, "FOOTBALL", null)),
        )
    }

    @Test
    fun `a league query is not one of the chips`() {
        assertNull(LiveTvSportsWatchPolicy.filterKey(SportsPageQuery(0, "league:soccer/eng.1", null, null)))
    }

    @Test
    fun `a chip stands for today's query`() {
        assertEquals(SportsPageQuery(0, CHIP_MINE, null, null), LiveTvSportsWatchPolicy.filterQuery("mine"))
        assertEquals(SportsPageQuery(0, CHIP_LIVE, null, null), LiveTvSportsWatchPolicy.filterQuery("live"))
        assertEquals(SportsPageQuery(0, CHIP_ALL, "FOOTBALL", null), LiveTvSportsWatchPolicy.filterQuery("sport:FOOTBALL"))
        assertEquals(SportsPageQuery(0, CHIP_ALL, null, null), LiveTvSportsWatchPolicy.filterQuery("what"))
    }

    @Test
    fun `a chip and the query it stands for agree`() {
        for (key in listOf("mine", "live", "all", "sport:FOOTBALL")) {
            assertEquals(key, LiveTvSportsWatchPolicy.filterKey(LiveTvSportsWatchPolicy.filterQuery(key)))
        }
    }

    // ---- games

    @Test
    fun `nothing is shown in the sidebar when the section is off`() {
        val games = LiveTvSportsWatchPolicy.games(
            listOf(event(state = GameState.LIVE)),
            emptyMap(),
            LiveTvSportsSettings(showInSidebar = false),
            now,
        )
        assertTrue(games.isEmpty())
    }

    @Test
    fun `a game in a hidden league is left out`() {
        val games = LiveTvSportsWatchPolicy.games(
            listOf(event(state = GameState.LIVE), event(id = "b", leagueId = "basketball/nba", state = GameState.LIVE)),
            emptyMap(),
            LiveTvSportsSettings(hiddenLeagues = setOf("soccer/eng.1")),
            now,
        )
        assertEquals(listOf("b"), games.map { it.event.id })
    }

    @Test
    fun `a game already over is left out`() {
        val games = LiveTvSportsWatchPolicy.games(
            listOf(event(state = GameState.POST, startMs = now - 180 * minute)),
            emptyMap(),
            LiveTvSportsSettings(),
            now,
        )
        assertTrue(games.isEmpty())
    }

    @Test
    fun `live games come before ones about to start`() {
        val games = LiveTvSportsWatchPolicy.games(
            listOf(
                event(id = "soon", startMs = now + 10 * minute),
                event(id = "live", state = GameState.LIVE, startMs = now - 30 * minute),
            ),
            emptyMap(),
            LiveTvSportsSettings(),
            now,
        )
        assertEquals(listOf("live", "soon"), games.map { it.event.id })
    }

    @Test
    fun `games at the same time are ordered by id`() {
        val games = LiveTvSportsWatchPolicy.games(
            listOf(event(id = "b", state = GameState.LIVE), event(id = "a", state = GameState.LIVE)),
            emptyMap(),
            LiveTvSportsSettings(),
            now,
        )
        assertEquals(listOf("a", "b"), games.map { it.event.id })
    }

    @Test
    fun `the same game is only shown once`() {
        val games = LiveTvSportsWatchPolicy.games(
            listOf(event(id = "a", state = GameState.LIVE), event(id = "a", state = GameState.LIVE)),
            emptyMap(),
            LiveTvSportsSettings(),
            now,
        )
        assertEquals(1, games.size)
    }

    @Test
    fun `a game keeps its channel matches, one per channel`() {
        val games = LiveTvSportsWatchPolicy.games(
            listOf(event(id = "a", state = GameState.LIVE)),
            mapOf("a" to listOf(match("c1"), match("c1"), match("c2"))),
            LiveTvSportsSettings(),
            now,
        )
        assertEquals(listOf("c1", "c2"), games[0].matches.map { it.channelKey })
    }

    @Test
    fun `a game with no channel yet is still shown`() {
        val games = LiveTvSportsWatchPolicy.games(
            listOf(event(id = "a", state = GameState.LIVE)),
            emptyMap(),
            LiveTvSportsSettings(),
            now,
        )
        assertEquals(1, games.size)
        assertTrue(games[0].matches.isEmpty())
    }

    // ---- rows

    private fun page(
        query: SportsPageQuery = SportsPageQuery(0, CHIP_ALL, null, null),
        live: List<SportsEvent> = emptyList(),
        upcoming: List<SportsEvent> = emptyList(),
        weekLong: List<SportsEvent> = emptyList(),
        rows: List<SportsRow>? = null,
    ) = SportsPageData(
        query = query,
        dayEvents = live + upcoming,
        allSports = emptyList(),
        allSport = null,
        sections = DaySections(weekLong = weekLong, live = live, upcoming = upcoming, finished = emptyList(), liveCount = live.size),
        rows = rows?.let { MyTeamsPage(heroes = emptyList(), rows = it) },
    )

    @Test
    fun `the rows are Live Now, Coming Up and This Week`() {
        val live = event(id = "l", state = GameState.LIVE)
        val upcoming = event(id = "u", startMs = now + 10 * minute)
        val weekLong = event(id = "w", leagueId = "golf/pga", state = GameState.LIVE)
        val rows = LiveTvSportsWatchPolicy.rows(
            page(live = listOf(live), upcoming = listOf(upcoming), weekLong = listOf(weekLong)),
            listOf(live, upcoming, weekLong),
            emptyMap(),
            LiveTvSportsSettings(),
            now,
        )
        assertEquals(listOf("live", "upcoming", "week"), rows.map { it.key })
        assertEquals(listOf("Live Now", "Coming Up", "This Week"), rows.map { it.title })
    }

    @Test
    fun `on a later day the coming-up row is called Schedule`() {
        val upcoming = event(id = "u", startMs = now + 10 * minute)
        val rows = LiveTvSportsWatchPolicy.rows(
            page(query = SportsPageQuery(3, CHIP_ALL, null, null), upcoming = listOf(upcoming)),
            listOf(upcoming),
            emptyMap(),
            LiveTvSportsSettings(),
            now,
        )
        assertEquals("Schedule", rows[0].title)
    }

    @Test
    fun `an empty row is left out rather than shown empty`() {
        val upcoming = event(id = "u", startMs = now + 10 * minute)
        val rows = LiveTvSportsWatchPolicy.rows(
            page(upcoming = listOf(upcoming)),
            listOf(upcoming),
            emptyMap(),
            LiveTvSportsSettings(),
            now,
        )
        assertEquals(listOf("upcoming"), rows.map { it.key })
    }

    @Test
    fun `a game that is over is not in a sidebar row even if the page lists it`() {
        val finished = event(id = "f", state = GameState.POST, startMs = now - 300 * minute)
        val rows = LiveTvSportsWatchPolicy.rows(
            page(live = listOf(finished)),
            listOf(finished),
            emptyMap(),
            LiveTvSportsSettings(),
            now,
        )
        assertTrue(rows.isEmpty())
    }

    @Test
    fun `My Sports reuses the page's own rows`() {
        val live = event(id = "l", state = GameState.LIVE)
        val rows = LiveTvSportsWatchPolicy.rows(
            page(
                query = SportsPageQuery(0, CHIP_MINE, null, null),
                live = listOf(live),
                rows = listOf(SportsRow("t:359", "Arsenal", SportsRow.Kind.TEAM, events = listOf(live))),
            ),
            listOf(live),
            emptyMap(),
            LiveTvSportsSettings(),
            now,
        )
        assertEquals(listOf("t:359"), rows.map { it.key })
        assertEquals(listOf("l"), rows[0].games.map { it.event.id })
    }

    @Test
    fun `a My Sports row with nothing on now is left out`() {
        val finished = event(id = "f", state = GameState.POST, startMs = now - 300 * minute)
        val rows = LiveTvSportsWatchPolicy.rows(
            page(
                query = SportsPageQuery(0, CHIP_MINE, null, null),
                rows = listOf(SportsRow("t:359", "Arsenal", SportsRow.Kind.TEAM, events = listOf(finished))),
            ),
            listOf(finished),
            emptyMap(),
            LiveTvSportsSettings(),
            now,
        )
        assertTrue(rows.isEmpty())
    }

    @Test
    fun `two profiles are not the same profile`() {
        assertTrue(LiveTvSportsWatchPolicy.sameProfile(2, 2))
        assertFalse(LiveTvSportsWatchPolicy.sameProfile(2, 3))
    }
}
