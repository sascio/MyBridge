package com.nuvio.app.features.livetv

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.material3.TextButton
import org.jetbrains.compose.resources.stringResource
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.live_tv_epg_no_programs
import nuvio.composeapp.generated.resources.live_tv_guide_earlier
import nuvio.composeapp.generated.resources.live_tv_guide_later
import nuvio.composeapp.generated.resources.live_tv_guide_now
import nuvio.composeapp.generated.resources.live_tv_guide_archive
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.livetv.recording.liveTvRecordingId

internal val LiveTvGuideDpPerMinute = 4.dp
internal val LiveTvGuideChannelColumnWidth = 96.dp
private val LiveTvGuideRowHeight = 64.dp
private val LiveTvGuideBlockGap = 3.dp

private fun minutesToDp(millis: Long): Dp = LiveTvGuideDpPerMinute * (millis / 60_000f)

private val LiveTvGuideTimelineWidth: Dp get() = minutesToDp(LIVE_TV_GUIDE_WINDOW_MILLIS)

@Composable
internal fun LiveTvGuideTimeRuler(
    scrollState: ScrollState,
    windowStart: Long,
    nowMillis: Long,
) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(28.dp),
    ) {
        Box(modifier = Modifier.width(LiveTvGuideChannelColumnWidth))
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .horizontalScroll(scrollState),
        ) {
            Box(
                modifier = Modifier
                    .width(LiveTvGuideTimelineWidth)
                    .fillMaxHeight(),
            ) {
                val slots = (LIVE_TV_GUIDE_WINDOW_MILLIS / LIVE_TV_GUIDE_SLOT_MILLIS).toInt()
                repeat(slots) { index ->
                    val slotStart = windowStart + index * LIVE_TV_GUIDE_SLOT_MILLIS
                    Text(
                        text = formatLiveTvEpgTime(slotStart),
                        style = MaterialTheme.typography.labelMedium,
                        color = tokens.colors.textMuted,
                        modifier = Modifier
                            .offset(x = minutesToDp(slotStart - windowStart))
                            .align(Alignment.CenterStart)
                            .padding(start = 4.dp),
                    )
                }
                LiveTvGuideNowLine(windowStart = windowStart, nowMillis = nowMillis)
            }
        }
    }
}

@Composable
private fun LiveTvGuideNowLine(windowStart: Long, nowMillis: Long) {
    if (nowMillis < windowStart || nowMillis > windowStart + LIVE_TV_GUIDE_WINDOW_MILLIS) return
    Box(
        modifier = Modifier
            .offset(x = minutesToDp(nowMillis - windowStart))
            .width(2.dp)
            .fillMaxHeight()
            .background(MaterialTheme.nuvio.colors.accent),
    )
}

internal fun LazyListScope.liveTvGuideRows(
    channels: List<LiveTvChannel>,
    epgPrograms: Map<String, List<LiveTvEpgProgram>>,
    scrollState: ScrollState,
    windowStart: Long,
    nowMillis: Long,
    onChannelClick: (LiveTvChannel) -> Unit,
    onProgramClick: (LiveTvChannel, LiveTvEpgProgram) -> Unit,
    onProgramDetails: (LiveTvChannel, LiveTvEpgProgram) -> Unit,
    onArchiveClick: (LiveTvChannel, LiveTvEpgProgram) -> Unit,
    onChannelDetails: (LiveTvChannel) -> Unit,
    recordingIds: Set<String>,
) {
    items(channels, key = { "guide:${it.id}" }) { channel ->
        LiveTvGuideRow(
            channel = channel,
            programs = epgPrograms[channel.id].orEmpty(),
            scrollState = scrollState,
            windowStart = windowStart,
            nowMillis = nowMillis,
            onChannelClick = { onChannelClick(channel) },
            onChannelDetails = { onChannelDetails(channel) },
            onArchiveClick = { onArchiveClick(channel, it) },
            onProgramClick = { program -> onProgramClick(channel, program) },
            onProgramDetails = { program -> onProgramDetails(channel, program) },
            recordingIds = recordingIds,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LiveTvGuideRow(
    channel: LiveTvChannel,
    programs: List<LiveTvEpgProgram>,
    scrollState: ScrollState,
    windowStart: Long,
    nowMillis: Long,
    onChannelClick: () -> Unit,
    onChannelDetails: () -> Unit,
    onArchiveClick: (LiveTvEpgProgram) -> Unit,
    onProgramClick: (LiveTvEpgProgram) -> Unit,
    onProgramDetails: (LiveTvEpgProgram) -> Unit,
    recordingIds: Set<String>,
) {
    val tokens = MaterialTheme.nuvio
    val windowEnd = windowStart + LIVE_TV_GUIDE_WINDOW_MILLIS
    val noListings = stringResource(Res.string.live_tv_epg_no_programs)
    val blocks = remember(channel, programs, windowStart, nowMillis, noListings) {
        liveTvGuideBlocks(channel, programs, windowStart, nowMillis, noListings) { programme ->
            buildLiveTvCatchupUrl(channel, programme, nowMillis) != null
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(LiveTvGuideRowHeight)
            .padding(vertical = 3.dp),
    ) {
        Column(
            modifier = Modifier
                .width(LiveTvGuideChannelColumnWidth)
                .fillMaxHeight()
                .clip(RoundedCornerShape(10.dp))
                .combinedClickable(onClick = onChannelClick, onLongClick = onChannelDetails)
                .padding(end = 6.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(width = 52.dp, height = 32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(tokens.colors.surfaceCard),
                contentAlignment = Alignment.Center,
            ) {
                if (!channel.logoUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = channel.logoUrl,
                        contentDescription = channel.name,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(3.dp),
                        contentScale = ContentScale.Fit,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Tv,
                        contentDescription = null,
                        tint = tokens.colors.textMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Text(
                text = channel.name,
                style = MaterialTheme.typography.labelSmall,
                color = tokens.colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .horizontalScroll(scrollState),
        ) {
            Box(
                modifier = Modifier
                    .width(LiveTvGuideTimelineWidth)
                    .fillMaxHeight(),
            ) {
                if (blocks.isEmpty()) {
                    Text(noListings, color = tokens.colors.textMuted, style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.offset(x = with(LocalDensity.current) { scrollState.value.toDp() }).align(Alignment.CenterStart).padding(start = 8.dp))
                }
                blocks.forEach { block ->
                    val program = block.programme
                    val start = maxOf(program.startMillis, windowStart)
                    val end = minOf(program.endMillis, windowEnd)
                    if (end <= start) return@forEach
                    val width = minutesToDp(end - start) - LiveTvGuideBlockGap
                    if (width <= 0.dp) return@forEach
                    val airing = program.isAiringAt(nowMillis)
                    val past = program.endMillis <= nowMillis
                    val marks = liveTvTitleMarks(program.title)
                    // A run that started before the visible window gets a chevron, as the
                    // reference does, so it's clear the programme isn't beginning here.
                    val title = (if (program.startMillis < windowStart) "\u2039 " else "") + marks.title
                    Column(
                        modifier = Modifier
                            .offset(x = minutesToDp(start - windowStart))
                            .width(width)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (airing) tokens.colors.overlaySelected else tokens.colors.surface)
                            .combinedClickable(
                                onClick = { if (block.archiveOnly) onArchiveClick(program) else onProgramClick(program) },
                                onLongClick = if (block.archiveOnly) null else ({ onProgramDetails(program) }),
                            )
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            LiveTvGuideBadges(
                                width = width,
                                // A finished programme isn't "on live" any more.
                                live = marks.live && !past,
                                episode = program.episode?.takeIf { it.length <= 12 },
                                isNew = marks.isNew,
                                recording = !block.archiveOnly && liveTvRecordingId(channel.id, program.startMillis) in recordingIds,
                            )
                            Text(
                                text = title,
                                // fill = false: a short title keeps its natural width instead of
                                // stretching, so the badges stay beside it (as in the reference).
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .padding(start = if (marks.live || marks.isNew) 6.dp else 0.dp),
                                style = MaterialTheme.typography.labelLarge,
                                color = when {
                                    airing -> tokens.colors.accent
                                    past -> tokens.colors.textMuted
                                    else -> tokens.colors.textPrimary
                                },
                                fontWeight = if (airing) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = if (block.archiveOnly) stringResource(Res.string.live_tv_guide_archive, liveTvEpgTimeRange(program)) else liveTvEpgTimeRange(program),
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.colors.textMuted.copy(alpha = if (past) 0.6f else 1f),
                            maxLines = 1,
                            overflow = TextOverflow.Clip,
                        )
                    }
                }
                LiveTvGuideNowLine(windowStart = windowStart, nowMillis = nowMillis)
            }
        }
    }
}

@Composable
internal fun LiveTvGuideNavigation(
    range: String,
    canGoEarlier: Boolean,
    canGoLater: Boolean,
    onEarlier: () -> Unit,
    onLater: () -> Unit,
    onNow: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Text(range, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.nuvio.colors.textSecondary)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()) {
            TextButton(onClick = onEarlier, enabled = canGoEarlier) { Text(stringResource(Res.string.live_tv_guide_earlier)) }
            TextButton(onClick = onNow) { Text(stringResource(Res.string.live_tv_guide_now)) }
            TextButton(onClick = onLater, enabled = canGoLater) { Text(stringResource(Res.string.live_tv_guide_later)) }
        }
    }
}
