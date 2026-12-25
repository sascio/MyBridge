package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.livetv.LiveTvEpgSource
import com.nuvio.app.features.livetv.LiveTvPlaylist
import com.nuvio.app.features.livetv.LiveTvPlaylistType
import com.nuvio.app.features.livetv.LiveTvRepository
import com.nuvio.app.features.livetv.LiveTvStalkerSettings
import com.nuvio.app.features.livetv.LiveTvStorage
import com.nuvio.app.features.livetv.LiveTvUiState
import com.nuvio.app.features.livetv.LiveTvXtreamSettings
import com.nuvio.app.features.livetv.addon.AddonChannelSettings
import com.nuvio.app.features.livetv.addon.AddonChannelSource
import com.nuvio.app.features.livetv.addon.addonLiveTvChannelId
import com.nuvio.app.features.livetv.addon.discoverAddonChannelSources
import com.nuvio.app.features.livetv.filter.LiveTvChannelSort
import com.nuvio.app.features.livetv.filter.LiveTvGroupTags
import com.nuvio.app.features.livetv.rememberLiveTvPlaylistFilePicker
import com.nuvio.app.features.livetv.tidyLiveTvLink
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.live_tv_settings_add_direct_stream
import nuvio.composeapp.generated.resources.live_tv_settings_direct_stream_hint
import nuvio.composeapp.generated.resources.action_remove
import nuvio.composeapp.generated.resources.live_tv_connect
import nuvio.composeapp.generated.resources.live_tv_disconnect
import nuvio.composeapp.generated.resources.live_tv_parental_cancel
import nuvio.composeapp.generated.resources.live_tv_parental_clear_pin
import nuvio.composeapp.generated.resources.live_tv_parental_lock_adult
import nuvio.composeapp.generated.resources.live_tv_parental_pin_label
import nuvio.composeapp.generated.resources.live_tv_parental_set_pin
import nuvio.composeapp.generated.resources.live_tv_parental_settings_description
import nuvio.composeapp.generated.resources.live_tv_parental_settings_title
import nuvio.composeapp.generated.resources.live_tv_password
import nuvio.composeapp.generated.resources.live_tv_settings_add_local_playlist
import nuvio.composeapp.generated.resources.live_tv_settings_add_url_playlist
import nuvio.composeapp.generated.resources.live_tv_settings_addon_channels_unavailable
import nuvio.composeapp.generated.resources.live_tv_settings_addon_source_channel_count
import nuvio.composeapp.generated.resources.live_tv_settings_cancel_edit
import nuvio.composeapp.generated.resources.live_tv_settings_configured_playlists
import nuvio.composeapp.generated.resources.live_tv_settings_description
import nuvio.composeapp.generated.resources.live_tv_settings_edit_playlist
import nuvio.composeapp.generated.resources.live_tv_settings_epg_add
import nuvio.composeapp.generated.resources.live_tv_settings_epg_auto_description
import nuvio.composeapp.generated.resources.live_tv_settings_epg_auto_title
import nuvio.composeapp.generated.resources.live_tv_settings_epg_configured
import nuvio.composeapp.generated.resources.live_tv_settings_epg_description
import nuvio.composeapp.generated.resources.live_tv_settings_epg_label
import nuvio.composeapp.generated.resources.live_tv_settings_epg_loading
import nuvio.composeapp.generated.resources.live_tv_settings_epg_name_placeholder
import nuvio.composeapp.generated.resources.live_tv_settings_epg_none
import nuvio.composeapp.generated.resources.live_tv_settings_epg_refresh
import nuvio.composeapp.generated.resources.live_tv_settings_epg_status
import nuvio.composeapp.generated.resources.live_tv_settings_epg_url_placeholder
import nuvio.composeapp.generated.resources.live_tv_settings_group_tag_count
import nuvio.composeapp.generated.resources.live_tv_settings_group_tags_clear
import nuvio.composeapp.generated.resources.live_tv_settings_group_tags_description
import nuvio.composeapp.generated.resources.live_tv_settings_group_tags_title
import nuvio.composeapp.generated.resources.live_tv_settings_hidden_channels_title
import nuvio.composeapp.generated.resources.live_tv_settings_hidden_description
import nuvio.composeapp.generated.resources.live_tv_settings_hidden_empty
import nuvio.composeapp.generated.resources.live_tv_settings_hidden_groups_title
import nuvio.composeapp.generated.resources.live_tv_settings_name_cleaning_description
import nuvio.composeapp.generated.resources.live_tv_settings_name_cleaning_groups
import nuvio.composeapp.generated.resources.live_tv_settings_name_cleaning_label
import nuvio.composeapp.generated.resources.live_tv_settings_name_cleaning_title
import nuvio.composeapp.generated.resources.live_tv_settings_navigation_description
import nuvio.composeapp.generated.resources.live_tv_settings_navigation_title
import nuvio.composeapp.generated.resources.live_tv_settings_no_playlists
import nuvio.composeapp.generated.resources.live_tv_settings_pick_file_failed
import nuvio.composeapp.generated.resources.live_tv_settings_playlist_disabled
import nuvio.composeapp.generated.resources.live_tv_settings_playlist_enabled
import nuvio.composeapp.generated.resources.live_tv_settings_playlist_label
import nuvio.composeapp.generated.resources.live_tv_settings_playlist_name_label
import nuvio.composeapp.generated.resources.live_tv_settings_playlist_name_placeholder
import nuvio.composeapp.generated.resources.live_tv_settings_playlist_placeholder
import nuvio.composeapp.generated.resources.live_tv_settings_playlist_source_local
import nuvio.composeapp.generated.resources.live_tv_settings_playlist_type_local
import nuvio.composeapp.generated.resources.live_tv_settings_playlist_type_url
import nuvio.composeapp.generated.resources.live_tv_settings_playlist_url_label
import nuvio.composeapp.generated.resources.live_tv_settings_playlist_visibility
import nuvio.composeapp.generated.resources.live_tv_settings_playlist_visibility_hint
import nuvio.composeapp.generated.resources.live_tv_settings_playlist_user_agent_hint
import nuvio.composeapp.generated.resources.live_tv_settings_playlist_user_agent_label
import nuvio.composeapp.generated.resources.live_tv_settings_reload_channels
import nuvio.composeapp.generated.resources.live_tv_settings_reload_channels_loading
import nuvio.composeapp.generated.resources.live_tv_settings_reload_channels_status
import nuvio.composeapp.generated.resources.live_tv_settings_reload_description
import nuvio.composeapp.generated.resources.live_tv_settings_reload_epg
import nuvio.composeapp.generated.resources.live_tv_settings_save_playlist
import nuvio.composeapp.generated.resources.live_tv_settings_section_addon_sources
import nuvio.composeapp.generated.resources.live_tv_settings_section_epg
import nuvio.composeapp.generated.resources.live_tv_settings_section_hidden
import nuvio.composeapp.generated.resources.live_tv_settings_section_list
import nuvio.composeapp.generated.resources.live_tv_settings_section_navigation
import nuvio.composeapp.generated.resources.live_tv_settings_section_playlist
import nuvio.composeapp.generated.resources.live_tv_settings_section_providers
import nuvio.composeapp.generated.resources.live_tv_settings_section_reload
import nuvio.composeapp.generated.resources.live_tv_settings_sort_name
import nuvio.composeapp.generated.resources.live_tv_settings_sort_number
import nuvio.composeapp.generated.resources.live_tv_settings_sort_playlist
import nuvio.composeapp.generated.resources.live_tv_settings_sort_title
import nuvio.composeapp.generated.resources.live_tv_show_all_hidden
import nuvio.composeapp.generated.resources.live_tv_show_channel
import nuvio.composeapp.generated.resources.live_tv_stalker_description
import nuvio.composeapp.generated.resources.live_tv_stalker_mac
import nuvio.composeapp.generated.resources.live_tv_stalker_portal
import nuvio.composeapp.generated.resources.live_tv_stalker_title
import nuvio.composeapp.generated.resources.live_tv_username
import nuvio.composeapp.generated.resources.live_tv_xtream_description
import nuvio.composeapp.generated.resources.live_tv_xtream_server
import nuvio.composeapp.generated.resources.live_tv_xtream_title
import com.nuvio.app.features.livetv.LiveTvSportsAddonRepository
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import nuvio.composeapp.generated.resources.live_tv_settings_section_sports_sources
import nuvio.composeapp.generated.resources.live_tv_sports_sources_description
import nuvio.composeapp.generated.resources.live_tv_sports_sources_empty
import org.jetbrains.compose.resources.stringResource

internal fun LazyListScope.liveTvSettingsContent(
    isTablet: Boolean,
    uiState: LiveTvUiState,
) {
    if (uiState.hasPlaylist) {
        item {
            SettingsSection(
                title = stringResource(Res.string.live_tv_settings_section_navigation),
                isTablet = isTablet,
            ) {
                SettingsGroup(isTablet = isTablet) {
                    LiveTvNavigationVisibilityRow(
                        isTablet = isTablet,
                        enabled = uiState.isNavigationEnabled,
                        onEnabledChanged = LiveTvRepository::setNavigationEnabled,
                    )
                }
            }
        }
    }

    if (uiState.hasPlaylist) {
        item {
            SettingsSection(
                title = stringResource(Res.string.live_tv_settings_section_reload),
                isTablet = isTablet,
            ) {
                SettingsGroup(isTablet = isTablet) {
                    LiveTvManualReloadRow(
                        isTablet = isTablet,
                        uiState = uiState,
                    )
                }
            }
        }
    }

    item {
        SettingsSection(
            title = stringResource(Res.string.live_tv_settings_section_providers),
            isTablet = isTablet,
        ) {
            SettingsGroup(isTablet = isTablet) {
                LiveTvProviderSettingsRow(isTablet, uiState)
            }
        }
    }

    item {
        SettingsSection(
            title = stringResource(Res.string.live_tv_settings_section_sports_sources),
            isTablet = isTablet,
        ) {
            SettingsGroup(isTablet = isTablet) {
                LiveTvSportsSourcesRows(isTablet)
            }
        }
    }

    item {
        SettingsSection(
            title = stringResource(Res.string.live_tv_settings_section_playlist),
            isTablet = isTablet,
        ) {
            SettingsGroup(isTablet = isTablet) {
                LiveTvPlaylistSourcesRow(
                    isTablet = isTablet,
                    uiState = uiState,
                    onUrlAdded = LiveTvRepository::addPlaylistUrl,
                    onDirectAdded = LiveTvRepository::addDirectStream,
                    onLocalPlaylistAdded = LiveTvRepository::addLocalPlaylist,
                    onPlaylistUpdated = LiveTvRepository::updatePlaylist,
                    onPlaylistEnabledChanged = LiveTvRepository::setPlaylistEnabled,
                    onPlaylistVisibilityChanged = { id, shown -> LiveTvRepository.setPlaylistHidden(id, !shown) },
                    onPlaylistRemoved = LiveTvRepository::removePlaylist,
                )
            }
        }
    }

    // Only addons that actually offer Live TV appear here: a section listing every
    // installed addon would suggest they all provide channels.
    item {
        val installedAddons by AddonRepository.uiState.collectAsStateWithLifecycle()
        val addonSources = discoverAddonChannelSources(
            installedAddons.addons.filter { it.isActive }.mapNotNull { it.manifest },
        )
        // Only addons that actually offer Live TV appear: a list of every installed
        // addon would imply they all provide channels.
        if (addonSources.isNotEmpty()) {
            SettingsSection(
                title = stringResource(Res.string.live_tv_settings_section_addon_sources),
                isTablet = isTablet,
            ) {
                SettingsGroup(isTablet = isTablet) {
                    LiveTvAddonSourcesRow(
                        isTablet = isTablet,
                        sources = addonSources,
                        uiState = uiState,
                    )
                }
            }
        }
    }

    item {
        SettingsSection(
            title = stringResource(Res.string.live_tv_settings_section_epg),
            isTablet = isTablet,
        ) {
            SettingsGroup(isTablet = isTablet) {
                LiveTvEpgSettingsRow(
                    isTablet = isTablet,
                    uiState = uiState,
                )
            }
        }
    }

    if (uiState.hasPlaylist) {
        item {
            SettingsSection(
                title = stringResource(Res.string.live_tv_settings_section_list),
                isTablet = isTablet,
            ) {
                SettingsGroup(isTablet = isTablet) {
                    LiveTvListSettingsRow(
                        isTablet = isTablet,
                        uiState = uiState,
                    )
                }
            }
        }
    }

    if (uiState.hiddenChannelIds.isNotEmpty() || uiState.hiddenGroupIds.isNotEmpty()) {
        item {
            SettingsSection(
                title = stringResource(Res.string.live_tv_settings_section_hidden),
                isTablet = isTablet,
            ) {
                SettingsGroup(isTablet = isTablet) {
                    LiveTvHiddenSettingsRow(
                        isTablet = isTablet,
                        uiState = uiState,
                    )
                }
            }
        }
    }

    item {
        SettingsSection(
            title = stringResource(Res.string.live_tv_parental_settings_title),
            isTablet = isTablet,
        ) {
            SettingsGroup(isTablet = isTablet) {
                LiveTvParentalSettingsRow(
                    isTablet = isTablet,
                    channels = uiState.channels,
                )
            }
        }
    }
}

/**
 * Parental controls.
 *
 * The PIN is entered and shown masked; groups come from the loaded playlist so the
 * user locks groups that actually exist rather than typing names. Nothing here is
 * destructive: removing the PIN unlocks everything rather than hiding controls.
 */
/**
 * How the channel list is ordered, and whole families of groups switched off at once.
 *
 * The tag list is scanned from the loaded channels rather than stored: it is a property of
 * the playlist, and a tag left over from a playlist the viewer removed would be a filter
 * that hides nothing and cannot be explained.
 */
@Composable
private fun LiveTvListSettingsRow(
    isTablet: Boolean,
    uiState: LiveTvUiState,
) {
    val horizontalPadding = if (isTablet) 20.dp else 16.dp
    val verticalPadding = if (isTablet) 16.dp else 14.dp
    val tags = remember(uiState.channels) { LiveTvGroupTags.scan(uiState.channels) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(Res.string.live_tv_settings_sort_title),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Medium,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LiveTvChannelSort.entries.forEach { sort ->
                val selected = sort == uiState.channelSort
                if (selected) {
                    Button(onClick = { LiveTvRepository.setChannelSort(sort) }) {
                        Text(stringResource(sort.label()))
                    }
                } else {
                    OutlinedButton(onClick = { LiveTvRepository.setChannelSort(sort) }) {
                        Text(stringResource(sort.label()))
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        Text(
            text = stringResource(Res.string.live_tv_settings_name_cleaning_title),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Medium,
        )
        Text(
            text = stringResource(Res.string.live_tv_settings_name_cleaning_description),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // The field is held locally and saved on each change: a viewer typing "HD, RAW"
        // should not have to find a Save button, and the list already redraws as they type.
        var removals by remember(uiState.nameCleaning.removals) {
            mutableStateOf(uiState.nameCleaning.removals)
        }
        OutlinedTextField(
            value = removals,
            onValueChange = { typed ->
                removals = typed
                LiveTvRepository.setNameCleaning(uiState.nameCleaning.copy(removals = typed))
            },
            label = { Text(stringResource(Res.string.live_tv_settings_name_cleaning_label)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(Res.string.live_tv_settings_name_cleaning_groups),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = uiState.nameCleaning.cleanGroupNames,
                onCheckedChange = { clean ->
                    LiveTvRepository.setNameCleaning(uiState.nameCleaning.copy(cleanGroupNames = clean))
                },
            )
        }

        if (tags.isNotEmpty()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            Text(
                text = stringResource(Res.string.live_tv_settings_group_tags_title),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = stringResource(Res.string.live_tv_settings_group_tags_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            tags.forEach { tag ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(
                            Res.string.live_tv_settings_group_tag_count,
                            tag.label,
                            tag.channelCount,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    // Compared normalised: the matcher normalises both sides, so a stored
                    // "us" and a scan label "US" are the same filter and must read as off.
                    Switch(
                        checked = LiveTvGroupTags.normalize(tag.label) !in
                            uiState.hiddenGroupTags.map(LiveTvGroupTags::normalize),
                        onCheckedChange = { shown ->
                            LiveTvRepository.setGroupTagHidden(tag.label, hidden = !shown)
                        },
                    )
                }
            }
            if (uiState.hiddenGroupTags.isNotEmpty()) {
                TextButton(onClick = { LiveTvRepository.clearGroupTagFilters() }) {
                    Text(stringResource(Res.string.live_tv_settings_group_tags_clear))
                }
            }
        }
    }
}

private fun LiveTvChannelSort.label(): org.jetbrains.compose.resources.StringResource = when (this) {
    LiveTvChannelSort.PLAYLIST -> Res.string.live_tv_settings_sort_playlist
    LiveTvChannelSort.NUMBER -> Res.string.live_tv_settings_sort_number
    LiveTvChannelSort.NAME -> Res.string.live_tv_settings_sort_name
}

/**
 * What the viewer has hidden, and the way back.
 *
 * A channel can be hidden from its sheet in the player. Without a list like this one,
 * a single hidden channel would be gone for good unless the viewer hid everything and
 * used the empty-grid escape hatch - hiding one channel of a thousand is a normal thing
 * to do, and needing to hide the rest to find it again is not.
 */
@Composable
private fun LiveTvHiddenSettingsRow(
    isTablet: Boolean,
    uiState: LiveTvUiState,
) {
    val horizontalPadding = if (isTablet) 20.dp else 16.dp
    val verticalPadding = if (isTablet) 16.dp else 14.dp
    val namesById = remember(uiState.channels) {
        uiState.channels.associate { it.id to it.name }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(Res.string.live_tv_settings_hidden_description),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (uiState.hiddenChannelIds.isEmpty() && uiState.hiddenGroupIds.isEmpty()) {
            Text(
                text = stringResource(Res.string.live_tv_settings_hidden_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (uiState.hiddenChannelIds.isNotEmpty()) {
            Text(
                text = stringResource(Res.string.live_tv_settings_hidden_channels_title),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Medium,
            )
            uiState.hiddenChannelIds.sorted().forEach { channelId ->
                // The name comes from the loaded channels. A hidden channel whose playlist
                // is gone still needs a row, so the id is the fallback label.
                LiveTvHiddenEntryRow(
                    label = namesById[channelId] ?: channelId,
                    onShow = { LiveTvRepository.showChannel(channelId) },
                )
            }
        }

        if (uiState.hiddenGroupIds.isNotEmpty()) {
            Text(
                text = stringResource(Res.string.live_tv_settings_hidden_groups_title),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Medium,
            )
            uiState.hiddenGroupIds.sorted().forEach { group ->
                LiveTvHiddenEntryRow(
                    label = group,
                    onShow = { LiveTvRepository.showGroup(group) },
                )
            }
        }

        if (uiState.hiddenChannelIds.isNotEmpty() || uiState.hiddenGroupIds.isNotEmpty()) {
            TextButton(onClick = { LiveTvRepository.showAllHiddenChannels() }) {
                Text(stringResource(Res.string.live_tv_show_all_hidden))
            }
        }
    }
}

@Composable
private fun LiveTvHiddenEntryRow(
    label: String,
    onShow: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onShow) {
            Text(stringResource(Res.string.live_tv_show_channel))
        }
    }
}

@Composable
private fun LiveTvParentalSettingsRow(
    isTablet: Boolean,
    channels: List<com.nuvio.app.features.livetv.LiveTvChannel>,
) {
    val settings by com.nuvio.app.features.livetv.LiveTvParentalAndRemindersRepository
        .parentalSettings.collectAsStateWithLifecycle()
    var pinDraft by remember { mutableStateOf("") }
    var isEditingPin by remember { mutableStateOf(false) }
    val horizontalPadding = if (isTablet) 20.dp else 16.dp
    val verticalPadding = if (isTablet) 16.dp else 14.dp

    val groups = remember(channels) {
        channels.mapNotNull { it.group?.trim()?.takeIf(String::isNotEmpty) }.distinct().sorted()
    }

    LaunchedEffect(Unit) {
        com.nuvio.app.features.livetv.LiveTvParentalAndRemindersRepository.ensureLoaded()
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(Res.string.live_tv_parental_settings_description),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (isEditingPin) {
            OutlinedTextField(
                value = pinDraft,
                onValueChange = { pinDraft = it.filter(Char::isDigit).take(12) },
                label = { Text(stringResource(Res.string.live_tv_parental_pin_label)) },
                singleLine = true,
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    onClick = {
                        com.nuvio.app.features.livetv.LiveTvParentalAndRemindersRepository.saveParentalSettings(
                            settings.copy(pin = pinDraft),
                        )
                        pinDraft = ""
                        isEditingPin = false
                    },
                    enabled = pinDraft.length >= com.nuvio.app.features.livetv.LiveTvParentalSettings.MinPinLength,
                ) {
                    Text(stringResource(Res.string.live_tv_parental_set_pin))
                }
                TextButton(onClick = { isEditingPin = false; pinDraft = "" }) {
                    Text(stringResource(Res.string.live_tv_parental_cancel))
                }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { isEditingPin = true }) {
                    Text(stringResource(Res.string.live_tv_parental_set_pin))
                }
                if (settings.isEnabled) {
                    TextButton(
                        onClick = {
                            com.nuvio.app.features.livetv.LiveTvParentalAndRemindersRepository
                                .saveParentalSettings(settings.copy(pin = ""))
                        },
                    ) {
                        Text(stringResource(Res.string.live_tv_parental_clear_pin))
                    }
                }
            }
        }

        if (settings.isEnabled) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(Res.string.live_tv_parental_lock_adult),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = settings.lockAdultContent,
                    onCheckedChange = {
                        com.nuvio.app.features.livetv.LiveTvParentalAndRemindersRepository
                            .saveParentalSettings(settings.copy(lockAdultContent = it))
                    },
                )
            }

            groups.forEach { group ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = group,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = group in settings.lockedGroups,
                        onCheckedChange = { locked ->
                            com.nuvio.app.features.livetv.LiveTvParentalAndRemindersRepository
                                .setGroupLocked(group, locked)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveTvManualReloadRow(
    isTablet: Boolean,
    uiState: LiveTvUiState,
) {
    LaunchedEffect(Unit) {
        LiveTvRepository.ensureChannelsLoaded()
    }
    val horizontalPadding = if (isTablet) 20.dp else 16.dp
    val verticalPadding = if (isTablet) 16.dp else 14.dp
    val matchedChannelCount = uiState.channels.count { channel -> !uiState.epgPrograms[channel.id].isNullOrEmpty() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(Res.string.live_tv_settings_reload_description),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = LiveTvRepository::reloadChannels,
                enabled = !uiState.isLoading,
            ) {
                Text(stringResource(Res.string.live_tv_settings_reload_channels))
            }
            OutlinedButton(
                onClick = LiveTvRepository::reloadEpg,
                enabled = uiState.channels.isNotEmpty() && !uiState.isLoading && !uiState.isEpgLoading,
            ) {
                Text(stringResource(Res.string.live_tv_settings_reload_epg))
            }
        }

        when {
            uiState.isLoading -> Text(
                text = stringResource(Res.string.live_tv_settings_reload_channels_loading),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            uiState.channels.isNotEmpty() -> Text(
                text = stringResource(Res.string.live_tv_settings_reload_channels_status, uiState.channels.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        uiState.errorMessage?.takeIf(String::isNotBlank)?.let { message ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        // What the installed addons contributed. Shown next to the playlist status
        // because from the viewer's side these are all just "channels", and an addon
        // that stopped supplying its share is the same kind of problem as a playlist
        // that did - but each has its own fix, so each gets its own line.
        uiState.addonChannelErrors.forEach { message ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (uiState.vanishedAddonChannelNames.isNotEmpty()) {
            // Reported, never deleted: the viewer's favourite is still stored against it,
            // and the channel may well be back after the addon's next refresh.
            Text(
                text = stringResource(
                    Res.string.live_tv_settings_addon_channels_unavailable,
                    uiState.vanishedAddonChannelNames.size,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        when {
            uiState.isEpgLoading -> Text(
                text = stringResource(Res.string.live_tv_settings_epg_loading),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            uiState.channels.isNotEmpty() && !uiState.isLoading -> Text(
                text = stringResource(Res.string.live_tv_settings_epg_status, matchedChannelCount, uiState.channels.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LiveTvEpgSettingsRow(
    isTablet: Boolean,
    uiState: LiveTvUiState,
) {
    LaunchedEffect(Unit) {
        LiveTvRepository.ensureChannelsLoaded()
    }
    val horizontalPadding = if (isTablet) 20.dp else 16.dp
    val verticalPadding = if (isTablet) 16.dp else 14.dp
    var draftName by rememberSaveable { mutableStateOf("") }
    var draftUrl by rememberSaveable { mutableStateOf("") }
    val normalizedName = draftName.trim()
    val normalizedUrl = tidyLiveTvLink(draftUrl)
    val matchedChannelCount = uiState.channels.count { channel -> !uiState.epgPrograms[channel.id].isNullOrEmpty() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(Res.string.live_tv_settings_epg_auto_title),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = stringResource(Res.string.live_tv_settings_epg_auto_description),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = uiState.isEpgAutoDetectEnabled,
                onCheckedChange = LiveTvRepository::setEpgAutoDetectEnabled,
            )
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = stringResource(Res.string.live_tv_settings_epg_label),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = stringResource(Res.string.live_tv_settings_epg_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        OutlinedTextField(
            value = draftName,
            onValueChange = { draftName = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(stringResource(Res.string.live_tv_settings_epg_name_placeholder)) },
            colors = liveTvOutlinedTextFieldColors(),
        )

        OutlinedTextField(
            value = draftUrl,
            onValueChange = { draftUrl = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(stringResource(Res.string.live_tv_settings_epg_url_placeholder)) },
            colors = liveTvOutlinedTextFieldColors(),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = {
                    LiveTvRepository.addEpgSource(normalizedName.takeIf(String::isNotBlank), normalizedUrl)
                    draftName = ""
                    draftUrl = ""
                },
                enabled = normalizedUrl.isNotBlank(),
            ) {
                Text(stringResource(Res.string.live_tv_settings_epg_add))
            }
            OutlinedButton(
                onClick = { LiveTvRepository.refreshEpg() },
                enabled = uiState.channels.isNotEmpty() && !uiState.isEpgLoading,
            ) {
                Text(stringResource(Res.string.live_tv_settings_epg_refresh))
            }
        }

        when {
            uiState.isEpgLoading -> Text(
                text = stringResource(Res.string.live_tv_settings_epg_loading),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            uiState.channels.isNotEmpty() -> Text(
                text = stringResource(Res.string.live_tv_settings_epg_status, matchedChannelCount, uiState.channels.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        uiState.epgErrorMessage?.takeIf(String::isNotBlank)?.let { message ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

        Text(
            text = stringResource(Res.string.live_tv_settings_epg_configured),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Medium,
        )

        if (uiState.epgSources.isEmpty()) {
            Text(
                text = stringResource(Res.string.live_tv_settings_epg_none),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                uiState.epgSources.forEach { source ->
                    LiveTvEpgSourceRow(
                        source = source,
                        onEnabledChanged = { isEnabled -> LiveTvRepository.setEpgSourceEnabled(source.id, isEnabled) },
                        onRemove = { LiveTvRepository.removeEpgSource(source.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveTvEpgSourceRow(
    source: LiveTvEpgSource,
    onEnabledChanged: (Boolean) -> Unit,
    onRemove: () -> Unit,
) {
    val enabledLabel = stringResource(
        if (source.isEnabled) {
            Res.string.live_tv_settings_playlist_enabled
        } else {
            Res.string.live_tv_settings_playlist_disabled
        },
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = source.name,
                        modifier = Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "($enabledLabel)",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (source.isEnabled) {
                            LiveTvPlaylistEnabledColor
                        } else {
                            LiveTvPlaylistDisabledColor
                        },
                        maxLines = 1,
                    )
                }
                Text(
                    text = source.url,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Switch(
                checked = source.isEnabled,
                onCheckedChange = onEnabledChanged,
            )
        }
        TextButton(onClick = onRemove) {
            Text(stringResource(Res.string.action_remove))
        }
    }
}

@Composable
private fun LiveTvProviderSettingsRow(isTablet: Boolean, uiState: LiveTvUiState) {
    val padding = if (isTablet) 20.dp else 16.dp
    var xtreamServer by rememberSaveable(uiState.xtreamSettings.serverUrl) { mutableStateOf(uiState.xtreamSettings.serverUrl) }
    var xtreamUser by rememberSaveable(uiState.xtreamSettings.username) { mutableStateOf(uiState.xtreamSettings.username) }
    var xtreamPassword by rememberSaveable(uiState.xtreamSettings.password) { mutableStateOf(uiState.xtreamSettings.password) }
    var stalkerPortal by rememberSaveable(uiState.stalkerSettings.portalUrl) { mutableStateOf(uiState.stalkerSettings.portalUrl) }
    var stalkerMac by rememberSaveable(uiState.stalkerSettings.macAddress) { mutableStateOf(uiState.stalkerSettings.macAddress) }
    var stalkerUser by rememberSaveable(uiState.stalkerSettings.username) { mutableStateOf(uiState.stalkerSettings.username) }
    var stalkerPassword by rememberSaveable(uiState.stalkerSettings.password) { mutableStateOf(uiState.stalkerSettings.password) }

    Column(Modifier.fillMaxWidth().padding(padding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(Res.string.live_tv_xtream_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(stringResource(Res.string.live_tv_xtream_description), color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(xtreamServer, { xtreamServer = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(Res.string.live_tv_xtream_server)) })
        OutlinedTextField(xtreamUser, { xtreamUser = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(Res.string.live_tv_username)) })
        OutlinedTextField(xtreamPassword, { xtreamPassword = it }, Modifier.fillMaxWidth(), singleLine = true, visualTransformation = PasswordVisualTransformation(), label = { Text(stringResource(Res.string.live_tv_password)) })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { LiveTvRepository.saveXtreamSettings(LiveTvXtreamSettings(xtreamServer, xtreamUser, xtreamPassword)) },
                enabled = xtreamServer.isNotBlank() && xtreamUser.isNotBlank() && xtreamPassword.isNotBlank(),
            ) { Text(stringResource(Res.string.live_tv_connect)) }
            if (uiState.xtreamSettings.isConfigured) OutlinedButton(onClick = LiveTvRepository::removeXtream) { Text(stringResource(Res.string.live_tv_disconnect)) }
        }

        HorizontalDivider()
        Text(stringResource(Res.string.live_tv_stalker_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(stringResource(Res.string.live_tv_stalker_description), color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(stalkerPortal, { stalkerPortal = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(Res.string.live_tv_stalker_portal)) })
        OutlinedTextField(stalkerMac, { stalkerMac = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(Res.string.live_tv_stalker_mac)) })
        OutlinedTextField(stalkerUser, { stalkerUser = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(Res.string.live_tv_username)) })
        OutlinedTextField(stalkerPassword, { stalkerPassword = it }, Modifier.fillMaxWidth(), singleLine = true, visualTransformation = PasswordVisualTransformation(), label = { Text(stringResource(Res.string.live_tv_password)) })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { LiveTvRepository.saveStalkerSettings(LiveTvStalkerSettings(stalkerPortal, stalkerMac, stalkerUser, stalkerPassword)) },
                enabled = stalkerPortal.isNotBlank() && stalkerMac.isNotBlank(),
            ) { Text(stringResource(Res.string.live_tv_connect)) }
            if (uiState.stalkerSettings.isConfigured) OutlinedButton(onClick = LiveTvRepository::removeStalker) { Text(stringResource(Res.string.live_tv_disconnect)) }
        }
    }
}

@Composable
private fun LiveTvNavigationVisibilityRow(
    isTablet: Boolean,
    enabled: Boolean,
    onEnabledChanged: (Boolean) -> Unit,
) {
    val horizontalPadding = if (isTablet) 20.dp else 16.dp
    val verticalPadding = if (isTablet) 16.dp else 14.dp

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = stringResource(Res.string.live_tv_settings_navigation_title),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = stringResource(Res.string.live_tv_settings_navigation_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = enabled,
            onCheckedChange = onEnabledChanged,
        )
    }
}

@Composable
private fun LiveTvPlaylistSourcesRow(
    isTablet: Boolean,
    uiState: LiveTvUiState,
    onUrlAdded: (String?, String, String) -> Unit,
    onDirectAdded: (String?, String, String) -> Unit,
    onLocalPlaylistAdded: (String?, String?, String) -> Unit,
    onPlaylistUpdated: (playlistId: String, name: String, source: String, userAgent: String) -> Unit,
    onPlaylistEnabledChanged: (playlistId: String, isEnabled: Boolean) -> Unit,
    onPlaylistVisibilityChanged: (playlistId: String, shown: Boolean) -> Unit,
    onPlaylistRemoved: (String) -> Unit,
) {
    val horizontalPadding = if (isTablet) 20.dp else 16.dp
    val verticalPadding = if (isTablet) 16.dp else 14.dp
    var draftName by rememberSaveable { mutableStateOf("") }
    var draftUrl by rememberSaveable { mutableStateOf("") }
    var draftUserAgent by rememberSaveable { mutableStateOf("") }
    var filePickerError by rememberSaveable { mutableStateOf<String?>(null) }
    val normalizedName = draftName.trim()
    // Same tidying the repository applies: a link pasted from a page can carry invisible
    // characters, and a field full of them is not an empty field.
    val normalizedUrl = tidyLiveTvLink(draftUrl)
    val fallbackPickFileFailed = stringResource(Res.string.live_tv_settings_pick_file_failed)
    val filePicker = rememberLiveTvPlaylistFilePicker(
        onPlaylistLoaded = { fileName, content ->
            filePickerError = null
            onLocalPlaylistAdded(normalizedName.takeIf(String::isNotBlank), fileName, content)
            draftName = ""
        },
        onError = { message ->
            filePickerError = message.ifBlank { fallbackPickFileFailed }
        },
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = stringResource(Res.string.live_tv_settings_playlist_label),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = stringResource(Res.string.live_tv_settings_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        OutlinedTextField(
            value = draftName,
            onValueChange = { draftName = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(stringResource(Res.string.live_tv_settings_playlist_name_placeholder)) },
            colors = liveTvOutlinedTextFieldColors(),
        )

        OutlinedTextField(
            value = draftUrl,
            onValueChange = { draftUrl = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(stringResource(Res.string.live_tv_settings_playlist_placeholder)) },
            colors = liveTvOutlinedTextFieldColors(),
        )

        OutlinedTextField(
            value = draftUserAgent,
            onValueChange = { draftUserAgent = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(stringResource(Res.string.live_tv_settings_playlist_user_agent_label)) },
            supportingText = {
                Text(stringResource(Res.string.live_tv_settings_playlist_user_agent_hint))
            },
            colors = liveTvOutlinedTextFieldColors(),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = {
                    onUrlAdded(normalizedName.takeIf(String::isNotBlank), normalizedUrl, draftUserAgent.trim())
                    draftName = ""
                    draftUrl = ""
                    draftUserAgent = ""
                },
                enabled = normalizedUrl.isNotBlank(),
            ) {
                Text(stringResource(Res.string.live_tv_settings_add_url_playlist))
            }
            OutlinedButton(
                onClick = filePicker::launch,
                enabled = filePicker.canPickFiles,
            ) {
                Text(stringResource(Res.string.live_tv_settings_add_local_playlist))
            }
        }

        OutlinedButton(
            modifier = Modifier.fillMaxWidth(),
            enabled = normalizedUrl.isNotBlank(),
            onClick = {
                onDirectAdded(normalizedName.takeIf(String::isNotBlank), normalizedUrl, draftUserAgent.trim())
                draftName = ""
                draftUrl = ""
                draftUserAgent = ""
            },
        ) {
            Text(stringResource(Res.string.live_tv_settings_add_direct_stream))
        }
        Text(
            text = stringResource(Res.string.live_tv_settings_direct_stream_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        filePickerError?.takeIf(String::isNotBlank)?.let { message ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

        Text(
            text = stringResource(Res.string.live_tv_settings_configured_playlists),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Medium,
        )

        if (uiState.playlists.isEmpty()) {
            Text(
                text = stringResource(Res.string.live_tv_settings_no_playlists),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                uiState.playlists.forEach { playlist ->
                    LiveTvPlaylistRow(
                        playlist = playlist,
                        visible = playlist.id !in uiState.hiddenPlaylistIds,
                        onVisibilityChanged = { shown -> onPlaylistVisibilityChanged(playlist.id, shown) },
                        onUpdate = { name, source, userAgent -> onPlaylistUpdated(playlist.id, name, source, userAgent) },
                        onEnabledChanged = { isEnabled -> onPlaylistEnabledChanged(playlist.id, isEnabled) },
                        onRemove = { onPlaylistRemoved(playlist.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveTvPlaylistRow(
    playlist: LiveTvPlaylist,
    visible: Boolean,
    onVisibilityChanged: (Boolean) -> Unit,
    onUpdate: (name: String, source: String, userAgent: String) -> Unit,
    onEnabledChanged: (Boolean) -> Unit,
    onRemove: () -> Unit,
) {
    var isEditing by rememberSaveable(playlist.id) { mutableStateOf(false) }
    var draftName by rememberSaveable(playlist.id) { mutableStateOf(playlist.name) }
    var draftSource by rememberSaveable(playlist.id) { mutableStateOf(playlist.source) }
    var draftUserAgent by rememberSaveable(playlist.id) { mutableStateOf(playlist.userAgent) }
    val sourceLabel = when (playlist.type) {
        LiveTvPlaylistType.Url, LiveTvPlaylistType.DirectStream -> playlist.source
        LiveTvPlaylistType.LocalFile -> stringResource(Res.string.live_tv_settings_playlist_source_local)
    }
    val enabledLabel = stringResource(
        if (playlist.isEnabled) {
            Res.string.live_tv_settings_playlist_enabled
        } else {
            Res.string.live_tv_settings_playlist_disabled
        },
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (isEditing) {
            OutlinedTextField(
                value = draftName,
                onValueChange = { draftName = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(stringResource(Res.string.live_tv_settings_playlist_name_label)) },
                colors = liveTvOutlinedTextFieldColors(),
            )
            if (playlist.type != LiveTvPlaylistType.LocalFile) {
                OutlinedTextField(
                    value = draftSource,
                    onValueChange = { draftSource = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(stringResource(Res.string.live_tv_settings_playlist_url_label)) },
                    colors = liveTvOutlinedTextFieldColors(),
                )
                OutlinedTextField(
                    value = draftUserAgent,
                    onValueChange = { draftUserAgent = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(stringResource(Res.string.live_tv_settings_playlist_user_agent_label)) },
                    supportingText = {
                        Text(stringResource(Res.string.live_tv_settings_playlist_user_agent_hint))
                    },
                    colors = liveTvOutlinedTextFieldColors(),
                )
            } else {
                Text(
                    text = sourceLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        onUpdate(draftName, draftSource, draftUserAgent.trim())
                        isEditing = false
                    },
                    enabled = draftName.trim().isNotBlank() && draftSource.trim().isNotBlank(),
                ) {
                    Text(stringResource(Res.string.live_tv_settings_save_playlist))
                }
                OutlinedButton(
                    onClick = {
                        draftName = playlist.name
                        draftSource = playlist.source
                        draftUserAgent = playlist.userAgent
                        isEditing = false
                    },
                ) {
                    Text(stringResource(Res.string.live_tv_settings_cancel_edit))
                }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = playlist.name,
                                modifier = Modifier.weight(1f, fill = false),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "($enabledLabel)",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (playlist.isEnabled) {
                                    LiveTvPlaylistEnabledColor
                                } else {
                                    LiveTvPlaylistDisabledColor
                                },
                                maxLines = 1,
                            )
                        }
                        Text(
                            text = sourceLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Switch(
                        checked = playlist.isEnabled,
                        onCheckedChange = onEnabledChanged,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(Res.string.live_tv_settings_playlist_visibility), style = MaterialTheme.typography.bodyMedium)
                        Text(stringResource(Res.string.live_tv_settings_playlist_visibility_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = visible, onCheckedChange = onVisibilityChanged)
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { isEditing = true }) {
                        Text(stringResource(Res.string.live_tv_settings_edit_playlist))
                    }
                    TextButton(onClick = onRemove) {
                        Text(stringResource(Res.string.action_remove))
                    }
                }
            }
        }
    }
}

private val LiveTvPlaylistEnabledColor = Color(0xFF2E7D32)
private val LiveTvPlaylistDisabledColor = Color(0xFFC62828)

@Composable
private fun liveTvOutlinedTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f),
    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f),
    focusedContainerColor = MaterialTheme.colorScheme.surface,
    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
)

/**
 * The addon channels available to Live TV, each switchable.
 *
 * Switching one off removes its channels from the grid and remembers the choice; it does
 * not uninstall the addon, which would also remove its films and series.
 */
@Composable
private fun LiveTvAddonSourcesRow(
    isTablet: Boolean,
    sources: List<AddonChannelSource>,
    uiState: LiveTvUiState,
) {
    val disabledIds = remember(uiState.channels) {
        AddonChannelSettings.parseDisabledSourceIds(LiveTvStorage.loadAddonChannelSourceStatesBlob())
    }
    val horizontalPadding = if (isTablet) 20.dp else 16.dp
    Column(modifier = Modifier.fillMaxWidth()) {
        sources.forEach { source ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPadding, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = source.displayName,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                    // Counted with the same id builder the merge uses, so the number
                    // shown cannot drift from how the channels were created.
                    val channelCount = uiState.channels.count {
                        it.id.startsWith(addonLiveTvChannelId(source.id, ""))
                    }
                    if (channelCount > 0) {
                        Text(
                            text = stringResource(Res.string.live_tv_settings_addon_source_channel_count, channelCount),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Switch(
                    checked = source.id !in disabledIds,
                    onCheckedChange = { enabled ->
                        LiveTvRepository.setAddonChannelSourceEnabled(source.id, enabled)
                    },
                )
            }
        }
    }
}

@Composable
private fun LiveTvSportsSourcesRows(isTablet: Boolean) {
    val addonsState by AddonRepository.uiState.collectAsStateWithLifecycle()
    val state by LiveTvSportsAddonRepository.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(addonsState.addons) {
        LiveTvSportsAddonRepository.syncCatalogs()
    }
    val horizontalPadding = if (isTablet) 20.dp else 16.dp
    Text(
        text = stringResource(
            if (state.catalogs.isEmpty()) Res.string.live_tv_sports_sources_empty
            else Res.string.live_tv_sports_sources_description,
        ),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = horizontalPadding, vertical = 14.dp),
    )
    state.catalogs.forEach { catalog ->
        SettingsGroupDivider(isTablet = isTablet)
        SettingsSwitchRow(
            title = catalog.catalogName,
            description = catalog.addonName,
            checked = catalog.key in state.enabledKeys,
            isTablet = isTablet,
            onCheckedChange = { enabled -> LiveTvSportsAddonRepository.setEnabled(catalog, enabled) },
        )
    }
}
