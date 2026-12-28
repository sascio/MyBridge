package com.nuvio.app.features.livetv.sports

/**
 * The sports cache's files, ported from the reference `SportsDiskCache` and the `java.io.File` use
 * that followed it.
 *
 * The reference keeps every feed it has read in a directory and treats it as the cache: a score
 * board written an hour ago is read back rather than fetched, and a fetch that fails falls back to
 * what is on disk. That is why the sports page opens instantly and still has something to show
 * with no network — the files are the memory, not an optimisation on top of one.
 *
 * Only the operations the reference performs exist here: read, write atomically, ask whether a
 * file is there and how old it is, delete, and list. Nothing walks a tree or renames a directory,
 * because nothing in the reference does; the one legacy migration it did (from `filesDir` to
 * `cacheDir`) has no equivalent on iOS and is a one-off for an install layout StreamBridge never
 * had.
 *
 * A name is a bare file name: the implementations own the directory.
 */
internal expect object LiveTvSportsFiles {
    /**
     * The file's text, or null when it is not there or cannot be read.
     *
     * A read that fails is a cache miss, never an error: the worst case is a fetch.
     */
    fun read(name: String): String?

    /**
     * Replaces the file's contents.
     *
     * Written to a temporary name and moved into place, so a process killed mid-write leaves the
     * previous file rather than a truncated one. The reference did this because a half-written
     * score board is read back as valid JSON right up to the point it isn't, and the failure looks
     * like a corrupt feed instead of a cache miss.
     *
     * Returns false when the write failed.
     */
    fun write(name: String, text: String): Boolean

    fun exists(name: String): Boolean

    /** The file's last-modified time, or 0 when it is not there. */
    fun modifiedAt(name: String): Long

    /** Records that the file was just touched, without rewriting it (the reference's `setLastModified`). */
    fun touch(name: String): Boolean

    fun delete(name: String): Boolean

    /**
     * The names in the directory, or empty.
     *
     * All of them, including the temporary names of interrupted writes: the reference's sweep for
     * old entries deleted them too, and it is the only way they are ever cleaned up.
     */
    fun list(): List<String>

    /** Every file's last-modified time, by name, for the age-based sweep. */
    fun sizesAndAges(): Map<String, Pair<Long, Long>>
}
