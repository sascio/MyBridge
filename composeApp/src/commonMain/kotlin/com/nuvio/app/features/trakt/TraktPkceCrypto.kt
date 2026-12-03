package com.nuvio.app.features.trakt

import com.nuvio.app.core.auth.PkceCrypto

/**
 * Trakt's platform crypto: a secure random source for the PKCE verifier/state
 * and SHA-256 for the S256 challenge.
 *
 * The members are re-declared here, as the AniList/Discord persistence expects
 * already do, so the platform files use `actual override`: that keeps the
 * expect/actual pair explicit and makes a missing platform implementation a
 * compile error instead of a silently inherited default.
 */
internal expect object TraktPkceCrypto : PkceCrypto {
    override fun secureRandomBytes(size: Int): ByteArray
    override fun sha256(value: ByteArray): ByteArray
}
