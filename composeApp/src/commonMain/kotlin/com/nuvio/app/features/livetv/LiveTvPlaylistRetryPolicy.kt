package com.nuvio.app.features.livetv

/**
 * Exponential retry cooldown for failed playlist and guide refreshes (5..60 minutes).
 *
 * Ported from Nuvio-One `PlaylistRetryPolicy.kt` (1.2.0-beta.7.5).
 */
internal object LiveTvPlaylistRetryPolicy {
    fun nextMinutes(previous: Int): Int = (previous.coerceIn(0, 60) * 2).coerceIn(5, 60)

    fun active(failedAtMs: Long, minutes: Int, nowMs: Long): Boolean =
        failedAtMs > 0L && nowMs >= failedAtMs && nowMs - failedAtMs < minutes.coerceIn(0, 60) * 60_000L
}
