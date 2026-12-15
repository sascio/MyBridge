package com.nuvio.app.features.livetv

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * A reminder for one programme on one channel.
 *
 * Keyed by channel and start time rather than by programme title, because titles
 * repeat across a schedule and a channel can air the same programme twice.
 */
data class LiveTvReminder(
    val channelId: String,
    val channelName: String,
    val programmeTitle: String,
    val startMillis: Long,
    val endMillis: Long,
    val group: String? = null,
) {
    /** Identity used for storage and for "already shown" bookkeeping. */
    val key: String get() = "$channelId|$startMillis"
}

/** A reminder that has come due and should be offered to the user. */
data class LiveTvDueReminder(
    val reminder: LiveTvReminder,
    val startsInMillis: Long,
) {
    /** True when the programme has not started yet. */
    val isUpcoming: Boolean get() = startsInMillis > 0L
}

/**
 * How early a reminder is offered, and how long after the start it still makes
 * sense to offer one. The reference uses a minute before and ten minutes after;
 * the same window is kept so the behaviour matches.
 */
internal const val LiveTvReminderLeadMillis = 60_000L
internal const val LiveTvReminderGraceMillis = 10 * 60_000L

/** Whether [reminder] should be offered at [nowMillis]. */
internal fun liveTvReminderIsDue(reminder: LiveTvReminder, nowMillis: Long): Boolean =
    nowMillis >= reminder.startMillis - LiveTvReminderLeadMillis &&
        nowMillis < reminder.startMillis + LiveTvReminderGraceMillis

/** Drops reminders whose programme finished longer ago than the grace window. */
internal fun pruneLiveTvReminders(
    reminders: List<LiveTvReminder>,
    nowMillis: Long,
): List<LiveTvReminder> = reminders.filter { it.endMillis + LiveTvReminderGraceMillis > nowMillis }

/**
 * Picks the reminder to show, ignoring those already shown this session.
 *
 * Earliest first, so that a backlog of reminders does not surface in storage
 * order. Returns the reminder and how far away its start is.
 */
internal fun nextDueLiveTvReminder(
    reminders: List<LiveTvReminder>,
    nowMillis: Long,
    alreadyShown: Set<String>,
): LiveTvDueReminder? =
    reminders
        .asSequence()
        .filter { it.key !in alreadyShown && liveTvReminderIsDue(it, nowMillis) }
        .minByOrNull { it.startMillis }
        ?.let { LiveTvDueReminder(reminder = it, startsInMillis = it.startMillis - nowMillis) }

/**
 * Adds or removes a reminder, keeping one entry per channel and start time.
 */
internal fun toggleLiveTvReminder(
    reminders: List<LiveTvReminder>,
    reminder: LiveTvReminder,
): List<LiveTvReminder> =
    if (reminders.any { it.key == reminder.key }) {
        reminders.filterNot { it.key == reminder.key }
    } else {
        reminders + reminder
    }

/**
 * Session state for reminders, mirroring the parental gate: what is stored on
 * disk lives in `LiveTvStorage`, what has already been shown lives here.
 */
object LiveTvReminderTracker {
    private val _shown = MutableStateFlow<Set<String>>(emptySet())
    val shown: StateFlow<Set<String>> = _shown.asStateFlow()

    fun markShown(key: String) {
        _shown.value = _shown.value + key
    }

    fun reset() {
        _shown.value = emptySet()
    }
}

internal data class LiveTvNotification(
    val id: String,
    val title: String?,
    val channel: String?,
    val fireAtMillis: Long,
    val expiresAtMillis: Long,
)

internal fun liveTvNotificationPlan(
    profile: Int,
    reminders: List<LiveTvReminder>,
    settings: LiveTvParentalSettings,
    nowMillis: Long,
): List<LiveTvNotification> = reminders.asSequence()
    .filter { it.startMillis > nowMillis && it.endMillis > it.startMillis }
    .distinctBy { it.key }.sortedBy { it.startMillis }.take(16).map { reminder ->
        val redact = settings.isEnabled && (reminder.group == null || liveTvGroupIsLocked(reminder.group, settings, emptySet()))
        LiveTvNotification(
            id = "streambridge.live-tv.$profile.${reminder.key}",
            title = reminder.programmeTitle.takeUnless { redact },
            channel = reminder.channelName.takeUnless { redact },
            fireAtMillis = maxOf(nowMillis + 1_000, reminder.startMillis - LiveTvReminderLeadMillis),
            expiresAtMillis = minOf(reminder.endMillis, reminder.startMillis + LiveTvReminderGraceMillis),
        )
    }.toList()
