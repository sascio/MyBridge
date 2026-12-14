// JVM stand-in for the one Live TV expect declaration the playlist tests need, for
// scripts/kotlin-test.sh only. The real ones live in androidMain and iosMain; this is the
// same behaviour (zlib gunzip, refusing past the cap) so the decode tests exercise the
// same logic CI does.
package com.nuvio.app.features.livetv

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream

internal fun liveTvGunzip(bytes: ByteArray, maxOutputBytes: Int): ByteArray {
    val out = ByteArrayOutputStream()
    runCatching {
        GZIPInputStream(ByteArrayInputStream(bytes), 64 * 1024).use { input ->
            val buffer = ByteArray(64 * 1024)
            var total = 0
            while (total < maxOutputBytes) {
                val read = input.read(buffer, 0, minOf(buffer.size, maxOutputBytes - total))
                if (read <= 0) break
                out.write(buffer, 0, read)
                total += read
            }
        }
    }
    return out.toByteArray()
}
