package com.khaas.player.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The About panel. Opened only by tapping "About" in Settings.
 * The stunt reel is drawn live, frame by frame, from plain maths: nothing is pre-rendered, cached or written to disk,
 * and the loop stops the moment the panel closes (the animation lives inside the dialog's composition).
 */
@Composable internal fun AboutDialog(onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.padding(horizontal = 22.dp).fillMaxWidth()
                .clip(RoundedCornerShape(26.dp)).background(Color(0xFF0E0A16)),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            StuntReel(Modifier.fillMaxWidth().aspectRatio(1.6f).clipToBounds())
            Text(
                "CREATED BY", fontSize = 11.sp, letterSpacing = 2.sp, fontWeight = FontWeight.SemiBold,
                color = Color(0xFFB9AEDB), modifier = Modifier.padding(top = 18.dp)
            )
            Text(
                "Rohit Palsaniya", fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                color = Color(0xFFF4F1FF), modifier = Modifier.padding(top = 4.dp, start = 16.dp, end = 16.dp)
            )
            TextButton(onClick = onDismiss, modifier = Modifier.padding(top = 6.dp, bottom = 10.dp), contentPadding = PaddingValues(horizontal = 22.dp)) {
                Text("Close", color = Color(0xFFFFC24D), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable private fun StuntReel(modifier: Modifier) {
    val clock = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var last = androidx.compose.runtime.withFrameNanos { it }
        while (true) {
            val now = androidx.compose.runtime.withFrameNanos { it }
            val dt = ((now - last) / 1_000_000_000f).coerceIn(0f, 0.1f)
            last = now
            clock.floatValue = (clock.floatValue + dt) % LOOP
        }
    }
    // The clock is read only inside the draw lambda, so each frame redraws the canvas without recomposing anything.
    Canvas(modifier) { drawReel(clock.floatValue) }
}

// ------------------------------------------------------------------ timeline

private const val LOOP = 12f        // seconds per loop
private const val SPEED = 5.5f      // world units per second
private const val JUMP_H = 2.2f
private const val RAMP_H = 1.2f

private fun clamp01(x: Float) = x.coerceIn(0f, 1f)
private fun smooth(x: Float): Float { val k = clamp01(x); return k * k * (3f - 2f * k) }
private fun seg(t: Float, a: Float, b: Float) = clamp01((t - a) / (b - a))
private fun pulse(t: Float, a: Float, b: Float, c: Float, d: Float) = smooth(seg(t, a, b)) * (1f - smooth(seg(t, c, d)))
private fun mix(a: Float, b: Float, k: Float) = a + (b - a) * k
private fun posMod(x: Float, m: Float): Float { val r = x % m; return if (r < 0f) r + m else r }
private fun slowMid(v: Float): Float { val x = 2f * v - 1f; return 0.5f + 0.5f * sign(x) * abs(x).pow(1.5f) }

private class Stunt {
    var wheelie = 0f; var wave = 0f; var pitch = 0f; var height = 0f; var flip = 0f
    var air = false; var stand = 0f; var arms = 0f; var zoom = 1f; var land = 0f
}

/**
 * 0.0-3.0 s cruise, 3.0-4.8 wheelie + wave, 5.3-5.8 up the ramp, 5.8-8.6 jump with a full flip while a building explodes behind,
 * 8.6 landing with dust, 9.0-11.8 hero pose (standing, arms up), then the loop restarts.
 */
private fun stuntAt(t: Float): Stunt {
    val s = Stunt()
    s.wheelie = 28f * pulse(t, 3.0f, 3.6f, 4.2f, 4.8f)
    s.wave = pulse(t, 3.4f, 3.8f, 4.4f, 4.8f)
    val climb = smooth(seg(t, 5.3f, 5.8f))
    s.pitch = 22f * climb * (1f - smooth(seg(t, 5.8f, 5.95f)))
    val v = seg(t, 5.8f, 8.6f)
    val air = v > 0f && v < 1f
    val u2 = if (air) slowMid(v) else if (t < 5.8f) 0f else 1f
    s.height = when {
        t < 5.8f -> RAMP_H * climb
        v < 1f -> mix(RAMP_H, 0f, u2) + JUMP_H * 4f * u2 * (1f - u2)
        else -> 0f
    }
    s.flip = if (air) 360f * u2 else 0f
    s.air = air
    val airHero = if (air) smooth(seg(v, 0.18f, 0.38f)) * (1f - smooth(seg(v, 0.72f, 0.9f))) else 0f
    s.stand = max(pulse(t, 9.0f, 9.6f, 11.2f, 11.8f), 0.85f * airHero)
    s.arms = max(pulse(t, 9.2f, 9.8f, 11.0f, 11.6f), airHero)
    s.zoom = if (air) 1f + 0.07f * sin(PI.toFloat() * v).pow(2) else 1f
    s.land = t - 8.6f
    return s
}

// ------------------------------------------------------------------ palette and fixed scenery

private val WHITE = Color(244, 241, 255)
private val GOLD = Color(255, 194, 77)
private val TIRE = Color(241, 238, 251)
private val RED = Color(255, 77, 94)
private val DARK = Color(14, 10, 22)

private val starRnd = kotlin.random.Random(7).let { r -> List(22) { floatArrayOf(r.nextFloat(), r.nextFloat(), r.nextFloat()) } }
private val skyline = kotlin.random.Random(3).let { r -> FloatArray(32) { 1.0f + r.nextFloat() * 2.2f } }

// ------------------------------------------------------------------ drawing

private fun DrawScope.drawReel(t: Float) {
    val w = size.width; val h = size.height
    val d = density
    val u = h / 8.6f
    val groundY = h * 0.84f
    val s = stuntAt(t)

    // sky
    drawRect(
        Brush.verticalGradient(
            0f to Color(21, 12, 46), 0.55f to Color(107, 42, 107), 1f to Color(255, 143, 92),
            startY = 0f, endY = groundY
        ),
        size = Size(w, groundY)
    )
    // stars
    starRnd.forEachIndexed { i, st ->
        val tw = 0.5f + 0.5f * sin(t * 3f + i)
        drawCircle(Color.White.copy(alpha = (80f + 150f * tw) / 255f), (0.6f + st[2]) * d, Offset(st[0] * w, st[1] * groundY * 0.45f))
    }
    // sun
    val sun = Offset(w * 0.70f, groundY - 0.9f * u)
    drawCircle(Color(255, 214, 128, 25), u * 2.6f * 1.1f, sun)
    drawCircle(Color(255, 214, 128, 40), u * 2.0f * 1.1f, sun)
    drawCircle(Color(255, 214, 128, 255), u * 1.5f * 1.1f, sun)

    // explosion far behind
    val ex = Offset(w * 0.74f, groundY - 1.7f * u)
    if (t >= 6.9f && t < 8.6f) {
        val g = seg(t, 6.9f, 7.8f)
        val fade = 1f - seg(t, 7.2f, 8.6f)
        val e = 1f - (1f - g) * (1f - g)
        drawCircle(Color(255, 120, 30).copy(alpha = 0.92f * fade), (0.4f + 2.6f * e) * u, ex)
        drawCircle(Color(255, 200, 70).copy(alpha = 0.92f * fade), (0.25f + 1.8f * e) * u, ex)
        drawCircle(Color(255, 250, 210).copy(alpha = 0.92f * fade), (0.12f + 0.9f * e) * u, ex)
        val rr = u * (1f + 6f * seg(t, 6.9f, 8.0f))
        drawCircle(Color(255, 230, 200).copy(alpha = 0.47f * (1f - seg(t, 6.9f, 8.0f))), rr, ex, style = Stroke(1.5f * d))
    }

    // skyline
    val bw = u * 1.1f
    val off = (t * SPEED * u * 0.18f) % (bw * skyline.size)
    val n = (w / bw).toInt() + 3
    for (i in 0 until n + skyline.size) {
        val x = i * bw - off
        if (x > w || x + bw < 0f) continue
        val hh = skyline[i % skyline.size] * u
        drawRect(Color(43, 22, 70), Offset(x, groundY - hh), Size(bw * 0.9f, hh))
    }
    // ground
    drawRect(Color(23, 16, 32), Offset(0f, groundY), Size(w, h - groundY))
    drawLine(Color(60, 40, 80), Offset(0f, groundY), Offset(w, groundY), 1.5f * d)
    val dash = u * 1.2f; val gap = u * 1.0f
    var dx = -((t * SPEED * u) % (dash + gap))
    while (dx < w) {
        drawRect(Color.White.copy(alpha = 0.27f), Offset(dx, groundY + u * 1.0f), Size(dash, u * 0.08f))
        dx += dash + gap
    }
    // lamp posts
    val per = u * 7.5f
    var lx = -((t * SPEED * u * 0.8f) % per) + u
    while (lx < w + per) {
        val top = groundY - u * 3.4f
        drawLine(Color(20, 12, 32), Offset(lx, groundY), Offset(lx, top), u * 0.12f)
        drawLine(Color(20, 12, 32), Offset(lx, top), Offset(lx + u * 0.6f, top), u * 0.1f)
        val r = u * 0.5f
        drawOval(Color(255, 210, 120, 60), Offset(lx + u * 0.6f - r, top - r * 0.2f), Size(r * 2f, r * 1.2f))
        lx += per
    }

    // ramp (scrolls toward the bike, then past it)
    val bx = w * 0.34f
    val xt = 1.5f + (5.3f - t) * SPEED
    if (xt > -6f && xt < 14f) {
        val p1 = Offset(bx + xt * u, groundY)
        val p2 = Offset(bx + (xt + 2.8f) * u, groundY - RAMP_H * u)
        val p3 = Offset(bx + (xt + 2.8f) * u, groundY)
        val ramp = Path().apply { moveTo(p1.x, p1.y); lineTo(p2.x, p2.y); lineTo(p3.x, p3.y); close() }
        drawPath(ramp, Color(90, 60, 110))
        drawLine(Color(255, 200, 120), p1, p2, 1.5f * d)
    }

    // bike and rider
    val shake = if (s.land >= 0f && s.land < 0.6f) 3f * d * exp(-s.land * 9f) * sin(t * 60f) else 0f
    withTransform({
        translate(bx, groundY); scale(s.zoom, s.zoom, Offset.Zero); translate(-bx, -groundY)
        translate(bx, groundY - 1.0f * u - s.height * u + shake)
        scale(u, u, Offset.Zero)
        rotate(-s.wheelie, Offset(-1.5f, 1.0f))
        rotate(-(s.pitch + s.flip), Offset(0f, -0.6f))
    }) { drawBikeRider(t, s) }

    // landing dust
    if (s.land >= 0f && s.land < 0.7f) {
        val k = s.land / 0.7f
        for (i in 0 until 6) {
            val ang = PI.toFloat() * (0.15f + 0.7f * i / 5f)
            val ddx = cos(ang) * u * (0.6f + 3f * k) * (if (i % 2 == 1) 1f else -1f) * 0.9f
            val r = u * (0.25f + 0.5f * k)
            drawCircle(
                Color(217, 195, 176).copy(alpha = 0.59f * (1f - k)), r,
                Offset(bx - 1.5f * u + ddx, groundY - u * 0.3f - k * u * 0.6f * abs(sin(ang)))
            )
        }
    }
    // speed lines while airborne
    if (s.air) {
        for (i in 0 until 7) {
            val y = h * (0.2f + 0.12f * i)
            val xx = posMod(-t * w * 1.8f + i * w * 0.37f, w * 1.3f) - w * 0.15f
            drawLine(Color.White.copy(alpha = 0.2f), Offset(xx, y), Offset(xx + w * 0.14f, y), 1f * d)
        }
    }
    // cinema letterbox
    val bar = h * 0.07f
    drawRect(Color.Black, Offset.Zero, Size(w, bar))
    drawRect(Color.Black, Offset(0f, h - bar), Size(w, bar))
}

/** Two-bone IK: returns elbow/knee x, y and the (possibly clamped) end point x, y. */
private fun ik(hx: Float, hy: Float, fx0: Float, fy0: Float, l1: Float, l2: Float, bend: Float): FloatArray {
    var fx = fx0; var fy = fy0
    var dx = fx - hx; var dy = fy - hy
    var d = max(1e-4f, hypot(dx, dy))
    if (d > l1 + l2 - 1e-3f) {
        val k = (l1 + l2 - 1e-3f) / d
        fx = hx + dx * k; fy = hy + dy * k
        dx = fx - hx; dy = fy - hy; d = l1 + l2 - 1e-3f
    }
    val a = (l1 * l1 - l2 * l2 + d * d) / (2f * d)
    val hh = sqrt(max(0f, l1 * l1 - a * a))
    val mx = hx + dx * a / d; val my = hy + dy * a / d
    val nx = -dy / d; val ny = dx / d
    return floatArrayOf(mx + nx * hh * bend, my + ny * hh * bend, fx, fy)
}

/** Draws in bike units (1 unit = a wheel radius, origin = the bike's centre, y down) inside the transformed scope. */
private fun DrawScope.drawBikeRider(t: Float, s: Stunt) {
    fun line(x1: Float, y1: Float, x2: Float, y2: Float, w: Float, c: Color) =
        drawLine(c, Offset(x1, y1), Offset(x2, y2), w, StrokeCap.Round)
    fun dot(x: Float, y: Float, r: Float, c: Color) = drawCircle(c, r, Offset(x, y))
    fun ring(x: Float, y: Float, r: Float, w: Float, c: Color) = drawCircle(c, r, Offset(x, y), style = Stroke(w))
    fun a(c: Color, alpha: Int) = c.copy(alpha = alpha / 255f)

    val ped = t * 7f
    val wheel = SPEED * t
    for (cx in floatArrayOf(-1.5f, 1.5f)) {
        ring(cx, 0f, 0.93f, 0.14f, TIRE)
        for (i in 0 until 6) {
            val ang = wheel + i * PI.toFloat() / 3f
            line(cx, 0f, cx + 0.9f * cos(ang), 0.9f * sin(ang), 0.035f, a(Color.White, 110))
        }
        dot(cx, 0f, 0.09f, WHITE)
    }
    // frame
    val bbx = -0.25f; val bby = 0.25f
    val sx = -0.55f; val sy = -1.3f
    val hx = 1.05f; val hy = -1.0f
    line(-1.5f, 0f, bbx, bby, 0.10f, GOLD); line(-1.5f, 0f, sx, sy, 0.10f, GOLD); line(bbx, bby, sx, sy, 0.10f, GOLD)
    line(sx, sy, hx, hy, 0.10f, GOLD); line(bbx, bby, hx, hy, 0.10f, GOLD); line(hx, hy, 1.5f, 0f, 0.10f, GOLD)
    line(1.05f, -1.0f, 0.98f, -1.34f, 0.09f, GOLD); line(0.98f, -1.34f, 1.25f, -1.3f, 0.09f, GOLD)
    line(-0.7f, -1.3f, -0.35f, -1.3f, 0.14f, GOLD)
    // crank
    val cr = 0.34f
    val pax = bbx + cr * cos(ped); val pay = bby + cr * sin(ped)
    val pbx = bbx - cr * cos(ped); val pby = bby - cr * sin(ped)
    line(pax, pay, pbx, pby, 0.06f, a(Color.White, 160))

    // rider
    val st = s.stand; val ar = s.arms
    val hipX = mix(-0.55f, -0.25f, st); val hipY = mix(-1.4f, -1.68f, st)
    val shX = hipX + mix(0.55f, 0.28f, st); val shY = hipY + mix(-0.95f, -1.2f, st)
    val headX = shX + 0.17f; val headY = shY - 0.42f
    // legs: far leg first and dimmer
    for ((px, py, alpha) in listOf(Triple(pbx, pby, 170), Triple(pax, pay, 255))) {
        val r = ik(hipX, hipY, px + 0.10f, py - 0.02f, 1.12f, 1.12f, -1f)
        val col = a(WHITE, alpha)
        line(hipX, hipY, r[0], r[1], 0.13f, col); line(r[0], r[1], r[2], r[3], 0.13f, col)
        line(r[2], r[3], r[2] + 0.22f, r[3], 0.11f, col)
    }
    line(hipX, hipY, shX, shY, 0.16f, WHITE)
    // scarf streaming behind
    val nx = shX - 0.02f; val ny = shY + 0.02f
    val n = 8
    val sxp = FloatArray(n + 1); val syp = FloatArray(n + 1)
    sxp[0] = nx; syp[0] = ny
    for (i in 1..n) {
        sxp[i] = nx - i * 0.3f
        syp[i] = ny + 0.05f * i * i * 0.12f + sin(t * 9f - i * 0.9f) * 0.1f * i * 0.45f - (if (s.air) 0.12f * i else 0f)
    }
    for (i in 0 until n) line(sxp[i], syp[i], sxp[i + 1], syp[i + 1], mix(0.17f, 0.06f, i / n.toFloat()), RED)
    // arms: on the handlebar, or up in the air for the wave and the hero pose
    val gripX = 1.22f; val gripY = -1.29f
    val up = max(ar, s.wave)
    val frontX = mix(gripX, shX + 0.95f, up)
    val frontY = mix(gripY, shY - 0.85f + 0.12f * sin(t * 14f) * s.wave, up)
    val backX = mix(gripX - 0.05f, shX - 0.7f, ar)
    val backY = mix(gripY, shY - 0.95f, ar)
    for ((px, py, alpha) in listOf(Triple(backX, backY, 170), Triple(frontX, frontY, 255))) {
        val r = ik(shX, shY, px, py, 0.88f, 0.88f, 1f)
        val col = a(WHITE, alpha)
        line(shX, shY, r[0], r[1], 0.12f, col); line(r[0], r[1], r[2], r[3], 0.12f, col)
    }
    // head and sunglasses
    dot(headX, headY, 0.31f, WHITE)
    line(headX - 0.02f, headY - 0.03f, headX + 0.30f, headY - 0.03f, 0.11f, DARK)
    line(headX - 0.06f, headY - 0.10f, headX - 0.30f, headY - 0.12f, 0.07f, DARK)
}
