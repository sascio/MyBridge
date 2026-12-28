package com.nuvio.app.features.livetv.filter

import com.nuvio.app.features.livetv.LiveTvChannel

/**
 * The viewer's own names for things: renames, numbers, group names, logos.
 *
 * Saved against a channel's own id, which is derived from its stream URL. That is stable
 * across refreshes, which is the whole point — a provider changing a channel's *name* must
 * not lose the viewer's rename of it.
 */
data class ChannelDisplayOverrides(
    /** channel id → the viewer's name for it */
    val channelNames: Map<String, String> = emptyMap(),
    /** channel id → the viewer's channel number */
    val channelNumbers: Map<String, Int> = emptyMap(),
    /** group id → the viewer's name for the group */
    val groupNames: Map<String, String> = emptyMap(),
    /** channel id → the viewer's chosen logo */
    val channelLogos: Map<String, String> = emptyMap(),
    /** channel id → source-scoped XMLTV selection id */
    val channelEpgAssignments: Map<String, String> = emptyMap(),
)

/**
 * Settings that change *every* name rather than one: stripping provider decoration.
 */
data class ChannelNameCleaning(
    /** Comma-separated terms to remove from the edges of names. */
    val removals: String = "",
    /** Apply the same cleaning to group names. */
    val cleanGroupNames: Boolean = false,
) {
    /**
     * The parsed term list.
     *
     * `internal`, not public: parsing it splits, trims and sorts, so exposing the raw
     * string is the only thing a caller outside this module needs. A public getter would
     * also leak [ChannelNameEditor]'s visibility into this type's signature.
     */
    internal val terms: List<String> get() = ChannelNameEditor.terms(removals)
}

/**
 * The channel list as the viewer should see it: their own names and numbers applied, then
 * any provider decoration stripped from whatever they have not named themselves.
 *
 * Order matters and is deliberate. A channel the viewer renamed keeps **their** name exactly;
 * cleaning never touches it afterwards, because a name someone chose by hand is not provider
 * decoration. Cleaning applies to the rest, and it happens last so the fast path can be
 * skipped entirely when the viewer has no overrides at all — which is the common case, and
 * the difference between a playlist opening immediately and not.
 */
internal fun applyChannelDisplayOverrides(
    channels: List<LiveTvChannel>,
    overrides: ChannelDisplayOverrides,
    cleaning: ChannelNameCleaning,
): List<LiveTvChannel> {
    val terms = cleaning.terms
    val nothingToDo = overrides.channelNames.isEmpty() &&
        overrides.channelNumbers.isEmpty() &&
        overrides.groupNames.isEmpty() &&
        overrides.channelLogos.isEmpty() &&
        terms.isEmpty()
    if (nothingToDo) return channels

    // Space prefixes are measured per playlist: "USA " is a prefix in one playlist and part
    // of a channel's real name in another.
    val spaced = if (terms.isEmpty()) {
        emptyMap()
    } else {
        channels.groupBy { it.playlistId }.mapValues { (_, list) ->
            ChannelNameEditor.spacePrefixes(list.map { it.name }, terms)
        }
    }

    val cleanedGroups = if (cleaning.cleanGroupNames && terms.isNotEmpty()) {
        channels
            .mapNotNull { channel -> channel.group?.let { LiveTvGroupTags.groupIdOf(channel) to it } }
            .distinctBy { it.first }
            .associate { (groupId, group) ->
                groupId to ChannelNameEditor.clean(
                    group,
                    terms,
                    spaced[playlistOf(groupId)] ?: emptySet(),
                )
            }
    } else {
        emptyMap()
    }

    return channels.map { channel ->
        val groupId = LiveTvGroupTags.groupIdOf(channel)
        val cleanedName = if (terms.isEmpty()) {
            channel.name
        } else {
            ChannelNameEditor.clean(
                channel.name,
                terms,
                spaced[channel.playlistId] ?: emptySet(),
            )
        }
        val renamed = overrides.channelNames[channel.id]
        val groupRenamed = overrides.groupNames[groupId]
        val logo = overrides.channelLogos[channel.id]
        channel.copy(
            // A chosen name wins over a cleaned one; a cleaned one wins over the raw one.
            name = renamed ?: cleanedName,
            channelNumber = overrides.channelNumbers[channel.id] ?: channel.channelNumber,
            group = groupRenamed ?: cleanedGroups[groupId] ?: channel.group,
            logoUrl = logo ?: channel.logoUrl,
        )
    }
}

private fun playlistOf(groupId: String): String? =
    groupId.substringBefore("::").takeIf { it != groupId }
