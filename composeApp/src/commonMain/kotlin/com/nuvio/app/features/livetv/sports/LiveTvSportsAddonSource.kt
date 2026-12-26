package com.nuvio.app.features.livetv.sports

/**
 * Games from the sports addons you already have installed (HighFly, StremVerse, MediaFusion…).
 *
 * Ported from the reference `SportsAddonSource.kt`: what is here is the pure half — deciding which
 * of an add-on's lists is the right one for a game, naming the sports a list mentions, and reading
 * the start time and date an add-on writes into a game. The half that calls the add-ons' APIs
 * needs this branch's add-on repository and stays with it.
 */
object LiveTvSportsAddonSource {

    private val LIVE_WORDS = listOf("live", "today", "event", "match", "game", "fixture", "upcoming", "tonight")

    private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    /**
     * Words that tie a list to one sport. Longest first: "american football" before "football",
     * and each taken out once found so a list naming both is not counted twice.
     */
    private val SPORT_NAMES: List<Pair<String, Sport>> = listOf(
        "american football" to Sport.AMERICAN_FOOTBALL,
        "college football" to Sport.AMERICAN_FOOTBALL,
        "nfl" to Sport.AMERICAN_FOOTBALL,
        "ncaaf" to Sport.AMERICAN_FOOTBALL,
        "cfl" to Sport.AMERICAN_FOOTBALL,
        "aussie rules" to Sport.AUSSIE_RULES,
        "afl" to Sport.AUSSIE_RULES,
        "gaelic football" to Sport.GAELIC,
        "gaa" to Sport.GAELIC,
        "hurling" to Sport.GAELIC,
        "rugby league" to Sport.RUGBY,
        "rugby union" to Sport.RUGBY,
        "rugby" to Sport.RUGBY,
        "nrl" to Sport.RUGBY,
        "ice hockey" to Sport.HOCKEY,
        "hockey" to Sport.HOCKEY,
        "nhl" to Sport.HOCKEY,
        "premier league" to Sport.FOOTBALL,
        "champions league" to Sport.FOOTBALL,
        "europa league" to Sport.FOOTBALL,
        "la liga" to Sport.FOOTBALL,
        "serie a" to Sport.FOOTBALL,
        "bundesliga" to Sport.FOOTBALL,
        "ligue 1" to Sport.FOOTBALL,
        "football" to Sport.FOOTBALL,
        "soccer" to Sport.FOOTBALL,
        "epl" to Sport.FOOTBALL,
        "ucl" to Sport.FOOTBALL,
        "uefa" to Sport.FOOTBALL,
        "mls" to Sport.FOOTBALL,
        "basketball" to Sport.BASKETBALL,
        "wnba" to Sport.BASKETBALL,
        "nba" to Sport.BASKETBALL,
        "euroleague" to Sport.BASKETBALL,
        "baseball" to Sport.BASEBALL,
        "mlb" to Sport.BASEBALL,
        "formula 1" to Sport.RACING,
        "motorsport" to Sport.RACING,
        "motorsports" to Sport.RACING,
        "racing" to Sport.RACING,
        "f1" to Sport.RACING,
        "motogp" to Sport.RACING,
        "nascar" to Sport.RACING,
        "indycar" to Sport.RACING,
        "tennis" to Sport.TENNIS,
        "atp" to Sport.TENNIS,
        "wta" to Sport.TENNIS,
        "boxing" to Sport.FIGHTING,
        "mma" to Sport.FIGHTING,
        "ufc" to Sport.FIGHTING,
        "fighting" to Sport.FIGHTING,
        "wrestling" to Sport.WRESTLING,
        "wwe" to Sport.WRESTLING,
        "aew" to Sport.WRESTLING,
        "golf" to Sport.GOLF,
        "pga" to Sport.GOLF,
        "cricket" to Sport.CRICKET,
        "ipl" to Sport.CRICKET,
        "darts" to Sport.DARTS,
        "snooker" to Sport.SNOOKER,
        "volleyball" to Sport.VOLLEYBALL,
        "lacrosse" to Sport.LACROSSE,
        "netball" to Sport.NETBALL,
    )

    /** League names that make a list one league's own. */
    private val LEAGUE_HINTS = listOf(
        "premier league", "champions league", "europa league", "la liga", "serie a", "bundesliga", "ligue 1",
        "epl", "ucl", "uefa", "mls", "nfl", "ncaaf", "cfl", "nba", "wnba", "euroleague", "nhl", "mlb",
        "formula 1", "f1", "motogp", "nascar", "indycar", "atp", "wta", "ufc", "wwe", "aew", "pga", "ipl",
        "nrl", "afl",
    )

    private val GENRE_WORDS: Map<Sport, List<String>> = mapOf(
        Sport.FOOTBALL to listOf("football", "soccer"),
        Sport.AMERICAN_FOOTBALL to listOf("american football", "nfl"),
        Sport.BASKETBALL to listOf("basketball", "nba"),
        Sport.HOCKEY to listOf("hockey", "ice hockey", "nhl"),
        Sport.BASEBALL to listOf("baseball", "mlb"),
        Sport.RUGBY to listOf("rugby"),
        Sport.FIGHTING to listOf("fight", "boxing", "mma", "ufc"),
        Sport.RACING to listOf("motorsport", "racing", "f1", "formula 1"),
        Sport.GOLF to listOf("golf"),
        Sport.TENNIS to listOf("tennis"),
        Sport.CRICKET to listOf("cricket"),
    )

    private val DAY_STAMP = Regex(
        """(\d{1,2})\s+([A-Za-z]{3})[A-Za-z]*\s+(\d{4})\D{1,6}(\d{1,2}):(\d{2})\s*""" +
            """((?:UTC|GMT)\s?[+-]\d{1,2}(?::?\d{2})?|[A-Za-z]+/[A-Za-z_]+(?:/[A-Za-z_]+)?|[A-Z]{3,5})""",
        RegexOption.IGNORE_CASE,
    )
    private val ISO_STAMP = Regex("""(\d{4})-(\d{2})-(\d{2})[T ](\d{2}):(\d{2})""")
    private val SIDE_SPLIT = Regex("""\s(?:vs|v|versus|at)\s""")
    private val OFFSET_ZONE = Regex("""(?:UTC|GMT)\s?([+-])(\d{1,2})(?::?(\d{2}))?""", RegexOption.IGNORE_CASE)
    private val MONTH_FIRST_DAY = Regex("""\b([A-Za-z]{3})[A-Za-z]*\.?\s+(\d{1,2})(?:st|nd|rd|th)?,?\s+(\d{4})\b""")
    private val DAY_FIRST_DAY = Regex("""\b(\d{1,2})(?:st|nd|rd|th)?\s+([A-Za-z]{3})[A-Za-z]*\.?,?\s+(\d{4})\b""")
    private val ISO_DAY = Regex("""\b(\d{4})-(\d{2})-(\d{2})\b""")

    /**
     * Zone names that mean one fixed offset (hours from UTC). Ambiguous ones (IST, CST in Asia…)
     * are not here.
     */
    private val NAMED_ZONES: Map<String, Double> = mapOf(
        "UTC" to 0.0, "GMT" to 0.0, "Z" to 0.0, "UT" to 0.0, "WET" to 0.0,
        "EST" to -5.0, "EDT" to -4.0, "CST" to -6.0, "CDT" to -5.0,
        "MST" to -7.0, "MDT" to -6.0, "PST" to -8.0, "PDT" to -7.0,
        "AKST" to -9.0, "AKDT" to -8.0, "HST" to -10.0,
        "BST" to 1.0, "WEST" to 1.0, "CET" to 1.0, "CEST" to 2.0, "EET" to 2.0, "EEST" to 3.0, "MSK" to 3.0,
        "AWST" to 8.0, "ACST" to 9.5, "ACDT" to 10.5, "AEST" to 10.0, "AEDT" to 11.0, "NZST" to 12.0,
        "NZDT" to 13.0, "JST" to 9.0, "KST" to 9.0,
    )

    /**
     * How fitting one list is (higher first); -1 = it cannot have this game.
     *
     * A list that names a sport is only usable for that sport, and a "Today" list only today: an
     * add-on's lists are titled by whoever wrote the add-on, and putting a yesterday list first
     * would show a game the viewer cannot watch. [days] is how long ago the game was, or null
     * when the game has no time to judge by.
     */
    fun catalogRank(
        id: String,
        name: String,
        sport: Sport,
        leagueWords: List<String>,
        days: Int?,
    ): Int {
        val text = " " + words(id + " " + name) + " "
        var rank = 0
        if (sport != Sport.OTHER) {
            val named = sportsNamed(text)
            if (named.isNotEmpty()) {
                if (sport !in named) return -1
                rank += 4
            }
        }
        if (leagueWords.any { text.contains(" $it ") }) {
            rank += 8
        } else if (LEAGUE_HINTS.any { text.contains(" $it ") }) {
            // Another league's own list: after the sport's "All" list.
            rank -= 3
        }
        if (days != null) {
            when {
                text.contains(" today ") -> if (days == 0) rank += 3 else return -1
                text.contains(" yesterday ") -> rank += when (days) {
                    1 -> 3
                    0, 2 -> 0
                    else -> return -1
                }
                text.contains(" week ") -> if (days <= 7) rank += 2 else return -1
                text.contains(" older ") || text.contains(" archive ") -> rank += if (days >= 2) 2 else 0
            }
        }
        return rank
    }

    /** Sports a list's id or name mentions ("nba", "american football", "premier league"…). */
    fun sportsNamed(text: String): Set<Sport> {
        var t = text
        val out = HashSet<Sport>()
        // Longer names first, and taken out once found, so "american football" isn't also football.
        for ((w, s) in SPORT_NAMES) {
            if (t.contains(" $w ")) {
                out += s
                t = t.replace(" $w ", " ")
            }
        }
        return out
    }

    /** Lower case, letters and digits only, single spaces ("📅 Today's Replays" → "today s replays"). */
    fun words(s: String): String =
        s.lowercase().replace(Regex("""[^\p{L}\p{Nd}]+"""), " ").trim()

    /**
     * The genre to ask for, when a list needs one: the first of the sport's own words the list
     * offers. Null when the list offers none of them, because guessing another sport's genre would
     * fill the list with the wrong games.
     */
    fun pickGenre(options: List<String>, sport: Sport): String? {
        val wanted = GENRE_WORDS[sport] ?: return null
        return options.firstOrNull { o ->
            val w = words(o)
            wanted.any { w == it || w.contains(it) }
        }
    }

    /** Whether a list's name makes it one worth looking at for a live game. */
    fun isLiveWords(text: String): Boolean {
        val t = " " + words(text) + " "
        return LIVE_WORDS.any { t.contains(" $it ") }
    }

    // ---- when an add-on says a game starts

    /**
     * A time written in a named zone ("UTC", "EST", "GMT+1", "America/New_York"), in UTC; null
     * when the zone is not one we can be sure of.
     *
     * A region-shaped zone (`America/New_York`) is not read here: the common target has no zone
     * database, so a name it cannot check is refused rather than guessed at. Fixed offsets and
     * the three-letter names above are exact.
     */
    fun zonedToUtc(y: Int, mo: Int, d: Int, h: Int, mi: Int, zone: String): Long? {
        val z = zone.trim()
        if (z.contains('/')) return null
        OFFSET_ZONE.matchEntire(z)?.let { m ->
            val sign = if (m.groupValues[1] == "-") -1 else 1
            val mins = m.groupValues[2].toInt() * 60 + (m.groupValues[3].takeIf { it.isNotEmpty() }?.toInt() ?: 0)
            return utc(y, mo, d, h, mi) - sign * mins * 60_000L
        }
        val hours = NAMED_ZONES[z.uppercase()] ?: return null
        return utc(y, mo, d, h, mi) - (hours * 3_600_000L).toLong()
    }

    /** The start time an add-on writes into a game ("06 Nov 2026 · 01:15 UTC", or an ISO date), in UTC. */
    fun parseTime(texts: List<String>): Long? {
        for (t in texts) {
            DAY_STAMP.find(t)?.let { m ->
                val mo = MONTHS.indexOf(m.groupValues[2].lowercase())
                if (mo >= 0) {
                    zonedToUtc(
                        m.groupValues[3].toInt(),
                        mo,
                        m.groupValues[1].toInt(),
                        m.groupValues[4].toInt(),
                        m.groupValues[5].toInt(),
                        m.groupValues[6],
                    )?.let { return it }
                }
            }
            ISO_STAMP.find(t)?.let { m ->
                return utc(
                    m.groupValues[1].toInt(),
                    m.groupValues[2].toInt() - 1,
                    m.groupValues[3].toInt(),
                    m.groupValues[4].toInt(),
                    m.groupValues[5].toInt(),
                )
            }
        }
        return null
    }

    /**
     * A date with no time ("Replay (Nov 8, 2026)", "8 Nov 2026", "2026-11-08"), as noon UTC that
     * day; null when there is none. Only used when [parseTime] finds no full time.
     */
    fun parseDay(texts: List<String>): Long? {
        for (t in texts) {
            for (m in MONTH_FIRST_DAY.findAll(t)) {
                val mo = MONTHS.indexOf(m.groupValues[1].lowercase())
                val d = m.groupValues[2].toInt()
                if (mo >= 0 && d in 1..31) return utc(m.groupValues[3].toInt(), mo, d, 12, 0)
            }
            for (m in DAY_FIRST_DAY.findAll(t)) {
                val mo = MONTHS.indexOf(m.groupValues[2].lowercase())
                val d = m.groupValues[1].toInt()
                if (mo >= 0 && d in 1..31) return utc(m.groupValues[3].toInt(), mo, d, 12, 0)
            }
            ISO_DAY.find(t)?.let { m ->
                return utc(m.groupValues[1].toInt(), m.groupValues[2].toInt() - 1, m.groupValues[3].toInt(), 12, 0)
            }
        }
        return null
    }

    /**
     * How well an add-on's game fits [event]: 0 = not the same game.
     *
     * Two-team games need both teams and the start time (within 5 hours; 36 for replays, which are
     * often posted later); other events (a race, a fight card) need most of their words.
     *
     * [nowMs] is a parameter so a caller (and a test) can pin the clock: the fallback for a game
     * with no time on one side compares against "around now".
     */
    fun gameScore(
        event: SportsEvent,
        nameNorm: String,
        timeMs: Long?,
        dayOnly: Boolean,
        replay: Boolean,
        nowMs: Long = LiveTvSportsFeeds.currentTimeMillis(),
    ): Int {
        val away = event.away?.team
        val home = event.home?.team
        val teamsOk: Boolean
        if (away != null && home != null) {
            val sides = SIDE_SPLIT.split(" ${nameNorm.trim()} ").map { " ${it.trim()} " }
            teamsOk = if (sides.size == 2) {
                (sideIs(away, sides[0]) && sideIs(home, sides[1])) ||
                    (sideIs(away, sides[1]) && sideIs(home, sides[0]))
            } else {
                teamNames(away).any { nameNorm.contains(it) } &&
                    teamNames(home).any { nameNorm.contains(it) }
            }
        } else {
            val words = LiveTvSportsCatalog.norm(event.title).trim().split(" ").filter { it.length >= 4 }.distinct()
            if (words.size < 2) return 0
            val hit = words.count { nameNorm.contains(" $it ") }
            teamsOk = hit >= 2 && hit * 10 >= words.size * 6
        }
        if (!teamsOk) return 0
        // A date with no time can be a day off from the game's UTC start (a US night game is the
        // next day in UTC), so it gets a day either side.
        val window = (if (dayOnly) 30L else if (replay) 36L else 5L) * 3_600_000L
        return when {
            timeMs != null && event.hasTime -> if (abs(timeMs - event.startMs) <= window) 100 else 0
            // No time on one side: live games must be on around now; a replay must be recent.
            else -> if (abs(nowMs - event.startMs) <= (if (replay) 10L * 24 else 20L) * 3_600_000L) 60 else 0
        }
    }

    private fun teamNames(t: TeamInfo): List<String> =
        listOf(t.fullName, t.name).map { LiveTvSportsCatalog.norm(it) }.filter { it.trim().length >= 4 }.distinct()

    /** One side of an add-on's title is this team: "Leeds" is Leeds United, "Baltimore Ravens" the Ravens. */
    private fun sideIs(t: TeamInfo, side: String): Boolean {
        val s = side.trim()
        if (s.length < 3) return false
        return teamNames(t).any { n -> n == side || (s.length >= 4 && n.contains(side)) || side.contains(n) }
    }

    private fun abs(v: Long): Long = if (v < 0) -v else v

    /** Days since 1970-01-01 for a "yyyy-MM-dd" in UTC, or null. */
    private fun utc(y: Int, mo: Int, d: Int, h: Int, mi: Int): Long =
        (LiveTvSportsTime.daysFromCivil(y, mo + 1, d) * 86_400L + h * 3_600L + mi * 60L) * 1000L
}
