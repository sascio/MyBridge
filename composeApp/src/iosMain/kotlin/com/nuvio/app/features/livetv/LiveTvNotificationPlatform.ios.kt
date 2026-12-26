@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlin.time.ExperimentalTime::class)

package com.nuvio.app.features.livetv

import com.nuvio.app.features.notifications.EpisodeReleaseNotificationPlatform
import kotlinx.coroutines.suspendCancellableCoroutine
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.live_tv_reminder_notification_private
import nuvio.composeapp.generated.resources.live_tv_reminder_notifications
import org.jetbrains.compose.resources.getString
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotification
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationSound
import platform.UserNotifications.UNTimeIntervalNotificationTrigger
import platform.UserNotifications.UNUserNotificationCenter
import kotlin.coroutines.resume
import kotlin.time.Clock

internal actual object LiveTvNotificationPlatform {
    private const val prefix = "streambridge.live-tv."

    actual suspend fun requestPermission(): Boolean = EpisodeReleaseNotificationPlatform.requestAuthorization()

    actual suspend fun replace(requests: List<LiveTvNotification>) {
        val center = UNUserNotificationCenter.currentNotificationCenter()
        val pending = suspendCancellableCoroutine<List<UNNotificationRequest>> { continuation ->
            center.getPendingNotificationRequestsWithCompletionHandler { items ->
                continuation.resume(items.orEmpty().filterIsInstance<UNNotificationRequest>().filter { it.identifier.startsWith(prefix) })
            }
        }
        val tracked = requests.mapTo(hashSetOf()) { it.id }
        val stale = pending.filterNot { it.identifier in tracked }.map { it.identifier }
        if (stale.isNotEmpty()) center.removePendingNotificationRequestsWithIdentifiers(stale)
        val delivered = suspendCancellableCoroutine<List<UNNotificationRequest>> { continuation ->
            center.getDeliveredNotificationsWithCompletionHandler { items ->
                continuation.resume(items.orEmpty().filterIsInstance<UNNotification>().map { it.request }
                    .filter { it.identifier.startsWith(prefix) })
            }
        }
        val removed = delivered.filterNot { it.identifier in tracked }.map { it.identifier }
        if (removed.isNotEmpty()) center.removeDeliveredNotificationsWithIdentifiers(removed)
        val fallbackTitle = getString(Res.string.live_tv_reminder_notifications)
        val fallbackBody = getString(Res.string.live_tv_reminder_notification_private)
        val existing = (delivered + pending).associateBy { it.identifier }
        for (item in requests) {
            val delay = (item.fireAtMillis - Clock.System.now().toEpochMilliseconds()) / 1000.0
            val previous = existing[item.id]?.content
            val title = item.title ?: fallbackTitle
            val body = item.channel ?: fallbackBody
            // A rescheduled game with the same title must not retain its old trigger.
            val deadline = "${item.fireAtMillis}:${item.expiresAtMillis}"
            if (previous?.title == title && previous.body == body && previous.userInfo["deadline"] == deadline) continue
            val request = UNNotificationRequest.requestWithIdentifier(item.id,
                UNMutableNotificationContent().apply {
                    setTitle(title)
                    setBody(body)
                    setSound(UNNotificationSound.defaultSound)
                    setUserInfo(mapOf("deadline" to deadline))
                },
                UNTimeIntervalNotificationTrigger.triggerWithTimeInterval(delay.coerceAtLeast(1.0), false),
            )
            suspendCancellableCoroutine<Unit> { continuation ->
                center.addNotificationRequest(request) { _ -> continuation.resume(Unit) }
            }
        }
    }
}
