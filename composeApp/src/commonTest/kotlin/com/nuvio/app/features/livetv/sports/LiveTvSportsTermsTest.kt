package com.nuvio.app.features.livetv.sports

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveTvSportsTermsTest {
    private fun norm(text: String) = LiveTvSportsCatalog.norm(text)

    private val arsenal = TeamInfo("soccer/eng.1", "359", "Arsenal", "Arsenal FC", "ARS", location = "London")
    private val everton = TeamInfo("soccer/eng.1", "368", "Everton", "Everton", "EVE", location = "Liverpool")

    private fun game(
        title: String = "Arsenal v Everton",
        leagueId: String = "soccer/eng.1",
        home: Side? = Side(arsenal, home = true),
        away: Side? = Side(everton),
    ) = SportsEvent(
        id = "e1",
        leagueId = leagueId,
        startMs = 1_000_000L,
        state = GameState.PRE,
        title = title,
        home = home,
        away = away,
    )

    private fun terms(
        a: List<String> = listOf("arsenal fc", "arsenal"),
        aWeak: List<String> = emptyList(),
        b: List<String> = listOf("everton"),
        bWeak: List<String> = emptyList(),
        abbrA: String? = null,
        abbrB: String? = null,
        leagueWords: List<String> = listOf("premier league", "epl"),
        eventWords: List<String> = emptyList(),
        fightA: List<String> = emptyList(),
        fightB: List<String> = emptyList(),
    ) = LiveTvSportsTerms(a, aWeak, b, bWeak, abbrA, abbrB, leagueWords, eventWords, emptyList(), fightA, fightB)

    // ---- scoreText: two-team games

    @Test
    fun `both team names in the title is the best match`() {
        val t = terms()
        assertEquals(100, t.scoreText(norm("Arsenal v Everton"), norm("")))
    }

    @Test
    fun `one name plus the other's city is nearly as good`() {
        val t = terms(aWeak = listOf("london"), bWeak = listOf("liverpool"))
        // "Arsenal" strong, "Liverpool" weak for Everton.
        assertEquals(90, t.scoreText(norm("Arsenal v Liverpool"), norm("")))
    }

    @Test
    fun `both names in the description alone still match`() {
        val t = terms()
        assertEquals(82, t.scoreText(norm("Live Football Tonight"), norm("Arsenal take on Everton")))
    }

    @Test
    fun `one name with a league word matches weakly`() {
        val t = terms()
        assertEquals(58, t.scoreText(norm("Premier League: Arsenal"), norm("")))
    }

    @Test
    fun `one name on its own does not match`() {
        val t = terms()
        assertEquals(0, t.scoreText(norm("Arsenal Fan Show"), norm("")))
    }

    @Test
    fun `another game does not match`() {
        val t = terms()
        assertEquals(0, t.scoreText(norm("Liverpool v Chelsea"), norm("")))
    }

    // ---- scoreText: single events

    @Test
    fun `an event with the league word and its own word matches best`() {
        val t = terms(a = emptyList(), b = emptyList(), leagueWords = listOf("formula 1"), eventWords = listOf("mexico city"))
        assertEquals(92, t.scoreText(norm("Formula 1 Mexico City Grand Prix"), norm("")))
    }

    @Test
    fun `an event with two of its own words matches`() {
        val t = terms(a = emptyList(), b = emptyList(), eventWords = listOf("mexico city", "grand prix"))
        assertEquals(75, t.scoreText(norm("Mexico City Grand Prix"), norm("")))
    }

    @Test
    fun `an event with one word and the league in the description matches`() {
        val t = terms(a = emptyList(), b = emptyList(), leagueWords = listOf("formula 1"), eventWords = listOf("mexico city"))
        assertEquals(70, t.scoreText(norm("Mexico City"), norm("Formula 1")))
    }

    @Test
    fun `an event with neither does not match`() {
        val t = terms(a = emptyList(), b = emptyList(), eventWords = listOf("mexico city"))
        assertEquals(0, t.scoreText(norm("Something Else"), norm("")))
    }

    // ---- scoreText: fights

    @Test
    fun `both fighters named in the title is a fight match`() {
        val t = terms(a = emptyList(), b = emptyList(), fightA = listOf("canelo"), fightB = listOf("mbilli"))
        assertEquals(100, t.scoreText(norm("Canelo v Mbilli"), norm("")))
    }

    @Test
    fun `both fighters across title and description is a fight match`() {
        val t = terms(a = emptyList(), b = emptyList(), fightA = listOf("canelo"), fightB = listOf("mbilli"))
        assertEquals(85, t.scoreText(norm("Canelo Alvarez Fight Night"), norm("Mbilli steps up")))
    }

    @Test
    fun `a fight with only one fighter does not match`() {
        val t = terms(a = emptyList(), b = emptyList(), fightA = listOf("canelo"), fightB = listOf("mbilli"))
        assertEquals(0, t.scoreText(norm("Canelo Alvarez Fight Night"), norm("")))
    }

    // ---- otherGame

    @Test
    fun `a show about a different game is another game`() {
        val t = terms()
        assertTrue(t.otherGame(norm("Liverpool at Chelsea")))
    }

    @Test
    fun `a show about this game is not another game`() {
        val t = terms()
        assertFalse(t.otherGame(norm("Arsenal v Everton")))
    }

    @Test
    fun `a show with no matchup is not another game`() {
        val t = terms()
        assertFalse(t.otherGame(norm("Premier League Highlights")))
    }

    @Test
    fun `a show naming this game's abbreviation is not another game`() {
        val t = terms(abbrA = "ars", abbrB = "eve")
        assertFalse(t.otherGame(norm("Liverpool at Chelsea, se ARS")))
    }

    // ---- namesLeague

    @Test
    fun `the show naming the competition is recognised`() {
        val t = terms()
        assertTrue(t.namesLeague(norm("Premier League Weekly"), norm("")))
        assertTrue(t.namesLeague(norm("Something"), norm("EPL round-up")))
    }

    @Test
    fun `a show naming no competition does not`() {
        assertFalse(terms().namesLeague(norm("Football Weekly"), norm("")))
    }

    // ---- anchorTokens

    @Test
    fun `anchor tokens are the first word of each name`() {
        val t = terms(abbrA = "ars", abbrB = "eve", leagueWords = listOf("premier league"))
        val tokens = t.anchorTokens()
        assertTrue("arsenal" in tokens)
        assertTrue("premier" in tokens)
        assertTrue("ars" in tokens)
        assertTrue("eve" in tokens)
    }

    @Test
    fun `anchor tokens include a fight's fighters`() {
        val t = terms(a = emptyList(), b = emptyList(), fightA = listOf("canelo"), fightB = listOf("mbilli"))
        assertTrue("canelo" in t.anchorTokens())
        assertTrue("mbilli" in t.anchorTokens())
    }

    // ---- leagueInName and inName

    @Test
    fun `a channel named after the competition has it in its name`() {
        val t = terms(leagueWords = listOf("formula 1"))
        assertTrue(t.leagueInName(norm("Sky Sports F1 formula 1")))
        assertFalse(t.leagueInName(norm("Sky Sports News")))
    }

    @Test
    fun `a channel named "grand prix" alone is not the competition's own`() {
        val t = terms(leagueWords = listOf("grand prix"))
        assertFalse(t.leagueInName(norm("Grand Prix Channel")))
    }

    @Test
    fun `a channel named after both teams is the game's channel`() {
        val t = terms()
        assertTrue(t.inName(norm("Arsenal v Everton HD")))
    }

    @Test
    fun `a channel named after one team is not the game's channel`() {
        val t = terms()
        assertFalse(t.inName(norm("Arsenal TV")))
    }

    @Test
    fun `a channel named by abbreviations is the game's channel`() {
        val t = terms(abbrA = "ars", abbrB = "eve")
        assertTrue(t.inName(norm("ARS vs EVE")))
    }

    @Test
    fun `a channel named for the fight is its channel`() {
        val t = terms(a = emptyList(), b = emptyList(), fightA = listOf("canelo"), fightB = listOf("mbilli"))
        assertTrue(t.inName(norm("03 - (HD) Canelo v Mbilli")))
    }

    @Test
    fun `an event channel needs the league and a word of its own`() {
        val t = terms(a = emptyList(), b = emptyList(), leagueWords = listOf("formula 1"), eventWords = listOf("mexico city"))
        assertTrue(t.inName(norm("Formula 1 Mexico City")))
        assertFalse(t.inName(norm("Mexico City TV")))
    }

    // ---- the builder

    @Test
    fun `a two-team game is built from its teams' names`() {
        val t = LiveTvSportsTermsBuilder.forEvent(game())
        // a is the away side and b the home side, as in the reference; "Arsenal FC" keeps both
        // its full name and the same with "FC" dropped, so a guide writing either matches.
        assertTrue(t.a.contains("everton"), t.a.toString())
        assertTrue(t.b.contains("arsenal"), t.b.toString())
        assertEquals("eve", t.abbrA)
        assertEquals("ars", t.abbrB)
        assertTrue(t.leagueWords.contains("premier league"), t.leagueWords.toString())
    }

    @Test
    fun `a game named after its school goes by the school`() {
        // College football: "Michigan" is what a listing says.
        val michigan = TeamInfo("football/college-football", "1", "Wolverines", "Michigan Wolverines", "MICH", location = "Michigan")
        val state = TeamInfo("football/college-football", "2", "Spartans", "Michigan State Spartans", "MSU", location = "Michigan State")
        val t = LiveTvSportsTermsBuilder.forEvent(
            game(leagueId = "football/college-football", title = "Michigan v Michigan State", home = Side(michigan, home = true), away = Side(state)),
        )
        assertTrue(t.a.any { it.contains("michigan state") }, t.a.toString())
        assertTrue(t.b.any { it.contains("michigan") }, t.b.toString())
        // A college team is named by its school, not its nickname.
        assertFalse(t.b.contains("wolverines"), t.b.toString())
    }

    @Test
    fun `a wrestling show goes by its own name`() {
        val t = LiveTvSportsTermsBuilder.forEvent(game(title = "WWE Monday Night RAW #1743", leagueId = "guide/wwe", home = null, away = null))
        assertTrue(t.eventWords.isNotEmpty(), t.eventWords.toString())
        assertTrue(t.eventWords.any { it.contains("raw") }, t.eventWords.toString())
    }

    @Test
    fun `a race goes by its own words`() {
        val t = LiveTvSportsTermsBuilder.forEvent(game(title = "Mexico City Grand Prix", leagueId = "racing/f1", home = null, away = null))
        // The whole title, plus its long words; "Grand Prix" is one of them.
        assertTrue(t.eventWords.any { it.contains("mexico") }, t.eventWords.toString())
        assertTrue(t.eventWords.any { it.contains("grand prix") }, t.eventWords.toString())
    }

    @Test
    fun `a fight goes by its two fighters as well as its words`() {
        val t = LiveTvSportsTermsBuilder.forEvent(
            game(title = "Canelo Alvarez vs Christian Mbilli", leagueId = "guide/boxing", home = null, away = null),
        )
        assertTrue(t.fightA.isNotEmpty(), t.fightA.toString())
        assertTrue(t.fightB.isNotEmpty(), t.fightB.toString())
        assertTrue(t.fightA.contains("canelo"), t.fightA.toString())
        assertTrue(t.fightB.contains("mbilli"), t.fightB.toString())
    }

    @Test
    fun `an event with no recognisable words has no event words`() {
        val t = LiveTvSportsTermsBuilder.forEvent(game(title = "TBD", leagueId = "racing/f1", home = null, away = null))
        assertTrue(t.eventWords.isEmpty(), t.eventWords.toString())
    }

    @Test
    fun `a game in a league the catalogue does not know still builds`() {
        val t = LiveTvSportsTermsBuilder.forEvent(game(leagueId = "nope/x"))
        // No league, so no team names either: the builder needs the league to know how to name a
        // team (a club goes by its club name, a college by its school). Its own words still work.
        assertTrue(t.leagueWords.isEmpty())
        assertTrue(t.eventWords.isNotEmpty(), t.eventWords.toString())
    }

    @Test
    fun `a fight title that is not two-sided has no fighters`() {
        assertNull(LiveTvSportsCatalog.fightSides("Boxing Night"))
    }
}
