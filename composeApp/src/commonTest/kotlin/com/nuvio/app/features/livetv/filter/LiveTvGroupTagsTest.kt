package com.nuvio.app.features.livetv.filter

import com.nuvio.app.features.livetv.LiveTvChannel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A tag taken from a group title matches whole segments and whole words, never substrings.
 *
 * The failure this prevents is quiet: a substring rule hides "Arena Sports" when the user
 * selected "AR", and nothing anywhere says why their channel vanished.
 */
class LiveTvGroupTagsTest {

    private fun channel(id: String, group: String?, playlist: String? = "p1") = LiveTvChannel(
        id = id,
        name = "Channel $id",
        streamUrl = "http://x.test/$id.ts",
        group = group,
        playlistId = playlist,
    )

    @Test
    fun aSegmentAndAWordAreBothTags() {
        val tokens = LiveTvGroupTags.rawTokens("US | Entertainment")
        assertEquals(setOf("US", "Entertainment"), tokens)
    }

    @Test
    fun multiWordSegmentsContributeEachWord() {
        assertEquals(
            setOf("United States", "United", "States", "Sports"),
            LiveTvGroupTags.rawTokens("United States | Sports"),
        )
    }

    @Test
    fun aSuffixWordIsStillAWord() {
        // "Sky Sports AR" - the language marker is the last word, not a segment.
        assertTrue(LiveTvGroupTags.rawTokens("Sky Sports AR").contains("AR"))
    }

    @Test
    fun aSubstringIsNotATag() {
        // The whole point: "AR" must not match "Arena".
        val matcher = LiveTvGroupTags.Matcher(setOf("AR"))
        assertTrue(matcher.matches("AR | Arabic"))
        assertTrue(matcher.matches("Sky Sports AR"))
        assertFalse(matcher.matches("Arena Sports"))
        assertFalse(matcher.matches("Star Movies"))
    }

    @Test
    fun matchingIsCaseAndSpaceInsensitive() {
        val matcher = LiveTvGroupTags.Matcher(setOf("  united STATES "))
        assertTrue(matcher.matches("United   States | Sports"))
    }

    @Test
    fun anEmptyFilterMatchesNothing() {
        // No selection must never hide anything - including when a group is null.
        assertFalse(LiveTvGroupTags.Matcher(emptySet()).matches("Anything"))
        assertFalse(LiveTvGroupTags.Matcher(emptySet()).matches(null))
        assertFalse(LiveTvGroupTags.Matcher(setOf("AR")).matches(null))
    }

    @Test
    fun aBlankGroupHasNoTags() {
        assertTrue(LiveTvGroupTags.rawTokens("").isEmpty())
        assertTrue(LiveTvGroupTags.rawTokens("   ").isEmpty())
    }

    @Test
    fun qualityWordsAreNotOfferedAsTags() {
        // "HD" and "4K" appear in nearly every group title and would hide most of the list.
        val tags = LiveTvGroupTags.scan(
            listOf(channel("1", "US | HD"), channel("2", "UK | 4K"), channel("3", "US | SD")),
        ).map { it.label.lowercase() }
        assertFalse("hd" in tags)
        assertFalse("4k" in tags)
        assertFalse("sd" in tags)
        assertTrue("us" in tags)
    }

    @Test
    fun theScanCountsChannelsAndGroups() {
        val tags = LiveTvGroupTags.scan(
            listOf(
                channel("1", "US | Entertainment"),
                channel("2", "US | Sports"),
                channel("3", "UK | News"),
            ),
        ).associateBy { it.label }
        // "US" covers two channels in two groups; ordering puts the biggest first.
        assertEquals(2, tags["US"]?.channelCount)
        assertEquals(2, tags["US"]?.groupCount)
        assertEquals(
            listOf("US"),
            LiveTvGroupTags.scan(
                listOf(channel("1", "US | A"), channel("2", "US | B"), channel("3", "UK | C")),
            ).take(1).map { it.label },
        )
    }

    @Test
    fun theGroupIdIsScopedToItsPlaylist() {
        // Two playlists with a group called "Sports" must not share a group id.
        assertEquals("p1::Sports", LiveTvGroupTags.groupIdOf(channel("1", "Sports", playlist = "p1")))
        assertEquals("p2::Sports", LiveTvGroupTags.groupIdOf(channel("1", "Sports", playlist = "p2")))
        assertEquals("Sports", LiveTvGroupTags.groupIdOf(channel("1", "Sports", playlist = null)))
    }
}
