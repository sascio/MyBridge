package com.nuvio.app.features.usenet

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BuiltInUsenetOrderTest {
    private val a = "https://a.example/manifest.json"
    private val b = "https://b.example/manifest.json"
    private val c = "https://c.example/manifest.json"

    @Test
    fun neverMovedSitsAfterEveryAddon() {
        assertEquals(3, BuiltInUsenetOrder.index(listOf(a, b, c), addonsAbove = null))
        assertEquals(
            listOf("A", "B", "C", "Usenet"),
            BuiltInUsenetOrder.sourceOrder(listOf("A", "B", "C"), listOf(a, b, c), "Usenet", null)
        )
    }

    @Test
    fun followsTheLowestAddonStillAboveIt() {
        // Placed third originally, so a and b are above it; both still installed.
        assertEquals(2, BuiltInUsenetOrder.index(listOf(a, b, c), addonsAbove = listOf(a, b)))

        // The addon directly above it is removed on another device: it drops to just after a.
        assertEquals(1, BuiltInUsenetOrder.index(listOf(a, c), addonsAbove = listOf(a, b)))

        // Everything above it is gone: it surfaces to the top, never past the end.
        assertEquals(0, BuiltInUsenetOrder.index(listOf(c), addonsAbove = listOf(a, b)))
    }

    @Test
    fun matchesAboveByNormalisedUrl() {
        assertEquals(
            1,
            BuiltInUsenetOrder.index(
                listOf("https://A.example/manifest.json/", b),
                addonsAbove = listOf(a)
            )
        )
    }

    @Test
    fun sourceOrderInsertsAtTheComputedPlace() {
        assertEquals(
            listOf("A", "Usenet", "B", "C"),
            BuiltInUsenetOrder.sourceOrder(listOf("A", "B", "C"), listOf(a, b, c), "Usenet", listOf(a))
        )
    }

    @Test
    fun sourceOrderWithoutUsenetIsUnchanged() {
        val names = listOf("A", "B")
        assertEquals(names, BuiltInUsenetOrder.sourceOrder(names, listOf(a, b), null, null))
    }

    @Test
    fun movingAnAddonReordersItAndRecordsWhoStaysAbove() {
        // Usenet last, so every addon is above it before the move.
        val up = BuiltInUsenetOrder.move(listOf(a, b, c), usenetIndex = 3, url = c, direction = -1)
        assertEquals(listOf(a, c, b), up?.addonUrls)
        assertEquals(listOf(a, c, b), up?.addonsAbove)

        val down = BuiltInUsenetOrder.move(listOf(a, b, c), usenetIndex = 3, url = a, direction = 1)
        assertEquals(listOf(b, a, c), down?.addonUrls)
        assertEquals(listOf(b, a, c), down?.addonsAbove)
    }

    @Test
    fun movingUsenetRecordsTheAddonsLeftAboveIt() {
        // Usenet sits directly after a; moving it up leaves nothing above it.
        val up = BuiltInUsenetOrder.move(listOf(a, b, c), usenetIndex = 1, url = null, direction = -1)
        assertEquals(listOf(a, b, c), up?.addonUrls)
        assertEquals(emptyList(), up?.addonsAbove)

        // Usenet sits between a and b; moving it down to after b leaves a and b above it.
        val down = BuiltInUsenetOrder.move(listOf(a, b, c), usenetIndex = 1, url = null, direction = 1)
        assertEquals(listOf(a, b, c), down?.addonUrls)
        assertEquals(listOf(a, b), down?.addonsAbove)
    }

    @Test
    fun moveAtTheEndsIsNull() {
        // a is the first entry, so it cannot move up; Usenet last cannot move down.
        assertNull(BuiltInUsenetOrder.move(listOf(a, b), usenetIndex = 2, url = a, direction = -1))
        assertNull(BuiltInUsenetOrder.move(listOf(a, b), usenetIndex = 2, url = null, direction = 1))
        // An addon that is not installed cannot move at all.
        assertNull(BuiltInUsenetOrder.move(listOf(a, b), usenetIndex = 2, url = "https://nope", direction = 1))
    }
}
