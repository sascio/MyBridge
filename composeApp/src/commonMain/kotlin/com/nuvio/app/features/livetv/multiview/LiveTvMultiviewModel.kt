package com.nuvio.app.features.livetv.multiview

import com.nuvio.app.features.livetv.LiveTvChannel

/**
 * One tile in a multiview grid.
 *
 * [slot] is the position in the grid and never changes while the tile lives, so
 * a stream that is swapped keeps its place and the user's sense of the layout.
 */
data class LiveTvMultiviewTile(
    val slot: Int,
    val channel: LiveTvChannel,
    val tuneRevision: Int = 0,
)

/** Audio is heard from exactly one tile, and this is the only way to say which. */
data class LiveTvMultiviewState(
    val tiles: List<LiveTvMultiviewTile> = emptyList(),
    val audioSlot: Int = 0,
) {
    val size: Int get() = tiles.size
    val isFull: Boolean get() = tiles.size >= LiveTvMultiviewLimits.MaxTiles

    /** The tile the user is hearing, if there is one. */
    val audioTile: LiveTvMultiviewTile? get() = tiles.firstOrNull { it.slot == audioSlot }

    fun tileAt(slot: Int): LiveTvMultiviewTile? = tiles.firstOrNull { it.slot == slot }

    fun channelIds(): Set<String> = tiles.map { it.channel.id }.toSet()
}

/**
 * Hard limits and grid shapes.
 *
 * StreamBridge plays each tile with a separate engine instance, so the ceiling is
 * about device capability rather than UI. Four is what the reference uses and what
 * decodes comfortably on a phone; a host that cannot hold four simply offers fewer.
 */
object LiveTvMultiviewLimits {
    const val MaxTiles = 4
    const val MinTiles = 2
}

/** How many columns a grid of [count] tiles should use. */
internal fun multiviewColumns(count: Int): Int = when {
    count <= 1 -> 1
    count == 2 -> 2
    count == 3 -> 2
    else -> 2
}

/** How many rows a grid of [count] tiles should use. */
internal fun multiviewRows(count: Int): Int = when {
    count <= 1 -> 1
    count == 2 -> 1
    count == 3 -> 2
    else -> 2
}

/**
 * Adds a channel to the grid, or replaces the channel in [replaceSlot].
 *
 * Returns the state unchanged when the channel is already on screen (adding the
 * same channel twice would decode the same stream twice for no benefit) or when
 * the grid is full and no slot was named. New tiles take the lowest free slot so
 * that removing a middle tile and adding another does not shuffle the layout.
 */
internal fun addMultiviewChannel(
    state: LiveTvMultiviewState,
    channel: LiveTvChannel,
    replaceSlot: Int? = null,
): LiveTvMultiviewState {
    if (replaceSlot != null) {
        if (state.tiles.none { it.slot == replaceSlot }) return state
        // Swapping to a channel already visible elsewhere would duplicate it.
        if (state.tiles.any { it.slot != replaceSlot && it.channel.id == channel.id }) return state
        return state.copy(
            tiles = state.tiles.map { if (it.slot == replaceSlot) it.copy(channel = channel, tuneRevision = it.tuneRevision + 1) else it },
        )
    }
    if (channel.id in state.channelIds()) return state
    if (state.isFull) return state

    val used = state.tiles.map { it.slot }.toSet()
    val slot = (0 until LiveTvMultiviewLimits.MaxTiles).first { it !in used }
    return state.copy(tiles = (state.tiles + LiveTvMultiviewTile(slot, channel)).sortedBy { it.slot },
        audioSlot = if (state.tiles.isEmpty()) slot else state.audioSlot)
}

/**
 * Removes a tile. If it was the audible one, audio moves to another tile — never
 * to silence, which would look like the grid had frozen.
 */
internal fun removeMultiviewTile(state: LiveTvMultiviewState, slot: Int): LiveTvMultiviewState {
    val remaining = state.tiles.filterNot { it.slot == slot }
    val audio = when {
        remaining.isEmpty() -> 0
        remaining.any { it.slot == state.audioSlot } -> state.audioSlot
        else -> remaining.first().slot
    }
    return state.copy(tiles = remaining, audioSlot = audio)
}

/** Moves the audio to [slot], ignoring a slot that is not on screen. */
internal fun setMultiviewAudioSlot(state: LiveTvMultiviewState, slot: Int): LiveTvMultiviewState =
    if (state.tiles.any { it.slot == slot }) state.copy(audioSlot = slot) else state

/** The next or previous tile, wrapping, for a remote's channel-up/down. */
internal fun cycleMultiviewAudio(state: LiveTvMultiviewState, forward: Boolean): LiveTvMultiviewState {
    if (state.tiles.size < 2) return state
    val slots = state.tiles.map { it.slot }.sorted()
    val index = slots.indexOf(state.audioSlot)
    val next = if (forward) {
        slots[(index + 1).mod(slots.size)]
    } else {
        slots[(index - 1).mod(slots.size)]
    }
    return state.copy(audioSlot = next)
}

/** Whether the grid has enough tiles to be worth showing. */
internal fun canOpenMultiview(state: LiveTvMultiviewState): Boolean =
    state.size >= LiveTvMultiviewLimits.MinTiles
