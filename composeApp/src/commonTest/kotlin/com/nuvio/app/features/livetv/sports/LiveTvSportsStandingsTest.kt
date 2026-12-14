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

    // ---- form ----

    private fun played(id: String, homeScore: String, awayScore: String) = SportsEvent(
        id = id,
        leagueId = "soccer/eng.1",
        startMs = 1_000L,
        state = GameState.POST,
        title = "H v A",
        home = Side(team = TeamInfo("soccer/eng.1", "H", "Home", "Home", "HOM"), score = homeScore),
        away = Side(team = TeamInfo("soccer/eng.1", "A", "Away", "Away", "AWY"), score = awayScore),
    )

    @Test
    fun `form reads the last five results, oldest first`() {
        val events = (1..7).map { n ->
            // Home wins them all; the away side loses them all.
            played("g$n", homeScore = "2", awayScore = "0").copy(startMs = n.toLong())
        }
        val form = Standings.formFrom(events, "soccer/eng.1")
        assertEquals("WWWWW", form["H"], "only the last five, and all wins")
        assertEquals("LLLLL", form["A"])
    }

    @Test
    fun `form counts a draw and follows the scores not the names`() {
        val events = listOf(
            played("g1", homeScore = "1", awayScore = "3"), // away wins
            played("g2", homeScore = "2", awayScore = "2"), // draw
        ).mapIndexed { i, e -> e.copy(startMs = i.toLong()) }
        val form = Standings.formFrom(events, "soccer/eng.1")
        assertEquals("LD", form["H"])
        assertEquals("WD", form["A"])
    }

    @Test
    fun `a game from another league is ignored`() {
        val other = played("g1", "2", "0").copy(leagueId = "soccer/esp.1")
        assertTrue(Standings.formFrom(listOf(other), "soccer/eng.1").isEmpty())
    }

    @Test
    fun `a game that has not finished gives no form`() {
        val live = played("g1", "2", "0").copy(state = GameState.LIVE)
        assertTrue(Standings.formFrom(listOf(live), "soccer/eng.1").isEmpty())
    }

    @Test
    fun `a game with no score gives no form`() {
        val noScore = played("g1", "2", "0").copy(home = Side(team = TeamInfo("soccer/eng.1", "H", "H", "H", "H")))
        assertTrue(Standings.formFrom(listOf(noScore), "soccer/eng.1").isEmpty())
    }

    @Test
    fun `form is added only where the feed has none`() {
        val withOwn = standings(
            leagueId = "soccer/eng.1",
            groups = listOf(
                group("PL", null, listOf(row("a").copy(form = "WWWWW"), row("b"))),
            ),
        )
        val after = Standings.withForm(withOwn, mapOf("a" to "LD", "b" to "WW"))
        // The feed's own form wins for a; only b is filled in.
        assertEquals("WWWWW", after.groups.single().rows[0].form)
        assertEquals("WW", after.groups.single().rows[1].form)
    }

    @Test
    fun `racing tables take no form`() {
        val racing = standings(leagueId = "racing/f1", kind = StandingsKind.RACING, groups = listOf(group("F1", null, listOf(row("a")))))
        assertEquals(racing, Standings.withForm(racing, mapOf("a" to "WWWWW")))
    }

    // ---- place changes ----

    @Test
    fun `a first save records the table and moves nothing`() {
        val table = standings(
            leagueId = "soccer/eng.1",
            kind = StandingsKind.TABLE,
            groups = listOf(group("PL", null, listOf(row("a", pos = 1), row("b", pos = 2)))),
        )
        val (after, memory) = Standings.withChanges(table, memory = null)
        // Nothing to compare with yet.
        assertTrue(after.groups.single().rows.all { it.change == null })
        assertTrue(memory.isNotBlank())
    }

    @Test
    fun `a place move is reported once a round has been played`() {
        fun table(posA: Int, posB: Int, gamesA: Int) = standings(
            leagueId = "soccer/eng.1",
            kind = StandingsKind.TABLE,
            groups = listOf(
                group(
                    "PL",
                    null,
                    listOf(
                        row("a", pos = posA).copy(values = mapOf("gamesPlayed" to "$gamesA")),
                        row("b", pos = posB).copy(values = mapOf("gamesPlayed" to "$gamesA")),
                    ),
                ),
            ),
        )
        // Round one: a is first.
        val (_, memory1) = Standings.withChanges(table(posA = 1, posB = 2, gamesA = 10), null)
        // Round two: a game was played and b is now first.
        val (after, _) = Standings.withChanges(table(posA = 2, posB = 1, gamesA = 11), memory1)
        val rows = after.groups.single().rows
        assertEquals(-1, rows.first { it.id == "a" }.change, "a fell one place")
        assertEquals(1, rows.first { it.id == "b" }.change, "b rose one place")
    }

    @Test
    fun `no move is reported when no round has been played`() {
        fun table(posA: Int) = standings(
            leagueId = "soccer/eng.1",
            kind = StandingsKind.TABLE,
            groups = listOf(
                group("PL", null, listOf(row("a", pos = posA).copy(values = mapOf("gamesPlayed" to "10")), row("b", pos = 2).copy(values = mapOf("gamesPlayed" to "10")))),
            ),
        )
        val (_, memory1) = Standings.withChanges(table(posA = 1), null)
        // Same round, positions changed by a correction: no round has passed, so no move.
        val (after, _) = Standings.withChanges(table(posA = 2), memory1)
        assertTrue(after.groups.single().rows.all { it.change == null })
    }

    // ---- AFCON qualifying ----

    private fun cafRow(id: String, name: String, pos: Int, points: Int, played: Int) = StandingsRow(
        id = id,
        name = name,
        shortName = name,
        abbr = name.take(3).uppercase(),
        logo = null,
        pos = pos,
        values = mapOf("points" to "$points", "gamesPlayed" to "$played"),
    )

    private fun cafTable(rows: List<StandingsRow>) = standings(
        leagueId = "soccer/caf.nations_qual",
        kind = StandingsKind.TABLE,
        groups = listOf(group("Group A", "Group A", rows)),
    )

    @Test
    fun `a team that can no longer be caught has qualified`() {
        // Four teams, one game left. Egypt on 15 cannot be reached by the third place's best case.
        val table = cafTable(
            listOf(
                cafRow("egy", "Egypt", 1, 15, 5),
                cafRow("gha", "Ghana", 2, 9, 5),
                cafRow("ang", "Angola", 3, 6, 5),
                cafRow("nig", "Niger", 4, 0, 5),
            ),
        )
        val rows = Standings.withQualifying(table).groups.single().rows
        assertEquals("Qualified for the finals", rows.first { it.id == "egy" }.zone?.label)
        assertEquals("In a qualifying place", rows.first { it.id == "gha" }.zone?.label)
        assertEquals("Can't qualify", rows.first { it.id == "nig" }.zone?.label)
    }

    @Test
    fun `once the group has finished the top two are through`() {
        val table = cafTable(
            listOf(
                cafRow("egy", "Egypt", 1, 16, 6),
                cafRow("gha", "Ghana", 2, 11, 6),
                cafRow("ang", "Angola", 3, 7, 6),
                cafRow("nig", "Niger", 4, 1, 6),
            ),
        )
        val rows = Standings.withQualifying(table).groups.single().rows
        assertEquals("Qualified for the finals", rows[0].zone?.label)
        assertEquals("Qualified for the finals", rows[1].zone?.label)
        assertEquals("Can't qualify", rows[2].zone?.label)
    }

    @Test
    fun `a host is through whatever happens, and only one other place remains`() {
        val table = cafTable(
            listOf(
                cafRow("ken", "Kenya", 1, 12, 5),
                cafRow("gha", "Ghana", 2, 10, 5),
                cafRow("ang", "Angola", 3, 7, 5),
                cafRow("nig", "Niger", 4, 1, 5),
            ),
        )
        val rows = Standings.withQualifying(table).groups.single().rows
        assertEquals("Qualified as hosts", rows.first { it.id == "ken" }.zone?.label)
        // With a host in the group only the best of the rest goes through.
        assertEquals("In a qualifying place", rows.first { it.id == "gha" }.zone?.label)
    }

    @Test
    fun `another league is left exactly as it was`() {
        val premier = standings(
            leagueId = "soccer/eng.1",
            kind = StandingsKind.TABLE,
            groups = listOf(group("PL", null, listOf(row("a", pos = 1)))),
        )
        assertTrue(Standings.withQualifying(premier) === premier)
    }

    // ---- colours ----

    @Test
    fun `a zone colour is chosen from its label`() {
        assertEquals(0xFFE53935, Standings.zoneColor("Relegation"))
        assertEquals(0xFF2B7DE9, Standings.zoneColor("Champions League"))
        assertEquals(0xFFF39C12, Standings.zoneColor("Europa League"))
        assertEquals(0xFF27AE60, Standings.zoneColor("Europa Conference League"))
        assertEquals(0xFF8E6CEF, Standings.zoneColor("Playoffs"))
        assertEquals(0xFF2E9E5B, Standings.zoneColor("Promotion"))
        // The conference check must come before the Europa one, or a Conference League place is
        // coloured as a Europa League place.
        assertEquals(0xFF27AE60, Standings.zoneColor("Conference League"))
    }

    @Test
    fun `a feed colour is read, including its doubled hash`() {
        assertEquals(0xFF81D6AC, Standings.parseColor("#81D6AC"))
        assertEquals(0xFFB5E7CE, Standings.parseColor("##B5E7CE"))
        assertNull(Standings.parseColor("#fff"))
        assertNull(Standings.parseColor("not a colour"))
        assertNull(Standings.parseColor(null))
    }

    @Test
    fun `a decimal keeps one place`() {
        // A games-behind figure is shown as "-3.5", not "-3" and not "-3.5000001".
        assertEquals("-3.5", Standings.fmt(-3.5))
        assertEquals("3", Standings.fmt(3.0))
        assertEquals("-0.5", Standings.fmt(-0.5))
        assertEquals("-12.3", Standings.fmt(-12.25))
        assertEquals("2.5", Standings.fmt(2.5))
    }
}
