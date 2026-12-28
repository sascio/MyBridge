package com.nuvio.app.features.livetv

internal expect object LiveTvStorage {
    fun loadPlaylistUrl(): String?
    fun savePlaylistUrl(url: String)
    fun loadPlaylistsBlob(): String?
    fun savePlaylistsBlob(blob: String)
    fun loadFavoriteChannelIdsBlob(): String?
    fun saveFavoriteChannelIdsBlob(blob: String)
    fun loadLastWatchedChannelId(): String?
    fun saveLastWatchedChannelId(channelId: String)
    fun loadRecentChannelIdsBlob(): String?
    fun saveRecentChannelIdsBlob(blob: String)
    fun loadChannelViewMode(): String?
    fun saveChannelViewMode(mode: String)
    fun loadNavigationEnabled(): Boolean?
    fun saveNavigationEnabled(enabled: Boolean)
    fun loadStalkerSettings(): LiveTvStalkerSettings
    fun saveStalkerSettings(settings: LiveTvStalkerSettings)
    fun loadXtreamSettings(): LiveTvXtreamSettings
    fun saveXtreamSettings(settings: LiveTvXtreamSettings)
    fun publishNavigationVisibility(visible: Boolean)
    fun loadEpgSourcesBlob(): String?
    fun saveEpgSourcesBlob(blob: String)
    fun loadEpgAutoDetectEnabled(): Boolean?
    fun saveEpgAutoDetectEnabled(enabled: Boolean)
    fun loadParentalSettingsBlob(): String?
    fun saveParentalSettingsBlob(blob: String)
    fun loadRemindersBlob(): String?
    fun saveRemindersBlob(blob: String)
    fun loadRecordingsBlob(): String?
    fun saveRecordingsBlob(blob: String)
    fun loadRecordingsBlob(profileId: Int): String?
    fun saveRecordingsBlob(profileId: Int, blob: String)

    /**
     * Which addon Live TV sources the viewer switched off.
     *
     * Stored, not derived: an addon offering Live TV is not the same as a viewer wanting
     * its channels in their grid, and the choice has to survive the app being closed.
     * Kept as ids (`<manifestUrl>#<catalogId>`) so it stays valid when an addon is
     * reordered or gains a catalog.
     */
    fun loadAddonChannelSourceStatesBlob(): String?
    fun saveAddonChannelSourceStatesBlob(blob: String)

    /**
     * Groups the viewer hid from the grid, one per line.
     *
     * Stored rather than kept in memory: a group hidden today should still be hidden
     * tomorrow, and a provider that renames its groups should not bring them back.
     */
    fun loadHiddenGroupIdsBlob(): String?
    fun saveHiddenGroupIdsBlob(blob: String)

    fun loadCustomGroupsBlob(): String?
    fun saveCustomGroupsBlob(blob: String)

    /** Playlists hidden in this profile, independent of whether a source is enabled. */
    fun loadHiddenPlaylistIdsBlob(): String?
    fun saveHiddenPlaylistIdsBlob(blob: String)

    /** Individually hidden channels, by id, one per line. */
    fun loadHiddenChannelIdsBlob(): String?
    fun saveHiddenChannelIdsBlob(blob: String)

    /**
     * The viewer's own names, numbers, group names and logos.
     *
     * Stored separate from the playlist: a provider renaming or renumbering a channel
     * must not take the viewer's name for it with it, and a playlist that fails to
     * load must not lose the names they typed.
     */
    fun loadChannelDisplayOverridesBlob(): String?
    fun saveChannelDisplayOverridesBlob(blob: String)

    /** How provider decoration is stripped from displayed names. */
    fun loadChannelNameCleaningBlob(): String?
    fun saveChannelNameCleaningBlob(blob: String)

    /** Group-name tags the viewer chose to hide, one per line. */
    fun loadHiddenGroupTagsBlob(): String?
    fun saveHiddenGroupTagsBlob(blob: String)

    /** How the channel list is ordered: playlist order, number, or name. */
    fun loadChannelSort(): String?
    fun saveChannelSort(sort: String)

    /** The Sports page's own settings (region, score delay, preferred groups…), as JSON. */
    fun loadSportsSettingsBlob(): String?
    fun saveSportsSettingsBlob(blob: String)

    /** The teams, leagues and names the viewer follows, as JSON. */
    fun loadSportsFollowsBlob(): String?
    fun saveSportsFollowsBlob(blob: String)
}
