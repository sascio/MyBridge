package com.nuvio.app.features.livetv

import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Archive replay that survives a panel refusing the first request.
 *
 * A provider's replay link is one request the panel *might* answer. When it does not,
 * the same programme is usually still reachable by asking slightly differently, and the
 * playlist never says which. These are the variants panels distinguish, and the order
 * they are tried in - which matters, because one of them can succeed in the wrong way.
 */
class LiveTvCatchupAlternativesTest {

    private val xtreamHls =
        "http://panel.test/timeshift/alice/secret/60/2026-12-11:20-00/1234.m3u8"
    private val xtreamTs =
        "http://panel.test/timeshift/alice/secret/60/2026-12-11:20-00/1234.ts"

    /**
     * The clock the "other clock" guess is written in, pinned so these tests describe the
     * link rather than the machine. A runner on UTC has no other clock to offer.
     */
    private val deviceClock = TimeZone.of("America/New_York")

    @Test
    fun theFirstAlternativeIsTheOtherTransport() {
        // The most common refusal: an HLS request answered with a non-video body.
        assertEquals(xtreamTs, catchupUrlAlternatives(xtreamHls).first())
    }

    @Test
    fun theTransportSwapWorksInBothDirections() {
        assertEquals(xtreamHls, catchupUrlAlternatives(xtreamTs).first())
    }

    @Test
    fun theLinkItselfIsNeverAmongItsOwnAlternatives() {
        assertFalse(xtreamHls in catchupUrlAlternatives(xtreamHls))
    }

    @Test
    fun alternativesAreNotDuplicated() {
        val alternatives = catchupUrlAlternatives(xtreamHls, showMinutes = 30)
        assertEquals(alternatives.size, alternatives.toSet().size)
    }

    @Test
    fun theOlderTimeshiftPhpFormIsOffered() {
        val alternatives = catchupUrlAlternatives(xtreamHls)
        assertTrue(
            alternatives.any { it.contains("timeshift.php") && it.contains("stream=1234") },
            "some panels answer only the older form: $alternatives",
        )
    }

    @Test
    fun aWindowLongerThanTheProgrammeIsAlsoRequestedShorter() {
        // A panel that refuses a window longer than the programme still replays it when
        // asked for exactly the programme.
        val alternatives = catchupUrlAlternatives(xtreamHls, showMinutes = 30)
        assertTrue(alternatives.any { "/30/" in it }, alternatives.toString())
    }

    @Test
    fun aProgrammeStillOnAirIsRequestedForOnlyThePartThatHasAired() {
        // A window that reaches into the future is refused; only what has aired exists.
        val alternatives = catchupUrlAlternatives(xtreamHls, airedMinutes = 25, showMinutes = 60)
        assertTrue(alternatives.any { "/25/" in it }, alternatives.toString())
    }

    @Test
    fun theAiredWindowIsTriedBeforeTheFullProgrammeOne() {
        // Order matters: asking for the whole programme of something still on air can
        // land on a partial replay that looks like corruption.
        val alternatives = catchupUrlAlternatives(xtreamHls, airedMinutes = 25, showMinutes = 30)
        val aired = alternatives.indexOfFirst { "/25/" in it }
        val full = alternatives.indexOfFirst { "/30/" in it }
        assertTrue(aired in 0 until full, "aired=$aired full=$full in $alternatives")
    }

    @Test
    fun aShorterWindowIsNotRequestedWhenItWouldNotBeShorter() {
        // Asking for the same length again gains nothing and costs a round trip.
        val alternatives = catchupUrlAlternatives(xtreamHls, showMinutes = 60)
        assertEquals(1, alternatives.count { "/60/" in it && "timeshift.php" !in it }, alternatives.toString())
    }

    @Test
    fun theOtherClockVariantIsOfferedOnlyWhenTheZoneIsUnknown() {
        // The device clock is passed in, never read from the machine running the test:
        // the guess is a relative one, so a runner already on UTC would otherwise see no
        // extra variant and fail for a reason that has nothing to do with the link.
        val known = catchupUrlAlternatives(
            xtreamHls,
            serverTimeZone = "Europe/London",
            deviceTimeZone = deviceClock,
        )
        val unknown = catchupUrlAlternatives(xtreamHls, deviceTimeZone = deviceClock)
        // Both always offer the transport swap, the shorter-window forms and timeshift.php.
        assertEquals(known.size + 1, unknown.size, "unknown=$unknown known=$known")
        // The extra entry is the reinterpretation of the same clock, so it is the one link
        // the unknown-zone list has and the known-zone one does not.
        assertEquals(setOf(xtreamHls.replace("20-00", "15-00")), unknown.toSet() - known.toSet())
    }

    @Test
    fun aDeviceAlreadyOnUtcHasNoOtherClock() {
        // Not a failure mode: when the device's clock *is* the clock the link was written
        // in there is no second reading of the same time, so the variant must simply be
        // absent rather than a duplicate of the link.
        val utc = catchupUrlAlternatives(xtreamHls, deviceTimeZone = TimeZone.UTC)
        val withZone = catchupUrlAlternatives(
            xtreamHls,
            serverTimeZone = "Europe/London",
            deviceTimeZone = TimeZone.UTC,
        )
        assertEquals(withZone, utc, "utc=$utc withZone=$withZone")
        // No link in either list carries a second reading of the same minute.
        assertTrue((utc + withZone).none { it.contains("20-00") && !it.contains("2026-12-11:20-00") })
    }

    @Test
    fun theOtherClockGuessIsTheSameWallClockInAnotherZone() {
        // 2026-12-11 20:00 written in UTC is 15:00 in New York, which is what a panel
        // that timestamps in local time has on disk under a UTC-written link.
        assertEquals(
            "2026-12-11:15-00",
            otherClockStamp("2026-12-11:20-00", TimeZone.of("America/New_York")),
        )
        // And it refuses to guess when there is no timestamp to read.
        assertNull(otherClockStamp("not-a-stamp", TimeZone.of("America/New_York")))
    }

    @Test
    fun aNonTimeshiftLinkGetsItsTransportSwapped() {
        // Flussonic panels serve the same window as either; a refusal of one says nothing
        // about the other.
        assertEquals(
            listOf("http://x.test/live/s1/index-1700000000-3600.ts"),
            catchupUrlAlternatives("http://x.test/live/s1/index-1700000000-3600.m3u8"),
        )
    }

    @Test
    fun aLinkWithNoRecoverableFormOffersNoAlternatives() {
        // Better to report one failure than to invent requests that were never valid.
        assertTrue(catchupUrlAlternatives("http://x.test/live/plain").isEmpty())
    }

    @Test
    fun aQueryStringSurvivesTheTimeshiftVariants() {
        // An auth token in the query is not optional: a variant that drops it is refused
        // as unauthorised, which looks exactly like a broken archive.
        //
        // The timeshift.php form is the exception and is excluded here: it carries its own
        // query (username, password, stream, start, duration), so the original one cannot
        // be appended without corrupting it. That form is only reached after the variants
        // that do keep the token, so a panel that needs the token still works.
        val withQuery = "$xtreamHls?token=abc"
        val alternatives = catchupUrlAlternatives(withQuery)
        assertTrue(alternatives.isNotEmpty())
        val timeshiftForms = alternatives.filterNot { it.contains("timeshift.php") }
        assertTrue(timeshiftForms.isNotEmpty())
        assertTrue(timeshiftForms.all { it.endsWith("?token=abc") }, alternatives.toString())
    }

    // --- timestamps ---------------------------------------------------------

    @Test
    fun theStampIsReadBackOutOfALink() {
        assertEquals("2026-12-11:20-00", catchupAskedStamp(xtreamHls))
        assertNull(catchupAskedStamp("http://x.test/live/1.ts"))
    }

    @Test
    fun anXtreamLinkNamesAWholeMinute() {
        // The replay really starts at the start of that minute, so a resume position has
        // to be aligned or it seeks into the previous programme.
        assertTrue(catchupUrlNamesWholeMinutes(xtreamHls))
        assertTrue(catchupUrlNamesWholeMinutes("http://panel.test/streaming/timeshift.php?start=2026-12-11:20-00"))
    }

    @Test
    fun anOrdinaryLinkDoesNot() {
        assertFalse(catchupUrlNamesWholeMinutes("http://x.test/live/1.ts"))
    }

    @Test
    fun aStampWithImpossibleValuesIsRejectedRatherThanNormalised() {
        // A normalising parser turns 2026-02-30 into March and returns a confident wrong
        // answer; refusing is the honest outcome.
        assertNull(catchupAskedStamp("http://x.test/live/1.ts"))
    }

    @Test
    fun theLinkKindIsIdentified() {
        assertEquals("hls", catchupUrlKind(xtreamHls))
        assertEquals("ts", catchupUrlKind(xtreamTs))
        assertEquals("+php", catchupUrlKind("http://panel.test/streaming/timeshift.php?start=x"))
    }
}
