package com.nuvio.app.features.livetv.recording

import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

internal actual fun decryptLiveTvHlsAes128(data: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
    require(data.isNotEmpty() && data.size % 16 == 0 && key.size == 16 && iv.size == 16)
    return Cipher.getInstance("AES/CBC/PKCS5Padding").run {
        init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        doFinal(data)
    }
}
