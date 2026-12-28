package com.nuvio.app.features.livetv

import com.nuvio.app.core.storage.AppFileCache
import com.nuvio.app.features.player.PlaybackDrm
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private fun channelsCachePath(profileId: Int, addons: Boolean) =
    "live_tv/profile_$profileId/${if (addons) "addon-channels" else "channels"}.json"
private fun epgCachePath(profileId: Int) = "live_tv/profile_$profileId/epg.json"

private val liveTvCacheJson = Json {
    ignoreUnknownKeys = true
}

@Serializable
private data class CachedLiveTvChannel(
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
    val channelNumber: Int? = null,
    /**
     * Archive metadata. Optional with a null default so a cache written before
     * catch-up support still decodes; the channel simply has no archive until the
     * playlist is next refreshed.
     */
    val catchup: CachedLiveTvCatchup? = null,
    val drm: PlaybackDrm? = null,
)

@Serializable
private data class CachedLiveTvCatchup(
    val type: String,
    val source: String? = null,
    val days: Int = 1,
    val correctionHours: Double = 0.0,
)

@Serializable
private data class CachedLiveTvChannelsPayload(
    val signature: String,
    val savedAtMillis: Long,
    val epgUrls: List<String> = emptyList(),
    val channels: List<CachedLiveTvChannel> = emptyList(),
)

@Serializable
private data class CachedLiveTvProgram(
    val title: String,
    val startMillis: Long,
    val endMillis: Long,
    val description: String? = null,
    val category: String? = null,
    val subTitle: String? = null,
    val episode: String? = null,
    val isNew: Boolean = false,
)

@Serializable
private data class CachedLiveTvEpgPayload(
    val signature: String,
    val savedAtMillis: Long,
    val programs: Map<String, List<CachedLiveTvProgram>> = emptyMap(),
)

internal class LiveTvCachedChannels(
    val signature: String,
    val savedAtMillis: Long,
    val epgUrls: List<String>,
    val channels: List<LiveTvChannel>,
)

internal class LiveTvCachedEpg(
    val signature: String,
    val savedAtMillis: Long,
    val programs: Map<String, List<LiveTvEpgProgram>>,
)

internal object LiveTvCacheStore {
    fun loadChannels(profileId: Int, addons: Boolean = false): LiveTvCachedChannels? = runCatching {
        val payload = AppFileCache.read(channelsCachePath(profileId, addons))?.takeIf(String::isNotBlank) ?: return null
        val decoded = liveTvCacheJson.decodeFromString<CachedLiveTvChannelsPayload>(payload)
        LiveTvCachedChannels(
            signature = decoded.signature,
            savedAtMillis = decoded.savedAtMillis,
            epgUrls = decoded.epgUrls,
            channels = decoded.channels.map { channel ->
                LiveTvChannel(
                    id = channel.id,
                    name = channel.name,
                    streamUrl = channel.streamUrl,
                    logoUrl = channel.logoUrl,
                    group = channel.group,
                    playlistId = channel.playlistId,
                    playlistName = channel.playlistName,
                    headers = channel.headers,
                    streamType = channel.streamType,
                    stalkerCommand = channel.stalkerCommand,
                    epgId = channel.epgId,
                    channelNumber = channel.channelNumber,
                    drm = channel.drm,
                    catchup = channel.catchup?.let {
                        LiveTvCatchup(
                            type = it.type,
                            source = it.source,
                            days = it.days,
                            correctionHours = it.correctionHours,
                        )
                    },
                )
            },
        )
    }.getOrNull()

    fun saveChannels(profileId: Int, signature: String, savedAtMillis: Long, epgUrls: List<String>, channels: List<LiveTvChannel>, addons: Boolean = false) {
        runCatching {
            val payload = CachedLiveTvChannelsPayload(
                signature = signature,
                savedAtMillis = savedAtMillis,
                epgUrls = epgUrls,
                channels = channels.map { channel ->
                    CachedLiveTvChannel(
                        id = channel.id,
                        name = channel.name,
                        streamUrl = channel.streamUrl,
                        logoUrl = channel.logoUrl,
                        group = channel.group,
                        playlistId = channel.playlistId,
                        playlistName = channel.playlistName,
                        headers = channel.headers,
                        streamType = channel.streamType,
                        stalkerCommand = channel.stalkerCommand,
                        epgId = channel.epgId,
                        channelNumber = channel.channelNumber,
                        drm = channel.drm,
                        catchup = channel.catchup?.let {
                            CachedLiveTvCatchup(
                                type = it.type,
                                source = it.source,
                                days = it.days,
                                correctionHours = it.correctionHours,
                            )
                        },
                    )
                },
            )
            AppFileCache.write(channelsCachePath(profileId, addons), liveTvCacheJson.encodeToString(payload))
        }
    }

    fun loadEpg(profileId: Int): LiveTvCachedEpg? = runCatching {
        val payload = AppFileCache.read(epgCachePath(profileId))?.takeIf(String::isNotBlank) ?: return null
        val decoded = liveTvCacheJson.decodeFromString<CachedLiveTvEpgPayload>(payload)
        LiveTvCachedEpg(
            signature = decoded.signature,
            savedAtMillis = decoded.savedAtMillis,
            programs = decoded.programs.mapValues { (_, programs) ->
                programs.map { program ->
                    LiveTvEpgProgram(
                        title = program.title,
                        startMillis = program.startMillis,
                        endMillis = program.endMillis,
                        description = program.description,
                        category = program.category,
                        subTitle = program.subTitle,
                        episode = program.episode,
                        isNew = program.isNew,
                    )
                }
            },
        )
    }.getOrNull()

    fun saveEpg(profileId: Int, signature: String, savedAtMillis: Long, programs: Map<String, List<LiveTvEpgProgram>>) {
        runCatching {
            val payload = CachedLiveTvEpgPayload(
                signature = signature,
                savedAtMillis = savedAtMillis,
                programs = programs.mapValues { (_, list) ->
                    list.map { program ->
                        CachedLiveTvProgram(
                            title = program.title,
                            startMillis = program.startMillis,
                            endMillis = program.endMillis,
                            description = program.description,
                            category = program.category,
                            subTitle = program.subTitle,
                            episode = program.episode,
                            isNew = program.isNew,
                        )
                    }
                },
            )
            AppFileCache.write(epgCachePath(profileId), liveTvCacheJson.encodeToString(payload))
        }
    }
}

/**
 * Bumped when the channel list is read differently, so lists saved by an older version are
 * loaded again (5: retain distinct playlist entries that share a stream URL).
 */
private const val ChannelsCacheFormat = 7

internal fun liveTvChannelSourceSignature(state: LiveTvUiState): String = buildString {
    append("v").append(ChannelsCacheFormat).append(';')
    state.playlists.filter { it.isEnabled }.forEach { playlist ->
        append(playlist.id).append('|').append(playlist.type.name).append('|')
        append(playlist.source.length).append(':').append(playlist.source.hashCode())
        // The agent a playlist's channels open with is part of what the list contains, so
        // changing it has to rebuild them - a cache that ignored it would keep handing
        // back a channel list that still carries the agent that did not work.
        append('|').append(playlist.userAgent.hashCode()).append(';')
    }
    val xtream = state.xtreamSettings
    if (xtream.isConfigured && xtream.isEnabled) {
        append("x|").append(xtream.serverUrl).append('|').append(xtream.username).append('|')
        append(xtream.password.hashCode()).append(';')
    }
    val stalker = state.stalkerSettings
    if (stalker.isConfigured && stalker.isEnabled) {
        append("s|").append(stalker.portalUrl).append('|').append(stalker.macAddress).append('|')
        append(stalker.username).append(';')
    }
}.let { raw -> "${raw.length}:${raw.hashCode()}" }
