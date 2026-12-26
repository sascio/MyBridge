package com.nuvio.app.features.livetv

import androidx.compose.ui.text.intl.Locale
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import co.touchlab.kermit.Logger
import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.addons.httpGetTextWithHeaders
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import nuvio.composeapp.generated.resources.Res
import com.nuvio.app.features.livetv.sports.FollowedTeam
import com.nuvio.app.features.livetv.sports.GameState
import com.nuvio.app.features.livetv.sports.League
import com.nuvio.app.features.livetv.sports.LiveTvSportsCatalog
import com.nuvio.app.features.livetv.sports.LiveTvSportsDays
import com.nuvio.app.features.livetv.sports.ScoringPlay
import com.nuvio.app.features.livetv.sports.LiveTvSportsFeeds
import com.nuvio.app.features.livetv.sports.LiveTvSportsFollows
import com.nuvio.app.features.livetv.sports.LiveTvSportsHighlight
import com.nuvio.app.features.livetv.sports.LiveTvSportsHighlights
import com.nuvio.app.features.livetv.sports.LiveTvSportsMatcher
import com.nuvio.app.features.livetv.sports.LiveTvSportsPins
import com.nuvio.app.features.livetv.sports.selectSportsRefreshLeagues
import com.nuvio.app.features.livetv.sports.mergeSportsRefreshEvents
import com.nuvio.app.features.livetv.sports.LiveTvSportsSettings
import com.nuvio.app.features.livetv.sports.LiveTvSportsStandingsParse
import com.nuvio.app.features.livetv.sports.SportsEvent
import com.nuvio.app.features.livetv.sports.SportsPageSource
import com.nuvio.app.features.livetv.sports.Standings
import com.nuvio.app.features.livetv.sports.Side
import com.nuvio.app.features.livetv.sports.TeamInfo
import com.nuvio.app.features.livetv.sports.sportsFeedCache
import nuvio.composeapp.generated.resources.live_tv_sports_broadcast
import nuvio.composeapp.generated.resources.live_tv_sports_live_badge
import nuvio.composeapp.generated.resources.live_tv_sports_no_channels
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock
import kotlin.time.Instant

// ---------------------------------------------------------------------------------------------
// Models
// ---------------------------------------------------------------------------------------------

/** One ESPN scoreboard feed. Public, keyless endpoints, so this works the same on Android and iOS. */
data class LiveTvSportsLeague(
    val id: String,
    val label: String,
    val path: String,
)

internal val liveTvSportsLeagues = listOf(
    LiveTvSportsLeague("eng.1", "Premier League", "soccer/eng.1"),
    LiveTvSportsLeague("esp.1", "LaLiga", "soccer/esp.1"),
    LiveTvSportsLeague("ita.1", "Serie A", "soccer/ita.1"),
    LiveTvSportsLeague("ger.1", "Bundesliga", "soccer/ger.1"),
    LiveTvSportsLeague("fra.1", "Ligue 1", "soccer/fra.1"),
    LiveTvSportsLeague("uefa.champions", "Champions League", "soccer/uefa.champions"),
    LiveTvSportsLeague("uefa.europa", "Europa League", "soccer/uefa.europa"),
    LiveTvSportsLeague("nba", "NBA", "basketball/nba"),
    LiveTvSportsLeague("nfl", "NFL", "football/nfl"),
    LiveTvSportsLeague("nhl", "NHL", "hockey/nhl"),
    LiveTvSportsLeague("mlb", "MLB", "baseball/mlb"),
    LiveTvSportsLeague("ufc", "UFC", "mma/ufc"),
)

enum class LiveTvSportsState { Upcoming, Live, Finished }

data class LiveTvSportsCompetitor(
    val name: String,
    val shortName: String,
    val logoUrl: String?,
    val score: String?,
    val isHome: Boolean,
    val isWinner: Boolean,
)

data class LiveTvSportsEvent(
    val id: String,
    val league: LiveTvSportsLeague,
    val name: String,
    val startMillis: Long,
    val state: LiveTvSportsState,
    val statusDetail: String,
    val competitors: List<LiveTvSportsCompetitor>,
    val broadcasts: List<String>,
)

data class LiveTvSportsUiState(
    val isLoading: Boolean = false,
    val hasLoaded: Boolean = false,
    val errorMessage: String? = null,
    val events: List<LiveTvSportsEvent> = emptyList(),
    val detailedEvents: List<SportsEvent> = emptyList(),
    val updatedAtMillis: Long = 0L,
)

// ---------------------------------------------------------------------------------------------
// Repository
// ---------------------------------------------------------------------------------------------

/**
 * The Sports page's own source of leagues, days and games.
 *
 * [SportsPageSource] is what the ported page builder asks for; implementing it here keeps the
 * repository the single thing the page talks to, and keeps the builder free of this object's
 * coroutines and clock.
 */
object LiveTvSportsRepository : SportsPageSource {
    internal fun deviceRegion(): String = LiveTvSportsCatalog.deviceRegion(Locale.current.region)

    override fun dayStart(offset: Int): Long = LiveTvSportsDays.dayStart(offset)

    override fun activeLeagues(
        settings: LiveTvSportsSettings,
        follows: LiveTvSportsFollows,
    ): List<League> = LiveTvSportsCatalog.activeLeagues(settings, follows, deviceRegion())

    override val daysAhead: Int get() = DAYS_AHEAD

    private val log = Logger.withTag(SPORTS_LOG_TAG)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val headers = mapOf(
        "Accept" to "application/json",
        "User-Agent" to "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36",
    )
    private val feedCache = sportsFeedCache()
    private val matchMutex = Mutex()

    private val _uiState = MutableStateFlow(LiveTvSportsUiState())
    val uiState: StateFlow<LiveTvSportsUiState> = _uiState.asStateFlow()

    private val _settings = MutableStateFlow(LiveTvSportsSettings())
    val settings: StateFlow<LiveTvSportsSettings> = _settings.asStateFlow()

    private val _follows = MutableStateFlow(LiveTvSportsFollows())
    val follows: StateFlow<LiveTvSportsFollows> = _follows.asStateFlow()

    private val _pinnedScores = MutableStateFlow<List<String>>(emptyList())
    internal val pinnedScores: StateFlow<List<String>> = _pinnedScores.asStateFlow()
    private var pinFirstSeen = emptyMap<String, Long>()

    internal fun togglePinnedScore(eventId: String) {
        ensureLoaded()
        val current = _pinnedScores.value
        if (eventId !in current) {
            val settings = _settings.value
            if (!settings.showInSidebar || !settings.pinnedScores || settings.hideScores) return
            if (_uiState.value.detailedEvents.none { it.id == eventId && it.state == GameState.LIVE && it.hasScore && it.sides.size == 2 }) return
        }
        val updated = LiveTvSportsPins.toggle(current, eventId)
        _pinnedScores.value = updated
        pinFirstSeen = pinFirstSeen.filterKeys { it in updated }
    }

    private fun prunePinnedScores(events: List<SportsEvent>, now: Long) {
        val current = _pinnedScores.value
        if (current.isEmpty()) return
        val byId = events.associateBy { it.id }
        pinFirstSeen = LiveTvSportsPins.firstSeen(current, byId, pinFirstSeen, now)
        val due = LiveTvSportsPins.dueToDrop(current, byId, pinFirstSeen, now)
        if (due.isNotEmpty()) {
            _pinnedScores.value = current - due.toSet()
            pinFirstSeen = pinFirstSeen - due.toSet()
        }
    }

    /** The viewer's tables, by league id. Loaded when a table is opened. */
    private val _standings = MutableStateFlow<Map<String, Standings>>(emptyMap())
    val standings: StateFlow<Map<String, Standings>> = _standings.asStateFlow()
    private val _standingsErrors = MutableStateFlow<Map<String, String>>(emptyMap())
    val standingsErrors: StateFlow<Map<String, String>> = _standingsErrors.asStateFlow()
    private val loadingStandings = mutableSetOf<String>()

    private var loadedProfileId: Int? = null
    private var job: Job? = null

    /** Reload the current profile before reading or writing its sports preferences. */
    internal fun ensureLoaded() {
        val profileId = ProfileRepository.activeProfileId
        if (loadedProfileId == profileId) return
        job?.cancel()
        job = null
        loadedProfileId = profileId
        _uiState.value = LiveTvSportsUiState()
        _pinnedScores.value = emptyList()
        pinFirstSeen = emptyMap()
        _settings.value = LiveTvSportsSettings.fromJson(LiveTvStorage.loadSportsSettingsBlob())
        _follows.value = LiveTvSportsFollows.fromJson(LiveTvStorage.loadSportsFollowsBlob())
    }

    fun updateSettings(transform: (LiveTvSportsSettings) -> LiveTvSportsSettings) {
        ensureLoaded()
        val before = _settings.value
        val updated = transform(before)
        if (updated == before) return
        _settings.value = updated
        LiveTvStorage.saveSportsSettingsBlob(updated.toJson())
        LiveTvReminderNotifications.sync()
        if (updated.region != before.region || updated.hiddenLeagues != before.hiddenLeagues) refresh()
    }

    fun updateFollows(transform: (LiveTvSportsFollows) -> LiveTvSportsFollows) {
        ensureLoaded()
        val before = _follows.value
        val updated = transform(before)
        _follows.value = updated
        LiveTvStorage.saveSportsFollowsBlob(updated.toJson())
        LiveTvReminderNotifications.sync(askPermission = updated.reminders.any { reminder -> before.reminders.none { it.eventId == reminder.eventId } })
    }

    fun markSetUp() = updateFollows { it.copy(setUp = true) }

    /** Which leagues are on the page: the ones this region shows and the viewer has not hidden. */
    fun activeLeagues(): List<League> {
        ensureLoaded()
        return LiveTvSportsCatalog.activeLeagues(_settings.value, _follows.value, deviceRegion())
    }

    /** The catalogue's leagues in the viewer's region order (for the follow picker). */
    fun orderedLeagues(): List<League> {
        ensureLoaded()
        return LiveTvSportsCatalog.ordered(_settings.value, deviceRegion())
    }

    fun followedLeagueIds(): Set<String> = LiveTvSportsCatalog.followedLeagueIds(_follows.value)

    fun toggleLeagueShown(league: League) {
        ensureLoaded()
        updateSettings { LiveTvSportsCatalog.toggleShown(league, it, deviceRegion()) }
    }

    fun toggleFollowedLeague(leagueId: String) {
        updateFollows { current ->
            if (leagueId in current.leagues) current.copy(leagues = current.leagues - leagueId)
            else current.copy(leagues = current.leagues + leagueId)
        }
    }

    fun toggleFollowedTeam(team: TeamInfo) {
        updateFollows { current ->
            val followed = current.followedTeam(team)
            if (followed != null) {
                current.copy(teams = current.teams.filterNot { it.key == followed.key })
            } else {
                current.copy(
                    teams = current.teams + FollowedTeam(
                        leagueId = team.leagueId,
                        teamId = team.id,
                        name = team.name,
                        abbr = team.abbr,
                        color = team.color,
                        logo = team.logo,
                    ),
                )
            }
        }
    }

    /**
     * Finds the channels showing every game, through the ported matching engine.
     *
     * The guide the matcher reads is the one the Live TV guide already holds, by channel id.
     * A game's result keeps the channel itself, so the page can open it and the player can
     * use its own headers.
     */
    suspend fun matchOffline(
        events: List<SportsEvent>,
        channels: List<LiveTvChannel>,
        guide: Map<String, List<LiveTvEpgProgram>>,
        now: Long,
    ): Map<String, List<LiveTvSportsMatcher.Match>> {
        ensureLoaded()
        if (events.isEmpty() || channels.isEmpty()) return emptyMap()
        val settings = _settings.value
        return withContext(Dispatchers.Default) {
            matchMutex.withLock {
                LiveTvSportsMatcher.match(
                    LiveTvSportsMatcher.Input(
                        events = events,
                        channels = channels,
                        guide = LiveTvSportsMatcher.Guide(guide),
                        settings = settings,
                        now = now,
                    ),
                ).matches
            }
        }
    }

    /** Refreshes when stale: every minute while something is live, otherwise every five minutes. */
    fun refreshIfStale() {
        ensureLoaded()
        val state = _uiState.value
        if (state.isLoading) return
        val now = Clock.System.now().toEpochMilliseconds()
        val maxAge = if (_pinnedScores.value.isNotEmpty() || state.events.any { it.state == LiveTvSportsState.Live }) 60_000L else 5 * 60_000L
        if (state.hasLoaded && now - state.updatedAtMillis < maxAge) return
        refresh()
    }

    /**
     * Fetches the scoreboards the page needs.
     *
     * The leagues are the catalogue's for the viewer's region, not a short list of the biggest
     * ones: a viewer in the UK wants the Championship and the cups, one in Australia the AFL.
     * A league whose feed answers from the disk cache is not fetched again, and a league whose
     * feed fails is reported rather than taking the whole page down.
     */
    fun refresh() {
        ensureLoaded()
        job?.cancel()
        _uiState.value = _uiState.value.copy(isLoading = true, errorMessage = null)
        job = scope.launch {
            val now = Clock.System.now()
            val range = espnDates(now.toEpochMilliseconds())
            val followed = followedLeagueIds() + _settings.value.hiddenLeagues.filter { it.startsWith('+') }.map { it.drop(1) }
            val pinnedIds = _pinnedScores.value.toSet()
            val pinnedLeagues = _uiState.value.detailedEvents.asSequence().filter { it.id in pinnedIds }.map { it.leagueId }.toSet()
            val leagues = selectSportsRefreshLeagues(
                (activeLeagues() + pinnedLeagues.mapNotNull { LiveTvSportsCatalog.league(it) }).distinctBy { it.id },
                followed + pinnedLeagues, DEFAULT_LEAGUES_PER_REFRESH,
            )
            val results = withContext(Dispatchers.Default) {
                leagues.chunked(MAX_CONCURRENT_LEAGUE_REQUESTS).flatMap { batch ->
                    batch.map { league ->
                        async {
                            try {
                                Result.success(fetchLeague(league, range))
                            } catch (error: CancellationException) {
                                throw error
                            } catch (error: Throwable) {
                                log.w { "ESPN ${league.id} failed: ${error.message}" }
                                InAppLogger.warn(SPORTS_LOG_TAG, "ESPN ${league.id} failed: ${error.message ?: error::class.simpleName}")
                                Result.failure(error)
                            }
                        }
                    }.awaitAll()
                }
            }
            val nowMillis = now.toEpochMilliseconds()
            val events = mergeSportsRefreshEvents(_uiState.value.detailedEvents, leagues.map { it.id }, results)
            val allFailed = results.isNotEmpty() && results.all { it.isFailure }
            val failures = results.mapIndexedNotNull { index, result ->
                result.exceptionOrNull()?.let { "${leagues[index].name}: ${it.message ?: it::class.simpleName}" }
            }
            val refreshProblem = if (failures.isNotEmpty()) {
                "Some competition feeds could not refresh; saved results may be outdated.\n" + failures.take(3).joinToString("\n")
            } else null
            _uiState.value = LiveTvSportsUiState(
                isLoading = false,
                hasLoaded = true,
                errorMessage = refreshProblem ?: if (allFailed) results.first().exceptionOrNull()?.message ?: "Network error" else null,
                events = events.mapNotNull { it.toLegacyEvent() }.sortedWith(liveTvSportsEventOrder),
                detailedEvents = events,
                updatedAtMillis = nowMillis,
            )
            prunePinnedScores(events, nowMillis)
            LiveTvReminderNotifications.sync()
        }
    }

    private suspend fun fetchLeague(league: League, dates: LiveTvSportsDates): List<SportsEvent> {
        val path = league.espnPath ?: return emptyList()
        val base = "https://site.api.espn.com/apis/site/v2/sports/$path/scoreboard"
        var lastError: Throwable? = null
        suspend fun attempt(url: String): List<SportsEvent>? = try {
            fetchScoreboard(league, url)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            lastError = error
            InAppLogger.warn(SPORTS_LOG_TAG, "ESPN ${league.id} ${error.message ?: error::class.simpleName} for $url")
            null
        }

        attempt("$base?dates=${dates.range}&limit=1000")?.takeIf { it.isNotEmpty() }?.let { return it }

        val perDay = mutableListOf<SportsEvent>()
        var anyDaySucceeded = false
        for (day in dates.days) {
            attempt("$base?dates=$day")?.let { events ->
                anyDaySucceeded = true
                events.forEach { ev -> perDay += ev }
            }
        }
        if (perDay.isNotEmpty()) return perDay

        attempt(base)?.let { return it }
        if (anyDaySucceeded) return emptyList()
        throw lastError ?: IllegalStateException("No scoreboard response")
    }

    private suspend fun fetchScoreboard(league: League, url: String): List<SportsEvent> {
        val text = feedCache.getOrLoadSuspending("scoreboard:$url", maxAgeMs = if (league.espnPath?.startsWith("soccer/") == true) 60_000L else 120_000L) {
            httpGetTextWithHeaders(url, headers)
        }
        val count = eventsArraySize(text)
        val parsed = LiveTvSportsFeeds.parseScoreboard(league, text, nowMs = Clock.System.now().toEpochMilliseconds())
        if (count > 0 && parsed.isEmpty()) error("0 of $count events readable")
        return parsed
    }

    /** How many events a scoreboard claims to carry, for telling an empty day from a parse failure. */
    private fun eventsArraySize(raw: String): Int =
        (json.parseToJsonElement(raw) as? JsonObject)?.let { root ->
            (root["events"] as? JsonArray)?.size
        } ?: 0

    internal suspend fun scoringPlays(event: SportsEvent): List<ScoringPlay> =
        eventSummary(event, 45_000L)?.let(LiveTvSportsFeeds::parseSummary).orEmpty()

    internal suspend fun highlights(event: SportsEvent): List<LiveTvSportsHighlight> =
        LiveTvSportsHighlights.load(event) { eventSummary(event, 6 * 60 * 60_000L) }

    private suspend fun eventSummary(event: SportsEvent, ttl: Long): JsonObject? {
        val path = LiveTvSportsCatalog.league(event.leagueId)?.espnPath ?: return null
        val id = event.espnId?.takeIf { value -> value.isNotEmpty() && value.all { it in '0'..'9' } } ?: return null
        val url = "https://site.api.espn.com/apis/site/v2/sports/$path/summary?event=$id"
        return withContext(Dispatchers.Default) {
            val key = if (ttl > 45_000L) "summary-final:$url" else "summary:$url"
            feedCache.getOrLoadSuspending(key, maxAgeMs = ttl) {
                json.parseToJsonElement(httpGetTextWithHeaders(url, headers)) as? JsonObject ?: error("Invalid sports summary")
            }
        }
    }

    /** Teams for the picker, including countries from related national competitions. */
    suspend fun teams(league: League): List<TeamInfo> {
        suspend fun oneLeague(candidate: League): List<TeamInfo> {
            val path = candidate.espnPath ?: return emptyList()
            val url = "https://site.api.espn.com/apis/site/v2/sports/$path/teams?limit=1000"
            val raw = feedCache.getOrLoadSuspending("teams:$url", maxAgeMs = 7 * 24 * 60 * 60_000L) {
                httpGetTextWithHeaders(url, headers)
            }
            return LiveTvSportsFeeds.parseTeams(candidate, raw)
        }
        if (!league.national) return oneLeague(league).sortedBy { (it.location ?: it.fullName).lowercase() }
        val countries = linkedMapOf<String, TeamInfo>()
        for (candidate in LiveTvSportsCatalog.leagues.filter { it.national && it.nationalGroup == league.nationalGroup }) {
            val found = try { oneLeague(candidate) } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) { emptyList() }
            found.forEach { team -> countries.getOrPut(team.id) { team.copy(leagueId = league.id) } }
        }
        return countries.values.sortedBy { it.fullName.lowercase() }
    }

    /** Loads a league's table, keeping an actionable error instead of a permanent spinner. */
    fun loadStandings(leagueId: String) {
        if (_standings.value.containsKey(leagueId) || leagueId in loadingStandings) return
        val league = LiveTvSportsCatalog.league(leagueId)
        val url = league?.let { Standings.espnUrl(it) }
        if (league == null || url == null) {
            _standingsErrors.value = _standingsErrors.value + (leagueId to "Standings are unavailable for this league.")
            return
        }
        _standingsErrors.value = _standingsErrors.value - leagueId
        loadingStandings.add(leagueId)
        scope.launch {
            try {
                val parsed = withContext(Dispatchers.Default) {
                    val raw = feedCache.getOrLoadSuspending("standings:$url", maxAgeMs = 10 * 60_000L) {
                        httpGetTextWithHeaders(url, headers)
                    }
                    LiveTvSportsStandingsParse.parseEspn(league, raw, Clock.System.now().toEpochMilliseconds())
                }
                if (parsed == null) {
                    _standingsErrors.value = _standingsErrors.value + (leagueId to "The standings could not be read.")
                } else {
                    _standings.value = _standings.value + (leagueId to parsed)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                log.w { "Standings for $leagueId failed: ${error.message}" }
                _standingsErrors.value = _standingsErrors.value + (leagueId to "Could not load standings. Check your connection and try again.")
            } finally {
                loadingStandings.remove(leagueId)
            }
        }
    }

}

/** Default suggestions are limited, but every explicitly followed league is refreshed. */
private const val DEFAULT_LEAGUES_PER_REFRESH = 24
private const val MAX_CONCURRENT_LEAGUE_REQUESTS = 8

private const val HOUR_MILLIS = 60L * 60L * 1000L

/** Days of games ahead the page's day strip covers, as the reference's `DAYS_AHEAD`. */
private const val DAYS_AHEAD = 7
private const val SPORTS_LOG_TAG = "LiveTvSports"

internal val liveTvSportsEventOrder = Comparator<LiveTvSportsEvent> { a, b ->
    val rank = { event: LiveTvSportsEvent ->
        when (event.state) {
            LiveTvSportsState.Live -> 0
            LiveTvSportsState.Upcoming -> 1
            LiveTvSportsState.Finished -> 2
        }
    }
    val byRank = rank(a).compareTo(rank(b))
    when {
        byRank != 0 -> byRank
        a.state == LiveTvSportsState.Finished -> b.startMillis.compareTo(a.startMillis)
        else -> a.startMillis.compareTo(b.startMillis)
    }
}

internal class LiveTvSportsDates(val range: String, val days: List<String>)

/**
 * ESPN scoreboards are keyed by US Eastern calendar days. Cover the full day strip,
 * including yesterday and the following six days, and account for daylight saving time.
 */
private fun espnDates(nowMillis: Long): LiveTvSportsDates {
    val eastern = TimeZone.of("America/New_York")
    fun ymd(millis: Long): String {
        val date = Instant.fromEpochMilliseconds(millis).toLocalDateTime(eastern).date
        return "${date.year}${date.monthNumber.toString().padStart(2, '0')}${date.dayOfMonth.toString().padStart(2, '0')}"
    }
    val days = (-1..6).map { offset -> ymd(nowMillis + offset * 24 * HOUR_MILLIS) }
    return LiveTvSportsDates(range = "${days.first()}-${days.last()}", days = days)
}

// ---------------------------------------------------------------------------------------------
// Channel matching
// ---------------------------------------------------------------------------------------------

private val channelNoiseTokens = setOf(
    "hd", "fhd", "uhd", "sd", "4k", "8k", "hevc", "h265", "h264", "1080p", "720p", "50fps", "60fps",
    "raw", "vip", "backup", "live", "tv",
)

internal fun normalizeSportsName(value: String): String =
    value.lowercase()
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .split(' ')
        .filter { it.isNotBlank() && it !in channelNoiseTokens }
        .joinToString(" ")

/**
 * Finds playlist channels that probably carry [event]: channels named after both teams (event
 * channels many providers create per match) rank first, then channels whose name matches one of
 * ESPN's broadcaster names as a whole-word sequence.
 */
internal fun matchSportsChannels(
    event: LiveTvSportsEvent,
    channels: List<Pair<LiveTvChannel, String>>,
    limit: Int = 8,
): List<LiveTvChannel> {
    val teamKeys = event.competitors
        .map { normalizeSportsName(it.shortName).ifBlank { normalizeSportsName(it.name) } }
        .filter { it.length >= 3 }
    val broadcastKeys = event.broadcasts.map(::normalizeSportsName).filter { it.length >= 3 }
    if (teamKeys.size < 2 && broadcastKeys.isEmpty()) return emptyList()
    return channels.asSequence()
        .mapNotNull { (channel, normalized) ->
            val padded = " $normalized "
            val score = when {
                teamKeys.size >= 2 && teamKeys.all { padded.contains(" $it ") } -> 3
                broadcastKeys.any { it == normalized } -> 2
                broadcastKeys.any { padded.contains(" $it ") } -> 1
                else -> 0
            }
            if (score > 0) channel to score else null
        }
        .sortedWith(compareByDescending<Pair<LiveTvChannel, Int>> { it.second }.thenBy { it.first.name.length })
        .take(limit)
        .map { it.first }
        .toList()
}

// ---------------------------------------------------------------------------------------------
// The bridge to the ported model
// ---------------------------------------------------------------------------------------------

/**
 * The card model bridged to the ported [SportsEvent], so one matching engine serves both.
 *
 * The repository's list is the flat card model the Sports section draws; the matcher works on the
 * ported `SportsEvent` (teams as [com.nuvio.app.features.livetv.sports.Side]s, the game's own
 * state and abbr). The bridge keeps the engine's answer keyed by the card's id.
 */
internal fun SportsEvent.toLegacyEvent(): LiveTvSportsEvent? {
    val catalog = LiveTvSportsCatalog.league(leagueId) ?: return null
    return LiveTvSportsEvent(
        id = id,
        league = LiveTvSportsLeague(catalog.id, catalog.name, catalog.espnPath ?: catalog.id),
        name = title,
        startMillis = startMs,
        state = when (state) {
            GameState.LIVE -> LiveTvSportsState.Live
            GameState.POST -> LiveTvSportsState.Finished
            GameState.PRE, GameState.OFF -> LiveTvSportsState.Upcoming
        },
        statusDetail = status.orEmpty(),
        competitors = sides.map { side ->
            LiveTvSportsCompetitor(
                name = side.team.name, shortName = side.team.abbr, logoUrl = side.team.logo,
                score = side.score, isHome = side.home, isWinner = side.winner,
            )
        },
        broadcasts = broadcasts,
    )
}

internal fun LiveTvSportsEvent.toSportsEvent(): SportsEvent? {
    val catalogLeague = LiveTvSportsCatalog.league(league.path)
        ?: LiveTvSportsCatalog.league(league.id)
        ?: return null
    val sides = competitors.mapIndexed { index, competitor ->
        val team = TeamInfo(
            leagueId = catalogLeague.id,
            id = competitor.shortName.ifBlank { competitor.name }.take(12) + "-" + index,
            name = competitor.name,
            fullName = competitor.name,
            abbr = competitor.shortName,
            logo = competitor.logoUrl,
        )
        Side(
            team = team,
            score = competitor.score,
            winner = competitor.isWinner,
            home = competitor.isHome,
        )
    }
    val home = sides.firstOrNull { it.home } ?: sides.lastOrNull()
    val away = sides.firstOrNull { !it.home && it !== home }
    return SportsEvent(
        id = id,
        leagueId = catalogLeague.id,
        startMs = startMillis,
        state = when (state) {
            LiveTvSportsState.Live -> GameState.LIVE
            LiveTvSportsState.Finished -> GameState.POST
            LiveTvSportsState.Upcoming -> GameState.PRE
        },
        title = name,
        status = statusDetail.takeIf(String::isNotBlank),
        away = away,
        home = home,
        broadcasts = broadcasts,
    )
}

// ---------------------------------------------------------------------------------------------
// UI
// ---------------------------------------------------------------------------------------------

@Composable
internal fun LiveTvSportsControls(
    allLabel: String,
    liveLabel: String,
    leagues: List<LiveTvSportsLeague>,
    hasLive: Boolean,
    selectedFilter: String,
    counts: Map<String, Int>,
    onFilterSelected: (String) -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8),
        ) {
            LiveTvPanelFilterChip(
                label = allLabel,
                selected = selectedFilter == LIVE_TV_SPORTS_FILTER_ALL,
                onClick = { onFilterSelected(LIVE_TV_SPORTS_FILTER_ALL) },
                count = counts[LIVE_TV_SPORTS_FILTER_ALL],
            )
            if (hasLive) {
                LiveTvPanelFilterChip(
                    label = liveLabel,
                    selected = selectedFilter == LIVE_TV_SPORTS_FILTER_LIVE,
                    onClick = { onFilterSelected(LIVE_TV_SPORTS_FILTER_LIVE) },
                    count = counts[LIVE_TV_SPORTS_FILTER_LIVE],
                )
            }
            leagues.forEach { league ->
                LiveTvPanelFilterChip(
                    label = league.label,
                    selected = selectedFilter == league.id,
                    onClick = { onFilterSelected(league.id) },
                    count = counts[league.id],
                )
            }
        }
    }
}

internal const val LIVE_TV_SPORTS_FILTER_ALL = "all"
internal const val LIVE_TV_SPORTS_FILTER_LIVE = "live"

internal fun LazyListScope.liveTvSportsList(
    events: List<LiveTvSportsEvent>,
    matchedChannels: Map<String, List<LiveTvSportsMatcher.Match>>,
    matchedAddonEvents: Map<String, List<LiveTvSportsAddonEvent>>,
    nowMillis: Long,
    onChannelClick: (LiveTvChannel) -> Unit,
    onAddonEventClick: (LiveTvSportsAddonEvent) -> Unit,
    onOpenEvent: ((SportsEvent) -> Unit)? = null,
    hideScores: Boolean = false,
) {
    items(events, key = { "sports:${it.league.id}:${it.id}" }) { event ->
        // The card is the ported card model; the matching engine works on the ported
        // [SportsEvent], so the two are bridged by id when a game's page is opened.
        LiveTvSportsEventCard(
            event = event,
            matches = matchedChannels[event.id].orEmpty(),
            addonEvents = matchedAddonEvents["${event.league.id}:${event.id}"].orEmpty(),
            nowMillis = nowMillis,
            hideScores = hideScores,
            onChannelClick = onChannelClick,
            onAddonEventClick = onAddonEventClick,
            onOpen = onOpenEvent?.let { open -> { event.toSportsEvent()?.let(open) } },
        )
    }
}

@Composable
private fun LiveTvSportsEventCard(
    event: LiveTvSportsEvent,
    matches: List<LiveTvSportsMatcher.Match>,
    addonEvents: List<LiveTvSportsAddonEvent>,
    nowMillis: Long,
    onChannelClick: (LiveTvChannel) -> Unit,
    onAddonEventClick: (LiveTvSportsAddonEvent) -> Unit,
    onOpen: (() -> Unit)? = null,
    hideScores: Boolean = false,
) {
    val tokens = MaterialTheme.nuvio
    val lead = matches.firstOrNull()?.channel
    Surface(
        modifier = Modifier.fillMaxWidth(),
        onClick = {
            matches.firstOrNull()?.let { onChannelClick(it.channel) }
                ?: addonEvents.firstOrNull()?.let(onAddonEventClick)
                ?: onOpen?.invoke()
        },
        enabled = matches.isNotEmpty() || addonEvents.isNotEmpty() || onOpen != null,
        color = tokens.colors.surface,
        shape = tokens.shapes.compactCard,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = LiveTvSportsCatalog.league(event.league.id)?.name ?: event.league.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.colors.textMuted,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                LiveTvSportsStatus(event = event, nowMillis = nowMillis, hideScores = hideScores)
            }
            if (event.competitors.size >= 2) {
                event.competitors.forEach { competitor ->
                    LiveTvSportsCompetitorRow(
                        competitor = competitor,
                        showScore = !hideScores && event.state != LiveTvSportsState.Upcoming,
                        dimmed = !hideScores && event.state == LiveTvSportsState.Finished &&
                            event.competitors.any { it.isWinner } && !competitor.isWinner,
                    )
                }
            } else {
                Text(
                    text = event.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = tokens.colors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (event.broadcasts.isNotEmpty()) {
                Text(
                    text = stringResource(Res.string.live_tv_sports_broadcast, event.broadcasts.joinToString(", ")),
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (matches.isNotEmpty() || addonEvents.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8),
                ) {
                    addonEvents.forEach { addonEvent ->
                        LiveTvSportsAddonChip(addonEvent = addonEvent, onClick = { onAddonEventClick(addonEvent) })
                    }
                    matches.forEach { match ->
                        LiveTvSportsChannelChip(channel = match.channel, onClick = { onChannelClick(match.channel) })
                    }
                }
            } else if (event.state != LiveTvSportsState.Finished) {
                Text(
                    text = stringResource(Res.string.live_tv_sports_no_channels),
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.textMuted.copy(alpha = 0.7f),
                )
            }
            if (lead != null && event.state == LiveTvSportsState.Live && matches.firstOrNull()?.program != null) {
                Text(
                    text = matches.first().program?.title.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun LiveTvSportsStatus(event: LiveTvSportsEvent, nowMillis: Long, hideScores: Boolean) {
    val tokens = MaterialTheme.nuvio
    when (event.state) {
        LiveTvSportsState.Live -> Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = stringResource(Res.string.live_tv_sports_live_badge),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0xFFE53935))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
            if (!hideScores && event.statusDetail.isNotBlank()) {
                Text(
                    text = event.statusDetail,
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.colors.textSecondary,
                    maxLines = 1,
                )
            }
        }

        LiveTvSportsState.Upcoming -> Text(
            text = formatSportsStart(event.startMillis, nowMillis),
            style = MaterialTheme.typography.labelMedium,
            color = tokens.colors.accent,
            fontWeight = FontWeight.SemiBold,
        )

        LiveTvSportsState.Finished -> Text(
            text = if (hideScores) formatSportsStart(event.startMillis, nowMillis)
                else event.statusDetail.ifBlank { formatSportsStart(event.startMillis, nowMillis) },
            style = MaterialTheme.typography.labelMedium,
            color = tokens.colors.textMuted,
        )
    }
}

private fun formatSportsStart(startMillis: Long, nowMillis: Long): String {
    val zone = TimeZone.currentSystemDefault()
    val start = Instant.fromEpochMilliseconds(startMillis).toLocalDateTime(zone)
    val today = Instant.fromEpochMilliseconds(nowMillis).toLocalDateTime(zone).date
    val time = formatLiveTvEpgTime(startMillis)
    return if (start.date == today) {
        time
    } else {
        "${start.dayOfMonth.toString().padStart(2, '0')}/${start.monthNumber.toString().padStart(2, '0')} $time"
    }
}

@Composable
private fun LiveTvSportsCompetitorRow(
    competitor: LiveTvSportsCompetitor,
    showScore: Boolean,
    dimmed: Boolean,
) {
    val tokens = MaterialTheme.nuvio
    val textColor = if (dimmed) tokens.colors.textMuted else tokens.colors.textPrimary
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier.size(26.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (!competitor.logoUrl.isNullOrBlank()) {
                AsyncImage(
                    model = competitor.logoUrl,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit,
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.SportsSoccer,
                    contentDescription = null,
                    tint = tokens.colors.textMuted,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Text(
            text = competitor.name,
            style = MaterialTheme.typography.titleSmall,
            color = textColor,
            fontWeight = if (competitor.isWinner) FontWeight.Bold else FontWeight.Medium,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (showScore && !competitor.score.isNullOrBlank()) {
            Text(
                text = competitor.score,
                style = MaterialTheme.typography.titleMedium,
                color = textColor,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun LiveTvSportsChannelChip(
    channel: LiveTvChannel,
    onClick: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier
            .clip(tokens.shapes.chip)
            .background(tokens.colors.overlaySelected)
            .clickable(onClick = onClick)
            .padding(start = 6.dp, end = 12.dp, top = 5.dp, bottom = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(tokens.colors.surfaceCard),
            contentAlignment = Alignment.Center,
        ) {
            if (!channel.logoUrl.isNullOrBlank()) {
                AsyncImage(
                    model = channel.logoUrl,
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(2.dp),
                    contentScale = ContentScale.Fit,
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = tokens.colors.accent,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
        Text(
            text = channel.name,
            style = MaterialTheme.typography.labelLarge,
            color = tokens.colors.accent,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun LiveTvSportsAddonChip(
    addonEvent: LiveTvSportsAddonEvent,
    onClick: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier
            .clip(tokens.shapes.chip)
            .background(tokens.colors.accent.copy(alpha = 0.18f))
            .clickable(onClick = onClick)
            .padding(start = 8.dp, end = 12.dp, top = 5.dp, bottom = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.PlayArrow,
            contentDescription = null,
            tint = tokens.colors.accent,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = addonEvent.addonName,
            style = MaterialTheme.typography.labelLarge,
            color = tokens.colors.accent,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}
