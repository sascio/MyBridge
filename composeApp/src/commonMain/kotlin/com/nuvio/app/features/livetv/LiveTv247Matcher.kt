package com.nuvio.app.features.livetv

/**
 * Deciding what a 24/7 channel plays, from a single TMDB name search.
 *
 * Ported from the reference `LiveTv247Matcher.kt`. A "24/7 Seinfeld" channel is a TV show, a
 * "24/7 Harry Potter" channel is a film series, a "24/7 Adam Sandler" channel is a person, and
 * a "24/7 Jaws" channel is one film. All four arrive in the same TMDB search, so the interesting
 * part is not the request but the ranking: a naive "most popular result" turns `24/7 Batman` into
 * whichever Batman film is trending rather than the series the channel actually plays.
 *
 * This file holds the ranking and the name rules. It never performs I/O, so it is testable
 * without a network and without a TMDB key.
 */
internal object LiveTv247Matcher {

    /** One match: what it is, its picture and what to say about it. */
    data class Match(
        /** "series", "movie", "collection" or "person". */
        val kind: String,
        val title: String,
        val poster: String,
        val backdrop: String? = null,
        val overview: String? = null,
        val year: String? = null,
        val rating: Float? = null,
    )

    /** A candidate from TMDB scored against the channel, before the best one is picked. */
    data class Scored(
        val match: Match,
        val score: Double,
        val exact: Boolean = false,
        val movieId: Int = 0,
    )

    const val ImageBase = "https://image.tmdb.org/t/p/w500"
    const val BackdropBase = "https://image.tmdb.org/t/p/w1280"

    private val movieWords = Regex("""(?i)\b(movies?|films?|cinema|kino|pel[ií]culas?|filmes?)\b""")
    private val collectionWords = Regex("""(?i)\b(collection|saga|trilogy|series|anthology|franchise)\b""")
    private val leadingArticle = Regex("""(?i)^(the|a|an)\s+""")
    private val showWords =
        Regex("""(?i)\b(tv|tv\s*shows?|shows?|series|sitcoms?|cartoons?|animated|anime|kids|telenovelas?|reality)\b""")
    private val peopleWords =
        Regex("""(?i)\b(actors?|actress(es)?|stars?|legends?|celebrit(y|ies)|directors?|icons?)\b""")

    /**
     * Names that say nothing on their own. Dropping a brand from "Pixar Animation" can leave
     * "Animation", and matching a channel called Animation to whatever TMDB returns first is
     * worse than leaving it without a poster.
     */
    private val genericNames = setOf(
        "animation", "anime", "movies", "movie", "films", "film", "cinema", "tv", "television",
        "shows", "show", "series", "kids", "music", "sports", "news", "comedy", "drama",
        "action", "horror", "classics", "family", "channel", "network", "entertainment",
        "cartoons", "sitcom", "sitcoms", "24", "247", "24 7", "24 7 channel",
    )

    fun isGenericName(name: String): Boolean = norm(name) in genericNames

    /** What a channel's name or group says it plays. */
    data class Lean(val movies: Boolean, val shows: Boolean, val people: Boolean) {
        val code: String
            get() = (if (movies) "m" else "") + (if (shows) "s" else "") +
                (if (people) "p" else "") + "_"
    }

    /**
     * Reads the intent out of the channel's own text.
     *
     * "TV" alone counts only when the channel is not also a movie channel, so "Movies TV" stays
     * a movie channel instead of flipping to shows.
     */
    fun leanOf(channel: LiveTvChannel): Lean {
        // The playlist name counts too: "Movies" as a playlist name is as good a signal as the
        // group title, and the reference reads every name the channel carries.
        val texts = listOfNotNull(channel.name, channel.group, channel.playlistName)
        fun any(regex: Regex) = texts.any { regex.containsMatchIn(it) }
        val movies = any(movieWords)
        val people = any(peopleWords)
        val shows = !movies && any(showWords)
        return Lean(movies, shows, people)
    }

    fun isMovieChannel(channel: LiveTvChannel): Boolean = leanOf(channel).movies

    fun stripCollectionWords(value: String): String = value.replace(collectionWords, " ")

    /** Lower case, no leading "the", letters and digits only ("The Matrix" → "matrix"). */
    fun norm(value: String): String =
        value.trim()
            .replace(leadingArticle, "")
            .lowercase()
            .replace("&", "and")
            .filter { it.isLetterOrDigit() || it == ' ' }
            .split(' ')
            .filter { it.isNotBlank() }
            .joinToString(" ")

    /** [long] begins with all of [short]'s words. */
    fun startsWithWords(long: String, short: String): Boolean {
        if (short.isEmpty() || long.length <= short.length) return false
        return long.startsWith("$short ")
    }

    /**
     * How well a candidate's name matches the channel: an exact name beats a whole-word prefix,
     * and a partial match anywhere in the middle scores nothing.
     */
    fun nameScore(candidate: String, wanted: String): Double? {
        val cleaned = norm(stripCollectionWords(candidate))
        if (cleaned.isEmpty()) return null
        return when {
            cleaned == wanted -> 1_000.0
            // Whole words at the start, either way round ("Matrix" vs "The Matrix Collection").
            startsWithWords(cleaned, wanted) || startsWithWords(wanted, cleaned) -> 350.0
            else -> null
        }
    }

    /**
     * The names worth trying, from the channel name the porter already cleaned up.
     *
     * A brand in front ("OnePlay Paw Patrol") is dropped one word at a time, because the channel
     * is named Paw Patrol but the playlist prefixes the provider. A trimmed name that is only a
     * genre is dropped rather than searched: it would match something unrelated.
     */
    fun searchNames(names: List<String>): List<String> {
        if (names.isEmpty()) return emptyList()
        val first = names.first()
        val built = buildList {
            addAll(names)
            val words = first.split(' ').filter { it.isNotBlank() }
            if (words.size >= 2) add(words.drop(1).joinToString(" "))
            if (words.size >= 3) add(words.drop(2).joinToString(" "))
        }
        return built.distinctBy { norm(it) }
            .filter { norm(it).length >= 2 && !isGenericName(it) }
    }

    /**
     * Scores one TMDB `multi` search result.
     *
     * [type] is TMDB's `media_type`; [title] the result's name; [popularity] and [votes] break
     * ties between candidates that match the name equally well.
     */
    fun scoreMultiResult(
        lean: Lean,
        type: String,
        title: String,
        wanted: String,
        popularity: Double,
        votes: Int,
    ): Double? {
        if (type != "tv" && type != "movie" && type != "person") return null
        val base = nameScore(title, wanted) ?: return null
        val popularityCapped = popularity.coerceAtMost(150.0)
        val voteScore = votes.coerceAtMost(10_000) / 40.0
        return when (type) {
            "tv" -> base + when {
                lean.shows -> 380.0
                lean.movies || lean.people -> 0.0
                else -> 260.0
            } + popularityCapped + voteScore
            "movie" -> base + when {
                lean.shows -> 0.0
                lean.movies -> 120.0
                else -> 40.0
            } + popularityCapped + voteScore
            else -> {
                // People only on an exact name: "24/7 Will" must not become Will Smith.
                if (base < 1_000.0) return null
                base + when {
                    lean.people -> 420.0
                    lean.shows -> 60.0
                    lean.movies -> 220.0
                    else -> 160.0
                } + popularityCapped
            }
        }
    }

    /**
     * Scores one TMDB `collection` search result. Collections carry no popularity in search, so
     * a fixed lean applies and TMDB's own first result counts a little more.
     */
    fun scoreCollectionResult(
        lean: Lean,
        title: String,
        wanted: String,
        index: Int,
    ): Scored? {
        val base = nameScore(title, wanted) ?: return null
        val score = base + when {
            lean.movies -> 300.0
            lean.shows -> 60.0
            lean.people -> 120.0
            else -> 170.0
        } + (if (index == 0) 40.0 else 0.0)
        return Scored(
            match = Match(kind = "collection", title = title, poster = ""),
            score = score,
            exact = base >= 1_000.0,
        )
    }

    /**
     * Picks the match to use.
     *
     * A 24/7 channel named after a film series ("BATMAN", "DIE HARD") plays the whole series, not
     * one film, so a collection with exactly that name beats a film. Without that rule a famous
     * single film wins on popularity, and only quieter series get their collection cover.
     * [needsCollectionLookup] reports that the winner is a lone film, which the caller should then
     * resolve to its parent collection.
     */
    fun pick(candidates: List<Scored>): Scored? {
        val best = candidates.maxByOrNull { it.score }
        val exactCollection = candidates
            .filter { it.match.kind == "collection" && it.exact }
            .maxByOrNull { it.score }
        return if (best != null && exactCollection != null && best.match.kind == "movie") {
            exactCollection
        } else {
            best
        }
    }

    /** True when the winner is a single film, so its parent collection should be tried. */
    fun needsCollectionLookup(pick: Scored?): Boolean =
        pick != null && pick.match.kind == "movie" && pick.movieId > 0
}
