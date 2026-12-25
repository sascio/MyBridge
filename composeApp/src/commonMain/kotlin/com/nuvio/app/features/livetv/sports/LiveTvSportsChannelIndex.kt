package com.nuvio.app.features.livetv.sports

/**
 * Budget limits for optional Sports channel search indexing; the full guide remains the fallback.
 *
 * Ported from Nuvio-One `SportsChannelIndex.kt` (1.2.0-beta.7.5).
 */
internal object LiveTvSportsChannelIndex {
    data class Limits(
        val rows: Int = 200_000,
        val textBytes: Long = 64L * 1024 * 1024,
        val words: Int = 4_096,
        val wordTextBytes: Long = 512L * 1024,
    )

    class Budget(private val limits: Limits = Limits()) {
        private var rows = 0
        private var textBytes = 0L

        fun add(bytes: Long): Boolean {
            rows++
            textBytes += bytes
            return rows <= limits.rows && textBytes <= limits.textBytes
        }
    }
}
