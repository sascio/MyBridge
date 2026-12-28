package com.nuvio.app.features.livetv

import com.nuvio.app.features.livetv.filter.ChannelDisplayOverrides
import com.nuvio.app.features.livetv.filter.ChannelNameCleaning
import com.nuvio.app.features.livetv.filter.LiveTvChannelSort
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The grid's own filter, with the hiding and naming rules wired in.
 *
 * The policy classes are tested on their own elsewhere; what is tested here is that the
 * grid actually *uses* them. A policy that nothing calls is not a feature, which is the
 * failure this branch has had to fix more than once.
 */
class LiveTvFilterWiringTest {

    private fun channel(
        id: String,
        name: String,
        group: String? = "News",
        playlist: String? = "p1",
    ) = LiveTvChannel(
        id = id,
        name = name,
        streamUrl = "http://x.test/$id.ts",
        group = group,
        playlistId = playlist,
    )

    private fun filter(
        state: LiveTvUiState,
        mode: LiveTvChannelFilterMode = LiveTvChannelFilterMode.All,
        category: String? = null,
        query: String = "",
    ) = filterLiveTvChannels(
        channels = state.channels,
        favoriteChannelIds = state.favoriteChannelIds,
        recentChannelIds = state.recentChannelIds,
        filterMode = mode,
        selectedCategoryName = category,
        searchQuery = query,
        uncategorizedGroupName = "Uncategorised",
        rules = state.visibilityRules(),
    )

    private val channels = listOf(
        channel("1", "BBC One", group = "UK | News"),
        channel("2", "CNN", group = "US | News"),
        channel("3", "ESPN", group = "US | Sports"),
        channel("4", "Al Jazeera", group = "AR | News"),
    )

    @Test
    fun byDefaultTheListKeepsTheOrderThePlaylistDeclared() {
        // The provider's order is meaningful - it is how the playlist was authored - so it is
        // the default. Sorting by name is a choice the viewer makes.
        val result = filter(LiveTvUiState(channels = channels))
        assertEquals(listOf("BBC One", "CNN", "ESPN", "Al Jazeera"), result.map { it.name })
    }

    @Test
    fun sortingByNameIsOptIn() {
        val result = filter(
            LiveTvUiState(channels = channels, channelSort = LiveTvChannelSort.NAME),
        )
        assertEquals(listOf("Al Jazeera", "BBC One", "CNN", "ESPN"), result.map { it.name })
    }

    @Test
    fun aHiddenChannelIsRemovedFromTheGrid() {
        val result = filter(LiveTvUiState(channels = channels, hiddenChannelIds = setOf("2")))
        // What this test is about is that the channel is gone. Ordering has its own tests
        // (playlistOrderIgnoresAGroupThatWouldOtherwiseSortFirst, sortingByNameIsOptIn), so
        // asserting an exact list here would make an ordering change look like a hiding
        // failure - which is exactly how this test misled me.
        assertEquals(
            setOf("BBC One", "ESPN", "Al Jazeera"),
            result.map { it.name }.toSet(),
            "hidden channel should be absent, got ${result.map { it.name }}",
        )
    }

    @Test
    fun aHiddenGroupIsRemovedFromTheGrid() {
        val result = filter(LiveTvUiState(channels = channels, hiddenGroupIds = setOf("UK | News")))
        assertEquals(
            setOf("CNN", "ESPN", "Al Jazeera"),
            result.map { it.name }.toSet(),
            "the hidden group's only channel should be absent, got ${result.map { it.name }}",
        )
    }

    @Test
    fun aHiddenPlaylistIsRemovedFromTheGrid() {
        val mixed = channels + channel("5", "Sky News", group = "UK | News", playlist = "p2")
        val result = filter(LiveTvUiState(channels = mixed, hiddenPlaylistIds = setOf("p2")))
        assertEquals(
            setOf("BBC One", "CNN", "ESPN", "Al Jazeera"),
            result.map { it.name }.toSet(),
            "the hidden playlist's channel should be absent, got ${result.map { it.name }}",
        )
    }

    @Test
    fun aHiddenTagRemovesMatchingGroups() {
        val result = filter(LiveTvUiState(channels = channels, hiddenGroupTags = setOf("AR")))
        assertEquals(listOf("BBC One", "CNN", "ESPN"), result.map { it.name })
    }

    @Test
    fun aCleanedNameIsWhatSearchMatches() {
        // The viewer sees "BBC One" decorated as "UK: BBC One HD"; searching for what they
        // read must find it.
        val decorated = listOf(channel("1", "UK: BBC One HD", group = "UK | News"))
        val state = LiveTvUiState(
            channels = decorated,
            nameCleaning = ChannelNameCleaning(removals = "UK, HD"),
        )
        assertEquals(listOf("BBC One"), filter(state).map { it.name })
        assertEquals(listOf("BBC One"), filter(state, query = "bbc").map { it.name })
    }

    @Test
    fun aRenamedChannelIsSearchableUnderItsOwnName() {
        val state = LiveTvUiState(
            channels = channels,
            displayOverrides = ChannelDisplayOverrides(channelNames = mapOf("3" to "My Sport")),
        )
        // The channel's displayed name is the one that was chosen, so that is what a search
        // must match - not the provider's original.
        assertEquals(listOf("My Sport"), filter(state, query = "my sport").map { it.name })
    }

    @Test
    fun theCategoryFilterUsesTheDisplayedGroupName() {
        val state = LiveTvUiState(
            channels = channels,
            displayOverrides = ChannelDisplayOverrides(groupNames = mapOf("p1::US | Sports" to "Sport")),
        )
        val result = filter(state, mode = LiveTvChannelFilterMode.Category, category = "Sport")
        assertEquals(listOf("ESPN"), result.map { it.name })
    }

    @Test
    fun groupOverridesDoNotDefeatHiddenProviderGroups() {
        val state = LiveTvUiState(
            channels = channels,
            hiddenGroupIds = setOf("p1::US | Sports"),
            displayOverrides = ChannelDisplayOverrides(groupNames = mapOf("p1::US | Sports" to "Sport")),
        )
        assertEquals(listOf("BBC One", "CNN", "Al Jazeera"), filter(state).map { it.name })
    }

    @Test
    fun playlistOrderIgnoresAGroupThatWouldOtherwiseSortFirst() {
        // Hiding must not disturb the remaining order.
        val state = LiveTvUiState(
            channels = channels,
            channelSort = LiveTvChannelSort.PLAYLIST,
            hiddenChannelIds = setOf("4"),
        )
        assertEquals(listOf("BBC One", "CNN", "ESPN"), filter(state).map { it.name })
    }

    @Test
    fun recentsStayInRecencyOrderRegardlessOfSort() {
        val state = LiveTvUiState(
            channels = channels,
            recentChannelIds = listOf("3", "1"),
            channelSort = LiveTvChannelSort.NAME,
        )
        val result = filter(state, mode = LiveTvChannelFilterMode.Recents)
        assertEquals(listOf("ESPN", "BBC One"), result.map { it.name })
    }

    @Test
    fun favouritesStillWorkTogetherWithHiding() {
        // Favourites survive group-tag filters, but a directly hidden channel does not.
        val state = LiveTvUiState(
            channels = channels,
            favoriteChannelIds = setOf("2", "3"),
            hiddenGroupTags = setOf("US"),
            hiddenChannelIds = setOf("2"),
        )
        val result = filter(state, mode = LiveTvChannelFilterMode.Favorites)
        assertEquals(listOf("ESPN"), result.map { it.name })
    }
}
