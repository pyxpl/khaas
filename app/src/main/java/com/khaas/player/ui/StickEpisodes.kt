package com.khaas.player.ui

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/*
 * More stories for the stick-figure engine. Pure Kotlin like Crowd.kt (no Android / Compose imports).
 *
 * Every genre is now a small "season" of four episodes: episode 0 is the original scene in Crowd.kt, episodes 1..3 live in
 * StickEpisodes*.kt. The Painter plays them one after another with a soft cross-fade and starts each song at a different
 * episode ([SceneSeed]), so two songs of the same genre rarely open with the same story and a long song never repeats soon.
 *
 * Stage reminder: x 0..100 spans the album cover, y = 0.8 is the floor (the cover's top edge), negative y is up (about -25 is the top).
 */

/** Per-song variety knobs, set by the view-model when a track starts. */
object SceneSeed {
    /** Which episode a song starts with (any Int; it is wrapped per genre). */
    @JvmField @Volatile var seed = 0
    /** True late in the evening / at night: cameos become shooting stars, fireflies and bats instead of birds and butterflies. */
    @JvmField @Volatile var night = false

    /** A stable seed from a track id so the same song always opens with the same story. */
    fun seedFor(trackId: Long): Int = ((trackId * 2654435761L) ushr 7).toInt() and 0x7fffffff
    fun isNight(hour: Int): Boolean = hour >= 20 || hour < 5
}

private const val PIF = 3.1415927f

// enum order: COUPLE, RAP, ROCK, DANCE, POP, BHANGRA, SUFI, CLASSICAL, JAZZ, COUNTRY, LATIN, REGGAE, CHILL, SAD, MISHAP
private val EP_LEN = arrayOf(
    floatArrayOf(32f, 26f, 24f, 24f), floatArrayOf(28f, 26f, 26f, 24f), floatArrayOf(24f, 24f, 26f, 24f),
    floatArrayOf(24f, 24f, 24f, 22f), floatArrayOf(24f, 24f, 24f, 26f), floatArrayOf(24f, 24f, 26f, 24f),
    floatArrayOf(24f, 26f, 26f, 26f), floatArrayOf(24f, 26f, 24f, 26f), floatArrayOf(24f, 28f, 26f, 26f),
    floatArrayOf(24f, 26f, 24f, 26f), floatArrayOf(24f, 26f, 24f, 24f), floatArrayOf(24f, 26f, 24f, 24f),
    floatArrayOf(24f, 24f, 26f, 26f), floatArrayOf(24f, 26f, 24f, 24f), floatArrayOf(24f, 24f, 24f, 20f)
)

/** Every genre has four stories (the original + three new ones). */
@Suppress("UNUSED_PARAMETER") fun stickEpisodeCount(kind: StickKind): Int = 4
/** Length of one story in seconds. */
fun stickEpisodeLen(kind: StickKind, ep: Int): Float = EP_LEN[kind.ordinal][Math.floorMod(ep, 4)]

/** Dispatches episodes 1..3 of a genre. */
internal fun Painter.newEpisode(kind: StickKind, ep: Int) {
    val e = Math.floorMod(ep, 4)
    when (kind) {
        StickKind.COUPLE -> when (e) { 1 -> epLoveRain(); 2 -> epLoveStars(); else -> epLoveEarbuds() }
        StickKind.RAP -> when (e) { 1 -> epRapBattle(); 2 -> epRapCypher(); else -> epRapStudio() }
        StickKind.ROCK -> when (e) { 1 -> epRockSolo(); 2 -> epRockCamp(); else -> epRockSurf() }
        StickKind.DANCE -> when (e) { 1 -> epEdmOff(); 2 -> epEdmDrop(); else -> epEdmConga() }
        StickKind.POP -> when (e) { 1 -> epPopIdol(); 2 -> epPopMirror(); else -> epPopFlash() }
        StickKind.BHANGRA -> when (e) { 1 -> epBhangraLohri(); 2 -> epBhangraBaraat(); else -> epBhangraKites() }
        StickKind.SUFI -> when (e) { 1 -> epSufiLanterns(); 2 -> epSufiQawwali(); else -> epSufiDawn() }
        StickKind.CLASSICAL -> when (e) { 1 -> epClassicalPiano(); 2 -> epClassicalBallet(); else -> epClassicalBusker() }
        StickKind.JAZZ -> when (e) { 1 -> epJazzJam(); 2 -> epJazzBar(); else -> epJazzRooftop() }
        StickKind.COUNTRY -> when (e) { 1 -> epCountryRoad(); 2 -> epCountryBarn(); else -> epCountryPorch() }
        StickKind.LATIN -> when (e) { 1 -> epLatinTango(); 2 -> epLatinFlamenco(); else -> epLatinSamba() }
        StickKind.REGGAE -> when (e) { 1 -> epReggaeHammock(); 2 -> epReggaeFishing(); else -> epReggaeSurf() }
        StickKind.CHILL -> when (e) { 1 -> epChillStudy(); 2 -> epChillBed(); else -> epChillTrain() }
        StickKind.SAD -> when (e) { 1 -> epSadLeaves(); 2 -> epSadDog(); else -> epSadBusStop() }
        StickKind.MISHAP -> when (e) { 1 -> mishapJuggle(); 2 -> mishapBalloon(); else -> mishapSneeze() }
    }
}

// ------------------------------------------------------------------------------------------------- shared helpers

/** Arc of an ellipse made of short lines. Angles are degrees in screen space: 0 = right, 90 = down, 180..360 = the upper half. */
internal fun Painter.arc(cx: Float, cy: Float, rx: Float, ry: Float, d0: Float, d1: Float, w: Float, ink: Int, a: Float, n: Int = 12) {
    for (i in 0 until n) {
        val a0 = rad(d0 + (d1 - d0) * i / n); val a1 = rad(d0 + (d1 - d0) * (i + 1) / n)
        pen.line(cx + cos(a0) * rx, cy + sin(a0) * ry, cx + cos(a1) * rx, cy + sin(a1) * ry, w, ink, a)
    }
}

/** A seated figure (hips at about 6 units above [floor]); the legs sit forward. */
internal fun Painter.sit(
    cx: Float, floor: Float = F, face: Float = 1f, lean: Float = 4f, tilt: Float = 0f,
    a1: Float = 60f, e1: Float = 20f, a2: Float = 60f, e2: Float = 20f,
    sing: Float = 0f, seed: Int = 0, ink: Int = INK_BODY, jump: Float = 0f, drawLegs: Boolean = true, s: Float = 1f
): Joints = fig(
    cx, floor = floor, face = face, lean = lean, tilt = tilt, a1 = a1, e1 = e1, a2 = a2, e2 = e2,
    t1 = 80f, k1 = -80f, t2 = 70f, k2 = -76f, sing = sing, seed = seed, ink = ink, jump = jump, drawLegs = drawLegs, s = s
)

internal fun Painter.flame(x: Float, y: Float, s: Float, a: Float = 1f) {
    val fl = 1f + 0.14f * sin(t * 13f + x) + 0.08f * sin(t * 21f)
    pen.oval(x, y - s * 1.5f * fl, s * 0.95f, s * 1.6f * fl, 0.55f, INK_HOT, a)
    pen.oval(x, y - s * 1.1f * fl, s * 0.5f, s * 1.0f * fl, 0.45f, INK_WARM, a)
    pen.line(x + sin(t * 9f) * s * 0.4f, y - s * 3.0f * fl, x, y - s * 2.4f, 0.4f, INK_WARM, a * 0.8f)
}

internal fun Painter.zzz(x: Float, y: Float, a: Float = 1f) {
    for (i in 0 until 3) {
        val p = fr(t * 0.35f + i / 3f); val s = 0.7f + 0.5f * i
        val xx = x + p * 4f + i * 1.2f; val yy = y - p * 8f
        val al = sin(PIF * p) * a
        pen.line(xx - s, yy - s, xx + s, yy - s, 0.4f, INK_ACCENT, al)
        pen.line(xx + s, yy - s, xx - s, yy + s, 0.4f, INK_ACCENT, al)
        pen.line(xx - s, yy + s, xx + s, yy + s, 0.4f, INK_ACCENT, al)
    }
}

internal fun Painter.bird(x: Float, y: Float, flap: Float, s: Float, a: Float, ink: Int = INK_BODY) {
    val w = sin(flap) * 1.3f * s
    pen.line(x - 2.4f * s, y - w, x, y, 0.5f, ink, a); pen.line(x, y, x + 2.4f * s, y - w, 0.5f, ink, a)
}

internal fun Painter.lamp(x: Float, h: Float, glow: Float = 1f, a: Float = 0.8f) {
    pen.line(x, F, x, -h, 0.7f, INK_BODY, a * 0.7f)
    pen.line(x, -h, x + 2.2f, -h, 0.7f, INK_BODY, a * 0.7f)
    pen.dot(x + 2.2f, -h + 0.9f, 0.9f, INK_WARM, a * glow)
    pen.ring(x + 2.2f, -h + 0.9f, 2.4f + 0.3f * sin(t * 3f), 0.3f, INK_WARM, 0.35f * glow)
}

internal fun Painter.rainbow(cx: Float, r: Float, p: Float, a: Float) {
    for (k in 0 until 4) {
        val rr = r - k * 1.7f
        arc(cx, F, rr, rr * 0.62f, 180f, 180f + 180f * p, 0.9f, when (k) { 0 -> INK_HOT; 1 -> INK_WARM; 2 -> INK_GREEN; else -> INK_COOL }, a * 0.8f, 16)
    }
}

/** Falling rain. A canopy of radius [sr] centred at [sx] / [sy] keeps the drops off whoever stands under it. */
internal fun Painter.rainFx(n: Int, a: Float, sx: Float = 0f, sr: Float = 0f, sy: Float = -30f, speed: Float = 1.4f) {
    if (a <= 0.01f) return
    for (i in 0 until n) {
        val q = fr(t * speed + i.toFloat() / n + hash01(i, 71) * 0.3f)
        val x = 4f + hash01(i, 72) * 92f; val y = -25f + q * 25f
        if (sr > 0f && abs(x - sx) < sr && y > sy) continue
        pen.line(x, y, x - 0.7f, y + 1.8f, 0.4f, INK_COOL, 0.9f * a)
        if (q > 0.93f) pen.oval(x, F - 0.2f, 1.6f * (q - 0.93f) * 14f, 0.5f * (q - 0.93f) * 14f, 0.35f, INK_COOL, (1f - (q - 0.93f) * 14f) * a)
    }
}

internal fun Painter.dog(x: Float, face: Float, gait: Float, sitting: Float = 0f, wag: Float = 1f, a: Float = 1f) {
    val by = F - lp(4.4f, 3.2f, sitting)
    val rx = x - face * 3.2f; val ry = by + 1.4f * sitting
    val fx = x + face * 3.0f
    pen.line(rx, ry, fx, by, 1.5f, INK_BODY, a)
    pen.ring(x + face * 4.6f, by - 1.6f - sitting * 1.3f, 1.3f, 0.7f, INK_BODY, a)
    pen.line(x + face * 4.0f, by - 2.8f - sitting * 1.3f, x + face * 3.2f, by - 1.6f - sitting * 1.3f, 0.5f, INK_BODY, a)
    pen.dot(x + face * 5.8f, by - 1.7f - sitting * 1.3f, 0.3f, INK_BODY, a)
    val g = sin(TAU * gait) * (1f - sitting)
    pen.line(x + face * 2.6f, by, x + face * 2.6f + g * 1.5f * face, F, 0.7f, INK_BODY, a)
    pen.line(x + face * 1.6f, by, x + face * 1.6f - g * 1.5f * face, F, 0.7f, INK_BODY, a)
    pen.line(rx, ry, rx + g * 1.2f * face, F, 0.7f, INK_BODY, a)
    pen.line(rx, ry, rx - g * 1.2f * face + face * 0.8f * sitting, F, 0.7f, INK_BODY, a)
    val tw = sin(t * 14f) * 1.2f * wag
    pen.line(rx, ry, rx - face * 1.8f, ry - 1.4f + tw * 0.4f, 0.6f, INK_BODY, a)
    pen.line(rx - face * 1.8f, ry - 1.4f + tw * 0.4f, rx - face * 2.8f, ry - 2.8f + tw, 0.6f, INK_BODY, a)
}

/** A paper / silk kite: a diamond with a cross and a wavy tail. */
internal fun Painter.kite(cx: Float, cy: Float, rot: Float, s: Float, ink: Int, a: Float) {
    val c = cos(rot); val sn = sin(rot)
    fun px(x: Float, y: Float) = cx + (x * c - y * sn) * s
    fun py(x: Float, y: Float) = cy + (x * sn + y * c) * s
    pen.line(px(0f, -3.6f), py(0f, -3.6f), px(2.4f, 0f), py(2.4f, 0f), 0.6f, ink, a)
    pen.line(px(2.4f, 0f), py(2.4f, 0f), px(0f, 4.2f), py(0f, 4.2f), 0.6f, ink, a)
    pen.line(px(0f, 4.2f), py(0f, 4.2f), px(-2.4f, 0f), py(-2.4f, 0f), 0.6f, ink, a)
    pen.line(px(-2.4f, 0f), py(-2.4f, 0f), px(0f, -3.6f), py(0f, -3.6f), 0.6f, ink, a)
    pen.line(px(0f, -3.6f), py(0f, -3.6f), px(0f, 4.2f), py(0f, 4.2f), 0.3f, ink, a * 0.7f)
    pen.line(px(-2.4f, 0f), py(-2.4f, 0f), px(2.4f, 0f), py(2.4f, 0f), 0.3f, ink, a * 0.7f)
    var lx = px(0f, 4.2f); var ly = py(0f, 4.2f)
    for (i in 1..4) {
        val nx = px(sin(t * 5f + i * 1.4f) * 0.9f, 4.2f + i * 1.7f); val ny = py(sin(t * 5f + i * 1.4f) * 0.9f, 4.2f + i * 1.7f)
        pen.line(lx, ly, nx, ny, 0.4f, INK_WARM, a); lx = nx; ly = ny
    }
}

/** Fire columns on both ends of the stage, every few seconds. */
internal fun Painter.pyro(period: Float, x: Float) {
    val ph = fr(t / period)
    if (ph > 0.22f) return
    val k = ph / 0.22f
    pen.line(x, F, x, F - 6f - 12f * k, 1.6f, INK_HOT, 1f - k)
    burst(x, F - 8f - 12f * k, 2f + 5f * k, INK_WARM, 1f - k, 8)
}

// ------------------------------------------------------------------------------------------------- cameos

/**
 * A little visitor that crosses the top of the stage every half minute or so, whichever story is playing: birds, a
 * balloon, a butterfly or a drifting cloud by day; a shooting star, fireflies, a bat or a paper lantern at night.
 * [g] is the global clock, so cameos are not tied to the episode timing.
 */
internal fun Painter.cameo(g: Float) {
    val period = 29f; val start = 9f; val dur = 8f
    val cyc = (g / period).toInt()
    val ph = g - cyc * period - start
    if (ph < 0f || ph > dur) return
    val p = ph / dur
    val fade = sin(PIF * p).coerceIn(0f, 1f)
    val pick = (hash01(cyc, 77) * 4f).toInt().coerceIn(0, 3)
    val saved = pen.k
    pen.k = 1f
    val night = SceneSeed.night
    when {
        !night && pick == 0 -> for (i in 0 until 4) bird(lp(-8f, 108f, p) - i * 5f, -23f - (i % 2) * 2.5f + 1.5f * sin(p * 9f + i), g * 9f + i * 1.3f, 1f, fade * 0.9f)
        !night && pick == 1 -> {                         // balloon drifting up
            val bx = 20f + hash01(cyc, 78) * 60f + sin(p * 5f) * 4f; val by = lp(-4f, -27f, p)
            pen.oval(bx, by, 1.6f, 2.0f, 0.7f, INK_HOT, fade)
            pen.line(bx, by + 2f, bx + sin(g * 2f) * 0.6f, by + 6.5f, 0.3f, INK_BODY, fade * 0.8f)
        }
        !night && pick == 2 -> {                         // butterfly zig-zag
            val bx = lp(-6f, 106f, p); val by = -20f + 4f * sin(p * 14f)
            val w = abs(sin(g * 14f)) * 1.6f
            pen.line(bx, by, bx - 1.8f, by - w, 0.7f, INK_WARM, fade); pen.line(bx, by, bx + 1.8f, by - w, 0.7f, INK_HOT, fade)
            pen.dot(bx, by, 0.35f, INK_BODY, fade)
        }
        !night -> {                                      // a cloud
            val cx = lp(-12f, 112f, p); val cy = -22f
            pen.oval(cx, cy, 5f, 1.4f, 0.5f, INK_BODY, fade * 0.5f); pen.ring(cx - 2f, cy - 1.3f, 1.8f, 0.5f, INK_BODY, fade * 0.5f); pen.ring(cx + 1.6f, cy - 1.6f, 2.2f, 0.5f, INK_BODY, fade * 0.5f)
        }
        pick == 0 || pick == 3 -> {                      // shooting star
            val sx = lp(96f, 30f, p); val sy = lp(-26f, -10f, p)
            pen.line(sx, sy, sx + 9f, sy - 3.6f, 0.5f, INK_WARM, fade * 0.7f)
            sparkle(sx, sy, 1.4f, INK_WARM, fade)
        }
        pick == 1 -> for (i in 0 until 9) {              // fireflies
            val fx = 10f + hash01(i, 79) * 80f + sin(g + i) * 3f; val fy = -4f - hash01(i, 80) * 18f + cos(g * 0.8f + i) * 2f
            pen.dot(fx, fy, 0.5f, INK_WARM, fade * max(0f, sin(g * 2.2f + i * 1.7f)))
        }
        pick == 2 -> {                                   // a bat
            val bx = lp(110f, -8f, p); val by = -21f + 3f * sin(p * 10f)
            val w = sin(g * 16f) * 1.6f
            pen.line(bx - 3f, by - w, bx, by, 0.6f, INK_BODY, fade); pen.line(bx, by, bx + 3f, by - w, 0.6f, INK_BODY, fade)
            pen.dot(bx, by + 0.2f, 0.6f, INK_BODY, fade)
        }
        else -> {                                        // paper lantern (night)
            val bx = 30f + hash01(cyc, 81) * 40f + sin(p * 4f) * 3f; val by = lp(-4f, -26f, p)
            pen.oval(bx, by, 1.1f, 1.5f, 0.5f, INK_WARM, fade); pen.dot(bx, by + 0.2f, 0.5f, INK_HOT, fade)
        }
    }
    pen.k = saved
}

// ================================================================================================= LOVE

/** Under one umbrella through the rain, then the sun comes out, a rainbow appears and somebody splashes in a puddle. */
internal fun Painter.epLoveRain() {
    val u = t
    val x = lp(10f, 56f, sm(u / 13f))
    val walking = 1f - sm((u - 12f) / 2f)
    val s = sin(TAU * u) * walking
    val s2 = sin(TAU * (u + 0.25f)) * walking
    val rain = 1f - sm((u - 15f) / 3f)
    val brolly = 1f - sm((u - 17f) / 1.2f)
    lamp(90f, 17f, 0.6f + 0.4f * rain)
    val a = fig(
        x, face = 1f, lean = 3f, a1 = lp(30f, 150f, brolly), e1 = lp(10f, 0f, brolly), a2 = -s * 20f, e2 = 8f,
        t1 = s * 24f, k1 = max(0f, -s) * 20f, t2 = -s * 24f, k2 = max(0f, s) * 20f, seed = 201
    )
    val hp = sm((u - 19f) / 2.5f)
    val b = fig(
        x + 8f + 6f * hp, face = 1f, jump = sin(PIF * hp) * 3.2f, lean = 3f, a1 = 30f + 10f * hp * 14f * 0f, e1 = 12f, a2 = if (hp > 0f) 130f * sin(PIF * hp) else s2 * 18f, e2 = 10f,
        t1 = s2 * 24f, k1 = max(0f, -s2) * 20f, t2 = -s2 * 24f, k2 = max(0f, s2) * 20f, seed = 202, sing = if (u > 20f) 1f else 0f
    )
    if (brolly > 0.02f) {
        val cx = a.ahx; val cy = a.ahy - 1.2f
        pen.line(a.ahx, a.ahy, cx, cy, 0.6f, INK_BODY, brolly)
        arc(cx, cy, 10f, 3.6f, 180f, 360f, 0.9f, INK_HOT, brolly)
        pen.line(cx - 10f, cy, cx + 10f, cy, 0.7f, INK_HOT, brolly)
        for (k in 1..3) pen.line(cx - 10f + k * 5f, cy, cx, cy - 3.6f, 0.3f, INK_HOT, brolly * 0.6f)
        rainFx(14, rain, cx, 10f, cy - 3.6f)
    } else {
        pen.line(a.ahx, a.ahy - 1f, a.ahx + 1.2f, a.ahy + 4.6f, 0.7f, INK_HOT, 1f - brolly)      // folded umbrella
        rainFx(14, rain)
    }
    val px = x + 14f
    pen.oval(px, F - 0.1f, 4.2f, 0.7f, 0.4f, INK_COOL, 0.5f + 0.4f * rain)
    if (u in 21.5f..23.5f) {
        val k = (u - 21.5f) / 2f
        for (i in 0 until 7) {
            val an = PIF * (0.15f + 0.7f * i / 6f)
            pen.dot(px + cos(an) * k * 7f, F - sin(an) * 5f * sin(PIF * k), 0.4f, INK_COOL, 1f - k)
        }
    }
    val rb = sm((u - 16f) / 5f)
    if (rb > 0.01f) rainbow(50f, 34f, rb, 1f)
    if (u > 20f) heartsRise(x + 6f, 20f, -14f, -25f, 3, 0.3f, 1f)
}

/** A blanket, shooting stars, a heart drawn in the sky and heads resting on shoulders. */
internal fun Painter.epLoveStars() {
    val u = t
    crescent(86f, -18f, 4f, INK_WARM, 0.9f)
    for (i in 0 until 12) twinkle(6f + hash01(i, 301) * 88f, -3f - hash01(i, 302) * 22f, 1.5f, hash01(i, 303), if (i % 3 == 0) INK_BODY else INK_WARM)
    pen.line(30f, F - 0.2f, 72f, F - 0.2f, 1.3f, INK_HOT, 0.85f)
    pen.line(30f, F - 1.2f, 72f, F - 1.2f, 0.5f, INK_HOT, 0.5f)
    val cuddle = sm((u - 9f) / 2f)
    val look = -18f + 6f * sin(TAU * u / 5f)
    sit(44f, floor = F - 0.9f, lean = -8f, tilt = look, a1 = lp(60f, 100f, cuddle), e1 = lp(20f, -12f, cuddle), a2 = 40f, e2 = 30f, seed = 311)
    sit(53f, floor = F - 0.9f, lean = lp(-8f, -22f, cuddle), tilt = look + 10f * cuddle, a1 = 60f, e1 = 24f, a2 = 50f, e2 = 30f, seed = 312)
    for (k in 0 until 2) {
        val ph = fr((u + k * 3.5f) / 7f)
        if (ph < 0.22f) {
            val p = ph / 0.22f
            val sx = lp(92f - k * 34f, 54f - k * 34f, p); val sy = lp(-25f, -9f - k * 3f, p)
            pen.line(sx, sy, sx + 8f, sy - 3.2f, 0.5f, INK_WARM, sin(PIF * p) * 0.8f)
            sparkle(sx, sy, 1.3f, INK_WARM, sin(PIF * p))
        }
    }
    val ch = sm((u - 13f) / 4f)
    if (ch > 0.01f) {
        pen.heart(50f, -19f, 3.8f + 0.3f * bn(1.2f), INK_HOT, 0.35f * ch)
        for (i in 0 until 6) { val an = TAU * i / 6f; sparkle(50f + cos(an) * 6.8f, -19.5f + sin(an) * 5.2f, 1.1f, INK_WARM, ch) }
    }
    if (u > 18f) heartsRise(48f, 14f, -12f, -24f, 3, 0.25f, 0.9f)
}

/** Sharing one pair of earphones on a bench: the cable sags between them, notes drift up, a head finds a shoulder. */
internal fun Painter.epLoveEarbuds() {
    val u = t
    pen.line(30f, -4.6f, 72f, -4.6f, 1.6f, INK_WARM, 0.9f)
    pen.line(32f, -4.6f, 32f, F, 0.8f, INK_WARM, 0.8f); pen.line(70f, -4.6f, 70f, F, 0.8f, INK_WARM, 0.8f)
    pen.line(30f, -4.6f, 30f, -13f, 0.9f, INK_WARM, 0.8f)
    val bob = sin(TAU * u)
    val rest = sm((u - 12f) / 2.5f)
    val a = sit(44f, lean = 2f + 2f * bob, tilt = 4f * bob, a1 = 40f, e1 = 30f, a2 = 40f, e2 = 40f, seed = 321)
    val b = sit(55f, lean = lp(2f, -10f, rest) + 2f * bob, tilt = lp(0f, -14f, rest) + 4f * bob, a1 = 40f, e1 = 30f, a2 = 40f, e2 = 40f, seed = 322)
    var px = a.cx; var py = a.cy + 1f
    for (i in 1..6) {
        val k = i / 6f
        val nx = lp(a.cx, b.cx, k); val ny = lp(a.cy, b.cy, k) + 1f + 3.2f * sin(PIF * k)
        pen.line(px, py, nx, ny, 0.3f, INK_ACCENT, 1f); px = nx; py = ny
    }
    pen.dot(a.cx, a.cy + 0.3f, 0.55f, INK_ACCENT, 1f); pen.dot(b.cx, b.cy + 0.3f, 0.55f, INK_ACCENT, 1f)
    for (i in 0 until 4) {
        val p = fr(u * 0.3f + i * 0.25f)
        note((a.cx + b.cx) / 2f + sin(p * 6f + i) * 3f, a.cy - 3f - p * 14f, 1.2f, if (i % 2 == 0) INK_ACCENT else INK_HOT, sin(PIF * p))
    }
    if (u > 14f) heartsRise(50f, 16f, -17f, -25f, 3, 0.3f, 1f)
    // a leaf spins down now and then
    val lf = fr(u / 7f); pen.line(80f + sin(lf * 9f) * 3f, -25f + lf * 24f, 81.2f + sin(lf * 9f) * 3f, -24f + lf * 24f, 0.9f, INK_WARM, 0.8f)
}

// ================================================================================================= RAP

/** Two rappers trade verses (the mic changes hands every few seconds), the hype crew reacts, and it ends with a fist bump. */
internal fun Painter.epRapBattle() {
    val u = t
    val turn = (u / 4f).toInt() % 2
    val tl = fr(u / 4f)
    val end = sm((u - 22.5f) / 1.2f)
    val live = if (u < 22f) 1f else 0f
    val aOn = if (turn == 0) live else 0f
    val bOn = if (turn == 1) live else 0f
    val bt = bn(0.5f)
    for (side in 0..1) {
        val on = if (side == 0) aOn else bOn
        val face = if (side == 0) 1f else -1f
        val x = if (side == 0) lp(26f, 43f, end) else lp(74f, 57f, end)
        val r = fig(
            x, face = face, lean = 4f + 4f * on * sin(TAU * u * 2f), tilt = lp(10f * sin(TAU * u * 1.5f), 8f * sin(TAU * u * 1.5f), on), jump = 0.7f * bt * on,
            a1 = lp(lp(48f, 76f, on), 85f, end), e1 = lp(lp(100f, 92f, on), 0f, end),
            a2 = lp(62f, 40f + 70f * max(0f, sin(TAU * (u * 2f + 0.25f))), on), e2 = lp(80f, 30f, on),
            t1 = -14f, k1 = 10f + 8f * bt, t2 = 12f, k2 = 10f + 8f * bt, sing = on * (0.5f + 0.5f * abs(sin(TAU * u * 3f))), seed = 211 + side
        )
        if (on > 0.5f) {
            mic(r.ahx, r.ahy, -10f, face)
            for (i in 0 until 3) { val p = fr(u * 0.9f + i / 3f); pen.ring(r.ahx + 2.4f * face, r.ahy - 3.4f, 1f + p * 8f, 0.4f, INK_ACCENT, (1f - p) * 0.8f) }
            if (tl > 0.15f) note(r.cx + face * 6f, r.cy - 4f - tl * 4f, 1.1f, INK_WARM, sin(PIF * tl))
        }
        if (side == 0) { pen.oval(r.nx + 0.6f, r.ny + 2.0f, 1.8f, 1.1f, 0.5f, INK_WARM, 1f) }
        // after a verse the other side's crew lights a flame over the rapper who just finished
        if (tl < 0.3f && u > 4f && u < 22f && (turn == 1) == (side == 0)) flame(r.cx, r.cy - 5f, 1.2f, 1f - tl / 0.3f)
    }
    // hype crew at both ends
    val hype = if (tl < 0.4f) 1f else 0f
    for (i in 0 until 2) {
        val x = if (i == 0) 8f else 92f
        fig(
            x, face = if (i == 0) 1f else -1f, s = 0.8f, jump = 1.4f * bn(0.5f, i * 0.3f) * (0.3f + hype), lean = 2f, tilt = 8f * sin(TAU * u * 2f + i),
            a1 = lp(60f, 150f, hype), e1 = 14f, a2 = lp(55f, -150f, hype), e2 = 14f, t1 = -10f, k1 = 8f, t2 = 10f, k2 = 8f, seed = 215 + i
        )
    }
    if (end > 0.5f) {
        burst(50f, F - 14f, 2.4f * end, INK_WARM, end, 8)
        heartsRise(50f, 26f, -12f, -24f, 3, 0.4f, 1f, INK_WARM)
    }
}

/** A tiny rotating stick figure for flips and spins: [ang] radians, [split] how far apart the legs fly. */
internal fun Painter.tumbler(cx: Float, cy: Float, ang: Float, split: Float) {
    val ux = sin(ang); val uy = -cos(ang); val px = cos(ang); val py = sin(ang)
    val sx = cx + ux * 5.5f; val sy = cy + uy * 5.5f
    pen.line(cx, cy, sx, sy, 1.3f, INK_BODY, 1f)
    pen.ring(cx + ux * 8.6f, cy + uy * 8.6f, 2.7f, 1.15f, INK_BODY, 1f)
    for (q in 0..1) {
        val sg = if (q == 0) -1f else 1f
        pen.line(sx, sy, sx + ux * 2f + px * sg * 3.8f, sy + uy * 2f + py * sg * 3.8f, 1.1f, INK_BODY, 1f)
        val kx = cx - ux * 2.8f + px * sg * split * 0.5f; val ky = cy - uy * -2.8f + py * sg * split * 0.5f
        pen.line(cx, cy, kx, ky, 1.1f, INK_BODY, 1f)
        pen.line(kx, ky, cx - ux * 5.2f + px * sg * split, cy - uy * -5.2f + py * sg * split, 1.1f, INK_BODY, 1f)
    }
}

/** A breakdancer in a circle of friends: toprock, flips, a handstand freeze, then a bow. */
internal fun Painter.epRapCypher() {
    val u = t % 13f
    val cheer = if (u >= 6.5f) 1f else 0f
    for (i in 0 until 4) {
        val x = when (i) { 0 -> 12f; 1 -> 28f; 2 -> 72f; else -> 88f }
        val clap = sin(TAU * (t / 0.5f + i * 0.13f))
        fig(
            x, face = if (i < 2) 1f else -1f, jump = 0.8f * bn(0.5f, i * 0.2f) * (0.4f + cheer), lean = 2f, tilt = 6f * clap,
            a1 = if (cheer > 0.5f) 150f + 20f * clap else 66f + 22f * clap, e1 = if (cheer > 0.5f) 10f else 40f,
            a2 = if (cheer > 0.5f) -(150f - 20f * clap) else 66f + 22f * clap, e2 = if (cheer > 0.5f) 10f else 40f,
            t1 = -10f, k1 = 8f, t2 = 10f, k2 = 8f, seed = 221 + i
        )
    }
    val sw1 = sin(TAU * t * 2f)
    when {
        u < 4f -> fig(                                                                  // toprock
            50f, lean = 6f * sw1, tilt = 8f * sw1, a1 = 40f + 60f * sw1, e1 = 30f, a2 = -(40f - 60f * sw1), e2 = 30f,
            t1 = -22f + 26f * max(0f, sw1), k1 = 14f + 20f * max(0f, sw1), t2 = 22f - 26f * max(0f, -sw1), k2 = 14f, seed = 225
        )
        u < 6.5f -> {                                                                  // flips
            val k = (u - 4f) / 2.5f
            tumbler(50f, -10f - 3.5f * sin(PIF * k), TAU * 2f * sm(k), 3f + 3f * sin(PIF * k))
        }
        u < 10f -> {                                                                   // handstand freeze
            val wg = sin(TAU * u * 1.5f) * 1.2f
            pen.line(47.6f, F, 49.1f, F - 7f, 1.1f, INK_BODY, 1f); pen.line(52.4f, F, 50.9f, F - 7f, 1.1f, INK_BODY, 1f)
            pen.ring(50f, F - 3.4f, 2.2f, 1.1f, INK_BODY, 1f)
            pen.line(50f, F - 7f, 50f, F - 13.5f, 1.3f, INK_BODY, 1f)
            pen.line(50f, F - 13.5f, 47.8f + wg, F - 18f, 1.1f, INK_BODY, 1f); pen.line(47.8f + wg, F - 18f, 46f + wg * 1.6f, F - 22.5f, 1.1f, INK_BODY, 1f)
            pen.line(50f, F - 13.5f, 52.2f - wg, F - 18f, 1.1f, INK_BODY, 1f); pen.line(52.2f - wg, F - 18f, 54f - wg * 1.6f, F - 22.5f, 1.1f, INK_BODY, 1f)
            if (u < 7.4f) burst(50f, -12f, 5f + (u - 6.5f) * 6f, INK_WARM, 1f - (u - 6.5f) / 0.9f, 10)
        }
        else -> fig(                                                                   // ta-da and a bow
            50f, jump = 1.6f * bn(0.6f), lean = lp(0f, 14f, sm((u - 11.5f) / 0.8f)), tilt = 6f, a1 = lp(150f, 20f, sm((u - 11.5f) / 0.8f)), e1 = 8f,
            a2 = lp(-150f, -20f, sm((u - 11.5f) / 0.8f)), e2 = 8f, t1 = -10f, k1 = 10f, t2 = 10f, k2 = 10f, sing = 1f, seed = 226
        )
    }
    pen.oval(50f, F - 0.1f, 9f, 1.1f, 0.5f, INK_ACCENT, 0.5f)
    for (i in 0 until 3) twinkle(34f + i * 16f, -22f, 1.6f, i * 0.33f)
}

/** A recording booth: red light, headphones, a producer nodding at the monitor and a gold record at the end. */
internal fun Painter.epRapStudio() {
    val u = t
    pen.line(62f, F, 62f, -24f, 0.7f, INK_COOL, 0.6f); pen.line(96f, F, 96f, -24f, 0.7f, INK_COOL, 0.6f); pen.line(62f, -24f, 96f, -24f, 0.7f, INK_COOL, 0.6f)
    pen.line(66f, -22f, 71f, -14f, 0.4f, INK_COOL, 0.35f)
    pen.dot(92f, -21f, 1.0f, INK_HOT, if (sin(TAU * u * 0.8f) > 0f) 1f else 0.25f)
    val bt = bn(0.6f)
    val r = fig(
        80f, face = -1f, lean = 4f + 3f * sin(TAU * u / 0.6f), tilt = 8f * sin(TAU * u * 1.2f), jump = 0.6f * bt,
        a1 = 76f, e1 = 92f, a2 = 40f + 70f * max(0f, sin(TAU * (u / 0.6f + 0.25f))), e2 = 30f,
        t1 = -12f, k1 = 10f, t2 = 12f, k2 = 10f, sing = 0.5f + 0.5f * abs(sin(TAU * u * 3f)), seed = 231
    )
    mic(r.ahx, r.ahy, -10f, -1f)
    pen.line(r.cx - 2.9f, r.cy + 0.3f, r.cx - 2.9f, r.cy - 0.3f, 1.3f, INK_ACCENT, 1f); pen.line(r.cx + 2.9f, r.cy + 0.3f, r.cx + 2.9f, r.cy - 0.3f, 1.3f, INK_ACCENT, 1f)
    pen.line(r.cx - 2.7f, r.cy - 1f, r.cx, r.cy - 3.2f, 0.6f, INK_ACCENT, 1f); pen.line(r.cx, r.cy - 3.2f, r.cx + 2.7f, r.cy - 1f, 0.6f, INK_ACCENT, 1f)
    for (i in 0 until 3) { val p = fr(u * 0.35f + i / 3f); note(60f - p * 18f, -12f - p * 8f, 1.2f, INK_ACCENT, sin(PIF * p)) }
    // control room
    val win = sm((u - 18f) / 0.6f)
    pen.line(22f, -9.2f, 52f, -9.2f, 1.6f, INK_WARM, 0.9f); pen.line(24f, -9.2f, 24f, F, 0.8f, INK_WARM, 0.8f); pen.line(50f, -9.2f, 50f, F, 0.8f, INK_WARM, 0.8f)
    val pr = sit(
        14f, lean = 3f, tilt = 10f * sin(TAU * u * 1.4f), a1 = lp(66f, 165f, win), e1 = lp(22f, 0f, win), a2 = lp(60f, -150f, win), e2 = 24f,
        sing = win, seed = 232, jump = win * 1.2f * bn(0.5f)
    )
    pen.line(32f, -19f, 44f, -19f, 0.6f, INK_BODY, 0.9f); pen.line(32f, -11f, 44f, -11f, 0.6f, INK_BODY, 0.9f)
    pen.line(32f, -19f, 32f, -11f, 0.6f, INK_BODY, 0.9f); pen.line(44f, -19f, 44f, -11f, 0.6f, INK_BODY, 0.9f)
    pen.line(38f, -11f, 38f, -9.2f, 0.6f, INK_BODY, 0.9f)
    for (i in 0 until 7) {
        val h = 1f + 5.5f * abs(sin(u * (2f + hash01(i, 4) * 2.4f) + i))
        pen.line(33.6f + i * 1.6f, -11.6f, 33.6f + i * 1.6f, -11.6f - h, 0.9f, if (i % 2 == 0) INK_ACCENT else INK_HOT, 0.9f)
    }
    if (win > 0.01f) {
        pen.ring(52f, -21f, 3.2f, 0.7f, INK_WARM, win); pen.ring(52f, -21f, 1.2f, 0.5f, INK_WARM, win)
        sparkle(48f, -24f, 1.6f, INK_WARM, win * max(0f, sin(TAU * u * 1.5f)))
        burst(pr.cx, pr.cy - 6f, 2.4f, INK_WARM, win * 0.7f, 8)
    }
}

// ================================================================================================= ROCK

/** The guitar solo: spotlight, knee slide across the stage, big jumps, pyro on both sides. */
internal fun Painter.epRockSolo() {
    val u = t
    val hb = max(0f, sin(TAU * u / 0.43f))
    pen.line(50f, -26f, 34f, F, 0.8f, INK_WARM, 0.28f); pen.line(50f, -26f, 66f, F, 0.8f, INK_WARM, 0.28f)
    val slide = sm((u - 8f) / 3f) * (1f - sm((u - 14f) / 2f))
    val gx = lp(50f, 66f, slide)
    val big = if (u in 15f..21f) bn(0.86f) else 0f
    val g = fig(
        gx, face = 1f, lean = lp(-6f + 10f * hb, -38f, slide), tilt = lp(-22f * hb, -22f, slide), jump = 3.2f * big,
        a1 = lp(360f * fr(u * 1.25f), 70f, slide), e1 = 0f, a2 = lp(74f, 100f, slide), e2 = lp(-40f, -30f, slide),
        t1 = lp(-24f, 88f, slide), k1 = lp(24f, -88f, slide), t2 = lp(22f, -4f, slide), k2 = lp(14f, -82f, slide), seed = 241, sing = 0.4f
    )
    pen.oval(g.hx + 3.2f, g.hy - 0.4f, 3.4f, 2.0f, 0.9f, INK_HOT, 1f)
    pen.line(g.hx + 5.2f, g.hy - 1.0f, g.hx + 12.5f, g.hy - 6.2f, 0.9f, INK_BODY, 1f)
    pen.dot(g.hx + 13.2f, g.hy - 6.8f, 0.8f, INK_WARM, 1f)
    if (slide > 0.05f) for (i in 0 until 7) {
        val p = fr(u * 3f + i / 7f)
        pen.dot(gx - 2f - p * 7f, F - sin(PIF * p) * 3f * hash01(i, 5), 0.4f, INK_WARM, slide * (1f - p))
    }
    val bs = sin(TAU * u * 1.16f)
    val bb = fig(
        14f, face = 1f, lean = 4f * bs, tilt = 10f * bs, a1 = 78f, e1 = 16f, a2 = 60f, e2 = 30f, t1 = -14f, k1 = 8f, t2 = 14f, k2 = 8f, seed = 242
    )
    pen.oval(bb.hx + 3f, bb.hy - 0.2f, 3.0f, 1.8f, 0.9f, INK_ACCENT, 1f)
    pen.line(bb.hx + 5f, bb.hy - 0.8f, bb.hx + 12f, bb.hy - 4.6f, 0.9f, INK_BODY, 1f)
    pyro(3f, 8f); pyro(3f, 92f)
    for (i in 0 until 6) twinkle(8f + hash01(i, 243) * 84f, -4f - hash01(i, 244) * 20f, 1.6f, hash01(i, 245), INK_HOT)
}

/** Around the campfire: guitar, a marshmallow that catches fire, a sing-along and sparks drifting up to the stars. */
internal fun Painter.epRockCamp() {
    val u = t
    for (i in 0 until 7) twinkle(6f + hash01(i, 251) * 88f, -4f - hash01(i, 252) * 21f, 1.5f, hash01(i, 253), INK_BODY)
    pen.line(43f, F, 57f, F - 2.2f, 1.3f, INK_BODY, 0.8f); pen.line(43f, F - 2.2f, 57f, F, 1.3f, INK_BODY, 0.8f)
    flame(50f, -1.2f, 2.4f); flame(46f, -0.6f, 1.5f); flame(54f, -0.6f, 1.5f)
    pen.ring(50f, -5f, 14f + 0.6f * sin(u * 7f), 0.4f, INK_WARM, 0.16f)
    for (x in intArrayOf(28, 16, 74, 88)) pen.line(x - 3f, -4.5f, x + 3f, -4.5f, 1.6f, INK_WARM, 0.8f)
    val st = sin(TAU * u * 3f)
    val g = sit(28f, lean = 4f, tilt = 6f * sin(TAU * u), a1 = 74f, e1 = 14f, a2 = 66f + 14f * st, e2 = -10f, sing = 0.6f, seed = 255)
    pen.oval(g.hx + 2.6f, g.hy - 1.6f, 3.0f, 1.9f, 0.9f, INK_WARM, 1f)
    pen.line(g.hx + 4.6f, g.hy - 2.2f, g.hx + 12f, g.hy - 6.6f, 0.8f, INK_BODY, 1f)
    val cl = sin(TAU * u * 2f)
    sit(16f, lean = 3f, tilt = 6f * cl, a1 = 66f + 22f * cl, e1 = 40f, a2 = 66f + 22f * cl, e2 = 40f, sing = 0.5f, seed = 256)
    val reach = if (u in 4f..14f) 1f else 0.3f
    val m = sit(74f, face = -1f, lean = 4f, tilt = 4f, a1 = 82f * reach + 20f, e1 = 0f, a2 = 40f, e2 = 40f, seed = 257)
    val ex = m.ahx - 11.5f * reach - 3f * (1f - reach); val ey = m.ahy + 1.2f
    pen.line(m.ahx, m.ahy, ex, ey, 0.5f, INK_BODY, 1f)
    val burnt = if (u in 9f..13f) 1f else 0f
    pen.dot(ex, ey, 0.9f, if (u > 13f) INK_BODY else INK_WARM, 1f)
    if (burnt > 0f) { flame(ex, ey, 0.8f); if (u > 12f) for (i in 0 until 3) pen.line(m.ahx - 4f - i, m.cy + 1f, m.ahx - 6f - i * 1.4f, m.cy + 1.4f, 0.4f, INK_BODY, 0.7f) }
    val s2 = sit(88f, face = -1f, lean = 4f, tilt = 8f * sin(TAU * u * 0.8f), a1 = 150f + 10f * sin(TAU * u * 1.2f), e1 = 10f, a2 = 60f, e2 = 30f, sing = 0.5f + 0.5f * abs(sin(TAU * u * 2f)), seed = 258)
    for (i in 0 until 10) {
        val p = fr(u * 0.5f + i * 0.1f)
        pen.dot(50f + sin(p * 7f + i) * 4f + (hash01(i, 5) - 0.5f) * 6f, -3f - p * 22f, 0.4f, if (i % 2 == 0) INK_WARM else INK_HOT, 1f - p)
    }
    for (i in 0 until 3) { val p = fr(u * 0.25f + i / 3f); note(34f + i * 14f, -10f - p * 12f, 1.2f, INK_ACCENT, sin(PIF * p)) }
    if (s2.cy < 0f) twinkle(88f, -24f, 1.4f, 0.3f)
}

/** Crowd surfing: a row of raised arms (some holding lighters) passes a surfer from one end of the stage to the other. */
internal fun Painter.epRockSurf() {
    val u = t
    for (i in 0 until 6) {
        val x = 8f + i * 17f
        val c = fig(
            x, face = if (i < 3) 1f else -1f, jump = 1.6f * bn(0.43f, hash01(i, 401) * 0.5f), lean = 2f, tilt = 6f * sin(TAU * (u / 0.86f + i * 0.1f)),
            a1 = 150f + 15f * sin(TAU * (u / 0.43f + i * 0.2f)), e1 = 8f, a2 = -(150f + 15f * sin(TAU * (u / 0.43f + i * 0.3f))), e2 = 8f,
            t1 = -8f, k1 = 8f, t2 = 8f, k2 = 8f, seed = 410 + i, sing = 0.6f
        )
        if (i % 2 == 1) flame(c.ahx, c.ahy - 0.3f, 0.5f, 1f)
    }
    val p = fr(u / 14f)
    val sx = lp(6f, 94f, p)
    val y = -24.6f + 0.5f * sin(TAU * u * 1.2f)
    val kick = sin(TAU * u * 2f)
    pen.line(sx - 5f, y, sx + 3f, y, 1.3f, INK_BODY, 1f)
    pen.ring(sx + 6.2f, y - 0.8f, 2.2f, 1.1f, INK_BODY, 1f)
    pen.dot(sx + 7f, y - 0.4f, 0.5f, INK_BODY, 1f)
    pen.line(sx + 2.4f, y, sx + 4.4f, y - 4.2f + kick, 1.0f, INK_BODY, 1f)
    pen.line(sx + 1.6f, y, sx - 0.6f, y - 4.4f - kick, 1.0f, INK_BODY, 1f)
    pen.line(sx - 5f, y, sx - 10f, y + 1.5f + kick * 1.2f, 1.1f, INK_BODY, 1f)
    pen.line(sx - 5f, y, sx - 10.5f, y - 1.2f - kick * 1.2f, 1.1f, INK_BODY, 1f)
    pyro(4f, 6f); pyro(4f, 94f)
    for (i in 0 until 8) {
        val q = fr(u * 0.7f + i * 0.125f)
        pen.dot(10f + hash01(i, 411) * 80f, -2f - q * 22f, 0.45f, if (i % 2 == 0) INK_WARM else INK_HOT, 1f - q)
    }
}
// ================================================================================================= DANCE / EDM

/** Two dancers trade moves beneath a disco ball while the floor pulses with the beat. */
internal fun Painter.epEdmOff() {
    val u = t
    pen.line(50f, -25f, 50f, -21f, 0.6f, INK_COOL, 0.8f)
    pen.ring(50f, -21f, 3.2f, 0.7f, INK_ACCENT, 0.9f)
    for (i in 0 until 8) {
        val a = TAU * i / 8f + u * 0.35f
        pen.line(50f + cos(a) * 3f, -21f + sin(a) * 3f, 50f + cos(a) * 4.2f, -21f + sin(a) * 4.2f, 0.45f, INK_WARM, 0.8f)
    }
    val beat = sin(TAU * u * 1.8f)
    fig(34f, jump = 2.4f * bn(0.48f), lean = -8f * beat, tilt = 12f * beat,
        a1 = 145f + 25f * beat, e1 = -12f, a2 = -145f - 20f * beat, e2 = 12f,
        t1 = -24f * beat, k1 = 20f, t2 = 24f * beat, k2 = 20f, seed = 301)
    fig(66f, face = -1f, jump = 1.8f * bn(0.56f, 0.3f), lean = 7f * beat, tilt = -10f * beat,
        a1 = 120f - 18f * beat, e1 = 24f, a2 = -155f + 25f * beat, e2 = -10f,
        t1 = 22f * beat, k1 = 18f, t2 = -22f * beat, k2 = 18f, seed = 302)
    pen.ring(34f, F - 1f, 6f + 2f * abs(beat), 0.45f, INK_HOT, 0.5f)
    pen.ring(66f, F - 1f, 6f + 2f * abs(beat), 0.45f, INK_COOL, 0.5f)
    for (i in 0 until 4) note(22f + i * 18f, -7f - fr(u * 0.3f + i * 0.25f) * 12f, 0.9f, if (i % 2 == 0) INK_ACCENT else INK_HOT, 0.8f)
    if (u % 8f < 0.7f) burst(50f, -12f, 3f + u % 8f * 3f, INK_WARM, 0.8f - u % 8f, 8)
}

/** The EDM drop: the crowd jumps together as the centre dancer throws both hands up. */
internal fun Painter.epEdmDrop() {
    val u = t
    val drop = sm((u - 5f) / 1.2f) * (1f - sm((u - 13f) / 1.4f))
    for (i in 0 until 6) {
        val x = 8f + i * 16.8f
        val phase = u / 0.52f + i * 0.16f
        fig(x, jump = (0.7f + 4.2f * drop) * bn(0.52f, i * 0.11f), tilt = 8f * sin(TAU * phase),
            a1 = 150f + 18f * sin(TAU * phase), e1 = 8f, a2 = -150f - 18f * sin(TAU * phase), e2 = 8f,
            t1 = -12f, k1 = 18f, t2 = 12f, k2 = 18f, seed = 320 + i, s = 0.82f)
    }
    val centre = fig(50f, jump = 5f * drop * bn(0.46f), lean = 3f * sin(TAU * u),
        a1 = 165f, e1 = 6f, a2 = -165f, e2 = 6f, t1 = -10f, k1 = 18f, t2 = 10f, k2 = 18f, seed = 329, s = 1.18f)
    if (drop > 0.05f) {
        pen.ring(50f, centre.hy + 1f, 10f + 20f * drop, 0.8f, INK_HOT, drop * 0.65f)
        pen.ring(50f, centre.hy + 1f, 16f + 22f * drop, 0.5f, INK_COOL, drop * 0.45f)
        for (i in 0 until 12) {
            val a = TAU * i / 12f + u * 1.8f
            pen.line(50f + cos(a) * 8f, -14f + sin(a) * 4f, 50f + cos(a) * (12f + drop * 9f), -14f + sin(a) * (7f + drop * 5f), 0.65f, if (i % 2 == 0) INK_WARM else INK_HOT, drop)
        }
    }
    for (i in 0 until 3) twinkle(20f + i * 30f, -23f, 1.4f, i * 0.3f, INK_COOL)
}

/** A conga line winds across the stage, each dancer following the one ahead. */
internal fun Painter.epEdmConga() {
    val u = t
    val xs = floatArrayOf(12f, 31f, 50f, 69f, 88f)
    var previous: Joints? = null
    xs.forEachIndexed { i, base ->
        val ph = u / 0.72f - i * 0.12f
        val x = base + sin(TAU * u / 7f + i * 0.45f) * 4f
        val j = fig(x, jump = 1.5f * bn(0.72f, i * 0.17f), lean = 5f * sin(TAU * ph), tilt = 8f * sin(TAU * ph),
            a1 = if (i == 0) 135f else 92f, e1 = if (i == 0) 10f else 65f,
            a2 = -35f + 14f * sin(TAU * ph), e2 = 18f,
            t1 = 24f * sin(TAU * ph), k1 = 18f, t2 = -24f * sin(TAU * ph), k2 = 18f,
            seed = 340 + i, s = 0.88f)
        if (previous != null) pen.line(previous!!.bhx, previous!!.bhy, j.ahx, j.ahy, 0.55f, INK_ACCENT, 0.75f)
        previous = j
    }
    for (i in 0 until 5) note(10f + i * 19f, -22f - 2f * sin(TAU * u / 2f + i), 0.8f, INK_WARM, 0.75f)
}

// ================================================================================================= POP

/** A pop idol works the mic while two fans wave glow sticks below the stage. */
internal fun Painter.epPopIdol() {
    val u = t
    pen.line(18f, -8f, 82f, -8f, 0.8f, INK_ACCENT, 0.65f)
    pen.line(25f, -8f, 25f, F, 0.55f, INK_ACCENT, 0.5f); pen.line(75f, -8f, 75f, F, 0.55f, INK_ACCENT, 0.5f)
    val idol = fig(50f, jump = 1.4f * bn(0.64f), lean = 5f * sin(TAU * u / 2f), tilt = 7f * sin(TAU * u),
        a1 = 75f + 12f * sin(TAU * u), e1 = 10f, a2 = -145f + 15f * sin(TAU * u * 0.7f), e2 = 18f,
        t1 = -10f, k1 = 16f, t2 = 10f, k2 = 16f, sing = 0.7f + 0.3f * abs(sin(TAU * u * 2f)), seed = 351, s = 1.1f)
    mic(idol.ahx, idol.ahy, -8f, 1f)
    for (i in 0 until 2) {
        val x = if (i == 0) 16f else 84f
        val f = if (i == 0) 1f else -1f
        val fan = fig(x, jump = 1.2f * bn(0.5f, i * 0.35f), face = f, a1 = 155f, e1 = 5f, a2 = -150f, e2 = 8f,
            t1 = -12f, k1 = 16f, t2 = 12f, k2 = 16f, seed = 352 + i, s = 0.75f)
        pen.line(fan.ahx, fan.ahy, fan.ahx + f * 1.8f, fan.ahy - 5f, 1f, if (i == 0) INK_HOT else INK_COOL, 1f)
        pen.line(fan.ahx + f * 1.8f, fan.ahy - 5f, fan.ahx + f * 1.8f, fan.ahy - 7f, 1f, INK_WARM, 1f)
    }
    for (i in 0 until 5) { val p = fr(u * 0.4f + i / 5f); note(29f + i * 11f, -13f - p * 10f, 0.9f, INK_ACCENT, sin(PIF * p)) }
    burst(50f, -23f, 2.5f + 1.5f * bn(1.4f), INK_WARM, 0.75f, 8)
}

/** A dancer practises in front of a mirror; the reflection follows a fraction of a beat later. */
internal fun Painter.epPopMirror() {
    val u = t
    pen.line(51f, -25f, 51f, F, 1f, INK_COOL, 0.8f)
    pen.line(51f, -25f, 84f, -25f, 1f, INK_COOL, 0.8f); pen.line(84f, -25f, 84f, F, 1f, INK_COOL, 0.8f)
    pen.line(52f, -2f, 83f, -2f, 0.7f, INK_COOL, 0.5f)
    val phase = TAU * u / 1.1f
    fun pose(x: Float, ph: Float, ink: Int, alpha: Float, flip: Boolean) {
        val s = sin(ph)
        fig(x, face = if (flip) -1f else 1f, jump = 1.8f * bn(0.9f, ph / TAU), lean = 8f * s, tilt = 12f * s,
            a1 = 145f + 22f * s, e1 = 12f, a2 = -75f - 32f * s, e2 = 20f,
            t1 = -22f * s, k1 = 22f, t2 = 18f * s, k2 = 18f, ink = ink, a = alpha, seed = if (flip) 361 else 360, s = 0.9f)
    }
    pose(34f, phase, INK_BODY, 1f, false)
    pose(68f, phase - 0.65f, INK_COOL, 0.72f, true)
    for (i in 0 until 3) twinkle(58f + i * 9f, -20f - i, 1.1f, i * 0.3f, INK_COOL)
}

/** The final chorus: the idol bows, the audience raises phones and the stage flashes. */
internal fun Painter.epPopFlash() {
    val u = t
    val bow = sm((u - 15f) / 2f)
    val idol = fig(50f, jump = 1.1f * bn(0.7f) * (1f - bow), lean = 12f * bow, tilt = 8f * sin(TAU * u),
        a1 = lp(150f, 18f, bow), e1 = 10f, a2 = lp(-150f, -18f, bow), e2 = 10f,
        t1 = -12f, k1 = 14f, t2 = 12f, k2 = 14f, sing = 1f - bow, seed = 371, s = 1.05f)
    mic(idol.ahx, idol.ahy, -10f, 1f)
    for (i in 0 until 7) {
        val x = 5f + i * 15f
        val j = fig(x, face = if (i < 3) 1f else -1f, a1 = 158f, e1 = 5f, a2 = -150f, e2 = 8f,
            jump = 1.2f * bn(0.55f, i * 0.1f), t1 = -10f, k1 = 14f, t2 = 10f, k2 = 14f, seed = 372 + i, s = 0.58f)
        pen.ring(j.ahx, j.ahy - 2f, 1.5f, 0.5f, INK_COOL, 0.9f)
        if (i % 2 == 0) sparkle(j.ahx, j.ahy - 2f, 1.2f, INK_WARM, max(0f, sin(TAU * u / 0.9f + i)))
    }
    if (u % 3.5f < 0.5f) burst(50f, -20f, 4f + (u % 3.5f) * 3f, INK_HOT, 0.8f, 10)
}

// ================================================================================================= BHANGRA

/** A Lohri celebration with dhol players, dancing friends and a bonfire. */
internal fun Painter.epBhangraLohri() {
    val u = t
    flame(50f, F - 0.2f, 3.1f); flame(45f, F - 0.2f, 1.8f); flame(55f, F - 0.2f, 1.8f)
    pen.ring(50f, -4f, 13f + sin(u * 5f), 0.5f, INK_WARM, 0.2f)
    for (i in 0 until 5) {
        val x = 10f + i * 20f
        val ph = u / 0.58f + i * 0.18f
        val j = fig(x, jump = 2.7f * bn(0.58f, i * 0.17f), lean = 6f * sin(TAU * ph), tilt = 9f * sin(TAU * ph),
            a1 = 145f + 20f * sin(TAU * ph), e1 = 12f, a2 = -145f - 20f * sin(TAU * ph), e2 = 12f,
            t1 = -25f * sin(TAU * ph), k1 = 20f, t2 = 25f * sin(TAU * ph), k2 = 20f, seed = 381 + i, s = 0.8f)
        if (i == 2) {
            pen.oval(j.hx + 3f, j.hy - 1f, 3f, 1.9f, 0.8f, INK_ACCENT, 1f)
            pen.line(j.hx + 4f, j.hy - 1f, j.hx + 9f, j.hy - 5f, 0.9f, INK_BODY, 1f)
        }
    }
    for (i in 0 until 5) { val p = fr(u * 0.3f + i / 5f); pen.dot(20f + i * 14f, -10f - p * 15f, 0.5f, INK_WARM, 1f - p) }
}

/** A baraat procession: a groom rides a decorated horse while friends dance alongside. */
internal fun Painter.epBhangraBaraat() {
    val u = t
    val x = 48f + 4f * sin(TAU * u / 8f)
    val gait = sin(TAU * u / 0.7f)
    // horse body, neck, head and moving legs
    pen.oval(x, -7f + 0.5f * gait, 10f, 3.4f, 1f, INK_BODY, 1f)
    pen.line(x + 7f, -8f, x + 11f, -15f, 1.8f, INK_BODY, 1f)
    pen.ring(x + 13f, -16f, 2.2f, 1f, INK_BODY, 1f)
    pen.line(x + 14f, -18f, x + 16f, -19f, 0.7f, INK_BODY, 1f)
    pen.line(x + 12f, -18f, x + 11f, -20f, 0.7f, INK_BODY, 1f)
    for (i in 0 until 4) {
        val lx = x - 6f + (i % 2) * 9f
        val ph = gait + (i / 2) * PI.toFloat()
        pen.line(lx, -5f, lx + 2.3f * sin(ph), F - 1f, 1.2f, INK_BODY, 1f)
        pen.line(lx + 2.3f * sin(ph), F - 1f, lx + 2f * sin(ph) + 1f, F, 1.1f, INK_BODY, 1f)
    }
    pen.line(x - 9f, -7f, x - 14f, -4f + 2f * sin(TAU * u), 0.8f, INK_BODY, 1f)
    val groom = fig(x, face = 1f, jump = 0.8f * bn(0.7f), a1 = 70f, e1 = 20f, a2 = -135f, e2 = 12f, t1 = -8f, t2 = 8f, seed = 392, s = 0.8f)
    pen.line(groom.cx - 2.8f, groom.cy - 2f, groom.cx + 2.8f, groom.cy - 2f, 1.3f, INK_WARM, 1f)
    for (i in 0 until 4) {
        val dx = 8f + i * 27f
        fig(dx, jump = 1.8f * bn(0.55f, i * 0.2f), face = if (i % 2 == 0) 1f else -1f,
            a1 = 145f, e1 = 10f, a2 = -145f, e2 = 10f, t1 = -18f, k1 = 16f, t2 = 18f, k2 = 16f, seed = 393 + i, s = 0.78f)
    }
    for (i in 0 until 3) note(20f + i * 30f, -22f - sin(u + i) * 2f, 1f, INK_ACCENT, 0.8f)
}

/** Two friends steer bright kites through the sky; the strings bounce as the wind changes. */
internal fun Painter.epBhangraKites() {
    val u = t
    val k1x = 27f + 10f * sin(TAU * u / 11f); val k1y = -21f + 3f * sin(TAU * u / 5f)
    val k2x = 73f + 9f * sin(TAU * u / 9f + 1f); val k2y = -17f + 4f * cos(TAU * u / 4f)
    kite(k1x, k1y, 0.18f * sin(TAU * u / 3f), 1.25f, INK_HOT, 1f)
    kite(k2x, k2y, -0.2f * sin(TAU * u / 3.5f), 1.15f, INK_COOL, 1f)
    val a = fig(18f, a1 = 125f, e1 = 15f, a2 = 12f, e2 = 20f, t1 = -10f, t2 = 10f, seed = 401)
    val b = fig(82f, face = -1f, a1 = 130f, e1 = 18f, a2 = -10f, e2 = 18f, t1 = -10f, t2 = 10f, seed = 402)
    pen.line(a.ahx, a.ahy, k1x, k1y + 4f, 0.35f, INK_HOT, 0.75f)
    pen.line(b.ahx, b.ahy, k2x, k2y + 4f, 0.35f, INK_COOL, 0.75f)
    for (i in 0 until 5) twinkle(15f + i * 18f, -5f - (i % 2) * 6f, 1.1f, i * 0.19f, INK_WARM)
}

// ================================================================================================= SUFI

/** Quiet lanterns rise above two seated listeners beneath a crescent moon. */
internal fun Painter.epSufiLanterns() {
    val u = t
    crescent(83f, -21f, 4f, INK_WARM, 0.9f)
    val a = sit(36f, face = 1f, tilt = 3f * sin(TAU * u / 3f), a1 = 50f, e1 = 20f, a2 = 105f, e2 = 18f, seed = 421)
    val b = sit(64f, face = -1f, tilt = -3f * sin(TAU * u / 3f), a1 = 60f, e1 = 20f, a2 = 110f, e2 = 18f, seed = 422)
    for (i in 0 until 5) {
        val p = fr(u * 0.07f + i * 0.19f)
        val x = 18f + i * 15f + 2f * sin(TAU * p + i)
        val y = lp(-4f, -27f, p)
        pen.line(x, y + 2f, x, y + 4f, 0.45f, INK_WARM, sin(PIF * p))
        pen.oval(x, y, 1.2f, 1.7f, 0.6f, INK_WARM, sin(PIF * p))
        pen.dot(x, y + 0.2f, 0.4f, INK_HOT, sin(PIF * p))
    }
    for (i in 0 until 3) twinkle(30f + i * 20f, -12f - i * 3f, 1.2f, i * 0.3f, INK_WARM)
    if (a.cx + b.cx < 0f) sparkle(50f, -18f, 1f)
}

/** A qawwali circle claps in rhythm while the lead singer lifts a hand beside the tabla. */
internal fun Painter.epSufiQawwali() {
    val u = t
    val lead = sit(50f, lean = 5f, tilt = 8f * sin(TAU * u / 1.3f), a1 = 145f + 16f * sin(TAU * u / 0.7f), e1 = 18f,
        a2 = 70f + 20f * sin(TAU * u / 0.7f + 0.5f), e2 = 20f, sing = 0.8f, seed = 431, s = 1.05f)
    mic(lead.ahx, lead.ahy, -12f, 1f)
    for (i in 0 until 4) {
        val x = 12f + i * 25f
        val clap = sin(TAU * (u / 0.62f + i * 0.12f))
        sit(x, face = if (i < 2) 1f else -1f, tilt = 5f * clap, a1 = 74f + 24f * clap, e1 = 28f,
            a2 = 72f - 24f * clap, e2 = 28f, sing = 0.5f + 0.5f * abs(clap), seed = 432 + i, s = 0.72f)
    }
    pen.oval(68f, F - 1.7f, 4.3f, 1.7f, 0.8f, INK_WARM, 0.9f)
    pen.line(64f, F - 1.7f, 72f, F - 1.7f, 0.55f, INK_BODY, 0.8f)
    for (i in 0 until 3) note(26f + i * 24f, -20f - 2f * sin(TAU * u / 2f + i), 0.9f, INK_ACCENT, 0.8f)
}

/** The gathering dissolves into a calm dawn, with birds crossing a simple skyline. */
internal fun Painter.epSufiDawn() {
    val u = t
    val rise = sm(u / 20f)
    pen.ring(78f, lp(-4f, -19f, rise), 5f, 0.7f, INK_WARM, 0.9f)
    pen.line(0f, -3f, 18f, -3f, 0.6f, INK_BODY, 0.5f); pen.line(18f, -3f, 25f, -10f, 0.6f, INK_BODY, 0.5f)
    pen.line(25f, -10f, 42f, -10f, 0.6f, INK_BODY, 0.5f); pen.line(42f, -10f, 49f, -3f, 0.6f, INK_BODY, 0.5f)
    for (i in 0 until 3) {
        val x = 15f + i * 25f
        val h = if (i == 1) 12f else 8f
        pen.line(x, F, x, -h, 0.7f, INK_BODY, 0.75f); pen.line(x - 3f, -h, x + 3f, -h, 0.7f, INK_BODY, 0.75f)
        arc(x, -h, 3f, 2f, 180f, 360f, 0.6f, INK_BODY, 0.7f, 8)
    }
    sit(53f, tilt = 3f * sin(TAU * u / 4f), a1 = 75f, e1 = 20f, a2 = 78f, e2 = 20f, seed = 441, s = 0.9f)
    bird(lp(-8f, 108f, fr(u / 12f)), -20f, u * 8f, 0.7f, 0.75f)
    bird(lp(-20f, 96f, fr(u / 14f + 0.4f)), -17f, u * 8f + 1f, 0.55f, 0.55f)
    for (i in 0 until 4) twinkle(10f + i * 20f, -23f, 1f, i * 0.27f, INK_WARM)
}

// ================================================================================================= CLASSICAL

/** A pianist performs beneath a quiet spotlight; the keyboard moves under the player's hands. */
internal fun Painter.epClassicalPiano() {
    val u = t
    pen.line(20f, -24f, 50f, -24f, 0.7f, INK_WARM, 0.3f); pen.line(20f, -24f, 36f, F, 0.7f, INK_WARM, 0.22f)
    val p = sit(42f, lean = -4f, tilt = 4f * sin(TAU * u / 2f), a1 = 80f + 18f * sin(TAU * u * 1.3f), e1 = 12f,
        a2 = 80f + 18f * sin(TAU * u * 1.6f + 0.4f), e2 = 12f, seed = 451)
    pen.line(36f, -3f, 76f, -3f, 1.3f, INK_BODY, 1f); pen.line(38f, -3f, 38f, -8f, 1f, INK_BODY, 1f)
    pen.line(74f, -3f, 74f, -8f, 1f, INK_BODY, 1f); pen.line(38f, -8f, 74f, -8f, 1f, INK_BODY, 1f)
    for (i in 0 until 12) pen.line(40f + i * 2.7f, -7.8f, 40f + i * 2.7f, -4f, 0.35f, if (i % 3 == 0) INK_ACCENT else INK_BODY, 0.85f)
    for (i in 0 until 4) { val q = fr(u * 0.17f + i * 0.25f); note(18f + i * 18f, -12f - q * 12f, 1.1f, INK_ACCENT, sin(PIF * q)) }
    sparkle(p.cx + 5f, p.cy - 4f, 1.2f, INK_WARM, 0.8f)
}

/** A ballerina turns through an arabesque and a pirouette under a soft stage light. */
internal fun Painter.epClassicalBallet() {
    val u = t
    val turn = sin(TAU * u / 5f)
    val lift = sm((u - 4f) / 2f) * (1f - sm((u - 17f) / 2f))
    val d = fig(50f, lean = 8f * turn, tilt = 12f * turn, jump = 1f + 1.8f * lift,
        a1 = 130f + 24f * turn, e1 = -10f, a2 = -125f - 22f * turn, e2 = 10f,
        t1 = -8f - 72f * lift, k1 = 72f * lift, t2 = 10f + 20f * turn, k2 = 12f,
        seed = 461, s = 1.05f)
    pen.oval(50f, F - 0.5f, 6f + 1.5f * lift, 1.1f, 0.5f, INK_ACCENT, 0.65f)
    for (i in 0 until 8) {
        val a = TAU * i / 8f + u * 0.35f
        pen.line(d.hx + cos(a) * 4f, d.hy + 2f, d.hx + cos(a) * (7f + 2f * lift), d.hy + 2f + sin(a) * 3f, 0.45f, INK_HOT, 0.55f)
    }
    for (i in 0 until 3) twinkle(30f + i * 20f, -22f, 1.5f, i * 0.3f, INK_WARM)
}

/** A street musician plays while a passerby pauses and leaves a coin in the open case. */
internal fun Painter.epClassicalBusker() {
    val u = t
    val m = fig(37f, lean = 7f, tilt = 5f * sin(TAU * u / 2f), a1 = 70f, e1 = 35f, a2 = 40f + 16f * sin(TAU * u), e2 = 55f,
        t1 = -12f, k1 = 10f, t2 = 12f, k2 = 10f, sing = 0.5f, seed = 471)
    pen.oval(m.hx + 3f, m.hy - 1f, 3.2f, 2.1f, 0.9f, INK_WARM, 1f)
    pen.line(m.hx + 4.5f, m.hy - 1.5f, m.hx + 11f, m.hy - 6f, 0.7f, INK_BODY, 1f)
    pen.line(29f, F - 0.4f, 46f, F - 0.4f, 0.7f, INK_ACCENT, 0.9f)
    pen.oval(37f, F - 0.5f, 8f, 1f, 0.6f, INK_BODY, 0.8f)
    val arrive = sm((u - 5f) / 3f)
    val p = walker(lp(88f, 63f, arrive), -1f, u / 1.1f)
    val drop = sm((u - 10f) / 1.2f) * (1f - sm((u - 12f) / 1.2f))
    pen.line(p.ahx, p.ahy, 53f, F - 1f - 2f * drop, 0.55f, INK_BODY, 0.8f)
    pen.dot(53f, F - 0.8f - 2f * drop, 0.65f, INK_WARM, drop)
    for (i in 0 until 3) note(20f + i * 16f, -15f - i * 2f, 0.9f, INK_ACCENT, 0.75f)
}

// ================================================================================================= JAZZ

/** A small jazz quartet trades solos while a spotlight moves from one player to the next. */
internal fun Painter.epJazzJam() {
    val u = t
    for (i in 0 until 4) {
        val x = 14f + i * 24f
        val focus = max(0f, 1f - abs(fr(u / 8f) * 4f - i - 0.5f))
        pen.line(x, -25f, x - 7f, F, 0.5f, INK_WARM, 0.12f + focus * 0.2f)
        pen.line(x, -25f, x + 7f, F, 0.5f, INK_WARM, 0.12f + focus * 0.2f)
        val j = if (i == 1) sit(x, tilt = 8f * sin(TAU * u / 1.3f), a1 = 80f, e1 = 20f, a2 = 100f, e2 = 25f, seed = 481 + i)
                else fig(x, jump = 0.5f * bn(0.8f, i * 0.2f), tilt = 8f * sin(TAU * (u / 1.2f + i * 0.15f)),
                    a1 = 100f + 20f * sin(TAU * u / 1.3f), e1 = 25f, a2 = 60f, e2 = 35f, seed = 481 + i, s = 0.86f)
        pen.oval(j.hx + (if (i % 2 == 0) 2.5f else -2.5f), j.hy - 1f, 2.3f, 1.5f, 0.8f, INK_ACCENT, 1f)
        pen.line(j.hx, j.hy, j.hx + 5f, j.hy - 5f, 0.6f, INK_BODY, 0.9f)
        if (focus > 0.2f) sparkle(x, -20f, 1.4f, INK_WARM, focus)
    }
    for (i in 0 until 4) note(18f + i * 21f, -6f - 2f * sin(TAU * u / 2f + i), 0.8f, INK_COOL, 0.75f)
}

/** A late-night jazz bar: the pianist plays, a patron sways and a lamp glows over the counter. */
internal fun Painter.epJazzBar() {
    val u = t
    lamp(82f, 20f, 0.75f + 0.25f * sin(TAU * u / 2f), 0.9f)
    pen.line(61f, -7f, 96f, -7f, 1.3f, INK_WARM, 0.9f); pen.line(61f, -7f, 61f, F, 0.8f, INK_BODY, 0.8f)
    val p = sit(34f, tilt = 7f * sin(TAU * u / 1.6f), a1 = 80f + 20f * sin(TAU * u), e1 = 20f, a2 = 70f, e2 = 30f, seed = 491)
    pen.line(28f, F - 2f, 54f, F - 2f, 0.8f, INK_BODY, 0.8f)
    pen.line(42f, F - 2f, 42f, F - 8f, 0.6f, INK_BODY, 0.8f)
    val glass = sin(TAU * u / 2f)
    pen.oval(78f, -8.5f, 2.2f, 1.2f, 0.5f, INK_HOT, 0.7f)
    pen.line(78f, -8.5f, 78f, -11f, 0.5f, INK_BODY, 0.7f)
    pen.ring(78f, -11f, 0.6f + 0.2f * glass, 0.4f, INK_WARM, 0.8f)
    fig(91f, face = -1f, tilt = 8f * sin(TAU * u / 1.8f), a1 = 140f, e1 = 10f, a2 = -35f, e2 = 20f,
        t1 = -12f, t2 = 12f, seed = 492, s = 0.78f)
    for (i in 0 until 3) twinkle(20f + i * 15f, -21f, 1.2f, i * 0.32f)
    if (p.cx < 0f) sparkle(60f, -18f, 1f)
}

/** A trumpeter plays on a rooftop with the moon above a row of lit windows. */
internal fun Painter.epJazzRooftop() {
    val u = t
    crescent(78f, -20f, 4f, INK_WARM, 0.9f)
    pen.line(0f, F - 2f, 100f, F - 2f, 0.8f, INK_BODY, 0.65f)
    for (i in 0 until 6) {
        val x = 7f + i * 16f
        pen.line(x - 4f, -2f, x - 4f, -8f, 0.5f, INK_BODY, 0.55f)
        pen.line(x - 4f, -8f, x + 4f, -8f, 0.5f, INK_BODY, 0.55f)
        pen.line(x + 4f, -8f, x + 4f, -2f, 0.5f, INK_BODY, 0.55f)
        if (i % 2 == 0) pen.ring(x, -5f, 0.8f, 0.35f, INK_WARM, 0.7f)
    }
    val tr = fig(48f, tilt = 8f * sin(TAU * u / 1.5f), lean = 4f, a1 = 84f, e1 = 22f, a2 = 60f, e2 = 30f,
        t1 = -8f, t2 = 8f, sing = 0.35f, seed = 501)
    pen.line(tr.ahx, tr.ahy, tr.ahx + 9f, tr.ahy - 2f, 1f, INK_WARM, 1f)
    pen.oval(tr.ahx + 9.5f, tr.ahy - 2.1f, 1.2f, 1.2f, 0.5f, INK_WARM, 1f)
    for (i in 0 until 3) note(25f + i * 17f, -17f - 3f * sin(TAU * u / 3f + i), 1f, INK_ACCENT, 0.8f)
}

// ================================================================================================= COUNTRY

/** A country road rolls by while a driver nods along to the music. */
internal fun Painter.epCountryRoad() {
    val u = t
    val x = 18f + fr(u / 18f) * 70f
    pen.line(0f, F - 2f, 100f, F - 2f, 0.8f, INK_BODY, 0.45f)
    // truck body and cab
    pen.line(x - 15f, -8f, x + 12f, -8f, 1.1f, INK_BODY, 1f); pen.line(x - 15f, -8f, x - 15f, -2f, 1.1f, INK_BODY, 1f)
    pen.line(x + 12f, -8f, x + 12f, -2f, 1.1f, INK_BODY, 1f); pen.line(x - 15f, -2f, x + 12f, -2f, 1.1f, INK_BODY, 1f)
    pen.line(x + 4f, -8f, x + 8f, -14f, 1.1f, INK_BODY, 1f); pen.line(x + 8f, -14f, x + 15f, -14f, 1.1f, INK_BODY, 1f)
    pen.line(x + 15f, -14f, x + 18f, -8f, 1.1f, INK_BODY, 1f)
    pen.ring(x - 9f, -1.5f, 2.1f, 0.8f, INK_BODY, 1f); pen.ring(x + 10f, -1.5f, 2.1f, 0.8f, INK_BODY, 1f)
    for (i in 0 until 4) {
        val hx = fr(u / 16f + i * 0.25f) * 110f - 5f
        pen.line(hx, -2f, hx + 4f, -2f, 0.55f, INK_GREEN, 0.5f)
    }
    pen.ring(75f, -22f, 4f, 0.5f, INK_WARM, 0.5f)
}

/** A barn dance: a fiddler starts the tune and a couple spins in a simple two-step. */
internal fun Painter.epCountryBarn() {
    val u = t
    pen.line(12f, -2f, 12f, -18f, 0.7f, INK_WARM, 0.65f); pen.line(88f, -2f, 88f, -18f, 0.7f, INK_WARM, 0.65f)
    pen.line(12f, -18f, 50f, -26f, 0.7f, INK_WARM, 0.65f); pen.line(50f, -26f, 88f, -18f, 0.7f, INK_WARM, 0.65f)
    val spin = sin(TAU * u / 2.8f)
    val a = fig(42f, face = 1f, lean = 8f * spin, tilt = 10f * spin, jump = 1.3f * bn(0.65f),
        a1 = 105f, e1 = 30f, a2 = -75f, e2 = 30f, t1 = -22f * spin, k1 = 18f, t2 = 22f * spin, k2 = 18f, seed = 521)
    val b = fig(58f, face = -1f, lean = -8f * spin, tilt = -10f * spin, jump = 1.3f * bn(0.65f, 0.25f),
        a1 = 105f, e1 = 30f, a2 = -75f, e2 = 30f, t1 = 22f * spin, k1 = 18f, t2 = -22f * spin, k2 = 18f, seed = 522)
    pen.line(a.ahx, a.ahy, b.ahx, b.ahy, 0.65f, INK_ACCENT, 0.8f)
    val f = fig(15f, tilt = 5f * sin(TAU * u), a1 = 135f, e1 = 20f, a2 = -20f, e2 = 20f, seed = 523, s = 0.8f)
    pen.line(f.ahx, f.ahy, f.ahx + 7f, f.ahy - 4f, 0.8f, INK_BODY, 1f)
    for (i in 0 until 4) pen.line(20f + i * 4f, -4f, 22f + i * 4f, -7f, 0.4f, INK_WARM, 0.6f)
}

/** A quiet porch swing rocks; a dog naps nearby while fireflies drift through the evening. */
internal fun Painter.epCountryPorch() {
    val u = t
    pen.line(20f, -25f, 80f, -25f, 1f, INK_BODY, 0.8f); pen.line(26f, -25f, 26f, -6f, 0.7f, INK_BODY, 0.8f); pen.line(74f, -25f, 74f, -6f, 0.7f, INK_BODY, 0.8f)
    val swing = sin(TAU * u / 3.4f) * 2f
    pen.line(34f, -25f, 34f + swing, -12f, 0.5f, INK_BODY, 0.8f); pen.line(64f, -25f, 64f + swing, -12f, 0.5f, INK_BODY, 0.8f)
    pen.line(32f + swing, -12f, 66f + swing, -12f, 1f, INK_WARM, 0.9f)
    sit(50f + swing, face = 1f, lean = -4f, tilt = 5f * sin(TAU * u / 2.8f), a1 = 55f, e1 = 22f, a2 = 48f, e2 = 20f, seed = 531, s = 0.85f)
    dog(84f, -1f, u * 0.05f, sitting = 0.92f, wag = 0.2f + 0.7f * abs(sin(TAU * u / 2f)), a = 0.9f)
    for (i in 0 until 7) {
        val p = fr(u * 0.12f + i * 0.14f)
        pen.dot(8f + hash01(i, 532) * 84f, -4f - hash01(i, 533) * 18f + sin(TAU * p) * 2f, 0.45f, INK_WARM, max(0f, sin(PIF * p)))
    }
}

// ================================================================================================= LATIN

/** A tango pair walks, dips and turns together under a single spotlight. */
internal fun Painter.epLatinTango() {
    val u = t
    val dip = sm((u - 8f) / 1.5f) * (1f - sm((u - 12f) / 2f))
    val turn = sin(TAU * u / 4f)
    val a = fig(43f, face = 1f, lean = 12f * turn, tilt = -18f * dip, a1 = 120f, e1 = 15f, a2 = 35f, e2 = 35f,
        t1 = -12f + 15f * turn, k1 = 15f, t2 = 12f, k2 = 12f, seed = 541)
    val b = fig(59f, face = -1f, lean = -24f * dip, tilt = 22f * dip + 10f * turn, a1 = 130f, e1 = 10f, a2 = 80f, e2 = -20f,
        t1 = 88f * dip - 10f, k1 = -75f * dip, t2 = 12f, k2 = 12f, seed = 542)
    pen.line(a.ahx, a.ahy, b.ahx, b.ahy, 0.8f, INK_HOT, 0.9f)
    pen.line(50f, -25f, 40f, F, 0.6f, INK_WARM, 0.22f); pen.line(50f, -25f, 60f, F, 0.6f, INK_WARM, 0.22f)
    for (i in 0 until 3) twinkle(30f + i * 20f, -20f, 1.3f, i * 0.27f, INK_WARM)
}

/** A flamenco dancer stamps and turns, with the skirt flaring out around each spin. */
internal fun Painter.epLatinFlamenco() {
    val u = t
    val spin = sin(TAU * u / 2.2f)
    val stamp = abs(sin(TAU * u / 0.72f))
    val d = fig(50f, jump = 0.5f * stamp, lean = 5f * spin, tilt = 9f * spin,
        a1 = 150f + 18f * spin, e1 = 5f, a2 = -70f - 25f * spin, e2 = 18f,
        t1 = -28f * spin, k1 = 26f, t2 = 10f, k2 = 10f, seed = 551, s = 1.05f)
    arc(d.hx, d.hy + 2f, 6f + 3f * abs(spin), 3.8f + abs(spin), 0f, 360f, 0.6f, INK_HOT, 0.75f, 16)
    pen.ring(50f, F - 0.4f, 7f + stamp * 3f, 0.6f, INK_WARM, 0.35f)
    for (i in 0 until 4) note(18f + i * 20f, -17f - i % 2 * 3f, 0.85f, INK_ACCENT, 0.75f)
}

/** A samba street party: two dancers move around a hand drum as streamers sway overhead. */
internal fun Painter.epLatinSamba() {
    val u = t
    pen.line(8f, -24f, 92f, -24f, 0.5f, INK_HOT, 0.6f)
    for (i in 0 until 5) {
        val x = 12f + i * 19f
        pen.line(x, -24f, x + 5f * sin(TAU * u / 3f + i), -18f, 0.6f, pal(i), 0.7f)
    }
    val beat = sin(TAU * u / 0.58f)
    fig(32f, jump = 2.4f * bn(0.58f), tilt = 12f * beat, a1 = 155f, e1 = -10f, a2 = -125f - 25f * beat, e2 = 10f,
        t1 = -25f * beat, k1 = 18f, t2 = 25f * beat, k2 = 18f, seed = 561)
    fig(68f, face = -1f, jump = 2f * bn(0.58f, 0.2f), tilt = -10f * beat, a1 = 145f, e1 = 10f, a2 = -145f, e2 = 10f,
        t1 = 20f * beat, k1 = 18f, t2 = -20f * beat, k2 = 18f, seed = 562)
    pen.oval(50f, F - 2f, 5f, 2.2f, 0.8f, INK_WARM, 1f); pen.line(45f, F - 2f, 55f, F - 2f, 0.5f, INK_BODY, 0.8f)
    for (i in 0 until 4) burst(18f + i * 21f, -20f, 1.5f + 1.5f * bn(1.2f, i * 0.2f), pal(i), 0.6f, 6)
}

// ================================================================================================= REGGAE

/** A listener relaxes in a palm-tree hammock while coconuts and leaves sway in the breeze. */
internal fun Painter.epReggaeHammock() {
    val u = t
    for (x in intArrayOf(12, 88)) {
        pen.line(x.toFloat(), F, x.toFloat(), -23f, 1.2f, INK_GREEN, 0.9f)
        for (i in 0 until 4) pen.line(x.toFloat(), -23f + i * 2f, x + if (x < 50) 5f else -5f, -26f + i * 2f, 0.65f, INK_GREEN, 0.85f)
    }
    val sway = sin(TAU * u / 4f) * 1.5f
    pen.line(12f, -17f, 50f + sway, -9f + abs(sway), 0.7f, INK_WARM, 0.8f)
    pen.line(50f + sway, -9f + abs(sway), 88f, -17f, 0.7f, INK_WARM, 0.8f)
    arc(50f + sway, -10f + abs(sway), 18f, 4f, 0f, 180f, 0.6f, INK_BODY, 0.85f, 14)
    val sleeper = sit(50f + sway, lean = -8f, tilt = 8f * sin(TAU * u / 4f), a1 = 40f, e1 = 20f, a2 = 20f, e2 = 20f, seed = 581, s = 0.78f)
    zzz(sleeper.cx + 5f, sleeper.cy - 3f, 0.75f)
    if (u % 10f < 1.5f) {
        val p = sm((u % 10f) / 1.5f)
        pen.dot(23f, lp(-20f, -7f, p), 1.1f, INK_WARM, 1f)
        pen.line(23f, lp(-20f, -7f, p), 23f + p * 4f, lp(-20f, -7f, p) + 2f, 0.7f, INK_GREEN, 1f)
    }
}

/** A fisherman waits on a wooden pier; the float bobs and a fish briefly breaks the water. */
internal fun Painter.epReggaeFishing() {
    val u = t
    pen.line(0f, -3f, 100f, -3f, 0.7f, INK_COOL, 0.6f)
    pen.line(8f, -5f, 92f, -5f, 1.2f, INK_WARM, 0.9f)
    for (x in intArrayOf(18, 42, 68, 88)) pen.line(x.toFloat(), -5f, x.toFloat(), F, 0.7f, INK_BODY, 0.8f)
    val p = fig(38f, tilt = 3f * sin(TAU * u / 2f), a1 = 130f, e1 = 10f, a2 = 40f, e2 = 35f, t1 = -8f, t2 = 8f, seed = 591)
    pen.line(p.ahx, p.ahy, 66f, -17f, 0.65f, INK_BODY, 1f)
    val bob = -4f + 1.3f * sin(TAU * u / 1.7f)
    pen.line(66f, -17f, 69f, bob, 0.35f, INK_COOL, 0.8f)
    pen.line(69f, bob, 69f, bob + 1.6f, 0.6f, INK_HOT, 0.9f)
    val jump = max(0f, sin(TAU * u / 9f))
    if (jump > 0.88f) {
        val q = (jump - 0.88f) / 0.12f
        pen.oval(76f, -3f + 5f * q, 2.3f, 0.8f, 0.7f, INK_COOL, q)
        pen.line(73f, -3f + 5f * q, 70f, -1f + 5f * q, 0.6f, INK_COOL, q)
    }
    arc(69f, -2.5f, 5f + 2f * jump, 1.2f, 180f, 360f, 0.4f, INK_COOL, 0.7f, 10)
}

/** A surfer rides a little wave while two beachgoers wave from the sand. */
internal fun Painter.epReggaeSurf() {
    val u = t
    val wave = sin(TAU * u / 3.5f)
    for (i in 0 until 3) {
        val x = 12f + i * 37f
        arc(x, -4f + wave * 1.4f, 13f, 3f, 180f, 360f, 0.75f, INK_COOL, 0.65f, 12)
    }
    val sx = 48f + 26f * sin(TAU * u / 7f)
    fig(sx, jump = 2f + 1.8f * abs(wave), lean = 12f * wave, tilt = -8f * wave,
        a1 = 145f, e1 = 12f, a2 = -65f, e2 = 25f, t1 = -20f * wave, k1 = 15f, t2 = 12f, k2 = 12f, seed = 601)
    pen.line(sx - 10f, -4f + wave, sx + 10f, -4f + wave, 1.1f, INK_WARM, 1f)
    pen.ring(sx + 10f, -4f + wave, 0.5f, 0.4f, INK_BODY, 1f)
    for (x in intArrayOf(12, 88)) fig(x.toFloat(), face = if (x < 50) 1f else -1f, a1 = 150f, e1 = 12f, a2 = -25f, e2 = 15f,
        jump = 0.6f * bn(0.7f), t1 = -8f, t2 = 8f, seed = 602 + x, s = 0.72f)
    for (i in 0 until 5) pen.dot(sx - 10f + i * 5f, -1f + 0.7f * sin(u + i), 0.35f, INK_COOL, 0.75f)
}

// ================================================================================================= CHILL

/** A late-night study desk: a student writes, the lamp breathes and pages turn. */
internal fun Painter.epChillStudy() {
    val u = t
    pen.line(12f, -12f, 88f, -12f, 1.1f, INK_WARM, 0.85f); pen.line(18f, -12f, 18f, F, 0.7f, INK_BODY, 0.75f)
    pen.line(82f, -12f, 82f, F, 0.7f, INK_BODY, 0.75f)
    lamp(72f, 22f, 0.7f + 0.3f * sin(TAU * u / 3f), 0.8f)
    val page = abs(sin(TAU * u / 6f))
    pen.line(34f, -12f, 49f, -16f - page * 1.5f, 0.6f, INK_BODY, 0.8f); pen.line(49f, -16f - page * 1.5f, 61f, -12f, 0.6f, INK_BODY, 0.8f)
    val student = sit(40f, lean = 8f, tilt = 4f * sin(TAU * u / 2f), a1 = 70f + 8f * sin(TAU * u * 1.4f), e1 = 25f,
        a2 = 65f, e2 = 28f, seed = 611, s = 0.82f)
    pen.line(student.ahx, student.ahy, 51f, -15f - page, 0.4f, INK_ACCENT, 0.8f)
    pen.line(5f, -23f, 95f, -23f, 0.5f, INK_COOL, 0.25f)
    for (i in 0 until 3) zzz(26f + i * 4f, -20f, 0.5f)
}

/** A sleeper curls beneath a blanket as stars drift past the window. */
internal fun Painter.epChillBed() {
    val u = t
    pen.line(14f, -2f, 86f, -2f, 1f, INK_BODY, 0.8f); pen.line(18f, -2f, 18f, F, 0.7f, INK_BODY, 0.8f)
    pen.line(82f, -2f, 82f, F, 0.7f, INK_BODY, 0.8f)
    pen.line(12f, -24f, 42f, -24f, 0.7f, INK_COOL, 0.65f); pen.line(12f, -24f, 12f, -12f, 0.7f, INK_COOL, 0.65f); pen.line(42f, -24f, 42f, -12f, 0.7f, INK_COOL, 0.65f)
    crescent(29f, -18f, 3f, INK_WARM, 0.85f)
    val sl = sit(55f, face = 1f, lean = -18f, tilt = -12f + 2f * sin(TAU * u / 4f), a1 = 30f, e1 = 18f, a2 = 24f, e2 = 18f, seed = 621, s = 0.8f)
    arc(55f, -4f, 18f, 4.5f, 180f, 360f, 1f, INK_COOL, 0.8f, 14)
    pen.line(38f, -4f, 72f, -4f, 0.7f, INK_COOL, 0.7f)
    zzz(sl.cx + 7f, sl.cy - 3f, 0.9f)
    for (i in 0 until 5) twinkle(50f + i * 9f, -22f + sin(TAU * u / 6f + i) * 1.5f, 1f, i * 0.25f, INK_WARM)
}

/** A passenger watches rain slide down a train window as the countryside glides by. */
internal fun Painter.epChillTrain() {
    val u = t
    pen.line(10f, -25f, 90f, -25f, 0.9f, INK_COOL, 0.8f); pen.line(10f, -25f, 10f, -2f, 0.9f, INK_COOL, 0.8f)
    pen.line(90f, -25f, 90f, -2f, 0.9f, INK_COOL, 0.8f); pen.line(10f, -2f, 90f, -2f, 0.9f, INK_COOL, 0.8f)
    for (i in 0 until 4) {
        val x = fr(u / 10f + i * 0.25f) * 100f
        pen.line(x, -3f, x - 7f, -7f, 0.6f, INK_GREEN, 0.45f); pen.line(x - 7f, -7f, x - 13f, -3f, 0.6f, INK_GREEN, 0.45f)
    }
    sit(48f, face = 1f, tilt = 6f * sin(TAU * u / 3f), a1 = 60f, e1 = 22f, a2 = 35f, e2 = 18f, seed = 631, s = 0.88f)
    pen.line(67f, -3f, 67f, -14f, 0.5f, INK_COOL, 0.6f)
    for (i in 0 until 7) {
        val q = fr(u * 0.13f + i * 0.14f)
        val x = 15f + (i * 13f)
        pen.line(x, -5f - q * 17f, x - 0.8f, -7f - q * 17f, 0.35f, INK_COOL, 0.45f)
    }
}

// ================================================================================================= SAD

/** A lone listener stands in falling leaves while a folded paper plane drifts away. */
internal fun Painter.epSadLeaves() {
    val u = t
    fig(50f, lean = -4f, tilt = 8f * sin(TAU * u / 3f), a1 = 40f, e1 = 20f, a2 = -25f, e2 = 28f,
        t1 = -6f, t2 = 6f, seed = 641)
    for (i in 0 until 12) {
        val p = fr(u * 0.055f + i / 12f)
        val x = (i * 29f + sin(TAU * p * 2f + i) * 8f) % 104f - 2f
        val y = lp(-27f, F, p)
        pen.line(x - 0.8f, y, x + 0.8f, y - 1.1f, 0.7f, if (i % 2 == 0) INK_WARM else INK_HOT, sin(PIF * p))
    }
    val plane = fr(u / 9f)
    val px = lp(8f, 94f, plane); val py = -19f + 5f * sin(plane * PI.toFloat())
    pen.line(px - 3f, py, px + 3f, py - 0.4f, 0.5f, INK_BODY, 0.7f)
    pen.line(px - 3f, py, px, py - 2f, 0.5f, INK_BODY, 0.7f); pen.line(px, py - 2f, px + 3f, py - 0.4f, 0.5f, INK_BODY, 0.7f)
    for (i in 0 until 3) twinkle(18f + i * 30f, -5f, 0.9f, i * 0.32f, INK_COOL)
}

/** A sad dog waits in the rain, then notices its person and trots forward. */
internal fun Painter.epSadDog() {
    val u = t
    rainFx(18, 0.55f, speed = 0.8f)
    val meet = sm((u - 12f) / 3f)
    fig(lp(78f, 57f, meet), face = -1f, lean = -8f * meet, tilt = 4f * sin(TAU * u / 2f),
        a1 = lp(20f, 85f, meet), e1 = 22f, a2 = lp(-20f, 55f, meet), e2 = 30f, t1 = -8f, t2 = 8f, seed = 651)
    val dogX = lp(18f, 43f, sm((u - 8f) / 8f))
    dog(dogX, 1f, u * 1.1f, sitting = 1f - meet, wag = meet, a = 1f)
    if (u in 14f..18f) heartsRise(49f, 12f, -11f, -22f, 3, 0.45f, 0.9f, INK_HOT)
}

/** Two strangers share a bus stop in the rain; when the bus arrives, one offers an umbrella. */
internal fun Painter.epSadBusStop() {
    val u = t
    rainFx(20, 0.48f, speed = 1.2f)
    pen.line(16f, -24f, 16f, F, 0.8f, INK_BODY, 0.8f); pen.line(16f, -24f, 42f, -24f, 0.8f, INK_BODY, 0.8f)
    pen.line(42f, -24f, 42f, -22f, 0.8f, INK_BODY, 0.8f)
    val bus = sm((u - 17f) / 3f)
    if (bus > 0f) {
        val x = lp(112f, 77f, bus)
        pen.line(x - 12f, -12f, x + 10f, -12f, 1.2f, INK_COOL, bus)
        pen.line(x - 12f, -12f, x - 12f, -4f, 1.2f, INK_COOL, bus); pen.line(x + 10f, -12f, x + 10f, -4f, 1.2f, INK_COOL, bus)
        pen.line(x - 12f, -4f, x + 10f, -4f, 1.2f, INK_COOL, bus)
        pen.ring(x - 7f, -2f, 1.6f, 0.7f, INK_BODY, bus); pen.ring(x + 6f, -2f, 1.6f, 0.7f, INK_BODY, bus)
    }
    val offer = sm((u - 10f) / 2f)
    val a = fig(54f, face = -1f, tilt = 5f * sin(TAU * u / 3f), a1 = lp(25f, 125f, offer), e1 = 20f,
        a2 = -25f, e2 = 20f, t1 = -6f, t2 = 6f, seed = 661)
    fig(27f, face = 1f, lean = -4f * offer, tilt = 4f * sin(TAU * u / 3f + 1f), a1 = 70f, e1 = 26f,
        a2 = 35f, e2 = 30f, t1 = -6f, t2 = 6f, seed = 662)
    val ux = lp(a.ahx, 38f, offer); val uy = lp(a.ahy, -15f, offer)
    pen.line(ux, uy, ux + 8f, uy - 5f, 0.7f, INK_WARM, offer)
    arc(ux + 4f, uy - 4f, 5f, 3f, 180f, 360f, 0.8f, INK_COOL, offer, 10)
    if (offer > 0.5f) heartsRise(44f, 12f, -15f, -22f, 2, 0.25f, 0.8f, INK_HOT)
}
