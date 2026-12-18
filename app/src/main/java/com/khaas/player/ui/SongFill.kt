package com.khaas.player.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.max
import kotlin.math.min

/** Live playback position for the currently selected song row.
 * The fill follows the actual player position (including seeks), belongs only to the current row, and clears at song end / track change.
 */
object SongProgress {
    /** Settings > Library > "Fill songs by progress". */
    var enabled by mutableStateOf(true)

    /** Draw-phase invalidation signal; library rows observe it without recomposing. */
    val tick = mutableIntStateOf(0)

    @Volatile private var currentId = -1L
    @Volatile private var currentFraction = 0f

    /** Fraction of whatever is playing now (for backgrounds). */
    fun playingFraction(): Float = currentFraction

    fun fraction(id: Long): Float = if (id >= 0L && id == currentId) currentFraction else 0f

    /** Called by PlayerVM whenever position, duration, or the current media item changes. */
    fun note(id: Long, posMs: Long, durMs: Long) {
        if (id < 0L) {
            reset()
            return
        }
        // At the completed position, clear rather than leave a full bar on the finished song.
        val next = if (durMs <= 0L || posMs >= durMs) 0f
            else (posMs.coerceAtLeast(0L).toDouble() / durMs.toDouble()).toFloat().coerceIn(0f, 1f)
        if (currentId != id || currentFraction != next) {
            currentId = id
            currentFraction = next
            tick.intValue = tick.intValue + 1
        }
    }

    fun reset() {
        if (currentId != -1L || currentFraction != 0f) {
            currentId = -1L
            currentFraction = 0f
            tick.intValue = tick.intValue + 1
        }
    }
}

/**
 * Shows the current track's actual playback position. Lens intentionally has no song-row fill.
 * Every other theme keeps its existing drawing treatment. The draw phase reads one Float and does not recompose rows.
 */
@Composable fun Modifier.songFill(id: Long, current: Boolean): Modifier {
    if (!SongProgress.enabled || !current || LocalAppTheme.current == AppTheme.LENS) return this
    val theme = LocalAppTheme.current
    val accent = MaterialTheme.colorScheme.primary
    val dark = LocalDark.current
    return this.drawBehind {
        SongProgress.tick.intValue            // one Int read: repaint when playback position or current track changes
        val f = SongProgress.fraction(id)
        if (f <= 0f) return@drawBehind
        drawSongFill(theme, f, accent, dark)
    }
}

private fun DrawScope.drawSongFill(theme: AppTheme, f: Float, accent: Color, dark: Boolean) {
    val w = size.width * f; val h = size.height
    if (w < 1f) return
    val d = density
    when (theme) {
        AppTheme.LENS -> {
            val r = h / 2f - 2f * d
            val x0 = 4f * d; val y0 = 2f * d
            val cw = max(0f, w - 8f * d)
            if (cw > 2f * r) {
                drawRoundRect(Brush.verticalGradient(listOf(accent.copy(alpha = 0.26f), accent.copy(alpha = 0.10f))), Offset(x0, y0), Size(cw, h - 4f * d), CornerRadius(r))
                drawRoundRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.16f), Color.Transparent), 0f, h * 0.5f), Offset(x0, y0), Size(cw, (h - 4f * d) * 0.5f), CornerRadius(r))
                drawRoundRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.55f), accent.copy(alpha = 0.20f))), Offset(x0, y0), Size(cw, h - 4f * d), CornerRadius(r), style = Stroke(1f * d))
            } else drawRoundRect(accent.copy(alpha = 0.18f), Offset(x0, y0), Size(max(cw, 2f * d), h - 4f * d), CornerRadius(r))
        }
        AppTheme.TRANSPARENT -> {
            drawRect(Brush.horizontalGradient(listOf(Color.White.copy(alpha = if (dark) 0.07f else 0.30f), accent.copy(alpha = 0.16f)), 0f, w), Offset.Zero, Size(w, h))
            drawLine(Color.White.copy(alpha = 0.45f), Offset(0f, 0.5f * d), Offset(w, 0.5f * d), 1f * d)
            drawLine(Color.White.copy(alpha = 0.60f), Offset(w - 0.5f * d, 3f * d), Offset(w - 0.5f * d, h - 3f * d), 1.2f * d)
        }
        AppTheme.IPOD -> {
            drawRect(Brush.verticalGradient(listOf(Color(0xFF6FB4F5).copy(alpha = 0.55f), Color(0xFF2A74D6).copy(alpha = 0.55f))), Offset.Zero, Size(w, h))
            drawRect(Color.White.copy(alpha = 0.22f), Offset.Zero, Size(w, h * 0.42f))
        }
        AppTheme.CLASSIC -> {
            drawRect(accent.copy(alpha = if (dark) 0.13f else 0.12f), Offset.Zero, Size(w, h))
            drawRect(accent.copy(alpha = 0.55f), Offset(max(0f, w - 2f * d), 0f), Size(min(2f * d, w), h))
        }
        AppTheme.DOODLE -> {
            val pink = if (dark) DoodleMagentaBright else DoodlePink
            drawRect(pink.copy(alpha = if (dark) 0.16f else 0.34f), Offset.Zero, Size(w, h))
            // crayon hatching, clipped to the filled width
            val step = 9f * d
            var x = -h
            while (x < w) {
                val a = Offset(x, h); val b = Offset(x + h, 0f)
                val ax = a.x.coerceIn(0f, w); val bx = b.x.coerceIn(0f, w)
                if (bx > ax) {
                    val ya = h - (ax - x); val yb = h - (bx - x)
                    drawLine(DoodleMagenta.copy(alpha = if (dark) 0.30f else 0.22f), Offset(ax, ya), Offset(bx, yb), 1.1f * d)
                }
                x += step
            }
            // wobbly edge + a little heart riding on it
            drawLine(DoodleMagenta.copy(alpha = 0.8f), Offset(w, 3f * d), Offset(w, h - 3f * d), 1.6f * d)
            drawCircle(DoodleMagenta.copy(alpha = 0.85f), 2.2f * d, Offset(w, h * 0.5f))
        }
        AppTheme.VAPOR, AppTheme.PAPER, AppTheme.NEON, AppTheme.AURORA -> drawPackSongFill(theme, w, h, d, dark)
        AppTheme.SPIDER -> {
            val red = if (dark) SpiderRedBright else Color(0xFFC8102E)
            drawRect(red.copy(alpha = if (dark) 0.22f else 0.20f), Offset.Zero, Size(w, h))
            // halftone dots, bigger toward the leading edge
            val gap = 7f * d
            var yy = gap / 2f; var row = 0
            while (yy < h) {
                var xx = if (row % 2 == 0) gap / 2f else gap
                while (xx < w) {
                    val k = (xx / max(w, 1f))
                    drawCircle(red.copy(alpha = 0.34f), (0.6f + 1.5f * k) * d, Offset(xx, yy))
                    xx += gap
                }
                yy += gap / 2f; row++
            }
            // glitch edge: cyan ghost, then the red bar
            drawRect(SpiderCyan.copy(alpha = 0.85f), Offset(max(0f, w - 4f * d), 0f), Size(min(1.5f * d, w), h))
            drawRect(red, Offset(max(0f, w - 2.5f * d), 0f), Size(min(2.5f * d, w), h))
        }
    }
}
