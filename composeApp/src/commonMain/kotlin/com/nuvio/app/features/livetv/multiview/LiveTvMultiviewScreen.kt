package com.nuvio.app.features.livetv.multiview

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.livetv.LiveTvChannel
import com.nuvio.app.features.player.PlatformPlayerSurface
import com.nuvio.app.features.player.PlayerEngineController
import com.nuvio.app.features.player.PlayerResizeMode
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.live_tv_multiview_audio
import nuvio.composeapp.generated.resources.live_tv_multiview_remove
import nuvio.composeapp.generated.resources.live_tv_multiview_stream_error
import org.jetbrains.compose.resources.stringResource

/**
 * A grid of Live TV channels playing at once.
 *
 * Every tile owns its own player engine instance — the same
 * [PlatformPlayerSurface] the full player uses, given `liveStream = true` so each
 * tile gets live-specific buffering and recovery. Exactly one tile is audible;
 * the others are muted at the engine, so the grid costs decode time but only one
 * audio path.
 *
 * Tapping a silent tile moves the audio to it. Tapping the audible tile opens the
 * channel full screen, which is how a remote's "select" behaves on a focused tile.
 */
@Composable
fun LiveTvMultiviewScreen(
    state: LiveTvMultiviewState,
    onRequestAudio: (slot: Int) -> Unit,
    onOpenFullScreen: (LiveTvChannel) -> Unit,
    onRemoveTile: (slot: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Each arrangement has its own pane rectangles (see LiveTvMultiviewLayout), so two channels
    // get two usable windows instead of two letterboxed strips, and three do not waste a slot.
    val layout = LiveTvMultiviewLayout.forPaneCount(state.size)
    val bounds = liveTvMultiviewPaneBounds(layout)
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        val gap = 8.dp
        val width = maxWidth
        val height = maxHeight
        bounds.forEach { pane ->
            // A pane the arrangement has but no tile fills stays black: it is a slot the
            // viewer can still pick a channel for, not something to collapse.
            val tile = state.tiles.firstOrNull { it.slot == pane.id }
            Box(
                modifier = Modifier
                    .offset(
                        x = (width + gap) * pane.left,
                        y = (height + gap) * pane.top,
                    )
                    .size(
                        width = (width + gap) * (pane.right - pane.left) - gap,
                        height = (height + gap) * (pane.bottom - pane.top) - gap,
                    ),
            ) {
                if (tile != null) {
                    LiveTvMultiviewTileView(
                        tile = tile,
                        isAudible = tile.slot == state.audioSlot,
                        onSelect = {
                            if (tile.slot == state.audioSlot) {
                                onOpenFullScreen(tile.channel)
                            } else {
                                onRequestAudio(tile.slot)
                            }
                        },
                        onRemove = { onRemoveTile(tile.slot) },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveTvMultiviewTileView(
    tile: LiveTvMultiviewTile,
    isAudible: Boolean,
    onSelect: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var error by remember(tile.channel.id) { mutableStateOf<String?>(null) }
    var controller by remember(tile.channel.id) { mutableStateOf<PlayerEngineController?>(null) }

    // Muting is a controller call, so it is applied whenever either the controller
    // arrives or the audible tile changes — not once at composition.
    LaunchedEffect(controller, isAudible) {
        controller?.setMuted(!isAudible)
    }
    DisposableEffect(tile.channel.id) {
        onDispose { controller?.setMuted(true) }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black),
    ) {
        // Keyed on the channel so a slot that is swapped to another channel gets
        // a fresh engine rather than replaying the previous stream.
        key(tile.channel.id) {
            PlatformPlayerSurface(
                sourceUrl = tile.channel.streamUrl,
                sourceHeaders = tile.channel.headers,
                streamType = tile.channel.streamType,
                modifier = Modifier.fillMaxSize(),
                playWhenReady = true,
                liveStream = true,
                resizeMode = PlayerResizeMode.Fit,
                onControllerReady = { controller = it },
                onSnapshot = {},
                onError = { error = it },
            )
        }

        if (error != null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(8.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(Res.string.live_tv_multiview_stream_error),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.85f),
                )
            }
        }

        // Bottom strip: which tile is audible, and the channel name.
        Surface(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(6.dp),
            shape = RoundedCornerShape(8.dp),
            color = Color.Black.copy(alpha = 0.62f),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = if (isAudible) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff,
                    contentDescription = stringResource(Res.string.live_tv_multiview_audio),
                    tint = if (isAudible) Color.White else Color.White.copy(alpha = 0.55f),
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = tile.channel.name,
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    fontWeight = if (isAudible) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // The close button is drawn above the tap target so closing a tile never
        // opens it full screen instead.
        Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = stringResource(Res.string.live_tv_multiview_remove),
            tint = Color.White,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp)
                .clip(RoundedCornerShape(99.dp))
                .background(Color.Black.copy(alpha = 0.55f))
                .clickable(onClick = onRemove)
                .padding(5.dp)
                .size(16.dp),
        )

        // Tap target for select, beneath the close button.
        Box(
            modifier = Modifier
                .matchParentSize()
                .padding(top = 36.dp)
                .clickable(onClick = onSelect),
        )
    }
}
