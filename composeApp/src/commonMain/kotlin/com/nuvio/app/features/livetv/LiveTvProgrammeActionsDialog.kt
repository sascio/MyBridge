package com.nuvio.app.features.livetv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.livetv.recording.SeriesRule
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun LiveTvProgrammeActionsDialog(
    channel: LiveTvChannel,
    program: LiveTvEpgProgram,
    isArchive: Boolean,
    hasRecording: Boolean,
    hasReminder: Boolean,
    series: SeriesRule?,
    onPlay: (() -> Unit)?,
    onRecord: (() -> Unit)?,
    onSaveSeries: ((Boolean, Int) -> Unit)?,
    onReminder: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    var seriesOptions by remember { mutableStateOf(false) }
    if (seriesOptions && onSaveSeries != null) {
        LiveTvSeriesOptionsDialog(title = program.title, initial = series,
            onSave = { onlyNew, keep -> onSaveSeries(onlyNew, keep); onDismiss() },
            onDismiss = { seriesOptions = false })
        return
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(liveTvTitleMarks(program.title).title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${channel.name} · ${liveTvEpgTimeRange(program)}", style = MaterialTheme.typography.labelMedium)
                val episode = listOfNotNull(program.episode, program.subTitle).joinToString(" · ")
                if (episode.isNotBlank()) Text(episode, style = MaterialTheme.typography.titleSmall)
                program.description?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                if (onPlay != null) TextButton(onClick = onPlay) {
                    Text(stringResource(if (isArchive) Res.string.live_tv_epg_play_archive else Res.string.live_tv_button_play))
                }
                if (onReminder != null) TextButton(onClick = onReminder) {
                    Text(stringResource(if (hasReminder) Res.string.live_tv_reminder_remove else Res.string.live_tv_reminder_add))
                }
                if (onRecord != null) TextButton(onClick = onRecord, enabled = !hasRecording) {
                    Text(stringResource(when {
                        hasRecording -> Res.string.live_tv_recording_already_added
                        isArchive -> Res.string.live_tv_recording_save_archive
                        else -> Res.string.live_tv_recording_schedule
                    }))
                }
                if (onSaveSeries != null) TextButton(onClick = { seriesOptions = true }) {
                    Text(stringResource(if (series != null) Res.string.live_tv_recording_series_active else Res.string.live_tv_recording_series))
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_close)) } },
    )
}

@Composable
private fun LiveTvSeriesOptionsDialog(
    title: String,
    initial: SeriesRule?,
    onSave: (Boolean, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var newOnly by remember { mutableStateOf(initial?.newOnly ?: false) }
    var keepLast by remember { mutableStateOf(initial?.keepLast ?: 0) }
    var keepMenu by remember { mutableStateOf(false) }
    @Composable fun keepLabel(count: Int): String = if (count == 0) stringResource(Res.string.live_tv_recording_series_keep_all)
        else stringResource(Res.string.live_tv_recording_series_keep, count)
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(Res.string.live_tv_recording_series)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(liveTvTitleMarks(title).title)
                Row(Modifier.toggleable(newOnly, role = Role.Checkbox, onValueChange = { newOnly = it }),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Checkbox(newOnly, onCheckedChange = null)
                    Text(stringResource(Res.string.live_tv_recording_series_new_only))
                }
                Box {
                    TextButton(onClick = { keepMenu = true }) { Text(keepLabel(keepLast)) }
                    DropdownMenu(expanded = keepMenu, onDismissRequest = { keepMenu = false }) {
                        listOf(0, 3, 5, 10, 20).forEach { count ->
                            DropdownMenuItem(text = { Text(keepLabel(count)) }, onClick = { keepLast = count; keepMenu = false })
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(newOnly, keepLast) }) { Text(stringResource(Res.string.action_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) } },
    )
}
