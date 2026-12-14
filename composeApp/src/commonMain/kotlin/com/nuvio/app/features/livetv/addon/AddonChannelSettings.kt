package com.nuvio.app.features.livetv.addon

/**
 * The viewer's per-source choices about addon Live TV.
 *
 * An addon offering a Live TV catalog is not the same as the viewer wanting its channels
 * in their grid. The choice is stored by source id, and applied when the sources are
 * discovered - not baked into the catalog, which the addon controls.
 *
 * Stored as newline-separated ids, matching the favourites and recents blobs, so a
 * profile's Live TV settings stay in one format.
 */
internal object AddonChannelSettings {

    /**
     * Parses a stored disabled-source blob.
     *
     * Blank lines are dropped rather than treated as an id, because a trailing newline is
     * the normal shape of a joined list and must not become a source called "".
     */
    fun parseDisabledSourceIds(blob: String?): Set<String> =
        blob?.split('\n')
            ?.map(String::trim)
            ?.filter(String::isNotEmpty)
            ?.toSet()
            ?: emptySet()

    /** Serialises the disabled ids, sorted so the stored value is stable. */
    fun serializeDisabledSourceIds(ids: Set<String>): String =
        ids.filter(String::isNotBlank).sorted().joinToString("\n")

    /**
     * Applies the stored choices to freshly discovered sources.
     *
     * A source the viewer has never seen is enabled, which is the useful default: a newly
     * installed addon's channels appear without the viewer having to go and switch them
     * on. Only an explicit "off" is remembered.
     */
    fun applyStoredStates(
        sources: List<AddonChannelSource>,
        disabledSourceIds: Set<String>,
    ): List<AddonChannelSource> = sources.map { source ->
        source.copy(enabled = source.id !in disabledSourceIds)
    }
}
