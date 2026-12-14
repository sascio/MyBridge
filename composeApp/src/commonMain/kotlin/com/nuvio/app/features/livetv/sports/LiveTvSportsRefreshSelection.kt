package com.nuvio.app.features.livetv.sports

/** Followed competitions are never dropped just because a region has many leagues. */
internal fun selectSportsRefreshLeagues(
    leagues: List<League>,
    followedIds: Set<String>,
    defaultLimit: Int,
): List<League> {
    val available = leagues.filter { it.espnPath != null }
    val followed = available.filter { it.id in followedIds }
    val remaining = available.filterNot { it.id in followedIds }
    return followed + remaining.take((defaultLimit - followed.size).coerceAtLeast(0))
}
