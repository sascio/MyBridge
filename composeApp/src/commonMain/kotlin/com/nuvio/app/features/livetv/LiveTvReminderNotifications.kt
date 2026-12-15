@file:OptIn(kotlin.time.ExperimentalTime::class)

package com.nuvio.app.features.livetv

import com.nuvio.app.features.notifications.EpisodeReleaseNotificationPlatform
import com.nuvio.app.features.livetv.sports.liveTvSportsReminderEvents
import com.nuvio.app.features.livetv.sports.GameState
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.live_tv_section_sports
import org.jetbrains.compose.resources.getString
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock

internal expect object LiveTvNotificationPlatform {
    suspend fun requestPermission(): Boolean
    suspend fun replace(requests: List<LiveTvNotification>)
}

/** Only the selected profile owns OS alerts. Watch stays inside the existing PIN-protected host. */
internal object LiveTvReminderNotifications {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val lock = Mutex()
    private var requesting = false

    fun sync(askPermission: Boolean = false) {
        if (askPermission && !requesting) {
            requesting = true
            scope.launch {
                try {
                    if (!EpisodeReleaseNotificationPlatform.notificationsAuthorized()) LiveTvNotificationPlatform.requestPermission()
                } finally {
                    requesting = false
                    sync()
                }
            }
        }
        scope.launch {
            lock.withLock {
                val profile = ProfileRepository.activeProfileId
                val authorized = EpisodeReleaseNotificationPlatform.notificationsAuthorized()
                if (ProfileRepository.activeProfileId != profile) return@withLock
                val now = Clock.System.now().toEpochMilliseconds()
                LiveTvParentalAndRemindersRepository.ensureLoaded()
                val settings = LiveTvParentalAndRemindersRepository.parentalSettings.value
                val programmes = if (!authorized) emptyList() else liveTvNotificationPlan(profile,
                    LiveTvParentalAndRemindersRepository.reminders.value, settings, now)
                LiveTvSportsRepository.ensureLoaded()
                val sportsSettings = LiveTvSportsRepository.settings.value
                val sports = if (!authorized) emptyList() else {
                    val label = getString(Res.string.live_tv_section_sports)
                    liveTvSportsReminderEvents(LiveTvSportsRepository.uiState.value.detailedEvents, LiveTvSportsRepository.follows.value, sportsSettings)
                        .asSequence().filter { it.state == GameState.PRE && it.hasTime && it.startMs > now }.take(16).map { game ->
                            LiveTvNotification("streambridge.live-tv.$profile.sports.${game.id}", game.title, label,
                                maxOf(now + 1_000, game.startMs - sportsSettings.remindMinutes.coerceAtLeast(0) * 60_000L),
                                game.startMs + LiveTvReminderGraceMillis)
                        }.toList()
                }
                if (ProfileRepository.activeProfileId == profile) {
                    LiveTvNotificationPlatform.replace((programmes + sports).sortedBy { it.fireAtMillis }.take(16))
                }
            }
        }
    }
}
