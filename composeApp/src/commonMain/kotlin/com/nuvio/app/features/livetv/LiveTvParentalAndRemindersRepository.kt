package com.nuvio.app.features.livetv

import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
private data class ParentalSettingsPayload(
    val pin: String = "",
    val lockAdultContent: Boolean = false,
    val lockedGroups: List<String> = emptyList(),
)

@Serializable
private data class ReminderPayload(
    val channelId: String,
    val channelName: String,
    val programmeTitle: String,
    val startMillis: Long,
    val endMillis: Long,
    val group: String? = null,
)

@Serializable
private data class RemindersPayload(
    val reminders: List<ReminderPayload> = emptyList(),
)

/**
 * Persistence and state for Live TV parental controls and programme reminders.
 *
 * Both are small, purely local features, so they share one repository rather than
 * each carrying a copy of the JSON-blob convention the module already uses
 * (`LiveTvCache` for channels and EPG, this for user state).
 */
object LiveTvParentalAndRemindersRepository {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _parentalSettings = MutableStateFlow(LiveTvParentalSettings())
    val parentalSettings: StateFlow<LiveTvParentalSettings> = _parentalSettings.asStateFlow()

    private val _reminders = MutableStateFlow<List<LiveTvReminder>>(emptyList())
    val reminders: StateFlow<List<LiveTvReminder>> = _reminders.asStateFlow()

    private var loadedProfile: Int? = null

    fun ensureLoaded() {
        val owner = ProfileRepository.activeProfileId
        if (loadedProfile == owner) return
        if (loadedProfile != null) {
            LiveTvParentalGate.lockAll()
            LiveTvReminderTracker.reset()
        }
        loadedProfile = owner
        _parentalSettings.value = decodeParental(LiveTvStorage.loadParentalSettingsBlob())
        _reminders.value = decodeReminders(LiveTvStorage.loadRemindersBlob())
        LiveTvReminderNotifications.sync()
    }

    /** Reload profile-scoped settings and discard session unlocks before showing another profile. */
    fun onProfileChanged() {
        LiveTvParentalGate.lockAll()
        LiveTvReminderTracker.reset()
        com.nuvio.app.features.livetv.multiview.LiveTvMultiviewRepository.clear()
        val wasLoaded = loadedProfile != null
        loadedProfile = null
        if (wasLoaded) ensureLoaded()
    }

    // --- parental -----------------------------------------------------------------

    fun saveParentalSettings(settings: LiveTvParentalSettings) {
        ensureLoaded()
        _parentalSettings.value = settings
        // A changed PIN or lock list invalidates every session unlock.
        LiveTvParentalGate.lockAll()
        // Previously unlocked channels must not remain playable in a suspended grid.
        com.nuvio.app.features.livetv.multiview.LiveTvMultiviewRepository.clear()
        runCatching {
            val payload = ParentalSettingsPayload(
                pin = settings.pin,
                lockAdultContent = settings.lockAdultContent,
                lockedGroups = settings.lockedGroups.sorted(),
            )
            LiveTvStorage.saveParentalSettingsBlob(json.encodeToString(payload))
        }
        LiveTvReminderNotifications.sync()
    }

    /** Locks or unlocks [group] by name, leaving the PIN untouched. */
    fun setGroupLocked(group: String, locked: Boolean) {
        ensureLoaded()
        val name = group.trim()
        if (name.isEmpty()) return
        val current = _parentalSettings.value
        val groups = if (locked) current.lockedGroups + name else current.lockedGroups - name
        saveParentalSettings(current.copy(lockedGroups = groups))
    }

    // --- reminders ----------------------------------------------------------------

    fun toggleReminder(channel: LiveTvChannel, programme: LiveTvEpgProgram): Boolean {
        ensureLoaded()
        val reminder = LiveTvReminder(
            channelId = channel.id,
            channelName = channel.name,
            programmeTitle = programme.title,
            startMillis = programme.startMillis,
            endMillis = programme.endMillis,
            group = LiveTvRepository.uiState.value.channels.firstOrNull { it.id == channel.id }?.group ?: channel.group.orEmpty(),
        )
        val before = _reminders.value
        val after = toggleLiveTvReminder(before, reminder)
        _reminders.value = after
        persistReminders(after)
        val added = after.size > before.size
        LiveTvReminderNotifications.sync(askPermission = added)
        return added
    }

    fun hasReminder(channelId: String, programme: LiveTvEpgProgram): Boolean {
        ensureLoaded()
        val key = "$channelId|${programme.startMillis}"
        return _reminders.value.any { it.key == key }
    }

    fun removeReminder(reminder: LiveTvReminder) {
        ensureLoaded()
        val after = _reminders.value.filterNot { it.key == reminder.key }
        _reminders.value = after
        persistReminders(after)
        LiveTvReminderNotifications.sync()
    }

    /** Drops reminders for programmes that finished a while ago. */
    fun prune(nowMillis: Long) {
        ensureLoaded()
        val after = pruneLiveTvReminders(_reminders.value, nowMillis)
        if (after.size != _reminders.value.size) {
            _reminders.value = after
            persistReminders(after)
            LiveTvReminderNotifications.sync()
        }
    }

    /** The next reminder to offer, skipping ones already shown this session. */
    fun nextDue(nowMillis: Long): LiveTvDueReminder? =
        nextDueLiveTvReminder(_reminders.value, nowMillis, LiveTvReminderTracker.shown.value)

    private fun persistReminders(reminders: List<LiveTvReminder>) {
        runCatching {
            val payload = RemindersPayload(
                reminders = reminders.map {
                    ReminderPayload(
                        channelId = it.channelId,
                        channelName = it.channelName,
                        programmeTitle = it.programmeTitle,
                        startMillis = it.startMillis,
                        endMillis = it.endMillis,
                        group = it.group,
                    )
                },
            )
            LiveTvStorage.saveRemindersBlob(json.encodeToString(payload))
        }
    }

    private fun decodeParental(blob: String?): LiveTvParentalSettings =
        runCatching {
            val payload = json.decodeFromString<ParentalSettingsPayload>(blob.orEmpty())
            LiveTvParentalSettings(
                pin = payload.pin,
                lockAdultContent = payload.lockAdultContent,
                lockedGroups = payload.lockedGroups.toSet(),
            )
        }.getOrDefault(LiveTvParentalSettings())

    private fun decodeReminders(blob: String?): List<LiveTvReminder> =
        runCatching {
            json.decodeFromString<RemindersPayload>(blob.orEmpty()).reminders.map {
                LiveTvReminder(
                    channelId = it.channelId,
                    channelName = it.channelName,
                    programmeTitle = it.programmeTitle,
                    startMillis = it.startMillis,
                    endMillis = it.endMillis,
                    group = it.group,
                )
            }
        }.getOrDefault(emptyList())
}
