package com.nuvio.app.features.livetv.sports

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * League tables, ported from the reference `SportsStandings`.
 *
 * The table a viewer reads has to be in an order they believe. That comes from three things
 * here: the feed's own rank where it has one, the playoff seed where it does not, and a merged
 * view that sorts by something meaningful rather than the order rows arrived in.
 */
class LiveTvSportsStandingsTest {

    private fun row(
        id: String,
        pos: Int = 0,
        seed: Int? = null,
        points: Double = 0.0,
        winPercent: Double = 0.0,
    ) = StandingsRow(
        id = id,
        name = id,
        shortName = id,
        abbr = id.take(3).uppercase(),
        logo = null,
        pos = pos,
        values = emptyMap(),
        seed = seed,
        sortValue = points * 1000 + winPercent,
    )

    private fun group(name: String, parent: String?, rows: List<StandingsRow>) =
        StandingsGroup(name, parent, rows)

    private fun standings(
        leagueId: String = "football/nfl",
        groups: List<StandingsGroup>,
        kind: StandingsKind = StandingsKind.RECORD,
    ) = Standings(
        leagueId = leagueId,
        season = "2026",
        kind = kind,
        columns = listOf(StandingsColumn("wins", "W")),
        groups = groups,
        source = "ESPN",
        fetchedAt = 0L,
    )

    // ---- ordinals ----

    @Test
    fun `ordinals are right, including the teens`() {
        // The teens are the trap: 11, 12 and 13 take "th", and a table saying "11st" reads as
        // broken to anyone who looks at it.
        assertEquals("1st", Standings.ordinal(1))
        assertEquals("2nd", Standings.ordinal(2))
        assertEquals("3rd", Standings.ordinal(3))
        assertEquals("4th", Standings.ordinal(4))
        assertEquals("11th", Standings.ordinal(11))
        assertEquals("12th", Standings.ordinal(12))
        assertEquals("13th", Standings.ordinal(13))
        assertEquals("21st", Standings.ordinal(21))
        assertEquals("22nd", Standings.ordinal(22))
        assertEquals("23rd", Standings.ordinal(23))
        assertEquals("101st", Standings.ordinal(101))
        assertEquals("111th", Standings.ordinal(111))
        assertEquals("112th", Standings.ordinal(112))
    }

    // ---- conference names ----

    @Test
    fun `a conference is shortened for a row header`() {
        assertEquals("AFC", Standings.shortGroupName("American Football Conference"))
        assertEquals("NFC", Standings.shortGroupName("National Football Conference"))
        assertEquals("AL", Standings.shortGroupName("American League"))
        assertEquals("NL", Standings.shortGroupName("National League"))
        // A division name is already short and must not be touched.
        assertEquals("AFC West", Standings.shortGroupName("AFC West"))
    }

    // ---- the ESPN address ----

    @Test
    fun `us leagues ask for divisions, others do not`() {
        // ?level=3 is what makes ESPN return divisions rather than a single table; asking for it
        // on a league without divisions returns nothing useful.
        assertEquals(
            "https://site.api.espn.com/apis/v2/sports/football/nfl/standings?level=3",
            Standings.espnUrl(LiveTvSportsCatalog.league("football/nfl")!!),
        )
        assertEquals(
            "https://site.api.espn.com/apis/v2/sports/soccer/eng.1/standings",
            Standings.espnUrl(LiveTvSportsCatalog.league("soccer/eng.1")!!),
        )
    }

    @Test
    fun `a league with no espn path has no standings address`() {
        // Guide-only leagues have no feed behind them.
        val guideOnly = LiveTvSportsCatalog.leagues.firstOrNull { it.espnPath == null }
        if (guideOnly != null) {
            assertNull(Standings.espnUrl(guideOnly))
        }
    }

    // ---- the views ----

    private val nfl = standings(
        groups = listOf(
            group("AFC East", "AFC", listOf(row("bills", pos = 1, seed = 2), row("dolphins", pos = 2, seed = 7))),
            group("AFC West", "AFC", listOf(row("chiefs", pos = 1, seed = 1), row("raiders", pos = 2, seed = 12))),
            group("NFC East", "NFC", listOf(row("cowboys", pos = 1, seed = 3), row("eagles", pos = 2, seed = 5))),
        ),
    )

    @Test
    fun `conferences are read from the groups`() {
        assertEquals(listOf("AFC", "NFC"), nfl.conferences)
        assertTrue(nfl.hasDivisions)
    }

    @Test
    fun `the division view shows one conference's divisions`() {
        val groups = nfl.view(StandingsView.DIVISION, "AFC")
        assertEquals(listOf("AFC East", "AFC West"), groups.map { it.name })
    }

    @Test
    fun `an unknown conference falls back to the first`() {
        // A remembered selection that no longer exists must not empty the screen.
        val groups = nfl.view(StandingsView.DIVISION, "XFL")
        assertEquals(listOf("AFC East", "AFC West"), groups.map { it.name })
    }

    @Test
    fun `the conference view merges and re-seeds`() {
        val groups = nfl.view(StandingsView.CONFERENCE, "AFC")
        assertEquals(1, groups.size)
        // Sorted by seed: Chiefs 1, Bills 2, Dolphins 7, Raiders 12.
        assertEquals(listOf("chiefs", "bills", "dolphins", "raiders"), groups.single().rows.map { it.id })
        // And re-numbered from one.
        assertEquals(listOf(1, 2, 3, 4), groups.single().rows.map { it.pos })
    }

    @Test
    fun `the league view merges every conference`() {
        val groups = nfl.view(StandingsView.LEAGUE, null)
        assertEquals(1, groups.size)
        assertEquals(6, groups.single().rows.size)
        // Not seeded across conferences, so it sorts by the row's own sort value.
        assertEquals(listOf(1, 2, 3, 4, 5, 6), groups.single().rows.map { it.pos })
    }

    @Test
    fun `a league with no divisions ignores the view`() {
        val single = standings(
            leagueId = "soccer/eng.1",
            kind = StandingsKind.TABLE,
            groups = listOf(group("Premier League", null, listOf(row("arsenal", pos = 1), row("chelsea", pos = 2)))),
        )
        // Every view returns the one table, since there is nothing to subdivide.
        assertEquals(listOf("Premier League"), single.view(StandingsView.DIVISION, null).map { it.name })
        assertEquals(listOf("Premier League"), single.view(StandingsView.LEAGUE, null).map { it.name })
    }

    @Test
    fun `seeds are only used when every row has one`() {
        // A partial set of seeds would put the seeded rows in order and the rest nowhere.
        val partial = standings(
            groups = listOf(
                group("AFC", "AFC", listOf(row("a", seed = 5), row("b"), row("c"))),
            ),
        )
        val merged = partial.view(StandingsView.CONFERENCE, "AFC").single()
        assertEquals(3, merged.rows.size)
        assertEquals(listOf(1, 2, 3), merged.rows.map { it.pos })
    }

    // ---- finding a team ----

    @Test
    fun `a team is found in its smallest group`() {
        val (group, found) = nfl.find("chiefs")!!
        assertEquals("AFC West", group.name)
        assertEquals("chiefs", found.id)
        assertNull(nfl.find("nobody"))
    }

    @Test
    fun `a place is described by league name when there is one table`() {
        val single = standings(
            leagueId = "soccer/eng.1",
            kind = StandingsKind.TABLE,
            groups = listOf(group("Whatever", null, listOf(row("arsenal", pos = 1)))),
        )
        // The league's own name, not the feed's label for the group.
        assertEquals("1st in Premier League", single.placeText("arsenal"))
    }

    @Test
    fun `a place in a division uses the short division name`() {
        val text = nfl.placeText("chiefs")
        assertEquals("1st in AFC West", text)
        assertNull(nfl.placeText("nobody"))
    }

    // ---- playoff lines ----

    @Test
    fun `a conference view puts the playoff line where it belongs`() {
        assertEquals(listOf(7 to "Playoff line"), nfl.playoffLines(StandingsView.CONFERENCE))
        // A division view has no line: seven places across three divisions means nothing.
        assertTrue(nfl.playoffLines(StandingsView.DIVISION).isEmpty())
    }

    @Test
    fun `the nba has both a playoff and a play-in line`() {
        val nba = standings(
            leagueId = "basketball/nba",
            groups = listOf(group("Eastern Conference", "Eastern Conference", listOf(row("a", seed = 1)))),
        )
        assertEquals(listOf(6 to "Playoffs", 10 to "Play-In"), nba.playoffLines(StandingsView.CONFERENCE))
    }

    @Test
    fun `a league with no playoff structure has no line`() {
        val premier = standings(
            leagueId = "soccer/eng.1",
            groups = listOf(group("Premier League", null, listOf(row("a", pos = 1)))),
        )
        assertTrue(premier.playoffLines(StandingsView.LEAGUE).isEmpty())
    }
}
