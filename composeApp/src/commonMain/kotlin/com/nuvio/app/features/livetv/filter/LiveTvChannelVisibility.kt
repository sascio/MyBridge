package com.nuvio.app.features.livetv.filter

import com.nuvio.app.features.livetv.LiveTvChannel
import com.nuvio.app.features.livetv.LiveTvCustomGroup

/** How the all-channels list is ordered. */
enum class LiveTvChannelSort {
    /** The order the playlist declared them in - what the provider intended. */
    PLAYLIST,
    NUMBER,
    NAME,
}

/**
 * Which channels a guide, picker or search is allowed to show.
 *
 * Four independent reductions, in a deliberate order, because each answers a different
 * question and collapsing them loses information a screen needs:
 *
 * - [notHidden]: hidden playlists, individually hidden channels, and channels whose *group*
 *   matches a hidden tag. A group hidden this way can still supply custom groups, which is
 *   why it is a separate list rather than a filter applied once.
 * - [shown]: additionally removes hidden groups.
 * - [lockedIds]: groups behind parental control. The ids are returned rather than filtered so
 *   a screen can show a lock affordance instead of pretending the group does not exist.
 * - [visible]: everything a viewer without a PIN may see.
 *
 * Group ids are compared three ways (`groupId`, bare group name, and the part after `::`)
 * because older stored settings and cloud backups hold plain group names while a device with
 * more than one playlist uses `playlistId::group`. Matching only the modern form makes
 * restored hidden groups appear listed in settings while staying visible in the guide - a
 * bug that reads as the setting not saving.
 */
internal data class LiveTvChannelVisibility(
    val notHidden: List<LiveTvChannel>,
    val shown: List<LiveTvChannel>,
    val lockedIds: Set<String>,
    val visible: List<LiveTvChannel>,
)

/** Everything the caller knows about hiding and locking; the policy holds no state of its own. */
internal data class LiveTvVisibilityRules(
    val hiddenPlaylists: Set<String> = emptySet(),
    val hiddenChannels: Set<String> = emptySet(),
    val hiddenGroups: Set<String> = emptySet(),
    val groupTagFilters: Set<String> = emptySet(),
    /** Channels explicitly kept despite matching a hidden tag. */
    val keptChannelIds: Set<String> = emptySet(),
    val lockedGroups: Set<String> = emptySet(),
    /** Groups whose name or id the parental setting hides outright. */
    val parentalHiddenGroups: Set<String> = emptySet(),
    val channelSort: LiveTvChannelSort = LiveTvChannelSort.PLAYLIST,
    /** The viewer's own names, numbers, group names and logos. */
    val overrides: ChannelDisplayOverrides = ChannelDisplayOverrides(),
    /** Provider decoration to strip from names the viewer did not choose. */
    val cleaning: ChannelNameCleaning = ChannelNameCleaning(),
)

internal fun liveTvChannelVisibility(
    channels: List<LiveTvChannel>,
    rules: LiveTvVisibilityRules,
): LiveTvChannelVisibility {
    val tagMatcher = rules.groupTagFilters
        .takeIf { it.isNotEmpty() }
        ?.let { LiveTvGroupTags.Matcher(it) }

    // A hidden playlist group can still supply custom groups, but never the all-channels
    // picker. A playlist hidden for this profile is removed at the source, before groups
    // are built.
    val notHidden = channels.filter { channel ->
        channel.playlistId !in rules.hiddenPlaylists &&
            channel.id !in rules.hiddenChannels &&
            (tagMatcher == null || channel.id in rules.keptChannelIds || !tagMatcher.matches(channel.group))
    }

    val shown = notHidden.filter { channel ->
        val groupId = LiveTvGroupTags.groupIdOf(channel)
        groupId !in rules.hiddenGroups &&
            channel.group !in rules.hiddenGroups &&
            groupId.substringAfter("::") !in rules.hiddenGroups
    }

    val lockedIds = HashSet<String>()
    shown.map { LiveTvGroupTags.groupIdOf(it) }.distinct().forEach { groupId ->
        val bareName = groupId.substringAfter("::")
        if (groupId in rules.lockedGroups || bareName in rules.lockedGroups ||
            groupId in rules.parentalHiddenGroups || bareName in rules.parentalHiddenGroups
        ) {
            // Always store the scoped id: visible is filtered by that id below. Adding a
            // bare parental group name directly would leave scoped channels visible.
            lockedIds += groupId
        }
    }

    return LiveTvChannelVisibility(
        notHidden = notHidden,
        shown = shown,
        lockedIds = lockedIds,
        visible = shown.filter { LiveTvGroupTags.groupIdOf(it) !in lockedIds },
    )
}

internal fun sortLiveTvChannels(
    channels: List<LiveTvChannel>,
    sort: LiveTvChannelSort,
): List<LiveTvChannel> = when (sort) {
    LiveTvChannelSort.PLAYLIST -> channels
    // Channels the playlist did not number keep their relative order at the end. Sorting
    // them as 0 would put an unnumbered block above channel 1, which is not what a viewer
    // means by "channel order"; the sort is stable, so they stay as declared.
    LiveTvChannelSort.NUMBER -> channels.sortedWith(
        compareBy(nullsLast()) { it.channelNumber },
    )
    LiveTvChannelSort.NAME -> channels.sortedBy { it.name.lowercase() }
}

/** Exactly the guide's all-visible policy without building groups, programmes or timers. */
internal fun allowedLiveTvChannels(
    channels: List<LiveTvChannel>,
    rules: LiveTvVisibilityRules,
): List<LiveTvChannel> =
    sortLiveTvChannels(liveTvChannelVisibility(channels, rules).visible, rules.channelSort)

/** Copies keep provider identity and source, even when the original group is hidden. */
internal fun liveTvCustomGroupChannels(
    group: LiveTvCustomGroup,
    channels: List<LiveTvChannel>,
    rules: LiveTvVisibilityRules,
): List<LiveTvChannel> {
    val members = group.channelIds.toSet()
    val available = liveTvChannelVisibility(
        channels, rules.copy(hiddenGroups = emptySet(), keptChannelIds = rules.keptChannelIds + members),
    ).visible.associateBy { it.id }
    return sortLiveTvChannels(group.channelIds.distinct().mapNotNull(available::get), rules.channelSort)
}
