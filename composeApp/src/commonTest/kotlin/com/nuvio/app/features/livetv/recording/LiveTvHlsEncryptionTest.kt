package com.nuvio.app.features.livetv.recording

import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class LiveTvHlsEncryptionTest {
    @Test
    fun decryptsUsingOriginalSequenceAsBigEndianIv() {
        val ciphertext = "da9ccb0a2c6e439b379c3cbd378a0df4".hex()
        val key = "000102030405060708090a0b0c0d0e0f".hex()
        assertEquals("StreamBridge", decryptLiveTvHlsAes128(ciphertext, key, hlsAes128Iv(null, 40)).decodeToString())
        assertTrue(hlsAes128Iv(null, 40).contentEquals(hlsAes128Iv("0x28", 0)))
        assertTrue("00000000000000000102030405060708".hex().contentEquals(hlsAes128Iv(null, 0x0102030405060708)))
    }

    @Test
    fun rejectsMalformedExplicitIvRatherThanGuessing() {
        assertFailsWith<IllegalArgumentException> { hlsAes128Iv("0xgg", 1) }
        assertFailsWith<IllegalArgumentException> { hlsAes128Iv("0x" + "1".repeat(33), 1) }
        assertFailsWith<IllegalArgumentException> { hlsAes128Iv("0010", 1) }
    }

    private fun String.hex() = chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
