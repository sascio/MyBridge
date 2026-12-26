package com.nuvio.app.features.livetv.recording

import com.nuvio.app.features.livetv.LiveTvChannel
import com.nuvio.app.features.livetv.LiveTvEpgProgram
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Scheduled-recording models, ported from the reference `LiveTvRecordingScheduler`.
 *
 * The two things worth pinning down are the padding rule (a recording made before the padding
 * setting existed must keep the 2/5 minute behaviour it was made with) and the episode identity
 * (which is what stops a repeat being recorded twice).
 */
class LiveTvRecordingScheduleModelTest {

    private fun channel(
        id: String = "chan-1",
        headers: Map<String, String> = emptyMap(),
    ) = LiveTvChannel(
        id = id,
        name = "BBC One",
        streamUrl = "https://example.invalid/bbc1.ts",
        logoUrl = "https://example.invalid/bbc1.png",
        headers = headers,
    )

    private fun program(
        title: String = "Eastenders",
        startMs: Long = 1_000_000L,
        endMs: Long = 1_000_000L + 30 * 60_000L,
    ) = LiveTvEpgProgram(
        title = title,
        startMillis = startMs,
        endMillis = endMs,
    )

    // ---- channel snapshots ----

    @Test
    fun `a snapshot keeps the stream and its headers`() {
        val snapshot = ChannelSnapshot.of(
            channel(headers = mapOf("User-Agent" to "VLC/3", "Referer" to "http://ref")),
            sourceId = "playlist-1",
        )
        assertEquals("chan-1", snapshot.key)
        assertEquals("playlist-1", snapshot.sourceId)
        assertEquals("VLC/3", snapshot.userAgent)
        assertEquals("http://ref", snapshot.referer)

        // And it can be turned back into something playable without the original playlist.
        val restored = snapshot.toChannel()
        assertEquals("https://example.invalid/bbc1.ts", restored.streamUrl)
        assertEquals("VLC/3", restored.headers["User-Agent"])
        assertEquals("http://ref", restored.headers["Referer"])
    }

    // ---- padding ----

    @Test
    fun `a schedule with no padding recorded uses the defaults`() {
        val schedule = RecordingSchedule(
            id = "r1",
            channel = ChannelSnapshot.of(channel()),
            title = "Eastenders",
            startMs = 1_000_000L,
            stopMs = 2_000_000L,
        )
        assertEquals(RecordingSchedule.DefaultPreMs, schedule.pre)
        assertEquals(RecordingSchedule.DefaultPostMs, schedule.post)
        assertEquals(1_000_000L - RecordingSchedule.DefaultPreMs, schedule.recordFromMs)
        assertEquals(2_000_000L + RecordingSchedule.DefaultPostMs, schedule.recordUntilMs)
    }

    @Test
    fun `an explicit zero padding is honoured`() {
        // 0 is a real choice ("record exactly the programme"), distinct from "not set".
        val schedule = RecordingSchedule(
            id = "r1",
            channel = ChannelSnapshot.of(channel()),
            title = "Eastenders",
            startMs = 1_000_000L,
            stopMs = 2_000_000L,
            preMs = 0L,
            postMs = 0L,
        )
        assertEquals(0L, schedule.pre)
        assertEquals(0L, schedule.post)
        assertEquals(1_000_000L, schedule.recordFromMs)
    }

    @Test
    fun `a schedule built from a programme carries its episode and new flag`() {
        val withEpisode = program().copy(episode = "S2 E14", isNew = true)
        val schedule = RecordingSchedule.of("r1", channel(), withEpisode)
        assertEquals("Eastenders", schedule.title)
        assertEquals("S2 E14", schedule.episode)
        assertEquals(true, schedule.isNew)
        assertEquals(withEpisode.startMillis, schedule.startMs)
    }

    @Test
    fun `a programme not marked new records no flag rather than false`() {
        // null means "not known"; false would claim the guide said it was a repeat.
        val schedule = RecordingSchedule.of("r1", channel(), program())
        assertNull(schedule.isNew)
    }

    // ---- episode identity ----

    @Test
    fun `titles normalise for comparison`() {
        assertEquals("eastenders", LiveTvRecordingEpisodeKey.normalizeTitle("Eastenders"))
        assertEquals("eastenders", LiveTvRecordingEpisodeKey.normalizeTitle("  EASTENDERS  "))
        assertEquals("the chase", LiveTvRecordingEpisodeKey.normalizeTitle("The Chase!"))
        assertEquals("ncis los angeles", LiveTvRecordingEpisodeKey.normalizeTitle("NCIS: Los Angeles"))
    }

    @Test
    fun `an episode label distinguishes two airings of the same show`() {
        val first = LiveTvRecordingEpisodeKey.of("Eastenders", "S2 E14", null, 1_000L)
        val second = LiveTvRecordingEpisodeKey.of("Eastenders", "S2 E15", null, 1_000L)
        assertNotEquals(first, second, "different episodes must not share a key")
    }

    @Test
    fun `the same episode at a different time is the same episode`() {
        // A repeat airs at another time; it must not be recorded again.
        val a = LiveTvRecordingEpisodeKey.of("Eastenders", "S2 E14", null, 1_000L)
        val b = LiveTvRecordingEpisodeKey.of("Eastenders", "S2 E14", null, 9_999_999L)
        assertEquals(a, b)
    }

    @Test
    fun `without an episode label the sub-title is used`() {
        val a = LiveTvRecordingEpisodeKey.of("College Football", null, "Texas at LSU", 1L)
        val b = LiveTvRecordingEpisodeKey.of("College Football", null, "Alabama at Georgia", 1L)
        assertNotEquals(a, b)
    }

    @Test
    fun `with no label at all the start time stands in`() {
        val a = LiveTvRecordingEpisodeKey.of("News", null, null, 1_000L)
        val b = LiveTvRecordingEpisodeKey.of("News", null, null, 2_000L)
        assertNotEquals(a, b, "two airings with no label must not collide")
    }

    // ---- repeat day labels ----

    @Test
    fun `day labels read the way a viewer would say them`() {
        assertEquals("Every day", RepeatRule.daysLabel((1..7).toSet()))
        assertEquals("Weekdays", RepeatRule.daysLabel(setOf(1, 2, 3, 4, 5)))
        assertEquals("Weekends", RepeatRule.daysLabel(setOf(6, 7)))
    }

    @Test
    fun `a specific set of days is listed Monday first`() {
        assertEquals("Mon, Wed, Fri", RepeatRule.daysLabel(setOf(1, 3, 5)))
        // Saturday and Sunday together are the named weekend, not a list of two days.
        assertEquals("Weekends", RepeatRule.daysLabel(setOf(7, 6)))
        // A Sunday with one other day is a list, and Sunday sorts last.
        assertEquals("Mon, Sun", RepeatRule.daysLabel(setOf(7, 1)))
        assertEquals("Tue, Sun", RepeatRule.daysLabel(setOf(7, 2)))
    }

    // ---- storage round trip ----

    @Test
    fun `a schedule list round trips through the stored form`() {
        val schedule = RecordingSchedule(
            id = "r1",
            channel = ChannelSnapshot.of(channel(headers = mapOf("User-Agent" to "VLC"))),
            title = "Eastenders",
            episode = "S2 E14",
            startMs = 1_000L,
            stopMs = 2_000L,
            useCatchup = true,
            preMs = 60_000L,
        )
        val raw = recordingJson.encodeToString(
            kotlinx.serialization.builtins.ListSerializer(RecordingSchedule.serializer()),
            listOf(schedule),
        )
        val back = decodeRecordingSchedules(raw)
        assertEquals(1, back.size)
        assertEquals(schedule, back.single())
    }

    @Test
    fun `a damaged stored list is empty rather than fatal`() {
        assertTrue(decodeRecordingSchedules(null).isEmpty())
        assertTrue(decodeRecordingSchedules("").isEmpty())
        assertTrue(decodeRecordingSchedules("{not json").isEmpty())
        assertTrue(decodeSeriesRules("nonsense").isEmpty())
        assertTrue(decodeRepeatRules("nonsense").isEmpty())
    }

    @Test
    fun `a series rule normalises its title for matching`() {
        val rule = SeriesRule(
            id = "s1",
            channel = ChannelSnapshot.of(channel()),
            title = "The Chase!",
        )
        assertEquals("the chase", rule.norm)
    }
}
