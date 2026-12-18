package com.khaas.player.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.compose.foundation.shape.CircleShape
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/*
 * Controls and surfaces for Magenta Doodle and Spider-Verse (the colours, backgrounds and tab icons live in ThemeFx.kt).
 *   - play / pause:   Spider-Verse: pause is a web that spins and threads in, play shoots out of it with speed streaks.
 *                     Doodle: a whirlpool swirl turns the play triangle into a beating heart and back.
 *   - previous / next: whip sideways with a glitch trail (Spider-Verse) or a bouncy sparkle trail (Doodle).
 *   - cards:          Spider-Verse comic panels (cut corners, halftone shading, hard offset shadow),
 *                     Doodle stickers (rounded, ink outline, hard shadow, little sparkle).
 *   - seek / mini progress / slider: a web thread with a dangling spider (Spider-Verse) or a wavy line with a heart (Doodle).
 *   - switch:         a slanted web switch (Spider-Verse) or a star / heart sticker switch (Doodle).
 * Everything falls back to nothing (the old look) in the other themes, and stays still in power saver.
 */

// ───────────────────────────── helpers ─────────────────────────────

/** Ink colour used for outlines in the current fx theme (readable in light and dark). */
@Composable internal fun fxInk(): Color {
    val dark = LocalDark.current
    if (LocalAppTheme.current.isPack) return packPal(LocalAppTheme.current, dark).ink
    return if (LocalAppTheme.current == AppTheme.DOODLE) (if (dark) Color(0xFFFFB3E0) else DoodleInk)
    else (if (dark) Color.White else SpiderInk)
}

/** Comic panel with two cut corners (top-left and bottom-right). */
class SlantShape(private val cut: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val c = with(density) { cut.toPx() }.coerceAtMost(min(size.width, size.height) / 2f)
        val w = size.width
        val h = size.height
        return Outline.Generic(Path().apply {
            moveTo(c, 0f); lineTo(w, 0f); lineTo(w, h - c); lineTo(w - c, h); lineTo(0f, h); lineTo(0f, c); close()
        })
    }
}

/** The shape a card should have: comic panel in Spider-Verse, a rounder sticker in Doodle (when [round] is given), otherwise [default]. */
@Composable fun themedShape(default: Shape, cut: Dp = 16.dp, round: Dp? = null): Shape = when (LocalAppTheme.current) {
    AppTheme.SPIDER -> remember(cut) { SlantShape(cut) }
    AppTheme.VAPOR, AppTheme.PAPER, AppTheme.NEON, AppTheme.AURORA -> packShape(LocalAppTheme.current, default, cut, round)
    AppTheme.DOODLE -> if (round != null) remember(round) { RoundedCornerShape(round) } else default
    else -> default
}

private fun outlinePath(o: Outline): Path = when (o) {
    is Outline.Generic -> o.path
    is Outline.Rounded -> Path().apply { addRoundRect(o.roundRect) }
    is Outline.Rectangle -> Path().apply { addRect(o.rect) }
}

private fun DrawScope.halftoneCorner(dark: Boolean) {
    val step = 9.dp.toPx()
    val reach = min(size.width * 0.55f, size.height * 1.3f).coerceAtLeast(step * 3f)
    val col = if (dark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.22f)
    val ox = size.width
    val oy = size.height
    var y = oy
    var row = 0
    while (y > oy - reach) {
        var x = if (row % 2 == 0) ox else ox - step / 2f
        while (x > ox - reach) {
            val d = hypot(ox - x, oy - y)
            val r = step * 0.5f * (1f - d / reach)
            if (r > 0.6f) drawCircle(col, r, Offset(x, y))
            x -= step
        }
        y -= step * 0.866f
        row++
    }
}

/**
 * Put this BEFORE .clip(shape). Draws a hard offset shadow outside the card, then (over the content) an ink outline,
 * halftone shading in a corner (Spider-Verse) or a sparkle (Doodle). Does nothing in the other themes.
 */
fun Modifier.fxFrame(shape: Shape, halftone: Boolean = true, lift: Dp = 4.dp): Modifier = composed {
    val theme = LocalAppTheme.current
    val dark = LocalDark.current
    val ink = fxInk()
    if (!theme.isFx) this else if (theme.isPack) this.packFrame(theme, shape, lift) else this.drawWithContent {
        val outline = shape.createOutline(size, layoutDirection, this)
        val path = outlinePath(outline)
        val off = lift.toPx()
        val shadow = if (theme == AppTheme.DOODLE) (if (dark) DoodleMagentaBright.copy(alpha = 0.55f) else DoodleInk.copy(alpha = 0.85f)) else SpiderRed
        clipPath(path, ClipOp.Difference) { translate(off, off) { drawOutline(outline, shadow) } }
        drawContent()
        if (theme == AppTheme.SPIDER && halftone) clipPath(path) { halftoneCorner(dark) }
        if (theme == AppTheme.DOODLE && size.height > 60.dp.toPx()) {
            fxShape(FxPaths.sparkle, Offset(size.width - 16.dp.toPx(), 15.dp.toPx()), 7.dp.toPx(), DoodleYellow, 1f, 12f, ink)
        }
        drawOutline(outline, ink, style = Stroke(if (theme == AppTheme.DOODLE) 2.5.dp.toPx() else 2.dp.toPx(), join = StrokeJoin.Round))
    }
}

/** A solid framed panel (mini player and similar). In the other themes this does nothing, so call it only for fx themes. */
@Composable fun Modifier.fxPanel(default: Shape = RoundedCornerShape(20.dp), cut: Dp = 12.dp, round: Dp = 18.dp): Modifier {
    val shape = themedShape(default, cut, round)
    return this.fxFrame(shape, halftone = false, lift = 3.dp).clip(shape).background(MaterialTheme.colorScheme.surface)
}

/** Section titles: a wavy pink underline (Doodle) or a slanted red + cyan bar (Spider-Verse). Put it BEFORE the padding. */
fun Modifier.fxHeadline(): Modifier = composed {
    val theme = LocalAppTheme.current
    val accent = MaterialTheme.colorScheme.primary
    if (!theme.isFx) this else this.drawBehind {
        val y = size.height - 3.dp.toPx()
        if (theme.isPack) { drawPackHeadline(theme, y, accent); return@drawBehind }
        if (theme == AppTheme.DOODLE) {
            val p = Path()
            val wl = 14.dp.toPx()
            val amp = 2.dp.toPx()
            var x = 0f
            p.moveTo(0f, y)
            while (x < 84.dp.toPx()) { x += 3.dp.toPx(); p.lineTo(x, y + amp * sin(x / wl * 6.2832f)) }
            drawPath(p, accent, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        } else {
            val k = 7.dp.toPx(); val wd = 70.dp.toPx(); val ht = 4.dp.toPx()
            for ((dx, c) in listOf(3.dp.toPx() to SpiderCyan, 0f to accent)) {
                val bar = Path().apply {
                    moveTo(dx + k, y); lineTo(dx + wd, y); lineTo(dx + wd - k, y + ht); lineTo(dx, y + ht); close()
                }
                drawPath(bar, c)
            }
        }
    }
}

// ───────────────────────────── play / pause ─────────────────────────────

/** Spider-Verse: pause = a web that spins and threads in; play = a triangle that shoots out of it. Doodle: whirlpool into a heart. */
@Composable
fun FxPlayPauseIcon(playing: Boolean, modifier: Modifier, tint: Color) {
    if (LocalAppTheme.current.isPack) { PackPlayPauseIcon(playing, modifier, tint); return }
    val doodle = LocalAppTheme.current == AppTheme.DOODLE
    val t by animateFloatAsState(if (playing) 1f else 0f, tween(520, easing = FastOutSlowInEasing), label = "fxPlayPause")
    val time = rememberFxTime(playing)
    val webPath = remember { Path() }
    Canvas(modifier.semantics { contentDescription = if (playing) "Pause" else "Play" }) {
        val s = size.minDimension
        val c = center
        val tt = t.coerceIn(0f, 1f)
        val burst = sin(tt * PI.toFloat())          // 0 -> 1 -> 0 while the icon changes
        val now = time.floatValue
        if (doodle) {
            val aTri = 1f - tt
            if (aTri > 0.01f) fxShape(FxPaths.play, c, s * 0.42f * (0.4f + 0.6f * aTri), tint, aTri, tt * 540f)
            if (tt > 0.01f) {
                val beat = if (tt > 0.99f) 1f + 0.09f * sin(now * 8f) else 1f
                fxShape(FxPaths.heart, Offset(c.x, c.y + s * 0.03f), s * 0.46f * (0.3f + 0.7f * tt) * beat, tint, tt, -(1f - tt) * 540f)
            }
            if (burst > 0.02f) fxLine(FxPaths.spiral, c, s * 0.56f, tint, burst * 0.9f, tt * 900f, 0.13f)
        } else {
            if (tt > 0.01f) {
                val r = s * 0.46f
                withTransform({ translate(c.x, c.y); rotate((1f - tt) * -220f + sin(now * 1.5f) * 4f * tt, Offset.Zero) }) {
                    val sw = r * 0.11f
                    for (k in 0 until 8) {
                        val a = k * (PI.toFloat() / 4f)
                        drawLine(tint.copy(alpha = tt), Offset.Zero, Offset(cos(a) * r * tt, sin(a) * r * tt), sw, StrokeCap.Round)
                    }
                    for (ring in 1..3) {
                        val vis = (tt * 3f - (ring - 1)).coerceIn(0f, 1f)
                        if (vis <= 0f) continue
                        val rr = r * ring / 3f
                        webPath.reset()
                        for (k in 0 until 8) {
                            val a1 = k * (PI.toFloat() / 4f)
                            val a2 = (k + 1) * (PI.toFloat() / 4f)
                            val am = (a1 + a2) / 2f
                            val sag = rr * 0.88f
                            if (k == 0) webPath.moveTo(cos(a1) * rr, sin(a1) * rr)
                            webPath.quadraticBezierTo(cos(am) * sag, sin(am) * sag, cos(a2) * rr, sin(a2) * rr)
                        }
                        drawPath(webPath, tint.copy(alpha = tt * vis), style = Stroke(sw * 0.85f, join = StrokeJoin.Round))
                    }
                }
            }
            val aTri = 1f - tt
            if (aTri > 0.01f) {
                val r = s * 0.40f
                val xo = -tt * s * 0.6f
                val stretch = 1f + burst * 0.5f
                withTransform({ translate(c.x + xo, c.y); scale(r * stretch, r, Offset.Zero) }) {
                    drawPath(FxPaths.play, tint.copy(alpha = aTri))
                }
                if (burst > 0.05f) for (k in -1..1) {
                    val y = c.y + k * r * 0.5f
                    drawLine(tint.copy(alpha = burst * 0.8f * aTri), Offset(c.x + xo - r * 0.8f, y), Offset(c.x + xo - r * (1.6f + 0.5f * burst), y), s * 0.045f, StrokeCap.Round)
                }
            }
        }
    }
}

/** Round play button with a bouncy ink outline (Doodle) or a comic offset shadow and a spider-sense ring (Spider-Verse). */
@Composable
fun FxPlayButton(playing: Boolean, size: Dp, iconSize: Dp, onClick: () -> Unit) {
    if (LocalAppTheme.current.isPack) { PackPlayButton(playing, size, iconSize, onClick); return }
    val doodle = LocalAppTheme.current == AppTheme.DOODLE
    val dark = LocalDark.current
    val accent = MaterialTheme.colorScheme.primary
    val ink = fxInk()
    val still = fxStill()
    val time = rememberFxTime(playing && !still)
    Box(
        Modifier.size(size).pressScale()
            .drawBehind {
                val t = time.floatValue
                val r = this.size.minDimension / 2f
                val off = 3.dp.toPx()
                if (doodle) {
                    val bob = if (playing && !still) 1f + 0.03f * sin(t * 6f) else 1f
                    drawCircle(if (dark) DoodleMagentaBright.copy(alpha = 0.55f) else DoodleInk.copy(alpha = 0.85f), r * bob, center + Offset(off, off))
                    drawCircle(accent, r * bob)
                    drawCircle(ink, r * bob, style = Stroke(2.5.dp.toPx()))
                    if (playing) drawCircle(
                        DoodlePink.copy(alpha = 0.9f), r + 6.dp.toPx(),
                        style = Stroke(1.8.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 6.dp.toPx()), -t * 40.dp.toPx()))
                    )
                } else {
                    drawCircle(SpiderCyan, r, center + Offset(off, off))
                    drawCircle(accent, r)
                    drawCircle(ink, r, style = Stroke(3.dp.toPx()))
                    if (playing) for (k in 0 until 2) {
                        val p = ((t / 1.3f) + k * 0.5f) % 1f
                        drawCircle(SpiderRed.copy(alpha = (1f - p) * 0.55f), r + p * 16.dp.toPx(), style = Stroke(2.dp.toPx()))
                    }
                }
            }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { PlayPauseIcon(playing, Modifier.size(iconSize), Color.White) }
}

// ───────────────────────────── previous / next ─────────────────────────────

internal fun DrawScope.drawSkipIcon(c: Offset, s: Float, forward: Boolean, color: Color, alpha: Float, sx: Float, sy: Float) {
    if (alpha <= 0.01f) return
    val d = if (forward) 1f else -1f
    val h = s / 2f
    val p = Path().apply {
        moveTo(-0.7f * d * h, -0.75f * h); lineTo(0.25f * d * h, 0f); lineTo(-0.7f * d * h, 0.75f * h); close()
        moveTo(0.42f * d * h, -0.75f * h); lineTo(0.72f * d * h, -0.75f * h); lineTo(0.72f * d * h, 0.75f * h); lineTo(0.42f * d * h, 0.75f * h); close()
    }
    withTransform({ translate(c.x, c.y); scale(sx, sy, Offset.Zero) }) {
        drawPath(p, color.copy(alpha = alpha))
        drawPath(p, color.copy(alpha = alpha), style = Stroke(0.12f * h, join = StrokeJoin.Round))
    }
}

/** Previous / next that whips sideways when tapped, leaving a cyan + pink glitch trail (Spider-Verse) or sparkles (Doodle). */
@Composable
fun FxSkipButton(forward: Boolean, buttonSize: Dp, iconSize: Dp, tint: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    if (LocalAppTheme.current.isPack) { PackSkipButton(forward, buttonSize, iconSize, tint, modifier, onClick); return }
    val doodle = LocalAppTheme.current == AppTheme.DOODLE
    val still = fxStill()
    val kick = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    Box(
        modifier.size(buttonSize).pressScale()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                onClick()
                if (!still) scope.launch { kick.snapTo(0f); kick.animateTo(1f, tween(430, easing = LinearOutSlowInEasing)) }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val e = kick.value
            val dir = if (forward) 1f else -1f
            val whip = sin(e * PI.toFloat())
            val s = iconSize.toPx()
            val dx = dir * whip * 14.dp.toPx()
            val c = center
            if (e < 1f) {
                if (doodle) {
                    for (k in 0 until 3) {
                        fxShape(
                            FxPaths.sparkle, Offset(c.x + dx - dir * (12 + k * 9).dp.toPx(), c.y + (k - 1) * 7.dp.toPx()),
                            (5 - k).dp.toPx(), doodleConfetti[k], whip, e * 200f
                        )
                    }
                } else {
                    for (k in 1..3) {
                        val col = if (k % 2 == 1) SpiderCyan else SpiderPink
                        drawSkipIcon(Offset(c.x + dx - dir * k * 7.dp.toPx() * whip, c.y), s, forward, col, 0.55f / k * whip, 1f + 0.3f * whip, 1f)
                    }
                }
            }
            val sx = if (doodle) 1f + 0.22f * whip else 1f + 0.35f * whip
            val sy = if (doodle) 1f + 0.22f * whip else 1f - 0.08f * whip
            drawSkipIcon(Offset(c.x + dx, c.y), s, forward, tint, 1f, sx, sy)
        }
    }
}

// ───────────────────────────── seek thread / wave ─────────────────────────────

/** Draws a seek line for the fx themes. [frac] 0..1, [t] seconds, [drag] 0..1 while touched. */
internal fun DrawScope.drawFxSeek(doodle: Boolean, accent: Color, ink: Color, frac: Float, t: Float, drag: Float) {
    if (FxNow.theme.isPack) { drawPackSeek(accent, ink, frac, t, drag); return }
    val w = size.width
    val f = frac.coerceIn(0f, 1f)
    if (doodle) {
        val cy = size.height / 2f
        val amp = (2.2f + 2.2f * drag).dp.toPx()
        val wl = 26.dp.toPx()
        val ph = t * 4f
        val tr = (9f + 3f * drag).dp.toPx().coerceAtMost(size.height * 0.48f)
        val px = (w * f).coerceIn(tr, w - tr)
        val step = 6.dp.toPx()
        val played = Path()
        val rest = Path()
        var x = 0f
        played.moveTo(0f, cy + amp * sin(ph))
        while (x < px) { x = min(x + step, px); played.lineTo(x, cy + amp * sin(x / wl * 6.2832f + ph)) }
        rest.moveTo(px, cy + amp * sin(px / wl * 6.2832f + ph))
        while (x < w) { x = min(x + step, w); rest.lineTo(x, cy + amp * sin(x / wl * 6.2832f + ph)) }
        drawPath(rest, ink.copy(alpha = 0.34f), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 6.dp.toPx()))))
        drawPath(played, ink, style = Stroke(6.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawPath(played, accent, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        fxShape(FxPaths.heart, Offset(px, cy + amp * sin(px / wl * 6.2832f + ph)), tr, accent, 1f, sin(t * 5f) * 8f, ink)
    } else {
        val y0 = size.height * 0.36f
        val q = 1.6.dp.toPx() * drag * sin(t * 32f)
        val step = 8.dp.toPx()
        val sz = size.height * 0.42f * (1f + 0.2f * drag)
        val px = (w * f).coerceIn(sz / 2f, w - sz / 2f)
        fun yAt(x: Float) = y0 + q * sin(x / w * PI.toFloat())
        val played = Path()
        val rest = Path()
        var x = 0f
        played.moveTo(0f, yAt(0f))
        while (x < px) { x = min(x + step, px); played.lineTo(x, yAt(x)) }
        rest.moveTo(px, yAt(px))
        while (x < w) { x = min(x + step, w); rest.lineTo(x, yAt(x)) }
        if (drag > 0.05f) drawLine(SpiderCyan.copy(alpha = 0.55f * drag), Offset(0f, y0 + 1.5.dp.toPx()), Offset(w, y0 + 1.5.dp.toPx()), 1.4.dp.toPx())
        drawPath(rest, ink.copy(alpha = 0.30f), style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round))
        drawPath(played, accent, style = Stroke(2.6.dp.toPx(), cap = StrokeCap.Round))
        var kx = 0f
        while (kx <= w) {
            drawCircle(if (kx < px) accent else ink.copy(alpha = 0.35f), 1.7.dp.toPx(), Offset(kx, yAt(kx)))
            kx += 22.dp.toPx()
        }
        // the spider hangs from the thread on a short line and bobs
        val bob = 1.2.dp.toPx() * sin(t * 3f)
        val top = y0 + size.height * 0.14f + bob
        drawLine(ink.copy(alpha = 0.7f), Offset(px, y0), Offset(px, top + sz * 0.15f), 1.dp.toPx())
        withTransform({ translate(px - sz / 2f, top); scale(sz / 24f, sz / 24f, Offset.Zero) }) { drawFxIcon(false, 3, accent, 0f) }
    }
}

/** The player's seek track for the fx themes. [value] is read in the draw phase only. */
@Composable
fun FxSeekTrack(value: () -> Float, dragging: Boolean, modifier: Modifier = Modifier) {
    val doodle = LocalAppTheme.current == AppTheme.DOODLE
    val still = fxStill()
    val time = rememberFxTime(!still && (dragging || LensPlayState.playing))
    val drag = animateFloatAsState(if (dragging) 1f else 0f, spring(dampingRatio = 0.5f, stiffness = 500f), label = "fxSeekDrag")
    val accent = MaterialTheme.colorScheme.primary
    val ink = fxInk()
    Canvas(modifier) { drawFxSeek(doodle, accent, ink, value(), time.floatValue, drag.value) }
}

/**
 * A white heart that fills with colour from the bottom as the song plays. [frac] 0..1, [pulse] scales it (heartbeat).
 * [glitch] (Spider-Verse) adds an offset cyan ghost of the outline. [c] is the middle of the heart's box, [r] its size.
 */
internal fun DrawScope.drawProgressHeart(c: Offset, r: Float, frac: Float, fill: Color, outline: Color, pulse: Float = 1f, glitch: Color? = null) {
    if (r <= 0.5f) return
    val f = frac.coerceIn(0f, 1f)
    val rr = r * pulse
    withTransform({ translate(c.x, c.y - 0.15f * rr); scale(rr, rr, Offset.Zero) }) {
        val sw = 0.14f
        if (glitch != null) withTransform({ translate(0.14f, 0.05f) }) {
            drawPath(FxPaths.heart, glitch.copy(alpha = 0.85f), style = Stroke(sw * 0.8f, join = StrokeJoin.Round))
        }
        drawPath(FxPaths.heart, Color.White.copy(alpha = 0.22f))                     // the empty heart
        if (f > 0.001f) {
            val top = 0.92f - f * 1.5f                                                // below the tip -> above the lobes
            clipRect(-1.4f, top, 1.4f, 1.2f) {
                drawPath(FxPaths.heart, fill)
                drawRect(Color.White.copy(alpha = 0.30f), Offset(-1.4f, top), Size(2.8f, 0.06f)) // shiny liquid surface
            }
        }
        drawPath(FxPaths.heart, outline, style = Stroke(sw, join = StrokeJoin.Round))   // white outline on top
    }
}

/** Mini player progress for the fx themes: a white heart that fills pink as the song plays, with a pink line running along beside it. */
@Composable
fun FxMiniProgress(fraction: () -> Float, playing: Boolean) {
    if (LocalAppTheme.current.isPack) { PackMiniProgress(fraction, playing); return }
    val doodle = LocalAppTheme.current == AppTheme.DOODLE
    val still = fxStill()
    val time = rememberFxTime(playing && !still)
    val pink = if (doodle) DoodleMagentaBright else SpiderPink
    Canvas(Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(22.dp)) {
        val f = fraction().coerceIn(0f, 1f)
        val r = 8.5.dp.toPx()
        val beat = if (playing && !still) 1f + 0.07f * max(0f, sin(time.floatValue * 6.2f)) else 1f
        val cy = size.height / 2f
        drawProgressHeart(Offset(r * 1.2f, cy), r, f, pink, Color.White, beat, if (doodle) null else SpiderCyan)
        // the line: white track, pink fill, round head
        val x0 = r * 2.9f; val x1 = size.width
        val sw = 3.dp.toPx()
        drawLine(Color.White.copy(alpha = 0.55f), Offset(x0, cy), Offset(x1, cy), sw, StrokeCap.Round)
        val xe = x0 + (x1 - x0) * f
        if (f > 0f) {
            drawLine(pink, Offset(x0, cy), Offset(xe, cy), sw, StrokeCap.Round)
            drawCircle(Color.White, sw * 0.9f, Offset(xe, cy))
            drawCircle(pink, sw * 0.9f, Offset(xe, cy), style = Stroke(1.5.dp.toPx()))
        }
    }
}

// ───────────────────────────── switch ─────────────────────────────

/** Settings switch for the fx themes: a star / heart sticker (Doodle) or a web disc on a slanted track (Spider-Verse). */
@Composable
fun FxSwitchVisual(checked: Boolean, pressed: Boolean, enabled: Boolean, scale: Float) {
    if (LocalAppTheme.current.isPack) { PackSwitchVisual(checked, pressed, enabled, scale); return }
    val doodle = LocalAppTheme.current == AppTheme.DOODLE
    val dark = LocalDark.current
    val still = fxStill()
    val pos = animateFloatAsState(if (checked) 1f else 0f, if (still) snap() else spring(dampingRatio = 0.5f, stiffness = 380f), label = "fxSwitch")
    val ink = fxInk()
    val accent = MaterialTheme.colorScheme.primary
    Canvas(Modifier.size(60.dp * scale, 36.dp * scale).graphicsLayer { alpha = if (enabled) 1f else 0.45f }) {
        val p = pos.value
        val pc = p.coerceIn(0f, 1f)
        val lift = 3.dp.toPx()
        val tw = size.width - lift
        val th = size.height - lift
        val off = if (doodle) DoodlePink.copy(alpha = if (dark) 0.25f else 0.55f) else (if (dark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.14f))
        val track = lerp(off, accent, pc)
        val shadow = if (doodle) (if (dark) DoodleMagentaBright.copy(alpha = 0.5f) else DoodleInk.copy(alpha = 0.8f)) else SpiderRed
        val d = th - 7.dp.toPx() * scale
        val cx = lerp(d / 2f + 4.dp.toPx(), tw - d / 2f - 4.dp.toPx(), p)
        val cy = th / 2f
        val bw = 2.dp.toPx()
        if (doodle) {
            val r = CornerRadius(th / 2f)
            drawRoundRect(shadow, Offset(lift, lift), Size(tw, th), r)
            drawRoundRect(track, Offset.Zero, Size(tw, th), r)
            drawRoundRect(ink, Offset.Zero, Size(tw, th), r, style = Stroke(bw))
            drawCircle(Color.White, d / 2f, Offset(cx, cy))
            drawCircle(ink, d / 2f, Offset(cx, cy), style = Stroke(bw))
            fxShape(FxPaths.star, Offset(cx, cy), d * 0.34f, DoodleYellow, 1f - pc, p * 360f, ink)
            fxShape(FxPaths.heart, Offset(cx, cy + d * 0.02f), d * 0.34f, accent, pc, p * 360f, ink)
        } else {
            val k = 8.dp.toPx()
            fun body(dx: Float) = Path().apply {
                moveTo(dx + k, 0f + dx); lineTo(dx + tw, dx); lineTo(dx + tw - k, dx + th); lineTo(dx, dx + th); close()
            }
            drawPath(body(lift), shadow)
            drawPath(body(0f), track)
            drawPath(body(0f), ink, style = Stroke(bw, join = StrokeJoin.Round))
            drawCircle(if (dark) Color.White else SpiderInk, d / 2f, Offset(cx, cy))
            val webCol = if (dark) SpiderInk else Color.White
            withTransform({ translate(cx - d * 0.4f, cy - d * 0.4f); scale(d * 0.8f / 24f, d * 0.8f / 24f, Offset.Zero) }) {
                rotate(p * 270f, Offset(12f, 12f)) { drawFxIcon(false, 0, webCol, 0f) }
            }
        }
    }
}
