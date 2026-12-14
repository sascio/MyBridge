package com.nuvio.app.features.livetv.multiview

/**
 * Multiview arrangements and pane navigation.
 *
 * Ported from the reference `MultiviewUiPolicy.kt` / `MultiviewSessionCore.kt`. The reference
 * offers nine arrangements rather than a single grid, because a 2x2 grid is wrong for two
 * channels (you get two letterboxed strips instead of two usable windows) and wrong for three
 * (one slot is wasted). Each arrangement carries its own pane rectangles and its own rules for
 * which way a remote's arrow keys move the highlight, so the highlight can never wander off the
 * video area or wrap somewhere unexpected.
 */
enum class LiveTvMultiviewLayout(val paneCount: Int) {
    ONE(1),
    TWO(2),
    THREE(3),
    FOUR(4),
    TWO_STACKED(2),
    THREE_WIDE_TOP(3),
    THREE_BIG_LEFT(3),
    FOUR_WIDE_TOP(4),
    ;

    companion object {
        /** The arrangement that best fits [count] channels while keeping the common shapes. */
        fun forPaneCount(count: Int): LiveTvMultiviewLayout = when (count.coerceIn(1, 4)) {
            1 -> ONE
            2 -> TWO
            3 -> THREE
            else -> FOUR
        }
    }
}

/** A pane's rectangle, as fractions of the available video area. */
data class LiveTvMultiviewPaneBounds(
    val id: Int,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

enum class LiveTvMultiviewDirection { LEFT, RIGHT, UP, DOWN }

/** The rectangle of every pane in [layout], in pane order. */
fun liveTvMultiviewPaneBounds(layout: LiveTvMultiviewLayout): List<LiveTvMultiviewPaneBounds> = when (layout) {
    LiveTvMultiviewLayout.ONE -> listOf(
        LiveTvMultiviewPaneBounds(0, 0f, 0f, 1f, 1f),
    )
    LiveTvMultiviewLayout.TWO -> listOf(
        LiveTvMultiviewPaneBounds(0, 0f, 0f, .5f, 1f),
        LiveTvMultiviewPaneBounds(1, .5f, 0f, 1f, 1f),
    )
    LiveTvMultiviewLayout.THREE -> listOf(
        LiveTvMultiviewPaneBounds(0, 0f, 0f, .5f, .5f),
        LiveTvMultiviewPaneBounds(1, .5f, 0f, 1f, .5f),
        LiveTvMultiviewPaneBounds(2, 0f, .5f, 1f, 1f),
    )
    LiveTvMultiviewLayout.FOUR -> listOf(
        LiveTvMultiviewPaneBounds(0, 0f, 0f, .5f, .5f),
        LiveTvMultiviewPaneBounds(1, .5f, 0f, 1f, .5f),
        LiveTvMultiviewPaneBounds(2, 0f, .5f, .5f, 1f),
        LiveTvMultiviewPaneBounds(3, .5f, .5f, 1f, 1f),
    )
    LiveTvMultiviewLayout.TWO_STACKED -> listOf(
        LiveTvMultiviewPaneBounds(0, 0f, 0f, 1f, .5f),
        LiveTvMultiviewPaneBounds(1, 0f, .5f, 1f, 1f),
    )
    // One wide pane on top, two below.
    LiveTvMultiviewLayout.THREE_WIDE_TOP -> listOf(
        LiveTvMultiviewPaneBounds(0, 0f, 0f, 1f, .6f),
        LiveTvMultiviewPaneBounds(1, 0f, .6f, .5f, 1f),
        LiveTvMultiviewPaneBounds(2, .5f, .6f, 1f, 1f),
    )
    // One big pane on the left, two stacked on the right.
    LiveTvMultiviewLayout.THREE_BIG_LEFT -> listOf(
        LiveTvMultiviewPaneBounds(0, 0f, 0f, .6f, 1f),
        LiveTvMultiviewPaneBounds(1, .6f, 0f, 1f, .5f),
        LiveTvMultiviewPaneBounds(2, .6f, .5f, 1f, 1f),
    )
    // One wide pane on top, three in a row below.
    LiveTvMultiviewLayout.FOUR_WIDE_TOP -> listOf(
        LiveTvMultiviewPaneBounds(0, 0f, 0f, 1f, .6f),
        LiveTvMultiviewPaneBounds(1, 0f, .6f, 1f / 3f, 1f),
        LiveTvMultiviewPaneBounds(2, 1f / 3f, .6f, 2f / 3f, 1f),
        LiveTvMultiviewPaneBounds(3, 2f / 3f, .6f, 1f, 1f),
    )
}

/** Focus stays on a visible pane when a smaller layout removes the current pane. */
fun liveTvMultiviewVisiblePane(layout: LiveTvMultiviewLayout, paneId: Int): Int =
    paneId.coerceIn(0, layout.paneCount - 1)

/**
 * Where a remote's arrow key moves the highlight.
 *
 * Each arrangement has its own topology, so this is spelled out per layout rather than guessed
 * from the rectangles: at an edge the highlight stays put instead of wrapping to an unrelated
 * pane, which on a TV is disorienting because there is no visible cue that it wrapped.
 */
fun liveTvMultiviewNextPane(
    layout: LiveTvMultiviewLayout,
    fromPane: Int,
    direction: LiveTvMultiviewDirection,
): Int {
    val pane = liveTvMultiviewVisiblePane(layout, fromPane)
    return when (layout) {
        LiveTvMultiviewLayout.ONE -> pane
        LiveTvMultiviewLayout.TWO -> when (direction) {
            LiveTvMultiviewDirection.LEFT -> 0
            LiveTvMultiviewDirection.RIGHT -> 1
            else -> pane
        }
        LiveTvMultiviewLayout.THREE -> when (direction) {
            LiveTvMultiviewDirection.LEFT -> if (pane == 1) 0 else pane
            LiveTvMultiviewDirection.RIGHT -> if (pane == 0) 1 else pane
            LiveTvMultiviewDirection.UP -> if (pane == 2) 0 else pane
            LiveTvMultiviewDirection.DOWN -> 2
        }
        LiveTvMultiviewLayout.FOUR -> when (direction) {
            LiveTvMultiviewDirection.LEFT -> if (pane % 2 == 1) pane - 1 else pane
            LiveTvMultiviewDirection.RIGHT -> if (pane % 2 == 0) pane + 1 else pane
            LiveTvMultiviewDirection.UP -> if (pane >= 2) pane - 2 else pane
            LiveTvMultiviewDirection.DOWN -> if (pane < 2) pane + 2 else pane
        }
        LiveTvMultiviewLayout.TWO_STACKED -> when (direction) {
            LiveTvMultiviewDirection.UP -> 0
            LiveTvMultiviewDirection.DOWN -> 1
            else -> pane
        }
        LiveTvMultiviewLayout.THREE_WIDE_TOP -> when (direction) {
            LiveTvMultiviewDirection.LEFT -> if (pane == 2) 1 else pane
            LiveTvMultiviewDirection.RIGHT -> if (pane == 1) 2 else pane
            LiveTvMultiviewDirection.UP -> 0
            LiveTvMultiviewDirection.DOWN -> if (pane == 0) 1 else pane
        }
        LiveTvMultiviewLayout.THREE_BIG_LEFT -> when (direction) {
            LiveTvMultiviewDirection.LEFT -> 0
            LiveTvMultiviewDirection.RIGHT -> if (pane == 0) 1 else pane
            LiveTvMultiviewDirection.UP -> if (pane == 2) 1 else pane
            LiveTvMultiviewDirection.DOWN -> if (pane == 1) 2 else pane
        }
        LiveTvMultiviewLayout.FOUR_WIDE_TOP -> when (direction) {
            LiveTvMultiviewDirection.LEFT -> if (pane >= 2) pane - 1 else pane
            LiveTvMultiviewDirection.RIGHT -> if (pane in 1..2) pane + 1 else pane
            LiveTvMultiviewDirection.UP -> 0
            LiveTvMultiviewDirection.DOWN -> if (pane == 0) 2 else pane
        }
    }
}

/** How long the top bar, pane names and pane edges stay up after the last button press. */
const val LIVETV_MULTIVIEW_OVERLAY_MS = 5_000L

/** The overlays never fade while the highlight is on the top bar or a picker is open. */
fun liveTvMultiviewOverlaysStay(barFocused: Boolean, pickerOpen: Boolean): Boolean = barFocused || pickerOpen

/** A pane that is still loading or has failed keeps its name and edge, so it is never an unnamed black box. */
fun liveTvMultiviewPaneKeepsLabel(isBuffering: Boolean, hasError: Boolean): Boolean = isBuffering || hasError

enum class LiveTvMultiviewBack { CLOSE_PICKER, ALL_PANES, HIDE_OVERLAYS, LEAVE }

/**
 * Back steps out one level at a time: the picker, then a full-screen pane back to all panes, then
 * the overlays, and only leaves Multiview once they are hidden.
 */
fun liveTvMultiviewBackAction(
    pickerOpen: Boolean,
    overlaysShown: Boolean,
    fullScreen: Boolean = false,
): LiveTvMultiviewBack = when {
    pickerOpen -> LiveTvMultiviewBack.CLOSE_PICKER
    fullScreen -> LiveTvMultiviewBack.ALL_PANES
    overlaysShown -> LiveTvMultiviewBack.HIDE_OVERLAYS
    else -> LiveTvMultiviewBack.LEAVE
}

/** Left/Right in full screen: the next pane that has something in it, going round; [from] if there is no other. */
fun liveTvMultiviewNextFullPane(filled: List<Int>, from: Int, forward: Boolean): Int {
    if (filled.isEmpty()) return from
    val at = filled.indexOf(from)
    if (at < 0) return filled.first()
    return filled[(at + (if (forward) 1 else -1) + filled.size) % filled.size]
}

/**
 * The channels a picker may offer: [title], [number] and [group] only.
 *
 * Deliberately no stream URL, provider headers or credentials — a picker needs a name and a
 * number to choose by, and nothing here should be able to reach a player by accident.
 */
data class LiveTvMultiviewChannelOption(
    val key: String,
    val title: String,
    val number: Int,
    val group: String,
)

/** A group in the channel picker, in the guide's order. */
data class LiveTvMultiviewGroup(
    val id: String,
    val title: String,
    val count: Int,
    /** The playlist this group comes from, and its name (null for Favorites, Recent and your own groups). */
    val sourceId: String? = null,
    val sourceName: String? = null,
)

/**
 * One warm-up slot for a pane that is not on screen yet.
 *
 * The reference downloads ahead for panes the current arrangement will show, against a shared
 * budget, so switching arrangement does not stall on a cold network.
 */
object LiveTvMultiviewBufferBudget {
    private const val MIB = 1024L * 1024L
    const val MaxPanes = 4

    /** A share of the heap, clamped so four small devices still get a workable buffer. */
    fun totalBytes(effectiveHeapMb: Long): Int =
        (effectiveHeapMb.coerceAtLeast(1).coerceAtMost(4096) * MIB * 3 / 16)
            .coerceIn(24 * MIB, 96 * MIB)
            .toInt()

    fun bytesPerPane(totalBytes: Int): Int = totalBytes / MaxPanes
}
