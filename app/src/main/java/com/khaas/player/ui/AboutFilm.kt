package com.khaas.player.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/**
 * The About page. Opened only by tapping "About" in Settings, and it fills the screen like a page of its own.
 *
 * The film is drawn live, frame by frame, from plain maths ([Film]): nothing is pre-rendered, cached or written to disk,
 * and the loop stops the moment the page closes (the clock lives inside this composition). With Power saver on, one still frame is shown.
 */
@Composable internal fun AboutDialog(animate: Boolean = true, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val version = remember {
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull().orEmpty()
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Color.Black)) {
            Row(Modifier.fillMaxWidth().padding(start = 6.dp, top = 8.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onDismiss), contentAlignment = Alignment.Center) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White)
                }
                Text("About", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 6.dp))
            }
            Spacer(Modifier.weight(0.7f))
            FightFilm(animate, Modifier.fillMaxWidth().aspectRatio(1.35f).clipToBounds())
            Column(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text("MADE BY", fontSize = 11.sp, letterSpacing = 3.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFB9AEDB))
                Text(
                    "Rohit Palsaniya", fontSize = 30.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                    color = Color(0xFFF4F1FF), modifier = Modifier.padding(top = 6.dp)
                )
                Text(
                    if (version.isEmpty()) "Khaas" else "Khaas  ·  v$version", fontSize = 12.sp,
                    color = Color.White.copy(alpha = 0.45f), modifier = Modifier.padding(top = 10.dp)
                )
            }
        }
    }
}

@Composable private fun FightFilm(animate: Boolean, modifier: Modifier) {
    val clock = remember { mutableFloatStateOf(if (animate) 0f else 7.6f) }
    if (animate) LaunchedEffect(Unit) {
        var last = androidx.compose.runtime.withFrameNanos { it }
        while (true) {
            val now = androidx.compose.runtime.withFrameNanos { it }
            val dt = ((now - last) / 1_000_000_000f).coerceIn(0f, 0.1f)
            last = now
            clock.floatValue = (clock.floatValue + dt) % Film.LOOP
        }
    }
    val scene = remember { FilmScene() }
    Box(modifier.background(Color.Black)) {
        // The clock is read only inside the draw / layer lambdas, so each frame redraws without recomposing anything.
        Canvas(Modifier.fillMaxSize()) { drawFilm(clock.floatValue, scene) }
        Column(Modifier.align(Alignment.Center).graphicsLayer { alpha = Film.titleAlpha(clock.floatValue) }, horizontalAlignment = Alignment.CenterHorizontally) {
            Text("KHAAS PRESENTS", fontSize = 10.sp, letterSpacing = 4.sp, color = Color.White.copy(alpha = 0.75f))
            Text("THE LAST BEAT", fontSize = 30.sp, letterSpacing = 6.sp, fontWeight = FontWeight.Black, color = Color(0xFFFFE9B0), modifier = Modifier.padding(top = 6.dp))
        }
        Column(Modifier.align(Alignment.Center).graphicsLayer { alpha = Film.endAlpha(clock.floatValue) }, horizontalAlignment = Alignment.CenterHorizontally) {
            Text("A FILM BY", fontSize = 11.sp, letterSpacing = 5.sp, color = Color.White.copy(alpha = 0.7f))
            Spacer(Modifier.height(8.dp))
            Text("ROHIT PALSANIYA", fontSize = 24.sp, letterSpacing = 3.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFFE9B0))
        }
    }
}

// ------------------------------------------------------------------ scene

private class Skyline(val x: FloatArray, val w: FloatArray, val h: FloatArray, val lit: IntArray)

private fun skyline(seed: Int, hMin: Float, hMax: Float, windows: Boolean): Skyline {
    val r = Random(seed)
    val xs = ArrayList<Float>(); val ws = ArrayList<Float>(); val hs = ArrayList<Float>(); val lit = ArrayList<Int>()
    var x = -30f
    while (x < 30f) {
        val bw = 1.2f + 1.4f * r.nextFloat(); val bh = hMin + (hMax - hMin) * r.nextFloat()
        xs.add(x); ws.add(bw); hs.add(bh)
        var mask = 0
        if (windows) for (row in 0 until 20) if (r.nextFloat() < 0.35f) mask = mask or (1 shl row)
        lit.add(mask)
        x += bw + 0.12f
    }
    return Skyline(xs.toFloatArray(), ws.toFloatArray(), hs.toFloatArray(), lit.toIntArray())
}

/** Everything that is built once per opening of the page (a few hundred numbers), plus the reusable fighter state. */
private class FilmScene {
    val far = skyline(4, 1.5f, 5f, false)
    val near = skyline(5, 1.0f, 4f, true)
    val hero = Film.Fighter()
    val villain = Film.Fighter()
    val kick = Film.Kick()
}

private fun hash(n: Int): Float { val v = sin(n * 12.9898f) * 43758.5453f; return v - floor(v) }
private fun wrap(v: Float, m: Float) = v - floor(v / m) * m

// ------------------------------------------------------------------ drawing

private fun DrawScope.drawFilm(t: Float, sc: FilmScene) {
    val w = size.width; val h = size.height
    val hero = sc.hero; val villain = sc.villain; val k = sc.kick
    val heroFacing = Film.heroFacing(t)
    Film.sample(Film.HERO, t, hero); Film.skeleton(hero, heroFacing)
    Film.sample(Film.VILLAIN, t, villain); Film.skeleton(villain, -1f)
    Film.kick(t, k)

    val cx = Film.camX(hero.x, villain.x, t)
    val s = h / 8.4f * k.zoom
    val gy = h * 0.80f
    val ox = w / 2f - (cx + k.sx) * s
    val oy = gy + k.sy * s

    // night sky, moon
    drawRect(
        Brush.verticalGradient(0f to Color(0xFF070B1E), 0.65f to Color(0xFF1C1440), 1f to Color(0xFF4B2060), startY = 0f, endY = gy),
        size = Size(w, gy)
    )
    val moon = Offset(w * 0.78f, h * 0.2f); val mr = h * 0.095f
    drawCircle(Color(0xFFFFF1C9).copy(alpha = 0.10f), mr * 1.9f, moon)
    drawCircle(Color(0xFFFFF1C9).copy(alpha = 0.18f), mr * 1.4f, moon)
    drawCircle(Color(0xFFFFF1C9), mr, moon)

    // two skyline layers that slide at different speeds as the camera moves
    drawSkyline(sc.far, 0.25f, Color(0xFF161030), cx, s, gy)
    drawSkyline(sc.near, 0.5f, Color(0xFF0E0A22), cx, s, gy)

    // the roof
    drawRect(Color(0xFF12101E), Offset(0f, gy), Size(w, h - gy))
    drawLine(Color(0xFF565C96), Offset(0f, gy), Offset(w, gy), strokeWidth = 2f * density)

    withTransform({ translate(ox, oy); scale(s, s, Offset.Zero) }) {
        drawProps(t)
        drawFighter(villain.j, Color(0xFFFF7A59), Color(0xFFFF5A3C), 1f, t, headband = true)
        drawFighter(hero.j, Color(0xFFF1F5FF), Color(0xFF6EC8FF), heroFacing, t, headband = false)
        drawKoStars(villain.j, t)
        drawImpacts(t)
        drawExplosion(t)
    }

    // rain
    val rain = Color(0xFFBED7FF).copy(alpha = 0.28f)
    for (i in 0 until 70) {
        val sp = 0.6f + 0.8f * hash(i + 200)
        val x = wrap(hash(i) * w * 1.3f - t * 60f * sp, w * 1.3f) - w * 0.15f
        val y = wrap(hash(i + 100) * h + t * h * 1.6f * sp, h)
        drawLine(rain, Offset(x, y), Offset(x - h * 0.018f, y + h * 0.06f), strokeWidth = 1.2f * density)
    }

    // lightning, impact and explosion flashes
    var bolt = 0f
    for (tb in floatArrayOf(3.05f, 6.05f, 9.55f)) {
        val age = t - tb
        if (age in 0f..1f) bolt = maxOf(bolt, 0.16f * exp(-age * 10f))
    }
    val flash = maxOf(k.flash, bolt)
    if (flash > 0.001f) drawRect(Color.White.copy(alpha = flash.coerceAtMost(0.5f)))

    // vignette, cinema bars, fade to black
    drawRect(
        Brush.radialGradient(0.55f to Color.Transparent, 1f to Color(0xAA000000), center = Offset(w / 2f, h / 2f), radius = hypot(w, h) * 0.6f)
    )
    val bar = h * 0.06f
    drawRect(Color.Black, Offset.Zero, Size(w, bar))
    drawRect(Color.Black, Offset(0f, h - bar), Size(w, bar))
    val black = Film.blackout(t)
    if (black > 0.001f) drawRect(Color.Black.copy(alpha = black))
}

private fun DrawScope.drawSkyline(sk: Skyline, parallax: Float, color: Color, cx: Float, s: Float, gy: Float) {
    val w = size.width
    val win = Color(0xFFFFD678).copy(alpha = 0.8f)
    for (i in sk.x.indices) {
        val sx = w / 2f + (sk.x[i] - cx * parallax) * s
        val bw = sk.w[i] * s
        if (sx > w || sx + bw < 0f) continue
        val top = gy - sk.h[i] * s
        drawRect(color, Offset(sx, top), Size(bw * 0.95f, sk.h[i] * s))
        val mask = sk.lit[i]
        if (mask != 0) for (row in 0 until 20) if (mask and (1 shl row) != 0) {
            val wy = top + (0.35f + row * 0.75f) * s
            if (wy < gy - 0.3f * s) drawRect(win, Offset(sx + 0.3f * s, wy), Size(0.16f * s, 0.12f * s))
        }
    }
}

/** World units from here on (y up is negative, the roof is y = 0). */
private fun DrawScope.drawProps(t: Float) {
    // crate, until the villain smashes through it
    val ca = t - Film.CRATE_T
    val wood = Color(0xFF784E2E); val dark = Color(0xFF462C1A)
    if (ca < 0f) {
        drawRect(wood, Offset(Film.CRATE_X - 0.7f, -1.4f), Size(1.4f, 1.4f))
        drawLine(dark, Offset(Film.CRATE_X - 0.7f, -0.7f), Offset(Film.CRATE_X + 0.7f, -0.7f), 0.08f)
        drawLine(dark, Offset(Film.CRATE_X, -1.4f), Offset(Film.CRATE_X, 0f), 0.08f)
    } else {
        val tt = minOf(ca, 1.3f)
        for (i in 0 until 7) {
            val vy = -2.5f - 0.4f * (i % 2)
            val px = Film.CRATE_X + (i - 3) * 1.1f * tt * 1.2f
            val py = minOf(0f, -1.0f + vy * tt * 0.6f + 4.0f * tt * tt)
            val a = ca * (3f + i)
            drawLine(Color(0xFF96643C), Offset(px - 0.35f * cos(a), py - 0.35f * sin(a)), Offset(px + 0.35f * cos(a), py + 0.35f * sin(a)), 0.16f, StrokeCap.Round)
        }
    }
    // the red barrel that blows up at the end
    if (t < Film.BOOM_T) {
        drawRoundRect(Color(0xFF962424), Offset(Film.BARREL_X - 0.45f, -1.5f), Size(0.9f, 1.5f), CornerRadius(0.15f))
        drawLine(Color(0xFFC84A4A), Offset(Film.BARREL_X - 0.45f, -1.05f), Offset(Film.BARREL_X + 0.45f, -1.05f), 0.07f)
        drawLine(Color(0xFFC84A4A), Offset(Film.BARREL_X - 0.45f, -0.45f), Offset(Film.BARREL_X + 0.45f, -0.45f), 0.07f)
    } else {
        drawRect(Color(0xFF07060C), Offset(Film.BARREL_X - 1.2f, -0.06f), Size(2.4f, 0.06f))
    }
}

private fun DrawScope.drawFighter(j: FloatArray, body: Color, glow: Color, facing: Float, t: Float, headband: Boolean) {
    fun px(n: Int) = Offset(j[n * 2], j[n * 2 + 1])
    fun bone(a: Int, b: Int, width: Float, c: Color) = drawLine(c, px(a), px(b), width, StrokeCap.Round)
    val halo = glow.copy(alpha = 0.16f)
    bone(Film.J_HIP, Film.J_SH, 0.34f, halo)
    bone(Film.J_SH, Film.J_FE, 0.34f, halo); bone(Film.J_FE, Film.J_FH, 0.34f, halo)
    bone(Film.J_HIP, Film.J_FK, 0.34f, halo); bone(Film.J_FK, Film.J_FF, 0.34f, halo)
    val dim = body.copy(alpha = 0.66f)                                   // the far arm and leg sit a little back
    bone(Film.J_SH, Film.J_BE, 0.13f, dim); bone(Film.J_BE, Film.J_BH, 0.13f, dim)
    bone(Film.J_HIP, Film.J_RK, 0.14f, dim); bone(Film.J_RK, Film.J_RF, 0.14f, dim)
    bone(Film.J_HIP, Film.J_SH, 0.19f, body)
    bone(Film.J_SH, Film.J_FE, 0.14f, body); bone(Film.J_FE, Film.J_FH, 0.14f, body)
    bone(Film.J_HIP, Film.J_FK, 0.15f, body); bone(Film.J_FK, Film.J_FF, 0.15f, body)
    drawCircle(body, 0.31f, px(Film.J_HEAD))
    // a flowing red scarf for the hero, a headband with tails for the villain: they make every move easier to read
    val from = if (headband) px(Film.J_HEAD) + Offset(0f, 0.02f) else px(Film.J_SH)
    val back = if (headband) 1f else -facing                              // villain faces left, so "behind" is +x
    val col = if (headband) Color(0xFF2A0F18) else Color(0xFFFF4D5E)
    var ax = from.x; var ay = from.y
    for (i in 1..5) {
        val nx = from.x + back * i * 0.22f
        val ny = from.y + sin(t * 10f - i) * 0.06f * i + 0.03f * i
        drawLine(col, Offset(ax, ay), Offset(nx, ny), 0.15f - 0.02f * i, StrokeCap.Round)
        ax = nx; ay = ny
    }
}

/** Dizzy stars circling the knocked-out villain's head. */
private fun DrawScope.drawKoStars(j: FloatArray, t: Float) {
    if (t < Film.KO_FROM || t >= Film.BOOM_T) return
    val head = Offset(j[Film.J_HEAD * 2], j[Film.J_HEAD * 2 + 1])
    for (i in 0 until 3) {
        val a = t * 5f + i * 2.094f
        drawCircle(Color(0xFFFFE066), 0.085f, Offset(head.x + cos(a) * 0.5f, head.y - 0.55f + sin(a) * 0.18f))
    }
}

private fun DrawScope.drawImpacts(t: Float) {
    for (im in Film.IMPACTS) {
        val age = t - im[0]
        if (age < 0f || age > 0.5f) continue
        val k = age / 0.5f; val pw = im[3]; val fade = 1f - k
        for (i in 0 until 10) {
            val a = i * 0.62832f + 0.3f
            val r0 = 0.4f + 2.2f * k * pw; val r1 = r0 + 0.9f * fade
            drawLine(
                Color(0xFFFFE6A0).copy(alpha = fade),
                Offset(im[1] + cos(a) * r0, -im[2] + sin(a) * r0), Offset(im[1] + cos(a) * r1, -im[2] + sin(a) * r1), 0.1f, StrokeCap.Round
            )
        }
        drawCircle(Color.White.copy(alpha = 0.78f * fade), 0.5f + 3.5f * k * pw, Offset(im[1], -im[2]), style = Stroke(0.1f))
    }
}

private fun DrawScope.drawExplosion(t: Float) {
    val ea = t - Film.BOOM_T
    if (ea < 0f) return
    val g = Film.clamp01(ea / 0.9f)
    val fade = 1f - Film.clamp01((ea - 0.6f) / 1.6f)
    val c = Offset(Film.BOOM_X, -1.6f - 0.5f * g)
    if (fade > 0f) {
        drawCircle(Color(0xFFFF6E1E).copy(alpha = 0.92f * fade), 0.6f + 3.4f * g, c)
        drawCircle(Color(0xFFFFBE3C).copy(alpha = 0.92f * fade), 0.4f + 2.4f * g, c)
        drawCircle(Color(0xFFFFFAD2).copy(alpha = 0.92f * fade), 0.2f + 1.2f * g, c)
    }
    val ring = Film.clamp01(ea / 1.2f)
    drawCircle(Color(0xFFFFE6C8).copy(alpha = 0.5f * (1f - ring)), 1f + 8f * ring, c, style = Stroke(0.12f))
    // smoke climbing off the fire, then a low flame that keeps flickering until the screen goes dark
    val smoke = Film.clamp01((ea - 0.5f) / 0.6f) * (1f - Film.clamp01((ea - 1.8f) / 0.6f))
    if (smoke > 0f) for (i in 0 until 4) {
        drawCircle(Color(0xFF6B6577).copy(alpha = 0.30f * smoke), 0.8f + 0.35f * i + 0.4f * ea, Offset(Film.BOOM_X + (i - 1.5f) * 0.6f, -2.6f - 0.9f * ea - 0.5f * i))
    }
    if (ea > 1.4f) drawCircle(Color(0xFFFF8A2A).copy(alpha = 0.55f), 0.45f + 0.08f * sin(t * 17f), Offset(Film.BOOM_X, -0.45f))
}