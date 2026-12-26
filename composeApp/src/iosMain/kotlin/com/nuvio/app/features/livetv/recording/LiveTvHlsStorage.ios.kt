package com.nuvio.app.features.livetv.recording

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileSize
import platform.Foundation.NSNumber
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.stringWithContentsOfFile
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fwrite
import platform.posix.rename

@OptIn(ExperimentalForeignApi::class)
internal actual object LiveTvHlsStorage {
    private val root get() = "${NSHomeDirectory()}/Library/Application Support/live-recordings"
    private fun path(bundle: String): String? = bundle.takeIf {
        it.isNotBlank() && !it.startsWith('.') && '/' !in it && '\\' !in it
    }?.let { "$root/$it" }
    actual fun write(bundle: String, name: String, bytes: ByteArray): Boolean {
        if (name.isBlank() || name.startsWith('.') || '/' in name || '\\' in name) return false
        val directory = path(bundle) ?: return false
        val manager = NSFileManager.defaultManager
        if (!manager.createDirectoryAtPath(directory, true, null, null)) return false
        val target = "$directory/$name"
        val temporary = "$target.tmp"
        val file = fopen(temporary, "wb") ?: return false
        val written = try {
            bytes.isEmpty() || bytes.usePinned { fwrite(it.addressOf(0), 1.convert(), bytes.size.convert(), file).toLong() == bytes.size.toLong() }
        } finally { fclose(file) }
        if (!written) { manager.removeItemAtPath(temporary, null); return false }
        // POSIX rename replaces the old playlist atomically on the same volume.
        return rename(temporary, target) == 0
    }
    actual fun playlistUri(bundle: String): String? {
        val target = "${path(bundle) ?: return null}/index.m3u8"
        return if (NSFileManager.defaultManager.fileExistsAtPath(target)) NSURL.fileURLWithPath(target).absoluteString else null
    }
    actual fun seal(bundle: String) {
        val directory = path(bundle) ?: return
        for (name in listOf("index.m3u8", "video.m3u8", "audio.m3u8")) {
            val text = NSString.stringWithContentsOfFile("$directory/$name", NSUTF8StringEncoding, null) ?: continue
            if (text.contains("#EXTINF:") && !text.contains("#EXT-X-ENDLIST")) {
                write(bundle, name, (text.trimEnd() + "\n#EXT-X-ENDLIST\n").encodeToByteArray())
            }
        }
    }
    actual fun size(bundle: String): Long {
        val directory = path(bundle) ?: return 0
        val manager = NSFileManager.defaultManager
        return manager.contentsOfDirectoryAtPath(directory, null)?.mapNotNull { it as? String }
            ?.filterNot { it.endsWith(".tmp") || it.endsWith(".m3u8") }
            ?.sumOf { name -> (manager.attributesOfItemAtPath("$directory/$name", null)?.get(NSFileSize) as? NSNumber)?.longLongValue ?: 0L }
            ?: 0L
    }
    actual fun remove(bundle: String): Boolean = path(bundle)?.let { NSFileManager.defaultManager.removeItemAtPath(it, null) } ?: false
}
