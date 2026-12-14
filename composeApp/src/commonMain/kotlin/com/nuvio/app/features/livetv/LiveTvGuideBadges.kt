package com.nuvio.app.features.livetv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.nuvio

/**
 * The red of the LIVE tag. The reference keeps this fixed across every theme, and so do we:
 * LIVE has to read as LIVE even on a red-tinted accent.
 */
internal val LiveTvLiveRed = Color(0xFFE53935)

/**
 * A small rounded tag on a programme tile (LIVE, NEW).
 *
 * Ported from the reference `LiveTag()`.
 */
@Composable
internal fun LiveTvGuideTag(
    text: String,
    background: Color,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(3.dp))
            .background(background)
            .padding(horizontal = 4.dp, vertical = 1.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            maxLines = 1,
        )
    }
}

/**
 * The red dot shown on a programme that is being recorded, or is due to be.
 *
 * Ported from the reference `ProgramBlock`'s recording dot.
 */
@Composable
internal fun LiveTvGuideRecordingDot(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(9.dp)
            .clip(RoundedCornerShape(50))
            .background(LiveTvLiveRed),
    )
}

/**
 * The badges a programme tile carries, in the reference's order: recording dot, LIVE, episode,
 * NEW. Only what [width] has room for is drawn, so a short programme keeps its title instead of
 * collapsing into a row of tags.
 *
 * The reference gates each badge on the block's width (recording > 40dp, LIVE > 90dp, episode
 * and NEW > 150dp) because the guide's 30-minute blocks are narrow and a busy row would push the
 * title out entirely.
 */
@Composable
internal fun LiveTvGuideBadges(
    width: androidx.compose.ui.unit.Dp,
    live: Boolean,
    episode: String?,
    isNew: Boolean,
    recording: Boolean,
) {
    val tokens = MaterialTheme.nuvio
    if (recording && width > 40.dp) {
        LiveTvGuideRecordingDot()
    }
    if (live && width > 90.dp) {
        Box(Modifier.padding(start = if (recording && width > 40.dp) 6.dp else 0.dp)) {
            LiveTvGuideTag(
                text = "LIVE",
                background = LiveTvLiveRed,
                color = Color.White,
            )
        }
    }
    if (width > 150.dp) {
        // `?.let` with a @Composable body leaves R uninferable; a plain branch is clearer anyway.
        val episodeText = episode
        if (episodeText != null) {
            Text(
                text = episodeText,
                modifier = Modifier.padding(start = 6.dp),
                style = MaterialTheme.typography.labelSmall,
                color = tokens.colors.textMuted,
                maxLines = 1,
            )
        }
        if (isNew) {
            Box(Modifier.padding(start = 6.dp)) {
                LiveTvGuideTag(
                    text = "NEW",
                    background = tokens.colors.success,
                    color = Color.White,
                )
            }
        }
    }
}
