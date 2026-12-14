package com.nuvio.app.features.trakt

import com.nuvio.app.core.auth.PkceCrypto
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.refTo
import platform.CoreCrypto.CC_SHA256
import platform.CoreCrypto.CC_SHA256_DIGEST_LENGTH
import platform.Security.SecRandomCopyBytes
import platform.Security.errSecSuccess
import platform.Security.kSecRandomDefault

/**
 * Platform CSPRNG and SHA-256 for Trakt's PKCE material.
 *
 * iOS uses `SecRandomCopyBytes` and CommonCrypto's SHA-256, matching the Simkl
 * PKCE implementation so both providers rely on the same reviewed primitives.
 */
@OptIn(ExperimentalForeignApi::class)
internal actual object TraktPkceCrypto : PkceCrypto {
    actual override fun secureRandomBytes(size: Int): ByteArray {
        require(size > 0) { "Secure random size must be positive" }
        val bytes = ByteArray(size)
        val status = SecRandomCopyBytes(kSecRandomDefault, size.toULong(), bytes.refTo(0))
        check(status == errSecSuccess) { "Secure random generation failed (OSStatus $status)" }
        return bytes
    }

    actual override fun sha256(value: ByteArray): ByteArray {
        require(value.isNotEmpty()) { "SHA-256 input must not be empty" }
        val output = UByteArray(CC_SHA256_DIGEST_LENGTH.toInt())
        CC_SHA256(value.refTo(0), value.size.toUInt(), output.refTo(0))
        return ByteArray(output.size) { index -> output[index].toByte() }
    }
}
