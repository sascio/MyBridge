package com.nuvio.app.features.livetv.sports

/** Manual reminders survive an empty feed. Followed-team alerts require a scheduled, dated event. */
internal fun liveTvSportsReminderEvents(
    events: List<SportsEvent>,
    follows: LiveTvSportsFollows,
    settings: LiveTvSportsSettings,
): List<SportsEvent> {
    if (!settings.showInSidebar) return emptyList()
    val byId = events.associateBy { it.id }
    val manual = follows.reminders.map { reminder ->
        byId[reminder.eventId] ?: SportsEvent(id = reminder.eventId, leagueId = "", startMs = reminder.startMs,
            state = GameState.PRE, title = reminder.title)
    }
    val automatic = if (settings.remindMyTeams) events.filter { event ->
        event.state == GameState.PRE && event.hasTime && event.source != EventSource.GUIDE &&
            (event.leagueId in follows.leagues || event.sides.any { follows.followsTeam(event.leagueId, it.team.id) } ||
                (event.leagueId in follows.pins && LiveTvSportsCatalog.league(event.leagueId)?.kind == LeagueKind.EVENT))
    } else emptyList()
    return (manual + automatic).distinctBy { it.id }.sortedBy { it.startMs }
}
