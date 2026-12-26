package com.nuvio.app.features.livetv.recording

import com.nuvio.app.features.livetv.LiveTvChannel
import com.nuvio.app.features.livetv.LiveTvEpgProgram

/** Where a recording has got to. */
enum class LiveTvRecordingStatus {
    /** Scheduled, not started yet. */
    SCHEDULED,

    /** Capturing right now. */
    RECORDING,

    /** Finished; the file is playable. */
    DONE,

    /** Stopped early; whatever was captured is still playable. */
    PARTIAL,

    /** Nothing usable was captured. */
    FAILED,
    ;

    val isTerminal: Boolean get() = this == DONE || this == PARTIAL || this == FAILED
}

/**
 * How a recording was asked for.
 *
 * A manual recording has no programme, which is the common case when a viewer is
 * watching something and decides halfway through to keep it.
 */
enum class LiveTvRecordingSource {
    /** Started by hand from the player. */
    MANUAL,

    /** Scheduled from a guide listing. */
    PROGRAMME,

    /** Downloaded from the provider's archive rather than captured live. */
    CATCHUP,
}

/**
 * One recording.
 *
 * [fileId] is the download-system item id the bytes live under, so recording
 * reuses the existing storage, retention and playback path rather than keeping a
 * second store of files.
 */
data class LiveTvRecording(
    val id: String,
    val channelId: String,
    val channelName: String,
    val channelLogoUrl: String? = null,
    val title: String,
    val subtitle: String? = null,
    val description: String? = null,
    val source: LiveTvRecordingSource = LiveTvRecordingSource.MANUAL,
    val status: LiveTvRecordingStatus = LiveTvRecordingStatus.RECORDING,
    val startedAtMillis: Long,
    /** When capture should stop. Zero for an open-ended manual recording. */
    val stopAtMillis: Long = 0L,
    val endedAtMillis: Long? = null,
    val sizeBytes: Long = 0L,
    /** Plain-words reason for a partial or failed recording. */
    val problem: String? = null,
    /** The download item holding the bytes, once there is one. */
    val fileId: String? = null,
    /** Private transfer filename used to recover or delete an interrupted capture. */
    val captureFileName: String? = null,
    /** Source as it was when scheduled, so a refresh or profile switch cannot redirect it. */
    val channelSnapshot: ChannelSnapshot? = null,
    /** Guide times, kept so a scheduled recording can be matched to its programme. */
    val programmeStartMillis: Long = 0L,
    val programmeEndMillis: Long = 0L,
    val repeatRuleId: String? = null,
    val seriesRuleId: String? = null,
    val seriesEpisodeKey: String? = null,
) {
    /** Whether the user can play what was captured. */
    val isPlayable: Boolean
        get() = fileId != null && sizeBytes > 0L &&
            (status == LiveTvRecordingStatus.DONE || status == LiveTvRecordingStatus.PARTIAL ||
                (status == LiveTvRecordingStatus.RECORDING && captureFileName?.startsWith("hls-") == true))

    val isInProgress: Boolean
        get() = status == LiveTvRecordingStatus.RECORDING || status == LiveTvRecordingStatus.SCHEDULED
}

internal const val LIVE_TV_RECORDING_INTERRUPTED = "Recording was interrupted"

/** Only an interrupted fixed-window recording resumes automatically; manual captures stay sealed. */
internal fun LiveTvRecording.canResumeAfterInterruption(nowMillis: Long): Boolean =
    status.isTerminal && problem == LIVE_TV_RECORDING_INTERRUPTED && channelSnapshot != null &&
        nowMillis >= startedAtMillis && stopAtMillis > nowMillis

/**
 * How much padding to add around a scheduled recording.
 *
 * Broadcasters routinely overrun by a minute or two, and a recording that cuts off
 * the last scene is worse than one with a spare minute at the front.
 */
internal const val LiveTvRecordingPaddingMillis = 2 * 60_000L

/** Minimum recording worth keeping; below this the file is treated as failed. */
internal const val LiveTvMinimumRecordingBytes = 1024L

/** A stable id for the recording of one programme on one channel. */
internal fun liveTvRecordingId(channelId: String, startMillis: Long): String =
    "rec-$channelId-$startMillis"

internal fun liveTvArchiveRecordingId(channelId: String, startMillis: Long): String =
    "archive-${liveTvRecordingId(channelId, startMillis)}"

internal fun planLiveTvArchiveRecording(
    channel: LiveTvChannel,
    programme: LiveTvEpgProgram,
    sourceUrl: String,
    nowMillis: Long,
): LiveTvRecording? {
    if (programme.endMillis > nowMillis || programme.endMillis <= programme.startMillis || sourceUrl.isBlank()) return null
    val archiveChannel = channel.copy(streamUrl = sourceUrl, stalkerCommand = null, streamType = null)
    val duration = programme.endMillis - programme.startMillis
    // A misconfigured archive may never terminate. Give it time to download but do
    // not capture another part of the broadcast indefinitely.
    val deadline = nowMillis + (duration + 120_000).coerceIn(300_000L, 12 * 3_600_000L)
    return planLiveTvRecording(channel, programme, nowMillis).copy(
        id = liveTvArchiveRecordingId(channel.id, programme.startMillis),
        source = LiveTvRecordingSource.CATCHUP,
        channelSnapshot = ChannelSnapshot.of(archiveChannel),
        startedAtMillis = nowMillis,
        stopAtMillis = deadline,
    )
}

/** Builds the scheduled recording for a guide programme. */
internal fun planLiveTvRecording(
    channel: LiveTvChannel,
    program: LiveTvEpgProgram,
    nowMillis: Long,
): LiveTvRecording {
    val start = (program.startMillis - LiveTvRecordingPaddingMillis).coerceAtLeast(nowMillis)
    return LiveTvRecording(
        id = liveTvRecordingId(channel.id, program.startMillis),
        channelId = channel.id,
        channelName = channel.name,
        channelLogoUrl = channel.logoUrl,
        channelSnapshot = ChannelSnapshot.of(channel),
        title = program.title,
        subtitle = listOfNotNull(program.episode, program.subTitle).takeIf { it.isNotEmpty() }?.joinToString(" · "),
        description = program.description,
        source = LiveTvRecordingSource.PROGRAMME,
        // A programme that has already started is recorded from now, so the state
        // says "recording" rather than promising something that cannot happen.
        status = if (program.startMillis <= nowMillis) {
            LiveTvRecordingStatus.RECORDING
        } else {
            LiveTvRecordingStatus.SCHEDULED
        },
        startedAtMillis = start,
        stopAtMillis = program.endMillis + LiveTvRecordingPaddingMillis,
        programmeStartMillis = program.startMillis,
        programmeEndMillis = program.endMillis,
        seriesEpisodeKey = liveTvSeriesEpisodeId(program),
    )
}

/** A recording of whatever is on [channel] right now, with no fixed end. */
internal fun startManualLiveTvRecording(
    channel: LiveTvChannel,
    nowMillis: Long,
): LiveTvRecording = LiveTvRecording(
    id = "rec-manual-${channel.id}-$nowMillis",
    channelId = channel.id,
    channelName = channel.name,
    channelLogoUrl = channel.logoUrl,
    channelSnapshot = ChannelSnapshot.of(channel),
    title = channel.name,
    source = LiveTvRecordingSource.MANUAL,
    status = LiveTvRecordingStatus.RECORDING,
    startedAtMillis = nowMillis,
)

/** A viewer-chosen time window, without programme padding. */
internal fun planManualLiveTvRecording(
    channel: LiveTvChannel,
    title: String,
    startMillis: Long,
    stopMillis: Long,
    nowMillis: Long,
): LiveTvRecording? {
    if (startMillis < 0L || stopMillis <= startMillis || stopMillis <= nowMillis) return null
    return LiveTvRecording(
        id = "rec-manual-${channel.id}-$startMillis",
        channelId = channel.id,
        channelName = channel.name,
        channelLogoUrl = channel.logoUrl,
        channelSnapshot = ChannelSnapshot.of(channel),
        title = title.trim().ifBlank { channel.name },
        source = LiveTvRecordingSource.MANUAL,
        status = if (startMillis <= nowMillis) LiveTvRecordingStatus.RECORDING else LiveTvRecordingStatus.SCHEDULED,
        startedAtMillis = maxOf(startMillis, nowMillis),
        stopAtMillis = stopMillis,
    )
}

/** Which scheduled recordings should begin capturing at [nowMillis]. */
internal fun liveTvRecordingsToStart(
    recordings: List<LiveTvRecording>,
    nowMillis: Long,
): List<LiveTvRecording> = recordings.filter {
    it.status == LiveTvRecordingStatus.SCHEDULED && nowMillis >= it.startedAtMillis &&
        (it.stopAtMillis <= 0L || nowMillis < it.stopAtMillis)
}

/** A missed broadcast must not capture unrelated content after its scheduled end. */
internal fun liveTvRecordingsMissed(
    recordings: List<LiveTvRecording>,
    nowMillis: Long,
): List<LiveTvRecording> = recordings.filter {
    it.status == LiveTvRecordingStatus.SCHEDULED && it.stopAtMillis > 0L && nowMillis >= it.stopAtMillis
}

/** Which capturing recordings have reached their scheduled end. */
internal fun liveTvRecordingsToStop(
    recordings: List<LiveTvRecording>,
    nowMillis: Long,
): List<LiveTvRecording> = recordings.filter {
    it.status == LiveTvRecordingStatus.RECORDING &&
        it.stopAtMillis > 0L &&
        nowMillis >= it.stopAtMillis
}

/**
 * Settles a recording that stopped being captured.
 *
 * A capture that produced a usable file is kept even when it stopped early — the
 * viewer still wants the ninety minutes that did record. Only a capture with
 * nothing usable in it is failed.
 */
internal fun finishLiveTvRecording(
    recording: LiveTvRecording,
    endedAtMillis: Long,
    sizeBytes: Long,
    problem: String? = null,
): LiveTvRecording {
    val usable = sizeBytes >= LiveTvMinimumRecordingBytes
    val status = when {
        !usable -> LiveTvRecordingStatus.FAILED
        problem != null || endedAtMillis < recording.stopAtMillis && recording.stopAtMillis > 0L ->
            LiveTvRecordingStatus.PARTIAL
        else -> LiveTvRecordingStatus.DONE
    }
    return recording.copy(
        status = status,
        endedAtMillis = endedAtMillis,
        sizeBytes = sizeBytes,
        problem = problem,
    )
}

/** Whether a scheduled recording is far enough in the past to drop entirely. */
internal fun isStaleLiveTvRecording(recording: LiveTvRecording, nowMillis: Long): Boolean =
    recording.status == LiveTvRecordingStatus.SCHEDULED &&
        recording.stopAtMillis > 0L &&
        nowMillis > recording.stopAtMillis + 24 * 60 * 60_000L

/** Adds a recording, replacing one with the same id so re-scheduling is idempotent. */
internal fun upsertLiveTvRecording(
    recordings: List<LiveTvRecording>,
    recording: LiveTvRecording,
): List<LiveTvRecording> = recordings.filterNot { it.id == recording.id } + recording

/** True when the programme already has a recording scheduled or finished. */
internal fun hasLiveTvRecording(
    recordings: List<LiveTvRecording>,
    channelId: String,
    program: LiveTvEpgProgram,
): Boolean = recordings.any { it.id == liveTvRecordingId(channelId, program.startMillis) }
