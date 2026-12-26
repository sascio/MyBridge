package com.nuvio.app.features.livetv.sports

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The navigation handoffs into the player, ported from `SportsLaunch` and `SportsWatchLaunch`.
 *
 * These are small but they guard two things that are easy to lose and bad when lost: a channel
 * key must never be in a route or saved state (a playlist's credentials travel in the key), and a
 * handoff prepared for another profile must not start playing.
 *
 * The objects are singletons, so every test clears them first.
 */
class LiveTvSportsLaunchTest {

    @AfterTest
    fun reset() {
        while (LiveTvSportsLaunch.takeOpenPicker()) Unit
        while (LiveTvSportsLaunch.takeOpenArrange()) Unit
        LiveTvSportsLaunch.takeOpenEvent()
        LiveTvSportsLaunch.takeOpenFrom()
        LiveTvSportsLaunch.takeReturnToSports()
        LiveTvSportsLaunch.takeFocusEvent()
        LiveTvSportsLaunch.takeCatchup()
        LiveTvSportsLaunch.clearReturn()
        LiveTvSportsWatchLaunch.take()
        LiveTvSportsWatchLaunch.singleStripOpened()
    }

    // ---- opening a game ----

    @Test
    fun `a game opens once and is not reopened`() {
        LiveTvSportsLaunch.openEvent("espn:nfl:1", LiveTvSportsLaunch.Origin("row:up", "Live & Upcoming"))
        assertEquals("espn:nfl:1", LiveTvSportsLaunch.takeOpenEvent())
        assertNull(LiveTvSportsLaunch.takeOpenEvent(), "the request is consumed exactly once")
    }

    @Test
    fun `reopening the same game notifies an active screen`() {
        val before = LiveTvSportsLaunch.eventRevision.value
        LiveTvSportsLaunch.openEvent("e1")
        assertEquals(before + 1, LiveTvSportsLaunch.eventRevision.value)
        assertEquals("e1", LiveTvSportsLaunch.takeOpenEvent())
        LiveTvSportsLaunch.openEvent("e1")
        assertEquals(before + 2, LiveTvSportsLaunch.eventRevision.value)
        assertEquals("e1", LiveTvSportsLaunch.takeOpenEvent())
    }

    @Test
    fun `the page a game came from is kept for Back`() {
        LiveTvSportsLaunch.openEvent("e1", LiveTvSportsLaunch.Origin("row:t:arsenal", "Arsenal"))
        val from = LiveTvSportsLaunch.takeOpenFrom()
        assertEquals("row:t:arsenal", from?.route)
        assertEquals("Arsenal", from?.label)
    }

    @Test
    fun `the picker and arrange requests are separate`() {
        LiveTvSportsLaunch.openPicker()
        assertTrue(LiveTvSportsLaunch.takeOpenPicker())
        assertFalse(LiveTvSportsLaunch.takeOpenPicker())

        LiveTvSportsLaunch.openArrange()
        // Arrange implies the picker, since it is a pane of it.
        assertTrue(LiveTvSportsLaunch.takeOpenArrange())
        assertTrue(LiveTvSportsLaunch.takeOpenPicker())
    }

    // ---- returning from Live TV ----

    @Test
    fun `watching from sports reports the game and returns once`() {
        LiveTvSportsLaunch.openedFromSports("e9")
        assertEquals("e9", LiveTvSportsLaunch.watchingEventId)
        assertTrue(LiveTvSportsLaunch.isWatchingFromSports)
        assertTrue(LiveTvSportsLaunch.takeReturnToSports())
        assertFalse(LiveTvSportsLaunch.takeReturnToSports())
    }

    @Test
    fun `a network channel still returns to sports but names no game`() {
        LiveTvSportsLaunch.openedFromSports()
        assertTrue(LiveTvSportsLaunch.isWatchingFromSports)
        // No game: the back target exists, the highlight has nothing to focus.
        assertNull(LiveTvSportsLaunch.watchingEventId)
    }

    @Test
    fun `a return is not dropped while live tv is still opening`() {
        // Live TV's screens are swapped in once on the way; a drop inside the first five seconds
        // is the opening, not the viewer leaving. Without this the first trip back never works.
        LiveTvSportsLaunch.openedFromSports("e1")
        LiveTvSportsLaunch.dropReturn()
        assertTrue(LiveTvSportsLaunch.isWatchingFromSports, "a just-set return must survive")
    }

    @Test
    fun `clearing the return removes it outright`() {
        LiveTvSportsLaunch.openedFromSports("e1")
        // Opening from Sports sets both the back target and the event to focus.
        assertEquals("e1", LiveTvSportsLaunch.takeFocusEvent())
        LiveTvSportsLaunch.clearReturn()
        assertFalse(LiveTvSportsLaunch.isWatchingFromSports)
        assertNull(LiveTvSportsLaunch.watchingEventId)
    }

    @Test
    fun `a catchup replay is handed over once`() {
        val program = com.nuvio.app.features.livetv.LiveTvEpgProgram(
            title = "Eastenders",
            startMillis = 1_000L,
            endMillis = 2_000L,
        )
        LiveTvSportsLaunch.catchup(LiveTvSportsLaunch.Catchup("chan-key", program))
        val taken = LiveTvSportsLaunch.takeCatchup()
        assertEquals("chan-key", taken?.channelKey)
        assertEquals("Eastenders", taken?.program?.title)
        assertNull(LiveTvSportsLaunch.takeCatchup())
    }

    // ---- the watch handoff ----

    @Test
    fun `a watch request clamps the pane count`() {
        LiveTvSportsWatchLaunch.request(panes = 9, channelKey = "k")
        assertEquals(4, LiveTvSportsWatchLaunch.take().panes)
        LiveTvSportsWatchLaunch.request(panes = 0, channelKey = "k")
        assertEquals(1, LiveTvSportsWatchLaunch.take().panes)
    }

    @Test
    fun `a watch with no request defaults to two panes`() {
        // The reference's own default, which is what the multiview button expects.
        val taken = LiveTvSportsWatchLaunch.take()
        assertEquals(2, taken.panes)
        assertNull(taken.channelKey)
    }

    @Test
    fun `a prepared event is used only for the channel it was prepared for`() {
        LiveTvSportsWatchLaunch.prepareEvent("chan-a", "event-a")
        // A different channel: the preparation is discarded rather than opening the wrong game.
        LiveTvSportsWatchLaunch.request(2, "chan-b")
        assertNull(LiveTvSportsWatchLaunch.take().eventId)
    }

    @Test
    fun `a matching prepared event is carried into the watch`() {
        LiveTvSportsWatchLaunch.prepareEvent("chan-a", "event-a")
        LiveTvSportsWatchLaunch.request(2, "chan-a")
        assertEquals("event-a", LiveTvSportsWatchLaunch.take().eventId)
    }

    @Test
    fun `a preparation is consumed once`() {
        LiveTvSportsWatchLaunch.prepareEvent("chan-a", "event-a")
        LiveTvSportsWatchLaunch.request(2, "chan-a")
        LiveTvSportsWatchLaunch.request(2, "chan-a")
        assertNull(LiveTvSportsWatchLaunch.take().eventId, "the second watch has no prepared event")
    }

    @Test
    fun `a single-pane handoff completes for its own profile only`() {
        LiveTvSportsWatchLaunch.returnToSingle(profileId = 1, channelKey = "chan-a", eventId = "e1")
        val handoff = LiveTvSportsWatchLaunch.singleHandoff.value!!
        // A different profile is now active: the handoff must not play.
        assertFalse(LiveTvSportsWatchLaunch.finishSingleHandoff(handoff, currentProfile = 2))
        assertNull(LiveTvSportsWatchLaunch.peekSingleSelection())
    }

    @Test
    fun `a single-pane handoff completes and yields its selection`() {
        LiveTvSportsWatchLaunch.returnToSingle(profileId = 1, channelKey = "chan-a", eventId = "e1")
        val handoff = LiveTvSportsWatchLaunch.singleHandoff.value!!
        assertTrue(LiveTvSportsWatchLaunch.finishSingleHandoff(handoff, currentProfile = 1))
        val selection = LiveTvSportsWatchLaunch.takeSingleSelection()
        assertEquals("chan-a", selection?.channelKey)
        assertEquals("e1", selection?.eventId)
        assertNull(LiveTvSportsWatchLaunch.takeSingleSelection(), "taken once")
    }

    @Test
    fun `a stale handoff cannot complete`() {
        LiveTvSportsWatchLaunch.returnToSingle(profileId = 1, channelKey = "chan-a", eventId = "e1")
        val first = LiveTvSportsWatchLaunch.singleHandoff.value!!
        // A second handoff supersedes the first.
        LiveTvSportsWatchLaunch.returnToSingle(profileId = 1, channelKey = "chan-b", eventId = "e2")
        assertFalse(LiveTvSportsWatchLaunch.finishSingleHandoff(first, currentProfile = 1))
    }

    @Test
    fun `cancelling a handoff stops it playing`() {
        LiveTvSportsWatchLaunch.returnToSingle(profileId = 1, channelKey = "chan-a", eventId = "e1")
        val handoff = LiveTvSportsWatchLaunch.singleHandoff.value!!
        LiveTvSportsWatchLaunch.cancelSingleHandoff(handoff)
        assertNull(LiveTvSportsWatchLaunch.singleHandoff.value)
        assertFalse(LiveTvSportsWatchLaunch.finishSingleHandoff(handoff, currentProfile = 1))
    }
}
