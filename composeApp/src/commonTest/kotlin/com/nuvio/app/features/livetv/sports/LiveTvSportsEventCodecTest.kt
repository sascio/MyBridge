package com.nuvio.app.features.livetv.sports

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveTvSportsEventCodecTest {
    private val home = TeamInfo(
        leagueId = "soccer/eng.1",
        id = "359",
        name = "Arsenal",
        fullName = "Arsenal FC",
        abbr = "ARS",
        location = "London",
        color = 0xFFDB0007,
        altColor = 0xFF063672,
        logo = "https://x/ars.png",
        record = "12-3-5",
    )
    private val away = TeamInfo(leagueId = "soccer/eng.1", id = "368", name = "Everton", fullName = "Everton", abbr = "EVE")

    private fun game() = SportsEvent(
        id = "e1",
        leagueId = "soccer/eng.1",
        startMs = 1_000_000_000L,
        state = GameState.LIVE,
        title = "Arsenal v Everton",
        subtitle = "Premier League",
        status = "72'",
        home = Side(home, score = "2", record = "12-3-5", winner = false, home = true, periods = listOf("1", "1")),
        away = Side(away, score = "1", periods = listOf("0", "1")),
        broadcasts = listOf("Sky Sports", "NBC"),
        situation = "Arsenal 2-1",
        espnId = "espn-1",
        note = "Day 4 of 7",
        endMs = 1_000_000_000L + 7_200_000L,
        word = "Arsenal",
        standings = listOf(Standing("1", "Arsenal", "+28"), Standing("2", "Everton")),
        about = "A cup tie.",
    )

    @Test
    fun `a game and its sides survive a round trip`() {
        val events = listOf(game())
        val decoded = LiveTvSportsEventCodec.decode(LiveTvSportsEventCodec.encode(events))
        assertNotNull(decoded)
        assertEquals(1, decoded.size)
        val e = decoded[0]
        assertEquals("e1", e.id)
        assertEquals("soccer/eng.1", e.leagueId)
        assertEquals(1_000_000_000L, e.startMs)
        assertEquals(GameState.LIVE, e.state)
        assertEquals("Arsenal v Everton", e.title)
        assertEquals("Premier League", e.subtitle)
        assertEquals("72'", e.status)
        assertEquals("Arsenal 2-1", e.situation)
        assertEquals("espn-1", e.espnId)
        assertEquals("Day 4 of 7", e.note)
        assertEquals(1_000_000_000L + 7_200_000L, e.endMs)
        assertEquals("Arsenal", e.word)
        assertEquals("A cup tie.", e.about)
        assertEquals(listOf("Sky Sports", "NBC"), e.broadcasts)
    }

    @Test
    fun `a side keeps its team's colours, logo and record`() {
        val decoded = LiveTvSportsEventCodec.decode(LiveTvSportsEventCodec.encode(listOf(game())))!!
        val h = decoded[0].home!!
        assertEquals("359", h.team.id)
        assertEquals("Arsenal", h.team.name)
        assertEquals("Arsenal FC", h.team.fullName)
        assertEquals("ARS", h.team.abbr)
        assertEquals("London", h.team.location)
        assertEquals(0xFFDB0007, h.team.color)
        assertEquals(0xFF063672, h.team.altColor)
        assertEquals("https://x/ars.png", h.team.logo)
        assertEquals("12-3-5", h.team.record)
        assertEquals("2", h.score)
        assertEquals(listOf("1", "1"), h.periods)
        assertTrue(h.home)
    }

    @Test
    fun `a side's team league is only stored when it differs from the game's`() {
        val decoded = LiveTvSportsEventCodec.decode(LiveTvSportsEventCodec.encode(listOf(game())))!!
        assertEquals("soccer/eng.1", decoded[0].home!!.team.leagueId)

        val odd = game().copy(home = Side(home.copy(leagueId = "soccer/eng.fa"), home = true))
        val encoded = LiveTvSportsEventCodec.encode(listOf(odd))
        val decodedOdd = LiveTvSportsEventCodec.decode(encoded)!!
        assertEquals("soccer/eng.fa", decodedOdd[0].home!!.team.leagueId)
    }

    @Test
    fun `standings keep their detail and their missing detail`() {
        val decoded = LiveTvSportsEventCodec.decode(LiveTvSportsEventCodec.encode(listOf(game())))!!
        assertEquals(listOf("1", "2"), decoded[0].standings.map { it.pos })
        assertEquals("+28", decoded[0].standings[0].detail)
        assertNull(decoded[0].standings[1].detail)
    }

    @Test
    fun `a race weekend's sessions survive`() {
        val race = game().copy(
            sessions = listOf(
                EventSession("Practice 1", 1_000_000_000L, 60, race = false),
                EventSession("Race", 2_000_000_000L, 120, race = true),
            ),
            standings = emptyList(),
        )
        val decoded = LiveTvSportsEventCodec.decode(LiveTvSportsEventCodec.encode(listOf(race)))!!
        assertEquals(2, decoded[0].sessions.size)
        assertEquals("Practice 1", decoded[0].sessions[0].label)
        assertEquals(60, decoded[0].sessions[0].minutes)
        assertTrue(decoded[0].sessions[1].race)
    }

    @Test
    fun `a game with no start time keeps that`() {
        val event = game().copy(hasTime = false)
        val decoded = LiveTvSportsEventCodec.decode(LiveTvSportsEventCodec.encode(listOf(event)))!!
        assertTrue(!decoded[0].hasTime)
    }

    @Test
    fun `a non-ESPN source survives`() {
        val event = game().copy(source = EventSource.GUIDE)
        val decoded = LiveTvSportsEventCodec.decode(LiveTvSportsEventCodec.encode(listOf(event)))!!
        assertEquals(EventSource.GUIDE, decoded[0].source)
    }

    @Test
    fun `an ESPN source is not written down`() {
        val encoded = LiveTvSportsEventCodec.encode(listOf(game()))
        assertTrue(!encoded.contains("\"src\""))
    }

    @Test
    fun `a progress that is not a number is dropped`() {
        val event = game().copy(progress = Float.NaN)
        val encoded = LiveTvSportsEventCodec.encode(listOf(event))
        // "p" is also a standings key, so look for a NaN being written rather than the key itself.
        assertTrue(!encoded.contains("NaN"))
        assertTrue(!encoded.contains("Infinity"))
        val decoded = LiveTvSportsEventCodec.decode(encoded)!!
        assertNull(decoded[0].progress)
    }

    @Test
    fun `a progress that is a number survives`() {
        val event = game().copy(progress = 0.72f)
        val decoded = LiveTvSportsEventCodec.decode(LiveTvSportsEventCodec.encode(listOf(event)))!!
        assertEquals(0.72f, decoded[0].progress)
    }

    @Test
    fun `a list of games round-trips in order`() {
        val events = (1..5).map { game().copy(id = "e$it", title = "Game $it") }
        val decoded = LiveTvSportsEventCodec.decode(LiveTvSportsEventCodec.encode(events))!!
        assertEquals(listOf("e1", "e2", "e3", "e4", "e5"), decoded.map { it.id })
    }

    @Test
    fun `an empty list round-trips as empty`() {
        assertEquals(emptyList(), LiveTvSportsEventCodec.decode(LiveTvSportsEventCodec.encode(emptyList())))
    }

    @Test
    fun `text that is not a list of games decodes to null`() {
        assertNull(LiveTvSportsEventCodec.decode("not json"))
        assertNull(LiveTvSportsEventCodec.decode("{}"))
        assertNull(LiveTvSportsEventCodec.decode(""))
    }

    @Test
    fun `an entry with no id or league is skipped rather than losing the list`() {
        val one = LiveTvSportsEventCodec.encode(listOf(game()))
        val broken = one.removePrefix("[") // drop the opening bracket to make a malformed one
        assertEquals(null, LiveTvSportsEventCodec.decode(broken))

        val withGap = """[{"l":"soccer/eng.1","t":1},{"i":"e2","l":"soccer/eng.1","t":2,"st":"PRE","n":"B"}]"""
        val decoded = LiveTvSportsEventCodec.decode(withGap)
        assertNotNull(decoded)
        assertEquals(listOf("e2"), decoded.map { it.id })
    }

    @Test
    fun `a game with an unknown state falls back to pre-match`() {
        val raw = """[{"i":"e1","l":"soccer/eng.1","t":1,"st":"NONSENSE","n":"A"}]"""
        assertEquals(GameState.PRE, LiveTvSportsEventCodec.decode(raw)!![0].state)
    }

    @Test
    fun `a game with no name still decodes`() {
        val raw = """[{"i":"e1","l":"soccer/eng.1","t":1,"st":"PRE"}]"""
        assertEquals("", LiveTvSportsEventCodec.decode(raw)!![0].title)
    }

    @Test
    fun `a saved list is far smaller than the feed's own answer`() {
        val events = listOf(game())
        val encoded = LiveTvSportsEventCodec.encode(events)
        // The feed's answer carries a full play-by-play; this carries only what the page shows.
        assertTrue(encoded.length < 1200, "encoded ${encoded.length} chars")
    }
}
