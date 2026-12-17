package com.nuvio.app.features.mdblist

import com.nuvio.app.features.details.MetaExternalRating

data class MdbListSettings(
    val enabled: Boolean = false,
    val apiKey: String = "",
    val useImdb: Boolean = true,
    val useTmdb: Boolean = true,
    val useTomatoes: Boolean = true,
    val useMetacritic: Boolean = true,
    val useTrakt: Boolean = true,
    val useLetterboxd: Boolean = true,
    val useAudience: Boolean = true,
    val useMal: Boolean = true,
    val showOnHero: Boolean = false,
    /**
     * The order provider badges are shown in. Defaults to the built-in priority
     * order so a profile that never reorders keeps its previous appearance.
     */
    val ratingOrder: List<String> = MdbListMetadataService.PROVIDER_PRIORITY_ORDER,
    val accountScope: MdbListAuthScope? = null,
) {
    val hasApiKey: Boolean
        get() = apiKey.isNotBlank()

    val hasCredentials: Boolean
        get() = hasApiKey || accountScope != null

    val isActive: Boolean
        get() = enabled && hasCredentials

    /**
     * The credential used for rating lookups.
     *
     * A key saved in the per-profile MDBList settings wins; a key configured for
     * the build or entered as a developer credential in Settings is the
     * fallback, so a user who only supplies the key once (instead of per profile)
     * still gets rating enrichment.
     */
    internal val credential: MdbListRatingsCredential?
        get() = (apiKey.trim().ifEmpty { MdbListConfig.API_KEY })
            .takeIf { it.isNotEmpty() }
            ?.let { MdbListRatingsCredential.ApiKey(it) }
            ?: accountScope?.let { MdbListRatingsCredential.Account(it) }

    internal fun withAccount(state: MdbListAuthState, profileId: Int): MdbListSettings = copy(
        accountScope = state.scope.takeIf { state.isAuthenticated && it.profileId == profileId }
    )

    fun isProviderEnabled(providerId: String): Boolean =
        when (providerId) {
            MdbListMetadataService.PROVIDER_IMDB -> useImdb
            MdbListMetadataService.PROVIDER_TMDB -> useTmdb
            MdbListMetadataService.PROVIDER_TOMATOES -> useTomatoes
            MdbListMetadataService.PROVIDER_METACRITIC -> useMetacritic
            MdbListMetadataService.PROVIDER_TRAKT -> useTrakt
            MdbListMetadataService.PROVIDER_LETTERBOXD -> useLetterboxd
            MdbListMetadataService.PROVIDER_AUDIENCE -> useAudience
            MdbListMetadataService.PROVIDER_MAL -> useMal
            else -> false
        }

    fun enabledProvidersInPriorityOrder(): List<String> =
        normalizeMdbListRatingOrder(ratingOrder).filter(::isProviderEnabled)
}

/**
 * Makes a stored provider order safe to use: trims and lowercases entries, drops anything
 * that is not a known provider, removes duplicates, and appends any provider the order did
 * not mention so a new provider appears instead of vanishing.
 */
fun normalizeMdbListRatingOrder(order: List<String>): List<String> {
    val validProviders = MdbListMetadataService.PROVIDER_PRIORITY_ORDER
    val validSet = validProviders.toSet()
    val seen = LinkedHashSet<String>(validProviders.size)
    val normalized = ArrayList<String>(validProviders.size)
    for (raw in order) {
        val provider = raw.trim().lowercase()
        if (provider in validSet && seen.add(provider)) {
            normalized.add(provider)
        }
    }
    for (provider in validProviders) {
        if (seen.add(provider)) {
            normalized.add(provider)
        }
    }
    return normalized
}

/** Reads a comma-separated stored order; blank falls back to the default priority order. */
fun parseMdbListRatingOrder(raw: String?): List<String> {
    if (raw.isNullOrBlank()) return MdbListMetadataService.PROVIDER_PRIORITY_ORDER
    return normalizeMdbListRatingOrder(raw.split(","))
}

/** Serializes an order back to the comma-separated form storage keeps. */
fun formatMdbListRatingOrder(order: List<String>): String =
    normalizeMdbListRatingOrder(order).joinToString(",")

/** Applies a chosen provider order to the ratings already fetched. */
fun orderRatingsForDisplay(
    ratings: List<MetaExternalRating>,
    order: List<String> = emptyList(),
    maxItems: Int = Int.MAX_VALUE,
): List<MetaExternalRating> {
    if (ratings.isEmpty() || maxItems <= 0) return emptyList()
    if (order.isEmpty()) return ratings.take(maxItems)
    val bySource = ratings.associateBy { it.source }
    val ordered = ArrayList<MetaExternalRating>(ratings.size)
    val seen = HashSet<String>(ratings.size)
    for (source in order) {
        val rating = bySource[source]
        if (rating != null && seen.add(source)) {
            ordered.add(rating)
        }
    }
    for (rating in ratings) {
        if (seen.add(rating.source)) {
            ordered.add(rating)
        }
    }
    return ordered.take(maxItems)
}
