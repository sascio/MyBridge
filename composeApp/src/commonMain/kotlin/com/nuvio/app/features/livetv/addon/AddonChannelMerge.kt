package com.nuvio.app.features.livetv.addon

import com.nuvio.app.features.livetv.LiveTvChannel

/**
 * How addon channels are presented beside playlist channels.
 *
 * Addon channels are marked with an id prefix rather than a separate flag on
 * [LiveTvChannel], so nothing downstream has to grow a new field to tell them apart -
 * the same grid, the same favourites, the same history and the same EPG matching apply
 * either way. That is what makes them a native part of Live TV rather than a second
 * list beside it.
 */
internal const val ADDON_CHANNEL_ID_PREFIX = "addon:"

/** The id a channel from [source] with upstream id [channelId] gets in the grid. */
internal fun addonLiveTvChannelId(sourceId: String, channelId: String): String =
    "$ADDON_CHANNEL_ID_PREFIX$sourceId::$channelId"

internal fun LiveTvChannel.isAddonChannel(): Boolean = id.startsWith(ADDON_CHANNEL_ID_PREFIX)

/**
 * The group an addon's channels are filed under.
 *
 * Grouping by addon (rather than inventing categories the catalogue does not provide)
 * means the existing group filter, and the existing parental group lock, work on them
 * unchanged. An addon with one channel still needs a group so it can be hidden.
 */
internal fun addonChannelGroup(addonName: String): String =
    addonName.trim().ifBlank { "Add-ons" }

/**
 * Builds the grid rows for [addonChannels].
 *
 * These carry no stream URL: it is resolved on tune-in, because an addon's live link is
 * short-lived and resolving it here would hand the viewer a URL that has expired by the
 * time they press the channel. [resolveAddonStream] supplies it instead.
 */
internal fun addonChannelsToLiveTv(addonChannels: List<AddonChannel>): List<LiveTvChannel> =
    addonChannels.map { channel ->
        LiveTvChannel(
            id = addonLiveTvChannelId(channel.sourceId, channel.id),
            name = channel.name,
            // Empty on purpose; filled at tune-in. See the type's docs.
            streamUrl = "",
            logoUrl = channel.logoUrl,
            group = addonChannelGroup(channel.addonName),
            playlistId = channel.sourceId,
            playlistName = channel.addonName,
        )
    }

/** Restore catalogue identities only for installed, enabled add-ons whose manifest is unavailable. */
internal fun cachedAddonChannelSources(rows: List<LiveTvChannel>, pendingManifestUrls: Set<String>): List<AddonChannelSource> {
    if (pendingManifestUrls.isEmpty()) return emptyList()
    val manifests = pendingManifestUrls.sortedByDescending { it.length }
    return rows.asSequence().filter { it.isAddonChannel() }.mapNotNull { row ->
        val sourceId = row.playlistId ?: return@mapNotNull null
        val manifestUrl = manifests.firstOrNull { sourceId.startsWith("$it#") } ?: return@mapNotNull null
        val catalogId = sourceId.removePrefix("$manifestUrl#").takeIf { it.isNotBlank() } ?: return@mapNotNull null
        AddonChannelSource(sourceId, manifestUrl, row.playlistName.orEmpty(), catalogId, catalogId)
    }.distinctBy { it.id }.toList()
}

/**
 * Folds freshly loaded addon channels into an existing grid.
 *
 * Playlist channels are kept exactly as they are - a failed addon load must not disturb
 * them - successful addon sources are replaced, while failed sources keep their old
 * channels. A channel a successful source stopped returning disappears from the grid
 * without touching anything the user owns.
 *
 * Favourites and history are keyed by channel id, and an addon channel's id is derived
 * from its source and upstream id, so a channel that comes back after an addon outage
 * returns to the same favourite rather than appearing as a stranger.
 */
internal fun mergeAddonChannels(
    existing: List<LiveTvChannel>,
    addonChannels: List<LiveTvChannel>,
    failedSourceIds: Set<String> = emptySet(),
): List<LiveTvChannel> {
    val playlists = existing.filterNot { it.isAddonChannel() }
    val priorAddon = existing.filter { it.isAddonChannel() }.associateBy { it.id }
    // A channel the addon still offers keeps whatever the user attached to it. The model
    // is immutable, so identity survival is what matters here: the id is unchanged, and
    // favourites/history are stored against that id.
    val refreshed = addonChannels.map { fresh ->
        priorAddon[fresh.id]?.let { fresh.copy(epgId = it.epgId) } ?: fresh
    }
    // Keep only channels from sources that actually failed. Sources that succeeded,
    // were disabled, or were uninstalled must not inherit stale rows indefinitely.
    val refreshedIds = refreshed.mapTo(HashSet()) { it.id }
    val retained = existing.filter {
        it.isAddonChannel() && it.playlistId in failedSourceIds && it.id !in refreshedIds
    }
    return playlists + refreshed + retained
}

/**
 * Which previously known addon channels are gone.
 *
 * Returned rather than acted on: the caller decides whether to tell the viewer. Silence
 * would be wrong (a channel that vanished is a fact worth surfacing), but so would
 * deleting the user's favourite, so removal is reported and not applied.
 */
internal fun vanishedAddonChannels(
    before: List<LiveTvChannel>,
    after: List<LiveTvChannel>,
): List<LiveTvChannel> {
    val present = after.mapTo(HashSet()) { it.id }
    return before.filter { it.isAddonChannel() && it.id !in present }
}
