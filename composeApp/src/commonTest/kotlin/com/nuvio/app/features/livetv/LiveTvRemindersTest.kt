package com.nuvio.app.features.livetv

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Programme reminders: a reminder is offered a minute before the programme starts
 * and for ten minutes after, then forgotten. Offering one too early is noise;
 * offering one for the wrong programme is worse.
 */
class LiveTvRemindersTest {

    private val start = 1_796_985_000_000L
    private val end = start + 60 * 60_000L

    private fun reminder(
        channelId: String = "c1",
        startMillis: Long = start,
        endMillis: Long = end,
        title: String = "Evening News",
    ) = LiveTvReminder(
        channelId = channelId,
        channelName = "News HD",
        programmeTitle = title,
        startMillis = startMillis,
        endMillis = endMillis,
    )

    @Test
    fun nothingIsDueLongBeforeTheStart() {
        assertFalse(liveTvReminderIsDue(reminder(), nowMillis = start - 5 * 60_000L))
    }

    @Test
    fun itBecomesDueAMinuteBefore() {
        assertTrue(liveTvReminderIsDue(reminder(), nowMillis = start - 60_000L))
        assertTrue(liveTvReminderIsDue(reminder(), nowMillis = start - 30_000L))
    }

    @Test
    fun itIsStillOfferedJustAfterTheStart() {
        assertTrue(liveTvReminderIsDue(reminder(), nowMillis = start + 60_000L))
    }

    @Test
    fun itStopsBeingOfferedTenMinutesIn() {
        assertFalse(liveTvReminderIsDue(reminder(), nowMillis = start + 10 * 60_000L))
    }

    @Test
    fun theEarliestProgrammeIsOfferedFirst() {
        val soon = reminder(channelId = "a", startMillis = start)
        val later = reminder(channelId = "b", startMillis = start + 2 * 60_000L)
        val now = start - 60_000L

        val next = assertNotNull(nextDueLiveTvReminder(listOf(later, soon), now, emptySet()))
        assertEquals("a", next.reminder.channelId)
    }

    @Test
    fun aProgrammeAlreadyShownIsNotOfferedAgain() {
        val due = reminder()
        val now = start - 60_000L

        assertNotNull(nextDueLiveTvReminder(listOf(due), now, emptySet()))
        assertNull(nextDueLiveTvReminder(listOf(due), now, setOf(due.key)))
    }

    @Test
    fun aReminderKnowsWhetherItIsStillUpcoming() {
        val due = assertNotNull(nextDueLiveTvReminder(listOf(reminder()), start - 60_000L, emptySet()))
        assertTrue(due.isUpcoming)

        val started = assertNotNull(nextDueLiveTvReminder(listOf(reminder()), start + 60_000L, emptySet()))
        assertFalse(started.isUpcoming)
    }

    @Test
    fun finishedProgrammesArePruned() {
        val old = reminder(startMillis = start - 3 * 60 * 60_000L, endMillis = start - 2 * 60 * 60_000L)
        val current = reminder()
        val kept = pruneLiveTvReminders(listOf(old, current), nowMillis = start)

        assertEquals(listOf(current), kept)
    }

    @Test
    fun togglingAddsThenRemoves() {
        val one = reminder()
        val added = toggleLiveTvReminder(emptyList(), one)
        assertEquals(listOf(one), added)

        val removed = toggleLiveTvReminder(added, one)
        assertTrue(removed.isEmpty())
    }

    @Test
    fun togglingTheSameProgrammeTwiceDoesNotDuplicateIt() {
        // Same channel and start time means the same reminder, even if the title
        // was edited by the provider between refreshes.
        val first = reminder(title = "Evening News")
        val renamed = reminder(title = "Evening News (Live)")
        val once = toggleLiveTvReminder(emptyList(), first)
        val twice = toggleLiveTvReminder(once, renamed)

        assertTrue(twice.isEmpty(), "the second toggle should have removed the reminder")
    }

    @Test
    fun twoChannelsCanRemindAboutTheSameTimeSlot() {
        val a = reminder(channelId = "a")
        val b = reminder(channelId = "b")
        assertEquals(2, toggleLiveTvReminder(toggleLiveTvReminder(emptyList(), a), b).size)
    }

    @Test
    fun theKeyIsStableAcrossStorageRoundTrips() {
        // The key is what the shown-set and the storage blob agree on, so it must
        // be derived only from fields that survive serialisation.
        assertEquals("c1|$start", reminder().key)
    }
}
