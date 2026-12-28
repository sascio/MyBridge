package com.nuvio.app.features.livetv

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.live_tv_reminder_dismiss
import nuvio.composeapp.generated.resources.live_tv_reminder_starting_now
import nuvio.composeapp.generated.resources.live_tv_reminder_starting_soon
import nuvio.composeapp.generated.resources.live_tv_reminder_watch
import nuvio.composeapp.generated.resources.live_tv_reminder_when
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/**
 * Offers a reminder when its programme is about to start.
 *
 * Lives next to app navigation so reminders appear while browsing or playing,
 * and only surfaces programmes the user explicitly asked to be reminded about. The reference does this with a
 * ten-second poll and a two-minute auto-dismiss; the same shape is kept, but the
 * decision logic is in [LiveTvReminders] so it can be tested without a clock.
 */
@OptIn(ExperimentalTime::class, ExperimentalMaterial3Api::class)
@Composable
internal fun LiveTvReminderHost(
    onWatch: (LiveTvReminder) -> Boolean,
    completedReminder: LiveTvReminder? = null,
) {
    var due by remember { mutableStateOf<LiveTvDueReminder?>(null) }

    LaunchedEffect(Unit) {
        LiveTvParentalAndRemindersRepository.ensureLoaded()
        while (true) {
            val now = Clock.System.now().toEpochMilliseconds()
            LiveTvParentalAndRemindersRepository.prune(now)
            if (LiveTvParentalAndRemindersRepository.reminders.value.isNotEmpty()) {
                LiveTvRepository.ensureChannelsLoaded()
            }
            if (due == null) {
                val candidate = LiveTvParentalAndRemindersRepository.nextDue(now)
                if (candidate != null) {
                    LiveTvReminderTracker.markShown(candidate.reminder.key)
                    due = candidate
                }
            }
            delay(10_000L)
        }
    }

    LaunchedEffect(completedReminder) {
        if (completedReminder != null && due?.reminder == completedReminder) {
            LiveTvParentalAndRemindersRepository.removeReminder(completedReminder)
            due = null
        }
    }
    val current = due ?: return
    // Goes away by itself, so it cannot block the UI forever if ignored.
    LaunchedEffect(current.reminder.key) {
        delay(120_000L)
        if (due == current) {
            LiveTvParentalAndRemindersRepository.removeReminder(current.reminder)
            due = null
        }
    }

    val reminder = current.reminder
    BasicAlertDialog(onDismissRequest = {
        LiveTvParentalAndRemindersRepository.removeReminder(reminder)
        due = null
    }) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 420.dp),
            shape = MaterialTheme.shapes.large,
            tonalElevation = 6.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(
                        if (current.isUpcoming) {
                            Res.string.live_tv_reminder_starting_soon
                        } else {
                            Res.string.live_tv_reminder_starting_now
                        },
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = reminder.programmeTitle,
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = stringResource(
                        Res.string.live_tv_reminder_when,
                        reminderStartLabel(reminder.startMillis),
                        reminder.channelName,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.End,
                ) {
                    androidx.compose.foundation.layout.Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TextButton(onClick = {
                            LiveTvParentalAndRemindersRepository.removeReminder(reminder)
                            due = null
                        }) {
                            Text(stringResource(Res.string.live_tv_reminder_dismiss))
                        }
                        TextButton(onClick = {
                            // Keep the reminder if the playlist has not loaded or no
                            // longer contains this channel; the user can still dismiss it.
                            if (onWatch(reminder)) {
                                LiveTvParentalAndRemindersRepository.removeReminder(reminder)
                                due = null
                            }
                        }) {
                            Text(stringResource(Res.string.live_tv_reminder_watch))
                        }
                    }
                }
            }
        }
    }
}

/** `9:10 PM`-style label in the device zone, matching how the guide shows times. */
@OptIn(ExperimentalTime::class)
private fun reminderStartLabel(epochMillis: Long): String {
    val local = kotlin.time.Instant.fromEpochMilliseconds(epochMillis)
        .toLocalDateTime(TimeZone.currentSystemDefault())
    val hour = local.hour
    val displayHour = when {
        hour == 0 -> 12
        hour > 12 -> hour - 12
        else -> hour
    }
    val minute = local.minute.toString().padStart(2, '0')
    val suffix = if (hour < 12) "AM" else "PM"
    return "$displayHour:$minute $suffix"
}
