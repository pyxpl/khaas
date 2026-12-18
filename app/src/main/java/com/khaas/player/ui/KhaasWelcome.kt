package com.khaas.player.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/** Short launch greeting: a little crew of stick people bounce in and wave before the player appears. */
@Composable
fun KhaasWelcomeOverlay(
    preload: suspend () -> Unit = {},
    onReady: () -> Unit = {},
    onFinished: () -> Unit
) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        // Prepare Home's first-frame data while the existing welcome animation is already playing.
        val loading = launch { runCatching { preload() } }
        progress.animateTo(
            targetValue = 0.80f,
            animationSpec = tween(durationMillis = 1700, easing = FastOutSlowInEasing)
        )
        // Allow a small grace period, but never turn a slow device / first database open into a long splash.
        withTimeoutOrNull(300L) { loading.join() }
        if (loading.isActive) loading.cancel()
        onReady()
        progress.animateTo(1f, tween(durationMillis = 400, easing = FastOutSlowInEasing))
        delay(100)
        onFinished()
    }

    val p = progress.value
    val titleAlpha = ((p - 0.30f) / 0.42f).coerceIn(0f, 1f)
    Box(
        Modifier.fillMaxSize().background(Color(0xFF080B13)).graphicsLayer {
            alpha = (1f - ((p - 0.86f) / 0.14f).coerceIn(0f, 1f)).coerceIn(0f, 1f)
        },
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Canvas(Modifier.fillMaxWidth().height(140.dp)) {
                drawKhaasWelcomeCrew(p)
            }
            Spacer(Modifier.height(7.dp))
            Text(
                text = "KHAAS",
                modifier = Modifier.graphicsLayer {
                    alpha = titleAlpha
                    translationY = (1f - titleAlpha) * 9.dp.toPx()
                },
                color = Color(0xFFFFF4DF),
                fontSize = 31.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 5.sp,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "For Khaas people. For Khaas music.",
                modifier = Modifier.graphicsLayer { alpha = (titleAlpha * 0.88f).coerceIn(0f, 1f) },
                color = Color(0xFFC9C1B1),
                fontSize = 12.sp,
                letterSpacing = 0.35.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}

/** [loop] = the crew stays on stage and keeps dancing (used while Khaas prepares its animations); [progress] is then just a running time. */
internal fun DrawScope.drawKhaasWelcomeCrew(progress: Float, loop: Boolean = false) {
    val unit = min(size.width / 360f, size.height / 170f)
    if (unit <= 0f) return
    val centers = floatArrayOf(36f, 108f, 180f, 252f, 324f)
    val cream = Color(0xFFFFF4DF)
    val gold = Color(0xFFFFC979)
    val mint = Color(0xFFB9D9D0)
    val palette = arrayOf(cream, gold, cream, mint, cream)
    val floor = size.height * 0.82f
    val lineWidth = 2.45f * unit
    val crowdFade = if (loop) 1f else (1f - ((progress - 0.68f) / 0.22f).coerceIn(0f, 1f)).coerceIn(0f, 1f)

    centers.forEachIndexed { index, baseX ->
        val enter = if (loop) 1f else ((progress - index * 0.075f) / 0.40f).coerceIn(0f, 1f)
        if (enter <= 0.01f) return@forEachIndexed

        val x = size.width * (baseX / 360f)
        val wave = sin((progress * 5.6f + index * 0.73f) * PI.toFloat())
        val bob = (1f - enter) * 33f * unit + (0.5f + 0.5f * sin((progress * 4.5f + index) * PI.toFloat())) * 3.5f * unit * enter
        val headY = floor - 47f * unit - bob
        val color = palette[index].copy(alpha = enter * crowdFade)
        val headR = 4.8f * unit
        val shoulder = Offset(x, headY + 9.5f * unit)
        val hip = Offset(x, headY + 29f * unit)

        // Head and torso.
        drawCircle(color, radius = headR, center = Offset(x, headY))
        drawLine(color, shoulder, hip, strokeWidth = lineWidth, cap = StrokeCap.Round)

        // One arm waves overhead; the other opens out in a welcoming pose.
        val waveSide = if (index % 2 == 0) -1f else 1f
        val waveElbow = Offset(x + waveSide * 7.8f * unit, headY + (5f + wave * 1.6f) * unit)
        val waveHand = Offset(x + waveSide * (13f + wave * 1.2f) * unit, headY - (2f + wave * 2.2f) * unit)
        drawLine(color, shoulder, waveElbow, strokeWidth = lineWidth, cap = StrokeCap.Round)
        drawLine(color, waveElbow, waveHand, strokeWidth = lineWidth, cap = StrokeCap.Round)

        val openElbow = Offset(x - waveSide * 7f * unit, headY + 16f * unit)
        val openHand = Offset(x - waveSide * 14f * unit, headY + (20f + wave * 0.8f) * unit)
        drawLine(color, shoulder, openElbow, strokeWidth = lineWidth, cap = StrokeCap.Round)
        drawLine(color, openElbow, openHand, strokeWidth = lineWidth, cap = StrokeCap.Round)

        // Small bouncing steps.
        val step = sin((progress * 5.0f + index * 0.55f) * PI.toFloat()) * 2.4f * unit * enter
        drawLine(color, hip, Offset(x - 7.5f * unit, floor - step), strokeWidth = lineWidth, cap = StrokeCap.Round)
        drawLine(color, hip, Offset(x + 7.5f * unit, floor + step), strokeWidth = lineWidth, cap = StrokeCap.Round)

        // A tiny bright hand detail gives the waving gesture a readable finish.
        drawCircle(gold.copy(alpha = enter * crowdFade), radius = 1.25f * unit, center = waveHand)
    }

    if (!loop) drawKhaasMarkReveal(progress)
}

/** The welcoming crew gathers into the Khaas stickman-K mark at the end of the greeting. */
private fun DrawScope.drawKhaasMarkReveal(progress: Float) {
    val appear = ((progress - 0.68f) / 0.32f).coerceIn(0f, 1f)
    if (appear <= 0.01f) return
    val scale = min(size.width / 132f, size.height / 108f) * (0.90f + 0.10f * appear)
    val x0 = size.width * 0.5f - 54f * scale
    val y0 = size.height * 0.5f - 54f * scale
    val color = Color(0xFFFFF4DF).copy(alpha = appear)
    val w = 7.5f * scale
    drawCircle(color, radius = 8f * scale, center = Offset(x0 + 34f * scale, y0 + 23f * scale))
    drawLine(color, Offset(x0 + 34f * scale, y0 + 34f * scale), Offset(x0 + 34f * scale, y0 + 83f * scale), strokeWidth = w, cap = StrokeCap.Round)
    drawLine(color, Offset(x0 + 34f * scale, y0 + 57f * scale), Offset(x0 + 79f * scale, y0 + 29f * scale), strokeWidth = w, cap = StrokeCap.Round)
    drawLine(color, Offset(x0 + 34f * scale, y0 + 57f * scale), Offset(x0 + 79f * scale, y0 + 86f * scale), strokeWidth = w, cap = StrokeCap.Round)
}
