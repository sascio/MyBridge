package com.nuvio.app.features.livetv.recovery

import com.nuvio.app.features.livetv.LiveTvChannel

/**
 * Recovering the user's connection to a channel that moved.
 *
 * Channels are identified by [LiveTvChannel.id], which is derived from the stream URL so
 * that it is stable across launches. It is not, however, stable across a *provider*
 * change: when a supplier moves a stream to a new host, renames the entry, or renumbers
 * the playlist, the same channel comes back with a different id. Favourites, recents,
 * and the last-watched channel are all stored against that id, so without recovery the
 * viewer silently loses them and a channel they never chose to remove quietly stops
 * being theirs.
 *
 * The matching below is deliberately conservative. A wrong match is worse than no match:
 * no match leaves a favourite pointing at something gone (visible, explainable, and
 * correctable), while a wrong match silently attaches someone's favourite to a different
 * channel. So a candidate only wins when it is the *only* plausible one.
 */
internal object LostChannels {

    /**
     * Why a lost channel is believed to be [LiveTvChannel] now.
     *
     * Recorded rather than just returning the mapping, because "we moved your favourite
     * because the stream URL changed" is a statement the app should be able to stand
     * behind, and because it makes the tests describe intent rather than tuples.
     */
    enum class MatchReason {
        /** Same stream URL: the id changed for another reason (e.g. playlist reordering). */
        SAME_STREAM,

        /** Same `tvg-id`: the same EPG identity, so almost certainly the same channel. */
        SAME_EPG_ID,

        /**
         * Same name within the same playlist. The weakest signal, and the only one that
         * can be wrong in a way the viewer notices, so it is used last and only when
         * exactly one channel has that name.
         */
        SAME_NAME,
    }

    data class Recovered(
        val lostId: String,
        val channel: LiveTvChannel,
        val reason: MatchReason,
    )

    /**
     * Matches [lostIds] - stored ids that no longer resolve - against [available].
     *
     * [previous] is the channel list as it was before this refresh. It supplies the
     * details a bare id no longer can: the old name, guide id and playlist. Without it
     * nothing but a URL match is possible, which is why recovery is attempted with the
     * list the app had, not just the ids it kept.
     *
     * A channel is claimed by at most one lost id, and an id is recovered at most once.
     */
    fun recover(
        lostIds: Collection<String>,
        previous: List<LiveTvChannel>,
        available: List<LiveTvChannel>,
    ): List<Recovered> {
        if (lostIds.isEmpty() || available.isEmpty()) return emptyList()
        val lost = previous.filter { it.id in lostIds }
        if (lost.isEmpty()) return emptyList()

        val liveById = available.associateBy { it.id }
        val claimed = HashSet<String>()
        val out = ArrayList<Recovered>(lost.size)

        lost.forEach { old ->
            // Already present under the same id: nothing was lost after all.
            if (old.id in liveById) return@forEach

            val candidate = candidateFor(old, available, claimed) ?: return@forEach
            claimed += candidate.first.id
            out += Recovered(lostId = old.id, channel = candidate.first, reason = candidate.second)
        }
        return out
    }

    private fun candidateFor(
        old: LiveTvChannel,
        available: List<LiveTvChannel>,
        claimed: Set<String>,
    ): Pair<LiveTvChannel, MatchReason>? {
        // Stay within the same playlist: two playlists can carry the same channel name,
        // and crossing between them would attach a favourite to a different source.
        val scope = available.filter { it.playlistId == old.playlistId && it.id !in claimed }
        if (scope.isEmpty()) return null

        unique(scope.filter { it.streamUrl.isNotBlank() && it.streamUrl == old.streamUrl })
            ?.let { return it to MatchReason.SAME_STREAM }

        val oldEpg = old.epgId?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        if (oldEpg != null) {
            unique(
                scope.filter { it.epgId?.trim()?.lowercase() == oldEpg },
            )?.let { return it to MatchReason.SAME_EPG_ID }
        }

        val oldName = normalizeName(old.name)
        if (oldName.isNotEmpty()) {
            unique(scope.filter { normalizeName(it.name) == oldName })
                ?.let { return it to MatchReason.SAME_NAME }
        }
        return null
    }

    /** The single element, or null when there are none or several. */
    private fun <T> unique(items: List<T>): T? = items.singleOrNull()

    /**
     * A name reduced to what identifies it rather than how it is decorated.
     *
     * Providers append quality and region markers that change independently of the
     * channel - "BBC One HD", "BBC One (FHD)", "BBC One 4K". Treating those as the same
     * name is what lets a favourite survive a provider bumping the quality tier, which is
     * one of the most common ways a channel "disappears".
     */
    internal fun normalizeName(name: String): String {
        var value = name.lowercase().trim()
        // Repeats: a provider can stack markers.
        while (true) {
            val stripped = value
                .replace(QUALITY_SUFFIX, "")
                .replace(DUPLICATE_SUFFIX, "")
                .trim()
            if (stripped == value) break
            value = stripped
        }
        return value.replace(WHITESPACE, " ").trim()
    }

    private val QUALITY_SUFFIX = Regex("""\s*[\[(]?\b(fhd|uhd|hd|sd|4k|8k|hevc|h\.?26[45])\b[\])]?\s*$""")
    private val DUPLICATE_SUFFIX = Regex("""\s*#\d+\s*$""")
    private val WHITESPACE = Regex("""\s+""")
}

/**
 * What changed for the viewer between two channel lists.
 *
 * Surfaced so the app can say "3 channels are no longer in your playlist" rather than
 * letting them vanish silently - which is the behaviour that makes people believe the
 * app deleted their setup.
 */
internal data class ChannelListChange(
    val added: List<LiveTvChannel> = emptyList(),
    val removed: List<LiveTvChannel> = emptyList(),
    val recovered: List<LostChannels.Recovered> = emptyList(),
) {
    val isMeaningful: Boolean get() = added.isNotEmpty() || removed.isNotEmpty()
}

/**
 * Compares the grid before and after a refresh.
 *
 * [removed] is what the user should be told about. It excludes anything recovered, so a
 * channel that merely moved is not reported as gone - reporting it would train the viewer
 * to ignore the message.
 */
internal fun channelListChange(
    before: List<LiveTvChannel>,
    after: List<LiveTvChannel>,
): ChannelListChange {
    val afterIds = after.mapTo(HashSet()) { it.id }
    val beforeIds = before.mapTo(HashSet()) { it.id }
    val removed = before.filter { it.id !in afterIds }
    val recovered = LostChannels.recover(
        lostIds = removed.map { it.id },
        previous = before,
        available = after,
    )
    val recoveredOldIds = recovered.mapTo(HashSet()) { it.lostId }
    return ChannelListChange(
        added = after.filter { it.id !in beforeIds },
        removed = removed.filter { it.id !in recoveredOldIds },
        recovered = recovered,
    )
}

/**
 * The favourite and recent ids after recovery has been applied.
 *
 * Rewriting the stored id is what actually preserves the favourites: leaving the old ids
 * in place would keep them pointing at nothing, so the recovery would be cosmetic.
 *
 * An id that is neither recovered nor present in [available] is dropped. Keeping it
 * would leave a favourite that can never be shown and, worse, would keep counting toward
 * any "you have N favourites" total while being invisible in the grid.
 */
internal data class RestoredChannelIds(
    val favoriteChannelIds: Set<String>,
    val recentChannelIds: List<String>,
    val lastWatchedChannelId: String?,
)

internal fun restoreChannelIds(
    favoriteChannelIds: Set<String>,
    recentChannelIds: List<String>,
    lastWatchedChannelId: String?,
    recovered: List<LostChannels.Recovered>,
    available: List<LiveTvChannel>,
): RestoredChannelIds {
    val replacement = recovered.associate { it.lostId to it.channel.id }
    val availableIds = available.mapTo(HashSet()) { it.id }
    fun remap(id: String): String? {
        replacement[id]?.let { return it }
        return if (id in availableIds) id else null
    }
    val favorites = favoriteChannelIds.mapNotNullTo(LinkedHashSet()) { remap(it) }
    // Recents keep their order, which is what the row is sorted by.
    val recents = recentChannelIds.mapNotNull { remap(it) }.distinct()
    return RestoredChannelIds(
        favoriteChannelIds = favorites,
        recentChannelIds = recents,
        lastWatchedChannelId = lastWatchedChannelId?.let { remap(it) },
    )
}
