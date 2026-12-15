package com.nuvio.app.features.livetv.recording

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.live_tv_recording_delete
import nuvio.composeapp.generated.resources.live_tv_recording_empty
import nuvio.composeapp.generated.resources.live_tv_recording_open
import nuvio.composeapp.generated.resources.live_tv_recording_new
import nuvio.composeapp.generated.resources.live_tv_recording_status_done
import nuvio.composeapp.generated.resources.live_tv_recording_status_failed
import nuvio.composeapp.generated.resources.live_tv_recording_status_partial
import nuvio.composeapp.generated.resources.live_tv_recording_status_recording
import nuvio.composeapp.generated.resources.live_tv_recording_status_scheduled
import nuvio.composeapp.generated.resources.live_tv_recording_stop
import nuvio.composeapp.generated.resources.live_tv_recordings_title
import nuvio.composeapp.generated.resources.live_tv_recording_size
import org.jetbrains.compose.resources.stringResource

/**
 * Recordings, newest first.
 *
 * A partial recording is shown plainly rather than hidden: the viewer still has
 * ninety usable minutes, and hiding it would throw away the only copy.
 */
@Composable
fun LiveTvRecordingsScreen(
    onOpen: (LiveTvRecording) -> Unit,
    onNewRecording: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val recordings by LiveTvRecorder.recordings.collectAsStateWithLifecycle()
    val sorted = recordings.sortedByDescending { it.startedAtMillis }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Res.string.live_tv_recordings_title),
                    style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = onNewRecording) { Text(stringResource(Res.string.live_tv_recording_new)) }
            }
        }
        if (sorted.isEmpty()) {
            item {
                Text(stringResource(Res.string.live_tv_recording_empty),
                    modifier = Modifier.padding(vertical = 32.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        items(items = sorted, key = { it.id }) { recording ->
            LiveTvRecordingRow(
                recording = recording,
                onOpen = { onOpen(recording) },
                onStop = { LiveTvRecorder.stop(recording.id) },
                onDelete = { LiveTvRecorder.remove(recording.id) },
            )
        }
    }
}

@Composable
private fun LiveTvRecordingRow(
    recording: LiveTvRecording,
    onOpen: () -> Unit,
    onStop: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        tonalElevation = 1.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = recording.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = recording.channelName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(recording.status.labelRes()),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (recording.sizeBytes > 0L) {
                        Text(
                            text = stringResource(
                                Res.string.live_tv_recording_size,
                                formatBytes(recording.sizeBytes),
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                // A partial recording says why, so the missing minutes are not a mystery.
                if (recording.status == LiveTvRecordingStatus.PARTIAL && recording.problem != null) {
                    Text(
                        text = recording.problem,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (recording.isInProgress) {
                IconButton(onClick = onStop) {
                    Icon(
                        imageVector = Icons.Rounded.Stop,
                        contentDescription = stringResource(Res.string.live_tv_recording_stop),
                    )
                }
            }
            if (recording.isPlayable) {
                IconButton(onClick = onOpen) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(Res.string.live_tv_recording_open),
                    )
                }
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Rounded.Delete,
                    contentDescription = stringResource(Res.string.live_tv_recording_delete),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

private fun LiveTvRecordingStatus.labelRes() = when (this) {
    LiveTvRecordingStatus.SCHEDULED -> Res.string.live_tv_recording_status_scheduled
    LiveTvRecordingStatus.RECORDING -> Res.string.live_tv_recording_status_recording
    LiveTvRecordingStatus.DONE -> Res.string.live_tv_recording_status_done
    LiveTvRecordingStatus.PARTIAL -> Res.string.live_tv_recording_status_partial
    LiveTvRecordingStatus.FAILED -> Res.string.live_tv_recording_status_failed
}

/** Bytes as a short human label; recording sizes range from a few MB to many GB. */
internal fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024.0) {
        val gb = mb / 1024.0
        "${(gb * 10).toLong() / 10.0} GB"
    } else {
        "${mb.toLong().coerceAtLeast(1L)} MB"
    }
}
