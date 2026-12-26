package com.nuvio.app

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.livetv.LiveTvChannel
import com.nuvio.app.features.livetv.LiveTvRepository
import com.nuvio.app.features.livetv.LiveTvParentalAndRemindersRepository
import com.nuvio.app.features.livetv.LiveTvParentalGate
import com.nuvio.app.features.livetv.LiveTvPinDialog
import com.nuvio.app.features.livetv.liveTvGroupIsLocked
import com.nuvio.app.features.livetv.sports.LiveTvSportsScreen
import com.nuvio.app.features.livetv.sports.LiveTvSportsHighlight
import com.nuvio.app.features.livetv.multiview.LiveTvMultiviewRepository

/**
 * Hosts the Sports page.
 *
 * The page is a destination of its own rather than a section of the Live TV list: it has its own
 * chips, days, My Teams' rows, a game's page and a league's table, and it keeps its place when a
 * channel opens full screen and Back returns.
 */
@Composable
internal fun LiveTvSportsDestination(
    onWatchChannel: (LiveTvChannel) -> Unit,
    onWatchHighlight: (LiveTvSportsHighlight, String) -> Unit,
    onSportsEventClick: (MetaPreview) -> Unit,
    onAddToMultiview: (LiveTvChannel) -> Unit,
    onOpenMultiview: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by LiveTvRepository.uiState.collectAsStateWithLifecycle()
    val parental by remember {
        LiveTvParentalAndRemindersRepository.ensureLoaded()
        LiveTvParentalAndRemindersRepository.parentalSettings
    }.collectAsStateWithLifecycle()
    val unlocked by LiveTvParentalGate.unlockedGroups.collectAsStateWithLifecycle()
    val multiview by LiveTvMultiviewRepository.state.collectAsStateWithLifecycle()
    var pending by remember { mutableStateOf<LiveTvChannel?>(null) }
    var pendingAction by remember { mutableStateOf<((LiveTvChannel) -> Unit)?>(null) }
    val watch: (LiveTvChannel) -> Unit = { channel ->
        LiveTvRepository.markChannelWatched(channel)
        onWatchChannel(channel)
    }
    val gated: (LiveTvChannel, (LiveTvChannel) -> Unit) -> Unit = { channel, action ->
        if (liveTvGroupIsLocked(channel.group, parental, unlocked)) {
            pendingAction = action
            pending = channel
        } else action(channel)
    }
    pending?.let { channel ->
        LiveTvPinDialog(
            groupName = channel.group.orEmpty(),
            settings = parental,
            onUnlocked = {
                val action = pendingAction
                pending = null
                pendingAction = null
                action?.invoke(channel)
            },
            onDismiss = { pending = null; pendingAction = null },
        )
    }
    LiveTvSportsScreen(
        onBack = onBack,
        onWatchChannel = { channel -> gated(channel, watch) },
        onWatchHighlight = onWatchHighlight,
        onSportsEventClick = onSportsEventClick,
        onAddToMultiview = { channel -> gated(channel, onAddToMultiview) },
        onOpenMultiview = if (multiview.tiles.size >= 2) onOpenMultiview else null,
        guidePrograms = state.epgPrograms,
        modifier = modifier.fillMaxSize(),
    )
}
