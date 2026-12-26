package com.nuvio.app.features.livetv.sports

/**
 * The words and numbers a game's card shows: its colour, where its time bar is, when it is likely
 * to end, and what its corner says.
 *
 * Ported from the reference `SportsUi.kt`, whose other half returns Compose `Color`s; this half is
 * plain values so it can be tested and reused wherever the port draws the page.
 */
object LiveTvSportsUi {

    /**
     * A team's colour as an opaque ARGB long that reads on a dark screen: the alternate colour
     * when the main one is near white.
     *
     * The same answer for the same team wherever it is shown, because it goes through the same
     * colour learning as the rest of the page.
     */
    fun teamColor(team: TeamInfo?, known: LiveTvSportsTeamColors.Known = LiveTvSportsTeamColors.Known()): Long {
        val painted = team?.let { LiveTvSportsTeamColors.paint(it, known) }
        val main = painted?.color
        val alt = painted?.altColor
        return when {
            main == null -> alt ?: DEFAULT_TEAM_COLOR
            luminance(main) > 0.62f && alt != null && luminance(alt) < 0.62f -> alt
            else -> main
        }
    }

    /** A league's colour, or the neutral one when it has none set. */
    fun leagueColor(league: League?): Long = league?.color ?: DEFAULT_LEAGUE_COLOR

    /**
     * What a card's time shows: the clock when the game has one, "Starts" for a multi-day event
     * (it begins then, rather than being "all day"), and "All day" for a day with no time set.
     */
    fun startLabel(event: SportsEvent, use24h: Boolean): String = when {
        event.hasTime -> clock(event.startMs, use24h)
        event.endMs != null && event.endMs - event.startMs > 20 * 3_600_000L -> "Starts"
        else -> "All day"
    }

    /** "in 1 h 51", "in 12 min", "Tonight", "Tomorrow". */
    fun untilLabel(startMs: Long, now: Long, dayEnd: Long): String {
        val m = ((startMs - now) / 60_000L).toInt()
        return when {
            m <= 0 -> "Starting"
            m < 60 -> "in $m min"
            m < 6 * 60 -> "in ${m / 60} h ${m % 60}"
            startMs < dayEnd -> "Later today"
            else -> ""
        }
    }

    /**
     * What the corner of a card says: the game clock, "Started 1:00", "Final", or the start time.
     *
     * A guide-sourced live game has no game clock — its `status` is the programme's title — so a
     * guide game never shows one. Results from the guide say "Ended" because the guide has no
     * final score to judge by.
     */
    fun cornerStatus(event: SportsEvent, use24h: Boolean, hideScores: Boolean): String = when (event.state) {
        GameState.LIVE ->
            if (!hideScores && event.status != null && event.source != EventSource.GUIDE && event.hasScore) {
                event.status
            } else {
                "Started " + clock(event.startMs, use24h)
            }
        GameState.POST -> if (event.source == EventSource.GUIDE) "Ended" else (event.status ?: "Final")
        GameState.OFF -> event.status ?: "Postponed"
        GameState.PRE -> startLabel(event, use24h)
    }

    /**
     * How far through the game is, for its time bar: from the game clock when known, otherwise
     * from the start time and the sport's usual length.
     *
     * Clamped to 0.02..0.98 so a bar is never invisible and never quite full while the game is
     * still on — a full bar reads as finished.
     */
    fun progressOf(event: SportsEvent, now: Long): Float {
        if (event.state == GameState.POST) return 1f
        if (event.state != GameState.LIVE) return 0f
        event.progress?.let { return it }
        val league = LiveTvSportsCatalog.league(event.leagueId)
        val end = event.endMs ?: (event.startMs + (league?.minutes ?: 120) * 60_000L)
        return ((now - event.startMs).toFloat() / (end - event.startMs).coerceAtLeast(1L)).coerceIn(0.02f, 0.98f)
    }

    /** When the game is likely to end: the guide's own end when there is one, else the usual length. */
    fun endEstimate(event: SportsEvent): Long {
        val league = LiveTvSportsCatalog.league(event.leagueId)
        return event.endMs?.takeIf { event.hasTime } ?: (event.startMs + (league?.minutes ?: 120) * 60_000L)
    }

    // ---- the clock

    /**
     * A moment as the device's clock shows it: "13:05" for a 24-hour viewer, "1:05 PM" otherwise.
     *
     * Read from the device's own offset, so the hour shown is the local hour. The reference asked
     * a locale-aware formatter; the port's text is the same at hour and minute precision, which is
     * all a card shows and all this needs.
     */
    fun clock(epochMs: Long, use24h: Boolean): String {
        val local = epochMs + liveTvUtcOffsetMillis(epochMs)
        val minuteOfDay = (((local % 86_400_000L) + 86_400_000L) % 86_400_000L / 60_000L).toInt()
        val hour24 = minuteOfDay / 60
        val minute = minuteOfDay % 60
        if (use24h) return "${hour24.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"
        val hour12 = when {
            hour24 == 0 -> 12
            hour24 > 12 -> hour24 - 12
            else -> hour24
        }
        val suffix = if (hour24 < 12) "AM" else "PM"
        return "$hour12:${minute.toString().padStart(2, '0')} $suffix"
    }

    const val DEFAULT_TEAM_COLOR = 0xFF3A4150L
    const val DEFAULT_LEAGUE_COLOR = 0xFF2A2F3AL

    /** Relative luminance of an ARGB colour, the measure "near white" is judged by. */
    private fun luminance(argb: Long): Float {
        fun channel(shift: Int): Float {
            val c = ((argb shr shift) and 0xFF).toFloat() / 255f
            return if (c <= 0.03928f) c / 12.92f else {
                val lin = (c + 0.055f) / 1.055f
                lin * lin * lin
            }
        }
        return 0.2126f * channel(16) + 0.7152f * channel(8) + 0.0722f * channel(0)
    }}
