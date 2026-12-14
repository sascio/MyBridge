package com.nuvio.app.features.livetv.sports

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * ESPN scoreboard reading, ported from the reference `SportsFeeds`.
 *
 * This is the heart of the Sports page: one function that turns an ESPN event into a
 * [SportsEvent] with its two sides, scores, period lines, broadcasters, situation and progress.
 * Everything downstream — the game cards, the scores ticker, the reminders, the auto-switch —
 * is a view of what this produces, so a mistake here is visible on every screen.
 *
 * The reference worked on `org.json`; this works on `kotlinx.serialization` through the [Feeds]
 * accessors that reproduce `org.json`'s tolerance. The transformations are otherwise transcribed.
 */
/** A goal, touchdown or basket worth listing on the game page. */
data class ScoringPlay(
    val clock: String,
    val teamAbbr: String?,
    val text: String,
    val awayScore: String?,
    val homeScore: String?,
)

object LiveTvSportsFeeds {

    private val clockFirst = Regex("""^(\d{1,2}:\d{2}(?:\.\d)?)\s*-\s*(.+)$""")
    private val offStatus = Regex("POSTPONED|CANCEL|SUSPENDED|FORFEIT|ABANDON")
    private val scoreWords = Regex("(?i)goal|try|conversion|penalty|drop|touchdown|field goal|safety")
    private val notScored = Regex("(?i)missed|no goal|disallowed|overturned")
    /** "3rd Quarter" -> "3rd": the card already says which sport it is showing. */
    private val periodSuffix = Regex("""\s*(Period|Quarter|Half)$""", RegexOption.IGNORE_CASE)

    /**
     * The reference's fallback colours, used when a feed sends none (college hockey, small
     * clubs). Chosen by the name's hash so a team keeps the same colour across refreshes.
     */
    private val clubColors = longArrayOf(
        0xFFB71C1C, 0xFF0D47A1, 0xFF1B5E20, 0xFF4A148C, 0xFFE65100, 0xFF006064,
        0xFF880E4F, 0xFF263238, 0xFF33691E, 0xFF1A237E, 0xFFBF360C, 0xFF3E2723,
    )

    fun clubColor(name: String): Long {
        // floorMod, not %. A negative hash must not index backwards past the array start.
        val index = name.lowercase().hashCode().mod(clubColors.size)
        return clubColors[index]
    }

    // ------------------------------------------------------------------ team

    /** A team from the feed's team object, or an individual athlete for tennis, golf, racing. */
    fun team(league: League, t: JsonElement?, athlete: JsonElement? = null): TeamInfo? {
        if (t != null) {
            val logo = Feeds.str(t, "logo") ?: Feeds.arr(t, "logos")?.let { pickLogo(it) }
            val id = Feeds.str(t, "id") ?: return null
            val name = Feeds.str(t, "shortDisplayName")
                ?: Feeds.str(t, "name")
                ?: Feeds.str(t, "displayName")
                ?: return null
            val alt = Feeds.str(t, "alternateColor")
            return TeamInfo(
                leagueId = league.id,
                id = id,
                name = name,
                fullName = Feeds.str(t, "displayName") ?: Feeds.str(t, "name") ?: "",
                abbr = Feeds.str(t, "abbreviation") ?: "",
                location = Feeds.str(t, "location"),
                // No colours in the feed: a steady one from the name, but only when there is no
                // alternate colour either — otherwise the card has two identical colours.
                color = LiveTvSportsTime.hexColor(Feeds.str(t, "color"))
                    ?: if (LiveTvSportsTime.hexColor(alt) == null) {
                        clubColor(
                            Feeds.str(t, "displayName") ?: Feeds.str(t, "name") ?: Feeds.str(t, "id").orEmpty(),
                        )
                    } else {
                        null
                    },
                altColor = LiveTvSportsTime.hexColor(alt),
                logo = logo,
                record = recordOf(t),
            )
        }
        if (athlete != null) {
            val name = Feeds.str(athlete, "displayName") ?: Feeds.str(athlete, "fullName") ?: return null
            return TeamInfo(
                leagueId = league.id,
                id = Feeds.str(athlete, "id") ?: name,
                name = Feeds.str(athlete, "shortName") ?: name,
                fullName = name,
                abbr = name.split(' ').lastOrNull()?.take(3)?.uppercase() ?: "",
                location = null,
                color = null,
                altColor = null,
                logo = Feeds.obj(athlete, "headshot")?.let { Feeds.str(it, "href") }
                    ?: Feeds.obj(athlete, "flag")?.let { Feeds.str(it, "href") },
            )
        }
        return null
    }

    /** The team's overall record from `record.items[0].summary` ("12-3"). */
    private fun recordOf(t: JsonElement): String? {
        val items = Feeds.arr(Feeds.obj(t, "record"), "items") ?: return null
        return Feeds.str(Feeds.objAt(items, 0), "summary")
    }

    /**
     * A team's logo from its logo list.
     *
     * ESPN lists several per team. The reference preferred the one tagged `default` that is not
     * also tagged `dark` — the dark-background version is wrong on these cards — and otherwise
     * took the first usable one.
     */
    private fun pickLogo(logos: JsonArray): String? {
        var first: String? = null
        for (index in 0 until logos.size) {
            val logo = Feeds.objAt(logos, index) ?: continue
            val href = Feeds.str(logo, "href") ?: continue
            if (first == null) first = href
            val rel = Feeds.strings(Feeds.arr(logo, "rel"))
            if ("default" in rel && "dark" !in rel) return href
        }
        return first
    }

    // ------------------------------------------------------------------ events

    /**
     * A team's schedule, where each game sits under its own competition when the feed says which
     * one — a Champions League game inside Arsenal's Premier League schedule.
     */
    /**
     * A three-letter abbreviation for a club, ported from the reference `clubAbbr`.
     *
     * TheSportsDB's extra leagues give a club's full name and no abbreviation, and a card needs
     * three letters for the scoreline. The stop words are dropped first because "AFC", "Town",
     * "City" and "United" are shared by dozens of clubs: initials taken from "Manchester City"
     * give MC, and Microsoft's "MCI" is what the name's own letters already spell. Anything
     * shorter than three letters is padded from the first word so the column stays aligned.
     */
    fun clubAbbr(name: String): String {
        val stop = setOf("fc", "afc", "town", "city", "united", "the", "and", "&")
        val words = name.split(' ', '-').filter { it.isNotBlank() && it.lowercase() !in stop }
        return when {
            words.isEmpty() -> name.take(3).uppercase()
            words.size == 1 -> words[0].take(3).uppercase()
            else -> words.take(3).joinToString("") { it.take(1) }
                .uppercase()
                .padEnd(3, words[0].getOrElse(1) { 'X' }.uppercaseChar())
        }
    }

    fun parseSchedule(league: League, raw: String): List<SportsEvent> {
        val events = Feeds.arr(Feeds.root(raw), "events") ?: return emptyList()
        val prefix = league.espnPath?.substringBefore('/') ?: return emptyList()
        val out = ArrayList<SportsEvent>()
        for (index in 0 until events.size) {
            val ev = Feeds.objAt(events, index) ?: continue
            val slug = Feeds.obj(ev, "league")?.let { Feeds.str(it, "slug") }
                ?: Feeds.objAt(Feeds.arr(ev, "competitions"), 0)?.let {
                    Feeds.obj(it, "league")?.let { l -> Feeds.str(l, "slug") }
                }
            val own = slug?.let { LiveTvSportsCatalog.league("$prefix/$it") }?.takeIf { it.espnPath != null } ?: league
            runCatching { parseEvent(own, ev) }.getOrNull()?.let { out += it }
        }
        return out
    }

    /**
     * A scoreboard's events.
     *
     * Also harvests the league's own logo on the way through, which is what the game cards show
     * next to the league name. Only the dark-background version is wanted there.
     */
    fun parseScoreboard(
        league: League,
        raw: String,
        leagueLogos: MutableMap<String, String> = mutableMapOf(),
        nowMs: Long = currentTimeMillis(),
    ): List<SportsEvent> {
        val root = Feeds.root(raw) ?: return emptyList()
        if (league.id !in leagueLogos) runCatching {
            val logos = Feeds.arr(Feeds.objAt(Feeds.arr(root, "leagues"), 0), "logos")
            if (logos != null && logos.size > 0) {
                var pick: String? = null
                for (index in 0 until logos.size) {
                    val logo = Feeds.objAt(logos, index) ?: continue
                    val href = Feeds.str(logo, "href")?.takeIf { it.startsWith("http") } ?: continue
                    val rel = Feeds.text(Feeds.arr(logo, "rel"))
                    if (pick == null) pick = href
                    if ("dark" in rel) {
                        pick = href
                        break
                    }
                }
                pick?.let { leagueLogos[league.id] = it }
            }
        }.onFailure { /* a missing logo must not cost us the scoreboard */ }

        val events = Feeds.arr(root, "events") ?: return emptyList()
        val out = ArrayList<SportsEvent>()
        for (index in 0 until events.size) {
            val ev = Feeds.objAt(events, index) ?: continue
            runCatching { parseEvent(league, ev, nowMs) }.getOrNull()?.let { out += it }
        }
        return out
    }

    fun parseTeams(league: League, raw: String): List<TeamInfo> {
        val teams = Feeds.objAt(Feeds.arr(Feeds.objAt(Feeds.arr(Feeds.root(raw), "sports"), 0), "leagues"), 0)
            ?.let { Feeds.arr(it, "teams") }
            ?: return emptyList()
        return (0 until teams.size).mapNotNull { index ->
            Feeds.objAt(teams, index)?.let { Feeds.obj(it, "team") }?.let { team(league, it) }
        }.filter { it.fullName.isNotBlank() }
    }

    /** One ESPN event as the page shows it, or null when it is not a real, timeable game. */
    fun parseEvent(
        league: League,
        ev: JsonObject,
        nowMs: Long = currentTimeMillis(),
    ): SportsEvent? {
        val espnId = Feeds.str(ev, "id") ?: return null
        val start = LiveTvSportsTime.parseIso(Feeds.str(ev, "date")) ?: return null
        val end = LiveTvSportsTime.parseIso(Feeds.str(ev, "endDate"))
        val comp = Feeds.objAt(Feeds.arr(ev, "competitions"), 0)

        // An event made of several sessions (practice, qualifying, the race) carries its own
        // status; a single game carries it on its competition. The order differs by kind, which
        // is why this is not one expression.
        val status = if (league.kind == LeagueKind.EVENT) {
            Feeds.obj(ev, "status") ?: Feeds.obj(comp, "status")
        } else {
            Feeds.obj(comp, "status") ?: Feeds.obj(ev, "status")
        }
        val type = Feeds.obj(status, "type")
        val stateRaw = Feeds.str(type, "state")
        val name = Feeds.str(type, "name").orEmpty()
        val state = when {
            offStatus.containsMatchIn(name) -> GameState.OFF
            stateRaw == "in" -> GameState.LIVE
            stateRaw == "post" -> GameState.POST
            else -> GameState.PRE
        }

        // Cricket says where the match stands ("India need 45 runs"); other sports put the clock
        // in shortDetail. The status line is the most-read text on a live card.
        val short = (if (league.sport == Sport.CRICKET) {
            Feeds.str(status, "summary") ?: Feeds.obj(ev, "status")?.let { Feeds.str(it, "summary") }
        } else {
            null
        }) ?: Feeds.str(type, "shortDetail") ?: Feeds.str(type, "detail")

        val statusText = when (state) {
            // A clock that begins the string is turned round ("14:32 - 2nd" -> "2nd · 14:32"),
            // because the period is the part a viewer scans for.
            GameState.LIVE -> short?.let { s ->
                clockFirst.matchEntire(s)?.let { "${it.groupValues[2]} · ${it.groupValues[1]}" } ?: s
            }
            GameState.POST -> short ?: "Final"
            GameState.OFF -> Feeds.str(type, "description") ?: "Postponed"
            GameState.PRE -> null
        }

        val period = Feeds.int(status, "period", 0)
        val clock = Feeds.double(status, "clock", Double.NaN)
        val progress = if (state == GameState.LIVE) {
            progressOf(league, period, clock, Feeds.str(status, "displayClock"))
        } else {
            null
        }

        val broadcasts = broadcastsOf(comp)
        val venue = Feeds.obj(comp, "venue")?.let { Feeds.str(it, "fullName") }
            ?: Feeds.obj(ev, "circuit")?.let { Feeds.str(it, "fullName") }
        val week = Feeds.obj(ev, "week")?.let { w -> Feeds.int(w, "number", 0) }
            .takeIf { it != null && it > 0 }?.let { "Week $it" }
        val headline = Feeds.str(Feeds.objAt(Feeds.arr(comp, "notes"), 0), "headline")

        if (league.kind == LeagueKind.EVENT) {
            // A race weekend is judged by its sessions, each with its own time and state, not by
            // the weekend as a whole. Racing leagues are events, so this has to come before the
            // generic event return below or it never runs at all.
            if (league.sport == Sport.RACING && state != GameState.OFF) {
                LiveTvSportsFeedsEvents.raceWeekend(
                    league = league,
                    ev = ev,
                    espnId = espnId,
                    weekendState = state,
                    broadcasts = broadcasts,
                    subtitle = listOfNotNull(headline, venue).joinToString(" · ").ifBlank { null },
                    nowMs = nowMs,
                )?.let { return it }
            }
            val multiDay = end != null && end - start > 20 * 3_600_000L
            // A tournament that runs for days: the feed says "final" once a day's play is done
            // (tennis does every evening). It is not over until its last day. Nor has it started
            // between the first and last day when no match is on yet — it is under way.
            //
            // The end date is the start of the last day, so the last day counts too.
            val underWay = multiDay && end != null && end + 24 * 3_600_000L > nowMs && start <= nowMs
            val eventState = if (underWay && (state == GameState.POST || state == GameState.PRE)) {
                GameState.LIVE
            } else {
                state
            }
            return SportsEvent(
                id = "espn:${league.id}:$espnId",
                leagueId = league.id,
                startMs = start,
                hasTime = !multiDay,
                state = eventState,
                title = Feeds.str(ev, "name") ?: Feeds.str(ev, "shortName") ?: league.name,
                subtitle = listOfNotNull(headline, venue).joinToString(" · ").ifBlank { null },
                status = statusText,
                away = null,
                home = null,
                broadcasts = broadcasts,
                espnId = espnId,
                endMs = end,
                note = if (multiDay && end != null) "Until " + dayLabel(end) else null,
                standings = runCatching {
                    when {
                        // Tennis matches, a fight card's bouts: two at a time.
                        league.sport == Sport.TENNIS || league.sport == Sport.FIGHTING ->
                            LiveTvSportsFeedsEvents.matchesOf(
                                ev,
                                mainFirst = league.sport == Sport.FIGHTING,
                                nowMs = nowMs,
                            )
                        state == GameState.PRE -> emptyList()
                        else -> LiveTvSportsFeedsEvents.standingsOf(ev)
                    }
                }.getOrDefault(emptyList()),
            )
        }

        val competitors = Feeds.arr(comp, "competitors") ?: return null
        var home: Side? = null
        var away: Side? = null
        for (index in 0 until competitors.size) {
            val co = Feeds.objAt(competitors, index) ?: continue
            val team = team(league, Feeds.obj(co, "team"), Feeds.obj(co, "athlete")) ?: continue
            val score = when (val scoreAny: JsonElement? = co["score"]) {
                is JsonObject -> Feeds.str(scoreAny, "displayValue")
                is JsonPrimitive -> scoreAny.content.takeIf { it.isNotBlank() && it != "null" }
                else -> null
            }?.takeIf { state != GameState.PRE }
            val periods = Feeds.arr(co, "linescores")?.let { lines ->
                (0 until lines.size).mapNotNull { k ->
                    val line = Feeds.objAt(lines, k) ?: return@mapNotNull null
                    Feeds.str(line, "displayValue")
                        ?: Feeds.double(line, "value", Double.NaN).takeIf { !it.isNaN() }?.toInt()?.toString()
                }
            }.orEmpty()
            val side = Side(
                team = team,
                score = score,
                record = Feeds.str(Feeds.objAt(Feeds.arr(co, "records"), 0), "summary"),
                winner = Feeds.bool(co, "winner", false),
                home = Feeds.str(co, "homeAway") == "home",
                periods = periods,
            )
            // The reference's assignment order, kept as it is: a feed that labels both sides
            // "home" (or neither) still ends up with one home and one away rather than nulls.
            if (side.home && home == null) {
                home = side
            } else if (away == null) {
                away = side
            } else if (home == null) {
                home = side
            }
        }
        val h: Side = home ?: return null
        val a: Side = away ?: return null

        val situation = Feeds.obj(comp, "situation")?.let { s ->
            val downDistance = Feeds.str(s, "downDistanceText") ?: Feeds.str(s, "shortDownDistanceText")
            val possession = Feeds.str(s, "possession")
            val who = listOf(h, a).firstOrNull { it.team.id == possession }?.team?.abbr
            when {
                downDistance != null && who != null -> "$who ball · $downDistance"
                downDistance != null -> downDistance
                else -> null
            }
        }?.takeIf { state == GameState.LIVE }

        // Soccer and hockey read "Home v Away"; American sports read "Away at Home". The
        // reference asked the Sport enum, and so does this.
        val separator = if (league.sport.homeFirst) " v " else " at "
        val title = if (league.sport.homeFirst) {
            "${h.team.name}$separator${a.team.name}"
        } else {
            "${a.team.name}$separator${h.team.name}"
        }
        return SportsEvent(
            id = "espn:${league.id}:$espnId",
            leagueId = league.id,
            startMs = start,
            hasTime = true,
            state = state,
            title = title,
            subtitle = listOfNotNull(headline, week, venue).joinToString(" · ").ifBlank { null },
            status = statusText,
            away = a,
            home = h,
            broadcasts = broadcasts,
            situation = situation,
            progress = progress,
            espnId = espnId,
        )
    }

    /**
     * The broadcasters showing a game, best first.
     *
     * The order is the point. A game is usually on several channels; the card shows the first.
     * National channels come before a team's own market, which comes before the opposing team's,
     * and a team's app or streaming service always comes last so it never displaces a real
     * channel. Ties keep the feed's order.
     */
    fun broadcastsOf(comp: JsonObject?): List<String> {
        val ranked = ArrayList<Pair<String, Int>>()
        fun marketRank(market: String?): Int = when (market?.lowercase()) {
            "national" -> 0
            "home" -> 1
            "away" -> 2
            else -> 3
        }
        Feeds.arr(comp, "broadcasts")?.let { array ->
            for (index in 0 until array.size) {
                val broadcast = Feeds.objAt(array, index) ?: continue
                val rank = marketRank(Feeds.str(broadcast, "market"))
                Feeds.strings(Feeds.arr(broadcast, "names")).forEach { ranked += it to rank }
            }
        }
        Feeds.arr(comp, "geoBroadcasts")?.let { array ->
            for (index in 0 until array.size) {
                val broadcast = Feeds.objAt(array, index) ?: continue
                val rank = marketRank(Feeds.obj(broadcast, "market")?.let { Feeds.str(it, "type") })
                Feeds.obj(broadcast, "media")?.let { Feeds.str(it, "shortName") }?.let { ranked += it to rank }
            }
        }
        fun isApp(name: String): Boolean = name.lowercase().let {
            it.endsWith(" app") || it.contains(".com") || it.contains("league pass") || it.endsWith("+")
        }
        val out = LinkedHashSet<String>()
        ranked.withIndex()
            .sortedWith(compareBy({ it.value.second }, { if (isApp(it.value.first)) 1 else 0 }, { it.index }))
            .forEach { out += it.value.first }
        return out.toList()
    }

    // ------------------------------------------------------------------ scoring plays

    /**
     * The game page's scoring plays, from whichever of three shapes the summary uses.
     *
     * ESPN is not consistent: a basketball summary lists `scoringPlays`, hockey and baseball list
     * every `plays` with the scoring ones flagged, and some college sports only list a game's
     * moments under the header. The reference tried them in that order and took the first that
     * produced anything, which is why all three are here rather than one.
     */
    fun parseSummary(root: JsonObject?): List<ScoringPlay> {
        if (root == null) return emptyList()
        val out = ArrayList<ScoringPlay>()

        Feeds.arr(root, "scoringPlays")?.let { plays ->
            for (index in 0 until plays.size) {
                val play = Feeds.objAt(plays, index) ?: continue
                val period = Feeds.int(Feeds.obj(play, "period"), "number", 0)
                val clock = Feeds.obj(play, "clock")?.let { Feeds.str(it, "displayValue") }
                val type = Feeds.obj(play, "scoringType")?.let { Feeds.str(it, "abbreviation") }
                    ?: Feeds.obj(play, "type")?.let { Feeds.str(it, "abbreviation") }
                out += ScoringPlay(
                    clock = listOfNotNull(if (period > 0) periodLabel(period) else null, clock)
                        .joinToString(" "),
                    teamAbbr = Feeds.obj(play, "team")?.let {
                        Feeds.str(it, "abbreviation") ?: Feeds.str(it, "displayName")
                    },
                    text = listOfNotNull(type, Feeds.str(play, "text")).joinToString(" · "),
                    awayScore = scoreOf(play, "awayScore"),
                    homeScore = scoreOf(play, "homeScore"),
                )
            }
        }

        // Hockey, baseball, basketball: no scoring list, but every play, with scoring ones marked.
        if (out.isEmpty()) Feeds.arr(root, "plays")?.let { plays ->
            // The plays name teams by id, so the header's competitor list is the way to an
            // abbreviation the card can show.
            val abbreviations = HashMap<String, String>()
            Feeds.objAt(
                Feeds.arr(Feeds.obj(root, "header"), "competitions"),
                0,
            )?.let { competition ->
                Feeds.arr(competition, "competitors")?.let { competitors ->
                    for (index in 0 until competitors.size) {
                        val team = Feeds.obj(Feeds.objAt(competitors, index), "team") ?: continue
                        val id = Feeds.str(team, "id") ?: continue
                        abbreviations[id] = Feeds.str(team, "abbreviation")
                            ?: Feeds.str(team, "shortDisplayName")
                            ?: continue
                    }
                }
            }
            for (index in 0 until plays.size) {
                val play = Feeds.objAt(plays, index) ?: continue
                if (!Feeds.bool(play, "scoringPlay", false)) continue
                val periodObject = Feeds.obj(play, "period")
                // "3rd Quarter" -> "3rd", because the card already says what sport it is.
                val periodText = periodObject?.let { Feeds.str(it, "displayValue") }
                    ?.replace(periodSuffix, "")
                    ?: Feeds.int(periodObject, "number", 0)
                        .takeIf { it > 0 }?.let { periodLabel(it) }
                val clock = Feeds.obj(play, "clock")?.let { Feeds.str(it, "displayValue") }
                val team = Feeds.obj(play, "team")?.let {
                    Feeds.str(it, "abbreviation")
                        ?: Feeds.str(it, "id")?.let { id -> abbreviations[id] }
                }
                out += ScoringPlay(
                    // A "0:00" at the end of a period adds nothing once the period is named.
                    clock = listOfNotNull(
                        periodText,
                        clock?.takeIf { it != "0:00" || periodText == null },
                    ).joinToString(" "),
                    teamAbbr = team,
                    text = Feeds.str(play, "text")
                        ?: Feeds.obj(play, "type")?.let { Feeds.str(it, "text") }
                        ?: "Score",
                    awayScore = scoreOf(play, "awayScore"),
                    homeScore = scoreOf(play, "homeScore"),
                )
            }
        }

        if (out.isEmpty()) Feeds.arr(root, "keyEvents")?.let { events ->
            for (index in 0 until events.size) {
                val event = Feeds.objAt(events, index) ?: continue
                // Goals, and rugby's tries, conversions, penalty and drop goals (no "scoring"
                // flag there), minus the near-misses that read like scores but are not.
                val kind = Feeds.obj(event, "type")?.let { Feeds.str(it, "text") }.orEmpty()
                val goal = Feeds.bool(event, "scoringPlay", false) ||
                    (scoreWords.containsMatchIn(kind) && !notScored.containsMatchIn(kind))
                if (!goal) continue
                out += ScoringPlay(
                    clock = Feeds.obj(event, "clock")?.let { Feeds.str(it, "displayValue") }.orEmpty(),
                    teamAbbr = Feeds.obj(event, "team")?.let {
                        Feeds.str(it, "abbreviation") ?: Feeds.str(it, "displayName")
                    },
                    text = Feeds.str(event, "text")
                        ?: Feeds.obj(event, "type")?.let { Feeds.str(it, "text") }
                        ?: "Goal",
                    awayScore = null,
                    homeScore = null,
                )
            }
        }

        // Some summaries (college sports) only list a game's moments under its header.
        if (out.isEmpty()) Feeds.objAt(
            Feeds.arr(Feeds.obj(root, "header"), "competitions"),
            0,
        )?.let { competition ->
            Feeds.arr(competition, "details")?.let { details ->
                for (index in 0 until details.size) {
                    val play = Feeds.objAt(details, index) ?: continue
                    if (!Feeds.bool(play, "scoringPlay", false)) continue
                    val who = Feeds.objAt(Feeds.arr(play, "athletesInvolved"), 0)?.let {
                        Feeds.str(it, "displayName") ?: Feeds.str(it, "shortName")
                    }
                    out += ScoringPlay(
                        clock = Feeds.obj(play, "clock")?.let { Feeds.str(it, "displayValue") }.orEmpty(),
                        teamAbbr = Feeds.obj(play, "team")?.let {
                            Feeds.str(it, "abbreviation") ?: Feeds.str(it, "displayName")
                        },
                        text = listOfNotNull(
                            Feeds.obj(play, "type")?.let { Feeds.str(it, "text") },
                            who,
                        ).joinToString(" · ").ifBlank { "Score" },
                        awayScore = null,
                        homeScore = null,
                    )
                }
            }
        }
        return out
    }

    private fun scoreOf(parent: JsonObject, key: String): String? {
        val element = parent[key] ?: return null
        if (element is JsonObject) return Feeds.str(element, "displayValue")
        return (element as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() && it != "null" }
    }

    // ------------------------------------------------------------------ progress

    /** How far through the game the clock is (0..1), from the period and the clock. */
    fun progressOf(league: League, period: Int, clockSec: Double, displayClock: String?): Float? {
        if (period <= 0) return null
        fun countdown(periods: Int, lengthSeconds: Double): Float? {
            if (clockSec.isNaN()) return null
            val done = (period - 1).coerceAtMost(periods) * lengthSeconds +
                (lengthSeconds - clockSec.coerceIn(0.0, lengthSeconds))
            return (done / (periods * lengthSeconds)).toFloat().coerceIn(0f, 1f)
        }
        return when (league.sport) {
            Sport.AMERICAN_FOOTBALL -> countdown(4, 900.0)
            Sport.BASKETBALL -> when (league.id) {
                "basketball/nba" -> countdown(4, 720.0)
                "basketball/mens-college-basketball" -> countdown(2, 1200.0)
                else -> countdown(4, 600.0)
            }
            Sport.HOCKEY -> countdown(3, 1200.0)
            // Baseball has no clock: the innings are the progress, and half an inning counts.
            Sport.BASEBALL -> ((period - 0.5f) / 9f).coerceIn(0f, 1f)
            // Soccer's clock counts up, so the minute in the display string is the progress.
            Sport.FOOTBALL -> displayClock
                ?.let { Regex("""^(\d+)""").find(it)?.groupValues?.get(1)?.toFloatOrNull() }
                ?.let { (it / 90f).coerceIn(0f, 1f) }
            else -> null
        }
    }

    fun periodLabel(period: Int): String = when (period) {
        1 -> "1st"
        2 -> "2nd"
        3 -> "3rd"
        else -> "${period}th"
    }

    /** "Until Tue 3 Mar" for a tournament that runs for days. */
    private fun dayLabel(epochMs: Long): String {
        val days = LiveTvSportsTime.daysOf(epochMs)
        val (_, month, day) = LiveTvSportsTime.civilFromDays(days)
        return "${weekdayOf(days)} $day ${monthNames[month - 1]}"
    }

    /**
     * The clock, as an argument where possible.
     *
     * `System.currentTimeMillis` is Android-only, so the calling platform supplies the time and
     * every parse takes it as a parameter. Keeping the default here means the reading code stays
     * a transcription rather than threading a clock through thirty call sites.
     */
    fun currentTimeMillis(): Long = kotlin.time.Clock.System.now().toEpochMilliseconds()

    internal val weekdayNames = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    internal val monthNames = listOf(
        "Jan", "Feb", "Mar", "Apr", "May", "Jun",
        "Jul", "Aug", "Sep", "Oct", "Nov", "Dec",
    )

    /** The short weekday name for a day count. 1970-01-01 was a Thursday. */
    fun weekdayOf(epochDays: Long): String {
        // floorMod, not %. A day before 1970 gives a negative remainder and the wrong weekday.
        val index = (epochDays + 3).mod(7)
        return weekdayNames[index.toInt()]
    }
}
