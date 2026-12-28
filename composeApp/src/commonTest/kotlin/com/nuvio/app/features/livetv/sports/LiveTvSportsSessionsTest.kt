package com.nuvio.app.features.livetv.sports

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Folding the feed's duplicate listings of one session.
 *
 * The rule that carries all the risk is the shared-word test: too loose and two real matches
 * collapse into one, too tight and a tournament still shows its afternoon three times.
 */
class LiveTvSportsSessionsTest {

    private val hour = 60 * 60_000L
    private val base = 20_000L * 86_400_000L

    private fun league(id: String) = assertNotNull(LiveTvSportsCatalog.league(id))

    private fun ev(
        id: String,
        title: String,
        leagueId: String,
        startMs: Long,
        endMs: Long? = null,
        word: String? = null,
    ) = SportsEvent(
        id = id,
        leagueId = leagueId,
        startMs = startMs,
        state = GameState.PRE,
        title = title,
        endMs = endMs,
        word = word,
    )

    @Test
    fun `two court listings of the same afternoon become one`() {
        val tennis = "tennis/atp"
        val events = listOf(
            ev("a", "Wimbledon Centre Court", tennis, base, base + 4 * hour),
            ev("b", "Wimbledon No.1 Court", tennis, base + 30 * 60_000L, base + 4 * hour),
        )
        val merged = LiveTvSportsSessions.mergeSameSession(events, now = base)

        assertEquals(1, merged.size)
        // The earliest listing names it, so a channel picked for it is kept between updates.
        assertEquals("a", merged.single().id)
        assertEquals("Wimbledon Centre Court", merged.single().title)
        // It spans both listings' time.
        assertEquals(base, merged.single().startMs)
        assertEquals(base + 4 * hour, merged.single().endMs)
    }

    @Test
    fun `two different matches an hour apart stay apart`() {
        // "Premier League" is in both titles but says nothing about which match this is.
        val events = listOf(
            ev("a", "Premier League: Arsenal v Chelsea", "soccer/eng.1", base, base + 2 * hour),
            ev("b", "Premier League: Everton v Spurs", "soccer/eng.1", base + hour, base + 3 * hour),
        )
        val merged = LiveTvSportsSessions.mergeSameSession(events, now = base)

        assertEquals(listOf("a", "b"), merged.map { it.id })
    }

    @Test
    fun `a title with nothing to tell it apart is left alone`() {
        // No distinguishing word means no safe merge: there is nothing to say the two are the same.
        val events = listOf(
            ev("a", "Tennis", "tennis/atp", base, base + 2 * hour),
            ev("b", "Tennis", "tennis/atp", base + 30 * 60_000L, base + 2 * hour),
        )
        val merged = LiveTvSportsSessions.mergeSameSession(events, now = base)
        assertEquals(listOf("a", "b"), merged.map { it.id })
    }

    @Test
    fun `wrestling never merges`() {
        // Every show is its own event; merging would join two wrestlers' separate matches.
        val wrestling = LiveTvSportsCatalog.leagues.firstOrNull { it.sport == Sport.WRESTLING }
        if (wrestling == null) return
        val events = listOf(
            ev("a", "WrestleMania Night One", wrestling.id, base, base + 3 * hour),
            ev("b", "WrestleMania Night Two", wrestling.id, base + hour, base + 4 * hour),
        )
        val merged = LiveTvSportsSessions.mergeSameSession(events, now = base)
        assertEquals(listOf("a", "b"), merged.map { it.id })
    }

    @Test
    fun `an event found by a followed name is left alone`() {
        val tennis = "tennis/atp"
        val events = listOf(
            ev("a", "Wimbledon Centre Court", tennis, base, base + 4 * hour),
            ev("b", "Wimbledon Centre Court", tennis, base + 30 * 60_000L, base + 4 * hour, word = "Djokovic"),
        )
        val merged = LiveTvSportsSessions.mergeSameSession(events, now = base)
        assertEquals(listOf("a", "b"), merged.map { it.id })
    }

    @Test
    fun `a merged run takes its state from its own span`() {
        val tennis = "tennis/atp"
        val events = listOf(
            ev("a", "Wimbledon Centre Court", tennis, base, base + 4 * hour),
            ev("b", "Wimbledon No.1 Court", tennis, base + 30 * 60_000L, base + 4 * hour),
        )
        assertEquals(GameState.PRE, LiveTvSportsSessions.mergeSameSession(events, base - hour).single().state)
        assertEquals(GameState.LIVE, LiveTvSportsSessions.mergeSameSession(events, base + hour).single().state)
        assertEquals(GameState.POST, LiveTvSportsSessions.mergeSameSession(events, base + 5 * hour).single().state)
    }

    @Test
    fun `its guide hits are carried over and deduplicated`() {
        val tennis = "tennis/atp"
        val program = com.nuvio.app.features.livetv.LiveTvEpgProgram("Centre Court", base, base + hour)
        val hit = GuideHit("chan1", program)
        val events = listOf(
            ev("a", "Wimbledon Centre Court", tennis, base, base + 4 * hour).copy(guideHits = listOf(hit)),
            ev("b", "Wimbledon No.1 Court", tennis, base + 30 * 60_000L, base + 4 * hour).copy(guideHits = listOf(hit)),
        )
        val merged = LiveTvSportsSessions.mergeSameSession(events, now = base)
        assertEquals(1, merged.single().guideHits.size)
        assertEquals("chan1", merged.single().guideHits.single().channelKey)
    }

    @Test
    fun `a single event comes back untouched`() {
        val one = listOf(ev("a", "Wimbledon Centre Court", "tennis/atp", base, base + hour))
        assertEquals(one, LiveTvSportsSessions.mergeSameSession(one, now = base))
    }

    @Test
    fun `the family words a guide uses are not what tells sessions apart`() {
        val league = league("tennis/atp")
        val words = LiveTvSportsSessions.sessionWords("ATP Tour Centre Court", league)
        assertTrue("centre" in words)
        assertTrue("court" in words)
        // The league's own names say nothing about which session this is, and neither does "tour".
        assertTrue("atp" !in words, "the league's own name is not a distinguishing word")
        assertTrue("tennis" !in words)
        assertTrue("tour" !in words)
    }
}
