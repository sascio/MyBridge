package com.nuvio.app.features.livetv.multiview

/**
 * Keeps each launch selection in its original multiview pane until the channel can be assigned.
 *
 * Ported from Nuvio-One `MultiviewInitialChannels.kt` (1.2.0-beta.7.5).
 */
internal class LiveTvMultiviewInitialChannels(
    primary: String?,
    queued: List<String>,
    maxPanes: Int = 4,
) {
    val keys: List<String> = (listOfNotNull(primary) + queued)
        .filter { it.isNotBlank() }
        .distinct()
        .take(maxPanes.coerceIn(1, 4))

    private val pending = keys.withIndex().associate { (pane, key) -> pane to key }.toMutableMap()

    fun layout(preferred: LiveTvMultiviewLayout, minimumPanes: Int): LiveTvMultiviewLayout {
        val count = maxOf(keys.size, minimumPanes.coerceIn(1, 4))
        return if (keys.isEmpty() || preferred.paneCount == count) preferred
        else LiveTvMultiviewLayout.forPaneCount(count)
    }

    fun cancel(pane: Int) {
        pending.remove(pane)
    }

    fun cancelFrom(firstPane: Int) {
        pending.keys.removeAll { it >= firstPane }
    }

    fun assignReady(assign: (pane: Int, key: String) -> Boolean): Set<Int> {
        if (pending.isEmpty()) return emptySet()
        return buildSet {
            val iterator = pending.entries.iterator()
            while (iterator.hasNext()) {
                val (pane, key) = iterator.next()
                if (assign(pane, key)) {
                    add(pane)
                    iterator.remove()
                }
            }
        }
    }
}
