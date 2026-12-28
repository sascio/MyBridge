package com.nuvio.app.features.livetv.sports

import com.nuvio.app.features.livetv.liveTvTitleMarks
import com.nuvio.app.features.livetv.recording.RecordingSchedule

/**
 * Recording a game from Sports: which channel, from a few minutes before the start, for as long
 * as you choose (overtime, extra time), using Live TV's own recordings.
 *
 * Ported from the reference `SportsRecord.kt`'s `SportsRecordings`.
 */
object LiveTvSportsRecordings {
    /** Sports start a little early: 5 minutes before kick-off at least. */
    const val EARLY_MS = 5 * 60_000L

    /** How long a recording may run, in minutes: half an hour to six hours, in half hours. */
    val LENGTHS: List<Int> = (2..12).map { it * 30 }

    /**
     * How recordings name a show, which is how a recording is matched back to a game.
     *
     * The same clean-up Live TV's own recordings use, so a game recorded from here is recognised
     * by the recordings list too.
     */
    fun titleKey(title: String): String = liveTvTitleMarks(title).title.trim()

    /**
     * The recording already set for [event], if any.
     *
     * Matched by title and by a start within the window a recording can plausibly have been made
     * for: from 15 minutes before to a minute after. A title alone would match a repeat next
     * week; a start alone would match whatever else happened to be on.
     */
    fun forEvent(
        event: SportsEvent,
        list: List<RecordingSchedule>,
    ): RecordingSchedule? {
        val key = titleKey(event.title)
        return list.firstOrNull {
            it.title == key && it.startMs in (event.startMs - 15 * 60_000L)..(event.startMs + 60_000L)
        }
    }

    /**
     * Whether [event] is set to record: not once it is over, and not without a start time.
     */
    fun isRecording(
        event: SportsEvent,
        list: List<RecordingSchedule>,
    ): Boolean {
        if (event.state == GameState.POST || !event.hasTime) return false
        return forEvent(event, list) != null
    }

    /**
     * The usual length for the sport, rounded up to the half hour (football 2:00, NFL 3:30).
     */
    fun defaultLength(event: SportsEvent): Int {
        val minutes = LiveTvSportsCatalog.league(event.leagueId)?.minutes ?: 180
        val rounded = ((minutes + 29) / 30) * 30
        return rounded.coerceIn(LENGTHS.first(), LENGTHS.last())
    }

    /** A length as "h:mm". */
    fun label(minutes: Int): String = "${minutes / 60}:${(minutes % 60).toString().padStart(2, '0')}"
}
