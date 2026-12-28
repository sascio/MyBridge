package com.nuvio.app.features.livetv.multiview

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.livetv.LiveTvChannel
import com.nuvio.app.features.player.PlatformPlayerSurface
import com.nuvio.app.features.player.PlayerEngineController
import com.nuvio.app.features.player.PlayerResizeMode
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal expect fun rememberMultiviewCanPlayAudio(): Boolean

/** Each pane owns an engine, but the grid owns the audio session and system controls. */
@Composable
fun LiveTvMultiviewScreen(
    state: LiveTvMultiviewState,
    onRequestAudio: (slot: Int) -> Unit,
    onOpenFullScreen: (LiveTvChannel) -> Unit,
    onRemoveTile: (slot: Int) -> Unit,
    modifier: Modifier = Modifier,
    onAdd: (() -> Unit)? = null,
    onReplace: ((Int) -> Unit)? = null,
    onRetry: ((Int) -> Unit)? = null,
    onCycleAudio: (() -> Unit)? = null,
    onClose: (() -> Unit)? = null,
    onBack: (() -> Unit)? = null,
    tuning: Boolean = false,
    onTileControllerReady: (Int, PlayerEngineController) -> Unit = { _, _ -> },
) {
    var chosenLayout by rememberSaveable { mutableStateOf<LiveTvMultiviewLayout?>(null) }
    var layoutMenu by remember { mutableStateOf(false) }
    val layout = chosenLayout?.takeIf { it.paneCount >= state.size }
        ?: LiveTvMultiviewLayout.forPaneCount(state.size.coerceAtLeast(2))
    val bounds = liveTvMultiviewPaneBounds(layout)
    val audioPermitted = rememberMultiviewCanPlayAudio()
    Column(modifier.fillMaxSize().background(Color.Black)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(Res.string.action_back), tint = Color.White)
            }
            Text(stringResource(Res.string.live_tv_multiview_title), color = Color.White, fontWeight = FontWeight.SemiBold)
            Box {
                TextButton(onClick = { layoutMenu = true }) { Text(stringResource(Res.string.live_tv_multiview_layout)) }
                DropdownMenu(expanded = layoutMenu, onDismissRequest = { layoutMenu = false }) {
                    LiveTvMultiviewLayout.entries.filter { it.paneCount >= state.size && it.paneCount >= 2 }.forEach { option ->
                        DropdownMenuItem(text = { Text((if (layout == option) "✓ " else "") + multiviewLayoutName(option)) },
                            onClick = { layoutMenu = false; chosenLayout = option })
                    }
                }
            }
            if (onAdd != null && !state.isFull) TextButton(onClick = onAdd, enabled = !tuning) {
                Text(stringResource(Res.string.live_tv_multiview_add_channel))
            }
            if (onCycleAudio != null && state.size >= 2) TextButton(onClick = onCycleAudio) {
                Text(stringResource(Res.string.live_tv_multiview_next_audio))
            }
            if (onClose != null) IconButton(onClick = onClose) {
                Icon(Icons.Rounded.Close, stringResource(Res.string.live_tv_multiview_end), tint = Color.White)
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(4.dp)) {
            val gap = 6.dp
            val width = maxWidth
            val height = maxHeight
            bounds.forEach { pane ->
                // Stable slot identities can have holes after removal. Render by ordered
                // position but keep callback and engine identities tied to the slot.
                val tile = state.tiles.getOrNull(pane.id)
                key(tile?.slot ?: "empty-${pane.id}") {
                    val position = Modifier.offset(x = (width + gap) * pane.left, y = (height + gap) * pane.top)
                        .size(width = ((width + gap) * (pane.right - pane.left) - gap).coerceAtLeast(0.dp),
                            height = ((height + gap) * (pane.bottom - pane.top) - gap).coerceAtLeast(0.dp))
                    if (tile != null) {
                        LiveTvMultiviewTileView(tile, tile.slot == state.audioSlot, audioPermitted,
                            onSelect = { if (tile.slot == state.audioSlot) onOpenFullScreen(tile.channel) else onRequestAudio(tile.slot) },
                            onFullscreen = { onOpenFullScreen(tile.channel) },
                            onAudio = { onRequestAudio(tile.slot) },
                            onRemove = { onRemoveTile(tile.slot) },
                            onReplace = onReplace?.takeUnless { tuning }?.let { { it(tile.slot) } },
                            onRetry = onRetry?.takeUnless { tuning }?.let { { it(tile.slot) } },
                            onControllerReady = { onTileControllerReady(tile.slot, it) },
                            modifier = position,
                        )
                    } else {
                        Box(position.clip(RoundedCornerShape(12.dp)).background(Color(0xFF1D1D1D))
                            .clickable(enabled = onAdd != null && !tuning) { onAdd?.invoke() }, contentAlignment = Alignment.Center) {
                            Text(stringResource(Res.string.live_tv_multiview_empty_slot), color = Color.White,
                                style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(8.dp))
                        }
                    }
                }
            }
            if (tuning) CircularProgressIndicator(Modifier.align(Alignment.Center))
        }
    }
}

@Composable
private fun LiveTvMultiviewTileView(
    tile: LiveTvMultiviewTile,
    isAudible: Boolean,
    audioPermitted: Boolean,
    onSelect: () -> Unit,
    onFullscreen: () -> Unit,
    onAudio: () -> Unit,
    onRemove: () -> Unit,
    onReplace: (() -> Unit)?,
    onRetry: (() -> Unit)?,
    onControllerReady: (PlayerEngineController) -> Unit,
    modifier: Modifier = Modifier,
) {
    var failed by remember(tile.channel, tile.tuneRevision) { mutableStateOf(false) }
    var loading by remember(tile.channel, tile.tuneRevision) { mutableStateOf(true) }
    var menu by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val tileLabel = stringResource(Res.string.live_tv_multiview_select_tile, tile.channel.name)
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(Color.Black)) {
        key(tile.channel.id, tile.tuneRevision) {
            PlatformPlayerSurface(
                sourceUrl = tile.channel.streamUrl, sourceHeaders = tile.channel.headers, streamType = tile.channel.streamType,
                modifier = Modifier.fillMaxSize(), playWhenReady = true, liveStream = true, resizeMode = PlayerResizeMode.Fit,
                multiviewMuted = !isAudible || !audioPermitted, playbackDrm = tile.channel.drm, onControllerReady = onControllerReady,
                onSnapshot = { loading = it.isLoading; if (it.isEnded) failed = true }, onError = { failed = it != null },
            )
        }
        val focusColor = MaterialTheme.colorScheme.primary
        Box(Modifier.matchParentSize()
            .then(if (focused) Modifier.border(3.dp, focusColor, RoundedCornerShape(12.dp)) else Modifier)
            .semantics { contentDescription = tileLabel }
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onSelect))
        if (failed) {
            Column(Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = .8f)).padding(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(Res.string.live_tv_multiview_stream_error), color = Color.White, style = MaterialTheme.typography.labelSmall)
                if (onRetry != null) TextButton(onClick = onRetry) { Text(stringResource(Res.string.action_retry)) }
            }
        } else if (loading) CircularProgressIndicator(Modifier.align(Alignment.Center).size(24.dp))
        Surface(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(4.dp), shape = RoundedCornerShape(8.dp),
            color = Color.Black.copy(alpha = .65f)) {
            Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                val audioLabel = stringResource(if (isAudible) Res.string.live_tv_multiview_audio_current else Res.string.live_tv_multiview_audio_choose, tile.channel.name)
                IconButton(onClick = onAudio, modifier = Modifier.size(38.dp)) {
                    Icon(if (isAudible) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff, audioLabel, tint = Color.White)
                }
                Text(tile.channel.name, Modifier.weight(1f).clickable(onClick = onSelect), color = Color.White,
                    style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box {
                    IconButton(onClick = { menu = true }, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.Rounded.MoreVert, stringResource(Res.string.live_tv_multiview_tile_actions, tile.channel.name), tint = Color.White)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(Res.string.live_tv_multiview_fullscreen)) },
                            onClick = { menu = false; onFullscreen() })
                        if (onReplace != null) DropdownMenuItem(text = { Text(stringResource(Res.string.live_tv_multiview_replace)) },
                            onClick = { menu = false; onReplace() })
                        DropdownMenuItem(text = { Text(stringResource(Res.string.live_tv_multiview_remove)) },
                            onClick = { menu = false; onRemove() })
                    }
                }
            }
        }
    }
}

@Composable
private fun multiviewLayoutName(layout: LiveTvMultiviewLayout): String = stringResource(when (layout) {
    LiveTvMultiviewLayout.ONE -> Res.string.live_tv_multiview_layout_one
    LiveTvMultiviewLayout.TWO -> Res.string.live_tv_multiview_layout_two
    LiveTvMultiviewLayout.TWO_STACKED -> Res.string.live_tv_multiview_layout_stacked
    LiveTvMultiviewLayout.THREE -> Res.string.live_tv_multiview_layout_three
    LiveTvMultiviewLayout.THREE_WIDE_TOP -> Res.string.live_tv_multiview_layout_three_wide_top
    LiveTvMultiviewLayout.THREE_BIG_LEFT -> Res.string.live_tv_multiview_layout_big_left
    LiveTvMultiviewLayout.FOUR -> Res.string.live_tv_multiview_layout_four
    LiveTvMultiviewLayout.FOUR_WIDE_TOP -> Res.string.live_tv_multiview_layout_four_wide_top
})
