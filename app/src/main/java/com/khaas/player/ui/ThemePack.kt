package com.khaas.player.ui

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.khaas.player.playback.Loudness
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/*
 * Four more themes with the same treatment Magenta Doodle and Spider-Verse got:
 *   VAPOR   Vaporwave Sunset  - grid horizon, a striped sun that SINKS as the song plays, cut-corner neon cards.
 *   PAPER   Paper Cut         - layered paper hills with drop shadows, torn-edge cards, stitched buttons.
 *   NEON    Neon Tokyo        - rainy night city, glowing tube outlines, the progress heart is a neon sign.
 *   AURORA  Aurora Glass      - northern lights that rise and fall with the bass, soft glass cards.
 * Backgrounds, colours, cards, play / skip, seek, mini-player heart, switch, tab icons, song rows, headlines, island and orb.
 */

/**
 * Settings > Look > Theme animations (all six fx themes).
 * [animations] off = every background / effect / button animation holds still (the look stays).
 * [optimized] on (default) = theme animations are capped at 40 fps and use the lighter paths; off = they follow your fps cap exactly.
 */
object FxMode {
    var animations by mutableStateOf(true)
    var optimized by mutableStateOf(true)
}

/** True when theme animations should hold still: power saver / reduce-motion, or the Settings toggle is off. */
@Composable fun fxStill(): Boolean = LocalReduceMotion.current || !FxMode.animations

/** Read from draw blocks that cannot read composition locals. Set by KhaasTheme. */
internal object FxNow {
    @Volatile var theme: AppTheme = AppTheme.LENS
    @Volatile var dark: Boolean = true
}

val AppTheme.isPack: Boolean get() = this == AppTheme.VAPOR || this == AppTheme.PAPER || this == AppTheme.NEON || this == AppTheme.AURORA

class PackPal(val a: Color, val b: Color, val c: Color, val ink: Color, val bg: Color, val surface: Color)

fun packPal(theme: AppTheme, dark: Boolean): PackPal = when (theme) {
    AppTheme.PAPER -> if (dark) PackPal(Color(0xFFFF7A59), Color(0xFF2EC4B6), Color(0xFFFFC857), Color(0xFFF4ECDD), Color(0xFF1E1B18), Color(0xFF2A2622))
    else PackPal(Color(0xFFE2573A), Color(0xFF1F9E92), Color(0xFFE0A020), Color(0xFF3A2F28), Color(0xFFF4ECDD), Color(0xFFFFFBF2))
    AppTheme.NEON -> if (dark) PackPal(Color(0xFFFF3DA5), Color(0xFF19F3FF), Color(0xFFB56CFF), Color.White, Color(0xFF05030C), Color(0xFF0E0A1C))
    else PackPal(Color(0xFFD0147F), Color(0xFF0097B2), Color(0xFF7A3FD6), Color(0xFF14102A), Color(0xFFE9E6F5), Color.White)
    AppTheme.AURORA -> if (dark) PackPal(Color(0xFF5CFFC1), Color(0xFF9B7BFF), Color(0xFF4DD8FF), Color(0xFFE8FFF8), Color(0xFF040B16), Color(0xFF0C1A2A))
    else PackPal(Color(0xFF0E9F82), Color(0xFF6A4FD6), Color(0xFF0A8FB5), Color(0xFF0A2230), Color(0xFFE8F6F4), Color(0xFFF6FFFD))
    else -> if (dark) PackPal(Color(0xFFFF71CE), Color(0xFF01CDFE), Color(0xFFFFFB96), Color(0xFFFFE9FB), Color(0xFF150A2E), Color(0xFF241046))
    else PackPal(Color(0xFFD6379F), Color(0xFF0097B2), Color(0xFFE0A800), Color(0xFF3B1B5A), Color(0xFFFCE4F6), Color(0xFFFFF2FB))
}

fun packAccent(theme: AppTheme, dark: Boolean): Color = packPal(theme, dark).a

fun packScheme(theme: AppTheme, dark: Boolean): ColorScheme {
    val p = packPal(theme, dark)
    return if (dark) darkColorScheme(primary = p.a, onPrimary = Color.Black, secondary = p.b, background = p.bg, surface = p.surface, onBackground = p.ink, onSurface = p.ink)
    else lightColorScheme(primary = p.a, onPrimary = Color.White, secondary = p.b, background = p.bg, surface = p.surface, onBackground = p.ink, onSurface = p.ink)
}

private fun hash01(n: Int): Float {
    var x = n * 374761393 + 668265263
    x = (x xor (x ushr 13)) * 1274126177
    return ((x xor (x ushr 16)) and 0xFFFF) / 65535f
}

// ───────────────────────────── shapes ─────────────────────────────

/** A card whose bottom edge is torn paper. */
class TornShape(private val tooth: Dp = 4.dp, private val pitch: Dp = 10.dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val a = with(density) { tooth.toPx() }.coerceAtMost(size.height / 3f)
        val n = (size.width / with(density) { pitch.toPx() }).toInt().coerceAtLeast(3)
        val w = size.width; val h = size.height
        return Outline.Generic(Path().apply {
            moveTo(0f, 0f); lineTo(w, 0f); lineTo(w, h - a)
            for (i in n downTo 0) {
                val x = w * i / n
                val jig = 0.55f + 0.45f * hash01(i * 17 + 3)
                lineTo(x, h - (if (i % 2 == 0) a * 0.15f else a) * jig)
            }
            close()
        })
    }
}

@Composable fun packShape(theme: AppTheme, default: Shape, cut: Dp, round: Dp?): Shape = when (theme) {
    AppTheme.PAPER -> remember { TornShape() }
    AppTheme.NEON -> remember { RoundedCornerShape(12.dp) }
    AppTheme.VAPOR -> remember(cut) { CutCornerShape(topStart = 0.dp, topEnd = cut, bottomEnd = 0.dp, bottomStart = cut) }
    AppTheme.AURORA -> remember(round) { RoundedCornerShape((round ?: 18.dp) + 8.dp) }
    else -> default
}

private fun packOutlinePath(o: Outline): Path = when (o) {
    is Outline.Generic -> o.path
    is Outline.Rounded -> Path().apply { addRoundRect(o.roundRect) }
    is Outline.Rectangle -> Path().apply { addRect(o.rect) }
}

/** Card frame: paper shadows, neon tube glow, a hard cyan offset shadow or a soft aurora rim. Put BEFORE .clip(shape). */
fun Modifier.packFrame(theme: AppTheme, shape: Shape, lift: Dp): Modifier = composed {
    val dark = LocalDark.current
    val pal = packPal(theme, dark)
    this.drawWithContent {
        val path = packOutlinePath(shape.createOutline(size, layoutDirection, this))
        val off = lift.toPx()
        when (theme) {
            AppTheme.PAPER -> clipPath(path, ClipOp.Difference) {
                translate(off * 0.8f, off * 1.9f) { drawPath(path, Color.Black.copy(alpha = if (dark) 0.38f else 0.17f)) }
                translate(off * 0.4f, off * 0.95f) { drawPath(path, pal.ink.copy(alpha = 0.12f)) }
            }
            AppTheme.VAPOR -> clipPath(path, ClipOp.Difference) { translate(off, off) { drawPath(path, pal.b.copy(alpha = 0.85f)) } }
            AppTheme.NEON -> {
                drawPath(path, pal.a.copy(alpha = 0.10f), style = Stroke(10.dp.toPx(), join = StrokeJoin.Round))
                drawPath(path, pal.a.copy(alpha = 0.18f), style = Stroke(5.dp.toPx(), join = StrokeJoin.Round))
            }
            else -> {
                drawPath(path, pal.b.copy(alpha = if (dark) 0.12f else 0.10f), style = Stroke(11.dp.toPx(), join = StrokeJoin.Round))
                drawPath(path, pal.a.copy(alpha = if (dark) 0.12f else 0.10f), style = Stroke(5.dp.toPx(), join = StrokeJoin.Round))
            }
        }
        drawContent()
        when (theme) {
            AppTheme.PAPER -> drawPath(path, Color.White.copy(alpha = if (dark) 0.10f else 0.55f), style = Stroke(1.2.dp.toPx(), join = StrokeJoin.Round))
            AppTheme.VAPOR -> drawPath(path, pal.a, style = Stroke(2.dp.toPx(), join = StrokeJoin.Round))
            AppTheme.NEON -> drawPath(path, pal.a, style = Stroke(1.7.dp.toPx(), join = StrokeJoin.Round))
            else -> drawPath(path, Brush.linearGradient(listOf(pal.a, pal.b, pal.c), Offset.Zero, Offset(size.width, size.height)), style = Stroke(1.3.dp.toPx(), join = StrokeJoin.Round))
        }
    }
}

internal fun DrawScope.drawPackHeadline(theme: AppTheme, y: Float, accent: Color) {
    val pal = packPal(theme, FxNow.dark)
    val wd = 84.dp.toPx()
    when (theme) {
        AppTheme.PAPER -> {
            val p = Path().apply {
                moveTo(0f, y); lineTo(wd, y)
                var x = wd; var i = 0
                while (x > 0f) { x -= 6.dp.toPx(); lineTo(x.coerceAtLeast(0f), y + (if (i % 2 == 0) 5f else 2.5f).dp.toPx()); i++ }
                close()
            }
            translate(0f, 1.5.dp.toPx()) { drawPath(p, Color.Black.copy(alpha = 0.22f)) }
            drawPath(p, accent)
        }
        AppTheme.NEON -> {
            drawLine(accent.copy(alpha = 0.18f), Offset(0f, y + 2.dp.toPx()), Offset(wd, y + 2.dp.toPx()), 9.dp.toPx(), StrokeCap.Round)
            drawLine(accent.copy(alpha = 0.35f), Offset(0f, y + 2.dp.toPx()), Offset(wd, y + 2.dp.toPx()), 5.dp.toPx(), StrokeCap.Round)
            drawLine(Color.White.copy(alpha = 0.9f), Offset(0f, y + 2.dp.toPx()), Offset(wd, y + 2.dp.toPx()), 1.8.dp.toPx(), StrokeCap.Round)
        }
        AppTheme.VAPOR -> {
            drawLine(Brush.horizontalGradient(listOf(pal.a, pal.b), 0f, wd), Offset(0f, y + 2.dp.toPx()), Offset(wd, y + 2.dp.toPx()), 3.5.dp.toPx(), StrokeCap.Butt)
            for (k in 0 until 3) drawLine(pal.c, Offset(0f, y + (6f + k * 2.5f).dp.toPx()), Offset(wd * (0.6f - k * 0.18f), y + (6f + k * 2.5f).dp.toPx()), (1.6f - k * 0.4f).dp.toPx())
        }
        else -> {
            drawLine(Brush.horizontalGradient(listOf(pal.a, pal.b, pal.b.copy(alpha = 0f)), 0f, wd * 1.3f), Offset(0f, y + 2.dp.toPx()), Offset(wd * 1.3f, y + 2.dp.toPx()), 4.dp.toPx(), StrokeCap.Round)
        }
    }
}

// ───────────────────────────── backgrounds ─────────────────────────────
// Performance rules for all four:
//  - every background is split in a STATIC layer (drawn once into its own render node) and a small animated layer;
//  - shapes, paths, brushes and random tables are built once per size in drawWithCache, never per frame;
//  - a layer's draw phase reads only the one state it needs (clock, or song progress) so nothing recomposes;
//  - many lines are batched into ONE path / one draw call; clock is paced by FxPace and freezes in the background, when
//    the reel / a game is open, during pager / list drags, in power saver and with reduce-motion.

/** Vaporwave: sky + static grid lines (one layer), the sun (repaints only when the song position changes), scrolling grid (one path). */
@Composable
fun VaporBackground(animate: Boolean) {
    val dark = LocalDark.current
    val still = fxStill()
    val time = rememberFxTime(animate && !still, divider = 2, ambient = true)
    val pal = packPal(AppTheme.VAPOR, dark)
    val sky = if (dark) listOf(Color(0xFF120626), Color(0xFF3B1260), Color(0xFFB02F8F)) else listOf(Color(0xFFFFD6F5), Color(0xFFFFB5E8), Color(0xFFFF8FD0))
    val ground = if (dark) listOf(Color(0xFF1A0838), Color(0xFF0D0420)) else listOf(Color(0xFFF7C6F0), Color(0xFFEBA9E6))
    val gc = pal.b.copy(alpha = if (dark) 0.55f else 0.45f)
    // 1) static: sky, ground, stars, horizon glow, perspective lines
    Box(Modifier.fillMaxSize().graphicsLayer().drawWithCache {
        val w = size.width; val h = size.height; val hz = h * 0.58f; val cx = w / 2f
        val skyBrush = Brush.verticalGradient(sky, 0f, hz)
        val groundBrush = Brush.verticalGradient(ground, hz, h)
        val stars = Path()
        val starCount = if (dark) 46 else 0
        for (i in 0 until starCount) { val x = hash01(i * 3 + 1) * w; val y = hash01(i * 3 + 2) * hz * 0.8f; stars.addRect(Rect(x, y, x + 1.6.dp.toPx(), y + 1.6.dp.toPx())) }
        val lines = Path()
        for (i in -12..12) { lines.moveTo(cx + i * w * 0.045f, hz); lines.lineTo(cx + i * w * 0.26f, h) }
        onDrawBehind {
            drawRect(skyBrush, Offset.Zero, Size(w, hz))
            drawRect(groundBrush, Offset(0f, hz), Size(w, h - hz))
            if (starCount > 0) drawPath(stars, Color.White.copy(alpha = 0.55f))
            drawPath(lines, gc, style = Stroke(1.dp.toPx()))
        }
    })
    // 2) the sun: its own layer, redrawn only when the song position changes
    Box(Modifier.fillMaxSize().graphicsLayer().drawWithCache {
        val w = size.width; val h = size.height; val hz = h * 0.58f
        val r = w * 0.30f; val cx = w / 2f
        val glow = Brush.radialGradient(listOf(pal.a.copy(alpha = 0.40f), Color.Transparent), Offset.Zero, r * 1.9f)
        val body = Brush.verticalGradient(listOf(pal.c, pal.a), -r, r)
        val stripeH = FloatArray(6) { 1.5f + it * 1.7f }
        onDrawBehind {
            SongProgress.tick.intValue
            val f = SongProgress.playingFraction()
            val cy = hz - r * 0.55f + (r * 1.6f) * f
            clipRect(0f, 0f, w, hz) {
                translate(cx, cy) {
                    drawCircle(glow, r * 1.9f, Offset.Zero)
                    drawCircle(body, r, Offset.Zero)
                    for (k in 0 until 6) drawRect(sky[2], Offset(-r, r * (0.10f + k * 0.15f)), Size(2f * r, stripeH[k].dp.toPx()))
                }
            }
            drawRect(pal.a.copy(alpha = 0.9f), Offset(0f, hz - 1.dp.toPx()), Size(w, 2.dp.toPx()))
        }
    })
    // 3) scrolling horizontal lines: ONE path, ONE draw call per frame
    Box(Modifier.fillMaxSize().graphicsLayer().drawWithCache {
        val w = size.width; val h = size.height; val hz = h * 0.58f
        val path = Path()
        val col = gc.copy(alpha = gc.alpha * 0.7f)
        onDrawBehind {
            val sc = (time.floatValue * 0.35f) % 1f
            path.rewind()
            for (j in 0 until 11) {
                val p = (j + sc) / 11f
                val y = hz + (h - hz) * p * p
                path.moveTo(0f, y); path.lineTo(w, y)
            }
            drawPath(path, col, style = Stroke(1.5.dp.toPx()))
        }
    })
}

/** Paper Cut: static sky + paper sun + stars, then 5 hill layers that sway slowly (paced at a quarter of the fps cap, paths reused). */
@Composable
fun PaperBackground(animate: Boolean) {
    val dark = LocalDark.current
    val still = fxStill()
    val time = rememberFxTime(animate && !still, divider = 4, ambient = true)
    val pal = packPal(AppTheme.PAPER, dark)
    val layers = if (dark) listOf(Color(0xFF4A3B2E), Color(0xFF6B3F37), Color(0xFF9C4A3A), Color(0xFF1F6F67), Color(0xFF12100E))
    else listOf(Color(0xFFFFD9A8), Color(0xFFFFB08A), Color(0xFFE2573A), Color(0xFF2EC4B6), Color(0xFF3A2F28))
    Box(Modifier.fillMaxSize().graphicsLayer().drawWithCache {
        val w = size.width; val h = size.height
        val sc = Offset(w * 0.74f, h * 0.20f); val sr = w * 0.13f
        val dash = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx()), 0f)
        onDrawBehind {
            drawRect(pal.bg)
            drawCircle(Color.Black.copy(alpha = 0.16f), sr * 1.35f, sc + Offset(2.dp.toPx(), 5.dp.toPx()))
            drawCircle(pal.c.copy(alpha = 0.55f), sr * 1.35f, sc)
            drawCircle(Color.Black.copy(alpha = 0.16f), sr, sc + Offset(2.dp.toPx(), 4.dp.toPx()))
            drawCircle(pal.c, sr, sc)
            drawCircle(Color.White.copy(alpha = 0.6f), sr * 0.82f, sc, style = Stroke(1.5.dp.toPx(), pathEffect = dash))
            for (i in 0 until 6) {
                val x = hash01(i * 5 + 1) * w
                val y = h * (0.06f + 0.26f * hash01(i * 5 + 2))
                val rad = (5f + 4f * hash01(i * 5 + 3)).dp.toPx()
                fxShape(FxPaths.star, Offset(x, y + 4.dp.toPx()), rad, Color.Black, if (dark) 0.35f else 0.14f)
                fxShape(FxPaths.star, Offset(x, y), rad, if (i % 2 == 0) pal.c else Color.White, 0.9f, i * 30f)
            }
        }
    })
    Box(Modifier.fillMaxSize().graphicsLayer().drawWithCache {
        val w = size.width; val h = size.height
        val paths = Array(layers.size) { Path() }
        val step = 18.dp.toPx()
        val shadowCol = Color.Black.copy(alpha = if (dark) 0.40f else 0.20f)
        val lift = 4.dp.toPx()
        onDrawBehind {
            val t = time.floatValue
            for (i in layers.indices) {
                val base = h * (0.46f + 0.115f * i)
                val amp = (13 + i * 4).dp.toPx()
                val dir = if (i % 2 == 0) 1f else -1f
                val ph = t * 0.18f * (i + 1) * dir + i * 1.7f
                val k1 = (3.2f + i * 0.9f) * 6.2832f / w
                val path = paths[i]
                path.rewind()
                path.moveTo(0f, h)
                var x = 0f
                while (x <= w + step) {
                    val y = base + sin(x * k1 + ph) * amp + sin(x * 11f / w + ph * 1.7f) * amp * 0.25f
                    path.lineTo(x, y); x += step
                }
                path.lineTo(w + step, h); path.close()
                translate(0f, -lift) { drawPath(path, shadowCol) }
                drawPath(path, layers[i])
            }
        }
    })
}

/** Neon Tokyo: static skyline (drawn once), then signs + ALL rain in one path / one draw call. */
@Composable
fun NeonBackground(animate: Boolean) {
    val dark = LocalDark.current
    val still = fxStill()
    val time = rememberFxTime(animate && !still, divider = 2, ambient = true)
    val pal = packPal(AppTheme.NEON, dark)
    Box(Modifier.fillMaxSize().graphicsLayer().drawWithCache {
        val w = size.width; val h = size.height
        val sky = Brush.verticalGradient(if (dark) listOf(Color(0xFF05030C), Color(0xFF1A0B33), Color(0xFF3A0F45)) else listOf(Color(0xFFE9E6F5), Color(0xFFD8C8F0), Color(0xFFF1B8DD)))
        val street = Brush.verticalGradient(listOf(pal.a.copy(alpha = 0f), pal.a.copy(alpha = 0.22f), pal.b.copy(alpha = 0.18f)), h * 0.80f, h)
        // buildings and windows are collected into a few paths so the draw is a handful of calls
        val bPaths = Array(2) { Path() }
        val winA = Array(2) { Path() }; val winB = Array(2) { Path() }
        for (layer in 0 until 2) {
            val n = 11 + layer * 3
            val bw = w / n
            for (i in 0 until n) {
                val bh = h * (0.14f + 0.22f * hash01(i * 13 + layer * 97)) * (if (layer == 0) 1.25f else 0.85f)
                val x = i * bw; val y = h * 0.82f - bh
                bPaths[layer].addRect(Rect(x, y, x + bw * 0.92f, y + bh + h * 0.2f))
                var wy = y + 8.dp.toPx(); var row = 0
                while (wy < h * 0.80f) {
                    var wx = x + 5.dp.toPx(); var c = 0
                    while (wx < x + bw * 0.85f) {
                        if (hash01(i * 101 + row * 7 + c * 3 + layer * 999) > 0.55f) {
                            val r = Rect(wx, wy, wx + 3.dp.toPx(), wy + 4.dp.toPx())
                            if (hash01(i + row + c) > 0.5f) winA[layer].addRect(r) else winB[layer].addRect(r)
                        }
                        wx += 8.dp.toPx(); c++
                    }
                    wy += 11.dp.toPx(); row++
                }
            }
        }
        val bCol = if (dark) listOf(Color(0xFF0B0716), Color(0xFF150C26)) else listOf(Color(0xFFB9A7D6), Color(0xFFCDBBE6))
        onDrawBehind {
            drawRect(sky)
            for (layer in 0 until 2) {
                drawPath(bPaths[layer], bCol[layer])
                val al = if (layer == 0) 0.75f else 0.4f
                drawPath(winA[layer], pal.a.copy(alpha = al)); drawPath(winB[layer], pal.b.copy(alpha = al))
            }
            drawRect(street, Offset(0f, h * 0.80f), Size(w, h * 0.20f))
        }
    })
    Box(Modifier.fillMaxSize().graphicsLayer().drawWithCache {
        val w = size.width; val h = size.height
        val n = 44
        val rx = FloatArray(n) { hash01(it * 7 + 1) * w }
        val ry = FloatArray(n) { hash01(it * 7 + 2) }
        val rs = FloatArray(n) { 0.55f + 0.9f * hash01(it * 7 + 5) }
        val rain = Path()
        val s1 = Offset(w * 0.2f, h * 0.17f)
        val tri = Path().apply { moveTo(w * 0.78f, h * 0.11f); lineTo(w * 0.78f + 30.dp.toPx(), h * 0.11f + 52.dp.toPx()); lineTo(w * 0.78f - 30.dp.toPx(), h * 0.11f + 52.dp.toPx()); close() }
        val rc = pal.b.copy(alpha = if (dark) 0.35f else 0.40f)
        val glowStroke = Stroke(10.dp.toPx(), join = StrokeJoin.Round)
        val coreStroke = Stroke(2.2.dp.toPx(), join = StrokeJoin.Round)
        val rainStroke = Stroke(1.dp.toPx(), cap = StrokeCap.Round)
        onDrawBehind {
            val t = time.floatValue
            val flick = if (((t * 3f).toInt() % 11) == 0) 0.35f else 1f
            drawCircle(pal.a.copy(alpha = 0.10f * flick), 30.dp.toPx(), s1, style = glowStroke)
            drawCircle(pal.a.copy(alpha = 0.9f * flick), 30.dp.toPx(), s1, style = coreStroke)
            drawPath(tri, pal.b.copy(alpha = 0.12f), style = glowStroke)
            drawPath(tri, pal.b.copy(alpha = 0.9f), style = coreStroke)
            rain.rewind()
            val drift = t * 6.dp.toPx()
            for (i in 0 until n) {
                val x = (((rx[i] - drift * rs[i]) % w) + w) % w
                val y = ((ry[i] + t * 0.55f * rs[i]) % 1f) * (h + 30.dp.toPx()) - 15.dp.toPx()
                rain.moveTo(x, y); rain.lineTo(x - 3.dp.toPx(), y + (10f + 10f * rs[i]).dp.toPx())
            }
            drawPath(rain, rc, style = rainStroke)
        }
    })
}

/** Aurora Glass: static night sky, then 3 curtains that follow the bass. Paths reused, brushes cached per bass level. */
@Composable
fun AuroraBackground(animate: Boolean) {
    val dark = LocalDark.current
    val still = fxStill()
    val time = rememberFxTime(animate && !still, divider = 3, ambient = true)
    val pal = packPal(AppTheme.AURORA, dark)
    val bass = remember { FloatArray(1) }
    Box(Modifier.fillMaxSize().graphicsLayer().drawWithCache {
        val w = size.width; val h = size.height
        val sky = Brush.verticalGradient(if (dark) listOf(Color(0xFF020712), Color(0xFF06182B), Color(0xFF0A2A3A)) else listOf(Color(0xFFD9F1EF), Color(0xFFE8F6F4), Color(0xFFF3FBFA)))
        val bright = Path(); val dim = Path()
        if (dark) for (i in 0 until 60) {
            val x = hash01(i * 3 + 1) * w; val y = hash01(i * 3 + 2) * h * 0.55f
            val s = (0.8f + hash01(i + 70) * 2f).dp.toPx()
            (if (hash01(i * 3 + 3) > 0.5f) bright else dim).addRect(Rect(x, y, x + s, y + s))
        }
        onDrawBehind {
            drawRect(sky)
            if (dark) { drawPath(dim, Color.White.copy(alpha = 0.28f)); drawPath(bright, Color.White.copy(alpha = 0.7f)) }
        }
    })
    Box(Modifier.fillMaxSize().graphicsLayer().drawWithCache {
        val w = size.width; val h = size.height
        val cols = listOf(pal.a, pal.c, pal.b)
        val paths = Array(3) { Path() }
        val brushes = HashMap<Int, Brush>()
        val step = 20.dp.toPx()
        val levels = 12
        onDrawBehind {
            val t = time.floatValue
            val lvl = Loudness.read(SystemClock.elapsedRealtime()).coerceIn(0f, 1f)
            bass[0] += (lvl - bass[0]) * (if (lvl > bass[0]) 0.35f else 0.06f)
            val b = bass[0]
            val q = (b * levels).toInt().coerceIn(0, levels)
            val qb = q / levels.toFloat()
            for (k in 0 until 3) {
                val base = h * (0.16f + 0.11f * k)
                val amp = (14f + 10f * k).dp.toPx() * (1f + 0.9f * b)
                val len = h * (0.16f + 0.10f * k + 0.26f * qb)
                val kx = (2.2f + k) * 6.2832f / w
                val path = paths[k]
                path.rewind()
                path.moveTo(0f, base + len)
                var x = 0f
                while (x <= w + step) {
                    val y = base + sin(x * kx + t * (0.30f + 0.12f * k) + k * 2f) * amp + sin(x * 9f / w - t * 0.5f + k) * amp * 0.3f
                    path.lineTo(x, y); x += step
                }
                path.lineTo(w + step, base + len); path.close()
                val brush = brushes.getOrPut(k * 100 + q) {
                    val al = ((if (dark) 0.42f else 0.30f) * (0.55f + 0.65f * qb + 0.1f)).coerceAtMost(0.8f)
                    Brush.verticalGradient(listOf(cols[k].copy(alpha = al), cols[k].copy(alpha = 0f)), base - 24.dp.toPx(), base + len)
                }
                drawPath(path, brush)
            }
        }
    })
}

// ───────────────────────────── play / pause / skip ─────────────────────────────

@Composable
fun PackPlayPauseIcon(playing: Boolean, modifier: Modifier, tint: Color) {
    val theme = LocalAppTheme.current
    val pal = packPal(theme, LocalDark.current)
    val t by animateFloatAsState(if (playing) 1f else 0f, tween(320), label = "packPlayPause")
    Canvas(modifier) {
        val w = size.width; val h = size.height
        fun v(a: Float, b: Float) = Offset(a * w, b * h)
        fun shapes(dx: Float, dy: Float): Pair<Path, Path> {
            fun lp(p: Float, q: Float) = p + (q - p) * t
            val l = Path().apply {
                moveTo(lp(0.26f, 0.24f) * w + dx, lp(0.14f, 0.14f) * h + dy); lineTo(lp(0.52f, 0.42f) * w + dx, lp(0.30f, 0.14f) * h + dy)
                lineTo(lp(0.52f, 0.42f) * w + dx, lp(0.70f, 0.86f) * h + dy); lineTo(lp(0.26f, 0.24f) * w + dx, lp(0.86f, 0.86f) * h + dy); close()
            }
            val r = Path().apply {
                moveTo(lp(0.52f, 0.58f) * w + dx, lp(0.30f, 0.14f) * h + dy); lineTo(lp(0.84f, 0.76f) * w + dx, lp(0.50f, 0.14f) * h + dy)
                lineTo(lp(0.84f, 0.76f) * w + dx, lp(0.50f, 0.86f) * h + dy); lineTo(lp(0.52f, 0.58f) * w + dx, lp(0.70f, 0.86f) * h + dy); close()
            }
            return l to r
        }
        when (theme) {
            AppTheme.PAPER -> { val (l, r) = shapes(1.2.dp.toPx(), 1.8.dp.toPx()); drawPath(l, Color.Black.copy(alpha = 0.3f)); drawPath(r, Color.Black.copy(alpha = 0.3f)) }
            AppTheme.VAPOR -> { val (l, r) = shapes(1.6.dp.toPx(), 1.2.dp.toPx()); drawPath(l, pal.b); drawPath(r, pal.b) }
            AppTheme.NEON, AppTheme.AURORA -> {
                val (l, r) = shapes(0f, 0f)
                for (wd in listOf(7f, 4f)) { drawPath(l, tint.copy(alpha = 0.16f), style = Stroke(wd.dp.toPx(), join = StrokeJoin.Round)); drawPath(r, tint.copy(alpha = 0.16f), style = Stroke(wd.dp.toPx(), join = StrokeJoin.Round)) }
            }
            else -> {}
        }
        val (l, r) = shapes(0f, 0f)
        drawPath(l, tint); drawPath(r, tint)
        drawPath(l, tint, style = Stroke(1.2.dp.toPx(), join = StrokeJoin.Round)); drawPath(r, tint, style = Stroke(1.2.dp.toPx(), join = StrokeJoin.Round))
    }
}

/** Round play button: striped sun (Vapor), stitched paper (Paper), neon ring (Neon), glowing orb (Aurora). */
@Composable
fun PackPlayButton(playing: Boolean, btn: Dp, iconSize: Dp, onClick: () -> Unit) {
    val theme = LocalAppTheme.current
    val pal = packPal(theme, LocalDark.current)
    val still = fxStill()
    val time = rememberFxTime(playing && !still)
    Box(
        Modifier.size(btn).pressScale()
            .drawBehind {
                val t = time.floatValue
                val s = this.size
                val r = s.minDimension / 2f
                val c = center
                when (theme) {
                    AppTheme.VAPOR -> {
                        drawCircle(pal.b, r, c + Offset(3.dp.toPx(), 3.dp.toPx()))
                        drawCircle(Brush.verticalGradient(listOf(pal.c, pal.a), 0f, s.height), r, c)
                        clipPath(Path().apply { addOval(Rect(c, r)) }) {
                            for (k in 0 until 4) drawRect(pal.bg, Offset(0f, s.height * (0.50f + 0.12f * k)), Size(s.width, (1.2f + k * 1.1f).dp.toPx()))
                        }
                    }
                    AppTheme.PAPER -> {
                        drawCircle(Color.Black.copy(alpha = 0.28f), r, c + Offset(2.dp.toPx(), 4.dp.toPx()))
                        drawCircle(pal.ink.copy(alpha = 0.14f), r, c + Offset(1.dp.toPx(), 2.dp.toPx()))
                        drawCircle(pal.a, r, c)
                        drawCircle(Color.White.copy(alpha = 0.75f), r - 5.dp.toPx(), c, style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()), -t * 20.dp.toPx())))
                    }
                    AppTheme.NEON -> {
                        val pulse = if (playing && !still) 0.75f + 0.25f * sin(t * 5f) else 1f
                        drawCircle(Color.Black.copy(alpha = 0.55f), r, c)
                        for (i in 3 downTo 1) drawCircle(pal.a.copy(alpha = 0.09f * pulse * (4 - i)), r - 1.dp.toPx(), c, style = Stroke(i * 3.5.dp.toPx()))
                        drawCircle(pal.a.copy(alpha = pulse), r - 1.5.dp.toPx(), c, style = Stroke(2.2.dp.toPx()))
                    }
                    else -> {
                        val pulse = if (playing && !still) 1f + 0.06f * sin(t * 3f) else 1f
                        drawCircle(Brush.radialGradient(listOf(pal.a.copy(alpha = 0.45f), Color.Transparent), c, r * 1.7f), r * 1.7f * pulse, c)
                        drawCircle(Brush.linearGradient(listOf(pal.a, pal.c, pal.b), Offset.Zero, Offset(s.width, s.height)), r, c)
                    }
                }
            }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        PlayPauseIcon(playing, Modifier.size(iconSize), if (theme == AppTheme.NEON) pal.a else if (theme == AppTheme.AURORA || theme == AppTheme.VAPOR) Color(0xFF14091F) else Color.White)
    }
}

/** Previous / next with a coloured echo that follows the tap. */
@Composable
fun PackSkipButton(forward: Boolean, btn: Dp, iconSize: Dp, tint: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val theme = LocalAppTheme.current
    val pal = packPal(theme, LocalDark.current)
    val still = fxStill()
    val kick = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    Box(
        modifier.size(btn).pressScale()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                if (!still) scope.launch { kick.snapTo(1f); kick.animateTo(0f, tween(380)) }
                onClick()
            }
            .drawBehind {
                val k = kick.value
                val d = if (forward) 1f else -1f
                val s = iconSize.toPx()
                val c = center
                if (theme == AppTheme.PAPER) drawSkipIcon(c + Offset(1.dp.toPx(), 2.dp.toPx()), s, forward, Color.Black, 0.28f, 1f, 1f)
                if (k > 0.01f) {
                    drawSkipIcon(c + Offset(d * k * 16.dp.toPx(), 0f), s, forward, pal.b, k * 0.7f, 1f, 1f)
                    drawSkipIcon(c + Offset(d * k * 8.dp.toPx(), 0f), s, forward, pal.a, k * 0.7f, 1f, 1f)
                }
                if (theme == AppTheme.NEON) drawSkipIcon(c, s * 1.25f, forward, pal.a, 0.16f, 1f, 1f)
                drawSkipIcon(c + Offset(d * k * 3.dp.toPx(), 0f), s, forward, if (theme == AppTheme.NEON) pal.a else tint, 1f, 1f, 1f)
            }
    )
}

// ───────────────────────────── seek + mini progress ─────────────────────────────

internal fun DrawScope.drawPackSeek(accent: Color, ink: Color, frac: Float, t: Float, drag: Float) {
    val theme = FxNow.theme; val dark = FxNow.dark
    val pal = packPal(theme, dark)
    val cy = size.height / 2f; val w = size.width
    val th = (4f + 2f * drag).dp.toPx()
    val x = (w * frac).coerceIn(0f, w)
    val thumbR = (7f + 2f * drag).dp.toPx()
    when (theme) {
        AppTheme.VAPOR -> {
            drawLine(pal.ink.copy(alpha = 0.22f), Offset(0f, cy), Offset(w, cy), th, StrokeCap.Butt)
            var tx = 0f; while (tx <= w) { drawLine(pal.ink.copy(alpha = 0.3f), Offset(tx, cy - th * 1.3f), Offset(tx, cy - th * 0.6f), 1.dp.toPx()); tx += 14.dp.toPx() }
            if (x > 1f) drawLine(Brush.horizontalGradient(listOf(pal.a, pal.c), 0f, max(x, 2f)), Offset(0f, cy), Offset(x, cy), th, StrokeCap.Butt)
            drawCircle(pal.b, thumbR, Offset(x, cy) + Offset(1.5.dp.toPx(), 1.5.dp.toPx()))
            drawCircle(Brush.verticalGradient(listOf(pal.c, pal.a), cy - thumbR, cy + thumbR), thumbR, Offset(x, cy))
            for (k in 0 until 3) drawRect(pal.bg, Offset(x - thumbR, cy + thumbR * (0.05f + 0.3f * k)), Size(thumbR * 2f, (0.7f + k * 0.6f).dp.toPx()))
        }
        AppTheme.PAPER -> {
            val r = CornerRadius(th / 2f)
            drawRoundRect(pal.ink.copy(alpha = 0.16f), Offset(0f, cy - th / 2f), Size(w, th), r)
            if (x > 1f) {
                drawRoundRect(Color.Black.copy(alpha = 0.22f), Offset(0f, cy - th / 2f + 1.5.dp.toPx()), Size(x, th), r)
                drawRoundRect(pal.a, Offset(0f, cy - th / 2f), Size(x, th), r)
            }
            drawCircle(Color.Black.copy(alpha = 0.28f), thumbR, Offset(x + 1.dp.toPx(), cy + 2.dp.toPx()))
            drawCircle(Color(0xFFFFFBF2), thumbR, Offset(x, cy))
            drawCircle(pal.a, thumbR * 0.45f, Offset(x, cy))
        }
        AppTheme.NEON -> {
            drawLine(pal.a.copy(alpha = 0.22f), Offset(0f, cy), Offset(w, cy), 1.6.dp.toPx(), StrokeCap.Round)
            if (x > 1f) {
                drawLine(pal.a.copy(alpha = 0.16f), Offset(0f, cy), Offset(x, cy), 9.dp.toPx(), StrokeCap.Round)
                drawLine(pal.a.copy(alpha = 0.40f), Offset(0f, cy), Offset(x, cy), 5.dp.toPx(), StrokeCap.Round)
                drawLine(Color.White.copy(alpha = 0.92f), Offset(0f, cy), Offset(x, cy), 2.dp.toPx(), StrokeCap.Round)
            }
            drawCircle(pal.b.copy(alpha = 0.22f), thumbR * 1.6f, Offset(x, cy))
            drawCircle(pal.b, thumbR * 0.65f, Offset(x, cy), style = Stroke(2.dp.toPx()))
        }
        else -> {
            drawLine(Color.White.copy(alpha = if (dark) 0.14f else 0.5f), Offset(0f, cy), Offset(w, cy), th, StrokeCap.Round)
            if (x > 1f) drawLine(Brush.horizontalGradient(listOf(pal.a, pal.c, pal.b), 0f, max(x, 2f)), Offset(0f, cy), Offset(x, cy), th, StrokeCap.Round)
            drawCircle(Brush.radialGradient(listOf(pal.a.copy(alpha = 0.55f), Color.Transparent), Offset(x, cy), thumbR * 2.4f), thumbR * 2.4f, Offset(x, cy))
            drawCircle(Color.White, thumbR * 0.8f, Offset(x, cy))
        }
    }
}

internal fun DrawScope.drawPackHeart(theme: AppTheme, c: Offset, r: Float, f: Float, pal: PackPal, pulse: Float, t: Float) {
    val rr = r * pulse
    val fr = f.coerceIn(0f, 1f)
    val heart = FxPaths.heart
    val top = 0.92f - fr * 1.5f
    withTransform({ translate(c.x, c.y - 0.15f * rr); scale(rr, rr, Offset.Zero) }) {
        when (theme) {
            AppTheme.NEON -> {
                val fl = if (((t * 2.2f).toInt() % 7) == 0) 0.6f + 0.4f * abs(sin(t * 40f)) else 1f
                drawPath(heart, pal.a.copy(alpha = 0.32f), style = Stroke(0.07f, join = StrokeJoin.Round))
                if (fr > 0.001f) clipRect(-1.4f, top, 1.4f, 1.2f) {
                    drawPath(heart, pal.a.copy(alpha = 0.45f * fl))
                    drawPath(heart, pal.a.copy(alpha = 0.10f * fl), style = Stroke(0.36f, join = StrokeJoin.Round))
                    drawPath(heart, pal.a.copy(alpha = 0.22f * fl), style = Stroke(0.22f, join = StrokeJoin.Round))
                }
                drawPath(heart, Color(0xFFFFE0F2).copy(alpha = 0.92f * fl), style = Stroke(0.07f, join = StrokeJoin.Round))
            }
            AppTheme.VAPOR -> {
                withTransform({ translate(0.12f, 0.08f) }) { drawPath(heart, pal.b.copy(alpha = 0.85f), style = Stroke(0.12f, join = StrokeJoin.Round)) }
                drawPath(heart, Color.White.copy(alpha = 0.20f))
                if (fr > 0.001f) clipRect(-1.4f, top, 1.4f, 1.2f) { drawPath(heart, Brush.verticalGradient(listOf(pal.c, pal.a), -0.6f, 0.9f)) }
                drawPath(heart, Color.White, style = Stroke(0.12f, join = StrokeJoin.Round))
            }
            AppTheme.PAPER -> {
                withTransform({ translate(0.07f, 0.12f) }) { drawPath(heart, Color.Black.copy(alpha = 0.28f)) }
                drawPath(heart, pal.ink.copy(alpha = 0.16f))
                if (fr > 0.001f) clipRect(-1.4f, top, 1.4f, 1.2f) { drawPath(heart, pal.a) }
                drawPath(heart, Color(0xFFFFFBF2), style = Stroke(0.11f, join = StrokeJoin.Round))
            }
            else -> {
                drawPath(heart, pal.b.copy(alpha = 0.22f), style = Stroke(0.34f, join = StrokeJoin.Round))
                drawPath(heart, Color.White.copy(alpha = 0.18f))
                if (fr > 0.001f) clipRect(-1.4f, top, 1.4f, 1.2f) { drawPath(heart, Brush.verticalGradient(listOf(pal.c, pal.a, pal.b), -0.6f, 0.9f)) }
                drawPath(heart, Color.White.copy(alpha = 0.85f), style = Stroke(0.10f, join = StrokeJoin.Round))
            }
        }
    }
}

/** Mini player progress: the theme's heart fills with colour as the song plays (a neon sign in Neon Tokyo), with a themed line beside it. */
@Composable
fun PackMiniProgress(fraction: () -> Float, playing: Boolean) {
    val theme = LocalAppTheme.current
    val pal = packPal(theme, LocalDark.current)
    val still = fxStill()
    val time = rememberFxTime(playing && !still)
    Canvas(Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(22.dp)) {
        val f = fraction().coerceIn(0f, 1f)
        val t = time.floatValue
        val r = 8.5.dp.toPx()
        val beat = if (playing && !still) 1f + 0.07f * max(0f, sin(t * 6.2f)) else 1f
        val cy = size.height / 2f
        drawPackHeart(theme, Offset(r * 1.2f, cy), r, f, pal, beat, t)
        val x0 = r * 2.9f; val x1 = size.width
        val xe = x0 + (x1 - x0) * f
        val sw = 3.dp.toPx()
        when (theme) {
            AppTheme.NEON -> {
                drawLine(pal.a.copy(alpha = 0.22f), Offset(x0, cy), Offset(x1, cy), 1.5.dp.toPx(), StrokeCap.Round)
                if (f > 0f) { drawLine(pal.a.copy(alpha = 0.2f), Offset(x0, cy), Offset(xe, cy), 8.dp.toPx(), StrokeCap.Round); drawLine(Color.White.copy(alpha = 0.92f), Offset(x0, cy), Offset(xe, cy), 2.dp.toPx(), StrokeCap.Round) }
            }
            AppTheme.PAPER -> {
                drawLine(pal.ink.copy(alpha = 0.18f), Offset(x0, cy), Offset(x1, cy), sw, StrokeCap.Round)
                if (f > 0f) { drawLine(Color.Black.copy(alpha = 0.25f), Offset(x0, cy + 1.5.dp.toPx()), Offset(xe, cy + 1.5.dp.toPx()), sw, StrokeCap.Round); drawLine(pal.a, Offset(x0, cy), Offset(xe, cy), sw, StrokeCap.Round) }
            }
            AppTheme.VAPOR -> {
                drawLine(Color.White.copy(alpha = 0.35f), Offset(x0, cy), Offset(x1, cy), sw, StrokeCap.Butt)
                if (f > 0f) drawLine(Brush.horizontalGradient(listOf(pal.a, pal.c), x0, max(xe, x0 + 2f)), Offset(x0, cy), Offset(xe, cy), sw, StrokeCap.Butt)
                drawCircle(Brush.verticalGradient(listOf(pal.c, pal.a), cy - sw * 1.6f, cy + sw * 1.6f), sw * 1.6f, Offset(xe, cy))
            }
            else -> {
                drawLine(Color.White.copy(alpha = 0.22f), Offset(x0, cy), Offset(x1, cy), sw, StrokeCap.Round)
                if (f > 0f) drawLine(Brush.horizontalGradient(listOf(pal.a, pal.c, pal.b), x0, max(xe, x0 + 2f)), Offset(x0, cy), Offset(xe, cy), sw, StrokeCap.Round)
                drawCircle(Color.White, sw * 0.9f, Offset(xe, cy))
            }
        }
    }
}

// ───────────────────────────── switch + tab icons ─────────────────────────────

@Composable
fun PackSwitchVisual(checked: Boolean, pressed: Boolean, enabled: Boolean, scale: Float) {
    val theme = LocalAppTheme.current
    val pal = packPal(theme, LocalDark.current)
    val still = fxStill()
    val pos = animateFloatAsState(if (checked) 1f else 0f, if (still) snap() else spring(dampingRatio = 0.55f, stiffness = 400f), label = "packSwitch")
    Canvas(Modifier.size(60.dp * scale, 36.dp * scale).graphicsLayer { alpha = if (enabled) 1f else 0.45f }) {
        val p = pos.value.coerceIn(0f, 1f)
        val lift = 3.dp.toPx()
        val tw = size.width - lift; val th = size.height - lift
        val d = th - 7.dp.toPx() * scale
        val cx = androidx.compose.ui.util.lerp(d / 2f + 4.dp.toPx(), tw - d / 2f - 4.dp.toPx(), pos.value)
        val cy = th / 2f
        val rr = CornerRadius(th / 2f)
        when (theme) {
            AppTheme.NEON -> {
                val col = lerp(pal.ink.copy(alpha = 0.4f), pal.a, p)
                if (p > 0.05f) drawRoundRect(pal.a.copy(alpha = 0.16f * p), Offset(-2.dp.toPx(), -2.dp.toPx()), Size(tw + 4.dp.toPx(), th + 4.dp.toPx()), CornerRadius(th / 2f + 2.dp.toPx()), style = Stroke(5.dp.toPx()))
                drawRoundRect(Color.Black.copy(alpha = 0.4f), Offset.Zero, Size(tw, th), rr)
                drawRoundRect(col, Offset.Zero, Size(tw, th), rr, style = Stroke(2.dp.toPx()))
                drawCircle(col.copy(alpha = 0.25f), d * 0.75f, Offset(cx, cy))
                drawCircle(col, d / 2f, Offset(cx, cy), style = Stroke(2.2.dp.toPx()))
            }
            AppTheme.VAPOR -> {
                drawRoundRect(pal.b, Offset(lift, lift), Size(tw, th), rr)
                drawRoundRect(Brush.horizontalGradient(listOf(lerp(pal.ink.copy(alpha = 0.25f), pal.a, p), lerp(pal.ink.copy(alpha = 0.25f), pal.c, p)), 0f, tw), Offset.Zero, Size(tw, th), rr)
                drawCircle(Brush.verticalGradient(listOf(pal.c, pal.a), cy - d / 2f, cy + d / 2f), d / 2f, Offset(cx, cy))
                for (k in 0 until 3) drawRect(pal.bg.copy(alpha = 0.8f), Offset(cx - d / 2f, cy + d * (0.02f + 0.14f * k)), Size(d, (0.8f + k * 0.6f).dp.toPx()))
            }
            AppTheme.PAPER -> {
                drawRoundRect(Color.Black.copy(alpha = 0.25f), Offset(1.dp.toPx(), lift), Size(tw, th), rr)
                drawRoundRect(lerp(pal.ink.copy(alpha = 0.20f), pal.a, p), Offset.Zero, Size(tw, th), rr)
                drawCircle(Color.Black.copy(alpha = 0.28f), d / 2f, Offset(cx + 1.dp.toPx(), cy + 2.dp.toPx()))
                drawCircle(Color(0xFFFFFBF2), d / 2f, Offset(cx, cy))
                drawCircle(Color.White.copy(alpha = 0.0f), 0f, Offset(cx, cy))
            }
            else -> {
                drawRoundRect(Brush.horizontalGradient(listOf(lerp(Color.White.copy(alpha = 0.16f), pal.a, p), lerp(Color.White.copy(alpha = 0.16f), pal.b, p)), 0f, tw), Offset.Zero, Size(tw, th), rr)
                if (p > 0.05f) drawCircle(Brush.radialGradient(listOf(pal.a.copy(alpha = 0.5f * p), Color.Transparent), Offset(cx, cy), d * 1.3f), d * 1.3f, Offset(cx, cy))
                drawCircle(Color.White, d / 2f, Offset(cx, cy))
            }
        }
    }
}

private object PackIcons {
    val house = Path().apply {
        moveTo(12f, 3.5f); lineTo(21f, 11f); lineTo(18.5f, 11f); lineTo(18.5f, 20f); lineTo(14f, 20f); lineTo(14f, 14f)
        lineTo(10f, 14f); lineTo(10f, 20f); lineTo(5.5f, 20f); lineTo(5.5f, 11f); lineTo(3f, 11f); close()
    }
}

private fun DrawScope.packGlyph(index: Int, color: Color, phase: Float) {
    when (index) {
        0 -> drawPath(PackIcons.house, color)
        1 -> fxShape(FxPaths.note, Offset(12f, 12f), 10f, color, 1f)
        2 -> for (k in 0 until 3) {
            val x = 6f + k * 6f
            val hgt = 6f + 9f * (0.5f + 0.5f * sin(phase * 5f + k * 1.7f))
            drawRoundRect(color, Offset(x - 2f, 20f - hgt), Size(4f, hgt), CornerRadius(2f, 2f))
        }
        else -> {
            drawCircle(color, 4.6f, Offset(12f, 12f), style = Stroke(2.4f))
            rotate(phase * 20f, Offset(12f, 12f)) {
                for (i in 0 until 8) {
                    val a = i * PI.toFloat() / 4f
                    drawLine(color, Offset(12f + cos(a) * 7.4f, 12f + sin(a) * 7.4f), Offset(12f + cos(a) * 10f, 12f + sin(a) * 10f), 2.2f, StrokeCap.Round)
                }
            }
        }
    }
}

@Composable
fun PackTabIcon(index: Int, tint: Color, on: Boolean, modifier: Modifier = Modifier) {
    val theme = LocalAppTheme.current
    val pal = packPal(theme, LocalDark.current)
    val anim = on && !fxStill()
    val time = rememberFxTime(anim)
    Canvas(modifier.size(22.dp)) {
        val t = time.floatValue
        val k = size.minDimension / 24f
        scale(k, Offset.Zero) {
            translate(0f, if (anim) sin(t * 5f) * 0.6f else 0f) {
                when (theme) {
                    AppTheme.PAPER -> translate(0.9f, 1.1f) { packGlyph(index, Color.Black.copy(alpha = 0.32f), t) }
                    AppTheme.VAPOR -> if (on) translate(1.2f, 1.0f) { packGlyph(index, pal.b, t) }
                    AppTheme.NEON, AppTheme.AURORA -> if (on) scale(1.22f, Offset(12f, 12f)) { packGlyph(index, tint.copy(alpha = 0.22f), t) }
                    else -> {}
                }
                packGlyph(index, tint, if (anim) t else 0f)
            }
        }
    }
}

// ───────────────────────────── song rows ─────────────────────────────

internal fun DrawScope.drawPackSongFill(theme: AppTheme, w: Float, h: Float, d: Float, dark: Boolean) {
    val pal = packPal(theme, dark)
    when (theme) {
        AppTheme.VAPOR -> {
            drawRect(Brush.horizontalGradient(listOf(pal.a.copy(alpha = 0.30f), pal.b.copy(alpha = 0.18f)), 0f, w), Offset.Zero, Size(w, h))
            var y = 0f; while (y < h) { drawLine(Color.Black.copy(alpha = if (dark) 0.14f else 0.05f), Offset(0f, y), Offset(w, y), 1f * d); y += 4f * d }
            drawRect(pal.a, Offset(max(0f, w - 2f * d), 0f), Size(min(2f * d, w), h))
        }
        AppTheme.PAPER -> {
            val p = Path().apply {
                moveTo(0f, 0f); lineTo(w, 0f)
                var y = 0f; var i = 0
                while (y < h) { y += 6f * d; lineTo(w - (if (i % 2 == 0) 3f else 0f) * d, min(y, h)); i++ }
                lineTo(0f, h); close()
            }
            drawPath(p, pal.a.copy(alpha = if (dark) 0.22f else 0.24f))
            drawLine(Color.White.copy(alpha = 0.35f), Offset(0f, 0.5f * d), Offset(w, 0.5f * d), 1f * d)
        }
        AppTheme.NEON -> {
            drawRect(pal.a.copy(alpha = if (dark) 0.14f else 0.12f), Offset.Zero, Size(w, h))
            drawLine(pal.a.copy(alpha = 0.25f), Offset(w, 2f * d), Offset(w, h - 2f * d), 7f * d, StrokeCap.Round)
            drawLine(Color.White.copy(alpha = 0.9f), Offset(w, 3f * d), Offset(w, h - 3f * d), 1.6f * d, StrokeCap.Round)
        }
        else -> {
            drawRect(Brush.horizontalGradient(listOf(pal.a.copy(alpha = 0.22f), pal.c.copy(alpha = 0.18f), pal.b.copy(alpha = 0.10f)), 0f, max(w, 1f)), Offset.Zero, Size(w, h))
            drawRect(pal.a.copy(alpha = 0.7f), Offset(max(0f, w - 1.5f * d), 0f), Size(min(1.5f * d, w), h))
        }
    }
}

internal fun DrawScope.drawPackRowFx(theme: AppTheme, dark: Boolean, current: Boolean, t: Float, e: Float, w: Float, h: Float, ox: Float, oy: Float) {
    val pal = packPal(theme, dark)
    if (current) when (theme) {
        AppTheme.VAPOR -> {
            drawRect(Brush.verticalGradient(listOf(pal.a, pal.b), 0f, h), Offset.Zero, Size(3.dp.toPx(), h))
            val sx = ((t * 0.45f) % 1f) * (w + 80.dp.toPx()) - 40.dp.toPx()
            drawRect(Brush.horizontalGradient(listOf(Color.Transparent, pal.b.copy(alpha = 0.85f), Color.Transparent), sx - 40.dp.toPx(), sx + 40.dp.toPx()), Offset(0f, h - 1.5.dp.toPx()), Size(w, 1.5.dp.toPx()))
        }
        AppTheme.PAPER -> {
            drawRoundRect(Color.Black.copy(alpha = 0.22f), Offset(0f, 4.dp.toPx()), Size(5.dp.toPx(), h - 8.dp.toPx()), CornerRadius(2.dp.toPx()))
            drawRoundRect(pal.a, Offset(0f, 3.dp.toPx()), Size(5.dp.toPx(), h - 8.dp.toPx()), CornerRadius(2.dp.toPx()))
            drawRoundRect(pal.a.copy(alpha = 0.7f), Offset(2.dp.toPx(), 2.dp.toPx()), Size(w - 4.dp.toPx(), h - 4.dp.toPx()), CornerRadius(6.dp.toPx()),
                style = Stroke(1.2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 5.dp.toPx()), -t * 20.dp.toPx())))
        }
        AppTheme.NEON -> {
            val fl = 0.7f + 0.3f * sin(t * 6f)
            drawRect(pal.a.copy(alpha = 0.9f * fl), Offset.Zero, Size(3.dp.toPx(), h))
            drawRect(pal.a.copy(alpha = 0.18f * fl), Offset(-3.dp.toPx(), 0f), Size(9.dp.toPx(), h))
            drawLine(pal.b.copy(alpha = 0.5f * fl), Offset(0f, h - 1.dp.toPx()), Offset(w, h - 1.dp.toPx()), 1.4.dp.toPx())
        }
        else -> {
            val sx = ((t * 0.18f) % 1f) * (w + 160.dp.toPx()) - 80.dp.toPx()
            drawRect(Brush.horizontalGradient(listOf(Color.Transparent, pal.a.copy(alpha = 0.22f), pal.b.copy(alpha = 0.18f), Color.Transparent), sx - 80.dp.toPx(), sx + 80.dp.toPx()), Offset.Zero, Size(w, h))
            drawRect(Brush.verticalGradient(listOf(pal.a, pal.b), 0f, h), Offset.Zero, Size(3.dp.toPx(), h))
        }
    }
    if (e < 1f) {
        if (theme == AppTheme.NEON && (e * 14f).toInt() % 2 == 0) drawRect(pal.a.copy(alpha = 0.16f * (1f - e)), Offset.Zero, Size(w, h))
        for (i in 0 until 10) {
            val ang = (i * 36f + (i % 3) * 9f) * PI.toFloat() / 180f
            val dist = (10f + (26f + (i % 4) * 12f) * e).dp.toPx()
            val c = Offset(ox + cos(ang) * dist, oy + sin(ang) * dist * 0.8f)
            val col = when (i % 3) { 0 -> pal.a; 1 -> pal.b; else -> pal.c }
            if (theme == AppTheme.PAPER) {
                rotate(e * 240f * (if (i % 2 == 0) 1f else -1f), c) {
                    drawRect(Color.Black.copy(alpha = 0.2f * (1f - e)), c - Offset(3.5.dp.toPx(), 2.dp.toPx()), Size(7.dp.toPx(), 7.dp.toPx()))
                    drawRect(col.copy(alpha = 1f - e), c - Offset(3.5.dp.toPx(), 3.5.dp.toPx()), Size(7.dp.toPx(), 7.dp.toPx()))
                }
            } else fxShape(if (i % 2 == 0) FxPaths.sparkle else FxPaths.star, c, (6.5f - 3f * e).dp.toPx(), col, 1f - e, e * 160f)
        }
    }
}

// ───────────────────────────── island ─────────────────────────────

fun packOfName(name: String): AppTheme? = runCatching { AppTheme.valueOf(name) }.getOrNull()?.takeIf { it.isPack }

fun packIslandBrush(theme: AppTheme, alpha: Float): Brush {
    val p = packPal(theme, true)
    return Brush.linearGradient(listOf(lerp(p.bg, p.a, 0.16f).copy(alpha = alpha), p.bg.copy(alpha = alpha), lerp(p.bg, p.b, 0.14f).copy(alpha = alpha)))
}

fun packIslandBorder(theme: AppTheme): Brush {
    val p = packPal(theme, true)
    return Brush.linearGradient(listOf(p.a.copy(alpha = 0.9f), p.b.copy(alpha = 0.9f), p.c.copy(alpha = 0.7f)))
}
