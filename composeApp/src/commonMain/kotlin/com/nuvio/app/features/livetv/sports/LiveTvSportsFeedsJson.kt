package com.nuvio.app.features.livetv.sports

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/**
 * The feed accessors the reference called `opt…` on `org.json`.
 *
 * The Sports feeds are ~1,300 lines of shape-shifting: ESPN nests events in leagues in sports,
 * sometimes sends a bare array, sometimes an object, and omits or nulls fields freely. The
 * reference navigated that with `org.json`'s tolerant accessors, which commonMain does not have.
 *
 * Rather than rewrite every descent into casts and null checks — which is where a port silently
 * changes behaviour — this provides the same accessors over `kotlinx.serialization`. The reading
 * code then stays a line-for-line transcription, which is the only way to be sure it behaves the
 * same.
 *
 * Every accessor is total: a wrong type, a missing key or null all read as the field being
 * absent, exactly as `org.json` did. That tolerance is load-bearing, not laziness.
 */
object Feeds {

    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        // ESPN sends bare `NaN` and unquoted values often enough that the reference relied on
        // org.json's leniency; without this a whole scoreboard would fail to read.
        allowSpecialFloatingPointValues = true
    }

    /** The root object of a feed, or null when the text is not an object. */
    fun root(text: String?): JsonObject? {
        if (text.isNullOrBlank()) return null
        return runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
    }

    /** The root of a feed that may be a bare array (ESPN does this for some endpoints). */
    fun rootOrArray(text: String?): JsonElement? {
        if (text.isNullOrBlank()) return null
        return runCatching { json.parseToJsonElement(text) }.getOrNull()
    }

    fun obj(parent: JsonElement?, key: String): JsonObject? =
        (parent as? JsonObject)?.get(key) as? JsonObject

    fun arr(parent: JsonElement?, key: String): JsonArray? =
        (parent as? JsonObject)?.get(key) as? JsonArray

    /** The nth element of an array, or null when out of range or not an object. */
    fun objAt(array: JsonArray?, index: Int): JsonObject? =
        array?.getOrNull(index) as? JsonObject

    fun arrAt(parent: JsonElement?, key: String, index: Int): JsonArray? =
        arr(objAt(arr(parent, key), index), "competitors")

    /**
     * The reference's `.str()`: the field's text, or null when it is absent, null, blank, or the
     * literal text "null".
     *
     * That last case is not paranoia. ESPN sends the string `"null"` for absent values often
     * enough that the reference filtered it explicitly, and the filter is load-bearing: without
     * it a team's name is the five characters `n u l l`, or a score reads "null".
     *
     * Numbers and booleans come back as their text, which is what `optString` did.
     */
    fun str(parent: JsonElement?, key: String): String? {
        val element = (parent as? JsonObject)?.get(key) ?: return null
        val primitive = element as? JsonPrimitive ?: return null
        if (!primitive.isString && primitive.content == "null") return null
        return primitive.content.takeIf { it.isNotBlank() && it != "null" }
    }

    /** The field's text even when blank, for the places the reference used `optString`. */
    fun strRaw(parent: JsonElement?, key: String): String =
        ((parent as? JsonObject)?.get(key) as? JsonPrimitive)?.content.orEmpty()

    fun long(parent: JsonElement?, key: String, fallback: Long = 0L): Long {
        val primitive = (parent as? JsonObject)?.get(key) as? JsonPrimitive ?: return fallback
        return primitive.longOrNull ?: primitive.doubleOrNull?.toLong() ?: fallback
    }

    fun int(parent: JsonElement?, key: String, fallback: Int = 0): Int =
        long(parent, key, fallback.toLong()).toInt()

    fun bool(parent: JsonElement?, key: String, fallback: Boolean = false): Boolean {
        val primitive = (parent as? JsonObject)?.get(key) as? JsonPrimitive ?: return fallback
        return primitive.booleanOrNull ?: return fallback
    }

    fun double(parent: JsonElement?, key: String, fallback: Double = 0.0): Double {
        val primitive = (parent as? JsonObject)?.get(key) as? JsonPrimitive ?: return fallback
        return primitive.doubleOrNull ?: fallback
    }

    /** True when the key is present at all, including when its value is null. */
    fun has(parent: JsonElement?, key: String): Boolean = (parent as? JsonObject)?.containsKey(key) == true

    /** Every object in an array, skipping anything that is not one. */
    fun objects(array: JsonArray?): List<JsonObject> =
        array?.mapNotNull { it as? JsonObject }.orEmpty()

    /** Every string in an array, skipping anything that is not one. */
    fun strings(array: JsonArray?): List<String> =
        array?.mapNotNull { (it as? JsonPrimitive)?.content }.orEmpty()

    /** Every long in an array, skipping anything that is not one. */
    fun longs(array: JsonArray?): List<Long> =
        array?.mapNotNull { (it as? JsonPrimitive)?.longOrNull }.orEmpty()

    /** Every int in an array, skipping anything that is not one. */
    fun ints(array: JsonArray?): List<Int> =
        array?.mapNotNull { (it as? JsonPrimitive)?.longOrNull?.toInt() }.orEmpty()

    /**
     * org.json's `toString` shape, which the reference used as its cache key and to hand parsed
     * events back to the UI. Re-serialised rather than passed through so formatting is stable.
     */
    fun text(element: JsonElement?): String =
        if (element == null) "" else runCatching { json.encodeToString(JsonElement.serializer(), element) }.getOrDefault("")

    /** Builds `{"events": [...]}` — the shape the reference handed between its layers. */
    fun events(events: List<JsonObject>): String =
        text(JsonObject(mapOf("events" to JsonArray(events))))

    /** A single-key object, for building the feed shapes the reference passed around. */
    fun objOf(vararg pairs: Pair<String, JsonElement?>): JsonObject =
        JsonObject(pairs.mapNotNull { (key, value) -> value?.let { key to it } }.toMap())

    fun arrOf(vararg elements: JsonElement?): JsonArray = JsonArray(elements.filterNotNull())

    fun strOf(value: String?): JsonPrimitive? = value?.let { JsonPrimitive(it) }

    fun longOf(value: Long?): JsonPrimitive? = value?.let { JsonPrimitive(it) }

    fun intOf(value: Int?): JsonPrimitive? = value?.let { JsonPrimitive(it) }

    fun boolOf(value: Boolean?): JsonPrimitive? = value?.let { JsonPrimitive(it) }
}
