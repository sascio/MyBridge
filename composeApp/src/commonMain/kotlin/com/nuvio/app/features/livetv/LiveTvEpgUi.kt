package com.nuvio.app.features.livetv

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.core.ui.NuvioBottomSheetDivider
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.dismissNuvioBottomSheet
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.livetv.recording.liveTvRecordingId
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.live_tv_multiview_add_channel
import nuvio.composeapp.generated.resources.live_tv_epg_programme_details
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.action_save
import nuvio.composeapp.generated.resources.live_tv_button_play
import nuvio.composeapp.generated.resources.live_tv_custom_group_copy_channel
import nuvio.composeapp.generated.resources.live_tv_assign_epg
import nuvio.composeapp.generated.resources.live_tv_channel_logo
import nuvio.composeapp.generated.resources.live_tv_channel_logo_url
import nuvio.composeapp.generated.resources.live_tv_channel_actions
import nuvio.composeapp.generated.resources.live_tv_channel_number
import nuvio.composeapp.generated.resources.live_tv_channel_number_hint
import nuvio.composeapp.generated.resources.live_tv_epg_guide_title
import nuvio.composeapp.generated.resources.live_tv_epg_minutes_left
import nuvio.composeapp.generated.resources.live_tv_epg_next
import nuvio.composeapp.generated.resources.live_tv_epg_no_programs
import nuvio.composeapp.generated.resources.live_tv_epg_now
import nuvio.composeapp.generated.resources.live_tv_epg_on_now
import nuvio.composeapp.generated.resources.live_tv_epg_time_range
import nuvio.composeapp.generated.resources.live_tv_hide_channel
import nuvio.composeapp.generated.resources.live_tv_hide_group
import nuvio.composeapp.generated.resources.live_tv_recording_schedule
import nuvio.composeapp.generated.resources.live_tv_recording_status_scheduled
import nuvio.composeapp.generated.resources.live_tv_reminder_add
import nuvio.composeapp.generated.resources.live_tv_reminder_remove
import nuvio.composeapp.generated.resources.live_tv_rename_channel
import nuvio.composeapp.generated.resources.live_tv_rename_channel_hint
import nuvio.composeapp.generated.resources.live_tv_rename_group
import nuvio.composeapp.generated.resources.live_tv_rename_group_hint
import org.jetbrains.compose.resources.stringResource

@Composable
fun rememberLiveTvEpgNowMillis(): Long {
    var nowMillis by remember { mutableLongStateOf(Clock.System.now().toEpochMilliseconds()) }
    LaunchedEffect(Unit) {
        while (true) {
            nowMillis = Clock.System.now().toEpochMilliseconds()
            delay(30_000L - nowMillis % 30_000L)
        }
    }
    return nowMillis
}

fun formatLiveTvEpgTime(epochMillis: Long): String {
    val dateTime = Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(TimeZone.currentSystemDefault())
    return "${dateTime.hour.toString().padStart(2, '0')}:${dateTime.minute.toString().padStart(2, '0')}"
}

@Composable
fun liveTvEpgTimeRange(program: LiveTvEpgProgram): String =
    stringResource(
        Res.string.live_tv_epg_time_range,
        formatLiveTvEpgTime(program.startMillis),
        formatLiveTvEpgTime(program.endMillis),
    )

@Composable
fun LiveTvEpgProgressBar(
    progress: Float,
    trackColor: Color,
    progressColor: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(3.dp)
            .clip(RoundedCornerShape(99.dp))
            .background(trackColor),
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .clip(RoundedCornerShape(99.dp))
                .background(progressColor),
        )
    }
}

@Composable
internal fun LiveTvEpgNowNext(
    programs: List<LiveTvEpgProgram>,
    nowMillis: Long,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val tokens = MaterialTheme.nuvio
    val current = programs.currentProgram(nowMillis)
    val next = programs.nextProgram(nowMillis)
    if (current == null && next == null) return

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (current != null) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(Res.string.live_tv_epg_now),
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.colors.accent,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                Text(
                    text = current.title,
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.textSecondary,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            LiveTvEpgProgressBar(
                progress = current.progressAt(nowMillis),
                trackColor = tokens.colors.borderSubtle,
                progressColor = tokens.colors.accent,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (next != null) {
            Text(
                text = "${stringResource(Res.string.live_tv_epg_next)} ${formatLiveTvEpgTime(next.startMillis)} · ${next.title}",
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveTvEpgGuideSheet(
    channel: LiveTvChannel,
    programs: List<LiveTvEpgProgram>,
    nowMillis: Long,
    onPlayClick: () -> Unit,
    onDismiss: () -> Unit,
    /** Programme keys ("<channelId>|<startMillis>") that already have a reminder. */
    reminderKeys: Set<String> = emptySet(),
    onToggleReminder: (LiveTvEpgProgram) -> Unit = {},
    /** Programme keys that already have a recording scheduled or finished. */
    recordedKeys: Set<String> = emptySet(),
    onRecord: ((LiveTvEpgProgram) -> Unit)? = null,
    onProgrammeDetails: ((LiveTvEpgProgram) -> Unit)? = null,
    /** Hides the channel from the grid; null on hosts that cannot offer the action. */
    onHideChannel: (() -> Unit)? = null,
    /** Hides the channel's group from the grid; null when the channel has no group. */
    onHideGroup: ((String) -> Unit)? = null,
    /** The viewer's own name for the channel; null clears it back to the provider's. */
    onRenameChannel: ((String?) -> Unit)? = null,
    /** The viewer's own channel number; null clears it. */
    onRenumberChannel: ((Int?) -> Unit)? = null,
    /** The viewer's own name for the channel's group. */
    onRenameGroup: ((String?) -> Unit)? = null,
    onCopyToGroup: (() -> Unit)? = null,
    onAssignEpg: (() -> Unit)? = null,
    onLogo: ((String?) -> Unit)? = null,
    onAddToMultiview: (() -> Unit)? = null,
) {
    val tokens = MaterialTheme.nuvio
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val coroutineScope = rememberCoroutineScope()
    val upcoming = remember(programs, nowMillis) { programs.upcomingPrograms(nowMillis) }
    val dismiss: () -> Unit = {
        coroutineScope.launch { dismissNuvioBottomSheet(sheetState = sheetState, onDismiss = onDismiss) }
    }

    NuvioModalBottomSheet(
        scrollContent = false,
        onDismissRequest = dismiss,
        sheetState = sheetState,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(tokens.colors.surfaceCard),
                contentAlignment = Alignment.Center,
            ) {
                if (!channel.logoUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = channel.logoUrl,
                        contentDescription = channel.name,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(6.dp),
                        contentScale = ContentScale.Fit,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Tv,
                        contentDescription = null,
                        tint = tokens.colors.textMuted,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(Res.string.live_tv_epg_guide_title),
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.colors.textMuted,
                    maxLines = 1,
                )
                Text(
                    text = channel.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = tokens.colors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Surface(
                onClick = onPlayClick,
                color = tokens.colors.overlaySelected,
                shape = tokens.shapes.chip,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = tokens.colors.accent,
                    )
                    Text(
                        text = stringResource(Res.string.live_tv_button_play),
                        style = MaterialTheme.typography.labelLarge,
                        color = tokens.colors.textPrimary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            if (onHideChannel != null) {
                ChannelOverflowMenu(
                    channel = channel,
                    onHideChannel = onHideChannel,
                    onHideGroup = onHideGroup,
                    onRenameChannel = onRenameChannel,
                    onRenumberChannel = onRenumberChannel,
                    onRenameGroup = onRenameGroup,
                    onCopyToGroup = onCopyToGroup,
                    onAssignEpg = onAssignEpg,
                    onLogo = onLogo,
                    onAddToMultiview = onAddToMultiview,
                )
            }
        }
        NuvioBottomSheetDivider()
        if (upcoming.isEmpty()) {
            Text(
                text = stringResource(Res.string.live_tv_epg_no_programs),
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.colors.textMuted,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 560.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 12.dp,
                    bottom = 28.dp,
                ),
            ) {
                items(
                    items = upcoming,
                    key = { program -> "${program.startMillis}:${program.title}" },
                ) { program ->
                    LiveTvEpgProgramRow(
                        program = program,
                        nowMillis = nowMillis,
                        // Only a programme that has not started yet can be reminded about.
                        hasReminder = "${channel.id}|${program.startMillis}" in reminderKeys,
                        onToggleReminder = if (program.startMillis > nowMillis) {
                            { onToggleReminder(program) }
                        } else {
                            null
                        },
                        hasRecording = liveTvRecordingId(channel.id, program.startMillis) in recordedKeys,
                        onRecord = onRecord?.let { record -> { record(program) } },
                        onProgrammeDetails = onProgrammeDetails?.let { details -> { details(program) } },
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveTvEpgProgramRow(
    program: LiveTvEpgProgram,
    nowMillis: Long,
    hasReminder: Boolean = false,
    onToggleReminder: (() -> Unit)? = null,
    hasRecording: Boolean = false,
    onRecord: (() -> Unit)? = null,
    onProgrammeDetails: (() -> Unit)? = null,
) {
    val tokens = MaterialTheme.nuvio
    val isLive = program.isAiringAt(nowMillis)
    var expanded by rememberSaveable(program.startMillis, program.title) { mutableStateOf(false) }
    val hasDescription = !program.description.isNullOrBlank()
    val marks = liveTvTitleMarks(program.title)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = if (isLive) tokens.colors.overlaySelected else tokens.colors.surface,
        shape = tokens.shapes.compactCard,
        border = if (isLive) null else BorderStroke(NuvioTokens.Border.thin, tokens.colors.borderSubtle),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (hasDescription) Modifier.clickable { expanded = !expanded } else Modifier)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = liveTvEpgTimeRange(program),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isLive) tokens.colors.accent else tokens.colors.textMuted,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                if (isLive) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .background(tokens.colors.accent.copy(alpha = 0.18f))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = stringResource(Res.string.live_tv_epg_on_now),
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.colors.accent,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                }
                if (marks.isNew) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .background(tokens.colors.success.copy(alpha = 0.18f))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = "NEW",
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.colors.success,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                }
                if (!program.category.isNullOrBlank()) {
                    Text(
                        text = program.category,
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.colors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
            }
            Text(
                // "LIVE:" / "(New)" are shown as tags above, not left in the title.
                text = marks.title,
                style = MaterialTheme.typography.titleSmall,
                color = tokens.colors.textPrimary,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            // The episode's own name ("Texas at LSU") and its number ("S2 E14"), as the
            // reference shows them under the show title.
            if (!program.subTitle.isNullOrBlank() || !program.episode.isNullOrBlank()) {
                Text(
                    text = listOfNotNull(
                        program.episode?.takeIf { it.isNotBlank() },
                        program.subTitle?.takeIf { it.isNotBlank() },
                    ).joinToString("  ·  "),
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.textMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (onRecord != null) {
                // A programme that is already being recorded cannot be scheduled
                // twice; showing the state rather than a dead button is the point.
                TextButton(
                    onClick = onRecord,
                    enabled = !hasRecording,
                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FiberManualRecord,
                        contentDescription = null,
                        tint = if (hasRecording) tokens.colors.accent else tokens.colors.textMuted,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(
                            if (hasRecording) {
                                Res.string.live_tv_recording_status_scheduled
                            } else {
                                Res.string.live_tv_recording_schedule
                            },
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (hasRecording) tokens.colors.accent else tokens.colors.textMuted,
                    )
                }
            }
            if (onProgrammeDetails != null) {
                TextButton(onClick = onProgrammeDetails, contentPadding = PaddingValues(0.dp)) {
                    Text(stringResource(Res.string.live_tv_epg_programme_details), style = MaterialTheme.typography.labelMedium)
                }
            }
            if (onToggleReminder != null) {
                TextButton(
                    onClick = onToggleReminder,
                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp),
                ) {
                    Icon(
                        imageVector = if (hasReminder) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsNone,
                        contentDescription = null,
                        tint = if (hasReminder) tokens.colors.accent else tokens.colors.textMuted,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(
                            if (hasReminder) Res.string.live_tv_reminder_remove else Res.string.live_tv_reminder_add,
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (hasReminder) tokens.colors.accent else tokens.colors.textMuted,
                    )
                }
            }
            if (isLive) {
                val minutesLeft = ((program.endMillis - nowMillis) / 60_000L).coerceAtLeast(1L).toInt()
                LiveTvEpgProgressBar(
                    progress = program.progressAt(nowMillis),
                    trackColor = tokens.colors.borderSubtle,
                    progressColor = tokens.colors.accent,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = stringResource(Res.string.live_tv_epg_minutes_left, minutesLeft),
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.colors.textMuted,
                    maxLines = 1,
                )
            }
            if (hasDescription) {
                Text(
                    text = program.description.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.textSecondary,
                    maxLines = if (expanded) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * The channel's own actions, behind a menu so they are reachable without a long press.
 *
 * Hiding a channel or its whole group is how a viewer cleans up a playlist that has far
 * more in it than they watch. It is the viewer's own list rather than the provider's, so
 * it lives beside favourites and survives a refresh.
 */
@Composable
private fun ChannelOverflowMenu(
    channel: LiveTvChannel,
    onHideChannel: () -> Unit,
    onHideGroup: ((String) -> Unit)?,
    onRenameChannel: ((String?) -> Unit)? = null,
    onRenumberChannel: ((Int?) -> Unit)? = null,
    onRenameGroup: ((String?) -> Unit)? = null,
    onCopyToGroup: (() -> Unit)? = null,
    onAssignEpg: (() -> Unit)? = null,
    onLogo: ((String?) -> Unit)? = null,
    onAddToMultiview: (() -> Unit)? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    // Typed as the interface on purpose: `mutableStateOf(None)` infers the object's own
    // type, and then the other cases cannot be assigned to it.
    var editing by remember { mutableStateOf<ChannelEditDialog>(ChannelEditDialog.None) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(
                imageVector = Icons.Rounded.MoreVert,
                contentDescription = stringResource(Res.string.live_tv_channel_actions),
                tint = MaterialTheme.nuvio.colors.textMuted,
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            if (onAddToMultiview != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(Res.string.live_tv_multiview_add_channel)) },
                    onClick = { expanded = false; onAddToMultiview() },
                )
            }
            if (onAssignEpg != null) {
                DropdownMenuItem(text = { Text(stringResource(Res.string.live_tv_assign_epg)) },
                    onClick = { expanded = false; onAssignEpg() })
            }
            if (onLogo != null) {
                DropdownMenuItem(text = { Text(stringResource(Res.string.live_tv_channel_logo)) },
                    onClick = { expanded = false; editing = ChannelEditDialog.Logo(channel.logoUrl.orEmpty()) })
            }
            if (onCopyToGroup != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(Res.string.live_tv_custom_group_copy_channel)) },
                    onClick = { expanded = false; onCopyToGroup() },
                )
            }
            if (onRenameChannel != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(Res.string.live_tv_rename_channel)) },
                    onClick = {
                        expanded = false
                        editing = ChannelEditDialog.Rename(channel.name)
                    },
                )
            }
            if (onRenumberChannel != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(Res.string.live_tv_channel_number)) },
                    onClick = {
                        expanded = false
                        editing = ChannelEditDialog.Number
                    },
                )
            }
            val group = channel.group?.trim().orEmpty()
            if (onHideGroup != null && group.isNotBlank()) {
                if (onRenameGroup != null) {
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.live_tv_rename_group)) },
                        onClick = {
                            expanded = false
                            editing = ChannelEditDialog.RenameGroup(group)
                        },
                    )
                }
                DropdownMenuItem(
                    text = { Text(stringResource(Res.string.live_tv_hide_group)) },
                    onClick = {
                        expanded = false
                        onHideGroup(group)
                    },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(Res.string.live_tv_hide_channel)) },
                onClick = {
                    expanded = false
                    onHideChannel()
                },
            )
        }
    }
    when (val dialog = editing) {
        ChannelEditDialog.None -> Unit
        is ChannelEditDialog.Rename -> ChannelTextPrompt(
            title = stringResource(Res.string.live_tv_rename_channel),
            label = stringResource(Res.string.live_tv_rename_channel_hint),
            initial = dialog.current,
            onDismiss = { editing = ChannelEditDialog.None },
            onConfirm = { value ->
                editing = ChannelEditDialog.None
                onRenameChannel?.invoke(value)
            },
        )
        is ChannelEditDialog.RenameGroup -> ChannelTextPrompt(
            title = stringResource(Res.string.live_tv_rename_group),
            label = stringResource(Res.string.live_tv_rename_group_hint),
            initial = dialog.current,
            onDismiss = { editing = ChannelEditDialog.None },
            onConfirm = { value ->
                editing = ChannelEditDialog.None
                onRenameGroup?.invoke(value)
            },
        )
        is ChannelEditDialog.Logo -> ChannelTextPrompt(
            title = stringResource(Res.string.live_tv_channel_logo),
            label = stringResource(Res.string.live_tv_channel_logo_url),
            initial = dialog.current,
            onDismiss = { editing = ChannelEditDialog.None },
            onConfirm = { value ->
                editing = ChannelEditDialog.None
                onLogo?.invoke(value)
            },
        )
        ChannelEditDialog.Number -> ChannelNumberPrompt(
            title = stringResource(Res.string.live_tv_channel_number),
            hint = stringResource(Res.string.live_tv_channel_number_hint),
            onDismiss = { editing = ChannelEditDialog.None },
            onConfirm = { value ->
                editing = ChannelEditDialog.None
                onRenumberChannel?.invoke(value)
            },
        )
    }
}

/** Which channel edit the menu has open; one value so two dialogs cannot show at once. */
private sealed interface ChannelEditDialog {
    data object None : ChannelEditDialog
    data class Rename(val current: String) : ChannelEditDialog
    data class RenameGroup(val current: String) : ChannelEditDialog
    data class Logo(val current: String) : ChannelEditDialog
    data object Number : ChannelEditDialog
}

/**
 * A one-line prompt. An empty answer clears the override rather than storing "", which
 * is how the reference reads it too: leaving the field blank means "use the provider's".
 */
@Composable
private fun ChannelTextPrompt(
    title: String,
    label: String,
    initial: String,
    onDismiss: () -> Unit,
    onConfirm: (String?) -> Unit,
) {
    var value by remember(initial) { mutableStateOf(initial) }
    DialogSurface(onDismissRequest = onDismiss, title = title) {
        OutlinedTextField(
            value = value,
            onValueChange = { value = it },
            label = { Text(label) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        DialogButtons {
            DialogButton(
                text = stringResource(Res.string.action_cancel),
                style = DialogButtonStyle.Secondary,
                onClick = onDismiss,
            )
            DialogButton(
                text = stringResource(Res.string.action_save),
                style = DialogButtonStyle.Primary,
                onClick = { onConfirm(value.trim().takeIf(String::isNotBlank)) },
            )
        }
    }
}

/** A channel number, which is digits only: it is dialled from a remote. */
@Composable
private fun ChannelNumberPrompt(
    title: String,
    hint: String,
    onDismiss: () -> Unit,
    onConfirm: (Int?) -> Unit,
) {
    var value by remember { mutableStateOf("") }
    DialogSurface(onDismissRequest = onDismiss, title = title) {
        OutlinedTextField(
            value = value,
            onValueChange = { typed -> value = typed.filter(Char::isDigit).take(5) },
            label = { Text(hint) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
        DialogButtons {
            DialogButton(
                text = stringResource(Res.string.action_cancel),
                style = DialogButtonStyle.Secondary,
                onClick = onDismiss,
            )
            DialogButton(
                text = stringResource(Res.string.action_save),
                style = DialogButtonStyle.Primary,
                onClick = { onConfirm(value.toIntOrNull()) },
            )
        }
    }
}
