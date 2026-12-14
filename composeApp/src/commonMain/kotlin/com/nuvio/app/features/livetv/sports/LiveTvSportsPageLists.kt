package com.nuvio.app.features.livetv.sports

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest

/**
 * Preparing the Sports page's lists, ported from the reference `SportsPageLists`.
 *
 * The page shows one day at a time with a strip of channels' worth of games in it, and building
 * those lists walks every game the app knows about — around a thousand on a busy Saturday — to
 * filter, group and sort it. The reference did that on the screen thread every fifteen seconds
 * and on every score change, which is exactly the kind of work that makes a page stutter while it
 * scrolls. None of it needs to be on the screen thread, so none of it is.
 */

/** Page preparation stays off the screen thread, including the first day/filter selection. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
internal fun <T> Flow<T>.prepareSportsPages(build: (T) -> SportsPageData): Flow<SportsPageData> =
    mapLatest { build(it) }.flowOn(Dispatchers.Default)

/**
 * A previous selection's games must not appear beneath the newly selected day or filter.
 *
 * The rebuild is asynchronous, so between a tap and the new lists arriving the page still holds
 * the old ones. Showing those under the new heading is a page that appears to have the wrong
 * games for a beat, so a list is only used once its query is the one on screen.
 */
internal fun sportsPageFor(query: SportsPageQuery, latest: SportsPageData?): SportsPageData? =
    latest?.takeIf { it.query == query }

/**
 * What the Sports page shows: the day, the filter (My Teams, All Events, a sport…), the sport
 * picked under All Events, and My Teams' sport (null: all of them). Set by the screen.
 */
internal data class SportsPageQuery(
    val day: Int,
    val chip: String,
    val allSportPick: String?,
    val rowsSport: Sport?,
) {
    val leagueView: String? get() = chip.takeIf { it.startsWith(CHIP_LEAGUE) }?.removePrefix(CHIP_LEAGUE)
    val rowsPage: Boolean get() = chip == CHIP_MINE || rowsSport != null
}

/** The day's games split the way the page shows them. */
internal class DaySections(
    /** Live in the feed all week (golf, tennis, a race weekend) but not on a channel yet. */
    val weekLong: List<SportsEvent>,
    val live: List<SportsEvent>,
    val upcoming: List<SportsEvent>,
    val finished: List<SportsEvent>,
    /** How many are actually on a channel now, which is what the Live Now badge counts. */
    val liveCount: Int,
)

/** The page's lists for one [query]: the day's games, its sports, its sections, and My Teams' rows. */
internal class SportsPageData(
    val query: SportsPageQuery,
    val dayEvents: List<SportsEvent>,
    val allSports: List<Sport>,
    /** The sport picked under All Events, if the day has it. */
    val allSport: String?,
    val sections: DaySections,
    /** My Teams' rows; null except on My Teams (or when a sport narrows it). */
    val rows: MyTeamsPage?,
)

/**
 * What the page builder needs from the repository.
 *
 * Narrow on purpose: the lists are pure functions of these answers and the events, so they can be
 * tested against a table of games without a network, a disk cache or a clock. The repository
 * implements it; nothing else needs to.
 */
internal interface SportsPageSource {
    /** Local midnight of [offset] days from today. */
    fun dayStart(offset: Int): Long

    /** The leagues to show, in the order the viewer's region wants them. */
    fun activeLeagues(settings: LiveTvSportsSettings, follows: LiveTvSportsFollows): List<League>

    /** Day zero of the window the page's strip covers, for the "this week" edges. */
    val daysAhead: Int
}

/**
 * Builds the Sports page's lists.
 *
 * The rules that matter, all of them carried over from the reference:
 *
 *  * A finished game belongs to the day it finished, not to every day of its date range. A race
 *    weekend or a tournament has dates spanning several days; once it is over, repeating it on
 *    each of them fills the page with things that cannot be watched.
 *  * A tournament still to come belongs to the day it starts, for the same reason in reverse.
 *  * One under way belongs to today and the days ahead it still runs — not the days before now,
 *    or yesterday's page would be full of things happening now.
 *  * "Only games on my channels" leaves out games nothing is showing, but never hides a result, a
 *    game of a team you follow, or a name you follow: those are the reasons to open the page.
 *  * Golf and tennis say "in progress" all week in the feed. They count as live only while one of
 *    the viewer's channels is actually showing them, or the Live Now row would never empty.
 */
internal object LiveTvSportsPageLists {

    fun build(
        source: SportsPageSource,
        q: SportsPageQuery,
        events: List<SportsEvent>,
        known: List<SportsEvent>,
        matches: Map<String, List<ChannelMatch>>,
        follows: LiveTvSportsFollows,
        settings: LiveTvSportsSettings,
        hasChannels: Boolean,
        now: Long,
        deviceRegionCode: String = "",
    ): SportsPageData {
        val dayStart = source.dayStart(q.day)
        val dayEnd = source.dayStart(q.day + 1)
        val active = source.activeLeagues(settings, follows).map { it.id }.toSet() + LiveTvSportsPageLists.OTHER_ID
        val filterToChannels = settings.onlyOnMyChannels && hasChannels && matches.isNotEmpty()
        val leagueView = q.leagueView
        val weekStart = source.dayStart(-1)
        val weekEnd = source.dayStart(source.daysAhead + 1)

        val dayEvents = if (leagueView != null) {
            events.filter { ev ->
                ev.leagueId == leagueView && ev.startMs < weekEnd && (ev.endMs ?: ev.startMs) >= weekStart
            }
        } else {
            events.filter { ev -> ev.leagueId in active && onDay(ev, now, dayStart, dayEnd) && passesChannelFilter(ev, follows, matches, filterToChannels) }
        }

        // All Events only: narrow the day to one sport (the sport row under the days).
        val order = LiveTvSportsCatalog.sportsOrder(settings, deviceRegionCode)
        val allSports = dayEvents.mapNotNull { LiveTvSportsCatalog.league(it.leagueId)?.sport }.distinct()
            .sortedBy { order.indexOf(it).let { index -> if (index < 0) 99 else index } }
        val allSport = q.allSportPick?.takeIf { pick -> allSports.any { it.name == pick } }
        val shown = when (q.chip) {
            CHIP_MINE -> dayEvents.filter { isMine(it, follows) }
            CHIP_LIVE -> dayEvents.filter { it.state == GameState.LIVE }
            CHIP_ALL -> if (allSport == null) dayEvents else dayEvents.filter { LiveTvSportsCatalog.league(it.leagueId)?.sport?.name == allSport }
            else -> if (q.chip.startsWith(CHIP_LEAGUE)) dayEvents
            else dayEvents.filter { LiveTvSportsCatalog.league(it.leagueId)?.sport?.name == q.chip }
        }

        // League rank as a lookup; it used to be a list search inside every sort comparison.
        val leagueRank = LiveTvSportsCatalog.ordered(settings, deviceRegionCode)
            .mapIndexed { index, league -> league.id to index }
            .toMap()
        fun rank(ev: SportsEvent) = leagueRank[ev.leagueId] ?: 999

        fun airingNow(ev: SportsEvent): Boolean = matches[ev.id]?.any { match ->
            match.program?.let { now >= it.startMillis && now < it.endMillis } == true
        } == true

        val weekLong = shown.filter { !it.hasTime && it.state == GameState.LIVE && !airingNow(it) }
        val weekIds = weekLong.mapTo(HashSet()) { it.id }

        val live = shown.filter { it.state == GameState.LIVE && it.id !in weekIds }
            .sortedWith(
                compareByDescending<SportsEvent> { isMine(it, follows) }
                    .thenByDescending { matches[it.id]?.isNotEmpty() == true }
                    .thenBy { rank(it) }
                    .thenBy { it.startMs },
            )

        val upcoming = shown.filter { it.state == GameState.PRE || it.state == GameState.OFF }
            .sortedWith(
                compareBy<SportsEvent> { if (it.hasTime) it.startMs else Long.MIN_VALUE }
                    .thenByDescending { isMine(it, follows) }
                    .thenBy { rank(it) },
            )

        val finished = shown.filter { it.state == GameState.POST }
            .sortedWith(compareByDescending<SportsEvent> { it.startMs }.thenBy { rank(it) })
            // A league view is a whole season; showing all of it is not a page.
            .let { if (leagueView != null) it.take(12) else it }

        val liveCount = dayEvents.count { it.state == GameState.LIVE && (it.hasTime || airingNow(it)) }

        val rows = if (q.rowsPage) {
            LiveTvSportsRows.build(known, follows, now, q.rowsSport) { isMine(it, follows) }
        } else {
            null
        }

        return SportsPageData(
            query = q,
            dayEvents = dayEvents,
            allSports = allSports,
            allSport = allSport,
            sections = DaySections(weekLong, live, upcoming, finished, liveCount),
            rows = rows,
        )
    }

    /** Whether an event belongs on the day being shown, by the reference's rules. */
    private fun onDay(ev: SportsEvent, now: Long, dayStart: Long, dayEnd: Long): Boolean = when {
        // A finished game or event shows on the day it finished only.
        ev.state == GameState.POST -> {
            val finished = if (ev.hasTime) ev.startMs else minOf(ev.endMs ?: ev.startMs, now)
            finished in dayStart until dayEnd
        }
        ev.hasTime -> ev.startMs in dayStart until dayEnd
        // A tournament or race weekend still to come: on the day it starts only.
        ev.state == GameState.PRE -> ev.startMs in dayStart until dayEnd
        // One under way: today and the days ahead it still runs (not the days before today).
        else -> dayEnd > now && ev.startMs < dayEnd && (ev.endMs ?: (ev.startMs + 1)) >= dayStart
    }

    private fun passesChannelFilter(
        ev: SportsEvent,
        follows: LiveTvSportsFollows,
        matches: Map<String, List<ChannelMatch>>,
        filterToChannels: Boolean,
    ): Boolean {
        if (!filterToChannels) return true
        return ev.state == GameState.POST || isMine(ev, follows) || matches[ev.id]?.isNotEmpty() == true
    }

    /**
     * The synthetic league id for shows the guide knows about but no feed does, kept exactly as
     * the reference names it: a stored follow or a saved match refers to it by this string.
     */
    internal const val OTHER_ID = "guide/other"
}

/** The chips the page's filter row carries. */
internal const val CHIP_MINE = "mine"
internal const val CHIP_LIVE = "live"
internal const val CHIP_ALL = "all"
internal const val CHIP_LEAGUE = "league:"
