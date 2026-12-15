package com.nuvio.app.features.livetv.sports

internal enum class SportsChannelScope { Game, Team, League, Network }
internal data class SportsChannelPick(val scope: SportsChannelScope, val key: String, val label: String)

internal fun sportsChannelPicks(event: SportsEvent): List<SportsChannelPick> = buildList {
    add(SportsChannelPick(SportsChannelScope.Game, event.id, event.title))
    event.sides.forEach { side ->
        add(SportsChannelPick(SportsChannelScope.Team, teamChannelKey(event.leagueId, side.team.id), side.team.name))
    }
    LiveTvSportsCatalog.league(event.leagueId)?.let { add(SportsChannelPick(SportsChannelScope.League, it.id, it.name)) }
    event.broadcasts.forEach { network ->
        val key = LiveTvSportsMatcher.networkKey(network)
        if (key.isNotBlank()) add(SportsChannelPick(SportsChannelScope.Network, key, network))
    }
}.distinctBy { it.scope to it.key }

internal fun LiveTvSportsSettings.channelFor(pick: SportsChannelPick): String? = when (pick.scope) {
    SportsChannelScope.Game -> eventChannels[pick.key]?.substringBeforeLast('|')
    SportsChannelScope.Team -> teamChannels[pick.key]
    SportsChannelScope.League -> leagueChannels[pick.key]
    SportsChannelScope.Network -> networkChannels[pick.key]
}

internal fun LiveTvSportsSettings.withChannelPick(
    event: SportsEvent,
    pick: SportsChannelPick,
    channelId: String?,
): LiveTvSportsSettings {
    if (pick !in sportsChannelPicks(event) || channelId?.isBlank() == true) return this
    fun Map<String, String>.update(value: String?): Map<String, String> = if (value == null) this - pick.key else this + (pick.key to value)
    val updated = when (pick.scope) {
        SportsChannelScope.Game -> copy(eventChannels = eventChannels.update(channelId?.let { "$it|${event.startMs}" }))
        SportsChannelScope.Team -> copy(teamChannels = teamChannels.update(channelId))
        SportsChannelScope.League -> copy(leagueChannels = leagueChannels.update(channelId))
        SportsChannelScope.Network -> copy(networkChannels = networkChannels.update(channelId))
    }
    // Explicitly picking a channel for this game overrides a previous "not showing" report.
    return if (channelId == null) updated else updated.copy(blocked = updated.blocked - "${event.id}|$channelId")
}

internal fun LiveTvSportsSettings.blockGameChannel(eventId: String, channelId: String): LiveTvSportsSettings {
    val old = eventChannels[eventId]?.substringBeforeLast('|')
    return copy(blocked = blocked + "$eventId|$channelId", eventChannels = if (old == channelId) eventChannels - eventId else eventChannels)
}
