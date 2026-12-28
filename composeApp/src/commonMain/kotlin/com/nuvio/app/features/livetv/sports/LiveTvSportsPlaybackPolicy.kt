package com.nuvio.app.features.livetv.sports

import kotlinx.coroutines.CancellationException

/**
 * Which leagues must stay warm while the viewer is watching a film.
 *
 * Sports data is mostly a background cost: fourteen leagues polled so a page opens quickly. A movie
 * is different — the box is decoding video, and a burst of feed requests competes with it. So while
 * one plays, only the leagues something *notifies* the viewer about keep updating; the rest wait.
 *
 * The set is worked out from what the viewer asked to be told about rather than from what they
 * follow. A followed team whose alert is off does not need its league kept warm, and a single game
 * they set an alert on does, even if they follow nothing — which the reference has as its own line,
 * because a per-game alert is independent of the followed-team setting.
 */
object LiveTvSportsPlaybackPolicy {

    /** Twelve hours: an alert older than this is for a game that has already finished. */
    private const val ALERT_WINDOW_MILLIS = 12 * 60 * 60_000L

    fun requiredLeagues(
        settings: LiveTvSportsSettings,
        follows: LiveTvSportsFollows,
        events: List<SportsEvent>,
        pinnedGames: List<String>,
        now: Long,
    ): Set<String> {
        val out = HashSet<String>()

        // A followed team, or a followed league, only matters here when something is going to be
        // said about it.
        if (settings.scoringAlerts || settings.remindMyTeams) {
            for (team in follows.teams) {
                out += team.leagueId
                out += LiveTvSportsCatalog.relatedLeagues(team.leagueId)
            }
            out += follows.leagues
        }
        if (settings.remindMyTeams) {
            // A pinned competition is a calendar rather than a game, so its league is an event kind.
            out += follows.pins.filter { LiveTvSportsCatalog.league(it)?.kind == LeagueKind.EVENT }
        }

        // Per-game alerts are independent of the followed-team alert setting: a viewer who turned
        // team reminders off can still have asked to be told about one specific match.
        out += follows.alertGames
            .filter { it.startMs > now - ALERT_WINDOW_MILLIS }
            .map { it.leagueId }

        // Scores in the sidebar are a notification too: the pinned games' leagues must be current.
        val eventIds = follows.reminders.mapTo(HashSet()) { it.eventId }
        if (settings.showInSidebar && settings.pinnedScores && !settings.hideScores) {
            eventIds += pinnedGames
        }
        out += events.filter { it.id in eventIds }.map { it.leagueId }

        return out
    }
}

/**
 * A guide search abandoned because a film started, not because anything failed.
 *
 * Its own type because the caller has to be able to tell the two apart: a deferred search must not
 * be published as an empty result, which would tell the viewer nothing is on.
 */
class LiveTvSportsMatchDeferred :
    CancellationException("Sports matching deferred during movie playback")

/**
 * Runs [block], turning a failure into a `Result` but letting a cancellation through.
 *
 * Swallowing a cancellation is how a deferred search becomes an empty one, so it is rethrown.
 */
inline fun <T> sportsCatching(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (error: Throwable) {
    if (error is CancellationException) throw error
    Result.failure(error)
}
