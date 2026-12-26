package com.nuvio.app.features.livetv.sports

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveTvSportsPreGameTest {
    private val arsenal = TeamInfo("soccer/eng.1", "359", "Arsenal", "Arsenal FC", "ARS")
    private val everton = TeamInfo("soccer/eng.1", "368", "Everton", "Everton", "EVE")

    private fun side(team: TeamInfo, home: Boolean = false) = Side(team, home = home)

    private fun table(
        rows: List<StandingsRow> = listOf(
            StandingsRow("359", "Arsenal", "Arsenal", "ARS", null, 1, emptyMap(), form = "WWDLW"),
            StandingsRow("368", "Everton", "Everton", "EVE", null, 15, emptyMap(), form = "LWLLD"),
        ),
    ) = Standings(
        leagueId = "soccer/eng.1",
        season = "2025",
        kind = StandingsKind.TABLE,
        columns = emptyList(),
        groups = listOf(StandingsGroup("Premier League", null, rows)),
        source = "test",
        fetchedAt = 0L,
    )

    private fun extras(
        homeWin: Double? = 55.0,
        awayWin: Double? = 20.0,
        form: List<FormRow> = emptyList(),
    ) = GameExtras(homeWin = homeWin, awayWin = awayWin, form = form)

    private val game = SportsEvent(
        id = "e1",
        leagueId = "soccer/eng.1",
        title = "Arsenal v Everton",
        startMs = 1_000_000L,
        state = GameState.PRE,
    )

    @Test
    fun `each side gets its place and its chance`() {
        val teams = preGameTeams(
            game,
            listOf(side(arsenal, home = true), side(everton)),
            table(),
            extras(),
        )
        assertEquals(1, teams["359"]?.place)
        assertEquals(15, teams["368"]?.place)
        assertEquals(55.0, teams["359"]?.win)
        assertEquals(20.0, teams["368"]?.win)
    }

    @Test
    fun `form comes from the game's own last five when it has them`() {
        val teams = preGameTeams(
            game,
            listOf(side(arsenal, home = true), side(everton)),
            table(),
            extras(form = listOf(FormRow("359", "Arsenal", listOf("W", "W", "D", "L", "W")))),
        )
        // Newest last: the list is joined in the order given.
        assertEquals("WWDLW", teams["359"]?.form)
    }

    @Test
    fun `a side with no last five falls back to the table's form`() {
        val teams = preGameTeams(
            game,
            listOf(side(arsenal, home = true), side(everton)),
            table(),
            extras(form = listOf(FormRow("359", "Arsenal", listOf("W", "W", "D", "L", "W")))),
        )
        assertEquals("LWLLD", teams["368"]?.form)
    }

    @Test
    fun `form matches by name when the team id does not`() {
        val teams = preGameTeams(
            game,
            listOf(side(arsenal, home = true), side(everton)),
            table(),
            extras(form = listOf(FormRow(null, "Everton", listOf("L", "L", "D")))),
        )
        assertEquals("LLD", teams["368"]?.form)
    }

    @Test
    fun `only the last five results are shown`() {
        val teams = preGameTeams(
            game,
            listOf(side(arsenal, home = true)),
            table(rows = listOf(StandingsRow("359", "Arsenal", "Arsenal", "ARS", null, 1, emptyMap(), form = "WWWWWWWW"))),
            extras(),
        )
        assertEquals(5, teams["359"]?.form?.length)
        assertEquals("WWWWW", teams["359"]?.form)
    }

    @Test
    fun `form is shown in upper case`() {
        val teams = preGameTeams(
            game,
            listOf(side(arsenal, home = true)),
            table(rows = listOf(StandingsRow("359", "Arsenal", "Arsenal", "ARS", null, 1, emptyMap(), form = "wdlw"))),
            extras(),
        )
        assertEquals("WDLW", teams["359"]?.form)
    }

    @Test
    fun `a side the table does not have still gets its chance`() {
        val teams = preGameTeams(
            game,
            listOf(side(arsenal, home = true)),
            table(rows = emptyList()),
            extras(),
        )
        assertNull(teams["359"]?.place)
        assertNull(teams["359"]?.form)
        assertEquals(55.0, teams["359"]?.win)
    }

    @Test
    fun `with no table and no extras the team's numbers are empty`() {
        val teams = preGameTeams(game, listOf(side(arsenal, home = true)), null, null)
        assertTrue(teams["359"]!!.isEmpty)
    }

    @Test
    fun `a team with only a chance is not empty`() {
        val teams = preGameTeams(game, listOf(side(arsenal, home = true)), null, extras())
        assertFalse(teams["359"]!!.isEmpty)
    }

    @Test
    fun `the home side's chance is the home one whichever order sides come in`() {
        val games = preGameTeams(
            game,
            listOf(side(everton), side(arsenal, home = true)),
            table(),
            extras(homeWin = 70.0, awayWin = 10.0),
        )
        assertEquals(70.0, games["359"]?.win)
        assertEquals(10.0, games["368"]?.win)
    }

    @Test
    fun `no side means no numbers`() {
        assertTrue(preGameTeams(game, emptyList(), table(), extras()).isEmpty())
    }

    @Test
    fun `a place of zero is still a place`() {
        val teams = preGameTeams(
            game,
            listOf(side(arsenal, home = true)),
            table(rows = listOf(StandingsRow("359", "Arsenal", "Arsenal", "ARS", null, 0, emptyMap()))),
            extras(),
        )
        assertEquals(0, teams["359"]?.place)
        assertFalse(teams["359"]!!.isEmpty)
    }
}
