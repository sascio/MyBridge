package com.nuvio.app.features.livetv.multiview

import com.nuvio.app.features.livetv.LiveTvChannel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Multiview selection rules. The bugs that matter here are duplicates (the same
 * stream decoded twice), silent audio (a grid that looks live but sounds dead),
 * and layout churn (tiles jumping when one is removed).
 */
class LiveTvMultiviewModelTest {

    private fun channel(id: String) = LiveTvChannel(
        id = id,
        name = "Channel $id",
        streamUrl = "https://example.test/$id.m3u8",
    )

    private fun stateOf(vararg ids: String): LiveTvMultiviewState =
        ids.fold(LiveTvMultiviewState()) { state, id -> addMultiviewChannel(state, channel(id)) }

    @Test
    fun channelsFillTheLowestFreeSlots() {
        val state = stateOf("a", "b", "c")
        assertEquals(listOf(0, 1, 2), state.tiles.map { it.slot })
    }

    @Test
    fun theSameChannelCannotBeAddedTwice() {
        val once = stateOf("a")
        val twice = addMultiviewChannel(once, channel("a"))
        assertSame(once, twice)
        assertEquals(1, twice.size)
    }

    @Test
    fun theGridStopsAtFourTiles() {
        val full = stateOf("a", "b", "c", "d")
        assertTrue(full.isFull)

        val overflow = addMultiviewChannel(full, channel("e"))
        assertSame(full, overflow)
        assertFalse(overflow.channelIds().contains("e"))
    }

    @Test
    fun removingAMiddleTileLeavesTheOthersInPlace() {
        val state = stateOf("a", "b", "c")
        val after = removeMultiviewTile(state, slot = 1)

        // Slot 2 must stay slot 2: re-flowing would move the user's tile out from
        // under a finger that is already reaching for it.
        assertEquals(listOf(0, 2), after.tiles.map { it.slot })
        assertEquals(setOf("a", "c"), after.channelIds())
    }

    @Test
    fun aNewChannelReusesTheFreedSlot() {
        val state = removeMultiviewTile(stateOf("a", "b", "c"), slot = 1)
        val readded = addMultiviewChannel(state, channel("d"))
        assertEquals(listOf(0, 1, 2), readded.tiles.map { it.slot })
        assertEquals(setOf("a", "c", "d"), readded.channelIds())
    }

    @Test
    fun removingTheAudibleTileMovesAudioRatherThanSilencingIt() {
        val state = setMultiviewAudioSlot(stateOf("a", "b"), slot = 1)
        assertEquals("b", state.audioTile?.channel?.id)

        val after = removeMultiviewTile(state, slot = 1)
        // Audio must land on a tile that still exists.
        assertEquals("a", after.audioTile?.channel?.id)
    }

    @Test
    fun removingASilentTileLeavesAudioAlone() {
        val state = setMultiviewAudioSlot(stateOf("a", "b", "c"), slot = 2)
        val after = removeMultiviewTile(state, slot = 0)
        assertEquals(2, after.audioSlot)
        assertEquals("c", after.audioTile?.channel?.id)
    }

    @Test
    fun removingTheLastTileLeavesNoAudioTile() {
        val after = removeMultiviewTile(stateOf("a"), slot = 0)
        assertTrue(after.tiles.isEmpty())
        assertNull(after.audioTile)
        assertEquals(0, after.audioSlot)
    }

    @Test
    fun audioCannotBeMovedToAnEmptySlot() {
        val state = stateOf("a", "b")
        val after = setMultiviewAudioSlot(state, slot = 3)
        assertSame(state, after)
    }

    @Test
    fun cyclingWrapsAroundTheGrid() {
        val state = setMultiviewAudioSlot(stateOf("a", "b", "c"), slot = 0)

        assertEquals(1, cycleMultiviewAudio(state, forward = true).audioSlot)
        assertEquals(2, cycleMultiviewAudio(state, forward = false).audioSlot)
        // From the last slot, forward comes back to the first.
        val last = setMultiviewAudioSlot(state, slot = 2)
        assertEquals(0, cycleMultiviewAudio(last, forward = true).audioSlot)
    }

    @Test
    fun cyclingDoesNothingWithASingleTile() {
        val state = stateOf("a")
        assertSame(state, cycleMultiviewAudio(state, forward = true))
    }

    @Test
    fun swappingReplacesOnlyTheNamedTile() {
        val state = stateOf("a", "b")
        val swapped = addMultiviewChannel(state, channel("c"), replaceSlot = 0)

        assertEquals(setOf("c", "b"), swapped.channelIds())
        assertEquals("c", swapped.tileAt(0)?.channel?.id)
        assertEquals("b", swapped.tileAt(1)?.channel?.id)
    }

    @Test
    fun swappingToOneAlreadyOnScreenIsRefused() {
        val state = stateOf("a", "b")
        // Otherwise the same stream would decode twice.
        assertSame(state, addMultiviewChannel(state, channel("b"), replaceSlot = 0))
    }

    @Test
    fun swappingAnEmptySlotIsRefused() {
        val state = stateOf("a")
        assertSame(state, addMultiviewChannel(state, channel("c"), replaceSlot = 3))
    }

    @Test
    fun twoTilesAreEnoughToOpen() {
        assertFalse(canOpenMultiview(stateOf("a")))
        assertTrue(canOpenMultiview(stateOf("a", "b")))
    }

    @Test
    fun theGridShapeFollowsTheTileCount() {
        // Two side by side, three and four in a 2x2, which keeps tiles similar in size.
        assertEquals(2 to 1, multiviewColumns(2) to multiviewRows(2))
        assertEquals(2 to 2, multiviewColumns(4) to multiviewRows(4))
        assertEquals(1 to 1, multiviewColumns(1) to multiviewRows(1))
        assertEquals(2 to 2, multiviewColumns(3) to multiviewRows(3))
    }
    @Test
    fun tuningTheSameChannelAgainRefreshesItsPaneWithoutChangingAudio() {
        val original = setMultiviewAudioSlot(stateOf("a", "b"), 1)
        val after = addMultiviewChannel(original, channel("b"), replaceSlot = 1)
        assertEquals(original.tileAt(0), after.tileAt(0))
        assertEquals(1, after.audioSlot)
        assertEquals(1, after.audioTile?.tuneRevision)
    }

}
