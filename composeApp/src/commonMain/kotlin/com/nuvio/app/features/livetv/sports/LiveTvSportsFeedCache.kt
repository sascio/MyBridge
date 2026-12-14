package com.nuvio.app.features.livetv.sports

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/**
 * Drops unused expired feed responses during cache activity, without evicting fresh ones.
 *
 * Ported from the reference `SportsFeedCache.kt`, which was written against `ConcurrentHashMap`
 * and an `AtomicLong`. The common target has neither, so this is a plain map guarded by a lock —
 * which is a `synchronized` block on the JVM and a lock on each platform elsewhere. What matters
 * is the same: a sweep never runs on every request, and a fresh entry is never dropped.
 */
class LiveTvSportsFeedCache(private val clock: () -> Long) {

    private class Kept(val at: Long, val retainMs: Long, val value: Any)

    private val kept = HashMap<String, Kept>()
    private val lock = SynchronizedObject()
    private var sweptAt = Long.MIN_VALUE

    /** How long to wait between sweeps: the reference swept at most once a minute. */
    private val sweepEveryMs = 60_000L

    val size: Int
        get() = synchronized(lock) { kept.size }

    /**
     * [maxAgeMs] controls reuse on this request. [retainMs] must cover the longest reuse window
     * for this key: a live-game request may use a shorter window than a later schedule request.
     *
     * Loading stays outside the lock, so an unrelated response never waits for its I/O.
     */
    fun <T : Any> getOrLoad(
        key: String,
        maxAgeMs: Long,
        retainMs: Long = maxAgeMs,
        load: () -> T,
    ): T {
        val now = clock()
        sweep(now)
        val existing = synchronized(lock) { kept[key]?.takeIf { now - it.at < maxAgeMs } }
        if (existing != null) {
            @Suppress("UNCHECKED_CAST")
            return existing.value as T
        }
        val loaded = load()
        synchronized(lock) {
            kept[key] = Kept(clock(), maxOf(maxAgeMs, retainMs), loaded)
        }
        return loaded
    }

    /** Like [getOrLoad], for network clients whose loader suspends. */
    suspend fun <T : Any> getOrLoadSuspending(
        key: String,
        maxAgeMs: Long,
        retainMs: Long = maxAgeMs,
        load: suspend () -> T,
    ): T {
        val now = clock()
        sweep(now)
        val existing = synchronized(lock) { kept[key]?.takeIf { now - it.at < maxAgeMs } }
        if (existing != null) {
            @Suppress("UNCHECKED_CAST")
            return existing.value as T
        }
        val loaded = load()
        synchronized(lock) { kept[key] = Kept(clock(), maxOf(maxAgeMs, retainMs), loaded) }
        return loaded
    }

    private fun sweep(now: Long) {
        synchronized(lock) {
            if (sweptAt != Long.MIN_VALUE && now >= sweptAt && now - sweptAt < sweepEveryMs) return
            sweptAt = now
            val it = kept.entries.iterator()
            while (it.hasNext()) {
                val entry = it.next()
                if (now - entry.value.at >= entry.value.retainMs) it.remove()
            }
        }
    }

    /** Forgets everything, for a clock that has gone backwards or a test that wants a clean slate. */
    fun clear() {
        synchronized(lock) {
            kept.clear()
            sweptAt = Long.MIN_VALUE
        }
    }
}

/** The default clock, so a caller that does not supply one still gets a real one. */
fun sportsFeedCache(): LiveTvSportsFeedCache = LiveTvSportsFeedCache { LiveTvSportsFeeds.currentTimeMillis() }
