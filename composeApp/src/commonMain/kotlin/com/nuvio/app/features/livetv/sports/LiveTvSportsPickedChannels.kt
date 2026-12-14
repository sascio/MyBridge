package com.nuvio.app.features.livetv.sports

import com.nuvio.app.features.livetv.LiveTvChannel

/**
 * The channels a viewer picked by hand for Sports (Fix Channel: this game, its network, its team
 * or its competition), ported from the reference `SportsPickedChannels`.
 *
 * Picks are saved by channel key — `playlist|tvg-id|name`. Providers rename channels in playlist
 * updates, event channels most of all, which changes the key and silently loses the pick. So a
 * pick whose channel is gone is looked for again by `playlist + tvg-id`, and matched to the
 * renamed copy whose name is closest to the old one (providers list the same channel as FHD, HD
 * and SD under one tvg-id).
 *
 * Without this, a viewer who once picked "Sky Sports F1" finds the pick gone after the provider's
 * next refresh and has to make it again — which reads as the app forgetting their settings.
 */
object LiveTvSportsPickedChannels {

    /**
     * `playlist|tvg-id` of a channel key, or null when there is no tvg-id.
     *
     * Portal channels are excluded: their keys are built from the portal's own ids, which do not
     * change when the provider renames a channel.
     */
    fun stableId(key: String): String? {
        val parts = key.split('|', limit = 3)
        if (parts.size < 3 || parts[1].isBlank() || parts[1] == "stalker") return null
        return parts[0] + "|" + parts[1]
    }

    /** [settings] with every picked channel that is no longer present pointed at its renamed copy. */
    fun resolve(settings: LiveTvSportsSettings, channels: List<LiveTvChannel>): LiveTvSportsSettings {
        if (settings.eventChannels.isEmpty() &&
            settings.networkChannels.isEmpty() &&
            settings.teamChannels.isEmpty() &&
            settings.leagueChannels.isEmpty()
        ) {
            return settings
        }
        val keys = HashSet<String>(channels.size)
        channels.forEach { keys.add(it.id) }
        var byStable: Map<String, List<LiveTvChannel>>? = null

        fun find(key: String): String {
            if (key in keys) return key
            val id = stableId(key) ?: return key
            val index = byStable ?: channels.groupBy { stableId(it.id) ?: "" }.also { byStable = it }
            val candidates = index[id].orEmpty()
            if (candidates.isEmpty()) return key
            // Several copies under one tvg-id (FHD/HD/SD): the one whose name is closest to the
            // old one. Never null in practice, because a non-empty list has a maximum.
            val oldWords = words(key.substringAfter('|').substringAfter('|').substringBefore('#'))
            return candidates.maxByOrNull { candidate -> words(candidate.name).count { it in oldWords } }!!.id
        }

        var changed = false
        fun mapped(
            map: Map<String, String>,
            value: (String) -> String,
            rebuild: (String, String) -> String,
        ): Map<String, String> {
            var out: HashMap<String, String>? = null
            for ((k, v) in map) {
                val old = value(v)
                val now = find(old)
                if (now != old) {
                    if (out == null) out = HashMap(map)
                    out[k] = rebuild(v, now)
                }
            }
            return out?.also { changed = true } ?: map
        }

        val plain: (String) -> String = { it }
        val replace: (String, String) -> String = { _, now -> now }
        // An event-channel value carries the programme's own id after the channel key
        // ("<channel>|<programme>"), so only the channel half is rewritten.
        val events = mapped(settings.eventChannels, { it.substringBeforeLast('|') }) { v, now ->
            now + "|" + v.substringAfterLast('|')
        }
        val networks = mapped(settings.networkChannels, plain, replace)
        val teams = mapped(settings.teamChannels, plain, replace)
        val leagues = mapped(settings.leagueChannels, plain, replace)
        return if (!changed) {
            settings
        } else {
            settings.copy(
                eventChannels = events,
                networkChannels = networks,
                teamChannels = teams,
                leagueChannels = leagues,
            )
        }
    }

    /** Every channel key picked for Sports. */
    fun keys(settings: LiveTvSportsSettings): Set<String> = HashSet<String>().apply {
        settings.eventChannels.values.forEach { add(it.substringBeforeLast('|')) }
        addAll(settings.networkChannels.values)
        addAll(settings.teamChannels.values)
        addAll(settings.leagueChannels.values)
    }

    private fun words(name: String): Set<String> = name.lowercase()
        .split(Regex("[^\\p{L}\\p{N}]+"))
        .filter { it.isNotEmpty() }
        .toSet()
}
