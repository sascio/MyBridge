package com.nuvio.app.features.livetv.recording

import com.nuvio.app.features.downloads.DownloadItem
import com.nuvio.app.features.downloads.DownloadStatus
import com.nuvio.app.features.downloads.DownloadsPlatformDownloader
import com.nuvio.app.features.downloads.DownloadPlatformRequest
import com.nuvio.app.features.downloads.DownloadsTaskHandle
import com.nuvio.app.features.livetv.LiveTvChannel
import com.nuvio.app.features.livetv.LiveTvEpgProgram
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/**
 * Captures Live TV streams to disk.
 *
 * Capture reuses the app's download transfer rather than opening a second HTTP
 * path: the transfer already handles headers, redirects, resume, partial-file
 * cleanup and both platforms' storage, and a recording is an HTTP response being
 * written to a file. What recording adds is the Live TV vocabulary — channels,
 * programmes, scheduled starts and stops — and the rules for what counts as a
 * usable capture.
 *
 * The limitation this implies, stated plainly: capture runs until the provider
 * ends the response or the user stops it. A live stream that runs indefinitely
 * cannot complete on its own, so a scheduled recording stops by cancelling at its
 * planned end and keeps what was written, which is why the model has a PARTIAL
 * status rather than treating an early stop as a failure.
 */
@OptIn(ExperimentalTime::class)
object LiveTvRecorder {
    private val _recordings = MutableStateFlow<List<LiveTvRecording>>(emptyList())
    val recordings: StateFlow<List<LiveTvRecording>> = _recordings.asStateFlow()

    private val handles = mutableMapOf<String, DownloadsTaskHandle>()
    private var sequence = 0

    fun restore(saved: List<LiveTvRecording>) {
        // A capture cannot survive the process, so anything that was mid-record
        // when the app closed is settled as partial rather than left spinning.
        _recordings.value = saved.map { recording ->
            if (recording.status == LiveTvRecordingStatus.RECORDING) {
                finishLiveTvRecording(
                    recording = recording,
                    endedAtMillis = recording.endedAtMillis ?: Clock.System.now().toEpochMilliseconds(),
                    sizeBytes = recording.sizeBytes,
                    problem = null,
                )
            } else {
                recording
            }
        }
    }

    /** Schedules a recording of [program], or returns null if there is nothing to record. */
    fun schedule(channel: LiveTvChannel, program: LiveTvEpgProgram): LiveTvRecording? {
        val now = Clock.System.now().toEpochMilliseconds()
        if (program.endMillis <= now) return null
        val planned = planLiveTvRecording(channel, program, now)
        _recordings.value = upsertLiveTvRecording(_recordings.value, planned)
        if (planned.status == LiveTvRecordingStatus.RECORDING) {
            beginCapture(planned, channel)
        }
        return planned
    }

    /** Starts recording whatever [channel] is showing now. */
    fun startManual(channel: LiveTvChannel): LiveTvRecording {
        val now = Clock.System.now().toEpochMilliseconds()
        val recording = startManualLiveTvRecording(channel, now)
        _recordings.value = upsertLiveTvRecording(_recordings.value, recording)
        beginCapture(recording, channel)
        return recording
    }

    /** Stops a running capture, keeping what was written. */
    fun stop(recordingId: String) {
        val recording = _recordings.value.firstOrNull { it.id == recordingId } ?: return
        if (!recording.isInProgress) return
        handles.remove(recordingId)?.cancel()
        // The transfer is paused rather than deleted, so the bytes written so far
        // stay on disk and the recording is settled as partial.
        val now = Clock.System.now().toEpochMilliseconds()
        update(recordingId) { current ->
            finishLiveTvRecording(
                recording = current,
                endedAtMillis = now,
                sizeBytes = current.sizeBytes,
                problem = null,
            )
        }
    }

    fun remove(recordingId: String) {
        handles.remove(recordingId)?.cancel()
        _recordings.value = _recordings.value.filterNot { it.id == recordingId }
    }

    /** Starts any scheduled recording that has come due. Call on a timer. */
    fun tick(nowMillis: Long = Clock.System.now().toEpochMilliseconds()) {
        val due = liveTvRecordingsToStart(_recordings.value, nowMillis)
        due.forEach { recording ->
            val channel = LiveTvRecordingChannels.find(recording.channelId)
            if (channel == null) {
                update(recording.id) {
                    finishLiveTvRecording(it, nowMillis, 0L, "Channel is no longer in the playlist")
                }
            } else {
                update(recording.id) { it.copy(status = LiveTvRecordingStatus.RECORDING) }
                beginCapture(recording, channel)
            }
        }

        liveTvRecordingsToStop(_recordings.value, nowMillis).forEach { recording ->
            handles.remove(recording.id)?.cancel()
            update(recording.id) {
                finishLiveTvRecording(it, nowMillis, it.sizeBytes)
            }
        }

        _recordings.value = _recordings.value.filterNot { isStaleLiveTvRecording(it, nowMillis) }
    }

    private fun beginCapture(recording: LiveTvRecording, channel: LiveTvChannel) {
        if (handles.containsKey(recording.id)) return
        sequence += 1
        val item = DownloadItem(
            id = recording.id,
            contentType = "live",
            parentMetaId = channel.id,
            parentMetaType = "live",
            videoId = channel.id,
            title = recording.title,
            logo = channel.logoUrl,
            streamTitle = recording.title,
            streamSubtitle = recording.channelName,
            providerName = "Live TV",
            providerAddonId = "live-tv",
            sourceUrl = channel.streamUrl,
            sourceHeaders = channel.headers,
            // A distinct name per capture keeps re-recording the same programme
            // from colliding with the earlier file.
            fileName = "${recording.id}-$sequence.mp4",
            status = DownloadStatus.Downloading,
            downloadedBytes = 0L,
            totalBytes = null,
            errorMessage = null,
            createdAtEpochMs = Clock.System.now().toEpochMilliseconds(),
            updatedAtEpochMs = Clock.System.now().toEpochMilliseconds(),
        )
        val handle = DownloadsPlatformDownloader.start(
            request = DownloadPlatformRequest(item),
            onProgress = { downloadedBytes, _ ->
                update(recording.id) { it.copy(sizeBytes = downloadedBytes) }
            },
            onSuccess = { localFileUri, totalBytes ->
                handles.remove(recording.id)
                update(recording.id) { current ->
                    finishLiveTvRecording(
                        recording = current.copy(fileId = localFileUri),
                        endedAtMillis = Clock.System.now().toEpochMilliseconds(),
                        sizeBytes = totalBytes ?: current.sizeBytes,
                    )
                }
            },
            onFailure = { message ->
                handles.remove(recording.id)
                update(recording.id) { current ->
                    finishLiveTvRecording(
                        recording = current,
                        endedAtMillis = Clock.System.now().toEpochMilliseconds(),
                        sizeBytes = current.sizeBytes,
                        problem = message,
                    )
                }
            },
            onPaused = {
                handles.remove(recording.id)
                update(recording.id) { current ->
                    finishLiveTvRecording(
                        recording = current,
                        endedAtMillis = Clock.System.now().toEpochMilliseconds(),
                        sizeBytes = current.sizeBytes,
                    )
                }
            },
        )
        handles[recording.id] = handle
    }

    private fun update(recordingId: String, transform: (LiveTvRecording) -> LiveTvRecording) {
        _recordings.value = _recordings.value.map {
            if (it.id == recordingId) transform(it) else it
        }
    }
}

/**
 * Looks channels up for scheduled recordings.
 *
 * Set once by the Live TV repository, so the recorder does not depend on the
 * repository directly — that would make a cycle, since the repository drives the
 * guide the recorder is scheduled from.
 */
object LiveTvRecordingChannels {
    private var lookup: (String) -> com.nuvio.app.features.livetv.LiveTvChannel? = { null }

    fun install(resolver: (String) -> com.nuvio.app.features.livetv.LiveTvChannel?) {
        lookup = resolver
    }

    internal fun find(channelId: String): com.nuvio.app.features.livetv.LiveTvChannel? =
        lookup(channelId)
}
