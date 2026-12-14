package com.nuvio.app.features.livetv.sports

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * The event shapes that are not a simple two-sided game: race weekends, tournaments, fight cards
 * and leaderboards.
 *
 * Ported from the reference `SportsFeeds`. These are the parts of the Sports page that most
 * often look broken when they are wrong — a race showing "live" hours after it ended, a tennis
 * tournament called "final" every evening of its second week, a fight card leading with the
 * undercard — so they are transcribed rather than reinvented.
 */
object LiveTvSportsFeedsEvents {

    private val practiceWords = Regex("""\bfp\s?(\d)|practice\s?(\d)?""")
    private val sprintQualifying = Regex("""\b(ss|sq)\b|sprint (shootout|qual)""")
    private val sprintWord = Regex("""\bsprint\b""")
    private val qualifyingWord = Regex("""\bqual""")
    private val raceWord = Regex("""\brace\b""")
    private val numberWord = Regex("""(\d+)""")

    /** One session of a race weekend. */
    class RaceSession(
        val label: String,
        val start: Long,
        val state: String,
        val minutes: Int,
        val race: Boolean,
    )

    /**
     * A session's name as people say it: "Practice 1", "Qualifying", "Sprint", "Race".
     *
     * The feed names sessions with an abbreviation, a text and a name, and any of the three may
     * be the useful one; the reference joined all three and matched the words that appear in
     * them, which is why "FP2" and "Practice 3" both land on Practice.
     */
    fun sessionOf(competition: JsonObject, raceMinutes: Int): RaceSession? {
        val at = LiveTvSportsTime.parseIso(Feeds.str(competition, "date")) ?: return null
        val type = Feeds.obj(competition, "type")
        val abbr = Feeds.str(type, "abbreviation").orEmpty()
        val words = listOfNotNull(abbr, Feeds.str(type, "text"), Feeds.str(type, "name"))
            .joinToString(" ")
            .lowercase()
        val practice = practiceWords.find(words)
        val (label, minutes) = when {
            sprintQualifying.containsMatchIn(words) -> "Sprint Qualifying" to 45
            sprintWord.containsMatchIn(words) -> "Sprint" to 45
            qualifyingWord.containsMatchIn(words) || words.trim() == "q" -> "Qualifying" to 60
            practice != null -> {
                val number = practice.groupValues.drop(1).firstOrNull { it.isNotBlank() }
                (if (number != null) "Practice $number" else "Practice") to 60
            }
            raceWord.containsMatchIn(words) || words.trim() == "r" -> "Race" to raceMinutes
            else -> (Feeds.str(type, "text") ?: abbr.ifBlank { "Session" }) to 60
        }
        val state = Feeds.obj(Feeds.obj(competition, "status"), "type")?.let { Feeds.str(it, "state") } ?: "pre"
        return RaceSession(label, at, state, minutes, label == "Race")
    }

    /**
     * A race weekend from its sessions: live only while one is on (and named), otherwise the next
     * session's time, and finished once the race is over.
     *
     * Null when the feed does not list the sessions with times, in which case the caller falls
     * back to treating the weekend as a whole — which is what the reference did, and why a
     * weekend with no session times still appears instead of vanishing.
     */
    fun raceWeekend(
        league: League,
        ev: JsonObject,
        espnId: String,
        weekendState: GameState,
        broadcasts: List<String>,
        subtitle: String?,
        nowMs: Long,
    ): SportsEvent? {
        if (weekendState == GameState.OFF) return null
        val comps = Feeds.arr(ev, "competitions") ?: return null
        val sessions = (0 until comps.size)
            .mapNotNull { Feeds.objAt(comps, it)?.let { c -> sessionOf(c, league.minutes) } }
            .sortedBy { it.start }
        if (sessions.isEmpty()) return null
        val race = sessions.lastOrNull { it.race } ?: sessions.last()

        fun endOf(s: RaceSession) = s.start + s.minutes * 60_000L
        // The feed can leave a session "on" for hours after it ended: past twice its length, it
        // is over. Without this a practice session reads as live all afternoon.
        fun on(s: RaceSession) = s.state == "in" && nowMs < s.start + s.minutes * 2 * 60_000L
        fun over(s: RaceSession) = s.state == "post" ||
            (s.state == "in" && !on(s)) ||
            (s.state != "in" && nowMs > s.start + s.minutes * 3 * 60_000L)

        val live = sessions.lastOrNull { on(it) }
        val raceDone = over(race)
        val next = sessions.firstOrNull { !over(it) && !on(it) && it.start + 30 * 60_000L > nowMs }
        val (state, at, session) = when {
            live != null -> Triple(GameState.LIVE, live.start, live)
            raceDone -> Triple(GameState.POST, race.start, race)
            next != null -> Triple(GameState.PRE, next.start, next)
            else -> Triple(GameState.PRE, race.start, race)
        }
        val note = when (state) {
            GameState.LIVE -> if (session.race) "Race · Live" else "${session.label} · Live"
            GameState.PRE -> if (session.race) {
                "Race"
            } else {
                "Next: ${session.label} · Race ${fullWeekdayOf(race.start)}"
            }
            else -> null
        }
        return SportsEvent(
            id = "espn:${league.id}:$espnId",
            leagueId = league.id,
            startMs = at,
            hasTime = true,
            state = state,
            title = Feeds.str(ev, "name") ?: Feeds.str(ev, "shortName") ?: league.name,
            subtitle = subtitle,
            status = if (state == GameState.POST) "Final" else null,
            away = null,
            home = null,
            broadcasts = broadcasts,
            espnId = espnId,
            endMs = endOf(session),
            note = note,
            sessions = sessions.map { EventSession(it.label, it.start, it.minutes, it.race) },
            standings = runCatching {
                if (state == GameState.PRE && sessions.none { it.state != "pre" }) {
                    emptyList()
                } else {
                    standingsOf(ev)
                }
            }.getOrDefault(emptyList()),
        )
    }

    /**
     * A race's finishing order (or the running order while it is on), a golf leaderboard.
     *
     * Taken from the race itself when the event also has practice and qualifying, otherwise from
     * the session with the most drivers or players — which is the race for a normal weekend and
     * the only competition for a standalone leaderboard.
     */
    fun standingsOf(ev: JsonObject): List<Standing> {
        val comps = Feeds.arr(ev, "competitions") ?: return emptyList()
        val all = (0 until comps.size).mapNotNull { Feeds.objAt(comps, it) }
            .filter { (Feeds.arr(it, "competitors")?.size ?: 0) >= 3 }
        if (all.isEmpty()) return emptyList()

        fun isRace(c: JsonObject): Boolean {
            val type = Feeds.obj(c, "type")
            val words = listOfNotNull(
                Feeds.str(type, "abbreviation"),
                Feeds.str(type, "text"),
                Feeds.str(type, "name"),
            ).joinToString(" ").lowercase()
            return raceWord.containsMatchIn(words) || words.trim() == "r"
        }

        val started = all.filter { c ->
            Feeds.obj(Feeds.obj(c, "status"), "type")?.let { Feeds.str(it, "state") } in setOf("in", "post")
        }
        // The reference's own preference order, kept: a race that has started, then any race, then
        // whatever has the most competitors.
        val pick = started.lastOrNull { isRace(it) }
            ?: all.lastOrNull { isRace(it) && it in started }
            ?: started.maxByOrNull { Feeds.arr(it, "competitors")?.size ?: 0 }
            ?: return emptyList()
        val list = Feeds.arr(pick, "competitors") ?: return emptyList()
        return (0 until list.size).mapNotNull { index ->
            val co = Feeds.objAt(list, index) ?: return@mapNotNull null
            val name = Feeds.obj(co, "athlete")?.let {
                Feeds.str(it, "displayName") ?: Feeds.str(it, "shortName") ?: Feeds.str(it, "fullName")
            } ?: Feeds.obj(co, "team")?.let {
                Feeds.str(it, "displayName") ?: Feeds.str(it, "name")
            } ?: return@mapNotNull null
            val order = Feeds.int(co, "order", 0).takeIf { it > 0 } ?: (index + 1)
            val score = when (val sc: JsonElement? = co["score"]) {
                is JsonObject -> Feeds.str(sc, "displayValue")
                is kotlinx.serialization.json.JsonPrimitive -> sc.content.takeIf { it.isNotBlank() && it != "null" }
                else -> null
            }?.takeIf { it != "0" && it != "-" }
            order to Standing(order.toString(), name, score)
        }.sortedBy { it.first }
            .map { it.second }
            .take(20)
    }

    /**
     * A tennis tournament's matches (the feed groups them by draw: men's singles, women's…):
     * the ones on now, then today's results, then the next ones. "Sinner def. Rune", "6-4 6-3".
     */
    fun matchesOf(ev: JsonObject, mainFirst: Boolean = false, nowMs: Long): List<Standing> {
        val comps = ArrayList<JsonObject>()
        Feeds.arr(ev, "groupings")?.let { groupings ->
            for (i in 0 until groupings.size) {
                val cs = Feeds.arr(Feeds.objAt(groupings, i), "competitions") ?: continue
                for (j in 0 until cs.size) Feeds.objAt(cs, j)?.let { comps += it }
            }
        }
        Feeds.arr(ev, "competitions")?.let { cs ->
            for (j in 0 until cs.size) Feeds.objAt(cs, j)?.let { comps += it }
        }

        class Match(val state: String, val at: Long, val line: Standing)

        val all = comps.mapNotNull { comp ->
            val competitors = Feeds.arr(comp, "competitors") ?: return@mapNotNull null
            // Only a two-player match is a match; a draw listing more is something else.
            if (competitors.size != 2) return@mapNotNull null
            fun name(co: JsonObject?): String? =
                Feeds.obj(co, "athlete")?.let { Feeds.str(it, "shortName") ?: Feeds.str(it, "displayName") }
                    ?: Feeds.obj(co, "team")?.let { Feeds.str(it, "displayName") }
            val a = Feeds.objAt(competitors, 0)
            val b = Feeds.objAt(competitors, 1)
            val aName = name(a) ?: return@mapNotNull null
            val bName = name(b) ?: return@mapNotNull null
            val statusType = Feeds.obj(Feeds.obj(comp, "status"), "type")
            val state = Feeds.str(statusType, "state") ?: "pre"
            val at = LiveTvSportsTime.parseIso(Feeds.str(comp, "date") ?: Feeds.str(comp, "startDate")) ?: 0L
            fun sets(co: JsonObject?): List<Int> =
                Feeds.arr(co, "linescores")?.let { lines ->
                    (0 until lines.size).mapNotNull { k ->
                        Feeds.double(Feeds.objAt(lines, k), "value", Double.NaN)
                            .takeIf { !it.isNaN() }?.toInt()
                    }
                }.orEmpty()
            val aWon = Feeds.bool(a, "winner", false)
            val bWon = Feeds.bool(b, "winner", false)
            // The winner first: "Sinner def. Rune 6-4 6-3".
            val first = if (bWon) bName else aName
            val second = if (bWon) aName else bName
            val firstSets = if (bWon) sets(b) else sets(a)
            val secondSets = if (bWon) sets(a) else sets(b)
            val score = firstSets.zip(secondSets).joinToString(" ") { (x, y) -> "$x-$y" }
            val round = (Feeds.str(Feeds.obj(comp, "round"), "displayName")
                ?: Feeds.str(Feeds.obj(comp, "type"), "abbreviation"))?.let { r ->
                // Short, for the narrow column: "Quarterfinal" -> "QF", "Round of 16" -> "R16".
                when {
                    r.contains("quarter", true) -> "QF"
                    r.contains("semi", true) -> "SF"
                    r.equals("final", true) || r.equals("finals", true) -> "F"
                    numberWord.find(r) != null && r.length > 4 -> "R" + numberWord.find(r)!!.value
                    else -> r.take(4)
                }
            }
            val line = when (state) {
                "post" -> Standing(
                    round.orEmpty(),
                    if (aWon || bWon) "$first def. $second" else "$first v $second",
                    score.ifBlank { Feeds.str(statusType, "shortDetail") },
                )
                "in" -> Standing("LIVE", "$aName v $bName", score.ifBlank { Feeds.str(statusType, "shortDetail") })
                else -> Standing(
                    round.orEmpty(),
                    "$aName v $bName",
                    if (at > 0) LiveTvSportsFeeds.weekdayOf(LiveTvSportsTime.daysOf(at)) + " " + timeOf(at) else null,
                )
            }
            Match(state, at, line)
        }

        val live = all.filter { it.state == "in" }
        val done = all.filter { it.state == "post" && nowMs - it.at < 30 * 3_600_000L }
            .sortedByDescending { it.at }
        // A fight card: the main event first (it is the last bout in the feed).
        if (mainFirst) return (live + all.filter { it.state != "in" }.reversed()).map { it.line }.take(14)
        val next = all.filter { it.state == "pre" && it.at >= nowMs - 3_600_000L }.sortedBy { it.at }
        return (live + done + next).map { it.line }.take(12)
    }

    /** "3:00 PM" for a listed match time, from a UTC epoch value. */
    private fun timeOf(epochMs: Long): String {
        val minutesOfDay = ((LiveTvSportsTime.daysOf(epochMs) * 86_400_000L).let { epochMs - it } / 60_000L).toInt()
        val hour24 = minutesOfDay / 60
        val minute = minutesOfDay % 60
        val hour12 = when {
            hour24 == 0 -> 12
            hour24 > 12 -> hour24 - 12
            else -> hour24
        }
        val suffix = if (hour24 < 12) "AM" else "PM"
        return "$hour12:${minute.toString().padStart(2, '0')} $suffix"
    }

    /**
     * sporting-events.org fixtures for a guide-only sport (darts, snooker, a boxing card), ported
     * from the reference `parseFixtures`.
     *
     * The dataset gives a date and, for some events, a time; the rest carry only a date because
     * the venue has not decided one. A date-only fixture is midnight local on that day and is
     * marked as having no time, which is what the page needs to show it under the day rather than
     * at a clock time it does not have. Its card then says "Starts today" instead of a time.
     */
    fun parseFixtures(league: League, raw: String): List<SportsEvent> {
        val root = Feeds.root(raw) ?: return emptyList()
        val arr = Feeds.arr(root, "events") ?: return emptyList()
        val out = ArrayList<SportsEvent>()
        for (index in 0 until arr.size) {
            val event = Feeds.objAt(arr, index) ?: continue
            val date = Feeds.str(event, "date_utc") ?: continue
            val time = Feeds.str(event, "time_utc")
            val name = Feeds.str(event, "fixture") ?: continue
            val start: Long = if (time != null) {
                LiveTvSportsTime.parseIso(date + "T" + time.take(5) + "Z") ?: continue
            } else {
                // A date only: that day on the viewer's own calendar.
                val parts = date.split('-').mapNotNull { it.toIntOrNull() }
                if (parts.size != 3) continue
                val days = LiveTvSportsTime.daysFromCivil(parts[0], parts[1], parts[2])
                days * 86_400_000L - liveTvUtcOffsetMillis(days * 86_400_000L)
            }
            val home = Feeds.str(event, "home_team")
            val awayTeam = Feeds.str(event, "away_team")
            out += SportsEvent(
                id = "fx:${league.id}:${Feeds.str(event, "match") ?: index.toString()}:$date",
                leagueId = league.id,
                startMs = start,
                hasTime = time != null,
                state = if (Feeds.str(event, "status")?.contains("finish", ignoreCase = true) == true) {
                    GameState.POST
                } else {
                    GameState.PRE
                },
                title = if (home != null && awayTeam != null) "$home v $awayTeam" else name,
                subtitle = listOfNotNull(Feeds.str(event, "city"), Feeds.str(event, "country"))
                    .joinToString(", ").ifBlank { null },
                status = null,
                away = null,
                home = null,
                broadcasts = listOfNotNull(Feeds.str(event, "broadcast")),
                source = EventSource.FIXTURES,
                note = if (time == null) "Starts today" else null,
            )
        }
        return out
    }

    /** The full weekday name ("Sunday") for a day count. */
    internal fun fullWeekdayOf(epochMs: Long): String {
        val full = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
        val index = (LiveTvSportsTime.daysOf(epochMs) + 3).mod(7)
        return full[index.toInt()]
    }
}
