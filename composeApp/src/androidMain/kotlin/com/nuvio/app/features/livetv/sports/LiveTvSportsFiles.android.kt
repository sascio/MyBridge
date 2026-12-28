package com.nuvio.app.features.livetv.sports

import android.content.Context
import java.io.File
import java.util.concurrent.atomic.AtomicReference

/**
 * The sports cache on disk, in `cacheDir/sports` as the reference kept it.
 *
 * The directory is made lazily and remembered: the reference resolved it through a `mkdirs()` in a
 * property getter, which is the same thing without the syscall on every read once it exists.
 */
internal actual object LiveTvSportsFiles {
    private val dir = AtomicReference<File?>(null)

    /** Called once at startup, before anything reads a file. */
    fun initialize(context: Context) {
        dir.set(File(context.cacheDir, "sports"))
    }

    private fun directory(): File? {
        val existing = dir.get()
        if (existing != null) return existing
        // Not initialised yet (a test, or a read before startup finished): no cache, no crash.
        return null
    }

    private fun file(name: String): File? {
        val base = directory() ?: return null
        if (name.isEmpty() || name.contains('/') || name.contains('\\') || name.startsWith(".")) return null
        base.mkdirs()
        return File(base, name)
    }

    actual fun read(name: String): String? = runCatching {
        val f = file(name) ?: return null
        if (!f.exists()) null else f.readText()
    }.getOrNull()

    actual fun write(name: String, text: String): Boolean = runCatching {
        val f = file(name) ?: return false
        val temp = File(f.parentFile, f.name + ".tmp")
        temp.writeText(text)
        // Rename over the old file: on the same filesystem this is atomic, which is the whole point.
        if (!temp.renameTo(f)) {
            temp.delete()
            return false
        }
        true
    }.getOrDefault(false)

    actual fun exists(name: String): Boolean = runCatching {
        file(name)?.exists() ?: false
    }.getOrDefault(false)

    actual fun modifiedAt(name: String): Long = runCatching {
        file(name)?.lastModified() ?: 0L
    }.getOrDefault(0L)

    actual fun touch(name: String): Boolean = runCatching {
        val f = file(name) ?: return false
        if (!f.exists()) false else f.setLastModified(System.currentTimeMillis())
    }.getOrDefault(false)

    actual fun delete(name: String): Boolean = runCatching {
        file(name)?.delete() ?: false
    }.getOrDefault(false)

    actual fun list(): List<String> = runCatching {
        directory()?.listFiles()?.map { it.name }.orEmpty()
    }.getOrDefault(emptyList())

    actual fun sizesAndAges(): Map<String, Pair<Long, Long>> = runCatching {
        directory()?.listFiles()?.filter { it.isFile }?.associate { it.name to (it.length() to it.lastModified()) }
            .orEmpty()
    }.getOrDefault(emptyMap())
}
