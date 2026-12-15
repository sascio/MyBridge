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
}
