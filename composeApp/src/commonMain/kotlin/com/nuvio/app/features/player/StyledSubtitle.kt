package com.nuvio.app.features.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.max
import kotlin.math.sqrt

private const val TOP_SUBTITLE_INSET_FRACTION = 0.08f
private const val SIDE_SUBTITLE_INSET_FRACTION = 0.05f

@Composable
internal fun StyledSubtitleOverlay(cues: StyledSubtitleCues, style: SubtitleStyleState, modifier: Modifier = Modifier) {
    val fontFamily = rememberSubtitleFontFamily(style.appearance.fontId)
    if (cues.isEmpty) return
    BoxWithConstraints(modifier.fillMaxSize()) {
        val scale = (maxHeight / 360.dp).coerceAtMost(1f)
        val bottomInset = maxHeight * (0.0533f + style.bottomOffset.coerceIn(0, 200) / 1000f)
        val topInset = maxHeight * TOP_SUBTITLE_INSET_FRACTION
        val sideInset = maxWidth * SIDE_SUBTITLE_INSET_FRACTION
        cues.blocks.forEach { block ->
            val horizontalInset = 16.dp * scale + if (block.horizontal == SubtitleHorizontalPosition.CENTER) 0.dp else sideInset
            Box(
                Modifier.fillMaxSize().padding(
                    start = horizontalInset,
                    end = horizontalInset,
                    top = if (block.vertical == SubtitleVerticalPosition.TOP) topInset else 0.dp,
                    bottom = if (block.vertical == SubtitleVerticalPosition.BOTTOM) bottomInset else 0.dp,
                ),
                contentAlignment = block.alignment(),
            ) {
                StyledSubtitleText(
                    block.text, style, scale = scale, fontFamily = fontFamily, horizontal = block.horizontal,
                )
            }
        }
    }
}

private fun StyledSubtitleBlock.alignment(): Alignment = when (vertical) {
    SubtitleVerticalPosition.TOP -> when (horizontal) {
        SubtitleHorizontalPosition.START -> Alignment.TopStart
        SubtitleHorizontalPosition.CENTER -> Alignment.TopCenter
        SubtitleHorizontalPosition.END -> Alignment.TopEnd
    }
    SubtitleVerticalPosition.MIDDLE -> when (horizontal) {
        SubtitleHorizontalPosition.START -> Alignment.CenterStart
        SubtitleHorizontalPosition.CENTER -> Alignment.Center
        SubtitleHorizontalPosition.END -> Alignment.CenterEnd
    }
    SubtitleVerticalPosition.BOTTOM -> when (horizontal) {
        SubtitleHorizontalPosition.START -> Alignment.BottomStart
        SubtitleHorizontalPosition.CENTER -> Alignment.BottomCenter
        SubtitleHorizontalPosition.END -> Alignment.BottomEnd
    }
}

@Composable
internal fun StyledSubtitleText(
    text: String,
    style: SubtitleStyleState,
    modifier: Modifier = Modifier,
    scale: Float = 1f,
    fontFamily: FontFamily = rememberSubtitleFontFamily(style.appearance.fontId),
) {
    StyledSubtitleText(AnnotatedString(text), style, modifier, scale, fontFamily)
}

@Composable
internal fun StyledSubtitleText(
    text: AnnotatedString,
    style: SubtitleStyleState,
    modifier: Modifier = Modifier,
    scale: Float = 1f,
    fontFamily: FontFamily = rememberSubtitleFontFamily(style.appearance.fontId),
    horizontal: SubtitleHorizontalPosition = SubtitleHorizontalPosition.CENTER,
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(modifier) {
        val paddingX = with(density) { (8.dp * scale).toPx() }
        val paddingY = with(density) { (4.dp * scale).toPx() }
        val maxTextWidth = (constraints.maxWidth - paddingX * 2).toInt().coerceAtLeast(1)
        val textStyle = TextStyle(
            fontFamily = fontFamily,
            fontSize = (style.fontSizeSp * scale).sp,
            fontWeight = if (style.bold) FontWeight.Bold else FontWeight.Normal,
            textAlign = when (horizontal) {
                SubtitleHorizontalPosition.START -> TextAlign.Left
                SubtitleHorizontalPosition.CENTER -> TextAlign.Center
                SubtitleHorizontalPosition.END -> TextAlign.Right
            },
            textDirection = TextDirection.ContentOrLtr,
        )
        val textConstraints = Constraints(maxWidth = maxTextWidth)
        val textAlpha = style.textColor.alpha
        val fillText = text.mapColors { subtitleFileColor(it, textAlpha) }
        val layout = measurer.measure(text = fillText, style = textStyle, constraints = textConstraints)
        val outlineLayout = if (text.spanStyles.any { it.item.color.isSpecified }) {
            measurer.measure(text = text.mapColors { Color.Unspecified }, style = textStyle, constraints = textConstraints)
        } else {
            layout
        }
        val lineLeft = (0 until layout.lineCount).minOfOrNull { layout.getLineLeft(it) } ?: 0f
        val lineRight = (0 until layout.lineCount).maxOfOrNull { layout.getLineRight(it) } ?: 0f
        val textHeight = with(density) { (layout.size.height + paddingY * 2).toDp() }
        val radius = with(density) { (style.appearance.backgroundRadius.dp * scale).toPx() }
        val outline = with(density) { (style.outlineWidth.dp * scale).toPx() } / 2f
        val shadowSize = with(density) { (style.appearance.shadowSize.dp * scale).toPx() }
        Canvas(
            Modifier.fillMaxWidth().height(textHeight).semantics { this.text = text },
        ) {
            val (left, boxWidth, textLeft) = when (horizontal) {
                SubtitleHorizontalPosition.CENTER -> {
                    val width = layout.size.width + paddingX * 2
                    val boxLeft = (size.width - width) / 2f
                    Triple(boxLeft, width, boxLeft + paddingX)
                }
                SubtitleHorizontalPosition.START ->
                    Triple(0f, lineRight - lineLeft + paddingX * 2, paddingX - lineLeft)
                SubtitleHorizontalPosition.END -> {
                    val width = lineRight - lineLeft + paddingX * 2
                    Triple(size.width - width, width, size.width - paddingX - lineRight)
                }
            }
            val origin = Offset(textLeft, paddingY)
            drawRoundRect(
                color = style.backgroundColor,
                topLeft = Offset(left, 0f),
                size = androidx.compose.ui.geometry.Size(boxWidth, size.height),
                cornerRadius = CornerRadius(radius),
            )
            if (style.outlineEnabled && outline > 0) {
                drawText(
                    outlineLayout, color = style.outlineColor.copy(alpha = style.outlineColor.alpha * style.textColor.alpha),
                    topLeft = origin, drawStyle = Stroke(outline * 2), shadow = Shadow.None,
                )
            }
            drawText(
                layout, color = style.textColor, topLeft = origin, drawStyle = Fill,
                shadow = if (style.appearance.shadowEnabled) Shadow(
                    color = Color.Black.copy(alpha = style.appearance.shadowOpacity / 100f * style.textColor.alpha),
                    offset = Offset(shadowSize, shadowSize),
                    blurRadius = shadowSize * 2,
                ) else Shadow.None,
            )
        }
    }
}

/**
 * Overlay used by the libmpv surface and the full-screen player, where a single plain-text
 * subtitle is drawn on top of the video instead of a cue list.
 *
 * The video may letterbox inside the surface, so the text is laid out inside the fitted video
 * rectangle rather than the whole surface. `videoAspectRatio == 0f` means "unknown", in which
 * case the whole surface is used. Outline blur is handled by [StyledSubtitleText]'s parent
 * where the platform supports it; this variant keeps the legacy masked-shadow glow so the
 * effect looks the same on both paths.
 */
@Composable
internal fun StyledSubtitleOverlay(
    text: String,
    style: SubtitleStyleState,
    modifier: Modifier = Modifier,
    videoAspectRatio: Float = 0f,
    videoResizeMode: PlayerResizeMode = PlayerResizeMode.Fit,
) {
    val fontFamily = rememberSubtitleFontFamily(style.appearance.fontId)
    if (text.isBlank()) return
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxSize()) {
        val containerWidthPx = with(density) { maxWidth.toPx() }
        val containerHeightPx = with(density) { maxHeight.toPx() }
        val fittedVideoBounds = subtitleVideoBoundsPx(
            containerWidthPx = containerWidthPx,
            containerHeightPx = containerHeightPx,
            videoAspectRatio = videoAspectRatio,
            resizeMode = videoResizeMode,
        )
        val scale = (maxHeight / 360.dp).coerceAtMost(1f)
        val bottomInset = maxHeight * (0.0533f + style.bottomOffset.coerceIn(0, 200) / 1000f)
        val videoWidthPx = fittedVideoBounds?.width ?: containerWidthPx
        val videoHeightPx = fittedVideoBounds?.height ?: containerHeightPx
        val videoTopDp = with(density) { (fittedVideoBounds?.top ?: 0f).toDp() }
        val videoLeftDp = with(density) { (fittedVideoBounds?.left ?: 0f).toDp() }
        val availableWidthPx = fittedVideoBounds?.width ?: containerWidthPx

        Box(
            Modifier.fillMaxSize().padding(
                start = videoLeftDp + 16.dp * scale,
                end = videoLeftDp + 16.dp * scale,
                top = videoTopDp,
                bottom = bottomInset,
            ),
            contentAlignment = Alignment.BottomCenter,
        ) {
            StyledSubtitleGlowText(
                text = text,
                style = style,
                scale = scale,
                fontFamily = fontFamily,
                videoWidthPx = videoWidthPx,
                videoHeightPx = videoHeightPx,
                availableWidthPx = availableWidthPx,
            )
        }
    }
}

/**
 * Draws one plain-text subtitle with StreamBridge's background box, blurred outline glow and
 * drop shadow. Kept separate from [StyledSubtitleText] because the glow needs blur radii measured
 * against the real video size, which only the video surface knows.
 */
@Composable
private fun StyledSubtitleGlowText(
    text: String,
    style: SubtitleStyleState,
    scale: Float,
    fontFamily: FontFamily,
    videoWidthPx: Float,
    videoHeightPx: Float,
    availableWidthPx: Float,
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val paddingX = with(density) { (8.dp * scale).toPx() }
        val paddingY = with(density) { (4.dp * scale).toPx() }
        val availableWidth = availableWidthPx

        val outline = with(density) { (style.outlineWidth.dp * scale).toPx() }
        val outlineEnabled = style.outlineEnabled && outline > 0f
        val outlineBlur = style.appearance.outlineBlur.coerceIn(
            SUBTITLE_OUTLINE_BLUR_MIN,
            SUBTITLE_OUTLINE_BLUR_MAX,
        )
        val outlineBlurSigmaXPx = subtitleOutlineBlurSigmaXPx(outlineBlur, videoWidthPx)
        val outlineBlurSigmaYPx = subtitleOutlineBlurSigmaYPx(outlineBlur, videoHeightPx)
        val outlineBlurSigmaXDp = with(density) { outlineBlurSigmaXPx.toDp() }
        val outlineBlurSigmaYDp = with(density) { outlineBlurSigmaYPx.toDp() }
        val legacyBlurRadiusPx = sqrt(outlineBlurSigmaXPx * outlineBlurSigmaYPx)
        val useNativeBlur = supportsNativeSubtitleBlur()
        val blurBleedPx = if (outlineEnabled && outlineBlur > 0) {
            maxOf(outlineBlurSigmaXPx, outlineBlurSigmaYPx) * SUBTITLE_BLUR_OUTSET_SIGMAS
        } else {
            0f
        }
        val edgePaddingPx = if (outlineEnabled) outline + blurBleedPx else 0f
        val edgePadding = with(density) { edgePaddingPx.toDp() }

        val availableTextWidth = (availableWidth - paddingX * 2).coerceAtLeast(1f).toInt()
        val layout = measurer.measure(
            text = AnnotatedString(text),
            style = TextStyle(
                fontFamily = fontFamily,
                fontSize = (style.fontSizeSp * scale).sp,
                fontWeight = if (style.bold) FontWeight.Bold else FontWeight.Normal,
                textAlign = TextAlign.Center,
                textDirection = TextDirection.ContentOrLtr,
            ),
            constraints = Constraints(maxWidth = availableTextWidth),
        )
        val contentHeight = with(density) { (layout.size.height + paddingY * 2).toDp() }
        val contentWidth = layout.size.width.toFloat() + paddingX * 2
        val boxWidthPx = contentWidth + edgePaddingPx * 2
        val boxWidth = with(density) { boxWidthPx.toDp() }
        val left = with(density) { ((availableWidth - boxWidthPx) / 2f).toDp() }
        val origin = Offset(
            edgePaddingPx + paddingX,
            paddingY + edgePaddingPx,
        )
        val radius = with(density) { (style.appearance.backgroundRadius.dp * scale).toPx() }
        val shadowSize = with(density) { (style.appearance.shadowSize.dp * scale).toPx() }
        val shadowOpacity = style.appearance.shadowOpacity.coerceIn(0, 100) / 100f

        Box(
            Modifier.requiredWidth(boxWidth)
                .height(contentHeight + edgePadding * 2)
                .offset(x = left, y = edgePadding)
                .semantics { this.text = AnnotatedString(text) },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                drawRoundRect(
                    color = style.backgroundColor,
                    topLeft = Offset(edgePaddingPx, edgePaddingPx),
                    size = androidx.compose.ui.geometry.Size(
                        contentWidth,
                        (size.height - edgePaddingPx * 2).coerceAtLeast(0f),
                    ),
                    cornerRadius = CornerRadius(radius),
                )
            }

            if (style.appearance.shadowEnabled && shadowOpacity > 0f) {
                Canvas(Modifier.fillMaxSize()) {
                    // Tight, dense shadow gives the opacity control real visual weight.
                    drawText(
                        layout,
                        color = Color.Transparent,
                        topLeft = origin,
                        drawStyle = Fill,
                        shadow = Shadow(
                            color = Color.Black.copy(alpha = shadowOpacity),
                            offset = Offset(shadowSize * 0.55f, shadowSize * 0.55f),
                            blurRadius = (shadowSize * 0.35f).coerceAtLeast(0.5f),
                        ),
                    )
                    // A wider, lighter pass keeps the shadow soft without washing out its core.
                    drawText(
                        layout,
                        color = Color.Transparent,
                        topLeft = origin,
                        drawStyle = Fill,
                        shadow = Shadow(
                            color = Color.Black.copy(alpha = shadowOpacity * 0.45f),
                            offset = Offset(shadowSize, shadowSize),
                            blurRadius = shadowSize * 1.8f,
                        ),
                    )
                }
            }

            if (outlineEnabled) {
                val outlineBlurOpacity = subtitleOutlineBlurOpacity(outlineBlur)
                val outlineColor = style.outlineColor.copy(
                    alpha = style.outlineColor.alpha * style.textColor.alpha * outlineBlurOpacity,
                )
                if (outlineBlur > 0) {
                    if (useNativeBlur) {
                        Canvas(
                            Modifier.fillMaxSize().blur(
                                radiusX = outlineBlurSigmaXDp,
                                radiusY = outlineBlurSigmaYDp,
                                edgeTreatment = BlurredEdgeTreatment.Unbounded,
                            ),
                        ) {
                            drawText(
                                layout,
                                color = outlineColor,
                                topLeft = origin,
                                drawStyle = Stroke(outline * 2f),
                                shadow = Shadow.None,
                            )
                        }
                    } else {
                        val maskShadowColor = outlineColor.copy(
                            alpha = outlineColor.alpha.coerceAtMost(0.999f),
                        )
                        Canvas(Modifier.fillMaxSize()) {
                            drawText(
                                layout,
                                color = Color.Transparent,
                                topLeft = origin,
                                drawStyle = Stroke(outline * 2f),
                                shadow = Shadow(
                                    color = maskShadowColor,
                                    offset = Offset.Zero,
                                    blurRadius = legacyBlurRadiusPx,
                                ),
                            )
                        }
                    }
                } else {
                    Canvas(Modifier.fillMaxSize()) {
                        drawText(
                            layout,
                            color = outlineColor,
                            topLeft = origin,
                            drawStyle = Stroke(outline * 2f),
                            shadow = Shadow.None,
                        )
                    }
                }
            }

            Canvas(Modifier.fillMaxSize()) {
                drawText(
                    layout,
                    color = style.textColor,
                    topLeft = origin,
                    drawStyle = Fill,
                    shadow = Shadow.None,
                )
            }
        }
    }
}

internal fun subtitleFileColor(color: Color, textAlpha: Float): Color =
    color.copy(alpha = color.alpha * textAlpha)

private fun AnnotatedString.mapColors(transform: (Color) -> Color): AnnotatedString = buildAnnotatedString {
    append(this@mapColors.text)
    this@mapColors.spanStyles.forEach { range ->
        val color = range.item.color
        addStyle(
            if (color.isSpecified) range.item.copy(color = transform(color)) else range.item,
            range.start,
            range.end,
        )
    }
}

/**
 * The rectangle the video actually occupies inside `container`, honouring the resize mode, or
 * `null` when it fills the container (or the video size is not known yet).
 */
internal fun subtitleVideoBoundsPx(
    containerWidthPx: Float,
    containerHeightPx: Float,
    videoAspectRatio: Float,
    resizeMode: PlayerResizeMode,
): SubtitleVideoBounds? {
    if (videoAspectRatio <= 0f || containerWidthPx <= 0f || containerHeightPx <= 0f) return null
    val containerAspect = containerWidthPx / containerHeightPx
    return when (resizeMode) {
        // Fill stretches to the container and Zoom crops to fill it: in both cases the whole
        // container is covered by video, so there is nothing to inset.
        PlayerResizeMode.Fill, PlayerResizeMode.Zoom -> null
        PlayerResizeMode.Fit -> {
            if (max(containerAspect, videoAspectRatio) / minOf(containerAspect, videoAspectRatio) <= 1.0001f) {
                null
            } else if (videoAspectRatio > containerAspect) {
                val height = containerWidthPx / videoAspectRatio
                SubtitleVideoBounds(
                    left = 0f,
                    top = (containerHeightPx - height) / 2f,
                    width = containerWidthPx,
                    height = height,
                )
            } else {
                val width = containerHeightPx * videoAspectRatio
                SubtitleVideoBounds(
                    left = (containerWidthPx - width) / 2f,
                    top = 0f,
                    width = width,
                    height = containerHeightPx,
                )
            }
        }
    }
}

internal data class SubtitleVideoBounds(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
)
