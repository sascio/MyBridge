package com.nuvio.app.features.livetv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.nuvio
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.live_tv_button_play
import nuvio.composeapp.generated.resources.live_tv_epg_now
import nuvio.composeapp.generated.resources.live_tv_filter_favorites
import nuvio.composeapp.generated.resources.live_tv_multiview_title
import nuvio.composeapp.generated.resources.live_tv_section_guide
import org.jetbrains.compose.resources.stringResource

/**
 * Compact Now & Next hero card shown at the top of the Live TV Channels list.
 *
 * Adapted from Nuvio-One-M `NowNextHero` (`LiveTvNowNext.kt`) for Compose Multiplatform
 * using StreamBridge theme tokens so Android and iOS render identically.
 */
@Composable
internal fun LiveTvNowNextHero(
    channel: LiveTvChannel,
    program: LiveTvEpgProgram?,
    categoryName: String,
    nowMillis: Long,
    isFavorite: Boolean,
    onWatch: () -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenGuide: () -> Unit,
    onMultiview: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val tokens = MaterialTheme.nuvio
    val accent = tokens.colors.accent
    val progress = program?.progressAt(nowMillis)?.coerceIn(0f, 1f) ?: 0f
    val shape = RoundedCornerShape(18.dp)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 2.dp)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(
                        accent.copy(alpha = 0.22f),
                        tokens.colors.surface,
                    ),
                ),
            )
            .border(NuvioTokens.Border.thin, tokens.colors.borderSubtle, shape)
            .clickable(onClick = onWatch)
            .padding(14.dp),
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LiveTvMonogramLogo(
                    channel = channel,
                    modifier = Modifier.size(54.dp),
                    shape = RoundedCornerShape(13.dp),
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "${stringResource(Res.string.live_tv_epg_now).uppercase()} · ${channel.name.uppercase()}",
                        color = accent,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = program?.let(::liveTvProgramDisplayTitle) ?: categoryName,
                        color = tokens.colors.textPrimary,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val heroSubtitle = if (program != null) {
                        "${formatLiveTvEpgTime(program.startMillis)} – ${formatLiveTvEpgTime(program.endMillis)}"
                    } else {
                        channel.playlistName?.takeIf(String::isNotBlank)
                    }
                    if (heroSubtitle != null) {
                        Text(
                            text = heroSubtitle,
                            color = tokens.colors.textMuted,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Button(
                    onClick = onWatch,
                    shape = RoundedCornerShape(99.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = tokens.colors.textPrimary,
                        contentColor = tokens.colors.background,
                    ),
                ) {
                    Text(
                        text = stringResource(Res.string.live_tv_button_play),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
            }
            if (program != null) {
                Spacer(Modifier.height(10.dp))
                LiveTvEpgProgressBar(
                    progress = progress,
                    trackColor = tokens.colors.borderSubtle,
                    progressColor = accent,
                    modifier = Modifier.fillMaxWidth().height(4.dp),
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LiveTvHeroQuickChip(
                    label = stringResource(Res.string.live_tv_filter_favorites),
                    selected = isFavorite,
                    leadingIcon = {
                        Icon(
                            imageVector = if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = if (isFavorite) Color.White else tokens.colors.warning,
                        )
                    },
                    onClick = onToggleFavorite,
                )
                if (onMultiview != null) {
                    LiveTvHeroQuickChip(
                        label = stringResource(Res.string.live_tv_multiview_title),
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.GridView,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = tokens.colors.textSecondary,
                            )
                        },
                        onClick = onMultiview,
                    )
                }
                LiveTvHeroQuickChip(
                    label = "${stringResource(Res.string.live_tv_section_guide)} ›",
                    onClick = onOpenGuide,
                )
            }
        }
    }
}

@Composable
private fun LiveTvHeroQuickChip(
    label: String,
    selected: Boolean = false,
    leadingIcon: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val shape = RoundedCornerShape(9.dp)
    Row(
        modifier = Modifier
            .clip(shape)
            .background(if (selected) tokens.colors.accent else tokens.colors.surfaceCard)
            .border(
                width = NuvioTokens.Border.thin,
                color = if (selected) tokens.colors.accent else tokens.colors.borderSubtle,
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingIcon != null) leadingIcon()
        Text(
            text = label,
            color = if (selected) Color.White else tokens.colors.textPrimary,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Channel logo tile with a clean two-letter monogram fallback matching Nuvio-One-M. */
@Composable
internal fun LiveTvMonogramLogo(
    channel: LiveTvChannel,
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(8.dp),
) {
    val tokens = MaterialTheme.nuvio
    Box(
        modifier = modifier
            .clip(shape)
            .background(tokens.colors.surfaceCard)
            .border(NuvioTokens.Border.thin, tokens.colors.borderSubtle, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (!channel.logoUrl.isNullOrBlank()) {
            AsyncImage(
                model = channel.logoUrl,
                contentDescription = null,
                modifier = Modifier.fillMaxSize().padding(5.dp),
                contentScale = ContentScale.Fit,
            )
        } else {
            val monogram = channel.name
                .trim()
                .filter { it.isLetterOrDigit() }
                .take(2)
                .uppercase()
                .ifEmpty { "TV" }
            Text(
                text = monogram,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = tokens.colors.textMuted,
                maxLines = 1,
            )
        }
    }
}

/** Detects whole-word resolution badges (`4K`, `UHD`, `FHD`, `HD`, `SD`) from a channel name. */
internal fun liveTvQualityBadge(channelName: String): String? = when {
    Quality4kRegex.containsMatchIn(channelName) -> "4K"
    QualityFhdRegex.containsMatchIn(channelName) -> "FHD"
    QualityHdRegex.containsMatchIn(channelName) -> "HD"
    QualitySdRegex.containsMatchIn(channelName) -> "SD"
    else -> null
}

private val Quality4kRegex = Regex("""(?i)(?:^|[^a-z0-9])(4k|uhd|2160p)(?:$|[^a-z0-9])""")
private val QualityFhdRegex = Regex("""(?i)(?:^|[^a-z0-9])(fhd|1080p|1080i)(?:$|[^a-z0-9])""")
private val QualityHdRegex = Regex("""(?i)(?:^|[^a-z0-9])(hd|720p)(?:$|[^a-z0-9])""")
private val QualitySdRegex = Regex("""(?i)(?:^|[^a-z0-9])(sd|480p)(?:$|[^a-z0-9])""")
