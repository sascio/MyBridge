package com.nuvio.app.features.livetv.sports

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ESPN scoreboard reading, ported from the reference `SportsFeeds`.
 *
 * The payloads here are trimmed to the shape ESPN actually sends, including the awkward parts the
 * reference handled specially: a bare `"null"` string, a score sent as a number or as an object,
 * both sides labelled home, a multi-day tournament, and a race weekend with sessions.
 */
class LiveTvSportsFeedsTest {

    private val football = LiveTvSportsCatalog.league("football/nfl")!!
    private val soccer = LiveTvSportsCatalog.league("soccer/eng.1")!!
    private val tennis = LiveTvSportsCatalog.league("tennis/atp")!!
    private val racing = LiveTvSportsCatalog.league("racing/f1")!!

    // ---- accessor tolerance ----

    @Test
    fun `the literal string null reads as absent`() {
        // ESPN sends this for missing values; without the filter it becomes a team's name.
        val root = Feeds.root("""{"name":"null","other":"Arsenal"}""")
        assertNull(Feeds.str(root, "name"))
        assertEquals("Arsenal", Feeds.str(root, "other"))
    }

    @Test
    fun `a blank field reads as absent`() {
        val root = Feeds.root("""{"name":"   "}""")
        assertNull(Feeds.str(root, "name"))
    }

    @Test
    fun `numbers and booleans read as text`() {
        // org.json's optString did this, and the score field depends on it.
        val root = Feeds.root("""{"score":3,"flag":true}""")
        assertEquals("3", Feeds.str(root, "score"))
        assertEquals("true", Feeds.str(root, "flag"))
    }

    @Test
    fun `a wrong type reads as absent rather than throwing`() {
        val root = Feeds.root("""{"team":{"id":"7"},"list":[1,2]}""")
        assertNull(Feeds.str(root, "team"))
        assertNull(Feeds.obj(root, "list"))
        assertNotNull(Feeds.arr(root, "list"))
    }

    // ---- broadcast ranking ----

    @Test
    fun `national channels lead, and an app never displaces one`() {
        val comp = Feeds.root(
            """
            {"broadcasts":[
              {"market":"away","names":["Away RSN"]},
              {"market":"national","names":["NBC"]},
              {"market":"home","names":["Home RSN"]},
              {"market":"national","names":["Peacock"]}
            ]}
            """,
        )
        val out = LiveTvSportsFeeds.broadcastsOf(comp)
        // National first; within national, the app sorts last. Then home, then away.
        assertEquals(listOf("NBC", "Peacock", "Home RSN", "Away RSN"), out)
    }

    @Test
    fun `an app is demoted, but only against another channel in the same market`() {
        val comp = Feeds.root(
            """
            {"broadcasts":[
              {"market":"national","names":["League Pass"]},
              {"market":"home","names":["ABC"]}
            ]}
            """,
        )
        // Market first, the app flag second: a national app still outranks a home channel,
        // because a national broadcast is the one more viewers can actually get.
        assertEquals(listOf("League Pass", "ABC"), LiveTvSportsFeeds.broadcastsOf(comp))

        // Within one market the app goes last, which is where the demotion matters.
        val sameMarket = Feeds.root(
            """
            {"broadcasts":[
              {"market":"home","names":["League Pass"]},
              {"market":"home","names":["ABC"]}
            ]}
            """,
        )
        assertEquals(listOf("ABC", "League Pass"), LiveTvSportsFeeds.broadcastsOf(sameMarket))
    }

    @Test
    fun `duplicate channels appear once`() {
        val comp = Feeds.root(
            """{"broadcasts":[{"market":"national","names":["ESPN","ESPN"]}]}""",
        )
        assertEquals(listOf("ESPN"), LiveTvSportsFeeds.broadcastsOf(comp))
    }

    @Test
    fun `a station url or a plus sign marks a service`() {
        // The reference's three markers - a trailing " app", a ".com" and "league pass" - plus a
        // trailing "+" for a paid tier. Checked inside one market, because market rank is the
        // first thing that sorts: a service and a station only compete when they rank alike.
        for (service in listOf("cbssports.com", "NBA League Pass", "ESPN+", "NFL app")) {
            val comp = Feeds.root(
                """{"broadcasts":[{"market":"home","names":["$service"]},{"market":"home","names":["ABC"]}]}""",
            )
            assertEquals(listOf("ABC", service), LiveTvSportsFeeds.broadcastsOf(comp))
        }
        // A plain channel name is not a service and keeps its place.
        val plain = Feeds.root(
            """{"broadcasts":[{"market":"home","names":["CBS"]},{"market":"home","names":["ABC"]}]}""",
        )
        assertEquals(listOf("CBS", "ABC"), LiveTvSportsFeeds.broadcastsOf(plain))
    }

    // ---- a two-sided game ----

    private val nflEvent = """
        {
          "id":"401671234",
          "date":"2026-01-01T18:00Z",
          "competitions":[{
            "status":{"period":2,"clock":420.0,"displayClock":"7:00",
                      "type":{"state":"in","name":"STATUS_IN_PROGRESS","shortDetail":"7:00 - 2nd Quarter"}},
            "venue":{"fullName":"Lambeau Field"},
            "broadcasts":[{"market":"national","names":["FOX"]}],
            "competitors":[
              {"homeAway":"home","winner":false,"score":"10",
               "records":[{"summary":"12-4"}],
               "linescores":[{"displayValue":"7"},{"displayValue":"3"}],
               "team":{"id":"9","abbreviation":"GB","shortDisplayName":"Packers",
                       "displayName":"Green Bay Packers","name":"Packers",
                       "color":"203731","alternateColor":"FFB612","location":"Green Bay"}},
              {"homeAway":"away","winner":false,"score":"14",
               "linescores":[{"displayValue":"7"},{"displayValue":"7"}],
               "team":{"id":"3","abbreviation":"CHI","shortDisplayName":"Bears",
                       "displayName":"Chicago Bears","name":"Bears","color":"0B162A"}}
            ]
          }]
        }
    """.trimIndent()

    @Test
    fun `a live game reads with both sides, scores and period lines`() {
        val event = assertNotNull(LiveTvSportsFeeds.parseEvent(football, Feeds.root(nflEvent)!!, nowMs = 1_000L))
        assertEquals(GameState.LIVE, event.state)
        assertEquals("espn:football/nfl:401671234", event.id)
        assertEquals("10", event.home?.score)
        assertEquals("14", event.away?.score)
        assertEquals(listOf("7", "3"), event.home?.periods)
        assertEquals("Packers", event.home?.team?.name)
        assertEquals("12-4", event.home?.record)
        assertTrue(event.home?.home == true)
        assertEquals(listOf("FOX"), event.broadcasts)
        assertEquals("Lambeau Field", event.subtitle)
        // American sports read "Away at Home".
        assertEquals("Bears at Packers", event.title)
    }

    @Test
    fun `a live clock at the start of the status is turned round`() {
        val event = assertNotNull(LiveTvSportsFeeds.parseEvent(football, Feeds.root(nflEvent)!!, 1_000L))
        // "7:00 - 2nd Quarter" becomes "2nd Quarter · 7:00": the period is what gets scanned for.
        assertEquals("2nd Quarter · 7:00", event.status)
    }

    @Test
    fun `a soccer game reads the home side first in its title`() {
        val raw = """
            {"events":[{"id":"1","date":"2026-01-01T15:00Z",
              "competitions":[{"status":{"type":{"state":"pre","name":"STATUS_SCHEDULED"}},
                "competitors":[
                  {"homeAway":"home","team":{"id":"a","shortDisplayName":"Arsenal","displayName":"Arsenal"}},
                  {"homeAway":"away","team":{"id":"b","shortDisplayName":"Chelsea","displayName":"Chelsea"}}
                ]}]}]}
        """.trimIndent()
        val events = LiveTvSportsFeeds.parseScoreboard(soccer, raw)
        assertEquals(1, events.size)
        assertEquals("Arsenal v Chelsea", events.single().title)
        // A game that has not started shows no score, even if the feed sends one.
        assertNull(events.single().home?.score)
    }

    @Test
    fun `a postponed game is off rather than pre`() {
        val raw = """
            {"events":[{"id":"2","date":"2026-01-01T15:00Z",
              "competitions":[{"status":{"type":{"state":"pre","name":"STATUS_POSTPONED","description":"Postponed"}},
                "competitors":[
                  {"homeAway":"home","team":{"id":"a","shortDisplayName":"A"}},
                  {"homeAway":"away","team":{"id":"b","shortDisplayName":"B"}}
                ]}]}]}
        """.trimIndent()
        val event = LiveTvSportsFeeds.parseScoreboard(soccer, raw).single()
        assertEquals(GameState.OFF, event.state)
        assertEquals("Postponed", event.status)
    }

    @Test
    fun `a game with only one side is dropped rather than shown half-built`() {
        val raw = """
            {"events":[{"id":"3","date":"2026-01-01T15:00Z",
              "competitions":[{"status":{"type":{"state":"pre"}},
                "competitors":[{"homeAway":"home","team":{"id":"a","shortDisplayName":"A"}}]}]}]}
        """.trimIndent()
        assertTrue(LiveTvSportsFeeds.parseScoreboard(soccer, raw).isEmpty())
    }

    @Test
    fun `a game with no start time is dropped`() {
        val raw = """{"events":[{"id":"4","competitions":[]}]}"""
        assertTrue(LiveTvSportsFeeds.parseScoreboard(soccer, raw).isEmpty())
    }

    @Test
    fun `both sides labelled home still yields one home and one away`() {
        // The reference's fallback order, kept: this is what stops a real game disappearing.
        val raw = """
            {"events":[{"id":"5","date":"2026-01-01T15:00Z",
              "competitions":[{"status":{"type":{"state":"pre"}},
                "competitors":[
                  {"homeAway":"home","team":{"id":"a","shortDisplayName":"A"}},
                  {"homeAway":"home","team":{"id":"b","shortDisplayName":"B"}}
                ]}]}]}
        """.trimIndent()
        val event = LiveTvSportsFeeds.parseScoreboard(soccer, raw).single()
        assertNotNull(event.home)
        assertNotNull(event.away)
    }

    @Test
    fun `a score sent as an object is read from its display value`() {
        val raw = """
            {"events":[{"id":"6","date":"2026-01-01T15:00Z",
              "competitions":[{"status":{"type":{"state":"post","name":"STATUS_FINAL","shortDetail":"FT"}},
                "competitors":[
                  {"homeAway":"home","score":{"displayValue":"2","value":2},"team":{"id":"a","shortDisplayName":"A"}},
                  {"homeAway":"away","score":{"displayValue":"1"},"team":{"id":"b","shortDisplayName":"B"}}
                ]}]}]}
        """.trimIndent()
        val event = LiveTvSportsFeeds.parseScoreboard(soccer, raw).single()
        assertEquals("2", event.home?.score)
        assertEquals("1", event.away?.score)
    }

    @Test
    fun `a football situation names the team with the ball`() {
        val raw = """
            {"events":[{"id":"7","date":"2026-01-01T18:00Z",
              "competitions":[{"status":{"type":{"state":"in","name":"STATUS_IN_PROGRESS"}},
                "situation":{"downDistanceText":"3rd & 7","possession":"9"},
                "competitors":[
                  {"homeAway":"home","team":{"id":"9","abbreviation":"GB","shortDisplayName":"Packers"}},
                  {"homeAway":"away","team":{"id":"3","abbreviation":"CHI","shortDisplayName":"Bears"}}
                ]}]}]}
        """.trimIndent()
        val event = LiveTvSportsFeeds.parseScoreboard(football, raw).single()
        assertEquals("GB ball · 3rd & 7", event.situation)
    }

    @Test
    fun `a situation is not shown before the game starts`() {
        val raw = """
            {"events":[{"id":"8","date":"2026-01-01T18:00Z",
              "competitions":[{"status":{"type":{"state":"pre"}},
                "situation":{"downDistanceText":"3rd & 7","possession":"9"},
                "competitors":[
                  {"homeAway":"home","team":{"id":"9","abbreviation":"GB","shortDisplayName":"Packers"}},
                  {"homeAway":"away","team":{"id":"3","abbreviation":"CHI","shortDisplayName":"Bears"}}
                ]}]}]}
        """.trimIndent()
        assertNull(LiveTvSportsFeeds.parseScoreboard(football, raw).single().situation)
    }

    // ---- progress ----

    @Test
    fun `progress is measured from the clock and the period`() {
        // 7:00 into the second of four 15-minute quarters is one quarter and eight minutes of
        // sixty: three eighths of the game, not a half. Worth pinning down, because a card's
        // progress bar that reads the period alone looks plausible and is wrong.
        val progress = LiveTvSportsFeeds.progressOf(football, period = 2, clockSec = 450.0, displayClock = null)
        assertEquals(0.375f, progress)
        // The clock counts down, so a clock of 0 is the end of that quarter: two quarters played
        // and a third complete is three quarters of the game, not a half. Reading clockSec as
        // time elapsed gives 0.5 here and is the mistake this pins down.
        assertEquals(0.75f, LiveTvSportsFeeds.progressOf(football, period = 3, clockSec = 0.0, displayClock = null))
        // The midpoint of the third quarter - 7:00 left of 15:00 - is two quarters and a half.
        assertEquals(0.625f, LiveTvSportsFeeds.progressOf(football, period = 3, clockSec = 450.0, displayClock = null))
        // And the end of the fourth is all of it.
        assertEquals(1f, LiveTvSportsFeeds.progressOf(football, period = 4, clockSec = 0.0, displayClock = null))
    }

    @Test
    fun `a game with no period has no progress`() {
        assertNull(LiveTvSportsFeeds.progressOf(football, period = 0, clockSec = 100.0, displayClock = null))
    }

    @Test
    fun `a count-up clock uses the displayed minute`() {
        // Soccer's clock counts up, so the display string is the only source.
        val progress = LiveTvSportsFeeds.progressOf(soccer, period = 2, clockSec = Double.NaN, displayClock = "45:00")
        assertEquals(0.5f, progress)
    }

    @Test
    fun `baseball progress counts innings and a half inning`() {
        val progress = LiveTvSportsFeeds.progressOf(
            LiveTvSportsCatalog.league("baseball/mlb")!!, period = 5, clockSec = 0.0, displayClock = null,
        )
        assertEquals((5 - 0.5f) / 9f, progress)
    }

    @Test
    fun `period labels read the way a scoreboard writes them`() {
        assertEquals("1st", LiveTvSportsFeeds.periodLabel(1))
        assertEquals("2nd", LiveTvSportsFeeds.periodLabel(2))
        assertEquals("3rd", LiveTvSportsFeeds.periodLabel(3))
        assertEquals("4th", LiveTvSportsFeeds.periodLabel(4))
        assertEquals("11th", LiveTvSportsFeeds.periodLabel(11))
    }

    // ---- colour ----

    @Test
    fun `a team with no colour gets a steady one from its name`() {
        val a = LiveTvSportsFeeds.clubColor("Some College")
        val b = LiveTvSportsFeeds.clubColor("Some College")
        assertEquals(a, b, "the same team must keep the same colour across refreshes")
        // And it is a real opaque colour.
        assertTrue(a ushr 24 == 0xFFL)
    }

    // ---- weekday ----

    @Test
    fun `weekdays and days before the epoch are right`() {
        // 1970-01-01 was a Thursday.
        assertEquals("Thu", LiveTvSportsFeeds.weekdayOf(0))
        assertEquals("Fri", LiveTvSportsFeeds.weekdayOf(1))
        assertEquals("Wed", LiveTvSportsFeeds.weekdayOf(-1))
    }

    // ---- teams ----

    @Test
    fun `teams read from the espn teams shape`() {
        val raw = """
            {"sports":[{"leagues":[{"teams":[
              {"team":{"id":"9","displayName":"Green Bay Packers","shortDisplayName":"Packers","abbreviation":"GB","color":"203731"}},
              {"team":{"id":"3","displayName":"Chicago Bears","shortDisplayName":"Bears","abbreviation":"CHI"}}
            ]}]}]}
        """.trimIndent()
        val teams = LiveTvSportsFeeds.parseTeams(football, raw)
        assertEquals(2, teams.size)
        assertEquals("Packers", teams[0].name)
        assertEquals("Green Bay Packers", teams[0].fullName)
        assertEquals("GB", teams[0].abbr)
        assertEquals(0xFF203731L, teams[0].color)
        // No colour in the feed and no alternate: a derived one, not null.
        assertNotNull(teams[1].color)
    }

    @Test
    fun `a team with no full name is dropped`() {
        // The reference filtered these out: an entry with no name cannot be shown or searched.
        val raw = """{"sports":[{"leagues":[{"teams":[{"team":{"id":"9","abbreviation":"GB"}}]}]}]}"""
        assertTrue(LiveTvSportsFeeds.parseTeams(football, raw).isEmpty())
    }

    @Test
    fun `the default light logo is preferred over the dark one`() {
        val raw = """
            {"sports":[{"leagues":[{"teams":[{"team":{
              "id":"9","displayName":"Green Bay Packers","shortDisplayName":"Packers",
              "logos":[
                {"href":"https://a/dark.png","rel":["full","dark"]},
                {"href":"https://a/light.png","rel":["full","default"]}
              ]}}]}]}]}
        """.trimIndent()
        // The dark card background is what the card already has; the light logo is the usable one.
        assertEquals("https://a/light.png", LiveTvSportsFeeds.parseTeams(football, raw).single().logo)
    }

    // ---- the events that are not a simple game ----

    @Test
    fun `a multi-day tournament is live between its first and last day`() {
        // A tennis event that starts on Monday and ends on Sunday is not "final" every evening,
        // and it has started once its first day arrives even with no match on yet.
        val raw = """
            {"events":[{"id":"9","name":"Australian Open","date":"2026-01-12T00:00Z","endDate":"2026-01-18T00:00Z",
              "status":{"type":{"state":"post","name":"STATUS_FINAL"}}}]}
        """.trimIndent()
        // Between its first and last day.
        val during = LiveTvSportsTime.parseIso("2026-01-15T12:00Z")!!
        val event = LiveTvSportsFeeds.parseScoreboard(tennis, raw, nowMs = during).single()
        assertEquals(GameState.LIVE, event.state)
        assertFalse(event.hasTime, "a tournament that runs for days has no single start time")
        assertEquals("Australian Open", event.title)
    }

    @Test
    fun `a finished tournament is final once its last day has passed`() {
        val raw = """
            {"events":[{"id":"10","name":"Australian Open","date":"2026-01-12T00:00Z","endDate":"2026-01-18T00:00Z",
              "status":{"type":{"state":"post","name":"STATUS_FINAL","shortDetail":"Final"}}}]}
        """.trimIndent()
        // Well past its last day, and on the first day after it too.
        val after = LiveTvSportsTime.parseIso("2026-01-25T12:00Z")!!
        assertEquals(GameState.POST, LiveTvSportsFeeds.parseScoreboard(tennis, raw, nowMs = after).single().state)
        val justAfter = LiveTvSportsTime.parseIso("2026-01-19T12:00Z")!!
        assertEquals(GameState.POST, LiveTvSportsFeeds.parseScoreboard(tennis, raw, nowMs = justAfter).single().state)
    }

    @Test
    fun `a tennis match names the winner first`() {
        val raw = """
            {"id":"11","date":"2026-01-01T10:00Z",
             "groupings":[{"competitions":[{"status":{"type":{"state":"post","shortDetail":"Final"}},
               "round":{"displayName":"Quarterfinal"},
               "competitors":[
                 {"winner":false,"athlete":{"shortName":"Rune","displayName":"Holger Rune"},"linescores":[{"value":4},{"value":3}]},
                 {"winner":true,"athlete":{"shortName":"Sinner","displayName":"Jannik Sinner"},"linescores":[{"value":6},{"value":6}]}
               ]}]}]}
        """.trimIndent()
        val event = LiveTvSportsFeeds.parseEvent(tennis, Feeds.root(raw)!!, 1_000L)!!
        val line = event.standings.single()
        assertEquals("QF", line.pos)
        assertEquals("Sinner def. Rune", line.name)
        assertEquals("6-4 6-3", line.detail)
    }

    @Test
    fun `a race weekend goes by its sessions`() {
        // Practice is over, qualifying is on now: the weekend is live and named for qualifying.
        val raw = """
            {"events":[{"id":"12","name":"Bahrain Grand Prix","date":"2026-03-01T10:00Z",
              "status":{"type":{"state":"pre","name":"STATUS_SCHEDULED"}},
              "competitions":[
                {"date":"2026-03-01T10:00Z","type":{"abbreviation":"FP1","text":"Practice 1"},
                 "status":{"type":{"state":"post"}}},
                {"date":"2026-03-01T14:00Z","type":{"abbreviation":"Q","text":"Qualifying"},
                 "status":{"type":{"state":"in"}}},
                {"date":"2026-03-02T15:00Z","type":{"abbreviation":"R","text":"Race"},
                 "status":{"type":{"state":"pre"}}}
              ]}]}
        """.trimIndent()
        // now is during qualifying (14:00 + a few minutes)
        val now = LiveTvSportsTime.parseIso("2026-03-01T14:20Z")!!
        val event = LiveTvSportsFeeds.parseEvent(racing, Feeds.root(raw)!!, nowMs = now)!!
        assertEquals(GameState.LIVE, event.state)
        assertEquals("Qualifying · Live", event.note)
        assertEquals(3, event.sessions.size)
        assertEquals("Practice 1", event.sessions[0].label)
        assertEquals("Race", event.sessions[2].label)
        assertTrue(event.sessions[2].race)
    }

    @Test
    fun `a session the feed leaves on for hours is over`() {
        // The feed keeps saying "in" long after a practice session ended. Past twice its length
        // it is over, or the weekend reads as live all afternoon.
        val raw = """
            {"events":[{"id":"13","name":"Bahrain Grand Prix","date":"2026-03-01T10:00Z",
              "status":{"type":{"state":"pre"}},
              "competitions":[
                {"date":"2026-03-01T10:00Z","type":{"abbreviation":"FP1","text":"Practice 1"},
                 "status":{"type":{"state":"in"}}},
                {"date":"2026-03-02T15:00Z","type":{"abbreviation":"R","text":"Race"},
                 "status":{"type":{"state":"pre"}}}
              ]}]}
        """.trimIndent()
        // Practice is 60 minutes, so it is over by 13:00. This is 14:00.
        val now = LiveTvSportsTime.parseIso("2026-03-01T14:00Z")!!
        val event = LiveTvSportsFeeds.parseEvent(racing, Feeds.root(raw)!!, nowMs = now)!!
        assertEquals(GameState.PRE, event.state, "the weekend should be waiting for the race")
        assertTrue(event.note?.contains("Race") == true)
    }

    @Test
    fun `a race weekend with no session times falls back to the weekend itself`() {
        val raw = """
            {"events":[{"id":"14","name":"Bahrain Grand Prix","date":"2026-03-01T15:00Z",
              "competitions":[{"status":{"type":{"state":"pre"}}}]}]}
        """.trimIndent()
        // Racing leagues are events, so this goes through the event path: the race branch declines
        // (no session has a time) and the weekend itself is shown instead of vanishing.
        val event = LiveTvSportsFeeds.parseEvent(racing, Feeds.root(raw)!!, nowMs = 1_000L)
        assertNotNull(event, "a weekend without session times must still appear")
        assertEquals("Bahrain Grand Prix", event!!.title)
    }

    @Test
    fun `a postponed race is still shown, as postponed`() {
        // raceWeekend declines a weekend the feed has called off, so it falls through to the event
        // path - which must keep it on the page rather than drop it, or a postponed grand prix
        // would silently disappear from the week.
        val raw = """
            {"events":[{"id":"16","name":"Bahrain Grand Prix","date":"2026-03-01T15:00Z",
              "status":{"type":{"state":"post","name":"STATUS_POSTPONED","description":"Postponed"}},
              "competitions":[{"date":"2026-03-01T15:00Z","status":{"type":{"state":"post"}}}]}]}
        """.trimIndent()
        val event = LiveTvSportsFeeds.parseEvent(racing, Feeds.root(raw)!!, nowMs = 1_000L)
        assertNotNull(event)
        assertEquals(GameState.OFF, event!!.state)
        assertEquals("Postponed", event.status)
    }

    @Test
    fun `a leaderboard reads the running order`() {
        val raw = """
            {"id":"15","date":"2026-03-02T15:00Z","name":"Bahrain Grand Prix",
             "competitions":[
               {"type":{"text":"Practice 1"},"status":{"type":{"state":"post"}},
                "competitors":[
                  {"order":1,"athlete":{"displayName":"A Driver"}},
                  {"order":2,"athlete":{"displayName":"B Driver"}},
                  {"order":3,"athlete":{"displayName":"C Driver"}}
                ]},
               {"type":{"text":"Race"},"status":{"type":{"state":"post"}},
                "competitors":[
                  {"order":1,"athlete":{"displayName":"C Driver"}},
                  {"order":2,"athlete":{"displayName":"A Driver"}},
                  {"order":3,"athlete":{"displayName":"B Driver"}}
                ]}
             ]}
        """.trimIndent()
        val standings = LiveTvSportsFeedsEvents.standingsOf(Feeds.root(raw)!!)
        // The race is picked over practice, so the race's order is what shows.
        assertEquals(listOf("C Driver", "A Driver", "B Driver"), standings.map { it.name })
        assertEquals("1", standings[0].pos)
    }
}