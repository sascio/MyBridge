package com.nuvio.app

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.livetv.LiveTvChannel
import com.nuvio.app.features.livetv.LiveTvRepository
import com.nuvio.app.features.livetv.LiveTvParentalAndRemindersRepository
import com.nuvio.app.features.livetv.LiveTvParentalGate
import com.nuvio.app.features.livetv.LiveTvPinDialog
import com.nuvio.app.features.livetv.liveTvGroupIsLocked
import com.nuvio.app.features.livetv.sports.LiveTvSportsScreen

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
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by LiveTvRepository.uiState.collectAsStateWithLifecycle()
    val parental by remember {
        LiveTvParentalAndRemindersRepository.ensureLoaded()
        LiveTvParentalAndRemindersRepository.parentalSettings
    }.collectAsStateWithLifecycle()
    val unlocked by LiveTvParentalGate.unlockedGroups.collectAsStateWithLifecycle()
    var pending by remember { mutableStateOf<LiveTvChannel?>(null) }
    pending?.let { channel ->
        LiveTvPinDialog(
            groupName = channel.group.orEmpty(),
            settings = parental,
            onUnlocked = {
                pending = null
                LiveTvRepository.markChannelWatched(channel)
                onWatchChannel(channel)
            },
            onDismiss = { pending = null },
        )
    }
    LiveTvSportsScreen(
        onBack = onBack,
        onWatchChannel = { channel ->
            if (liveTvGroupIsLocked(channel.group, parental, unlocked)) pending = channel
            else {
                LiveTvRepository.markChannelWatched(channel)
                onWatchChannel(channel)
            }
        },
        guidePrograms = state.epgPrograms,
        modifier = modifier.fillMaxSize(),
    )
}
