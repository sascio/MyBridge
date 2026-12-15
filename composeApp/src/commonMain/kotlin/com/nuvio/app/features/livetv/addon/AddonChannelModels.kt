package com.nuvio.app.features.livetv.addon

import com.nuvio.app.features.addons.AddonCatalog
import com.nuvio.app.features.addons.AddonManifest

/**
 * A Live TV catalog an installed addon exposes.
 *
 * Stremio-derived addons publish Live TV as a catalog of `type: "tv"` in their
 * manifest. The manifest is the whole discovery surface: no separate registration, no
 * separate credential, and no second channel list to keep in sync. This is the same
 * route the reference implementation takes, and it means an addon's Live TV is native
 * to it rather than a feature bolted onto the side.
 */
internal data class AddonChannelSource(
    /** Stable identity: `<manifestUrl>#<catalogId>`, so it survives addon reordering. */
    val id: String,
    val manifestUrl: String,
    val addonName: String,
    val catalogId: String,
    val catalogName: String,
    val enabled: Boolean = true,
    val supportsSkip: Boolean = false,
) {
    /** What the settings row shows: the catalog, attributed to its addon. */
    val displayName: String get() = if (catalogName.isBlank()) addonName else "$addonName — $catalogName"

    companion object {
        fun idFor(manifestUrl: String, catalogId: String): String = "$manifestUrl#$catalogId"
    }
}

/** The `tv`-type catalogs an addon's manifest declares. */
internal fun AddonManifest.liveTvCatalogs(): List<AddonCatalog> =
    catalogs.filter { it.type.equals(LIVE_TV_TYPE, ignoreCase = true) }

/**
 * Whether this addon can contribute Live TV.
 *
 * Checked against the manifest rather than a stored flag, so an addon that gains or
 * loses its Live TV catalog on update is reflected without any migration.
 */
internal fun AddonManifest.exposesLiveTv(): Boolean = liveTvCatalogs().isNotEmpty()

internal const val LIVE_TV_TYPE = "tv"

/**
 * Turns a set of installed manifests into the sources the Live TV section can show.
 *
 * Sources that are no longer offered are deliberately *not* dropped here: the caller
 * compares against what it has stored so it can report an addon whose Live TV
 * disappeared rather than silently deleting the user's channels. That decision is
 * made where the stored settings are, because only there is it known whether a
 * source is new or was previously present.
 */
internal fun discoverAddonChannelSources(manifests: List<AddonManifest>): List<AddonChannelSource> =
    manifests.flatMap { manifest ->
        val base = manifest.transportUrl.trim()
        manifest.liveTvCatalogs().map { catalog ->
            AddonChannelSource(
                id = AddonChannelSource.idFor(base, catalog.id),
                manifestUrl = base,
                addonName = manifest.name.ifBlank { "Addon" },
                catalogId = catalog.id,
                catalogName = catalog.name,
                supportsSkip = catalog.extra.any { it.name.equals("skip", ignoreCase = true) },
            )
        }
    }.distinctBy { it.id }

/** A channel contributed by an addon, before it becomes a [LiveTvChannel]. */
internal data class AddonChannel(
    val id: String,
    val name: String,
    val logoUrl: String?,
    val description: String?,
    /** The addon this came from, kept for attribution and for stream resolution. */
    val sourceId: String,
    val manifestUrl: String,
    val addonName: String,
    val catalogId: String,
)

internal data class AddonChannelLoad(
    val channels: List<AddonChannel> = emptyList(),
    /** Source id to a human-readable reason it contributed nothing. */
    val errors: Map<String, String> = emptyMap(),
    /** Source id to how many channels that source produced. */
    val counts: Map<String, Int> = emptyMap(),
    val failedSourceIds: Set<String> = emptySet(),
) {
    val isEmpty: Boolean get() = channels.isEmpty()
}
