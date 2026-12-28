package com.nuvio.app.features.livetv.sports

/**
 * Whether a game is one of the viewer's, ported from the reference `SportsUi.isMine`.
 *
 * This single predicate decides what appears under My Teams, what leads Live & Upcoming, and
 * which leagues the repository keeps up to date. It is deliberately generous: anything the
 * viewer has expressed an interest in counts, so a followed team playing is theirs, a followed
 * league is theirs, a name they follow matching a game is theirs, and so is a game they set a
 * reminder on — even when they follow nothing else about it.
 */
fun isMine(event: SportsEvent, follows: LiveTvSportsFollows): Boolean =
    event.leagueId in follows.leagues ||
        event.word != null ||
        // A followed event sport (UFC, F1, wrestling): its events are yours, because there is no
        // team to pick. This is why a followed race league fills My Teams with races.
        (event.leagueId in follows.pins &&
            LiveTvSportsCatalog.league(event.leagueId)?.kind == LeagueKind.EVENT) ||
        event.sides.any { follows.followsTeam(event.leagueId, it.team.id) } ||
        follows.reminders.any { it.eventId == event.id }

/** When a game is expected to end, for a card's progress and for pruning. */
fun endOf(event: SportsEvent): Long {
    val league = LiveTvSportsCatalog.league(event.leagueId)
    return event.endMs?.takeIf { event.hasTime } ?: (event.startMs + (league?.minutes ?: 120) * 60_000L)
}
