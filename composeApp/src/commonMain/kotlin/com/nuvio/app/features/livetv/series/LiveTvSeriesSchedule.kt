package com.nuvio.app.features.livetv.series

import com.nuvio.app.features.livetv.LiveTvEpgProgram
import kotlin.random.Random

/**
 * One item in a 24/7 channel's loop: an episode, or a whole film (season/episode null).
 *
 * Ported from Nuvio-One `SeriesEpisode.kt` for Compose Multiplatform `commonMain`.
 */
data class LiveTvSeriesEpisode(
    val videoId: String,
    val season: Int?,
    val episode: Int?,
    val title: String,
    val durationMs: Long,
    val parentType: String = "",
    val parentId: String = "",
    val parentTitle: String = "",
)

/** Where a moment in a 24/7 series channel's loop falls: which episode, and how far into it. */
data class LiveTvSeriesSlot(
    val episode: LiveTvSeriesEpisode,
    val index: Int,
    /** How far into [episode] this moment is. */
    val offsetMs: Long,
    /** Wall-clock start of this showing of [episode]. */
    val startsMs: Long,
)

/**
 * A 24/7 channel's playout loop: its items in order, repeating from [anchorMs]. The channel is
 * always "showing" the item the loop has reached by the wall clock, so a channel tuned in late
 * joins mid-item and every device agrees on what is on.
 *
 * With [shuffle] on (custom channels built from several titles), each pass through the loop is a
 * shuffle bag: every item plays exactly once per pass in a seeded order, so the loop length never
 * changes and every device computes the same order for the same pass.
 *
 * Ported from Nuvio-One `SeriesSchedule.kt` (1.2.0-beta.7.6) without JVM-only APIs.
 */
data class LiveTvSeriesSchedule(
    val anchorMs: Long,
    val episodes: List<LiveTvSeriesEpisode>,
    /** The series' original language (ISO code, "" when unknown): its episodes' default audio. */
    val language: String = "",
    /** Shuffle-bag playout instead of plain order (custom channels). */
    val shuffle: Boolean = false,
    /** Stable per-channel seed for the shuffle bags. */
    val seed: Long = 0L,
) {
    val totalMs: Long get() = episodes.sumOf { it.durationMs }

    /** Entry order for one pass through the loop: plain order, or that pass's shuffle bag. */
    private fun orderForCycle(cycle: Long): List<Int> {
        val indices = episodes.indices.toList()
        if (!shuffle || indices.size < 2) return indices
        return indices.shuffled(Random(seed * 31L + cycle))
    }

    /** The slot covering [timeMs], or null when there is nothing to play. */
    fun at(timeMs: Long): LiveTvSeriesSlot? {
        val total = totalMs
        if (episodes.isEmpty() || total <= 0L) return null
        val elapsed = timeMs - anchorMs
        val cycle = floorDivLong(elapsed, total)
        val intoCycle = floorModLong(elapsed, total)
        val cycleStart = anchorMs + cycle * total
        var acc = 0L
        for (index in orderForCycle(cycle)) {
            val ep = episodes[index]
            if (ep.durationMs <= 0L) continue
            if (intoCycle < acc + ep.durationMs) {
                return LiveTvSeriesSlot(ep, index, intoCycle - acc, cycleStart + acc)
            }
            acc += ep.durationMs
        }
        return null
    }

    /** Baseline now/next only: the current showing and the one after it, without building a day. */
    fun nowNextAt(timeMs: Long, seriesName: String): List<LiveTvEpgProgram> {
        if (episodes.isEmpty() || totalMs <= 0L) return emptyList()
        val current = at(timeMs) ?: return emptyList()
        fun program(slot: LiveTvSeriesSlot): LiveTvEpgProgram {
            val ep = slot.episode
            val title = ep.parentTitle.ifBlank { seriesName }
            return LiveTvEpgProgram(
                title = title,
                startMillis = slot.startsMs,
                endMillis = slot.startsMs + ep.durationMs,
                description = ep.title.takeIf { it.isNotBlank() && it != title },
                episode = episodeLabel(ep.season, ep.episode),
            )
        }
        val first = program(current)
        val duration = current.episode.durationMs.coerceAtLeast(1L)
        val nextSlot = at(current.startsMs + duration)
        if (nextSlot == null || nextSlot.startsMs <= current.startsMs) return listOf(first)
        return listOf(first, program(nextSlot))
    }

    /** Guide listings for the loop between [fromMs] and [toMs], titled with the channel's show. */
    fun programsInWindow(fromMs: Long, toMs: Long, seriesName: String): List<LiveTvEpgProgram> {
        if (episodes.isEmpty() || totalMs <= 0L || toMs <= fromMs) return emptyList()
        val total = totalMs
        val first = at(fromMs) ?: return emptyList()
        val out = ArrayList<LiveTvEpgProgram>()
        var cycle = floorDivLong(first.startsMs - anchorMs, total)
        var order = orderForCycle(cycle)
        var position = order.indexOf(first.index)
        if (position < 0) return emptyList()
        var start = first.startsMs
        var guard = 0
        while (start < toMs && guard++ < MAX_PROGRAMS) {
            val ep = episodes[order[position]]
            if (ep.durationMs > 0L) {
                val title = ep.parentTitle.ifBlank { seriesName }
                out += LiveTvEpgProgram(
                    title = title,
                    startMillis = start,
                    endMillis = start + ep.durationMs,
                    description = ep.title.takeIf { it.isNotBlank() && it != title },
                    episode = episodeLabel(ep.season, ep.episode),
                )
                start += ep.durationMs
            }
            position++
            if (position >= order.size) {
                cycle++
                order = orderForCycle(cycle)
                position = 0
            }
        }
        return out
    }

    companion object {
        const val MAX_PROGRAMS = 4096

        private val HOURS_PATTERN = Regex("(\\d+)\\s*h")
        private val MINS_PATTERN = Regex("(\\d+)\\s*(?:m|min)")
        private val COLON_PATTERN = Regex("^(\\d+):([0-5]?\\d)(?::[0-5]?\\d)?$")
        private val DIGITS_PATTERN = Regex("\\d+")

        fun episodeLabel(season: Int?, episode: Int?): String? {
            if (season == null || episode == null) return null
            val s = season.toString().padStart(2, '0')
            val e = episode.toString().padStart(2, '0')
            return "S${s}E${e}"
        }

        /** An episode's nominal runtime: its own, else the series', else the fallback. */
        fun durationMsOrDefault(
            episodeRuntimeMinutes: Int?,
            seriesRuntime: String?,
            fallbackMinutes: Int = 45,
        ): Long {
            val minutes = episodeRuntimeMinutes?.takeIf { it > 0 }
                ?: parseRuntimeMinutes(seriesRuntime)
                ?: fallbackMinutes
            return minutes.coerceIn(1, 1440) * 60_000L
        }

        /** "1 h 30 m", "1:30", "45 min" and plain numbers of minutes, or null. */
        fun parseRuntimeMinutes(raw: String?): Int? {
            val s = raw?.trim()?.lowercase().orEmpty()
            if (s.isEmpty()) return null
            val hMatch = HOURS_PATTERN.find(s)
            if (hMatch != null) {
                val hours = hMatch.groupValues[1].toIntOrNull() ?: 0
                val rest = s.substring(hMatch.range.last + 1)
                val mins = MINS_PATTERN.find(rest)
                    ?.groupValues?.get(1)?.toIntOrNull() ?: 0
                val total = hours * 60 + mins
                return total.takeIf { it > 0 }
            }
            val colon = COLON_PATTERN.matchEntire(s)
            if (colon != null) {
                val total = (colon.groupValues[1].toIntOrNull() ?: 0) * 60 +
                    (colon.groupValues[2].toIntOrNull() ?: 0)
                return total.takeIf { it > 0 }
            }
            return DIGITS_PATTERN.find(s)?.value?.toIntOrNull()?.takeIf { it > 0 }
        }
    }
}

private fun floorDivLong(x: Long, y: Long): Long {
    val r = x / y
    return if ((x xor y) < 0L && r * y != x) r - 1L else r
}

private fun floorModLong(x: Long, y: Long): Long = x - floorDivLong(x, y) * y
