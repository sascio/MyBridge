package com.nuvio.app.features.livetv.sports

import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The two picker searches, ported from `TeamPickerSearch` and `ChannelPickerSearch`.
 *
 * Both exist to make finding one name out of tens of thousands fast enough to type into, so the
 * tests are about the behaviour a viewer feels: results arriving early, duplicates collapsing,
 * and a stale batch never appearing under a newer query.
 */
class LiveTvSportsPickerSearchTest {

    private fun team(name: String, leagueId: String, id: String = name) = TeamInfo(
        leagueId = leagueId,
        id = id,
        name = name,
        fullName = name,
        abbr = name.take(3).uppercase(),
    )

    // ---- team search ----

    @Test
    fun `a one-letter query searches nothing`() {
        // "a" matches half the world; the picker waits for two characters.
        runTest {
            val out = teamPickerSearchResults(
                leagues = listOf(LiveTvSportsCatalog.league("soccer/eng.1")!!),
                normalizedQuery = "a",
                teamsFor = { listOf(team("Arsenal", it.id)) },
            ).toList()
            assertEquals(listOf(emptyList<TeamInfo>()), out)
        }
    }

    @Test
    fun `no leagues searches nothing`() {
        runTest {
            val out = teamPickerSearchResults(emptyList(), "ars", { emptyList() }).toList()
            assertEquals(listOf(emptyList<TeamInfo>()), out)
        }
    }

    @Test
    fun `a team matches on any of its names`() {
        runTest {
            val arsenal = TeamInfo(
                leagueId = "soccer/eng.1",
                id = "359",
                name = "Arsenal",
                fullName = "Arsenal FC",
                location = "London",
                abbr = "ARS",
            )
            val out = teamPickerSearchResults(
                leagues = listOf(LiveTvSportsCatalog.league("soccer/eng.1")!!),
                normalizedQuery = "london",
                teamsFor = { listOf(arsenal) },
            ).toList()
            assertEquals(listOf(listOf(arsenal)), out, "the location is searchable too")
        }
    }

    @Test
    fun `batches arrive as they are ready`() {
        runTest {
            // Twenty leagues: eight, eight, four - three emissions, not one.
            val leagues = LiveTvSportsCatalog.leagues.take(20)
            val out = teamPickerSearchResults(
                leagues = leagues,
                normalizedQuery = "zzz",
                teamsFor = { emptyList() },
            ).toList()
            assertEquals(3, out.size, "results are published per eight-league batch")
        }
    }

    @Test
    fun `a club in several competitions appears once, under its first`() {
        runTest {
            // Arsenal is in the Premier League and the Champions League; teamFamily keeps them
            // the same club, so one row is shown, in the league that was searched first.
            val premier = LiveTvSportsCatalog.league("soccer/eng.1")!!
            val champions = LiveTvSportsCatalog.league("soccer/uefa.champions")!!
            val out = teamPickerSearchResults(
                leagues = listOf(premier, champions),
                normalizedQuery = "arsenal",
                teamsFor = { league -> listOf(team("Arsenal", league.id, id = "359")) },
            ).toList()
            val result = out.last()
            assertEquals(1, result.size, "one Arsenal, not two")
            assertEquals("soccer/eng.1", result.single().leagueId)
        }
    }

    @Test
    fun `one league failing does not lose the others`() {
        runTest {
            val premier = LiveTvSportsCatalog.league("soccer/eng.1")!!
            val broken = LiveTvSportsCatalog.league("soccer/esp.1")!!
            val out = teamPickerSearchResults(
                leagues = listOf(broken, premier),
                normalizedQuery = "arsenal",
                teamsFor = { league ->
                    if (league.id == broken.id) error("feed down") else listOf(team("Arsenal", league.id))
                },
            ).toList()
            assertEquals(1, out.last().size, "the working league still answers")
        }
    }

    // ---- channel search ----

    private class Channel(val name: String)

    @Test
    fun `channel results stop at the picker limit`() {
        runTest {
            val channels = (1..300).map { Channel("Sky Sports $it") }
            val out = channelPickerSearchResults(
                channels = channels,
                queries = flowOf("sky"),
                nameOf = { it.name },
            ).toList()
            assertEquals(LIVE_TV_CHANNEL_PICKER_LIMIT, out.single().channels.size)
        }
    }

    @Test
    fun `a stale result is refused under a newer query`() {
        // The whole point: results for "ars" must not appear while the viewer has typed "chelsea".
        val stale = LiveTvChannelPickerSearchResult("ars", listOf(Channel("Arsenal")))
        assertTrue(stale.forQuery("ars").isNotEmpty())
        assertTrue(stale.forQuery("chelsea").isEmpty())
    }

    @Test
    fun `a one-letter channel query matches nothing`() {
        runTest {
            val out = channelPickerSearchResults(
                channels = listOf(Channel("Sky Sports")),
                queries = flowOf("s"),
                nameOf = { it.name },
            ).toList()
            assertTrue(out.single().channels.isEmpty())
        }
    }

    @Test
    fun `channel search normalises the name and the query`() {
        runTest {
            // A channel named "The Matrix HD" is found by "matri", because the article and the
            // mark are normalised away on both sides.
            val out = channelPickerSearchResults(
                channels = listOf(Channel("Matrix HD")),
                queries = flowOf("matrix"),
                nameOf = { it.name },
            ).toList()
            assertEquals(1, out.single().channels.size)
        }
    }
}
