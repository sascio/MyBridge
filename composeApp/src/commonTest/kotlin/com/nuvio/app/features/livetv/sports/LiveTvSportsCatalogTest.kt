package com.nuvio.app.features.livetv.sports

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The Sports catalogue and its name matching, ported from `sports/SportsCatalog.kt`.
 *
 * Name matching is what decides whether a game is found in the guide at all: `hasWord` is a whole
 * word test, so a channel showing "Liverpool v Man City" matches Liverpool but not a title
 * containing "pool". Getting it wrong is silent — the game simply never appears.
 */
class LiveTvSportsCatalogTest {

    // ---- the catalogue itself ----

    @Test
    fun `the full catalogue is present`() {
        // 230 leagues. The reference writes them three ways - a plain League(...) for most
        // sports, and its soc(...) and rug(...) helpers for football and rugby union - so a count
        // of the literal League( calls alone gives 113 and quietly misses 117 leagues. That is
        // exactly the mistake this number exists to catch.
        assertEquals(230, LiveTvSportsCatalog.leagues.size)
    }

    @Test
    fun `every league id is unique`() {
        val ids = LiveTvSportsCatalog.leagues.map { it.id }
        assertEquals(ids.size, ids.toSet().size, "duplicate league ids")
    }

    @Test
    fun `a league can be looked up and an unknown one is null`() {
        val nfl = assertNotNull(LiveTvSportsCatalog.league("football/nfl"))
        assertEquals("NFL", nfl.name)
        assertEquals(Sport.AMERICAN_FOOTBALL, nfl.sport)
        assertEquals(195, nfl.minutes)
        assertNull(LiveTvSportsCatalog.league("not/a-league"))
    }

    @Test
    fun `every sport with leagues has one, and the two the reference leaves empty stay empty`() {
        // A sport with no league would render an empty tab, so the sport row is built from the
        // sports the leagues actually have. Gaelic games and netball are in the reference's enum
        // and have no leagues there either; adding one here that the reference does not carry
        // would show a viewer a tab whose games never arrive.
        val used = LiveTvSportsCatalog.leagues.map { it.sport }.toSet()
        assertEquals(setOf(Sport.GAELIC, Sport.NETBALL), Sport.entries.toSet() - used)
        assertTrue(LiveTvSportsCatalog.ofSport(Sport.FOOTBALL).isNotEmpty())
        assertTrue(LiveTvSportsCatalog.ofSport(Sport.CRICKET).isNotEmpty())
    }

    @Test
    fun `national leagues group by sport and gender`() {
        val mens = LiveTvSportsCatalog.leagues.first { it.national && !it.women }
        val womens = LiveTvSportsCatalog.leagues.firstOrNull { it.national && it.women }
        assertEquals(mens.sport.name, mens.nationalGroup)
        if (womens != null) assertEquals(womens.sport.name + "|w", womens.nationalGroup)
    }

    // ---- team families ----

    @Test
    fun `football competitions share a team family`() {
        // A club's id is the same in its league and in Europe, so following it once is enough.
        assertEquals("soccer", LiveTvSportsCatalog.teamFamily("soccer/eng.1"))
        assertEquals("soccer", LiveTvSportsCatalog.teamFamily("soccer/uefa.champions"))
        assertEquals(
            LiveTvSportsCatalog.teamFamily("soccer/eng.1"),
            LiveTvSportsCatalog.teamFamily("soccer/uefa.champions"),
        )
    }

    @Test
    fun `other sports stay in their own family`() {
        assertEquals("football/nfl", LiveTvSportsCatalog.teamFamily("football/nfl"))
        assertEquals("rugby", LiveTvSportsCatalog.teamFamily("rugby/270557"))
        assertEquals("tsdb", LiveTvSportsCatalog.teamFamily("tsdb/darts"))
    }

    // ---- name normalisation ----

    @Test
    fun `normalisation lowercases, reads and, and pads with spaces`() {
        assertEquals(" man utd and chelsea ", LiveTvSportsCatalog.norm("Man Utd & Chelsea"))
    }

    @Test
    fun `punctuation collapses to single spaces`() {
        assertEquals(" arsenal live ", LiveTvSportsCatalog.norm("Arsenal (Live)"))
        assertEquals(" liverpool v man city ", LiveTvSportsCatalog.norm("Liverpool  v  Man City"))
    }

    @Test
    fun `accents fold to their plain letters`() {
        // A guide writing "Atlético" must still match a team named Atletico.
        assertEquals(" atletico ", LiveTvSportsCatalog.norm("Atlético"))
        assertEquals(" munchen ", LiveTvSportsCatalog.norm("München"))
        assertEquals(" fc koln ", LiveTvSportsCatalog.norm("FC Köln"))
        // A letter whose Unicode decomposition has no plain base - ø, æ, ß, ł, þ - is *not*
        // folded to a letter. The reference decomposed with Normalizer and then replaced every
        // non-ASCII character with a space, so "Brøndby" becomes "br ndby", not "brondby".
        // Folding it to "o" is the obvious thing to write and is not what the reference does;
        // matching it matters because the guide and the feed must agree on the string.
        assertEquals(" br ndby ", LiveTvSportsCatalog.norm("Brøndby"))
        assertEquals(" strasbourg ", LiveTvSportsCatalog.norm("Strasbourg"))
    }

    @Test
    fun `an empty title normalises to a single space`() {
        assertEquals(" ", LiveTvSportsCatalog.norm(""))
        assertEquals(" ", LiveTvSportsCatalog.norm("   "))
    }

    // ---- whole word matching ----

    @Test
    fun `a whole word matches`() {
        val text = LiveTvSportsCatalog.norm("Liverpool v Man City")
        assertTrue(LiveTvSportsCatalog.hasWord(text, "liverpool"))
        assertTrue(LiveTvSportsCatalog.hasWord(text, "man city"))
    }

    @Test
    fun `a fragment does not match`() {
        val text = LiveTvSportsCatalog.norm("Liverpool v Man City")
        // "pool" is inside "Liverpool" but is not a word of the title.
        assertFalse(LiveTvSportsCatalog.hasWord(text, "pool"))
        assertFalse(LiveTvSportsCatalog.hasWord(text, "cit"))
    }

    @Test
    fun `the first and last words match despite no surrounding text`() {
        val text = LiveTvSportsCatalog.norm("Arsenal")
        assertTrue(LiveTvSportsCatalog.hasWord(text, "arsenal"))
    }

    @Test
    fun `a blank term never matches`() {
        val text = LiveTvSportsCatalog.norm("Arsenal v Chelsea")
        assertFalse(LiveTvSportsCatalog.hasWord(text, ""))
        assertFalse(LiveTvSportsCatalog.hasWord(text, "   "))
    }

    // ---- region visibility ----

    @Test
    fun `a league in your region shows unless taken off`() {
        val nfl = assertNotNull(LiveTvSportsCatalog.league("football/nfl"))
        val base = LiveTvSportsSettings(region = "US")
        assertTrue(LiveTvSportsCatalog.shown(nfl, base, deviceRegionCode = ""))
        assertFalse(LiveTvSportsCatalog.shown(nfl, base.copy(hiddenLeagues = setOf("football/nfl")), deviceRegionCode = ""))
    }

    @Test
    fun `a league outside your region is off until opted into with a plus id`() {
        val nfl = assertNotNull(LiveTvSportsCatalog.league("football/nfl"))
        val uk = LiveTvSportsSettings(region = "UK")
        assertFalse(LiveTvSportsCatalog.shown(nfl, uk, deviceRegionCode = ""))
        assertTrue(LiveTvSportsCatalog.shown(nfl, uk.copy(hiddenLeagues = setOf("+football/nfl")), deviceRegionCode = ""))
    }

    @Test
    fun `toggling a league in your region takes it off by id and puts it back`() {
        val nfl = assertNotNull(LiveTvSportsCatalog.league("football/nfl"))
        val base = LiveTvSportsSettings(region = "US")

        val off = LiveTvSportsCatalog.toggleShown(nfl, base, deviceRegionCode = "")
        assertEquals(setOf("football/nfl"), off.hiddenLeagues)
        assertFalse(LiveTvSportsCatalog.shown(nfl, off, deviceRegionCode = ""))

        val on = LiveTvSportsCatalog.toggleShown(nfl, off, deviceRegionCode = "")
        assertTrue(LiveTvSportsCatalog.shown(nfl, on, deviceRegionCode = ""))
    }

    @Test
    fun `toggling a league outside your region opts in with a plus id and clears it again`() {
        val nfl = assertNotNull(LiveTvSportsCatalog.league("football/nfl"))
        val uk = LiveTvSportsSettings(region = "UK")

        val on = LiveTvSportsCatalog.toggleShown(nfl, uk, deviceRegionCode = "")
        assertEquals(setOf("+football/nfl"), on.hiddenLeagues)
        assertTrue(LiveTvSportsCatalog.shown(nfl, on, deviceRegionCode = ""))

        val off = LiveTvSportsCatalog.toggleShown(nfl, on, deviceRegionCode = "")
        // The plus marker goes with it: left behind, the league would return when the region changed.
        assertTrue(off.hiddenLeagues.isEmpty())
        assertFalse(LiveTvSportsCatalog.shown(nfl, off, deviceRegionCode = ""))
    }

    @Test
    fun `the chosen region wins over the device region, and blank means the device`() {
        assertEquals("UK", LiveTvSportsCatalog.regionOf(LiveTvSportsSettings(region = "UK"), "US"))
        assertEquals("US", LiveTvSportsCatalog.regionOf(LiveTvSportsSettings(region = ""), "US"))
    }

    @Test
    fun `related leagues for an English club include its cups`() {
        val related = LiveTvSportsCatalog.relatedLeagues("soccer/eng.1")
        assertTrue("soccer/eng.fa" in related, "expected the FA Cup in $related")
        // A league is never its own relation.
        assertFalse("soccer/eng.1" in related)
    }

    @Test
    fun `related leagues for an unknown id is empty`() {
        assertTrue(LiveTvSportsCatalog.relatedLeagues("nope/nope").isEmpty())
    }

    @Test
    fun `a cup tie is given longer than a league game`() {
        // A cup can go to extra time and penalties. A cup game given a league's length shows as
        // finished while it is still being played, which prunes it from the guide and the page.
        val faCup = LiveTvSportsCatalog.league("soccer/eng.fa")
        val league = LiveTvSportsCatalog.league("soccer/eng.1")
        assertEquals(125, faCup?.minutes, "a cup tie needs room for extra time and penalties")
        assertEquals(115, league?.minutes, "two halves, stoppage, half-time and the walk-out")
    }

    @Test
    fun `every rugby league allows for its longer game`() {
        // Union is eighty minutes plus stoppages; league (the NRL) runs about the same. Neither
        // is a two-hour football match, and giving them a football length would show them as
        // finished while still being played.
        val rugby = LiveTvSportsCatalog.leagues.filter { it.id.startsWith("rugby/") || it.id.startsWith("rugby-league/") }
        assertTrue(rugby.isNotEmpty())
        // The two guide/ entries are guide-name aliases with no ESPN path, so the length they
        // carry is never used to bound a game.
        val real = rugby.filter { it.espnPath != null }
        assertTrue(real.all { it.minutes == 110 }, "rugby's eighty minutes plus stoppages")
    }

    @Test
    fun `every league has a length that fits its sport`() {
        // A zero or negative length would make every game look finished the moment it starts.
        assertTrue(LiveTvSportsCatalog.leagues.all { it.minutes > 0 })
    }

    @Test
    fun `raised letters in a guide title are spelled out`() {
        // Some guides write marks as small raised letters ("Collision ᴸᴵⱽᴱ"). Without this step
        // the title normalises with the raised letters still in it, so a search for "live"
        // never matches and the name shows garbled.
        assertEquals(" collision live ", LiveTvSportsCatalog.norm("Collision ᴸᴵⱽᴱ"))
        assertEquals(" some show new ", LiveTvSportsCatalog.norm("Some Show ᴺᴱᵂ"))
        // And a digestible check: the words are findable.
        assertTrue(LiveTvSportsCatalog.hasWord(LiveTvSportsCatalog.norm("Collision ᴸᴵⱽᴱ"), "live"))
        assertTrue(LiveTvSportsCatalog.hasWord(LiveTvSportsCatalog.norm("Collision ᴸᴵⱽᴱ"), "collision"))
    }

    @Test
    fun `plain text is not touched by the raised-letter step`() {
        val plain = "Manchester United v Liverpool"
        assertEquals(plain, LiveTvSportsCatalog.plainSmall(plain))
    }

    @Test
    fun `the two raised-letter tables are the same length`() {
        // They are index-aligned. A mismatch fails silently: a title quietly stops matching
        // rather than erroring, which is the worst kind of bug to find later.
        val words = listOf("ᴸᴵⱽᴱ", "ᴺᴱᵂ", "ᴴᴰ", "⁴ᴷ", "ᶠᴴᴰ", "ᵁᴴᴰ")
        assertEquals("live", LiveTvSportsCatalog.plainSmall(words[0]).trim())
        assertEquals("new", LiveTvSportsCatalog.plainSmall(words[1]).trim())
        assertEquals("hd", LiveTvSportsCatalog.plainSmall(words[2]).trim())
        assertEquals("4k", LiveTvSportsCatalog.plainSmall(words[3]).trim())
        assertEquals("fhd", LiveTvSportsCatalog.plainSmall(words[4]).trim())
        assertEquals("uhd", LiveTvSportsCatalog.plainSmall(words[5]).trim())
    }
}
