package com.nuvio.app.features.livetv.sports

/**
 * Folding a feed's duplicate listings of one session into a single entry.
 *
 * ESPN lists a tennis tournament, a golf round or a practice session as several events that are
 * really the same thing at the same time — "Centre Court", "Court 1", "No.1 Court" all playing
 * through the same afternoon. Drawn as-is the page shows the same day's play three times, and a
 * channel picked for one of them looks lost when the next update names a different one.
 *
 * Two events are the same run when they are the same league, overlap in time, start within an hour
 * of the run's first, and share a word that distinguishes them (not the sport's own words, not
 * session words, not numbers). That last test is what keeps genuinely different things apart: two
 * Premier League matches an hour apart share "premier"/"league" and nothing else, so they stay two.
 */
object LiveTvSportsSessions {

    private const val HOUR = 60 * 60_000L

    /** Words that say nothing about which session or game this is. */
    private val SESSION_WORDS = setOf(
        "warm", "practise", "session", "day", "night", "coverage", "from", "with", "matches", "match",
        "game", "games", "league", "super", "premier", "full", "main", "event", "stage", "leg", "heat", "heats",
        "pre", "post", "show", "build", "studio", "uncut", "only", "action", "free",
    )

    /** Words that name the competition or the sport rather than the session within it. */
    private val GENERIC_TOURNAMENT_WORDS = setOf(
        "atp", "wta", "tour", "tennis", "golf", "open", "cup", "championship", "championships", "masters",
        "classic", "international", "invitational", "presented", "the", "for", "and", "ladies", "mens", "womens",
        "grand", "prix", "race", "series", "world", "trophy", "tournament", "challenger", "final", "finals",
        "round", "qualifying", "practice", "sprint", "week", "weekend", "live", "season", "formula", "edition",
    )

    /**
     * The words of [title] that tell one session from another, or an empty set when it has none.
     *
     * A title with no such word cannot be merged safely — there is nothing to say two of them are
     * the same thing — so those events are left exactly as they came.
     */
    fun sessionWords(title: String, league: League): Set<String> {
        val own = league.guideWords.flatMapTo(HashSet()) { word -> LiveTvSportsCatalog.norm(word).trim().split(' ') }
        return LiveTvSportsCatalog.norm(title).trim().split(' ')
            .filterTo(HashSet()) { word ->
                word.length >= 3 && word.any { it.isLetter() } &&
                    word !in own && word !in GENERIC_TOURNAMENT_WORDS && word !in SESSION_WORDS
            }
    }

    /**
     * [events] with each same-session run folded into one entry, ordered by start.
     *
     * The earliest listing (then the alphabetically first) names the merged event and keeps its id,
     * so a channel picked for it survives the next update. Wrestling is exempt: every show is its
     * own event and merging would join two wrestlers' separate matches.
     */
    fun mergeSameSession(events: List<SportsEvent>, now: Long): List<SportsEvent> {
        if (events.size < 2) return events

        class Run(val league: League, first: SportsEvent) {
            val items = arrayListOf(first)
            val words = HashSet(sessionWords(first.title, league))
            var end = first.endMs ?: first.startMs
        }

        val out = ArrayList<SportsEvent>(events.size)
        val runs = ArrayList<Run>()
        for (event in events.sortedBy { it.startMs }) {
            val league = LiveTvSportsCatalog.league(event.leagueId)
            // A word followed by name, a league not in the catalog, wrestling: each is its own
            // thing by definition, so it neither merges nor joins a run.
            if (league == null || event.word != null || league.sport == Sport.WRESTLING) {
                out += event
                continue
            }
            val words = sessionWords(event.title, league)
            val run = if (words.isEmpty()) {
                null
            } else {
                runs.firstOrNull { candidate ->
                    candidate.league.id == league.id &&
                        event.startMs < candidate.end &&
                        event.startMs - candidate.items.first().startMs <= HOUR &&
                        words.any { it in candidate.words }
                }
            }
            if (run == null) {
                runs += Run(league, event)
            } else {
                run.items += event
                run.words += words
                run.end = maxOf(run.end, event.endMs ?: event.startMs)
            }
        }

        for (run in runs) {
            if (run.items.size == 1) {
                out += run.items.first()
                continue
            }
            val first = run.items.minWith(compareBy<SportsEvent>({ it.startMs }, { it.title }))
            val start = run.items.minOf { it.startMs }
            val end = run.items.mapNotNull { it.endMs }.maxOrNull()
            out += first.copy(
                startMs = start,
                endMs = end,
                state = when {
                    end != null && now >= end -> GameState.POST
                    now >= start -> GameState.LIVE
                    else -> GameState.PRE
                },
                subtitle = first.subtitle ?: run.items.firstNotNullOfOrNull { it.subtitle },
                guideHits = run.items.flatMap { it.guideHits }.distinctBy { (key, program) -> key + "|" + program.startMillis },
            )
        }
        return out.sortedBy { it.startMs }
    }
}
