package com.nuvio.app.features.livetv.filter

import com.nuvio.app.features.livetv.LiveTvChannel

/**
 * Tags taken from channel group titles ("US | Entertainment", "AR | Arabic", "Sky Sports AR").
 *
 * A tag is a whole segment or a whole word, never a substring: selecting "AR" matches
 * "AR | Arabic" and "Sky Sports AR", but not "Arena". Substring matching is the trap here —
 * it makes a language filter that silently hides half the list, and the user cannot tell
 * which rule did it. The scan is explicit (the settings screen asks for it), then the user
 * picks the tags to hide.
 *
 * Ported from the reference implementation; kept in common so Android and iOS filter the
 * same way, and so the matching rule is testable without a device.
 */
internal object LiveTvGroupTags {

    data class Tag(
        val label: String,
        val channelCount: Int,
        val groupCount: Int,
    )

    /** Matches group titles against the selected tags, with a per-title cache. */
    class Matcher(tags: Set<String>) {
        private val wanted = tags.mapTo(HashSet()) { normalize(it) }
        private val cache = HashMap<String, Boolean>()

        fun matches(groupTitle: String?): Boolean {
            if (wanted.isEmpty()) return false
            if (groupTitle == null) return false
            return cache.getOrPut(groupTitle) {
                rawTokens(groupTitle).any { normalize(it) in wanted }
            }
        }
    }

    /**
     * Every distinct tag in [channels], with how many channels and groups use it.
     *
     * Ordered by how much of the list the tag would hide, so the first entries are the ones
     * worth acting on. Ties break on the label so the order is stable between runs.
     */
    fun scan(channels: List<LiveTvChannel>): List<Tag> {
        val labels = HashMap<String, String>()
        val channelIds = HashMap<String, MutableSet<String>>()
        val groupIds = HashMap<String, MutableSet<String>>()
        channels.forEach { channel ->
            val group = channel.group ?: return@forEach
            rawTokens(group).forEach { raw ->
                val key = normalize(raw)
                if (!isUseful(key)) return@forEach
                // Not putIfAbsent: that is a JVM-only Map extension, so it compiles for
                // Android and fails Kotlin/Native. The first spelling seen wins, which is
                // what putIfAbsent did here.
                if (key !in labels) labels[key] = raw
                channelIds.getOrPut(key) { HashSet() } += channel.id
                groupIds.getOrPut(key) { HashSet() } += groupIdOf(channel)
            }
        }
        return labels.map { (key, label) ->
            Tag(
                label = label,
                channelCount = channelIds[key]?.size ?: 0,
                groupCount = groupIds[key]?.size ?: 0,
            )
        }.sortedWith(compareByDescending<Tag> { it.channelCount }.thenBy { it.label.lowercase() })
    }

    fun matches(groupTitle: String?, tags: Set<String>): Boolean =
        Matcher(tags).matches(groupTitle)

    /**
     * The group title's whole segments and whole words. "US | Entertainment" gives
     * US and Entertainment; "United States | Sports" also gives United and States;
     * "Sky Sports AR" gives Sky, Sports and AR.
     */
    fun rawTokens(groupTitle: String): Set<String> {
        val out = LinkedHashSet<String>()
        val title = groupTitle.trim()
        if (title.isEmpty()) return out
        for (segment in SEPARATORS.split(title)) {
            val clean = segment.trim()
            if (clean.isEmpty()) continue
            out += clean
            for (word in WORDS.split(clean)) {
                val token = word.trim()
                if (token.isNotEmpty()) out += token
            }
        }
        return out
    }

    fun normalize(value: String): String =
        WHITESPACE.replace(value.trim().lowercase(), " ")

    /** A channel's group identity: `playlistId::group`, or the bare group when there is no playlist. */
    fun groupIdOf(channel: LiveTvChannel): String {
        val group = channel.group.orEmpty()
        val playlist = channel.playlistId
        return if (playlist.isNullOrBlank()) group else "$playlist::$group"
    }

    private fun isUseful(key: String): Boolean =
        key.length in 2..40 && key.any { it.isLetter() } && key !in IGNORED

    private val SEPARATORS = Regex("""[|:•/\\\-–—()\[\]{},;]+""")
    private val WORDS = Regex("""[^\p{L}\p{N}]+""")
    private val WHITESPACE = Regex("""\s+""")

    /** Quality/status words that are never useful as a language or country filter. */
    private val IGNORED = setOf(
        "hd", "fhd", "uhd", "sd", "4k", "8k", "vip", "backup", "test", "ppv",
    )
}
