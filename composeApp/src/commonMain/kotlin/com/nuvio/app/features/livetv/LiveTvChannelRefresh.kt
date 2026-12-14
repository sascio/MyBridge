package com.nuvio.app.features.livetv

/** Keep channel identities unique and reuse the previous source's identity on refresh. */
internal fun uniqueLiveTvChannelIds(
    channels: List<LiveTvChannel>,
    previous: List<LiveTvChannel> = emptyList(),
    reservedIds: Set<String> = emptySet(),
): List<LiveTvChannel> {
    // Match by source and visible metadata rather than URL alone: different groups or
    // guide entries can legitimately use the same stream. Headers may rotate independently.
    data class Key(val source: String?, val url: String, val name: String, val group: String?, val epg: String?)
    fun key(channel: LiveTvChannel) = Key(channel.playlistId, channel.streamUrl, channel.name, channel.group, channel.epgId)
    val oldIds = previous.groupBy(::key).mapValues { (_, matches) -> ArrayDeque(matches.map { it.id }) }
    val used = HashSet<String>(channels.size + reservedIds.size).apply { addAll(reservedIds) }
    return channels.map { channel ->
        val oldId = oldIds[key(channel)]?.removeFirstOrNull()
        val desired = oldId ?: channel.id
        if (used.add(desired)) return@map channel.copy(id = desired)
        val suffix = (channel.playlistId ?: "source").hashCode().toUInt().toString(16)
        val base = "${channel.id}:$suffix"
        var candidate = base
        var count = 1
        while (!used.add(candidate)) candidate = "$base:${count++}"
        channel.copy(id = candidate)
    }
}

/** A failed source is not evidence that its channels have been deleted. */
internal fun retainFailedLiveTvChannels(
    fresh: List<LiveTvChannel>,
    previous: List<LiveTvChannel>,
    failedSourceIds: Set<String>,
): List<LiveTvChannel> {
    if (failedSourceIds.isEmpty()) return fresh
    val seen = fresh.mapTo(HashSet()) { it.id }
    return fresh + previous.filter { it.playlistId in failedSourceIds && seen.add(it.id) }
}
