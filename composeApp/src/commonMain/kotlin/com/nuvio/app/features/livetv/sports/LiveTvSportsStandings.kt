package com.nuvio.app.features.livetv.sports

/**
 * League tables, ported from the reference `SportsStandings`.
 *
 * ESPN's tables for the leagues it covers (any sport with one, plus the F1, NASCAR and IndyCar
 * driver championships) and TheSportsDB's for the rest.
 *
 * The interesting part is not the fetching but the shape: a feed gives divisions inside
 * conferences, in an order that is not always meaningful (NBA divisions arrive worst-first), and
 * with columns that differ by sport. This turns that into the three views a viewer thinks in —
 * division, conference, whole league — and a table whose columns are the ones the feed actually
 * filled in.
 */

/** A column of the table: [key] picks the value from a row, [label] heads it ("W", "GD", "PTS"). */
data class StandingsColumn(val key: String, val label: String)

/** What a place in the table leads to (Champions League, relegation…), with its colour. */
data class StandingsZone(val label: String, val color: Long)

data class StandingsRow(
    /** The team's (or driver's) id in its feed. */
    val id: String,
    val name: String,
    val shortName: String,
    val abbr: String,
    val logo: String?,
    val pos: Int,
    /** Column key -> what to show. */
    val values: Map<String, String>,
    /** Last results, oldest first ("WDLWW"), when known. */
    val form: String? = null,
    val zone: StandingsZone? = null,
    /** US sports: "x" clinched a playoff place, "y" the division, "z" first in the conference, "e" out. */
    val clincher: String? = null,
    val clincherText: String? = null,
    /** Playoff seed (US sports), when given. */
    val seed: Int? = null,
    /** Places moved since the last round: + up, - down. */
    val change: Int? = null,
    val record: String? = null,
    val home: String? = null,
    val road: String? = null,
    val streak: String? = null,
    /** Win % (US sports) or points (tables), for sorting a merged view. */
    val sortValue: Double = 0.0,
    /** A driver, not a team. */
    val athlete: Boolean = false,
    /** The team's colours (from its league's team list), for its row. */
    val color: Long? = null,
    val altColor: Long? = null,
)

/** A division, a conference, a group, or the whole league. [parent]: its conference, if any. */
data class StandingsGroup(val name: String, val parent: String?, val rows: List<StandingsRow>)

enum class StandingsView { DIVISION, CONFERENCE, LEAGUE }

enum class StandingsKind {
    /** Points tables (football, rugby, Aussie rules…): P W D L GD PTS. */
    TABLE,

    /** US sports: W L PCT GB STRK. */
    RECORD,

    /** Hockey: GP W L OTL PTS. */
    HOCKEY,

    /** Drivers' championship. */
    RACING,
}

data class Standings(
    val leagueId: String,
    val season: String?,
    val kind: StandingsKind,
    val columns: List<StandingsColumn>,
    /** The smallest groups the feed gives (divisions, or the league's single table). */
    val groups: List<StandingsGroup>,
    val source: String,
    val fetchedAt: Long,
) {
    /** The conferences (AFC, NFC…), when the groups have them. */
    val conferences: List<String>
        get() = groups.mapNotNull { it.parent }.distinct()

    /** True when there are divisions inside conferences (Division / Conference / League make sense). */
    val hasDivisions: Boolean
        get() = conferences.isNotEmpty()

    /** The groups for a view: divisions of one conference, a whole conference, or the league. */
    fun view(view: StandingsView, conference: String?): List<StandingsGroup> {
        if (!hasDivisions) return groups
        // An unknown conference falls back to the first rather than showing nothing, so a
        // remembered selection that no longer exists does not empty the screen.
        val conf = conference?.takeIf { it in conferences } ?: conferences.first()
        return when (view) {
            StandingsView.DIVISION -> groups.filter { it.parent == conf }
            StandingsView.CONFERENCE -> listOf(
                merged(conf, groups.filter { it.parent == conf }.flatMap { it.rows }, bySeed = true),
            )
            StandingsView.LEAGUE -> listOf(
                merged(
                    LiveTvSportsCatalog.league(leagueId)?.name ?: "League",
                    groups.flatMap { it.rows },
                    bySeed = false,
                ),
            )
        }
    }

    private fun merged(name: String, rows: List<StandingsRow>, bySeed: Boolean): StandingsGroup {
        // Only sort by seed when every row has one; a partial set would put the seeded rows in
        // order and the rest nowhere in particular.
        val sorted = if (bySeed && rows.all { it.seed != null }) {
            rows.sortedBy { it.seed }
        } else {
            rows.sortedByDescending { it.sortValue }
        }
        return StandingsGroup(name, null, sorted.mapIndexed { index, row -> row.copy(pos = index + 1) })
    }

    /** Where [teamId] is: its group and row (in the smallest groups). */
    fun find(teamId: String): Pair<StandingsGroup, StandingsRow>? {
        for (group in groups) {
            group.rows.firstOrNull { it.id == teamId }?.let { return group to it }
        }
        return null
    }

    /** "2nd in Premier League", "1st in AFC West", for a team's row header. */
    fun placeText(teamId: String): String? {
        val (group, row) = find(teamId) ?: return null
        val where = when {
            groups.size == 1 -> LiveTvSportsCatalog.league(leagueId)?.name ?: group.name
            else -> shortGroupName(group.name)
        }
        return ordinal(row.pos) + " in " + where
    }

    /**
     * Playoff lines for a merged conference (or league) view: after these places, a line
     * ("Playoffs", "Play-In"). Only for US leagues with seeds.
     */
    fun playoffLines(view: StandingsView): List<Pair<Int, String>> {
        val conferenceView = (hasDivisions && view == StandingsView.CONFERENCE) || (!hasDivisions && groups.size > 1)
        val leagueView = !hasDivisions && groups.size == 1
        return when (leagueId) {
            "football/nfl" -> if (conferenceView) listOf(7 to "Playoff line") else emptyList()
            "basketball/nba" -> if (conferenceView) listOf(6 to "Playoffs", 10 to "Play-In") else emptyList()
            "hockey/nhl" -> if (conferenceView) listOf(8 to "Playoff line") else emptyList()
            "baseball/mlb" -> if (conferenceView) listOf(6 to "Playoff line") else emptyList()
            "soccer/usa.1" -> if (conferenceView || groups.size > 1) listOf(9 to "Playoff line") else emptyList()
            "basketball/wnba" -> if (leagueView || view == StandingsView.LEAGUE) listOf(8 to "Playoff line") else emptyList()
            else -> emptyList()
        }
    }

    companion object {
        /**
         * "1st", "2nd", "3rd", "4th" … "11th", "12th", "13th" … "21st".
         *
         * The teens are the trap: 11, 12 and 13 take "th", not "st", "nd" and "rd", and a table
         * that says "11st" reads as broken.
         */
        fun ordinal(n: Int): String {
            val suffix = if (n % 100 in 11..13) {
                "th"
            } else {
                when (n % 10) {
                    1 -> "st"
                    2 -> "nd"
                    3 -> "rd"
                    else -> "th"
                }
            }
            return "$n$suffix"
        }

        /** "American Football Conference" -> "AFC"; "AFC West" stays. */
        fun shortGroupName(name: String): String = when (name) {
            "American Football Conference" -> "AFC"
            "National Football Conference" -> "NFC"
            "American League" -> "AL"
            "National League" -> "NL"
            else -> name
        }


        // ------------------------------------------------------------------ afcon qualifying

        private const val AFCON_QUAL = "soccer/caf.nations_qual"

        /** AFCON 2027's hosts: in the finals whatever happens. Update when the next finals' qualifiers start. */
        private val afconHosts = setOf("kenya", "tanzania", "uganda")
        private val zoneQualified = StandingsZone("Qualified for the finals", 0xFF2E9E5B)
        private val zoneHosts = StandingsZone("Qualified as hosts", 0xFFD4A017)
        private val zoneInPlace = StandingsZone("In a qualifying place", 0xFF5FA8E6)
        private val zoneOut = StandingsZone("Can't qualify", 0xFF6B7280)

        /**
         * AFCON qualifying groups: who has made it, who is only in a qualifying place for now, and
         * who can no longer get there.
         *
         * The top two go through, except in a group with a host, where the host is in anyway and
         * only the best of the others goes through. "Made it" means no team below can still reach
         * (or tie) their points; level on points is never counted as safe, because the tiebreaks
         * can go either way. Other leagues are left exactly as they are.
         */
        fun withQualifying(s: Standings): Standings {
            if (s.leagueId != AFCON_QUAL || s.kind != StandingsKind.TABLE) return s
            return s.copy(groups = s.groups.map { g -> g.copy(rows = afconGroup(g.rows)) })
        }

        private fun afconGroup(rows: List<StandingsRow>): List<StandingsRow> {
            if (rows.size < 2) return rows
            fun isHost(r: StandingsRow): Boolean =
                r.name.trim().lowercase() in afconHosts || r.shortName.trim().lowercase() in afconHosts
            val places = if (rows.any { isHost(it) }) 1 else 2
            // Everyone plays everyone home and away.
            val games = 2 * (rows.size - 1)
            fun pts(r: StandingsRow): Int = r.values["points"]?.trim()?.toIntOrNull() ?: 0
            fun left(r: StandingsRow): Int =
                (games - (r.values["gamesPlayed"]?.trim()?.toIntOrNull() ?: 0)).coerceAtLeast(0)
            fun most(r: StandingsRow): Int = pts(r) + 3 * left(r)
            val rest = rows.filterNot { isHost(it) }.sortedBy { it.pos }
            val finished = rest.all { left(it) == 0 }
            return rows.map { r ->
                val zone = if (isHost(r)) {
                    zoneHosts
                } else {
                    val others = rest.filter { it.id != r.id }
                    val inPlace = rest.indexOfFirst { it.id == r.id } in 0 until places
                    val made = if (finished) inPlace else others.count { most(it) >= pts(r) } < places
                    val out = if (finished) !inPlace else others.count { pts(it) > most(r) } >= places
                    when {
                        made -> zoneQualified
                        out -> zoneOut
                        inPlace -> zoneInPlace
                        else -> null
                    }
                }
                r.copy(zone = zone, clincher = null, clincherText = null)
            }
        }

        // ------------------------------------------------------------------ form and place changes

        /** Last five results (oldest first) for each team, from finished games we know of. */
        fun formFrom(events: List<SportsEvent>, leagueId: String): Map<String, String> {
            val out = HashMap<String, ArrayList<Pair<Long, Char>>>()
            for (event in events) {
                if (event.leagueId != leagueId || event.state != GameState.POST) continue
                val away = event.away ?: continue
                val home = event.home ?: continue
                val awayScore = away.score?.toDoubleOrNull() ?: continue
                val homeScore = home.score?.toDoubleOrNull() ?: continue
                fun result(us: Double, them: Double): Char = if (us > them) 'W' else if (us < them) 'L' else 'D'
                out.getOrPut(away.team.id) { ArrayList() } += event.startMs to result(awayScore, homeScore)
                out.getOrPut(home.team.id) { ArrayList() } += event.startMs to result(homeScore, awayScore)
            }
            return out.mapValues { (_, list) ->
                list.sortedBy { it.first }.takeLast(5).map { it.second }.joinToString("")
            }
        }

        /** Adds [form] to rows that do not already have their own. */
        fun withForm(s: Standings, form: Map<String, String>): Standings {
            if (form.isEmpty() || s.kind == StandingsKind.RACING) return s
            return s.copy(
                groups = s.groups.map { group ->
                    group.copy(
                        rows = group.rows.map { row ->
                            if (row.form != null) row else row.copy(form = form[row.id]?.takeIf { it.isNotEmpty() })
                        },
                    )
                },
            )
        }

        /**
         * Places moved since the last round.
         *
         * [memory] is what was saved last time (JSON), or null; returns the table with the moves
         * and what to save now. A "round" has passed when the games played (or wins and losses)
         * add up to more than last time — which is why the total is accumulated across the whole
         * table rather than kept per row: one round moves everyone.
         */
        fun withChanges(s: Standings, memory: String?): Pair<Standings, String> {
            val now = HashMap<String, Int>()
            var total = 0.0
            for (group in s.groups) {
                for (row in group.rows) {
                    now[group.name + "|" + row.id] = row.pos
                    total += row.values["gamesPlayed"]?.toDoubleOrNull()
                        ?: ((row.values["wins"]?.toDoubleOrNull() ?: 0.0) +
                            (row.values["losses"]?.toDoubleOrNull() ?: 0.0) +
                            (row.values["ties"]?.toDoubleOrNull() ?: 0.0))
                    if (s.kind == StandingsKind.RACING) total += row.values["points"]?.toDoubleOrNull() ?: 0.0
                }
            }
            val old = runCatching { memory?.let { Feeds.root(it) } }.getOrNull()
            val oldTotal = old?.let { Feeds.double(it, "total", -1.0) } ?: -1.0

            fun read(node: kotlinx.serialization.json.JsonObject?): Map<String, Int> {
                if (node == null) return emptyMap()
                val map = HashMap<String, Int>()
                node.keys.forEach { key -> map[key] = Feeds.int(node, key) }
                return map
            }

            val oldNow = read(old?.let { Feeds.obj(it, "now") })
            val base: Map<String, Int> = when {
                old == null -> emptyMap()
                total > oldTotal -> oldNow // a round was played since: last time's table is the one to compare with
                else -> read(old.let { Feeds.obj(it, "base") })
            }
            val saveTotal = if (total > oldTotal || old == null) total else oldTotal
            val save = Feeds.text(
                Feeds.objOf(
                    "total" to kotlinx.serialization.json.JsonPrimitive(saveTotal),
                    "now" to Feeds.objOf(*now.toPrimitives()),
                    "base" to Feeds.objOf(*base.toPrimitives()),
                ),
            )
            if (base.isEmpty()) return s to save
            val changed = s.copy(
                groups = s.groups.map { group ->
                    group.copy(
                        rows = group.rows.map { row ->
                            if (row.change != null) {
                                row
                            } else {
                                val before = base[group.name + "|" + row.id]
                                if (before == null || before == row.pos) row else row.copy(change = before - row.pos)
                            }
                        },
                    )
                },
            )
            return changed to save
        }

        // ------------------------------------------------------------------ helpers

        /** "#81D6AC" (or ESPN's occasional "##B5E7CE") as a colour. */
        fun parseColor(value: String?): Long? {
            val hex = value?.trim()?.trimStart('#')
                ?.takeIf { it.length == 6 && it.all { ch -> ch.isLetterOrDigit() } } ?: return null
            return hex.toLongOrNull(16)?.let { 0xFF000000L or it }
        }

        /** A colour for a zone the feed does not colour (TheSportsDB's notes). */
        fun zoneColor(label: String): Long {
            val lower = label.lowercase()
            return when {
                "relegat" in lower -> 0xFFE53935
                "champions" in lower -> 0xFF2B7DE9
                "europa" in lower && "conference" !in lower -> 0xFFF39C12
                "conference" in lower -> 0xFF27AE60
                "play" in lower -> 0xFF8E6CEF
                "promot" in lower -> 0xFF2E9E5B
                else -> 0xFF5FA8E6
            }
        }

        /** A position map as JSON primitives, for the saved memory. */
        private fun Map<String, Int>.toPrimitives(): Array<Pair<String, kotlinx.serialization.json.JsonElement>> =
            map { (key, value) -> key to kotlinx.serialization.json.JsonPrimitive(value) }.toTypedArray()

        /** A decimal with at most one place, which is what a "-3.5" games-behind wants. */
        internal fun fmt(value: Double): String =
            if (value == kotlin.math.floor(value)) value.toLong().toString() else formatOneDecimal(value)

        private fun formatOneDecimal(value: Double): String {
            // Half away from zero, not kotlin.math.round's half up: -12.25 is -12.3, where round
            // would give -12.2 because -122.5 rounds toward positive infinity. Games behind are
            // always negative, so the difference is visible on every half-game.
            val tenths = value * 10
            val scaled = (if (tenths < 0) kotlin.math.ceil(tenths - 0.5) else kotlin.math.floor(tenths + 0.5)).toLong()
            val negative = scaled < 0
            // Work in magnitudes: -0.5 has a whole part of zero, so building the sign from the
            // integer division alone would drop it and print "0.5" for a half game behind.
            val magnitude = if (negative) -scaled else scaled
            val whole = magnitude / 10
            val tenth = magnitude % 10
            return (if (negative) "-" else "") + "$whole.$tenth"
        }

        /** The ESPN address for [league]'s standings (US leagues by division). */
        fun espnUrl(league: League): String? {
            val path = league.espnPath ?: return null
            val divisions = path in setOf("football/nfl", "basketball/nba", "hockey/nhl", "baseball/mlb")
            return "https://site.api.espn.com/apis/v2/sports/$path/standings" + if (divisions) "?level=3" else ""
        }
    }
}
