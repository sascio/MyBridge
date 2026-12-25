package com.nuvio.app.features.livetv.sports

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.produceState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.features.livetv.LiveTvChannel
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.livetv.filter.applyChannelDisplayOverrides
import com.nuvio.app.features.livetv.LiveTvParentalAndRemindersRepository
import com.nuvio.app.features.livetv.LiveTvParentalGate
import com.nuvio.app.features.livetv.liveTvGroupIsLocked
import com.nuvio.app.features.livetv.LiveTvEpgProgram
import com.nuvio.app.features.livetv.LiveTvRepository
import com.nuvio.app.features.livetv.LiveTvSportsRepository
import com.nuvio.app.features.livetv.LiveTvSportsAddonRepository
import com.nuvio.app.features.livetv.LiveTvSportsAddonEvent
import com.nuvio.app.features.livetv.matchSportsAddonEvents
import com.nuvio.app.features.livetv.toPreview
import com.nuvio.app.features.home.MetaPreview
import nuvio.composeapp.generated.resources.live_tv_settings_section_sports_sources
import com.nuvio.app.features.livetv.visibilityRules
import com.nuvio.app.features.livetv.filter.liveTvChannelVisibility
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_close
import nuvio.composeapp.generated.resources.live_tv_search_placeholder
import nuvio.composeapp.generated.resources.live_tv_sports_highlights
import nuvio.composeapp.generated.resources.live_tv_sports_highlights_empty
import nuvio.composeapp.generated.resources.live_tv_sports_highlights_error
import nuvio.composeapp.generated.resources.live_tv_sports_highlights_play_error
import nuvio.composeapp.generated.resources.live_tv_sports_highlight_condensed
import nuvio.composeapp.generated.resources.live_tv_sports_highlight_recap
import nuvio.composeapp.generated.resources.live_tv_sports_highlight_play
import nuvio.composeapp.generated.resources.live_tv_sports_pin_score
import nuvio.composeapp.generated.resources.live_tv_sports_unpin_score
import nuvio.composeapp.generated.resources.live_tv_sports_pinned_scores
import nuvio.composeapp.generated.resources.live_tv_sports_region
import nuvio.composeapp.generated.resources.live_tv_sports_device_region
import nuvio.composeapp.generated.resources.live_tv_sports_competitions
import nuvio.composeapp.generated.resources.live_tv_sports_choose_channel
import nuvio.composeapp.generated.resources.live_tv_sports_match_actions
import nuvio.composeapp.generated.resources.live_tv_sports_wrong_channel
import nuvio.composeapp.generated.resources.live_tv_sports_restore_matches
import nuvio.composeapp.generated.resources.live_tv_sports_score_in_player
import nuvio.composeapp.generated.resources.live_tv_sports_score_delay
import nuvio.composeapp.generated.resources.live_tv_sports_scoring_plays
import nuvio.composeapp.generated.resources.live_tv_sports_scoring_plays_empty
import nuvio.composeapp.generated.resources.live_tv_sports_scoring_plays_error
import nuvio.composeapp.generated.resources.action_retry
import nuvio.composeapp.generated.resources.live_tv_section_sports
import nuvio.composeapp.generated.resources.live_tv_sports_settings
import nuvio.composeapp.generated.resources.live_tv_sports_reminder_remove
import nuvio.composeapp.generated.resources.live_tv_sports_reminder_add
import nuvio.composeapp.generated.resources.live_tv_sports_remind_followed
import nuvio.composeapp.generated.resources.live_tv_sports_auto_switch
import nuvio.composeapp.generated.resources.live_tv_sports_reminder_lead
import nuvio.composeapp.generated.resources.live_tv_sports_hide_scores
import nuvio.composeapp.generated.resources.live_tv_sports_only_my_channels
import nuvio.composeapp.generated.resources.live_tv_sports_best_channel_first
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.flow.collect
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.TimeZone

/**
 * The Sports page: My Sports, All Events, a game's own page and a league's table.
 *
 * The reference's `SportsScreen` is the hub of the Sports section. What is drawn here is the same
 * page for a phone and a tablet: the chip row, the day strip, the day's games in their sections
 * (on all week, live now, upcoming, finished), My Teams' rows, a game's page with its channels,
 * and a league's table.
 *
 * It reads the ported model and the ported rules, not a second set:
 *
 *  * the day's games and sections: [LiveTvSportsPageLists.build]
 *  * the channel showing a game: [LiveTvSportsMatcher] (guide, channel name, network, your picks)
 *  * My Teams' rows: [LiveTvSportsRows.build]
 *  * the table: [LiveTvSportsStandingsParse]
 *  * what the viewer follows: [LiveTvSportsRepository]'s follows and settings, stored per profile
 *
 * Every control does something: a chip filters, a day selects, a card opens the game, a channel
 * plays through the host's Live TV player, a star follows or unfollows, Table opens the table.
 */
@Composable
fun LiveTvSportsScreen(
    /** Opens a channel in the Live TV player. */
    onWatchChannel: (LiveTvChannel) -> Unit,
    onBack: () -> Unit,
    onAddToMultiview: ((LiveTvChannel) -> Unit)? = null,
    /** The guide's programmes by channel key, for the matcher. */
    guidePrograms: Map<String, List<LiveTvEpgProgram>> = emptyMap(),
    /** Opens the multiview grid, when the host has one. */
    onOpenMultiview: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    onWatchHighlight: ((LiveTvSportsHighlight, String) -> Unit)? = null,
    onSportsEventClick: ((MetaPreview) -> Unit)? = null,
) {
    val sportsState by LiveTvSportsRepository.uiState.collectAsStateWithLifecycle()
    val addonState by LiveTvSportsAddonRepository.uiState.collectAsStateWithLifecycle()
    val liveState by LiveTvRepository.uiState.collectAsStateWithLifecycle()
    val settings by LiveTvSportsRepository.settings.collectAsStateWithLifecycle()
    val follows by LiveTvSportsRepository.follows.collectAsStateWithLifecycle()
    val standings by LiveTvSportsRepository.standings.collectAsStateWithLifecycle()
    val standingsErrors by LiveTvSportsRepository.standingsErrors.collectAsStateWithLifecycle()
    val now = rememberSportsNow()

    var day by rememberSaveable { mutableStateOf(0) }
    var chip by rememberSaveable { mutableStateOf<String?>(null) }
    var openEventId by rememberSaveable { mutableStateOf<String?>(null) }
    val eventRevision by LiveTvSportsLaunch.eventRevision.collectAsStateWithLifecycle()
    var tableLeagueId by rememberSaveable { mutableStateOf<String?>(null) }
    var pickerOpen by rememberSaveable { mutableStateOf(false) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(eventRevision) {
        LiveTvSportsLaunch.takeOpenEvent()?.let { eventId ->
            openEventId = eventId
            tableLeagueId = null
            pickerOpen = false
            settingsOpen = false
        }
    }

    val owner = ProfileRepository.activeProfileId
    val rawEvents = sportsState.detailedEvents
    val scoreDelay = remember(owner) { LiveTvSportsScoreDelay() }
    val events by produceState(rawEvents, rawEvents, settings.scoreDelaySeconds, scoreDelay) {
        do {
            val nowMillis = Clock.System.now().toEpochMilliseconds()
            value = scoreDelay.apply(rawEvents, settings.scoreDelaySeconds.coerceIn(0, 300) * 1000L, nowMillis)
            val due = scoreDelay.nextChangeAt.value ?: break
            kotlinx.coroutines.delay((due - nowMillis).coerceAtLeast(1))
        } while (true)
    }
    val channels = remember(liveState.channels, liveState.visibilityRules()) {
        liveTvChannelVisibility(liveState.channels, liveState.visibilityRules()).visible
    }
    LaunchedEffect(Unit) {
        while (true) {
            LiveTvSportsRepository.refreshIfStale()
            LiveTvSportsAddonRepository.refreshIfStale()
            kotlinx.coroutines.delay(30_000L)
        }
    }
    PlatformBackHandler(enabled = settingsOpen || pickerOpen || tableLeagueId != null || openEventId != null) {
        when {
            settingsOpen -> settingsOpen = false
            pickerOpen -> { pickerOpen = false; LiveTvSportsRepository.markSetUp(); LiveTvSportsRepository.refresh() }
            tableLeagueId != null -> tableLeagueId = null
            else -> openEventId = null
        }
    }
    var matches by remember { mutableStateOf<Map<String, List<LiveTvSportsMatcher.Match>>>(emptyMap()) }
    val minute = now / 60_000L
    LaunchedEffect(rawEvents, channels, guidePrograms, settings, minute) {
        matches = LiveTvSportsRepository.matchOffline(
            events = rawEvents,
            channels = channels,
            guide = guidePrograms,
            now = now,
        )
    }

    if (settingsOpen) {
        SportsSettingsPage(
            settings = settings,
            onUpdate = LiveTvSportsRepository::updateSettings,
            onBack = { settingsOpen = false },
        )
        return
    }

    if (pickerOpen) {
        SportsTeamsPicker(
            settings = settings,
            follows = follows,
            events = events,
            onToggleLeague = { league -> LiveTvSportsRepository.toggleFollowedLeague(league.id) },
            onToggleTeam = { team -> LiveTvSportsRepository.toggleFollowedTeam(team) },
            onDismiss = {
                pickerOpen = false
                LiveTvSportsRepository.markSetUp()
                LiveTvSportsRepository.refresh()
            },
        )
        return
    }

    val tableId = tableLeagueId
    if (tableId != null) {
        SportsTablePage(
            leagueId = tableId,
            standings = standings[tableId],
            error = standingsErrors[tableId],
            onRetry = { LiveTvSportsRepository.loadStandings(tableId) },
            onBack = { tableLeagueId = null },
        )
        return
    }

    val opened = openEventId?.let { id -> events.firstOrNull { it.id == id } }
    if (opened != null) {
        var channelPickerOpen by remember(opened.id, owner) { mutableStateOf(false) }
        val parental by LiveTvParentalAndRemindersRepository.parentalSettings.collectAsStateWithLifecycle()
        val unlocked by LiveTvParentalGate.unlockedGroups.collectAsStateWithLifecycle()
        val pickable = remember(channels, parental, unlocked, liveState.displayOverrides, liveState.nameCleaning) {
            applyChannelDisplayOverrides(channels.filterNot { liveTvGroupIsLocked(it.group, parental, unlocked) },
                liveState.displayOverrides, liveState.nameCleaning)
        }
        if (channelPickerOpen) {
            LiveTvSportsChannelPicker(opened, pickable, settings,
                onChoose = { pick, id ->
                    if (ProfileRepository.activeProfileId == owner && (id == null || pickable.any { it.id == id })) {
                        LiveTvSportsRepository.updateSettings { it.withChannelPick(opened, pick, id) }
                    }
                    channelPickerOpen = false
                }, onDismiss = { channelPickerOpen = false },
            )
        }
        SportsEventPage(
            event = opened,
            matches = matches[opened.id].orEmpty(),
            addonMatches = remember(opened, addonState.events) { matchSportsAddonEvents(opened, addonState.events) },
            onAddonEventClick = onSportsEventClick?.let { open -> { item: LiveTvSportsAddonEvent -> open(item.toPreview()) } },
            follows = follows,
            settings = settings,
            onBack = { openEventId = null },
            onWatch = { match -> onWatchChannel(match.channel) },
            onAddToMultiview = onAddToMultiview?.let { add -> { match: LiveTvSportsMatcher.Match -> add(match.channel) } },
            onOpenTable = { tableLeagueId = opened.leagueId },
            onToggleFollowTeam = { team -> LiveTvSportsRepository.toggleFollowedTeam(team) },
            onChooseChannel = { channelPickerOpen = true },
            onWatchHighlight = onWatchHighlight,
            onRejectChannel = { id ->
                if (ProfileRepository.activeProfileId == owner) LiveTvSportsRepository.updateSettings { it.blockGameChannel(opened.id, id) }
            },
            onRestoreMatches = {
                if (ProfileRepository.activeProfileId == owner) LiveTvSportsRepository.updateSettings { settings ->
                    settings.copy(blocked = settings.blocked.filterNot { it.startsWith("${opened.id}|") }.toSet())
                }
            },
            onToggleReminder = {
                LiveTvSportsRepository.updateFollows { current ->
                    val existing = current.reminders.any { it.eventId == opened.id }
                    current.copy(reminders = if (existing) current.reminders.filterNot { it.eventId == opened.id }
                    else current.reminders + SportsReminderJson(opened.id, opened.title, opened.startMs))
                }
            },
        )
        return
    }

    SportsHub(
        events = events,
        matches = matches,
        follows = follows,
        settings = settings,
        loading = sportsState.isLoading && events.isEmpty(),
        problem = sportsState.errorMessage,
        hasChannels = channels.isNotEmpty(),
        day = day,
        onDay = { day = it },
        chip = chip,
        onChip = { chip = it },
        now = now,
        modifier = modifier,
        onBack = onBack,
        onOpenEvent = { openEventId = it.id },
        onOpenTable = { tableLeagueId = it },
        onOpenPicker = { pickerOpen = true },
        onOpenSettings = { settingsOpen = true },
        onOpenMultiview = onOpenMultiview,
        onWatch = { onWatchChannel(it.channel) },
    )
}

/** The hub: the chip row, the day strip and the day's games (or My Teams' rows). */
@Composable
private fun SportsHub(
    events: List<SportsEvent>,
    matches: Map<String, List<LiveTvSportsMatcher.Match>>,
    follows: LiveTvSportsFollows,
    settings: LiveTvSportsSettings,
    loading: Boolean,
    problem: String?,
    hasChannels: Boolean,
    day: Int,
    onDay: (Int) -> Unit,
    chip: String?,
    onChip: (String) -> Unit,
    now: Long,
    modifier: Modifier = Modifier,
    onBack: () -> Unit,
    onOpenEvent: (SportsEvent) -> Unit,
    onOpenTable: (String) -> Unit,
    onOpenPicker: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenMultiview: (() -> Unit)?,
    onWatch: (LiveTvSportsMatcher.Match) -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val followedSports = remember(follows, settings) {
        LiveTvSportsRows.followedSports(follows, LiveTvSportsCatalog.sportsOrder(settings, LiveTvSportsRepository.deviceRegion()))
    }
    val effectiveChip = chip ?: if (follows.isEmpty) CHIP_ALL else CHIP_MINE
    val rowsSport: Sport? = effectiveChip.takeIf { it.startsWith(CHIP_SPORT) }
        ?.let { c -> followedSports.firstOrNull { CHIP_SPORT + it.name == c } }
    val rowsPage = effectiveChip == CHIP_MINE || rowsSport != null
    val query = SportsPageQuery(day, effectiveChip, null, rowsSport)
    // The page builder works on the lightweight match record; the engine keeps the channel
    // itself. The two are bridged by key, so the engine's answer drives the page's ordering.
    val pageMatches = remember(matches) {
        matches.mapValues { (_, list) ->
            list.map { m ->
                ChannelMatch(
                    channelKey = m.channel.id,
                    score = m.score,
                    how = m.how,
                    program = m.program,
                    quality = m.quality,
                    catchup = m.catchup,
                )
            }
        }
    }
    val page = remember(events, pageMatches, follows, settings, hasChannels, day, effectiveChip, rowsSport, now) {
        LiveTvSportsPageLists.build(
            source = LiveTvSportsRepository,
            q = query,
            events = events,
            known = events,
            matches = pageMatches,
            follows = follows,
            settings = settings,
            hasChannels = hasChannels,
            now = now,
            deviceRegionCode = LiveTvSportsRepository.deviceRegion(),
        )
    }

    Column(modifier = modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = tokens.colors.textPrimary)
            }
            Text(
                text = stringResource(Res.string.live_tv_section_sports),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Black,
                color = tokens.colors.textPrimary,
                modifier = Modifier.weight(1f),
            )
            val leagueView = effectiveChip.takeIf { it.startsWith(CHIP_LEAGUE) }?.removePrefix(CHIP_LEAGUE)
            if (leagueView != null) SportsPillButton("Table") { onOpenTable(leagueView) }
            SportsPillButton("Follow teams", onOpenPicker)
            IconButton(onClick = onOpenSettings) {
                Icon(Icons.Rounded.Settings, contentDescription = stringResource(Res.string.live_tv_sports_settings), tint = tokens.colors.textPrimary)
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SportsChip("My Sports", effectiveChip == CHIP_MINE) { onChip(CHIP_MINE) }
            SportsChip(
                if (page.sections.liveCount > 0) "All Events · ${page.sections.liveCount} live" else "All Events",
                effectiveChip == CHIP_ALL,
            ) { onChip(CHIP_ALL) }
            followedSports.forEach { sport ->
                SportsChip(sport.label, effectiveChip == CHIP_SPORT + sport.name) { onChip(CHIP_SPORT + sport.name) }
            }
            val leagueChips = remember(follows, settings) {
                LiveTvSportsRepository.activeLeagues(settings, follows).filter { it.id in follows.pins || it.id in follows.leagues }
            }
            leagueChips.forEach { league ->
                SportsChip(league.short, effectiveChip == CHIP_LEAGUE + league.id) { onChip(CHIP_LEAGUE + league.id) }
            }
            if (onOpenMultiview != null) SportsChip("Multiview", false) { onOpenMultiview() }
        }

        if (!rowsPage) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SportsChip("Yesterday", day == -1) { onDay(-1) }
                SportsChip("Today", day == 0) { onDay(0) }
                (1..6).forEach { offset ->
                    SportsChip(dayLabel(now, offset), day == offset) { onDay(offset) }
                }
            }
        }

        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Loading the day's games…", color = tokens.colors.textSecondary)
            }
            problem != null && events.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(problem, color = MaterialTheme.colorScheme.error)
            }
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (problem != null) {
                    item(key = "refresh-problem") { Text(problem, color = MaterialTheme.colorScheme.error) }
                }
                if (rowsPage) {
                    val rows = page.rows
                    if (rows != null && rows.heroes.isNotEmpty()) {
                        item { SectionHeading("Live & Upcoming") }
                        items(rows.heroes, key = { it.id }) { ev ->
                            SportsEventCard(
                                event = ev,
                                matches = matches[ev.id].orEmpty(),
                                settings = settings,
                                onOpen = { onOpenEvent(ev) },
                                onWatch = onWatch,
                            )
                        }
                    }
                    if (rows != null && rows.rows.isNotEmpty()) {
                        items(rows.rows, key = { it.key }) { row ->
                            Column {
                                SectionHeading(row.title)
                                row.events.take(3).forEach { ev ->
                                    SportsEventCard(
                                        event = ev,
                                        matches = matches[ev.id].orEmpty(),
                                        settings = settings,
                                        onOpen = { onOpenEvent(ev) },
                                        onWatch = onWatch,
                                    )
                                }
                            }
                        }
                    }
                    if (rows == null || (rows.heroes.isEmpty() && rows.rows.isEmpty())) {
                        item { EmptySports("Follow a team or a league to see their games here.", onOpenPicker) }
                    }
                } else {
                    val sections = page.sections
                    if (sections.weekLong.isNotEmpty()) {
                        item { SectionHeading("On all week") }
                        items(sections.weekLong, key = { it.id }) { ev ->
                            SportsEventCard(ev, matches[ev.id].orEmpty(), settings, { onOpenEvent(ev) }, onWatch)
                        }
                    }
                    if (sections.live.isNotEmpty()) {
                        item { SectionHeading("Live now") }
                        items(sections.live, key = { it.id }) { ev ->
                            SportsEventCard(ev, matches[ev.id].orEmpty(), settings, { onOpenEvent(ev) }, onWatch)
                        }
                    }
                    if (sections.upcoming.isNotEmpty()) {
                        item { SectionHeading("Upcoming") }
                        items(sections.upcoming, key = { it.id }) { ev ->
                            SportsEventCard(ev, matches[ev.id].orEmpty(), settings, { onOpenEvent(ev) }, onWatch)
                        }
                    }
                    if (sections.finished.isNotEmpty()) {
                        item { SectionHeading("Finished") }
                        items(sections.finished, key = { it.id }) { ev ->
                            SportsEventCard(ev, matches[ev.id].orEmpty(), settings, { onOpenEvent(ev) }, onWatch)
                        }
                    }
                    if (sections.live.isEmpty() && sections.upcoming.isEmpty() && sections.finished.isEmpty() && sections.weekLong.isEmpty()) {
                        item {
                            EmptySports(
                                if (follows.isEmpty) "No games today. Follow a team to see their games all season." else "Nothing on this day.",
                                onOpenPicker,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** A game's own page: the two sides, the score or the clock, the channels and the actions. */
@Composable
private fun SportsEventPage(
    event: SportsEvent,
    matches: List<LiveTvSportsMatcher.Match>,
    addonMatches: List<LiveTvSportsAddonEvent>,
    onAddonEventClick: ((LiveTvSportsAddonEvent) -> Unit)?,
    follows: LiveTvSportsFollows,
    settings: LiveTvSportsSettings,
    onBack: () -> Unit,
    onWatch: (LiveTvSportsMatcher.Match) -> Unit,
    onAddToMultiview: ((LiveTvSportsMatcher.Match) -> Unit)?,
    onOpenTable: () -> Unit,
    onToggleFollowTeam: (TeamInfo) -> Unit,
    onToggleReminder: () -> Unit,
    onChooseChannel: () -> Unit,
    onRejectChannel: (String) -> Unit,
    onRestoreMatches: () -> Unit,
    onWatchHighlight: ((LiveTvSportsHighlight, String) -> Unit)?,
) {
    val pinned by LiveTvSportsRepository.pinnedScores.collectAsStateWithLifecycle()
    val canShowPlays = !settings.hideScores && event.espnId != null && (event.state == GameState.LIVE || event.state == GameState.POST)
    var plays by remember(event.id) { mutableStateOf<List<ScoringPlay>?>(null) }
    var playsError by remember(event.id) { mutableStateOf(false) }
    var retryPlays by remember(event.id) { mutableStateOf(0) }
    LaunchedEffect(event.id, canShowPlays, event.state, retryPlays) {
        if (!canShowPlays) return@LaunchedEffect
        do {
            playsError = false
            try {
                plays = LiveTvSportsRepository.scoringPlays(event)
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (_: Exception) {
                playsError = true
            }
            if (event.state != GameState.LIVE) break
            kotlinx.coroutines.delay(45_000)
        } while (true)
    }
    val owner = ProfileRepository.activeProfileId
    val showVideos = onWatchHighlight != null && event.state == GameState.POST && !settings.hideScores
    var videos by remember(event.id, owner) { mutableStateOf<List<LiveTvSportsHighlight>?>(null) }
    var videoLoadFailed by remember(event.id, owner) { mutableStateOf(false) }
    var retryVideos by remember(event.id, owner) { mutableStateOf(0) }
    var pendingVideo by remember(event.id, owner) { mutableStateOf<LiveTvSportsHighlight?>(null) }
    var videoPlayFailed by remember(event.id, owner) { mutableStateOf(false) }
    LaunchedEffect(event.id, owner, showVideos, retryVideos) {
        if (!showVideos) return@LaunchedEffect
        videoLoadFailed = false
        videos = try {
            LiveTvSportsRepository.highlights(event)
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (_: Exception) {
            videoLoadFailed = true
            null
        }
    }
    LaunchedEffect(event.id, owner, showVideos, pendingVideo) {
        val video = pendingVideo ?: return@LaunchedEffect
        if (!showVideos) return@LaunchedEffect
        videoPlayFailed = false
        val url = try {
            LiveTvSportsHighlights.resolve(video)
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
        if (owner != ProfileRepository.activeProfileId) return@LaunchedEffect
        pendingVideo = null
        if (url == null) videoPlayFailed = true else onWatchHighlight?.invoke(video, url)
    }
    val tokens = MaterialTheme.nuvio
    val league = LiveTvSportsCatalog.league(event.leagueId)

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = tokens.colors.textPrimary)
            }
            Text(
                text = league?.name ?: "Sports",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = tokens.colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (league != null) SportsPillButton("Table", onOpenTable)
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Text(
                    text = event.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Black,
                    color = tokens.colors.textPrimary,
                )
            }
            item {
                Text(
                    text = LiveTvSportsUi.cornerStatus(event, use24h = true, hideScores = settings.hideScores),
                    color = tokens.colors.textSecondary,
                    fontSize = 13.sp,
                )
            }
            if (event.hasTime && event.state == GameState.PRE) {
                item {
                    val reminded = follows.reminders.any { it.eventId == event.id }
                    SportsPillButton(
                        stringResource(if (reminded) Res.string.live_tv_sports_reminder_remove else Res.string.live_tv_sports_reminder_add),
                        onToggleReminder,
                    )
                }
            }
            if (event.sides.size == 2) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        event.sides.forEach { side -> SportsSideRow(side, event.state, settings.hideScores) }
                    }
                }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        event.sides.forEach { side ->
                            val following = follows.followsTeam(event.leagueId, side.team.id)
                            SportsPillButton((if (following) "★ " else "☆ ") + side.team.name) { onToggleFollowTeam(side.team) }
                        }
                    }
                }
            }
            if (event.sides.isEmpty() && event.standings.isNotEmpty()) {
                item {
                    Column {
                        event.standings.take(12).forEach { standing ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                                Text(standing.pos, color = tokens.colors.textSecondary, modifier = Modifier.width(32.dp))
                                Text(standing.name, color = tokens.colors.textPrimary, modifier = Modifier.weight(1f))
                                standing.detail?.let { Text(it, color = tokens.colors.textSecondary) }
                            }
                        }
                    }
                }
            }

            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (event.id in pinned || (settings.showInSidebar && settings.pinnedScores && !settings.hideScores &&
                            event.state == GameState.LIVE && event.hasScore && event.sides.size == 2)) {
                        SportsPillButton(stringResource(if (event.id in pinned) Res.string.live_tv_sports_unpin_score
                            else Res.string.live_tv_sports_pin_score)) { LiveTvSportsRepository.togglePinnedScore(event.id) }
                    }
                    SportsPillButton(stringResource(Res.string.live_tv_sports_choose_channel), onChooseChannel)
                    if (settings.blocked.any { it.startsWith("${event.id}|") }) {
                        SportsPillButton(stringResource(Res.string.live_tv_sports_restore_matches), onRestoreMatches)
                    }
                }
            }
            item { SectionHeading(if (matches.isEmpty() && addonMatches.isEmpty()) "No channel found for this game" else "Watch") }
            if (matches.isEmpty() && addonMatches.isEmpty()) {
                item {
                    Text(
                        text = "None of your channels is currently matched to this game. Check the Live TV guide for other channels.",
                        color = tokens.colors.textSecondary,
                        fontSize = 13.sp,
                    )
                }
            } else {
                items(matches, key = { match -> match.channel.id }) { lead ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(tokens.colors.surface)
                            .clickable { onWatch(lead) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = tokens.colors.textPrimary)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = lead.channel.name,
                                color = tokens.colors.textPrimary,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val sub = listOfNotNull(lead.quality, lead.program?.let { "on now: " + it.title }).joinToString(" · ")
                            if (sub.isNotBlank()) {
                                Text(sub, color = tokens.colors.textSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        if (onAddToMultiview != null) {
                            Spacer(Modifier.width(8.dp))
                            SportsPillButton("+ Multiview") { onAddToMultiview(lead) }
                        }
                        var menu by remember { mutableStateOf(false) }
                        Box {
                            IconButton(onClick = { menu = true }) {
                                Icon(Icons.Rounded.MoreVert, stringResource(Res.string.live_tv_sports_match_actions))
                            }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = { Text(stringResource(Res.string.live_tv_sports_wrong_channel)) },
                                    onClick = { menu = false; onRejectChannel(lead.channel.id) })
                            }
                        }
                    }
                }
            }
            if (addonMatches.isNotEmpty() && onAddonEventClick != null) {
                item { SectionHeading(stringResource(Res.string.live_tv_settings_section_sports_sources)) }
                items(addonMatches, key = { "sports-addon:${it.addonName}:${it.type}:${it.id}" }) { source ->
                    Surface(
                        modifier = Modifier.fillMaxWidth().clickable { onAddonEventClick(source) },
                        color = tokens.colors.surface,
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = tokens.colors.textPrimary)
                            Column(Modifier.weight(1f)) {
                                Text(source.addonName, style = MaterialTheme.typography.titleSmall, color = tokens.colors.textPrimary)
                                Text(source.name, style = MaterialTheme.typography.bodySmall, color = tokens.colors.textSecondary,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
            if (showVideos) {
                item { SectionHeading(stringResource(Res.string.live_tv_sports_highlights)) }
                when {
                    videoLoadFailed -> item {
                        Text(stringResource(Res.string.live_tv_sports_highlights_error), color = tokens.colors.textSecondary)
                        TextButton(onClick = { retryVideos++ }) { Text(stringResource(Res.string.action_retry)) }
                    }
                    videos == null -> item { CircularProgressIndicator(Modifier.size(24.dp)) }
                    videos.orEmpty().isEmpty() -> item {
                        Text(stringResource(Res.string.live_tv_sports_highlights_empty), color = tokens.colors.textSecondary)
                    }
                }
                if (videoPlayFailed) item {
                    Text(stringResource(Res.string.live_tv_sports_highlights_play_error), color = tokens.colors.textSecondary)
                }
                items(videos.orEmpty(), key = { "highlight:${it.id}" }) { video ->
                    val type = stringResource(when (video.kind) {
                        LiveTvSportsHighlight.Kind.CONDENSED -> Res.string.live_tv_sports_highlight_condensed
                        LiveTvSportsHighlight.Kind.RECAP -> Res.string.live_tv_sports_highlight_recap
                        LiveTvSportsHighlight.Kind.HIGHLIGHTS -> Res.string.live_tv_sports_highlights
                        LiveTvSportsHighlight.Kind.PLAY -> Res.string.live_tv_sports_highlight_play
                    })
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(tokens.colors.surface)
                        .clickable(enabled = pendingVideo == null) { pendingVideo = video }.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (pendingVideo?.id == video.id) CircularProgressIndicator(Modifier.size(22.dp))
                        else Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = tokens.colors.textPrimary)
                        Column(Modifier.weight(1f)) {
                            Text(video.title, color = tokens.colors.textPrimary)
                            Text(listOfNotNull(video.source, type, video.seconds?.let { "${it / 60}:${(it % 60).toString().padStart(2, '0')}" }).joinToString(" · "),
                                style = MaterialTheme.typography.labelMedium, color = tokens.colors.textSecondary)
                        }
                    }
                }
            }
            if (canShowPlays) {
                item { SectionHeading(stringResource(Res.string.live_tv_sports_scoring_plays)) }
                val visiblePlays = plays?.let { LiveTvSportsScoreDelay.playsUpTo(it, event) }
                when {
                    playsError -> item {
                        Text(stringResource(Res.string.live_tv_sports_scoring_plays_error), color = tokens.colors.textSecondary)
                        TextButton(onClick = { retryPlays++ }) { Text(stringResource(Res.string.action_retry)) }
                    }
                    visiblePlays == null -> item { CircularProgressIndicator(Modifier.size(24.dp)) }
                    visiblePlays.isEmpty() -> item {
                        Text(stringResource(Res.string.live_tv_sports_scoring_plays_empty), color = tokens.colors.textSecondary)
                    }
                }
                items(visiblePlays.orEmpty().take(50)) { play ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(listOfNotNull(play.clock.takeIf { it.isNotBlank() }, play.teamAbbr).joinToString(" · "),
                            color = tokens.colors.textSecondary, modifier = Modifier.width(82.dp), style = MaterialTheme.typography.labelMedium)
                        Column(Modifier.weight(1f)) {
                            Text(play.text, color = tokens.colors.textPrimary, style = MaterialTheme.typography.bodyMedium)
                            if (play.awayScore != null && play.homeScore != null) Text("${play.awayScore}–${play.homeScore}",
                                color = tokens.colors.textSecondary, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SportsSideRow(side: Side, state: GameState, hideScores: Boolean) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        side.team.logo?.let { url ->
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(36.dp),
            )
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(side.team.name, color = tokens.colors.textPrimary, fontWeight = FontWeight.SemiBold)
            (side.record ?: side.team.record)?.let { Text(it, color = tokens.colors.textSecondary, fontSize = 12.sp) }
        }
        if (!hideScores && (state == GameState.LIVE || state == GameState.POST) && !side.score.isNullOrBlank()) {
            Text(side.score, color = tokens.colors.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Black)
        }
    }
}

/** A league's table. */
@Composable
private fun SportsTablePage(
    leagueId: String,
    standings: Standings?,
    error: String?,
    onRetry: () -> Unit,
    onBack: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val league = LiveTvSportsCatalog.league(leagueId)
    LaunchedEffect(leagueId) { LiveTvSportsRepository.loadStandings(leagueId) }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = tokens.colors.textPrimary)
            }
            Text(
                text = league?.name ?: "Table",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Black,
                color = tokens.colors.textPrimary,
            )
        }
        if (standings == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (error == null) {
                    Text("Loading the table…", color = tokens.colors.textSecondary)
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(error, color = tokens.colors.textSecondary)
                        SportsPillButton("Retry", onRetry)
                    }
                }
            }
            return
        }
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            item {
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    Text("#", color = tokens.colors.textSecondary, fontSize = 12.sp, modifier = Modifier.width(28.dp))
                    Text("Team", color = tokens.colors.textSecondary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    standings.columns.take(6).forEach { col ->
                        Text(col.label, color = tokens.colors.textSecondary, fontSize = 12.sp, modifier = Modifier.width(34.dp))
                    }
                }
            }
            standings.groups.forEach { group ->
                if (group.name.isNotBlank()) item { SectionHeading(group.name) }
                items(group.rows, key = { it.id }) { row ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                        Text(row.pos.toString(), color = tokens.colors.textSecondary, fontSize = 13.sp, modifier = Modifier.width(28.dp))
                        Text(
                            row.name,
                            color = tokens.colors.textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        standings.columns.take(6).forEach { col ->
                            Text(row.values[col.key] ?: "-", color = tokens.colors.textPrimary, fontSize = 13.sp, modifier = Modifier.width(34.dp))
                        }
                    }
                }
            }
        }
    }
}

/** Preferences exposed here are connected to the event display and matcher. */
@Composable
private fun SportsSettingsPage(
    settings: LiveTvSportsSettings,
    onUpdate: ((LiveTvSportsSettings) -> LiveTvSportsSettings) -> Unit,
    onBack: () -> Unit,
) {
    val deviceRegion = LiveTvSportsRepository.deviceRegion()
    var showRegion by remember { mutableStateOf(false) }
    var showCompetitions by remember { mutableStateOf(false) }
    var leagueQuery by remember { mutableStateOf("") }
    val effectiveRegion = LiveTvSportsCatalog.regionOf(settings, deviceRegion)
    if (showCompetitions) {
        val leagues = remember(settings.region, deviceRegion, leagueQuery) {
            LiveTvSportsCatalog.ordered(settings, deviceRegion).filter { it.name.contains(leagueQuery.trim(), ignoreCase = true) }
        }
        AlertDialog(onDismissRequest = { showCompetitions = false },
            title = { Text(stringResource(Res.string.live_tv_sports_competitions)) },
            text = {
                Column {
                    OutlinedTextField(leagueQuery, { leagueQuery = it }, singleLine = true,
                        label = { Text(stringResource(Res.string.live_tv_search_placeholder)) })
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 300.dp)) {
                        items(leagues, key = { it.id }) { league ->
                            SportsSettingRow(league.name, LiveTvSportsCatalog.shown(league, settings, deviceRegion)) {
                                LiveTvSportsRepository.toggleLeagueShown(league)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showCompetitions = false }) { Text(stringResource(Res.string.action_close)) } },
        )
    }
    val tokens = MaterialTheme.nuvio
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = tokens.colors.textPrimary)
            }
            Text(stringResource(Res.string.live_tv_sports_settings), style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Black, color = tokens.colors.textPrimary)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(Res.string.live_tv_sports_region), color = tokens.colors.textPrimary)
            Box {
                SportsPillButton(LiveTvSportsCatalog.regionName(effectiveRegion)) { showRegion = true }
                DropdownMenu(expanded = showRegion, onDismissRequest = { showRegion = false }) {
                    val options = listOf("" to stringResource(Res.string.live_tv_sports_device_region)) + LiveTvSportsCatalog.regions
                    options.forEach { (code, name) ->
                        DropdownMenuItem(text = { Text((if (settings.region == code) "✓ " else "") + name) }, onClick = {
                            showRegion = false
                            onUpdate { it.copy(region = code) }
                        })
                    }
                }
            }
        }
        SportsPillButton(stringResource(Res.string.live_tv_sports_competitions)) { leagueQuery = ""; showCompetitions = true }
        SportsSettingRow(stringResource(Res.string.live_tv_sports_hide_scores), settings.hideScores) { value ->
            onUpdate { it.copy(hideScores = value) }
        }
        SportsSettingRow(stringResource(Res.string.live_tv_sports_score_in_player), settings.scoreOnInfoBar) { value ->
            onUpdate { it.copy(scoreOnInfoBar = value) }
        }
        SportsSettingRow(stringResource(Res.string.live_tv_sports_pinned_scores), settings.pinnedScores) { value ->
            onUpdate { it.copy(pinnedScores = value) }
        }
        Text(stringResource(Res.string.live_tv_sports_score_delay), color = tokens.colors.textPrimary)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LiveTvSportsScoreDelay.CHOICES.forEach { seconds ->
                SportsPillButton((if (settings.scoreDelaySeconds == seconds) "✓ " else "") + LiveTvSportsScoreDelay.label(seconds)) {
                    onUpdate { it.copy(scoreDelaySeconds = seconds) }
                }
            }
        }
        SportsSettingRow(stringResource(Res.string.live_tv_sports_only_my_channels), settings.onlyOnMyChannels) { value ->
            onUpdate { it.copy(onlyOnMyChannels = value) }
        }
        SportsSettingRow(stringResource(Res.string.live_tv_sports_best_channel_first), settings.bestChannelFirst) { value ->
            onUpdate { it.copy(bestChannelFirst = value) }
        }
        SportsSettingRow(stringResource(Res.string.live_tv_sports_remind_followed), settings.remindMyTeams) { value ->
            onUpdate { it.copy(remindMyTeams = value) }
        }
        SportsSettingRow(stringResource(Res.string.live_tv_sports_auto_switch), settings.autoSwitch) { value ->
            onUpdate { it.copy(autoSwitch = value) }
        }
        Text(stringResource(Res.string.live_tv_sports_reminder_lead), color = tokens.colors.textPrimary)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0, 5, 15, 30, 60).forEach { minutes ->
                SportsPillButton((if (settings.remindMinutes == minutes) "✓ " else "") + "$minutes min") {
                    onUpdate { it.copy(remindMinutes = minutes) }
                }
            }
        }
    }
}

@Composable
private fun SportsSettingRow(label: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), color = MaterialTheme.nuvio.colors.textPrimary)
        Switch(checked = checked, onCheckedChange = onChecked, modifier = Modifier.semantics { contentDescription = label })
    }
}

/** Follow Teams & Leagues: pick the leagues My Sports shows. */
@Composable
private fun SportsTeamsPicker(
    settings: LiveTvSportsSettings,
    follows: LiveTvSportsFollows,
    events: List<SportsEvent>,
    onToggleLeague: (League) -> Unit,
    onToggleTeam: (TeamInfo) -> Unit,
    onDismiss: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    var query by rememberSaveable { mutableStateOf("") }
    val leagues = remember(settings, query) {
        val needle = LiveTvSportsCatalog.norm(query).trim()
        LiveTvSportsCatalog.ordered(settings, LiveTvSportsRepository.deviceRegion()).filter {
            needle.isBlank() || LiveTvSportsCatalog.hasWord(LiveTvSportsCatalog.norm(it.name), needle) ||
                LiveTvSportsCatalog.norm(it.name).contains(needle)
        }
    }

    var selectedLeagueId by rememberSaveable { mutableStateOf<String?>(null) }
    var teams by remember { mutableStateOf<List<TeamInfo>>(emptyList()) }
    var teamsLoading by remember { mutableStateOf(false) }
    LaunchedEffect(query, selectedLeagueId, settings) {
        val needle = LiveTvSportsCatalog.norm(query).trim()
        teams = emptyList()
        if (needle.length >= 2) {
            kotlinx.coroutines.delay(350)
            teamsLoading = true
            try {
                fun searchable(league: League) = league.espnPath != null && league.kind == LeagueKind.TEAMS && !league.national
                val priority = (LiveTvSportsRepository.activeLeagues(settings, follows).filter(::searchable) +
                    LiveTvSportsCatalog.ordered(settings, LiveTvSportsRepository.deviceRegion()).filter(::searchable) +
                    LiveTvSportsCatalog.leagues.filter { it.national }.distinctBy { it.nationalGroup }).distinctBy { it.id }
                teamPickerSearchResults(priority, needle, LiveTvSportsRepository::teams).collect { teams = it }
            } finally { teamsLoading = false }
        } else {
            val league = selectedLeagueId?.let(LiveTvSportsCatalog::league)
            if (league != null) {
                teamsLoading = true
                try {
                    teams = LiveTvSportsRepository.teams(league)
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    teams = emptyList()
                } finally { teamsLoading = false }
            } else {
                teams = events.flatMap { it.sides }.map { it.team }.distinctBy { it.key }.sortedBy { it.name.lowercase() }
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onDismiss) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = tokens.colors.textPrimary)
            }
            Text(
                text = "Follow Teams & Leagues",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Black,
                color = tokens.colors.textPrimary,
            )
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Search teams and leagues") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        )
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            if (teams.isNotEmpty()) {
                item(key = "heading:teams") {
                    SectionHeading(selectedLeagueId?.let { LiveTvSportsCatalog.league(it)?.name } ?: "Teams")
                }
                items(teams, key = { "team:" + it.key }) { team ->
                    val following = follows.followsTeam(team.leagueId, team.id)
                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                            .clickable { onToggleTeam(team) }.padding(horizontal = 8.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        team.logo?.let { logo ->
                            AsyncImage(model = logo, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.size(30.dp))
                            Spacer(Modifier.width(10.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            Text(team.name, color = tokens.colors.textPrimary, fontWeight = FontWeight.Medium)
                            Text(LiveTvSportsCatalog.league(team.leagueId)?.name.orEmpty(), color = tokens.colors.textSecondary, fontSize = 12.sp)
                        }
                        Icon(if (following) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                            contentDescription = if (following) "Following" else "Follow",
                            tint = if (following) Color(0xFFF5C542) else tokens.colors.textSecondary)
                    }
                }
            }
            if (teamsLoading) item(key = "loading:teams") {
                CircularProgressIndicator(modifier = Modifier.padding(12.dp).size(24.dp), strokeWidth = 2.dp)
            }
            item(key = "heading:leagues") { SectionHeading("Leagues") }
            items(leagues, key = { "league:" + it.id }) { league ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { selectedLeagueId = league.id; query = "" }
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(league.sport.icon, fontSize = 18.sp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(league.name, color = tokens.colors.textPrimary, fontWeight = FontWeight.Medium)
                        Text(league.sport.label, color = tokens.colors.textSecondary, fontSize = 12.sp)
                    }
                    IconButton(onClick = { onToggleLeague(league) }) {
                        if (league.id in follows.leagues) {
                            Icon(Icons.Rounded.Star, contentDescription = "Following", tint = Color(0xFFF5C542))
                        } else {
                            Icon(Icons.Rounded.StarBorder, contentDescription = "Follow", tint = tokens.colors.textSecondary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SportsChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    Surface(
        shape = RoundedCornerShape(50),
        color = if (selected) tokens.colors.accent else tokens.colors.surface,
        modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            color = if (selected) tokens.colors.onAccent else tokens.colors.textPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
        )
    }
}

@Composable
private fun SportsPillButton(label: String, onClick: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = tokens.colors.surface,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            color = tokens.colors.textPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun SectionHeading(text: String) {
    val tokens = MaterialTheme.nuvio
    Text(
        text = text.uppercase(),
        color = tokens.colors.textSecondary,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
    )
}

@Composable
private fun EmptySports(text: String, onOpenPicker: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, color = tokens.colors.textSecondary, fontSize = 14.sp)
        Spacer(Modifier.height(10.dp))
        SportsPillButton("Follow Teams & Leagues", onOpenPicker)
    }
}

/** A game's card: the two sides, the score or start time, and the first channel found. */
@Composable
private fun SportsEventCard(
    event: SportsEvent,
    matches: List<LiveTvSportsMatcher.Match>,
    settings: LiveTvSportsSettings,
    onOpen: () -> Unit,
    onWatch: (LiveTvSportsMatcher.Match) -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val league = LiveTvSportsCatalog.league(event.leagueId)
    val lead = matches.firstOrNull()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(tokens.colors.surface)
            .clickable(onClick = onOpen)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = league?.name ?: "",
                color = tokens.colors.textSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = LiveTvSportsUi.cornerStatus(event, use24h = true, hideScores = settings.hideScores),
                color = if (event.state == GameState.LIVE) Color(0xFFE5484D) else tokens.colors.textSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        if (event.sides.isNotEmpty()) {
            event.ordered(league?.sport ?: Sport.OTHER).forEach { side ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    side.team.logo?.let { url ->
                        AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        side.team.name,
                        color = tokens.colors.textPrimary,
                        fontWeight = FontWeight.Medium,
                        fontSize = 14.sp,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!settings.hideScores && (event.state == GameState.LIVE || event.state == GameState.POST) && !side.score.isNullOrBlank()) {
                        Text(side.score, color = tokens.colors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    }
                }
            }
        } else {
            Text(event.title, color = tokens.colors.textPrimary, fontWeight = FontWeight.Medium, fontSize = 14.sp)
        }
        if (lead != null) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { onWatch(lead) }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = "Watch", tint = tokens.colors.accent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(
                    text = lead.channel.name + if (lead.quality != null) " · ${lead.quality}" else "",
                    color = tokens.colors.accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else if (event.state != GameState.POST) {
            Text("No channel found yet", color = tokens.colors.textSecondary, fontSize = 12.sp)
        }
    }
}

/** A ticking clock for the page, redrawn every half minute so the "live now" sections stay true. */
@Composable
private fun rememberSportsNow(): Long {
    var now by remember { mutableStateOf(Clock.System.now().toEpochMilliseconds()) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(30_000)
            now = Clock.System.now().toEpochMilliseconds()
        }
    }
    return now
}

private val SPORTS_MONTHS = listOf(
    "Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec",
)

private fun dayLabel(now: Long, offset: Int): String {
    val date = Instant.fromEpochMilliseconds(LiveTvSportsDays.dayStart(offset, now))
        .toLocalDateTime(TimeZone.currentSystemDefault()).date
    return "${SPORTS_MONTHS[date.monthNumber - 1]} ${date.dayOfMonth}"
}

private const val CHIP_SPORT = "sport:"
