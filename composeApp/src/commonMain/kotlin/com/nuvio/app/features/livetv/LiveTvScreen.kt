package com.nuvio.app.features.livetv

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import com.nuvio.app.features.home.PosterShape
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.core.ui.NuvioToastController
import nuvio.composeapp.generated.resources.live_tv_refresh_channels_done
import nuvio.composeapp.generated.resources.live_tv_refresh_done
import nuvio.composeapp.generated.resources.live_tv_refresh_failed
import org.jetbrains.compose.resources.getString
import com.nuvio.app.features.livetv.filter.LiveTvGroupTags
import com.nuvio.app.features.livetv.recording.liveTvRecordingId
import com.nuvio.app.features.livetv.recording.liveTvArchiveRecordingId
import com.nuvio.app.features.livetv.recording.liveTvSeriesTitle
import com.nuvio.app.features.livetv.sports.LiveTvSportsMatcher
import com.nuvio.app.features.livetv.sports.LiveTvSportsScoreDelay
import com.nuvio.app.features.livetv.sports.SportsEvent
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TextButton
import nuvio.composeapp.generated.resources.live_tv_guide_range
import nuvio.composeapp.generated.resources.live_tv_guide_load_failed
import com.nuvio.app.features.livetv.filter.LiveTvVisibilityRules
import com.nuvio.app.features.livetv.filter.LiveTvChannelSort
import com.nuvio.app.features.livetv.filter.applyChannelDisplayOverrides
import com.nuvio.app.features.livetv.filter.liveTvChannelVisibility
import com.nuvio.app.features.livetv.filter.liveTvCustomGroupChannels
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.livetv.filter.sortLiveTvChannels

import com.nuvio.app.core.ui.nuvioScreenSideBleed
import androidx.compose.ui.input.pointer.pointerInput
import com.nuvio.app.core.ui.background.appBackgroundCover
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.LocalDynamicArtworkBackgroundActive
import com.nuvio.app.core.ui.ScreenActivityEffect
import com.nuvio.app.core.ui.NuvioIconActionButton
import com.nuvio.app.core.ui.NuvioInputField
import com.nuvio.app.core.ui.NuvioScreen
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioPlatformExtraTopPadding
import com.nuvio.app.features.home.components.HomeEmptyStateCard
import com.nuvio.app.features.livetv.multiview.LiveTvMultiviewRepository
import com.nuvio.app.features.livetv.recording.LiveTvRecorder
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.live_tv_addon_unavailable_channels
import nuvio.composeapp.generated.resources.action_retry
import nuvio.composeapp.generated.resources.live_tv_button_continue
import nuvio.composeapp.generated.resources.live_tv_button_play
import nuvio.composeapp.generated.resources.live_tv_categories
import nuvio.composeapp.generated.resources.live_tv_category_channel_count
import nuvio.composeapp.generated.resources.live_tv_empty_message
import nuvio.composeapp.generated.resources.live_tv_empty_title
import nuvio.composeapp.generated.resources.live_tv_filter_choose_category
import nuvio.composeapp.generated.resources.live_tv_custom_groups
import nuvio.composeapp.generated.resources.live_tv_filter_favorites
import nuvio.composeapp.generated.resources.live_tv_group_all_channels
import nuvio.composeapp.generated.resources.live_tv_group_uncategorized
import nuvio.composeapp.generated.resources.live_tv_last_watched_title
import nuvio.composeapp.generated.resources.live_tv_load_failed
import nuvio.composeapp.generated.resources.live_tv_no_matching_channels_message
import nuvio.composeapp.generated.resources.live_tv_no_matching_channels_title
import nuvio.composeapp.generated.resources.live_tv_no_playlist_message
import nuvio.composeapp.generated.resources.live_tv_no_playlist_title
import nuvio.composeapp.generated.resources.live_tv_show_hidden_channels
import nuvio.composeapp.generated.resources.live_tv_search_placeholder
import nuvio.composeapp.generated.resources.live_tv_title
import nuvio.composeapp.generated.resources.live_tv_action_clear_recents
import androidx.compose.material.icons.rounded.MoreVert
import nuvio.composeapp.generated.resources.live_tv_epg_next
import nuvio.composeapp.generated.resources.live_tv_open_channel_guide
import nuvio.composeapp.generated.resources.live_tv_action_search
import nuvio.composeapp.generated.resources.live_tv_action_grid_view
import nuvio.composeapp.generated.resources.live_tv_action_list_view
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import nuvio.composeapp.generated.resources.live_tv_filter_recents
import nuvio.composeapp.generated.resources.live_tv_section_channels
import nuvio.composeapp.generated.resources.live_tv_guide_empty_message
import nuvio.composeapp.generated.resources.live_tv_guide_empty_title
import nuvio.composeapp.generated.resources.live_tv_on_demand_empty_message
import nuvio.composeapp.generated.resources.live_tv_on_demand_empty_title
import nuvio.composeapp.generated.resources.live_tv_on_demand_load_failed
import nuvio.composeapp.generated.resources.live_tv_on_demand_movies
import nuvio.composeapp.generated.resources.live_tv_on_demand_search_placeholder
import nuvio.composeapp.generated.resources.live_tv_on_demand_series
import nuvio.composeapp.generated.resources.live_tv_on_demand_unavailable_message
import nuvio.composeapp.generated.resources.live_tv_on_demand_unavailable_title
import nuvio.composeapp.generated.resources.live_tv_sports_empty_message
import nuvio.composeapp.generated.resources.live_tv_sports_empty_title
import nuvio.composeapp.generated.resources.live_tv_sports_filter_live
import nuvio.composeapp.generated.resources.live_tv_sports_load_failed
import androidx.compose.runtime.produceState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import nuvio.composeapp.generated.resources.live_tv_section_guide
import nuvio.composeapp.generated.resources.live_tv_section_on_demand
import nuvio.composeapp.generated.resources.live_tv_section_sports
import nuvio.composeapp.generated.resources.live_tv_multiview_open
import nuvio.composeapp.generated.resources.live_tv_recordings_title
import nuvio.composeapp.generated.resources.live_tv_more_actions
import nuvio.composeapp.generated.resources.live_tv_open_sports_hub
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LiveTvScreen(
    modifier: Modifier = Modifier,
    scrollToTopRequests: Flow<Unit> = emptyFlow(),
    onChannelClick: (LiveTvChannel) -> Unit,
    onVodClick: (LiveTvVodPlayback) -> Unit = {},
    /**
     * Opens an archived (catch-up) programme. Receives the channel, the programme
     * and the already-built archive URL, so the caller only has to launch the
     * player. Defaulted so existing call sites keep compiling.
     */
    onCatchupClick: (LiveTvChannel, LiveTvEpgProgram, String) -> Unit = { _, _, _ -> },
    /**
     * Adds a channel to the multiview grid, or starts one with it. Null hides the
     * affordance on hosts that cannot decode several streams at once.
     */
    onAddToMultiview: ((LiveTvChannel) -> Unit)? = null,
    /** Opens the grid once it has at least two channels. */
    onOpenMultiview: (() -> Unit)? = null,
    /** Opens recordings management. Null hides the action on hosts without it. */
    onOpenRecordings: (() -> Unit)? = null,
    onOpenSports: (() -> Unit)? = null,
    onSportsEventClick: (MetaPreview) -> Unit = {},
) {
    val uiState by remember {
        LiveTvRepository.ensureChannelsLoaded()
        LiveTvParentalAndRemindersRepository.ensureLoaded()
        LiveTvRepository.uiState
    }.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var isSearchVisible by rememberSaveable { mutableStateOf(false) }
    var section by rememberSaveable { mutableStateOf(LiveTvSection.Channels) }
    var filterMode by rememberSaveable { mutableStateOf(LiveTvChannelFilterMode.All) }
    var selectedCategoryName by rememberSaveable { mutableStateOf<String?>(null) }
    val profileState by ProfileRepository.state.collectAsStateWithLifecycle()
    var customGroupId by rememberSaveable(profileState.activeProfile?.profileIndex) { mutableStateOf<String?>(null) }
    var customGroupsOpen by remember(profileState.activeProfile?.profileIndex) { mutableStateOf(false) }
    var programmeDetails by remember(profileState.activeProfile?.profileIndex) { mutableStateOf<Pair<String, LiveTvEpgProgram>?>(null) }
    val activeCustomGroup = uiState.customGroups.firstOrNull { it.id == customGroupId }
    val visibility = remember(uiState.hiddenGroupIds, uiState.hiddenChannelIds, uiState.hiddenPlaylistIds,
        uiState.hiddenGroupTags, uiState.keptChannelIds, uiState.favoriteChannelIds, uiState.customGroups,
        uiState.channelSort, uiState.displayOverrides, uiState.nameCleaning) { uiState.visibilityRules() }
    var guideChannelId by rememberSaveable(profileState.activeProfile?.profileIndex) { mutableStateOf<String?>(null) }
    var epgAssignmentChannelId by rememberSaveable(profileState.activeProfile?.profileIndex) { mutableStateOf<String?>(null) }
    var copyChannelId by remember(profileState.activeProfile?.profileIndex) { mutableStateOf<String?>(null) }
    val epgNowMillis = rememberLiveTvEpgNowMillis()
    val guideScrollState = rememberScrollState()
    val guideDensity = LocalDensity.current
    var guideAnchor by rememberSaveable(profileState.activeProfile?.profileIndex) { mutableStateOf<Long?>(null) }
    var guideJump by remember { mutableStateOf(0) }
    val guideWindowStart = guideAnchor ?: liveTvGuideWindowStart(epgNowMillis)
    var sportsFilter by rememberSaveable { mutableStateOf(LIVE_TV_SPORTS_FILTER_ALL) }
    var vodKind by rememberSaveable { mutableStateOf(LiveTvVodKind.Movies) }
    var vodCategoryId by rememberSaveable { mutableStateOf<String?>(null) }
    var seriesSheetItemId by rememberSaveable { mutableStateOf<String?>(null) }
    val sportsState by LiveTvSportsRepository.uiState.collectAsStateWithLifecycle()
    val sportsAddonState by LiveTvSportsAddonRepository.uiState.collectAsStateWithLifecycle()
    val onDemandState by LiveTvOnDemandRepository.uiState.collectAsStateWithLifecycle()

    val allChannelsLabel = stringResource(Res.string.live_tv_group_all_channels)
    val favoritesLabel = stringResource(Res.string.live_tv_filter_favorites)
    val uncategorizedLabel = stringResource(Res.string.live_tv_group_uncategorized)
    val chooseCategoryLabel = stringResource(Res.string.live_tv_filter_choose_category)

    // Derive categories from the same visibility and display-name rules as the
    // channel list. Otherwise hidden groups remain selectable and renamed groups
    // cannot be opened from the category chips.
    val categoryChannels = remember(uiState.channels, visibility) {
        val shown = liveTvChannelVisibility(uiState.channels, visibility).visible
        applyChannelDisplayOverrides(shown, uiState.displayOverrides, uiState.nameCleaning)
    }
    val categoryOptions = remember(categoryChannels, allChannelsLabel, favoritesLabel, uncategorizedLabel) {
        buildLiveTvCategoryFilterOptions(
            channels = categoryChannels,
            allChannelsLabel = allChannelsLabel,
            favoritesLabel = favoritesLabel,
            uncategorizedLabel = uncategorizedLabel,
        )
    }

    val visibleChannels = remember(uiState.channels, uiState.favoriteChannelIds, uiState.recentChannelIds,
        filterMode, selectedCategoryName, searchQuery, uncategorizedLabel, visibility, activeCustomGroup) {
        val groupChannels = activeCustomGroup?.let { group -> liveTvCustomGroupChannels(group, uiState.channels, visibility) }
        filterLiveTvChannels(
            channels = groupChannels ?: uiState.channels,
            favoriteChannelIds = uiState.favoriteChannelIds,
            recentChannelIds = uiState.recentChannelIds,
            filterMode = if (groupChannels != null) LiveTvChannelFilterMode.All else filterMode,
            selectedCategoryName = selectedCategoryName,
            searchQuery = searchQuery,
            uncategorizedGroupName = uncategorizedLabel,
            rules = if (groupChannels != null) visibility.copy(hiddenGroups = emptySet()) else visibility,
        )
    }

    val lastWatchedChannel = remember(uiState.channels, uiState.lastWatchedChannelId) {
        uiState.lastWatchedChannelId?.let { channelId ->
            uiState.channels.firstOrNull { it.id == channelId }
        }
    }

    val hasRecents = remember(uiState.channels, uiState.recentChannelIds) {
        val ids = uiState.recentChannelIds.toSet()
        ids.isNotEmpty() && uiState.channels.any { it.id in ids }
    }
    val hasFavorites = remember(uiState.channels, uiState.favoriteChannelIds) {
        uiState.favoriteChannelIds.isNotEmpty() &&
            uiState.channels.any { it.id in uiState.favoriteChannelIds }
    }
    val categoryChips = remember(categoryOptions, categoryChannels, uncategorizedLabel) {
        val hasUncategorized = categoryChannels.any { it.group.isNullOrBlank() }
        categoryOptions
            .filter { it.mode == LiveTvChannelFilterMode.Category }
            .filter { hasUncategorized || it.categoryName != uncategorizedLabel }
            .mapNotNull { it.categoryName }
    }

    LaunchedEffect(hasRecents, hasFavorites, filterMode) {
        if ((filterMode == LiveTvChannelFilterMode.Recents && !hasRecents) ||
            (filterMode == LiveTvChannelFilterMode.Favorites && !hasFavorites)
        ) {
            filterMode = LiveTvChannelFilterMode.All
            selectedCategoryName = null
        }
    }

    val channelChipCounts = remember(
        uiState.channels,
        uiState.favoriteChannelIds,
        uiState.recentChannelIds,
        searchQuery,
        uncategorizedLabel,
        visibility,
    ) {
        val searched = filterLiveTvChannels(
            channels = uiState.channels,
            favoriteChannelIds = uiState.favoriteChannelIds,
            recentChannelIds = uiState.recentChannelIds,
            filterMode = LiveTvChannelFilterMode.All,
            selectedCategoryName = null,
            searchQuery = searchQuery,
            uncategorizedGroupName = uncategorizedLabel,
            rules = visibility,
        )
        val recentIds = uiState.recentChannelIds.toSet()
        LiveTvChannelChipCounts(
            all = searched.size,
            recents = searched.count { it.id in recentIds },
            favorites = searched.count { it.id in uiState.favoriteChannelIds },
            categories = searched
                .groupingBy { categoryNameForChannel(it, uncategorizedLabel).lowercase() }
                .eachCount(),
        )
    }

    val matchingCategories = remember(categoryChips, searchQuery, channelChipCounts, activeCustomGroup) {
        val normalizedQuery = searchQuery.trim().lowercase()
        if (normalizedQuery.isBlank() || activeCustomGroup != null) {
            emptyList()
        } else {
            categoryChips
                .filter { it.lowercase().contains(normalizedQuery) }
                .map { it to (channelChipCounts.categories[it.lowercase()] ?: 0) }
                .filter { (_, count) -> count > 0 }
        }
    }

    // Parental controls -----------------------------------------------------------------------
    val parentalSettings by LiveTvParentalAndRemindersRepository.parentalSettings.collectAsStateWithLifecycle()
    val unlockedGroups by LiveTvParentalGate.unlockedGroups.collectAsStateWithLifecycle()
    val visibleEpg = remember(uiState.epgPrograms, uiState.channels, parentalSettings, unlockedGroups) {
        if (!parentalSettings.isEnabled) uiState.epgPrograms else {
            val hidden = uiState.channels.asSequence().filter { liveTvGroupIsLocked(it.group, parentalSettings, unlockedGroups) }
                .mapTo(hashSetOf()) { it.id }
            uiState.epgPrograms.filterKeys { it !in hidden }
        }
    }
    val reminders by LiveTvParentalAndRemindersRepository.reminders.collectAsStateWithLifecycle()
    val recordings by LiveTvRecorder.recordings.collectAsStateWithLifecycle()
    val seriesRules by LiveTvRecorder.seriesRules.collectAsStateWithLifecycle()
    val recordedKeys = remember(recordings) { recordings.filter { it.isInProgress || it.isPlayable }.mapTo(hashSetOf()) { it.id } }
    val multiview by LiveTvMultiviewRepository.state.collectAsStateWithLifecycle()
    // Display-name overrides must never change the group used for parental checks.
    var pendingLockedChannel by remember { mutableStateOf<LiveTvChannel?>(null) }
    var pendingLockedGroup by remember { mutableStateOf("") }
    var pendingLockedAction by remember { mutableStateOf<((LiveTvChannel) -> Unit)?>(null) }
    var pendingLockedProfile by remember { mutableStateOf<Int?>(null) }
    val playUnlocked: (LiveTvChannel) -> Unit = { channel ->
        LiveTvRepository.markChannelWatched(channel)
        onChannelClick(channel)
    }
    val gatedChannel: (LiveTvChannel, (LiveTvChannel) -> Unit) -> Unit = { channel, action ->
        val originalGroup = uiState.channels.firstOrNull { it.id == channel.id }?.group ?: channel.group
        if (liveTvGroupIsLocked(originalGroup, parentalSettings, unlockedGroups)) {
            pendingLockedGroup = originalGroup.orEmpty()
            pendingLockedAction = action
            pendingLockedProfile = com.nuvio.app.features.profiles.ProfileRepository.activeProfileId
            pendingLockedChannel = channel
        } else {
            action(channel)
        }
    }
    val playChannel: (LiveTvChannel) -> Unit = { channel -> gatedChannel(channel, playUnlocked) }
    val openChannelDetails: (LiveTvChannel) -> Unit = { channel ->
        gatedChannel(channel) { guideChannelId = it.id }
    }
    val addToMultiview: ((LiveTvChannel) -> Unit)? = onAddToMultiview?.let { add ->
        { channel -> gatedChannel(channel, add) }
    }

    pendingLockedChannel?.let { locked ->
        LiveTvPinDialog(
            groupName = pendingLockedGroup,
            settings = parentalSettings,
            onUnlocked = {
                val action = pendingLockedAction
                val owner = pendingLockedProfile
                pendingLockedChannel = null
                pendingLockedAction = null
                pendingLockedProfile = null
                val state = LiveTvRepository.uiState.value
                val rules = state.visibilityRules()
                val group = state.customGroups.firstOrNull { it.id == customGroupId }
                val allowed = if (group == null) liveTvChannelVisibility(state.channels, rules).visible
                    else liveTvCustomGroupChannels(group, state.channels, rules)
                val current = allowed.firstOrNull { it.id == locked.id }
                val settings = LiveTvParentalAndRemindersRepository.parentalSettings.value
                val unlocked = LiveTvParentalGate.unlockedGroups.value
                if (owner == com.nuvio.app.features.profiles.ProfileRepository.activeProfileId && current != null &&
                    !liveTvGroupIsLocked(current.group, settings, unlocked)) action?.invoke(current)
            },
            onDismiss = { pendingLockedChannel = null; pendingLockedAction = null; pendingLockedProfile = null },
        )
    }

    // Guide ------------------------------------------------------------------------------------
    val guideChannels = remember(visibleChannels, uiState.favoriteChannelIds, activeCustomGroup, filterMode) {
        if (activeCustomGroup != null || filterMode == LiveTvChannelFilterMode.Recents) visibleChannels
        else visibleChannels.sortedByDescending { it.id in uiState.favoriteChannelIds }
    }
    val guideListingBounds = remember(guideChannels, uiState.epgPrograms) {
        var first = Long.MAX_VALUE
        var last = Long.MIN_VALUE
        guideChannels.forEach { channel ->
            uiState.epgPrograms[channel.id].orEmpty().forEach { listing ->
                first = minOf(first, listing.startMillis)
                last = maxOf(last, listing.endMillis)
            }
        }
        first to last
    }
    val earliestArchiveTime = remember(guideChannels, epgNowMillis) {
        guideChannels.minOfOrNull { liveTvGuideEarliestArchive(it, epgNowMillis) ?: Long.MAX_VALUE } ?: Long.MAX_VALUE
    }
    val earliestGuideTime = minOf(guideListingBounds.first, earliestArchiveTime)
    LaunchedEffect(section, epgNowMillis) {
        if (section == LiveTvSection.Guide && guideAnchor == null) guideAnchor = liveTvGuideWindowStart(epgNowMillis)
    }
    LaunchedEffect(section, guideAnchor, guideJump, guideChannels.isNotEmpty()) {
        if (section != LiveTvSection.Guide || guideChannels.isEmpty() || guideAnchor == null) return@LaunchedEffect
        withTimeoutOrNull(3_000L) {
            snapshotFlow { guideScrollState.maxValue }.first { it in 1 until Int.MAX_VALUE }
        }
        val minutesBeforeNow = if (epgNowMillis in guideWindowStart until guideWindowStart + 2 * LIVE_TV_GUIDE_SLOT_MILLIS) {
            ((epgNowMillis - guideWindowStart) / 60_000L - 15L).coerceAtLeast(0L)
        } else 0L
        val target = with(guideDensity) { (LiveTvGuideDpPerMinute * minutesBeforeNow.toFloat()).roundToPx() }
        guideScrollState.scrollTo(target)
    }

    // Sports -----------------------------------------------------------------------------------
    ScreenActivityEffect(section) { active ->
        if (!active || section != LiveTvSection.Sports) return@ScreenActivityEffect
        while (true) {
            LiveTvSportsRepository.refreshIfStale()
            LiveTvSportsAddonRepository.refreshIfStale()
            delay(30_000L)
        }
    }
    val sportsSettings by LiveTvSportsRepository.settings.collectAsStateWithLifecycle()
    val scoreDelay = remember(profileState.activeProfile?.profileIndex) { LiveTvSportsScoreDelay() }
    val rawSportsEvents = sportsState.detailedEvents
    val delayedSportsEvents by produceState(emptyList<SportsEvent>(), rawSportsEvents, sportsSettings.scoreDelaySeconds, scoreDelay) {
        do {
            val nowMillis = Clock.System.now().toEpochMilliseconds()
            value = scoreDelay.apply(rawSportsEvents, sportsSettings.scoreDelaySeconds.coerceIn(0, 300) * 1000L, nowMillis)
            val due = scoreDelay.nextChangeAt.value ?: break
            delay((due - nowMillis).coerceAtLeast(1))
        } while (true)
    }
    val displayedSports = remember(delayedSportsEvents) {
        delayedSportsEvents.mapNotNull { it.toLegacyEvent() }.sortedWith(liveTvSportsEventOrder)
    }
    val sportsMatches by produceState(
        initialValue = emptyMap<String, List<LiveTvSportsMatcher.Match>>(),
        rawSportsEvents,
        categoryChannels,
        visibleEpg,
        sportsSettings,
        section == LiveTvSection.Sports,
    ) {
        if (section != LiveTvSection.Sports) {
            value = emptyMap()
            return@produceState
        }
        value = LiveTvSportsRepository.matchOffline(
            events = rawSportsEvents,
            channels = categoryChannels,
            guide = visibleEpg,
            now = Clock.System.now().toEpochMilliseconds(),
        )
    }
    val sportsAddonMatches by produceState(
        initialValue = emptyMap<String, List<LiveTvSportsAddonEvent>>(),
        sportsState.events,
        sportsAddonState.events,
        section == LiveTvSection.Sports,
    ) {
        if (section != LiveTvSection.Sports || sportsAddonState.events.isEmpty()) {
            value = emptyMap()
            return@produceState
        }
        value = withContext(Dispatchers.Default) {
            sportsState.events.associate { event ->
                "${event.league.id}:${event.id}" to matchSportsAddonEvents(event, sportsAddonState.events)
            }
        }
    }
    val openSportsAddonEvent: (LiveTvSportsAddonEvent) -> Unit = { addonEvent ->
        onSportsEventClick(
            MetaPreview(
                id = addonEvent.id,
                type = addonEvent.type,
                name = addonEvent.name,
                poster = addonEvent.poster,
                posterShape = if (addonEvent.landscape) PosterShape.Landscape else PosterShape.Poster,
            ),
        )
    }
    val sportsLeagues = remember(displayedSports) {
        displayedSports.map { it.league }.distinctBy { it.id }
    }
    val sportsChipCounts = remember(displayedSports) {
        buildMap {
            put(LIVE_TV_SPORTS_FILTER_ALL, displayedSports.size)
            put(LIVE_TV_SPORTS_FILTER_LIVE, displayedSports.count { it.state == LiveTvSportsState.Live })
            displayedSports.groupingBy { it.league.id }.eachCount().forEach { (id, count) -> put(id, count) }
        }
    }
    val hasLiveSports = displayedSports.any { it.state == LiveTvSportsState.Live }
    val visibleSports = remember(displayedSports, sportsFilter) {
        displayedSports.filter { event ->
            when (sportsFilter) {
                LIVE_TV_SPORTS_FILTER_ALL -> true
                LIVE_TV_SPORTS_FILTER_LIVE -> event.state == LiveTvSportsState.Live
                else -> event.league.id == sportsFilter
            }
        }
    }
    LaunchedEffect(sportsLeagues, hasLiveSports, sportsFilter) {
        val valid = sportsFilter == LIVE_TV_SPORTS_FILTER_ALL ||
            (sportsFilter == LIVE_TV_SPORTS_FILTER_LIVE && hasLiveSports) ||
            sportsLeagues.any { it.id == sportsFilter }
        if (!valid && sportsState.hasLoaded) sportsFilter = LIVE_TV_SPORTS_FILTER_ALL
    }

    // On Demand --------------------------------------------------------------------------------
    val hasVodProvider = uiState.xtreamSettings.isEnabled && uiState.xtreamSettings.isConfigured
    LaunchedEffect(section, vodKind, hasVodProvider) {
        if (section == LiveTvSection.OnDemand && hasVodProvider) LiveTvOnDemandRepository.ensureLoaded(vodKind)
    }
    val vodCatalog = onDemandState.catalog(vodKind)
    val isSectionRefreshing = when (section) {
        LiveTvSection.Channels -> uiState.isLoading
        LiveTvSection.Guide -> uiState.isEpgLoading
        LiveTvSection.Sports -> sportsState.isLoading
        LiveTvSection.OnDemand -> vodCatalog.isLoading
    }
    val sectionRefreshError = when (section) {
        LiveTvSection.Channels -> uiState.errorMessage
        LiveTvSection.Guide -> uiState.epgErrorMessage
        LiveTvSection.Sports -> sportsState.errorMessage
        LiveTvSection.OnDemand -> vodCatalog.errorMessage
    }
    var pendingRefreshSection by remember { mutableStateOf<LiveTvSection?>(null) }
    var sawRefreshLoading by remember { mutableStateOf(false) }
    LaunchedEffect(section) {
        if (pendingRefreshSection != section) pendingRefreshSection = null
    }
    LaunchedEffect(pendingRefreshSection, isSectionRefreshing) {
        if (pendingRefreshSection == null) return@LaunchedEffect
        if (isSectionRefreshing) {
            sawRefreshLoading = true
            return@LaunchedEffect
        }
        if (!sawRefreshLoading) return@LaunchedEffect
        pendingRefreshSection = null
        sawRefreshLoading = false
        val message = when {
            !sectionRefreshError.isNullOrBlank() -> getString(Res.string.live_tv_refresh_failed, sectionRefreshError)
            section == LiveTvSection.Channels -> getString(Res.string.live_tv_refresh_channels_done, uiState.channels.size)
            else -> getString(Res.string.live_tv_refresh_done)
        }
        NuvioToastController.show(message)
    }
    val refreshSpin = remember { Animatable(0f) }
    LaunchedEffect(isSectionRefreshing) {
        if (isSectionRefreshing) {
            refreshSpin.snapTo(0f)
            refreshSpin.animateTo(
                targetValue = 360f,
                animationSpec = infiniteRepeatable(tween(durationMillis = 900, easing = LinearEasing)),
            )
        } else {
            refreshSpin.snapTo(0f)
        }
    }
    val refreshRotation: () -> Float = { refreshSpin.value }
    val vodChipCounts = remember(vodCatalog.catalog.items, searchQuery) {
        val searched = filterLiveTvVodItems(vodCatalog.catalog.items, null, searchQuery)
        searched.groupingBy { it.categoryId.orEmpty() }.eachCount() + (LIVE_TV_VOD_COUNT_ALL to searched.size)
    }
    val visibleVod = remember(vodCatalog.catalog.items, vodCategoryId, searchQuery) {
        filterLiveTvVodItems(vodCatalog.catalog.items, vodCategoryId, searchQuery)
    }

    LaunchedEffect(scrollToTopRequests) {
        scrollToTopRequests.collect {
            listState.animateScrollToItem(0)
        }
    }

    LaunchedEffect(searchQuery, filterMode, selectedCategoryName, customGroupId, section, vodKind, vodCategoryId, sportsFilter) {
        listState.scrollToItem(0)
    }

    LaunchedEffect(categoryOptions, filterMode, selectedCategoryName) {
        if (filterMode == LiveTvChannelFilterMode.Category && selectedCategoryName != null) {
            val selectedStillExists = categoryOptions.any { option ->
                option.mode == LiveTvChannelFilterMode.Category && option.categoryName == selectedCategoryName
            }
            if (!selectedStillExists) {
                filterMode = LiveTvChannelFilterMode.All
                selectedCategoryName = null
            }
        }
    }

    val tokens = MaterialTheme.nuvio
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val screenBackground = if (LocalDynamicArtworkBackgroundActive.current) {
        Color.Transparent
    } else {
        tokens.colors.background
    }
    val listTopPadding = statusBarTop + nuvioPlatformExtraTopPadding

    val density = LocalDensity.current
    val controlsTopPadding by remember(listTopPadding) {
        derivedStateOf {
            val offset = listState.layoutInfo.visibleItemsInfo
                .firstOrNull { it.key == ChannelControlsKey }
                ?.offset
                ?: return@derivedStateOf listTopPadding
            (listTopPadding - with(density) { offset.toDp() }).coerceIn(0.dp, listTopPadding)
        }
    }

    val showChannelControls = !(uiState.isLoading && uiState.channels.isEmpty()) &&
        uiState.hasPlaylist &&
        !(!uiState.errorMessage.isNullOrBlank() && uiState.channels.isEmpty()) &&
        uiState.channels.isNotEmpty()

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
    val gridColumns = ((maxWidth - LiveTvScreenHorizontalPadding * 2) / LiveTvGridMinCellWidth)
        .toInt()
        .coerceIn(3, 8)
    val vodColumns = ((maxWidth - LiveTvScreenHorizontalPadding * 2) / LiveTvVodMinCellWidth)
        .toInt()
        .coerceIn(3, 8)
    val searchAvailable = when (section) {
        LiveTvSection.Channels, LiveTvSection.Guide -> showChannelControls
        LiveTvSection.OnDemand -> hasVodProvider
        LiveTvSection.Sports -> false
    }
        NuvioScreen(
            modifier = Modifier.fillMaxSize(),
            horizontalPadding = LiveTvScreenHorizontalPadding,
            topPadding = 0.dp,
            listState = listState,
            autoHidesNativeTabBar = true,
        ) {
            stickyHeader(key = ChannelControlsKey) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .nuvioScreenSideBleed()
                        .appBackgroundCover(screenBackground)
                        .liveTvBlockPointerPassThrough()
                        .padding(horizontal = LiveTvScreenHorizontalPadding)
                        .padding(top = listTopPadding),
                ) {
                    NuvioScreenHeader(
                        title = stringResource(Res.string.live_tv_title),
                        includeStatusBarPadding = false,
                        actions = {
                            if (searchAvailable) {
                                NuvioIconActionButton(
                                    icon = if (isSearchVisible) Icons.Rounded.Close else Icons.Rounded.Search,
                                    contentDescription = stringResource(Res.string.live_tv_action_search),
                                    onClick = {
                                        if (isSearchVisible) searchQuery = ""
                                        isSearchVisible = !isSearchVisible
                                    },
                                )
                            }
                            if (showChannelControls && section == LiveTvSection.Channels) {
                                NuvioIconActionButton(
                                    icon = if (uiState.isChannelGridEnabled) {
                                        Icons.AutoMirrored.Rounded.ViewList
                                    } else {
                                        Icons.Rounded.GridView
                                    },
                                    contentDescription = stringResource(
                                        if (uiState.isChannelGridEnabled) {
                                            Res.string.live_tv_action_list_view
                                        } else {
                                            Res.string.live_tv_action_grid_view
                                        },
                                    ),
                                    onClick = {
                                        LiveTvRepository.setChannelGridEnabled(!uiState.isChannelGridEnabled)
                                    },
                                )
                            }
                            if (uiState.hasPlaylist) {
                                NuvioIconActionButton(
                                    icon = Icons.Rounded.Refresh,
                                    contentDescription = stringResource(Res.string.action_retry),
                                    modifier = Modifier.graphicsLayer { rotationZ = refreshRotation() },
                                    onClick = {
                                        if (isSectionRefreshing) return@NuvioIconActionButton
                                        pendingRefreshSection = section
                                        sawRefreshLoading = false
                                        when (section) {
                                            LiveTvSection.Channels -> LiveTvRepository.refresh()
                                            LiveTvSection.Guide -> LiveTvRepository.reloadEpg()
                                            LiveTvSection.Sports -> {
                                                LiveTvSportsRepository.refresh()
                                                LiveTvSportsAddonRepository.refresh()
                                            }
                                            LiveTvSection.OnDemand -> LiveTvOnDemandRepository.refresh(vodKind)
                                        }
                                    },
                                )
                            }
                            val openGrid = onOpenMultiview?.takeIf { multiview.tiles.size >= 2 }
                            val openSportsHub = onOpenSports?.takeIf { section == LiveTvSection.Sports }
                            if (openGrid != null || onOpenRecordings != null || openSportsHub != null) {
                                LiveTvMoreActions(
                                    onOpenMultiview = openGrid,
                                    onOpenRecordings = onOpenRecordings,
                                    onOpenSports = openSportsHub,
                                )
                            }
                        },
                    )
                    if (uiState.hasPlaylist) {
                        LiveTvSectionTabs(
                            selected = section,
                            onSelected = { selected ->
                                if (selected != section) {
                                    searchQuery = ""
                                    isSearchVisible = false
                                    section = selected
                                }
                            },
                            onOpenRecordings = onOpenRecordings,
                            hasActiveRecording = recordings.any { it.isInProgress },
                        )
                    }
                    if (showChannelControls &&
                        (section == LiveTvSection.Channels || section == LiveTvSection.Guide)
                    ) {
                        LiveTvChannelControls(
                            searchVisible = isSearchVisible,
                            searchQuery = searchQuery,
                            onSearchQueryChange = { searchQuery = it },
                            filterMode = filterMode,
                            selectedCategoryName = selectedCategoryName,
                            allLabel = allChannelsLabel,
                            favoritesLabel = favoritesLabel,
                            showRecents = hasRecents,
                            showFavorites = hasFavorites,
                            categories = categoryChips,
                            counts = channelChipCounts,
                            customGroups = uiState.customGroups,
                            selectedCustomGroup = activeCustomGroup?.id,
                            onManageCustomGroups = { customGroupsOpen = true },
                            onCustomGroupSelected = { group ->
                                customGroupId = group
                                filterMode = LiveTvChannelFilterMode.All
                                selectedCategoryName = null
                            },
                            onAllSelected = {
                                customGroupId = null
                                filterMode = LiveTvChannelFilterMode.All
                                selectedCategoryName = null
                            },
                            onRecentsSelected = {
                                customGroupId = null
                                filterMode = LiveTvChannelFilterMode.Recents
                                selectedCategoryName = null
                            },
                            onClearRecents = LiveTvRepository::clearRecentChannels,
                            onFavoritesSelected = {
                                customGroupId = null
                                filterMode = LiveTvChannelFilterMode.Favorites
                                selectedCategoryName = null
                            },
                            onGroupSelected = { category ->
                                customGroupId = null
                                filterMode = LiveTvChannelFilterMode.Category
                                selectedCategoryName = category
                            },
                        )
                    }
                    if (section == LiveTvSection.Guide && guideChannels.isNotEmpty()) {
                        val zone = TimeZone.currentSystemDefault()
                        val start = Instant.fromEpochMilliseconds(guideWindowStart).toLocalDateTime(zone)
                        val endMillis = guideWindowStart + LIVE_TV_GUIDE_WINDOW_MILLIS
                        val end = Instant.fromEpochMilliseconds(endMillis).toLocalDateTime(zone)
                        val endLabel = if (start.date == end.date) formatLiveTvEpgTime(endMillis)
                            else "${end.date} ${formatLiveTvEpgTime(endMillis)}"
                        LiveTvGuideNavigation(
                            range = stringResource(Res.string.live_tv_guide_range, start.date.toString(), formatLiveTvEpgTime(guideWindowStart), endLabel),
                            canGoEarlier = guideWindowStart > earliestGuideTime,
                            canGoLater = endMillis < maxOf(epgNowMillis, guideListingBounds.second),
                            onEarlier = { guideAnchor = guideWindowStart - LIVE_TV_GUIDE_WINDOW_MILLIS },
                            onLater = { guideAnchor = endMillis },
                            onNow = { guideAnchor = liveTvGuideWindowStart(epgNowMillis); guideJump++ },
                        )
                        if (uiState.isEpgLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
                        LiveTvGuideTimeRuler(
                            scrollState = guideScrollState,
                            windowStart = guideWindowStart,
                            nowMillis = epgNowMillis,
                        )
                    }
                    if (section == LiveTvSection.Sports && sportsState.events.isNotEmpty()) {
                        LiveTvSportsControls(
                            allLabel = allChannelsLabel,
                            liveLabel = stringResource(Res.string.live_tv_sports_filter_live),
                            leagues = sportsLeagues,
                            hasLive = hasLiveSports,
                            selectedFilter = sportsFilter,
                            counts = sportsChipCounts,
                            onFilterSelected = { sportsFilter = it },
                        )
                    }
                    if (section == LiveTvSection.OnDemand && hasVodProvider) {
                        AnimatedVisibility(visible = isSearchVisible) {
                            LiveTvSearchField(
                                query = searchQuery,
                                onQueryChange = { searchQuery = it },
                                placeholder = stringResource(Res.string.live_tv_on_demand_search_placeholder),
                                modifier = Modifier.padding(bottom = 8.dp),
                            )
                        }
                        LiveTvOnDemandControls(
                            kind = vodKind,
                            moviesLabel = stringResource(Res.string.live_tv_on_demand_movies),
                            seriesLabel = stringResource(Res.string.live_tv_on_demand_series),
                            allLabel = allChannelsLabel,
                            categories = vodCatalog.catalog.categories,
                            selectedCategoryId = vodCategoryId,
                            counts = vodChipCounts,
                            onKindSelected = { kind ->
                                if (kind != vodKind) {
                                    vodKind = kind
                                    vodCategoryId = null
                                }
                            },
                            onCategorySelected = { vodCategoryId = it },
                        )
                    }
                }
            }

            if (uiState.hasPlaylist && section == LiveTvSection.Guide && uiState.channels.isNotEmpty()) {
                uiState.epgErrorMessage?.let { error ->
                    item(key = "guide:load-error") {
                        Column {
                            HomeEmptyStateCard(title = stringResource(Res.string.live_tv_guide_load_failed), message = error)
                            TextButton(onClick = LiveTvRepository::reloadEpg) { Text(stringResource(Res.string.action_retry)) }
                        }
                    }
                }
                when {
                    guideChannels.isNotEmpty() -> liveTvGuideRows(
                        channels = guideChannels,
                        epgPrograms = visibleEpg,
                        scrollState = guideScrollState,
                        windowStart = guideWindowStart,
                        nowMillis = epgNowMillis,
                        onChannelClick = playChannel,
                        onChannelDetails = openChannelDetails,
                        onArchiveClick = { channel, programme ->
                            val now = Clock.System.now().toEpochMilliseconds()
                            buildLiveTvCatchupUrl(channel, programme, now)?.let { archiveUrl ->
                                gatedChannel(channel) { approved -> onCatchupClick(approved, programme, archiveUrl) }
                            }
                        },
                        recordingIds = recordedKeys,
                        onProgramDetails = { channel, program -> programmeDetails = channel.id to program },
                        onProgramClick = { channel, program ->
                            // A finished programme replays from the provider's archive
                            // when the playlist offers one; without an archive there
                            // is nothing to play, so fall through to the channel
                            // details as before.
                            val catchupUrl = if (program.isAiringAt(epgNowMillis)) {
                                null
                            } else {
                                runCatching {
                                    buildLiveTvCatchupUrl(channel, program, epgNowMillis)
                                }.getOrNull()
                            }
                            when {
                                program.isAiringAt(epgNowMillis) -> playChannel(channel)
                                catchupUrl != null -> gatedChannel(channel) { approved ->
                                    onCatchupClick(approved, program, catchupUrl)
                                }
                                else -> programmeDetails = channel.id to program
                            }
                        },
                    )

                    uiState.isEpgLoading -> liveTvLoadingItem()

                    else -> item {
                        HomeEmptyStateCard(
                            title = stringResource(
                                if (visibleChannels.isEmpty()) Res.string.live_tv_no_matching_channels_title else Res.string.live_tv_guide_empty_title,
                            ),
                            message = stringResource(
                                if (visibleChannels.isEmpty()) Res.string.live_tv_no_matching_channels_message else Res.string.live_tv_guide_empty_message,
                            ),
                        )
                    }
                }
            } else if (uiState.hasPlaylist && section == LiveTvSection.Sports) {
                when {
                    sportsState.events.isEmpty() && (sportsState.isLoading || !sportsState.hasLoaded) -> liveTvLoadingItem()

                    sportsState.events.isEmpty() && sportsState.errorMessage != null -> item {
                        HomeEmptyStateCard(
                            title = stringResource(Res.string.live_tv_sports_load_failed),
                            message = sportsState.errorMessage.orEmpty(),
                            actionLabel = stringResource(Res.string.action_retry),
                            onActionClick = LiveTvSportsRepository::refresh,
                        )
                    }

                    visibleSports.isEmpty() -> item {
                        HomeEmptyStateCard(
                            title = stringResource(Res.string.live_tv_sports_empty_title),
                            message = stringResource(Res.string.live_tv_sports_empty_message),
                        )
                    }

                    else -> liveTvSportsList(
                        events = visibleSports,
                        matchedChannels = sportsMatches,
                        matchedAddonEvents = sportsAddonMatches,
                        nowMillis = epgNowMillis,
                        hideScores = sportsSettings.hideScores,
                        onChannelClick = playChannel,
                        onAddonEventClick = openSportsAddonEvent,
                    )
                }
            } else if (uiState.hasPlaylist && section == LiveTvSection.OnDemand) {
                when {
                    !hasVodProvider -> item {
                        HomeEmptyStateCard(
                            title = stringResource(Res.string.live_tv_on_demand_unavailable_title),
                            message = stringResource(Res.string.live_tv_on_demand_unavailable_message),
                        )
                    }

                    vodCatalog.catalog.items.isEmpty() && (vodCatalog.isLoading || !vodCatalog.hasLoaded) -> liveTvLoadingItem()

                    vodCatalog.catalog.items.isEmpty() && vodCatalog.errorMessage != null -> item {
                        HomeEmptyStateCard(
                            title = stringResource(Res.string.live_tv_on_demand_load_failed),
                            message = vodCatalog.errorMessage.orEmpty(),
                            actionLabel = stringResource(Res.string.action_retry),
                            onActionClick = { LiveTvOnDemandRepository.refresh(vodKind) },
                        )
                    }

                    visibleVod.isEmpty() -> item {
                        HomeEmptyStateCard(
                            title = stringResource(Res.string.live_tv_on_demand_empty_title),
                            message = stringResource(Res.string.live_tv_on_demand_empty_message),
                        )
                    }

                    else -> liveTvVodGrid(
                        items = visibleVod,
                        columns = vodColumns,
                        gap = LiveTvGridGap,
                        onItemClick = { item ->
                            when (item.kind) {
                                LiveTvVodKind.Movies -> LiveTvOnDemandRepository.moviePlayback(item)?.let(onVodClick)
                                LiveTvVodKind.Series -> seriesSheetItemId = item.id
                            }
                        },
                    )
                }
            } else when {
                uiState.channels.isEmpty() && uiState.addonChannelErrors.isNotEmpty() -> {
                    item {
                        HomeEmptyStateCard(
                            title = stringResource(Res.string.live_tv_load_failed),
                            message = uiState.addonChannelErrors.take(3).joinToString("\n"),
                            actionLabel = stringResource(Res.string.action_retry),
                            onActionClick = LiveTvRepository::refresh,
                        )
                    }
                }
                uiState.isLoading && uiState.channels.isEmpty() -> {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 64.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(
                                color = MaterialTheme.nuvio.colors.accent,
                                strokeWidth = 2.dp,
                            )
                        }
                    }
                }

                !uiState.hasPlaylist -> {
                    item {
                        HomeEmptyStateCard(
                            title = stringResource(Res.string.live_tv_no_playlist_title),
                            message = stringResource(Res.string.live_tv_no_playlist_message),
                        )
                    }
                }

                !uiState.errorMessage.isNullOrBlank() && uiState.channels.isEmpty() -> {
                    item {
                        HomeEmptyStateCard(
                            title = stringResource(Res.string.live_tv_load_failed),
                            message = uiState.errorMessage.orEmpty(),
                            actionLabel = stringResource(Res.string.action_retry),
                            onActionClick = LiveTvRepository::refresh,
                        )
                    }
                }

                uiState.channels.isEmpty() -> {
                    item {
                        HomeEmptyStateCard(
                            title = stringResource(Res.string.live_tv_empty_title),
                            message = stringResource(Res.string.live_tv_empty_message),
                            actionLabel = stringResource(Res.string.action_retry),
                            onActionClick = LiveTvRepository::refresh,
                        )
                    }
                }

                else -> {
                    if (uiState.addonChannelErrors.isNotEmpty() || uiState.vanishedAddonChannelNames.isNotEmpty()) {
                        item(key = "addon-channel-status") {
                            Column(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                uiState.addonChannelErrors.take(3).forEach { error ->
                                    Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                }
                                if (uiState.vanishedAddonChannelNames.isNotEmpty()) {
                                    Text(stringResource(Res.string.live_tv_addon_unavailable_channels,
                                        uiState.vanishedAddonChannelNames.take(3).joinToString(", ")),
                                        style = MaterialTheme.typography.bodySmall)
                                }
                                if (uiState.addonChannelErrors.isNotEmpty()) {
                                    TextButton(onClick = LiveTvRepository::refresh) { Text(stringResource(Res.string.action_retry)) }
                                }
                            }
                        }
                    }
                    if (matchingCategories.isNotEmpty()) {
                        liveTvCategorySearchResults(
                            categories = matchingCategories,
                            showChannelsHeader = visibleChannels.isNotEmpty(),
                            onCategoryClick = { category ->
                                filterMode = LiveTvChannelFilterMode.Category
                                selectedCategoryName = category
                                searchQuery = ""
                                isSearchVisible = false
                            },
                        )
                    }
                    if (visibleChannels.isEmpty()) {
                        if (matchingCategories.isEmpty()) {
                            val hiddenCount = uiState.hiddenChannelIds.size + uiState.hiddenGroupIds.size +
                                uiState.hiddenPlaylistIds.size + uiState.hiddenGroupTags.size
                            item {
                                HomeEmptyStateCard(
                                    title = stringResource(Res.string.live_tv_no_matching_channels_title),
                                    message = stringResource(Res.string.live_tv_no_matching_channels_message),
                                    // A grid that looks empty because the viewer hid things
                                    // needs a way back: hiding without a restore is a trap.
                                    actionLabel = if (hiddenCount > 0) {
                                        stringResource(Res.string.live_tv_show_hidden_channels)
                                    } else {
                                        null
                                    },
                                    onActionClick = if (hiddenCount > 0) {
                                        { LiveTvRepository.showAllHiddenChannels() }
                                    } else {
                                        null
                                    },
                                )
                            }
                        }
                    } else {
                        if (searchQuery.isBlank() && visibleChannels.isNotEmpty()) {
                            val heroChannel = lastWatchedChannel?.let { last ->
                                visibleChannels.firstOrNull { it.id == last.id }
                            } ?: visibleChannels.first()
                            val heroProgram = visibleEpg[heroChannel.id]?.currentProgram(epgNowMillis)
                            item(key = "live-tv-now-next-hero:${heroChannel.id}") {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    LiveTvNowNextHero(
                                        channel = heroChannel,
                                        program = heroProgram,
                                        categoryName = categoryNameForChannel(heroChannel, uncategorizedLabel),
                                        nowMillis = epgNowMillis,
                                        isFavorite = heroChannel.id in uiState.favoriteChannelIds,
                                        onWatch = { playChannel(heroChannel) },
                                        onToggleFavorite = { LiveTvRepository.toggleFavoriteChannel(heroChannel.id) },
                                        onOpenGuide = {
                                            searchQuery = ""
                                            isSearchVisible = false
                                            section = LiveTvSection.Guide
                                        },
                                        onMultiview = if (onOpenMultiview != null && multiview.tiles.size >= 2) {
                                            onOpenMultiview
                                        } else if (addToMultiview != null) {
                                            { addToMultiview(heroChannel) }
                                        } else {
                                            null
                                        },
                                    )
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = stringResource(Res.string.live_tv_section_channels),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = tokens.colors.accent,
                                        )
                                        Text(
                                            text = visibleChannels.size.toString(),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = tokens.colors.textMuted,
                                        )
                                        Spacer(Modifier.weight(1f))
                                        Text(
                                            text = if (uiState.isChannelGridEnabled) {
                                                stringResource(Res.string.live_tv_action_list_view)
                                            } else {
                                                stringResource(Res.string.live_tv_action_grid_view)
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            color = tokens.colors.textSecondary,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(tokens.colors.surface)
                                                .border(NuvioTokens.Border.thin, tokens.colors.borderSubtle, RoundedCornerShape(8.dp))
                                                .clickable {
                                                    LiveTvRepository.setChannelGridEnabled(!uiState.isChannelGridEnabled)
                                                }
                                                .padding(horizontal = 10.dp, vertical = 5.dp),
                                        )
                                    }
                                }
                            }
                        }
                        if (uiState.isChannelGridEnabled) {
                            liveTvChannelGrid(
                                channels = visibleChannels,
                                columns = gridColumns,
                                favoriteChannelIds = uiState.favoriteChannelIds,
                                onFavoriteClick = { channel -> LiveTvRepository.toggleFavoriteChannel(channel.id) },
                                onPlayClick = playChannel,
                                onGuideClick = openChannelDetails,
                                epgPrograms = visibleEpg,
                                nowMillis = epgNowMillis,
                            )
                        } else {
                            liveTvChannelList(
                                channels = visibleChannels,
                                favoriteChannelIds = uiState.favoriteChannelIds,
                                uncategorizedGroupName = uncategorizedLabel,
                                onFavoriteClick = { channel -> LiveTvRepository.toggleFavoriteChannel(channel.id) },
                                onPlayClick = playChannel,
                                epgPrograms = visibleEpg,
                                nowMillis = epgNowMillis,
                                onGuideClick = openChannelDetails,
                            )
                        }
                    }
                }
            }
        }

        if (showChannelControls &&
            section == LiveTvSection.Channels &&
            ((onOpenMultiview != null && multiview.tiles.size >= 2) || addToMultiview != null)
        ) {
            SmallFloatingActionButton(
                onClick = {
                    val openGrid = onOpenMultiview?.takeIf { multiview.tiles.size >= 2 }
                    if (openGrid != null) {
                        openGrid()
                    } else {
                        val fallback = lastWatchedChannel?.let { last ->
                            visibleChannels.firstOrNull { it.id == last.id }
                        } ?: visibleChannels.firstOrNull()
                        if (fallback != null) addToMultiview?.invoke(fallback)
                    }
                },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 20.dp, bottom = 104.dp),
                shape = RoundedCornerShape(14.dp),
                containerColor = tokens.colors.accent,
                contentColor = Color.White,
            ) {
                Icon(
                    imageVector = Icons.Rounded.GridView,
                    contentDescription = stringResource(Res.string.live_tv_multiview_open),
                )
            }
        }

        if (customGroupsOpen) {
            val owner = ProfileRepository.activeProfileId
            val eligible = remember(uiState.channels, visibility, parentalSettings, unlockedGroups) {
                // A copy may bring back a hidden group/tag, but never a hidden playlist or channel.
                val source = liveTvChannelVisibility(uiState.channels, visibility.copy(groupTagFilters = emptySet())).notHidden
                    .filterNot { liveTvGroupIsLocked(it.group, parentalSettings, unlockedGroups) }
                applyChannelDisplayOverrides(source, visibility.overrides, visibility.cleaning)
            }
            LiveTvCustomGroupsDialog(uiState.customGroups, eligible,
                onSave = { id, name, members ->
                    if (ProfileRepository.activeProfileId == owner) {
                        LiveTvRepository.saveCustomGroup(id, name, members)?.let {
                            customGroupId = it
                            filterMode = LiveTvChannelFilterMode.All
                            selectedCategoryName = null
                            searchQuery = ""
                            customGroupsOpen = false
                        }
                    }
                },
                onRemove = { id ->
                    if (ProfileRepository.activeProfileId == owner) {
                        LiveTvRepository.removeCustomGroup(id)
                        if (customGroupId == id) customGroupId = null
                    }
                },
                onMove = { id, direction ->
                    if (ProfileRepository.activeProfileId == owner) LiveTvRepository.moveCustomGroup(id, direction)
                },
                onDismiss = { customGroupsOpen = false },
            )
        }

        val copySource = visibleChannels.firstOrNull { it.id == copyChannelId }
        if (copySource != null) {
            val owner = ProfileRepository.activeProfileId
            fun copyToGroup(action: (LiveTvChannel) -> String?) {
                copyChannelId = null
                if (ProfileRepository.activeProfileId == owner) gatedChannel(copySource) { approved ->
                    action(approved)?.let { groupId ->
                        customGroupId = groupId
                        filterMode = LiveTvChannelFilterMode.All
                        selectedCategoryName = null
                        searchQuery = ""
                    }
                }
            }
            LiveTvCopyChannelDialog(copySource, uiState.customGroups,
                onCopy = { groupId -> copyToGroup { if (LiveTvRepository.addToCustomGroup(groupId, it.id)) groupId else null } },
                onCreate = { name -> copyToGroup { LiveTvRepository.saveCustomGroup(null, name, listOf(it.id)) } },
                onDismiss = { copyChannelId = null },
            )
        }

        programmeDetails?.let { (channelId, selection) ->
            val channel = visibleChannels.firstOrNull { it.id == channelId }
            val program = uiState.epgPrograms[channelId]?.firstOrNull { it.startMillis == selection.startMillis } ?: selection
            val sourceGroup = uiState.channels.firstOrNull { it.id == channelId }?.group
            if (channel != null && !liveTvGroupIsLocked(sourceGroup, parentalSettings, unlockedGroups)) {
                val isAiring = program.isAiringAt(epgNowMillis)
                val archive = if (isAiring) null else runCatching { buildLiveTvCatchupUrl(channel, program, epgNowMillis) }.getOrNull()
                val isUpcoming = program.startMillis > epgNowMillis
                val recordable = program.endMillis > epgNowMillis
                val series = seriesRules.firstOrNull { it.channel.key == channelId && it.norm == liveTvSeriesTitle(program.title) }
                LiveTvProgrammeActionsDialog(
                    channel = channel, program = program, isArchive = archive != null,
                    hasRecording = (if (archive == null) liveTvRecordingId(channelId, program.startMillis)
                        else liveTvArchiveRecordingId(channelId, program.startMillis)) in recordedKeys,
                    hasReminder = reminders.any { it.channelId == channelId && it.startMillis == program.startMillis },
                    series = series,
                    onPlay = when {
                        isAiring -> ({ programmeDetails = null; playChannel(channel) })
                        archive != null -> ({ programmeDetails = null; gatedChannel(channel) { onCatchupClick(it, program, archive) } })
                        else -> null
                    },
                    onRecord = when {
                        recordable -> ({ programmeDetails = null; gatedChannel(channel) { LiveTvRecorder.schedule(it, program) } })
                        archive != null -> ({ programmeDetails = null; gatedChannel(channel) { LiveTvRecorder.saveArchive(it, program) } })
                        else -> null
                    },
                    onSaveSeries = { newOnly, keep ->
                        programmeDetails = null
                        gatedChannel(channel) { LiveTvRecorder.scheduleSeries(it, program, newOnly, keep) }
                    },
                    onReminder = if (isUpcoming) ({
                        programmeDetails = null
                        gatedChannel(channel) { LiveTvParentalAndRemindersRepository.toggleReminder(it, program) }
                    }) else null,
                    onDismiss = { programmeDetails = null },
                )
            }
        }

        val assignChannel = uiState.channels.firstOrNull { it.id == epgAssignmentChannelId }
            ?.takeUnless { liveTvGroupIsLocked(it.group, parentalSettings, unlockedGroups) }
        if (assignChannel != null) {
            val owner = ProfileRepository.activeProfileId
            LiveTvEpgAssignmentDialog(
                channel = assignChannel,
                choices = uiState.epgChoices,
                currentId = uiState.displayOverrides.channelEpgAssignments[assignChannel.id],
                loading = uiState.isEpgLoading,
                onReload = { LiveTvRepository.refreshEpg(force = true, includeChoices = true) },
                onSelect = { choice ->
                    if (owner == ProfileRepository.activeProfileId) {
                        LiveTvRepository.setChannelEpgAssignment(assignChannel.id, choice)
                        epgAssignmentChannelId = null
                        guideChannelId = assignChannel.id
                    }
                },
                onDismiss = { epgAssignmentChannelId = null; guideChannelId = assignChannel.id },
            )
        }

        val guideChannel = guideChannelId?.let { channelId -> uiState.channels.firstOrNull { it.id == channelId } }
            ?.takeUnless { liveTvGroupIsLocked(it.group, parentalSettings, unlockedGroups) }
        if (guideChannel != null) {
            LiveTvEpgGuideSheet(
                channel = guideChannel.copy(logoUrl = uiState.displayOverrides.channelLogos[guideChannel.id] ?: guideChannel.logoUrl),
                programs = uiState.epgPrograms[guideChannel.id].orEmpty(),
                nowMillis = epgNowMillis,
                onPlayClick = {
                    guideChannelId = null
                    playChannel(guideChannel)
                },
                onDismiss = { guideChannelId = null },
                reminderKeys = reminders.map { it.key }.toSet(),
                onToggleReminder = { program ->
                    LiveTvParentalAndRemindersRepository.toggleReminder(guideChannel, program)
                },
                recordedKeys = recordedKeys,
                onProgrammeDetails = { program ->
                    guideChannelId = null
                    programmeDetails = guideChannel.id to program
                },
                onRecord = { program ->
                    gatedChannel(guideChannel) { channel -> LiveTvRecorder.schedule(channel, program) }
                },
                onHideChannel = {
                    guideChannelId = null
                    LiveTvRepository.setChannelHidden(guideChannel.id, hidden = true)
                },
                onHideGroup = { group ->
                    guideChannelId = null
                    LiveTvRepository.setGroupHidden(group, hidden = true)
                },
                // Rename and renumber keep the sheet open: the viewer is editing the
                // channel they are looking at, and closing it would lose their place.
                onRenameChannel = { name ->
                    LiveTvRepository.setChannelNameOverride(guideChannel.id, name)
                },
                onRenumberChannel = { number ->
                    LiveTvRepository.setChannelNumberOverride(guideChannel.id, number)
                },
                onAssignEpg = {
                    epgAssignmentChannelId = guideChannel.id
                    guideChannelId = null
                    if (uiState.epgChoices.isEmpty()) LiveTvRepository.refreshEpg(force = false, includeChoices = true)
                },
                onLogo = { logo -> LiveTvRepository.setChannelLogoOverride(guideChannel.id, logo) },
                onAddToMultiview = addToMultiview?.let { add -> {
                    guideChannelId = null
                    add(guideChannel)
                } },
                onCopyToGroup = {
                    guideChannelId = null
                    copyChannelId = guideChannel.id
                },
                onRenameGroup = { name ->
                    LiveTvRepository.setGroupNameOverride(
                        LiveTvGroupTags.groupIdOf(guideChannel),
                        name,
                    )
                },
            )
        }

        val seriesSheetItem = seriesSheetItemId?.let { id ->
            onDemandState.series.catalog.items.firstOrNull { it.id == id }
        }
        if (seriesSheetItem != null) {
            LiveTvSeriesSheet(
                series = seriesSheetItem,
                onEpisodeClick = { episode ->
                    onVodClick(LiveTvOnDemandRepository.episodePlayback(seriesSheetItem, episode))
                },
                onDismiss = { seriesSheetItemId = null },
            )
        }
    }
}

private fun LazyListScope.liveTvLoadingItem() {
    item(key = "live-tv-loading") {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 64.dp),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(
                color = MaterialTheme.nuvio.colors.accent,
                strokeWidth = 2.dp,
            )
        }
    }
}

private const val ChannelControlsKey = "channel-controls"

private fun Modifier.liveTvBlockPointerPassThrough(): Modifier =
    pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                awaitPointerEvent()
            }
        }
    }

private val LiveTvScreenHorizontalPadding = 16.dp
private val LiveTvGridMinCellWidth = 108.dp
private val LiveTvGridGap = 10.dp

private fun LazyListScope.liveTvChannelGrid(
    channels: List<LiveTvChannel>,
    columns: Int,
    favoriteChannelIds: Set<String>,
    onFavoriteClick: (LiveTvChannel) -> Unit,
    onPlayClick: (LiveTvChannel) -> Unit,
    onGuideClick: (LiveTvChannel) -> Unit,
    epgPrograms: Map<String, List<LiveTvEpgProgram>>,
    nowMillis: Long,
) {
    val rows = channels.chunked(columns)
    items(
        count = rows.size,
        key = { index -> "channel-grid:$columns:${rows[index].first().id}" },
    ) { index ->
        val row = rows[index]
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(LiveTvGridGap),
        ) {
            row.forEach { channel ->
                LiveTvChannelGridCell(
                    channel = channel,
                    isFavorite = channel.id in favoriteChannelIds,
                    // The full title the guide shows: the show plus its sub-title
                    // ("College Football : Texas at LSU"), with LIVE/NEW stripped out.
                    currentProgramTitle = epgPrograms[channel.id]
                        ?.firstOrNull { it.isAiringAt(nowMillis) }
                        ?.let(::liveTvProgramDisplayTitle),
                    onFavoriteClick = { onFavoriteClick(channel) },
                    onPlayClick = { onPlayClick(channel) },
                    onGuideClick = { onGuideClick(channel) },
                    modifier = Modifier.weight(1f),
                )
            }
            repeat(columns - row.size) {
                Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LiveTvChannelGridCell(
    channel: LiveTvChannel,
    isFavorite: Boolean,
    currentProgramTitle: String?,
    onFavoriteClick: () -> Unit,
    onPlayClick: () -> Unit,
    onGuideClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = MaterialTheme.nuvio
    val quality = remember(channel.name) { liveTvQualityBadge(channel.name) }
    val shape = RoundedCornerShape(14.dp)
    Surface(
        modifier = modifier
            .clip(shape)
            .border(NuvioTokens.Border.thin, tokens.colors.borderSubtle, shape)
            .combinedClickable(onClick = onPlayClick, onLongClick = onGuideClick),
        color = tokens.colors.surface,
        shape = shape,
    ) {
        Column(
            modifier = Modifier.padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box {
                LiveTvMonogramLogo(
                    channel = channel,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 10f),
                    shape = RoundedCornerShape(9.dp),
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .clickable(onClick = onFavoriteClick),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                        tint = if (isFavorite) tokens.colors.warning else Color.White,
                    )
                }
                if (quality != null) {
                    Text(
                        text = quality,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(4.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color.Black.copy(alpha = 0.65f))
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (channel.channelNumber != null) {
                    Text(
                        text = channel.channelNumber.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.colors.textMuted,
                        maxLines = 1,
                    )
                }
                Text(
                    text = channel.name,
                    style = MaterialTheme.typography.labelLarge,
                    color = tokens.colors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                text = currentProgramTitle ?: channel.group.orEmpty(),
                style = MaterialTheme.typography.labelSmall,
                color = tokens.colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun LiveTvMoreActions(
    onOpenMultiview: (() -> Unit)?,
    onOpenRecordings: (() -> Unit)?,
    onOpenSports: (() -> Unit)?,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        NuvioIconActionButton(
            icon = Icons.Rounded.MoreVert,
            contentDescription = stringResource(Res.string.live_tv_more_actions),
            onClick = { expanded = true },
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            onOpenRecordings?.let { open ->
                DropdownMenuItem(text = { Text(stringResource(Res.string.live_tv_recordings_title)) },
                    onClick = { expanded = false; open() })
            }
            onOpenMultiview?.let { open ->
                DropdownMenuItem(text = { Text(stringResource(Res.string.live_tv_multiview_open)) },
                    onClick = { expanded = false; open() })
            }
            onOpenSports?.let { open ->
                DropdownMenuItem(text = { Text(stringResource(Res.string.live_tv_open_sports_hub)) },
                    onClick = { expanded = false; open() })
            }
        }
    }
}

@Composable
private fun LiveTvSectionTabs(
    selected: LiveTvSection,
    onSelected: (LiveTvSection) -> Unit,
    onOpenRecordings: (() -> Unit)? = null,
    hasActiveRecording: Boolean = false,
) {
    val tokens = MaterialTheme.nuvio
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(top = 4.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LiveTvSection.entries.forEach { item ->
            val isSelected = item == selected
            val icon = when (item) {
                LiveTvSection.Channels -> Icons.Rounded.LiveTv
                LiveTvSection.Guide -> Icons.AutoMirrored.Rounded.ViewList
                LiveTvSection.Sports -> Icons.Rounded.SportsSoccer
                LiveTvSection.OnDemand -> Icons.Rounded.PlayCircleOutline
            }
            Row(
                modifier = Modifier
                    .clip(shape)
                    .background(if (isSelected) tokens.colors.accent else Color.Transparent)
                    .border(
                        width = NuvioTokens.Border.thin,
                        color = if (isSelected) tokens.colors.accent else tokens.colors.borderSubtle,
                        shape = shape,
                    )
                    .testTag("live-tv-section:${item.name.lowercase()}")
                    .clickable { onSelected(item) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = if (isSelected) Color.White else tokens.colors.accent,
                )
                Text(
                    text = stringResource(item.label),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (isSelected) Color.White else tokens.colors.textSecondary,
                    maxLines = 1,
                )
            }
        }
        if (onOpenRecordings != null) {
            Box(
                modifier = Modifier
                    .clip(shape)
                    .border(NuvioTokens.Border.thin, tokens.colors.borderSubtle, shape)
                    .testTag("live-tv-section:recordings")
                    .clickable(onClick = onOpenRecordings)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.FiberManualRecord,
                    contentDescription = "Open ${stringResource(Res.string.live_tv_recordings_title)}",
                    modifier = Modifier.size(16.dp),
                    tint = if (hasActiveRecording) Color(0xFFE53935) else tokens.colors.accent,
                )
            }
        }
    }
}

@Composable
private fun LiveTvChannelControls(
    searchVisible: Boolean,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    filterMode: LiveTvChannelFilterMode,
    selectedCategoryName: String?,
    allLabel: String,
    favoritesLabel: String,
    showRecents: Boolean,
    showFavorites: Boolean,
    categories: List<String>,
    counts: LiveTvChannelChipCounts,
    customGroups: List<LiveTvCustomGroup>,
    selectedCustomGroup: String?,
    onCustomGroupSelected: (String) -> Unit,
    onManageCustomGroups: () -> Unit,
    onAllSelected: () -> Unit,
    onRecentsSelected: () -> Unit,
    onClearRecents: () -> Unit,
    onFavoritesSelected: () -> Unit,
    onGroupSelected: (String) -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.listGap),
    ) {
        AnimatedVisibility(visible = searchVisible) {
            LiveTvSearchField(
                query = searchQuery,
                onQueryChange = onSearchQueryChange,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LiveTvPanelFilterChip(
                    label = allLabel,
                    selected = filterMode == LiveTvChannelFilterMode.All && selectedCustomGroup == null,
                    onClick = onAllSelected,
                    count = counts.all,
                )
                if (showRecents) {
                    LiveTvPanelFilterChip(
                        label = stringResource(Res.string.live_tv_filter_recents),
                        selected = filterMode == LiveTvChannelFilterMode.Recents,
                        onClick = onRecentsSelected,
                        count = counts.recents,
                    )
                    if (filterMode == LiveTvChannelFilterMode.Recents) {
                        LiveTvPanelFilterChip(
                            label = stringResource(Res.string.live_tv_action_clear_recents),
                            selected = false,
                            onClick = onClearRecents,
                        )
                    }
                }
                if (showFavorites) {
                    LiveTvPanelFilterChip(
                        label = favoritesLabel,
                        selected = filterMode == LiveTvChannelFilterMode.Favorites,
                        onClick = onFavoritesSelected,
                        count = counts.favorites,
                    )
                }
                categories.forEach { category ->
                    LiveTvPanelFilterChip(
                        label = category,
                        selected = filterMode == LiveTvChannelFilterMode.Category &&
                            selectedCustomGroup == null &&
                            selectedCategoryName.equals(category, ignoreCase = true),
                        onClick = { onGroupSelected(category) },
                        count = counts.categories[category.lowercase()] ?: 0,
                        modifier = Modifier.testTag("live-tv-category:${category.lowercase()}"),
                    )
                }
                customGroups.forEach { group ->
                    LiveTvPanelFilterChip(label = group.name, selected = selectedCustomGroup == group.id,
                        onClick = { onCustomGroupSelected(group.id) })
                }
                LiveTvPanelFilterChip(label = stringResource(Res.string.live_tv_custom_groups), selected = false,
                    onClick = onManageCustomGroups)
                if (categories.isNotEmpty()) {
                    val selected = selectedCategoryName.takeIf { filterMode == LiveTvChannelFilterMode.Category }
                    val title = stringResource(Res.string.live_tv_categories)
                    LiveTvCategoryPanelChip(
                        label = selected ?: title,
                        selectedGroup = selected,
                        favoritesOnly = filterMode == LiveTvChannelFilterMode.Favorites,
                        allSelected = filterMode == LiveTvChannelFilterMode.All && selectedCustomGroup == null,
                        showFavorites = showFavorites,
                        groups = categories.distinct(),
                        categoryTitle = title,
                        allLabel = allLabel,
                        favoritesLabel = favoritesLabel,
                        onAllSelected = onAllSelected,
                        onFavoritesSelected = onFavoritesSelected,
                        onGroupSelected = onGroupSelected,
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveTvSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = stringResource(Res.string.live_tv_search_placeholder),
) {
    Box(modifier = modifier.fillMaxWidth()) {
        NuvioInputField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = placeholder,
            trailingContent = {
                if (query.isBlank()) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = MaterialTheme.nuvio.colors.textMuted,
                    )
                } else {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = null,
                            tint = MaterialTheme.nuvio.colors.textMuted,
                        )
                    }
                }
            },
        )
    }
}

@Composable
private fun LiveTvFilterRow(
    filterMode: LiveTvChannelFilterMode,
    selectedCategoryName: String?,
    allChannelsLabel: String,
    favoritesLabel: String,
    chooseCategoryLabel: String,
    categoryOptions: List<LiveTvCategoryFilterOption>,
    onAllChannelsClick: () -> Unit,
    onFavoritesClick: () -> Unit,
    onCategoryOptionClick: (LiveTvCategoryFilterOption) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LiveTvFilterChip(
            label = allChannelsLabel,
            selected = filterMode == LiveTvChannelFilterMode.All,
            onClick = onAllChannelsClick,
        )
        LiveTvFilterChip(
            label = favoritesLabel,
            selected = filterMode == LiveTvChannelFilterMode.Favorites,
            onClick = onFavoritesClick,
        )
        LiveTvCategoryFilterChip(
            selected = filterMode == LiveTvChannelFilterMode.Category,
            label = selectedCategoryName ?: chooseCategoryLabel,
            options = categoryOptions,
            onOptionClick = onCategoryOptionClick,
        )
    }
}

@Composable
private fun LiveTvFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier
            .clip(tokens.shapes.chip)
            .background(if (selected) tokens.colors.overlaySelected else tokens.colors.surface)
            .then(
                if (selected) Modifier else Modifier.border(
                    width = NuvioTokens.Border.thin,
                    color = tokens.colors.borderSubtle,
                    shape = tokens.shapes.chip,
                ),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s6),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) tokens.colors.accent else tokens.colors.textSecondary,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun LiveTvCategoryFilterChip(
    selected: Boolean,
    label: String,
    options: List<LiveTvCategoryFilterOption>,
    onOptionClick: (LiveTvCategoryFilterOption) -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    var expanded by remember { mutableStateOf(false) }
    val shape = tokens.shapes.chip

    Box(modifier = Modifier.wrapContentSize(Alignment.TopStart)) {
        Row(
            modifier = Modifier
                .clip(shape)
                .background(if (selected) tokens.colors.overlaySelected else tokens.colors.surface)
                .border(
                    width = if (selected) 0.dp else NuvioTokens.Border.thin,
                    color = if (selected) Color.Transparent else tokens.colors.borderSubtle,
                    shape = shape,
                )
                .clickable { expanded = true }
                .padding(horizontal = 16.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s6),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) tokens.colors.accent else tokens.colors.textSecondary,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                modifier = Modifier.size(NuvioTokens.Icon.sm + NuvioTokens.Space.s2),
                tint = if (selected) tokens.colors.accent else tokens.colors.textMuted,
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.widthIn(min = 220.dp),
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = option.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    onClick = {
                        expanded = false
                        onOptionClick(option)
                    },
                )
            }
        }
    }
}

@Composable
private fun LiveTvRecentChannelCard(
    channel: LiveTvChannel,
    categoryName: String,
    onContinueClick: () -> Unit,
    programs: List<LiveTvEpgProgram> = emptyList(),
    nowMillis: Long = 0L,
    onGuideClick: () -> Unit = {},
) {
    val tokens = MaterialTheme.nuvio
    Surface(
        modifier = Modifier.fillMaxWidth(),
        onClick = onContinueClick,
        color = tokens.colors.surface,
        shape = tokens.shapes.card,
        border = BorderStroke(NuvioTokens.Border.thin, tokens.colors.borderSubtle),
    ) {
        Row(
            modifier = Modifier.padding(tokens.spacing.cardPadding),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChannelLogo(
                channel = channel,
                modifier = Modifier.size(58.dp),
                shape = RoundedCornerShape(16.dp),
                iconTint = tokens.colors.accent,
                borderColor = tokens.colors.borderSubtle,
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = stringResource(Res.string.live_tv_last_watched_title),
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = channel.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = tokens.colors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                LiveTvCategoryLine(categoryName = categoryName)
                if (programs.isNotEmpty()) {
                    LiveTvEpgNowNext(
                        programs = programs,
                        nowMillis = nowMillis,
                        onClick = onGuideClick,
                    )
                }
            }

            Surface(
                color = tokens.colors.overlaySelected,
                shape = tokens.shapes.chip,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = tokens.colors.accent,
                    )
                    Text(
                        text = stringResource(Res.string.live_tv_button_continue),
                        style = MaterialTheme.typography.labelLarge,
                        color = tokens.colors.textPrimary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

private fun LazyListScope.liveTvCategorySearchResults(
    categories: List<Pair<String, Int>>,
    showChannelsHeader: Boolean,
    onCategoryClick: (String) -> Unit,
) {
    item(key = "category_results_header") {
        LiveTvSearchResultsHeader(text = stringResource(Res.string.live_tv_categories))
    }
    items(
        items = categories,
        key = { (category, _) -> "category_result:${category.lowercase()}" },
    ) { (category, count) ->
        LiveTvCategoryResultCard(
            categoryName = category,
            channelCount = count,
            onClick = { onCategoryClick(category) },
        )
    }
    if (showChannelsHeader) {
        item(key = "channel_results_header") {
            LiveTvSearchResultsHeader(text = stringResource(Res.string.live_tv_section_channels))
        }
    }
}

@Composable
private fun LiveTvSearchResultsHeader(text: String) {
    val tokens = MaterialTheme.nuvio
    Text(
        text = text,
        modifier = Modifier.padding(top = NuvioTokens.Space.s8, bottom = 2.dp),
        style = MaterialTheme.typography.labelLarge,
        color = tokens.colors.textMuted,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun LiveTvCategoryResultCard(
    categoryName: String,
    channelCount: Int,
    onClick: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Surface(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
        color = tokens.colors.surface,
        shape = tokens.shapes.compactCard,
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(tokens.shapes.avatar)
                    .background(tokens.colors.overlaySelected),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Folder,
                    contentDescription = null,
                    tint = tokens.colors.accent,
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = categoryName,
                    style = MaterialTheme.typography.titleMedium,
                    color = tokens.colors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = pluralStringResource(Res.plurals.live_tv_category_channel_count, channelCount, channelCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.textMuted,
                    maxLines = 1,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = tokens.colors.textMuted,
            )
        }
    }
}

private fun LazyListScope.liveTvChannelList(
    channels: List<LiveTvChannel>,
    favoriteChannelIds: Set<String>,
    uncategorizedGroupName: String,
    onFavoriteClick: (LiveTvChannel) -> Unit,
    onPlayClick: (LiveTvChannel) -> Unit,
    epgPrograms: Map<String, List<LiveTvEpgProgram>> = emptyMap(),
    nowMillis: Long = 0L,
    onGuideClick: (LiveTvChannel) -> Unit = {},
) {
    items(
        items = channels,
        key = { channel -> "channel:${channel.id}" },
    ) { channel ->
        LiveTvChannelCard(
            channel = channel,
            categoryName = categoryNameForChannel(channel, uncategorizedGroupName),
            isFavorite = channel.id in favoriteChannelIds,
            onFavoriteClick = { onFavoriteClick(channel) },
            onPlayClick = { onPlayClick(channel) },
            programs = epgPrograms[channel.id].orEmpty(),
            nowMillis = nowMillis,
            onGuideClick = { onGuideClick(channel) },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LiveTvChannelCard(
    channel: LiveTvChannel,
    categoryName: String,
    isFavorite: Boolean,
    onFavoriteClick: () -> Unit,
    onPlayClick: () -> Unit,
    modifier: Modifier = Modifier,
    programs: List<LiveTvEpgProgram> = emptyList(),
    nowMillis: Long = 0L,
    onGuideClick: () -> Unit = {},
) {
    val tokens = MaterialTheme.nuvio
    val shape = RoundedCornerShape(12.dp)
    val current = remember(programs, nowMillis) { programs.currentProgram(nowMillis) }
    val next = remember(programs, nowMillis) { programs.nextProgram(nowMillis) }
    val quality = remember(channel.name) { liveTvQualityBadge(channel.name) }

    // Nuvio-One style: flat dark row, no card chrome; separation comes from
    // spacing and the logo tile, like the TV guide list.
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape),
        color = Color.Transparent,
        shape = shape,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 6.dp, end = 2.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .testTag("live-tv-tune:${channel.id}")
                    .combinedClickable(onClick = onPlayClick, onLongClick = onGuideClick)
                    .padding(end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LiveTvMonogramLogo(
                    channel = channel,
                    modifier = Modifier.width(76.dp).height(52.dp),
                    shape = RoundedCornerShape(10.dp),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        if (channel.channelNumber != null) {
                            Text(
                                text = channel.channelNumber.toString(),
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.colors.textMuted,
                                maxLines = 1,
                            )
                        }
                        Text(
                            text = channel.name,
                            style = MaterialTheme.typography.titleSmall,
                            color = tokens.colors.textPrimary,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (current != null) {
                            Text(
                                text = "LIVE",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color(0xFFE53935))
                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                        if (quality != null) {
                            Text(
                                text = quality,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = tokens.colors.accent,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(tokens.colors.accent.copy(alpha = 0.14f))
                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                            )
                        }
                        if (channel.catchup != null) {
                            Icon(
                                imageVector = Icons.Rounded.History,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = tokens.colors.textMuted,
                            )
                        }
                    }
                    if (current != null) {
                        Text(
                            text = liveTvProgramDisplayTitle(current),
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        LiveTvEpgProgressBar(
                            progress = current.progressAt(nowMillis).coerceIn(0f, 1f),
                            trackColor = tokens.colors.borderSubtle,
                            progressColor = tokens.colors.accent,
                            modifier = Modifier.fillMaxWidth().height(3.dp),
                        )
                        if (next != null) {
                            Text(
                                text = "${stringResource(Res.string.live_tv_epg_next)}: ${liveTvProgramDisplayTitle(next)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.colors.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else if (next != null) {
                        Text(
                            text = "${stringResource(Res.string.live_tv_epg_next)}: ${liveTvProgramDisplayTitle(next)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.colors.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else {
                        LiveTvCategoryLine(categoryName = categoryName)
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onFavoriteClick,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = if (isFavorite) tokens.colors.warning else tokens.colors.textMuted,
                    )
                }
                IconButton(
                    onClick = onGuideClick,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = stringResource(Res.string.live_tv_open_channel_guide, channel.name),
                        modifier = Modifier.size(20.dp),
                        tint = tokens.colors.textMuted,
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveTvCategoryLine(categoryName: String) {
    val tokens = MaterialTheme.nuvio
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(RoundedCornerShape(99.dp))
                .background(tokens.colors.accent),
        )
        Text(
            text = categoryName,
            style = MaterialTheme.typography.bodySmall,
            color = tokens.colors.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ChannelLogo(
    channel: LiveTvChannel,
    modifier: Modifier = Modifier.size(64.dp),
    shape: RoundedCornerShape = RoundedCornerShape(14.dp),
    iconTint: Color = MaterialTheme.nuvio.colors.textMuted,
    borderColor: Color? = null,
) {
    val tokens = MaterialTheme.nuvio
    val boxModifier = modifier
        .clip(shape)
        .background(tokens.colors.surfaceCard)
        .then(
            if (borderColor != null) {
                Modifier.border(
                    width = NuvioTokens.Border.thin,
                    color = borderColor,
                    shape = shape,
                )
            } else {
                Modifier
            },
        )

    Box(
        modifier = boxModifier,
        contentAlignment = Alignment.Center,
    ) {
        if (!channel.logoUrl.isNullOrBlank()) {
            AsyncImage(
                model = channel.logoUrl,
                contentDescription = channel.name,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(8.dp),
                contentScale = ContentScale.Fit,
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.Tv,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(28.dp),
            )
        }
    }
}

private enum class LiveTvSection(val label: StringResource) {
    Channels(Res.string.live_tv_section_channels),
    Guide(Res.string.live_tv_section_guide),
    Sports(Res.string.live_tv_section_sports),
    OnDemand(Res.string.live_tv_section_on_demand),
}

private data class LiveTvChannelChipCounts(
    val all: Int,
    val recents: Int,
    val favorites: Int,
    val categories: Map<String, Int>,
)

internal enum class LiveTvChannelFilterMode {
    All,
    Recents,
    Favorites,
    Category,
}

private data class LiveTvCategoryFilterOption(
    val label: String,
    val mode: LiveTvChannelFilterMode,
    val categoryName: String? = null,
)

private fun buildLiveTvCategoryFilterOptions(
    channels: List<LiveTvChannel>,
    allChannelsLabel: String,
    favoritesLabel: String,
    uncategorizedLabel: String,
): List<LiveTvCategoryFilterOption> {
    val categories = channels
        .mapNotNull { channel -> channel.group?.trim()?.takeIf(String::isNotBlank) }
        .distinctBy { it.lowercase() }
        .filterNot { category ->
            category.equals(allChannelsLabel, ignoreCase = true) ||
                category.equals(favoritesLabel, ignoreCase = true) ||
                category.equals(uncategorizedLabel, ignoreCase = true)
        }
        .sortedBy { it.lowercase() }

    return buildList {
        add(LiveTvCategoryFilterOption(allChannelsLabel, LiveTvChannelFilterMode.All))
        add(LiveTvCategoryFilterOption(favoritesLabel, LiveTvChannelFilterMode.Favorites))
        add(LiveTvCategoryFilterOption(uncategorizedLabel, LiveTvChannelFilterMode.Category, uncategorizedLabel))
        categories.forEach { category ->
            add(LiveTvCategoryFilterOption(category, LiveTvChannelFilterMode.Category, category))
        }
    }
}

/**
 * The hiding and naming rules this state implies.
 *
 * Parental lock groups are not folded in here: they are enforced at playback, and a locked
 * group must remain *visible with a lock* in the guide rather than silently disappearing,
 * which is what a viewer would read as the channel being broken.
 */
internal fun LiveTvUiState.visibilityRules(): LiveTvVisibilityRules = LiveTvVisibilityRules(
    hiddenPlaylists = hiddenPlaylistIds,
    hiddenChannels = hiddenChannelIds,
    hiddenGroups = hiddenGroupIds,
    groupTagFilters = hiddenGroupTags,
    keptChannelIds = keptChannelIds + favoriteChannelIds + customGroups.flatMap { it.channelIds },
    channelSort = channelSort,
    overrides = displayOverrides,
    cleaning = nameCleaning,
)

internal fun filterLiveTvChannels(
    channels: List<LiveTvChannel>,
    favoriteChannelIds: Set<String>,
    recentChannelIds: List<String>,
    filterMode: LiveTvChannelFilterMode,
    selectedCategoryName: String?,
    searchQuery: String,
    uncategorizedGroupName: String,
    rules: LiveTvVisibilityRules = LiveTvVisibilityRules(),
): List<LiveTvChannel> {
    // Visibility is keyed by provider group identity, not its display override.
    // Apply display names after filtering but before searching and sorting.
    val allowed = liveTvChannelVisibility(channels, rules).visible
    val visible = applyChannelDisplayOverrides(allowed, rules.overrides, rules.cleaning)
    val normalizedQuery = searchQuery.trim().lowercase()
    val recentOrder = recentChannelIds.withIndex().associate { (index, id) -> id to index }
    val filtered = visible
        .asSequence()
        .filter { channel ->
            when (filterMode) {
                LiveTvChannelFilterMode.All -> true
                LiveTvChannelFilterMode.Recents -> channel.id in recentOrder
                LiveTvChannelFilterMode.Favorites -> channel.id in favoriteChannelIds
                LiveTvChannelFilterMode.Category -> selectedCategoryName == null ||
                    categoryNameForChannel(channel, uncategorizedGroupName).equals(selectedCategoryName, ignoreCase = true)
            }
        }
        .filter { channel ->
            normalizedQuery.isBlank() ||
                channel.name.lowercase().contains(normalizedQuery) ||
                categoryNameForChannel(channel, uncategorizedGroupName).lowercase().contains(normalizedQuery) ||
                channel.playlistName.orEmpty().lowercase().contains(normalizedQuery)
        }
    return if (filterMode == LiveTvChannelFilterMode.Recents) {
        filtered.sortedBy { recentOrder[it.id] ?: Int.MAX_VALUE }.toList()
    } else {
        sortLiveTvChannels(filtered.toList(), rules.channelSort)
    }
}

private fun categoryNameForChannel(
    channel: LiveTvChannel,
    uncategorizedGroupName: String,
): String = channel.group?.trim()?.takeIf(String::isNotBlank) ?: uncategorizedGroupName
