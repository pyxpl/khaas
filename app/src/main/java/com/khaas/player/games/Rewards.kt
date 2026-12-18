package com.khaas.player.games

import android.content.Context
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color

/** Saves the score if it beats the record for these settings. Returns (is a new best, line to show). */
internal fun recordBest(ctx: Context, key: String, score: Int): Pair<Boolean, String> {
    val sp = ctx.getSharedPreferences("khaas_games", Context.MODE_PRIVATE)
    val old = if (sp.contains(key)) sp.getInt(key, 0) else null
    if (old == null || score > old) {
        sp.edit().putInt(key, score).apply()
        return if (old == null) false to "First record set: $score. Now beat it!" else true to "🏆 New personal best! (was $old)"
    }
    val gap = old - score
    return false to when {
        gap == 0 -> "You tied your best of $old. One more point!"
        gap <= 5 -> "So close! Only $gap point${if (gap == 1) "" else "s"} short of your best ($old)"
        else -> "Your best: $old"
    }
}

/** One short burst, then it draws nothing and costs nothing. */
@Composable
internal fun Confetti() {
    val t = remember { Animatable(0f) }
    LaunchedEffect(Unit) { t.animateTo(1f, tween(2200, easing = LinearEasing)) }
    val colors = listOf(Color(0xFFFFC857), Color(0xFF4ADE80), Color(0xFF8B7CFF), Color(0xFFFF6FAE))
    Canvas(Modifier.fillMaxSize()) {
        val p = t.value
        if (p >= 1f) return@Canvas
        for (i in 0 until 60) {
            val x = size.width * ((i * 37 % 60) / 60f) + kotlin.math.sin(p * 9f + i) * 30f
            val y = -40f + p * size.height * (0.6f + (i * 17 % 10) / 12f)
            drawRect(colors[i % 4].copy(alpha = 1f - p), Offset(x, y), Size(18f, 10f))
        }
    }
}
