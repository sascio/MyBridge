package com.nuvio.app.features.livetv.sports

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Score Delay, ported from the reference `SportsScoreDelay`.
 *
 * An IPTV stream runs behind the live feed by up to a minute, so without this a goal appears in
 * the app before it happens on the viewer's screen — the spoiler that makes the app worse than
 * watching blind. Every change to a game (score, clock, period, "Final", possession, a race's
 * order) is kept with the time it arrived, and the app shows the version from `delayMs` ago.
 *
 * Everything that is not a result — channels, times, notes, the title — is always the newest,
 * because holding *those* back would only make the app feel broken.
 *
 * The reference used `@Synchronized` and `@Volatile`. Neither exists in commonMain, so this is
 * confined to the main dispatcher and documented as such; the state it protects is only ever
 * touched from the repository's single coroutine.
 */
internal class LiveTvSportsScoreDelay {

    private class Snap(val at: Long, val event: SportsEvent)

    /** The parts of a game the delay holds back. */
    private data class Live(
        val state: GameState,
        val status: String?,
        val away: Side?,
        val home: Side?,
        val situation: String?,
        val progress: Float?,
        val standings: List<Standing>,
    )

    private fun live(event: SportsEvent) = Live(
        event.state, event.status, event.away, event.home, event.situation, event.progress, event.standings,
    )

    /** Event id -> its versions, oldest first. */
    private val history = HashMap<String, ArrayDeque<Snap>>()

    private val _nextChangeAt = MutableStateFlow<Long?>(null)

    /** When the next held-back change is due to show (null: nothing waiting). */
    val nextChangeAt: StateFlow<Long?> = _nextChangeAt.asStateFlow()

    /** The latest delayed version of each game, by id — what the app shows. */
    var shown: Map<String, SportsEvent> = emptyMap()
        private set

    /**
     * Records [raw] (the newest data) and returns what to show with [delayMs].
     *
     * Off (0): [raw] unchanged, and the history is dropped. A game seen for the first time shows
     * as it is — a delay is not a reason to show an empty card.
     */
    fun apply(raw: List<SportsEvent>, delayMs: Long, now: Long): List<SportsEvent> {
        if (delayMs <= 0) {
            history.clear()
            _nextChangeAt.value = null
            shown = emptyMap()
            return raw
        }
        val seen = HashSet<String>(raw.size * 2)
        var next: Long? = null
        val out = ArrayList<SportsEvent>(raw.size)
        val shownNow = HashMap<String, SportsEvent>()
        for (event in raw) {
            // Games far from now never change: nothing to hold back.
            if (!tracked(event, now)) {
                out += event
                continue
            }
            seen += event.id
            val list = history.getOrPut(event.id) { ArrayDeque() }
            val last = list.lastOrNull()
            if (last == null || live(last.event) != live(event)) list.addLast(Snap(now, event))
            // The newest version old enough to show; older ones are not needed any more.
            val cutoff = now - delayMs
            while (list.size > 1 && list[1].at <= cutoff) list.removeFirst()
            val pick = list.first()
            list.getOrNull(1)?.let { pending ->
                val due = pending.at + delayMs
                if (next == null || due < next!!) next = due
            }
            val showEvent = if (pick.event === event || live(pick.event) == live(event)) {
                event
            } else {
                // Only the result is held back; the channels, time and notes stay current.
                event.copy(
                    state = pick.event.state,
                    status = pick.event.status,
                    away = pick.event.away,
                    home = pick.event.home,
                    situation = pick.event.situation,
                    progress = pick.event.progress,
                    standings = pick.event.standings,
                )
            }
            out += showEvent
            shownNow[event.id] = showEvent
        }
        history.keys.retainAll(seen)
        shown = shownNow
        _nextChangeAt.value = next
        return out
    }

    /** Games live now, about to start, or finished in the last few hours. */
    private fun tracked(event: SportsEvent, now: Long): Boolean = when (event.state) {
        GameState.LIVE -> true
        GameState.PRE -> event.startMs <= now + 30 * 60_000L
        GameState.POST -> event.startMs >= now - 12 * 60 * 60_000L
        GameState.OFF -> false
    }

    companion object {
        /** Choices in Sports settings, in seconds. */
        val CHOICES = listOf(0, 15, 30, 60, 120, 180, 300)

        fun label(seconds: Int): String = when {
            seconds <= 0 -> "Off"
            seconds < 60 -> "$seconds seconds"
            seconds == 60 -> "1 minute"
            else -> "${seconds / 60} minutes"
        }

        /**
         * The scoring plays the delayed score has reached: a play whose score is past what is
         * shown waits. Plays without a score are kept when the game shows any score at all,
         * so a play that does not carry scores does not disappear.
         */
        fun playsUpTo(plays: List<ScoringPlay>, event: SportsEvent): List<ScoringPlay> {
            val away = event.away?.score?.toDoubleOrNull()
            val home = event.home?.score?.toDoubleOrNull()
            if (event.state == GameState.PRE) return emptyList()
            if (away == null || home == null) return plays
            return plays.filter { play ->
                val a = play.awayScore?.toDoubleOrNull()
                val h = play.homeScore?.toDoubleOrNull()
                (a == null || a <= away) && (h == null || h <= home)
            }
        }
    }
}
