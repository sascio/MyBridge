package com.nuvio.app.features.livetv.sports

import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileModificationDate
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.stringWithContentsOfFile
import platform.Foundation.writeToFile
import platform.Foundation.NSDate
import platform.Foundation.timeIntervalSince1970
import platform.Foundation.setAttributes
import platform.Foundation.NSFileSize
import platform.Foundation.NSNumber

/**
 * The sports cache on iOS, in `Library/Caches/sports`.
 *
 * `Library/Caches` is the counterpart of Android's `cacheDir`: the system may purge it under
 * storage pressure, which is exactly right for a copy of feeds that can be fetched again. Keeping
 * it in Documents would have the app claiming the space as its own data.
 */
@OptIn(ExperimentalForeignApi::class)
internal actual object LiveTvSportsFiles {
    private val root = "${NSHomeDirectory()}/Library/Caches/sports"

    private fun path(name: String): String? {
        if (name.isEmpty() || name.contains('/') || name.startsWith(".")) return null
        return "$root/$name"
    }

    private fun ensureDirectory() {
        NSFileManager.defaultManager.createDirectoryAtPath(root, true, null, null)
    }

    actual fun read(name: String): String? {
        val target = path(name) ?: return null
        if (!NSFileManager.defaultManager.fileExistsAtPath(target)) return null
        return runCatching {
            NSString.stringWithContentsOfFile(target, NSUTF8StringEncoding, null)
        }.getOrNull()
    }

    actual fun write(name: String, text: String): Boolean {
        val target = path(name) ?: return false
        ensureDirectory()
        val temp = "$target.tmp"
        val wrote = NSString.create(string = text).writeToFile(temp, true, NSUTF8StringEncoding, null)
        if (!wrote) return false
        val manager = NSFileManager.defaultManager
        manager.removeItemAtPath(target, null)
        // A move on the same volume: the file is either the old one or the new one, never half.
        return manager.moveItemAtPath(temp, target, null)
    }

    actual fun exists(name: String): Boolean {
        val target = path(name) ?: return false
        return NSFileManager.defaultManager.fileExistsAtPath(target)
    }

    actual fun modifiedAt(name: String): Long {
        val target = path(name) ?: return 0L
        val attributes = NSFileManager.defaultManager.attributesOfItemAtPath(target, null) ?: return 0L
        val date = attributes[NSFileModificationDate] as? NSDate ?: return 0L
        return (date.timeIntervalSince1970 * 1_000).toLong()
    }

    actual fun touch(name: String): Boolean {
        val target = path(name) ?: return false
        if (!NSFileManager.defaultManager.fileExistsAtPath(target)) return false
        return runCatching {
            NSFileManager.defaultManager.setAttributes(
                attributes = mapOf<Any?, Any>(NSFileModificationDate to NSDate()),
                ofItemAtPath = target,
                error = null,
            )
        }.getOrDefault(false)
    }

    actual fun delete(name: String): Boolean {
        val target = path(name) ?: return false
        if (!NSFileManager.defaultManager.fileExistsAtPath(target)) return false
        return NSFileManager.defaultManager.removeItemAtPath(target, null)
    }

    actual fun list(): List<String> {
        val names = NSFileManager.defaultManager.contentsOfDirectoryAtPath(root, null)
        return names?.mapNotNull { it as? String }.orEmpty()
    }

    actual fun sizesAndAges(): Map<String, Pair<Long, Long>> {
        val names = list()
        return names.associateWith { name ->
            val target = path(name)
            val attributes = target?.let { NSFileManager.defaultManager.attributesOfItemAtPath(it, null) }
            val size = (attributes?.get(NSFileSize) as? NSNumber)?.longLongValue ?: 0L
            val date = attributes?.get(NSFileModificationDate) as? NSDate
            size to ((date?.timeIntervalSince1970 ?: 0.0) * 1_000).toLong()
        }
    }
}
