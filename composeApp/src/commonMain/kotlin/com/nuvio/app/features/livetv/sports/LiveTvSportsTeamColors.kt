package com.nuvio.app.features.livetv.sports

/**
 * One place for team colours, so a club looks the same on every screen and on every day ahead.
 *
 * ESPN gives a team's colours on most feeds, but not all of them: a schedule has them, a scoreboard
 * sometimes does not, and a team that only appears in a tournament will be seen first without them.
 * Drawing from whichever feed happened to carry them means the same club changes colour as the
 * viewer moves between days, which reads as a bug.
 *
 * So real colours are learned and remembered, keyed by team within its family (the same side in a
 * league and its cups) and by name within its sport. When a team arrives without real colours it is
 * painted from what has been learned; when nothing has, it gets the steady stand-in [clubColor]
 * derives from its own name — the same one everywhere, which is what the feeds themselves fall back
 * to.
 *
 * All functions here are pure: the caller owns the storage. `learn` returns the colours to keep,
 * `load` returns what a colour file held, and `paint` takes the learned state with it.
 */
object LiveTvSportsTeamColors {

    /** The two colours learned for a team. */
    data class Pick(val color: Long?, val alt: Long?)

    /** A team in the downloaded file, with the league the file puts it in. */
    data class FileTeam(val tsdbLeague: String, val pick: Pick)

    /** What has been learned so far. Pass the same instance to [learn] and [paint]. */
    class Known(
        /** Real colours seen in the feeds, by "family|teamId". */
        val byId: MutableMap<String, Pick> = HashMap(),
        /** Real colours seen in the feeds, by "sport|normalised name". */
        val byName: MutableMap<String, Pick> = HashMap(),
        /** The downloaded file's colours, by its own team id. */
        var fileById: Map<String, Pick> = emptyMap(),
        /** The downloaded file's colours, by normalised name, in league order. */
        var fileByName: Map<String, List<FileTeam>> = emptyMap(),
        /** Answers already worked out, cleared whenever something is learned. */
        internal val memo: MutableMap<String, Pick> = HashMap(),
    )

    private val NONE = Pick(null, null)

    /** A steady stand-in colour from a team's name — the one the feeds use. */
    fun standIn(name: String): Long = LiveTvSportsFeeds.clubColor(name)

    /**
     * Whether [team]'s colour is only the stand-in, not something real.
     *
     * Recognising it matters: a stand-in must not be learned as the team's real colour, or it would
     * be copied onto every other team of that name and would also stop a better colour arriving
     * from the file later.
     */
    fun isStandIn(team: TeamInfo): Boolean {
        val color = team.color ?: return false
        if (team.altColor != null) return false
        val name = team.fullName.ifBlank { team.name }
        return name.isNotBlank() && color == standIn(name)
    }

    /** Whether [team] carries colours a feed really gave it. */
    fun isReal(team: TeamInfo): Boolean =
        (team.color != null || team.altColor != null) && !isStandIn(team)

    /**
     * The sport a league plays, or null when the catalogue does not carry it.
     *
     * Null rather than a placeholder: a name match is only allowed between teams of the same sport,
     * and "same" against a placeholder would match every unknown league with every other. The
     * downloaded file names leagues by nuvio-data's own ids, which are mostly not the catalogue's,
     * so an unknown one has to match nothing rather than everything.
     */
    private fun sportOf(leagueId: String): String? =
        LiveTvSportsCatalog.league(leagueId)?.sport?.name

    private fun idKey(team: TeamInfo): String =
        LiveTvSportsCatalog.teamFamily(team.leagueId) + "|" + team.id

    private fun nameKey(sport: String?, name: String): String =
        sport + "|" + LiveTvSportsCatalog.norm(name).trim()

    /** Remembers a team's real colours; anything else is ignored. */
    fun learn(team: TeamInfo, known: Known = Known()) {
        if (!isReal(team) || team.id.isBlank()) return
        val pick = Pick(team.color, team.altColor)
        val key = idKey(team)
        if (known.byId.containsKey(key)) return
        known.byId[key] = pick
        known.memo.clear()
        val sport = sportOf(team.leagueId)
        listOf(team.fullName, team.name)
            .filter { it.isNotBlank() }
            .distinct()
            .forEach { name -> if (!known.byName.containsKey(nameKey(sport, name))) known.byName[nameKey(sport, name)] = pick }
    }

    /** Remembers the colours of every team a set of events names. */
    fun learnAll(events: List<SportsEvent>, known: Known = Known()) {
        for (event in events) {
            event.away?.let { learn(it.team, known) }
            event.home?.let { learn(it.team, known) }
        }
    }

    /**
     * Reads a downloaded colour file. Returns false when it held no colours at all.
     *
     * The shape is `{"leagues": {"eng.1": {"teams": [{id, name, short, c, c2, alt}]}}}`; the league
     * key is the file's own id, so `tsdb/` is prefixed the way the catalogue names those leagues.
     */
    fun load(raw: String, known: Known = Known()): Boolean {
        val root = Feeds.root(raw) ?: return false
        val leagues = Feeds.obj(root, "leagues") ?: return false
        val ids = HashMap<String, Pick>()
        val names = HashMap<String, MutableList<FileTeam>>()

        for (leagueId in leagues.keys) {
            val teams = Feeds.arr(Feeds.obj(leagues, leagueId), "teams") ?: continue
            for (index in 0 until teams.size) {
                val team = Feeds.objAt(teams, index) ?: continue
                val pick = Pick(
                    LiveTvSportsTime.hexColor(Feeds.str(team, "c")),
                    LiveTvSportsTime.hexColor(Feeds.str(team, "c2")),
                )
                if (pick.color == null && pick.alt == null) continue
                // Not putIfAbsent: that is a JVM-only Map extension, so it compiles for
                // Android and fails Kotlin/Native. The first team seen wins the id.
                Feeds.str(team, "id")?.takeIf { it.isNotBlank() }?.let { id ->
                    if (id !in ids) ids[id] = pick
                }

                val alt = Feeds.arr(team, "alt")
                val everyName = buildList {
                    Feeds.str(team, "name")?.let(::add)
                    Feeds.str(team, "short")?.let(::add)
                    if (alt != null) for (position in 0 until alt.size) {
                        add(Feeds.text(alt[position]))
                    }
                }
                    .filter { it.length >= 3 }
                    // norm() pads its result for whole-word matching; a map key must be the bare
                    // word, or nothing will ever look it up.
                    .map { LiveTvSportsCatalog.norm(it).trim() }
                    .distinct()
                // The file names leagues by nuvio-data's ids, which are usually not the
                // catalogue's. Keep the id it gave, but prefer a catalogue league of the same name
                // when one exists, so the sport is known and the name match can use it.
                val catalogueId = LiveTvSportsCatalog.leagues
                    .firstOrNull { l ->
                        l.id == leagueId || l.id.endsWith("/" + leagueId) ||
                            l.espnPath?.endsWith("/" + leagueId) == true
                    }
                    ?.id
                    ?: "tsdb/$leagueId"
                val fileTeam = FileTeam(catalogueId, pick)
                everyName.forEach { name -> names.getOrPut(name) { ArrayList(1) } += fileTeam }
            }
        }
        if (ids.isEmpty()) return false
        known.fileById = ids
        known.fileByName = names
        known.memo.clear()
        return true
    }

    /**
     * The colours to show for [team], or null when its own are already real.
     *
     * In order: what a feed gave this team, the file's colour by id for a league the file itself
     * supplies, then a name match from the feeds, then a name match from the file restricted to the
     * same sport — the last restriction because "United" alone names a club in several.
     */
    private fun pickFor(team: TeamInfo, known: Known): Pick? {
        if (isReal(team)) return null
        val key = idKey(team) + "|" + (team.color ?: 0L)
        known.memo[key]?.let { cached -> return cached.takeIf { it !== NONE } }

        val found = known.byId[idKey(team)]
            ?: (if (team.leagueId.startsWith("tsdb/")) known.fileById[team.id] else null)
            ?: run {
                val sport = sportOf(team.leagueId)
                val names = listOf(team.fullName, team.name).filter { it.isNotBlank() }.distinct()
                if (sport == null) {
                    null
                } else {
                    names.firstNotNullOfOrNull { name -> known.byName[nameKey(sport, name)] }
                        ?: names.firstNotNullOfOrNull { name ->
                            known.fileByName[LiveTvSportsCatalog.norm(name).trim()]
                                ?.firstOrNull { fileTeam -> sportOf(fileTeam.tsdbLeague) == sport }
                                ?.pick
                        }
                }
            }

        // Bounded so a season of fixtures cannot grow it without limit; clearing is cheap because
        // every answer is worked out again from the maps above.
        if (known.memo.size > 4000) known.memo.clear()
        known.memo[key] = found ?: NONE
        return found
    }

    /** [team] with the best colours known, unchanged when it already has its real ones. */
    fun paint(team: TeamInfo, known: Known = Known()): TeamInfo {
        val pick = pickFor(team, known) ?: return team
        return team.copy(color = pick.color, altColor = pick.alt)
    }

    private fun paint(side: Side?, known: Known): Side? {
        if (side == null) return null
        val team = paint(side.team, known)
        return if (team === side.team) side else side.copy(team = team)
    }

    /** [event] with both sides painted. */
    fun paint(event: SportsEvent, known: Known = Known()): SportsEvent {
        val away = paint(event.away, known)
        val home = paint(event.home, known)
        return if (away === event.away && home === event.home) event else event.copy(away = away, home = home)
    }

    /** [events] with every side painted; the same list instance when nothing changed. */
    fun paintAll(events: List<SportsEvent>, known: Known = Known()): List<SportsEvent> {
        var changed = false
        val out = events.map { event ->
            paint(event, known).also { if (it !== event) changed = true }
        }
        return if (changed) out else events
    }
}
