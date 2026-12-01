package com.nuvio.app.core.auth

/**
 * PKCE (RFC 7636) helpers shared by every OAuth 2.0 provider StreamBridge signs
 * users in to.
 *
 * The providers StreamBridge supports are all *public* clients: the client id
 * travels in the authorization URL and is not a secret. PKCE is what protects
 * the authorization code, so the verifier must be generated from a
 * cryptographically secure random source and never be reused across sign-ins.
 *
 * Trakt only accepts `S256`; AniList and Simkl accept it. The helpers here are
 * provider-neutral so each provider module can keep its own storage and state
 * handling while sharing one reviewed implementation of the crypto.
 */
internal data class PkceMaterial(
    /** The `code_verifier`: 43-128 characters from the unreserved set. */
    val verifier: String,
    /** `BASE64URL(SHA256(ASCII(verifier)))` without padding: the `code_challenge`. */
    val challenge: String,
    /** The `state` value the provider must echo back unchanged. */
    val state: String,
) {
    companion object {
        /**
         * Method name sent as `code_challenge_method`. S256 is the only method
         * StreamBridge implements: `plain` offers no protection because the
         * challenge would equal the verifier.
         */
        const val CHALLENGE_METHOD: String = "S256"

        /**
         * Shortest verifier RFC 7636 allows. The generator below produces 43
         * characters from 32 random bytes, so this doubles as a sanity check.
         */
        const val MIN_VERIFIER_LENGTH: Int = 43

        /** Longest verifier RFC 7636 allows. */
        const val MAX_VERIFIER_LENGTH: Int = 128
    }
}

/** Abstraction over the platform's secure random + digest implementations. */
internal interface PkceCrypto {
    /** Returns [size] bytes from the platform CSPRNG. */
    fun secureRandomBytes(size: Int): ByteArray

    /** Returns the SHA-256 digest of [value]. */
    fun sha256(value: ByteArray): ByteArray
}

/** Number of random bytes used for a verifier: 32 bytes -> 43 base64url characters. */
internal const val PKCE_VERIFIER_ENTROPY_BYTES: Int = 32

/** Number of random bytes used for the OAuth `state` value. */
internal const val PKCE_STATE_ENTROPY_BYTES: Int = 32

/**
 * Builds PKCE material from an injected [PkceCrypto]. Pure and deterministic
 * given the same random bytes, so the construction is unit-testable without a
 * platform.
 */
internal fun createPkceMaterial(
    crypto: PkceCrypto,
    verifierEntropy: ByteArray = crypto.secureRandomBytes(PKCE_VERIFIER_ENTROPY_BYTES),
    stateEntropy: ByteArray = crypto.secureRandomBytes(PKCE_STATE_ENTROPY_BYTES),
): PkceMaterial {
    require(verifierEntropy.size >= PKCE_VERIFIER_ENTROPY_BYTES) {
        "PKCE verifier entropy must be at least $PKCE_VERIFIER_ENTROPY_BYTES bytes"
    }
    require(stateEntropy.size >= 16) { "OAuth state entropy must be at least 16 bytes" }
    val verifier = verifierEntropy.base64UrlWithoutPadding()
    require(verifier.length in PkceMaterial.MIN_VERIFIER_LENGTH..PkceMaterial.MAX_VERIFIER_LENGTH) {
        "PKCE verifier must be ${PkceMaterial.MIN_VERIFIER_LENGTH}-${PkceMaterial.MAX_VERIFIER_LENGTH} characters"
    }
    return PkceMaterial(
        verifier = verifier,
        challenge = codeChallenge(crypto, verifier),
        state = stateEntropy.base64UrlWithoutPadding(),
    )
}

/** `BASE64URL(SHA256(ASCII(verifier)))` without padding. */
internal fun codeChallenge(crypto: PkceCrypto, verifier: String): String {
    require(verifier.isNotEmpty()) { "PKCE verifier must not be empty" }
    return crypto.sha256(verifier.encodeToByteArray()).base64UrlWithoutPadding()
}

/**
 * True when [state] is a plausible value this app generated. Callback parsers
 * use this before comparing against the stored value so a malformed `state`
 * cannot be treated as a match.
 */
internal fun isPlausibleOAuthState(state: String?): Boolean =
    !state.isNullOrBlank() && state.length in 16..256 && state.all { it.isLetterOrDigit() || it == '-' || it == '_' }

/**
 * Compares the `state` echoed back by a provider with the value this app
 * stored before opening the browser.
 *
 * The comparison is length-then-constant-time over the shared prefix length so
 * a local attacker cannot learn the stored state byte-by-byte from timing. The
 * values are short-lived and single-use, so this is defence in depth rather
 * than the only protection.
 */
internal fun oauthStateMatches(expected: String?, received: String?): Boolean {
    if (expected.isNullOrBlank() || received.isNullOrBlank()) return false
    if (expected.length != received.length) return false
    var diff = 0
    for (index in expected.indices) {
        diff = diff or (expected[index].code xor received[index].code)
    }
    return diff == 0
}

/** Base64url (RFC 4648 section 5) without padding, as PKCE requires. */
internal fun ByteArray.base64UrlWithoutPadding(): String {
    if (isEmpty()) return ""
    val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
    return buildString((size * 4 + 2) / 3) {
        var index = 0
        while (index < size) {
            val first = this@base64UrlWithoutPadding[index].toInt() and 0xff
            val second = this@base64UrlWithoutPadding.getOrNull(index + 1)?.toInt()?.and(0xff)
            val third = this@base64UrlWithoutPadding.getOrNull(index + 2)?.toInt()?.and(0xff)

            append(alphabet[first ushr 2])
            append(alphabet[((first and 0x03) shl 4) or ((second ?: 0) ushr 4)])
            if (second != null) {
                append(alphabet[((second and 0x0f) shl 2) or ((third ?: 0) ushr 6)])
            }
            if (third != null) {
                append(alphabet[third and 0x3f])
            }
            index += 3
        }
    }
}
