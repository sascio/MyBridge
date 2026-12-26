package com.nuvio.app

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import com.nuvio.app.features.livetv.LiveTvRepository
import com.nuvio.app.features.livetv.LiveTvChannel
import com.nuvio.app.features.livetv.filter.liveTvChannelVisibility
import com.nuvio.app.features.livetv.visibilityRules
import com.nuvio.app.features.livetv.recording.LiveTvRecordingChannelPicker
import com.nuvio.app.features.livetv.recording.ManualLiveTvRecordingDialog
import com.nuvio.app.features.livetv.LiveTvParentalAndRemindersRepository
import com.nuvio.app.features.livetv.LiveTvParentalGate
import com.nuvio.app.features.livetv.LiveTvPinDialog
import com.nuvio.app.features.livetv.liveTvGroupIsLocked
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.livetv.recording.LiveTvRecorder
import com.nuvio.app.features.livetv.recording.LiveTvRecordingStatus
import com.nuvio.app.features.livetv.recording.LiveTvRecording
import com.nuvio.app.features.livetv.recording.LiveTvRecordingsScreen

/**
 * Hosts the recordings list.
 *
 * Playing a finished recording hands the local file to the same player the rest
 * of the app uses, so seeking, tracks and subtitles behave as they do for any
 * other file rather than in a special-case recorder player.
 */
@Composable
internal fun LiveTvRecordingsDestination(
    onOpenRecording: (LiveTvRecording) -> Unit,
    modifier: Modifier = Modifier,
) {
    LiveTvParentalAndRemindersRepository.ensureLoaded()
    val settings by LiveTvParentalAndRemindersRepository.parentalSettings.collectAsStateWithLifecycle()
    val unlocked by LiveTvParentalGate.unlockedGroups.collectAsStateWithLifecycle()
    val channelState by LiveTvRepository.uiState.collectAsStateWithLifecycle()
    var pickingChannel by remember { mutableStateOf(false) }
    var schedulingChannel by remember { mutableStateOf<LiveTvChannel?>(null) }
    var schedulingProfile by remember { mutableStateOf<Int?>(null) }
    var pendingChannel by remember { mutableStateOf<LiveTvChannel?>(null) }
    var pendingChannelProfile by remember { mutableStateOf<Int?>(null) }
    var pending by remember { mutableStateOf<LiveTvRecording?>(null) }
    var pendingProfile by remember { mutableStateOf<Int?>(null) }
    fun group(recording: LiveTvRecording): String? =
        LiveTvRepository.uiState.value.channels.firstOrNull { it.id == recording.channelId }?.group
            ?: recording.channelSnapshot?.group
    pending?.let { recording ->
        LiveTvPinDialog(
            groupName = group(recording).orEmpty(),
            settings = settings,
            onUnlocked = {
                val owner = pendingProfile
                pending = null
                pendingProfile = null
                val current = LiveTvRecorder.recordings.value.firstOrNull { it.id == recording.id }
                val currentSettings = LiveTvParentalAndRemindersRepository.parentalSettings.value
                val currentUnlocked = LiveTvParentalGate.unlockedGroups.value
                if (owner == ProfileRepository.activeProfileId && current?.isPlayable == true &&
                    !liveTvGroupIsLocked(group(current), currentSettings, currentUnlocked)) onOpenRecording(current)
            },
            onDismiss = { pending = null; pendingProfile = null },
        )
    }
    if (pickingChannel) {
        LiveTvRecordingChannelPicker(
            channels = liveTvChannelVisibility(channelState.channels, channelState.visibilityRules()).visible,
            onChoose = { channel ->
                pickingChannel = false
                val owner = ProfileRepository.activeProfileId
                if (liveTvGroupIsLocked(channel.group, settings, unlocked)) {
                    pendingChannel = channel
                    pendingChannelProfile = owner
                } else {
                    schedulingChannel = channel
                    schedulingProfile = owner
                }
            },
            onDismiss = { pickingChannel = false },
        )
    }
    pendingChannel?.let { channel ->
        LiveTvPinDialog(
            groupName = channel.group.orEmpty(), settings = settings,
            onUnlocked = {
                val owner = pendingChannelProfile
                pendingChannel = null
                pendingChannelProfile = null
                val state = LiveTvRepository.uiState.value
                val current = liveTvChannelVisibility(state.channels, state.visibilityRules()).visible.firstOrNull { it.id == channel.id }
                if (owner == ProfileRepository.activeProfileId && current != null &&
                    !liveTvGroupIsLocked(current.group, LiveTvParentalAndRemindersRepository.parentalSettings.value, LiveTvParentalGate.unlockedGroups.value)) {
                    schedulingChannel = current
                    schedulingProfile = owner
                }
            },
            onDismiss = { pendingChannel = null; pendingChannelProfile = null },
        )
    }
    schedulingChannel?.let { channel ->
        fun currentChannel(): LiveTvChannel? {
            if (schedulingProfile != ProfileRepository.activeProfileId) return null
            val state = LiveTvRepository.uiState.value
            return liveTvChannelVisibility(state.channels, state.visibilityRules()).visible
                .firstOrNull { it.id == channel.id }
                ?.takeUnless { liveTvGroupIsLocked(it.group, LiveTvParentalAndRemindersRepository.parentalSettings.value,
                    LiveTvParentalGate.unlockedGroups.value) }
        }
        fun close() { schedulingChannel = null; schedulingProfile = null }
        ManualLiveTvRecordingDialog(channel = channel, onDismiss = ::close,
            onSchedule = { title, start, stop ->
                currentChannel()?.let { LiveTvRecorder.scheduleManual(it, title, start, stop) }
                close()
            },
            onRepeat = { title, minuteOfDay, lengthMin, days ->
                currentChannel()?.let { LiveTvRecorder.scheduleRepeat(it, title, minuteOfDay, lengthMin, days) }
                close()
            },
        )
    }
    LiveTvRecordingsScreen(
        onNewRecording = {
            LiveTvRepository.ensureChannelsLoaded()
            pickingChannel = true
        },
        onOpen = { recording ->
            if (liveTvGroupIsLocked(group(recording), settings, unlocked)) {
                pendingProfile = ProfileRepository.activeProfileId
                pending = recording
            } else onOpenRecording(recording)
        },
        modifier = modifier.fillMaxSize(),
    )
}

/**
 * Keeps scheduled recordings starting and stopping without a foreground screen.
 *
 * Called from app-level effects rather than the recordings list, so a schedule
 * runs while the user is elsewhere in the app.
 */
internal fun tickLiveTvRecordings() {
    LiveTvRecorder.ensureLoaded()
    if (LiveTvRecorder.recordings.value.any { it.status == LiveTvRecordingStatus.SCHEDULED }) {
        LiveTvRepository.ensureChannelsLoaded()
    }
    LiveTvRecorder.tick()
}
