package com.khaas.player.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** A small, one-shot entrance. Its coroutine is cancelled while Home is covered or moving off-screen. */
@Composable
fun Modifier.homeReveal(active: Boolean, delayMs: Long = 0L): Modifier {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(active) {
        if (!active || progress.value >= 1f) return@LaunchedEffect
        if (delayMs > 0L) delay(delayMs)
        progress.animateTo(1f, tween(620, easing = FastOutSlowInEasing))
    }
    return this.clipToBounds().graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * 12.dp.toPx()
    }
}
