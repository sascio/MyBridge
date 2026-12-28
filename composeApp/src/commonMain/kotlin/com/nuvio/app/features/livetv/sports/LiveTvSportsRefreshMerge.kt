package com.nuvio.app.features.livetv.sports

/** Keep the last events for failed feeds only; successful empty feeds replace old data. */
internal fun mergeSportsRefreshEvents(
    previous: List<SportsEvent>,
    leagueIds: List<String>,
    results: List<Result<List<SportsEvent>>>,
): List<SportsEvent> {
    require(leagueIds.size == results.size)
    val failed = leagueIds.zip(results).filter { it.second.isFailure }.map { it.first }.toSet()
    return (results.flatMap { it.getOrNull().orEmpty() } + previous.filter { it.leagueId in failed })
        .distinctBy { it.id }
        .sortedBy { it.startMs }
}
