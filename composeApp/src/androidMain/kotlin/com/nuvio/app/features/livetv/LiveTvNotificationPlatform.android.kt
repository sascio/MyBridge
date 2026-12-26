package com.nuvio.app.features.livetv

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.nuvio.app.features.notifications.EpisodeReleaseNotificationPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.live_tv_reminder_notification_private
import nuvio.composeapp.generated.resources.live_tv_reminder_notifications
import org.jetbrains.compose.resources.getString
import java.util.UUID
import java.util.concurrent.TimeUnit

internal actual object LiveTvNotificationPlatform {
    private var context: Context? = null
    private const val preferencesName = "live_tv_scheduled_alerts"
    private const val channel = "live-tv-reminders"

    fun initialize(app: Context) { context = app.applicationContext }

    actual suspend fun requestPermission(): Boolean = EpisodeReleaseNotificationPlatform.requestNotificationPermission()

    actual suspend fun replace(requests: List<LiveTvNotification>) {
        val app = context ?: return
        val prefs = app.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
        val previous = prefs.all
        val handled = app.getSharedPreferences("${preferencesName}_handled", Context.MODE_PRIVATE)
        val manager = WorkManager.getInstance(app)
        val notificationManager = app.getSystemService(NotificationManager::class.java)
        val tasks = requests.associateBy { "live-reminder-${UUID.nameUUIDFromBytes(it.id.toByteArray())}" }
        prefs.edit().clear().also { edit ->
            tasks.forEach { (name, request) -> edit.putString(name, version(request)) }
        }.apply()
        (previous.keys - tasks.keys).forEach { name ->
            manager.cancelUniqueWork(name)
            handled.edit().remove(name).apply()
            notificationManager?.cancel(name, 1)
        }
        tasks.forEach { (name, request) ->
            val version = version(request)
            if (handled.getString(name, null) == version) return@forEach
            val work = OneTimeWorkRequestBuilder<LiveTvReminderNotificationWorker>()
                .setInitialDelay((request.fireAtMillis - System.currentTimeMillis()).coerceAtLeast(0), TimeUnit.MILLISECONDS)
                .setInputData(workDataOf("name" to name, "version" to version, "title" to request.title?.take(250),
                    "channel" to request.channel?.take(250), "expires" to request.expiresAtMillis))
                .build()
            val policy = if (previous[name] == version) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.REPLACE
            manager.enqueueUniqueWork(name, policy, work)
        }
    }

    private fun version(request: LiveTvNotification): String = UUID.nameUUIDFromBytes(
        "${request.fireAtMillis}|${request.expiresAtMillis}|${request.title.orEmpty()}|${request.channel.orEmpty()}".toByteArray(),
    ).toString()

    suspend fun show(context: Context, name: String, version: String, title: String?, source: String?, expiresAt: Long) {
        val channelName = getString(Res.string.live_tv_reminder_notifications)
        val generic = getString(Res.string.live_tv_reminder_notification_private)
        withContext(Dispatchers.Main) {
            val prefs = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
            if (prefs.getString(name, null) != version || System.currentTimeMillis() >= expiresAt) return@withContext
            val handled = context.getSharedPreferences("${preferencesName}_handled", Context.MODE_PRIVATE)
            if (handled.getString(name, null) == version) return@withContext
            handled.edit().putString(name, version).apply()
            if (ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@withContext
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return@withContext
            val compat = NotificationManagerCompat.from(context)
            if (!compat.areNotificationsEnabled()) return@withContext
            if (Build.VERSION.SDK_INT >= 26) {
                context.getSystemService(NotificationManager::class.java)
                    ?.createNotificationChannel(NotificationChannel(channel, channelName, NotificationManager.IMPORTANCE_DEFAULT))
            }
            val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
                ?.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val notification = NotificationCompat.Builder(context, channel)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(title ?: channelName)
                .setContentText(source ?: generic)
                .setAutoCancel(true)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .apply {
                    launch?.let { setContentIntent(PendingIntent.getActivity(context, name.hashCode(), it,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)) }
                }.build()
            // A permission can be revoked between the check and posting the notification.
            runCatching { compat.notify(name, 1, notification) }
        }
    }
}

class LiveTvReminderNotificationWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val name = inputData.getString("name") ?: return Result.failure()
        val version = inputData.getString("version") ?: return Result.failure()
        LiveTvNotificationPlatform.show(applicationContext, name, version, inputData.getString("title"),
            inputData.getString("channel"), inputData.getLong("expires", 0))
        return Result.success()
    }
}
