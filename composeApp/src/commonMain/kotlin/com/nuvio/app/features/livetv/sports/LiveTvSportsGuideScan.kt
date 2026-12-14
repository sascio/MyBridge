package com.nuvio.app.features.livetv.sports

import com.nuvio.app.features.livetv.LiveTvEpgProgram

/**
 * Finding the guide's shows that look like games you follow, ported from the reference
 * `SportsMatcher`'s slot scan.
 *
 * The reference's matcher was one large object bound to an EPG table. The scanning part, though,
 * needs only a list of listings — a title, a description and the channels showing it — so it is
 * here on its own, driven by a callback. That keeps it testable with a handful of programmes, and
 * it means the same code serves the in-memory guide StreamBridge keeps today and any index added
 * later.
 *
 * The scan is by whole words on both sides. A show called "Arsenal v Chelsea" matches the words
 * "arsenal" and "chelsea"; a show called "Arsenals" does not match "arsenal", which is what stops
 * a fan's "Arsenal" from being matched by an unrelated "Arsenal America" documentary title — the
 * reference padded its titles with spaces precisely so this test was exact.
 */
object LiveTvSportsGuideScan {

    /**
     * One show to look for: the words it must contain, and the window its half-hours cover.
     *
     * The reference built one of these per game per half-hour of its air time, which is why the
     * window is expressed in half-hours rather than a single instant: a three-hour game is six
     * half-hours, and a guide entry landing in any of them is a hit for the game.
     */
    class GuideSlot(
        /**
         * What is being looked for: the game's title words, each one a single plain word.
         *
         * [LiveTvSportsCatalog.norm] pads its result with spaces so that whole-word matching is a
         * plain `indexOf`. A *word* taken from that is therefore padded too, and a padded word
         * matches nothing — normalize with [LiveTvSportsCatalog.norm] and then trim, which is what
         * [slotFor] does.
         */
        val words: Set<String>,
        /** The first half-hour's start. */
        val fromMs: Long,
        /** The last half-hour's end. */
        val toMs: Long,
        /** A show must still be on after this, or it is over before the slot begins. */
        val minStopMs: Long,
        /** The shows this slot was built from, for the reference's diagnostic notes. */
        val slot: List<LiveTvEpgProgram>,
    )

    /**
     * A listing as the guide gives it, already normalised: [normTitle] and [normDescription] are
     * the text with [LiveTvSportsCatalog.norm] applied, which is what the matching compares.
     */
    class Listing(
        val channels: List<String>,
        val startMs: Long,
        val stopMs: Long,
        val title: String,
        val description: String?,
        val category: String?,
        val normTitle: String,
        val normDescription: String,
    )

    /** One slot per set of words, with the words normalised the way the scan compares them. */
    fun slotFor(
        words: Collection<String>,
        fromMs: Long,
        toMs: Long,
        minStopMs: Long,
        slot: List<LiveTvEpgProgram> = emptyList(),
    ) = GuideSlot(
        words = words.mapTo(LinkedHashSet()) { LiveTvSportsCatalog.norm(it).trim() },
        fromMs = fromMs,
        toMs = toMs,
        minStopMs = minStopMs,
        slot = slot,
    )

    /**
     * For each slot, the shows that match it.
     *
     * [listings] is a function rather than a list because a real guide is far too large to build
     * as one: the reference streamed it in the same way, and a caller that can page through its
     * guide should not have to materialise it first.
     */
    fun hitsBySlot(
        slots: List<GuideSlot>,
        listings: (onListing: (Listing) -> Unit) -> Unit,
    ): List<List<GuideHit>> {
        val out = List(slots.size) { ArrayList<GuideHit>() }
        if (slots.isEmpty()) return out

        // Every word looked for, by its first word, so a show only needs checking against the few
        // that start like one of its own words. This is the difference between a scan and a
        // thousand containment tests per show.
        val words = slots.flatMapTo(HashSet()) { it.words }
        val byFirst = HashMap<String, MutableList<String>>()
        words.forEach { word -> byFirst.getOrPut(word.substringBefore(' ')) { ArrayList() } += word }
        val seen = List(slots.size) { HashSet<String>() }

        listings { listing ->
            val matched = matchedWords(listing.normTitle, listing.normDescription, byFirst) ?: return@listings
            for (index in slots.indices) {
                val slot = slots[index]
                if (listing.startMs < slot.fromMs || listing.startMs >= slot.toMs) continue
                if (listing.stopMs <= slot.minStopMs) continue
                if (slot.words.none { it in matched }) continue
                val program = LiveTvEpgProgram(
                    title = listing.title,
                    startMillis = listing.startMs,
                    endMillis = listing.stopMs,
                    description = listing.description,
                    category = listing.category,
                )
                for (channel in listing.channels) {
                    // The same show on the same channel at the same time is one hit, however many
                    // half-hours of the game it spans.
                    if (!seen[index].add(channel + "|" + listing.startMs)) continue
                    out[index] += GuideHit(channel, program)
                }
            }
        }
        return out
    }

    /**
     * Turns the guide the app already holds into scan listings.
     *
     * The guide is kept per channel, which is the right shape for drawing it and the wrong shape
     * for scanning it: one broadcast shown by three channels is three entries here and one match.
     * Grouping by start and stop folds those into a single listing carrying all three channels,
     * which is both what the scan wants and less work for it.
     */
    fun listingsFrom(programs: Map<String, List<LiveTvEpgProgram>>): List<Listing> {
        // Keyed by the show's own identity - its start, its stop and its title - so the same
        // broadcast on several channels collapses, while two different shows that happen to start
        // together stay apart. The program travels with the key's group so its text is read once.
        data class Show(val startMs: Long, val stopMs: Long, val title: String)

        val grouped = LinkedHashMap<Show, Pair<LiveTvEpgProgram, MutableList<String>>>()
        for ((channel, shows) in programs) {
            for (show in shows) {
                val key = Show(show.startMillis, show.endMillis, show.title)
                val existing = grouped[key]
                if (existing == null) {
                    grouped[key] = show to mutableListOf(channel)
                } else {
                    existing.second.add(channel)
                }
            }
        }
        return grouped.map { (show, entry) ->
            val program = entry.first
            Listing(
                channels = entry.second,
                startMs = show.startMs,
                stopMs = show.stopMs,
                title = show.title,
                description = program.description,
                category = program.category,
                normTitle = LiveTvSportsCatalog.norm(show.title),
                normDescription = program.description?.let(LiveTvSportsCatalog::norm).orEmpty(),
            )
        }
    }

    /**
     * The words from [byFirst] that a show's cleaned-up title or description has, or null for none.
     *
     * Both texts are looked at because a channel often names the competition rather than the teams
     * ("Premier League Live" with "Arsenal v Chelsea" in the description), and a viewer searching
     * for the game means either.
     */
    private fun matchedWords(
        normTitle: String,
        normDescription: String,
        byFirst: Map<String, List<String>>,
    ): HashSet<String>? {
        var matched: HashSet<String>? = null
        fun look(text: String) {
            if (text.isEmpty()) return
            for (token in text.split(' ')) {
                if (token.isEmpty()) continue
                val candidates = byFirst[token] ?: continue
                for (word in candidates) {
                    if (LiveTvSportsCatalog.hasWord(normTitle, word) || LiveTvSportsCatalog.hasWord(normDescription, word)) {
                        val set = matched ?: HashSet<String>().also { matched = it }
                        set.add(word)
                    }
                }
            }
        }
        look(normTitle)
        look(normDescription)
        return matched
    }
}
