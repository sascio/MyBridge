package com.nuvio.app.features.livetv.addon

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Choosing which of an addon's links plays a channel.
 *
 * An addon commonly offers the same channel several times over, at different bitrates,
 * and the order it lists them in is not the order a viewer wants. Picking the first one
 * would routinely play the 480p copy of a channel that is also offered in 4K.
 */
class AddonChannelStreamResolverTest {

    private fun quality(label: String) = AddonChannelStreamResolver.advertisedQuality(label)

    @Test
    fun theCommonSpellingsOfEachResolutionAreRead() {
        assertEquals(2160, quality("4K"))
        assertEquals(2160, quality("2160p"))
        assertEquals(2160, quality("UHD"))
        assertEquals(1080, quality("1080p"))
        assertEquals(1080, quality("FHD"))
        assertEquals(720, quality("720p"))
        assertEquals(720, quality("HD"))
        assertEquals(480, quality("SD"))
        assertEquals(480, quality("576p"))
    }

    @Test
    fun aResolutionInsideALongerLabelIsStillFound() {
        // Addons put the quality in the middle of a descriptive name, which is what the
        // viewer is reading.
        assertEquals(1080, quality("Sky Sports FHD | 50fps"))
        assertEquals(2160, quality("ESPN 4K HDR"))
        assertEquals(720, quality("Sky Sports HD"))
        assertEquals(1080, quality("Full HD"))
    }

    @Test
    fun aNameThatMerelyContainsTheLettersIsNotAQualityClaim() {
        // Ranking on a substring would quietly promote the wrong channel; a name is not a
        // statement about bitrate.
        assertEquals(0, quality("Channel One"))
        assertEquals(0, quality("SportsHD"))
        assertEquals(0, quality("Unknown"))
        assertEquals(0, quality("bbc one"))
    }

    @Test
    fun aProviderQualitySuffixStillCounts() {
        // HD2 and SD1 are how many providers name their higher-tier copies of the same
        // channel; ignoring them would pick between copies arbitrarily.
        assertEquals(720, quality("HD2"))
        assertEquals(720, quality("HD24"))
        assertEquals(480, quality("SD1"))
        assertEquals(2160, quality("UHD1"))
    }

    @Test
    fun theHigherResolutionWinsWhenALabelMentionsTwo() {
        // "FHD 1080" must not be scored as plain HD.
        assertEquals(1080, quality("FHD 1080"))
        assertEquals(2160, quality("4K HDR 1080"))
    }

    @Test
    fun aLabelWithNoQualitySortsLastButIsNotExcluded() {
        // A link with an unhelpful name is still better than no channel at all, so this
        // is a ranking of zero rather than a rejection.
        assertEquals(0, quality("Source"))
        assertTrue(quality("Source") < quality("SD"))
    }
}
