@file:OptIn(kotlin.time.ExperimentalTime::class)

package com.nuvio.app.features.livetv.recording

import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.livetv.LiveTvChannel
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Instant
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun LiveTvRecordingChannelPicker(
    channels: List<LiveTvChannel>,
    onChoose: (LiveTvChannel) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(channels, query) {
        channels.filter { it.name.contains(query.trim(), true) || it.group.orEmpty().contains(query.trim(), true) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.live_tv_recording_choose_channel)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(query, { query = it }, label = { Text(stringResource(Res.string.live_tv_search_placeholder)) }, singleLine = true)
                if (filtered.isEmpty()) Text(stringResource(Res.string.live_tv_no_matching_channels_title))
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
                    items(filtered, key = { it.id }) { channel ->
                        Column(Modifier.fillMaxWidth().clickable { onChoose(channel) }.padding(vertical = 10.dp)) {
                            Text(channel.name, style = MaterialTheme.typography.bodyLarge)
                            channel.group?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) } },
    )
}

/** Rejects invalid dates and local times skipped by a daylight-saving transition. */
internal fun manualRecordingStart(date: String, time: String, zone: TimeZone): Long? {
    val matchDate = Regex("(\\d{4})-(\\d{2})-(\\d{2})").matchEntire(date.trim()) ?: return null
    val matchTime = Regex("(\\d{1,2}):(\\d{2})").matchEntire(time.trim()) ?: return null
    return runCatching {
        val local = LocalDateTime(matchDate.groupValues[1].toInt(), matchDate.groupValues[2].toInt(),
            matchDate.groupValues[3].toInt(), matchTime.groupValues[1].toInt(), matchTime.groupValues[2].toInt())
        val instant = local.toInstant(zone)
        if (instant.toLocalDateTime(zone) != local) null else instant.toEpochMilliseconds()
    }.getOrNull()
}

@Composable
internal fun ManualLiveTvRecordingDialog(
    channel: LiveTvChannel,
    onSchedule: (String, Long, Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val zone = remember { TimeZone.currentSystemDefault() }
    val initial = remember {
        val ms = Clock.System.now().toEpochMilliseconds()
        Instant.fromEpochMilliseconds((ms / 900_000L + 1) * 900_000L).toLocalDateTime(zone)
    }
    var name by remember { mutableStateOf(channel.name) }
    var date by remember { mutableStateOf(initial.date.toString()) }
    var time by remember { mutableStateOf("${initial.hour.toString().padStart(2, '0')}:${initial.minute.toString().padStart(2, '0')}") }
    var duration by remember { mutableStateOf("120") }
    var startNow by remember { mutableStateOf(false) }
    var invalid by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.live_tv_recording_manual_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(channel.name, style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(Res.string.live_tv_recording_name)) }, singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { startNow = !startNow }) {
                    Checkbox(startNow, { startNow = it })
                    Text(stringResource(Res.string.live_tv_recording_now))
                }
                if (!startNow) {
                    OutlinedTextField(date, { date = it; invalid = false }, label = { Text(stringResource(Res.string.live_tv_recording_date)) }, singleLine = true)
                    OutlinedTextField(time, { time = it; invalid = false }, label = { Text(stringResource(Res.string.live_tv_recording_time)) }, singleLine = true)
                }
                OutlinedTextField(duration, { duration = it.filter(Char::isDigit).take(4); invalid = false }, label = { Text(stringResource(Res.string.live_tv_recording_duration)) }, singleLine = true)
                if (invalid) Text(stringResource(Res.string.live_tv_recording_invalid_window), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val now = Clock.System.now().toEpochMilliseconds()
                val start = if (startNow) now else manualRecordingStart(date, time, zone)
                val minutes = duration.toIntOrNull()
                if (start == null || (!startNow && start < now) || minutes == null || minutes !in 1..1440) invalid = true
                else onSchedule(name, start, start + minutes * 60_000L)
            }) { Text(stringResource(Res.string.live_tv_recording_schedule_action)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) } },
    )
}
