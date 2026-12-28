package com.nuvio.app.features.livetv.series

/** A scheduled showing, independent of its playback offset and temporary stream address. */
internal data class LiveTvSeriesShowing(
    val channelKey: String,
    val startMs: Long,
    val episode: LiveTvSeriesEpisode,
)

/** Candidate source metadata used to match a scheduled 24/7 episode without wrong-show plays. */
internal data class LiveTvSeriesStreamCandidate(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val name: String? = null,
    val title: String? = null,
    val description: String? = null,
    val filename: String? = null,
    val mediaOnlyId: String? = null,
    val mediaId: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val parsedTitle: String? = null,
    val parsedSeasons: List<Int> = emptyList(),
    val parsedEpisodes: List<Int> = emptyList(),
    val torrentName: String? = null,
)

/**
 * Timing, next-episode preloading, stall recovery, and episode-identity matching for 24/7 channels.
 *
 * Ported from Nuvio-One `SeriesPlaybackPolicy.kt` and `SeriesChannels.choose` (1.2.0-beta.7.6)
 * for Compose Multiplatform `commonMain`.
 */
internal object LiveTvSeriesPlaybackPolicy {
    /** Credits/manual Next can put playback ahead of wall time. Never rewind to a finished slot. */
    fun target(now: Long, requested: Long): Long = maxOf(now, requested)

    /** How much of an episode is left when the channel moves on to the next one. */
    const val END_LEAD_MS = 5_000L

    /** An episode with this much or less to go is played out, though its scheduled time is over. */
    const val PLAY_OUT_MS = 5 * 60_000L

    /** The next episode starts from its beginning when the channel is at most this far behind its schedule. */
    const val LATE_START_MS = 3 * 60_000L

    /** The next episode is queued behind the one on now when this much of it is left. */
    const val QUEUE_LEAD_MS = 60_000L

    /** An episode that was playing and has had no picture and no new data for this long has lost its source. */
    const val STALL_MS = 6_000L

    /** Reopening the same link gets this long to play again before another source is tried. */
    const val RECONNECT_MS = 8_000L

    /** Tries at the spot where an episode stopped: the same link first, then other sources. */
    const val MAX_RECOVERY_TRIES = 4

    /** Playing for this long after a recovery counts as recovered: a later stop starts over with the same link. */
    const val RECOVERED_MS = 60_000L

    enum class Recovery { SAME_LINK, OTHER_SOURCE, GIVE_UP }

    enum class Identity { CONFLICT, UNKNOWN, MATCHING_EPISODE }

    /** What to do when an episode stops, after [tries] at this spot. A link the server [refused] isn't asked again. */
    fun recovery(tries: Int, refused: Boolean): Recovery = when {
        tries >= MAX_RECOVERY_TRIES -> Recovery.GIVE_UP
        tries == 0 && !refused -> Recovery.SAME_LINK
        else -> Recovery.OTHER_SOURCE
    }

    /** How long a stopped episode is waited for: longer while data still comes in or a link is only just opening. */
    fun stallLimit(hasPlayed: Boolean, reconnecting: Boolean, dataIdleMs: Long, slowMs: Long): Long = when {
        hasPlayed && dataIdleMs >= STALL_MS -> STALL_MS
        reconnecting && dataIdleMs >= RECONNECT_MS -> RECONNECT_MS
        else -> slowMs
    }

    /** The best link that hasn't stopped yet, or the [attempt]-th one when none did (or all did). */
    fun <T> chooseLink(
        links: List<T>,
        attempt: Int,
        avoidUrls: Set<String>,
        urlOf: (T) -> String,
    ): T {
        require(links.isNotEmpty()) { "links must not be empty" }
        return (if (avoidUrls.isEmpty()) null else links.firstOrNull { urlOf(it) !in avoidUrls })
            ?: links[attempt.coerceAtLeast(0) % links.size]
    }

    private fun remaining(positionMs: Long, durationMs: Long): Long? =
        if (durationMs <= 0L || positionMs < 0L || positionMs > durationMs + 1_000L) null else durationMs - positionMs

    /** The episode is as good as over, going by the file's own length. */
    fun episodeEnding(positionMs: Long, durationMs: Long): Boolean =
        remaining(positionMs, durationMs)?.let { it <= END_LEAD_MS } == true

    /**
     * Time to queue the episode scheduled at [nextStartsMs] to [nextEndsMs] behind the one on now.
     * Not when the channel is so late that the next one has to start partway in: that takes a fresh tune.
     */
    fun queueNext(positionMs: Long, durationMs: Long, now: Long, nextStartsMs: Long, nextEndsMs: Long): Boolean {
        val left = remaining(positionMs, durationMs) ?: return false
        return left <= QUEUE_LEAD_MS && startOf(now + left, nextStartsMs, nextEndsMs) == nextStartsMs
    }

    /** Its scheduled time is over (listed lengths are rounded), but its ending is still to come and near. */
    fun playOut(positionMs: Long, durationMs: Long): Boolean =
        remaining(positionMs, durationMs)?.let { it in (END_LEAD_MS + 1)..PLAY_OUT_MS } == true

    /**
     * The moment of the schedule to tune for the episode starting at [requested]. An episode played to its end can
     * leave the channel a little late; the next one then still starts at its beginning.
     */
    fun startOf(now: Long, requested: Long, requestedEndsMs: Long): Long =
        if (now < requestedEndsMs && now - requested <= LATE_START_MS) requested else target(now, requested)

    private val marker = Regex("""(?i)(?<![a-z0-9])s(\d{1,3})[ ._-]*e(\d{1,4})(?!\d)""")
    private val range = Regex("""(?i)^[ ._-]*(?:e\d|s\d+e\d|-\s*\d{1,3}\b)""")
    private val imdb = Regex("""(?i)^(tt\d+)(?::\d+:\d+)?$""")
    private val separators = Regex("""[^\p{L}\p{N}]+""")
    private val year = Regex("""\s+(?:19|20)\d\d$""")
    private val technicalLabel = Regex(
        """(?i)^(?:\d{3,4}p|[248]k|uhd|fhd|hd|sd|web|webrip|bluray|x26[45]|hevc|avc|av1|h26[45]|episode|season)(?: |$)""",
    )
    private val fileExtension = Regex("""(?i)\.(?:mkv|mp4|avi|m4v|ts|webm)$""")
    private val ignoreFirstWords = setOf("the", "and")

    private fun words(value: String): String =
        value.lowercase().replace(separators, " ").trim().replace(year, "")

    fun accepts(ep: LiveTvSeriesEpisode, stream: LiveTvSeriesStreamCandidate): Boolean =
        identity(ep, stream) != Identity.CONFLICT

    fun identity(ep: LiveTvSeriesEpisode, stream: LiveTvSeriesStreamCandidate): Identity {
        val season = ep.season ?: return Identity.UNKNOWN
        val number = ep.episode ?: return Identity.UNKNOWN
        val expected = imdb.matchEntire(ep.parentId.takeIf { it.isNotBlank() } ?: ep.videoId)?.groupValues?.get(1)
            ?: imdb.matchEntire(ep.videoId)?.groupValues?.get(1)
        for (id in listOfNotNull(stream.mediaOnlyId, stream.mediaId)) {
            val actual = imdb.matchEntire(id)?.groupValues?.get(1)
            if (expected != null && actual != null && !expected.equals(actual, ignoreCase = true)) {
                return Identity.CONFLICT
            }
        }
        if ((stream.season != null && stream.season != season) ||
            (stream.episode != null && stream.episode != number)
        ) {
            return Identity.CONFLICT
        }

        val title = words(ep.parentTitle)
        fun hasTitle(candidate: String) = title.isNotEmpty() && " $title " in " $candidate "
        if (stream.parsedSeasons.isNotEmpty() && season !in stream.parsedSeasons) return Identity.CONFLICT
        if (stream.parsedEpisodes.isNotEmpty() && number !in stream.parsedEpisodes) return Identity.CONFLICT
        var matches = false
        val parsedTitle = words(stream.parsedTitle.orEmpty())
        if (conflictingTitle(title, parsedTitle)) return Identity.CONFLICT
        if (stream.parsedSeasons == listOf(season) && stream.parsedEpisodes == listOf(number)) {
            if (hasTitle(parsedTitle)) matches = true
            else if (relatedTitleConflict(title, parsedTitle)) return Identity.CONFLICT
        }

        val pathFile = stream.url.substringBefore('?').substringBefore('#').substringAfterLast('/').takeIf { it.isNotBlank() }
        val filenames = listOfNotNull(stream.filename, pathFile)
        val labels = listOfNotNull(stream.title, stream.description, stream.name, stream.torrentName)
        val plainTitle = words(stream.title.orEmpty().take(160))
        if ((plainTitle.count { it == ' ' } == title.count { it == ' ' } &&
                conflictingTitle(title, plainTitle)) || relatedTitleConflict(title, plainTitle)
        ) {
            return Identity.CONFLICT
        }

        for ((label, isFilename) in filenames.map { it to true } + labels.map { it to false }) {
            for ((index, line) in label.take(1024).lineSequence().withIndex()) {
                val match = marker.find(line) ?: continue
                val prefix = words(line.substring(0, match.range.first).substringAfterLast('/').substringAfterLast('\\'))
                val sameTitle = hasTitle(prefix)
                // A season pack can name more than one episode. The resolver must select a file.
                val pack = range.containsMatchIn(line.substring(match.range.last + 1)) || match.next() != null
                val titleAndEpisode = match.groupValues[1].toInt() == season && match.groupValues[2].toInt() == number
                if ((!pack && !titleAndEpisode) || conflictingTitle(title, prefix)) return Identity.CONFLICT
                // Recognize a release filename or a title followed by an episode marker.
                // Empty prefixes and generic quality labels do not identify a different show.
                val spellsOutTitle = prefix.any(Char::isLetter) && !technicalLabel.containsMatchIn(prefix)
                if (!sameTitle && title.isNotEmpty() && spellsOutTitle &&
                    (relatedTitleConflict(title, prefix) || (isFilename && index == 0 && fileExtension.containsMatchIn(line)))
                ) {
                    return Identity.CONFLICT
                }
                if (!pack && sameTitle && titleAndEpisode) matches = true
            }
        }
        return if (matches) Identity.MATCHING_EPISODE else Identity.UNKNOWN
    }

    /** Ranks matching sources ahead of unknown ones and filters out conflicts. */
    fun filterAndRank(
        ep: LiveTvSeriesEpisode,
        candidates: List<LiveTvSeriesStreamCandidate>,
    ): List<LiveTvSeriesStreamCandidate> = candidates
        .mapNotNull { candidate ->
            when (identity(ep, candidate)) {
                Identity.CONFLICT -> null
                Identity.MATCHING_EPISODE -> candidate to 0
                Identity.UNKNOWN -> candidate to 1
            }
        }
        .sortedBy { it.second }
        .map { it.first }

    // The same distinctive word in a different title can occur anywhere (Sister, Sister vs
    // 1000-lb Sisters). Preserve longer names that contain the full expected title.
    private fun relatedTitleConflict(title: String, candidate: String): Boolean {
        if (' ' !in title || ' ' !in candidate || " $title " in " $candidate ") return false
        val expectedWords = title.split(' ').map { it.removeSuffix("s") }
        val otherWords = candidate.split(' ').map { it.removeSuffix("s") }
        return expectedWords.any { it.length >= 5 && it in otherWords } &&
            otherWords.any { it.any(Char::isLetter) && it !in expectedWords && !technicalLabel.containsMatchIn(it) }
    }

    // A near-name collision is meaningful even when both releases have the same SxxEyy.
    // Ignore unrelated generic labels and prefixes (provider, quality, release group).
    private fun conflictingTitle(title: String, prefix: String): Boolean {
        if (' ' !in title || ' ' !in prefix || " $title " in " $prefix ") return false
        val first = title.substringBefore(' ')
        if (first.length < 3 || first in ignoreFirstWords) return false
        val candidate = (" " + prefix).substringAfter(" $first ", "")
        return candidate.isNotEmpty() &&
            candidate.substringBefore(' ') != title.substringAfter(' ').substringBefore(' ')
    }
}
