package com.nuvio.app.features.livetv

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 24/7 channel matching, ported from the reference `LiveTv247Matcher.kt`.
 *
 * The ranking is the whole feature: TMDB returns shows, films, people and collections together,
 * and picking the most popular one turns "24/7 Batman" into whichever Batman film is trending
 * rather than the series the channel actually plays.
 */
class LiveTv247MatcherTest {

    private fun channel(
        name: String,
        group: String? = null,
        playlistName: String? = null,
    ) = LiveTvChannel(
        id = "id-$name",
        name = name,
        streamUrl = "https://example.invalid/$name",
        logoUrl = null,
        group = group,
        playlistName = playlistName,
    )

    private val noLean = LiveTv247Matcher.Lean(movies = false, shows = false, people = false)

    // ---- normalisation and name matching ----

    @Test
    fun `a leading article is dropped so The Matrix matches Matrix`() {
        assertEquals("matrix", LiveTv247Matcher.norm("The Matrix"))
        assertEquals("matrix", LiveTv247Matcher.norm("  matrix  "))
        // "A-Team" keeps its "a": the article regex wants whitespace after it, and the hyphen is
        // filtered out rather than turned into a space. So this is "ateam", not "team" and not
        // "a team" - the reference's own output, which the 24/7 channel names are matched against.
        assertEquals("ateam", LiveTv247Matcher.norm("A-Team"))
    }

    @Test
    fun `an ampersand reads as and`() {
        assertEquals("law and order", LiveTv247Matcher.norm("Law & Order"))
    }

    @Test
    fun `an exact name scores top`() {
        assertEquals(1_000.0, LiveTv247Matcher.nameScore("Batman", "batman"))
    }

    @Test
    fun `collection wording is stripped before comparing`() {
        // "The Matrix Collection" must match a channel called Matrix.
        assertEquals(1_000.0, LiveTv247Matcher.nameScore("The Matrix Collection", "matrix"))
    }

    @Test
    fun `a whole word prefix matches but a middle fragment does not`() {
        assertEquals(350.0, LiveTv247Matcher.nameScore("Batman Begins", "batman"))
        // "The Dark Knight" is not a prefix of "knight", and a bare fragment must not match.
        assertNull(LiveTv247Matcher.nameScore("Knightfall", "knight"))
    }

    @Test
    fun `generic names are recognised`() {
        assertTrue(LiveTv247Matcher.isGenericName("Movies"))
        assertTrue(LiveTv247Matcher.isGenericName("Animation"))
        assertFalse(LiveTv247Matcher.isGenericName("Paw Patrol"))
    }

    // ---- the channel's own wording ----

    @Test
    fun `movie wording makes a channel a movie channel`() {
        assertTrue(LiveTv247Matcher.leanOf(channel("Action Movies")).movies)
        assertTrue(LiveTv247Matcher.isMovieChannel(channel("Film 4")))
    }

    @Test
    fun `tv wording leans to shows`() {
        val lean = LiveTv247Matcher.leanOf(channel("Sitcoms 24/7"))
        assertTrue(lean.shows)
        assertFalse(lean.movies)
    }

    @Test
    fun `movie wording outranks a tv word in the same name`() {
        // "Movies TV" stays a movie channel rather than flipping to shows.
        val lean = LiveTv247Matcher.leanOf(channel("Movies TV"))
        assertTrue(lean.movies)
        assertFalse(lean.shows)
    }

    @Test
    fun `people wording is read from the group as well as the name`() {
        val lean = LiveTv247Matcher.leanOf(channel("Adam Sandler", group = "Stars 24/7"))
        assertTrue(lean.people)
    }

    // ---- the scoring that decides the pick ----

    @Test
    fun `a show beats a film when nothing else is said`() {
        val show = LiveTv247Matcher.scoreMultiResult(noLean, "tv", "Seinfeld", "seinfeld", 80.0, 5_000)
        val film = LiveTv247Matcher.scoreMultiResult(noLean, "movie", "Seinfeld", "seinfeld", 80.0, 5_000)
        assertNotNull(show)
        assertNotNull(film)
        assertTrue(show > film, "show $show should beat film $film")
    }

    @Test
    fun `a movie channel leans its films ahead of shows`() {
        val movies = LiveTv247Matcher.Lean(movies = true, shows = false, people = false)
        val film = LiveTv247Matcher.scoreMultiResult(movies, "movie", "Die Hard", "die hard", 60.0, 4_000)
        val show = LiveTv247Matcher.scoreMultiResult(movies, "tv", "Die Hard", "die hard", 60.0, 4_000)
        assertNotNull(film)
        assertNotNull(show)
        assertTrue(film > show, "film $film should beat show $show on a movie channel")
    }

    @Test
    fun `a person is only matched on their exact name`() {
        val people = LiveTv247Matcher.Lean(movies = false, shows = false, people = true)
        // "Will Smith" for a channel called Will would be a wrong match, so a prefix scores nothing.
        assertNull(LiveTv247Matcher.scoreMultiResult(people, "person", "Will Smith", "will", 90.0, 1_000))
        // The exact name is accepted and scored highest of all.
        val exact = LiveTv247Matcher.scoreMultiResult(people, "person", "Adam Sandler", "adam sandler", 90.0, 1_000)
        assertNotNull(exact)
        val showExact = LiveTv247Matcher.scoreMultiResult(people, "tv", "Adam Sandler", "adam sandler", 90.0, 1_000)
        assertNotNull(showExact)
        assertTrue(exact > showExact, "person $exact should beat show $showExact for a people channel")
    }

    @Test
    fun `an unrelated media type is ignored`() {
        assertNull(LiveTv247Matcher.scoreMultiResult(noLean, "episode", "Batman", "batman", 10.0, 10))
    }

    @Test
    fun `popularity and votes break ties without running away`() {
        val quiet = LiveTv247Matcher.scoreMultiResult(noLean, "tv", "Batman", "batman", 0.0, 0)
        val famous = LiveTv247Matcher.scoreMultiResult(noLean, "tv", "Batman", "batman", 5_000.0, 1_000_000)
        assertNotNull(quiet)
        assertNotNull(famous)
        // Caps keep a runaway blockbuster from deciding the match on its own.
        assertEquals(150.0 + 250.0, famous - quiet, 1e-9)
    }

    // ---- choosing between a film and its series ----

    @Test
    fun `an exact collection beats a film when it is the best candidate`() {
        val film = LiveTv247Matcher.Scored(
            match = LiveTv247Matcher.Match(kind = "movie", title = "Blade", poster = ""),
            score = 900.0,
        )
        val collection = LiveTv247Matcher.Scored(
            match = LiveTv247Matcher.Match(kind = "collection", title = "Blade Collection", poster = ""),
            score = 1_000.0,
            exact = true,
        )
        val pick = LiveTv247Matcher.pick(listOf(film, collection))
        assertEquals("collection", assertNotNull(pick).match.kind)
    }

    @Test
    fun `a dominating show is not overridden by a lesser collection`() {
        val show = LiveTv247Matcher.Scored(
            match = LiveTv247Matcher.Match(kind = "series", title = "Batman", poster = ""),
            score = 2_000.0,
        )
        val collection = LiveTv247Matcher.Scored(
            match = LiveTv247Matcher.Match(kind = "collection", title = "Batman Collection", poster = ""),
            score = 1_000.0,
            exact = true,
        )
        val pick = LiveTv247Matcher.pick(listOf(show, collection))
        assertEquals("series", assertNotNull(pick).match.kind)
    }

    @Test
    fun `a lone film asks for its parent collection`() {
        val film = LiveTv247Matcher.Scored(
            match = LiveTv247Matcher.Match(kind = "movie", title = "The Batman", poster = ""),
            score = 900.0,
            movieId = 42,
        )
        assertTrue(LiveTv247Matcher.needsCollectionLookup(LiveTv247Matcher.pick(listOf(film))))

        // A film with no TMDB id cannot be looked up, and a series never is.
        assertFalse(LiveTv247Matcher.needsCollectionLookup(film.copy(movieId = 0)))
        assertFalse(
            LiveTv247Matcher.needsCollectionLookup(
                film.copy(match = film.match.copy(kind = "series")),
            ),
        )
        assertFalse(LiveTv247Matcher.needsCollectionLookup(null))
    }

    // ---- which names to try ----

    @Test
    fun `a provider brand in front is dropped a word at a time`() {
        val names = LiveTv247Matcher.searchNames(listOf("OnePlay Paw Patrol"))
        assertTrue("Paw Patrol" in names, "expected the brand to be dropped, got $names")
        assertTrue("OnePlay Paw Patrol" in names)
    }

    @Test
    fun `a trimmed name that is only a genre is not searched`() {
        val names = LiveTv247Matcher.searchNames(listOf("Pixar Animation"))
        assertFalse("Animation" in names, "a genre alone must not be searched: $names")
    }

    @Test
    fun `duplicate names are tried once`() {
        val names = LiveTv247Matcher.searchNames(listOf("The Matrix", "Matrix"))
        assertEquals(1, names.count { LiveTv247Matcher.norm(it) == "matrix" })
    }
}
