package com.nuvio.app.features.livetv.recording

import android.content.Context
import java.io.File

internal actual object LiveTvHlsStorage {
    private var root: File? = null
    fun initialize(context: Context) { root = File(context.filesDir, "live-recordings") }
    private fun directory(bundle: String): File? {
        if (bundle.isBlank() || bundle.startsWith('.') || '/' in bundle || '\\' in bundle) return null
        return root?.let { File(it, bundle) }
    }
    actual fun write(bundle: String, name: String, bytes: ByteArray): Boolean = runCatching {
        require(name.isNotBlank() && !name.startsWith('.') && '/' !in name && '\\' !in name)
        val directory = directory(bundle) ?: return false
        check(directory.exists() || directory.mkdirs())
        val target = File(directory, name)
        val temp = File(directory, "$name.tmp")
        temp.outputStream().use { it.write(bytes); it.fd.sync() }
        check(temp.renameTo(target))
        true
    }.getOrDefault(false)
    actual fun playlistUri(bundle: String): String? = directory(bundle)?.let { File(it, "index.m3u8") }
        ?.takeIf { it.isFile && it.length() > 0 }?.toURI()?.toString()
    actual fun seal(bundle: String) {
        val directory = directory(bundle) ?: return
        for (name in listOf("index.m3u8", "video.m3u8", "audio.m3u8")) {
            val file = File(directory, name)
            val text = runCatching { file.readText() }.getOrNull() ?: continue
            if (text.contains("#EXTINF:") && !text.contains("#EXT-X-ENDLIST")) {
                write(bundle, name, (text.trimEnd() + "\n#EXT-X-ENDLIST\n").toByteArray())
            }
        }
    }
    actual fun size(bundle: String): Long = directory(bundle)?.listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") && !it.name.endsWith(".m3u8") }
        ?.sumOf { it.length() } ?: 0L
    actual fun remove(bundle: String): Boolean = directory(bundle)?.deleteRecursively() ?: false
}
