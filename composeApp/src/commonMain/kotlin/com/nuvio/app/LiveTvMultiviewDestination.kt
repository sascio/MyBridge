package com.nuvio.app

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.livetv.LiveTvChannel
import com.nuvio.app.features.livetv.LiveTvParentalAndRemindersRepository
import com.nuvio.app.features.livetv.LiveTvParentalGate
import com.nuvio.app.features.livetv.LiveTvPinDialog
import com.nuvio.app.features.livetv.LiveTvRepository
import com.nuvio.app.features.livetv.filter.applyChannelDisplayOverrides
import com.nuvio.app.features.livetv.filter.liveTvChannelVisibility
import com.nuvio.app.features.livetv.liveTvGroupIsLocked
import com.nuvio.app.features.livetv.multiview.LiveTvMultiviewRepository
import com.nuvio.app.features.livetv.multiview.LiveTvMultiviewScreen
import com.nuvio.app.features.livetv.recording.LiveTvRecordingChannelPicker
import com.nuvio.app.features.livetv.visibilityRules
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.navigation.LiveTvMultiviewRoute
import com.nuvio.app.navigation.NuvioNavigator
import com.nuvio.app.core.ui.NuvioToastController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.live_tv_multiview_add_channel
import nuvio.composeapp.generated.resources.live_tv_multiview_replace
import nuvio.composeapp.generated.resources.live_tv_multiview_stream_error
import org.jetbrains.compose.resources.getString

private data class MultiviewPick(val slot: Int?)
private data class MultiviewTune(val channelId: String, val slot: Int?, val owner: Int, val previousChannel: String?)

@Composable
internal fun LiveTvMultiviewDestination(
    navController: NuvioNavigator,
    onOpenChannel: (LiveTvChannel) -> Unit,
    onBack: () -> Unit,
) {
    val state by LiveTvMultiviewRepository.state.collectAsStateWithLifecycle()
    val channelState by LiveTvRepository.uiState.collectAsStateWithLifecycle()
    val parental by LiveTvParentalAndRemindersRepository.parentalSettings.collectAsStateWithLifecycle()
    val unlocked by LiveTvParentalGate.unlockedGroups.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val owner = ProfileRepository.activeProfileId
    var picking by remember(owner) {
        mutableStateOf<MultiviewPick?>(if (state.size == 0) MultiviewPick(null) else null)
    }
    var hadTiles by remember(owner) { mutableStateOf(state.size > 0) }
    var locked by remember(owner) { mutableStateOf<MultiviewTune?>(null) }
    var tuning by remember(owner) { mutableStateOf(false) }
    LaunchedEffect(owner) {
        LiveTvParentalAndRemindersRepository.ensureLoaded()
        LiveTvRepository.ensureChannelsLoaded()
    }
    // An explicit open starts an empty grid/picker. Only a previously populated
    // session should return when its final tile is removed.
    LaunchedEffect(owner, state.size) {
        if (state.size > 0) {
            hadTiles = true
        } else if (hadTiles && navController.currentRoute is LiveTvMultiviewRoute) {
            onBack()
        }
    }

    fun rawChannel(id: String): LiveTvChannel? {
        val current = LiveTvRepository.uiState.value
        return liveTvChannelVisibility(current.channels, current.visibilityRules()).visible.firstOrNull { it.id == id }
    }
    fun tune(request: MultiviewTune) {
        if (tuning || ProfileRepository.activeProfileId != request.owner) return
        val channel = rawChannel(request.channelId) ?: return
        if (liveTvGroupIsLocked(channel.group, LiveTvParentalAndRemindersRepository.parentalSettings.value, LiveTvParentalGate.unlockedGroups.value)) {
            locked = request
            return
        }
        tuning = true
        scope.launch {
            try {
                val playable = LiveTvRepository.prepareForPlayback(channel)
                val current = LiveTvMultiviewRepository.state.value
                if (ProfileRepository.activeProfileId != request.owner || navController.currentRoute !is LiveTvMultiviewRoute ||
                    (request.slot != null && current.tileAt(request.slot)?.channel?.id != request.previousChannel)) return@launch
                val latest = rawChannel(channel.id) ?: return@launch
                if (liveTvGroupIsLocked(latest.group, LiveTvParentalAndRemindersRepository.parentalSettings.value, LiveTvParentalGate.unlockedGroups.value)) return@launch
                if (playable.streamUrl.isBlank()) error("Channel unavailable")
                val display = LiveTvRepository.uiState.value
                val shown = applyChannelDisplayOverrides(listOf(playable), display.displayOverrides, display.nameCleaning).single()
                if (request.slot == null) LiveTvMultiviewRepository.add(shown) else LiveTvMultiviewRepository.replace(request.slot, shown)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { NuvioToastController.show(getString(Res.string.live_tv_multiview_stream_error)) }
            finally { tuning = false }
        }
    }
    fun select(id: String, slot: Int?) = tune(MultiviewTune(id, slot, owner, slot?.let { state.tileAt(it)?.channel?.id }))

    picking?.let { pick ->
        val choices = remember(channelState, state, pick) {
            val used = state.channelIds() - state.tileAt(pick.slot ?: -1)?.channel?.id.orEmpty()
            val visible = liveTvChannelVisibility(channelState.channels, channelState.visibilityRules()).visible.filterNot { it.id in used }
            applyChannelDisplayOverrides(visible, channelState.displayOverrides, channelState.nameCleaning)
        }
        LiveTvRecordingChannelPicker(choices, onChoose = { channel -> picking = null; select(channel.id, pick.slot) },
            onDismiss = { picking = null }, title = if (pick.slot == null) Res.string.live_tv_multiview_add_channel else Res.string.live_tv_multiview_replace)
    }
    locked?.let { request ->
        val group = rawChannel(request.channelId)?.group.orEmpty()
        LiveTvPinDialog(group, parental, onUnlocked = {
            locked = null
            tune(request)
        }, onDismiss = { locked = null })
    }
    // A removed or newly locked source must not keep decoding behind a parental gate.
    val blocked = remember(state, channelState.channels, parental, unlocked) {
        val original = channelState.channels.associateBy { it.id }
        state.tiles.filter { tile -> liveTvGroupIsLocked(original[tile.channel.id]?.group ?: tile.channel.group, parental, unlocked) }
    }
    LaunchedEffect(blocked) { blocked.forEach { LiveTvMultiviewRepository.remove(it.slot) } }
    val visibleState = if (blocked.isEmpty()) state else state.copy(tiles = state.tiles - blocked.toSet())
    LiveTvMultiviewScreen(
        state = visibleState,
        onRequestAudio = LiveTvMultiviewRepository::requestAudio,
        onOpenFullScreen = onOpenChannel,
        onRemoveTile = LiveTvMultiviewRepository::remove,
        modifier = Modifier.fillMaxSize(),
        onAdd = { picking = MultiviewPick(null) },
        onReplace = { picking = MultiviewPick(it) },
        onRetry = { slot -> state.tileAt(slot)?.let { select(it.channel.id, slot) } },
        onCycleAudio = { LiveTvMultiviewRepository.cycleAudio(true) },
        onClose = {
            LiveTvMultiviewRepository.clear()
            if (navController.currentRoute is LiveTvMultiviewRoute) onBack()
        },
        onBack = onBack,
        tuning = tuning,
    )
}
