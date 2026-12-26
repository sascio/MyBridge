package com.nuvio.app.features.livetv.sports

/**
 * What a guide show has to say to be this game: the words to look for, per game.
 *
 * Ported from the reference `SportsMatcher`'s `Terms` and `termsFor`. The reference built these
 * from an EPG table it held; here the terms stand on their own, so they can be built for one game
 * and tested with one.
 */
class LiveTvSportsTerms(
    /** Strong names for the away side. */
    val a: List<String>,
    /** Weak names for the away side (a city). */
    val aWeak: List<String>,
    val b: List<String>,
    val bWeak: List<String>,
    val abbrA: String?,
    val abbrB: String?,
    val leagueWords: List<String>,
    val eventWords: List<String>,
    /** Words that only this game would have in its show title, to search an index by. */
    val sqlWords: List<String>,
    /** A fight's two sides ("canelo", "alvarez" / "mbilli"). */
    val fightA: List<String> = emptyList(),
    val fightB: List<String> = emptyList(),
) {
    private fun any(text: String, list: List<String>) = list.any { LiveTvSportsCatalog.hasWord(text, it) }

    /**
     * How well a show's text matches this game: higher is better, 0 is no match.
     *
     * Two team names in the title is the best answer; one name plus the other's city is nearly as
     * good; both names in the description alone next; then one name with a league word, which is
     * how a listing that only says "Premier League: Arsenal" reads.
     */
    fun scoreText(nt: String, nd: String): Int {
        val base = baseScore(nt, nd)
        if (fightA.isEmpty() || fightB.isEmpty()) return base
        val aT = any(nt, fightA)
        val bT = any(nt, fightB)
        val fight = when {
            aT && bT -> 100
            (aT || any(nd, fightA)) && (bT || any(nd, fightB)) -> 85
            else -> 0
        }
        return maxOf(base, fight)
    }

    private fun baseScore(nt: String, nd: String): Int {
        if (a.isNotEmpty() && b.isNotEmpty()) {
            val aT = any(nt, a)
            val bT = any(nt, b)
            val aW = any(nt, aWeak)
            val bW = any(nt, bWeak)
            val aD = any(nd, a)
            val bD = any(nd, b)
            return when {
                aT && bT -> 100
                (aT && bW) || (bT && aW) -> 90
                (aT || aD) && (bT || bD) -> 82
                (aT || bT) && any(nt, leagueWords) -> 58
                else -> 0
            }
        }
        val ew = eventWords.count { LiveTvSportsCatalog.hasWord(nt, it) || LiveTvSportsCatalog.hasWord(nd, it) }
        val lw = any(nt, leagueWords)
        return when {
            lw && ew > 0 -> 92
            ew >= 2 -> 75
            ew > 0 && any(nd, leagueWords) -> 70
            else -> 0
        }
    }

    /** The show names a game ("Bills at Raiders", "Juventus vs. Lazio") that isn't this one. */
    fun otherGame(text: String): Boolean {
        if (a.isEmpty() || b.isEmpty()) return false
        val us = any(text, a) || any(text, aWeak) || any(text, b) || any(text, bWeak) ||
            listOfNotNull(abbrA, abbrB).any { it.length >= 2 && LiveTvSportsCatalog.hasWord(text, it) }
        if (us) return false
        return MATCHUP.containsMatchIn(text)
    }

    /** The show's title or description names the competition itself ("Formula 1", "Grand Prix"). */
    fun namesLeague(nt: String, nd: String): Boolean =
        leagueWords.any { LiveTvSportsCatalog.hasWord(nt, it) || LiveTvSportsCatalog.hasWord(nd, it) }

    /** The first word of every name this game looks for in a channel's name. */
    fun anchorTokens(): Set<String> {
        val out = HashSet<String>()
        for (l in listOf(a, b, leagueWords, eventWords)) {
            for (term in l) {
                term.trim().substringBefore(' ').takeIf { it.isNotEmpty() }?.let { out.add(it) }
            }
        }
        abbrA?.let { out.add(it) }
        abbrB?.let { out.add(it) }
        out.addAll(fightA)
        out.addAll(fightB)
        return out
    }

    /** The channel's own name carries the competition's name ("Sky Sports F1", "Formula 1 HD"). */
    fun leagueInName(nn: String): Boolean =
        leagueWords.any { it.length >= 2 && it != "grand prix" && LiveTvSportsCatalog.hasWord(nn, it) }

    /** Is this channel's name this game's own channel ("LIVE EVENT 01 - WWE Monday Night RAW")? */
    fun inName(nn: String): Boolean {
        // An event channel named for the fight ("03 - (HD) Canelo v Mbilli"): both fighters.
        if (fightA.isNotEmpty() && fightB.isNotEmpty() && any(nn, fightA) && any(nn, fightB)) return true
        if (a.isNotEmpty() && b.isNotEmpty()) {
            if (any(nn, a) && any(nn, b)) return true
            val x = abbrA ?: return false
            val y = abbrB ?: return false
            return listOf(
                "$x $y", "$x at $y", "$x vs $y", "$x v $y",
                "$y $x", "$y vs $x", "$y v $x", "$y at $x",
            ).any { LiveTvSportsCatalog.hasWord(nn, it) }
        }
        return eventWords.isNotEmpty() && any(nn, leagueWords) &&
            eventWords.count { LiveTvSportsCatalog.hasWord(nn, it) } >= 1
    }

    private companion object {
        /** "A at B", "A v B", "A vs B", "A versus B": a show naming some game. */
        val MATCHUP = Regex("""\s(?:at|vs\.?|v|versus)\s""", RegexOption.IGNORE_CASE)
    }
}

/**
 * Builds the terms for a game.
 *
 * A two-team game goes by its teams' names as a guide writes them. A wrestling show goes by its
 * own name, so a channel called "LIVE EVENT 01 - WWE Monday Night RAW" is found. Anything else —
 * a race, a fight card, a tournament — goes by its own words, and a fight additionally by its two
 * fighters.
 */
object LiveTvSportsTermsBuilder {
    private val GENERIC_EVENT_WORDS = setOf(
        "grand prix", "grand", "prix", "championship", "championships", "open", "classic", "tour", "the", "final",
        "finals", "race", "series", "invitational", "masters", "trophy", "fight night", "night", "main card", "prelims",
    )

    fun forEvent(event: SportsEvent): LiveTvSportsTerms {
        val league = LiveTvSportsCatalog.league(event.leagueId)
        val leagueWords = league?.guideWords.orEmpty().map { LiveTvSportsCatalog.norm(it).trim() }
            .filter { it.length >= 2 }
        val away = event.away
        val home = event.home
        if (league != null && away != null && home != null) {
            val (a, aw) = LiveTvSportsCatalog.teamNames(away.team, league)
            val (b, bw) = LiveTvSportsCatalog.teamNames(home.team, league)
            fun ab(t: TeamInfo): String? = LiveTvSportsCatalog.norm(t.abbr).trim().takeIf { it.length in 2..4 }
            return LiveTvSportsTerms(
                a, aw, b, bw, ab(away.team), ab(home.team), leagueWords, emptyList(), (a + b).distinct(),
            )
        }
        // A wrestling show: its own name ("RAW #1743" -> "raw", "SmackDown", "NXT"), so a channel
        // called "LIVE EVENT 01 - WWE Monday Night RAW" is found.
        if (league?.sport == Sport.WRESTLING) {
            val show = LiveTvSportsCatalog.norm(LiveTvSportsCatalog.wrestlingHeadline(event.title)).trim()
            val words = listOf(show).filter { it.length >= 3 }
            if (words.isNotEmpty()) {
                return LiveTvSportsTerms(
                    emptyList(), emptyList(), emptyList(), emptyList(), null, null,
                    leagueWords, words,
                    (words + leagueWords).distinct(),
                )
            }
        }
        // One event (a race, a fight card, a tournament): its own words ("mexico city", "pantoja").
        val core = LiveTvSportsCatalog.norm(event.title).trim()
            .split(" vs ", " v ", " at ")
            .flatMap { part -> listOf(part.trim()) + part.trim().split(' ').filter { it.length >= 5 } }
            .map { it.trim() }
            .filter { it.length >= 4 && it !in GENERIC_EVENT_WORDS && leagueWords.none { lw -> lw == it } }
            .distinct()
            .take(8)
        // A fight ("Canelo Álvarez vs Christian Mbilli"): event channels are named after the two
        // fighters and rarely say "Boxing", so naming both is enough.
        val fight = if (league?.sport == Sport.FIGHTING) LiveTvSportsCatalog.fightSides(event.title) else null
        return LiveTvSportsTerms(
            emptyList(), emptyList(), emptyList(), emptyList(), null, null, leagueWords, core,
            (core + leagueWords + fight?.first.orEmpty() + fight?.second.orEmpty())
                .filter { it.length >= 3 }.distinct(),
            fightA = fight?.first.orEmpty(),
            fightB = fight?.second.orEmpty(),
        )
    }
}
