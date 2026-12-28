// JVM stand-ins for the two Live TV expect declarations, for scripts/kotlin-test.sh only.
//
// The real ones live in androidMain and iosMain. These are the same behaviour the Android ones
// have - a cache directory and the platform zone offset - so the day-boundary and cache tests
// exercise the same logic CI does.
package com.nuvio.app.features.livetv.sports

import java.io.File

internal object LiveTvSportsFiles {
    private val root = File(System.getProperty("java.io.tmpdir"), "livetv-sports-cache")
    private fun file(name: String): File? {
        if (name.isEmpty() || name.contains('/') || name.startsWith(".")) return null
        return File(root, name)
    }

    fun read(name: String): String? =
        file(name)?.takeIf { it.isFile }?.let { runCatching { it.readText() }.getOrNull() }

    fun write(name: String, text: String): Boolean {
        val target = file(name) ?: return false
        root.mkdirs()
        return runCatching {
            val temp = File(root, target.name + ".tmp")
            temp.writeText(text)
            if (target.exists()) target.delete()
            temp.renameTo(target)
        }.getOrDefault(false)
    }

    fun exists(name: String): Boolean = file(name)?.isFile == true

    fun modifiedAt(name: String): Long = file(name)?.takeIf { it.isFile }?.lastModified() ?: 0L

    fun touch(name: String): Boolean {
        val text = read(name) ?: return false
        return write(name, text)
    }

    fun delete(name: String): Boolean = file(name)?.takeIf { it.isFile }?.delete() == true

    fun list(): List<String> = root.listFiles()?.filter { it.isFile }?.map { it.name }.orEmpty()

    fun sizesAndAges(): Map<String, Pair<Long, Long>> =
        list().associateWith { name ->
            val file = file(name)
            (file?.length() ?: 0L) to (file?.lastModified() ?: 0L)
        }
}

internal fun liveTvUtcOffsetMillis(atEpochMillis: Long): Long =
    java.util.TimeZone.getDefault().getOffset(atEpochMillis).toLong()
