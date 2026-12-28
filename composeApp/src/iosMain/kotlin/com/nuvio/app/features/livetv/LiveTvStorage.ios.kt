package com.nuvio.app.features.livetv

import com.nuvio.app.core.storage.ProfileScopedKey
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSUserDefaults

actual object LiveTvStorage {
    private const val playlistUrlKey = "playlist_url"
    private const val playlistsBlobKey = "playlists_blob"
    private const val favoriteChannelIdsBlobKey = "favorite_channel_ids_blob"
    private const val parentalSettingsBlobKey = "parental_settings_blob"
    private const val remindersBlobKey = "reminders_blob"
    private const val recordingsBlobKey = "recordings_blob"
    private const val addonChannelSourceStatesBlobKey = "addon_channel_source_states_blob"
    private const val customGroupsBlobKey = "live_tv_custom_groups"
    private const val hiddenGroupIdsBlobKey = "hidden_group_ids_blob"
    private const val hiddenPlaylistIdsBlobKey = "hidden_playlist_ids_blob"
    private const val hiddenChannelIdsBlobKey = "hidden_channel_ids_blob"
    private const val channelDisplayOverridesBlobKey = "channel_display_overrides_blob"
    private const val channelNameCleaningBlobKey = "channel_name_cleaning_blob"
    private const val hiddenGroupTagsBlobKey = "hidden_group_tags_blob"
    private const val channelSortKey = "channel_sort"
    private const val sportsSettingsBlobKey = "sports_settings_blob"
    private const val sportsFollowsBlobKey = "sports_follows_blob"
    private const val lastWatchedChannelIdKey = "last_watched_channel_id"
    private const val recentChannelIdsBlobKey = "recent_channel_ids"
    private const val channelViewModeKey = "channel_view_mode"
    private const val navigationEnabledKey = "navigation_enabled"
    private const val stalkerSettingsKey = "stalker_settings"
    private const val xtreamSettingsKey = "xtream_settings"
    private const val epgSourcesBlobKey = "epg_sources_blob"
    private const val epgAutoDetectEnabledKey = "epg_auto_detect_enabled"
    private const val nativeNavigationVisibleKey = "NuvioLiveTvNavigationVisible"
    private const val nativeNavigationDidChangeNotification = "NuvioLiveTvNavigationVisibilityDidChange"

    actual fun loadPlaylistUrl(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(ProfileScopedKey.of(playlistUrlKey))

    actual fun savePlaylistUrl(url: String) {
        NSUserDefaults.standardUserDefaults.setObject(url, forKey = ProfileScopedKey.of(playlistUrlKey))
    }

    actual fun loadPlaylistsBlob(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(ProfileScopedKey.of(playlistsBlobKey))

    actual fun savePlaylistsBlob(blob: String) {
        NSUserDefaults.standardUserDefaults.setObject(blob, forKey = ProfileScopedKey.of(playlistsBlobKey))
    }

    actual fun loadFavoriteChannelIdsBlob(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(ProfileScopedKey.of(favoriteChannelIdsBlobKey))

    actual fun saveFavoriteChannelIdsBlob(blob: String) {
        NSUserDefaults.standardUserDefaults.setObject(blob, forKey = ProfileScopedKey.of(favoriteChannelIdsBlobKey))
    }

    actual fun loadLastWatchedChannelId(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(ProfileScopedKey.of(lastWatchedChannelIdKey))

    actual fun saveLastWatchedChannelId(channelId: String) {
        NSUserDefaults.standardUserDefaults.setObject(channelId, forKey = ProfileScopedKey.of(lastWatchedChannelIdKey))
    }

    actual fun loadRecentChannelIdsBlob(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(ProfileScopedKey.of(recentChannelIdsBlobKey))

    actual fun saveRecentChannelIdsBlob(blob: String) {
        NSUserDefaults.standardUserDefaults.setObject(blob, forKey = ProfileScopedKey.of(recentChannelIdsBlobKey))
    }

    actual fun loadChannelViewMode(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(ProfileScopedKey.of(channelViewModeKey))

    actual fun saveChannelViewMode(mode: String) {
        NSUserDefaults.standardUserDefaults.setObject(mode, forKey = ProfileScopedKey.of(channelViewModeKey))
    }

    actual fun loadNavigationEnabled(): Boolean? {
        val defaults = NSUserDefaults.standardUserDefaults
        val key = ProfileScopedKey.of(navigationEnabledKey)
        return if (defaults.objectForKey(key) == null) null else defaults.boolForKey(key)
    }

    actual fun saveNavigationEnabled(enabled: Boolean) {
        NSUserDefaults.standardUserDefaults.setBool(
            enabled,
            forKey = ProfileScopedKey.of(navigationEnabledKey),
        )
    }

    actual fun loadStalkerSettings(): LiveTvStalkerSettings =
        NSUserDefaults.standardUserDefaults.stringForKey(ProfileScopedKey.of(stalkerSettingsKey))
            ?.split('\u001F')
            ?.let { LiveTvStalkerSettings(it.getOrNull(0).orEmpty(), it.getOrNull(1).orEmpty(), it.getOrNull(2).orEmpty(), it.getOrNull(3).orEmpty(), it.getOrNull(4) != "false") }
            ?: LiveTvStalkerSettings()

    actual fun saveStalkerSettings(settings: LiveTvStalkerSettings) {
        NSUserDefaults.standardUserDefaults.setObject(listOf(settings.portalUrl, settings.macAddress, settings.username, settings.password, settings.isEnabled).joinToString("\u001F"), forKey = ProfileScopedKey.of(stalkerSettingsKey))
    }

    actual fun loadXtreamSettings(): LiveTvXtreamSettings =
        NSUserDefaults.standardUserDefaults.stringForKey(ProfileScopedKey.of(xtreamSettingsKey))
            ?.split('\u001F')
            ?.let { LiveTvXtreamSettings(it.getOrNull(0).orEmpty(), it.getOrNull(1).orEmpty(), it.getOrNull(2).orEmpty(), it.getOrNull(3) != "false") }
            ?: LiveTvXtreamSettings()

    actual fun saveXtreamSettings(settings: LiveTvXtreamSettings) {
        NSUserDefaults.standardUserDefaults.setObject(listOf(settings.serverUrl, settings.username, settings.password, settings.isEnabled).joinToString("\u001F"), forKey = ProfileScopedKey.of(xtreamSettingsKey))
    }

    actual fun publishNavigationVisibility(visible: Boolean) {
        NSUserDefaults.standardUserDefaults.setBool(visible, forKey = nativeNavigationVisibleKey)
        NSNotificationCenter.defaultCenter.postNotificationName(
            nativeNavigationDidChangeNotification,
            null,
        )
    }

    actual fun loadEpgSourcesBlob(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(ProfileScopedKey.of(epgSourcesBlobKey))

    actual fun saveEpgSourcesBlob(blob: String) {
        NSUserDefaults.standardUserDefaults.setObject(blob, forKey = ProfileScopedKey.of(epgSourcesBlobKey))
    }

    actual fun loadEpgAutoDetectEnabled(): Boolean? {
        val defaults = NSUserDefaults.standardUserDefaults
        val key = ProfileScopedKey.of(epgAutoDetectEnabledKey)
        return if (defaults.objectForKey(key) == null) null else defaults.boolForKey(key)
    }

    actual fun saveEpgAutoDetectEnabled(enabled: Boolean) {
        NSUserDefaults.standardUserDefaults.setBool(
            enabled,
            forKey = ProfileScopedKey.of(epgAutoDetectEnabledKey),
        )
    }

    actual fun loadParentalSettingsBlob(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(ProfileScopedKey.of(parentalSettingsBlobKey))

    actual fun saveParentalSettingsBlob(blob: String) {
        NSUserDefaults.standardUserDefaults.setObject(
            blob,
            forKey = ProfileScopedKey.of(parentalSettingsBlobKey),
        )
    }

    actual fun loadRemindersBlob(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(ProfileScopedKey.of(remindersBlobKey))

    actual fun saveRemindersBlob(blob: String) {
        NSUserDefaults.standardUserDefaults.setObject(
            blob,
            forKey = ProfileScopedKey.of(remindersBlobKey),
        )
    }

    actual fun loadRecordingsBlob(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(ProfileScopedKey.of(recordingsBlobKey))

    actual fun saveRecordingsBlob(blob: String) {
        NSUserDefaults.standardUserDefaults.setObject(
            blob,
            forKey = ProfileScopedKey.of(recordingsBlobKey),
        )
    }

    actual fun loadRecordingsBlob(profileId: Int): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(ProfileScopedKey.of(recordingsBlobKey, profileId))

    actual fun saveRecordingsBlob(profileId: Int, blob: String) {
        NSUserDefaults.standardUserDefaults.setObject(blob, forKey = ProfileScopedKey.of(recordingsBlobKey, profileId))
    }

    actual fun loadAddonChannelSourceStatesBlob(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(
            ProfileScopedKey.of(addonChannelSourceStatesBlobKey),
        )

    actual fun saveAddonChannelSourceStatesBlob(blob: String) {
        NSUserDefaults.standardUserDefaults.setObject(
            blob,
            forKey = ProfileScopedKey.of(addonChannelSourceStatesBlobKey),
        )
    }

    actual fun loadCustomGroupsBlob(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(ProfileScopedKey.of(customGroupsBlobKey))

    actual fun saveCustomGroupsBlob(blob: String) {
        NSUserDefaults.standardUserDefaults.setObject(blob, forKey = ProfileScopedKey.of(customGroupsBlobKey))
    }

    actual fun loadHiddenGroupIdsBlob(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(
            ProfileScopedKey.of(hiddenGroupIdsBlobKey),
        )

    actual fun saveHiddenGroupIdsBlob(blob: String) {
        NSUserDefaults.standardUserDefaults.setObject(
            blob,
            forKey = ProfileScopedKey.of(hiddenGroupIdsBlobKey),
        )
    }

    actual fun loadHiddenPlaylistIdsBlob(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(ProfileScopedKey.of(hiddenPlaylistIdsBlobKey))

    actual fun saveHiddenPlaylistIdsBlob(blob: String) {
        NSUserDefaults.standardUserDefaults.setObject(blob, forKey = ProfileScopedKey.of(hiddenPlaylistIdsBlobKey))
    }

    actual fun loadHiddenChannelIdsBlob(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(
            ProfileScopedKey.of(hiddenChannelIdsBlobKey),
        )

    actual fun saveHiddenChannelIdsBlob(blob: String) {
        NSUserDefaults.standardUserDefaults.setObject(
            blob,
            forKey = ProfileScopedKey.of(hiddenChannelIdsBlobKey),
        )
    }

    actual fun loadChannelDisplayOverridesBlob(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(
            ProfileScopedKey.of(channelDisplayOverridesBlobKey),
        )

    actual fun saveChannelDisplayOverridesBlob(blob: String) {
        NSUserDefaults.standardUserDefaults.setObject(
            blob,
            forKey = ProfileScopedKey.of(channelDisplayOverridesBlobKey),
        )
    }

    actual fun loadChannelNameCleaningBlob(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(
            ProfileScopedKey.of(channelNameCleaningBlobKey),
        )

    actual fun saveChannelNameCleaningBlob(blob: String) {
        NSUserDefaults.standardUserDefaults.setObject(
            blob,
            forKey = ProfileScopedKey.of(channelNameCleaningBlobKey),
        )
    }

    actual fun loadHiddenGroupTagsBlob(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(
            ProfileScopedKey.of(hiddenGroupTagsBlobKey),
        )

    actual fun saveHiddenGroupTagsBlob(blob: String) {
        NSUserDefaults.standardUserDefaults.setObject(
            blob,
            forKey = ProfileScopedKey.of(hiddenGroupTagsBlobKey),
        )
    }

    actual fun loadChannelSort(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(
            ProfileScopedKey.of(channelSortKey),
        )

    actual fun saveChannelSort(sort: String) {
        NSUserDefaults.standardUserDefaults.setObject(
            sort,
            forKey = ProfileScopedKey.of(channelSortKey),
        )
    }

    actual fun loadSportsSettingsBlob(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(
            ProfileScopedKey.of(sportsSettingsBlobKey),
        )

    actual fun saveSportsSettingsBlob(blob: String) {
        NSUserDefaults.standardUserDefaults.setObject(
            blob,
            forKey = ProfileScopedKey.of(sportsSettingsBlobKey),
        )
    }

    actual fun loadSportsFollowsBlob(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(
            ProfileScopedKey.of(sportsFollowsBlobKey),
        )

    actual fun saveSportsFollowsBlob(blob: String) {
        NSUserDefaults.standardUserDefaults.setObject(
            blob,
            forKey = ProfileScopedKey.of(sportsFollowsBlobKey),
        )
    }
}
