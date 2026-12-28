package com.nuvio.app.features.livetv

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveTvReminderNotificationTest {
    @Test
    fun notificationTimingIsProfileScopedAndNeverRequeuesExpiredProgrammes() {
        val now = 1_000_000L
        val valid = LiveTvReminder("news", "News", "Evening News", now + 120_000, now + 180_000, "News")
        val old = valid.copy(startMillis = now - 1_000, endMillis = now - 1)
        val requests = liveTvNotificationPlan(3, listOf(old, valid, valid), LiveTvParentalSettings(), now)
        val request = requests.single()
        assertTrue(request.id.startsWith("streambridge.live-tv.3."))
        assertEquals(now + 60_000, request.fireAtMillis)
        assertEquals(valid.endMillis, request.expiresAtMillis)
        assertEquals("Evening News", request.title)
    }

    @Test
    fun channelNamesAreNotExposedOutsideTheParentalGate() {
        val episode = LiveTvReminder("private", "Channel", "Programme", 120_000, 180_000, "Adults")
        val legacy = episode.copy(channelId = "legacy", group = null)
        val locked = LiveTvParentalSettings(pin = "2468", lockedGroups = setOf("Adults"))
        val requests = liveTvNotificationPlan(1, listOf(episode, legacy), locked, 0)
        assertEquals(2, requests.size)
        requests.forEach { assertNull(it.title); assertNull(it.channel) }
    }
}
