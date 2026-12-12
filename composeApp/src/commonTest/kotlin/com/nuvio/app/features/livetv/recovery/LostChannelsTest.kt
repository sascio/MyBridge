package com.nuvio.app.features.livetv.recovery

import com.nuvio.app.features.livetv.LiveTvChannel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A channel that moves is not a channel the viewer deleted.
 *
 * Favourites, recents and "last watched" are stored against the channel id, which comes
 * from the stream URL. When a provider re-hosts a stream, renames an entry or bumps its
 * quality tier, the same channel returns with a new id. Everything the viewer attached to
 * it would be orphaned. These tests are about *not* losing that - and about not
 * inventing a match when the evidence is unclear.
 */
class LostChannelsTest {

    private fun channel(
        id: String,
        name: String = id,
        url: String = "http://host/$id.ts",
        epgId: String? = null,
        playlistId: String? = "p1",
    ) = LiveTvChannel(
        id = id,
        name = name,
        streamUrl = url,
        epgId = epgId,
        playlistId = playlistId,
    )

    // --- name normalisation -------------------------------------------------

    @Test
    fun qualityAndDuplicateMarkersAreNotPartOfAChannelsIdentity() {
        val expected = "bbc one"
        listOf("BBC One", "BBC One HD", "BBC One FHD", "BBC One (4K)", "BBC One [UHD]", "BBC One #2")
            .forEach { assertEquals(expected, LostChannels.normalizeName(it), "for '$it'") }
    }

    @Test
    fun aStackedMarkerIsStillStripped() {
        // Some providers write "Channel HD HEVC" or "Channel 4K #3".
        assertEquals("bbc one", LostChannels.normalizeName("BBC One HD HEVC"))
        assertEquals("bbc one", LostChannels.normalizeName("BBC One 4K #3"))
    }

    @Test
    fun aDistinctNameIsNotReducedToNothing() {
        assertEquals("sky sports f1", LostChannels.normalizeName("Sky Sports F1"))
        assertEquals("news 24", LostChannels.normalizeName("News 24"))
    }

    @Test
    fun collisionWithAnHdSuffixAndARealChannelAreStillDifferentNames() {
        assertEquals("bbc one", LostChannels.normalizeName("BBC One HD"))
        assertEquals("bbc one hd2", LostChannels.normalizeName("BBC One HD2"))
    }

    // --- recovery -----------------------------------------------------------

    @Test
    fun aChannelWhoseStreamUrlChangedIsRecoveredByItsGuideId() {
        // The common real case: same channel, new host.
        val before = listOf(channel("old", name = "BBC One", url = "http://a/1.ts", epgId = "bbc1"))
        val after = listOf(channel("new", name = "BBC One", url = "http://b/1.ts", epgId = "bbc1"))
        val recovered = LostChannels.recover(setOf("old"), before, after)
        assertEquals(1, recovered.size)
        assertEquals("new", recovered.single().channel.id)
        assertEquals(LostChannels.MatchReason.SAME_EPG_ID, recovered.single().reason)
    }

    @Test
    fun aQualityTierBumpIsRecoveredByName() {
        val before = listOf(channel("old", name = "BBC One", epgId = null))
        val after = listOf(channel("new", name = "BBC One HD", url = "http://b/1.ts", epgId = null))
        val recovered = LostChannels.recover(setOf("old"), before, after)
        assertEquals("new", recovered.single().channel.id)
        assertEquals(LostChannels.MatchReason.SAME_NAME, recovered.single().reason)
    }

    @Test
    fun anIdenticalStreamUnderANewIdIsRecovered() {
        val before = listOf(channel("old", url = "http://a/1.ts"))
        val after = listOf(channel("new", url = "http://a/1.ts"))
        val recovered = LostChannels.recover(setOf("old"), before, after)
        assertEquals(LostChannels.MatchReason.SAME_STREAM, recovered.single().reason)
    }

    @Test
    fun anAmbiguousNameIsNotMatched() {
        // Two channels called "News" - attaching the favourite to either would be a
        // guess, and a wrong guess is worse than no match.
        val before = listOf(channel("old", name = "News", epgId = null))
        val after = listOf(
            channel("a", name = "News", url = "http://a/1.ts", epgId = null),
            channel("b", name = "News", url = "http://b/1.ts", epgId = null),
        )
        assertTrue(LostChannels.recover(setOf("old"), before, after).isEmpty())
    }

    @Test
    fun aDuplicateGuideIdIsNotMatched() {
        val before = listOf(channel("old", name = "BBC", epgId = "bbc1"))
        val after = listOf(
            channel("a", url = "http://a/1.ts", epgId = "bbc1"),
            channel("b", url = "http://b/1.ts", epgId = "bbc1"),
        )
        assertTrue(LostChannels.recover(setOf("old"), before, after).isEmpty())
    }

    @Test
    fun aChannelIsNeverMatchedAcrossPlaylists() {
        // The same name in a different playlist is a different source.
        val before = listOf(channel("old", name = "BBC One", playlistId = "p1"))
        val after = listOf(channel("new", name = "BBC One", url = "http://b/1.ts", playlistId = "p2"))
        assertTrue(LostChannels.recover(setOf("old"), before, after).isEmpty())
    }

    @Test
    fun oneChannelCannotSatisfyTwoLostIds() {
        val before = listOf(
            channel("old1", name = "A", epgId = null),
            channel("old2", name = "A", epgId = null),
        )
        val after = listOf(channel("new", name = "A", url = "http://b/1.ts", epgId = null))
        val recovered = LostChannels.recover(setOf("old1", "old2"), before, after)
        assertEquals(1, recovered.size, "only one of the two can claim it")
    }

    @Test
    fun aChannelStillPresentIsNotTreatedAsLost() {
        val before = listOf(channel("same"))
        assertTrue(LostChannels.recover(setOf("same"), before, before).isEmpty())
    }

    @Test
    fun anIdWithNoRecordedChannelIsSkippedRatherThanGuessed() {
        // Without the previous entry there is no name or guide id to match on.
        val after = listOf(channel("new"))
        assertTrue(LostChannels.recover(setOf("unknown"), emptyList(), after).isEmpty())
    }

    // --- what the viewer is told -------------------------------------------

    @Test
    fun aMovedChannelIsNotReportedAsRemoved() {
        // Telling someone their channel was removed when it merely moved would teach
        // them to ignore the message.
        val before = listOf(channel("old", name = "BBC One", epgId = "bbc1"))
        val after = listOf(channel("new", name = "BBC One", url = "http://b/1.ts", epgId = "bbc1"))
        val change = channelListChange(before, after)
        assertTrue(change.removed.isEmpty())
        assertEquals(1, change.recovered.size)
        assertEquals(1, change.added.size)
    }

    @Test
    fun aGenuinelyRemovedChannelIsReported() {
        val before = listOf(channel("gone", name = "Gone"), channel("kept", name = "Kept"))
        val after = listOf(channel("kept", name = "Kept"))
        val change = channelListChange(before, after)
        assertEquals(listOf("gone"), change.removed.map { it.id })
        assertTrue(change.isMeaningful)
    }

    @Test
    fun anUnchangedListReportsNothing() {
        val list = listOf(channel("a"), channel("b"))
        val change = channelListChange(list, list)
        assertTrue(change.added.isEmpty())
        assertTrue(change.removed.isEmpty())
        assertTrue(change.recovered.isEmpty())
        assertTrue(!change.isMeaningful)
    }

    // --- preserving what the user attached ---------------------------------

    @Test
    fun favouritesFollowTheChannelWhenItMoves() {
        val before = listOf(channel("old", name = "BBC One", epgId = "bbc1"))
        val after = listOf(channel("new", name = "BBC One", url = "http://b/1.ts", epgId = "bbc1"))
        val recovered = LostChannels.recover(setOf("old"), before, after)
        val restored = restoreChannelIds(
            favoriteChannelIds = setOf("old", "other-gone"),
            recentChannelIds = listOf("old"),
            lastWatchedChannelId = "old",
            recovered = recovered,
            available = after,
        )
        assertEquals(setOf("new"), restored.favoriteChannelIds)
        assertEquals(listOf("new"), restored.recentChannelIds)
        assertEquals("new", restored.lastWatchedChannelId)
    }

    @Test
    fun aFavouriteForAChannelThatIsTrulyGoneIsDroppedRatherThanLeftDangling() {
        val restored = restoreChannelIds(
            favoriteChannelIds = setOf("vanished"),
            recentChannelIds = emptyList(),
            lastWatchedChannelId = "vanished",
            recovered = emptyList(),
            available = emptyList(),
        )
        // With nothing recovered the ids are left untouched only when there is nothing
        // to act on; here the channel is unrecoverable, so it must not pretend to exist.
        assertNull(restored.lastWatchedChannelId)
        assertTrue(restored.favoriteChannelIds.isEmpty())
    }

    @Test
    fun recentsKeepTheirOrderAfterRemapping() {
        val before = listOf(
            channel("a", name = "A", epgId = "a"),
            channel("b", name = "B", epgId = "b"),
        )
        val after = listOf(
            channel("a2", name = "A", url = "http://n/a.ts", epgId = "a"),
            channel("b2", name = "B", url = "http://n/b.ts", epgId = "b"),
        )
        val recovered = LostChannels.recover(setOf("a", "b"), before, after)
        val restored = restoreChannelIds(
            favoriteChannelIds = emptySet(),
            recentChannelIds = listOf("b", "a"),
            lastWatchedChannelId = null,
            recovered = recovered,
            available = after,
        )
        assertEquals(listOf("b2", "a2"), restored.recentChannelIds)
    }

    @Test
    fun recoveryIsANoOpWhenNothingWasLost() {
        val available = listOf(channel("a"))
        val restored = restoreChannelIds(
            favoriteChannelIds = setOf("a"),
            recentChannelIds = listOf("a"),
            lastWatchedChannelId = "a",
            recovered = emptyList(),
            available = available,
        )
        assertEquals(setOf("a"), restored.favoriteChannelIds)
        assertEquals(listOf("a"), restored.recentChannelIds)
        assertEquals("a", restored.lastWatchedChannelId)
    }
}
