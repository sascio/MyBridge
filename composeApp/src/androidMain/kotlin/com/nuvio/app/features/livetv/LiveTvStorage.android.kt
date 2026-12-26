package com.nuvio.app.features.livetv

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.app.core.storage.ProfileScopedKey

actual object LiveTvStorage {
    private const val preferencesName = "nuvio_live_tv"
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

    private var preferences: SharedPreferences? = null

    fun initialize(context: Context) {
        preferences = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
    }

    actual fun loadPlaylistUrl(): String? =
        preferences?.getString(ProfileScopedKey.of(playlistUrlKey), null)

    actual fun savePlaylistUrl(url: String) {
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(playlistUrlKey), url)
            ?.apply()
    }

    actual fun loadPlaylistsBlob(): String? =
        preferences?.getString(ProfileScopedKey.of(playlistsBlobKey), null)

    actual fun savePlaylistsBlob(blob: String) {
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(playlistsBlobKey), blob)
            ?.apply()
    }

    actual fun loadFavoriteChannelIdsBlob(): String? =
        preferences?.getString(ProfileScopedKey.of(favoriteChannelIdsBlobKey), null)

    actual fun saveFavoriteChannelIdsBlob(blob: String) {
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(favoriteChannelIdsBlobKey), blob)
            ?.apply()
    }

    actual fun loadLastWatchedChannelId(): String? =
        preferences?.getString(ProfileScopedKey.of(lastWatchedChannelIdKey), null)

    actual fun saveLastWatchedChannelId(channelId: String) {
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(lastWatchedChannelIdKey), channelId)
            ?.apply()
    }

    actual fun loadRecentChannelIdsBlob(): String? =
        preferences?.getString(ProfileScopedKey.of(recentChannelIdsBlobKey), null)

    actual fun saveRecentChannelIdsBlob(blob: String) {
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(recentChannelIdsBlobKey), blob)
            ?.apply()
    }

    actual fun loadChannelViewMode(): String? =
        preferences?.getString(ProfileScopedKey.of(channelViewModeKey), null)

    actual fun saveChannelViewMode(mode: String) {
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(channelViewModeKey), mode)
            ?.apply()
    }

    actual fun loadNavigationEnabled(): Boolean? {
        val preferences = preferences ?: return null
        val key = ProfileScopedKey.of(navigationEnabledKey)
        return if (preferences.contains(key)) preferences.getBoolean(key, true) else null
    }

    actual fun saveNavigationEnabled(enabled: Boolean) {
        preferences
            ?.edit()
            ?.putBoolean(ProfileScopedKey.of(navigationEnabledKey), enabled)
            ?.apply()
    }

    actual fun loadStalkerSettings(): LiveTvStalkerSettings =
        preferences?.getString(ProfileScopedKey.of(stalkerSettingsKey), null)
            ?.split('\u001F')
            ?.let { LiveTvStalkerSettings(it.getOrNull(0).orEmpty(), it.getOrNull(1).orEmpty(), it.getOrNull(2).orEmpty(), it.getOrNull(3).orEmpty(), it.getOrNull(4) != "false") }
            ?: LiveTvStalkerSettings()

    actual fun saveStalkerSettings(settings: LiveTvStalkerSettings) {
        preferences?.edit()?.putString(ProfileScopedKey.of(stalkerSettingsKey), listOf(settings.portalUrl, settings.macAddress, settings.username, settings.password, settings.isEnabled).joinToString("\u001F"))?.apply()
    }

    actual fun loadXtreamSettings(): LiveTvXtreamSettings =
        preferences?.getString(ProfileScopedKey.of(xtreamSettingsKey), null)
            ?.split('\u001F')
            ?.let { LiveTvXtreamSettings(it.getOrNull(0).orEmpty(), it.getOrNull(1).orEmpty(), it.getOrNull(2).orEmpty(), it.getOrNull(3) != "false") }
            ?: LiveTvXtreamSettings()

    actual fun saveXtreamSettings(settings: LiveTvXtreamSettings) {
        preferences?.edit()?.putString(ProfileScopedKey.of(xtreamSettingsKey), listOf(settings.serverUrl, settings.username, settings.password, settings.isEnabled).joinToString("\u001F"))?.apply()
    }

    actual fun publishNavigationVisibility(visible: Boolean) = Unit

    actual fun loadEpgSourcesBlob(): String? =
        preferences?.getString(ProfileScopedKey.of(epgSourcesBlobKey), null)

    actual fun saveEpgSourcesBlob(blob: String) {
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(epgSourcesBlobKey), blob)
            ?.apply()
    }

    actual fun loadEpgAutoDetectEnabled(): Boolean? {
        val preferences = preferences ?: return null
        val key = ProfileScopedKey.of(epgAutoDetectEnabledKey)
        return if (preferences.contains(key)) preferences.getBoolean(key, true) else null
    }

    actual fun saveEpgAutoDetectEnabled(enabled: Boolean) {
        preferences
            ?.edit()
            ?.putBoolean(ProfileScopedKey.of(epgAutoDetectEnabledKey), enabled)
            ?.apply()
    }

    actual fun loadParentalSettingsBlob(): String? =
        preferences?.getString(ProfileScopedKey.of(parentalSettingsBlobKey), null)

    actual fun saveParentalSettingsBlob(blob: String) {
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(parentalSettingsBlobKey), blob)
            ?.apply()
    }

    actual fun loadRemindersBlob(): String? =
        preferences?.getString(ProfileScopedKey.of(remindersBlobKey), null)

    actual fun saveRemindersBlob(blob: String) {
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(remindersBlobKey), blob)
            ?.apply()
    }

    actual fun loadRecordingsBlob(): String? =
        preferences?.getString(ProfileScopedKey.of(recordingsBlobKey), null)

    actual fun saveRecordingsBlob(blob: String) {
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(recordingsBlobKey), blob)
            ?.apply()
    }

    actual fun loadRecordingsBlob(profileId: Int): String? =
        preferences?.getString(ProfileScopedKey.of(recordingsBlobKey, profileId), null)

    actual fun saveRecordingsBlob(profileId: Int, blob: String) {
        preferences?.edit()?.putString(ProfileScopedKey.of(recordingsBlobKey, profileId), blob)?.apply()
    }

    actual fun loadAddonChannelSourceStatesBlob(): String? =
        preferences?.getString(ProfileScopedKey.of(addonChannelSourceStatesBlobKey), null)

    actual fun saveAddonChannelSourceStatesBlob(blob: String) {
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(addonChannelSourceStatesBlobKey), blob)
            ?.apply()
    }

    actual fun loadCustomGroupsBlob(): String? =
        preferences?.getString(ProfileScopedKey.of(customGroupsBlobKey), null)

    actual fun saveCustomGroupsBlob(blob: String) {
        preferences?.edit()?.putString(ProfileScopedKey.of(customGroupsBlobKey), blob)?.apply()
    }

    actual fun loadHiddenGroupIdsBlob(): String? =
        preferences?.getString(ProfileScopedKey.of(hiddenGroupIdsBlobKey), null)

    actual fun saveHiddenGroupIdsBlob(blob: String) {
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(hiddenGroupIdsBlobKey), blob)
            ?.apply()
    }

    actual fun loadHiddenPlaylistIdsBlob(): String? =
        preferences?.getString(ProfileScopedKey.of(hiddenPlaylistIdsBlobKey), null)

    actual fun saveHiddenPlaylistIdsBlob(blob: String) {
        preferences?.edit()?.putString(ProfileScopedKey.of(hiddenPlaylistIdsBlobKey), blob)?.apply()
    }

    actual fun loadHiddenChannelIdsBlob(): String? =
        preferences?.getString(ProfileScopedKey.of(hiddenChannelIdsBlobKey), null)

    actual fun saveHiddenChannelIdsBlob(blob: String) {
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(hiddenChannelIdsBlobKey), blob)
            ?.apply()
    }

    actual fun loadChannelDisplayOverridesBlob(): String? =
        preferences?.getString(ProfileScopedKey.of(channelDisplayOverridesBlobKey), null)

    actual fun saveChannelDisplayOverridesBlob(blob: String) {
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(channelDisplayOverridesBlobKey), blob)
            ?.apply()
    }

    actual fun loadChannelNameCleaningBlob(): String? =
        preferences?.getString(ProfileScopedKey.of(channelNameCleaningBlobKey), null)

    actual fun saveChannelNameCleaningBlob(blob: String) {
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(channelNameCleaningBlobKey), blob)
            ?.apply()
    }

    actual fun loadHiddenGroupTagsBlob(): String? =
        preferences?.getString(ProfileScopedKey.of(hiddenGroupTagsBlobKey), null)

    actual fun saveHiddenGroupTagsBlob(blob: String) {
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(hiddenGroupTagsBlobKey), blob)
            ?.apply()
    }

    actual fun loadChannelSort(): String? =
        preferences?.getString(ProfileScopedKey.of(channelSortKey), null)

    actual fun saveChannelSort(sort: String) {
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(channelSortKey), sort)
            ?.apply()
    }

    actual fun loadSportsSettingsBlob(): String? =
        preferences?.getString(ProfileScopedKey.of(sportsSettingsBlobKey), null)

    actual fun saveSportsSettingsBlob(blob: String) {
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(sportsSettingsBlobKey), blob)
            ?.apply()
    }

    actual fun loadSportsFollowsBlob(): String? =
        preferences?.getString(ProfileScopedKey.of(sportsFollowsBlobKey), null)

    actual fun saveSportsFollowsBlob(blob: String) {
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(sportsFollowsBlobKey), blob)
            ?.apply()
    }
}
