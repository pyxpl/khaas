package com.khaas.player.ui

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Paint as AndroidPaint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Lens Glass backdrop. The three soft lights are baked once into small sprites (see [AuroraSprites]); every tick the app only
 * moves them with a texture draw. Until the sprites are ready (a few milliseconds, first start of an install only) the same
 * gradients are drawn with reusable native shaders, exactly as before.
 */
@Composable fun LensAurora(animate: Boolean, modifier: Modifier = Modifier) {
    val phase = remember { mutableFloatStateOf(0.15f) }
    val visible = AppState.foreground
    val active = animate && visible && !AppState.playerOpen && !AppState.reelOpen
    LaunchedEffect(active) {
        if (active) while (true) { delay(100); phase.floatValue += 1f / (60f * 15f) * 1.5f }
    }
    val dark = LocalDark.current
    val ctx = LocalContext.current.applicationContext
    var sprites by remember(dark) { mutableStateOf(AuroraSprites.cached(dark)) }
    LaunchedEffect(dark) {
        if (sprites == null) sprites = withContext(Dispatchers.Default) { AuroraSprites.get(ctx, dark) }
    }
    val k = if (dark) 1f else 0.55f
    Box(modifier.fillMaxSize().drawWithCache {
        val blueShader = RadialGradientShader(0xFF3E7BFF.toInt(), 0.24f * k)
        val purpleShader = RadialGradientShader(0xFF8A5CFF.toInt(), 0.18f * k)
        val tealShader = RadialGradientShader(0xFF19D3C5.toInt(), 0.16f * k)
        val big = maxOf(size.width, size.height)
        val bitmapPaint = AndroidPaint(AndroidPaint.FILTER_BITMAP_FLAG)
        val dst = RectF()
        onDrawBehind {
            val w = size.width; val h = size.height
            val a = phase.floatValue * 2f * PI.toFloat()
            val canvas = drawContext.canvas.nativeCanvas
            val save = canvas.save()
            try {
                val bx = w * (0.20f + 0.22f * sin(a)); val by = h * (0.16f + 0.10f * cos(a * 0.7f))
                val px = w * (0.82f + 0.14f * cos(a * 0.8f + 1.3f)); val py = h * (0.52f + 0.16f * sin(a * 0.6f + 0.4f))
                val tx = w * (0.45f + 0.25f * sin(a * 0.5f + 2.4f)); val ty = h * (0.90f + 0.07f * cos(a + 0.9f))
                val s = sprites
                if (s != null) {
                    sprite(canvas, s.blue, bx, by, big * 0.62f, dst, bitmapPaint)
                    sprite(canvas, s.purple, px, py, big * 0.55f, dst, bitmapPaint)
                    sprite(canvas, s.teal, tx, ty, big * 0.60f, dst, bitmapPaint)
                } else {
                    blueShader.draw(canvas, w, h, bx, by, big * 0.62f)
                    purpleShader.draw(canvas, w, h, px, py, big * 0.55f)
                    tealShader.draw(canvas, w, h, tx, ty, big * 0.60f)
                }
            } finally { canvas.restoreToCount(save) }
        }
    })
}

private fun sprite(canvas: android.graphics.Canvas, bmp: Bitmap, cx: Float, cy: Float, r: Float, dst: RectF, paint: AndroidPaint) {
    dst.set(cx - r, cy - r, cx + r, cy + r)
    canvas.drawBitmap(bmp, null, dst, paint)
}

private class RadialGradientShader(color: Int, alpha: Float) {
    private val matrix = Matrix()
    private val shader = RadialGradient(
        0f, 0f, 1f,
        intArrayOf((color and 0x00FFFFFF) or (((alpha * 255).toInt() and 255) shl 24), android.graphics.Color.TRANSPARENT),
        floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
    )
    private val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply { this.shader = this@RadialGradientShader.shader }

    fun draw(canvas: android.graphics.Canvas, width: Float, height: Float, cx: Float, cy: Float, radius: Float) {
        matrix.setScale(radius, radius)
        matrix.postTranslate(cx, cy)
        shader.setLocalMatrix(matrix)
        canvas.drawRect(0f, 0f, width, height, paint)
    }
}
