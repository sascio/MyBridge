package com.nuvio.app.features.livetv.sports

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * My Teams rows, ported from the reference `SportsRows`.
 *
 * The behaviour that matters is where a row opens. A row that always starts at its leftmost
 * result buries the game being played behind yesterday's scores, which is the difference between
 * a page a viewer can use and one they have to scroll.
 */
class LiveTvSportsRowsTest {

    private val hour = 3_600_000L
    private val day = 24 * hour

    private fun team(name: String, leagueId: String = "soccer/eng.1") =
        TeamInfo(leagueId = leagueId, id = name, name = name, fullName = name, abbr = name.take(3))

    private fun game(
        id: String,
        startMs: Long,
        state: GameState = GameState.PRE,
        leagueId: String = "soccer/eng.1",
        home: String = "Arsenal",
        away: String = "Chelsea",
        word: String? = null,
        hasTime: Boolean = true,
    ) = SportsEvent(
        id = id,
        leagueId = leagueId,
        startMs = startMs,
        state = state,
        title = "$home v $away",
        home = Side(team = team(home, leagueId), score = if (state == GameState.POST) "2" else null),
        away = Side(team = team(away, leagueId), score = if (state == GameState.POST) "1" else null),
        word = word,
        hasTime = hasTime,
    )

    private val arsenal = FollowedTeam(leagueId = "soccer/eng.1", teamId = "Arsenal", name = "Arsenal", abbr = "ARS")

    private fun follows(
        teams: List<FollowedTeam> = emptyList(),
        leagues: Set<String> = emptySet(),
        pins: List<String> = emptyList(),
        words: List<String> = emptyList(),
        order: List<String> = emptyList(),
    ) = LiveTvSportsFollows(teams = teams, leagues = leagues, pins = pins, words = words, order = order)

    // ---- row keys and ordering ----

    @Test
    fun `row keys cover teams, leagues, pins and names`() {
        val keys = LiveTvSportsRows.rowKeys(
            follows(
                teams = listOf(arsenal),
                leagues = setOf("soccer/eng.1"),
                pins = listOf("football/nfl"),
                words = listOf("Littler"),
            ),
        )
        assertEquals(
            listOf("t:soccer/eng.1:Arsenal", "l:football/nfl", "l:soccer/eng.1", "w:Littler"),
            keys,
        )
    }

    @Test
    fun `the viewer's own order comes first`() {
        val keys = LiveTvSportsRows.rowKeys(
            follows(
                teams = listOf(arsenal),
                leagues = setOf("soccer/eng.1"),
                order = listOf("l:soccer/eng.1", "t:soccer/eng.1:Arsenal"),
            ),
        )
        // Placed keys keep the viewer's order; the rest follow in the order they were followed.
        assertEquals(listOf("l:soccer/eng.1", "t:soccer/eng.1:Arsenal"), keys)
    }

    @Test
    fun `a stale order entry is ignored`() {
        // A key for something since unfollowed must not take up a slot.
        val keys = LiveTvSportsRows.rowKeys(
            follows(teams = listOf(arsenal), order = listOf("l:gone/league", "t:soccer/eng.1:Arsenal")),
        )
        assertEquals(listOf("t:soccer/eng.1:Arsenal"), keys)
    }

    @Test
    fun `followed sports are listed in the given order`() {
        val sports = LiveTvSportsRows.followedSports(
            follows(teams = listOf(arsenal), leagues = setOf("football/nfl")),
            order = listOf(Sport.AMERICAN_FOOTBALL, Sport.FOOTBALL),
        )
        assertEquals(listOf(Sport.AMERICAN_FOOTBALL, Sport.FOOTBALL), sports)
    }

    // ---- where a row opens ----

    @Test
    fun `a row opens on the game that is on or next`() {
        val now = 100 * day
        val games = listOf(
            game("1", now - 5 * day, GameState.POST),
            game("2", now - 3 * day, GameState.POST),
            game("3", now - hour, GameState.LIVE),
            game("4", now + day),
        )
        val page = LiveTvSportsRows.build(games, follows(teams = listOf(arsenal)), now) { it.teamName() == "Arsenal" }
        val row = page.rows.first { it.kind == SportsRow.Kind.TEAM }
        // Two results kept (the default five, of which there are two), then the live game.
        assertEquals(2, row.startIndex)
        assertEquals("3", row.events[row.startIndex].id)
    }

    @Test
    fun `only the last few results are kept`() {
        val now = 100 * day
        val games = (1..10).map { n -> game("r$n", now - (11 - n) * day, GameState.POST) } +
            game("next", now + day)
        val page = LiveTvSportsRows.build(games, follows(teams = listOf(arsenal)), now) { true }
        val row = page.rows.first { it.kind == SportsRow.Kind.TEAM }
        assertEquals(6, row.events.size, "five results and the next game")
        assertEquals("next", row.events.last().id)
        assertEquals(5, row.startIndex)
    }

    @Test
    fun `a row with nothing ahead opens on its last result`() {
        val now = 100 * day
        val games = (1..3).map { n -> game("r$n", now - (5 - n) * day, GameState.POST) }
        val page = LiveTvSportsRows.build(games, follows(teams = listOf(arsenal)), now) { true }
        val row = page.rows.first { it.kind == SportsRow.Kind.TEAM }
        assertEquals(2, row.startIndex, "the last of three results")
        assertEquals("r3", row.events[row.startIndex].id)
    }

    @Test
    fun `an empty row opens at zero`() {
        val page = LiveTvSportsRows.build(emptyList(), follows(teams = listOf(arsenal)), 100 * day) { false }
        val row = page.rows.first { it.kind == SportsRow.Kind.TEAM }
        assertEquals(0, row.startIndex, "coerced from -1 so the pager does not index backwards")
        assertTrue(row.events.isEmpty())
    }

    @Test
    fun `a cancelled game that has passed counts as a result`() {
        val now = 100 * day
        val games = listOf(game("off", now - day, GameState.OFF), game("next", now + day))
        val page = LiveTvSportsRows.build(games, follows(teams = listOf(arsenal)), now) { true }
        val row = page.rows.first { it.kind == SportsRow.Kind.TEAM }
        assertEquals(1, row.startIndex)
        assertEquals("next", row.events[row.startIndex].id)
    }

    // ---- which games reach which row ----

    @Test
    fun `live and upcoming leads and is never reordered`() {
        val now = 100 * day
        val games = listOf(
            game("live", now - hour, GameState.LIVE),
            game("next", now + hour),
        )
        val page = LiveTvSportsRows.build(
            games,
            follows(teams = listOf(arsenal), order = listOf("t:soccer/eng.1:Arsenal")),
            now,
        ) { true }
        assertEquals(SportsRow.Kind.UPCOMING, page.rows.first().kind)
        assertEquals("Live & Upcoming", page.rows.first().title)
        // Live first even though it starts earlier than nothing else.
        assertEquals(listOf("live", "next"), page.rows.first().events.map { it.id })
    }

    @Test
    fun `the same team id in two sports does not mix rows`() {
        // "Arsenal" the footballer and "Arsenal" a rugby club are different teams; the family
        // lookup is what keeps their games apart.
        val now = 100 * day
        val soccer = FollowedTeam("soccer/eng.1", "Arsenal", "Arsenal", "ARS")
        val games = listOf(
            game("s", now + day, leagueId = "soccer/eng.1"),
            game("r", now + day, leagueId = "rugby/267979", home = "Arsenal", away = "Saracens"),
        )
        val page = LiveTvSportsRows.build(games, follows(teams = listOf(soccer)), now) { true }
        val row = page.rows.first { it.kind == SportsRow.Kind.TEAM }
        assertEquals(listOf("s"), row.events.map { it.id })
    }

    @Test
    fun `a game is not added twice when both sides share an id`() {
        val now = 100 * day
        val games = listOf(game("g", now + day, home = "Arsenal", away = "Arsenal"))
        val page = LiveTvSportsRows.build(games, follows(teams = listOf(arsenal)), now) { true }
        val row = page.rows.first { it.kind == SportsRow.Kind.TEAM }
        assertEquals(1, row.events.size)
    }

    @Test
    fun `a followed name matches regardless of case`() {
        val now = 100 * day
        val games = listOf(
            game("a", now + day, word = "luke littler"),
            game("b", now + 2 * day, word = "Someone Else"),
        )
        val page = LiveTvSportsRows.build(games, follows(words = listOf("Luke Littler")), now) { false }
        val row = page.rows.first { it.kind == SportsRow.Kind.WORD }
        assertEquals(listOf("a"), row.events.map { it.id })
        assertEquals("“Luke Littler”", row.title)
    }

    @Test
    fun `a pushed league's games appear in Live and Upcoming too`() {
        // A league on the top bar is being watched, so its live games belong up top as well as
        // in its own row.
        val now = 100 * day
        val games = listOf(game("nfl", now - hour, GameState.LIVE, leagueId = "football/nfl"))
        val page = LiveTvSportsRows.build(games, follows(pins = listOf("football/nfl")), now) { false }
        assertTrue(page.rows.any { it.kind == SportsRow.Kind.UPCOMING })
        assertTrue(page.rows.any { it.key == "l:football/nfl" })
    }

    @Test
    fun `a league row keeps its recent results and the games ahead`() {
        val now = 100 * day
        val games = listOf(
            game("old", now - 10 * day, GameState.POST), // older than two days: dropped
            game("recent", now - day, GameState.POST),
            game("live", now - hour, GameState.LIVE),
            game("next", now + day),
        )
        val page = LiveTvSportsRows.build(games, follows(leagues = setOf("soccer/eng.1")), now) { false }
        val row = page.rows.first { it.key == "l:soccer/eng.1" }
        // Compared sorted, so the expected list has to be in sorted order too: live < next < recent.
        assertEquals(listOf("live", "next", "recent"), row.events.map { it.id }.sorted())
        assertTrue(row.events.none { it.id == "old" })
    }

    @Test
    fun `the big card skips a tournament that has no set time`() {
        val now = 100 * day
        val games = listOf(
            game("tournament", now - hour, GameState.LIVE, hasTime = false),
            game("match", now + hour, GameState.PRE),
        )
        val page = LiveTvSportsRows.build(games, follows(teams = listOf(arsenal)), now) { true }
        assertEquals(listOf("match"), page.heroes.map { it.id })
    }

    @Test
    fun `narrowing to a sport keeps only that sport's rows`() {
        val now = 100 * day
        val games = listOf(
            game("soccer", now + day, leagueId = "soccer/eng.1"),
            game("nfl", now + day, leagueId = "football/nfl"),
        )
        val page = LiveTvSportsRows.build(
            games,
            follows(teams = listOf(arsenal), leagues = setOf("football/nfl")),
            now,
            sport = Sport.FOOTBALL,
        ) { true }
        val keys = page.rows.map { it.key }
        assertTrue("t:soccer/eng.1:Arsenal" in keys)
        assertTrue("l:football/nfl" !in keys, "the NFL is not a football (soccer) row")
    }

    @Test
    fun `a league with no games gets no row`() {
        val page = LiveTvSportsRows.build(emptyList(), follows(leagues = setOf("soccer/eng.1")), 100 * day) { false }
        assertTrue(page.rows.isEmpty())
    }
}

/** The team a game is titled around, for the test's own `isMine` predicates. */
private fun SportsEvent.teamName(): String? = home?.team?.name
