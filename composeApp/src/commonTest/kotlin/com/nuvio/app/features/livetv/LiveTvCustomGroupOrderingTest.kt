package com.nuvio.app.features.livetv

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class LiveTvCustomGroupOrderingTest {
    @Test
    fun movesOnlyTheSelectedRowAndKeepsUnavailableMembers() {
        val members = listOf("a", "offline", "b", "c")
        assertEquals(listOf("a", "b", "offline", "c"), liveTvMoveGroupItem(members, 2, -1))
        assertEquals(listOf("a", "b", "offline", "c"), liveTvMoveGroupItem(members, 1, 1))
        assertSame(members, liveTvMoveGroupItem(members, -1, 1))
        assertSame(members, liveTvMoveGroupItem(members, 3, 1))
    }
    @Test
    fun draggingAcrossMultipleRowsPreservesTheOtherRows() {
        val members = listOf("a", "offline", "b", "c")
        assertEquals(listOf("c", "a", "offline", "b"), liveTvMoveGroupItemTo(members, 3, 0))
        assertSame(members, liveTvMoveGroupItemTo(members, 1, 4))
        assertSame(members, liveTvMoveGroupItemTo(members, 2, 2))
    }

    @Test
    fun bulkSelectionPreservesMembersOutsideTheSearchAndTheirOrder() {
        val members = listOf("offline", "a")
        val results = listOf("a", "b", "b", "c")
        val selected = liveTvToggleGroupSelection(members, results)
        assertEquals(listOf("offline", "a", "b", "c"), selected)
        assertEquals(listOf("offline"), liveTvToggleGroupSelection(selected, results))
        assertSame(members, liveTvToggleGroupSelection(members, emptyList()))
    }
}
