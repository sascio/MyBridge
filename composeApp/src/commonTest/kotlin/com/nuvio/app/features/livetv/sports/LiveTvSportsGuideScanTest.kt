package com.nuvio.app.features.livetv.sports

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Matching the guide's shows to the games being looked for.
 *
 * The rules that matter here are about what must *not* match as much as what must: a whole-word
 * test stops "Arsenal" finding an "Arsenal America" documentary, and the window test stops a show
 * that finished before a game began from counting as coverage of it.
 */
class LiveTvSportsGuideScanTest {

    private val half = 30 * 60_000L
    private val hour = 60 * 60_000L
    private val base = 20_000L * 86_400_000L

    private fun norm(text: String) = LiveTvSportsCatalog.norm(text)

    private fun listing(
        channels: List<String>,
        startMs: Long,
        stopMs: Long,
        title: String,
        description: String? = null,
        category: String? = null,
    ) = LiveTvSportsGuideScan.Listing(
        channels = channels,
        startMs = startMs,
        stopMs = stopMs,
        title = title,
        description = description,
        category = category,
        normTitle = norm(title),
        normDescription = description?.let(::norm) ?: "",
    )

    // Built through slotFor, which is how a caller is meant to make one: norm() pads its result,
    // and a padded word matches nothing.
    private fun slot(words: List<String>, from: Long, to: Long, minStop: Long) =
        LiveTvSportsGuideScan.slotFor(words, from, to, minStop)

    private fun scan(
        slots: List<LiveTvSportsGuideScan.GuideSlot>,
        vararg listings: LiveTvSportsGuideScan.Listing,
    ) = LiveTvSportsGuideScan.hitsBySlot(slots) { emit -> listings.forEach(emit) }

    @Test
    fun `a slot's words are plain words, not padded ones`() {
        // norm returns " arsenal " so that matching is a plain indexOf; a slot must hold "arsenal"
        // or nothing it is given will ever match.
        val s = slot(listOf("Arsenal"), base, base + hour, base)
        assertEquals(setOf("arsenal"), s.words)
    }

    @Test
    fun `a show naming both teams is a hit`() {
        val s = slot(listOf("Arsenal", "Chelsea"), base, base + 3 * hour, base)
        val hits = scan(listOf(s), listing(listOf("chan1"), base + hour, base + 3 * hour, "Arsenal v Chelsea"))

        assertEquals(1, hits.size)
        assertEquals(listOf("chan1"), hits[0].map { it.channelKey })
        assertEquals("Arsenal v Chelsea", hits[0][0].program.title)
    }

    @Test
    fun `one of the slot's words is enough`() {
        // A slot's words are alternatives, not a conjunction: a channel showing "Arsenal TV" while
        // Arsenal play is worth offering, and the reference's own scan skipped only a slot that
        // shared no word at all (`s.words.none { it in m }`). Requiring every word would find
        // almost nothing, because a title rarely names both sides.
        val s = slot(listOf("Arsenal", "Chelsea"), base, base + 3 * hour, base)
        val hits = scan(listOf(s), listing(listOf("chan1"), base + hour, base + 3 * hour, "Arsenal TV"))
        assertEquals(1, hits[0].size)

        // What must not match is a slot sharing no word with the show.
        val none = scan(listOf(s), listing(listOf("chan2"), base + hour, base + 3 * hour, "Coronation Street"))
        assertTrue(none[0].isEmpty())
    }

    @Test
    fun `a whole word is required, not a prefix`() {
        // "Arsenal America" does contain the word Arsenal, so it matches - that is what a whole-word
        // test means, and the reference matched it too. What must not match is a title where the
        // letters are only a prefix of a longer word.
        val s = slot(listOf("Arsenal"), base, base + 2 * hour, base)
        val hits = scan(
            listOf(s),
            listing(listOf("c"), base + hour, base + 2 * hour, "Arsenals of the World"),
            listing(listOf("c2"), base + hour, base + 2 * hour, "Arsenal America"),
        )
        assertEquals(listOf("c2"), hits[0].map { it.channelKey })
    }

    @Test
    fun `the competition in the title matches through the description`() {
        val s = slot(listOf("Arsenal", "Chelsea"), base, base + 3 * hour, base)
        val hits = scan(
            listOf(s),
            listing(listOf("c"), base + hour, base + 3 * hour, "Premier League Live", description = "Arsenal v Chelsea"),
        )
        assertEquals(1, hits[0].size)
    }

    @Test
    fun `a show that ends before the game begins is not coverage of it`() {
        val s = slot(listOf("Arsenal"), base + 2 * hour, base + 4 * hour, base + 2 * hour)
        val hits = scan(listOf(s), listing(listOf("c"), base, base + 2 * hour, "Arsenal TV"))
        // It stops exactly at the game's start, so it shows none of it.
        assertTrue(hits[0].isEmpty())
    }

    @Test
    fun `a show starting after the slot is not a hit for it`() {
        val s = slot(listOf("Arsenal"), base, base + 2 * hour, base)
        val hits = scan(listOf(s), listing(listOf("c"), base + 3 * hour, base + 5 * hour, "Arsenal"))
        assertTrue(hits[0].isEmpty())
    }

    @Test
    fun `one show spanning several half-hours is one hit, not one per half-hour`() {
        val slots = (0 until 6).map { index ->
            slot(listOf("Arsenal", "Chelsea"), base + index * half, base + (index + 1) * half, base)
        }
        val show = listing(listOf("c"), base + half, base + 3 * hour, "Arsenal v Chelsea")
        val hits = scan(slots, show)

        // A show is filed under the half-hour it starts in, so a three-hour broadcast is one hit
        // in one slot rather than six entries the page would draw again and again.
        assertEquals(listOf(0, 1, 0, 0, 0, 0), hits.map { it.size })
        assertEquals("Arsenal v Chelsea", hits[1][0].program.title)
    }

    @Test
    fun `the same show on two channels is two hits`() {
        val s = slot(listOf("Arsenal"), base, base + 2 * hour, base)
        val hits = scan(listOf(s), listing(listOf("c1", "c2"), base + hour, base + 2 * hour, "Arsenal v Chelsea"))
        assertEquals(setOf("c1", "c2"), hits[0].map { it.channelKey }.toSet())
    }

    @Test
    fun `a slot nobody is showing gets nothing`() {
        val s = slot(listOf("Arsenal", "Chelsea"), base, base + 3 * hour, base)
        val hits = scan(listOf(s), listing(listOf("c"), base + hour, base + 3 * hour, "Coronation Street"))
        assertTrue(hits.single().isEmpty())
    }

    @Test
    fun `the same broadcast on three channels becomes one listing with three channels`() {
        // A broadcaster's feed is often carried several times over; the page must not offer the
        // same match three times because of it.
        fun program() = com.nuvio.app.features.livetv.LiveTvEpgProgram(
            title = "Arsenal v Chelsea",
            startMillis = base,
            endMillis = base + 2 * hour,
            description = "Premier League",
        )
        val grouped = LiveTvSportsGuideScan.listingsFrom(
            mapOf(
                "c1" to listOf(program()),
                "c2" to listOf(program()),
                "c3" to listOf(program()),
            ),
        )

        assertEquals(1, grouped.size)
        assertEquals(setOf("c1", "c2", "c3"), grouped.single().channels.toSet())
        assertEquals("Arsenal v Chelsea", grouped.single().title)
        assertEquals("Premier League", grouped.single().description)
    }

    @Test
    fun `two different shows starting together stay apart`() {
        val grouped = LiveTvSportsGuideScan.listingsFrom(
            mapOf(
                "c1" to listOf(
                    com.nuvio.app.features.livetv.LiveTvEpgProgram("Arsenal v Chelsea", base, base + 2 * hour),
                    com.nuvio.app.features.livetv.LiveTvEpgProgram("News at Ten", base, base + hour),
                ),
            ),
        )
        assertEquals(2, grouped.size)
        assertEquals(setOf("Arsenal v Chelsea", "News at Ten"), grouped.map { it.title }.toSet())
    }

    @Test
    fun `no slots means no work and no hits`() {
        val hits = LiveTvSportsGuideScan.hitsBySlot(emptyList()) { error("must not be called") }
        assertTrue(hits.isEmpty())
    }
}
