package com.nuvio.app.features.livetv.multiview

import com.nuvio.app.features.livetv.LiveTvChannel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Holds the multiview grid while it is open.
 *
 * Session-lived on purpose: a grid of four live streams is a viewing session, not
 * a saved configuration, and restoring it on next launch would start four network
 * streams the user did not ask for.
 */
object LiveTvMultiviewRepository {
    private val _state = MutableStateFlow(LiveTvMultiviewState())
    val state: StateFlow<LiveTvMultiviewState> = _state.asStateFlow()

    fun start(channel: LiveTvChannel) {
        _state.value = addMultiviewChannel(LiveTvMultiviewState(), channel)
    }

    fun add(channel: LiveTvChannel) {
        _state.value = addMultiviewChannel(_state.value, channel)
    }

    fun replace(slot: Int, channel: LiveTvChannel) {
        _state.value = addMultiviewChannel(_state.value, channel, replaceSlot = slot)
    }

    fun remove(slot: Int) {
        _state.value = removeMultiviewTile(_state.value, slot)
    }

    fun requestAudio(slot: Int) {
        _state.value = setMultiviewAudioSlot(_state.value, slot)
    }

    fun cycleAudio(forward: Boolean) {
        _state.value = cycleMultiviewAudio(_state.value, forward)
    }

    /** Closes the grid and stops every tile. */
    fun clear() {
        _state.value = LiveTvMultiviewState()
    }

    val canOpen: Boolean get() = canOpenMultiview(_state.value)
}
