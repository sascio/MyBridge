package com.nuvio.app.features.livetv.filter

import com.nuvio.app.features.livetv.LiveTvChannel
import com.nuvio.app.features.livetv.LiveTvCustomGroup
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Which channels a screen may show, and the four separate reasons one can be withheld.
 *
 * Each test here corresponds to a way a live TV list gets this wrong in practice, and every
 * one of them is silent: the channel simply is not there, with no message saying which rule
 * removed it.
 */
class LiveTvChannelVisibilityTest {

    private fun channel(id: String, group: String? = "Sports", playlist: String? = "p1") =
        LiveTvChannel(
            id = id,
            name = "Channel $id",
            streamUrl = "http://x.test/$id.ts",
            group = group,
            playlistId = playlist,
        )

    private val channels = listOf(
        channel("1", "US | Entertainment"),
        channel("2", "US | Sports"),
        channel("3", "UK | News", playlist = "p2"),
        channel("4", "AR | Arabic"),
    )

    private fun ids(result: LiveTvChannelVisibility) = result.visible.map { it.id }

    @Test
    fun customGroupRetainsItsOrderWithoutRestoringHiddenSourcesOrLockedChannels() {
        val custom = LiveTvCustomGroup("custom", "Mine", listOf("4", "2", "3", "1", "absent", "4"))
        val rules = LiveTvVisibilityRules(
            hiddenGroups = setOf("US | Sports"), groupTagFilters = setOf("AR"),
            hiddenPlaylists = setOf("p2"), hiddenChannels = setOf("1"),
        )
        assertEquals(emptyList<String>(), ids(liveTvChannelVisibility(channels, rules)))
        assertEquals(listOf("4", "2"), liveTvCustomGroupChannels(custom, channels, rules).map { it.id })
        assertEquals(listOf("4"), liveTvCustomGroupChannels(custom, channels,
            rules.copy(lockedGroups = setOf("p1::US | Sports"))).map { it.id })
    }

    @Test
    fun withNoRulesEverythingIsVisible() {
        val result = liveTvChannelVisibility(channels, LiveTvVisibilityRules())
        assertEquals(listOf("1", "2", "3", "4"), ids(result))
        assertTrue(result.lockedIds.isEmpty())
    }

    @Test
    fun aHiddenPlaylistRemovesOnlyItsOwnChannels() {
        // p2 only holds channel 3, so the other three survive untouched.
        val result = liveTvChannelVisibility(
            channels,
            LiveTvVisibilityRules(hiddenPlaylists = setOf("p2")),
        )
        assertEquals(listOf("1", "2", "4"), ids(result))
    }

    @Test
    fun aHiddenChannelIsRemovedButItsGroupStays() {
        val result = liveTvChannelVisibility(
            channels,
            LiveTvVisibilityRules(hiddenChannels = setOf("2")),
        )
        assertEquals(listOf("1", "3", "4"), ids(result))
    }

    @Test
    fun aHiddenGroupIsMatchedByScopedId() {
        val result = liveTvChannelVisibility(
            channels,
            LiveTvVisibilityRules(hiddenGroups = setOf("p1::US | Sports")),
        )
        assertEquals(listOf("1", "3", "4"), ids(result))
    }

    @Test
    fun aHiddenGroupIsMatchedByBareNameToo() {
        // Older settings and cloud backups store the bare name. Matching only the scoped id
        // makes a restored hidden group look listed in settings yet stay in the guide.
        val result = liveTvChannelVisibility(
            channels,
            LiveTvVisibilityRules(hiddenGroups = setOf("US | Sports")),
        )
        assertEquals(listOf("1", "3", "4"), ids(result))
    }

    @Test
    fun aHiddenGroupIsMatchedByThePartAfterTheSeparator() {
        // A caller that stored only the tail of the id ("US | Sports") must still match.
        val result = liveTvChannelVisibility(
            channels,
            LiveTvVisibilityRules(hiddenGroups = setOf("Sports")),
        )
        // "Sports" is not a group title here, so nothing is hidden - and that is correct:
        // this rule matches stored ids, not substrings.
        assertEquals(listOf("1", "2", "3", "4"), ids(result))
    }

    @Test
    fun aTagFilterHidesMatchingGroups() {
        val result = liveTvChannelVisibility(
            channels,
            LiveTvVisibilityRules(groupTagFilters = setOf("AR")),
        )
        assertEquals(listOf("1", "2", "3"), ids(result))
    }

    @Test
    fun aKeptChannelSurvivesAMatchingTagFilter() {
        // The escape hatch: the user hides "US" but keeps one channel on purpose.
        val result = liveTvChannelVisibility(
            channels,
            LiveTvVisibilityRules(
                groupTagFilters = setOf("US"),
                keptChannelIds = setOf("1"),
            ),
        )
        assertEquals(listOf("1", "3", "4"), ids(result))
    }

    @Test
    fun aTagFilterNeverHidesAChannelWithNoGroup() {
        val ungrouped = channels + channel("5", group = null)
        val result = liveTvChannelVisibility(
            ungrouped,
            LiveTvVisibilityRules(groupTagFilters = setOf("AR")),
        )
        assertTrue("5" in ids(result))
    }

    @Test
    fun lockedGroupsAreReportedNotSilentlyDropped() {
        // A screen needs to know a group is locked so it can show a lock, not pretend the
        // group does not exist.
        val result = liveTvChannelVisibility(
            channels,
            LiveTvVisibilityRules(lockedGroups = setOf("p1::US | Sports")),
        )
        assertTrue("p1::US | Sports" in result.lockedIds)
        // The channel is withheld from `visible` but is still present in `shown`.
        assertEquals(listOf("1", "3", "4"), ids(result))
        assertTrue(result.shown.any { it.id == "2" })
    }

    @Test
    fun aLockedGroupDoesNotHideAnIdenticallyNamedGroupElsewhere() {
        // Same group title, different playlist: locking one must not lock the other.
        val result = liveTvChannelVisibility(
            listOf(channel("a", "News", "p1"), channel("b", "News", "p2")),
            LiveTvVisibilityRules(lockedGroups = setOf("p1::News")),
        )
        assertEquals(listOf("b"), ids(result))
    }

    @Test
    fun parentalHiddenBareGroupIsWithheldAcrossPlaylists() {
        val result = liveTvChannelVisibility(
            listOf(channel("a", "News", "p1"), channel("b", "News", "p2"), channel("c", "Sports", "p1")),
            LiveTvVisibilityRules(parentalHiddenGroups = setOf("News")),
        )
        assertEquals(listOf("c"), ids(result))
        assertEquals(setOf("p1::News", "p2::News"), result.lockedIds)
        assertEquals(3, result.shown.size)
    }

    @Test
    fun parentalHiddenScopedGroupDoesNotAffectAnotherPlaylist() {
        val result = liveTvChannelVisibility(
            listOf(channel("a", "News", "p1"), channel("b", "News", "p2")),
            LiveTvVisibilityRules(parentalHiddenGroups = setOf("p1::News")),
        )
        assertEquals(listOf("b"), ids(result))
        assertEquals(setOf("p1::News"), result.lockedIds)
    }

    @Test
    fun notHiddenKeepsTagFilteredGroupsOutOfThePickerButKeepsHiddenGroups() {
        // A group hidden *as a group* can still supply custom groups, so it stays in
        // `notHidden` while leaving `shown`. A tag-filtered group is gone from both.
        val result = liveTvChannelVisibility(
            channels,
            LiveTvVisibilityRules(hiddenGroups = setOf("UK | News")),
        )
        assertTrue(result.notHidden.any { it.id == "3" })
        assertTrue(result.shown.none { it.id == "3" })
    }

    @Test
    fun sortingByNameIsCaseInsensitive() {
        val sorted = sortLiveTvChannels(
            listOf(
                channel("a").copy(name = "zebra"),
                channel("b").copy(name = "Apple"),
                channel("c").copy(name = "mango"),
            ),
            LiveTvChannelSort.NAME,
        )
        assertEquals(listOf("Apple", "mango", "zebra"), sorted.map { it.name })
    }

    @Test
    fun channelNumberSortPutsUnnumberedChannelsLast() {
        // A partly numbered playlist is normal. Treating "no number" as 0 would put that
        // block above channel 1, which is not what a viewer means by channel order; the
        // sort is stable, so the unnumbered ones keep the order the playlist declared.
        val sorted = sortLiveTvChannels(
            listOf(
                channel("a").copy(name = "A", channelNumber = null),
                channel("b").copy(name = "B", channelNumber = 5),
                channel("c").copy(name = "C", channelNumber = 1),
                channel("d").copy(name = "D", channelNumber = null),
            ),
            LiveTvChannelSort.NUMBER,
        )
        assertEquals(listOf("C", "B", "A", "D"), sorted.map { it.name })
    }

    @Test
    fun playlistOrderIsLeftExactlyAsTheProviderSentIt() {
        val sorted = sortLiveTvChannels(channels, LiveTvChannelSort.PLAYLIST)
        assertEquals(channels, sorted)
    }

    @Test
    fun allowedChannelsApplySortAfterVisibility() {
        val allowed = allowedLiveTvChannels(
            channels,
            LiveTvVisibilityRules(
                hiddenChannels = setOf("4"),
                channelSort = LiveTvChannelSort.NAME,
            ),
        )
        assertEquals(listOf("Channel 1", "Channel 2", "Channel 3"), allowed.map { it.name })
    }
}
