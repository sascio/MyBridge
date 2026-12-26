package com.nuvio.app.features.player

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.livetv.LiveTvChannel
import com.nuvio.app.features.livetv.LiveTvEpgProgram
import com.nuvio.app.features.livetv.LiveTvEpgProgressBar
import com.nuvio.app.features.livetv.LiveTvParentalAndRemindersRepository
import com.nuvio.app.features.livetv.LiveTvParentalGate
import com.nuvio.app.features.livetv.LiveTvRepository
import com.nuvio.app.features.livetv.formatLiveTvEpgTime
import com.nuvio.app.features.livetv.liveTvGroupIsLocked
import com.nuvio.app.features.livetv.recording.LiveTvRecorder
import com.nuvio.app.features.livetv.recording.LiveTvRecordingSource
import com.nuvio.app.features.livetv.recording.LiveTvRecordingStatus
import com.nuvio.app.features.profiles.ProfileRepository
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
fun PlayerLiveProgrammeControls(
    channel: LiveTvChannel,
    now: LiveTvEpgProgram?,
    profileId: Int,
    onChannels: () -> Unit,
    onProgramme: () -> Unit,
    onInteraction: () -> Unit,
) {
    val recordings by LiveTvRecorder.recordings.collectAsStateWithLifecycle()
    val active = recordings.firstOrNull { it.channelId == channel.id && it.status == LiveTvRecordingStatus.RECORDING &&
        it.source != LiveTvRecordingSource.CATCHUP }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilledTonalButton(onClick = { onInteraction(); onChannels() }) {
                Text(stringResource(Res.string.compose_player_channels))
            }
            FilledTonalButton(onClick = { onInteraction(); onProgramme() }) {
                Text(now?.title ?: stringResource(Res.string.live_tv_epg_now), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 156.dp))
            }
            if (channel.drm == null || active != null) FilledTonalButton(onClick = {
                onInteraction()
                if (profileId == ProfileRepository.activeProfileId) {
                    val original = LiveTvRepository.uiState.value.channels.firstOrNull { it.id == channel.id } ?: channel
                    if (!liveTvGroupIsLocked(original.group, LiveTvParentalAndRemindersRepository.parentalSettings.value,
                            LiveTvParentalGate.unlockedGroups.value)) {
                        val capturing = LiveTvRecorder.recordings.value.firstOrNull {
                            it.channelId == channel.id && it.status == LiveTvRecordingStatus.RECORDING && it.source != LiveTvRecordingSource.CATCHUP
                        }
                        if (capturing != null) LiveTvRecorder.stop(capturing.id)
                        else if (channel.streamUrl.isNotBlank()) LiveTvRecorder.startManual(channel)
                    }
                }
            }, enabled = channel.streamUrl.isNotBlank() || active != null) {
                Icon(Icons.Rounded.FiberManualRecord, contentDescription = null,
                    tint = if (active != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSecondaryContainer)
                Text(stringResource(if (active == null) Res.string.live_tv_recording_start else Res.string.live_tv_recording_stop))
            }
        }
    }
}

@Composable
internal fun PlayerLiveProgrammeDialog(
    channelName: String,
    now: LiveTvEpgProgram?,
    next: LiveTvEpgProgram?,
    nowMillis: Long,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(channelName) },
        text = {
            Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (now == null && next == null) Text(stringResource(Res.string.live_tv_epg_no_programs))
                now?.let { programme ->
                    Text(stringResource(Res.string.live_tv_epg_now), style = MaterialTheme.typography.labelMedium)
                    Text(programme.title, style = MaterialTheme.typography.titleMedium)
                    Text("${formatLiveTvEpgTime(programme.startMillis)} – ${formatLiveTvEpgTime(programme.endMillis)}")
                    LiveTvEpgProgressBar(programme.progressAt(nowMillis), MaterialTheme.colorScheme.surfaceVariant,
                        MaterialTheme.colorScheme.primary, Modifier.fillMaxWidth())
                    programme.description?.takeIf { it.isNotBlank() }?.let { Text(it) }
                }
                next?.let { programme ->
                    Text(stringResource(Res.string.live_tv_epg_next), style = MaterialTheme.typography.labelMedium)
                    Text(programme.title, style = MaterialTheme.typography.titleMedium)
                    Text("${formatLiveTvEpgTime(programme.startMillis)} – ${formatLiveTvEpgTime(programme.endMillis)}")
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_close)) } },
    )
}
