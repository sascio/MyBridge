package com.nuvio.app.features.livetv

import com.nuvio.app.features.livetv.addon.AddonChannelResolution
import com.nuvio.app.features.livetv.addon.AddonChannelSource
import com.nuvio.app.features.livetv.addon.AddonChannelSettings
import com.nuvio.app.features.livetv.addon.AddonChannelStreamResolver
import com.nuvio.app.features.livetv.addon.LIVE_TV_TYPE
import com.nuvio.app.features.livetv.addon.addonLiveTvChannelId
import com.nuvio.app.features.livetv.addon.addonChannelsToLiveTv
import com.nuvio.app.features.livetv.addon.cachedAddonChannelSources
import com.nuvio.app.features.livetv.addon.discoverAddonChannelSources
import com.nuvio.app.features.livetv.addon.isAddonChannel
import com.nuvio.app.features.livetv.addon.loadAddonChannels
import com.nuvio.app.features.livetv.addon.mergeAddonChannels
import com.nuvio.app.features.livetv.addon.vanishedAddonChannels
import com.nuvio.app.features.livetv.filter.ChannelDisplayOverrides
import com.nuvio.app.features.livetv.filter.ChannelDisplayOverridesCodec
import com.nuvio.app.features.livetv.filter.LiveTvChannelSort
import com.nuvio.app.features.livetv.filter.LiveTvGroupTags
import com.nuvio.app.features.livetv.filter.ChannelNameCleaning
import com.nuvio.app.features.livetv.m3u.M3uParser
import com.nuvio.app.features.livetv.m3u.LiveTvPlaylistFormats
import com.nuvio.app.features.livetv.m3u.ParsedM3uChannel
import com.nuvio.app.features.livetv.m3u.ParsedM3uPlaylist
import com.nuvio.app.features.livetv.recovery.restoreChannelIds
import com.nuvio.app.features.livetv.recovery.LostChannels

import co.touchlab.kermit.Logger
import com.nuvio.app.features.addons.AddonRepository
import io.ktor.http.decodeURLQueryComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.nuvio.app.features.player.PlaybackDrmRegistry
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.random.Random
import kotlin.time.Clock
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

object LiveTvRepository {
    private val log = Logger.withTag("LiveTvRepository")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _uiState = MutableStateFlow(LiveTvUiState())
    val uiState: StateFlow<LiveTvUiState> = _uiState.asStateFlow()

    private var hasLoaded = false
    private var channelsRequested = false
    private var channelsSignature: String? = null
    private var refreshJob: Job? = null
    private var restoredEpg: LiveTvCachedEpg? = null
    private var epgJob: Job? = null
    /**
     * The addon channel load. Separate from [refreshJob] so a slow or hanging addon
     * cannot delay the playlists appearing, and so a second refresh cancels the
     * previous addon load rather than racing it.
     */
    private var addonRefreshJob: Job? = null
    private var addonObserverJob: Job? = null

    /**
     * The addon sources the current channel list was built from.
     *
     * Tuning in needs an addon channel's manifest URL and upstream id. Those are recorded
     * here when the list is built rather than parsed back out of the channel id: an
     * upstream id can itself contain the separator, so the id is not reliably invertible.
     */
    private val addonChannelSources = MutableStateFlow<List<AddonChannelSource>>(emptyList())
    private var cachedAddonRows: List<LiveTvChannel>? = null
    private val addonCacheWriteMutex = Mutex()
    private var detectedEpgUrls: List<String> = emptyList()
    private val epgGuideCache = mutableMapOf<String, LiveTvCachedEpgGuide>()

    /** Cancel old profile work before exposing the selected profile's playlists and guide. */
    fun onProfileChanged() {
        if (!hasLoaded) return
        val reloadChannels = channelsRequested
        refreshJob?.cancel()
        epgJob?.cancel()
        addonRefreshJob?.cancel()
        addonObserverJob?.cancel()
        refreshJob = null
        epgJob = null
        addonRefreshJob = null
        addonObserverJob = null
        channelsRequested = false
        channelsSignature = null
        restoredEpg = null
        detectedEpgUrls = emptyList()
        epgGuideCache.clear()
        addonChannelSources.value = emptyList()
        cachedAddonRows = null
        AddonChannelStreamResolver.clearCache()
        hasLoaded = false
        _uiState.value = LiveTvUiState()
        ensureLoaded()
        if (reloadChannels) ensureChannelsLoaded()
    }

    fun ensureLoaded() {
        if (hasLoaded) return
        hasLoaded = true
        val playlists = loadSavedPlaylists()
        _uiState.value = LiveTvUiState(
            playlistUrl = playlists.firstEnabledUrlSource(),
            playlists = playlists,
            stalkerSettings = LiveTvStorage.loadStalkerSettings(),
            xtreamSettings = LiveTvStorage.loadXtreamSettings(),
            favoriteChannelIds = loadFavoriteChannelIds(),
            lastWatchedChannelId = LiveTvStorage.loadLastWatchedChannelId(),
            recentChannelIds = loadRecentChannelIds(),
            isChannelGridEnabled = LiveTvStorage.loadChannelViewMode() == "grid",
            isNavigationEnabled = LiveTvStorage.loadNavigationEnabled() ?: true,
            epgSources = decodeEpgSources(LiveTvStorage.loadEpgSourcesBlob().orEmpty()),
            isEpgAutoDetectEnabled = LiveTvStorage.loadEpgAutoDetectEnabled() ?: true,
            // A group or channel the viewer hid stays hidden across launches.
            hiddenGroupIds = readStoredLineSet(LiveTvStorage.loadHiddenGroupIdsBlob()),
            customGroups = runCatching {
                Json.decodeFromString<List<LiveTvCustomGroup>>(LiveTvStorage.loadCustomGroupsBlob().orEmpty())
            }.getOrDefault(emptyList()),
            hiddenPlaylistIds = readStoredLineSet(LiveTvStorage.loadHiddenPlaylistIdsBlob()),
            hiddenChannelIds = readStoredLineSet(LiveTvStorage.loadHiddenChannelIdsBlob()),
            // The viewer's own names and numbers, read back with the playlists so the
            // first frame already shows them.
            displayOverrides = ChannelDisplayOverridesCodec.decode(LiveTvStorage.loadChannelDisplayOverridesBlob().orEmpty()),
            nameCleaning = ChannelDisplayOverridesCodec.decodeCleaning(LiveTvStorage.loadChannelNameCleaningBlob().orEmpty()),
            hiddenGroupTags = readStoredLineSet(LiveTvStorage.loadHiddenGroupTagsBlob()),
            channelSort = decodeChannelSort(LiveTvStorage.loadChannelSort()),
            // Read once here, so the section is present from the first frame for a
            // viewer whose channels come from an addon. The observer below keeps it
            // current from then on.
            addonChannelSourceCount = discoverAddonChannelSources(
                AddonRepository.uiState.value.addons
                    .filter { it.isActive }
                    .mapNotNull { it.manifest },
            ).size,
        )
        publishNavigationVisibility()
        // Scheduled recordings look their channel up when they start; installing
        // the resolver here keeps the recorder free of a dependency on this class.
        com.nuvio.app.features.livetv.recording.LiveTvRecordingChannels.install { channelId ->
            _uiState.value.channels.firstOrNull { it.id == channelId }
        }
        com.nuvio.app.features.livetv.recording.LiveTvRecorder.ensureLoaded()
        observeAddonSources()
    }

    /**
     * Keeps the Live TV section aware of the addons that offer channels.
     *
     * An installed addon with a `tv` catalog is a source of Live TV on its own, so the
     * section has to appear - and its channels load - without any playlist being set up.
     * Watching the addon list rather than checking it once means an addon installed (or
     * removed) while the app is running is reflected without a restart.
     */
    private fun observeAddonSources() {
        if (addonObserverJob != null) return
        addonObserverJob = scope.launch {
            // Include installed add-ons still waiting for manifests so an offline cold
            // start can restore their channels. Ignore unrelated add-on UI updates.
            var lastSources: Pair<List<AddonChannelSource>, Set<String>>? = null
            AddonRepository.uiState.collect { addonsState ->
                val installed = addonsState.addons.filter { it.enabled }
                val sources = discoverAddonChannelSources(installed.mapNotNull { it.manifest })
                val waiting = installed.filter { it.manifest == null }.mapTo(HashSet()) { it.manifestUrl }
                val identity = sources to waiting
                if (identity == lastSources) return@collect
                lastSources = identity
                refreshAddonChannels()
            }
        }
    }

    fun ensureChannelsLoaded() {
        ensureLoaded()
        if (channelsRequested) return
        channelsRequested = true
        val state = _uiState.value
        if (!state.hasPlaylist) {
            // No playlist, but an addon may still be offering channels - the observer
            // above has not necessarily reported yet on a cold start, so ask directly.
            refreshAddonChannels()
            return
        }
        val signature = liveTvChannelSourceSignature(state)
        val owner = com.nuvio.app.features.profiles.ProfileRepository.activeProfileId
        _uiState.value = state.copy(isLoading = true, errorMessage = null)
        refreshJob = scope.launch {
            val cachedChannels = withContext(Dispatchers.Default) { LiveTvCacheStore.loadChannels(owner) }
                ?.takeIf { it.signature == signature && it.channels.isNotEmpty() }
            restoredEpg = withContext(Dispatchers.Default) { LiveTvCacheStore.loadEpg(owner) }
            if (cachedChannels != null && liveTvChannelSourceSignature(_uiState.value) == signature) {
                detectedEpgUrls = cachedChannels.epgUrls
                channelsSignature = signature
                _uiState.value = _uiState.value.copy(
                    channels = cachedChannels.channels + _uiState.value.channels.filter { it.isAddonChannel() },
                    isLoading = false,
                    errorMessage = null,
                )
                refreshEpg(force = false)
                return@launch
            }
            refresh()
        }
    }

    fun savePlaylistUrl(url: String) {
        ensureLoaded()
        val normalized = completeLiveTvPlaylistAddress(url)
        val playlists = if (normalized.isBlank()) {
            emptyList()
        } else {
            listOf(createUrlPlaylist(normalized))
        }
        persistPlaylists(playlists)
        _uiState.value = _uiState.value.copy(
            playlistUrl = playlists.firstEnabledUrlSource(),
            playlists = playlists,
            channels = _uiState.value.channels.filter { it.isAddonChannel() },
            isLoading = false,
            errorMessage = null,
        )
        publishNavigationVisibility()
        refresh()
    }

    fun addPlaylistUrl(url: String) {
        addPlaylistUrl(name = null, url = url)
    }

    fun addPlaylistUrl(name: String?, url: String, userAgent: String = "") {
        ensureLoaded()
        val normalized = completeLiveTvPlaylistAddress(url)
        if (normalized.isBlank()) return
        if (LiveTvPlaylistFormats.isDirectMediaAddress(normalized)) {
            addDirectStream(name, normalized, userAgent)
            return
        }

        val current = _uiState.value.playlists
        if (current.any { it.type == LiveTvPlaylistType.Url && it.source.equals(normalized, ignoreCase = true) }) {
            return
        }

        val playlists = current + createUrlPlaylist(normalized, name).copy(userAgent = userAgent.trim())
        persistPlaylists(playlists)
        _uiState.value = _uiState.value.copy(
            playlistUrl = playlists.firstEnabledUrlSource(),
            playlists = playlists,
            errorMessage = null,
        )
        publishNavigationVisibility()
        refresh()
    }

    fun addDirectStream(name: String?, url: String, userAgent: String = "") {
        ensureLoaded()
        val address = completeLiveTvPlaylistAddress(url)
        if (LiveTvPlaylistFormats.directMedia(address, name.orEmpty()).channels.isEmpty()) return
        val current = _uiState.value.playlists
        if (current.any { it.type == LiveTvPlaylistType.DirectStream && it.source == address }) return
        val playlists = current + createUrlPlaylist(address, name).copy(
            type = LiveTvPlaylistType.DirectStream,
            userAgent = userAgent.trim(),
        )
        persistPlaylists(playlists)
        _uiState.value = _uiState.value.copy(playlists = playlists, errorMessage = null)
        publishNavigationVisibility()
        refresh()
    }

    fun addLocalPlaylist(fileName: String?, content: String) {
        addLocalPlaylist(name = null, fileName = fileName, content = content)
    }

    fun addLocalPlaylist(name: String?, fileName: String?, content: String) {
        ensureLoaded()
        val normalizedContent = content.trim()
        if (normalizedContent.isBlank()) return

        val fallbackName = name?.trim()?.takeIf(String::isNotBlank)
            ?: fileName
                ?.let { file -> file.substringBeforeLast('.', missingDelimiterValue = file) }
                ?.trim()
                ?.takeIf(String::isNotBlank)
            ?: "Local playlist"
        val playlist = LiveTvPlaylist(
            id = stablePlaylistId("local:${fallbackName}:${normalizedContent.hashCode()}:${Random.nextInt()}", _uiState.value.playlists.size),
            name = fallbackName,
            type = LiveTvPlaylistType.LocalFile,
            source = normalizedContent,
            isEnabled = true,
        )
        val playlists = _uiState.value.playlists + playlist
        persistPlaylists(playlists)
        _uiState.value = _uiState.value.copy(
            playlistUrl = playlists.firstEnabledUrlSource(),
            playlists = playlists,
            errorMessage = null,
        )
        publishNavigationVisibility()
        refresh()
    }

    fun updatePlaylist(playlistId: String, name: String, source: String, userAgent: String? = null) {
        ensureLoaded()
        val current = _uiState.value.playlists
        val existing = current.firstOrNull { it.id == playlistId } ?: return
        val normalizedName = name.trim().ifBlank { existing.name }
        // A link pasted from a page can carry invisible characters; see [tidyLiveTvLink].
        val normalizedSource = if (existing.type != LiveTvPlaylistType.LocalFile) {
            completeLiveTvPlaylistAddress(source)
        } else {
            tidyLiveTvLink(source)
        }
        if (normalizedSource.isBlank()) return
        if (existing.type == LiveTvPlaylistType.DirectStream && LiveTvPlaylistFormats.directMedia(normalizedSource, normalizedName).channels.isEmpty()) return
        if (existing.type != LiveTvPlaylistType.LocalFile && current.any {
                it.id != playlistId &&
                    it.type == existing.type &&
                    it.source.equals(normalizedSource, ignoreCase = existing.type == LiveTvPlaylistType.Url)
            }
        ) {
            return
        }

        val playlists = current.map { playlist ->
            if (playlist.id == playlistId) {
                playlist.copy(
                    name = normalizedName,
                    source = normalizedSource,
                    // Optional so an existing call site keeps the agent it already had.
                    userAgent = userAgent?.trim() ?: playlist.userAgent,
                )
            } else {
                playlist
            }
        }
        persistPlaylists(playlists)
        _uiState.value = _uiState.value.copy(
            playlistUrl = playlists.firstEnabledUrlSource(),
            playlists = playlists,
            errorMessage = null,
        )
        publishNavigationVisibility()
        refresh()
    }

    fun removePlaylist(playlistId: String) {
        ensureLoaded()
        val playlists = _uiState.value.playlists.filterNot { it.id == playlistId }
        if (playlistId in _uiState.value.hiddenPlaylistIds) setPlaylistHidden(playlistId, hidden = false)
        persistPlaylists(playlists)
        _uiState.value = _uiState.value.copy(
            playlistUrl = playlists.firstEnabledUrlSource(),
            playlists = playlists,
            channels = _uiState.value.channels.filterNot { it.playlistId == playlistId },
            isLoading = false,
            errorMessage = null,
        )
        publishNavigationVisibility()
        refresh()
    }

    fun setPlaylistEnabled(playlistId: String, isEnabled: Boolean) {
        ensureLoaded()
        val current = _uiState.value.playlists
        if (current.none { it.id == playlistId }) return

        val playlists = current.map { playlist ->
            if (playlist.id == playlistId) {
                playlist.copy(isEnabled = isEnabled)
            } else {
                playlist
            }
        }
        persistPlaylists(playlists)
        _uiState.value = _uiState.value.copy(
            playlistUrl = playlists.firstEnabledUrlSource(),
            playlists = playlists,
            channels = _uiState.value.channels.filterNot { it.playlistId == playlistId },
            isLoading = false,
            errorMessage = null,
        )
        publishNavigationVisibility()
        refresh()
    }

    fun setNavigationEnabled(enabled: Boolean) {
        ensureLoaded()
        if (_uiState.value.isNavigationEnabled == enabled) return

        LiveTvStorage.saveNavigationEnabled(enabled)
        _uiState.value = _uiState.value.copy(isNavigationEnabled = enabled)
        publishNavigationVisibility()
    }

    fun saveStalkerSettings(settings: LiveTvStalkerSettings) {
        ensureLoaded()
        val normalized = settings.copy(
            portalUrl = settings.portalUrl.trim().trimEnd('/'),
            macAddress = settings.macAddress.trim().uppercase(),
            username = settings.username.trim(),
            password = settings.password.trim(),
        )
        LiveTvStorage.saveStalkerSettings(normalized)
        _uiState.value = _uiState.value.copy(stalkerSettings = normalized, errorMessage = null)
        publishNavigationVisibility()
        refresh()
    }

    fun saveXtreamSettings(settings: LiveTvXtreamSettings) {
        ensureLoaded()
        val normalized = settings.copy(
            serverUrl = settings.serverUrl.trim().trimEnd('/').substringBefore("/player_api.php").trimEnd('/'),
            username = settings.username.trim(),
            password = settings.password.trim(),
        )
        LiveTvStorage.saveXtreamSettings(normalized)
        _uiState.value = _uiState.value.copy(xtreamSettings = normalized, errorMessage = null)
        publishNavigationVisibility()
        refresh()
    }

    fun removeStalker() = saveStalkerSettings(LiveTvStalkerSettings())
    fun removeXtream() = saveXtreamSettings(LiveTvXtreamSettings())

    fun reloadChannels() {
        refresh()
    }

    fun reloadEpg() {
        refreshEpg(force = true)
    }

    suspend fun prepareForPlayback(channel: LiveTvChannel): LiveTvChannel {
        val playable = when {
            channel.isAddonChannel() -> prepareAddonChannelForPlayback(channel)
            channel.stalkerCommand.isNullOrBlank() -> channel
            else -> preparePortalChannelForPlayback(channel, _uiState.value.stalkerSettings)
        }
        PlaybackDrmRegistry.register(playable.streamUrl, playable.drm)
        return playable
    }

    /**
     * Fetches a fresh link for an addon channel at the moment it is tuned in.
     *
     * Addon channels carry no stream URL when loaded, because an addon's live links expire
     * within seconds and one stored at load time would be dead by the time anybody watched.
     *
     * A channel that cannot be resolved is returned unchanged, with the reason published
     * on the state, so the viewer is told *why* it will not play instead of getting a
     * player and an unexplained failure.
     */
    private suspend fun prepareAddonChannelForPlayback(channel: LiveTvChannel): LiveTvChannel {
        val profileId = com.nuvio.app.features.profiles.ProfileRepository.activeProfileId
        val source = addonChannelSources.value.firstOrNull { source ->
            source.enabled && channel.playlistId == source.id && channel.id.startsWith(addonLiveTvChannelId(source.id, ""))
        }
        if (source == null) {
            // The addon was disabled or uninstalled since the channel list was built.
            _uiState.value = _uiState.value.copy(
                addonChannelErrors = listOf(
                    "The addon that provides this channel is no longer available.",
                ),
            )
            return channel.copy(streamUrl = "")
        }
        val prefix = addonLiveTvChannelId(source.id, "")
        val upstreamId = channel.id.removePrefix(prefix)
        val resolved = AddonChannelStreamResolver.resolve(
            channelId = channel.id,
            manifestUrl = source.manifestUrl,
            upstreamId = upstreamId,
            type = LIVE_TV_TYPE,
            profileId = profileId,
        )
        // A resolver can finish after the user switched profiles or removed the
        // addon. Never publish its result into another profile's Live TV state.
        if (profileId != com.nuvio.app.features.profiles.ProfileRepository.activeProfileId ||
            addonChannelSources.value.none { it.id == source.id && it.enabled }) {
            throw CancellationException("Live TV source changed while resolving")
        }
        return when (resolved) {
            is AddonChannelResolution.Playable -> {
                _uiState.value = _uiState.value.copy(addonChannelErrors = emptyList())
                val best = resolved.streams.first()
                channel.copy(streamUrl = best.url, headers = best.headers)
            }
            is AddonChannelResolution.Unavailable -> {
                _uiState.value = _uiState.value.copy(addonChannelErrors = listOf(resolved.message))
                channel.copy(streamUrl = "")
            }
            is AddonChannelResolution.Failed -> {
                _uiState.value = _uiState.value.copy(addonChannelErrors = listOf(resolved.message))
                channel.copy(streamUrl = "")
            }
        }
    }

    fun refresh() {
        ensureLoaded()
        refreshJob?.cancel()
        val owner = com.nuvio.app.features.profiles.ProfileRepository.activeProfileId
        val currentState = _uiState.value
        val playlists = currentState.playlists
        if (!currentState.hasPlaylist) {
            // Nothing is configured at all: clear what a previous configuration left,
            // but never a channel an addon is still offering.
            val addonChannels = _uiState.value.channels.filter { it.isAddonChannel() }
            _uiState.value = _uiState.value.copy(
                playlistUrl = "",
                playlists = emptyList(),
                channels = addonChannels,
                isLoading = false,
                errorMessage = null,
            )
            publishNavigationVisibility()
            refreshAddonChannels()
            return
        }

        val enabledPlaylists = playlists.filter { it.isEnabled }
        val hasEnabledPortal = (currentState.xtreamSettings.isConfigured && currentState.xtreamSettings.isEnabled) ||
            (currentState.stalkerSettings.isConfigured && currentState.stalkerSettings.isEnabled)
        if (enabledPlaylists.isEmpty() && !hasEnabledPortal) {
            // Every source is switched off, but an addon's channels are not governed by
            // this switch - they stay until the addon itself stops offering them. An
            // addon-only setup lands here too, and its channels are loaded by the same
            // call the playlist path makes at the end of a refresh.
            _uiState.value = _uiState.value.copy(
                playlistUrl = "",
                playlists = playlists,
                channels = _uiState.value.channels.filter { it.isAddonChannel() },
                isLoading = false,
                errorMessage = null,
            )
            refreshAddonChannels()
            return
        }

        channelsRequested = true
        val signature = liveTvChannelSourceSignature(currentState)
        _uiState.value = _uiState.value.copy(isLoading = true, errorMessage = null)
        refreshJob = scope.launch {
            val loadedChannels = mutableListOf<LiveTvChannel>()
            val failedPlaylistNames = mutableListOf<String>()
            val failedSourceIds = mutableSetOf<String>()
            val playlistFailureReasons = mutableListOf<String>()
            val playlistEpgUrls = mutableListOf<String>()

            val playlistResults = enabledPlaylists.map { playlist ->
                async {
                    runCatching {
                        if (playlist.type == LiveTvPlaylistType.DirectStream || (playlist.type == LiveTvPlaylistType.Url && LiveTvPlaylistFormats.isDirectMediaAddress(playlist.source))) {
                            val parsed = LiveTvPlaylistFormats.directMedia(playlist.source, playlist.name)
                            return@runCatching parsed.epgUrls to parsed.toChannels(playlist)
                        }
                        val (payload, finalUrl) = when (playlist.type) {
                            LiveTvPlaylistType.Url -> downloadPlaylistPayload(playlist)
                            LiveTvPlaylistType.LocalFile -> playlist.source to null
                            LiveTvPlaylistType.DirectStream -> error("Direct stream was not routed")
                        }
                        // A download that needed the fallback agent has stored it on the
                        // playlist by now; the channels it yields must open with that agent,
                        // not with the one the provider turned down.
                        val resolved = _uiState.value.playlists
                            .firstOrNull { it.id == playlist.id } ?: playlist
                        withContext(Dispatchers.Default) {
                            val isDirectHls = finalUrl != null && isLiveTvHlsManifest(payload)
                            val parsed = if (isDirectHls && finalUrl != null) {
                                // HLS #EXTINF lines describe segments, not TV channels. Give
                                // the player the manifest itself so it can select and refresh them.
                                ParsedM3uPlaylist(emptyList(), listOf(ParsedM3uChannel(name = resolved.name, streamUrl = finalUrl)))
                            } else {
                                LiveTvPlaylistFormats.parse(payload, baseUrl = finalUrl)
                            }
                            parsed.epgUrls to parsed.toChannels(resolved, forceHls = isDirectHls)
                        }
                    }
                }
            }
            val xtreamResult = if (currentState.xtreamSettings.isConfigured && currentState.xtreamSettings.isEnabled) {
                async { runCatching { withContext(Dispatchers.Default) { fetchXtreamChannels(currentState.xtreamSettings) } } }
            } else {
                null
            }
            val stalkerResult = if (currentState.stalkerSettings.isConfigured && currentState.stalkerSettings.isEnabled) {
                async { runCatching { withContext(Dispatchers.Default) { fetchStalkerChannels(currentState.stalkerSettings) } } }
            } else {
                null
            }

            enabledPlaylists.zip(playlistResults.awaitAll()).forEach { (playlist, result) ->
                result.fold(
                    onSuccess = { (epgUrls, channels) ->
                        playlistEpgUrls += epgUrls
                        loadedChannels += channels
                    },
                    onFailure = { error ->
                        if (error is CancellationException) throw error
                        // The reason travels with the name: "could not be loaded" alone
                        // left the viewer with a link that fails and nothing to act on.
                        failedPlaylistNames += playlist.name
                        failedSourceIds += playlist.id
                        playlistFailureReasons += "${playlist.name}: ${error.message ?: "could not be loaded"}"
                        log.w(error) { "Failed to load live TV playlist ${playlist.name}" }
                    },
                )
            }

            xtreamResult?.await()?.fold(
                onSuccess = { loadedChannels += it },
                onFailure = { error ->
                    if (error is CancellationException) throw error
                    failedPlaylistNames += "Xtream"
                    failedSourceIds += XTREAM_PLAYLIST_ID
                    playlistFailureReasons += "Xtream: ${error.message ?: "could not be loaded"}"
                    log.w(error) { "Failed to load Xtream provider" }
                },
            )
            stalkerResult?.await()?.fold(
                onSuccess = { loadedChannels += it },
                onFailure = { error ->
                    if (error is CancellationException) throw error
                    failedPlaylistNames += "Stalker Portal"
                    failedSourceIds += STALKER_PLAYLIST_ID
                    playlistFailureReasons += "Stalker Portal: ${error.message ?: "could not be loaded"}"
                    log.w(error) { "Failed to load Stalker provider" }
                },
            )

            val previousChannels = _uiState.value.channels
            val previousPlaylists = previousChannels.filterNot { it.isAddonChannel() }
            val fetchedChannels = withContext(Dispatchers.Default) {
                val retainedSourceIds = if (channelsSignature == signature) failedSourceIds else emptySet()
                val reservedIds = previousPlaylists.filter { it.playlistId in retainedSourceIds }.mapTo(HashSet()) { it.id }
                val fresh = uniqueLiveTvChannelIds(loadedChannels, previousPlaylists, reservedIds)
                retainFailedLiveTvChannels(fresh, previousPlaylists, retainedSourceIds)
            }
            // A channel a provider has moved comes back with a new id, which would
            // orphan the viewer's favourite. Recover those before publishing the list,
            // and rewrite the stored ids so the recovery is not merely cosmetic.
            val recovered = withContext(Dispatchers.Default) {
                LostChannels.recover(
                    lostIds = previousPlaylists.map { it.id }.toSet() - fetchedChannels.map { it.id }.toSet(),
                    previous = previousPlaylists,
                    available = fetchedChannels,
                )
            }
            if (recovered.isNotEmpty()) {
                val restored = restoreChannelIds(
                    favoriteChannelIds = _uiState.value.favoriteChannelIds,
                    recentChannelIds = _uiState.value.recentChannelIds,
                    lastWatchedChannelId = LiveTvStorage.loadLastWatchedChannelId(),
                    recovered = recovered,
                    available = fetchedChannels,
                )
                val groups = _uiState.value.customGroups
                val replacements = recovered.associate { it.lostId to it.channel.id }
                val updatedGroups = groups.map { group ->
                    group.copy(channelIds = group.channelIds.map { replacements[it] ?: it }.distinct())
                }
                if (updatedGroups != groups) replaceCustomGroups(updatedGroups)
                persistFavoriteChannelIds(restored.favoriteChannelIds)
                LiveTvStorage.saveRecentChannelIdsBlob(
                    restored.recentChannelIds.joinToString("\n"),
                )
                // Only overwrite when there is still a channel to point at: otherwise the
                // stored value would name an id that no longer exists.
                restored.lastWatchedChannelId?.let { LiveTvStorage.saveLastWatchedChannelId(it) }
                _uiState.value = _uiState.value.copy(
                    favoriteChannelIds = restored.favoriteChannelIds,
                    recentChannelIds = restored.recentChannelIds,
                )
            }

            // Keep add-on rows visible until their own independent refresh completes.
            val channels = fetchedChannels + _uiState.value.channels.filter { it.isAddonChannel() }
            // The playlist list is read back from the state rather than from the snapshot
            // this refresh started with: a download that needed the fallback agent has
            // stored it in the meantime, and writing the old list here would lose it.
            val currentPlaylists = _uiState.value.playlists
            _uiState.value = _uiState.value.copy(
                playlistUrl = currentPlaylists.firstEnabledUrlSource(),
                playlists = currentPlaylists,
                channels = channels,
                isLoading = false,
                errorMessage = when {
                    channels.isEmpty() && failedPlaylistNames.isNotEmpty() ->
                        "Playlist could not be loaded. ${playlistFailureReasons.joinToString("; ")}"
                    channels.isEmpty() -> "No channels found in these playlists."
                    failedPlaylistNames.isNotEmpty() ->
                        "Some playlists could not be loaded: ${playlistFailureReasons.joinToString("; ")}"
                    else -> null
                },
            )
            // Recomputed rather than reused: a download that needed the fallback agent has
            // stored it on its playlist since this refresh started, and the cache has to be
            // written under the agent the next start will look for - otherwise the whole
            // playlist is downloaded again on every launch.
            val liveSignature = liveTvChannelSourceSignature(_uiState.value)
            val channelsChanged = previousPlaylists.isNotEmpty() &&
                withContext(Dispatchers.Default) { previousPlaylists != fetchedChannels }
            if (channelsChanged) restoredEpg = null
            detectedEpgUrls = if (failedSourceIds.isNotEmpty() && channelsSignature == signature) {
                (detectedEpgUrls + playlistEpgUrls).distinct()
            } else playlistEpgUrls.distinct()
            channelsSignature = liveSignature
            if (fetchedChannels.isNotEmpty()) {
                val epgUrls = detectedEpgUrls
                val savedAt = Clock.System.now().toEpochMilliseconds()
                withContext(Dispatchers.Default) {
                    LiveTvCacheStore.saveChannels(owner, liveSignature, savedAt, epgUrls, fetchedChannels)
                }
            }
            refreshEpg(force = false)
            refreshAddonChannels()
        }
    }

    /**
     * Switches one addon Live TV source on or off.
     *
     * The choice is stored and the grid reloaded, so switching a source off removes its
     * channels from view *and* from the next launch - rather than only hiding them until
     * something refreshes.
     */
    fun setAddonChannelSourceEnabled(sourceId: String, enabled: Boolean) {
        ensureLoaded()
        if (sourceId.isBlank()) return
        val disabled = AddonChannelSettings.parseDisabledSourceIds(
            LiveTvStorage.loadAddonChannelSourceStatesBlob(),
        )
        val updated = if (enabled) disabled - sourceId else disabled + sourceId
        LiveTvStorage.saveAddonChannelSourceStatesBlob(
            AddonChannelSettings.serializeDisabledSourceIds(updated),
        )
        refreshAddonChannels()
    }

    /**
     * Merges the Live TV channels offered by installed addons into the grid.
     *
     * Addon channels are not a separate list the viewer has to visit: they join the same
     * channels, marked by their id, so groups, search, parental group locks, favourites
     * and history apply to them without any of that being taught about addons.
     *
     * Failures are per addon and never remove anything. One addon being unreachable must
     * not empty a grid that the playlists filled, and a channel that vanished is reported
     * rather than deleted - the viewer's favourite is stored against it.
     */
    private fun refreshAddonChannels() {
        addonRefreshJob?.cancel()
        val owner = com.nuvio.app.features.profiles.ProfileRepository.activeProfileId
        addonRefreshJob = scope.launch {
            val installed = AddonRepository.uiState.value.addons.filter { it.enabled }
            val manifests = installed.mapNotNull { it.manifest }
            val pending = installed.filter { it.manifest == null }.mapTo(HashSet()) { it.manifestUrl }
            val diskRows = cachedAddonRows ?: if (installed.isNotEmpty()) {
                withContext(Dispatchers.Default) { LiveTvCacheStore.loadChannels(owner, addons = true)?.channels.orEmpty() }
                    .also { cachedAddonRows = it }
            } else emptyList()
            if (owner != com.nuvio.app.features.profiles.ProfileRepository.activeProfileId) return@launch
            val cachedSources = cachedAddonChannelSources(diskRows, pending)
            val cachedSourceIds = cachedSources.mapTo(HashSet()) { it.id }
            val sources = AddonChannelSettings.applyStoredStates(
                sources = discoverAddonChannelSources(manifests) + cachedSources,
                disabledSourceIds = AddonChannelSettings.parseDisabledSourceIds(
                    LiveTvStorage.loadAddonChannelSourceStatesBlob(),
                ),
            )
            if (sources.isEmpty()) {
                // No addon offers Live TV any more: drop the ones we were showing, but
                // leave the playlist channels untouched.
                val current = _uiState.value
                addonChannelSources.value = emptyList()
                _uiState.value = current.copy(
                    addonChannelSourceCount = 0,
                    channels = current.channels.filterNot { it.isAddonChannel() },
                    addonChannelErrors = emptyList(),
                    vanishedAddonChannelNames = (current.vanishedAddonChannelNames +
                        current.channels.filter { it.isAddonChannel() }.map { it.name }).distinct(),
                )
                publishNavigationVisibility()
                return@launch
            }
            addonChannelSources.value = sources
            if (_uiState.value.addonChannelSourceCount != sources.size) {
                _uiState.value = _uiState.value.copy(addonChannelSourceCount = sources.size)
                publishNavigationVisibility()
            }
            val permitted = sources.filter { it.enabled }.mapTo(HashSet()) { it.id }
            val beforeCache = _uiState.value
            val activeRows = beforeCache.channels.filterNot { it.isAddonChannel() && it.playlistId !in permitted }
            if (activeRows != beforeCache.channels) _uiState.value = beforeCache.copy(
                channels = activeRows,
                vanishedAddonChannelNames = (beforeCache.vanishedAddonChannelNames +
                    vanishedAddonChannels(beforeCache.channels, activeRows)
                        .filter { row -> sources.none { it.id == row.playlistId } }.map { it.name }).distinct(),
            )
            val beforeRestore = _uiState.value
            val ids = beforeRestore.channels.mapTo(HashSet()) { it.id }
            val cached = diskRows.filter { it.isAddonChannel() && it.playlistId in permitted && it.id !in ids }
            if (cached.isNotEmpty()) _uiState.value = beforeRestore.copy(channels = beforeRestore.channels + cached)
            // A cached source can tune, but without a fresh manifest we cannot infer
            // paging capability or conclude a partial catalogue dropped channels.
            val load = loadAddonChannels(sources.filterNot { it.id in cachedSourceIds })
            currentCoroutineContext().ensureActive()
            if (owner != com.nuvio.app.features.profiles.ProfileRepository.activeProfileId) return@launch
            val current = _uiState.value
            val refreshed = mergeAddonChannels(
                existing = current.channels,
                addonChannels = addonChannelsToLiveTv(load.channels),
                failedSourceIds = load.failedSourceIds + cachedSourceIds.intersect(permitted),
            )
            val vanished = vanishedAddonChannels(current.channels, refreshed)
            val activeNames = refreshed.filter { it.isAddonChannel() }.mapTo(HashSet()) { it.name }
            val sourceLabels = sources.associate { it.id to it.displayName }
            _uiState.value = current.copy(
                channels = refreshed,
                addonChannelErrors = load.errors.map { (id, problem) ->
                    "${sourceLabels[id] ?: "Add-on"}: $problem"
                } + cachedSourceIds.intersect(permitted).map { id ->
                    "${sourceLabels[id] ?: "Add-on"}: Showing cached channels while the add-on manifest is unavailable."
                },
                vanishedAddonChannelNames = (current.vanishedAddonChannelNames + vanished.map { it.name })
                    .distinct().filterNot { it in activeNames },
            )
            val disabledIds = sources.filterNot { it.enabled }.mapTo(HashSet()) { it.id }
            val addonRows = refreshed.filter { it.isAddonChannel() } + diskRows.filter { it.playlistId in disabledIds }
            cachedAddonRows = addonRows
            val savedAt = Clock.System.now().toEpochMilliseconds()
            withContext(Dispatchers.Default) {
                addonCacheWriteMutex.withLock {
                    currentCoroutineContext().ensureActive()
                    LiveTvCacheStore.saveChannels(owner, "addon", savedAt, emptyList(), addonRows, addons = true)
                }
            }
            if (refreshed != current.channels) refreshEpg(force = false)
        }
    }

    fun addEpgSource(name: String?, url: String) {
        ensureLoaded()
        val normalized = tidyLiveTvLink(url)
        if (normalized.isBlank()) return
        val current = _uiState.value.epgSources
        if (current.any { it.url.equals(normalized, ignoreCase = true) }) return
        val source = LiveTvEpgSource(
            id = stableEpgSourceId(normalized, current.size),
            name = name?.trim()?.takeIf(String::isNotBlank) ?: epgSourceNameFromUrl(normalized),
            url = normalized,
        )
        updateEpgSources(current + source)
    }

    fun removeEpgSource(sourceId: String) {
        ensureLoaded()
        updateEpgSources(_uiState.value.epgSources.filterNot { it.id == sourceId })
    }

    fun setEpgSourceEnabled(sourceId: String, isEnabled: Boolean) {
        ensureLoaded()
        val current = _uiState.value.epgSources
        if (current.none { it.id == sourceId }) return
        updateEpgSources(current.map { source -> if (source.id == sourceId) source.copy(isEnabled = isEnabled) else source })
    }

    fun setEpgAutoDetectEnabled(enabled: Boolean) {
        ensureLoaded()
        if (_uiState.value.isEpgAutoDetectEnabled == enabled) return
        LiveTvStorage.saveEpgAutoDetectEnabled(enabled)
        _uiState.value = _uiState.value.copy(isEpgAutoDetectEnabled = enabled)
        refreshEpg(force = false)
    }

    /**
     * @param force an explicit refresh (the viewer asked). An automatic one is deferred
     *   while the player is on screen, because a guide download competing with the video
     *   shows up as a stutter in what they are watching.
     */
    fun refreshEpg(force: Boolean = true, includeChoices: Boolean = false) {
        ensureLoaded()
        if (!force && !includeChoices && LiveTvBackgroundWork.isPlayerOpen) {
            // Nothing is lost: the refresh runs the next time it is asked for, and the
            // guide already on screen stays usable.
            return
        }
        val state = _uiState.value
        val requests = buildEpgRequests(state)
        epgJob?.cancel()
        epgGuideCache.keys.retainAll(requests.map { it.cacheKey }.toSet())
        if (state.channels.isEmpty() || requests.isEmpty()) {
            _uiState.value = state.copy(
                epgPrograms = emptyMap(),
                epgChoices = emptyList(),
                isEpgLoading = false,
                epgErrorMessage = null,
            )
            return
        }

        if (!force && !includeChoices && applyRestoredEpg()) return
        val epgSignature = liveTvEpgSignature(state, requests)

        _uiState.value = state.copy(isEpgLoading = true, epgErrorMessage = null)
        val owner = com.nuvio.app.features.profiles.ProfileRepository.activeProfileId
        epgJob = scope.launch {
            val nowMillis = Clock.System.now().toEpochMilliseconds()
            val guides = mutableListOf<LiveTvEpgGuide>()
            val failedGuideNames = mutableListOf<String>()
            val results = requests.map { request ->
                val cached = epgGuideCache[request.cacheKey]
                    ?.takeIf { !force && nowMillis - it.loadedAtMillis < LIVE_TV_EPG_CACHE_TTL_MILLIS }
                if (cached != null) {
                    async { Result.success(cached.guide) }
                } else {
                    async { runCatching { withContext(Dispatchers.Default) { request.load(nowMillis) } } }
                }
            }.awaitAll()
            requests.zip(results).forEach { (request, result) ->
                result.fold(
                    onSuccess = { guide ->
                        if (epgGuideCache[request.cacheKey]?.guide !== guide) {
                            epgGuideCache[request.cacheKey] = LiveTvCachedEpgGuide(guide, nowMillis)
                        }
                        guides += if (request.cacheKey.startsWith("xmltv:")) guide.copy(
                            sourceKey = "${request.cacheKey.length}:${request.cacheKey.hashCode()}", sourceLabel = request.label,
                        ) else guide
                    },
                    onFailure = { error ->
                        if (error is CancellationException) throw error
                        failedGuideNames += request.label
                        log.w(error) { "Failed to load live TV guide ${request.label}" }
                    },
                )
            }
            val channels = _uiState.value.channels
            val assignments = _uiState.value.displayOverrides.channelEpgAssignments
            val (programs, choices) = withContext(Dispatchers.Default) {
                matchEpgToChannels(channels, guides, assignments) to guides.flatMap { it.choices() }
                    .distinctBy { it.id }.sortedWith(compareBy({ it.name.lowercase() }, { it.sourceLabel }))
            }
            if (owner != com.nuvio.app.features.profiles.ProfileRepository.activeProfileId) return@launch
            _uiState.value = _uiState.value.copy(
                epgPrograms = programs,
                epgChoices = choices,
                isEpgLoading = false,
                epgErrorMessage = if (failedGuideNames.isNotEmpty()) {
                    "Some guides could not be loaded: ${failedGuideNames.joinToString()}"
                } else {
                    null
                },
            )
            if (programs.isNotEmpty()) {
                com.nuvio.app.features.livetv.recording.LiveTvRecorder.syncSeries(programs)
                restoredEpg = LiveTvCachedEpg(epgSignature, nowMillis, programs)
                withContext(Dispatchers.Default) {
                    LiveTvCacheStore.saveEpg(owner, epgSignature, nowMillis, programs)
                }
            }
        }
    }

    private fun applyRestoredEpg(): Boolean {
        val state = _uiState.value
        val restored = restoredEpg ?: return false
        if (state.channels.isEmpty()) return false
        val requests = buildEpgRequests(state)
        if (requests.isEmpty()) return false
        if (restored.signature != liveTvEpgSignature(state, requests)) return false
        if (Clock.System.now().toEpochMilliseconds() - restored.savedAtMillis >= LIVE_TV_EPG_CACHE_TTL_MILLIS) return false
        _uiState.value = state.copy(
            epgPrograms = restored.programs,
            isEpgLoading = false,
            epgErrorMessage = null,
        )
        com.nuvio.app.features.livetv.recording.LiveTvRecorder.syncSeries(restored.programs)
        return true
    }

    private fun buildEpgRequests(state: LiveTvUiState): List<LiveTvEpgRequest> {
        val urls = linkedMapOf<String, String>()
        state.epgSources.filter { it.isEnabled }.forEach { source -> urls.getOrPut(source.url) { source.name } }
        if (state.isEpgAutoDetectEnabled) {
            detectedEpgUrls.forEach { url -> urls.getOrPut(url) { epgSourceNameFromUrl(url) } }
            if (state.xtreamSettings.isConfigured && state.xtreamSettings.isEnabled) {
                urls.getOrPut(xtreamEpgUrl(state.xtreamSettings)) { "Xtream" }
            }
        }
        return buildList {
            urls.forEach { (url, label) ->
                add(LiveTvEpgRequest(cacheKey = "xmltv:$url", label = label) { nowMillis -> fetchXmltvGuide(url, nowMillis) })
            }
            val stalkerSettings = state.stalkerSettings
            if (state.isEpgAutoDetectEnabled && stalkerSettings.isConfigured && stalkerSettings.isEnabled) {
                add(
                    LiveTvEpgRequest(
                        cacheKey = "stalker:${stalkerSettings.portalUrl}:${stalkerSettings.macAddress}",
                        label = "Stalker Portal",
                    ) { nowMillis ->
                        fetchStalkerEpgGuide(
                            settings = stalkerSettings,
                            windowStartMillis = nowMillis - LIVE_TV_EPG_PAST_WINDOW_MILLIS,
                            windowEndMillis = nowMillis + LIVE_TV_EPG_FUTURE_WINDOW_MILLIS,
                        )
                    },
                )
            }
        }
    }

    private fun updateEpgSources(sources: List<LiveTvEpgSource>) {
        LiveTvStorage.saveEpgSourcesBlob(encodeEpgSources(sources))
        _uiState.value = _uiState.value.copy(epgSources = sources)
        refreshEpg(force = false)
    }

    fun toggleFavoriteChannel(channelId: String) {
        ensureLoaded()
        val favorites = _uiState.value.favoriteChannelIds
            .let { current ->
                if (channelId in current) {
                    current - channelId
                } else {
                    current + channelId
                }
            }
        persistFavoriteChannelIds(favorites)
        _uiState.value = _uiState.value.copy(favoriteChannelIds = favorites)
    }

    fun markChannelWatched(channel: LiveTvChannel) {
        ensureLoaded()
        LiveTvStorage.saveLastWatchedChannelId(channel.id)
        val recents = (listOf(channel.id) + _uiState.value.recentChannelIds.filterNot { it == channel.id })
            .take(LIVE_TV_MAX_RECENT_CHANNELS)
        LiveTvStorage.saveRecentChannelIdsBlob(recents.joinToString("\n"))
        _uiState.value = _uiState.value.copy(
            lastWatchedChannelId = channel.id,
            recentChannelIds = recents,
        )
    }

    fun setChannelGridEnabled(enabled: Boolean) {
        ensureLoaded()
        LiveTvStorage.saveChannelViewMode(if (enabled) "grid" else "list")
        _uiState.value = _uiState.value.copy(isChannelGridEnabled = enabled)
    }

    fun clearRecentChannels() {
        ensureLoaded()
        LiveTvStorage.saveRecentChannelIdsBlob("")
        _uiState.value = _uiState.value.copy(recentChannelIds = emptyList())
    }

    /**
     * Hides a channel from the grid, or brings it back.
     *
     * Hiding is the viewer's own choice and lives beside their favourites: it is keyed
     * by channel id, so the same channel stays hidden after the playlist is reloaded,
     * and removing it from the grid is not the same as deleting it from the playlist.
     */
    @OptIn(ExperimentalUuidApi::class)
    fun saveCustomGroup(id: String?, name: String, channelIds: List<String>): String? {
        ensureLoaded()
        val label = name.trim().take(80)
        if (label.isEmpty()) return null
        val groups = _uiState.value.customGroups
        if (id != null && groups.none { it.id == id }) return null
        val group = LiveTvCustomGroup(id ?: "custom-${Uuid.random()}", label, channelIds.distinct())
        replaceCustomGroups(if (id == null) groups + group else groups.map { if (it.id == id) group else it })
        return group.id
    }

    fun removeCustomGroup(id: String) {
        ensureLoaded()
        replaceCustomGroups(_uiState.value.customGroups.filterNot { it.id == id })
    }

    fun moveCustomGroup(id: String, offset: Int) {
        ensureLoaded()
        val groups = _uiState.value.customGroups
        val from = groups.indexOfFirst { it.id == id }
        if (from < 0) return
        val reordered = liveTvMoveGroupItemTo(groups, from, from + offset)
        if (reordered !== groups) replaceCustomGroups(reordered)
    }

    fun addToCustomGroup(id: String, channelId: String): Boolean {
        ensureLoaded()
        val group = _uiState.value.customGroups.firstOrNull { it.id == id } ?: return false
        if (channelId in group.channelIds) return false
        return saveCustomGroup(id, group.name, group.channelIds + channelId) != null
    }

    private fun replaceCustomGroups(groups: List<LiveTvCustomGroup>) {
        LiveTvStorage.saveCustomGroupsBlob(Json.encodeToString(groups))
        _uiState.value = _uiState.value.copy(customGroups = groups)
    }

    fun setChannelHidden(channelId: String, hidden: Boolean) {
        ensureLoaded()
        if (channelId.isBlank()) return
        val current = _uiState.value.hiddenChannelIds
        val updated = if (hidden) current + channelId else current - channelId
        if (updated == current) return
        LiveTvStorage.saveHiddenChannelIdsBlob(updated.sorted().joinToString("\n"))
        _uiState.value = _uiState.value.copy(hiddenChannelIds = updated)
    }

    /** Hide a playlist for the active profile without disabling source refresh. */
    fun setPlaylistHidden(playlistId: String, hidden: Boolean) {
        ensureLoaded()
        if (_uiState.value.playlists.none { it.id == playlistId }) return
        val current = _uiState.value.hiddenPlaylistIds
        val updated = if (hidden) current + playlistId else current - playlistId
        if (updated == current) return
        LiveTvStorage.saveHiddenPlaylistIdsBlob(updated.sorted().joinToString("\n"))
        _uiState.value = _uiState.value.copy(hiddenPlaylistIds = updated)
    }

    /** Hides a group from the grid, or brings it back. Takes the group name as shown. */
    fun setGroupHidden(group: String, hidden: Boolean) {
        ensureLoaded()
        val name = group.trim()
        if (name.isBlank()) return
        val current = _uiState.value.hiddenGroupIds
        val updated = if (hidden) current + name else current - name
        if (updated == current) return
        LiveTvStorage.saveHiddenGroupIdsBlob(updated.sorted().joinToString("\n"))
        _uiState.value = _uiState.value.copy(hiddenGroupIds = updated)
    }

    /**
     * The viewer's own name for a channel, or null to go back to the provider's.
     *
     * A name that matches what the provider already sends is stored as no override at all:
     * keeping it would freeze the channel under the old name the moment the provider
     * corrects it, which is the opposite of what typing the same name meant.
     */
    fun setChannelNameOverride(channelId: String, name: String?) {
        ensureLoaded()
        if (channelId.isBlank()) return
        val trimmed = name?.trim()?.takeIf(String::isNotBlank)
        val current = _uiState.value.displayOverrides
        val providerName = _uiState.value.channels.firstOrNull { it.id == channelId }?.name
        val stored = trimmed?.takeIf { it != providerName }
        if (stored == current.channelNames[channelId]) return
        val updated = current.channelNames.toMutableMap().apply {
            if (stored == null) remove(channelId) else put(channelId, stored)
        }
        saveDisplayOverrides(current.copy(channelNames = updated))
    }

    /**
     * The viewer's own number for a channel, or null to clear it.
     *
     * A number is a direct-dial address: the reference lets a viewer jump to a number on
     * the remote, so a number that collides with another channel's would make one of them
     * unreachable. A duplicate is refused rather than stored and silently shadowed.
     */
    fun setChannelNumberOverride(channelId: String, number: Int?) {
        ensureLoaded()
        if (channelId.isBlank()) return
        val current = _uiState.value.displayOverrides
        val stored = number?.takeIf { it > 0 }
        val taken = stored != null && current.channelNumbers.any { (id, value) -> value == stored && id != channelId }
        if (taken) return
        if (stored == current.channelNumbers[channelId]) return
        val updated = current.channelNumbers.toMutableMap().apply {
            if (stored == null) remove(channelId) else put(channelId, stored)
        }
        saveDisplayOverrides(current.copy(channelNumbers = updated))
    }

    /** The viewer's own name for a group, or null to go back to the provider's. */
    fun setGroupNameOverride(groupId: String, name: String?) {
        ensureLoaded()
        if (groupId.isBlank()) return
        val trimmed = name?.trim()?.takeIf(String::isNotBlank)
        val current = _uiState.value.displayOverrides
        if (trimmed == current.groupNames[groupId]) return
        val updated = current.groupNames.toMutableMap().apply {
            if (trimmed == null) remove(groupId) else put(groupId, trimmed)
        }
        saveDisplayOverrides(current.copy(groupNames = updated))
    }

    /** A logo the viewer picked for a channel, or null to go back to the playlist's. */
    fun setChannelLogoOverride(channelId: String, logoUrl: String?) {
        ensureLoaded()
        if (channelId.isBlank()) return
        val trimmed = logoUrl?.trim()?.takeIf(String::isNotBlank)
        val current = _uiState.value.displayOverrides
        if (trimmed == current.channelLogos[channelId]) return
        val updated = current.channelLogos.toMutableMap().apply {
            if (trimmed == null) remove(channelId) else put(channelId, trimmed)
        }
        saveDisplayOverrides(current.copy(channelLogos = updated))
    }

    fun setChannelEpgAssignment(channelId: String, choiceId: String?) {
        ensureLoaded()
        val state = _uiState.value
        if (state.channels.none { it.id == channelId }) return
        if (choiceId != null && state.epgChoices.none { it.id == choiceId }) return
        val current = state.displayOverrides
        if (current.channelEpgAssignments[channelId] == choiceId) return
        val updated = current.channelEpgAssignments.toMutableMap().apply {
            if (choiceId == null) remove(channelId) else put(channelId, choiceId)
        }
        saveDisplayOverrides(current.copy(channelEpgAssignments = updated))
        _uiState.value = _uiState.value.copy(epgPrograms = _uiState.value.epgPrograms - channelId)
        refreshEpg(force = false, includeChoices = true)
    }

    /** How provider decoration is stripped from the names the viewer has not named themselves. */
    fun setNameCleaning(cleaning: ChannelNameCleaning) {
        ensureLoaded()
        if (cleaning == _uiState.value.nameCleaning) return
        LiveTvStorage.saveChannelNameCleaningBlob(ChannelDisplayOverridesCodec.encodeCleaning(cleaning))
        _uiState.value = _uiState.value.copy(nameCleaning = cleaning)
    }

    /** Forgets every rename, number, group name and logo the viewer set. */
    fun resetDisplayOverrides() {
        ensureLoaded()
        if (_uiState.value.displayOverrides == ChannelDisplayOverrides()) return
        saveDisplayOverrides(ChannelDisplayOverrides())
    }

    /**
     * Hides every group whose name carries [tag] - "US", "4K", "NEWS" - or shows it again.
     *
     * One switch for many groups: a playlist with a hundred regional variants is not
     * something a viewer wants to hide group by group.
     */
    fun setGroupTagHidden(tag: String, hidden: Boolean) {
        ensureLoaded()
        val key = tag.trim()
        if (key.isBlank()) return
        val current = _uiState.value.hiddenGroupTags
        val equivalent = current.filter { LiveTvGroupTags.normalize(it) == LiveTvGroupTags.normalize(key) }.toSet()
        val updated = if (hidden) current + key else current - equivalent
        if (updated == current) return
        LiveTvStorage.saveHiddenGroupTagsBlob(updated.sorted().joinToString("\n"))
        _uiState.value = _uiState.value.copy(hiddenGroupTags = updated)
    }

    /** Shows every group tag again. */
    fun clearGroupTagFilters() {
        ensureLoaded()
        if (_uiState.value.hiddenGroupTags.isEmpty()) return
        LiveTvStorage.saveHiddenGroupTagsBlob("")
        _uiState.value = _uiState.value.copy(hiddenGroupTags = emptySet())
    }

    /**
     * How the list is ordered. Playlist order is the provider's own, which is the only
     * one that is not a guess about what the viewer meant.
     */
    fun setChannelSort(sort: LiveTvChannelSort) {
        ensureLoaded()
        if (sort == _uiState.value.channelSort) return
        LiveTvStorage.saveChannelSort(sort.name)
        _uiState.value = _uiState.value.copy(channelSort = sort)
    }

    private fun saveDisplayOverrides(overrides: ChannelDisplayOverrides) {
        LiveTvStorage.saveChannelDisplayOverridesBlob(ChannelDisplayOverridesCodec.encode(overrides))
        _uiState.value = _uiState.value.copy(displayOverrides = overrides)
    }

    /** Brings one hidden channel back from the settings list. */
    fun showChannel(channelId: String) = setChannelHidden(channelId, hidden = false)

    /** Brings one hidden group back from the settings list. */
    fun showGroup(group: String) = setGroupHidden(group, hidden = false)

    /** Brings back every channel and group the viewer had hidden. */
    fun showAllHiddenChannels() {
        ensureLoaded()
        val state = _uiState.value
        if (state.hiddenChannelIds.isEmpty() && state.hiddenGroupIds.isEmpty() &&
            state.hiddenPlaylistIds.isEmpty() && state.hiddenGroupTags.isEmpty()) return
        LiveTvStorage.saveHiddenChannelIdsBlob("")
        LiveTvStorage.saveHiddenGroupIdsBlob("")
        LiveTvStorage.saveHiddenPlaylistIdsBlob("")
        LiveTvStorage.saveHiddenGroupTagsBlob("")
        _uiState.value = state.copy(
            hiddenChannelIds = emptySet(), hiddenGroupIds = emptySet(),
            hiddenPlaylistIds = emptySet(), hiddenGroupTags = emptySet(),
        )
    }

    private fun loadRecentChannelIds(): List<String> =
        LiveTvStorage.loadRecentChannelIdsBlob()
            .orEmpty()
            .lineSequence()
            .map(String::trim)
            .filter(String::isNotBlank)
            .distinct()
            .take(LIVE_TV_MAX_RECENT_CHANNELS)
            .toList()

    private fun publishNavigationVisibility() {
        LiveTvStorage.publishNavigationVisibility(_uiState.value.showInNavigation)
    }

    private fun loadSavedPlaylists(): List<LiveTvPlaylist> {
        val saved = decodePlaylists(LiveTvStorage.loadPlaylistsBlob().orEmpty())
        if (saved.isNotEmpty()) return saved

        val legacyUrl = LiveTvStorage.loadPlaylistUrl()?.trim().orEmpty()
        return if (legacyUrl.isBlank()) emptyList() else listOf(createUrlPlaylist(legacyUrl))
    }

    private fun persistPlaylists(playlists: List<LiveTvPlaylist>) {
        LiveTvStorage.savePlaylistsBlob(encodePlaylists(playlists))
        LiveTvStorage.savePlaylistUrl(playlists.firstUrlSource())
    }

    private fun loadFavoriteChannelIds(): Set<String> =
        LiveTvStorage.loadFavoriteChannelIdsBlob()
            .orEmpty()
            .lineSequence()
            .map(String::trim)
            .filter(String::isNotBlank)
            .toSet()

    private fun persistFavoriteChannelIds(channelIds: Set<String>) {
        LiveTvStorage.saveFavoriteChannelIdsBlob(channelIds.sorted().joinToString("\n"))
    }

    /**
     * The agent a media player presents when a playlist's provider refuses the browser one.
     *
     * Some panels answer a browser's User-Agent with a web page or a flat 403 but serve the
     * list to a player. Trying it as a second attempt, and remembering what worked, is what
     * the reference does - and it turns "this link does not work" into a working playlist
     * without the viewer having to find out which agent their provider wants.
     */
    internal const val LIVE_TV_PLAYER_USER_AGENT = "VLC/3.0.20 LibVLC/3.0.20"

    /**
     * Downloads a playlist, trying a second User-Agent when the first reply is not a playlist.
     *
     * The browser agent goes first because most providers expect it. When the answer comes
     * back as a web page, a login form or a video file rather than a channel list, the same
     * link is asked once more as a media player would ask. Whatever the playlist's own
     * agent is set to is always tried first and never replaced; the fallback only applies
     * when the playlist has no agent of its own, so a viewer who typed one keeps it.
     */
    private suspend fun downloadPlaylistPayload(playlist: LiveTvPlaylist): Pair<String, String> {
        var finalUrl = playlist.source
        val firstAgent = playlist.userAgent.trim().ifBlank { LIVE_TV_PLAYLIST_DEFAULT_USER_AGENT }
        val result = fetchLiveTvPlaylistWithFallback(
            firstAgent = firstAgent,
            fallbackAgent = LIVE_TV_PLAYER_USER_AGENT.takeIf { playlist.userAgent.isBlank() },
        ) { agent ->
            val download = liveTvFetchPlaylist(url = playlist.source, userAgent = agent, followLandingLink = true)
            finalUrl = download.finalUrl
            download.body
        }
        currentCoroutineContext().ensureActive()
        if (result.usedFallback) rememberPlaylistFallbackAgent(playlist, LIVE_TV_PLAYER_USER_AGENT)
        return result.body to finalUrl
    }

    /** Stores the agent a playlist's provider turned out to accept. */
    private fun rememberPlaylistFallbackAgent(source: LiveTvPlaylist, agent: String) {
        val current = _uiState.value.playlists
        fun stillMatches(playlist: LiveTvPlaylist) = playlist.id == source.id && playlist.source == source.source && playlist.userAgent.isBlank()
        if (current.none(::stillMatches)) return
        val updated = current.map { playlist ->
            if (stillMatches(playlist)) playlist.copy(userAgent = agent) else playlist
        }
        persistPlaylists(updated)
        _uiState.value = _uiState.value.copy(playlists = updated)
    }
}

private fun decodeChannelSort(raw: String?): LiveTvChannelSort =
    LiveTvChannelSort.entries.firstOrNull { it.name == raw } ?: LiveTvChannelSort.PLAYLIST

private const val LIVE_TV_MAX_RECENT_CHANNELS = 30

/** Reads a newline separated stored set, ignoring blank lines. */
private fun readStoredLineSet(blob: String?): Set<String> =
    blob.orEmpty()
        .lineSequence()
        .map(String::trim)
        .filter(String::isNotBlank)
        .toSet()

private const val LIVE_TV_EPG_CACHE_TTL_MILLIS = 24L * 60L * 60L * 1000L

private fun liveTvEpgSignature(state: LiveTvUiState, requests: List<LiveTvEpgRequest>): String =
    liveTvChannelSourceSignature(state) + "#${LIVE_TV_EPG_PAST_WINDOW_MILLIS}#" +
        state.displayOverrides.channelEpgAssignments.hashCode() + "#" +
        requests.joinToString("|") { it.cacheKey }.let { "${it.length}:${it.hashCode()}" }

internal data class LiveTvCachedEpgGuide(
    val guide: LiveTvEpgGuide,
    val loadedAtMillis: Long,
)

internal class LiveTvEpgRequest(
    val cacheKey: String,
    val label: String,
    val load: suspend (Long) -> LiveTvEpgGuide,
)

internal fun parseM3uEpgUrls(payload: String): List<String> = LiveTvPlaylistFormats.parse(payload).epgUrls

/**
 * Reads [payload] into channels, through the shared parser in [M3uParser].
 *
 * The parser itself knows the format; this only maps its entries onto this module's
 * channel model - identity, playlist attribution and the default request headers a
 * stream expects when the playlist says nothing.
 */
internal fun parseM3uPlaylist(
    payload: String,
    playlist: LiveTvPlaylist? = null,
): List<LiveTvChannel> = LiveTvPlaylistFormats.parse(payload).toChannels(playlist)

private fun ParsedM3uPlaylist.toChannels(playlist: LiveTvPlaylist?, forceHls: Boolean = false): List<LiveTvChannel> {
    val seen = HashSet<ParsedM3uChannel>(channels.size)
    val mapped = ArrayList<LiveTvChannel>(channels.size)
    channels.forEach { entry ->
        // Only exact repeats collapse. The same URL can represent distinct groups,
        // guide identities or request headers and must not silently lose those rows.
        if (entry.streamUrl.isBlank() || !seen.add(entry)) return@forEach
        mapped += LiveTvChannel(
            id = stableChannelId(entry.streamUrl, mapped.size),
            name = entry.name,
            streamUrl = entry.streamUrl,
            logoUrl = entry.logoUrl,
            group = entry.group,
            playlistId = playlist?.id,
            playlistName = playlist?.name,
            // The channel's own headers win, then the playlist's User-Agent, then the
            // agent a live stream opens with by default.
            headers = if (playlist != null && playlist.effectiveUserAgent.isNotBlank() &&
                "User-Agent" !in entry.headers
            ) {
                defaultLiveTvStreamHeaders(entry.streamUrl) +
                    ("User-Agent" to playlist.effectiveUserAgent) +
                    entry.headers
            } else {
                defaultLiveTvStreamHeaders(entry.streamUrl) + entry.headers
            },
            streamType = if (forceHls) "hls" else entry.streamType,
            epgId = entry.epgId,
            channelNumber = entry.channelNumber,
            catchup = entry.catchup,
            drm = entry.drm?.toPlaybackDrm(),
        )
    }
    return mapped
}

private fun createUrlPlaylist(url: String, customName: String? = null): LiveTvPlaylist =
    LiveTvPlaylist(
        id = stablePlaylistId(url, 0),
        name = customName?.trim()?.takeIf(String::isNotBlank) ?: playlistNameFromUrl(url),
        type = LiveTvPlaylistType.Url,
        source = url,
    )

private fun playlistNameFromUrl(url: String): String {
    val trimmed = url.trim()
    val fileName = trimmed
        .substringBefore('?')
        .substringAfterLast('/')
        .substringBeforeLast('.', missingDelimiterValue = "")
        .trim()
    if (fileName.isNotBlank()) return fileName

    return trimmed
        .substringAfter("://", missingDelimiterValue = trimmed)
        .substringBefore('/')
        .trim()
        .ifBlank { "M3U playlist" }
}

private fun List<LiveTvPlaylist>.firstUrlSource(): String =
    firstOrNull { it.type == LiveTvPlaylistType.Url }?.source.orEmpty()

private fun List<LiveTvPlaylist>.firstEnabledUrlSource(): String =
    firstOrNull { it.isEnabled && it.type == LiveTvPlaylistType.Url }?.source.orEmpty()

private fun decodePlaylistEnabled(value: String?): Boolean =
    value?.equals("false", ignoreCase = true) != true

private const val playlistRecordSeparator = "\u001E"
private const val playlistFieldSeparator = "\u001F"

private fun encodePlaylists(playlists: List<LiveTvPlaylist>): String =
    playlists.joinToString(playlistRecordSeparator) { playlist ->
        listOf(
            playlist.id,
            playlist.name,
            playlist.type.name,
            playlist.source,
            playlist.isEnabled.toString(),
            playlist.userAgent,
        ).joinToString(playlistFieldSeparator) { escapePlaylistField(it) }
    }

private fun decodePlaylists(blob: String): List<LiveTvPlaylist> =
    blob
        .split(playlistRecordSeparator)
        .mapNotNull { record ->
            if (record.isBlank()) return@mapNotNull null
            val fields = record.split(playlistFieldSeparator).map(::unescapePlaylistField)
            val type = fields.getOrNull(2)?.let { raw ->
                runCatching { LiveTvPlaylistType.valueOf(raw) }.getOrNull()
            } ?: return@mapNotNull null
            LiveTvPlaylist(
                id = fields.getOrNull(0)?.takeIf(String::isNotBlank) ?: return@mapNotNull null,
                name = fields.getOrNull(1)?.takeIf(String::isNotBlank) ?: "M3U playlist",
                type = type,
                source = fields.getOrNull(3)?.takeIf(String::isNotBlank) ?: return@mapNotNull null,
                isEnabled = decodePlaylistEnabled(fields.getOrNull(4)),
                // Optional: a list saved before this field existed has five columns, and
                // reads back with no agent rather than being dropped.
                userAgent = fields.getOrNull(5).orEmpty(),
            )
        }

private fun escapePlaylistField(value: String): String =
    value
        .replace("%", "%25")
        .replace(playlistRecordSeparator, "%1E")
        .replace(playlistFieldSeparator, "%1F")

private fun unescapePlaylistField(value: String): String =
    value
        .replace("%1F", playlistFieldSeparator)
        .replace("%1E", playlistRecordSeparator)
        .replace("%25", "%")

private fun encodeEpgSources(sources: List<LiveTvEpgSource>): String =
    sources.joinToString(playlistRecordSeparator) { source ->
        listOf(
            source.id,
            source.name,
            source.url,
            source.isEnabled.toString(),
        ).joinToString(playlistFieldSeparator) { escapePlaylistField(it) }
    }

private fun decodeEpgSources(blob: String): List<LiveTvEpgSource> =
    blob
        .split(playlistRecordSeparator)
        .mapNotNull { record ->
            if (record.isBlank()) return@mapNotNull null
            val fields = record.split(playlistFieldSeparator).map(::unescapePlaylistField)
            val url = fields.getOrNull(2)?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            LiveTvEpgSource(
                id = fields.getOrNull(0)?.takeIf(String::isNotBlank) ?: return@mapNotNull null,
                name = fields.getOrNull(1)?.takeIf(String::isNotBlank) ?: epgSourceNameFromUrl(url),
                url = url,
                isEnabled = decodePlaylistEnabled(fields.getOrNull(3)),
            )
        }

private fun epgSourceNameFromUrl(url: String): String {
    val trimmed = url.trim()
    val fileName = trimmed
        .substringBefore('?')
        .substringAfterLast('/')
        .removeSuffix(".gz")
        .removeSuffix(".GZ")
        .substringBeforeLast('.', missingDelimiterValue = "")
        .trim()
    if (fileName.isNotBlank() && !fileName.equals("xmltv", ignoreCase = true)) return fileName

    return trimmed
        .substringAfter("://", missingDelimiterValue = trimmed)
        .substringBefore('/')
        .trim()
        .ifBlank { "EPG" }
}

private fun stableEpgSourceId(source: String, index: Int): String =
    "epg:${source.hashCode().toUInt().toString(16)}:$index"

private fun stableChannelId(streamUrl: String, index: Int): String =
    "live:${streamUrl.hashCode().toUInt().toString(16)}:$index"

private fun stablePlaylistId(source: String, index: Int): String =
    "playlist:${source.hashCode().toUInt().toString(16)}:$index"
