package com.nuvio.app.features.livetv

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Episode labels, the guide's NEW flag, and the titles that carry those flags in words.
 *
 * Ported from the reference `XmltvParser.formatEpisode()` / `cleanEpisode()` and
 * `titleMarks()`. The cleaning matters more than the formatting: real guides put database ids
 * and year-based numbers in `<episode-num>`, and showing those filled the end of every listing
 * with digits.
 */
class LiveTvEpisodeLabelTest {

    // ---- xmltv_ns: zero-based, so "2.4" is season 3 episode 5 ----

    @Test
    fun `xmltv_ns is zero based and adds one to both parts`() {
        assertEquals("S3 E5", LiveTvEpisodeLabel.fromXmltv("xmltv_ns", "2.4"))
    }

    @Test
    fun `xmltv_ns ignores the totals after a slash`() {
        assertEquals("S3 E5", LiveTvEpisodeLabel.fromXmltv("xmltv_ns", "2.4/12"))
    }

    @Test
    fun `xmltv_ns without a season still shows the episode`() {
        assertEquals("E5", LiveTvEpisodeLabel.fromXmltv("xmltv_ns", ".4"))
    }

    @Test
    fun `xmltv_ns rejects a year used as the season`() {
        assertNull(LiveTvEpisodeLabel.fromXmltv("xmltv_ns", "2025.608"))
    }

    @Test
    fun `xmltv_ns with nothing usable yields null`() {
        assertNull(LiveTvEpisodeLabel.fromXmltv("xmltv_ns", ".."))
    }

    // ---- other systems are database ids, not labels ----

    @Test
    fun `numbered database systems are hidden outright`() {
        assertNull(LiveTvEpisodeLabel.fromXmltv("dd_progid", "EP01234567.0012"))
        assertNull(LiveTvEpisodeLabel.fromXmltv("thetvdb", "1234567"))
        assertNull(LiveTvEpisodeLabel.fromXmltv("imdb", "tt1234567"))
    }

    @Test
    fun `onscreen labels are cleaned and shown`() {
        assertEquals("S2 E14", LiveTvEpisodeLabel.fromXmltv("onscreen", "S2 E14"))
        assertEquals("1x05", LiveTvEpisodeLabel.fromXmltv("onscreen", "1x05"))
    }

    @Test
    fun `no system at all is treated as onscreen`() {
        assertEquals("Ep. 12", LiveTvEpisodeLabel.fromXmltv(null, "Ep. 12"))
    }

    // ---- cleaning rules ----

    @Test
    fun `digit free labels always survive`() {
        assertEquals("Part One", LiveTvEpisodeLabel.clean("Part One"))
        assertEquals("Finale", LiveTvEpisodeLabel.clean("Finale"))
    }

    @Test
    fun `a plain id of more than four digits is rejected`() {
        assertNull(LiveTvEpisodeLabel.clean("609178259"))
        // Four digits is still allowed: "2024" is a year a viewer can read.
        assertEquals("2024", LiveTvEpisodeLabel.clean("2024"))
    }

    @Test
    fun `an id hidden behind letters is rejected by its five digit run`() {
        assertNull(LiveTvEpisodeLabel.clean("EP012345678"))
        assertEquals("S1 E12", LiveTvEpisodeLabel.clean("S1 E12"))
    }

    @Test
    fun `a year written as a season number is rejected`() {
        assertNull(LiveTvEpisodeLabel.clean("S2026E609"))
        assertNull(LiveTvEpisodeLabel.clean("Season 2026"))
        assertEquals("S12 E3", LiveTvEpisodeLabel.clean("S12 E3"))
    }

    @Test
    fun `overlong labels are rejected`() {
        assertNull(LiveTvEpisodeLabel.clean("S1 E1 and a very long tail indeed"))
    }

    @Test
    fun `blank input yields null`() {
        assertNull(LiveTvEpisodeLabel.clean(null))
        assertNull(LiveTvEpisodeLabel.clean("   "))
    }

    // ---- title marks ----

    @Test
    fun `a live prefix becomes the live flag and leaves the title`() {
        val marks = liveTvTitleMarks("LIVE: Arsenal v Spurs")
        assertTrue(marks.live)
        assertEquals("Arsenal v Spurs", marks.title)
    }

    @Test
    fun `a bracketed new becomes the new flag and leaves the title`() {
        val marks = liveTvTitleMarks("Eastenders (New)")
        assertTrue(marks.isNew)
        assertFalse(marks.live)
        assertEquals("Eastenders", marks.title)
    }

    @Test
    fun `small raised letters are read and stripped`() {
        val marks = liveTvTitleMarks("Monday Night Football ᴸᴵⱽᴱ")
        assertTrue(marks.live)
        assertEquals("Monday Night Football", marks.title)
    }

    @Test
    fun `a title that is only a tag keeps its original text`() {
        assertEquals("LIVE:", liveTvTitleMarks("LIVE:").title)
    }

    @Test
    fun `an untouched title is returned unchanged`() {
        val marks = liveTvTitleMarks("The Chase")
        assertFalse(marks.live)
        assertFalse(marks.isNew)
        assertEquals("The Chase", marks.title)
    }

    // ---- parse-to-model: the same rules, through the real XMLTV path ----

    private fun guide(body: String): LiveTvEpgProgram? {
        val xml = """
            <tv>
              <channel id="bbc1"><display-name>BBC One</display-name></channel>
              <programme channel="bbc1" start="20260101120000 +0000" stop="20260101130000 +0000">
                $body
              </programme>
            </tv>
        """.trimIndent()
        val parsed = parseXmltvGuide(
            xml = xml,
            windowStartMillis = 0L,
            windowEndMillis = Long.MAX_VALUE,
        )
        return parsed.programsByEpgKey.values.flatten().firstOrNull()
    }

    @Test
    fun `parsing carries the onscreen episode label`() {
        val program = guide(
            """
            <title>Doctor Who</title>
            <episode-num system="onscreen">S2 E14</episode-num>
            """.trimIndent(),
        )
        assertNotNull(program)
        assertEquals("S2 E14", program.episode)
    }

    @Test
    fun `an onscreen label beats a database id wherever each appears`() {
        val program = guide(
            """
            <title>Doctor Who</title>
            <episode-num system="dd_progid">EP00001234.0005</episode-num>
            <episode-num system="onscreen">S1 E5</episode-num>
            """.trimIndent(),
        )
        assertEquals("S1 E5", assertNotNull(program).episode)
    }

    @Test
    fun `the sub-title is kept for the guide`() {
        val program = guide(
            """
            <title>College Football</title>
            <sub-title>Texas at LSU</sub-title>
            """.trimIndent(),
        )
        assertEquals("Texas at LSU", assertNotNull(program).subTitle)
    }

    @Test
    fun `a new tag marks the programme and is written into the title`() {
        val program = guide(
            """
            <title>Eastenders</title>
            <new/>
            """.trimIndent(),
        )
        assertNotNull(program)
        assertTrue(program.isNew)
        assertEquals("Eastenders (New)", program.title)
        // And the guide reads it straight back out as a NEW badge.
        assertTrue(liveTvTitleMarks(program.title).isNew)
        assertEquals("Eastenders", liveTvTitleMarks(program.title).title)
    }

    @Test
    fun `a new tag does not double up on a title that already says new`() {
        val program = guide(
            """
            <title>Eastenders (New)</title>
            <new/>
            """.trimIndent(),
        )
        assertEquals("Eastenders (New)", assertNotNull(program).title)
    }

    @Test
    fun `the display title appends the sub-title only when it adds something`() {
        val withSub = LiveTvEpgProgram(
            title = "College Football",
            startMillis = 0L,
            endMillis = 1L,
            subTitle = "Texas at LSU",
        )
        assertEquals("College Football : Texas at LSU", liveTvProgramDisplayTitle(withSub))

        val repeated = withSub.copy(subTitle = "college football")
        assertEquals("College Football", liveTvProgramDisplayTitle(repeated))

        val blank = withSub.copy(subTitle = "   ")
        assertEquals("College Football", liveTvProgramDisplayTitle(blank))
    }
}
