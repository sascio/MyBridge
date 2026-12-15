package com.nuvio.app.features.livetv.addon

import co.touchlab.kermit.Logger
import com.nuvio.app.features.addons.buildAddonResourceUrl
import com.nuvio.app.features.addons.fetchAddonResponseText
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.StreamParser
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException

/**
 * Finds a playable link for an addon Live TV channel, at the moment it is tuned in.
 *
 * Addon channels are loaded with no stream URL, and that is deliberate: a live link from
 * an addon is short-lived - often seconds - so one stored at load time would be dead by
 * the time anybody watched. The channel list stays cheap and stable; the link is fetched
 * when a viewer actually asks for it.
 *
 * The cost is that tuning in takes a round trip. That is the same trade the guides make,
 * and it buys a channel list that does not decay.
 */

/** One link an addon offered for a channel. */
internal data class AddonChannelStream(
    val url: String,
    val headers: Map<String, String>,
    val label: String,
    val qualityValue: Int,
)

/** The outcome of resolving a channel, kept explicit so the UI can explain each case. */
internal sealed interface AddonChannelResolution {
    data class Playable(val streams: List<AddonChannelStream>) : AddonChannelResolution

    /**
     * The addon answered, but with nothing playable.
     *
     * Distinct from a failure because it is not an error in the app and retrying will not
     * help: the provider simply has no stream for this channel right now.
     */
    data class Unavailable(val message: String) : AddonChannelResolution

    /** The request itself failed - offline, addon removed, refused. */
    data class Failed(val message: String) : AddonChannelResolution
}

internal object AddonChannelStreamResolver {

    private val log = Logger.withTag("LiveTvAddonStreams")

    /**
     * How long a resolved link is reused.
     *
     * Short, because live links expire; long enough that zapping past a channel and back
     * does not re-fetch, and that the several streams a player might request for one
     * channel share one answer. The reference uses the same figure.
     */
    private const val CACHE_TTL_MS = 90_000L

    /** Only a handful of channels are ever tuned within a cache window. */
    private const val CACHE_LIMIT = 32
    private const val NO_STREAM = "This channel has no playable stream right now. Try again later."

    private val cache = mutableMapOf<String, CachedStreams>()

    private data class CachedStreams(val atMillis: Long, val streams: List<AddonChannelStream>)

    /**
     * Resolves [channel] to playable links, using a recent answer when there is one.
     *
     * @param manifestUrl the addon's own manifest URL, as recorded on the channel.
     * @param upstreamId the channel's id inside that addon.
     * @param type the catalog type the channel came from (normally "tv").
     */
    internal suspend fun resolve(
        channelId: String,
        manifestUrl: String,
        upstreamId: String,
        type: String,
        forceRefresh: Boolean = false,
        profileId: Int,
    ): AddonChannelResolution {
        val now = nowMillis()
        val key = "$profileId|$channelId"
        if (!forceRefresh) {
            cache[key]?.let { cached ->
                if (now - cached.atMillis < CACHE_TTL_MS) {
                    return if (cached.streams.isEmpty()) AddonChannelResolution.Unavailable(NO_STREAM)
                    else AddonChannelResolution.Playable(cached.streams)
                }
            }
        }

        val url = buildAddonResourceUrl(
            manifestUrl = manifestUrl,
            resource = "stream",
            type = type,
            id = upstreamId,
        )
        val streams = runCatching {
            val payload = fetchAddonResponseText(url = url, forceRefresh = forceRefresh)
            StreamParser.parse(
                payload = payload,
                addonName = "",
                addonId = manifestUrl,
                addonLogo = null,
            )
        }.fold(
            onSuccess = { parsed -> toPlayableStreams(parsed) },
            onFailure = { error ->
                if (error is CancellationException) throw error
                log.w(error) { "Failed to resolve addon channel stream" }
                return AddonChannelResolution.Failed(describeAddonFailure(error))
            },
        )

        if (streams.isEmpty()) {
            // The addon answered with nothing a player can use. Cached as well, so a
            // channel with no stream is not re-asked on every zap - the answer will not
            // have changed in ninety seconds.
            cache[key] = CachedStreams(now, emptyList())
            return AddonChannelResolution.Unavailable(
                NO_STREAM,
            )
        }
        cache[key] = CachedStreams(now, streams)
        if (cache.size > CACHE_LIMIT) {
            // Drop the oldest rather than clearing: the channel the viewer is on is
            // probably in here, and a full clear would re-fetch it on the next request.
            cache.entries
                .sortedBy { it.value.atMillis }
                .take(cache.size - CACHE_LIMIT)
                .forEach { cache.remove(it.key) }
        }
        return AddonChannelResolution.Playable(streams)
    }

    internal fun clearCache() {
        cache.clear()
    }

    /**
     * Wall-clock time, not elapsed time.
     *
     * A single monotonic mark measures "since the mark was taken" and never advances
     * between calls, so a cache keyed on it would never expire - live links would be
     * reused indefinitely, which is exactly the failure this cache must not cause.
     */
    private fun nowMillis(): Long = Clock.System.now().toEpochMilliseconds()

    /**
     * Keeps only the entries a Live TV player can actually open.
     *
     * `externalUrl` is normally the provider's web page rather than a video, so handing it
     * to the player produces a decode failure instead of a channel. Only a direct `url`
     * will play.
     *
     * Sorted so the best link plays by default: an addon commonly returns the same
     * channel at several bitrates, and taking the first one offered would often play the
     * 480p copy. StreamBridge's stream model has no numeric quality field, so the ranking
     * comes from the resolution the label advertises - which is where an addon puts it,
     * because that is what the viewer reads.
     */
    private fun toPlayableStreams(streams: List<StreamItem>): List<AddonChannelStream> =
        streams.mapNotNull { stream ->
            val url = stream.url
                ?.takeIf { it.startsWith("http", ignoreCase = true) }
                ?: return@mapNotNull null
            val label = stream.name ?: stream.title ?: "Source"
            AddonChannelStream(
                url = url,
                headers = stream.behaviorHints.proxyHeaders?.request.orEmpty(),
                label = label,
                qualityValue = advertisedQuality(label),
            )
        }.sortedByDescending { it.qualityValue }

    /**
     * The resolution a stream's label advertises, as a comparable number.
     *
     * Real addons spell it every way - `1080p`, `FHD`, `4K`, bare `2160` - and often
     * inside a longer label such as `Sky Sports FHD | 50fps`. An unrecognised label
     * scores zero, which sorts last but does not exclude it: a link with an unhelpful
     * name is still better than no channel.
     */
    internal fun advertisedQuality(label: String): Int {
        QUALITY_MARKERS.forEach { (value, pattern) ->
            if (pattern.containsMatchIn(label)) return value
        }
        return 0
    }

    /**
     * Markers in descending order of resolution, so `FHD 1080` scores as full HD rather
     * than as plain HD.
     *
     * The `\W` guards around the two-letter words stop `HD` matching inside an
     * unrelated name, while the extra `\d` alternative keeps provider quality suffixes
     * such as `HD2` and `SD1` counting - those are how many providers name their
     * higher-tier copies of the same channel, so failing to rank them would pick an
     * arbitrary one. `SportsHD` deliberately does *not* match: a name is not a claim
     * about quality, and guessing there would rank the wrong channel.
     */
    private val QUALITY_MARKERS: List<Pair<Int, Regex>> = listOf(
        2160 to Regex("""4k|2160|uhd|ultra ?hd""", RegexOption.IGNORE_CASE),
        1440 to Regex("""1440|2k""", RegexOption.IGNORE_CASE),
        1080 to Regex("""1080|fhd|full ?hd""", RegexOption.IGNORE_CASE),
        720 to Regex("""720|(?:^|\W)hd(?:\W|\d|$)|hdtv""", RegexOption.IGNORE_CASE),
        480 to Regex("""480|576|(?:^|\W)sd(?:\W|\d|$)""", RegexOption.IGNORE_CASE),
    )
}
