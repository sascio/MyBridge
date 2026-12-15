package com.nuvio.app.features.livetv

/** Move one row without dropping unavailable channels or changing relative order of other rows. */
internal fun <T> liveTvMoveGroupItem(items: List<T>, index: Int, direction: Int): List<T> {
    val destination = index + direction
    if ((direction != -1 && direction != 1) || index !in items.indices || destination !in items.indices) return items
    return items.toMutableList().apply { add(destination, removeAt(index)) }
}
