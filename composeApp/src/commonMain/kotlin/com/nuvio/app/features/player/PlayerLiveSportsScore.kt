package com.nuvio.app.features.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.livetv.LiveTvChannel
import com.nuvio.app.features.livetv.LiveTvEpgProgram
import com.nuvio.app.features.livetv.LiveTvParentalAndRemindersRepository
import com.nuvio.app.features.livetv.LiveTvParentalGate
import com.nuvio.app.features.livetv.LiveTvSportsRepository
import com.nuvio.app.features.livetv.liveTvGroupIsLocked
import com.nuvio.app.features.livetv.sports.GameState
import com.nuvio.app.features.livetv.sports.LiveTvSportsCatalog
import com.nuvio.app.features.livetv.sports.LiveTvSportsMatcher
import com.nuvio.app.features.livetv.sports.LiveTvSportsScoreDelay
import com.nuvio.app.features.livetv.sports.Sport
import com.nuvio.app.features.livetv.sports.SportsEvent
import com.nuvio.app.features.livetv.sports.liveTvSportsPlayerEvent
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.delay
import kotlin.time.Clock

@Composable
internal fun rememberPlayerLiveSportsEvent(
    profileId: Int,
    channel: LiveTvChannel?,
    listings: List<LiveTvEpgProgram>,
    nowMillis: Long,
): SportsEvent? {
    if (channel == null || profileId != ProfileRepository.activeProfileId) return null
    val settings by LiveTvSportsRepository.settings.collectAsStateWithLifecycle()
    val sports by LiveTvSportsRepository.uiState.collectAsStateWithLifecycle()
    val parental by LiveTvParentalAndRemindersRepository.parentalSettings.collectAsStateWithLifecycle()
    val unlocked by LiveTvParentalGate.unlockedGroups.collectAsStateWithLifecycle()
    LaunchedEffect(profileId) {
        LiveTvSportsRepository.ensureLoaded()
        LiveTvParentalAndRemindersRepository.ensureLoaded()
    }
    if (!settings.showInSidebar || !settings.scoreOnInfoBar || settings.hideScores ||
        liveTvGroupIsLocked(channel.group, parental, unlocked)) return null
    LaunchedEffect(profileId, channel.id) {
        while (true) {
            LiveTvSportsRepository.refreshIfStale()
            delay(30_000L)
        }
    }
    val rawEvents = sports.detailedEvents
    val scoreDelay = remember(profileId) { LiveTvSportsScoreDelay() }
    val delayedEvents by produceState(emptyList<SportsEvent>(), rawEvents, settings.scoreDelaySeconds, scoreDelay) {
        do {
            val now = Clock.System.now().toEpochMilliseconds()
            value = scoreDelay.apply(rawEvents, settings.scoreDelaySeconds.coerceIn(0, 300) * 1000L, now)
            val due = scoreDelay.nextChangeAt.value ?: break
            delay((due - now).coerceAtLeast(1L))
        } while (true)
    }
    val eligible = remember(rawEvents, nowMillis / 60_000L) {
        rawEvents.filter { it.state == GameState.LIVE || (it.state == GameState.POST && nowMillis - it.startMs <= 6 * 60 * 60_000L) }
    }
    // Reset on a tune or profile switch, not just when the next matching pass finishes.
    val matches = key(profileId, channel.id, settings) {
        val result by produceState(emptyMap<String, List<LiveTvSportsMatcher.Match>>(), eligible, channel, listings, nowMillis / 60_000L) {
            value = LiveTvSportsRepository.matchOffline(eligible, listOf(channel), mapOf(channel.id to listings), nowMillis)
        }
        result
    }
    return remember(channel.id, matches, delayedEvents) { liveTvSportsPlayerEvent(channel.id, delayedEvents, matches) }
}

@Composable
internal fun PlayerLiveScoreTag(event: SportsEvent, modifier: Modifier = Modifier) {
    val sport = LiveTvSportsCatalog.league(event.leagueId)?.sport ?: Sport.OTHER
    Surface(modifier, color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.small) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            event.ordered(sport).forEach { side ->
                Text("${side.team.abbr.ifBlank { side.team.name }} ${side.score.orEmpty()}",
                    style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            event.status?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.labelMedium) }
        }
    }
}
