package com.nuvio.app.features.trakt

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.Serializable

@Serializable
data class TraktAuthState(
    val accessToken: String? = null,
    val refreshToken: String? = null,
    val tokenType: String? = null,
    val createdAt: Long? = null,
    val expiresIn: Int? = null,
    val username: String? = null,
    val userSlug: String? = null,
    val pendingAuthorizationState: String? = null,
    val pendingAuthorizationStartedAtMillis: Long? = null,
    /**
     * PKCE `code_verifier` for the authorization-code sign-in that is waiting
     * for the browser round-trip.
     *
     * It has to survive the browser hand-off (Android may kill the app while the
     * custom-tab host is in front), so it is stored with the rest of the auth
     * payload rather than only in memory. It is single-use: cleared on success,
     * on failure, on cancel and on disconnect. Omitted from the serialized form
     * whenever it is null, so older payloads keep parsing unchanged.
     */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val pendingCodeVerifier: String? = null,
) {
    val isAuthenticated: Boolean
        get() = !accessToken.isNullOrBlank() && !refreshToken.isNullOrBlank()
}

enum class TraktConnectionMode {
    DISCONNECTED,
    AWAITING_APPROVAL,
    CONNECTED,
}

// Keep saved sessions intact, but do not report them as usable when this build
// cannot refresh or authenticate them.
internal fun traktConnectionMode(state: TraktAuthState, credentialsConfigured: Boolean): TraktConnectionMode = when {
    !credentialsConfigured -> TraktConnectionMode.DISCONNECTED
    state.isAuthenticated -> TraktConnectionMode.CONNECTED
    !state.pendingAuthorizationState.isNullOrBlank() -> TraktConnectionMode.AWAITING_APPROVAL
    else -> TraktConnectionMode.DISCONNECTED
}

data class TraktAuthUiState(
    val mode: TraktConnectionMode = TraktConnectionMode.DISCONNECTED,
    val credentialsConfigured: Boolean = true,
    val isLoading: Boolean = false,
    val username: String? = null,
    val tokenExpiresAtMillis: Long? = null,
    val pendingAuthorizationStartedAtMillis: Long? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
)

enum class TraktBrandAsset {
    Glyph,
    Wordmark,
}

@Serializable
enum class TraktListType {
    WATCHLIST,
    PERSONAL,
}

@Serializable
enum class TraktListPrivacy(val apiValue: String) {
    PRIVATE("private"),
    LINK("link"),
    FRIENDS("friends"),
    PUBLIC("public");

    companion object {
        fun fromApi(value: String?): TraktListPrivacy =
            entries.firstOrNull { it.apiValue.equals(value, ignoreCase = true) } ?: PRIVATE
    }
}

@Serializable
data class TraktListTab(
    val key: String,
    val title: String,
    val type: TraktListType,
    val traktListId: Long? = null,
    val slug: String? = null,
    val description: String? = null,
    val privacy: TraktListPrivacy? = null,
    val sortBy: String? = null,
    val sortHow: String? = null,
)

data class TraktMembershipSnapshot(
    val listMembership: Map<String, Boolean> = emptyMap(),
)

data class TraktMembershipChanges(
    val desiredMembership: Map<String, Boolean>,
)
