package com.nuvio.app.features.livetv.recording

/** RFC 8216: an omitted media IV is the original sequence number in a 128-bit big-endian field. */
internal fun hlsAes128Iv(explicit: String?, sequence: Long): ByteArray {
    if (explicit == null) {
        require(sequence >= 0)
        return ByteArray(16) { index ->
            if (index < 8) 0 else (sequence ushr ((15 - index) * 8)).toByte()
        }
    }
    require(explicit.startsWith("0x", ignoreCase = true)) { "Invalid HLS AES-128 IV" }
    val hex = explicit.drop(2)
    require(hex.length in 1..32 && hex.all { it in '0'..'9' || it.lowercaseChar() in 'a'..'f' }) {
        "Invalid HLS AES-128 IV"
    }
    val padded = hex.padStart(32, '0')
    return ByteArray(16) { padded.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}

/** Decrypt in memory, so neither provider keys nor key URLs are written into recordings. */
internal expect fun decryptLiveTvHlsAes128(data: ByteArray, key: ByteArray, iv: ByteArray): ByteArray
