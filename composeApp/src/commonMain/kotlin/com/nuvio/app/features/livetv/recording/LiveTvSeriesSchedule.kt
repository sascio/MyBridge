package com.nuvio.app.features.livetv.recording

import com.nuvio.app.features.livetv.LiveTvEpgProgram
import com.nuvio.app.features.livetv.liveTvTitleMarks

internal fun liveTvSeriesTitle(title: String): String =
    LiveTvRecordingEpisodeKey.normalizeTitle(liveTvTitleMarks(title).title)

internal fun liveTvSeriesEpisodeId(program: LiveTvEpgProgram): String =
    LiveTvRecordingEpisodeKey.of(liveTvTitleMarks(program.title).title, program.episode, program.subTitle, program.startMillis)

/** Select the earliest still-available airing of each unsaved episode of this channel's series. */
internal fun liveTvSeriesAirings(
    rule: SeriesRule,
    programs: List<LiveTvEpgProgram>,
    recordings: List<LiveTvRecording>,
    nowMillis: Long,
): List<LiveTvEpgProgram> {
    if (rule.norm.isEmpty()) return emptyList()
    val seen = rule.seen.toHashSet()
    val usedAirings = HashSet<Long>()
    recordings.forEach { recording ->
        if (recording.channelId == rule.channel.key) {
            if (recording.programmeStartMillis > 0) usedAirings += recording.programmeStartMillis
            if (recording.isInProgress || recording.isPlayable) recording.seriesEpisodeKey?.let { seen += it }
        }
    }
    return programs.asSequence().filter { program ->
        program.endMillis > nowMillis && program.endMillis > program.startMillis &&
            program.startMillis !in usedAirings && program.startMillis !in rule.skippedStarts &&
            liveTvSeriesTitle(program.title) == rule.norm &&
            (!rule.newOnly || program.isNew || liveTvTitleMarks(program.title).isNew)
    }.sortedBy { it.startMillis }.filter { seen.add(liveTvSeriesEpisodeId(it)) }.take(120).toList()
}
