package com.nuvio.app.features.livetv

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
internal fun LiveTvCustomGroupsDialog(
    groups: List<LiveTvCustomGroup>,
    channels: List<LiveTvChannel>,
    onSave: (String?, String, List<String>) -> Unit,
    onRemove: (String) -> Unit,
    onMove: (String, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var editing by remember { mutableStateOf<LiveTvCustomGroup?>(null) }
    var deleting by remember { mutableStateOf<LiveTvCustomGroup?>(null) }
    val edit = editing
    val delete = deleting
    when {
        edit != null -> LiveTvCustomGroupEditor(
            initial = edit, channels = channels, onDismiss = { editing = null },
            onSave = { label, ids ->
                onSave(edit.id.ifBlank { null }, label, ids)
                editing = null
            },
        )
        delete != null -> AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(Res.string.live_tv_custom_group_remove, delete.name)) },
            text = { Text(stringResource(Res.string.live_tv_custom_group_remove_message)) },
            confirmButton = { TextButton(onClick = { onRemove(delete.id); deleting = null }) { Text(stringResource(Res.string.action_delete)) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(Res.string.action_cancel)) } },
        )
        else -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(Res.string.live_tv_custom_groups)) },
            text = {
                if (groups.isEmpty()) Text(stringResource(Res.string.live_tv_custom_group_empty))
                else {
                    val listState = rememberLazyListState()
                    val reorder = rememberReorderableLazyListState(listState) { from, to ->
                        (from.key as? String)?.let { onMove(it, to.index - from.index) }
                    }
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 380.dp), state = listState) {
                        itemsIndexed(groups, key = { _, group -> group.id }) { index, group ->
                            ReorderableItem(reorder, key = group.id) { dragging ->
                                Row(Modifier.fillMaxWidth().background(if (dragging) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    LiveTvReorderHandle(group.name, Modifier.draggableHandle())
                                    Text(group.name, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    LiveTvGroupOrderButtons(group.name, index, groups.size) { onMove(group.id, it) }
                                    IconButton(onClick = { editing = group }, modifier = Modifier.size(40.dp)) {
                                        Icon(Icons.Rounded.Edit, stringResource(Res.string.live_tv_custom_group_edit))
                                    }
                                    IconButton(onClick = { deleting = group }, modifier = Modifier.size(40.dp)) {
                                        Icon(Icons.Rounded.Delete, stringResource(Res.string.action_delete))
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { editing = LiveTvCustomGroup("", "") }) {
                    Text(stringResource(Res.string.live_tv_custom_group_new))
                }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_close)) } },
        )
    }
}

@Composable
private fun LiveTvCustomGroupEditor(
    initial: LiveTvCustomGroup,
    channels: List<LiveTvChannel>,
    onSave: (String, List<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val done = KeyboardActions(onDone = { focusManager.clearFocus() })
    var name by remember(initial.id) { mutableStateOf(initial.name) }
    var selected by remember(initial.id) { mutableStateOf(initial.channelIds.distinct()) }
    var ordering by remember(initial.id) { mutableStateOf(false) }
    val channelsById = remember(channels) { channels.associateBy { it.id } }
    var search by remember(initial.id) { mutableStateOf("") }
    val filtered = remember(channels, search) {
        val query = search.trim()
        channels.filter { it.name.contains(query, true) || it.group.orEmpty().contains(query, true) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (initial.id.isBlank()) Res.string.live_tv_custom_group_new else Res.string.live_tv_custom_group_edit)) },
        text = {
            // The form and results share the same scroll viewport. A separate lazy
            // list below two fields can be measured at zero height with the IME up.
            key(ordering) {
                val listState = rememberLazyListState()
                val reorder = rememberReorderableLazyListState(listState) { from, to ->
                    val sourceId = (from.key as? String)?.takeIf { it.startsWith("channel:") }?.removePrefix("channel:")
                    val destinationId = (to.key as? String)?.takeIf { it.startsWith("channel:") }?.removePrefix("channel:")
                    val source = if (sourceId == null) -1 else selected.indexOf(sourceId)
                    val destination = if (destinationId == null) -1 else selected.indexOf(destinationId)
                    selected = liveTvMoveGroupItemTo(selected, source, destination)
                }
                val displayedIds = remember(filtered) { filtered.map { it.id } }
                val selectedIds = remember(selected) { selected.toSet() }
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 410.dp).testTag("live-tv-custom-group-editor"), state = listState,
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    item(key = "editor-name") {
                        OutlinedTextField(
                            name, { name = it.take(80) }, label = { Text(stringResource(Res.string.live_tv_custom_group_name)) },
                            singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = done,
                        )
                    }
                    item(key = "editor-mode") {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(selected = !ordering, onClick = { ordering = false }, label = { Text(stringResource(Res.string.live_tv_custom_group_select_channels)) })
                            FilterChip(selected = ordering, onClick = { focusManager.clearFocus(); ordering = true }, label = { Text(stringResource(Res.string.live_tv_custom_group_order)) })
                        }
                    }
                    if (ordering) {
                        if (selected.isEmpty()) item { Text(stringResource(Res.string.live_tv_custom_group_no_members)) }
                        itemsIndexed(selected, key = { _, id -> "channel:$id" }) { index, id ->
                            val label = channelsById[id]?.name ?: stringResource(Res.string.live_tv_custom_group_unavailable_channel)
                            ReorderableItem(reorder, key = "channel:$id") { dragging ->
                                Row(Modifier.fillMaxWidth().background(if (dragging) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    LiveTvReorderHandle(label, Modifier.draggableHandle())
                                    Text(label, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    LiveTvGroupOrderButtons(label, index, selected.size) { direction ->
                                        selected = liveTvMoveGroupItem(selected, index, direction)
                                    }
                                    IconButton(onClick = { selected = selected - id }, modifier = Modifier.size(40.dp)) {
                                        Icon(Icons.Rounded.Delete, stringResource(Res.string.live_tv_custom_group_remove_channel, label))
                                    }
                                }
                            }
                        }
                    } else {
                        item(key = "editor-search") {
                            OutlinedTextField(
                                search, { search = it }, label = { Text(stringResource(Res.string.live_tv_search_placeholder)) },
                                singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = done,
                            )
                        }
                        item(key = "editor-bulk") {
                            if (filtered.isEmpty()) Text(stringResource(Res.string.live_tv_no_matching_channels_title))
                            else TextButton(onClick = {
                                focusManager.clearFocus()
                                selected = liveTvToggleGroupSelection(selected, displayedIds)
                            }) {
                                Text(stringResource(if (displayedIds.all { it in selectedIds }) Res.string.live_tv_custom_group_clear_shown
                                    else Res.string.live_tv_custom_group_select_shown))
                            }
                        }
                        items(filtered, key = { "channel:${it.id}" }) { channel ->
                            val checked = channel.id in selectedIds
                            Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox, onValueChange = {
                                selected = if (it) selected + channel.id else selected - channel.id
                            }).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Checkbox(checked = checked, onCheckedChange = null)
                                Column {
                                    Text(channel.name)
                                    channel.group?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name, selected) }, enabled = name.isNotBlank()) {
                Text(stringResource(Res.string.action_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) } },
    )
}

@Composable
private fun LiveTvReorderHandle(label: String, modifier: Modifier) {
    Icon(Icons.Rounded.Menu, stringResource(Res.string.live_tv_custom_group_drag, label),
        modifier = modifier.size(40.dp).padding(8.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun LiveTvGroupOrderButtons(label: String, index: Int, count: Int, onMove: (Int) -> Unit) {
    IconButton(onClick = { onMove(-1) }, enabled = index > 0, modifier = Modifier.size(40.dp)) {
        Icon(Icons.Rounded.ArrowUpward, stringResource(Res.string.live_tv_custom_group_move_up, label))
    }
    IconButton(onClick = { onMove(1) }, enabled = index + 1 < count, modifier = Modifier.size(40.dp)) {
        Icon(Icons.Rounded.ArrowDownward, stringResource(Res.string.live_tv_custom_group_move_down, label))
    }
}

@Composable
internal fun LiveTvCopyChannelDialog(
    channel: LiveTvChannel,
    groups: List<LiveTvCustomGroup>,
    onCopy: (String) -> Unit,
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var creating by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.live_tv_custom_group_copy_channel)) },
        text = {
            if (creating) {
                OutlinedTextField(name, { name = it.take(80) }, label = { Text(stringResource(Res.string.live_tv_custom_group_name)) }, singleLine = true)
            } else {
                Column {
                    Text(channel.name, style = MaterialTheme.typography.labelLarge)
                    if (groups.isEmpty()) Text(stringResource(Res.string.live_tv_custom_group_empty))
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 300.dp)) {
                        items(groups, key = { it.id }) { group ->
                            val exists = channel.id in group.channelIds
                            Row(Modifier.fillMaxWidth().clickable(enabled = !exists) { onCopy(group.id) }.padding(vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Text(group.name, Modifier.weight(1f))
                                if (exists) Text(stringResource(Res.string.live_tv_custom_group_already_added), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (creating) TextButton(onClick = { onCreate(name) }, enabled = name.isNotBlank()) { Text(stringResource(Res.string.action_save)) }
            else TextButton(onClick = { creating = true }) { Text(stringResource(Res.string.live_tv_custom_group_new)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) } },
    )
}
