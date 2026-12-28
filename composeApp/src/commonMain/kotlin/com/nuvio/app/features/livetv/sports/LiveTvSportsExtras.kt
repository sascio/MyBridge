package com.nuvio.app.features.livetv.sports

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * More about a game, for the bottom of its page: the same ESPN summary the latest scoring comes
 * from (one request for both). Every part is optional: ESPN gives different things for different
 * sports and at different times, and a part it doesn't give simply isn't shown.
 *
 * Ported from the reference `SportsExtras.kt`.
 */

/** One team stat, side by side ("TOTAL YARDS 214 · 331"). Values for the bars when they're numbers. */
data class StatLine(
    val label: String,
    val away: String,
    val home: String,
    val awayValue: Double?,
    val homeValue: Double?,
)

/** A game's leader: "PASSING · Patrick Mahomes · 22/31, 236 YDS, 1 TD". [teamId]: whose. */
data class Performer(
    val category: String,
    val name: String,
    val line: String,
    val teamId: String?,
)

/** A team's last results, newest last ("W", "L", "D"). */
data class FormRow(val teamId: String?, val team: String, val results: List<String>)

/** One earlier meeting: when, and how it went ("Everton 0–2 Arsenal"). */
data class Meeting(val dateMs: Long?, val text: String)

/** A line of the league table. [mine]: one of this game's teams. */
data class TableRow(
    val pos: String,
    val team: String,
    val a: String,
    val b: String,
    val c: String,
    val mine: Boolean,
)

/** A team's starting line-up (football). */
data class Lineup(
    val team: String,
    val teamId: String?,
    val formation: String?,
    val players: List<String>,
)

data class GameExtras(
    val stats: List<StatLine> = emptyList(),
    val performers: List<Performer> = emptyList(),
    val form: List<FormRow> = emptyList(),
    val meetings: List<Meeting> = emptyList(),
    val tableTitle: String? = null,
    val tableHead: List<String> = emptyList(),
    val table: List<TableRow> = emptyList(),
    val venue: String? = null,
    val city: String? = null,
    val tempF: Int? = null,
    val conditions: String? = null,
    val referee: String? = null,
    val attendance: Int? = null,
    /** Chances before (or during) the game, in percent: home, away, draw. */
    val homeWin: Double? = null,
    val awayWin: Double? = null,
    val draw: Double? = null,
    /** The home team's chance through the game (0–1), oldest first. */
    val winHistory: List<Float> = emptyList(),
    val lineups: List<Lineup> = emptyList(),
) {
    val hasMatchInfo: Boolean
        get() = venue != null || tempF != null || referee != null || attendance != null

    val hasOdds: Boolean
        get() = homeWin != null && awayWin != null
}

/**
 * Reads the extra parts of an ESPN summary. Every section is guarded on its own: one section
 * being shaped unexpectedly must not lose the others, which is why each is wrapped rather than
 * allowed to take the whole summary down.
 */
object LiveTvSportsExtras {

    private fun JsonObject.s(name: String): String? =
        Feeds.str(this, name)?.takeIf { it.isNotBlank() && it != "null" }

    /**
     * "54.2%", "24:12", "4-11", "331" -> a number for the bars (the first one in "4-11").
     *
     * Minutes and seconds become a count of minutes, so "24:12" sits between "23:00" and "25:00"
     * on a bar rather than being read as 24.
     */
    private fun num(v: String?): Double? {
        val t = v?.trim()?.removeSuffix("%") ?: return null
        Regex("""^(\d+):(\d{2})$""").find(t)?.let { m ->
            return m.groupValues[1].toDouble() * 60 + m.groupValues[2].toDouble()
        }
        return Regex("""^-?\d+(?:\.\d+)?""").find(t)?.value?.toDoubleOrNull()
    }

    /** The stats worth a line, per sport, in order (ESPN's own names). Others fill in up to six. */
    private fun preferred(sport: Sport): List<String> = when (sport) {
        Sport.AMERICAN_FOOTBALL ->
            listOf("totalYards", "netPassingYards", "rushingYards", "turnovers", "possessionTime", "thirdDownEff")
        Sport.FOOTBALL -> listOf("possessionPct", "totalShots", "shotsOnTarget", "wonCorners", "foulsCommitted", "saves")
        Sport.BASKETBALL -> listOf("fieldGoalPct", "threePointFieldGoalPct", "totalRebounds", "assists", "turnovers", "steals")
        Sport.HOCKEY -> listOf("shotsTotal", "powerPlayGoals", "hits", "blockedShots", "takeaways", "faceoffPercent")
        Sport.BASEBALL -> listOf("hits", "runs", "errors", "homeRuns", "strikeouts", "walks")
        else -> emptyList()
    }

    fun parse(root: JsonObject, event: SportsEvent, sport: Sport): GameExtras {
        val homeId = event.home?.team?.id
        val awayId = event.away?.team?.id
        val names = listOfNotNull(event.home?.team, event.away?.team).associate { it.id to it.name }
        fun nameOf(id: String?, fallback: String?) = names[id] ?: fallback ?: ""
        return GameExtras(
            stats = runCatching { stats(root, sport, homeId) }.getOrDefault(emptyList()),
            performers = runCatching { performers(root) }.getOrDefault(emptyList()),
            form = runCatching { form(root, ::nameOf) }.getOrDefault(emptyList()),
            meetings = runCatching { meetings(root, ::nameOf) }.getOrDefault(emptyList()),
            lineups = runCatching { lineups(root, ::nameOf) }.getOrDefault(emptyList()),
        )
            .let { e -> runCatching { table(root, e, setOfNotNull(homeId, awayId), names.values.toSet()) }.getOrDefault(e) }
            .let { e -> runCatching { info(root, e) }.getOrDefault(e) }
            .let { e -> runCatching { odds(root, e) }.getOrDefault(e) }
    }

    // ---- team stats (boxscore)

    private fun stats(root: JsonObject, sport: Sport, homeId: String?): List<StatLine> {
        val teams = Feeds.objects(Feeds.arr(Feeds.obj(root, "boxscore"), "teams"))
        if (teams.size != 2) return emptyList()

        fun isHome(t: JsonObject) = t.s("homeAway") == "home" ||
            (Feeds.obj(t, "team")?.s("id") == homeId && homeId != null)

        val home = teams.firstOrNull(::isHome) ?: teams[1]
        val away = teams.firstOrNull { it !== home } ?: teams[0]

        // Some sports group their stats ("batting": [...]): one flat list either way.
        fun flat(t: JsonObject): Map<String, Pair<String, String>> {
            val out = LinkedHashMap<String, Pair<String, String>>()
            fun add(o: JsonObject) {
                val name = o.s("name") ?: return
                val value = o.s("displayValue") ?: return
                if (!out.containsKey(name)) out[name] = (o.s("label") ?: o.s("displayName") ?: name) to value
            }
            Feeds.objects(Feeds.arr(t, "statistics")).forEach { o ->
                val inner = Feeds.arr(o, "stats")
                if (inner != null) Feeds.objects(inner).forEach(::add) else add(o)
            }
            return out
        }

        val h = flat(home)
        val a = flat(away)
        val keys = preferred(sport).filter { it in h && it in a }.toMutableList()
        if (keys.size < 4) h.keys.filter { it in a && it !in keys }.take(6 - keys.size).forEach { keys += it }
        return keys.take(6).map { k ->
            val label = (h[k]?.first ?: k).uppercase()
            val av = a.getValue(k).second
            val hv = h.getValue(k).second
            StatLine(label, av, hv, num(av), num(hv))
        }
    }

    // ---- leaders

    private fun performers(root: JsonObject): List<Performer> {
        val perTeam = Feeds.objects(Feeds.arr(root, "leaders"))
        if (perTeam.isEmpty()) return emptyList()
        // [{team, leaders: [{displayName, leaders: [{displayValue, athlete}]}]}], one per team.
        val byTeam = perTeam.map { t ->
            val teamId = Feeds.obj(t, "team")?.s("id")
            Feeds.objects(Feeds.arr(t, "leaders")).mapNotNull { cat ->
                val top = Feeds.objects(Feeds.arr(cat, "leaders")).firstOrNull() ?: return@mapNotNull null
                val athlete = Feeds.obj(top, "athlete")
                val name = athlete?.let { it.s("displayName") ?: it.s("shortName") } ?: return@mapNotNull null
                Performer(
                    (cat.s("shortDisplayName") ?: cat.s("displayName") ?: cat.s("name") ?: "")
                        .uppercase()
                        .replace(" YARDS", "").replace("YARDS", "").trim(),
                    name,
                    top.s("displayValue") ?: "",
                    teamId,
                )
            }
        }
        // Both teams' first two kinds (passing, then rushing…), each team's leader in turn.
        val out = ArrayList<Performer>()
        for (i in 0 until 3) for (list in byTeam) list.getOrNull(i)?.let { out += it }
        return out.distinctBy { it.name + it.category }.take(4)
    }

    // ---- last five

    private fun form(root: JsonObject, nameOf: (String?, String?) -> String): List<FormRow> {
        val lists = Feeds.objects(Feeds.arr(root, "lastFiveGames"))
            .ifEmpty { Feeds.objects(Feeds.arr(Feeds.obj(root, "boxscore"), "form")) }
        return lists.mapNotNull { t ->
            val team = Feeds.obj(t, "team")
            val id = team?.s("id")
            val results = Feeds.objects(Feeds.arr(t, "events"))
                .mapNotNull { e -> e.s("gameResult")?.uppercase()?.take(1) }
            if (results.isEmpty()) {
                null
            } else {
                FormRow(id, nameOf(id, team?.s("displayName") ?: team?.s("shortDisplayName")), results.take(5).reversed())
            }
        }.take(2)
    }

    /** `yyyy-MM-dd'T'HH:mm`, read as UTC. */
    private fun dateOf(s: String?): Long? = LiveTvSportsTime.parseIso(s?.take(16))

    // ---- earlier meetings

    private fun meetings(root: JsonObject, nameOf: (String?, String?) -> String): List<Meeting> {
        val t = Feeds.objects(Feeds.arr(root, "headToHeadGames")).firstOrNull() ?: return emptyList()
        val team = Feeds.obj(t, "team")
        val teamId = team?.s("id")
        val teamName = nameOf(teamId, team?.s("displayName"))
        return Feeds.objects(Feeds.arr(t, "events")).mapNotNull { e ->
            val opp = Feeds.obj(e, "opponent")
            val oppName = nameOf(opp?.s("id"), opp?.s("displayName") ?: opp?.s("abbreviation"))
            val hs = e.s("homeTeamScore")
            val ascore = e.s("awayTeamScore")
            val homeIsTeam = e.s("homeTeamId") == teamId
            val text = if (hs != null && ascore != null) {
                if (homeIsTeam) "$teamName $hs–$ascore $oppName" else "$oppName $hs–$ascore $teamName"
            } else {
                e.s("score")?.let { "$teamName $it $oppName" } ?: return@mapNotNull null
            }
            Meeting(dateOf(e.s("gameDate")), text)
        }.take(3)
    }

    // ---- line-ups (football)

    private fun lineups(root: JsonObject, nameOf: (String?, String?) -> String): List<Lineup> =
        Feeds.objects(Feeds.arr(root, "rosters")).mapNotNull { r ->
            val team = Feeds.obj(r, "team")
            val starters = Feeds.objects(Feeds.arr(r, "roster"))
                .filter { Feeds.bool(it, "starter") }
                .mapNotNull { p ->
                    val athlete = Feeds.obj(p, "athlete")
                    val n = athlete?.let { it.s("shortName") ?: it.s("displayName") } ?: return@mapNotNull null
                    listOfNotNull(p.s("jersey"), n).joinToString(" ")
                }
            if (starters.size < 5) {
                null
            } else {
                Lineup(nameOf(team?.s("id"), team?.s("displayName")), team?.s("id"), r.s("formation"), starters)
            }
        }.take(2)

    // ---- standings: the top three and the rows around this game's teams

    private fun table(
        root: JsonObject,
        e: GameExtras,
        ids: Set<String>,
        teamNames: Set<String>,
    ): GameExtras {
        val st = Feeds.obj(root, "standings") ?: return e
        val groups = Feeds.objects(Feeds.arr(st, "groups"))

        fun entries(g: JsonObject) = Feeds.objects(Feeds.arr(Feeds.obj(g, "standings"), "entries"))

        fun isMine(en: JsonObject) =
            en.s("id") in ids || (en.s("team") ?: Feeds.obj(en, "team")?.s("displayName")) in teamNames

        val group = groups.firstOrNull { g -> entries(g).any(::isMine) } ?: groups.firstOrNull() ?: return e
        val all = entries(group)
        if (all.isEmpty()) return e

        fun stat(en: JsonObject, vararg n: String): String? {
            val stats = Feeds.objects(Feeds.arr(en, "stats"))
            for (name in n) {
                stats.firstOrNull { it.s("name") == name || it.s("type") == name }
                    ?.let { s -> s.s("displayValue")?.let { return it } }
            }
            return null
        }

        val soccerLike = all.any { stat(it, "points") != null && stat(it, "gamesPlayed") != null }
        val head = if (soccerLike) listOf("P", "GD", "Pts") else listOf("W", "L", "PCT")
        val rows = all.mapIndexed { i, en ->
            val name = en.s("team") ?: Feeds.obj(en, "team")?.s("displayName") ?: "?"
            val pos = stat(en, "rank", "position") ?: (i + 1).toString()
            if (soccerLike) {
                TableRow(
                    pos, name,
                    stat(en, "gamesPlayed") ?: "",
                    stat(en, "pointDifferential", "differential") ?: "",
                    stat(en, "points") ?: "",
                    isMine(en),
                )
            } else {
                TableRow(
                    pos, name,
                    stat(en, "wins") ?: "",
                    stat(en, "losses") ?: "",
                    stat(en, "winPercent", "leagueWinPercent") ?: "",
                    isMine(en),
                )
            }
        }
        // The top three, and one either side of each of this game's teams (in table order).
        val keep = mutableSetOf(0, 1, 2)
        rows.forEachIndexed { i, r ->
            if (r.mine) {
                keep += i - 1
                keep += i
                keep += i + 1
            }
        }
        val slice = keep.filter { it in rows.indices }.sorted().map { rows[it] }.take(8)
        val title = group.s("header") ?: st.s("header")
        return e.copy(tableTitle = title, tableHead = head, table = slice)
    }

    // ---- venue, weather, referee, attendance

    private fun info(root: JsonObject, e: GameExtras): GameExtras {
        val gi = Feeds.obj(root, "gameInfo") ?: return e
        val venue = Feeds.obj(gi, "venue")
        val addr = Feeds.obj(venue, "address")
        val weather = Feeds.obj(gi, "weather")
        val refs = Feeds.objects(Feeds.arr(gi, "officials"))
        val ref = (
            refs.firstOrNull {
                Feeds.obj(it, "position")?.s("name")?.equals("Referee", ignoreCase = true) == true
            } ?: refs.minByOrNull { Feeds.int(it, "order", 99) }
            )?.let { it.s("displayName") ?: it.s("fullName") }
        return e.copy(
            venue = venue?.s("fullName"),
            city = listOfNotNull(addr?.s("city"), addr?.s("state") ?: addr?.s("country"))
                .joinToString(", ").ifBlank { null },
            tempF = weather?.let { w -> if (Feeds.has(w, "temperature")) Feeds.int(w, "temperature") else null },
            conditions = weather?.let {
                it.s("displayValue") ?: it.s("conditionId")?.takeIf { c -> c.any { ch -> ch.isLetter() } }
            },
            referee = ref,
            attendance = Feeds.int(gi, "attendance", 0).takeIf { it > 0 },
        )
    }

    // ---- chances: ESPN's prediction before the game, its win probability during it

    private fun odds(root: JsonObject, e: GameExtras): GameExtras {
        val history = Feeds.objects(Feeds.arr(root, "winprobability")).mapNotNull { p ->
            if (Feeds.has(p, "homeWinPercentage")) {
                Feeds.double(p, "homeWinPercentage").toFloat()
            } else {
                null
            }
        }
        val sampled = if (history.size <= 60) {
            history
        } else {
            (0 until 60).map { history[it * (history.size - 1) / 59] }
        }
        var home: Double? = null
        var away: Double? = null
        var draw: Double? = null
        Feeds.obj(root, "predictor")?.let { p ->
            home = Feeds.obj(p, "homeTeam")?.s("gameProjection")?.toDoubleOrNull()
            away = Feeds.obj(p, "awayTeam")?.s("gameProjection")?.toDoubleOrNull()
            draw = p.s("tieProjection")?.toDoubleOrNull()
                ?: Feeds.obj(p, "homeTeam")?.s("tieProjection")?.toDoubleOrNull()
        }
        // During the game: the latest probability wins over the prediction.
        Feeds.objects(Feeds.arr(root, "winprobability")).lastOrNull()?.let { last ->
            if (Feeds.has(last, "homeWinPercentage")) {
                val h = Feeds.double(last, "homeWinPercentage") * 100
                val t = if (Feeds.has(last, "tiePercentage")) Feeds.double(last, "tiePercentage") * 100 else 0.0
                home = h
                draw = t.takeIf { it > 0.5 }
                away = (100 - h - t).coerceAtLeast(0.0)
            }
        }
        if (draw == null && home != null && away != null && 100 - home - away > 1.0) {
            draw = 100 - home - away
        }
        return e.copy(homeWin = home, awayWin = away, draw = draw, winHistory = sampled)
    }
}
