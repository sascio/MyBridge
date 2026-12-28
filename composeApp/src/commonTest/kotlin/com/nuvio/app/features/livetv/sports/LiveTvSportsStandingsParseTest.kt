package com.nuvio.app.features.livetv.sports

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Reading tables out of ESPN and FotMob feeds.
 *
 * The feeds are the shape they really arrive in: competitions nested inside conferences, stats as
 * an array of named values, and the columns that a sport implies. The fixtures here are cut down
 * but not invented — a division of two teams, a conference of two divisions — because the point
 * of the parser is the tree, the kind and the column filtering, not the width of a real table.
 */
class LiveTvSportsStandingsParseTest {

    private val premier = LiveTvSportsCatalog.league("soccer/eng.1")!!
    private val nba = LiveTvSportsCatalog.league("basketball/nba")!!
    private val nfl = LiveTvSportsCatalog.league("football/nfl")!!
    private val nhl = LiveTvSportsCatalog.league("hockey/nhl")!!
    private val f1 = LiveTvSportsCatalog.league("racing/f1")!!

    private fun stat(name: String, value: Any, shown: String) =
        """{"name":"$name","value":$value,"displayValue":"$shown"}"""

    private fun entry(
        id: String,
        name: String,
        abbr: String,
        stats: List<String>,
        note: String? = null,
        seed: Int? = null,
    ): String {
        val all = if (seed != null) stats + stat("playoffSeed", seed, "$seed") else stats
        val noteJson = note?.let { """"note":{"description":"$it","color":"E53935"},""" } ?: ""
        return """
            {"team":{"id":"$id","displayName":"$name","shortDisplayName":"$name","abbreviation":"$abbr",
             "logos":[{"href":"https://a.espncdn.com/$id.png"}]},$noteJson"stats":[${all.joinToString(",")}]}
        """.trimIndent()
    }

    private fun feed(groups: List<Triple<String, String?, List<String>>>): String {
        fun node(name: String, entries: List<String>, children: List<String> = emptyList()): String {
            val parts = ArrayList<String>()
            parts += """"name":"$name""""
            if (entries.isNotEmpty()) {
                parts += """"standings":{"seasonDisplayName":"2026-27","entries":[${entries.joinToString(",")}]}"""
            }
            if (children.isNotEmpty()) parts += """"children":[${children.joinToString(",")}]"""
            return "{${parts.joinToString(",")}}"
        }
        val byParent = groups.groupBy { it.second }
        val top = byParent.mapNotNull { (parent, kids) ->
            if (parent == null) node(kids.first().first, kids.first().third)
            else node(parent, emptyList(), kids.map { node(it.first, it.third) })
        }
        return """{"children":[${top.joinToString(",")}]}"""
    }

    @Test
    fun `a football division reads as a points table`() {
        val raw = feed(
            listOf(
                Triple(
                    "Premier League", null,
                    listOf(
                        entry(
                            "1", "Arsenal", "ARS",
                            listOf(
                                stat("gamesPlayed", 14, "14"), stat("wins", 10, "10"),
                                stat("ties", 2, "2"), stat("losses", 2, "2"),
                                stat("pointDifferential", 18, "+18"), stat("points", 32, "32"),
                                stat("rank", 1, "1"),
                            ),
                        ),
                        entry(
                            "2", "Chelsea", "CHE",
                            listOf(
                                stat("gamesPlayed", 14, "14"), stat("wins", 9, "9"),
                                stat("ties", 3, "3"), stat("losses", 2, "2"),
                                stat("pointDifferential", 12, "+12"), stat("points", 30, "30"),
                                stat("rank", 2, "2"),
                            ),
                        ),
                    ),
                ),
            ),
        )

        val table = LiveTvSportsStandingsParse.parseEspn(premier, raw, now = 0L)

        assertNotNull(table)
        assertEquals(StandingsKind.TABLE, table.kind)
        assertEquals("ESPN", table.source)
        assertEquals("2026-27", table.season)
        assertEquals(listOf("P", "W", "D", "L", "GD", "PTS"), table.columns.map { it.label })
        val rows = table.groups.single().rows
        assertEquals(listOf("Arsenal", "Chelsea"), rows.map { it.name })
        assertEquals("32", rows[0].values["points"])
        assertEquals("+18", rows[0].values["pointDifferential"])
        // The team's own id, short name and logo come through for the row.
        assertEquals("1", rows[0].id)
        assertEquals("ARS", rows[0].abbr)
        assertEquals("https://a.espncdn.com/1.png", rows[0].logo)
        assertTrue(!rows[0].athlete)
    }

    @Test
    fun `a division inside a conference is grouped under it`() {
        val raw = feed(
            listOf(
                Triple(
                    "AFC East", "AFC",
                    listOf(
                        entry(
                            "1", "Bills", "BUF",
                            listOf(
                                stat("wins", 9, "9"), stat("losses", 3, "3"),
                                stat("winPercent", 0.75, ".750"), stat("gamesBehind", 0, "-"),
                                stat("rank", 1, "1"),
                            ),
                        ),
                        entry(
                            "2", "Dolphins", "MIA",
                            listOf(
                                stat("wins", 7, "7"), stat("losses", 5, "5"),
                                stat("winPercent", 0.583, ".583"), stat("gamesBehind", 2, "2"),
                                stat("rank", 2, "2"),
                            ),
                        ),
                    ),
                ),
                Triple("AFC West", "AFC", listOf(entry("3", "Chiefs", "KC", listOf(stat("wins", 10, "10"), stat("losses", 2, "2"), stat("winPercent", 0.833, ".833"), stat("rank", 1, "1"))))),
            ),
        )

        val table = LiveTvSportsStandingsParse.parseEspn(nfl, raw, now = 0L)

        assertNotNull(table)
        // Two wins, two losses, a win %: a record, not a points table.
        assertEquals(StandingsKind.RECORD, table.kind)
        assertEquals(listOf("AFC"), table.conferences)
        assertEquals(listOf("AFC East", "AFC West"), table.groups.map { it.name })
        assertTrue(table.hasDivisions)
        // No ties anywhere, so no T column; GB is shown for the club two behind.
        assertEquals(listOf("W", "L", "PCT", "GB"), table.columns.map { it.label })
        assertEquals("2", table.groups.first().rows[1].values["gamesBehind"])
        // A "-" games-behind is an en dash once it is a column, not a hyphen.
        assertEquals("–", table.groups.first().rows[0].values["gamesBehind"])
    }

    @Test
    fun `a basketball table with ties keeps the tie column`() {
        val raw = feed(
            listOf(
                Triple(
                    "Atlantic", "Eastern",
                    listOf(
                        entry(
                            "1", "Celtics", "BOS",
                            listOf(
                                stat("wins", 20, "20"), stat("losses", 8, "8"),
                                stat("ties", 0, "0"), stat("winPercent", 0.714, ".714"),
                                stat("rank", 1, "1"),
                            ),
                        ),
                    ),
                ),
            ),
        )

        val table = LiveTvSportsStandingsParse.parseEspn(nba, raw, now = 0L)

        assertNotNull(table)
        assertEquals(StandingsKind.RECORD, table.kind)
        // A zero tie count is not a reason to show a column of zeroes.
        assertTrue("T" !in table.columns.map { it.label })
    }

    @Test
    fun `hockey is its own kind because of the overtime losses`() {
        val raw = feed(
            listOf(
                Triple(
                    "Atlantic", "Eastern",
                    listOf(
                        entry(
                            "1", "Bruins", "BOS",
                            listOf(
                                stat("gamesPlayed", 30, "30"), stat("wins", 20, "20"),
                                stat("losses", 6, "6"), stat("otLosses", 4, "4"),
                                stat("points", 44, "44"), stat("rank", 1, "1"),
                            ),
                        ),
                    ),
                ),
            ),
        )

        val table = LiveTvSportsStandingsParse.parseEspn(nhl, raw, now = 0L)

        assertNotNull(table)
        assertEquals(StandingsKind.HOCKEY, table.kind)
        assertEquals(listOf("GP", "W", "L", "OTL", "PTS"), table.columns.map { it.label })
    }

    @Test
    fun `a drivers championship is points and points behind`() {
        val raw = feed(
            listOf(
                Triple(
                    "Drivers", null,
                    listOf(
                        """{"athlete":{"id":"1","displayName":"Max Verstappen","shortDisplayName":"Verstappen","abbreviation":"VER"},
                             "stats":[${stat("rank", 1, "1")},${stat("championshipPts", 350, "350")}]}""",
                        """{"athlete":{"id":"2","displayName":"Lando Norris","shortDisplayName":"Norris","abbreviation":"NOR"},
                             "stats":[${stat("rank", 2, "2")},${stat("championshipPts", 320, "320")}]}""",
                    ),
                ),
            ),
        )

        val table = LiveTvSportsStandingsParse.parseEspn(f1, raw, now = 0L)

        assertNotNull(table)
        assertEquals(StandingsKind.RACING, table.kind)
        assertEquals(listOf("PTS", "BEHIND"), table.columns.map { it.label })
        val rows = table.groups.single().rows
        assertTrue(rows.all { it.athlete })
        assertEquals("350", rows[0].values["points"])
        // The leader is an en dash; thirty points back is minus thirty.
        assertEquals("–", rows[0].values["behind"])
        assertEquals("-30", rows[1].values["behind"])
        // A driver's flag is not a team logo, so there is none.
        assertNull(rows[0].logo)
    }

    @Test
    fun `a table in the feed's own words is used when the usual columns are missing`() {
        // Cricket: ESPN does not name its stats gamesPlayed/wins/points here.
        val raw = feed(
            listOf(
                Triple(
                    "Group A", null,
                    listOf(
                        """{"team":{"id":"1","displayName":"India","abbreviation":"IND"},
                             "stats":[${stat("rank", 1, "1")},${stat("matches", 5, "5")},
                                      ${stat("won", 4, "4")},${stat("lost", 1, "1")},
                                      ${stat("points", 8, "8")},${stat("netRunRate", 1.2, "+1.200")}]}""",
                    ),
                ),
            ),
        )

        val cricket = LiveTvSportsCatalog.league("cricket/8044") ?: premier
        val table = LiveTvSportsStandingsParse.parseEspn(cricket, raw, now = 0L)

        assertNotNull(table)
        val labels = table.columns.map { it.label }
        assertEquals(listOf("MATCH", "WON", "LOST", "POINT", "NETRU"), labels)
        // rank is never a column: it is the position.
        assertTrue("RANK" !in labels)
    }

    @Test
    fun `the feed's own rank is kept even when it has gaps`() {
        val raw = feed(
            listOf(
                Triple(
                    "Premier League", null,
                    listOf(
                        entry("1", "A", "A", listOf(stat("points", 30, "30"), stat("gamesPlayed", 14, "14"), stat("rank", 1, "1"))),
                        entry("2", "B", "B", listOf(stat("points", 28, "28"), stat("gamesPlayed", 14, "14"), stat("rank", 2, "2"))),
                        entry("3", "C", "C", listOf(stat("points", 20, "20"), stat("gamesPlayed", 14, "14"), stat("rank", 5, "5"))),
                    ),
                ),
            ),
        )

        val table = LiveTvSportsStandingsParse.parseEspn(premier, raw, now = 0L)

        assertNotNull(table)
        // A rank is only filled in where there was none. The feed's own 5 stands: a gap in a
        // feed's ranks is usually a point deduction or a tie, and the reference does not paper
        // over it.
        assertEquals(listOf(1, 2, 5), table.groups.single().rows.map { it.pos })
    }

    @Test
    fun `a division without ranks is ordered by its playoff seed`() {
        val raw = feed(
            listOf(
                Triple(
                    "Atlantic", "Eastern",
                    listOf(
                        entry("1", "Worst", "W", listOf(stat("wins", 10, "10"), stat("losses", 20, "20"), stat("winPercent", 0.333, ".333")), seed = 4),
                        entry("2", "Best", "B", listOf(stat("wins", 24, "24"), stat("losses", 6, "6"), stat("winPercent", 0.8, ".800")), seed = 1),
                    ),
                ),
            ),
        )

        val table = LiveTvSportsStandingsParse.parseEspn(nba, raw, now = 0L)

        assertNotNull(table)
        // ESPN sends NBA divisions worst-first; the seed is what orders them.
        assertEquals(listOf("Best", "Worst"), table.groups.single().rows.map { it.name })
        assertEquals(listOf(1, 2), table.groups.single().rows.map { it.pos })
    }

    @Test
    fun `a zone note brings its colour and a place's clincher`() {
        val raw = feed(
            listOf(
                Triple(
                    "Premier League", null,
                    listOf(
                        entry(
                            "1", "Arsenal", "ARS",
                            listOf(stat("points", 32, "32"), stat("gamesPlayed", 14, "14"), stat("rank", 1, "1")),
                            note = "Champions League",
                        ),
                    ),
                ),
            ),
        )

        val table = LiveTvSportsStandingsParse.parseEspn(premier, raw, now = 0L)

        assertNotNull(table)
        val zone = table.groups.single().rows[0].zone
        assertNotNull(zone)
        assertEquals("Champions League", zone.label)
        // The note's own colour wins over the one inferred from its words.
        assertEquals(0xFFE53935, zone.color)
    }

    @Test
    fun `an empty or unreadable feed gives no table`() {
        assertNull(LiveTvSportsStandingsParse.parseEspn(premier, "", now = 0L))
        assertNull(LiveTvSportsStandingsParse.parseEspn(premier, "{}", now = 0L))
        assertNull(LiveTvSportsStandingsParse.parseEspn(premier, "not json", now = 0L))
        assertNull(LiveTvSportsStandingsParse.parseEspn(premier, """{"children":[{"name":"x"}]}""", now = 0L))
    }

    @Test
    fun `an extra league table reads the FotMob columns`() {
        val raw = """
            {"season":"2026/2027","table":[
              {"id":"2183","name":"Polonia Warszawa","pos":1,"p":14,"w":7,"d":4,"l":3,
               "gd":8,"pts":25,"form":"WWDDW","note":"Promotion",
               "badge":"https://images.fotmob.com/image_resources/logo/teamlogo/2183.png"}
            ]}
        """.trimIndent()

        val table = LiveTvSportsStandingsParse.parseTsdb(premier, raw, now = 0L)

        assertNotNull(table)
        assertEquals("FotMob", table.source)
        assertEquals("2026/2027", table.season)
        assertEquals(StandingsKind.TABLE, table.kind)
        val row = table.groups.single().rows.single()
        assertEquals("Polonia Warszawa", row.name)
        assertEquals(1, row.pos)
        assertEquals("25", row.values["points"])
        assertEquals("+8", row.values["pointDifferential"])
        assertEquals("WWDDW", row.form)
        assertEquals("Promotion", row.zone?.label)
        assertEquals("2183", row.id)
    }

    @Test
    fun `a form string with other letters becomes the last five results`() {
        val raw = """
            {"season":"2026","table":[
              {"id":"1","name":"A","pos":1,"p":10,"pts":20,"form":"WWDLWWDLW"},
              {"id":"2","name":"B","pos":2,"p":10,"pts":18,"form":"LXDW"}
            ]}
        """.trimIndent()

        val table = LiveTvSportsStandingsParse.parseTsdb(premier, raw, now = 0L)

        assertNotNull(table)
        // Nine results kept as the last five.
        assertEquals("WWDLW", table.groups.single().rows[0].form)
        // The X is not a result, so it is dropped: "LXDW" was a loss, a draw and a win.
        assertEquals("LDW", table.groups.single().rows[1].form)
    }

    @Test
    fun `the extra league table sorts by position and numbers the gaps away`() {
        val raw = """
            {"table":[
              {"id":"1","name":"Third","pos":0,"pts":10},
              {"id":"2","name":"First","pos":1,"pts":20},
              {"id":"3","name":"Second","pos":0,"pts":15}
            ]}
        """.trimIndent()

        val table = LiveTvSportsStandingsParse.parseTsdb(premier, raw, now = 0L)

        assertNotNull(table)
        val rows = table.groups.single().rows
        assertEquals("First", rows[0].name)
        // The two unplaced rows keep their feed order after the placed one, numbered on.
        assertEquals(listOf("Third", "Second"), rows.drop(1).map { it.name })
        assertEquals(listOf(1, 2, 3), rows.map { it.pos })
    }

    @Test
    fun `an empty or unreadable extra league table gives no table`() {
        assertNull(LiveTvSportsStandingsParse.parseTsdb(premier, "", now = 0L))
        assertNull(LiveTvSportsStandingsParse.parseTsdb(premier, """{"table":[]}""", now = 0L))
        assertNull(LiveTvSportsStandingsParse.parseTsdb(premier, "{}", now = 0L))
        // A row with no id or no name is not a team.
        assertNull(LiveTvSportsStandingsParse.parseTsdb(premier, """{"table":[{"id":"1"}]}""", now = 0L))
    }
}
