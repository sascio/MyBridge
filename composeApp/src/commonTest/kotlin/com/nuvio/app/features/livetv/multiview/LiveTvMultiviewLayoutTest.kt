package com.nuvio.app.features.livetv.multiview

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Multiview arrangements and pane navigation, ported from the reference
 * `MultiviewUiPolicy.kt`.
 *
 * The parts worth pinning down are the ones that are invisible when wrong: a rectangle that
 * does not tile the video area leaves a dead strip on screen, and a highlight that wraps at an
 * edge instead of stopping feels like the remote broke.
 */
class LiveTvMultiviewLayoutTest {

    private val allLayouts = LiveTvMultiviewLayout.entries

    @Test
    fun `every layout covers the whole video area exactly once`() {
        for (layout in allLayouts) {
            val panes = liveTvMultiviewPaneBounds(layout)
            assertEquals(layout.paneCount, panes.size, "pane count for $layout")
            assertEquals(panes.indices.toList(), panes.map { it.id }, "pane ids for $layout")

            // Areas that overlap or leave gaps both show up as a mismatch against 1.0.
            val total = panes.sumOf { ((it.right - it.left) * (it.bottom - it.top)).toDouble() }
            assertEquals(1.0, total, 1e-6, "area coverage for $layout")

            for (pane in panes) {
                assertTrue(pane.right > pane.left, "width of pane ${pane.id} in $layout")
                assertTrue(pane.bottom > pane.top, "height of pane ${pane.id} in $layout")
                assertTrue(pane.left >= 0f && pane.top >= 0f, "origin of pane ${pane.id} in $layout")
                assertTrue(pane.right <= 1f && pane.bottom <= 1f, "bounds of pane ${pane.id} in $layout")
            }
        }
    }

    @Test
    fun `arrangement is chosen from the pane count`() {
        assertEquals(LiveTvMultiviewLayout.ONE, LiveTvMultiviewLayout.forPaneCount(1))
        assertEquals(LiveTvMultiviewLayout.TWO, LiveTvMultiviewLayout.forPaneCount(2))
        assertEquals(LiveTvMultiviewLayout.THREE, LiveTvMultiviewLayout.forPaneCount(3))
        assertEquals(LiveTvMultiviewLayout.FOUR, LiveTvMultiviewLayout.forPaneCount(4))
        // Out of range clamps rather than throwing.
        assertEquals(LiveTvMultiviewLayout.ONE, LiveTvMultiviewLayout.forPaneCount(0))
        assertEquals(LiveTvMultiviewLayout.FOUR, LiveTvMultiviewLayout.forPaneCount(9))
    }

    @Test
    fun `navigation never leaves the layout`() {
        for (layout in allLayouts) {
            for (from in 0 until layout.paneCount) {
                for (direction in LiveTvMultiviewDirection.entries) {
                    val next = liveTvMultiviewNextPane(layout, from, direction)
                    assertTrue(
                        next in 0 until layout.paneCount,
                        "$layout from $from $direction produced $next",
                    )
                }
            }
        }
    }

    @Test
    fun `an out of range pane is clamped into the layout`() {
        assertEquals(1, liveTvMultiviewVisiblePane(LiveTvMultiviewLayout.TWO, 7))
        assertEquals(0, liveTvMultiviewVisiblePane(LiveTvMultiviewLayout.TWO, -3))
    }

    @Test
    fun `a single pane ignores every direction`() {
        for (direction in LiveTvMultiviewDirection.entries) {
            assertEquals(0, liveTvMultiviewNextPane(LiveTvMultiviewLayout.ONE, 0, direction))
        }
    }

    @Test
    fun `two panes only move left and right`() {
        val layout = LiveTvMultiviewLayout.TWO
        assertEquals(1, liveTvMultiviewNextPane(layout, 0, LiveTvMultiviewDirection.RIGHT))
        assertEquals(0, liveTvMultiviewNextPane(layout, 1, LiveTvMultiviewDirection.LEFT))
        // Up and down do nothing rather than jumping to the other pane.
        assertEquals(0, liveTvMultiviewNextPane(layout, 0, LiveTvMultiviewDirection.DOWN))
        assertEquals(1, liveTvMultiviewNextPane(layout, 1, LiveTvMultiviewDirection.UP))
    }

    @Test
    fun `the four pane grid steps by row and column`() {
        val layout = LiveTvMultiviewLayout.FOUR
        assertEquals(1, liveTvMultiviewNextPane(layout, 0, LiveTvMultiviewDirection.RIGHT))
        assertEquals(0, liveTvMultiviewNextPane(layout, 1, LiveTvMultiviewDirection.LEFT))
        assertEquals(2, liveTvMultiviewNextPane(layout, 0, LiveTvMultiviewDirection.DOWN))
        assertEquals(0, liveTvMultiviewNextPane(layout, 2, LiveTvMultiviewDirection.UP))
        // At the edge the highlight stays put.
        assertEquals(1, liveTvMultiviewNextPane(layout, 1, LiveTvMultiviewDirection.RIGHT))
        assertEquals(0, liveTvMultiviewNextPane(layout, 0, LiveTvMultiviewDirection.LEFT))
    }

    @Test
    fun `the big left arrangement treats the large pane as home`() {
        val layout = LiveTvMultiviewLayout.THREE_BIG_LEFT
        assertEquals(0, liveTvMultiviewNextPane(layout, 2, LiveTvMultiviewDirection.LEFT))
        assertEquals(1, liveTvMultiviewNextPane(layout, 0, LiveTvMultiviewDirection.RIGHT))
        assertEquals(1, liveTvMultiviewNextPane(layout, 2, LiveTvMultiviewDirection.UP))
        assertEquals(2, liveTvMultiviewNextPane(layout, 1, LiveTvMultiviewDirection.DOWN))
    }

    @Test
    fun `back steps out one level at a time`() {
        assertEquals(
            LiveTvMultiviewBack.CLOSE_PICKER,
            liveTvMultiviewBackAction(pickerOpen = true, overlaysShown = true, fullScreen = true),
        )
        assertEquals(
            LiveTvMultiviewBack.ALL_PANES,
            liveTvMultiviewBackAction(pickerOpen = false, overlaysShown = true, fullScreen = true),
        )
        assertEquals(
            LiveTvMultiviewBack.HIDE_OVERLAYS,
            liveTvMultiviewBackAction(pickerOpen = false, overlaysShown = true, fullScreen = false),
        )
        assertEquals(
            LiveTvMultiviewBack.LEAVE,
            liveTvMultiviewBackAction(pickerOpen = false, overlaysShown = false),
        )
    }

    @Test
    fun `overlays stay while the bar is focused or a picker is open`() {
        assertTrue(liveTvMultiviewOverlaysStay(barFocused = true, pickerOpen = false))
        assertTrue(liveTvMultiviewOverlaysStay(barFocused = false, pickerOpen = true))
        assertFalse(liveTvMultiviewOverlaysStay(barFocused = false, pickerOpen = false))
    }

    @Test
    fun `a loading or failed pane keeps its label`() {
        assertTrue(liveTvMultiviewPaneKeepsLabel(isBuffering = true, hasError = false))
        assertTrue(liveTvMultiviewPaneKeepsLabel(isBuffering = false, hasError = true))
        assertFalse(liveTvMultiviewPaneKeepsLabel(isBuffering = false, hasError = false))
    }

    @Test
    fun `full screen cycles only through filled panes`() {
        val filled = listOf(0, 2)
        assertEquals(2, liveTvMultiviewNextFullPane(filled, from = 0, forward = true))
        // Backwards from the first wraps to the last, which is what a cycle means: pressing
        // left on the first full-screen pane must go somewhere, not nowhere.
        assertEquals(2, liveTvMultiviewNextFullPane(filled, from = 0, forward = false))
        assertEquals(0, liveTvMultiviewNextFullPane(filled, from = 2, forward = true))
        // A pane that is not filled starts from the first one.
        assertEquals(0, liveTvMultiviewNextFullPane(filled, from = 1, forward = true))
        // Nothing to move to leaves the highlight alone.
        assertEquals(3, liveTvMultiviewNextFullPane(emptyList(), from = 3, forward = true))
    }

    @Test
    fun `the buffer budget is clamped into a workable range`() {
        val mib = 1024L * 1024L
        assertEquals((24 * mib).toInt(), LiveTvMultiviewBufferBudget.totalBytes(1))
        assertEquals((96 * mib).toInt(), LiveTvMultiviewBufferBudget.totalBytes(100_000))
        assertEquals(
            LiveTvMultiviewBufferBudget.totalBytes(2048) / 4,
            LiveTvMultiviewBufferBudget.bytesPerPane(LiveTvMultiviewBufferBudget.totalBytes(2048)),
        )
    }
}
