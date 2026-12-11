package com.nuvio.app.features.livetv

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Archive (catch-up) parsing and URL construction.
 *
 * The formats here are the ones real panels emit; each case pins a URL a provider
 * would actually be asked for, because a wrong timestamp replays the wrong
 * programme rather than failing loudly.
 */
class LiveTvCatchupTest {

    // 2026-12-11T10:30:00Z
    private val start = 1_796_985_000_000L
    private val end = start + 30 * 60_000L
    private val now = start + 60 * 60_000L

    private fun channel(catchup: LiveTvCatchup?, url: String = "http://host/live/user/pass/1.ts") =
        LiveTvChannel(id = "c1", name = "News", streamUrl = url, catchup = catchup)

    private fun programme(startMillis: Long = start) = LiveTvEpgProgram(
        title = "Evening News",
        startMillis = startMillis,
        endMillis = startMillis + 30 * 60_000L,
    )

    // --- parsing -----------------------------------------------------------------

    @Test
    fun playlistWithoutArchiveAttributesHasNoCatchup() {
        val channel = parseM3uPlaylist(
            """
            #EXTM3U
            #EXTINF:-1 tvg-id="news" group-title="News",News HD
            http://example.com/live/1.ts
            """.trimIndent(),
        ).single()

        assertNull(channel.catchup)
    }

    @Test
    fun catchupAttributesAreReadFromThePlaylist() {
        val channel = parseM3uPlaylist(
            """
            #EXTM3U
            #EXTINF:-1 tvg-id="news" catchup="append" catchup-days="7" catchup-source="?utc={utc}&duration={duration}",News HD
            http://example.com/live/1.ts
            """.trimIndent(),
        ).single()

        val catchup = assertNotNull(channel.catchup)
        assertEquals("append", catchup.type)
        assertEquals(7, catchup.days)
        assertEquals("?utc={utc}&duration={duration}", catchup.source)
        assertEquals(7 * 86_400_000L, catchup.windowMillis)
    }

    @Test
    fun aWindowAloneStillEnablesTheDefaultFormat() {
        // Plenty of playlists say only how many days are kept.
        val channel = parseM3uPlaylist(
            """
            #EXTM3U
            #EXTINF:-1 tvg-rec="3",News HD
            http://example.com/live/1.ts
            """.trimIndent(),
        ).single()

        val catchup = assertNotNull(channel.catchup)
        assertEquals("default", catchup.type)
        assertEquals(3, catchup.days)
    }

    @Test
    fun correctionHoursAcceptADecimalComma() {
        val channel = parseM3uPlaylist(
            """
            #EXTM3U
            #EXTINF:-1 catchup="default" catchup-correction="2,5",News HD
            http://example.com/live/1.ts
            """.trimIndent(),
        ).single()

        assertEquals(2.5, assertNotNull(channel.catchup).correctionHours, 0.0)
    }

    // --- availability ------------------------------------------------------------

    @Test
    fun aChannelWithoutAnArchiveCannotReplayAnything() {
        assertFalse(liveTvCatchupAvailable(channel(null), programme(), now))
    }

    @Test
    fun aFinishedProgrammeInsideTheWindowIsPlayable() {
        val channel = channel(LiveTvCatchup(type = "default", days = 7))
        assertTrue(liveTvCatchupAvailable(channel, programme(), now))
    }

    @Test
    fun aProgrammeOlderThanTheWindowIsNotPlayable() {
        val channel = channel(LiveTvCatchup(type = "default", days = 1))
        val old = programme(startMillis = now - 2 * 86_400_000L)
        assertFalse(liveTvCatchupAvailable(channel, old, now))
    }

    @Test
    fun aProgrammeThatHasNotStartedIsNotArchived() {
        val channel = channel(LiveTvCatchup(type = "default", days = 7))
        val future = programme(startMillis = now + 3_600_000L)
        assertFalse(liveTvCatchupAvailable(channel, future, now))
    }

    // --- URL construction --------------------------------------------------------

    @Test
    fun appendTemplateIsSuffixedToTheLiveUrl() {
        val channel = channel(
            LiveTvCatchup(type = "append", source = "?utc={utc}&lutc={lutc}"),
        )
        val url = assertNotNull(buildLiveTvCatchupUrl(channel, programme(), now))

        assertEquals("http://host/live/user/pass/1.ts?utc=${start / 1000}&lutc=${now / 1000}", url)
    }

    @Test
    fun defaultFormatSubstitutesDurationInSeconds() {
        val channel = channel(
            LiveTvCatchup(type = "default", source = "?utc={utc}&duration={duration}"),
        )
        val url = assertNotNull(buildLiveTvCatchupUrl(channel, programme(), now))

        assertEquals("http://host/live/user/pass/1.ts?utc=${start / 1000}&duration=1800", url)
    }

    @Test
    fun durationCanBeScaledToMinutes() {
        val filled = fillCatchupTemplate(
            template = "?d={duration:60}",
            startSeconds = 0,
            endSeconds = 3_600,
            nowSeconds = 0,
            durationSeconds = 3_600,
        )
        assertEquals("?d=60", filled)
    }

    @Test
    fun xtreamFormatBuildsATimeshiftPath() {
        val channel = channel(LiveTvCatchup(type = "xtream"))
        val url = assertNotNull(buildLiveTvCatchupUrl(channel, programme(), now))

        assertEquals("http://host/timeshift/user/pass/30/2026-12-11:10-30/1.ts", url)
    }

    @Test
    fun xtreamCanBeAskedForHls() {
        val channel = channel(LiveTvCatchup(type = "xc"))
        val url = assertNotNull(buildLiveTvCatchupUrl(channel, programme(), now, preferHls = true))

        assertEquals("http://host/timeshift/user/pass/30/2026-12-11:10-30/1.m3u8", url)
    }

    @Test
    fun xtreamTimesUseTheServerZoneWhenKnown() {
        val channel = channel(LiveTvCatchup(type = "xtream"))
        // The same instant, written in a zone two hours ahead of UTC.
        val url = assertNotNull(
            buildLiveTvCatchupUrl(channel, programme(), now, serverTimeZone = "Europe/Athens"),
        )

        assertEquals("http://host/timeshift/user/pass/30/2026-12-11:12-30/1.ts", url)
    }

    @Test
    fun shiftFormatUsesQueryParameters() {
        val channel = channel(
            LiveTvCatchup(type = "shift"),
            url = "http://host/channel/1.ts",
        )
        val url = assertNotNull(buildLiveTvCatchupUrl(channel, programme(), now))

        assertEquals("http://host/channel/1.ts?utc=${start / 1000}&lutc=${now / 1000}", url)
    }

    @Test
    fun flussonicUsesItsIndexPath() {
        val channel = channel(
            LiveTvCatchup(type = "flussonic"),
            url = "http://host/stream/channel/index.m3u8",
        )
        val url = assertNotNull(buildLiveTvCatchupUrl(channel, programme(), now))

        assertEquals("http://host/stream/channel/index-${start / 1000}-1800.m3u8", url)
    }

    @Test
    fun correctionHoursShiftTheRequestedStart() {
        val channel = channel(
            LiveTvCatchup(type = "shift", correctionHours = 2.0),
            url = "http://host/channel/1.ts",
        )
        val url = assertNotNull(buildLiveTvCatchupUrl(channel, programme(), now))

        assertEquals("http://host/channel/1.ts?utc=${start / 1000 + 7_200}&lutc=${now / 1000}", url)
    }

    @Test
    fun templateDatesAreWrittenInUtcForNonXtreamLinks() {
        val filled = fillCatchupTemplate(
            template = "?d={utc:YmdHMS}",
            startSeconds = start / 1000,
            endSeconds = end / 1000,
            nowSeconds = now / 1000,
            durationSeconds = 1_800,
        )
        assertEquals("?d=20261211103000", filled)
    }

    @Test
    fun bareDateFieldsDescribeTheProgrammeStart() {
        val filled = fillCatchupTemplate(
            template = "?d={Y}{m}{d}&t={H}{M}",
            startSeconds = start / 1000,
            endSeconds = end / 1000,
            nowSeconds = now / 1000,
            durationSeconds = 1_800,
        )
        assertEquals("?d=20261211&t=1030", filled)
    }

    @Test
    fun aUrlIsNotBuiltForAProgrammeOutsideTheWindow() {
        val channel = channel(LiveTvCatchup(type = "default", days = 1))
        val old = programme(startMillis = now - 5 * 86_400_000L)

        assertNull(buildLiveTvCatchupUrl(channel, old, now))
    }
}
