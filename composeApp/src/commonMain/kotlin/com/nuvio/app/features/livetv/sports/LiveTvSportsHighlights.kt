package com.nuvio.app.features.livetv.sports

import com.nuvio.app.features.addons.httpGetTextWithHeaders
import com.nuvio.app.features.livetv.sports.Feeds.arr
import com.nuvio.app.features.livetv.sports.Feeds.obj
import com.nuvio.app.features.livetv.sports.Feeds.str
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlin.math.abs
import kotlin.time.Instant

internal object LiveTvSportsHighlights {
    private const val SameGameMs = 5 * 60 * 60_000L
    private const val NhlAccount = "6415718365001"
    private const val NhlPlayer = "D3UCGynRWU"
    private val policyKey = Regex("""policyKey:\s*["']([^"']+)["']""")
    private val clipId = Regex("""\d{10,}""")
    private val newYork = TimeZone.of("America/New_York")
    private val cache = sportsFeedCache()

    suspend fun load(event: SportsEvent, loadEspn: suspend () -> JsonObject?): List<LiveTvSportsHighlight> = coroutineScope {
        if (event.state != GameState.POST) return@coroutineScope emptyList()
        val espn = async { attempt { LiveTvSportsHighlightParser.fromEspn(loadEspn()) } }
        val league = async {
            when (event.leagueId) {
                "hockey/nhl" -> attempt { fromNhl(event) }
                "baseball/mlb" -> attempt { fromMlb(event) }
                else -> Result.success(emptyList())
            }
        }
        val results = listOf(espn.await(), league.await())
        val videos = results.flatMap { it.getOrDefault(emptyList()) }
        if (videos.isEmpty()) results.firstNotNullOfOrNull { it.exceptionOrNull() }?.let { throw it }
        val sorted = videos.distinctBy { it.url }.distinctBy { it.id }.sortedWith(compareBy({ it.kind.ordinal }, { it.source != "NHL" && it.source != "MLB" }))
        sorted.filter { it.kind != LiveTvSportsHighlight.Kind.PLAY }.take(30) +
            sorted.filter { it.kind == LiveTvSportsHighlight.Kind.PLAY }.take(12)
    }

    private suspend fun <T> attempt(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        Result.failure(error)
    }

    private suspend fun fromNhl(event: SportsEvent): List<LiveTvSportsHighlight> {
        val game = findGame(event, fetch = { date -> arr(fetchJson("https://api-web.nhle.com/v1/score/$date"), "games").orEmpty() }, startKey = "startTimeUTC") { candidate ->
            matchesGame(event, str(candidate, "startTimeUTC"), obj(candidate, "awayTeam"), obj(candidate, "homeTeam"), nhl = true)
        } ?: return emptyList()
        return buildList {
            fun add(value: String?, title: String, kind: LiveTvSportsHighlight.Kind) {
                val id = value?.let { clipId.find(it)?.value ?: it.takeIf { it.isNotBlank() && it.all { char -> char in '0'..'9' } } } ?: return
                add(LiveTvSportsHighlight("nhl:$id", title, kind, "NHL", null, "nhlvideo:$id"))
            }
            add(str(game, "condensedGame"), "${event.title} · Condensed game", LiveTvSportsHighlight.Kind.CONDENSED)
            add(str(game, "threeMinRecap"), "${event.title} · Recap", LiveTvSportsHighlight.Kind.RECAP)
            arr(game, "goals").orEmpty().forEach { goal ->
                val name = str(obj(goal, "name"), "default")
                val title = listOfNotNull("Goal", name, str(goal, "teamAbbrev"), str(goal, "timeInPeriod")).joinToString(" · ")
                add(str(goal, "highlightClip"), title, LiveTvSportsHighlight.Kind.PLAY)
            }
        }
    }

    private suspend fun fromMlb(event: SportsEvent): List<LiveTvSportsHighlight> {
        val game = findGame(event, fetch = { date ->
            val root = fetchJson("https://statsapi.mlb.com/api/v1/schedule?sportId=1&date=$date")
            arr(root, "dates").orEmpty().flatMap { arr(it, "games").orEmpty() }
        }, startKey = "gameDate") { candidate ->
            val teams = obj(candidate, "teams")
            matchesGame(event, str(candidate, "gameDate"), obj(obj(teams, "away"), "team"), obj(obj(teams, "home"), "team"), nhl = false)
        } ?: return emptyList()
        val id = str(game, "gamePk")?.takeIf { it.all { char -> char in '0'..'9' } } ?: return emptyList()
        return LiveTvSportsHighlightParser.fromMlbContent(fetchJson("https://statsapi.mlb.com/api/v1/game/$id/content"))
    }

    suspend fun resolve(video: LiveTvSportsHighlight): String? {
        val clip = video.nhlClipId ?: return sportsHighlightHttpsUrl(video.url)
        val jsUrl = "https://players.brightcove.net/$NhlAccount/${NhlPlayer}_default/index.min.js"
        val key = policyKey.find(cache.getOrLoadSuspending("sports-video:$jsUrl", 60 * 60_000L) { httpGetTextWithHeaders(jsUrl, emptyMap()) })
            ?.groupValues?.get(1) ?: return null
        val url = "https://edge.api.brightcove.com/playback/v1/accounts/$NhlAccount/videos/$clip"
        val root = Feeds.root(httpGetTextWithHeaders(url, mapOf("Accept" to "application/json;pk=$key")))
        val sources = arr(root, "sources").orEmpty().filter { obj(it, "key_systems") == null && sportsHighlightHttpsUrl(str(it, "src")) != null }
        val preferred = sources.firstOrNull { str(it, "type")?.contains("mpegurl", true) == true }
            ?: sources.filter { str(it, "container").equals("MP4", true) }.maxByOrNull { str(it, "height")?.toIntOrNull() ?: 0 }
        return sportsHighlightHttpsUrl(str(preferred, "src"))
    }

    private suspend fun fetchJson(url: String): JsonObject = cache.getOrLoadSuspending("sports-video:$url", 6 * 60 * 60_000L) {
        Feeds.root(httpGetTextWithHeaders(url, mapOf("Accept" to "application/json"))) ?: error("Invalid league video feed")
    }

    private suspend fun findGame(
        event: SportsEvent, fetch: suspend (String) -> List<JsonElement>, startKey: String, matches: (JsonElement) -> Boolean,
    ): JsonElement? {
        val day = Instant.fromEpochMilliseconds(event.startMs).toLocalDateTime(newYork).date
        var failure: Throwable? = null
        for (shift in listOf(0L, -1L, 1L)) {
            val date = if (shift == 0L) day else Instant.fromEpochMilliseconds(event.startMs + shift * 86_400_000L).toLocalDateTime(newYork).date
            val candidates = attempt { fetch(date.toString()) }.getOrElse { failure = it; emptyList() }
            // A doubleheader has the same teams; use the closest first pitch/faceoff.
            candidates.filter(matches).minByOrNull { candidate ->
                abs(Instant.parse(str(candidate, startKey) ?: error("Missing game start")).toEpochMilliseconds() - event.startMs)
            }?.let { return it }
        }
        failure?.let { throw it }
        return null
    }

    private fun matchesGame(event: SportsEvent, start: String?, away: JsonObject?, home: JsonObject?, nhl: Boolean): Boolean {
        val actualStart = start?.let { runCatching { Instant.parse(it).toEpochMilliseconds() }.getOrNull() } ?: return false
        if (abs(actualStart - event.startMs) > SameGameMs) return false
        fun same(side: Side?, team: JsonObject?): Boolean {
            val local = side?.team ?: return false
            val abbr = str(team, "abbrev")
            if (abbr != null && local.abbr.equals(abbr, true)) return true
            val name = if (nhl) str(obj(team, "name"), "default") else str(team, "name")
            val other = normalize(name.orEmpty()).takeIf { it.length >= 3 } ?: return false
            return listOf(local.name, local.fullName).map(::normalize).any { it.length >= 3 && (it == other || it.endsWith(other) || other.endsWith(it)) }
        }
        return same(event.away, away) && same(event.home, home)
    }

    private fun normalize(value: String) = value.lowercase().filter(Char::isLetterOrDigit)
}
