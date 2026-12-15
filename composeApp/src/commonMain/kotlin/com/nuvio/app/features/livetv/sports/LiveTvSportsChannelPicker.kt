package com.nuvio.app.features.livetv.sports

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun LiveTvSportsChannelPicker(
    event: SportsEvent,
    channels: List<LiveTvChannel>,
    settings: LiveTvSportsSettings,
    onChoose: (SportsChannelPick, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val picks = remember(event) { sportsChannelPicks(event) }
    var selected by remember(event.id) { mutableStateOf(picks.first()) }
    val scope = selected.takeIf { it in picks } ?: picks.first()
    var query by remember(event.id) { mutableStateOf("") }
    val matching = remember(channels, query) {
        val needle = query.trim()
        channels.filter { it.name.contains(needle, true) || it.group.orEmpty().contains(needle, true) }
    }
    val current = settings.channelFor(scope)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.live_tv_sports_choose_channel)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    picks.forEach { pick ->
                        val label = when (pick.scope) {
                            SportsChannelScope.Game -> stringResource(Res.string.live_tv_sports_for_game)
                            SportsChannelScope.Team -> stringResource(Res.string.live_tv_sports_for_team, pick.label)
                            SportsChannelScope.League -> stringResource(Res.string.live_tv_sports_for_league, pick.label)
                            SportsChannelScope.Network -> stringResource(Res.string.live_tv_sports_for_network, pick.label)
                        }
                        FilterChip(selected = scope == pick, onClick = { selected = pick }, label = { Text(label) })
                    }
                }
                OutlinedTextField(query, { query = it }, singleLine = true,
                    label = { Text(stringResource(Res.string.live_tv_search_placeholder)) })
                if (matching.isEmpty()) Text(stringResource(Res.string.live_tv_no_matching_channels_title))
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 300.dp)) {
                    items(matching, key = { it.id }) { channel ->
                        Row(Modifier.fillMaxWidth().clickable { onChoose(scope, channel.id) }.padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = current == channel.id, onClick = null)
                            Column {
                                Text(channel.name)
                                val source = listOfNotNull(channel.group, channel.playlistName).distinct().joinToString(" · ")
                                if (source.isNotBlank()) Text(source, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onChoose(scope, null) }, enabled = current != null) { Text(stringResource(Res.string.live_tv_sports_clear_pick)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_close)) } },
    )
}
