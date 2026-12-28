package com.nuvio.app.features.livetv.recording

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.nuvio.app.features.downloads.DownloadsPlatformDownloader
import com.nuvio.app.features.livetv.LiveTvStorage
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Durable OS wakeups own the lifetime of an explicitly requested capture. */
internal object AndroidLiveTvRecordingWakeups {
    private fun name(profileId: Int, id: String) = "live-recording-" +
        UUID.nameUUIDFromBytes("$profileId:$id".toByteArray(Charsets.UTF_8)).toString()

    fun initialize(context: Context) {
        val app = context.applicationContext
        val manager = WorkManager.getInstance(app)
        fun enqueue(profile: Int, id: String, start: Long, policy: ExistingWorkPolicy) {
            val request = OneTimeWorkRequestBuilder<LiveTvRecordingWorker>()
                .setInitialDelay((start - System.currentTimeMillis()).coerceAtLeast(0), TimeUnit.MILLISECONDS)
                .setInputData(workDataOf("profile" to profile, "recording" to id))
                .build()
            manager.enqueueUniqueWork(name(profile, id), policy, request)
        }
        LiveTvRecordingWakeups.install(
            schedule = { profile, id, start -> enqueue(profile, id, start, ExistingWorkPolicy.REPLACE) },
            cancel = { profile, id -> manager.cancelUniqueWork(name(profile, id)) },
        )
        CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
            DownloadsPlatformDownloader.initialize(app)
            // KEEP repairs a schedule saved just before process death without replacing
            // work the OS already owns (including a worker that launched this process).
            LiveTvRecorder.restoreWakeups(System.currentTimeMillis()).forEach { (profile, id, start) ->
                enqueue(profile, id, start, ExistingWorkPolicy.KEEP)
            }
        }
    }
}

class LiveTvRecordingWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val profile = inputData.getInt("profile", -1)
        val recordingId = inputData.getString("recording") ?: return Result.failure()
        if (profile < 1) return Result.failure()
        LiveTvStorage.initialize(applicationContext)
        LiveTvHlsStorage.initialize(applicationContext)
        DownloadsPlatformDownloader.initialize(applicationContext)
        try {
            val now = System.currentTimeMillis()
            val saved = withContext(Dispatchers.Main) { LiveTvRecorder.backgroundRecording(profile, recordingId) }
                ?: return Result.success()
            if (saved.startedAtMillis > now) return Result.retry()
            val ended = saved.stopAtMillis > 0 && saved.stopAtMillis <= now
            if (!ended && (saved.isInProgress || saved.canResumeAfterInterruption(now))) setForeground(foregroundInfo())
            val started = withContext(Dispatchers.Main) {
                LiveTvRecorder.startScheduledFromBackground(profile, recordingId, System.currentTimeMillis())
            }
            if (!started) {
                val pending = withContext(Dispatchers.Main) { LiveTvRecorder.backgroundRecording(profile, recordingId) }
                return if (LiveTvRecorder.shouldRetryWakeup(pending, System.currentTimeMillis())) Result.retry() else Result.success()
            }
            while (true) {
                val recording = withContext(Dispatchers.Main) { LiveTvRecorder.backgroundRecording(profile, recordingId) }
                    ?: return Result.success()
                if (!recording.isInProgress) return Result.success()
                if (recording.stopAtMillis > 0 && System.currentTimeMillis() >= recording.stopAtMillis) {
                    withContext(Dispatchers.Main) {
                        LiveTvRecorder.stopBackgroundRecording(profile, recordingId, System.currentTimeMillis())
                    }
                    return Result.success()
                }
                delay(5_000)
            }
        } catch (cancelled: CancellationException) {
            // System stops can be retried by WorkManager. Preserve a readable part
            // instead of letting an unobserved coroutine run without its foreground owner.
            withContext(NonCancellable + Dispatchers.Main) {
                LiveTvRecorder.interruptBackgroundRecording(profile, recordingId, System.currentTimeMillis())
            }
            throw cancelled
        } catch (error: Exception) {
            // Background service startup can be temporarily restricted by the OS.
            // Keep the persisted schedule and ask WorkManager for another opportunity.
            android.util.Log.w("LiveTvRecording", "Recording worker will retry", error)
            return Result.retry()
        }
    }

    private fun foregroundInfo(): ForegroundInfo {
        val channel = "live-tv-recording"
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(channel, "Live TV recordings", NotificationManager.IMPORTANCE_LOW))
        }
        val notification = NotificationCompat.Builder(applicationContext, channel)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Recording Live TV")
            .setContentText("Your recording is in progress")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
        return ForegroundInfo(id.hashCode(), notification,
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
    }
}
