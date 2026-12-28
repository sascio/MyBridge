package com.nuvio.app.features.livetv.sports

import com.nuvio.app.features.livetv.LiveTvChannel
import com.nuvio.app.features.livetv.LiveTvEpgProgram

/**
 * Finds which channels show which game, ported from the reference `SportsMatcher`.
 *
 * The reference looked for a game's channel in four ways, best first:
 *
 *  1. the TV guide — a show around kick-off naming both teams (or the event);
 *  2. the channel's own name — "NFL 03: Bears @ Lions", common for event channels;
 *  3. the network ESPN lists (FOX, ESPN, TNT…) with a sports show on at the time;
 *  4. channels the viewer picked themselves (Fix Match), never the ones they said were wrong.
 *
 * The port keeps the same four steps and the same scores, because the game page ranks by them
 * and a viewer comparing the two apps should see the same channel first. What changes is the
 * guide: the reference read a Room table (`EpgDatabase`), this reads the in-memory guide
 * [Guide] the Live TV guide already holds.
 *
 * A result carries the [LiveTvChannel] itself, not just its key, because the game page draws the
 * channel and the player opens it; the reference's `ChannelMatch` held `LiveChannel` for the same
 * reason. Scores stay on [Match].
 */
object LiveTvSportsMatcher {

    const val AHEAD_MS: Long = 56 * 60 * 60 * 1000L

    private const val MINUTE = 60_000L
    private const val HOUR = 60 * MINUTE

    /** The guide, as the matcher reads it: which programmes each channel key has, and when it changed. */
    class Guide(
        /** Channel key -> that channel's programmes, in any order (sorted here once). */
        val programs: Map<String, List<LiveTvEpgProgram>>,
        /**
         * The guide's own time shift in ms: the guide keeps its own times and a provider whose
         * listings are an hour out is corrected here. Zero for a guide that needs no shift.
         */
        val shiftMs: Long = 0L,
        /** Bumped whenever the guide changes, so a half-hour's finds can be kept between searches. */
        val revision: Long = 0L,
    )

    /** One channel that is showing (or probably showing) a game, with why. */
    class Match(
        val channel: LiveTvChannel,
        val score: Int,
        val how: String,
        val program: LiveTvEpgProgram? = null,
        val quality: String? = null,
        val catchup: Boolean = false,
    ) {
        /** Confident enough to offer as "watch this" without asking. */
        val sure: Boolean get() = score >= 80
    }

    /** Everything one search needs. */
    class Input(
        val events: List<SportsEvent>,
        /** The channels the viewer can see (not hidden, not locked). */
        val channels: List<LiveTvChannel>,
        /** Channel key -> picture quality seen ("4K", "FHD", "HD", "SD"). */
        val quality: Map<String, String> = emptyMap(),
        val guide: Guide = Guide(emptyMap()),
        val settings: LiveTvSportsSettings = LiveTvSportsSettings(),
        val now: Long,
        /** Show name, network and user picks promptly while the guide search runs. */
        val readGuide: Boolean = true,
    )

    class Result(
        val matches: Map<String, List<Match>>,
        val summary: String,
    )

    /** The words a game is looked for by, kept from the reference's `termsFor`. */
    private class Terms(val terms: LiveTvSportsTerms) {
        val a get() = terms.a
        val b get() = terms.b
        val abbrA get() = terms.abbrA
        val abbrB get() = terms.abbrB
        val leagueWords get() = terms.leagueWords
        val eventWords get() = terms.eventWords
        val sqlWords get() = terms.sqlWords
        fun scoreText(nt: String, nd: String): Int = terms.scoreText(nt, nd)
        fun otherGame(text: String): Boolean = terms.otherGame(text)
        fun namesLeague(nt: String, nd: String): Boolean = terms.namesLeague(nt, nd)
        fun anchorTokens(): Set<String> = terms.anchorTokens()
        fun leagueInName(nn: String): Boolean = terms.leagueInName(nn)
        fun inName(nn: String): Boolean = terms.inName(nn)
    }

    private class Found(val key: String, var score: Int, var how: String, var program: LiveTvEpgProgram?)

    private class GuideSlot(
        val slot: List<SportsEvent>,
        val fromMs: Long,
        val toMs: Long,
        val minStopMs: Long,
        val words: Set<String>,
    )

    /** One guide find, kept between searches while the guide and the half-hour's games stay the same. */
    private class SlotFind(val eventId: String, val key: String, val score: Int, val how: String, val program: LiveTvEpgProgram)

    private var slotCacheKey = 0L
    private var slotCache: Map<Long, List<SlotFind>> = emptyMap()

    /** Keeps a half-hour's finds warm across searches (and across the page's redraws). */
    fun clearCache() {
        slotCache = emptyMap()
        slotCacheKey = 0L
    }

    private fun guideRevision(guide: Guide): Long =
        if (guide.revision != 0L) guide.revision else guide.programs.hashCode().toLong()

    /**
     * The whole search.
     *
     * [onUrgent]: the half-hours of games on now (or starting within a quarter of an hour) are
     * read first and handed over straight away, so the Live Now row fills before the rest of
     * the day is searched.
     */
    fun match(input: Input, onUrgent: ((Map<String, List<Match>>) -> Unit)? = null): Result {
        val byKey = input.channels.associateBy { it.id }
        val rank = preferenceRank(input.settings)
        val nd0 = nameData(input.channels)
        val names = nd0.names
        val tokenIndex = nd0.tokenIndex
        val discNames = nd0.discNames
        val discIds = input.events.filter { isDiscGolf(it) }.mapTo(HashSet()) { it.id }
        val found = HashMap<String, HashMap<String, Found>>()

        fun add(eventId: String, key: String, score: Int, how: String, program: LiveTvEpgProgram?) {
            if (key !in byKey || score <= 0) return
            val m = found.getOrPut(eventId) { HashMap() }
            val cur = m[key]
            if (cur == null || score > cur.score) m[key] = Found(key, score, how, program ?: cur?.program)
            else if (cur.program == null && program != null) cur.program = program
        }

        // Events that run for days (a golf tournament, an F1 weekend from practice to the race)
        // have no single start time: while they are on, treat them as starting now.
        fun multiDay(ev: SportsEvent) = !ev.hasTime && ev.endMs != null

        // Race weekends are named only by the competition ("Formula 1", "Grand Prix"), so they are
        // matched the careful way: only a show that names the competition counts.
        fun raceWeekend(ev: SportsEvent) = ev.source == EventSource.ESPN &&
            LiveTvSportsCatalog.league(ev.leagueId)?.let { it.kind == LeagueKind.EVENT && it.sport == Sport.RACING } == true

        val noStart = HashSet<String>()
        val events = input.events.mapNotNull { ev ->
            when {
                ev.hasTime -> ev
                !multiDay(ev) -> null
                // The feed's end date is the start of the last day (Sunday 00:00).
                ev.endMs!! + 24 * HOUR < input.now -> null
                ev.startMs >= input.now -> ev
                else -> ev.copy(startMs = input.now)
            }?.also { if (!ev.hasTime || raceWeekend(ev)) noStart.add(ev.id) }
        }

        val wanted = events.filter { ev ->
            ev.state != GameState.OFF && ev.startMs in (input.now - 8 * HOUR)..(input.now + AHEAD_MS)
        }

        // A channel the viewer picked themselves shows straight away, however far off the game is.
        val picked = events.filter { ev ->
            ev.state != GameState.OFF && ev.startMs >= input.now - 8 * HOUR &&
                (ev.id in input.settings.eventChannels || ev.leagueId in input.settings.leagueChannels ||
                    (input.settings.teamChannels.isNotEmpty() && ev.sides.any { teamChannelKey(ev.leagueId, it.team.id) in input.settings.teamChannels }))
        }
        val byId = (wanted + picked).associateBy { it.id }
        var byGuide = 0; var byName = 0; var byNetwork = 0

        // Shows found in the guide already know their channels.
        wanted.filter { it.source == EventSource.GUIDE }.forEach { ev ->
            ev.guideHits.forEach { hit -> add(ev.id, hit.channelKey, 100, "Guide: " + hit.program.title, hit.program) }
        }

        val teamEvents = wanted.filter { it.source != EventSource.GUIDE }
        // Fights found in the guide are also looked for by channel name: their event channels
        // ("Canelo v Mbilli") usually have no listings.
        val guideFights = wanted.filter { ev ->
            ev.source == EventSource.GUIDE && LiveTvSportsCatalog.league(ev.leagueId)?.sport == Sport.FIGHTING &&
                LiveTvSportsCatalog.fightSides(ev.title) != null
        }
        val terms = (teamEvents + guideFights).associate { ev -> ev.id to Terms(LiveTvSportsTermsBuilder.forEvent(ev)) }

        // Tournaments and race weekends running at the same time: a channel or show that just says
        // "Tennis" or "Golf" cannot tell them apart.
        val multiEvents = teamEvents.filter { it.id in noStart }
        val specific: Map<String, Set<String>> = multiEvents.associate { ev ->
            val league = terms[ev.id]?.leagueWords.orEmpty().flatMap { it.split(' ') }.toSet()
            ev.id to LiveTvSportsCatalog.norm(ev.title).trim().split(' ')
                .filter { it.length >= 4 && it.any { c -> c.isLetter() } && it !in GENERIC_TOURNAMENT_WORDS && it !in league }
                .toSet()
        }
        val leagueWordUse = HashMap<String, Int>()
        multiEvents.forEach { ev -> terms[ev.id]?.leagueWords.orEmpty().toSet().forEach { leagueWordUse[it] = (leagueWordUse[it] ?: 0) + 1 } }
        fun specificHits(evId: String, text: String) = specific[evId].orEmpty().count { LiveTvSportsCatalog.hasWord(text, it) }
        val ownLeague: Map<String, Set<String>> = multiEvents.associate { ev ->
            ev.id to terms[ev.id]?.leagueWords.orEmpty().filter { w ->
                multiEvents.none { o -> o.leagueId != ev.leagueId && w in terms[o.id]?.leagueWords.orEmpty() }
            }.toSet()
        }
        val titleWordUse = HashMap<String, Int>()
        multiEvents.forEach { ev -> LiveTvSportsCatalog.norm(ev.title).trim().split(' ').toSet().forEach { titleWordUse[it] = (titleWordUse[it] ?: 0) + 1 } }
        val rare: Map<String, Set<String>> = multiEvents.associate { ev ->
            ev.id to LiveTvSportsCatalog.norm(ev.title).trim().split(' ').filter { it in RARE_TOURNAMENT_WORDS && titleWordUse[it] == 1 }.toSet()
        }
        fun rareHit(evId: String, text: String) =
            rare[evId].orEmpty().any { LiveTvSportsCatalog.hasWord(text, it) } && ownLeague[evId].orEmpty().any { LiveTvSportsCatalog.hasWord(text, it) }
        fun distinctLeague(evId: String, text: String) = terms[evId]?.leagueWords.orEmpty()
            .any { it != "grand prix" && (leagueWordUse[it] ?: 0) <= 1 && LiveTvSportsCatalog.hasWord(text, it) }
        fun namesOther(evId: String, text: String): Boolean {
            val mine = terms[evId]?.leagueWords.orEmpty().toSet()
            return multiEvents.any { o ->
                o.id != evId && terms[o.id]?.leagueWords.orEmpty().any { it in mine } && specificHits(o.id, text) > 0
            }
        }

        // Games whose channel is already linked skip the guide search: the link decides.
        val linked = teamEvents.filter { ev ->
            val st = input.settings
            fun inList(k: String?) = k != null && k in byKey
            inList(st.eventChannels[ev.id]?.substringBeforeLast('|')) || inList(st.leagueChannels[ev.leagueId]) ||
                (st.teamChannels.isNotEmpty() && ev.sides.any { inList(st.teamChannels[teamChannelKey(ev.leagueId, it.team.id)]) }) ||
                (st.networkChannels.isNotEmpty() && ev.broadcasts.any { inList(st.networkChannels[networkKey(it)]) })
        }.mapTo(HashSet()) { it.id }

        // ---- 1. The guide, a half-hour slot at a time.
        val guideSlots = teamEvents.filter { input.readGuide && it.id !in linked }.groupBy { it.startMs / (30 * MINUTE) }.values.mapNotNull { slot ->
            val slotStart = slot.minOf { it.startMs }
            val slotEnd = slot.maxOf { it.startMs }
            val words = slot.flatMap { ev -> terms[ev.id]?.sqlWords.orEmpty() }.map { it.trim() }.filter { it.length >= 3 }.toSet()
            if (words.isEmpty()) null
            else GuideSlot(
                slot = slot,
                fromMs = slotStart - 100 * MINUTE - input.guide.shiftMs,
                toMs = slotEnd + 70 * MINUTE - input.guide.shiftMs,
                minStopMs = slotStart + 10 * MINUTE - input.guide.shiftMs,
                words = words,
            )
        }

        val rev = guideRevision(input.guide)
        val cacheKey = (rev * 1_000_003L + nd0.fingerprint) * 31 + input.guide.shiftMs
        val prevCache = if (input.readGuide && cacheKey == slotCacheKey) slotCache else emptyMap()
        val newCache = HashMap<Long, List<SlotFind>>()
        val toScan = ArrayList<GuideSlot>()
        val toScanSig = ArrayList<Long?>()
        var reused = 0
        for (gs in guideSlots) {
            val cacheable = gs.slot.none { it.id in noStart }
            val sig = if (cacheable) slotSignature(gs, discIds) else null
            val kept = sig?.let { prevCache[it] }
            if (kept != null) {
                kept.forEach { f -> add(f.eventId, f.key, f.score, f.how, f.program) }
                newCache[sig] = kept
                reused++
            } else {
                toScan += gs
                toScanSig += sig
            }
        }

        fun matchesFor(eventId: String, foundMap: Map<String, Found>): List<Match>? {
            val list = foundMap.values
                .filter { "$eventId|${it.key}" !in input.settings.blocked }
                .mapNotNull { f ->
                    val ch = byKey[f.key] ?: return@mapNotNull null
                    Match(
                        channel = ch,
                        score = f.score,
                        how = f.how,
                        program = f.program,
                        quality = input.quality[ch.id] ?: nameQuality(ch.name),
                        catchup = false,
                    )
                }
            if (list.isEmpty()) return null
            return sortMatches(list, input.settings.bestChannelFirst, rank).take(40)
        }
        fun urgent(ev: SportsEvent) = ev.state == GameState.LIVE ||
            (ev.state == GameState.PRE && ev.startMs in (input.now - 15 * MINUTE)..(input.now + 15 * MINUTE))

        // Live games' half-hours first, then the rest of the day.
        val urgentIdx = if (onUrgent == null) emptyList() else toScan.indices.filter { i -> toScan[i].slot.any(::urgent) }
        val passes = if (urgentIdx.isEmpty() || urgentIdx.size == toScan.size) listOf(toScan.indices.toList())
        else listOf(urgentIdx, toScan.indices.filter { it !in urgentIdx })

        val listings = if (toScan.isEmpty()) emptyList() else LiveTvSportsGuideScan.listingsFrom(input.guide.programs)

        for ((passNo, pass) in passes.withIndex()) {
            val passSlots = pass.map { toScan[it] }
            val scanSlots = passSlots.map { gs ->
                LiveTvSportsGuideScan.slotFor(gs.words, gs.fromMs, gs.toMs, gs.minStopMs)
            }
            val slotHits = LiveTvSportsGuideScan.hitsBySlot(scanSlots) { emit -> listings.forEach(emit) }
            passSlots.forEachIndexed { slotIndex, gs ->
                val slot = gs.slot
                val hits = slotHits[slotIndex]
                val finds = ArrayList<SlotFind>()
                toScanSig[pass[slotIndex]]?.let { newCache[it] = finds }
                if (hits.isEmpty()) return@forEachIndexed
                val prepared = hits.mapNotNull { (key, p0) ->
                    val ch = byKey[key] ?: return@mapNotNull null
                    val p = if (input.guide.shiftMs == 0L) p0 else p0.copy(startMillis = p0.startMillis + input.guide.shiftMs, endMillis = p0.endMillis + input.guide.shiftMs)
                    if (fillerOrLoop(ch, p)) return@mapNotNull null
                    val cat = LiveTvSportsCatalog.norm(p.category.orEmpty())
                    if (LiveTvSportsCatalog.hasWord(cat, "sports non event") || LiveTvSportsCatalog.hasWord(cat, "classic sport event")) return@mapNotNull null
                    val desc = p.description.orEmpty()
                    val sub = if ('\n' in desc) desc.substringBefore('\n').takeIf { it.length <= 90 } else null
                    val nt = LiveTvSportsCatalog.norm(p.title + (sub?.let { " $it" } ?: ""))
                    if (NOT_LIVE_WORDS.any { LiveTvSportsCatalog.hasWord(nt, it) }) return@mapNotNull null
                    Triple(key, p, nt to LiveTvSportsCatalog.norm(desc))
                }
                for (ev in slot) {
                    val t = terms[ev.id] ?: continue
                    for ((key, p, texts) in prepared) {
                        val (nt, nd) = texts
                        if (ev.id !in discIds && (LiveTvSportsCatalog.hasWord(nt, "disc golf") || LiveTvSportsCatalog.hasWord(nd, "disc golf"))) continue
                        if (p.startMillis > ev.startMs + 60 * MINUTE || p.endMillis < ev.startMs + 15 * MINUTE) continue
                        var score = t.scoreText(nt, nd)
                        if (ev.id in noStart) {
                            val hitsCount = specificHits(ev.id, nt) + specificHits(ev.id, nd)
                            if (!t.namesLeague(nt, nd) && hitsCount < 2) continue
                            when {
                                score > 0 -> Unit
                                hitsCount >= 1 -> score = 88
                                namesOther(ev.id, nt) || namesOther(ev.id, nd) -> continue
                                rareHit(ev.id, nt) -> score = 75
                                distinctLeague(ev.id, nt) || distinctLeague(ev.id, nd) -> score = 70
                                else -> continue
                            }
                        }
                        if (score <= 0) continue
                        if (p.startMillis < ev.startMs - 80 * MINUTE || p.startMillis > ev.startMs + 25 * MINUTE) score -= 10
                        add(ev.id, key, score, "Guide: " + p.title, p)
                        if (score > 0) finds += SlotFind(ev.id, key, score, "Guide: " + p.title, p)
                    }
                }
            }
            if (passNo == 0 && passes.size > 1 && onUrgent != null) {
                val ids = urgentIdx.flatMap { toScan[it].slot }.filter(::urgent).mapTo(HashSet()) { it.id }
                val early = HashMap<String, List<Match>>()
                for (id in ids) found[id]?.let { m -> matchesFor(id, m)?.let { early[id] = it } }
                if (early.isNotEmpty()) onUrgent(early)
            }
        }
        if (input.readGuide) {
            slotCache = newCache
            slotCacheKey = cacheKey
        }
        byGuide = found.size

        // ---- 2. The channel's own name.
        for (ev in teamEvents + guideFights) {
            if (ev.state == GameState.POST && ev.startMs < input.now - 5 * HOUR) continue
            val t = terms[ev.id] ?: continue
            val discEvent = ev.id in discIds
            forNamed(tokenIndex, t.anchorTokens(), names) { ch, nn ->
                if (!discEvent && ch.id in discNames) return@forNamed
                if (t.inName(nn)) { add(ev.id, ch.id, 95, "Channel name", null); byName++ }
                else if (ev.id in noStart) {
                    val hitsCount = specificHits(ev.id, nn)
                    when {
                        (hitsCount >= 1 && t.leagueInName(nn)) || hitsCount >= 2 -> { add(ev.id, ch.id, 90, "Channel name", null); byName++ }
                        !namesOther(ev.id, nn) && rareHit(ev.id, nn) -> { add(ev.id, ch.id, 85, "Channel name", null); byName++ }
                        !namesOther(ev.id, nn) && distinctLeague(ev.id, nn) -> { add(ev.id, ch.id, 78, "Channel name", null); byName++ }
                    }
                }
            }
        }

        // ---- 3. The network ESPN lists, with a sports show on at the time.
        val networkEvents = teamEvents.filter { it.broadcasts.isNotEmpty() && it.startMs > input.now - 5 * HOUR }
        val candidates = HashMap<String, List<LiveTvChannel>>()
        networkEvents.flatMap { it.broadcasts }.map { networkKey(it) }.distinct().forEach { n ->
            val mapped = NETWORKS[n]
            val words = if (mapped == null) n.split(' ').filter { it.length >= 3 && it !in GENERIC_NETWORK_WORDS } else emptyList()
            val pats = mapped ?: (words.ifEmpty { listOf(n).filter { it.length >= 3 } })
            if (pats.isEmpty()) return@forEach
            val not = NETWORK_NOT[n].orEmpty()
            val list = ArrayList<LiveTvChannel>()
            val anchors = pats.mapNotNull { it.trim().substringBefore(' ').takeIf { w -> w.isNotEmpty() } }.toSet()
            forNamed(tokenIndex, anchors, names) { ch, nn ->
                val isMatch = if (mapped != null) pats.any { LiveTvSportsCatalog.hasWord(nn, it) } else pats.all { LiveTvSportsCatalog.hasWord(nn, it) }
                if (isMatch && not.none { LiveTvSportsCatalog.hasWord(nn, it) }) list += ch
            }
            candidates[n] = list
        }
        networkEvents.groupBy { it.startMs / (30 * MINUTE) }.forEach { (_, slot) ->
            val at = slot.minOf { it.startMs } + 20 * MINUTE
            for (ev in slot) for (b in ev.broadcasts) {
                input.settings.networkChannels[networkKey(b)]?.let { key -> add(ev.id, key, 75, "Your channel for $b", null) }
            }
            val keys = slot.flatMap { ev -> ev.broadcasts.flatMap { candidates[networkKey(it)].orEmpty() } }.map { it.id }.distinct()
            if (keys.isEmpty()) return@forEach
            val onNow: Map<String, LiveTvEpgProgram?> = atTime(input.guide, at, keys)
            for (ev in slot) {
                val league = LiveTvSportsCatalog.league(ev.leagueId) ?: continue
                val sporty = (league.guideWords + SPORT_WORDS).map { LiveTvSportsCatalog.norm(it).trim() }
                for (b in ev.broadcasts) {
                    val n = networkKey(b)
                    input.settings.networkChannels[n]?.let { key -> add(ev.id, key, 75, "Your channel for $b", onNow[key]) }
                    if (ev.id in noStart) continue
                    val national = n in NATIONAL
                    candidates[n].orEmpty()
                        .map { ch ->
                            val p = onNow[ch.id]
                            val showText = p?.let { LiveTvSportsCatalog.norm(it.title + " " + (it.episode ?: "")) }
                            val score = when {
                                ev.id !in discIds && showText != null && LiveTvSportsCatalog.hasWord(showText, "disc golf") -> 0
                                p == null || showText == null -> if (keys.size < 400 && national) 45 else 0
                                terms[ev.id]?.otherGame(showText) == true -> 0
                                sporty.any { LiveTvSportsCatalog.hasWord(LiveTvSportsCatalog.norm(p.title), it) } &&
                                    NOT_LIVE_WORDS.none { LiveTvSportsCatalog.hasWord(LiveTvSportsCatalog.norm(p.title), it) } ->
                                    if (national) 62 else 52
                                else -> 0
                            }
                            Triple(ch, score, p)
                        }
                        .filter { it.second > 0 }
                        .sortedWith(
                            compareByDescending<Triple<LiveTvChannel, Int, LiveTvEpgProgram?>> { rank(it.first) }
                                .thenByDescending { qualityRank(input.quality[it.first.id] ?: nameQuality(it.first.name)) },
                        )
                        .take(if (national) 8 else 12)
                        .forEach { (ch, score, p) -> add(ev.id, ch.id, score, "$b listed by ESPN", p); byNetwork++ }
                }
            }
        }

        // ---- 4. Your own fixes: this game, then every game of a team or competition.
        for (ev in byId.values) {
            input.settings.eventChannels[ev.id]?.substringBeforeLast('|')?.let { add(ev.id, it, 200, "Your pick", null) }
            input.settings.leagueChannels[ev.leagueId]?.let { add(ev.id, it, 140, "Your channel for " + (LiveTvSportsCatalog.league(ev.leagueId)?.name ?: "this competition"), null) }
            if (input.settings.teamChannels.isNotEmpty()) for (side in ev.sides) {
                input.settings.teamChannels[teamChannelKey(ev.leagueId, side.team.id)]?.let { add(ev.id, it, 150, "Your channel for " + side.team.name, null) }
            }
        }

        val out = HashMap<String, List<Match>>()
        for ((eventId, m) in found) matchesFor(eventId, m)?.let { out[eventId] = it }
        val summary = "Sports: ${wanted.size} games and events in the next day or so · channels found for ${out.size} " +
            "(guide $byGuide, channel names $byName, networks $byNetwork, ${linked.size} linked games skipped the guide, " +
            "$reused of ${guideSlots.size} half-hours unchanged) · ${input.channels.size} channels searched"
        return Result(out, summary)
    }

    /** What the guide has on a channel at [atMs], or null. Guide times are already shifted here. */
    private fun atTime(guide: Guide, atMs: Long, keys: Collection<String>): Map<String, LiveTvEpgProgram?> {
        val out = HashMap<String, LiveTvEpgProgram?>()
        for (key in keys) {
            val shows = guide.programs[key] ?: continue
            val on = shows.firstOrNull { atMs >= it.startMillis && atMs < it.endMillis }
            out[key] = on?.let { p ->
                if (guide.shiftMs == 0L) p else p.copy(startMillis = p.startMillis + guide.shiftMs, endMillis = p.endMillis + guide.shiftMs)
            }
        }
        return out
    }

    /** A half-hour's finds, by what they depend on: the games and the words looked for. */
    private fun slotSignature(gs: GuideSlot, discIds: Set<String>): Long {
        var h = gs.fromMs * 31 + gs.toMs
        h = h * 31 + gs.minStopMs
        for (ev in gs.slot.sortedBy { it.id }) {
            h = h * 31 + ev.id.hashCode(); h = h * 31 + ev.startMs; h = h * 31 + ev.title.hashCode()
            h = h * 31 + ev.leagueId.hashCode(); h = h * 31 + (ev.subtitle?.hashCode() ?: 0)
            for (sd in ev.sides) { h = h * 31 + sd.team.id.hashCode(); h = h * 31 + sd.team.name.hashCode(); h = h * 31 + sd.team.fullName.hashCode() }
            if (ev.id in discIds) h = h * 31 + 7
        }
        for (w in gs.words.sorted()) h = h * 31 + w.hashCode()
        return h
    }

    /** Disc golf is its own sport: its events keep their matches, and no other event takes its shows. */
    private fun isDiscGolf(ev: SportsEvent): Boolean =
        LiveTvSportsCatalog.hasWord(LiveTvSportsCatalog.norm(ev.title), "disc golf") || ev.leagueId.contains("disc", ignoreCase = true)

    /** A channel's own listings that are never the game: filler loops and repeated blocks. */
    private fun fillerOrLoop(ch: LiveTvChannel, p: LiveTvEpgProgram): Boolean {
        val n = LiveTvSportsCatalog.norm(p.title)
        if (NOT_LIVE_WORDS.any { LiveTvSportsCatalog.hasWord(n, it) }) return true
        return false
    }

    /** Networks that show the same thing everywhere (no local stations). */
    private val NATIONAL = setOf(
        "espn", "espn2", "espnu", "espnews", "espn plus", "espn deportes", "fs1", "fs2", "nfl net", "nfl network", "nfln",
        "nba tv", "nhl net", "nhl network", "mlb net", "mlb network", "tnt", "tbs", "trutv", "usa net", "usa network",
        "cbssn", "cbs sports network", "btn", "big ten network", "secn", "sec network", "accn", "acc network",
        "golf", "golf channel", "tennis channel", "fox deportes", "tudn", "univision", "telemundo", "universo", "peacock",
        "prime video", "paramount plus", "apple tv", "netflix", "bein sports", "nbcsn", "mlb tv", "max", "truetv",
        "sky sports", "sky sports main event", "sky sports football", "sky sports premier league", "sky sports arena",
        "tnt sports", "dazn", "itv", "itv1", "itv4", "bbc", "bbc one", "bbc two", "bbc iplayer",
        "tsn", "sportsnet", "sportsnet one", "ctv", "cbc",
        "fox sports australia", "kayo", "stan sport", "seven", "nine", "optus sport",
    )

    /** Words a network's own name is never worth searching on. */
    private val GENERIC_NETWORK_WORDS = setOf("sports", "network", "tv", "channel", "the", "regional", "home", "plus")

    /** How each network appears in channel names. */
    private val NETWORKS: Map<String, List<String>> = mapOf(
        "fox" to listOf("fox"),
        "cbs" to listOf("cbs"),
        "nbc" to listOf("nbc"),
        "abc" to listOf("abc"),
        "espn" to listOf("espn"),
        "espn2" to listOf("espn2", "espn 2"),
        "espnu" to listOf("espnu", "espn u"),
        "espnews" to listOf("espnews", "espn news"),
        "espn plus" to listOf("espn plus"),
        "espn deportes" to listOf("espn deportes"),
        "fs1" to listOf("fs1", "fox sports 1"),
        "fs2" to listOf("fs2", "fox sports 2"),
        "nfl net" to listOf("nfl network", "nfl net", "nfln"),
        "nfl network" to listOf("nfl network", "nfl net", "nfln"),
        "nfln" to listOf("nfl network", "nfl net", "nfln"),
        "nba tv" to listOf("nba tv", "nbatv"),
        "nhl net" to listOf("nhl network", "nhl net"),
        "nhl network" to listOf("nhl network", "nhl net"),
        "mlb net" to listOf("mlb network", "mlb net"),
        "mlb network" to listOf("mlb network", "mlb net"),
        "tnt" to listOf("tnt"),
        "tbs" to listOf("tbs"),
        "trutv" to listOf("trutv", "tru tv"),
        "usa net" to listOf("usa network", "usa net"),
        "usa network" to listOf("usa network", "usa net"),
        "cbssn" to listOf("cbs sports network", "cbssn", "cbs sports net"),
        "cbs sports network" to listOf("cbs sports network", "cbssn", "cbs sports net"),
        "btn" to listOf("big ten network", "btn", "big ten"),
        "big ten network" to listOf("big ten network", "btn", "big ten"),
        "secn" to listOf("sec network", "secn"),
        "sec network" to listOf("sec network", "secn"),
        "accn" to listOf("acc network", "accn"),
        "acc network" to listOf("acc network", "accn"),
        "golf" to listOf("golf channel", "golf"),
        "golf channel" to listOf("golf channel", "golf"),
        "tennis channel" to listOf("tennis channel"),
        "fox deportes" to listOf("fox deportes"),
        "tudn" to listOf("tudn"),
        "univision" to listOf("univision"),
        "telemundo" to listOf("telemundo"),
        "universo" to listOf("universo"),
        "peacock" to listOf("peacock"),
        "prime video" to listOf("prime video", "amazon prime"),
        "paramount plus" to listOf("paramount plus", "paramount"),
        "apple tv" to listOf("apple tv", "mls season pass"),
        "netflix" to listOf("netflix"),
        "bein sports" to listOf("bein sports", "bein"),
        "max" to listOf("max", "hbo max"),
        "sky sports" to listOf("sky sports"),
        "sky sports main event" to listOf("sky sports main event", "sky sports 1"),
        "sky sports football" to listOf("sky sports football"),
        "sky sports premier league" to listOf("sky sports premier league", "sky sports prem"),
        "sky sports arena" to listOf("sky sports arena"),
        "sky sports racing" to listOf("sky sports racing"),
        "sky sports f1" to listOf("sky sports f1", "sky sports formula 1"),
        "sky sports cricket" to listOf("sky sports cricket"),
        "sky sports golf" to listOf("sky sports golf"),
        "sky sports tennis" to listOf("sky sports tennis"),
        "tnt sports" to listOf("tnt sports"),
        "tnt sports 1" to listOf("tnt sports 1"),
        "tnt sports 2" to listOf("tnt sports 2"),
        "dazn" to listOf("dazn"),
        "itv" to listOf("itv1", "itv"),
        "itv4" to listOf("itv4"),
        "bbc" to listOf("bbc one", "bbc two", "bbc"),
        "bbc iplayer" to listOf("bbc iplayer", "bbc one", "bbc two"),
        "tsn" to listOf("tsn"),
        "sportsnet" to listOf("sportsnet"),
        "sportsnet one" to listOf("sportsnet one"),
        "ctv" to listOf("ctv"),
        "cbc" to listOf("cbc"),
        "fox sports australia" to listOf("fox sports", "foxsports"),
        "kayo" to listOf("kayo"),
        "stan sport" to listOf("stan sport"),
        "seven" to listOf("channel 7", "seven network", "7mate"),
        "nine" to listOf("channel 9", "nine network", "9gem"),
        "optus sport" to listOf("optus sport"),
        "bein sports 1" to listOf("bein sports 1", "bein 1"),
        "bein sports 2" to listOf("bein sports 2", "bein 2"),
        "bein sports 3" to listOf("bein sports 3", "bein 3"),
    )

    /** Channel-name words that rule a channel out for that network (FOX News is not FOX). */
    private val NETWORK_NOT: Map<String, List<String>> = mapOf(
        "fox" to listOf("news", "business", "deportes", "sports 1", "sports 2", "fs1", "fs2", "soccer", "weather", "life", "kids", "movies", "classics", "comedy", "nation", "family", "crime", "reality"),
        "cbs" to listOf("news", "sports", "cbssn", "golazo", "reality", "drama", "action"),
        "nbc" to listOf("news", "nbcsn", "sports", "universo", "golf"),
        "abc" to listOf("news", "family", "kids", "me", "australia"),
        "espn" to listOf("2", "u", "news", "deportes", "classic", "plus", "espn2", "espnu", "espnews"),
        "tnt" to listOf("sports 1", "sports 2", "sports 3", "sports 4", "sports 5", "drama", "series", "film", "comedy"),
        "tbs" to listOf("news"),
        "max" to listOf("cinemax", "maximum", "maxx", "movies"),
        "golf" to listOf("tv"),
        "paramount plus" to listOf("network", "comedy"),
        "itv" to listOf("itv2", "itv3", "itv4", "itvbe"),
        "bbc" to listOf("news", "parliament", "alba", "four"),
        "seven" to listOf("news", "mate extra"),
        "nine" to listOf("news", "gem extra"),
    )

    /** Words that make a show on a sports network look like a game (not news or a talk show). */
    private val SPORT_WORDS = listOf(
        "football", "basketball", "hockey", "baseball", "soccer", "game", "live", "ncaa", "college", "sports",
        "nfl", "nba", "nhl", "mlb", "mls", "playoff", "playoffs", "bowl", "series",
    )

    /** A guide title that is plainly not a live game. */
    private val NOT_LIVE_WORDS = listOf(
        "replay", "repeated", "repeat", "highlights", "classic", "archive", "story of", "best of",
    )

    /** Words too common to tell one tournament or race from another. */
    private val GENERIC_TOURNAMENT_WORDS = setOf(
        "atp", "wta", "tour", "tennis", "golf", "open", "cup", "championship", "championships", "masters",
        "classic", "international", "invitational", "presented", "the", "for", "and", "ladies", "mens", "womens",
        "grand", "prix", "race", "series", "world", "trophy", "tournament", "challenger", "final", "finals",
        "round", "qualifying", "practice", "sprint", "week", "weekend", "live", "season", "formula", "edition",
    )

    /** Of those, the ones that pick out one event when no other event running now has them in its name. */
    private val RARE_TOURNAMENT_WORDS = setOf(
        "final", "finals", "masters", "championship", "championships", "classic", "invitational",
        "cup", "trophy", "challenger", "international", "open",
    )

    /** A network as keyed ("ESPN+" -> "espn plus", "USA Net" -> "usa net"). */
    fun networkKey(name: String): String =
        LiveTvSportsCatalog.norm(name.replace("+", " plus")).trim()

    /** The picture quality a channel's own name claims, if any. */
    fun nameQuality(name: String): String? {
        val n = LiveTvSportsCatalog.norm(name)
        return when {
            listOf("4k", "uhd", "2160", "2160p").any { LiveTvSportsCatalog.hasWord(n, it) } -> "4K"
            listOf("fhd", "1080", "1080p", "1080i").any { LiveTvSportsCatalog.hasWord(n, it) } -> "FHD"
            listOf("hd", "720", "720p").any { LiveTvSportsCatalog.hasWord(n, it) } -> "HD"
            listOf("sd", "480", "576").any { LiveTvSportsCatalog.hasWord(n, it) } -> "SD"
            else -> null
        }
    }

    fun qualityRank(q: String?): Int = when (q) {
        "4K" -> 4
        "FHD" -> 3
        "HD" -> 2
        "SD" -> 1
        else -> 2
    }

    /** Your own region's words, as channel names and groups use them. */
    internal val REGION_WORDS = mapOf(
        "UK" to listOf("uk", "gb", "united kingdom", "britain", "england", "scotland"),
        "IE" to listOf("ie", "ireland", "irish", "irl", "eir"),
        "US" to listOf("us", "usa", "united states"),
        "CA" to listOf("ca", "canada", "can"),
        "AU" to listOf("au", "aus", "australia", "nz", "new zealand"),
    )

    private val LANGUAGE_WORDS = mapOf(
        "es" to listOf("es", "esp", "spain", "spanish", "espanol", "latino", "latin", "latam", "mx", "mexico", "argentina", "deportes"),
        "fr" to listOf("fr", "fra", "france", "french", "francais"),
        "de" to listOf("de", "ger", "germany", "german", "deutsch", "deutschland"),
        "it" to listOf("it", "ita", "italy", "italia", "italian", "italiano"),
        "pt" to listOf("pt", "por", "portugal", "portuguese", "br", "brasil", "brazil"),
        "nl" to listOf("nl", "netherlands", "dutch", "nederland"),
        "pl" to listOf("pl", "poland", "polish", "polska"),
        "tr" to listOf("tr", "turkey", "turkish", "turkiye"),
        "ar" to listOf("arabic", "arab", "mena"),
        "ru" to listOf("ru", "russia", "russian"),
    )

    private val LANGUAGE_TAG = Regex("""[\[(]([A-Za-z]{2,3})[\])]""")

    /** The language a channel's name or group says it is in, if any. */
    fun channelLanguage(ch: LiveTvChannel): String? {
        val prefix = if (ch.name.contains(':') || ch.name.contains('|'))
            LiveTvSportsCatalog.norm(ch.name.substringBefore(':').substringBefore('|').take(16)) else " "
        val tags = LiveTvSportsCatalog.norm(LANGUAGE_TAG.findAll(ch.name).joinToString(" ") { it.groupValues[1] })
        val group = LiveTvSportsCatalog.norm(ch.group.orEmpty().substringBefore('|').substringBefore(':'))
        return LANGUAGE_WORDS.entries.firstOrNull { (_, w) ->
            w.any { LiveTvSportsCatalog.hasWord(prefix, it) || LiveTvSportsCatalog.hasWord(tags, it) || (it.length > 3 && LiveTvSportsCatalog.hasWord(group, it)) }
        }?.key
    }

    /** Where a channel says it is from, as [LiveTvSportsChannelRegion] codes it. */
    fun channelRegionCode(ch: LiveTvChannel): String? {
        channelLanguage(ch)?.let { return "lang:$it" }
        val prefix = if (ch.name.contains(':') || ch.name.contains('|'))
            LiveTvSportsCatalog.norm(ch.name.substringBefore(':').substringBefore('|').take(16)) else " "
        val tags = LiveTvSportsCatalog.norm(LANGUAGE_TAG.findAll(ch.name).joinToString(" ") { it.groupValues[1] })
        val group = LiveTvSportsCatalog.norm(ch.group.orEmpty())
        return REGION_WORDS.entries.firstOrNull { (_, w) ->
            w.any { LiveTvSportsCatalog.hasWord(prefix, it) || LiveTvSportsCatalog.hasWord(tags, it) || LiveTvSportsCatalog.hasWord(group, it) }
        }?.key
    }

    private val COPY_WORDS = setOf(
        "4k", "uhd", "2160", "2160p", "fhd", "1080", "1080p", "1080i", "hd", "720", "720p", "sd", "480", "576",
        "hevc", "h265", "h264", "50fps", "60fps", "fps", "backup", "alt",
    )

    /** The same channel's copies (ESPN FHD, ESPN HD, ESPN SD) share this; other regions do not. */
    fun copyKey(ch: LiveTvChannel): String =
        LiveTvSportsCatalog.norm(ch.name.replace("+", " plus")).split(' ').filter { it.isNotEmpty() && it !in COPY_WORDS }.joinToString(" ")

    /** [list] with each channel's copies together: one entry per channel. */
    fun groupCopies(list: List<Match>, playingKey: String? = null): List<List<Match>> {
        val groups = LinkedHashMap<String, MutableList<Match>>()
        list.forEach { m -> groups.getOrPut(copyKey(m.channel).ifBlank { m.channel.id }) { ArrayList() } += m }
        return groups.values.map { g ->
            val i = g.indexOfFirst { it.channel.id == playingKey }
            if (i > 0) listOf(g[i]) + g.filterIndexed { j, _ -> j != i } else g
        }
    }

    /** How much a channel is preferred for any game, given the viewer's settings and region. */
    fun preferenceRank(settings: LiveTvSportsSettings, deviceLanguage: String = "en"): (LiveTvChannel) -> Int {
        val groups = settings.preferredGroups.map { it.lowercase().trim() }.toSet()
        val words = REGION_WORDS[LiveTvSportsCatalog.regionOf(settings, "")] ?: emptyList()
        val myLanguage = deviceLanguage.lowercase().substringBefore('-')
        return { ch ->
            when {
                groups.isNotEmpty() && ch.group.orEmpty().lowercase().trim() in groups -> 2
                channelLanguage(ch)?.let { it != myLanguage } == true -> -1
                words.isNotEmpty() && (
                    LiveTvSportsCatalog.norm(ch.group.orEmpty()).let { g -> words.any { LiveTvSportsCatalog.hasWord(g, it) } } ||
                        LiveTvSportsCatalog.norm(ch.name.substringBefore(':').substringBefore('|').take(16)).let { n ->
                            (ch.name.contains(':') || ch.name.contains('|')) && words.any { LiveTvSportsCatalog.hasWord(n, it) }
                        }
                    ) -> 1
                else -> 0
            }
        }
    }

    /** Your own picks first, then your groups and region, then how sure and how good. */
    fun sortMatches(list: List<Match>, bestFirst: Boolean, rank: (LiveTvChannel) -> Int = { 0 }): List<Match> {
        fun band(score: Int) = when {
            score >= 150 -> 3
            score >= 80 -> 2
            score >= 55 -> 1
            else -> 0
        }
        return if (bestFirst) list.sortedWith(
            compareByDescending<Match> { if (band(it.score) == 3) 1 else 0 }
                .thenByDescending { rank(it.channel) }
                .thenByDescending { band(it.score) }
                .thenByDescending { qualityRank(it.quality) }
                .thenByDescending { it.score }
                .thenBy { it.channel.name.length },
        ) else list.sortedWith(
            compareByDescending<Match> { if (band(it.score) == 3) 1 else 0 }
                .thenByDescending { rank(it.channel) }
                .thenByDescending { it.score }
                .thenBy { it.channel.channelNumber ?: Int.MAX_VALUE },
        )
    }

    /** A channel's names worked out once per channel list, kept between searches. */
    private class NameData(
        val fingerprint: Long,
        val names: List<Pair<LiveTvChannel, String>>,
        val tokenIndex: Map<String, List<Int>>,
        val discNames: Set<String>,
    )

    private var nameData: NameData? = null

    private fun nameData(channels: List<LiveTvChannel>): NameData {
        var fp = channels.size.toLong()
        for (ch in channels) fp = fp * 31 + ch.id.hashCode() * 17L + ch.name.hashCode()
        nameData?.let { if (it.fingerprint == fp) return it }
        val names = channels.mapNotNull { ch ->
            if (isBanner(ch.name)) null
            else ch to LiveTvSportsCatalog.norm(ch.name.replace("+", " plus").replace("@", " at"))
        }
        val tokenIndex = HashMap<String, MutableList<Int>>()
        names.forEachIndexed { i, (_, nn) ->
            nn.split(' ').filter { it.isNotEmpty() }.distinct().forEach { tok -> tokenIndex.getOrPut(tok) { ArrayList() }.add(i) }
        }
        val discNames = names.filter { (_, nn) -> LiveTvSportsCatalog.hasWord(nn, "disc golf") }.mapTo(HashSet()) { it.first.id }
        return NameData(fp, names, tokenIndex, discNames).also { nameData = it }
    }

    /** Runs [block] over the channels (in list order) whose name has one of [tokens] as a word. */
    private inline fun forNamed(
        index: Map<String, List<Int>>,
        tokens: Set<String>,
        names: List<Pair<LiveTvChannel, String>>,
        block: (LiveTvChannel, String) -> Unit,
    ) {
        val hits = kotlin.collections.HashSet<Int>()
        for (tok in tokens) index[tok]?.forEach { hits.add(it) }
        hits.sorted().forEach { i ->
            val (ch, nn) = names[i]
            block(ch, nn)
        }
    }

    private val BANNER_RUN = Regex("([#=*~_▬━─•■◆★|\\-])\\1{2,}")

    /** A separator in the channel list ("##### USA SPORTS #####"), not a channel. */
    fun isBanner(name: String): Boolean {
        if (BANNER_RUN.containsMatchIn(name)) return true
        val letters = name.count { it.isLetterOrDigit() }
        return name.length >= 6 && letters * 10 < name.length * 4
    }
}

/** The key a team's own channel is saved under: the same club or country in every competition. */
internal fun teamChannelKey(leagueId: String, teamId: String): String =
    LiveTvSportsCatalog.teamFamily(leagueId) + "|" + teamId
