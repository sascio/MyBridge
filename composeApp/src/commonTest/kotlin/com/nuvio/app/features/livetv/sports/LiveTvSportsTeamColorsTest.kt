package com.nuvio.app.features.livetv.sports

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Team colours, which have to be stable across screens and days.
 *
 * The risk being guarded is a club changing colour because a different feed answered on a
 * different day, so most of these cases are about *not* overwriting something already known.
 */
class LiveTvSportsTeamColorsTest {

    private var teamId = 0

    private fun team(
        name: String,
        color: Long? = null,
        altColor: Long? = null,
        leagueId: String = "soccer/eng.1",
    ): TeamInfo {
        teamId++
        return TeamInfo(
            leagueId = leagueId,
            id = "t$teamId",
            name = name,
            fullName = name,
            abbr = name.take(3).uppercase(),
            color = color,
            altColor = altColor,
        )
    }

    @Test
    fun `a stand-in colour is recognised and not learned`() {
        val standIn = LiveTvSportsTeamColors.standIn("Arsenal")
        val plain = team("Arsenal", color = standIn)
        assertTrue(LiveTvSportsTeamColors.isStandIn(plain))
        assertFalse(LiveTvSportsTeamColors.isReal(plain))

        val known = LiveTvSportsTeamColors.Known()
        LiveTvSportsTeamColors.learn(plain, known)
        assertTrue(known.byId.isEmpty(), "the stand-in must not be remembered as real")
    }

    @Test
    fun `a real colour is remembered and copied onto the same team seen later`() {
        val known = LiveTvSportsTeamColors.Known()
        val first = team("Arsenal", color = 0xFFDB0007)
        LiveTvSportsTeamColors.learn(first, known)

        // The same club, a different day's feed, no colours this time.
        val later = team("Arsenal").copy(id = first.id)
        val painted = LiveTvSportsTeamColors.paint(later, known)
        assertEquals(0xFFDB0007, painted.color)
    }

    @Test
    fun `a learned colour follows a club into its cup competitions`() {
        val known = LiveTvSportsTeamColors.Known()
        val league = team("Arsenal", color = 0xFFDB0007, leagueId = "soccer/eng.1")
        LiveTvSportsTeamColors.learn(league, known)

        // The FA Cup is a separate feed with its own ids, but the same team family.
        val cup = team("Arsenal", leagueId = "soccer/eng.fa").copy(id = league.id)
        assertEquals(0xFFDB0007, LiveTvSportsTeamColors.paint(cup, known).color)
    }

    @Test
    fun `a team whose own colours are real is left alone`() {
        val known = LiveTvSportsTeamColors.Known()
        LiveTvSportsTeamColors.learn(team("Chelsea", color = 0xFF034694), known)
        val real = team("Chelsea", color = 0xFF123456)
        // Its own colours win, even though another Chelsea was learned.
        assertEquals(0xFF123456, LiveTvSportsTeamColors.paint(real, known).color)
    }

    @Test
    fun `a name match needs the same sport`() {
        val known = LiveTvSportsTeamColors.Known(
            fileByName = mapOf(
                // "United" in two different sports: the league key decides which.
                LiveTvSportsCatalog.norm("United").trim() to listOf(
                    LiveTvSportsTeamColors.FileTeam("soccer/eng.1", LiveTvSportsTeamColors.Pick(0xFF0000AA, null)),
                    LiveTvSportsTeamColors.FileTeam("basketball/nba", LiveTvSportsTeamColors.Pick(0xFFAA0000, null)),
                ),
            ),
        )
        val basketball = team("United", leagueId = "basketball/nba")
        assertEquals(0xFFAA0000, LiveTvSportsTeamColors.paint(basketball, known).color)

        val football = team("United", leagueId = "soccer/eng.2")
        assertEquals(0xFF0000AA, LiveTvSportsTeamColors.paint(football, known).color)
    }

    @Test
    fun `a colour file is read by id and by name`() {
        val raw = """
            {"leagues":{"eng.1":{"teams":[
              {"id":"359","name":"Arsenal","short":"Arsenal","c":"DB0007","c2":"063672","alt":["Arsenal FC"]}
            ]}}}
        """.trimIndent()
        val known = LiveTvSportsTeamColors.Known()
        assertTrue(LiveTvSportsTeamColors.load(raw, known))

        // By id, for a team the file's own leagues address.
        val byId = team("Arsenal", leagueId = "tsdb/eng.1").copy(id = "359")
        assertEquals(0xFFDB0007, LiveTvSportsTeamColors.paint(byId, known).color)
        assertEquals(0xFF063672, LiveTvSportsTeamColors.paint(byId, known).altColor)

        // By an alias, for a club named a little differently in our own league.
        val byAlias = team("Arsenal FC", leagueId = "soccer/eng.1")
        assertEquals(0xFFDB0007, LiveTvSportsTeamColors.paint(byAlias, known).color)
    }

    @Test
    fun `a colour file with no colours says so`() {
        assertFalse(LiveTvSportsTeamColors.load("""{"leagues":{"eng.1":{"teams":[{"id":"1"}]}}}"""))
        assertFalse(LiveTvSportsTeamColors.load("not json"))
        // Half a colour is still not a colour.
        assertFalse(LiveTvSportsTeamColors.load("""{"leagues":{"x":{"teams":[{"id":"1","c":"zzz"}]}}}"""))
    }

    @Test
    fun `painting an event paints both sides and keeps the list when nothing changed`() {
        val known = LiveTvSportsTeamColors.Known()
        val real = team("Arsenal", color = 0xFFDB0007)
        val event = SportsEvent(
            id = "e1",
            leagueId = "soccer/eng.1",
            startMs = 0L,
            state = GameState.PRE,
            title = "Arsenal v Chelsea",
            home = Side(real),
            away = Side(team("Chelsea")),
        )
        val painted = LiveTvSportsTeamColors.paint(event, known)
        assertEquals(0xFFDB0007, painted.home?.team?.color)
        // Chelsea had nothing learned, so it keeps the stand-in the feed gave it.
        assertNull(painted.away?.team?.color)

        // Nothing learned for either: the same instance comes back, so a caller can skip redraws.
        val same = LiveTvSportsTeamColors.paintAll(listOf(painted), known)
        assertTrue(same.single() === painted)
    }

    @Test
    fun `learning every team in a set of events`() {
        val known = LiveTvSportsTeamColors.Known()
        val events = listOf(
            SportsEvent(
                id = "e2",
                leagueId = "soccer/eng.1",
                startMs = 0L,
                state = GameState.PRE,
                title = "x",
                home = Side(team("Arsenal", color = 0xFFDB0007)),
                away = Side(team("Chelsea", color = 0xFF034694)),
            ),
        )
        LiveTvSportsTeamColors.learnAll(events, known)
        assertEquals(2, known.byId.size)
    }
}
