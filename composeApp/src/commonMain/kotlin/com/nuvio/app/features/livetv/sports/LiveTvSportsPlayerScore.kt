package com.nuvio.app.features.livetv.sports

/** Weak network-only matches must not put another game's score over this channel. */
internal fun liveTvSportsPlayerEvent(
    channelId: String,
    events: List<SportsEvent>,
    matches: Map<String, List<LiveTvSportsMatcher.Match>>,
): SportsEvent? {
    val candidates = events.mapNotNull { event ->
        if (event.state != GameState.LIVE || !event.hasScore) return@mapNotNull null
        val score = matches[event.id]?.filter { it.channel.id == channelId && !it.catchup }?.maxOfOrNull { it.score }
        if (score != null && score >= 52) event to score else null
    }
    val confident = candidates.filter { it.second >= 80 }
    if (confident.isEmpty()) return candidates.singleOrNull()?.first
    val best = confident.maxOf { it.second }
    return confident.singleOrNull { it.second == best }?.first
}
