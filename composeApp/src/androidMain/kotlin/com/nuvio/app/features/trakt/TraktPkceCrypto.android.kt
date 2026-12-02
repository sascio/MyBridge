package com.nuvio.app.features.trakt

import com.nuvio.app.core.auth.PkceCrypto

/**
 * Platform CSPRNG and SHA-256 for Trakt's PKCE material.
 *
 * Android uses `java.security.SecureRandom` and `MessageDigest`, the same
 * primitives the Simkl PKCE implementation uses, so there is one reviewed
 * behaviour per platform rather than a second, subtly different one.
 */
internal object TraktPkceCrypto : PkceCrypto {
    private val secureRandom = java.security.SecureRandom()

    override fun secureRandomBytes(size: Int): ByteArray =
        ByteArray(size).also(secureRandom::nextBytes)

    override fun sha256(value: ByteArray): ByteArray =
        java.security.MessageDigest.getInstance("SHA-256").digest(value)
}
