package com.nuvio.app.features.livetv.sports

/**
 * Which games the sidebar's Sports section may show, and how its chips stand for page queries.
 *
 * Ported from the reference `SportsWatchPolicy.kt`. What is here is the part that decides things
 * about games and queries; the part that decides about *channels* (hidden playlists, parental
 * locks, add-on prefixes) needs the live guide's channel model, which this branch has not ported
 * yet, and stays with the sidebar that will use it.
 */
object LiveTvSportsWatchPolicy {
    private const val MINUTE = 60_000L

    /** A game that has not started is still worth a row until this long after kick-off. */
    const val STARTED_GRACE_MS = 15 * MINUTE

    /** A game about to start is worth a row this long before it does. */
    const val STARTING_SOON_MS = 30 * MINUTE

    const val FILTER_MINE = "mine"
    const val FILTER_ALL = "all"
    const val FILTER_LIVE = "live"
    private const val FILTER_SPORT = "sport:"

    /** A filter chip over the Sports list: My Sports, All Events, Live Now, or one sport. */
    data class Filter(val key: String, val icon: String, val label: String)

    /** A game the sidebar can show, with the channel matches it was found on. */
    data class Game(val event: SportsEvent, val matches: List<ChannelMatch>)

    /** One row of the sidebar's Sports section. */
    data class Row(val key: String, val title: String, val games: List<Game>)

    /**
     * Whether a game is live now, or about to be.
     *
     * A game with no start time is never "about to" start: the feed gives a date without a time,
     * and guessing noon would put it in the sidebar at the wrong hour. A game that kicked off
     * within the grace period is still shown — feeds are late — but not one from hours ago.
     */
    fun liveEvent(event: SportsEvent, now: Long): Boolean = when (event.state) {
        GameState.LIVE -> true
        GameState.PRE -> event.hasTime &&
            event.startMs >= now - STARTED_GRACE_MS &&
            event.startMs <= now + STARTING_SOON_MS
        GameState.POST, GameState.OFF -> false
    }

    /** Whether an opening profile and the current one are the same. */
    fun sameProfile(opening: Int, current: Int): Boolean = opening == current

    /**
     * My Sports (when something is followed), All Events, Live Now, then each sport with a game
     * on now or soon, in the app's sport order.
     */
    fun filters(
        games: List<Game>,
        follows: LiveTvSportsFollows,
        settings: LiveTvSportsSettings,
    ): List<Filter> {
        val order = LiveTvSportsCatalog.sportsOrder(settings)
        val sports = games.mapNotNull { LiveTvSportsCatalog.league(it.event.leagueId)?.sport }
            .distinct()
            .sortedBy { order.indexOf(it).let { i -> if (i < 0) 99 else i } }
        return buildList {
            if (!follows.isEmpty) add(Filter(FILTER_MINE, "★", "My Sports"))
            add(Filter(FILTER_ALL, "▦", "All Events"))
            add(Filter(FILTER_LIVE, "●", "Live Now"))
            sports.forEach { add(Filter(FILTER_SPORT + it.name, it.icon, it.label)) }
        }
    }

    /**
     * Which chip a query is, or null for one the chips do not offer — a league, say, reached some
     * other way.
     */
    fun filterKey(query: SportsPageQuery): String? = when {
        query.chip == CHIP_MINE && query.rowsSport == null -> FILTER_MINE
        query.chip == CHIP_LIVE -> FILTER_LIVE
        query.chip == CHIP_ALL -> query.allSportPick?.let { FILTER_SPORT + it } ?: FILTER_ALL
        else -> null
    }

    /** The query a chip stands for: today, so the list is what is on now. */
    fun filterQuery(key: String): SportsPageQuery = when {
        key == FILTER_MINE -> SportsPageQuery(0, CHIP_MINE, null, null)
        key == FILTER_LIVE -> SportsPageQuery(0, CHIP_LIVE, null, null)
        key.startsWith(FILTER_SPORT) -> SportsPageQuery(0, CHIP_ALL, key.removePrefix(FILTER_SPORT), null)
        else -> SportsPageQuery(0, CHIP_ALL, null, null)
    }

    /**
     * The games the sidebar may show: live or about to start, not in a hidden league, one per id,
     * live first and then by start time.
     */
    fun games(
        events: List<SportsEvent>,
        matches: Map<String, List<ChannelMatch>>,
        settings: LiveTvSportsSettings,
        now: Long,
    ): List<Game> {
        if (!settings.showInSidebar) return emptyList()
        return events.asSequence()
            .filter { liveEvent(it, now) && it.leagueId !in settings.hiddenLeagues }
            .distinctBy { it.id }
            .sortedWith(
                compareBy<SportsEvent> { if (it.state == GameState.LIVE) 0 else 1 }
                    .thenBy { it.startMs }
                    .thenBy { it.id },
            )
            .map { event -> Game(event, matches[event.id].orEmpty().distinctBy { it.channelKey }) }
            .toList()
    }

    /**
     * The sidebar's rows.
     *
     * My Sports reuses the page's own rows, because those are grouped by team and league rather
     * than all thrown together by start time. Everything else follows the All Events page's
     * visible order, where untimed tournaments come after Live Now and Coming Up — sorting their
     * week-start date ahead of today's games would be wrong.
     */
    fun rows(
        page: SportsPageData,
        events: List<SportsEvent>,
        matches: Map<String, List<ChannelMatch>>,
        settings: LiveTvSportsSettings,
        now: Long,
    ): List<Row> {
        val current = games(events, matches, settings, now).associateBy { it.event.id }
        fun row(key: String, title: String, ordered: List<SportsEvent>): Row? {
            val games = ordered.mapNotNull { current[it.id] }.distinctBy { it.event.id }
            return games.takeIf { it.isNotEmpty() }?.let { Row(key, title, it) }
        }
        page.rows?.let { my ->
            return my.rows.mapNotNull { row(it.key, it.title, it.events) }
        }
        return listOfNotNull(
            row("live", "Live Now", page.sections.live),
            row("upcoming", if (page.query.day > 0) "Schedule" else "Coming Up", page.sections.upcoming),
            row("week", "This Week", page.sections.weekLong),
        )
    }
}
