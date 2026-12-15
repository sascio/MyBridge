package com.nuvio.app

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.nuvio.app.features.livetv.LiveTvRepository
import com.nuvio.app.features.livetv.recording.LiveTvRecorder
import com.nuvio.app.features.livetv.recording.LiveTvRecordingStatus
import com.nuvio.app.features.livetv.recording.LiveTvRecording
import com.nuvio.app.features.livetv.recording.LiveTvRecordingsScreen

/**
 * Hosts the recordings list.
 *
 * Playing a finished recording hands the local file to the same player the rest
 * of the app uses, so seeking, tracks and subtitles behave as they do for any
 * other file rather than in a special-case recorder player.
 */
@Composable
internal fun LiveTvRecordingsDestination(
    onOpenRecording: (LiveTvRecording) -> Unit,
    modifier: Modifier = Modifier,
) {
    LiveTvRecordingsScreen(
        onOpen = onOpenRecording,
        modifier = modifier.fillMaxSize(),
    )
}

/**
 * Keeps scheduled recordings starting and stopping without a foreground screen.
 *
 * Called from app-level effects rather than the recordings list, so a schedule
 * runs while the user is elsewhere in the app.
 */
internal fun tickLiveTvRecordings() {
    LiveTvRecorder.ensureLoaded()
    if (LiveTvRecorder.recordings.value.any { it.status == LiveTvRecordingStatus.SCHEDULED }) {
        LiveTvRepository.ensureChannelsLoaded()
    }
    LiveTvRecorder.tick()
}
