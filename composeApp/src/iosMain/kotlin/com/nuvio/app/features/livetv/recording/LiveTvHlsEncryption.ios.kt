package com.nuvio.app.features.livetv.recording

import com.nuvio.app.features.plugins.cryptointerop.CCCrypt
import com.nuvio.app.features.plugins.cryptointerop.kCCAlgorithmAES
import com.nuvio.app.features.plugins.cryptointerop.kCCDecrypt
import com.nuvio.app.features.plugins.cryptointerop.kCCOptionPKCS7Padding
import com.nuvio.app.features.plugins.cryptointerop.kCCSuccess
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.size_tVar

@OptIn(ExperimentalForeignApi::class)
internal actual fun decryptLiveTvHlsAes128(data: ByteArray, key: ByteArray, iv: ByteArray): ByteArray = memScoped {
    require(data.isNotEmpty() && data.size % 16 == 0 && key.size == 16 && iv.size == 16)
    val output = ByteArray(data.size + 16)
    val written = alloc<size_tVar>()
    val status = key.usePinned { k -> iv.usePinned { v -> data.usePinned { input -> output.usePinned { out ->
        CCCrypt(kCCDecrypt, kCCAlgorithmAES, kCCOptionPKCS7Padding, k.addressOf(0), key.size.toULong(),
            v.addressOf(0), input.addressOf(0), data.size.toULong(), out.addressOf(0), output.size.toULong(), written.ptr)
    } } } }
    check(status == kCCSuccess) { "Invalid HLS AES-128 segment" }
    output.copyOf(written.value.toInt())
}
