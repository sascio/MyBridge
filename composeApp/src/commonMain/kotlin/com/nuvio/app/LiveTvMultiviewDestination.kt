package com.nuvio.app

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.livetv.multiview.LiveTvMultiviewRepository
import com.nuvio.app.features.livetv.multiview.LiveTvMultiviewScreen
import com.nuvio.app.navigation.NuvioNavigator

/**
 * Hosts the multiview grid.
 *
 * Opening a single tile full screen leaves the grid intact behind this
 * destination, so coming back returns to the same four channels rather than
 * rebuilding the session.
 */
@Composable
internal fun LiveTvMultiviewDestination(
    navController: NuvioNavigator,
    onOpenChannel: (com.nuvio.app.features.livetv.LiveTvChannel) -> Unit,
    onBack: () -> Unit,
) {
    val state by LiveTvMultiviewRepository.state.collectAsStateWithLifecycle()

    // Fewer than two tiles is not a grid; leave rather than show a dead screen.
    LaunchedEffect(state.size) {
        if (state.size < 2 && navController.currentRoute is com.nuvio.app.navigation.LiveTvMultiviewRoute) {
            onBack()
        }
    }

    LiveTvMultiviewScreen(
        state = state,
        onRequestAudio = LiveTvMultiviewRepository::requestAudio,
        onOpenFullScreen = onOpenChannel,
        onRemoveTile = LiveTvMultiviewRepository::remove,
        modifier = Modifier.fillMaxSize(),
    )
}
