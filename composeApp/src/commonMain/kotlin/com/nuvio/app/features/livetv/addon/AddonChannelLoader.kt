package com.nuvio.app.features.livetv.addon

import com.nuvio.app.features.catalog.fetchCatalogPage
import com.nuvio.app.features.home.MetaPreview
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * Loads the channels behind [sources].
 *
 * Each source is fetched through the app's ordinary catalog path, so an addon's Live TV
 * catalogue is read with the same caching, retry and transport the rest of the app
 * uses for that addon - including whatever base URL its manifest resolved to. There is
 * deliberately no second HTTP stack for Live TV catalogues.
 *
 * A source that fails contributes an error and no channels; the others still load. One
 * broken addon must never empty the guide.
 */
internal suspend fun loadAddonChannels(
    sources: List<AddonChannelSource>,
): AddonChannelLoad {
    val enabled = sources.filter { it.enabled && it.manifestUrl.isNotBlank() && it.catalogId.isNotBlank() }
    if (enabled.isEmpty()) return AddonChannelLoad()

    val results = coroutineScope {
        enabled.map { source ->
            async {
                val items = LinkedHashMap<String, MetaPreview>()
                var skip = 0
                var failure: Throwable? = null
                for (pageIndex in 0 until MAX_CATALOG_PAGES) {
                    val page = try {
                        fetchCatalogPage(source.manifestUrl, LIVE_TV_TYPE, source.catalogId,
                            skip = skip, forceRefresh = true)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        failure = error
                        break
                    }
                    val previousSize = items.size
                    page.items.forEach { if (it.id !in items) items[it.id] = it }
                    val next = page.nextSkip ?: break
                    if (items.size == previousSize || next <= skip || (!source.supportsSkip && page.rawItemCount < 100)) break
                    skip = next
                }
                Triple(source, items.values, failure)
            }
        }.awaitAll()
    }

    val channels = ArrayList<AddonChannel>()
    val errors = LinkedHashMap<String, String>()
    val counts = HashMap<String, Int>()
    val failed = HashSet<String>()
    results.forEach { (source, items, error) ->
        channels += items.map { it.toAddonChannel(source) }
        counts[source.id] = items.size
        if (error != null) {
            failed += source.id
            errors[source.id] = describeAddonFailure(error)
        } else if (items.isEmpty()) {
            errors[source.id] = "This Live TV catalogue returned no channels."
        }
    }
    return AddonChannelLoad(channels, errors, counts, failed)
}

private const val MAX_CATALOG_PAGES = 5

/**
 * A catalogue entry as a channel.
 *
 * The stream is deliberately not resolved here: live links expire, so resolving one at
 * load time would guarantee a dead link by the time the viewer opens it. The catalogue
 * gives the identity; the stream is looked up on tune-in - the same split the reference
 * implementation makes.
 */
private fun MetaPreview.toAddonChannel(source: AddonChannelSource) = AddonChannel(
    id = id,
    name = name.ifBlank { "Channel" },
    logoUrl = logo ?: poster,
    description = description,
    sourceId = source.id,
    manifestUrl = source.manifestUrl,
    addonName = source.addonName,
    catalogId = source.catalogId,
)

/**
 * A failure a viewer can act on.
 *
 * The raw exception is not shown: "UnknownHostException" tells someone nothing about
 * what to do, whereas "the addon could not be reached" at least says where the problem
 * is. The distinction matters because the fixes differ - reinstall the addon, wait and
 * retry, or fix the network.
 */
internal fun describeAddonFailure(error: Throwable): String {
    val text = (error.message ?: "").lowercase()
    val type = error::class.simpleName.orEmpty().lowercase()
    return when {
        "unknownhost" in type || "unable to resolve" in text || "nodename nor servname" in text ->
            "This addon's server could not be found. Check your connection."
        "timeout" in type || "timed out" in text ->
            "This addon did not respond in time."
        "ssl" in type || "handshake" in type || "certificate" in text ->
            "This addon's server could not be verified securely."
        "404" in text || "not found" in text ->
            "This Live TV catalogue is no longer in the addon."
        "401" in text || "403" in text || "unauthori" in text || "forbidden" in text ->
            "This addon refused the request. It may need reconfiguring."
        else -> "This addon's Live TV could not be loaded."
    }
}
