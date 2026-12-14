package com.nuvio.app.features.livetv.filter

import com.nuvio.app.features.livetv.LiveTvChannel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/**
 * A viewer's own names surviving a refresh, and provider decoration being stripped without
 * touching what they chose themselves.
 *
 * Both of these are the same promise: the list belongs to the person watching it, not to
 * whichever provider last rewrote its playlist.
 */
class ChannelDisplayOverridesTest {

    private fun channel(
        id: String,
        name: String,
        group: String? = "US | Sports",
        playlist: String? = "p1",
        number: Int? = null,
    ) = LiveTvChannel(
        id = id,
        name = name,
        streamUrl = "http://x.test/$id.ts",
        group = group,
        playlistId = playlist,
        channelNumber = number,
    )

    @Test
    fun withNoOverridesAndNoCleaningTheListIsReturnedUnchanged() {
        // The common case: this must not copy or allocate a large playlist for nothing.
        val channels = listOf(channel("1", "ESPN"), channel("2", "CNN"))
        val result = applyChannelDisplayOverrides(
            channels,
            ChannelDisplayOverrides(),
            ChannelNameCleaning(),
        )
        assertSame(channels, result)
    }

    @Test
    fun aRenameSurvivesTheProviderRenamingTheChannel() {
        // The id comes from the stream URL, which does not change when the provider renames.
        val result = applyChannelDisplayOverrides(
            listOf(channel("1", "ESPN HD (2026)")),
            ChannelDisplayOverrides(channelNames = mapOf("1" to "My ESPN")),
            ChannelNameCleaning(),
        )
        assertEquals("My ESPN", result.single().name)
    }

    @Test
    fun cleaningAppliesToNamesTheViewerDidNotChoose() {
        val result = applyChannelDisplayOverrides(
            listOf(channel("1", "USA: ESPN HD"), channel("2", "USA: CNN HD")),
            ChannelDisplayOverrides(channelNames = mapOf("2" to "News")),
            ChannelNameCleaning(removals = "USA, HD"),
        )
        assertEquals(listOf("ESPN", "News"), result.map { it.name })
    }

    @Test
    fun aChosenNameIsNeverCleanedAfterwards() {
        // Someone who renames a channel to "USA HD" means it. Cleaning their name would be
        // the list overriding its owner.
        val result = applyChannelDisplayOverrides(
            listOf(channel("1", "ESPN")),
            ChannelDisplayOverrides(channelNames = mapOf("1" to "USA HD")),
            ChannelNameCleaning(removals = "USA, HD"),
        )
        assertEquals("USA HD", result.single().name)
    }

    @Test
    fun aChosenNumberWinsAndOthersAreUntouched() {
        val result = applyChannelDisplayOverrides(
            listOf(channel("1", "A", number = 5), channel("2", "B", number = 6)),
            ChannelDisplayOverrides(channelNumbers = mapOf("1" to 101)),
            ChannelNameCleaning(),
        )
        assertEquals(listOf(101, 6), result.map { it.channelNumber })
    }

    @Test
    fun aChosenGroupNameAndLogoApply() {
        val result = applyChannelDisplayOverrides(
            listOf(channel("1", "A")),
            ChannelDisplayOverrides(
                groupNames = mapOf("p1::US | Sports" to "Sport"),
                channelLogos = mapOf("1" to "http://x.test/logo.png"),
            ),
            ChannelNameCleaning(),
        )
        assertEquals("Sport", result.single().group)
        assertEquals("http://x.test/logo.png", result.single().logoUrl)
    }

    @Test
    fun groupCleaningIsOptIn() {
        val channels = listOf(channel("1", "A", group = "USA | Sports"))
        // Off by default: only channel names are cleaned.
        val off = applyChannelDisplayOverrides(
            channels,
            ChannelDisplayOverrides(),
            ChannelNameCleaning(removals = "USA"),
        )
        assertEquals("USA | Sports", off.single().group)
        val on = applyChannelDisplayOverrides(
            channels,
            ChannelDisplayOverrides(),
            ChannelNameCleaning(removals = "USA", cleanGroupNames = true),
        )
        assertEquals("Sports", on.single().group)
    }

    @Test
    fun aRenamedGroupKeepsItsNameEvenWhenGroupCleaningIsOn() {
        val result = applyChannelDisplayOverrides(
            listOf(channel("1", "A", group = "USA | Sports")),
            ChannelDisplayOverrides(groupNames = mapOf("p1::USA | Sports" to "My Sports")),
            ChannelNameCleaning(removals = "USA", cleanGroupNames = true),
        )
        assertEquals("My Sports", result.single().group)
    }

    @Test
    fun spacePrefixesAreMeasuredPerPlaylist() {
        // Playlist p1 uses "USA " as a prefix (five channels); p2 has a channel genuinely
        // called "USA Network" and must keep it.
        val p1 = (1..5).map { channel("a$it", "USA Channel $it", group = "G", playlist = "p1") }
        val p2 = listOf(channel("b1", "USA Network", group = "G", playlist = "p2"))
        val result = applyChannelDisplayOverrides(
            p1 + p2,
            ChannelDisplayOverrides(),
            ChannelNameCleaning(removals = "USA"),
        )
        assertEquals("Channel 1", result.first().name)
        assertEquals("USA Network", result.last().name)
    }

    @Test
    fun aUngroupedChannelIsLeftAlone() {
        val result = applyChannelDisplayOverrides(
            listOf(channel("1", "USA: ESPN HD", group = null)),
            ChannelDisplayOverrides(),
            ChannelNameCleaning(removals = "USA, HD", cleanGroupNames = true),
        )
        assertEquals("ESPN", result.single().name)
        assertEquals(null, result.single().group)
    }
}
