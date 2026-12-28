package com.nuvio.app.features.livetv

/** Move one row without dropping unavailable channels or changing relative order of other rows. */
internal fun <T> liveTvMoveGroupItem(items: List<T>, index: Int, direction: Int): List<T> =
    if (direction == -1 || direction == 1) liveTvMoveGroupItemTo(items, index, index + direction) else items

internal fun <T> liveTvMoveGroupItemTo(items: List<T>, from: Int, to: Int): List<T> {
    if (from !in items.indices || to !in items.indices || from == to) return items
    return items.toMutableList().apply { add(to, removeAt(from)) }
}

/** Toggle this result set without removing members outside the current search. */
internal fun liveTvToggleGroupSelection(selected: List<String>, displayed: List<String>): List<String> {
    if (displayed.isEmpty()) return selected
    val selectedIds = selected.toSet()
    return if (displayed.all { it in selectedIds }) {
        val displayedIds = displayed.toSet()
        selected.filterNot { it in displayedIds }
    } else selected + displayed.distinct().filterNot { it in selectedIds }
}
