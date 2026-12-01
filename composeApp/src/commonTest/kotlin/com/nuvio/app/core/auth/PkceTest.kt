package com.nuvio.app.core.auth

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class PkceTest {

    /**
     * Deterministic stand-in for the platform crypto: the "random" bytes come
     * from a caller-supplied array, and SHA-256 is a pure Kotlin implementation
     * so the test does not need android.util or CommonCrypto.
     */
    private class FakeCrypto(
        private val random: ByteArray,
    ) : PkceCrypto {
        override fun secureRandomBytes(size: Int): ByteArray = random.copyOf(size)
        override fun sha256(value: ByteArray): ByteArray = fakeSha256(value)
    }

    @Test
    fun verifierHasTheRfcLengthAndAlphabet() {
        val material = createPkceMaterial(
            crypto = FakeCrypto(ByteArray(64) { (it + 1).toByte() }),
            verifierEntropy = ByteArray(32) { (it + 3).toByte() },
            stateEntropy = ByteArray(32) { (it + 7).toByte() },
        )
        assertEquals(43, material.verifier.length)
        assertTrue(material.verifier.all { it.isLetterOrDigit() || it == '-' || it == '_' })
        assertEquals(PkceMaterial.CHALLENGE_METHOD, "S256")
    }

    @Test
    fun challengeMatchesThePublishedRfc7636Example() {
        // RFC 7636 Appendix B.
        val verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
        val expected = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"
        assertEquals(expected, codeChallenge(FakeCrypto(ByteArray(0)), verifier))
    }

    @Test
    fun differentEntropyProducesDifferentMaterial() {
        val first = createPkceMaterial(
            crypto = FakeCrypto(ByteArray(64) { 1 }),
            verifierEntropy = ByteArray(32) { 1 },
            stateEntropy = ByteArray(32) { 2 },
        )
        val second = createPkceMaterial(
            crypto = FakeCrypto(ByteArray(64) { 9 }),
            verifierEntropy = ByteArray(32) { 9 },
            stateEntropy = ByteArray(32) { 8 },
        )
        assertNotEquals(first.verifier, second.verifier)
        assertNotEquals(first.state, second.state)
        assertNotEquals(first.challenge, second.challenge)
    }

    @Test
    fun rejectsWeakEntropy() {
        val crypto = FakeCrypto(ByteArray(8) { 1 })
        val failure = runCatching {
            createPkceMaterial(crypto, verifierEntropy = ByteArray(8), stateEntropy = ByteArray(8))
        }
        assertTrue(failure.isFailure)
    }

    @Test
    fun stateComparisonIsExactAndRejectsBlanks() {
        assertTrue(oauthStateMatches("abc123", "abc123"))
        assertFalse(oauthStateMatches("abc123", "abc124"))
        assertFalse(oauthStateMatches("abc123", "ABC123"))
        assertFalse(oauthStateMatches("abc123", null))
        assertFalse(oauthStateMatches(null, "abc123"))
        assertFalse(oauthStateMatches("", ""))
        assertFalse(oauthStateMatches("abc123", "abc1234"))
    }

    @Test
    fun plausibleStateRequiresTheGeneratedAlphabet() {
        assertTrue(isPlausibleOAuthState("A".repeat(43)))
        assertFalse(isPlausibleOAuthState("has spaces in it"))
        assertFalse(isPlausibleOAuthState("short"))
        assertFalse(isPlausibleOAuthState(null))
    }

    @Test
    fun base64UrlIsUnpaddedAndUrlSafe() {
        val encoded = byteArrayOf(0xfb.toByte(), 0xff.toByte(), 0xfe.toByte()).base64UrlWithoutPadding()
        assertEquals("-__-", encoded.replace("=", ""))
        assertFalse(encoded.contains('='))
        assertEquals("", ByteArray(0).base64UrlWithoutPadding())
    }

    /** Minimal SHA-256 so the RFC vector above is checked without platform APIs. */
    private fun fakeSha256(input: ByteArray): ByteArray {
        val k = longArrayOf(
            0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
            0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
            0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
            0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
            0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
            0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
            0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
            0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2,
        ).map { it.toInt() }.toIntArray()
        var h0 = 0x6a09e667
        var h1 = 0xbb67ae85.toInt()
        var h2 = 0x3c6ef372
        var h3 = 0xa54ff53a.toInt()
        var h4 = 0x510e527f
        var h5 = 0x9b05688c.toInt()
        var h6 = 0x1f83d9ab
        var h7 = 0x5be0cd19

        val bitLength = input.size.toLong() * 8
        val padded = input.copyOf(((input.size + 9 + 63) / 64) * 64)
        padded[input.size] = 0x80.toByte()
        for (index in 0 until 8) {
            padded[padded.size - 1 - index] = (bitLength ushr (8 * index)).toByte()
        }

        val w = IntArray(64)
        var offset = 0
        while (offset < padded.size) {
            for (index in 0 until 16) {
                val base = offset + index * 4
                w[index] = ((padded[base].toInt() and 0xff) shl 24) or
                    ((padded[base + 1].toInt() and 0xff) shl 16) or
                    ((padded[base + 2].toInt() and 0xff) shl 8) or
                    (padded[base + 3].toInt() and 0xff)
            }
            for (index in 16 until 64) {
                val s0 = w[index - 15].rotateRight(7) xor w[index - 15].rotateRight(18) xor (w[index - 15] ushr 3)
                val s1 = w[index - 2].rotateRight(17) xor w[index - 2].rotateRight(19) xor (w[index - 2] ushr 10)
                w[index] = w[index - 16] + s0 + w[index - 7] + s1
            }
            var a = h0; var b = h1; var c = h2; var d = h3
            var e = h4; var f = h5; var g = h6; var h = h7
            for (index in 0 until 64) {
                val s1 = e.rotateRight(6) xor e.rotateRight(11) xor e.rotateRight(25)
                val ch = (e and f) xor (e.inv() and g)
                val temp1 = h + s1 + ch + k[index] + w[index]
                val s0 = a.rotateRight(2) xor a.rotateRight(13) xor a.rotateRight(22)
                val maj = (a and b) xor (a and c) xor (b and c)
                val temp2 = s0 + maj
                h = g; g = f; f = e; e = d + temp1
                d = c; c = b; b = a; a = temp1 + temp2
            }
            h0 += a; h1 += b; h2 += c; h3 += d
            h4 += e; h5 += f; h6 += g; h7 += h
            offset += 64
        }
        val out = ByteArray(32)
        listOf(h0, h1, h2, h3, h4, h5, h6, h7).forEachIndexed { index, value ->
            out[index * 4] = (value ushr 24).toByte()
            out[index * 4 + 1] = (value ushr 16).toByte()
            out[index * 4 + 2] = (value ushr 8).toByte()
            out[index * 4 + 3] = value.toByte()
        }
        return out
    }

    private fun Int.rotateRight(bits: Int): Int = (this ushr bits) or (this shl (32 - bits))
}
