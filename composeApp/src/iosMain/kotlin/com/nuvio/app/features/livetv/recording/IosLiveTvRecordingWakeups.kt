package com.nuvio.app.features.livetv.recording

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import platform.BackgroundTasks.BGProcessingTaskRequest
import platform.BackgroundTasks.BGTask
import platform.BackgroundTasks.BGTaskScheduler
import platform.Foundation.NSDate
import platform.Foundation.NSBundle
import platform.Foundation.NSLog
import platform.Foundation.NSUserDefaults
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.UIKit.UIApplication
import platform.UIKit.UIBackgroundTaskIdentifier
import platform.UIKit.UIBackgroundTaskInvalid

/** Installs iOS background processing at application launch, before the OS delivers tasks. */
@OptIn(ExperimentalForeignApi::class, ExperimentalTime::class)
object IosLiveTvRecordingWakeups {
    private val identifier: String get() = (NSBundle.mainBundle.bundleIdentifier ?: "com.streambridge.app") + ".live-recordings"
    private const val storageKey = "live_recording_wakeups"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val json = Json { ignoreUnknownKeys = true }
    private var installed = false
    private var running: Job? = null
    private var backgroundAssertion: UIBackgroundTaskIdentifier = UIBackgroundTaskInvalid

    @Serializable
    private data class Wakeup(val profile: Int, val id: String, val start: Long, val retryAfter: Long = 0) {
        val readyAt: Long get() = maxOf(start, retryAfter)
    }

    private fun pending(): List<Wakeup> = runCatching {
        json.decodeFromString<List<Wakeup>>(NSUserDefaults.standardUserDefaults.stringForKey(storageKey) ?: "[]")
    }.getOrDefault(emptyList())

    private fun save(items: List<Wakeup>) {
        NSUserDefaults.standardUserDefaults.setObject(json.encodeToString(items), forKey = storageKey)
    }

    fun install() {
        if (installed) return
        installed = BGTaskScheduler.sharedScheduler.registerForTaskWithIdentifier(identifier, null) { task ->
            if (task != null) handle(task)
        }
        LiveTvRecordingWakeups.install(
            schedule = { profile, id, start ->
                save(pending().filterNot { it.profile == profile && it.id == id } + Wakeup(profile, id, start))
                submit()
            },
            cancel = { profile, id ->
                save(pending().filterNot { it.profile == profile && it.id == id })
                submit()
            },
        )
        val existing = pending().associateBy { it.profile to it.id }
        save(LiveTvRecorder.restoreWakeups(now()).map { (profile, id, start) ->
            val retry = existing[profile to id]?.takeIf { it.start == start }?.retryAfter ?: 0
            Wakeup(profile, id, start, retry)
        })
        submit()
    }

    /** Give an in-flight capture the execution time iOS allows after leaving the app. */
    fun didEnterBackground() {
        if (pending().none { it.start <= now() } || backgroundAssertion != UIBackgroundTaskInvalid) return
        backgroundAssertion = UIApplication.sharedApplication.beginBackgroundTaskWithExpirationHandler {
            scope.launch {
                pending().filter { it.start <= now() }.forEach {
                    LiveTvRecorder.interruptBackgroundRecording(it.profile, it.id, now())
                }
                endAssertion()
                submit()
            }
        }
        submit()
    }

    fun willEnterForeground() { endAssertion() }

    private fun endAssertion() {
        if (backgroundAssertion == UIBackgroundTaskInvalid) return
        UIApplication.sharedApplication.endBackgroundTask(backgroundAssertion)
        backgroundAssertion = UIBackgroundTaskInvalid
    }

    private fun now(): Long = Clock.System.now().toEpochMilliseconds()

    private fun submit() {
        if (!installed) return
        val next = pending().minOfOrNull { it.readyAt }
        if (next == null) {
            BGTaskScheduler.sharedScheduler.cancelTaskRequestWithIdentifier(identifier)
            return
        }
        val request = BGProcessingTaskRequest(identifier).apply {
            requiresNetworkConnectivity = true
            requiresExternalPower = false
            earliestBeginDate = NSDate.dateWithTimeIntervalSinceNow(((next - now()).coerceAtLeast(0L)).toDouble() / 1_000.0)
        }
        if (!BGTaskScheduler.sharedScheduler.submitTaskRequest(request, null)) {
            NSLog("Live TV: iOS did not accept the background recording request")
        }
    }

    private fun handle(task: BGTask) {
        if (running?.isActive == true) {
            task.setTaskCompletedWithSuccess(false)
            return
        }
        val job = scope.launch {
            var success = false
            try {
                while (true) {
                    val currentTime = now()
                    val due = pending().filter { it.readyAt <= currentTime }
                    if (due.isEmpty()) { success = true; break }
                    var active = false
                    for (item in due) {
                        val started = LiveTvRecorder.startScheduledFromBackground(item.profile, item.id, currentTime)
                        val recording = LiveTvRecorder.backgroundRecording(item.profile, item.id)
                        if (!started || recording == null || !recording.isInProgress) {
                            val remaining = pending().filterNot { it.profile == item.profile && it.id == item.id }
                            if (LiveTvRecorder.shouldRetryWakeup(recording, currentTime)) {
                                save(remaining + item.copy(retryAfter = currentTime + 60_000L))
                            } else save(remaining)
                        } else if (recording.stopAtMillis > 0 && currentTime >= recording.stopAtMillis) {
                            LiveTvRecorder.stopBackgroundRecording(item.profile, item.id, currentTime)
                        } else {
                            active = true
                        }
                    }
                    if (!active) continue
                    delay(5_000)
                }
            } catch (cancelled: CancellationException) {
                // The OS revoked background execution. Keep the already written part and
                // leave the durable request queued for another opportunity.
                pending().filter { it.start <= now() }.forEach {
                    LiveTvRecorder.interruptBackgroundRecording(it.profile, it.id, now())
                }
                throw cancelled
            } finally {
                submit()
                task.setTaskCompletedWithSuccess(success)
            }
        }
        running = job
        task.expirationHandler = { job.cancel() }
    }
}
