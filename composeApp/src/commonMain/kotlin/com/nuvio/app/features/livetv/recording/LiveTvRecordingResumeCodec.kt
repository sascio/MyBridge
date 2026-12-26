package com.nuvio.app.features.livetv.recording

import kotlin.time.Clock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull

/**
 * Pure-Kotlin stored-value format and cross-device merge rules for recording resume
 * positions and watched markers.
 *
 * Ported from Nuvio-One-M `RecordingResumeCodec.kt` (1.1.0-beta11) with zero JVM-only
 * APIs so Android and iOS share identical semantics:
 * - `"<positionMs>,<durationMs>,<changedAtMs>"`: saved playback position
 * - `"W,<changedAtMs>"`: watched to completion
 * - `"X,<changedAtMs>"`: cleared tombstone so unwatching syncs cleanly
 */
internal object LiveTvRecordingResumeCodec {
    const val SYNC_KEY = "recording_watched"
    const val WATCHED = "W"
    const val CLEARED = "X"
    const val FORGET_CLEARED_AFTER_MS = 90L * 24 * 3600 * 1000
    const val FORGET_POSITION_AFTER_MS = 180L * 24 * 3600 * 1000
    const val MIN_VALID_STAMP_MS = 1_577_836_800_000L
    const val CLOCK_AHEAD_TOLERANCE_MS = 5L * 60 * 1000
    const val LEGACY_STAMP_MS = 1L
    private const val NEAR_END_MS = 60_000L
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun nowMs(): Long = Clock.System.now().toEpochMilliseconds()

    fun isDone(positionMs: Long, durationMs: Long): Boolean =
        durationMs > 0 && positionMs >= durationMs - NEAR_END_MS

    fun encodeSave(positionMs: Long, durationMs: Long, now: Long): String =
        if (isDone(positionMs, durationMs)) encodeWatched(now) else "$positionMs,$durationMs,$now"

    fun encodeWatched(now: Long): String = "$WATCHED,$now"

    fun encodeCleared(now: Long): String = "$CLEARED,$now"

    fun isWatched(value: String?): Boolean = value?.substringBefore(',') == WATCHED

    fun isCleared(value: String?): Boolean = value?.substringBefore(',') == CLEARED

    fun decodeResume(value: String?): Pair<Long, Long>? {
        if (value.isNullOrBlank()) return null
        val p = value.split(',')
        if (p[0] == WATCHED || p[0] == CLEARED) return null
        val pos = p.getOrNull(0)?.toLongOrNull() ?: return null
        return pos to (p.getOrNull(1)?.toLongOrNull() ?: 0L)
    }

    fun stamp(value: String?): Long {
        if (value.isNullOrBlank()) return 0L
        val p = value.split(',')
        val needed = if (p[0] == WATCHED || p[0] == CLEARED) 2 else 3
        return if (p.size >= needed) p[needed - 1].toLongOrNull() ?: 0L else 0L
    }

    fun canonical(value: String, now: Long): String {
        val p = value.split(',')
        val needed = if (p[0] == WATCHED || p[0] == CLEARED) 2 else 3
        if (p.size < needed) return value
        val at = p[needed - 1].toLongOrNull() ?: return value
        if (at <= now + CLOCK_AHEAD_TOLERANCE_MS) return value
        return (p.take(needed - 1) + now.toString()).joinToString(",")
    }

    fun decodeBlob(raw: String?): LinkedHashMap<String, String> {
        val out = LinkedHashMap<String, String>()
        if (raw.isNullOrBlank()) return out
        val obj = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return out
        obj.forEach { (id, element) ->
            val value = (element as? JsonPrimitive)?.contentOrNull ?: return@forEach
            if (id.isNotBlank() && value.isNotBlank()) out[id] = value
        }
        return out
    }

    fun encodeBlob(entries: Map<String, String>): String = buildJsonObject {
        entries.forEach { (id, value) -> put(id, JsonPrimitive(value)) }
    }.toString()

    fun mergeSyncedBlob(localRaw: String?, remoteRaw: String?, now: Long = nowMs()): String {
        val localMap = decodeBlob(localRaw)
        val remoteMap = decodeBlob(remoteRaw)
        val out = LinkedHashMap<String, String>()
        val ids = LinkedHashSet<String>().apply {
            addAll(localMap.keys)
            addAll(remoteMap.keys)
        }
        ids.forEach { id ->
            val lv = localMap[id]?.let { canonical(it, now) }.orEmpty()
            val rv = remoteMap[id]?.let { canonical(it, now) }.orEmpty()
            val pick = if (rv.isBlank() || (lv.isNotBlank() && stamp(lv) > stamp(rv))) lv else rv
            if (pick.isNotBlank()) out[id] = pick
        }
        return encodeBlob(out)
    }

    data class ApplyResult(
        val localUpdates: Map<String, String?>,
        val changed: Boolean,
    )

    fun applySyncedBlob(localEntries: Map<String, String>, remoteRaw: String, now: Long): ApplyResult {
        if (remoteRaw.isBlank()) return ApplyResult(emptyMap(), false)
        val remote = decodeBlob(remoteRaw)
        val updates = LinkedHashMap<String, String?>()
        remote.forEach { (id, rawRemote) ->
            val r = canonical(rawRemote, now)
            if (r.isBlank()) return@forEach
            val stored = localEntries[id]
            val l = stored?.let { canonical(it, now) }
            if (stored != null && l != null && l != stored) updates[id] = l
            if (stamp(r) > stamp(l) && r != l) updates[id] = r
        }
        return ApplyResult(updates, updates.isNotEmpty())
    }

    data class MergeResult(
        val blob: String,
        val localUpdates: Map<String, String?>,
    )

    fun mergeLocalIntoAccount(localEntries: Map<String, String>, currentRaw: String, now: Long): MergeResult {
        val out = decodeBlob(currentRaw)
        val updates = LinkedHashMap<String, String?>()
        val forgotten = ArrayList<String>()
        localEntries.forEach { (id, raw) ->
            if (id.isBlank() || raw.isBlank()) return@forEach
            val v = canonical(raw, now)
            val accountRaw = out[id].orEmpty()
            val account = accountRaw.takeIf { it.isNotBlank() }?.let { canonical(it, now) }
            if (account != null && account != accountRaw) out[id] = account

            if (stamp(v) == 0L) {
                if (account != null) {
                    updates[id] = account
                    return@forEach
                }
                val migrated = "$v,$LEGACY_STAMP_MS"
                updates[id] = migrated
                out[id] = migrated
                return@forEach
            }

            val kind = v.substringBefore(',')
            val at = stamp(v)
            if (account == null && kind != CLEARED && at >= MIN_VALID_STAMP_MS &&
                now - at > FORGET_POSITION_AFTER_MS
            ) {
                forgotten += id
                return@forEach
            }
            if (v != raw) updates[id] = v
            if (at > stamp(account)) out[id] = v
            if (kind == CLEARED && now - at > FORGET_CLEARED_AFTER_MS) forgotten += id
        }
        forgotten.forEach { id -> updates[id] = null }
        out.keys.toList().forEach { id ->
            val stored = out[id].orEmpty()
            val v = canonical(stored, now)
            if (v != stored) out[id] = v
            val kind = v.substringBefore(',')
            val at = stamp(v)
            when {
                kind == CLEARED && now - at > FORGET_CLEARED_AFTER_MS -> out.remove(id)
                kind != CLEARED && at >= MIN_VALID_STAMP_MS && now - at > FORGET_POSITION_AFTER_MS -> out.remove(id)
            }
        }
        val blob = if (out.isEmpty() && currentRaw.isBlank()) currentRaw else encodeBlob(out)
        return MergeResult(blob, updates)
    }

    fun mergeMirrorEntry(currentRaw: String, recordingId: String, value: String, now: Long): String {
        val out = decodeBlob(currentRaw)
        val currentValue = out[recordingId].orEmpty()
        val remote = currentValue.takeIf { it.isNotBlank() }?.let { canonical(it, now) }
        if (remote != null && remote != currentValue) out[recordingId] = remote
        if (stamp(value) > stamp(remote)) out[recordingId] = value
        return encodeBlob(out)
    }
}
