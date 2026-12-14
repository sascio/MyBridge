package com.nuvio.app.features.livetv.sports

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveTvSportsExtrasTest {
    private fun json(raw: String): JsonObject = Json.parseToJsonElement(raw).jsonObject

    private val home = TeamInfo("soccer/eng.1", "359", "Arsenal", "Arsenal FC", "ARS")
    private val away = TeamInfo("soccer/eng.1", "368", "Everton", "Everton", "EVE")
    private val game = SportsEvent(
        id = "e1",
        leagueId = "soccer/eng.1",
        title = "Arsenal v Everton",
        startMs = 1_000_000_000L,
        state = GameState.PRE,
        home = Side(home, home = true),
        away = Side(away),
    )

    // ---- team stats

    @Test
    fun `two teams' stats are put side by side`() {
        val root = json(
            """{"boxscore":{"teams":[
                {"homeAway":"home","team":{"id":"359"},"statistics":[
                    {"name":"totalShots","displayName":"Total Shots","displayValue":"14"},
                    {"name":"possessionPct","displayName":"Possession","displayValue":"58.2%"}
                ]},
                {"homeAway":"away","team":{"id":"368"},"statistics":[
                    {"name":"totalShots","displayName":"Total Shots","displayValue":"9"},
                    {"name":"possessionPct","displayName":"Possession","displayValue":"41.8%"}
                ]}
            ]}}""",
        )
        val stats = LiveTvSportsExtras.parse(root, game, Sport.FOOTBALL).stats
        // Football's preferred order puts possession first.
        assertEquals(listOf("POSSESSION", "TOTAL SHOTS"), stats.map { it.label })
        assertEquals("41.8%", stats[0].away)
        assertEquals("58.2%", stats[0].home)
        assertEquals(41.8, stats[0].awayValue)
        assertEquals(58.2, stats[0].homeValue)
    }

    @Test
    fun `a stat with no numeric value has no bar value`() {
        val root = json(
            """{"boxscore":{"teams":[
                {"homeAway":"home","team":{"id":"359"},"statistics":[
                    {"name":"totalShots","displayName":"Total Shots","displayValue":"14"},
                    {"name":"possessionPct","displayName":"Possession","displayValue":"58.2%"}
                ]},
                {"homeAway":"away","team":{"id":"368"},"statistics":[
                    {"name":"totalShots","displayName":"Total Shots","displayValue":"—"},
                    {"name":"possessionPct","displayName":"Possession","displayValue":"41.8%"}
                ]}
            ]}}""",
        )
        val stats = LiveTvSportsExtras.parse(root, game, Sport.FOOTBALL).stats
        val shots = stats.first { it.label == "TOTAL SHOTS" }
        assertEquals("—", shots.away)
        assertNull(shots.awayValue)
        assertEquals(14.0, shots.homeValue)
    }

    @Test
    fun `a grouped stat list is flattened`() {
        val root = json(
            """{"boxscore":{"teams":[
                {"homeAway":"home","team":{"id":"359"},"statistics":[
                    {"name":"batting","stats":[{"name":"hits","displayValue":"7"}]}
                ]},
                {"homeAway":"away","team":{"id":"368"},"statistics":[
                    {"name":"batting","stats":[{"name":"hits","displayValue":"4"}]}
                ]}
            ]}}""",
        )
        val stats = LiveTvSportsExtras.parse(root, game, Sport.BASEBALL).stats
        assertEquals(1, stats.size)
        assertEquals("HITS", stats[0].label)
        assertEquals("4", stats[0].away)
    }

    @Test
    fun `stats are not given when the boxscore has other than two teams`() {
        val root = json("""{"boxscore":{"teams":[{"homeAway":"home","team":{"id":"359"},"statistics":[]}]}}""")
        assertTrue(LiveTvSportsExtras.parse(root, game, Sport.FOOTBALL).stats.isEmpty())
    }

    @Test
    fun `at most six stats are shown`() {
        val statsArray = (1..10).joinToString(",") { """{"name":"s$it","displayName":"S$it","displayValue":"$it"}""" }
        val root = json(
            """{"boxscore":{"teams":[
                {"homeAway":"home","team":{"id":"359"},"statistics":[$statsArray]},
                {"homeAway":"away","team":{"id":"368"},"statistics":[$statsArray]}
            ]}}""",
        )
        assertEquals(6, LiveTvSportsExtras.parse(root, game, Sport.TENNIS).stats.size)
    }

    @Test
    fun `a time stat is compared in minutes`() {
        val root = json(
            """{"boxscore":{"teams":[
                {"homeAway":"home","team":{"id":"359"},"statistics":[
                    {"name":"possessionTime","displayName":"Possession Time","displayValue":"32:12"},
                    {"name":"totalShots","displayName":"Total Shots","displayValue":"1"},
                    {"name":"rushingYards","displayName":"Rushing Yards","displayValue":"1"},
                    {"name":"turnovers","displayName":"Turnovers","displayValue":"1"}
                ]},
                {"homeAway":"away","team":{"id":"368"},"statistics":[
                    {"name":"possessionTime","displayName":"Possession Time","displayValue":"27:48"},
                    {"name":"totalShots","displayName":"Total Shots","displayValue":"1"},
                    {"name":"rushingYards","displayName":"Rushing Yards","displayValue":"1"},
                    {"name":"turnovers","displayName":"Turnovers","displayValue":"1"}
                ]}
            ]}}""",
        )
        val time = LiveTvSportsExtras.parse(root, game, Sport.AMERICAN_FOOTBALL).stats.first { it.label == "POSSESSION TIME" }
        assertEquals(32 * 60 + 12.0, time.homeValue)
        assertEquals(27 * 60 + 48.0, time.awayValue)
    }

    // ---- leaders

    @Test
    fun `a leader is named with its line and team`() {
        val root = json(
            """{"leaders":[{"team":{"id":"359"},"leaders":[
                {"shortDisplayName":"Passing Yards","leaders":[
                    {"displayValue":"22/31, 236 YDS, 1 TD","athlete":{"displayName":"Patrick Mahomes"}}
                ]}
            ]}]}""",
        )
        val p = LiveTvSportsExtras.parse(root, game, Sport.AMERICAN_FOOTBALL).performers
        assertEquals(1, p.size)
        assertEquals("PASSING", p[0].category)
        assertEquals("Patrick Mahomes", p[0].name)
        assertEquals("22/31, 236 YDS, 1 TD", p[0].line)
        assertEquals("359", p[0].teamId)
    }

    // ---- form

    @Test
    fun `form is newest last and at most five`() {
        val root = json(
            """{"lastFiveGames":[{"team":{"id":"359","displayName":"Arsenal"},"events":[
                {"gameResult":"L"},{"gameResult":"W"},{"gameResult":"D"},{"gameResult":"W"}
            ]}]}""",
        )
        val form = LiveTvSportsExtras.parse(root, game, Sport.FOOTBALL).form
        assertEquals(1, form.size)
        assertEquals(listOf("W", "D", "W", "L"), form[0].results)
        assertEquals("Arsenal", form[0].team)
    }

    @Test
    fun `a team with no results has no form row`() {
        val root = json("""{"lastFiveGames":[{"team":{"id":"359"},"events":[]}]}""")
        assertTrue(LiveTvSportsExtras.parse(root, game, Sport.FOOTBALL).form.isEmpty())
    }

    // ---- meetings

    @Test
    fun `an earlier meeting names the home team first`() {
        val root = json(
            """{"headToHeadGames":[{"team":{"id":"359","displayName":"Arsenal"},"events":[
                {"homeTeamId":"368","homeTeamScore":"0","awayTeamScore":"2",
                 "opponent":{"id":"368","displayName":"Everton"},"gameDate":"2025-03-15T15:00Z"}
            ]}]}""",
        )
        val m = LiveTvSportsExtras.parse(root, game, Sport.FOOTBALL).meetings
        assertEquals(1, m.size)
        assertEquals("Everton 0–2 Arsenal", m[0].text)
        assertNotNull(m[0].dateMs)
    }

    @Test
    fun `an earlier meeting with the team at home is named the other way`() {
        val root = json(
            """{"headToHeadGames":[{"team":{"id":"359","displayName":"Arsenal"},"events":[
                {"homeTeamId":"359","homeTeamScore":"3","awayTeamScore":"1",
                 "opponent":{"id":"368","displayName":"Everton"}}
            ]}]}""",
        )
        assertEquals("Arsenal 3–1 Everton", LiveTvSportsExtras.parse(root, game, Sport.FOOTBALL).meetings[0].text)
    }

    @Test
    fun `a meeting with only a score line still reads`() {
        val root = json(
            """{"headToHeadGames":[{"team":{"id":"359","displayName":"Arsenal"},"events":[
                {"score":"2-1","opponent":{"id":"368","displayName":"Everton"}}
            ]}]}""",
        )
        assertEquals("Arsenal 2-1 Everton", LiveTvSportsExtras.parse(root, game, Sport.FOOTBALL).meetings[0].text)
    }

    @Test
    fun `a meeting with no score at all is dropped`() {
        val root = json(
            """{"headToHeadGames":[{"team":{"id":"359"},"events":[{"opponent":{"id":"368"}}]}]}""",
        )
        assertTrue(LiveTvSportsExtras.parse(root, game, Sport.FOOTBALL).meetings.isEmpty())
    }

    @Test
    fun `at most three meetings are shown`() {
        val events = (1..6).joinToString(",") {
            """{"homeTeamId":"359","homeTeamScore":"1","awayTeamScore":"0","opponent":{"id":"368"}}"""
        }
        val root = json("""{"headToHeadGames":[{"team":{"id":"359"},"events":[$events]}]}""")
        assertEquals(3, LiveTvSportsExtras.parse(root, game, Sport.FOOTBALL).meetings.size)
    }

    // ---- line-ups

    @Test
    fun `a line-up needs at least five starters`() {
        fun roster(count: Int) = (1..count).joinToString(",") {
            """{"starter":true,"jersey":"$it","athlete":{"shortName":"Player $it"}}"""
        }
        val root = json(
            """{"rosters":[
                {"team":{"id":"359","displayName":"Arsenal"},"formation":"4-3-3","roster":[${roster(11)}]},
                {"team":{"id":"368","displayName":"Everton"},"roster":[${roster(3)}]}
            ]}""",
        )
        val l = LiveTvSportsExtras.parse(root, game, Sport.FOOTBALL).lineups
        assertEquals(1, l.size)
        assertEquals("Arsenal", l[0].team)
        assertEquals("4-3-3", l[0].formation)
        assertEquals("1 Player 1", l[0].players[0])
    }

    @Test
    fun `a substitute is not in the starting line-up`() {
        val starters = (1..5).joinToString(",") {
            """{"starter":true,"jersey":"$it","athlete":{"shortName":"Player $it"}}"""
        }
        val root = json(
            """{"rosters":[{"team":{"id":"359"},"roster":[$starters,{"starter":false,"jersey":"99","athlete":{"shortName":"Sub"}}]}]}""",
        )
        val l = LiveTvSportsExtras.parse(root, game, Sport.FOOTBALL).lineups
        assertEquals(5, l[0].players.size)
    }

    // ---- table

    @Test
    fun `a league table is read with the columns football uses`() {
        val root = json(
            """{"standings":{"groups":[{"header":"Premier League","standings":{"entries":[
                {"team":"Arsenal","stats":[
                    {"name":"gamesPlayed","displayValue":"20"},{"name":"points","displayValue":"45"},
                    {"name":"pointDifferential","displayValue":"+28"},{"name":"rank","displayValue":"1"}
                ]},
                {"team":"Everton","stats":[
                    {"name":"gamesPlayed","displayValue":"20"},{"name":"points","displayValue":"22"},
                    {"name":"pointDifferential","displayValue":"-6"},{"name":"rank","displayValue":"15"}
                ]}
            ]}}]}}""",
        )
        val e = LiveTvSportsExtras.parse(root, game, Sport.FOOTBALL)
        assertEquals("Premier League", e.tableTitle)
        assertEquals(listOf("P", "GD", "Pts"), e.tableHead)
        assertEquals("Arsenal", e.table[0].team)
        assertEquals("20", e.table[0].a)
        assertEquals("+28", e.table[0].b)
        assertEquals("45", e.table[0].c)
        assertTrue(e.table.any { it.mine })
    }

    @Test
    fun `a league table without points is read as wins and losses`() {
        val root = json(
            """{"standings":{"groups":[{"standings":{"entries":[
                {"team":"Lakers","stats":[
                    {"name":"wins","displayValue":"30"},{"name":"losses","displayValue":"10"},
                    {"name":"winPercent","displayValue":".750"}
                ]}
            ]}}]}}""",
        )
        val e = LiveTvSportsExtras.parse(root, game, Sport.BASKETBALL)
        assertEquals(listOf("W", "L", "PCT"), e.tableHead)
        assertEquals("30", e.table[0].a)
        assertEquals(".750", e.table[0].c)
    }

    @Test
    fun `a table row with no team is marked unknown`() {
        val root = json(
            """{"standings":{"groups":[{"standings":{"entries":[
                {"stats":[{"name":"wins","displayValue":"1"},{"name":"losses","displayValue":"1"},
                          {"name":"winPercent","displayValue":".500"}]}
            ]}}]}}""",
        )
        assertEquals("?", LiveTvSportsExtras.parse(root, game, Sport.BASKETBALL).table[0].team)
    }

    @Test
    fun `the table is the top three plus each of this game's teams`() {
        val rows = (1..12).joinToString(",") { i ->
            """{"team":"Team $i","stats":[
                {"name":"wins","displayValue":"$i"},{"name":"losses","displayValue":"1"},
                {"name":"winPercent","displayValue":".$i"}
            ]}"""
        }
        val root = json("""{"standings":{"groups":[{"standings":{"entries":[$rows]}}]}}""")
        val e = LiveTvSportsExtras.parse(root, game, Sport.BASKETBALL)
        // The top three, and nobody else: neither team of this game is in the table.
        assertEquals(listOf("Team 1", "Team 2", "Team 3"), e.table.map { it.team })
    }

    // ---- match info

    @Test
    fun `the ground, the city and the referee are read`() {
        val root = json(
            """{"gameInfo":{
                "venue":{"fullName":"Emirates Stadium","address":{"city":"London","country":"GB"}},
                "weather":{"temperature":"12","displayValue":"Partly cloudy"},
                "officials":[{"displayName":"M Oliver","order":1},{"displayName":"A Madley","order":2}],
                "attendance":"60000"
            }}""",
        )
        val e = LiveTvSportsExtras.parse(root, game, Sport.FOOTBALL)
        assertEquals("Emirates Stadium", e.venue)
        assertEquals("London, GB", e.city)
        assertEquals(12, e.tempF)
        assertEquals("Partly cloudy", e.conditions)
        assertEquals("M Oliver", e.referee)
        assertEquals(60000, e.attendance)
        assertTrue(e.hasMatchInfo)
    }

    @Test
    fun `the referee is the one named, not merely the first`() {
        val root = json(
            """{"gameInfo":{"officials":[
                {"displayName":"Assistant One","order":1,"position":{"name":"Assistant"}},
                {"displayName":"The Referee","order":2,"position":{"name":"Referee"}}
            ]}}""",
        )
        assertEquals("The Referee", LiveTvSportsExtras.parse(root, game, Sport.FOOTBALL).referee)
    }

    @Test
    fun `no match info means no match info`() {
        assertFalse(LiveTvSportsExtras.parse(json("{}"), game, Sport.FOOTBALL).hasMatchInfo)
    }

    @Test
    fun `a weather condition that is only a number is not shown`() {
        val root = json("""{"gameInfo":{"weather":{"conditionId":"2"}}}""")
        assertNull(LiveTvSportsExtras.parse(root, game, Sport.FOOTBALL).conditions)
    }

    // ---- odds

    @Test
    fun `a prediction gives each side's chance`() {
        val root = json(
            """{"predictor":{"homeTeam":{"gameProjection":"55.0"},"awayTeam":{"gameProjection":"20.0"},"tieProjection":"25.0"}}""",
        )
        val e = LiveTvSportsExtras.parse(root, game, Sport.FOOTBALL)
        assertEquals(55.0, e.homeWin)
        assertEquals(20.0, e.awayWin)
        assertEquals(25.0, e.draw)
        assertTrue(e.hasOdds)
    }

    @Test
    fun `the draw is the remainder when only the two sides are given`() {
        val root = json("""{"predictor":{"homeTeam":{"gameProjection":"60"},"awayTeam":{"gameProjection":"20"}}}""")
        assertEquals(20.0, LiveTvSportsExtras.parse(root, game, Sport.FOOTBALL).draw)
    }

    @Test
    fun `a win probability during the game overrides the prediction`() {
        val root = json(
            """{"predictor":{"homeTeam":{"gameProjection":"55"},"awayTeam":{"gameProjection":"20"}},
                "winprobability":[
                    {"homeWinPercentage":0.55},{"homeWinPercentage":0.20},{"homeWinPercentage":0.70}
                ]}""",
        )
        val e = LiveTvSportsExtras.parse(root, game, Sport.FOOTBALL)
        assertEquals(70.0, e.homeWin)
        assertEquals(30.0, e.awayWin)
    }

    @Test
    fun `a win history is sampled to sixty points`() {
        val points = (0 until 200).joinToString(",") { """{"homeWinPercentage":${it / 200.0}}""" }
        val root = json("""{"winprobability":[$points]}""")
        assertEquals(60, LiveTvSportsExtras.parse(root, game, Sport.FOOTBALL).winHistory.size)
    }

    @Test
    fun `a short win history is kept whole`() {
        val root = json("""{"winprobability":[{"homeWinPercentage":0.1},{"homeWinPercentage":0.9}]}""")
        assertEquals(listOf(0.1f, 0.9f), LiveTvSportsExtras.parse(root, game, Sport.FOOTBALL).winHistory)
    }

    @Test
    fun `no odds at all means no odds`() {
        val e = LiveTvSportsExtras.parse(json("{}"), game, Sport.FOOTBALL)
        assertFalse(e.hasOdds)
        assertNull(e.homeWin)
        assertTrue(e.winHistory.isEmpty())
    }

    @Test
    fun `one part failing does not lose the others`() {
        // A boxscore that is not an object at all, beside a perfectly good prediction.
        val root = json("""{"boxscore":"nope","predictor":{"homeTeam":{"gameProjection":"55"},"awayTeam":{"gameProjection":"20"}}}""")
        val e = LiveTvSportsExtras.parse(root, game, Sport.FOOTBALL)
        assertEquals(55.0, e.homeWin)
    }
}
