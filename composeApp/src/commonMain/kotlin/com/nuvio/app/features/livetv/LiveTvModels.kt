package com.nuvio.app.features.livetv

import com.nuvio.app.features.player.PlaybackDrm

import com.nuvio.app.features.livetv.filter.ChannelDisplayOverrides
import com.nuvio.app.features.livetv.filter.ChannelNameCleaning
import com.nuvio.app.features.livetv.filter.LiveTvChannelSort

@kotlinx.serialization.Serializable
data class LiveTvCustomGroup(val id: String, val name: String, val channelIds: List<String> = emptyList())

data class LiveTvChannel(
    val id: String,
    val name: String,
    val streamUrl: String,
    val logoUrl: String? = null,
    val group: String? = null,
    val playlistId: String? = null,
    val playlistName: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val streamType: String? = null,
    val stalkerCommand: String? = null,
    val epgId: String? = null,
    /**
     * The channel's own number from the playlist (`tvg-chno` / `channel-number` / `tvg-num`).
     *
     * Null when the playlist does not say, which is the common case. Absent numbers sort
     * last rather than being treated as zero, so an unnumbered playlist keeps its declared
     * order instead of collapsing into a block at the top.
     */
    val channelNumber: Int? = null,
    /**
     * Archive metadata from the playlist's `catchup*` / `timeshift` attributes.
     * Null for the majority of playlists, which carry no archive.
     */
    val catchup: LiveTvCatchup? = null,
    val drm: PlaybackDrm? = null,
)

data class LiveTvEpgProgram(
    val title: String,
    val startMillis: Long,
    val endMillis: Long,
    val description: String? = null,
    val category: String? = null,
    /** XMLTV `<sub-title>`: the episode's own name, under the show title in the guide. */
    val subTitle: String? = null,
    /** The guide's short episode label ("S2 E14"), already cleaned by [LiveTvEpisodeLabel]. */
    val episode: String? = null,
    /** The guide's `<new/>` tag: a first-run episode. */
    val isNew: Boolean = false,
) {
    fun isAiringAt(timeMillis: Long): Boolean = timeMillis in startMillis until endMillis

    fun progressAt(timeMillis: Long): Float {
        val duration = endMillis - startMillis
        if (duration <= 0L) return 0f
        return ((timeMillis - startMillis).toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    }
}

data class LiveTvEpgSource(
    val id: String,
    val name: String,
    val url: String,
    val isEnabled: Boolean = true,
)

data class LiveTvStalkerSettings(
    val portalUrl: String = "",
    val macAddress: String = "",
    val username: String = "",
    val password: String = "",
    val isEnabled: Boolean = true,
) {
    val isConfigured: Boolean get() = portalUrl.isNotBlank() && macAddress.isNotBlank()
}

data class LiveTvXtreamSettings(
    val serverUrl: String = "",
    val username: String = "",
    val password: String = "",
    val isEnabled: Boolean = true,
) {
    val isConfigured: Boolean get() = serverUrl.isNotBlank() && username.isNotBlank() && password.isNotBlank()
}

enum class LiveTvPlaylistType {
    Url,
    LocalFile,
    DirectStream,
}

/**
 * The default agent for playlist and guide downloads.
 *
 * Plenty of panels refuse a request with no User-Agent or one they do not recognise; a
 * desktop browser string is what the reference uses, and it is what gets a plain web
 * server to hand over the document.
 */
internal const val LIVE_TV_PLAYLIST_DEFAULT_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 12; Android TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36"

data class LiveTvPlaylist(
    val id: String,
    val name: String,
    val type: LiveTvPlaylistType,
    val source: String,
    val isEnabled: Boolean = true,
    /**
     * The User-Agent this playlist's own panel expects, when the viewer set one.
     *
     * Plenty of panels only serve their streams to the player they were configured for.
     * It is applied both to the download itself and to every channel the playlist
     * declares without a User-Agent of its own - the reference does the same, and a
     * playlist that needs one is otherwise a list of channels that will not play.
     */
    val userAgent: String = "",
) {
    /**
     * The agent this playlist's channels open with, or blank when it has none.
     *
     * Deliberately *not* the browser agent the download uses: a channel with no agent of
     * its own already opens as a media player does, and stamping the browser agent on
     * every channel of every playlist would replace that with one most panels serve
     * worse. The reference draws the line in exactly this place.
     */
    val effectiveUserAgent: String
        get() = userAgent.trim()
}

/** One selectable XMLTV channel (labelled with its source to disambiguate names). */
data class LiveTvEpgChoice(val id: String, val name: String, val xmltvId: String, val sourceLabel: String)

data class LiveTvUiState(
    val playlistUrl: String = "",
    val playlists: List<LiveTvPlaylist> = emptyList(),
    val stalkerSettings: LiveTvStalkerSettings = LiveTvStalkerSettings(),
    val xtreamSettings: LiveTvXtreamSettings = LiveTvXtreamSettings(),
    val channels: List<LiveTvChannel> = emptyList(),
    val favoriteChannelIds: Set<String> = emptySet(),
    val lastWatchedChannelId: String? = null,
    val recentChannelIds: List<String> = emptyList(),
    val isChannelGridEnabled: Boolean = false,
    val isNavigationEnabled: Boolean = true,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val epgSources: List<LiveTvEpgSource> = emptyList(),
    val isEpgAutoDetectEnabled: Boolean = true,
    val epgPrograms: Map<String, List<LiveTvEpgProgram>> = emptyMap(),
    val epgChoices: List<LiveTvEpgChoice> = emptyList(),
    val isEpgLoading: Boolean = false,
    val epgErrorMessage: String? = null,
    /**
     * Per-addon reasons Live TV contributed nothing, already written for a viewer.
     *
     * Kept separate from [errorMessage] because the two call for different fixes: a
     * playlist failure means the playlists are wrong, an addon failure means one addon
     * is, and the rest of the grid is still perfectly usable.
     */
    val addonChannelErrors: List<String> = emptyList(),
    /** Addon channels that were showing and are no longer offered, by name. */
    val vanishedAddonChannelNames: List<String> = emptyList(),
    /**
     * Groups the viewer hid. Holds scoped ids and bare names alike, because older stored
     * settings and cloud backups keep plain group names.
     */
    val hiddenGroupIds: Set<String> = emptySet(),
    /** Individually hidden channels, by id. */
    val hiddenChannelIds: Set<String> = emptySet(),
    /** Playlists hidden for this profile; their channels never reach the grid. */
    val hiddenPlaylistIds: Set<String> = emptySet(),
    /** Group-title tags (country, language) the viewer asked to hide. */
    val hiddenGroupTags: Set<String> = emptySet(),
    /** Channels kept despite matching a hidden tag. */
    val keptChannelIds: Set<String> = emptySet(),
    val customGroups: List<LiveTvCustomGroup> = emptyList(),
    /** The viewer's own names, numbers, group names and logos. */
    val displayOverrides: ChannelDisplayOverrides = ChannelDisplayOverrides(),
    /** Provider decoration to strip from names the viewer did not choose. */
    val nameCleaning: ChannelNameCleaning = ChannelNameCleaning(),
    /** How the all-channels list is ordered. */
    val channelSort: LiveTvChannelSort = LiveTvChannelSort.PLAYLIST,
    /**
     * Installed addons that expose a Live TV catalog, enabled or not.
     *
     * Counted as a source of its own: an addon offering channels is a perfectly good way
     * to use Live TV without a playlist, and leaving it out of [hasPlaylist] meant the
     * section disappeared from navigation and the grid was cleared for a viewer whose
     * channels all came from addons.
     */
    val addonChannelSourceCount: Int = 0,
) {
    val hasPlaylist: Boolean
        get() = playlists.isNotEmpty() || playlistUrl.isNotBlank() ||
            stalkerSettings.isConfigured || xtreamSettings.isConfigured ||
            addonChannelSourceCount > 0

    val showInNavigation: Boolean
        get() = hasPlaylist && isNavigationEnabled
}
