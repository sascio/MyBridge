package com.nuvio.app.features.livetv.recording

import com.nuvio.app.features.livetv.LiveTvChannel
import com.nuvio.app.features.livetv.LiveTvEpgProgram
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Scheduled recordings, ported from the reference `record/LiveTvRecordingScheduler.kt`.
 *
 * A recording keeps a *snapshot* of the channel rather than its id. That matters: playlists get
 * refreshed and channels get renamed or renumbered, and a recording made last week must still
 * know the stream URL and headers it was made against.
 */
@Serializable
data class ChannelSnapshot(
    val key: String,
    val sourceId: String = "",
    val name: String,
    val logo: String? = null,
    val url: String,
    val userAgent: String? = null,
    val referer: String? = null,
    val requestHeaders: Map<String, String> = emptyMap(),
    val group: String? = null,
    val playlistId: String? = null,
    val playlistName: String? = null,
    val streamType: String? = null,
    val stalkerCommand: String? = null,
    val epgId: String? = null,
    val licenseRequired: Boolean = false,
) {
    fun toChannel(): LiveTvChannel = LiveTvChannel(
        id = key,
        name = name,
        streamUrl = url,
        logoUrl = logo,
        group = group,
        playlistId = playlistId,
        playlistName = playlistName,
        streamType = streamType,
        stalkerCommand = stalkerCommand,
        epgId = epgId,
        headers = buildMap {
            putAll(requestHeaders)
            if (keys.none { it.equals("User-Agent", true) }) userAgent?.takeIf { it.isNotBlank() }?.let { put("User-Agent", it) }
            if (keys.none { it.equals("Referer", true) }) referer?.takeIf { it.isNotBlank() }?.let { put("Referer", it) }
        },
    )

    companion object {
        fun of(channel: LiveTvChannel, sourceId: String = "") = ChannelSnapshot(
            key = channel.id,
            sourceId = sourceId,
            name = channel.name,
            logo = channel.logoUrl,
            url = channel.streamUrl,
            userAgent = channel.headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value,
            referer = channel.headers.entries.firstOrNull { it.key.equals("Referer", true) }?.value,
            requestHeaders = channel.headers,
            group = channel.group,
            playlistId = channel.playlistId,
            playlistName = channel.playlistName,
            streamType = channel.streamType,
            stalkerCommand = channel.stalkerCommand,
            epgId = channel.epgId,
            licenseRequired = channel.drm != null,
        )
    }
}

/**
 * One scheduled recording.
 *
 * [useCatchup] records by downloading from the provider's archive after the programme ends,
 * which is the reliable way when the provider offers it; otherwise the stream is recorded live.
 */
@Serializable
data class RecordingSchedule(
    val id: String,
    val channel: ChannelSnapshot,
    val title: String,
    val episode: String? = null,
    val description: String? = null,
    val startMs: Long,
    val stopMs: Long,
    val useCatchup: Boolean = false,
    /** Set by a series rule (its id), or null for a single programme. */
    val seriesId: String? = null,
    val attempts: Int = 0,
    /** Next time to try (catch-up downloads retry a few times). */
    val nextTryMs: Long = 0L,
    /** Extra time before and after. -1 means "use the defaults", so old recordings keep the 2/5 minute behaviour they were made with. */
    val preMs: Long = -1L,
    val postMs: Long = -1L,
    val providerProgramId: String? = null,
    val providerSourceIdentity: String? = null,
    /** The guide marked it as new (null: not recorded when it was saved). */
    val isNew: Boolean? = null,
) {
    val pre: Long
        get() = if (preMs >= 0) preMs else DefaultPreMs

    val post: Long
        get() = if (postMs >= 0) postMs else DefaultPostMs

    /** When recording actually starts, including the lead-in. */
    val recordFromMs: Long
        get() = startMs - pre

    /** When recording actually stops, including the tail. */
    val recordUntilMs: Long
        get() = stopMs + post

    companion object {
        /** The reference's original two minutes before and five after. */
        const val DefaultPreMs: Long = 2 * 60_000L
        const val DefaultPostMs: Long = 5 * 60_000L

        fun of(
            id: String,
            channel: LiveTvChannel,
            program: LiveTvEpgProgram,
            sourceId: String = "",
            useCatchup: Boolean = false,
            seriesId: String? = null,
        ) = RecordingSchedule(
            id = id,
            channel = ChannelSnapshot.of(channel, sourceId),
            title = program.title,
            episode = program.episode,
            description = program.description,
            startMs = program.startMillis,
            stopMs = program.endMillis,
            useCatchup = useCatchup,
            seriesId = seriesId,
            isNew = if (program.isNew) true else null,
        )
    }
}

/** "Record series": every airing of [title] on this channel. */
@Serializable
data class SeriesRule(
    val id: String,
    val channel: ChannelSnapshot,
    val title: String,
    /** Keep only the newest this many episodes (0 = keep them all). */
    val keepLast: Int = 0,
    /**
     * Episodes this series has already recorded, kept even after a recording is deleted or
     * dropped by "keep the last N", so a repeat later in the week is never recorded again.
     */
    val seen: List<String> = emptyList(),
    /** Only airings the guide marks as new ("NEW", "(New)", or the guide's own new tag). */
    val newOnly: Boolean = false,
    val skippedStarts: Set<Long> = emptySet(),
) {
    val norm: String
        get() = LiveTvRecordingEpisodeKey.normalizeTitle(title)
}

/**
 * A recording set by hand that repeats: the same time on the chosen days of the week.
 *
 * [days] uses ISO day numbers 1 (Monday) through 7 (Sunday), which is what the reference's
 * `Calendar.SUNDAY..SATURDAY` constants resolve to once a guide is being read on more than one
 * platform.
 */
@Serializable
data class RepeatRule(
    val id: String,
    val channel: ChannelSnapshot,
    val title: String,
    /** Start, in minutes after midnight (local time). */
    val minuteOfDay: Int,
    val lengthMin: Int,
    val days: Set<Int>,
    /** Airings cancelled by hand (their start times), so they aren't set again. */
    val skipped: List<Long> = emptyList(),
) {
    companion object {
        /** ISO day numbers in the order a week is read: Monday first, Sunday last. */
        val weekOrder: List<Int> = listOf(1, 2, 3, 4, 5, 6, 7)

        val weekdays: Set<Int> = setOf(1, 2, 3, 4, 5)
        val weekend: Set<Int> = setOf(6, 7)

        private val shortNames = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

        /** "Every day", "Weekdays", "Weekends" or "Mon, Wed, Fri". */
        fun daysLabel(days: Set<Int>): String = when {
            days.size == 7 -> "Every day"
            days == weekdays -> "Weekdays"
            days == weekend -> "Weekends"
            else -> weekOrder.filter { it in days }
                .joinToString(", ") { shortNames[it - 1] }
        }
    }
}

/**
 * The identity of one episode, used to avoid recording the same thing twice.
 *
 * Ported from the reference's `episodeKey`: a guide's episode label is the best identity when it
 * has one, because the title alone repeats across a series, and the start time alone changes for
 * every repeat.
 */
object LiveTvRecordingEpisodeKey {

    /** A title normalised for comparison: lower case, single spaces, no punctuation. */
    fun normalizeTitle(title: String): String = buildString(title.length) {
        var lastSpace = true
        for (char in title.lowercase()) {
            if (char.isLetterOrDigit()) {
                append(char)
                lastSpace = false
            } else if (!lastSpace) {
                append(' ')
                lastSpace = true
            }
        }
    }.trim()

    /**
     * The key for one airing.
     *
     * [episode] is the guide's cleaned episode label ("S2 E14"). Without one, the programme's own
     * subtitle is the next best identity, and only failing both does the start time stand in —
     * which at least stops a double-tap from scheduling the same airing twice.
     */
    fun of(title: String, episode: String?, subTitle: String?, startMs: Long): String {
        val base = normalizeTitle(title)
        val label = episode?.trim()?.takeIf { it.isNotEmpty() }
            ?: subTitle?.trim()?.takeIf { it.isNotEmpty() }
        return if (label != null) "$base|${label.lowercase()}" else "$base|$startMs"
    }

    fun of(schedule: RecordingSchedule): String =
        of(schedule.title, schedule.episode, null, schedule.startMs)
}

internal val recordingJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    encodeDefaults = true
    explicitNulls = false
    // The reference stored absent optional fields as empty strings; reading them back as null
    // keeps a recording made by an older build identical to a new one.
    coerceInputValues = true
}

/** Reads a schedule list written by an older build, keeping whatever it can. */
fun decodeRecordingSchedules(raw: String?): List<RecordingSchedule> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        recordingJson.decodeFromString(kotlinx.serialization.builtins.ListSerializer(RecordingSchedule.serializer()), raw)
    }.getOrElse { emptyList() }
}

fun decodeSeriesRules(raw: String?): List<SeriesRule> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        recordingJson.decodeFromString(kotlinx.serialization.builtins.ListSerializer(SeriesRule.serializer()), raw)
    }.getOrElse { emptyList() }
}

fun decodeRepeatRules(raw: String?): List<RepeatRule> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        recordingJson.decodeFromString(kotlinx.serialization.builtins.ListSerializer(RepeatRule.serializer()), raw)
    }.getOrElse { emptyList() }
}
