package com.nuvio.app.features.livetv.sports

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LiveTvSportsPinsTest {
    private val now = 1_700_000_000_000L
    private val minute = 60_000L

    private fun event(id: String, state: GameState) = SportsEvent(
        id = id,
        leagueId = "soccer/eng.1",
        startMs = now,
        state = state,
        title = "A v B",
    )

    // ---- toggle

    @Test
    fun `pinning adds the game`() {
        assertEquals(listOf("a"), LiveTvSportsPins.toggle(emptyList(), "a"))
    }

    @Test
    fun `pinning again unpins it`() {
        assertEquals(emptyList(), LiveTvSportsPins.toggle(listOf("a"), "a"))
    }

    @Test
    fun `three games can be pinned`() {
        var pins = emptyList<String>()
        pins = LiveTvSportsPins.toggle(pins, "a")
        pins = LiveTvSportsPins.toggle(pins, "b")
        pins = LiveTvSportsPins.toggle(pins, "c")
        assertEquals(listOf("a", "b", "c"), pins)
    }

    @Test
    fun `a fourth pin replaces the oldest`() {
        var pins = listOf("a", "b", "c")
        pins = LiveTvSportsPins.toggle(pins, "d")
        assertEquals(listOf("b", "c", "d"), pins)
    }

    @Test
    fun `toggling a game that is not pinned pins it`() {
        // Given two pins and a third id, the third joins rather than replacing either.
        assertEquals(listOf("b", "c", "a"), LiveTvSportsPins.toggle(listOf("b", "c"), "a"))
    }

    @Test
    fun `the order pins were added is kept`() {
        var pins = emptyList<String>()
        for (id in listOf("x", "y", "z")) pins = LiveTvSportsPins.toggle(pins, id)
        assertEquals(listOf("x", "y", "z"), pins)
    }

    // ---- firstSeen

    @Test
    fun `a live game is not timed`() {
        val seen = LiveTvSportsPins.firstSeen(
            listOf("a"),
            mapOf("a" to event("a", GameState.LIVE)),
            emptyMap(),
            now,
        )
        assertTrue(seen.isEmpty())
    }

    @Test
    fun `a finished game starts its clock the first time it is seen finished`() {
        val seen = LiveTvSportsPins.firstSeen(
            listOf("a"),
            mapOf("a" to event("a", GameState.POST)),
            emptyMap(),
            now,
        )
        assertEquals(now, seen["a"])
    }

    @Test
    fun `a clock already running is not reset`() {
        val earlier = now - 90 * minute
        val seen = LiveTvSportsPins.firstSeen(
            listOf("a"),
            mapOf("a" to event("a", GameState.POST)),
            mapOf("a" to earlier),
            now,
        )
        assertEquals(earlier, seen["a"])
    }

    @Test
    fun `a game that vanished starts its clock too`() {
        val seen = LiveTvSportsPins.firstSeen(listOf("a"), emptyMap(), emptyMap(), now)
        assertEquals(now, seen["a"])
    }

    @Test
    fun `a game that is live again stops being timed`() {
        val seen = LiveTvSportsPins.firstSeen(
            listOf("a"),
            mapOf("a" to event("a", GameState.LIVE)),
            mapOf("a" to now - 5 * minute),
            now,
        )
        assertTrue(seen.isEmpty())
    }

    @Test
    fun `unpinned games stop being timed`() {
        val seen = LiveTvSportsPins.firstSeen(
            listOf("b"),
            mapOf("a" to event("a", GameState.POST), "b" to event("b", GameState.LIVE)),
            mapOf("a" to now - minute),
            now,
        )
        assertTrue(seen.isEmpty())
    }

    // ---- dueToDrop

    @Test
    fun `a game that finished two minutes ago is dropped`() {
        val drop = LiveTvSportsPins.dueToDrop(
            listOf("a"),
            mapOf("a" to event("a", GameState.POST)),
            mapOf("a" to now - 2 * minute - 1),
            now,
        )
        assertEquals(listOf("a"), drop)
    }

    @Test
    fun `a game that finished just now is kept`() {
        val drop = LiveTvSportsPins.dueToDrop(
            listOf("a"),
            mapOf("a" to event("a", GameState.POST)),
            mapOf("a" to now - 30_000L),
            now,
        )
        assertTrue(drop.isEmpty())
    }

    @Test
    fun `a game that vanished waits ten minutes`() {
        assertEquals(
            emptyList(),
            LiveTvSportsPins.dueToDrop(listOf("a"), emptyMap(), mapOf("a" to now - 5 * minute), now),
        )
        assertEquals(
            listOf("a"),
            LiveTvSportsPins.dueToDrop(listOf("a"), emptyMap(), mapOf("a" to now - 11 * minute), now),
        )
    }

    @Test
    fun `a live game is never due to drop, however long it has been timed`() {
        val drop = LiveTvSportsPins.dueToDrop(
            listOf("a"),
            mapOf("a" to event("a", GameState.LIVE)),
            mapOf("a" to now - 60 * minute),
            now,
        )
        assertTrue(drop.isEmpty())
    }

    @Test
    fun `a pin never timed is never due`() {
        val drop = LiveTvSportsPins.dueToDrop(
            listOf("a"),
            mapOf("a" to event("a", GameState.POST)),
            emptyMap(),
            now,
        )
        assertTrue(drop.isEmpty())
    }

    @Test
    fun `only the pins that are due come back`() {
        val drop = LiveTvSportsPins.dueToDrop(
            listOf("a", "b", "c"),
            mapOf(
                "a" to event("a", GameState.POST),
                "b" to event("b", GameState.LIVE),
                "c" to event("c", GameState.POST),
            ),
            mapOf("a" to now - 5 * minute, "b" to now - 5 * minute, "c" to now - minute),
            now,
        )
        assertEquals(listOf("a"), drop)
    }

    @Test
    fun `a game in an off state is treated as finished`() {
        val drop = LiveTvSportsPins.dueToDrop(
            listOf("a"),
            mapOf("a" to event("a", GameState.OFF)),
            mapOf("a" to now - 5 * minute),
            now,
        )
        assertEquals(listOf("a"), drop)
    }

    @Test
    fun `the linger times are the two minutes and ten the corner shows`() {
        assertEquals(120_000L, LiveTvSportsPins.FINAL_LINGER_MS)
        assertEquals(600_000L, LiveTvSportsPins.GONE_LINGER_MS)
        assertEquals(3, LiveTvSportsPins.MAX_PINS)
    }
}
