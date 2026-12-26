@file:OptIn(kotlin.time.ExperimentalTime::class)

package com.nuvio.app.features.livetv.recording

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.livetv.formatLiveTvEpgTime
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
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
    val repeats by LiveTvRecorder.repeatRules.collectAsStateWithLifecycle()
    val series by LiveTvRecorder.seriesRules.collectAsStateWithLifecycle()
    val profile by ProfileRepository.state.collectAsStateWithLifecycle()
    var deletion by remember(profile.activeProfile?.profileIndex) { mutableStateOf<LiveTvRecording?>(null) }
    var repeatCancellation by remember(profile.activeProfile?.profileIndex) { mutableStateOf<RepeatRule?>(null) }
    var seriesCancellation by remember(profile.activeProfile?.profileIndex) { mutableStateOf<SeriesRule?>(null) }
    val owner = ProfileRepository.activeProfileId
    val now = recordings.filter { it.status == LiveTvRecordingStatus.RECORDING }.sortedByDescending { it.startedAtMillis }
    val scheduled = recordings.filter { it.status == LiveTvRecordingStatus.SCHEDULED }.sortedBy { it.startedAtMillis }
    val done = recordings.filter { it.status.isTerminal }.sortedByDescending { it.startedAtMillis }
    deletion?.let { recording ->
        AlertDialog(onDismissRequest = { deletion = null }, title = { Text(stringResource(Res.string.live_tv_recording_delete_confirm)) },
            text = { Text(recording.title) },
            confirmButton = { TextButton(onClick = {
                if (owner == ProfileRepository.activeProfileId) LiveTvRecorder.remove(recording.id)
                deletion = null
            }) { Text(stringResource(Res.string.action_delete)) } },
            dismissButton = { TextButton(onClick = { deletion = null }) { Text(stringResource(Res.string.action_cancel)) } },
        )
    }
    repeatCancellation?.let { rule ->
        AlertDialog(onDismissRequest = { repeatCancellation = null },
            title = { Text(stringResource(Res.string.live_tv_recording_remove_repeat)) },
            text = { Text(stringResource(Res.string.live_tv_recording_remove_repeat_help)) },
            confirmButton = { TextButton(onClick = {
                if (owner == ProfileRepository.activeProfileId) LiveTvRecorder.removeRepeat(rule.id)
                repeatCancellation = null
            }) { Text(stringResource(Res.string.action_delete)) } },
            dismissButton = { TextButton(onClick = { repeatCancellation = null }) { Text(stringResource(Res.string.action_cancel)) } },
        )
    }

    seriesCancellation?.let { rule ->
        AlertDialog(onDismissRequest = { seriesCancellation = null },
            title = { Text(stringResource(Res.string.live_tv_recording_series_cancel)) },
            text = { Text(stringResource(Res.string.live_tv_recording_series_cancel_help)) },
            confirmButton = { TextButton(onClick = {
                if (owner == ProfileRepository.activeProfileId) LiveTvRecorder.removeSeries(rule.id)
                seriesCancellation = null
            }) { Text(stringResource(Res.string.action_delete)) } },
            dismissButton = { TextButton(onClick = { seriesCancellation = null }) { Text(stringResource(Res.string.action_cancel)) } },
        )
    }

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
        if (recordings.isEmpty() && repeats.isEmpty() && series.isEmpty()) {
            item {
                Text(stringResource(Res.string.live_tv_recording_empty),
                    modifier = Modifier.padding(vertical = 32.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        fun LazyListScope.recordingSection(label: StringResource, entries: List<LiveTvRecording>) {
            if (entries.isEmpty()) return
            item { RecordingSectionTitle(label) }
            items(entries, key = { it.id }) { recording ->
                LiveTvRecordingRow(recording,
                    onOpen = { onOpen(recording) },
                    onStop = { if (owner == ProfileRepository.activeProfileId) LiveTvRecorder.stop(recording.id) },
                    onDelete = { deletion = recording },
                )
            }
        }
        recordingSection(Res.string.live_tv_recording_now_section, now)
        recordingSection(Res.string.live_tv_recording_scheduled_section, scheduled)
        if (repeats.isNotEmpty()) {
            item { RecordingSectionTitle(Res.string.live_tv_recording_repeating) }
            items(repeats, key = { "rule:${it.id}" }) { rule ->
                val time = "${(rule.minuteOfDay / 60).toString().padStart(2, '0')}:${(rule.minuteOfDay % 60).toString().padStart(2, '0')}"
                Surface(shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(rule.title, style = MaterialTheme.typography.titleSmall)
                            Text("${rule.channel.name} · ${RepeatRule.daysLabel(rule.days)} · $time", style = MaterialTheme.typography.bodySmall)
                        }
                        IconButton(onClick = { repeatCancellation = rule }) {
                            Icon(Icons.Rounded.Delete, stringResource(Res.string.live_tv_recording_remove_repeat))
                        }
                    }
                }
            }
        }
        if (series.isNotEmpty()) {
            item { RecordingSectionTitle(Res.string.live_tv_recording_series_section) }
            items(series, key = { "rule:${it.id}" }) { rule ->
                val keep = if (rule.keepLast == 0) stringResource(Res.string.live_tv_recording_series_keep_all)
                    else stringResource(Res.string.live_tv_recording_series_keep, rule.keepLast)
                val subtitle = listOfNotNull(rule.channel.name,
                    if (rule.newOnly) stringResource(Res.string.live_tv_recording_series_new_only) else null, keep).joinToString(" · ")
                Surface(shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(rule.title, style = MaterialTheme.typography.titleSmall)
                            Text(subtitle, style = MaterialTheme.typography.bodySmall)
                        }
                        IconButton(onClick = { seriesCancellation = rule }) {
                            Icon(Icons.Rounded.Delete, stringResource(Res.string.live_tv_recording_series_cancel))
                        }
                    }
                }
            }
        }
        recordingSection(Res.string.live_tv_recording_saved_section, done)
    }
}

@Composable
private fun RecordingSectionTitle(label: StringResource) {
    Text(stringResource(label), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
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
                    if (recording.source == LiveTvRecordingSource.CATCHUP) {
                        Text(stringResource(Res.string.live_tv_recording_archive_source), style = MaterialTheme.typography.labelSmall)
                    }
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
                if (recording.status == LiveTvRecordingStatus.SCHEDULED || recording.status == LiveTvRecordingStatus.RECORDING) {
                    val start = Instant.fromEpochMilliseconds(recording.startedAtMillis).toLocalDateTime(TimeZone.currentSystemDefault())
                    val end = if (recording.stopAtMillis > 0) "–${formatLiveTvEpgTime(recording.stopAtMillis)}" else ""
                    Text("${start.date} · ${formatLiveTvEpgTime(recording.startedAtMillis)}$end", style = MaterialTheme.typography.bodySmall)
                }
                if (recording.problem != null) {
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
                        imageVector = if (recording.status == LiveTvRecordingStatus.SCHEDULED) Icons.Rounded.Close else Icons.Rounded.Stop,
                        contentDescription = stringResource(if (recording.status == LiveTvRecordingStatus.SCHEDULED)
                            Res.string.live_tv_recording_cancel_schedule else Res.string.live_tv_recording_stop),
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
            if (recording.status.isTerminal) {
                IconButton(onClick = onDelete) {
                    Icon(Icons.Rounded.Delete, stringResource(Res.string.live_tv_recording_delete))
                }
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
