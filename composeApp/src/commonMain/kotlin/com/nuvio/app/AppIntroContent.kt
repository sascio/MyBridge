package com.nuvio.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.settings.AppBrandWordmark
import com.nuvio.app.features.settings.AppIconOption
import com.nuvio.app.features.settings.AppIconRepository
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch

internal const val AppIntroMinDurationMs = 1300L
internal const val AppLaunchIntroMaxDurationMs = 5000L

@Composable
internal fun AppIntroContent(
    modifier: Modifier = Modifier,
    playIntro: Boolean = false,
    onIntroFinished: () -> Unit = {},
) {
    if (playIntro) {
        LaunchIntroContent(modifier = modifier, onIntroFinished = onIntroFinished)
        return
    }
    val contentAlpha = remember { Animatable(0f) }
    val contentScale = remember { Animatable(0.92f) }

    LaunchedEffect(Unit) {
        launch {
            contentAlpha.animateTo(1f, tween(durationMillis = 280, easing = FastOutSlowInEasing))
        }
        contentScale.animateTo(1f, tween(durationMillis = 420, easing = FastOutSlowInEasing))
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.nuvio.colors.background),
        contentAlignment = Alignment.Center,
    ) {
        val tokens = MaterialTheme.nuvio
        Column(
            modifier = Modifier.graphicsLayer {
                alpha = contentAlpha.value
                scaleX = contentScale.value
                scaleY = contentScale.value
            },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            StreamBridgeBrandLockup(showTagline = true)
            Spacer(modifier = Modifier.height(tokens.spacing.sectionGap))
            NuvioLoadingIndicator(color = tokens.colors.accent)
        }
    }
}

@Composable
private fun LaunchIntroContent(modifier: Modifier, onIntroFinished: () -> Unit) {
    val iconState by remember {
        AppIconRepository.ensureLoaded()
        AppIconRepository.state
    }.collectAsStateWithLifecycle()
    val launchIcon = if (isIos) AppIconOption.ORIGINAL else iconState.selected
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.nuvio.colors.background),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalLaunchIcon provides launchIcon) {
            LaunchAnimation(onFinished = onIntroFinished)
        }
    }
}
