package com.khaas.player.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.max
import kotlin.math.min
import androidx.compose.ui.unit.IntOffset
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/*
 * Two extra looks for Khaas:
 *   DOODLE  "Magenta Doodle"  - girly magenta / bubblegum pink, hand-drawn doodle icons (stars, hearts, notes, treble clef,
 *                               flowers, swirls) that float, sway and pulse; confetti burst when a song is picked.
 *   SPIDER  "Spider-Verse"    - comic ink black, red / cyan / magenta glitch, halftone dots, a swaying spider web,
 *                               a spider-sense pulse while music plays, comic "POW" burst + RGB glitch on song pick.
 * Everything animated is drawn in the draw phase from the shared animation clock, and switches itself off in power saver / lite mode.
 */

// ───────────────────────────── palettes ─────────────────────────────

val DoodleMagenta = Color(0xFFD1127F)
val DoodleMagentaBright = Color(0xFFFF4FB8)
val DoodlePink = Color(0xFFF7A8DC)
val DoodleInk = Color(0xFF2B2340)
val DoodlePurple = Color(0xFFB06CFF)
val DoodleCyan = Color(0xFF35D0E8)
val DoodleYellow = Color(0xFFFFC83D)
val DoodleOrange = Color(0xFFFF8A3D)

val SpiderRed = Color(0xFFE62429)
val SpiderRedBright = Color(0xFFFF2D3D)
val SpiderCyan = Color(0xFF00E5FF)
val SpiderPink = Color(0xFFFF2EA6)
val SpiderYellow = Color(0xFFFFE600)
val SpiderInk = Color(0xFF0B0A14)

fun doodleAccent(dark: Boolean): Color = if (dark) DoodleMagentaBright else DoodleMagenta
fun spiderAccent(dark: Boolean): Color = if (dark) SpiderRedBright else Color(0xFFC8102E)

/** The theme currently in use, readable anywhere below KhaasTheme. */
val LocalAppTheme = compositionLocalOf { AppTheme.LENS }

val AppTheme.isFx: Boolean get() = this == AppTheme.DOODLE || this == AppTheme.SPIDER || this.isPack

internal val doodleConfetti = listOf(DoodleMagentaBright, DoodlePink, DoodlePurple, DoodleCyan, DoodleYellow)

// ───────────────────────────── time source ─────────────────────────────

/**
 * Frame budget of the fx themes. It follows the refresh rate chosen in Settings (60 / 90 / 120); "system default" is held at 60 so
 * decoration never burns a 120 Hz panel. Slow ambient motion (backgrounds) runs at half of that: it looks the same and costs half.
 */
object FxPace {
    @Volatile var fps = 0
    fun interval(divider: Int): Long = 1_000_000_000L / max(15, kotlin.math.min(if (fps > 0) fps else 60, if (FxMode.optimized) 40 else 1000) / max(1, divider))
}

/**
 * Seconds of animation time. Read it ONLY in draw blocks. It is paced to [FxPace], only counts time while [active] (so a paused
 * or hidden effect freezes and resumes without a jump), and does nothing while the app is in the background, the reel covers
 * the screen or (for [ambient] backgrounds) a list or the pager is being dragged.
 */
@Composable
internal fun rememberFxTime(active: Boolean, divider: Int = 1, ambient: Boolean = false): MutableFloatState {
    val t = remember { mutableFloatStateOf(0f) }
    val on = active && FxMode.animations && AppState.foreground && !AppState.reelOpen && !AppState.gameOpen
    rememberSharedAnimationSubscription(on)
    LaunchedEffect(on, divider) {
        if (!on) return@LaunchedEffect
        var last = -1L; var due = 0L
        SharedAnimationClock.frames.collect { n ->
            if (n == 0L) return@collect
            if (last < 0L) { last = n; due = n; return@collect }          // the first value is an old replay of the clock
            if (ambient && !AppState.playerOpen && (AppState.pagerMoving || AppState.listScrolling)) { last = n; return@collect }
            if (n + 2_000_000L < due) return@collect
            val step = FxPace.interval(divider)
            due = if (n - due > step * 2) n + step else due + step
            val dt = ((n - last) / 1_000_000_000f).coerceIn(0f, 0.1f)
            last = n
            var v = t.floatValue + dt
            if (v > 3600f) v -= 3600f
            t.floatValue = v
        }
    }
    return t
}

// ───────────────────────────── unit shapes ─────────────────────────────

internal object FxPaths {
    val star = Path().apply {
        for (i in 0 until 10) {
            val r = if (i % 2 == 0) 1f else 0.45f
            val a = (-90.0 + i * 36.0) * PI / 180.0
            val x = (r * cos(a)).toFloat(); val y = (r * sin(a)).toFloat()
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }

    val heart = Path().apply {
        moveTo(0f, 0.9f)
        cubicTo(-1.25f, 0.15f, -0.95f, -0.95f, 0f, -0.3f)
        cubicTo(0.95f, -0.95f, 1.25f, 0.15f, 0f, 0.9f)
        close()
    }

    val note = Path().apply {
        addOval(Rect(-0.8f, 0.2f, 0.05f, 0.85f))
        moveTo(-0.02f, 0.5f); lineTo(-0.02f, -0.9f); lineTo(0.12f, -0.9f); lineTo(0.12f, 0.5f); close()
        moveTo(0.12f, -0.9f)
        cubicTo(0.7f, -0.6f, 0.95f, -0.2f, 0.55f, 0.2f)
        cubicTo(0.78f, -0.25f, 0.4f, -0.5f, 0.12f, -0.5f)
        close()
    }

    val sparkle = Path().apply {
        moveTo(0f, -1f)
        quadraticBezierTo(0.12f, -0.12f, 1f, 0f)
        quadraticBezierTo(0.12f, 0.12f, 0f, 1f)
        quadraticBezierTo(-0.12f, 0.12f, -1f, 0f)
        quadraticBezierTo(-0.12f, -0.12f, 0f, -1f)
        close()
    }

    val play = Path().apply {
        moveTo(-0.7f, -0.9f); lineTo(0.95f, 0f); lineTo(-0.7f, 0.9f); close()
    }

    val flower = Path().apply {
        for (k in 0 until 5) {
            val a = (k * 72.0 - 90.0) * PI / 180.0
            val cx = (0.56 * cos(a)).toFloat(); val cy = (0.56 * sin(a)).toFloat()
            addOval(Rect(cx - 0.4f, cy - 0.4f, cx + 0.4f, cy + 0.4f))
        }
        addOval(Rect(-0.3f, -0.3f, 0.3f, 0.3f))
    }

    val spiral = Path().apply {
        val steps = 44
        for (i in 0..steps) {
            val f = i / steps.toFloat()
            val a = f * 3.2f * PI.toFloat()
            val r = 0.08f + 0.92f * f
            val x = r * cos(a); val y = r * sin(a)
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
    }

    /** Treble clef as ONE stroked line, about 2 units tall (y runs -1..1). */
    val clef = Path().apply {
        val p = floatArrayOf(
            -0.11f, 0.40f,
            -0.11f, 0.50f, 0.05f, 0.53f, 0.07f, 0.42f,
            0.08f, 0.30f, 0.05f, 0.05f, 0.02f, -0.18f,
            0.00f, -0.32f, -0.01f, -0.44f, 0.05f, -0.49f,
            0.13f, -0.45f, 0.14f, -0.28f, 0.04f, -0.12f,
            -0.06f, 0.00f, -0.17f, 0.10f, -0.16f, 0.22f,
            -0.15f, 0.34f, 0.07f, 0.34f, 0.14f, 0.22f,
            0.20f, 0.11f, 0.10f, -0.02f, -0.01f, 0.02f,
            -0.09f, 0.05f, -0.10f, 0.15f, -0.04f, 0.19f
        )
        moveTo(p[0] * 2f, p[1] * 2f)
        var i = 2
        while (i + 5 < p.size) {
            cubicTo(p[i] * 2f, p[i + 1] * 2f, p[i + 2] * 2f, p[i + 3] * 2f, p[i + 4] * 2f, p[i + 5] * 2f)
            i += 6
        }
    }

    /** Spider-Verse tab icon: a web in a 24-unit box, built once. */
    val webIcon = Path().apply {
        for (k in 0 until 8) {
            val a = (k * 45.0) * PI / 180.0
            moveTo(12f, 12f); lineTo(12f + (10.5 * cos(a)).toFloat(), 12f + (10.5 * sin(a)).toFloat())
        }
        for (r in floatArrayOf(3.6f, 7f, 10f)) for (k in 0 until 8) {
            val a1 = (k * 45.0) * PI / 180.0; val a2 = ((k + 1) * 45.0) * PI / 180.0
            val am = (a1 + a2) / 2.0
            val sag = r * 0.88
            val x1 = 12f + (r * cos(a1)).toFloat(); val y1 = 12f + (r * sin(a1)).toFloat()
            val x2 = 12f + (r * cos(a2)).toFloat(); val y2 = 12f + (r * sin(a2)).toFloat()
            if (k == 0) moveTo(x1, y1)
            quadraticBezierTo(12f + (sag * cos(am)).toFloat(), 12f + (sag * sin(am)).toFloat(), x2, y2)
        }
    }

    /** Spider legs of the Spider-Verse tab icon, built once. */
    val legsIcon = Path().apply {
        for (sd in intArrayOf(-1, 1)) for (k in 0 until 4) {
            val yEnd = 5f + k * 5.2f
            moveTo(12f + sd * 2.6f, 11f + k * 1.4f)
            lineTo(12f + sd * 8f, yEnd - 3.4f)
            lineTo(12f + sd * 10.6f, yEnd)
        }
    }

    /** Comic "POW" starburst. */
    val burst = Path().apply {
        val n = 16
        for (i in 0 until n * 2) {
            val r = if (i % 2 == 0) 1f else (if (i % 4 == 1) 0.62f else 0.7f)
            val a = (i * (180.0 / n) - 90.0) * PI / 180.0
            val x = (r * cos(a)).toFloat(); val y = (r * sin(a)).toFloat()
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }

    fun idOf(p: Path): Int = when {
        p === star -> 0; p === heart -> 1; p === note -> 2; p === sparkle -> 3; p === play -> 4
        p === flower -> 5; p === spiral -> 6; p === clef -> 7; p === burst -> 8; else -> -1
    }
    fun byId(i: Int): Path = when (i) { 0 -> star; 1 -> heart; 2 -> note; 3 -> sparkle; 4 -> play; 5 -> flower; 6 -> spiral; 7 -> clef; else -> burst }
}

/** Draws a baked white picture of shape [id] about [c], [r] units big, tinted. */
private fun DrawScope.blit(img: ImageBitmap, id: Int, c: Offset, r: Float, rotDeg: Float, color: Color, alpha: Float) {
    val k = r / FxSprites.unitPx(id)
    val wI = img.width; val hI = img.height
    withTransform({ translate(c.x, c.y); if (rotDeg != 0f) rotate(rotDeg, Offset.Zero); scale(k, k, Offset.Zero) }) {
        drawImage(
            img, srcOffset = IntOffset.Zero, srcSize = IntSize(wI, hI), dstOffset = IntOffset(-wI / 2, -hI / 2), dstSize = IntSize(wI, hI),
            alpha = alpha * color.alpha, colorFilter = FxSprites.tint(color), filterQuality = FilterQuality.Medium
        )
    }
}

internal fun DrawScope.fxShape(
    path: Path, c: Offset, r: Float, color: Color, alpha: Float, rotDeg: Float = 0f, outline: Color? = null
) {
    if (alpha <= 0.01f || r <= 0.5f) return
    val id = FxPaths.idOf(path)
    if (id >= 0) {
        val fill = FxSprites.get(id, 0)
        val ring = if (outline != null) FxSprites.get(id, 1) else null
        if (fill != null && (outline == null || ring != null)) {
            blit(fill, id, c, r, rotDeg, color, alpha)
            if (outline != null && ring != null) blit(ring, id, c, r, rotDeg, outline, alpha)
            return
        }
    }
    withTransform({ translate(c.x, c.y); rotate(rotDeg, Offset.Zero); scale(r, r, Offset.Zero) }) {
        drawPath(path, color.copy(alpha = alpha))
        if (outline != null) drawPath(path, outline.copy(alpha = alpha), style = Stroke(0.14f, join = StrokeJoin.Round))
    }
}

internal fun DrawScope.fxLine(path: Path, c: Offset, r: Float, color: Color, alpha: Float, rotDeg: Float, width: Float) {
    if (alpha <= 0.01f || r <= 0.5f) return
    val id = FxPaths.idOf(path)
    val slot = FxSprites.slotOfWidth(width)
    if (id >= 0 && slot >= 0) {
        val img = FxSprites.get(id, slot)
        if (img != null) { blit(img, id, c, r, rotDeg, color, alpha); return }
    }
    withTransform({ translate(c.x, c.y); rotate(rotDeg, Offset.Zero); scale(r, r, Offset.Zero) }) {
        drawPath(path, color.copy(alpha = alpha), style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

// ───────────────────────────── Magenta Doodle background ─────────────────────────────

private class Doodle(val kind: Int, val x: Float, val y: Float, val size: Float, val phase: Float, val speed: Float, val color: Color)

private val doodleField: List<Doodle> = run {
    val r = kotlin.random.Random(11)
    List(24) { i ->
        Doodle(
            kind = i % 8, x = r.nextFloat(), y = r.nextFloat(), size = 9f + r.nextFloat() * 15f,
            phase = r.nextFloat() * 6.28f, speed = 0.5f + r.nextFloat() * 0.9f, color = doodleConfetti[i % doodleConfetti.size]
        )
    }
}

@Composable
fun DoodleBackground(animate: Boolean) {
    val dark = LocalDark.current
    val still = fxStill()
    val run = animate && !still
    val time = rememberFxTime(run, divider = 2, ambient = true)
    val playing = LensPlayState.playing && !still
    val beat by animateFloatAsState(if (playing) 1f else 0f, tween(500), label = "doodleBeat")
    val bg = if (dark) Color(0xFF16081C) else Color(0xFFFBE3FA)
    val ink = if (dark) Color(0xFFFFEAF8) else DoodleInk
    // static pretty glow, drawn once (no animated state is read here)
    Canvas(Modifier.fillMaxSize().graphicsLayer()) {          // own layer: never re-recorded when the moving layer redraws
        drawRect(bg)
        drawRect(Brush.radialGradient(listOf(DoodleMagentaBright.copy(alpha = if (dark) 0.20f else 0.22f), Color.Transparent), Offset(size.width * 0.9f, size.height * 0.05f), size.maxDimension * 0.7f))
        drawRect(Brush.radialGradient(listOf(DoodlePurple.copy(alpha = if (dark) 0.18f else 0.20f), Color.Transparent), Offset(size.width * 0.05f, size.height * 0.95f), size.maxDimension * 0.75f))
    }
    Canvas(Modifier.fillMaxSize().graphicsLayer()) {
        val t = time.floatValue
        val w = size.width; val h = size.height
        val a0 = if (dark) 0.50f else 0.60f
        // the big treble clef: sways, and bounces to the music
        val bounce = 1f + 0.05f * beat * sin(t * 7f)
        val cs = size.minDimension * 0.17f * bounce
        val cc = Offset(w * 0.5f + sin(t * 0.5f) * 10.dp.toPx(), h * 0.80f)
        fxLine(FxPaths.clef, cc, cs, ink, 0.20f, sin(t * 0.7f) * 5f, 0.34f)
        fxLine(FxPaths.clef, cc, cs, DoodlePink, 0.40f, sin(t * 0.7f) * 5f, 0.22f)
        for (d in doodleField) {
            val yf = (((d.y - t * 0.010f * d.speed) % 1f) + 1f) % 1f
            val edge = sin(yf * PI.toFloat()).coerceIn(0f, 1f)
            val cx = d.x * w + sin(t * 0.35f * d.speed + d.phase) * 18.dp.toPx()
            val cy = yf * h
            val rot = sin(t * 0.8f * d.speed + d.phase) * 18f
            val pulse = 1f + 0.14f * beat * sin(t * 6.3f + d.phase)
            val r = d.size.dp.toPx() * pulse
            val al = a0 * edge
            when (d.kind) {
                0 -> fxShape(FxPaths.star, Offset(cx, cy), r, d.color, al, rot, ink)
                1 -> fxShape(FxPaths.heart, Offset(cx, cy), r, d.color, al, rot * 0.5f, ink)
                2 -> fxShape(FxPaths.note, Offset(cx, cy), r, d.color, al, rot, ink)
                3 -> fxShape(FxPaths.sparkle, Offset(cx, cy), r * 0.9f, d.color, al, rot + t * 20f, null)
                4 -> fxLine(FxPaths.spiral, Offset(cx, cy), r * 0.9f, d.color, al, rot * 2f, 0.16f)
                5 -> fxShape(FxPaths.play, Offset(cx, cy), r * 0.8f, d.color, al, rot, ink)
                6 -> fxShape(FxPaths.flower, Offset(cx, cy), r, d.color, al, rot + t * 12f, ink)
                else -> fxLine(FxPaths.clef, Offset(cx, cy), r * 0.9f, d.color, al, rot, 0.20f)
            }
        }
    }
}

// ───────────────────────────── Spider-Verse background ─────────────────────────────

private class WebCache { var key = 0L; val paths = arrayOfNulls<Path>(2) }

private fun DrawScope.drawHalftone(bg: Color, dark: Boolean) {
    drawRect(bg)
    val step = 13.dp.toPx()
    val maxR = step * 0.52f
    fun field(origin: Offset, reach: Float, color: Color) {
        var y = 0f
        var row = 0
        while (y < size.height + step) {
            var x = if (row % 2 == 0) 0f else step / 2f
            while (x < size.width + step) {
                val d = hypot(x - origin.x, y - origin.y)
                val rr = maxR * (1f - d / reach)
                if (rr > 0.7f) drawCircle(color, rr, Offset(x, y))
                x += step
            }
            y += step * 0.866f
            row++
        }
    }
    val reach = size.maxDimension * 0.62f
    field(Offset(0f, size.height), reach, SpiderPink.copy(alpha = if (dark) 0.28f else 0.30f))
    field(Offset(size.width, 0f), reach * 0.8f, SpiderCyan.copy(alpha = if (dark) 0.20f else 0.30f))
}

/** One web (radial strands + sagging rings) as a single path at rest; the sway is a canvas rotation, so nothing is rebuilt per frame. */
private fun buildWeb(origin: Offset, fromDeg: Float, toDeg: Float, reach: Float): Path {
    val web = Path()
    val strands = 7
    val rad = PI.toFloat() / 180f
    for (s in 0..strands) {
        val a = (fromDeg + (toDeg - fromDeg) * s / strands.toFloat()) * rad
        web.moveTo(origin.x, origin.y)
        web.lineTo(origin.x + cos(a) * reach, origin.y + sin(a) * reach)
    }
    for (k in 1..9) {
        val rk = reach * k / 9f
        for (s in 0 until strands) {
            val a1 = (fromDeg + (toDeg - fromDeg) * s / strands.toFloat()) * rad
            val a2 = (fromDeg + (toDeg - fromDeg) * (s + 1) / strands.toFloat()) * rad
            val am = (a1 + a2) / 2f
            val sag = rk * 0.90f
            web.moveTo(origin.x + cos(a1) * rk, origin.y + sin(a1) * rk)
            web.quadraticBezierTo(origin.x + cos(am) * sag, origin.y + sin(am) * sag, origin.x + cos(a2) * rk, origin.y + sin(a2) * rk)
        }
    }
    return web
}

/** One web from its stored picture (a quarter-size PNG baked once); until it is ready the live path is drawn. */
private fun DrawScope.drawSpiderWeb(
    cache: WebCache, slot: Int, origin: Offset, dirX: Int, dirY: Int, fromDeg: Float, toDeg: Float, reach: Float,
    color: Color, alpha: Float, sway: Float, pulse: Float
) {
    val m = (reach * 0.035f).toInt()
    val bw = min(reach, size.width).toInt() + m; val bh = min(reach, size.height).toInt() + m
    val left = if (dirX < 0) origin.x.toInt() - bw else origin.x.toInt()
    val top = if (dirY > 0) origin.y.toInt() else origin.y.toInt() - bh
    val key = "web${slot}_${bw}x${bh}_${(density * 100f).toInt()}"
    val img = FxBitmaps.peek(key)
    val sw = 1.1f * density
    withTransform({ rotate(sway, origin); scale(pulse, pulse, origin) }) {
        if (img != null) {
            drawImage(
                img, srcOffset = IntOffset.Zero, srcSize = IntSize(img.width, img.height), dstOffset = IntOffset(left, top), dstSize = IntSize(bw, bh),
                alpha = alpha, colorFilter = FxSprites.tint(color), filterQuality = FilterQuality.Low
            )
        } else {
            FxBitmaps.request(key, (bw * 0.5f).toInt().coerceAtLeast(1), (bh * 0.5f).toInt().coerceAtLeast(1), density * 0.5f) {
                withTransform({ scale(0.5f, 0.5f, Offset.Zero); translate(-left.toFloat(), -top.toFloat()) }) {
                    drawPath(buildWeb(origin, fromDeg, toDeg, reach), Color.White, style = Stroke(sw, cap = StrokeCap.Round))
                }
            }
            val live = cache.paths[slot] ?: buildWeb(origin, fromDeg, toDeg, reach).also { cache.paths[slot] = it }
            drawPath(live, color.copy(alpha = alpha), style = Stroke(sw, cap = StrokeCap.Round))
        }
    }
}

@Composable
fun SpiderBackground(animate: Boolean) {
    val dark = LocalDark.current
    val still = fxStill()
    val run = animate && !still
    val time = rememberFxTime(run, divider = 2, ambient = true)
    val playing = LensPlayState.playing && !still
    val sense by animateFloatAsState(if (playing) 1f else 0f, tween(400), label = "spiderSense")
    val bg = if (dark) SpiderInk else Color(0xFFF2EEE3)
    val line = if (dark) Color.White else SpiderInk
    // static layer: base colour + halftone dots live in a stored half-size PNG (baked once per install and screen size)
    Spacer(Modifier.fillMaxSize().graphicsLayer().drawBehind {
        FxBitmaps.version.intValue                      // repaint when the stored picture has been loaded
        val wI = size.width.toInt().coerceAtLeast(1); val hI = size.height.toInt().coerceAtLeast(1)
        val key = "halftone_${if (dark) 1 else 0}_${wI}x${hI}_${(density * 100f).toInt()}"
        val img = FxBitmaps.peek(key)
        if (img == null) {
            drawRect(bg)
            FxBitmaps.request(key, (wI * 0.5f).toInt().coerceAtLeast(1), (hI * 0.5f).toInt().coerceAtLeast(1), density * 0.5f) { drawHalftone(bg, dark) }
        } else drawImage(img, dstSize = IntSize(wI, hI), filterQuality = FilterQuality.Low)
    })
    // animated layer (its own layer): swaying webs, spider-sense pulse, glitch slices
    val webs = remember { WebCache() }
    Spacer(Modifier.fillMaxSize().graphicsLayer().drawBehind {
        FxBitmaps.version.intValue
        val t = time.floatValue
        val w = size.width; val h = size.height
        val diag = hypot(w, h)
        val sizeKey = w.toLong() * 7919L + h.toLong()
        if (webs.key != sizeKey) { webs.key = sizeKey; webs.paths[0] = null; webs.paths[1] = null }
        val a = if (dark) 0.22f else 0.24f
        val pulse = 1f + 0.012f * sin(t * 1.3f)
        drawSpiderWeb(webs, 0, Offset(w, 0f), -1, 1, 90f, 180f, diag * 0.55f, line, a, sin(t * 0.8f) * 1.6f, pulse)
        drawSpiderWeb(webs, 1, Offset(0f, h), 1, -1, 270f, 360f, diag * 0.34f, line, a, sin(t * 0.7f + 1f) * 1.6f, pulse)
        // spider-sense: red rings radiate from the web while music plays
        if (sense > 0.02f) {
            for (k in 0 until 2) {
                val p = ((t / 1.7f) + k * 0.5f) % 1f
                drawCircle(SpiderRed.copy(alpha = (1f - p) * 0.38f * sense), diag * 0.55f * p, Offset(w, 0f), style = Stroke(2.dp.toPx()))
            }
        }
        // film glitch: a short burst of colour-split slices every few seconds
        val cycle = t % 4.5f
        if (run && cycle < 0.22f) {
            val seed = (cycle * 40f).toInt()
            for (k in 0 until 3) {
                val y = (((seed * 37 + k * 53) % 100) / 100f) * h
                val off = (((seed * 13 + k * 7) % 9) - 4) * 4.dp.toPx()
                drawRect(SpiderCyan.copy(alpha = 0.22f), Offset(off, y), Size(w, (6 + 10 * k).dp.toPx()))
                drawRect(SpiderPink.copy(alpha = 0.22f), Offset(-off, y + 4.dp.toPx()), Size(w, (5 + 6 * k).dp.toPx()))
            }
        }
    })
}

// ───────────────────────────── song selection effects ─────────────────────────────

/**
 * Goes on a song row (after its background). The playing song gets a themed mark, and the moment a song becomes
 * the current one a short burst plays: confetti hearts and stars (Doodle) or a comic POW + RGB glitch (Spider-Verse).
 */
fun Modifier.themeRowFx(current: Boolean): Modifier = composed {
    val theme = LocalAppTheme.current
    val fx = theme.isFx && !fxStill()
    val accent = MaterialTheme.colorScheme.primary
    val dark = LocalDark.current
    val burst = remember { Animatable(1f) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(current) {
        if (first) { first = false; return@LaunchedEffect }
        if (current && fx) { burst.snapTo(0f); burst.animateTo(1f, tween(800, easing = LinearOutSlowInEasing)) }
    }
    val time = rememberFxTime(fx && current)
    if (!fx) this else this.drawWithContent {
        drawContent()
        val w = size.width; val h = size.height
        val t = time.floatValue
        val e = burst.value
        val ox = 36.dp.toPx(); val oy = h / 2f
        if (theme.isPack) { drawPackRowFx(theme, dark, current, t, e, w, h, ox, oy); return@drawWithContent }
        if (theme == AppTheme.DOODLE) {
            val ink = if (dark) Color(0xFFFFEAF8) else DoodleInk
            if (current) {
                val inset = 2.dp.toPx()
                drawRoundRect(
                    accent.copy(alpha = 0.85f), Offset(inset, inset), Size(w - 2 * inset, h - 2 * inset), CornerRadius(14.dp.toPx()),
                    style = Stroke(1.6.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(9.dp.toPx(), 6.dp.toPx()), -t * 30.dp.toPx()))
                )
                for (k in 0 until 3) {
                    val tw = 0.5f + 0.5f * sin(t * 4f + k * 2.1f)
                    fxShape(FxPaths.sparkle, Offset(w - (64 + k * 22).dp.toPx(), h * (0.28f + 0.22f * k)), (2.5f + 3.5f * tw).dp.toPx(), doodleConfetti[k], 0.95f * tw)
                }
            }
            if (e < 1f) for (i in 0 until 12) {
                val ang = (i * 30f + (i % 3) * 7f) * PI.toFloat() / 180f
                val dist = (12f + (28f + (i % 4) * 14f) * e).dp.toPx()
                val c = Offset(ox + cos(ang) * dist, oy + sin(ang) * dist * 0.8f)
                val path = when (i % 3) { 0 -> FxPaths.star; 1 -> FxPaths.heart; else -> FxPaths.sparkle }
                fxShape(path, c, (7f - 3.5f * e).dp.toPx(), doodleConfetti[i % doodleConfetti.size], 1f - e, e * 200f * (if (i % 2 == 0) 1f else -1f), ink)
            }
        } else {
            if (current) {
                drawRect(accent, Offset.Zero, Size(3.dp.toPx(), h))
                if ((t * 10f).toInt() % 23 == 0) {
                    drawRect(SpiderCyan.copy(alpha = 0.8f), Offset(2.dp.toPx(), 0f), Size(2.dp.toPx(), h))
                    drawRect(SpiderPink.copy(alpha = 0.8f), Offset(-1.dp.toPx(), 0f), Size(2.dp.toPx(), h))
                }
                val sx = ((t * 0.5f) % 1f) * (w + 80.dp.toPx()) - 40.dp.toPx()
                drawRect(
                    Brush.horizontalGradient(listOf(Color.Transparent, SpiderCyan.copy(alpha = 0.85f), Color.Transparent), sx - 40.dp.toPx(), sx + 40.dp.toPx()),
                    Offset(0f, h - 1.5.dp.toPx()), Size(w, 1.5.dp.toPx())
                )
            }
            if (e < 1f) {
                val rr = (10f + 34f * e).dp.toPx()
                fxShape(FxPaths.burst, Offset(ox, oy), rr, SpiderYellow, (1f - e) * 0.95f, 12f * e, Color.Black)
                fxShape(FxPaths.burst, Offset(ox, oy), rr * 0.62f, SpiderRed, (1f - e) * 0.95f, -10f * e)
                val band = (e * 20f).toInt()
                for (k in 0 until 3) {
                    val y = (((band * 37 + k * 53) % 100) / 100f) * h
                    val off = (((band * 13 + k * 7) % 9) - 4) * 3.dp.toPx()
                    drawRect(SpiderCyan.copy(alpha = 0.35f * (1f - e)), Offset(off, y), Size(w, 5.dp.toPx()))
                    drawRect(SpiderPink.copy(alpha = 0.35f * (1f - e)), Offset(-off, y + 3.dp.toPx()), Size(w, 4.dp.toPx()))
                }
                // a web-shot line flicks from the right edge to the cover
                val p = (e * 3f).coerceIn(0f, 1f)
                val from = Offset(w, h * 0.15f)
                val to = Offset(ox, oy)
                drawLine(Color.White.copy(alpha = (1f - e) * 0.9f), from, Offset(from.x + (to.x - from.x) * p, from.y + (to.y - from.y) * p), 1.5.dp.toPx(), StrokeCap.Round)
            }
        }
    }
}

// ───────────────────────────── tab icons ─────────────────────────────

internal fun DrawScope.drawFxIcon(doodle: Boolean, index: Int, color: Color, phase: Float) {
    val c = Offset(12f, 12f)
    when (index) {
        0 -> if (doodle) fxShape(FxPaths.heart, Offset(12f, 12.6f), 9.4f, color, 1f)
        else drawPath(FxPaths.webIcon, color, style = Stroke(1.3f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        1 -> if (doodle) fxShape(FxPaths.note, c, 10f, color, 1f)
        else {
            // a comic burst outline with a small note inside
            fxLine(FxPaths.burst, c, 11.2f, color, 1f, 0f, 0.1f)
            fxShape(FxPaths.note, Offset(11.7f, 12.2f), 5.6f, color, 1f)
        }
        2 -> for (k in 0 until 3) {
            val x = 6f + k * 6f
            val hgt = 6f + 9f * (0.5f + 0.5f * sin(phase * 5f + k * 1.7f))
            if (doodle) drawRoundRect(color, Offset(x - 2f, 20f - hgt), Size(4f, hgt), CornerRadius(2f, 2f))
            else drawPath(Path().apply {
                moveTo(x - 2f, 20f); lineTo(x - 2f, 20f - hgt + 3f); lineTo(x, 20f - hgt); lineTo(x + 2f, 20f - hgt + 3f); lineTo(x + 2f, 20f); close()
            }, color)
        }
        else -> if (doodle) fxShape(FxPaths.flower, Offset(12f, 12f), 10.2f, color, 1f, phase * 20f)
        else {
            drawCircle(color, 3.2f, Offset(12f, 13.4f))
            drawCircle(color, 2f, Offset(12f, 9.2f))
            drawPath(FxPaths.legsIcon, color, style = Stroke(1.3f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** The bottom-bar icons of the two new themes (heart/note/bars/flower for Doodle, web/note/bars/spider for Spider-Verse). */
@Composable
fun FxTabIcon(index: Int, tint: Color, on: Boolean, modifier: Modifier = Modifier) {
    if (LocalAppTheme.current.isPack) { PackTabIcon(index, tint, on, modifier); return }
    val doodle = LocalAppTheme.current == AppTheme.DOODLE
    val anim = on && !fxStill() // keep the selected-tab animation, independent of playback
    val time = rememberFxTime(anim)
    Canvas(modifier.size(22.dp)) {
        val t = time.floatValue
        val k = size.minDimension / 24f
        val wig = if (anim && doodle) sin(t * 7f) * 10f else 0f
        rotate(wig) {
            scale(k, Offset.Zero) {
                if (anim && !doodle && (t * 6f).toInt() % 9 == 0) {
                    translate(1.4f, 0f) { drawFxIcon(false, index, SpiderCyan, t) }
                    translate(-1.4f, 0f) { drawFxIcon(false, index, SpiderPink, t) }
                }
                drawFxIcon(doodle, index, tint, if (anim) t else 0f)
            }
        }
    }
}
