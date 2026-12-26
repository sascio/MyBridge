package com.nuvio.app.features.livetv.sports

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.withContext

/** How many channels a picker shows before it stops looking. */
const val LIVE_TV_CHANNEL_PICKER_LIMIT = 80

/**
 * Searching for a team to follow, ported from the reference `TeamPickerSearch`.
 *
 * The shape matters as much as the matching. Teams are looked up league by league in the
 * catalogue's order — which is a priority order, most-followed first — in batches of eight, and
 * each batch is published as soon as it is ready. A viewer typing "ars" sees Arsenal from the
 * Premier League before the back half of the world's leagues have been asked.
 *
 * A club that appears in several competitions (Arsenal in the Premier League and the Champions
 * League) keeps its first, highest-priority league, so the picker shows one Arsenal rather than
 * four.
 */
fun teamPickerSearchResults(
    leagues: List<League>,
    normalizedQuery: String,
    teamsFor: suspend (League) -> List<TeamInfo>,
): Flow<List<TeamInfo>> = flow {
    if (normalizedQuery.length < 2 || leagues.isEmpty()) {
        emit(emptyList())
        return@flow
    }
    val context = currentCoroutineContext()
    val all = ArrayList<TeamInfo>()
    for (batch in leagues.chunked(8)) {
        context.ensureActive()
        val found = coroutineScope {
            batch.map { league ->
                async {
                    // One league failing (a feed down, a network blip) must not lose the others;
                    // a cancellation must still propagate, or the flow would never stop.
                    val teams = runCatching { teamsFor(league) }.getOrElse { error ->
                        if (error is CancellationException) throw error
                        emptyList()
                    }
                    val taskContext = currentCoroutineContext()
                    teams.filterIndexed { position, team ->
                        if (position % 64 == 0) taskContext.ensureActive()
                        listOfNotNull(team.fullName, team.name, team.location, team.abbr)
                            .any { LiveTvSportsCatalog.norm(it).contains(normalizedQuery) }
                    }
                }
            }.awaitAll()
        }
        found.forEach { all += it }
        // A club in several competitions keeps its first (highest-priority) league.
        val seen = HashSet<String>()
        val distinct = ArrayList<TeamInfo>()
        for ((position, team) in all.withIndex()) {
            if (position % 64 == 0) context.ensureActive()
            if (seen.add(LiveTvSportsCatalog.teamFamily(team.leagueId) + "|" + team.id)) distinct += team
        }
        emit(distinct)
    }
}.flowOn(Dispatchers.Default).buffer(0)

/**
 * Tag results with the input that produced them, so a new query immediately hides old rows.
 *
 * Without this a search for "ars" whose results arrive after the viewer has typed "chelsea" puts
 * Arsenal in the list under the wrong query — which reads as the search being broken.
 */
data class LiveTvChannelPickerSearchResult<T>(val query: String, val channels: List<T>) {
    fun forQuery(currentQuery: String): List<T> = if (query == currentQuery) channels else emptyList()
}

/**
 * One index per open picker, ported from the reference `ChannelPickerSearch`.
 *
 * The index is built once and the normalised names are kept, so each keystroke is a scan rather
 * than a re-normalisation of every channel. Results stop at eighty: a picker is for choosing one,
 * and eighty is more than a viewer will scroll.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun <T> channelPickerSearchResults(
    channels: List<T>,
    queries: Flow<String>,
    nameOf: (T) -> String,
): Flow<LiveTvChannelPickerSearchResult<T>> = flow {
    val index = withContext(Dispatchers.Default) {
        val context = currentCoroutineContext()
        val entries = ArrayList<Pair<T, String>>(channels.size)
        for ((position, channel) in channels.withIndex()) {
            if (position % 64 == 0) context.ensureActive()
            entries += channel to LiveTvSportsCatalog.norm(nameOf(channel))
        }
        entries
    }
    emitAll(queries.mapLatest { query ->
        withContext(Dispatchers.Default) {
            val context = currentCoroutineContext()
            val normalized = LiveTvSportsCatalog.norm(query).trim()
            val matches = ArrayList<T>()
            // A single letter matches almost everything, so two is the minimum.
            if (normalized.length >= 2) {
                for ((position, entry) in index.withIndex()) {
                    if (position % 64 == 0) context.ensureActive()
                    if (entry.second.contains(normalized)) {
                        matches += entry.first
                        if (matches.size == LIVE_TV_CHANNEL_PICKER_LIMIT) break
                    }
                }
            }
            LiveTvChannelPickerSearchResult(query, matches)
        }
    })
}
