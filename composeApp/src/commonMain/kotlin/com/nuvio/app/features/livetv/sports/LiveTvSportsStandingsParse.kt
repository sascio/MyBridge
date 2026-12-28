package com.nuvio.app.features.livetv.sports

import kotlinx.serialization.json.JsonObject

/**
 * Reading a table out of an ESPN standings feed, ported from the reference `parseEspn`.
 *
 * ESPN puts competitions inside conferences inside divisions, and which of those is the useful
 * unit differs by sport: the NFL wants divisions inside conferences, the Premier League has a
 * single table, and a drivers' championship has a list of people. The feed also labels its
 * columns differently by sport, and sometimes in its own words entirely (cricket).
 *
 * So the work here is three things: find the leaves of that tree, decide what kind of table this
 * is, and keep only the columns the feed actually filled in. A table with a column of dashes
 * looks broken, and a table with the wrong columns (P/W/D/L shown for a basketball season) is
 * worse than one with fewer.
 */
object LiveTvSportsStandingsParse {

    fun parseEspn(league: League, raw: String, now: Long): Standings? {
        val root = Feeds.root(raw) ?: return null

        class Leaf(val name: String, val parent: String?, val node: JsonObject)

        val leaves = ArrayList<Leaf>()
        var season: String? = null

        // A node with a filled-in standings block is a leaf; its children are not descended into,
        // because a conference's own table and its divisions' tables would otherwise both appear.
        fun walk(node: JsonObject, parent: String?) {
            val standingsNode = Feeds.obj(node, "standings")
            val entries = Feeds.arr(standingsNode, "entries")
            if (standingsNode != null && entries != null && entries.size > 0) {
                if (season == null) {
                    season = Feeds.str(standingsNode, "seasonDisplayName")
                        ?: Feeds.str(standingsNode, "season")
                }
                leaves += Leaf(
                    Feeds.str(node, "name") ?: Feeds.str(node, "abbreviation") ?: league.name,
                    parent,
                    node,
                )
            }
            val children = Feeds.arr(node, "children") ?: return
            // A node with children: its name is the parent of what is inside (a conference).
            val name = Feeds.str(node, "name")
            for (index in 0 until children.size) {
                Feeds.objAt(children, index)?.let { walk(it, if (node === root) null else name) }
            }
        }
        walk(root, null)
        if (leaves.isEmpty()) return null

        // Racing: the drivers' table only (ESPN puts it first).
        val firstLeaf = leaves.first()
        val firstEntry = Feeds.objAt(Feeds.arr(Feeds.obj(firstLeaf.node, "standings"), "entries"), 0)
        val athletes = firstEntry != null && Feeds.has(firstEntry, "athlete")
        val used = if (athletes) leaves.take(1) else leaves

        val statNames = HashSet<String>()
        for (leaf in used) {
            val entry = Feeds.objAt(Feeds.arr(Feeds.obj(leaf.node, "standings"), "entries"), 0) ?: continue
            Feeds.objects(Feeds.arr(entry, "stats")).forEach { stat ->
                Feeds.str(stat, "name")?.let { statNames += it }
            }
        }

        val kind = when {
            athletes -> StandingsKind.RACING
            "otLosses" in statNames -> StandingsKind.HOCKEY
            league.sport == Sport.FOOTBALL ||
                ("points" in statNames && "ties" in statNames && "winPercent" !in statNames) -> StandingsKind.TABLE
            else -> StandingsKind.RECORD
        }

        val groups = used.map { leaf ->
            val entries = Feeds.objects(Feeds.arr(Feeds.obj(leaf.node, "standings"), "entries"))
            StandingsGroup(leaf.name, leaf.parent, parseEntries(entries, kind))
        }

        val anyTies = groups.any { group ->
            group.rows.any { row ->
                val ties = row.values["ties"] ?: "0"
                ties != "0" && ties.isNotBlank()
            }
        }

        fun column(key: String, label: String) = StandingsColumn(key, label)

        val columns = when (kind) {
            StandingsKind.TABLE -> listOf(
                column("gamesPlayed", "P"), column("wins", "W"), column("ties", "D"),
                column("losses", "L"), column("pointDifferential", "GD"), column("points", "PTS"),
            )
            StandingsKind.HOCKEY -> listOf(
                column("gamesPlayed", "GP"), column("wins", "W"), column("losses", "L"),
                column("otLosses", "OTL"), column("points", "PTS"), column("streak", "STRK"),
            )
            StandingsKind.RACING -> listOf(column("points", "PTS"), column("behind", "BEHIND"))
            StandingsKind.RECORD -> listOfNotNull(
                column("wins", "W"), column("losses", "L"),
                if (anyTies) column("ties", "T") else null,
                column("winPercent", "PCT"), column("gamesBehind", "GB"), column("streak", "STRK"),
            )
        }

        // Only the columns the feed actually filled in. "behind" is computed for racing, so it
        // is always kept.
        var filled = columns.filter { col ->
            col.key == "behind" || groups.any { group -> group.rows.any { !it.values[col.key].isNullOrBlank() } }
        }

        // A table in the feed's own words (cricket: matches, won, lost, no result, points, net
        // run rate): its columns as it labels them, when the usual ones are not there. A football
        // feed always names its games played, so this never fires for a sport we model properly.
        if (filled.size < 2 && !athletes) {
            val first = Feeds.objAt(Feeds.arr(Feeds.obj(used.first().node, "standings"), "entries"), 0)
            val own = Feeds.objects(Feeds.arr(first, "stats")).mapNotNull { stat ->
                val name = Feeds.str(stat, "name") ?: return@mapNotNull null
                if (name in setOf("rank", "rankChange", "clincher", "playoffSeed")) return@mapNotNull null
                if (Feeds.str(stat, "displayValue").isNullOrBlank()) return@mapNotNull null
                val label = Feeds.str(stat, "abbreviation")
                    ?: Feeds.str(stat, "shortDisplayName")
                    ?: Feeds.str(stat, "displayName")
                    ?: name
                StandingsColumn(name, label.uppercase().take(5))
            }.distinctBy { it.key }.take(7)
            if (own.size >= 2) filled = own
        }

        return Standings.withQualifying(
            Standings(
                leagueId = league.id,
                season = season,
                kind = kind,
                columns = filled,
                groups = groups,
                source = "ESPN",
                fetchedAt = now,
            ),
        )
    }

    /**
     * The rows of one group, in table order.
     *
     * The feed's own rank is trusted when every row has one. Otherwise the playoff seed is used,
     * because ESPN's order inside a division is not reliable (NBA divisions arrive worst-first).
     * Failing both, the feed's order stands, and a position is filled in only where the feed gave
     * none: a gap in the ranks is usually a point deduction or a tie, and closing it would hide
     * that.
     */
    private fun parseEntries(entries: List<JsonObject>, kind: StandingsKind): List<StandingsRow> {
        val rows = entries.mapNotNull { entry -> runCatching { parseEntry(entry, kind) }.getOrNull() }
        val ranked = when {
            rows.all { it.pos > 0 } -> rows.sortedBy { it.pos }
            rows.isNotEmpty() && rows.all { it.seed != null } -> rows.sortedBy { it.seed }
            else -> rows
        }
        val withPos = ranked.mapIndexed { index, row -> if (row.pos > 0) row else row.copy(pos = index + 1) }
        if (kind != StandingsKind.RACING || withPos.isEmpty()) return withPos
        // Racing: points behind the leader. An en dash for the leader, which is how a
        // championship table reads.
        val lead = withPos.first().values["points"]?.toDoubleOrNull() ?: return withPos
        return withPos.map { row ->
            val points = row.values["points"]?.toDoubleOrNull()
            val behind = if (points == null || row.pos == 1) "–" else "-" + Standings.fmt(lead - points)
            row.copy(values = row.values + ("behind" to behind))
        }
    }

    private fun parseEntry(entry: JsonObject, kind: StandingsKind): StandingsRow? {
        val team = Feeds.obj(entry, "team")
        val athlete = Feeds.obj(entry, "athlete")
        val who = team ?: athlete ?: return null
        val id = Feeds.str(who, "id") ?: return null

        val stats = HashMap<String, JsonObject>()
        var record: String? = null
        var home: String? = null
        var road: String? = null
        Feeds.objects(Feeds.arr(entry, "stats")).forEach { stat ->
            when (Feeds.str(stat, "type").orEmpty().lowercase()) {
                "total" -> record = Feeds.str(stat, "summary") ?: Feeds.str(stat, "displayValue")
                "home" -> home = Feeds.str(stat, "summary") ?: Feeds.str(stat, "displayValue")
                "road", "away" -> road = Feeds.str(stat, "summary") ?: Feeds.str(stat, "displayValue")
            }
            Feeds.str(stat, "name")?.let { stats[it] = stat }
        }

        fun shown(name: String): String? = stats[name]?.let { stat ->
            Feeds.str(stat, "displayValue")?.trim()?.takeIf { it.isNotEmpty() }
        }
        fun num(name: String): Double? = stats[name]?.let { stat ->
            (stat["value"] as? kotlinx.serialization.json.JsonPrimitive)
                ?.content?.toDoubleOrNull()
        }

        // Every stat by its name: the usual columns, and a feed's own ones like cricket's.
        val values = HashMap<String, String>()
        for (key in stats.keys) shown(key)?.let { values[key] = it }
        if (kind == StandingsKind.RACING) {
            (shown("championshipPts") ?: shown("points"))?.let { values["points"] = it }
        }
        // A games-behind of "-" is an en dash, which is what a table prints.
        if (values["gamesBehind"] == "-") values["gamesBehind"] = "–"

        val rank = num("rank")?.toInt() ?: 0
        val note = Feeds.obj(entry, "note")
        val zone = Feeds.str(note, "description")?.let { description ->
            StandingsZone(
                description,
                Standings.parseColor(Feeds.str(note, "color")) ?: Standings.zoneColor(description),
            )
        }
        // "*" means "no clincher", and the field is a one- or two-letter code.
        val clincher = shown("clincher")?.takeIf { it != "*" && it.length <= 2 }
        val clincherText = stats["clincher"]?.let { Feeds.str(it, "description") }
        val change = num("rankChange")?.toInt()?.takeIf { it != 0 }

        val sortValue = when (kind) {
            StandingsKind.TABLE, StandingsKind.HOCKEY, StandingsKind.RACING ->
                (num("points") ?: num("championshipPts") ?: 0.0) * 1000 + (num("pointDifferential") ?: 0.0)
            StandingsKind.RECORD -> (num("winPercent") ?: 0.0) * 1000 + (num("wins") ?: 0.0)
        }

        val logo = Feeds.objAt(Feeds.arr(team, "logos"), 0)?.let { Feeds.str(it, "href") }
            ?: Feeds.obj(athlete, "flag")?.let { Feeds.str(it, "href") }
        val name = Feeds.str(who, "displayName") ?: Feeds.str(who, "name") ?: return null

        return StandingsRow(
            id = id,
            name = name,
            shortName = Feeds.str(who, "shortDisplayName") ?: Feeds.str(who, "shortName") ?: name,
            abbr = Feeds.str(who, "abbreviation") ?: name.take(3).uppercase(),
            logo = logo,
            pos = rank,
            values = values,
            zone = zone,
            clincher = clincher,
            clincherText = clincherText,
            seed = num("playoffSeed")?.toInt()?.takeIf { it > 0 },
            change = change,
            record = record,
            home = home,
            road = road,
            streak = shown("streak"),
            sortValue = sortValue,
            // A driver, not a team: the reference's own test, kept because an athlete-only entry
            // is what a racing table is made of.
            athlete = athlete != null && team == null,
        )
    }
    /**
     * The table an extra-league file carries (TheSportsDB's, rebuilt every few hours), or null.
     *
     * Its field names are single letters — p, w, d, l, gd, pts — because they come from a compact
     * file, so they are mapped onto the same column keys the ESPN parser produces. That is what
     * lets the rest of the app treat a table from either source identically.
     */
    fun parseTsdb(league: League, raw: String, now: Long): Standings? {
        val root = Feeds.root(raw) ?: return null
        val arr = Feeds.arr(root, "table") ?: return null
        if (arr.size == 0) return null

        val rows = Feeds.objects(arr).mapNotNull { entry ->
            val id = Feeds.str(entry, "id") ?: return@mapNotNull null
            val name = Feeds.str(entry, "name") ?: return@mapNotNull null
            val values = HashMap<String, String>()
            fun put(key: String, value: String?) {
                value?.takeIf { it.isNotBlank() && it != "null" }?.let { values[key] = it }
            }
            put("gamesPlayed", Feeds.str(entry, "p"))
            put("wins", Feeds.str(entry, "w"))
            put("ties", Feeds.str(entry, "d"))
            put("losses", Feeds.str(entry, "l"))
            // A goal difference reads "+12" when positive, which is how a table column is set.
            put(
                "pointDifferential",
                Feeds.str(entry, "gd")?.let { gd ->
                    gd.toIntOrNull()?.let { if (it > 0) "+$it" else "$it" } ?: gd
                },
            )
            put("points", Feeds.str(entry, "pts"))
            val note = Feeds.str(entry, "note")
            StandingsRow(
                id = id,
                name = name,
                shortName = name,
                abbr = name.take(3).uppercase(),
                logo = Feeds.str(entry, "badge"),
                pos = Feeds.int(entry, "pos", 0),
                values = values,
                // Only W, D and L survive: a form string may carry other letters for other sports.
                form = Feeds.str(entry, "form")?.uppercase()?.filter { it in "WDL" }?.takeLast(5)?.ifBlank { null },
                zone = note?.let { StandingsZone(it, Standings.zoneColor(it)) },
                sortValue = Feeds.double(entry, "pts", 0.0) * 1000 + Feeds.double(entry, "gd", 0.0),
            )
        }
        if (rows.isEmpty()) return null

        val sorted = rows.sortedBy { if (it.pos > 0) it.pos else Int.MAX_VALUE }
            .mapIndexed { index, row -> if (row.pos > 0) row else row.copy(pos = index + 1) }
        val columns = listOf(
            StandingsColumn("gamesPlayed", "P"), StandingsColumn("wins", "W"),
            StandingsColumn("ties", "D"), StandingsColumn("losses", "L"),
            StandingsColumn("pointDifferential", "GD"), StandingsColumn("points", "PTS"),
        ).filter { column -> sorted.any { !it.values[column.key].isNullOrBlank() } }

        return Standings(
            leagueId = league.id,
            season = Feeds.str(root, "season"),
            kind = StandingsKind.TABLE,
            columns = columns,
            groups = listOf(StandingsGroup(league.name, null, sorted)),
            source = "FotMob",
            fetchedAt = now,
        )
    }
}
