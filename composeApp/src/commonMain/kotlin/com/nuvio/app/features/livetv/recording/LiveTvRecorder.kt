package com.nuvio.app.features.livetv.recording

import com.nuvio.app.features.downloads.DownloadItem
import com.nuvio.app.features.downloads.DownloadStatus
import com.nuvio.app.features.downloads.DownloadsPlatformDownloader
import com.nuvio.app.features.downloads.DownloadPlatformRequest
import com.nuvio.app.features.downloads.DownloadsTaskHandle
import com.nuvio.app.features.livetv.LiveTvChannel
import com.nuvio.app.features.livetv.LiveTvEpgProgram
import com.nuvio.app.features.livetv.LiveTvStorage
import com.nuvio.app.features.livetv.LiveTvRepository
import com.nuvio.app.features.livetv.buildLiveTvCatchupUrl
import com.nuvio.app.features.livetv.addon.isAddonChannel
import com.nuvio.app.features.profiles.MAX_PROFILES
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.datetime.TimeZone
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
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
@Serializable
private data class LiveTvRecordingPayload(
    val id: String,
    val channelId: String,
    val channelName: String,
    val channelLogoUrl: String? = null,
    val title: String,
    val subtitle: String? = null,
    val description: String? = null,
    val source: String = LiveTvRecordingSource.MANUAL.name,
    val status: String = LiveTvRecordingStatus.RECORDING.name,
    val startedAtMillis: Long,
    val stopAtMillis: Long = 0L,
    val endedAtMillis: Long? = null,
    val sizeBytes: Long = 0L,
    val problem: String? = null,
    val fileId: String? = null,
    val captureFileName: String? = null,
    val channelSnapshot: ChannelSnapshot? = null,
    val programmeStartMillis: Long = 0L,
    val programmeEndMillis: Long = 0L,
    val repeatRuleId: String? = null,
    val seriesRuleId: String? = null,
    val seriesEpisodeKey: String? = null,
)

@Serializable
private data class LiveTvRecordingsPayload(
    val recordings: List<LiveTvRecordingPayload> = emptyList(),
    val repeatRules: List<RepeatRule> = emptyList(),
    val seriesRules: List<SeriesRule> = emptyList(),
)

private fun LiveTvRecording.toPayload() = LiveTvRecordingPayload(
    id = id,
    channelId = channelId,
    channelName = channelName,
    channelLogoUrl = channelLogoUrl,
    title = title,
    subtitle = subtitle,
    description = description,
    source = source.name,
    status = status.name,
    startedAtMillis = startedAtMillis,
    stopAtMillis = stopAtMillis,
    endedAtMillis = endedAtMillis,
    sizeBytes = sizeBytes,
    problem = problem,
    fileId = fileId,
    captureFileName = captureFileName,
    channelSnapshot = channelSnapshot,
    programmeStartMillis = programmeStartMillis,
    programmeEndMillis = programmeEndMillis,
    repeatRuleId = repeatRuleId,
    seriesRuleId = seriesRuleId,
    seriesEpisodeKey = seriesEpisodeKey,
)

private fun LiveTvRecordingPayload.toRecording() = LiveTvRecording(
    id = id,
    channelId = channelId,
    channelName = channelName,
    channelLogoUrl = channelLogoUrl,
    title = title,
    subtitle = subtitle,
    description = description,
    // An unknown enum name from a newer build must not lose the recording.
    source = LiveTvRecordingSource.entries.firstOrNull { it.name == source } ?: LiveTvRecordingSource.MANUAL,
    status = LiveTvRecordingStatus.entries.firstOrNull { it.name == status } ?: LiveTvRecordingStatus.FAILED,
    startedAtMillis = startedAtMillis,
    stopAtMillis = stopAtMillis,
    endedAtMillis = endedAtMillis,
    sizeBytes = sizeBytes,
    problem = problem,
    fileId = fileId,
    captureFileName = captureFileName,
    channelSnapshot = channelSnapshot,
    programmeStartMillis = programmeStartMillis,
    programmeEndMillis = programmeEndMillis,
    repeatRuleId = repeatRuleId,
    seriesRuleId = seriesRuleId,
    seriesEpisodeKey = seriesEpisodeKey,
)

@OptIn(ExperimentalTime::class)
object LiveTvRecorder {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _recordings = MutableStateFlow<List<LiveTvRecording>>(emptyList())
    val recordings: StateFlow<List<LiveTvRecording>> = _recordings.asStateFlow()
    private val _repeatRules = MutableStateFlow<List<RepeatRule>>(emptyList())
    val repeatRules: StateFlow<List<RepeatRule>> = _repeatRules.asStateFlow()
    private val _seriesRules = MutableStateFlow<List<SeriesRule>>(emptyList())
    val seriesRules: StateFlow<List<SeriesRule>> = _seriesRules.asStateFlow()

    // All mutable recorder state is confined to the main dispatcher. A capture belongs
    // to the profile that started it, even if a different profile is now on screen.
    private val callbackScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val recordingsByProfile = mutableMapOf<Int, List<LiveTvRecording>>()
    private val repeatsByProfile = mutableMapOf<Int, List<RepeatRule>>()
    private val seriesByProfile = mutableMapOf<Int, List<SeriesRule>>()
    private data class CaptureKey(val profileId: Int, val recordingId: String)
    private data class Capture(val token: Long, val handle: DownloadsTaskHandle)
    private val handles = mutableMapOf<CaptureKey, Capture>()
    private val preparations = mutableMapOf<CaptureKey, Job>()
    private val hlsJobs = mutableMapOf<CaptureKey, Job>()
    private val settling = mutableSetOf<CaptureKey>()
    private var sequence = 0L
    private var activeProfile: Int? = null

    /** Load an owner's recordings without changing the currently visible profile. */
    private fun loadProfile(profileId: Int) {
        if (profileId !in recordingsByProfile) {
            // Transfers in this process are kept in recordingsByProfile. Entries loaded
            // from disk have no attached observer and cannot safely be assumed to run.
            val payload = decodeRecordings(LiveTvStorage.loadRecordingsBlob(profileId))
            repeatsByProfile[profileId] = payload.repeatRules
            seriesByProfile[profileId] = payload.seriesRules
            val restored = payload.recordings.map { it.toRecording() }.map { recording ->
                if (recording.status == LiveTvRecordingStatus.RECORDING) {
                    if (recording.captureFileName?.startsWith("hls-") == true) {
                        LiveTvHlsStorage.seal(recording.captureFileName)
                    } else {
                        recording.captureFileName?.let(DownloadsPlatformDownloader::pausePartialFile)
                    }
                    val partial = recording.captureFileName?.let(::resolveCaptureUri)
                    val hlsBundle = recording.captureFileName?.takeIf { it.startsWith("hls-") }
                    val bytes = when {
                        hlsBundle == null -> recording.sizeBytes
                        partial == null -> 0L
                        else -> maxOf(recording.sizeBytes, LiveTvHlsStorage.size(hlsBundle))
                    }
                    finishLiveTvRecording(
                        recording = recording.copy(fileId = if (hlsBundle != null) partial else partial ?: recording.fileId),
                        endedAtMillis = recording.endedAtMillis ?: Clock.System.now().toEpochMilliseconds(),
                        sizeBytes = bytes,
                        problem = LIVE_TV_RECORDING_INTERRUPTED,
                    )
                } else recording
            }
            recordingsByProfile[profileId] = restored
            persist(profileId)
        }
    }

    internal data class Wakeup(val profile: Int, val id: String, val start: Long)

    /** Rebuild platform work from the persisted schedules, including profiles not on screen. */
    internal fun restoreWakeups(nowMillis: Long): List<Wakeup> = buildList {
        for (profile in 1..MAX_PROFILES) {
            if (profile !in recordingsByProfile && LiveTvStorage.loadRecordingsBlob(profile).isNullOrBlank()) continue
            loadProfile(profile)
            repeatsByProfile.getValue(profile).forEach { rule ->
                val pending = recordingsByProfile.getValue(profile).any { it.repeatRuleId == rule.id && it.isInProgress }
                if (!pending) queueRepeat(profile, rule, nowMillis, enqueue = false)
            }
            recordingsByProfile.getValue(profile).forEach { recording ->
                if (recording.isInProgress || recording.canResumeAfterInterruption(nowMillis)) {
                    add(Wakeup(profile, recording.id, recording.startedAtMillis))
                }
            }
        }
    }

    /** Switch the visible list without interrupting transfers owned by other profiles. */
    fun ensureLoaded() {
        val profileId = ProfileRepository.activeProfileId
        loadProfile(profileId)
        activeProfile = profileId
        _recordings.value = recordingsByProfile.getValue(profileId)
        _repeatRules.value = repeatsByProfile.getValue(profileId)
        _seriesRules.value = seriesByProfile.getValue(profileId)
    }

    fun onProfileChanged() {
        if (activeProfile != null) ensureLoaded()
    }

    /** Schedules a recording of [program], or returns null if there is nothing to record. */
    fun schedule(channel: LiveTvChannel, program: LiveTvEpgProgram): LiveTvRecording? {
        ensureLoaded()
        val now = Clock.System.now().toEpochMilliseconds()
        if (program.endMillis <= now) return null
        val profileId = checkNotNull(activeProfile)
        val planned = planLiveTvRecording(channel, program, now)
        // Do not start a duplicate transfer for a programme already being captured.
        val existing = recordingsByProfile.getValue(profileId).firstOrNull { it.id == planned.id }
        if (existing?.let { it.isInProgress || it.isPlayable } == true) return existing
        replace(profileId, upsertLiveTvRecording(recordingsByProfile.getValue(profileId), planned))
        if (planned.status == LiveTvRecordingStatus.RECORDING) beginCapture(profileId, planned, channel)
        LiveTvRecordingWakeups.schedule(profileId, planned.id, planned.startedAtMillis)
        return planned
    }

    /** Save a completed broadcast from the same provider archive used by Replay. */
    fun saveArchive(channel: LiveTvChannel, programme: LiveTvEpgProgram): LiveTvRecording? {
        ensureLoaded()
        val now = Clock.System.now().toEpochMilliseconds()
        val source = buildLiveTvCatchupUrl(channel, programme, now) ?: return null
        val planned = planLiveTvArchiveRecording(channel, programme, source, now) ?: return null
        val owner = checkNotNull(activeProfile)
        val entries = recordingsByProfile.getValue(owner)
        val existing = entries.firstOrNull { it.id == planned.id }
        if (existing != null && (existing.isInProgress || existing.isPlayable)) return existing
        replace(owner, upsertLiveTvRecording(entries, planned))
        beginCapture(owner, planned, checkNotNull(planned.channelSnapshot).toChannel())
        LiveTvRecordingWakeups.schedule(owner, planned.id, planned.startedAtMillis)
        return planned
    }

    /** Starts recording whatever [channel] is showing now. */
    fun startManual(channel: LiveTvChannel): LiveTvRecording {
        ensureLoaded()
        val profileId = checkNotNull(activeProfile)
        val recording = startManualLiveTvRecording(channel, Clock.System.now().toEpochMilliseconds())
        replace(profileId, upsertLiveTvRecording(recordingsByProfile.getValue(profileId), recording))
        beginCapture(profileId, recording, channel)
        LiveTvRecordingWakeups.schedule(profileId, recording.id, recording.startedAtMillis)
        return recording
    }

    /** Schedule a channel without requiring guide listings. Times are the viewer's exact window. */
    fun scheduleManual(channel: LiveTvChannel, title: String, startMillis: Long, stopMillis: Long): LiveTvRecording? {
        ensureLoaded()
        val now = Clock.System.now().toEpochMilliseconds()
        val planned = planManualLiveTvRecording(channel, title, startMillis, stopMillis, now) ?: return null
        val owner = checkNotNull(activeProfile)
        val existing = recordingsByProfile.getValue(owner).firstOrNull { it.id == planned.id }
        if (existing != null) return existing
        replace(owner, upsertLiveTvRecording(recordingsByProfile.getValue(owner), planned))
        if (planned.status == LiveTvRecordingStatus.RECORDING) beginCapture(owner, planned, channel)
        LiveTvRecordingWakeups.schedule(owner, planned.id, planned.startedAtMillis)
        return planned
    }

    @OptIn(ExperimentalUuidApi::class)
    fun scheduleSeries(channel: LiveTvChannel, program: LiveTvEpgProgram, newOnly: Boolean, keepLast: Int) {
        ensureLoaded()
        val owner = checkNotNull(activeProfile)
        val title = com.nuvio.app.features.livetv.liveTvTitleMarks(program.title).title
        val rule = SeriesRule("series-${Uuid.random()}", ChannelSnapshot.of(channel), title,
            newOnly = newOnly, keepLast = keepLast.coerceIn(0, 100))
        val existing = seriesByProfile.getValue(owner)
        val old = existing.firstOrNull { it.channel.key == channel.id && it.norm == rule.norm }
        if (old == null) replaceSeries(owner, existing + rule)
        else replaceSeries(owner, existing.map { if (it.id == old.id) it.copy(newOnly = newOnly, keepLast = rule.keepLast) else it })
        val guide = LiveTvRepository.uiState.value.epgPrograms.toMutableMap()
        guide[channel.id] = guide[channel.id].orEmpty() + program
        syncSeries(guide)
    }

    fun syncSeries(programs: Map<String, List<LiveTvEpgProgram>>) {
        if (programs.isEmpty()) return
        ensureLoaded()
        val owner = checkNotNull(activeProfile)
        val now = Clock.System.now().toEpochMilliseconds()
        val entries = recordingsByProfile.getValue(owner).toMutableList()
        val planned = mutableListOf<LiveTvRecording>()
        for (rule in seriesByProfile.getValue(owner)) {
            val channel = rule.channel.toChannel()
            liveTvSeriesAirings(rule, programs[channel.id].orEmpty(), entries, now).forEach { program ->
                val item = planLiveTvRecording(channel, program, now).copy(seriesRuleId = rule.id)
                entries += item
                planned += item
            }
        }
        if (planned.isEmpty()) return
        replace(owner, entries)
        planned.forEach { item ->
            if (item.status == LiveTvRecordingStatus.RECORDING) beginCapture(owner, item, checkNotNull(item.channelSnapshot).toChannel())
            LiveTvRecordingWakeups.schedule(owner, item.id, item.startedAtMillis)
        }
    }

    fun removeSeries(ruleId: String) {
        ensureLoaded()
        val owner = checkNotNull(activeProfile)
        replaceSeries(owner, seriesByProfile.getValue(owner).filterNot { it.id == ruleId })
        recordingsByProfile.getValue(owner)
            .filter { it.seriesRuleId == ruleId && it.status == LiveTvRecordingStatus.SCHEDULED }
            .forEach { remove(it.id) }
    }

    private fun replaceSeries(owner: Int, rules: List<SeriesRule>) {
        seriesByProfile[owner] = rules
        if (activeProfile == owner) _seriesRules.value = rules
        persist(owner)
    }

    @OptIn(ExperimentalUuidApi::class)
    fun scheduleRepeat(channel: LiveTvChannel, title: String, minuteOfDay: Int, lengthMin: Int, days: Set<Int>): Boolean {
        ensureLoaded()
        val owner = checkNotNull(activeProfile)
        val now = Clock.System.now().toEpochMilliseconds()
        val rule = RepeatRule("repeat-${Uuid.random()}", ChannelSnapshot.of(channel),
            title.trim().ifBlank { channel.name }, minuteOfDay, lengthMin, days.filter { it in 1..7 }.toSet())
        if (nextLiveTvRepeatStart(rule, now, TimeZone.currentSystemDefault()) == null) return false
        val rules = repeatsByProfile.getValue(owner)
        if (rules.any { it.channel.key == channel.id && it.minuteOfDay == minuteOfDay &&
                it.lengthMin == lengthMin && it.days == rule.days }) return true
        replaceRepeats(owner, rules + rule)
        queueRepeat(owner, rule, now)
        return true
    }

    fun removeRepeat(ruleId: String) {
        ensureLoaded()
        val owner = checkNotNull(activeProfile)
        replaceRepeats(owner, repeatsByProfile.getValue(owner).filterNot { it.id == ruleId })
        recordingsByProfile.getValue(owner)
            .filter { it.repeatRuleId == ruleId && it.status == LiveTvRecordingStatus.SCHEDULED }
            .forEach { remove(it.id) }
    }

    private fun replaceRepeats(owner: Int, rules: List<RepeatRule>) {
        repeatsByProfile[owner] = rules
        if (activeProfile == owner) _repeatRules.value = rules
        persist(owner)
    }

    private fun queueRepeat(owner: Int, rule: RepeatRule, now: Long, enqueue: Boolean = true) {
        val entries = recordingsByProfile.getValue(owner)
        if (entries.any { it.repeatRuleId == rule.id && it.status == LiveTvRecordingStatus.SCHEDULED && it.startedAtMillis > now }) return
        val start = nextLiveTvRepeatStart(rule, now, TimeZone.currentSystemDefault()) ?: return
        val planned = planManualLiveTvRecording(rule.channel.toChannel(), rule.title, start, start + rule.lengthMin * 60_000L, now)
            ?.copy(id = "${rule.id}-$start", repeatRuleId = rule.id) ?: return
        if (entries.any { it.id == planned.id }) return
        replace(owner, upsertLiveTvRecording(entries, planned))
        if (enqueue) LiveTvRecordingWakeups.schedule(owner, planned.id, planned.startedAtMillis)
    }

    /** Stops a running capture. A scheduled recording is cancelled without starting it. */
    fun stop(recordingId: String) {
        ensureLoaded()
        val profileId = checkNotNull(activeProfile)
        if (recordingsByProfile.getValue(profileId).any { it.id == recordingId && it.status == LiveTvRecordingStatus.SCHEDULED }) {
            remove(recordingId)
        } else stop(profileId, recordingId, Clock.System.now().toEpochMilliseconds())
    }

    private fun stop(profileId: Int, recordingId: String, now: Long) {
        settleCapture(profileId, recordingId, now, problem = null, cancelWakeup = true)
    }

    /** Wait until HLS has sealed its playlist before exposing a final result. */
    private fun settleCapture(profileId: Int, recordingId: String, now: Long, problem: String?, cancelWakeup: Boolean) {
        val recording = recordingsByProfile[profileId]?.firstOrNull { it.id == recordingId } ?: return
        if (!recording.isInProgress) return
        val key = CaptureKey(profileId, recordingId)
        if (!settling.add(key)) return
        if (cancelWakeup) LiveTvRecordingWakeups.cancel(profileId, recordingId)
        preparations.remove(key)?.cancel()
        handles.remove(key)?.handle?.cancel()
        val job = hlsJobs[key]
        val expectedBundle = recording.captureFileName
        fun finish() {
            update(profileId, recordingId) { current ->
                if (!current.isInProgress || current.captureFileName != expectedBundle) return@update current
                val partial = current.captureFileName?.let(::resolveCaptureUri)
                val bundle = current.captureFileName?.takeIf { it.startsWith("hls-") }
                val bytes = when {
                    bundle == null -> current.sizeBytes
                    partial == null -> 0L // Segments alone are not a playable HLS recording.
                    else -> maxOf(current.sizeBytes, LiveTvHlsStorage.size(bundle))
                }
                finishLiveTvRecording(current.copy(fileId = if (bundle != null) partial else partial ?: current.fileId), now, bytes, problem ?: current.problem)
            }
        }
        if (job != null && expectedBundle?.startsWith("hls-") == true) {
            callbackScope.launch {
                try { job.join(); finish() } finally { settling.remove(key) }
            }
        } else {
            try { finish() } finally { settling.remove(key) }
        }
    }

    fun remove(recordingId: String) {
        ensureLoaded()
        val profileId = checkNotNull(activeProfile)
        val key = CaptureKey(profileId, recordingId)
        val hlsJob = hlsJobs[key]
        LiveTvRecordingWakeups.cancel(profileId, recordingId)
        preparations.remove(key)?.cancel()
        handles.remove(key)?.handle?.cancel()
        val old = recordingsByProfile.getValue(profileId)
        val removed = old.firstOrNull { it.id == recordingId } ?: return
        replace(profileId, old.filterNot { it.id == recordingId })
        if (removed.status == LiveTvRecordingStatus.SCHEDULED) {
            val series = seriesByProfile.getValue(profileId)
            if (removed.seriesRuleId != null && series.any { it.id == removed.seriesRuleId }) {
                replaceSeries(profileId, series.map { rule ->
                    if (rule.id != removed.seriesRuleId) rule
                    else rule.copy(skippedStarts = rule.skippedStarts + removed.programmeStartMillis)
                })
            }
            val rule = repeatsByProfile.getValue(profileId).firstOrNull { it.id == removed.repeatRuleId }
            if (rule != null) {
                val now = Clock.System.now().toEpochMilliseconds()
                val updated = rule.copy(skipped = (rule.skipped.filter { it > now } + removed.startedAtMillis).distinct())
                replaceRepeats(profileId, repeatsByProfile.getValue(profileId).map { if (it.id == updated.id) updated else it })
                queueRepeat(profileId, updated, now)
            }
        }
        if (removed.captureFileName?.startsWith("hls-") == true) {
            val bundle = removed.captureFileName
            LiveTvHlsStorage.remove(bundle)
            // A write already executing at cancellation may finish after the first delete.
            // Delete again after the capture exits so removed files cannot reappear.
            hlsJob?.invokeOnCompletion { LiveTvHlsStorage.remove(bundle) }
        } else {
            removed.fileId?.let { DownloadsPlatformDownloader.removeFile(it) }
            removed.captureFileName?.let { DownloadsPlatformDownloader.removePartialFile(it) }
        }
    }

    /** Starts due captures for the active profile and stops elapsed captures for all profiles. */
    fun tick(nowMillis: Long = Clock.System.now().toEpochMilliseconds()) {
        ensureLoaded()
        val profileId = checkNotNull(activeProfile)
        liveTvRecordingsMissed(recordingsByProfile.getValue(profileId), nowMillis).forEach { recording ->
            update(profileId, recording.id) {
                finishLiveTvRecording(it, nowMillis, 0L, "Scheduled time passed while recording was unavailable")
            }
        }
        liveTvRecordingsToStart(recordingsByProfile.getValue(profileId), nowMillis).forEach { recording ->
            // A scheduled programme belongs to the source that was selected when
            // it was created, not a later playlist entry reusing the same ID.
            val channel = recording.channelSnapshot?.toChannel() ?: LiveTvRecordingChannels.find(recording.channelId)
            // Older schedules may lack a snapshot; catalogs load asynchronously.
            // Keep the schedule pending until the source appears or its window ends.
            if (channel != null) {
                update(profileId, recording.id) { it.copy(status = LiveTvRecordingStatus.RECORDING) }
                beginCapture(profileId, recording, channel)
            }
        }
        recordingsByProfile.getValue(profileId).filter { it.canResumeAfterInterruption(nowMillis) }.forEach { interrupted ->
            startScheduledFromBackground(profileId, interrupted.id, nowMillis)
        }
        repeatsByProfile.getValue(profileId).forEach { queueRepeat(profileId, it, nowMillis) }
        recordingsByProfile.toMap().forEach { (owner, recordings) ->
            liveTvRecordingsToStop(recordings, nowMillis).forEach { stop(owner, it.id, nowMillis) }
        }
        val current = recordingsByProfile.getValue(profileId)
        val retained = current.filterNot { isStaleLiveTvRecording(it, nowMillis) }
        if (retained.size != current.size) replace(profileId, retained)
    }

    /** Invoked on the main dispatcher by the platform wakeup for one owning profile. */
    fun startScheduledFromBackground(profileId: Int, recordingId: String, nowMillis: Long): Boolean {
        loadProfile(profileId)
        var recording = recordingsByProfile[profileId]?.firstOrNull { it.id == recordingId } ?: return false
        if (nowMillis >= recording.startedAtMillis) {
            repeatsByProfile.getValue(profileId).firstOrNull { it.id == recording.repeatRuleId }
                ?.let { queueRepeat(profileId, it, nowMillis) }
        }
        if (recording.canResumeAfterInterruption(nowMillis)) {
            if (recording.source != LiveTvRecordingSource.CATCHUP && recording.channelSnapshot?.toChannel()?.requiresOriginalProfile() == true && ProfileRepository.activeProfileId != profileId) return false
            // Preserve the recovered file as its own playable part before making a new
            // capture; never append new segments to a bundle whose timeline was lost.
            val old = recordingsByProfile.getValue(profileId)
            val archive = recording.takeIf { it.isPlayable || (it.sizeBytes > 0 && it.captureFileName != null) }
                ?.copy(id = "${recording.id}-interrupted-$nowMillis", stopAtMillis = recording.endedAtMillis ?: nowMillis)
            recording = recording.copy(status = LiveTvRecordingStatus.SCHEDULED, endedAtMillis = null,
                sizeBytes = 0, problem = null, fileId = null, captureFileName = null)
            replace(profileId, old.filterNot { it.id == recordingId } + listOfNotNull(archive, recording))
        }
        if (recording.status == LiveTvRecordingStatus.RECORDING) return CaptureKey(profileId, recordingId) !in settling
        if (recording.status != LiveTvRecordingStatus.SCHEDULED || nowMillis < recording.startedAtMillis) return false
        if (recording.stopAtMillis > 0L && nowMillis >= recording.stopAtMillis) {
            update(profileId, recording.id) { finishLiveTvRecording(it, nowMillis, 0, "Scheduled time passed while recording was unavailable") }
            return false
        }
        val channel = recording.channelSnapshot?.toChannel()
            ?: if (profileId == ProfileRepository.activeProfileId) LiveTvRecordingChannels.find(recording.channelId) else null
        if (channel == null || (recording.source != LiveTvRecordingSource.CATCHUP && channel.requiresOriginalProfile() && ProfileRepository.activeProfileId != profileId)) {
            // The owner may reopen the app before the window ends, or an older saved
            // schedule may still be waiting for its catalogue. Do not discard it yet.
            return false
        }
        update(profileId, recording.id) { it.copy(status = LiveTvRecordingStatus.RECORDING) }
        beginCapture(profileId, recording, channel)
        return true
    }

    internal fun shouldRetryWakeup(recording: LiveTvRecording?, nowMillis: Long): Boolean = recording != null &&
        (recording.canResumeAfterInterruption(nowMillis) ||
            (recording.isInProgress && (recording.stopAtMillis <= 0 || recording.stopAtMillis > nowMillis)))

    fun backgroundRecording(profileId: Int, recordingId: String): LiveTvRecording? {
        loadProfile(profileId)
        return recordingsByProfile[profileId]?.firstOrNull { it.id == recordingId }
    }

    fun stopBackgroundRecording(profileId: Int, recordingId: String, nowMillis: Long) {
        loadProfile(profileId)
        stop(profileId, recordingId, nowMillis)
    }

    /** Settle a capture at OS expiration without cancelling its durable retry. */
    fun interruptBackgroundRecording(profileId: Int, recordingId: String, nowMillis: Long) {
        loadProfile(profileId)
        val current = recordingsByProfile[profileId]?.firstOrNull { it.id == recordingId } ?: return
        if (current.status != LiveTvRecordingStatus.RECORDING) return
        settleCapture(profileId, recordingId, nowMillis, LIVE_TV_RECORDING_INTERRUPTED, cancelWakeup = false)
    }

    private fun LiveTvChannel.requiresOriginalProfile() = isAddonChannel() || !stalkerCommand.isNullOrBlank()

    private fun beginCapture(profileId: Int, recording: LiveTvRecording, channel: LiveTvChannel) {
        val key = CaptureKey(profileId, recording.id)
        if (key in handles || key in preparations) return
        val job = callbackScope.launch(start = CoroutineStart.LAZY) {
            val self = currentCoroutineContext()[Job]
            try {
                // Add-on streams and portal commands are resolved only at tune-in;
                // recording their empty/expired catalogue URL cannot produce a video.
                val requiresProfile = recording.source != LiveTvRecordingSource.CATCHUP && channel.requiresOriginalProfile()
                val playable = if (requiresProfile) {
                    check(ProfileRepository.activeProfileId == profileId) { "This channel must be resolved in its original profile" }
                    LiveTvRepository.prepareForPlayback(channel)
                } else channel
                currentCoroutineContext().ensureActive()
                if (requiresProfile && ProfileRepository.activeProfileId != profileId) {
                    throw CancellationException("Profile changed while preparing recording")
                }
                if (recording.channelSnapshot?.licenseRequired == true || playable.drm != null) error("This channel requires a playback license that cannot be saved offline.")
                if (playable.streamUrl.isBlank()) error("No playable stream was returned for this channel")
                val hls = isHlsRecordingUrl(playable.streamUrl) ||
                    playable.streamType?.let { it.contains("hls", true) || it.contains("mpegurl", true) || it.contains("m3u8", true) } == true ||
                    probeLiveTvHls(playable.streamUrl, playable.headers)
                currentCoroutineContext().ensureActive()
                if (requiresProfile && ProfileRepository.activeProfileId != profileId) {
                    throw CancellationException("Profile changed while preparing recording")
                }
                beginPreparedCapture(profileId, recording, playable, hls)
            } catch (cancelled: CancellationException) {
                // An explicit Stop/Remove already removed the pending job. A profile
                // change instead settles the original owner's item without touching
                // whichever profile is currently on screen.
                if (preparations[key] === self) {
                    update(profileId, recording.id) { current ->
                        finishLiveTvRecording(current, Clock.System.now().toEpochMilliseconds(), current.sizeBytes, "Recording preparation was interrupted")
                    }
                }
                throw cancelled
            } catch (error: Exception) {
                update(profileId, recording.id) { current ->
                    finishLiveTvRecording(current, Clock.System.now().toEpochMilliseconds(), current.sizeBytes, error.message ?: "Could not prepare the channel")
                }
            } finally {
                if (preparations[key] === self) preparations.remove(key)
            }
        }
        preparations[key] = job
        job.start()
    }

    private fun beginPreparedCapture(profileId: Int, recording: LiveTvRecording, channel: LiveTvChannel, hls: Boolean) {
        val key = CaptureKey(profileId, recording.id)
        if (key in handles) return
        val token = ++sequence
        if (hls) {
            beginHlsCapture(key, token, profileId, recording, channel)
            return
        }
        val item = DownloadItem(
            // The download scheduler is shared between profiles. Its id and filename
            // must not collide when both profiles record the same channel and programme.
            id = "live-$profileId-${recording.id}",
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
            fileName = "live-$profileId-${recording.id.hashCode()}-${Clock.System.now().toEpochMilliseconds()}-$token.mp4",
            status = DownloadStatus.Downloading,
            downloadedBytes = 0L,
            totalBytes = null,
            errorMessage = null,
            createdAtEpochMs = Clock.System.now().toEpochMilliseconds(),
            updatedAtEpochMs = Clock.System.now().toEpochMilliseconds(),
        )
        // Save the destination before starting the transfer, so a process interruption
        // does not orphan bytes that the platform can expose as a partial recording.
        update(profileId, recording.id) { it.copy(captureFileName = item.fileName) }
        fun dispatch(block: () -> Unit) {
            callbackScope.launch {
                if (handles[key]?.token == token) block()
            }
        }
        val handle = try {
            DownloadsPlatformDownloader.start(
                request = DownloadPlatformRequest(item),
                onProgress = { bytes, _ -> dispatch {
                    update(profileId, recording.id) { it.copy(sizeBytes = bytes) }
                } },
                onSuccess = { uri, bytes -> dispatch {
                    handles.remove(key)
                    update(profileId, recording.id) { current ->
                        finishLiveTvRecording(current.copy(fileId = uri), Clock.System.now().toEpochMilliseconds(), bytes ?: current.sizeBytes)
                    }
                } },
                onFailure = { message -> dispatch {
                    handles.remove(key)
                    update(profileId, recording.id) { current ->
                        val partial = current.captureFileName?.let(::resolveCaptureUri)
                        finishLiveTvRecording(current.copy(fileId = partial ?: current.fileId), Clock.System.now().toEpochMilliseconds(), current.sizeBytes, message)
                    }
                } },
                onPaused = { dispatch {
                    handles.remove(key)
                    update(profileId, recording.id) { current ->
                        val partial = current.captureFileName?.let(::resolveCaptureUri)
                        finishLiveTvRecording(current.copy(fileId = partial ?: current.fileId), Clock.System.now().toEpochMilliseconds(), current.sizeBytes)
                    }
                } },
                onQueued = { },
            )
        } catch (error: Exception) {
            update(profileId, recording.id) { current ->
                finishLiveTvRecording(current, Clock.System.now().toEpochMilliseconds(), current.sizeBytes, error.message ?: "Recording could not start")
            }
            return
        }
        handles[key] = Capture(token, handle)
    }

    private fun beginHlsCapture(
        key: CaptureKey,
        token: Long,
        profileId: Int,
        recording: LiveTvRecording,
        channel: LiveTvChannel,
    ) {
        val bundle = "hls-$profileId-${recording.id.hashCode()}-${Clock.System.now().toEpochMilliseconds()}-$token"
        update(profileId, recording.id) { it.copy(captureFileName = bundle) }
        val job = callbackScope.launch(start = CoroutineStart.LAZY) {
            try {
                val gapProblem = "Some segments were missing from the live stream"
                val archiveDuration = (recording.programmeEndMillis - recording.programmeStartMillis)
                    .takeIf { recording.source == LiveTvRecordingSource.CATCHUP && it > 0 }
                    ?.let { it / 1_000.0 }
                val captured = LiveTvHlsCapture(bundle, channel.streamUrl, channel.headers, archiveDuration) { bytes, hasGaps ->
                    callbackScope.launch {
                        if (handles[key]?.token == token) update(profileId, recording.id) {
                            it.copy(sizeBytes = bytes, fileId = LiveTvHlsStorage.playlistUri(bundle) ?: it.fileId,
                                problem = if (hasGaps) gapProblem else it.problem)
                        }
                    }
                }.capture()
                if (handles[key]?.token == token) {
                    handles.remove(key)
                    update(profileId, recording.id) { current ->
                        val playlist = LiveTvHlsStorage.playlistUri(bundle)
                        val bytes = if (playlist == null) 0L else maxOf(current.sizeBytes, captured.bytes)
                        finishLiveTvRecording(current.copy(fileId = playlist), Clock.System.now().toEpochMilliseconds(),
                            bytes, if (captured.hasGaps) gapProblem else null)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (handles[key]?.token == token) {
                    handles.remove(key)
                    update(profileId, recording.id) { current ->
                        val playlist = LiveTvHlsStorage.playlistUri(bundle)
                        val bytes = if (playlist == null) 0L else maxOf(current.sizeBytes, LiveTvHlsStorage.size(bundle))
                        finishLiveTvRecording(current.copy(fileId = playlist),
                            Clock.System.now().toEpochMilliseconds(), bytes, error.message ?: "HLS recording failed")
                    }
                }
            }
        }
        handles[key] = Capture(token, object : DownloadsTaskHandle { override fun cancel() { job.cancel() } })
        hlsJobs[key] = job
        job.invokeOnCompletion { callbackScope.launch { if (hlsJobs[key] === job) hlsJobs.remove(key) } }
        job.start()
    }

    private fun resolveCaptureUri(name: String): String? = if (name.startsWith("hls-")) {
        LiveTvHlsStorage.playlistUri(name)
    } else DownloadsPlatformDownloader.resolvePartialFileUri(name)

    private fun isHlsRecordingUrl(url: String): Boolean =
        url.substringBefore('?').substringBefore('#').endsWith(".m3u8", ignoreCase = true) ||
            com.nuvio.app.features.livetv.LiveTvPlaylistLinks.asksForHls(url)

    private fun update(profileId: Int, recordingId: String, transform: (LiveTvRecording) -> LiveTvRecording) {
        val old = recordingsByProfile[profileId] ?: return
        if (old.none { it.id == recordingId }) return
        val before = old.first { it.id == recordingId }
        val updated = transform(before)
        val revised = old.map { if (it.id == recordingId) updated else it }
        val episode = updated.seriesEpisodeKey
        val series = seriesByProfile.getValue(profileId)
        val rule = series.firstOrNull { it.id == updated.seriesRuleId }
        if (!before.status.isTerminal && updated.status.isTerminal && updated.isPlayable && episode != null && rule != null) {
            replaceSeries(profileId, series.map { if (it.id == rule.id) it.copy(seen = (it.seen + episode).distinct().takeLast(4096)) else it })
            val expired = if (rule.keepLast > 0) revised.filter { it.seriesRuleId == rule.id && it.status.isTerminal && it.isPlayable }
                .sortedByDescending { it.programmeStartMillis }.drop(rule.keepLast) else emptyList()
            expired.forEach { recording ->
                val bundle = recording.captureFileName
                if (bundle?.startsWith("hls-") == true) LiveTvHlsStorage.remove(bundle)
                else {
                    recording.fileId?.let(DownloadsPlatformDownloader::removeFile)
                    bundle?.let(DownloadsPlatformDownloader::removePartialFile)
                }
            }
            replace(profileId, revised.filterNot { it in expired })
        } else replace(profileId, revised)
    }

    private fun replace(profileId: Int, recordings: List<LiveTvRecording>) {
        recordingsByProfile[profileId] = recordings
        if (activeProfile == profileId) _recordings.value = recordings
        persist(profileId)
    }

    private fun persist(profileId: Int) {
        val recordings = recordingsByProfile[profileId] ?: return
        runCatching {
            LiveTvStorage.saveRecordingsBlob(
                profileId,
                json.encodeToString(LiveTvRecordingsPayload(recordings = recordings.map { it.toPayload() },
                    repeatRules = repeatsByProfile[profileId].orEmpty(), seriesRules = seriesByProfile[profileId].orEmpty())),
            )
        }
    }

    private fun decodeRecordings(blob: String?): LiveTvRecordingsPayload =
        runCatching { json.decodeFromString<LiveTvRecordingsPayload>(blob.orEmpty()) }
            .getOrDefault(LiveTvRecordingsPayload())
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

/** Platform-owned durable wakeups; handlers are installed before the recorder is used. */
object LiveTvRecordingWakeups {
    private var enqueue: ((Int, String, Long) -> Unit)? = null
    private var cancelWork: ((Int, String) -> Unit)? = null
    fun install(schedule: (Int, String, Long) -> Unit, cancel: (Int, String) -> Unit) {
        enqueue = schedule
        cancelWork = cancel
    }
    internal fun schedule(profileId: Int, id: String, startMillis: Long) { enqueue?.invoke(profileId, id, startMillis) }
    internal fun cancel(profileId: Int, id: String) { cancelWork?.invoke(profileId, id) }
}
