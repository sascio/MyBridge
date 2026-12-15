package com.nuvio.app.features.livetv

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun LiveTvEpgAssignmentDialog(
    channel: LiveTvChannel,
    choices: List<LiveTvEpgChoice>,
    currentId: String?,
    loading: Boolean,
    onReload: () -> Unit,
    onSelect: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember(channel.id) { mutableStateOf("") }
    val shown = remember(choices, query) {
        val needle = query.trim()
        choices.filter { it.name.contains(needle, true) || it.xmltvId.contains(needle, true) || it.sourceLabel.contains(needle, true) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.live_tv_assign_epg)) },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 400.dp)) {
                item {
                    Text(channel.name, style = MaterialTheme.typography.titleSmall)
                    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
                }
                item {
                    OutlinedTextField(query, { query = it }, label = { Text(stringResource(Res.string.live_tv_epg_assignment_search)) },
                        singleLine = true, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
                }
                item {
                    if (currentId != null) TextButton(onClick = { onSelect(null) }) {
                        Text(stringResource(Res.string.live_tv_epg_assignment_auto))
                    }
                }
                if (shown.isEmpty() && !loading) item {
                    Text(stringResource(if (choices.isEmpty()) Res.string.live_tv_epg_assignment_empty else Res.string.live_tv_no_matching_channels_title))
                }
                items(shown, key = { it.id }) { choice ->
                    Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { onSelect(choice.id) }.padding(vertical = 9.dp)) {
                        Text(if (choice.id == currentId) "✓ ${choice.name}" else choice.name)
                        Text("${choice.sourceLabel} · ${choice.xmltvId}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onReload, enabled = !loading) { Text(stringResource(Res.string.action_retry)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_close)) } },
    )
}
