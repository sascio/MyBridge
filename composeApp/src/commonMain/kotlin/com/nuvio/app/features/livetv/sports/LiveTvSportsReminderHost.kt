package com.nuvio.app.features.livetv.sports

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.livetv.LiveTvChannel
import com.nuvio.app.features.livetv.LiveTvRepository
import com.nuvio.app.features.livetv.LiveTvSportsRepository
import com.nuvio.app.features.livetv.filter.liveTvChannelVisibility
import com.nuvio.app.features.livetv.visibilityRules
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import com.nuvio.app.features.profiles.ProfileRepository
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.live_tv_sports_reminder_cancel_switch
import nuvio.composeapp.generated.resources.live_tv_sports_reminder_dismiss
import nuvio.composeapp.generated.resources.live_tv_sports_reminder_open
import nuvio.composeapp.generated.resources.live_tv_sports_reminder_switching
import nuvio.composeapp.generated.resources.live_tv_sports_reminder_title
import nuvio.composeapp.generated.resources.live_tv_sports_reminder_watch
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

private data class SportsReminderOffer(
    val event: SportsEvent,
    val channel: LiveTvChannel?,
    val autoSwitch: Boolean,
)

/** Sports game reminders live beside navigation, not only while the Sports page is open. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalTime::class)
@Composable
internal fun LiveTvSportsReminderHost(
    onWatch: (LiveTvChannel, String, Boolean) -> Boolean,
    onOpenGame: (String) -> Unit,
    completedEventId: String? = null,
) {
    var due by remember { mutableStateOf<SportsReminderOffer?>(null) }
    var switching by remember { mutableStateOf(false) }
    val shown = remember { mutableSetOf<String>() }
    val latestOnWatch by rememberUpdatedState(onWatch)

    fun finish(eventId: String) {
        LiveTvSportsRepository.updateFollows { current ->
            current.copy(reminders = current.reminders.filterNot { it.eventId == eventId })
        }
        due = null
        switching = false
    }

    LaunchedEffect(completedEventId) {
        if (completedEventId != null && due?.event?.id == completedEventId) finish(completedEventId)
    }

    LaunchedEffect(Unit) {
        val profileId = ProfileRepository.activeProfileId
        LiveTvSportsRepository.ensureLoaded()
        while (true) {
            val settings = LiveTvSportsRepository.settings.value
            val follows = LiveTvSportsRepository.follows.value
            val needsEvents = settings.showInSidebar &&
                (follows.reminders.isNotEmpty() || (settings.remindMyTeams &&
                    (follows.teams.isNotEmpty() || follows.leagues.isNotEmpty() || follows.pins.isNotEmpty())))
            if (needsEvents) {
                LiveTvRepository.ensureChannelsLoaded()
                LiveTvSportsRepository.refreshIfStale()
            }
            val now = Clock.System.now().toEpochMilliseconds()
            if (follows.reminders.any { it.startMs < now - 3 * 60 * 60_000L }) {
                LiveTvSportsRepository.updateFollows { current ->
                    current.copy(reminders = current.reminders.filter { it.startMs >= now - 3 * 60 * 60_000L })
                }
            }
            if (needsEvents && due == null) {
                val events = LiveTvSportsRepository.uiState.value.detailedEvents
                val manual = follows.reminders.map { reminder ->
                    events.firstOrNull { it.id == reminder.eventId } ?: SportsEvent(
                        id = reminder.eventId, leagueId = "", startMs = reminder.startMs,
                        state = GameState.PRE, title = reminder.title,
                    )
                }
                val automatic = if (settings.remindMyTeams) events.filter { event ->
                    event.state == GameState.PRE && event.hasTime && event.source != EventSource.GUIDE &&
                        (event.leagueId in follows.leagues ||
                            event.sides.any { follows.followsTeam(event.leagueId, it.team.id) } ||
                            (event.leagueId in follows.pins && LiveTvSportsCatalog.league(event.leagueId)?.kind == LeagueKind.EVENT))
                } else emptyList()
                val lead = settings.remindMinutes.coerceAtLeast(0) * 60_000L
                val next = (manual + automatic).distinctBy { it.id }.firstOrNull { event ->
                    event.id !in shown && event.hasTime && now >= event.startMs - lead - 30_000L &&
                        now < event.startMs + 10 * 60_000L
                }
                if (next != null) {
                    shown += next.id
                    val state = LiveTvRepository.uiState.value
                    val visible = liveTvChannelVisibility(state.channels, state.visibilityRules()).visible
                    val match = LiveTvSportsRepository.matchOffline(listOf(next), visible, state.epgPrograms, now)[next.id]
                        .orEmpty().firstOrNull()
                    currentCoroutineContext().ensureActive()
                    if (ProfileRepository.activeProfileId != profileId) return@LaunchedEffect
                    val choice = follows.reminders.firstOrNull { it.eventId == next.id }?.autoSwitch ?: settings.autoSwitch
                    due = SportsReminderOffer(next, match?.channel, choice && match?.sure == true)
                }
            }
            delay(15_000L)
        }
    }

    val offer = due ?: return
    LaunchedEffect(offer) {
        if (offer.autoSwitch && offer.channel != null) {
            val switchAt = maxOf(offer.event.startMs - 60_000L, Clock.System.now().toEpochMilliseconds() + 10_000L)
            delay((switchAt - 10_000L - Clock.System.now().toEpochMilliseconds()).coerceAtLeast(0L))
            switching = true
            delay(10_000L)
            val state = LiveTvRepository.uiState.value
            val channel = liveTvChannelVisibility(state.channels, state.visibilityRules()).visible
                .firstOrNull { it.id == offer.channel.id }
            val settings = LiveTvSportsRepository.settings.value
            val follows = LiveTvSportsRepository.follows.value
            val enabled = follows.reminders.firstOrNull { it.eventId == offer.event.id }?.autoSwitch ?: settings.autoSwitch
            if (settings.showInSidebar && enabled && channel != null && latestOnWatch(channel, offer.event.id, true)) finish(offer.event.id)
            else switching = false
        }
    }
    BasicAlertDialog(onDismissRequest = { finish(offer.event.id) }) {
        Surface(modifier = Modifier.fillMaxWidth().widthIn(max = 460.dp), shape = MaterialTheme.shapes.large, tonalElevation = 6.dp) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(Res.string.live_tv_sports_reminder_title), style = MaterialTheme.typography.labelMedium)
                Text(offer.event.title, style = MaterialTheme.typography.titleLarge)
                if (switching && offer.channel != null) {
                    Text(stringResource(Res.string.live_tv_sports_reminder_switching, offer.channel.name))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    if (switching) {
                        TextButton(onClick = { finish(offer.event.id) }) {
                            Text(stringResource(Res.string.live_tv_sports_reminder_cancel_switch))
                        }
                    } else {
                        TextButton(onClick = { finish(offer.event.id) }) {
                            Text(stringResource(Res.string.live_tv_sports_reminder_dismiss))
                        }
                        TextButton(onClick = { finish(offer.event.id); onOpenGame(offer.event.id) }) {
                            Text(stringResource(Res.string.live_tv_sports_reminder_open))
                        }
                        offer.channel?.let { channel ->
                            TextButton(onClick = {
                                val state = LiveTvRepository.uiState.value
                                val current = liveTvChannelVisibility(state.channels, state.visibilityRules()).visible
                                    .firstOrNull { it.id == channel.id }
                                if (current != null && latestOnWatch(current, offer.event.id, false)) finish(offer.event.id)
                            }) {
                                Text(stringResource(Res.string.live_tv_sports_reminder_watch))
                            }
                        }
                    }
                }
            }
        }
    }
}
