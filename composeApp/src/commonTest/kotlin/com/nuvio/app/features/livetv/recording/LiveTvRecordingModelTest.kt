package com.nuvio.app.features.livetv.recording

import com.nuvio.app.features.livetv.LiveTvChannel
import com.nuvio.app.features.livetv.LiveTvEpgProgram
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Recording rules. The failures that matter: a broadcast that overruns and gets
 * cut off, a capture that dies at minute three and is thrown away even though it
 * recorded something, and a scheduled recording that never starts.
 */
class LiveTvRecordingModelTest {

    private val now = 1_796_985_000_000L
    private val channel = LiveTvChannel(
        id = "bbc1",
        name = "BBC One",
        streamUrl = "https://example.test/bbc1.m3u8",
        logoUrl = "https://example.test/bbc1.png",
    )

    private fun program(
        startMillis: Long = now + 60 * 60_000L,
        endMillis: Long = now + 2 * 60 * 60_000L,
        title: String = "Evening Drama",
    ) = LiveTvEpgProgram(
        title = title,
        startMillis = startMillis,
        endMillis = endMillis,
    )

    @Test
    fun manualTimeWindowUsesExactTimesAndKeepsSource() {
        val planned = requireNotNull(planManualLiveTvRecording(channel, "Fixture", now + 60_000, now + 120_000, now))
        assertEquals(LiveTvRecordingStatus.SCHEDULED, planned.status)
        assertEquals(now + 60_000, planned.startedAtMillis)
        assertEquals(now + 120_000, planned.stopAtMillis)
        assertEquals(channel, planned.channelSnapshot?.toChannel())
        val late = requireNotNull(planManualLiveTvRecording(channel, "", now - 60_000, now + 60_000, now))
        assertEquals(LiveTvRecordingStatus.RECORDING, late.status)
        assertEquals(now, late.startedAtMillis)
        assertEquals(channel.name, late.title)
        assertEquals(null, planManualLiveTvRecording(channel, "", now - 60_000, now, now))
        assertEquals(null, planManualLiveTvRecording(channel, "", now + 60_000, now + 60_000, now))
    }

    @Test
    fun aScheduledRecordingStartsEarlyAndRunsLong() {
        val planned = planLiveTvRecording(channel, program(), now)
        // Two minutes of padding at each end: broadcasts overrun.
        assertEquals(now + 60 * 60_000L - LiveTvRecordingPaddingMillis, planned.startedAtMillis)
        assertEquals(now + 2 * 60 * 60_000L + LiveTvRecordingPaddingMillis, planned.stopAtMillis)
        assertEquals(LiveTvRecordingStatus.SCHEDULED, planned.status)
    }

    @Test
    fun aProgrammeAlreadyUnderwayRecordsFromNow() {
        // Starting a minute in must not schedule a start in the past, and must not
        // pretend the user will get the part they missed.
        val started = planLiveTvRecording(channel, program(startMillis = now - 60_000L), now)
        assertEquals(now, started.startedAtMillis)
        assertEquals(LiveTvRecordingStatus.RECORDING, started.status)
    }

    @Test
    fun theSameProgrammeOnTheSameChannelHasOneRecording() {
        val a = planLiveTvRecording(channel, program(), now)
        val b = planLiveTvRecording(channel, program(title = "Renamed"), now)
        assertEquals(a.id, b.id)

        val once = upsertLiveTvRecording(emptyList(), a)
        val twice = upsertLiveTvRecording(once, b)
        assertEquals(1, twice.size)
        assertEquals("Renamed", twice.single().title)
    }

    @Test
    fun twoChannelsCanRecordTheSameSlot() {
        val other = channel.copy(id = "itv", name = "ITV")
        assertEquals(
            2,
            upsertLiveTvRecording(
                upsertLiveTvRecording(emptyList(), planLiveTvRecording(channel, program(), now)),
                planLiveTvRecording(other, program(), now),
            ).size,
        )
    }

    @Test
    fun aRecordingThatHasNotReachedItsStartIsNotStarted() {
        val planned = planLiveTvRecording(channel, program(), now)
        assertTrue(liveTvRecordingsToStart(listOf(planned), now).isEmpty())
        assertEquals(1, liveTvRecordingsToStart(listOf(planned), planned.startedAtMillis).size)
    }

    @Test
    fun anExpiredScheduleIsMissedInsteadOfRecordingTheWrongProgramme() {
        val planned = planLiveTvRecording(channel, program(), now)
        assertEquals(listOf(planned), liveTvRecordingsToStart(listOf(planned), planned.stopAtMillis - 1))
        assertTrue(liveTvRecordingsToStart(listOf(planned), planned.stopAtMillis).isEmpty())
        assertEquals(listOf(planned), liveTvRecordingsMissed(listOf(planned), planned.stopAtMillis))
        assertTrue(liveTvRecordingsMissed(listOf(planned), planned.stopAtMillis - 1).isEmpty())
    }

    @Test
    fun scheduledCaptureKeepsAllSourceHeadersAndChannelIdentity() {
        val source = channel.copy(headers = mapOf("authorization" to "Bearer fixture", "user-agent" to "test"),
            group = "Sports", playlistId = "fixture", stalkerCommand = "portal-command")
        val snapshot = planLiveTvRecording(source, program(), now).channelSnapshot
        val restored = requireNotNull(snapshot).toChannel()
        assertEquals(source.headers, restored.headers)
        assertEquals(source.group, restored.group)
        assertEquals(source.playlistId, restored.playlistId)
        assertEquals(source.stalkerCommand, restored.stalkerCommand)
        assertEquals(source.streamUrl, restored.streamUrl)
    }

    @Test
    fun aManualRecordingHasNoEndAndNeverAutoStops() {
        val manual = startManualLiveTvRecording(channel, now)
        assertEquals(LiveTvRecordingStatus.RECORDING, manual.status)
        assertEquals(0L, manual.stopAtMillis)
        // Open-ended: it stops when the user says so, not on a timer.
        assertTrue(liveTvRecordingsToStop(listOf(manual), now + 30 * 60 * 60_000L).isEmpty())
    }

    @Test
    fun aRecordingStopsAtItsScheduledEnd() {
        val planned = planLiveTvRecording(channel, program(), now)
            .copy(status = LiveTvRecordingStatus.RECORDING)
        assertTrue(liveTvRecordingsToStop(listOf(planned), planned.stopAtMillis - 1).isEmpty())
        assertEquals(1, liveTvRecordingsToStop(listOf(planned), planned.stopAtMillis).size)
    }

    @Test
    fun aFullCaptureIsDone() {
        val running = startManualLiveTvRecording(channel, now)
        val finished = finishLiveTvRecording(running, now + 60_000L, sizeBytes = 50_000_000L)

        assertEquals(LiveTvRecordingStatus.DONE, finished.status)
        assertEquals(50_000_000L, finished.sizeBytes)
        // Settling is about the outcome, not the file: the recorder attaches the
        // download item separately, so isPlayable is covered by its own test.
        assertFalse(finished.isPlayable)
    }

    @Test
    fun anEarlyStopStillKeepsWhatWasCaptured() {
        val scheduled = planLiveTvRecording(channel, program(), now)
            .copy(status = LiveTvRecordingStatus.RECORDING)
        // Stopped well before the planned end: the viewer still wants the ninety
        // minutes that did record, so this is partial rather than failed.
        val finished = finishLiveTvRecording(
            scheduled,
            endedAtMillis = scheduled.stopAtMillis - 30 * 60_000L,
            sizeBytes = 12_000_000L,
        )

        assertEquals(LiveTvRecordingStatus.PARTIAL, finished.status)
        // Kept rather than failed: there are usable minutes on disk.
        assertEquals(12_000_000L, finished.sizeBytes)
    }

    @Test
    fun aCaptureThatRecordedNothingIsFailedAndNotPlayable() {
        val running = startManualLiveTvRecording(channel, now)
        val failed = finishLiveTvRecording(running, now + 10_000L, sizeBytes = 0L, problem = "Stream ended")

        assertEquals(LiveTvRecordingStatus.FAILED, failed.status)
        assertFalse(failed.isPlayable)
        assertEquals("Stream ended", failed.problem)
    }

    @Test
    fun anErrorMarksAUsableCaptureAsPartial() {
        val running = startManualLiveTvRecording(channel, now)
        val partial = finishLiveTvRecording(running, now + 60_000L, 5_000_000L, problem = "Connection lost")

        assertEquals(LiveTvRecordingStatus.PARTIAL, partial.status)
        assertEquals("Connection lost", partial.problem)
    }

    @Test
    fun aPlayableRecordingNeedsAFile() {
        val running = startManualLiveTvRecording(channel, now)
        val finished = finishLiveTvRecording(running, now + 60_000L, 5_000_000L)
        // Bytes were captured but nothing points at them yet.
        assertFalse(finished.isPlayable)

        assertTrue(finished.copy(fileId = "download-1").isPlayable)
    }

    @Test
    fun hlsRecordingCanBeWatchedOnceItsPlaylistAndSegmentsAreReady() {
        val running = startManualLiveTvRecording(channel, now).copy(
            captureFileName = "hls-1-fixture", fileId = "file:///index.m3u8", sizeBytes = 50_000,
        )
        assertTrue(running.isPlayable)
        assertFalse(running.copy(fileId = null).isPlayable)
        assertFalse(running.copy(captureFileName = "ordinary.mp4").isPlayable)
    }

    @Test
    fun aLongForgottenScheduleIsDroppedButARecentOneIsKept() {
        val planned = planLiveTvRecording(channel, program(), now)
        val day = 24 * 60 * 60_000L

        assertFalse(isStaleLiveTvRecording(planned, planned.stopAtMillis + day / 2))
        // A schedule the app never got to run is not left in the list forever.
        assertTrue(isStaleLiveTvRecording(planned, planned.stopAtMillis + 2 * day))
    }

    @Test
    fun aFinishedRecordingIsNeverStale() {
        val finished = finishLiveTvRecording(
            startManualLiveTvRecording(channel, now),
            now + 60_000L,
            5_000_000L,
        )
        assertFalse(isStaleLiveTvRecording(finished, now + 100 * 24 * 60 * 60_000L))
    }

    @Test
    fun askingTwiceAboutTheSameProgrammeIsAnsweredOnce() {
        val planned = planLiveTvRecording(channel, program(), now)
        val recordings = upsertLiveTvRecording(emptyList(), planned)

        assertTrue(hasLiveTvRecording(recordings, channel.id, program()))
        assertFalse(hasLiveTvRecording(recordings, channel.id, program(startMillis = now + 5 * 60 * 60_000L)))
        assertFalse(hasLiveTvRecording(recordings, "other", program()))
    }
    @Test
    fun recoveryResumesOnlyExplicitlyInterruptedCapturesWithinTheirFixedWindow() {
        val channel = com.nuvio.app.features.livetv.LiveTvChannel("channel", "Channel", "https://example.test/live.m3u8")
        val planned = checkNotNull(planManualLiveTvRecording(channel, "Airing", 10_000, 30_000, 0))
        val interrupted = planned.copy(status = LiveTvRecordingStatus.PARTIAL, problem = LIVE_TV_RECORDING_INTERRUPTED)
        assertTrue(interrupted.canResumeAfterInterruption(20_000))
        assertFalse(interrupted.canResumeAfterInterruption(9_000))
        assertFalse(interrupted.canResumeAfterInterruption(30_000))
        assertFalse(interrupted.copy(stopAtMillis = 0).canResumeAfterInterruption(20_000))
        assertFalse(interrupted.copy(problem = null).canResumeAfterInterruption(20_000))
        assertFalse(interrupted.copy(stopAtMillis = 15_000).canResumeAfterInterruption(20_000))
    }

    @Test
    fun archiveRecordingUsesTheReplaySourceAndPreservesTheGuideAndHeaders() {
        val channel = com.nuvio.app.features.livetv.LiveTvChannel("channel", "Channel", "https://example.test/live.m3u8",
            headers = mapOf("User-Agent" to "Fixture"), streamType = "hls")
        val programme = com.nuvio.app.features.livetv.LiveTvEpgProgram("Completed show", 10_000, 20_000)
        val replayUrl = "https://example.test/archive?start=10"
        val planned = checkNotNull(planLiveTvArchiveRecording(channel, programme, replayUrl, 25_000))
        assertEquals(LiveTvRecordingSource.CATCHUP, planned.source)
        assertEquals(10_000L, planned.programmeStartMillis)
        assertEquals(20_000L, planned.programmeEndMillis)
        assertEquals(LiveTvRecordingStatus.RECORDING, planned.status)
        assertEquals(replayUrl, planned.channelSnapshot?.toChannel()?.streamUrl)
        assertEquals(channel.headers, planned.channelSnapshot?.toChannel()?.headers)
        assertNull(planned.channelSnapshot?.toChannel()?.streamType)
        assertNull(planLiveTvArchiveRecording(channel, programme, replayUrl, 19_999))
    }

}
