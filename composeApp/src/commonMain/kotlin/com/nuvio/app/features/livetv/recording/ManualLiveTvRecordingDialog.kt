@file:OptIn(kotlin.time.ExperimentalTime::class)

package com.nuvio.app.features.livetv.recording

import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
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
import org.jetbrains.compose.resources.StringResource

@Composable
internal fun LiveTvRecordingChannelPicker(
    channels: List<LiveTvChannel>,
    onChoose: (LiveTvChannel) -> Unit,
    onDismiss: () -> Unit,
    title: StringResource = Res.string.live_tv_recording_choose_channel,
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(channels, query) {
        channels.filter { it.name.contains(query.trim(), true) || it.group.orEmpty().contains(query.trim(), true) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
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
    val minuteOfDay = manualRecordingMinute(time) ?: return null
    return runCatching {
        val local = LocalDateTime(matchDate.groupValues[1].toInt(), matchDate.groupValues[2].toInt(),
            matchDate.groupValues[3].toInt(), minuteOfDay / 60, minuteOfDay % 60)
        val instant = local.toInstant(zone)
        if (instant.toLocalDateTime(zone) != local) null else instant.toEpochMilliseconds()
    }.getOrNull()
}

private fun manualRecordingMinute(time: String): Int? {
    val match = Regex("(\\d{1,2}):(\\d{2})").matchEntire(time.trim()) ?: return null
    val hour = match.groupValues[1].toInt()
    val minute = match.groupValues[2].toInt()
    return if (hour in 0..23 && minute in 0..59) hour * 60 + minute else null
}

@Composable
internal fun ManualLiveTvRecordingDialog(
    channel: LiveTvChannel,
    onSchedule: (String, Long, Long) -> Unit,
    onRepeat: (String, Int, Int, Set<Int>) -> Unit,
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
    var repeatMode by remember { mutableStateOf(0) }
    var showRepeat by remember { mutableStateOf(false) }
    var customDays by remember { mutableStateOf(emptySet<Int>()) }
    val repeatOptions = listOf(Res.string.live_tv_recording_once, Res.string.live_tv_recording_repeat_daily,
        Res.string.live_tv_recording_repeat_weekdays, Res.string.live_tv_recording_repeat_weekends,
        Res.string.live_tv_recording_repeat_custom)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.live_tv_recording_manual_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(channel.name, style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(Res.string.live_tv_recording_name)) }, singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.live_tv_recording_repeat), Modifier.weight(1f))
                    Box {
                        TextButton(onClick = { showRepeat = true }) { Text(stringResource(repeatOptions[repeatMode])) }
                        DropdownMenu(expanded = showRepeat, onDismissRequest = { showRepeat = false }) {
                            repeatOptions.forEachIndexed { index, label ->
                                DropdownMenuItem(text = { Text(stringResource(label)) }, onClick = {
                                    repeatMode = index; startNow = false; invalid = false; showRepeat = false
                                })
                            }
                        }
                    }
                }
                if (repeatMode == 4) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(RepeatRule.weekOrder) { day ->
                            FilterChip(day in customDays, onClick = {
                                customDays = if (day in customDays) customDays - day else customDays + day
                                invalid = false
                            }, label = { Text(RepeatRule.daysLabel(setOf(day))) })
                        }
                    }
                }
                if (repeatMode == 0) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { startNow = !startNow; invalid = false }) {
                        Checkbox(startNow, { startNow = it; invalid = false })
                        Text(stringResource(Res.string.live_tv_recording_now))
                    }
                    if (!startNow) OutlinedTextField(date, { date = it; invalid = false },
                        label = { Text(stringResource(Res.string.live_tv_recording_date)) }, singleLine = true)
                }
                if (!startNow) OutlinedTextField(time, { time = it; invalid = false },
                    label = { Text(stringResource(Res.string.live_tv_recording_time)) }, singleLine = true)
                OutlinedTextField(duration, { duration = it.filter(Char::isDigit).take(4); invalid = false }, label = { Text(stringResource(Res.string.live_tv_recording_duration)) }, singleLine = true)
                if (invalid) Text(stringResource(if (repeatMode == 0) Res.string.live_tv_recording_invalid_window
                    else Res.string.live_tv_recording_repeat_invalid), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val minutes = duration.toIntOrNull()
                if (minutes == null || minutes !in 1..1440) {
                    invalid = true
                } else if (repeatMode == 0) {
                    val now = Clock.System.now().toEpochMilliseconds()
                    val start = if (startNow) now else manualRecordingStart(date, time, zone)
                    if (start == null || (!startNow && start < now)) invalid = true
                    else onSchedule(name, start, start + minutes * 60_000L)
                } else {
                    val parsed = manualRecordingMinute(time)
                    val days = when (repeatMode) {
                        1 -> RepeatRule.weekOrder.toSet()
                        2 -> RepeatRule.weekdays
                        3 -> RepeatRule.weekend
                        else -> customDays
                    }
                    if (parsed == null || days.isEmpty()) invalid = true
                    else onRepeat(name, parsed, minutes, days)
                }
            }) { Text(stringResource(Res.string.live_tv_recording_schedule_action)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) } },
    )
}
