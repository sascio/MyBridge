package com.nuvio.app.features.trakt

import com.nuvio.app.core.auth.PkceCrypto
import com.nuvio.app.core.auth.PkceMaterial
import com.nuvio.app.core.auth.codeChallenge
import com.nuvio.app.core.auth.createPkceMaterial
import com.nuvio.app.core.auth.isPlausibleOAuthState
import com.nuvio.app.core.auth.oauthStateMatches

/**
 * Trakt OAuth as Trakt documents it today (developer.trakt.tv, updated
 * 2026-10-01, `trakt/trakt-api#974`):
 *
 * - Every OAuth route lives on `https://auth.trakt.tv`; the data API stays on
 *   `https://api.trakt.tv`.
 * - PKCE with `S256` is the recommended sign-in and apps created today are
 *   PKCE-only: no client secret is issued. `client_secret` is therefore
 *   **optional and deprecated** on every `/oauth` body.
 * - The authorization-code exchange sends `code_verifier`; the refresh sends
 *   `refresh_token` + `client_id` (+ `redirect_uri`); refresh tokens are
 *   single-use, so the rotated token must be persisted after every refresh.
 * - The device flow needs only `client_id` for `/oauth/device/code` and
 *   `code` + `client_id` for `/oauth/device/token`.
 *
 * A secret from an app registered before October 2026 still works, so the
 * secret is sent only when one was actually configured at build time. Nothing
 * here ever invents one.
 */
internal object TraktOAuthContract {

    /** Host for every OAuth route. Data API calls stay on [DATA_API_BASE_URL]. */
    const val AUTH_BASE_URL = "https://auth.trakt.tv"

    /** Host for every non-OAuth API call. */
    const val DATA_API_BASE_URL = "https://api.trakt.tv"

    const val AUTHORIZE_URL = "$AUTH_BASE_URL/oauth/authorize"
    const val TOKEN_URL = "$AUTH_BASE_URL/oauth/token"
    const val REVOKE_URL = "$AUTH_BASE_URL/oauth/revoke"
    const val DEVICE_CODE_URL = "$AUTH_BASE_URL/oauth/device/code"
    const val DEVICE_TOKEN_URL = "$AUTH_BASE_URL/oauth/device/token"

    /**
     * Device-activation page. Prefer the `verification_url` Trakt returns from
     * `/oauth/device/code`; this is only the documented fallback.
     */
    const val ACTIVATE_URL = "$AUTH_BASE_URL/activate"

    /**
     * Redirect URI Trakt checks when a token is refreshed. Trakt requires the
     * same value that was registered on the app, and apps created today only
     * accept `http://` loopback or an `https://` Universal/App Link.
     */
    const val DEFAULT_REDIRECT_URI = "nuvio://auth/trakt"

    /**
     * Trakt's development apps only accept a loopback redirect URI, so a build
     * whose `TRAKT_REDIRECT_URI` is still the app-scheme default cannot complete
     * a browser sign-in there. Documented in docs/INTEGRATION_CREDENTIAL_SETUP.md.
     */
    const val LOOPBACK_REDIRECT_URI = "http://localhost"

    /** True when the configured redirect URI is one Trakt development apps accept. */
    fun isDevelopmentAppRedirectUri(redirectUri: String): Boolean =
        redirectUri.startsWith("http://localhost", ignoreCase = true) ||
            redirectUri.startsWith("http://127.0.0.1", ignoreCase = true)

    /**
     * True when the redirect is only usable on a production app (a custom
     * scheme like `nuvio://`, or an https Universal Link).
     */
    fun requiresProductionApp(redirectUri: String): Boolean =
        !isDevelopmentAppRedirectUri(redirectUri)
}

/** What the sign-in will do, given the build-time configuration. */
internal enum class TraktCredentialMode {
    /** No client id at all: nothing can be attempted. */
    UNCONFIGURED,

    /**
     * A client id without a secret: the current PKCE / device sign-in. This is
     * the expected mode for an app created today.
     */
    PUBLIC_CLIENT_PKCE,

    /**
     * A client id with a secret from an app registered before 2026-10-01. The
     * secret is still sent so those installations keep working, but PKCE is
     * used regardless.
     */
    LEGACY_CONFIDENTIAL_CLIENT,
}

internal fun traktCredentialMode(
    clientId: String?,
    clientSecret: String?,
    configured: (String?) -> Boolean = { !it.isNullOrBlank() },
): TraktCredentialMode = when {
    !configured(clientId) -> TraktCredentialMode.UNCONFIGURED
    configured(clientSecret) -> TraktCredentialMode.LEGACY_CONFIDENTIAL_CLIENT
    else -> TraktCredentialMode.PUBLIC_CLIENT_PKCE
}

/**
 * Trakt's device-token poll contract. The endpoint signals flow state through
 * the HTTP status, so it must be issued with a helper that exposes the status
 * instead of collapsing every non-2xx into one failure.
 */
internal enum class TraktDevicePollAction {
    /** Token issued. */
    ACCEPT,

    /** User has not entered the code yet: keep polling. */
    PENDING,

    /** Polling too fast: wait an extra interval, then keep polling. */
    SLOW_DOWN,

    /** User explicitly rejected the authorization. */
    DENIED,

    /** The device code is no longer usable. */
    EXPIRED,

    /** Unusable device code or unexpected server response: stop polling. */
    FAILED,
}

/** Maps a `/oauth/device/token` status to a polling decision. */
internal fun traktDevicePollAction(status: Int): TraktDevicePollAction = when (status) {
    in 200..299 -> TraktDevicePollAction.ACCEPT
    400 -> TraktDevicePollAction.PENDING
    429 -> TraktDevicePollAction.SLOW_DOWN
    418 -> TraktDevicePollAction.DENIED
    410 -> TraktDevicePollAction.EXPIRED
    404, 409 -> TraktDevicePollAction.FAILED
    // 5xx and anything unexpected: transient. Keep polling until the device
    // code's own expiry window closes the loop.
    else -> TraktDevicePollAction.PENDING
}

/** Fields of an authorization-code callback as Trakt returns them. */
internal data class TraktAuthCallbackParams(
    val code: String?,
    val state: String?,
    val error: String?,
    val errorDescription: String?,
)

/**
 * Parses `nuvio://auth/trakt?code=...&state=...` (or an `error=` response)
 * without a URL library so the same code runs on every target.
 */
internal fun parseTraktAuthCallback(callbackUrl: String): TraktAuthCallbackParams {
    val queryStart = callbackUrl.indexOf('?')
    if (queryStart < 0) return TraktAuthCallbackParams(null, null, null, null)
    val params = callbackUrl.substring(queryStart + 1)
        .split('&')
        .mapNotNull { pair ->
            val separator = pair.indexOf('=')
            if (separator <= 0) return@mapNotNull null
            val key = pair.substring(0, separator).decodeUrlComponent()
            val value = pair.substring(separator + 1).replace("+", " ").decodeUrlComponent()
            key to value
        }
        .toMap()
    return TraktAuthCallbackParams(
        code = params["code"]?.takeIf { it.isNotBlank() },
        state = params["state"]?.takeIf { it.isNotBlank() },
        error = params["error"]?.takeIf { it.isNotBlank() },
        errorDescription = params["error_description"]?.takeIf { it.isNotBlank() },
    )
}

private fun String.decodeUrlComponent(): String {
    if (!contains('%')) return this
    val bytes = ArrayList<Byte>(length)
    var index = 0
    while (index < length) {
        val char = this[index]
        if (char == '%' && index + 2 < length) {
            val hex = substring(index + 1, index + 3).toIntOrNull(16)
            if (hex != null) {
                bytes.add(hex.toByte())
                index += 3
                continue
            }
        }
        bytes.add(char.code.toByte())
        index += 1
    }
    return bytes.toByteArray().decodeToString()
}

/**
 * Assembles the Trakt authorization URL.
 *
 * [codeChallenge] is mandatory for apps created today ("code_challenge is
 * required for this client"); [state] is always sent and always verified on the
 * way back.
 */
internal fun buildTraktAuthorizationUrl(
    clientId: String,
    redirectUri: String,
    state: String,
    codeChallenge: String,
    challengeMethod: String = PkceMaterial.CHALLENGE_METHOD,
): String {
    require(clientId.isNotBlank()) { "Trakt client id is required" }
    require(redirectUri.isNotBlank()) { "Trakt redirect URI is required" }
    require(isPlausibleOAuthState(state)) { "Trakt OAuth state is missing or malformed" }
    require(codeChallenge.isNotBlank()) { "Trakt requires a PKCE code challenge" }
    return buildString {
        append(TraktOAuthContract.AUTHORIZE_URL)
        append("?response_type=code")
        append("&client_id=").append(clientId.encodeUrlParameter())
        append("&redirect_uri=").append(redirectUri.encodeUrlParameter())
        append("&state=").append(state.encodeUrlParameter())
        append("&code_challenge=").append(codeChallenge.encodeUrlParameter())
        append("&code_challenge_method=").append(challengeMethod.encodeUrlParameter())
    }
}

internal fun String.encodeUrlParameter(): String = buildString(length) {
    for (byte in this@encodeUrlParameter.encodeToByteArray()) {
        val value = byte.toInt() and 0xff
        val char = value.toChar()
        if (char.isLetterOrDigit() && value < 0x80 || char == '-' || char == '_' || char == '.' || char == '~') {
            append(char)
        } else {
            append('%')
            append(HEX[value ushr 4])
            append(HEX[value and 0x0f])
        }
    }
}

private const val HEX = "0123456789ABCDEF"

/** The body of `POST /oauth/token` for `grant_type=authorization_code`. */
internal data class TraktAuthorizationCodeBody(
    val code: String,
    val clientId: String,
    val clientSecret: String?,
    val redirectUri: String,
    val codeVerifier: String,
)

/** The body of `POST /oauth/token` for `grant_type=refresh_token`. */
internal data class TraktRefreshTokenBody(
    val refreshToken: String,
    val clientId: String,
    val clientSecret: String?,
    val redirectUri: String,
)

/** The body of `POST /oauth/device/code`. */
internal data class TraktDeviceCodeBody(
    val clientId: String,
)

/** The body of `POST /oauth/device/token`. */
internal data class TraktDeviceTokenBody(
    val deviceCode: String,
    val clientId: String,
    val clientSecret: String?,
)

/**
 * Serialises an OAuth request body, omitting `client_secret` when the app has
 * none. Sending an empty string is not the same as omitting the field: Trakt
 * validates the value when the key is present.
 */
internal fun traktOAuthJsonBody(fields: List<Pair<String, String?>>): String = buildString {
    append('{')
    var first = true
    for ((name, value) in fields) {
        if (value == null) continue
        if (!first) append(',')
        first = false
        append('"').append(name).append("\":\"").append(value.jsonEscape()).append('"')
    }
    append('}')
}

private fun String.jsonEscape(): String = buildString(length) {
    for (char in this@jsonEscape) {
        when (char) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (char.code < 0x20) {
                append("\\u")
                append(char.code.toString(16).padStart(4, '0'))
            } else {
                append(char)
            }
        }
    }
}

internal fun TraktAuthorizationCodeBody.toJson(): String = traktOAuthJsonBody(
    listOf(
        "code" to code,
        "client_id" to clientId,
        "client_secret" to clientSecret?.takeIf { it.isNotBlank() },
        "redirect_uri" to redirectUri,
        "grant_type" to "authorization_code",
        "code_verifier" to codeVerifier,
    ),
)

internal fun TraktRefreshTokenBody.toJson(): String = traktOAuthJsonBody(
    listOf(
        "refresh_token" to refreshToken,
        "client_id" to clientId,
        "client_secret" to clientSecret?.takeIf { it.isNotBlank() },
        "redirect_uri" to redirectUri,
        "grant_type" to "refresh_token",
    ),
)

internal fun TraktDeviceCodeBody.toJson(): String = traktOAuthJsonBody(
    listOf("client_id" to clientId),
)

internal fun TraktDeviceTokenBody.toJson(): String = traktOAuthJsonBody(
    listOf(
        "code" to deviceCode,
        "client_id" to clientId,
        "client_secret" to clientSecret?.takeIf { it.isNotBlank() },
    ),
)

/** Trakt-specific entry points over the shared PKCE helpers. */
internal object TraktPkce {
    /** Builds a fresh verifier/challenge/state triple. */
    fun material(crypto: PkceCrypto): PkceMaterial = createPkceMaterial(crypto)

    /** `BASE64URL(SHA256(verifier))` for the challenge sent with the authorize URL. */
    fun challenge(crypto: PkceCrypto, verifier: String): String = codeChallenge(crypto, verifier)

    /** Constant-time comparison of the stored and returned `state`. */
    fun stateMatches(expected: String?, received: String?): Boolean = oauthStateMatches(expected, received)
}
