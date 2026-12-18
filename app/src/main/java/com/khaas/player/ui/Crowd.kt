package com.khaas.player.ui

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/*
 * Pure Kotlin (no Android / Compose imports) so it can be unit tested and rendered anywhere.
 *
 * The "crowd" is a tiny skeletal stick-figure engine. Every figure is ~10 line segments driven by joint angles that are
 * plain functions of time, so there are no bitmaps, no GIF decoding and no per-frame allocations. A scene is just a
 * function that poses a few figures and props. The drawing backend ([Pen]) is supplied by the UI layer.
 */

// ----------------------------------------------------------------------------------------------- drawing backend

const val INK_BODY = 0
const val INK_ACCENT = 1
const val INK_WARM = 2
const val INK_HOT = 3
const val INK_COOL = 4
const val INK_GREEN = 5
const val INK_WHITE = 6
const val INK_DARK = 7
/** Character styles: 0 = classic stickman, 1 = round chunky bean (original design). */
const val STYLE_STICK = 0
const val STYLE_BEAN = 2

/** The only thing the engine needs from the UI. Coordinates are "stage units"; [w] / [r] are in the same units. */
const val ACC_NONE = 0
const val ACC_BEANIE = 1
const val ACC_PHONES = 2
const val ACC_SHADES = 3
const val ACC_SUNHAT = 4
const val ACC_SANTA = 5

/** What the stickmen wear, from the hour (0-23) and month (1-12) only. Pure, so it is unit-testable. */
fun stickAccessoryFor(hour: Int, month: Int): Int = when {
    month == 12 && hour in 9..17 -> ACC_SANTA
    (month == 12 || month == 1 || month == 2) && (hour >= 18 || hour < 9) -> ACC_BEANIE
    month in 4..6 && hour in 10..16 -> ACC_SUNHAT
    hour in 11..15 && month in 3..10 -> ACC_SHADES
    else -> ACC_PHONES
}

interface Pen {
    fun line(x1: Float, y1: Float, x2: Float, y2: Float, w: Float, ink: Int, a: Float)
    fun dot(x: Float, y: Float, r: Float, ink: Int, a: Float)
    fun ring(x: Float, y: Float, r: Float, w: Float, ink: Int, a: Float)
    fun oval(x: Float, y: Float, rx: Float, ry: Float, w: Float, ink: Int, a: Float)
    fun heart(x: Float, y: Float, s: Float, ink: Int, a: Float)
    /** Where a head is (so hats / headphones can be drawn on top of a prepared clip). Only the cache recorder cares. */
    fun head(x: Float, y: Float, hr: Float, face: Float, s: Float, ink: Int, a: Float) {}
}

/** Joint positions of the figure that was drawn last, so props (mic, ring, guitar) can be attached to its hands. */
class Joints {
    var hx = 0f; var hy = 0f           // hip
    var nx = 0f; var ny = 0f           // neck
    var cx = 0f; var cy = 0f           // head centre
    var ahx = 0f; var ahy = 0f         // hand of arm 1
    var bhx = 0f; var bhy = 0f         // hand of arm 2
    var afx = 0f; var afy = 0f         // foot of leg 1
    var bfx = 0f; var bfy = 0f         // foot of leg 2
    var r = 2.7f                       // head radius
}

internal const val TAU = (2.0 * PI).toFloat()
internal fun rad(d: Float) = d * (PI.toFloat() / 180f)
internal fun sm(x: Float): Float { val c = x.coerceIn(0f, 1f); return c * c * (3f - 2f * c) }
internal fun lp(a: Float, b: Float, k: Float) = a + (b - a) * k
internal fun fr(x: Float) = x - floor(x)
internal fun hash01(i: Int, k: Int): Float {
    var h = i * 374761393 + k * 668265263 + 0x2545F491
    h = (h xor (h ushr 13)) * 1274126177
    h = h xor (h ushr 16)
    return (h and 0xFFFF) / 65535f
}

internal fun pal(i: Int) = when (i and 3) { 0 -> INK_COOL; 1 -> INK_HOT; 2 -> INK_WARM; else -> INK_GREEN }


/** Stable timeline position shared by procedural and pre-rendered playback. */
data class StickScenePosition(
    val episode: Int,
    val localSeconds: Float,
    val alpha: Float,
    val cycle: Int,
    val elapsedSeconds: Float,
    val seed: Int
)

fun stickScenePosition(kind: StickKind, elapsedSeconds: Float, seed: Int = SceneSeed.seed): StickScenePosition {
    val count = stickEpisodeCount(kind)
    val elapsed = elapsedSeconds.coerceAtLeast(0f)
    val startEpisode = Math.floorMod(seed, count)
    var cycleLength = 0f
    for (i in 0 until count) cycleLength += stickEpisodeLen(kind, i)
    val cycle = (elapsed / cycleLength).toInt()
    var local = elapsed % cycleLength
    var episode = startEpisode
    var visited = 0
    while (visited < count - 1) {
        val length = stickEpisodeLen(kind, episode)
        if (local < length) break
        local -= length
        episode = (episode + 1) % count
        visited++
    }
    val episodeLength = stickEpisodeLen(kind, episode)
    val fadeIn = sm(local / 1.1f)
    val fadeOut = sm((episodeLength - local) / 1.1f)
    val alpha = if (cycle == 0 && visited == 0 && elapsed < episodeLength) fadeOut else fadeIn * fadeOut
    return StickScenePosition(episode, local, alpha, cycle, elapsed, seed)
}

/**
 * Stage: x 0..100 spans the album cover, y = 0 is the cover's top edge (the floor the figures stand on), negative y is up.
 * About 25 units of height are available above the floor, and ~12 units on each side of the cover.
 */
/** Applies a scene-wide alpha multiplier for the episode's gentle fade transition. */
class FadePen(private val raw: Pen) : Pen {
    @JvmField var k = 1f
    /** Vertical offset added to everything drawn: lets a prepared clip bounce to the music without being re-rendered. */
    @JvmField var oy = 0f
    override fun line(x1: Float, y1: Float, x2: Float, y2: Float, w: Float, ink: Int, a: Float) = raw.line(x1, y1 + oy, x2, y2 + oy, w, ink, a * k)
    override fun dot(x: Float, y: Float, r: Float, ink: Int, a: Float) = raw.dot(x, y + oy, r, ink, a * k)
    override fun ring(x: Float, y: Float, r: Float, w: Float, ink: Int, a: Float) = raw.ring(x, y + oy, r, w, ink, a * k)
    override fun oval(x: Float, y: Float, rx: Float, ry: Float, w: Float, ink: Int, a: Float) = raw.oval(x, y + oy, rx, ry, w, ink, a * k)
    override fun heart(x: Float, y: Float, s: Float, ink: Int, a: Float) = raw.heart(x, y + oy, s, ink, a * k)
    override fun head(x: Float, y: Float, hr: Float, face: Float, s: Float, ink: Int, a: Float) = raw.head(x, y + oy, hr, face, s, ink, a * k)
}

class Painter(raw: Pen) {
    internal val pen = FadePen(raw)
    var t = 0f
    /** 0 = everybody is hidden behind the cover, 1 = fully out. Only used by the peeking side characters. */
    var out = 1f
    /** The iPod strip has no room for side characters. */
    var withPeekers = true
    /** Which little extra every figure wears (see [stickAccessoryFor]). 0 = nothing. */
    var accessory = 0
    /** Character look, see [STYLE_BEAN]. Baked into the prepared animation files. */
    var style = 0
    /** Set only by the cache recorder: every head position is written into the clip, so any hat can be added at playback. */
    var recordHeads = false
    /** 0..1 how loud the music is. Louder = bigger bounce and swing. */
    var energy = 0f
    /** Tap reaction: 1 right after the tap, falling to 0. [reactKind] 0 = jump, 1 = wave. */
    var react = 0f
    var reactKind = 0
    private val pool = Array(8) { Joints() }
    private var poolAt = 0
    internal val F = 0.8f

    internal fun sw(period: Float, ph: Float = 0f) = sin(TAU * (t / period + ph))
    internal fun bn(period: Float, ph: Float = 0f) = abs(sin(PI.toFloat() * (t / period + ph)))

    // ------------------------------------------------------------------------------------------------- primitives
    private fun wob(seed: Int, i: Int): Float {
        val f = floor(t * 9f).toInt()
        return (hash01(f * 31 + seed, i) - 0.5f) * 0.42f
    }

    /**
     * One stick figure. Angles are degrees from "straight down", positive = towards the direction the figure faces.
     * a1/e1 and a2/e2 are shoulder angle and elbow bend of the two arms; t1/k1 and t2/k2 are thigh angle and knee bend.
     * The hip height is computed so that the lower foot stands on the floor; [jump] lifts the whole body.
     */
    fun fig(
        cx: Float, floor: Float = F, face: Float = 1f, jump: Float = 0f, lean: Float = 0f, tilt: Float = 0f,
        a1: Float = 10f, e1: Float = 12f, a2: Float = -10f, e2: Float = 12f,
        t1: Float = -6f, k1: Float = 0f, t2: Float = 6f, k2: Float = 0f,
        ink: Int = INK_BODY, sing: Float = 0f, seed: Int = 0, s: Float = 1f, a: Float = 1f, drawLegs: Boolean = true
    ): Joints {
        if (style != STYLE_BEAN) return figCore(cx, floor, face, jump, lean, tilt, a1, e1, a2, e2, t1, k1, t2, k2, ink, sing, seed, s, a, drawLegs)
        // BEAN mode: the same scene and the same moves as the stickman, but the character is a lovable idiot. Everything is
        // exaggerated, it boings, wobbles, flails, and every so often it simply falls over and pops back up. Pure function of time,
        // so it is recorded into the prepared animation files like everything else.
        val ph = seed * 0.37f
        val boing = abs(sin(PI.toFloat() * (t * 1.1f + ph)))
        val wobble = sin(TAU * (t * 0.8f + ph))
        val flail = sin(TAU * (t * 1.7f + ph))
        var j = jump + 1.8f * s * boing
        var ln = lean + 9f * wobble
        var tl = tilt + 14f * sin(TAU * (t * 1.3f + ph * 1.7f))
        var x1 = a1 * 1.45f + 22f * flail; var x2 = a2 * 1.45f - 22f * flail
        val cyc = 15f + (seed and 3) * 2f
        val lt = (t + ph * 3f) % cyc
        if (lt < 1.5f) {                                  // the oops: trip, flail, bounce back up
            val k = lt / 1.5f; val o = sin(PI.toFloat() * k)
            j += 5f * s * o; ln += -70f * o; tl += 25f * o
            x1 += 110f * o; x2 -= 110f * o
        }
        return figCore(
            cx + 1.2f * s * wobble, floor, face, j, ln, tl, x1, e1 * 1.4f + 8f, x2, e2 * 1.4f + 8f,
            t1 * 1.35f, k1 * 1.3f, t2 * 1.35f, k2 * 1.3f, ink, sing, seed, s, a, drawLegs
        )
    }

    private fun figCore(
        cx: Float, floor: Float, face: Float, jump: Float, lean: Float, tilt: Float,
        a1: Float, e1: Float, a2: Float, e2: Float,
        t1: Float, k1: Float, t2: Float, k2: Float,
        ink: Int, sing: Float, seed: Int, s: Float, a: Float, drawLegs: Boolean
    ): Joints {
        val l1 = 5.2f * s; val l2 = 5.2f * s; val tor = 6.2f * s; val nk = 0.9f * s; val hr = 2.7f * s
        val ua = 3.5f * s; val fa = 3.5f * s
        val lw = 1.15f * s
        val en = energy; val rc = react
        val arc = if (rc > 0f) sin(PI.toFloat() * (1f - rc)) else 0f
        val jumpX = jump + en * 1.5f * s * bn(0.55f, seed * 0.13f) + (if (rc > 0f && reactKind == 0) 5.5f * s * arc else 0f)
        val leanX = lean + en * 5f * s * sw(1.1f, seed * 0.17f)
        val waving = rc > 0f && reactKind == 1
        val jumpUp = rc > 0f && reactKind == 0
        val a1x = when {
            waving -> lp(a1, 158f + 16f * sin(TAU * t * 3.2f), sm(arc * 1.6f))
            jumpUp -> lp(a1, 150f, arc * 0.85f)
            else -> a1 + en * 18f * sw(0.55f, seed * 0.11f)
        }
        val eb1 = if (waving) lp(e1, 22f, sm(arc * 1.6f)) else e1
        val a2x = if (jumpUp) lp(a2, -150f, arc * 0.85f) else a2 - en * 18f * sw(0.55f, seed * 0.11f)
        val d1 = l1 * cos(rad(t1)) + l2 * cos(rad(t1 + k1))
        val d2 = l1 * cos(rad(t2)) + l2 * cos(rad(t2 + k2))
        val hy = floor - max(d1, d2) - jumpX
        val hx = cx
        val o = pool[poolAt]; poolAt = (poolAt + 1) and 7
        o.hx = hx; o.hy = hy; o.r = hr
        // legs
        val k1x = hx + sin(rad(t1)) * l1 * face + wob(seed, 1) * 0.5f; val k1y = hy + cos(rad(t1)) * l1
        val f1x = k1x + sin(rad(t1 + k1)) * l2 * face + wob(seed, 2) * 0.5f; val f1y = k1y + cos(rad(t1 + k1)) * l2
        val k2x = hx + sin(rad(t2)) * l1 * face + wob(seed, 3) * 0.5f; val k2y = hy + cos(rad(t2)) * l1
        val f2x = k2x + sin(rad(t2 + k2)) * l2 * face + wob(seed, 4) * 0.5f; val f2y = k2y + cos(rad(t2 + k2)) * l2
        o.afx = f1x; o.afy = f1y; o.bfx = f2x; o.bfy = f2y
        // torso + head
        val nx = hx + sin(rad(leanX)) * tor * face; val ny = hy - cos(rad(leanX)) * tor
        val sx = hx + (nx - hx) * 0.92f; val sy = hy + (ny - hy) * 0.92f
        val hdx = sin(rad(leanX + tilt)) * (nk + hr) * face; val hdy = -cos(rad(leanX + tilt)) * (nk + hr)
        val ccx = nx + hdx + wob(seed, 5) * 0.4f; val ccy = ny + hdy + wob(seed, 6) * 0.4f
        o.nx = nx; o.ny = ny; o.cx = ccx; o.cy = ccy
        // arms
        val e1x = sx + sin(rad(a1x)) * ua * face + wob(seed, 7) * 0.4f; val e1y = sy + cos(rad(a1x)) * ua
        val h1x = e1x + sin(rad(a1x + eb1)) * fa * face + wob(seed, 8) * 0.5f; val h1y = e1y + cos(rad(a1x + eb1)) * fa
        val e2x = sx + sin(rad(a2x)) * ua * face + wob(seed, 9) * 0.4f; val e2y = sy + cos(rad(a2x)) * ua
        val h2x = e2x + sin(rad(a2x + e2)) * fa * face + wob(seed, 10) * 0.5f; val h2y = e2y + cos(rad(a2x + e2)) * fa
        o.ahx = h1x; o.ahy = h1y; o.bhx = h2x; o.bhy = h2y

        if (style == STYLE_BEAN) {
            val lb = lw * 2.3f
            if (drawLegs) {
                pen.line(hx, hy, k1x, k1y, lb, ink, a); pen.line(k1x, k1y, f1x, f1y, lb, ink, a); pen.dot(f1x + face * 0.8f * s, f1y, lb * 0.72f, ink, a)
                pen.line(hx, hy, k2x, k2y, lb, ink, a); pen.line(k2x, k2y, f2x, f2y, lb, ink, a); pen.dot(f2x + face * 0.8f * s, f2y, lb * 0.72f, ink, a)
            }
            val la = lb * 0.8f
            pen.line(sx, sy, e1x, e1y, la, ink, a); pen.line(e1x, e1y, h1x, h1y, la, ink, a); pen.dot(h1x, h1y, la * 0.75f, ink, a)
            pen.line(sx, sy, e2x, e2y, la, ink, a); pen.line(e2x, e2y, h2x, h2y, la, ink, a); pen.dot(h2x, h2y, la * 0.75f, ink, a)
            val hb = hr * 1.38f
            pen.line(hx, hy, ccx, ccy, hr * 2.3f, ink, a)          // the bean body
            pen.dot(ccx, ccy, hb, ink, a)                           // and its head, one soft shape
            val ex = face * hr * 0.35f; val ey = ccy - hr * 0.1f
            for (side in intArrayOf(-1, 1)) {
                val exx = ccx + side * hr * 0.46f + ex
                val er = hr * (if (side > 0) 0.62f else 0.46f)                  // one big eye, one small eye
                val drift = hr * 0.22f * side * sin(TAU * (t * 0.9f + seed * 0.3f))   // pupils drift in opposite directions
                pen.dot(exx, ey, er, INK_WHITE, a)
                pen.ring(exx, ey, er, lw * 0.35f, INK_DARK, a)
                pen.dot(exx + face * hr * 0.1f + drift, ey + hr * 0.08f, hr * 0.2f, INK_DARK, a)
            }
            val my = ccy + hr * 0.78f
            if (sing > 0.02f) pen.dot(ccx + ex * 0.8f, my, (0.3f + 0.6f * sing) * s, INK_DARK, a)
            else {
                pen.line(ccx + ex * 0.8f - hr * 0.45f, my, ccx + ex * 0.8f + hr * 0.45f, my, lw * 0.55f, INK_DARK, a)   // dopey grin
                if (sin(TAU * (t * 0.5f + seed * 0.21f)) > 0.45f) pen.dot(ccx + ex * 0.8f + hr * 0.15f, my + hr * 0.3f, hr * 0.28f, INK_HOT, a)   // tongue out
            }
            if (recordHeads) pen.head(ccx, ccy, hb, face, s, ink, a)
            if (accessory != 0) accessoryAt(ccx, ccy, hb, face, s, ink, a)
            return o
        }
        if (drawLegs) {
            pen.line(hx, hy, k1x, k1y, lw, ink, a); pen.line(k1x, k1y, f1x, f1y, lw, ink, a)
            pen.line(f1x, f1y, f1x + face * 1.5f * s, f1y, lw, ink, a)
            pen.line(hx, hy, k2x, k2y, lw, ink, a); pen.line(k2x, k2y, f2x, f2y, lw, ink, a)
            pen.line(f2x, f2y, f2x + face * 1.5f * s, f2y, lw, ink, a)
        }
        pen.line(hx, hy, nx, ny, lw * 1.15f, ink, a)
        pen.line(sx, sy, e1x, e1y, lw, ink, a); pen.line(e1x, e1y, h1x, h1y, lw, ink, a)
        pen.line(sx, sy, e2x, e2y, lw, ink, a); pen.line(e2x, e2y, h2x, h2y, lw, ink, a)
        pen.ring(ccx, ccy, hr, lw, ink, a)
        if (sing > 0.02f) pen.dot(ccx + face * hr * 0.35f, ccy + hr * 0.38f, (0.3f + 0.6f * sing) * s, ink, a)
        if (recordHeads) pen.head(ccx, ccy, hr, face, s, ink, a)
        if (accessory != 0) accessoryAt(ccx, ccy, hr, face, s, ink, a)
        return o
    }

    private fun arcLine(cx: Float, cy: Float, rx: Float, ry: Float, from: Float, to: Float, w: Float, ink: Int, a: Float) {
        val n = 8
        var px = cx + cos(rad(from)) * rx; var py = cy + sin(rad(from)) * ry
        for (i in 1..n) {
            val d = from + (to - from) * i / n
            val x = cx + cos(rad(d)) * rx; val y = cy + sin(rad(d)) * ry
            pen.line(px, py, x, y, w, ink, a); px = x; py = y
        }
    }

    internal fun accessoryAt(cx: Float, cy: Float, hr: Float, face: Float, s: Float, ink: Int, a: Float) {
        val w = 0.9f * s
        when (accessory) {
            ACC_BEANIE -> {
                arcLine(cx, cy - hr * 0.35f, hr * 1.12f, hr * 1.0f, 180f, 360f, w, INK_HOT, a)
                pen.line(cx - hr * 1.12f, cy - hr * 0.35f, cx + hr * 1.12f, cy - hr * 0.35f, w * 1.5f, INK_HOT, a)
                pen.dot(cx, cy - hr * 1.5f, hr * 0.3f, INK_HOT, a)
            }
            ACC_PHONES -> {
                arcLine(cx, cy, hr * 1.22f, hr * 1.22f, 180f, 360f, w * 0.9f, INK_ACCENT, a)
                pen.dot(cx - hr * 1.22f, cy + hr * 0.1f, hr * 0.38f, INK_ACCENT, a)
                pen.dot(cx + hr * 1.22f, cy + hr * 0.1f, hr * 0.38f, INK_ACCENT, a)
            }
            ACC_SHADES -> {
                val o = face * hr * 0.12f
                pen.dot(cx - hr * 0.42f + o, cy - hr * 0.05f, hr * 0.32f, ink, a)
                pen.dot(cx + hr * 0.42f + o, cy - hr * 0.05f, hr * 0.32f, ink, a)
                pen.line(cx - hr * 0.12f + o, cy - hr * 0.05f, cx + hr * 0.12f + o, cy - hr * 0.05f, w * 0.6f, ink, a)
            }
            ACC_SUNHAT -> {
                pen.line(cx - hr * 1.9f, cy - hr * 0.75f, cx + hr * 1.9f, cy - hr * 0.75f, w * 1.3f, INK_WARM, a)
                arcLine(cx, cy - hr * 0.75f, hr * 0.95f, hr * 0.75f, 180f, 360f, w, INK_WARM, a)
            }
            ACC_SANTA -> {
                val tipX = cx + face * hr * 1.1f; val tipY = cy - hr * 2.0f
                pen.line(cx - hr * 0.95f, cy - hr * 0.55f, tipX, tipY, w, INK_HOT, a)
                pen.line(cx + hr * 0.95f, cy - hr * 0.55f, tipX, tipY, w, INK_HOT, a)
                pen.line(cx - hr * 1.1f, cy - hr * 0.55f, cx + hr * 1.1f, cy - hr * 0.55f, w * 1.5f, INK_BODY, a)
                pen.dot(tipX, tipY, hr * 0.28f, INK_BODY, a)
            }
        }
    }

    // ------------------------------------------------------------------------------------------------- props
    fun sparkle(x: Float, y: Float, s: Float, ink: Int = INK_WARM, a: Float = 1f) {
        pen.line(x - s, y, x + s, y, 0.5f, ink, a); pen.line(x, y - s, x, y + s, 0.5f, ink, a)
        val d = s * 0.55f
        pen.line(x - d, y - d, x + d, y + d, 0.35f, ink, a * 0.8f); pen.line(x - d, y + d, x + d, y - d, 0.35f, ink, a * 0.8f)
    }
    internal fun twinkle(x: Float, y: Float, s: Float, ph: Float, ink: Int = INK_WARM) {
        val k = max(0f, sin(TAU * (t * 0.9f + ph)))
        if (k > 0.05f) sparkle(x, y, s * (0.4f + 0.8f * k), ink, k)
    }
    fun note(x: Float, y: Float, s: Float, ink: Int, a: Float) {
        pen.dot(x, y, 0.85f * s, ink, a)
        pen.line(x + 0.8f * s, y, x + 0.8f * s, y - 3.4f * s, 0.45f * s, ink, a)
        pen.line(x + 0.8f * s, y - 3.4f * s, x + 2.2f * s, y - 2.3f * s, 0.45f * s, ink, a)
    }
    internal fun burst(x: Float, y: Float, s: Float, ink: Int, a: Float, n: Int = 8) {
        for (i in 0 until n) {
            val an = TAU * i / n + 0.3f
            val r0 = s * 0.55f; val r1 = s * (if (i % 2 == 0) 1.25f else 0.9f)
            pen.line(x + cos(an) * r0, y + sin(an) * r0, x + cos(an) * r1, y + sin(an) * r1, 0.6f, ink, a)
        }
    }
    internal fun crescent(x: Float, y: Float, r: Float, ink: Int, a: Float) {
        val n = 10
        for (i in 0 until n) {
            val a0 = rad(105f + 150f * i / n); val a1 = rad(105f + 150f * (i + 1) / n)
            pen.line(x + cos(a0) * r, y + sin(a0) * r, x + cos(a1) * r, y + sin(a1) * r, 0.9f, ink, a)
            val b0 = rad(112f + 136f * i / n); val b1 = rad(112f + 136f * (i + 1) / n)
            pen.line(x + r * 0.45f + cos(b0) * r * 0.78f, y + sin(b0) * r * 0.78f, x + r * 0.45f + cos(b1) * r * 0.78f, y + sin(b1) * r * 0.78f, 0.7f, ink, a * 0.8f)
        }
    }
    internal fun turban(o: Joints, face: Float, ink: Int) {
        pen.line(o.cx - 2.5f, o.cy - 1.1f, o.cx + 2.5f, o.cy - 1.6f, 1.9f, ink, 1f)
        pen.dot(o.cx + face * 0.2f, o.cy - 3.1f, 0.8f, ink, 1f)
    }
    internal fun mic(x: Float, y: Float, dirDeg: Float, face: Float) {
        val dx = sin(rad(dirDeg)) * face; val dy = -cos(rad(dirDeg))
        pen.line(x, y, x + dx * 2.6f, y + dy * 2.6f, 0.9f, INK_BODY, 1f)
        pen.dot(x + dx * 3.1f, y + dy * 3.1f, 0.95f, INK_ACCENT, 1f)
    }
    internal fun heartsRise(cx: Float, w: Float, y0: Float, y1: Float, n: Int, speed: Float, s: Float, ink: Int = INK_HOT) {
        for (i in 0 until n) {
            val p = fr(t * speed + i.toFloat() / n + hash01(i, 5) * 0.2f)
            val x = cx + sin(p * 6.5f + i * 2.1f) * w * 0.5f + (hash01(i, 3) - 0.5f) * w * 0.5f
            val y = lp(y0, y1, p)
            pen.heart(x, y, s * (0.7f + 0.5f * hash01(i, 8)) * (0.6f + 0.4f * sin(PI.toFloat() * p)), ink, sin(PI.toFloat() * p).coerceIn(0f, 1f))
        }
    }

    // ------------------------------------------------------------------------------------------------- peekers
    /** Small heads that peek out from behind the cover's side edges and wave to the beat. */
    private fun peekers(style: Int = 0, ink: Int = INK_BODY) {
        val hide = (1f - out.coerceIn(0f, 1f)) * 9f
        for (side in 0..1) {
            val sg = if (side == 0) -1f else 1f
            val y = if (side == 0) 12f else 26f
            val ph = side * 0.37f
            val bx = (if (side == 0) 0.2f else 99.8f) - sg * 0f + (-sg) * 0f
            val hx = bx + sg * -hide * 0f + (-sg) * hide * 1f
            val bob = 0.7f * sin(TAU * (t * 1.6f + ph))
            val cx = hx + sg * 0.2f
            pen.ring(cx, y + bob, 2.5f, 0.9f, ink, 0.9f)
            val wv = sin(TAU * (t * 2.2f + ph))
            // waving arm reaches out to the side, away from the cover
            val sx = hx; val sy = y + 4.2f + bob
            val ex = sx + sg * 3.2f; val ey = sy + 1.0f
            val hx2 = ex + sg * 1.0f + wv * 0.6f; val hy2 = ey - 3.2f + wv * 0.6f
            pen.line(sx, sy, ex, ey, 0.9f, ink, 0.9f); pen.line(ex, ey, hx2, hy2, 0.9f, ink, 0.9f)
            when (Math.floorMod(style + side, 4)) {
                1 -> pen.heart(hx2, hy2 - 1.7f, 0.9f, INK_HOT, 0.95f)
                2 -> pen.line(hx2, hy2, hx2 + sg * 0.4f, hy2 - 3.4f, 0.8f, if (side == 0) INK_GREEN else INK_HOT, 1f)
                3 -> note(hx2 - 0.6f, hy2 - 0.4f, 0.8f, INK_ACCENT, 0.95f)
                else -> Unit
            }
            pen.dot(cx + sg * 0.4f, y + bob + 0.6f, 0.3f + 0.3f * max(0f, sin(TAU * t * 1.6f)), ink, 0.9f)
        }
    }

    // ------------------------------------------------------------------------------------------------- scenes
    /** Draw the procedural scene at the position returned by [stickScenePosition]. */
    fun scene(kind: StickKind) {
        val position = stickScenePosition(kind, t, SceneSeed.seed)
        pen.k = position.alpha
        renderEpisode(kind, position.episode, position.localSeconds)
        pen.k = 1f
        drawSceneDecorations(position)
    }

    /** Draw elements intentionally kept live even when the episode's main pose is loaded from the disk cache. */
    fun drawSceneDecorations(position: StickScenePosition) {
        pen.k = 1f
        if (withPeekers) peekers(position.episode + position.cycle * 3 + position.seed)
        cameo(position.elapsedSeconds)
    }

    /** Draw one episode using its own local clock, without changing the shared player clock. */
    fun renderEpisode(kind: StickKind, episode: Int, local: Float) {
        val saved = t
        t = local.coerceAtLeast(0f)
        try {
            if (episode == 0) {
                when (kind) {
                    StickKind.COUPLE -> love()
                    StickKind.RAP -> rap()
                    StickKind.ROCK -> rock()
                    StickKind.DANCE -> edm()
                    StickKind.POP -> pop()
                    StickKind.BHANGRA -> bhangra()
                    StickKind.SUFI -> sufi()
                    StickKind.CLASSICAL -> classical()
                    StickKind.JAZZ -> jazz()
                    StickKind.COUNTRY -> country()
                    StickKind.LATIN -> latin()
                    StickKind.REGGAE -> reggae()
                    StickKind.CHILL -> chill()
                    StickKind.SAD -> sad()
                    StickKind.MISHAP -> mishapSlip()
                }
            } else {
                newEpisode(kind, episode)
            }
        } finally {
            t = saved
        }
    }

    /** A walking figure. [ph] is the step phase in cycles. */
    internal fun walker(x: Float, face: Float, ph: Float, ink: Int = INK_BODY, armsBack: Boolean = false, hand: Float = 0f): Joints {
        val s = sin(TAU * ph)
        return fig(
            x, face = face, jump = 0f, lean = 3f, tilt = 0f,
            a1 = if (armsBack) -28f else -s * 28f, e1 = 8f,
            a2 = if (hand != 0f) hand else s * 28f, e2 = 8f,
            t1 = s * 26f, k1 = max(0f, -s) * 22f, t2 = -s * 26f, k2 = max(0f, s) * 22f, ink = ink, seed = 1 + (face * 7).toInt()
        )
    }

    // ---- love: walk in, propose, slow dance, kiss ----
    private fun love() {
        val loop = 32f
        val u = t % loop
        val xa = when {
            u < 5f -> lp(14f, 40f, sm(u / 5f))
            u < 14f -> 40f
            u < 16f -> lp(40f, 45f, sm((u - 14f) / 2f))
            u < 29f -> 45f
            else -> lp(45f, 14f, sm((u - 29f) / 3f))
        }
        val xb = 100f - xa
        val walkIn = u < 5f; val walkOut = u >= 29f
        if (walkIn || walkOut) {
            val dir = if (walkOut) -1f else 1f
            val ph = u * 1.3f * dir
            val a = walker(xa, if (walkOut) 1f else 1f, ph, armsBack = walkIn)
            if (walkIn) { // rose hidden behind the back
                pen.line(a.bhx, a.bhy, a.bhx - 1.2f, a.bhy - 4f, 0.6f, INK_GREEN, 1f); pen.heart(a.bhx - 1.4f, a.bhy - 4.6f, 1.0f, INK_HOT, 1f)
            }
            val b = walker(xb, -1f, ph + 0.25f, hand = if (walkIn) 20f else 0f)
            if (walkOut) { // waving goodbye with the free hand
                val w = sin(TAU * t * 2f)
                fig(xa, face = 1f, a1 = 140f + w * 18f, e1 = 20f, a2 = -8f, t1 = 10f, k1 = 0f, t2 = -10f, k2 = 0f)
            }
            heartsRise(50f, 40f, -4f, -22f, 4, 0.25f, 1.1f)
            return
        }
        if (u < 14f) { // ---------------- proposal
            val k = sm((u - 12.8f) / 1.2f) // A gets up again at the end
            val face = 1f
            // kneeling pose blended into standing pose
            val a = fig(
                xa, face = face, lean = lp(-6f, 0f, k) , tilt = lp(-8f, 0f, k),
                a1 = lp(128f, 12f, k), e1 = lp(-18f, 10f, k), a2 = lp(-30f, -10f, k), e2 = 10f,
                t1 = lp(88f, -6f, k), k1 = lp(-88f, 0f, k), t2 = lp(-4f, 6f, k), k2 = lp(-82f, 0f, k), seed = 11
            )
            val ringA = 1f - k
            if (ringA > 0.02f) {
                pen.ring(a.ahx + 0.4f, a.ahy - 0.8f, 0.75f, 0.45f, INK_WARM, ringA)
                pen.dot(a.ahx + 0.4f, a.ahy - 1.7f, 0.35f, INK_COOL, ringA)
                twinkle(a.ahx + 0.6f, a.ahy - 2.6f, 2.2f, 0f)
                twinkle(a.ahx - 1.4f, a.ahy - 0.6f, 1.4f, 0.4f)
            }
            // B: overjoyed, hands to the face, hopping, then nods yes
            val hop = bn(0.55f) * 2.4f * (1f - k * 0.0f)
            val nod = if (u > 9f) 10f * sin(TAU * t * 1.4f) else 4f * sin(TAU * t * 3f)
            val b = fig(
                xb, face = -1f, jump = hop, lean = 2f, tilt = nod,
                a1 = lp(80f, 100f, sm((u - 11f) / 1.5f)), e1 = lp(92f, -10f, sm((u - 11f) / 1.5f)),
                a2 = lp(68f, 10f, sm((u - 11f) / 1.5f)), e2 = lp(96f, 10f, sm((u - 11f) / 1.5f)),
                t1 = -8f - 6f * bn(0.55f), k1 = 14f * bn(0.55f), t2 = 8f, k2 = 14f * bn(0.55f), seed = 12
            )
            heartsRise(xb, 18f, -14f, -25f, 4, 0.5f, 1.2f)
            if (u > 8f) heartsRise(50f, 20f, -6f, -24f, 3, 0.3f, 1f)
            // little "yes!" sparks around her when she says yes
            if (u in 8.8f..9.6f) burst(xb, -17f, 4f + (u - 8.8f) * 4f, INK_HOT, 1f - (u - 8.8f) / 0.8f, 10)
            return
        }
        // ---------------- slow dance (16..22.5) then kiss (22.5..29)
        val kiss = sm((u - 21.5f) / 1.5f)
        val sway = sw(4f)
        val sx = sway * 1.3f * (1f - kiss)
        val lean = lp(7f * sway, 11f, kiss)
        val step = sw(2f)
        val a = fig(
            xa + sx - kiss * 0.8f, face = 1f, lean = lean, tilt = lp(-4f, -8f, kiss),
            a1 = lp(112f, 118f, kiss), e1 = -20f, a2 = lp(70f, 80f, kiss), e2 = -10f,
            t1 = -7f + 9f * step, k1 = 8f, t2 = 7f + 9f * step, k2 = 8f, seed = 21
        )
        val b = fig(
            xb + sx + kiss * 0.8f, face = -1f, lean = lp(-7f * sway, lean, kiss),
            tilt = lp(-4f, -8f, kiss),
            a1 = lp(112f, 118f, kiss), e1 = -20f, a2 = lp(70f, 80f, kiss), e2 = -10f,
            t1 = -7f - 9f * step, k1 = 8f, t2 = lp(7f - 9f * step, -12f, kiss), k2 = lp(8f, -128f, kiss), seed = 22
        )
        val mx = (a.cx + b.cx) / 2f; val my = (a.cy + b.cy) / 2f
        if (kiss < 0.6f) {
            heartsRise(50f, 34f, -4f, -24f, 6, 0.28f, 1.2f)
            pen.heart(50f, -22f, 3.0f + 0.5f * bn(0.9f), INK_HOT, 0.9f)
        } else {
            val bigY = lp(-9f, -20f, sm((u - 22.5f) / 1.2f))
            pen.heart(mx, min(my - 6f, bigY), 3.4f + 0.7f * bn(0.7f), INK_HOT, 1f)
            twinkle(mx - 5f, my - 8f, 2.2f, 0.1f); twinkle(mx + 5f, my - 9f, 2f, 0.55f); twinkle(mx, my - 12.5f, 2.4f, 0.8f)
            heartsRise(50f, 40f, -2f, -23f, 5, 0.22f, 1.1f)
        }
    }

    // ---- rap: cypher, cartoon duel, fist bumps ----
    private fun rap() {
        val loop = 28f
        val u = t % loop
        val b = bn(0.66f)
        if (u < 10f || u >= 22f) { // ---- cypher
            val boom = sw(0.66f)
            val r = fig(
                50f, lean = 4f + 3f * boom, tilt = 8f * sin(TAU * t * 1.5f), jump = 0.8f * b,
                a1 = 76f + 6f * sw(1.32f), e1 = 92f, a2 = 40f + 70f * max(0f, sw(0.66f, 0.25f)), e2 = 30f,
                t1 = -14f - 4f * b, k1 = 22f + 10f * b, t2 = 12f, k2 = 18f + 10f * b, sing = 0.5f + 0.5f * abs(sw(0.33f)), seed = 31
            )
            mic(r.ahx, r.ahy, -10f, 1f)
            pen.oval(r.nx + 0.6f, r.ny + 2.0f, 1.8f, 1.1f, 0.5f, INK_WARM, 1f)           // gold chain
            twinkle(r.nx + 1.5f, r.ny + 2.2f, 1.6f, 0.2f)
            fig(                                                                         // backup left: arms crossed, big nod
                24f, face = 1f, lean = -2f, tilt = 12f * sw(0.66f), jump = 0.5f * b,
                a1 = 48f, e1 = 100f, a2 = 62f, e2 = 80f, t1 = -9f, k1 = 8f + 6f * b, t2 = 9f, k2 = 8f + 6f * b, seed = 32
            )
            val th = max(0f, sw(0.66f))                                                  // backup right: "throw it up"
            fig(
                76f, face = -1f, lean = 3f, tilt = 8f * sw(0.66f, 0.1f), jump = 1.2f * b,
                a1 = 60f + 80f * th, e1 = 15f, a2 = -150f + 90f * th, e2 = 15f, t1 = -10f, k1 = 10f, t2 = 10f, k2 = 10f, seed = 33
            )
            for (i in 0 until 3) {                                                       // sound rings from the mic
                val p = fr(t * 0.9f + i / 3f)
                pen.ring(r.ahx + 2.4f, r.ahy - 3.4f, 1f + p * 8f, 0.4f, INK_ACCENT, (1f - p) * 0.8f)
            }
            return
        }
        // ---- cartoon duel: a pistol goes BANG, the other one takes a very dramatic tumble, then everybody laughs and fist-bumps
        val d = u - 10f      // 0..12
        val tension = sm(d / 1.5f)
        val fall = sm((d - 5.15f) / 0.8f)
        val rise = sm((d - 8.2f) / 1.0f)
        val lower = sm((d - 8.8f) / 0.8f)
        val bump = sm((d - 9.8f) / 1.0f)
        val hit = fall * (1f - rise)
        val xl = lp(lp(14f, 28f, tension), 43f, bump)
        val xr = lp(lp(86f, 72f, tension), 57f, bump)
        val arm = lp(lp(lp(10f, 88f, tension), 22f, lower), 88f, bump)
        val gunA = (1f - lower) * (1f - bump)
        val shotAge = d - 5.0f
        val recoil = if (shotAge in 0f..0.35f) 5f * (1f - shotAge / 0.35f) else 0f
        val s = fig(
            xl, face = 1f, lean = lp(0f, 6f, tension) - recoil, tilt = if (bump > 0.5f) 8f * sw(0.3f) else 0f, sing = bump,
            a1 = arm, e1 = 0f, a2 = -22f, e2 = 14f, t1 = -14f, k1 = 12f, t2 = 14f, k2 = 12f, seed = 41
        )
        if (gunA > 0.02f) {
            pen.line(s.ahx, s.ahy, s.ahx + 3.6f, s.ahy - 0.2f, 0.9f, INK_BODY, gunA)
            pen.line(s.ahx + 0.3f, s.ahy, s.ahx + 0.3f, s.ahy + 1.6f, 0.9f, INK_BODY, gunA)
        }
        if (shotAge in 0f..0.6f) {                                                      // muzzle flash + comic smoke
            val k = shotAge / 0.6f
            burst(s.ahx + 5.4f, s.ahy - 0.2f, 2.6f + 3.4f * k, INK_WARM, 1f - k)
            if (shotAge < 0.2f) pen.dot(s.ahx + 5.0f, s.ahy - 0.2f, 1.3f, INK_HOT, 1f)
            pen.ring(s.ahx + 6f + 5f * k, s.ahy - 1.5f - 3f * k, 1.2f + 2.4f * k, 0.5f, INK_BODY, 0.6f * (1f - k))
        }
        val flat = fall > 0.55f && rise < 0.35f
        val vx = xr + 7f * fall * (1f - bump)
        if (!flat) {
            val v = fig(
                if (rise > 0.5f) xr else vx, face = -1f, lean = lp(0f, -4f, tension) - 70f * hit,
                a1 = lp(arm, 140f + 12f * sin(t * 22f), hit), e1 = lp(0f, 20f, hit), a2 = lp(-22f, -140f - 12f * sin(t * 22f), hit), e2 = 14f,
                jump = 1.5f * sin(PI.toFloat() * fall) * (1f - rise), sing = if (hit > 0.1f || bump > 0.5f) 1f else 0f,
                t1 = -14f, k1 = 12f, t2 = 14f, k2 = 12f, seed = 42
            )
            if (gunA > 0.02f && hit < 0.1f) {
                pen.line(v.ahx, v.ahy, v.ahx - 3.6f, v.ahy - 0.2f, 0.9f, INK_BODY, gunA)
                pen.line(v.ahx - 0.3f, v.ahy, v.ahx - 0.3f, v.ahy + 1.6f, 0.9f, INK_BODY, gunA)
            }
            if (d in 3f..5f) {                                                          // sweat drop
                val k = fr(t * 2f)
                pen.dot(v.cx + 3.8f, v.cy + k * 3.5f, 0.5f, INK_COOL, 1f - k)
            }
            if (bump > 0.5f) burst((s.ahx + v.ahx) / 2f, s.ahy, 2.4f * bump, INK_WARM, bump, 8)
        } else {
            // lying on the floor, dizzy: body flat, legs and arms flailing, stars circling the head
            val fl = sw(0.5f)
            val bx = vx
            pen.line(bx - 5f, F - 1.0f, bx + 5f, F - 1.0f, 1.3f, INK_BODY, 1f)
            pen.ring(bx + 8.2f, F - 2.2f, 2.7f, 1.1f, INK_BODY, 1f)
            pen.line(bx - 5f, F - 1.0f, bx - 10f, F - 4.5f - fl * 1.6f, 1.1f, INK_BODY, 1f)
            pen.line(bx - 5f, F - 1.0f, bx - 11f, F - 1.5f + fl * 1.2f, 1.1f, INK_BODY, 1f)
            pen.line(bx + 3f, F - 1.0f, bx + 5f, F - 5.5f - fl * 1.6f, 1.1f, INK_BODY, 1f)
            pen.dot(bx + 8.9f, F - 2.0f, 0.35f + 0.25f * abs(fl), INK_BODY, 1f)
            for (i in 0 until 3) {
                val an = TAU * (t * 1.2f + i / 3f)
                sparkle(bx + 8.2f + cos(an) * 4.4f, F - 6.8f + sin(an) * 1.2f, 1.1f, INK_WARM, 1f)
            }
        }
        if (bump > 0.5f) heartsRise(50f, 26f, -12f, -24f, 3, 0.4f, 1.0f, INK_WARM)
    }

    // ---- rock: windmill guitarist, drummer, screaming singer ----
    private fun rock() {
        val beat = sw(0.86f)
        val hb = max(0f, sin(TAU * t / 0.43f))            // headbang pulse every half beat
        val big = max(0f, sw(6.88f))                        // every 8 beats the guitarist jumps
        // drummer at the back
        val dx = 56f
        val stA = max(0f, sw(0.43f)); val stB = max(0f, sw(0.43f, 0.5f))
        val dr = fig(
            dx, floor = F - 0.5f, lean = 0f, tilt = 14f * beat,
            a1 = 50f + 70f * stA, e1 = -30f, a2 = -(50f + 70f * stB), e2 = 30f,
            t1 = -52f, k1 = 52f, t2 = 52f, k2 = -52f, seed = 51
        )
        pen.line(dr.ahx, dr.ahy, dr.ahx + 2.6f, dr.ahy - 2.2f, 0.5f, INK_WARM, 1f)
        pen.line(dr.bhx, dr.bhy, dr.bhx - 2.6f, dr.bhy - 2.2f, 0.5f, INK_WARM, 1f)
        pen.ring(dx - 11f, -9f + 0.5f * stA, 3.2f, 0.7f, INK_ACCENT, 1f)      // crash
        pen.line(dx - 11f, -9f, dx - 11f, F, 0.5f, INK_BODY, 0.8f)
        pen.oval(dx - 6f, -6f, 3.0f, 0.9f, 0.7f, INK_WARM, 1f)               // hi-hat
        pen.oval(dx + 9f, -7f, 3.2f, 1.0f, 0.7f, INK_WARM, 1f)               // snare
        pen.ring(dx, -2.2f, 3.2f + 0.7f * hb, 0.8f, INK_HOT, 1f)             // kick drum pumping
        // guitarist: full windmill strum + headbang + jump
        val g = fig(
            24f, face = 1f, lean = -10f + 12f * hb, tilt = -30f * hb, jump = 2.2f * big * big,
            a1 = 360f * fr(t * 1.25f), e1 = 0f, a2 = 74f, e2 = -40f,
            t1 = -24f, k1 = 24f, t2 = 22f, k2 = 14f, seed = 52
        )
        pen.oval(g.hx + 3.2f, g.hy - 0.4f, 3.4f, 2.0f, 0.9f, INK_HOT, 1f)
        pen.line(g.hx + 5.2f, g.hy - 1.0f, g.hx + 12.5f, g.hy - 6.2f, 0.9f, INK_BODY, 1f)
        pen.dot(g.hx + 13.2f, g.hy - 6.8f, 0.8f, INK_WARM, 1f)
        // singer: jumps on every beat, head thrown back, fist in the air
        val sj = bn(0.86f)
        val sg = fig(
            80f, face = -1f, jump = 3.6f * sj, lean = 4f, tilt = -22f * sj,
            a1 = 150f - 25f * sj, e1 = 20f, a2 = 60f, e2 = 70f,
            t1 = -10f, k1 = 10f + 14f * sj, t2 = 10f, k2 = 10f + 14f * sj, sing = 0.5f + 0.5f * abs(sw(0.4f)), seed = 53
        )
        mic(sg.bhx, sg.bhy, 14f, -1f)
        // sparks, and now and then a lightning bolt in the sky
        for (i in 0 until 8) {
            val p = fr(t * 0.9f + i * 0.125f)
            val x = 12f + hash01(i, 1) * 76f + sin(p * 9f + i) * 2f
            pen.dot(x, -2f - p * 22f, 0.5f, if (i % 2 == 0) INK_WARM else INK_HOT, 1f - p)
        }
        val flash = fr(t / 3.4f)
        if (flash < 0.14f) {
            val bx = 40f + hash01(floor(t / 3.4f).toInt(), 2) * 20f
            pen.line(bx, -25f, bx - 2f, -18f, 0.9f, INK_WARM, 1f); pen.line(bx - 2f, -18f, bx + 1f, -17f, 0.9f, INK_WARM, 1f); pen.line(bx + 1f, -17f, bx - 2f, -10f, 0.9f, INK_WARM, 1f)
        }
    }

    // ---- EDM: DJ + ravers, beams, equaliser ----
    private fun edm() {
        val b = bn(0.48f)
        // light beams
        for (i in 0 until 4) {
            val an = sin(TAU * (t / 4f + i * 0.25f)) * 0.5f
            val x0 = if (i % 2 == 0) 4f else 96f
            pen.line(x0, -25f, x0 + sin(an + (if (i % 2 == 0) 0.5f else -0.5f)) * 38f, 0f, 0.8f, if (i % 2 == 0) INK_ACCENT else INK_HOT, 0.45f)
        }
        // DJ
        val l = sw(0.96f); val rr = sw(0.96f, 0.5f)
        val up = max(0f, sin(TAU * t / 8f)) // every few bars hands go up
        val dj = fig(
            50f, lean = 3f * l, tilt = 8f * l, jump = 0.0f,
            a1 = lp(52f + 12f * l, 165f, up), e1 = lp(-12f, 10f, up), a2 = lp(52f + 12f * rr, 150f, up), e2 = lp(-12f, 10f, up),
            t1 = -8f, k1 = 6f + 6f * b, t2 = 8f, k2 = 6f + 6f * b, seed = 61
        )
        // headphones
        pen.line(dj.cx - 2.9f, dj.cy + 0.3f, dj.cx - 2.9f, dj.cy - 0.3f, 1.3f, INK_ACCENT, 1f)
        pen.line(dj.cx + 2.9f, dj.cy + 0.3f, dj.cx + 2.9f, dj.cy - 0.3f, 1.3f, INK_ACCENT, 1f)
        pen.line(dj.cx - 2.7f, dj.cy - 1f, dj.cx, dj.cy - 3.2f, 0.6f, INK_ACCENT, 1f); pen.line(dj.cx, dj.cy - 3.2f, dj.cx + 2.7f, dj.cy - 1f, 0.6f, INK_ACCENT, 1f)
        // deck with two spinning platters
        pen.line(38f, -8.2f, 62f, -8.2f, 2.4f, INK_BODY, 0.95f)
        for (side in 0..1) {
            val cx = if (side == 0) 43.5f else 56.5f
            val an = t * 6f * (if (side == 0) 1f else -1f)
            pen.oval(cx, -9.6f, 3.0f, 1.0f, 0.5f, INK_COOL, 1f)
            pen.dot(cx + cos(an) * 2.0f, -9.6f + sin(an) * 0.65f, 0.4f, INK_WARM, 1f)
        }
        // equaliser bars at the DJ's feet
        for (i in 0 until 9) {
            val h = 1.2f + 4.5f * abs(sin(t * (2.2f + hash01(i, 4) * 2.4f) + i))
            val x = 32f + i * 4.5f
            pen.line(x, -1.2f, x, -1.2f - h, 1.4f, if (i % 2 == 0) INK_ACCENT else INK_HOT, 0.9f)
        }
        // ravers
        for (side in 0..1) {
            val x = if (side == 0) 20f else 80f
            val face = if (side == 0) 1f else -1f
            val j2 = bn(0.48f, side * 0.5f)
            val r = fig(
                x, face = face, jump = 3.0f * j2, lean = 3f, tilt = 8f * sw(0.96f, side * 0.5f),
                a1 = 150f + 20f * sw(0.48f, side * 0.5f), e1 = 14f, a2 = 130f - 20f * sw(0.48f, side * 0.5f), e2 = 14f,
                t1 = -10f, k1 = 14f * j2, t2 = 10f, k2 = 14f * j2, seed = 62 + side
            )
            for (h in 0..1) { // glow sticks
                val hx = if (h == 0) r.ahx else r.bhx; val hy = if (h == 0) r.ahy else r.bhy
                pen.line(hx, hy, hx + sin(t * 5f + h) * 1.6f, hy - 3.2f, 0.9f, if (h == 0) INK_GREEN else INK_HOT, 1f)
            }
        }
        // confetti
        for (i in 0 until 9) {
            val p = fr(t * 0.5f + i * 0.11f)
            pen.dot(8f + hash01(i, 7) * 84f + sin(p * 8f + i) * 2f, -25f + p * 25f, 0.5f, pal(i), 1f - p * 0.6f)
        }
    }

    // ---- pop: synchronised choreography, changes move every 8 beats ----
    private fun pop() {
        val beat = t / 0.5f
        val mv = (floor(beat / 8f).toInt()) % 4
        val q = fr(beat)
        val dd = abs(sin(PI.toFloat() * q))
        for (i in 0 until 3) {
            val x = 30f + i * 20f
            val lead = i == 1
            val face0 = if (i == 2) -1f else 1f
            val ph = if (lead) 0f else 0.08f
            val sd = sin(TAU * beat * 0.5f + ph)            // slow side-to-side
            val pump = sin(PI.toFloat() * fr(beat * 0.5f + ph))
            var a1 = 0f; var a2 = 0f; var e1 = 0f; var e2 = 0f; var t1 = -10f; var t2 = 10f; var k1 = 12f * dd; var k2 = 12f * dd; var jmp = 0f; var face = face0; var dx = 0f
            when (mv) {
                0 -> { a1 = 118f + 30f * pump; a2 = -(118f + 30f * (1f - pump)); e1 = 10f; e2 = -10f; jmp = 1.8f * dd }                     // hands up and out, little hops
                1 -> { a1 = 60f + 50f * sd; a2 = -(60f - 50f * sd); e1 = -20f; e2 = 20f; t1 = -16f + 14f * sd; t2 = 16f + 14f * sd; k1 = 10f; k2 = 10f; dx = 4f * sd } // step-touch with swinging arms
                2 -> { val up = sd > 0f; a1 = if (up) 160f else 30f; a2 = if (up) -30f else -160f; e1 = 0f; e2 = 0f; k1 = 14f; k2 = 14f; jmp = 0.8f * dd; face = if (up) face0 else -face0 } // disco point
                else -> { a1 = 38f; e1 = 105f; a2 = -38f; e2 = -105f; t1 = -14f + 10f * sd; t2 = 14f + 10f * sd; k1 = 14f; k2 = 14f; jmp = 0.5f * dd }          // hands on hips, hip sway
            }
            val f = fig(
                x + dx, face = face, jump = jmp, lean = 4f * sd, tilt = 10f * sin(TAU * beat * 0.5f + 1f),
                a1 = a1, e1 = e1, a2 = a2, e2 = e2, t1 = t1, k1 = k1, t2 = t2, k2 = k2, sing = if (lead) 0.4f + 0.6f * dd else 0f, seed = 71 + i
            )
            if (lead && mv != 0) mic(f.ahx, f.ahy - 0.6f, 25f, face)
        }
        for (i in 0 until 6) twinkle(12f + hash01(i, 11) * 76f, -4f - hash01(i, 12) * 20f, 2.0f, hash01(i, 13), if (i % 2 == 0) INK_WARM else INK_HOT)
        for (i in 0 until 3) {
            val p = fr(t * 0.45f + i / 3f)
            note(18f + i * 32f, -8f - p * 15f, 1.2f, INK_ACCENT, sin(PI.toFloat() * p))
        }
    }

    // ---- bhangra: dhol player + dancers ----
    private fun bhangra() {
        val b = bn(0.3f); val beat = sw(0.6f)
        // dhol player
        val hit1 = max(0f, sw(0.3f)); val hit2 = max(0f, sw(0.3f, 0.5f))
        val d = fig(
            22f, face = 1f, lean = 4f * beat, tilt = 10f * beat,
            a1 = 84f + 36f * hit1, e1 = -30f, a2 = 84f + 36f * hit2, e2 = -30f,
            t1 = -10f, k1 = 12f + 6f * b, t2 = 10f, k2 = 12f + 6f * b, seed = 81
        )
        pen.oval(d.hx + 1.6f, d.hy - 1.5f, 2.2f + 0.2f * b, 3.6f, 0.9f, INK_WARM, 1f)
        pen.line(d.hx - 0.6f, d.hy - 5.0f, d.hx + 3.8f, d.hy + 2.0f, 0.4f, INK_HOT, 0.8f)
        turban(d, 1f, INK_HOT)
        // dancers
        for (i in 0 until 2) {
            val x = 52f + i * 26f
            val ph = i * 0.5f
            val s = sw(0.6f, ph)
            val kick = max(0f, sw(0.6f, ph))
            val j2 = bn(0.3f, ph)
            val r = fig(
                x, face = if (i == 0) 1f else -1f, jump = 2.2f * j2, lean = 4f * s, tilt = 12f * s,
                a1 = 138f - 12f * s, e1 = 8f, a2 = -(40f + 14f * s), e2 = 20f,
                t1 = -10f - 30f * kick, k1 = 8f + 40f * kick, t2 = 12f, k2 = 14f, seed = 82 + i, sing = 0.7f
            )
            turban(r, if (i == 0) 1f else -1f, INK_WARM)
            sparkle(r.ahx, r.ahy - 1f, 1.1f * (0.4f + j2), INK_WARM)
        }
        // marigold petals + shoulder-shake shimmer
        for (i in 0 until 12) {
            val p = fr(t * 0.35f + i * 0.083f)
            val x = 6f + hash01(i, 21) * 88f + sin(p * 8f + i) * 3f
            val an = t * 3f + i
            pen.line(x, -25f + p * 25f, x + cos(an) * 1.2f, -25f + p * 25f + sin(an) * 1.2f, 1.2f, if (i % 2 == 0) INK_WARM else INK_HOT, 1f - p * 0.5f)
        }
    }

    // ---- sufi: whirling dervish, harmonium, tabla, moon ----
    private fun sufi() {
        // crescent moon + stars
        crescent(84f, -17f, 4.4f, INK_WARM, 0.95f)
        for (i in 0 until 7) twinkle(8f + hash01(i, 31) * 84f, -3f - hash01(i, 32) * 22f, 1.8f, hash01(i, 33))
        // dervish in the centre
        val spin = t * 3.4f
        val cx = 50f
        val breath = 0.4f * sin(TAU * t / 3f)
        val d = fig(
            cx, face = 1f, jump = 0f, lean = 0f, tilt = -14f,
            a1 = 148f + breath * 4f, e1 = 8f, a2 = -150f - breath * 4f, e2 = -8f,
            t1 = -2f, k1 = 0f, t2 = 2f, k2 = 0f, seed = 91, drawLegs = false
        )
        // skirt: layered rings that open up and widen when spinning, hem dots circle round
        val hem = F - 0.2f
        for (k in 0 until 3) {
            val w = 6.2f + k * 1.4f + 0.7f * sin(spin * 0.5f + k)
            val y = hem - k * 1.2f
            pen.oval(cx, y, w, 1.5f + 0.5f * k * 0.3f, 0.7f, if (k == 1) INK_ACCENT else INK_BODY, 0.9f)
        }
        pen.line(d.hx - 1.5f, d.hy, cx - 7f, hem, 0.7f, INK_BODY, 0.8f); pen.line(d.hx + 1.5f, d.hy, cx + 7f, hem, 0.7f, INK_BODY, 0.8f)
        for (k in 0 until 4) {
            val an = spin + k * TAU / 4f
            pen.dot(cx + cos(an) * 7.2f, hem + sin(an) * 1.6f * 0f - 0.4f + sin(an) * 1.2f, 0.45f, INK_WARM, 0.6f + 0.4f * cos(an))
        }
        // harmonium (left) and tabla (right), both seated
        val pump = sw(0.9f)
        val h = fig(
            20f, floor = F, face = 1f, lean = 4f, tilt = 6f * sw(1.8f),
            a1 = 70f, e1 = 14f + 10f * pump, a2 = 64f, e2 = 20f,
            t1 = 80f, k1 = -80f, t2 = 70f, k2 = -76f, seed = 92
        )
        pen.line(h.hx + 3.6f, -1.8f, h.hx + 11f, -1.8f, 3.2f, INK_WARM, 0.95f)
        pen.line(h.hx + 4f - 0.6f * pump, -3.4f, h.hx + 10.4f, -3.4f, 0.5f, INK_BODY, 0.9f)
        val ta = sw(0.45f); val tb = sw(0.45f, 0.5f)
        val tb2 = fig(
            78f, floor = F, face = -1f, lean = 4f, tilt = 8f * sw(0.9f),
            a1 = 66f + 18f * max(0f, ta), e1 = 8f, a2 = 70f + 18f * max(0f, tb), e2 = 8f,
            t1 = 80f, k1 = -80f, t2 = 70f, k2 = -76f, seed = 93
        )
        pen.oval(tb2.hx - 4.4f, -2.4f, 2.0f, 1.6f, 0.8f, INK_HOT, 1f)
        pen.oval(tb2.hx - 8.4f, -2.4f, 2.4f, 2.0f, 0.8f, INK_WARM, 1f)
        // diya flames floating up
        for (i in 0 until 5) {
            val p = fr(t * 0.18f + i * 0.2f)
            val x = 30f + i * 10f + sin(p * 6f + i) * 2.4f
            val y = -4f - p * 20f
            pen.oval(x, y, 0.7f, 1.2f + 0.3f * sin(t * 9f + i), 0.5f, INK_WARM, sin(PI.toFloat() * p))
            pen.dot(x, y + 0.5f, 0.45f, INK_HOT, sin(PI.toFloat() * p))
        }
    }

    // ---- classical: conductor, violin, cello ----
    private fun classical() {
        val beat = t / 0.8f
        val ph = fr(beat / 4f) * 4f
        // conductor traces a simple four-beat pattern with the baton
        val bx: Float; val by: Float
        when {
            ph < 1f -> { bx = lp(0f, 0f, ph); by = lp(-4f, 5f, sm(ph)) }
            ph < 2f -> { bx = lp(0f, -5f, sm(ph - 1f)); by = lp(5f, 1f, sm(ph - 1f)) }
            ph < 3f -> { bx = lp(-5f, 5f, sm(ph - 2f)); by = lp(1f, 1f, ph - 2f) - 1.5f * sin(PI.toFloat() * (ph - 2f)) }
            else -> { bx = lp(5f, 0f, sm(ph - 3f)); by = lp(1f, -4f, sm(ph - 3f)) }
        }
        val c = fig(
            50f, lean = 2f, tilt = 6f * sw(0.8f), a1 = 100f + by * 6f, e1 = -30f - bx * 3f, a2 = 30f + 20f * sw(1.6f), e2 = 30f,
            t1 = -8f, k1 = 6f, t2 = 8f, k2 = 6f, seed = 101
        )
        pen.line(c.ahx, c.ahy, c.ahx + 5.2f + bx * 0.4f, c.ahy - 3.2f + by * 0.5f, 0.55f, INK_WARM, 1f)
        // violinist (left)
        val bow = sw(0.8f)
        val v = fig(
            22f, face = 1f, lean = -2f + 3f * bow, tilt = -8f + 4f * bow, a1 = 118f + 4f * bow, e1 = 28f, a2 = 60f + 28f * bow, e2 = -50f - 18f * bow,
            t1 = -8f, k1 = 6f, t2 = 8f, k2 = 6f, seed = 102
        )
        pen.line(v.cx + 1.2f, v.cy + 2.4f, v.cx + 7.6f, v.cy + 1.2f, 0.9f, INK_WARM, 1f)
        pen.oval(v.cx + 3.2f, v.cy + 2.5f, 1.8f, 1.1f, 0.6f, INK_WARM, 1f)
        pen.line(v.bhx - 4f, v.bhy - 2.4f, v.bhx + 5f, v.bhy + 1.4f, 0.4f, INK_BODY, 1f)
        // cellist (right), seated
        val s2 = sw(1.0f)
        val ce = fig(
            78f, face = -1f, lean = 6f * s2 * 0.5f, tilt = 6f, a1 = 66f, e1 = 12f, a2 = 62f + 10f * s2, e2 = -30f + 10f * s2,
            t1 = 78f, k1 = -80f, t2 = 66f, k2 = -76f, seed = 103
        )
        pen.oval(ce.hx - 4.6f, -6f, 4.0f, 5.4f, 0.9f, INK_WARM, 1f)
        pen.line(ce.hx - 4.6f, -11.4f, ce.hx - 4.6f, -20f, 0.8f, INK_WARM, 1f)
        pen.line(ce.hx - 9f - 3f * s2, -3f, ce.hx + 0.5f - 3f * s2, -9f, 0.4f, INK_BODY, 1f)
        for (i in 0 until 5) {
            val p = fr(t * 0.3f + i * 0.2f)
            note(14f + i * 18f + sin(p * 5f + i) * 3f, -6f - p * 17f, 1.3f, if (i % 2 == 0) INK_ACCENT else INK_WARM, sin(PI.toFloat() * p))
        }
    }

    // ---- jazz: sax, upright bass, singer, spotlight ----
    private fun jazz() {
        pen.line(50f, -25f, 36f, 0f, 0.8f, INK_WARM, 0.35f); pen.line(50f, -25f, 64f, 0f, 0.8f, INK_WARM, 0.35f)
        val sx = sw(1.8f)
        val s = fig(
            24f, face = 1f, lean = -10f + 8f * sx, tilt = -10f, a1 = 80f, e1 = 22f, a2 = 66f, e2 = 40f,
            t1 = -10f, k1 = 8f, t2 = 10f, k2 = 8f, seed = 111
        )
        // saxophone: long curved tube down from the mouth, bell upturned
        pen.line(s.cx + 1.8f, s.cy + 1.0f, s.hx + 1.5f, s.hy + 0.5f, 1.1f, INK_WARM, 1f)
        pen.line(s.hx + 1.5f, s.hy + 0.5f, s.hx + 4.4f, s.hy + 4.4f, 1.1f, INK_WARM, 1f)
        pen.line(s.hx + 4.4f, s.hy + 4.4f, s.hx + 7.8f, s.hy + 1.4f, 1.1f, INK_WARM, 1f)
        pen.dot(s.hx + 8.2f, s.hy + 0.8f, 1.1f, INK_WARM, 1f)
        // bassist (right)
        val pl = sw(0.9f)
        val bs = fig(
            80f, face = -1f, lean = 3f * pl, tilt = 6f * sw(1.8f), a1 = 84f, e1 = -10f, a2 = 56f + 8f * pl, e2 = 20f,
            t1 = -8f, k1 = 6f, t2 = 8f, k2 = 6f, seed = 112
        )
        pen.oval(bs.hx - 6f, -7.5f, 3.4f, 4.8f, 0.9f, INK_WARM, 1f)
        pen.line(bs.hx - 6f, -12.6f, bs.hx - 6f, -21f, 0.8f, INK_WARM, 1f)
        // singer snapping fingers in the spotlight
        val sn = max(0f, sw(0.9f))
        val si = fig(
            51f, face = 1f, lean = 2f, tilt = 6f * sw(1.8f), a1 = 150f - 8f * sn, e1 = 20f, a2 = 66f, e2 = 80f,
            t1 = -8f, k1 = 6f, t2 = 8f, k2 = 6f, sing = 0.4f + 0.5f * abs(sw(0.6f)), seed = 113
        )
        mic(si.bhx, si.bhy, 25f, 1f)
        pen.line(si.cx - 3f, si.cy - 2.4f, si.cx + 3f, si.cy - 2.4f, 1.1f, INK_BODY, 1f) // hat brim
        pen.line(si.cx - 1.6f, si.cy - 2.4f, si.cx - 1.6f, si.cy - 3.8f, 1.0f, INK_BODY, 1f)
        if (sn > 0.9f) burst(si.ahx, si.ahy - 1.4f, 1.6f, INK_WARM, 1f, 6)
        for (i in 0 until 5) {
            val p = fr(t * 0.3f + i * 0.2f)
            note(28f + i * 11f + sin(p * 5f + i) * 3f, -5f - p * 19f, 1.3f, INK_WARM, sin(PI.toFloat() * p))
        }
        // smoke wisp
        for (i in 0 until 3) {
            val p = fr(t * 0.2f + i * 0.33f)
            pen.oval(46f + sin(p * 7f) * 4f + i * 4f, -14f - p * 10f, 2f + p * 2f, 0.9f + p, 0.4f, INK_BODY, (1f - p) * 0.35f)
        }
    }

    // ---- country: picker on a hay bale, line-dancer, tumbleweed ----
    private fun country() {
        // sun
        pen.ring(82f, -18f, 3.4f, 0.8f, INK_WARM, 0.9f)
        for (i in 0 until 8) { val an = TAU * i / 8f + t * 0.3f; pen.line(82f + cos(an) * 4.8f, -18f + sin(an) * 4.8f, 82f + cos(an) * 6.2f, -18f + sin(an) * 6.2f, 0.6f, INK_WARM, 0.9f) }
        // fence
        for (i in 0 until 6) pen.line(8f + i * 17f, F, 8f + i * 17f, -4.5f, 0.8f, INK_BODY, 0.45f)
        pen.line(4f, -1.6f, 98f, -1.6f, 0.6f, INK_BODY, 0.4f); pen.line(4f, -3.6f, 98f, -3.6f, 0.6f, INK_BODY, 0.4f)
        // hay bale + picker
        pen.line(20f, -2.8f, 36f, -2.8f, 5.4f, INK_WARM, 0.9f)
        val tap = max(0f, sw(0.5f))
        val g = fig(
            28f, floor = -2.4f, face = 1f, lean = 3f, tilt = 5f * sw(1f), a1 = 74f + 8f * sw(0.25f), e1 = 14f, a2 = 66f, e2 = -16f,
            t1 = 82f, k1 = -82f + 20f * tap, t2 = 74f, k2 = -74f, seed = 121
        )
        pen.oval(g.hx + 2.8f, g.hy - 1.8f, 3.2f, 2.0f, 0.9f, INK_HOT, 1f)
        pen.line(g.hx + 5.2f, g.hy - 2.4f, g.hx + 14f, g.hy - 7.8f, 0.8f, INK_BODY, 1f)
        pen.line(g.cx - 3.8f, g.cy - 2.2f, g.cx + 3.8f, g.cy - 2.2f, 1.0f, INK_BODY, 1f) // hat brim
        pen.line(g.cx - 2f, g.cy - 2.2f, g.cx - 1.4f, g.cy - 4.6f, 0.9f, INK_BODY, 1f); pen.line(g.cx + 2f, g.cy - 2.2f, g.cx + 1.4f, g.cy - 4.6f, 0.9f, INK_BODY, 1f)
        pen.line(g.cx - 1.4f, g.cy - 4.6f, g.cx + 1.4f, g.cy - 4.6f, 0.9f, INK_BODY, 1f)
        // line dancer: stomp, stomp, hat tip
        val st = sw(0.8f)
        val k = max(0f, st)
        val d = fig(
            62f, face = -1f, lean = 2f, tilt = 6f * st, a1 = lp(10f, 140f, sm(fr(t / 3.2f) * 4f - 3f)), e1 = 40f, a2 = 12f, e2 = 40f,
            t1 = -8f - 26f * k, k1 = 8f + 40f * k, t2 = 10f, k2 = 6f, jump = 0.6f * bn(0.4f), seed = 122
        )
        pen.line(d.cx - 3.8f, d.cy - 2.2f, d.cx + 3.8f, d.cy - 2.2f, 1.0f, INK_BODY, 1f)
        pen.line(d.cx - 2f, d.cy - 2.2f, d.cx - 1.4f, d.cy - 4.6f, 0.9f, INK_BODY, 1f); pen.line(d.cx + 2f, d.cy - 2.2f, d.cx + 1.4f, d.cy - 4.6f, 0.9f, INK_BODY, 1f)
        pen.line(d.cx - 1.4f, d.cy - 4.6f, d.cx + 1.4f, d.cy - 4.6f, 0.9f, INK_BODY, 1f)
        if (k > 0.9f) { pen.line(d.afx - 2f, F, d.afx + 2f, F, 0.5f, INK_BODY, 0.6f) }
        // tumbleweed rolls past
        val p = fr(t / 9f)
        val tx = lp(-8f, 108f, p)
        val an = tx * 0.5f
        val ty = -2.4f - abs(sin(tx * 0.35f)) * 1.4f
        for (k in 0 until 4) {
            val aa = an + k * PI.toFloat() / 4f
            pen.line(tx + cos(aa) * 2.5f, ty + sin(aa) * 2.5f, tx - cos(aa) * 2.5f, ty - sin(aa) * 2.5f, 0.45f, INK_WARM, 0.9f)
        }
        pen.ring(tx, ty, 1.7f, 0.4f, INK_WARM, 0.8f)
    }

    // ---- latin: salsa couple, maracas, bongos ----
    private fun latin() {
        val beat = t / 0.5f
        val s = sin(PI.toFloat() * beat) // side-to-side step
        val sp = fr(t / 4f)             // every 4 s the lady spins under the lead's arm
        val twirl = sm(sp * 6f - 4.5f) * (1f - sm(sp * 6f - 5.5f))
        // lead (left)
        val l = fig(
            44f + 2f * s, face = 1f, lean = 4f * s, tilt = -4f * s, a1 = 112f - twirl * 30f, e1 = -16f, a2 = 40f, e2 = 60f,
            t1 = -10f + 14f * s, k1 = 10f, t2 = 10f + 14f * s, k2 = 10f, seed = 131
        )
        // lady (right) with a flared skirt that opens up on the spin
        val ladyX = 58f + 2f * s
        val flare = 3.6f + 2.4f * twirl + 0.6f * abs(s)
        val ld = fig(
            ladyX, face = -1f, lean = 3f * s, tilt = 6f * s, a1 = 120f - twirl * 40f + 24f, e1 = -10f, a2 = 60f, e2 = 40f,
            t1 = -10f + 12f * s, k1 = 12f, t2 = 10f + 12f * s, k2 = 12f, seed = 132, drawLegs = false
        )
        pen.line(ld.hx, ld.hy, ladyX - flare - 0.6f, F - 0.8f, 0.8f, INK_HOT, 1f); pen.line(ld.hx, ld.hy, ladyX + flare + 0.6f, F - 0.8f, 0.8f, INK_HOT, 1f)
        pen.oval(ladyX, F - 0.8f, flare + 0.6f, 1.2f, 0.8f, INK_HOT, 1f)
        pen.line(ladyX + sin(t * 9f) * flare * 0.8f, F - 1.0f, ladyX + sin(t * 9f) * flare * 0.5f, ld.hy + 1.0f, 0.4f, INK_HOT, 0.5f * twirl)
        // maraca shaker (left) and conga (right)
        val m = sw(0.25f)
        val mr = fig(
            16f, face = 1f, jump = 0.8f * bn(0.5f), lean = 3f, tilt = 8f * s, a1 = 130f + 22f * m, e1 = 10f, a2 = 120f - 22f * m, e2 = 10f,
            t1 = -10f, k1 = 10f, t2 = 10f, k2 = 10f, seed = 133
        )
        pen.dot(mr.ahx, mr.ahy - 1.2f, 1.1f, INK_WARM, 1f); pen.dot(mr.bhx, mr.bhy - 1.2f, 1.1f, INK_HOT, 1f)
        val h1 = max(0f, sw(0.25f)); val h2 = max(0f, sw(0.25f, 0.5f))
        val cg = fig(
            86f, face = -1f, lean = 3f, tilt = 8f * s, a1 = 70f + 30f * h1, e1 = -10f, a2 = 72f + 30f * h2, e2 = -10f,
            t1 = -10f, k1 = 10f, t2 = 10f, k2 = 10f, seed = 134
        )
        pen.oval(cg.hx - 4f, -8.2f, 2.2f, 0.8f, 0.8f, INK_WARM, 1f); pen.line(cg.hx - 6.2f, -8.2f, cg.hx - 5.2f, -1.4f, 0.8f, INK_WARM, 1f); pen.line(cg.hx - 1.8f, -8.2f, cg.hx - 2.8f, -1.4f, 0.8f, INK_WARM, 1f)
        for (i in 0 until 9) { // flame sparks / rose petals
            val p = fr(t * 0.4f + i * 0.111f)
            pen.dot(10f + hash01(i, 41) * 80f + sin(p * 7f + i) * 2f, -2f - p * 22f, 0.5f, if (i % 2 == 0) INK_HOT else INK_WARM, 1f - p)
        }
        heartsRise(51f, 14f, -16f, -25f, 2, 0.3f, 0.9f)
    }

    // ---- reggae: sun, palm, swaying friends ----
    private fun reggae() {
        val sunY = -15f - 1.5f * sin(TAU * t / 12f)
        pen.ring(48f, sunY, 4.2f, 1.0f, INK_WARM, 0.95f)
        for (i in 0 until 12) {
            val an = TAU * i / 12f + t * 0.25f
            val r1 = 5.6f; val r2 = 7.0f + 0.7f * sin(t * 2f + i)
            pen.line(48f + cos(an) * r1, sunY + sin(an) * r1, 48f + cos(an) * r2, sunY + sin(an) * r2, 0.7f, INK_WARM, 0.85f)
        }
        // palm tree
        val sway = sin(TAU * t / 3.5f) * 1.6f
        pen.line(92f, F, 90f + sway * 0.4f, -17f, 1.6f, INK_BODY, 0.7f)
        for (i in 0 until 5) {
            val an = -PI.toFloat() * (0.1f + 0.2f * i) + sway * 0.05f
            pen.line(90f + sway * 0.4f, -17f, 90f + sway * 0.4f + cos(an) * 8f, -17f - sin(an) * 4f + 2.6f, 0.9f, INK_GREEN, 1f)
        }
        // two friends swaying, one with a guitar skank
        val sx = sw(1.8f)
        val a = fig(
            20f, face = 1f, lean = 6f * sx, tilt = -8f * sx, a1 = 16f + 20f * sx, e1 = 20f, a2 = -14f - 20f * sx, e2 = 30f,
            t1 = -12f + 12f * sx, k1 = 10f, t2 = 12f + 12f * sx, k2 = 10f, seed = 141
        )
        for (i in 0 until 5) pen.line(a.cx - 2f + i * 1.0f, a.cy - 2.4f, a.cx - 3f + i * 1.5f + sin(t * 2f + i) * 0.5f, a.cy + 4f, 0.5f, INK_BODY, 0.9f) // dreadlocks
        val up = max(0f, sw(0.6f))
        val b = fig(
            70f, face = -1f, lean = 4f * sx, tilt = 6f * sx, a1 = 70f, e1 = 12f, a2 = 62f + 20f * up, e2 = -40f * up,
            t1 = -12f + 10f * sx, k1 = 10f, t2 = 12f + 10f * sx, k2 = 10f, seed = 142
        )
        pen.oval(b.hx - 3.2f, b.hy - 0.5f, 3.2f, 2.0f, 0.9f, INK_GREEN, 1f); pen.line(b.hx - 5.4f, b.hy - 1.4f, b.hx - 14f, b.hy - 8f, 0.8f, INK_BODY, 1f)
        // one-love heart + bubbles
        pen.heart(33f, -20f + 1.2f * sin(t * 2f), 2.1f + 0.3f * bn(0.9f), INK_HOT, 0.95f)
        for (i in 0 until 6) {
            val p = fr(t * 0.2f + i / 6f)
            pen.ring(12f + hash01(i, 51) * 76f + sin(p * 6f + i) * 2f, -2f - p * 22f, 0.8f + hash01(i, 52), 0.35f, INK_COOL, sin(PI.toFloat() * p) * 0.8f)
        }
    }

    // ---- chill / lo-fi: headphones, mug, cat, moon ----
    private fun chill() {
        crescent(84f, -17f, 4.2f, INK_WARM, 0.9f)
        for (i in 0 until 8) twinkle(8f + hash01(i, 61) * 84f, -3f - hash01(i, 62) * 22f, 1.6f, hash01(i, 63), INK_BODY)
        val nod = sw(1.4f)
        val f = fig(
            38f, floor = F, face = 1f, lean = 6f + 2f * nod, tilt = 10f * nod, a1 = 66f, e1 = 20f, a2 = 56f, e2 = 40f,
            t1 = 84f, k1 = -84f, t2 = 80f, k2 = -80f, seed = 151
        )
        // headphones
        pen.line(f.cx - 2.9f, f.cy + 0.2f, f.cx - 2.9f, f.cy - 0.4f, 1.4f, INK_ACCENT, 1f); pen.line(f.cx + 2.9f, f.cy + 0.2f, f.cx + 2.9f, f.cy - 0.4f, 1.4f, INK_ACCENT, 1f)
        pen.line(f.cx - 2.8f, f.cy - 0.8f, f.cx, f.cy - 3.3f, 0.6f, INK_ACCENT, 1f); pen.line(f.cx, f.cy - 3.3f, f.cx + 2.8f, f.cy - 0.8f, 0.6f, INK_ACCENT, 1f)
        // mug with steam
        pen.ring(f.bhx + 1.2f, f.bhy - 0.4f, 1.0f, 0.5f, INK_WARM, 1f)
        for (i in 0 until 2) {
            val p = fr(t * 0.5f + i * 0.5f)
            pen.oval(f.bhx + 1.2f + sin(p * 6f) * 0.8f, f.bhy - 2f - p * 5f, 0.4f, 0.9f, 0.4f, INK_BODY, (1f - p) * 0.8f)
        }
        // cat: tail swishing, ears twitching, blink
        val cx = 66f
        val tail = sin(TAU * t / 1.8f)
        pen.oval(cx, -3.2f, 4.2f, 2.8f, 0.9f, INK_BODY, 0.95f)
        pen.ring(cx - 4.4f, -6.2f, 2.2f, 0.9f, INK_BODY, 0.95f)
        pen.line(cx - 6f, -7.8f, cx - 6.2f, -10.2f, 0.7f, INK_BODY, 0.95f); pen.line(cx - 6.2f, -10.2f, cx - 4.4f, -8.2f, 0.7f, INK_BODY, 0.95f)
        pen.line(cx - 2.8f, -8f, cx - 2.7f, -10.4f + 0.4f * sw(2f), 0.7f, INK_BODY, 0.95f); pen.line(cx - 2.7f, -10.4f, cx - 4.4f, -8.2f, 0.7f, INK_BODY, 0.95f)
        pen.line(cx + 3.8f, -2.6f, cx + 8.4f + tail * 1f, -5f + tail * 2f, 0.8f, INK_BODY, 0.95f)
        pen.line(cx + 8.4f + tail, -5f + tail * 2f, cx + 10.6f + tail * 2f, -9f + tail, 0.8f, INK_BODY, 0.95f)
        if (fr(t / 3.1f) > 0.05f) { pen.dot(cx - 5.1f, -6.4f, 0.3f, INK_BODY, 1f); pen.dot(cx - 3.7f, -6.4f, 0.3f, INK_BODY, 1f) }
        for (i in 0 until 3) { val p = fr(t * 0.2f + i / 3f); note(46f + i * 6f, -8f - p * 13f, 1.2f, INK_ACCENT, sin(PI.toFloat() * p) * 0.9f) }
        // little "z"-like floating hearts for the cat
        heartsRise(60f, 4f, -11f, -19f, 1, 0.2f, 0.7f)
    }

    // ---- sad: umbrella in the rain, cracked heart ----
    private fun sad() {
        val sx = 50f
        val droop = sw(3f)
        val p = fig(
            sx, face = 1f, lean = 12f, tilt = 22f + 2f * droop, a1 = 28f, e1 = 30f, a2 = 130f, e2 = 30f,
            t1 = -4f, k1 = 2f, t2 = 4f, k2 = 2f, seed = 161
        )
        // umbrella held over the head (canopy arc built from lines)
        val ux = p.bhx; val uy = p.bhy - 3f
        pen.line(p.bhx, p.bhy, ux, uy, 0.6f, INK_BODY, 1f)
        for (i in 0 until 9) {
            val a0 = PI.toFloat() * i / 9f; val a1 = PI.toFloat() * (i + 1) / 9f
            pen.line(ux - cos(a0) * 8.5f, uy - sin(a0) * 3.4f, ux - cos(a1) * 8.5f, uy - sin(a1) * 3.4f, 0.9f, INK_COOL, 1f)
        }
        pen.line(ux - 8.5f, uy, ux + 8.5f, uy, 0.7f, INK_COOL, 1f)
        // a far-away second figure walking off
        val w = fr(t / 14f)
        walker(lp(96f, 74f, w), -1f, t * 1.3f, ink = INK_BODY)
        // rain
        for (i in 0 until 16) {
            val q = fr(t * 1.4f + i * 0.0625f + hash01(i, 71) * 0.3f)
            val x = 4f + hash01(i, 72) * 92f
            val y = -25f + q * 25f
            if (abs(x - ux) < 8.6f && y > uy - 5f && y < uy) continue
            pen.line(x, y, x - 0.7f, y + 1.8f, 0.4f, INK_COOL, 0.9f)
            if (q > 0.93f) pen.oval(x, F - 0.2f, 1.6f * (q - 0.93f) * 14f, 0.5f * (q - 0.93f) * 14f, 0.35f, INK_COOL, 1f - (q - 0.93f) * 14f)
        }
        // cracked heart drifting up
        val h = fr(t / 6f)
        val hx = 22f; val hy = lp(-6f, -22f, h)
        pen.heart(hx, hy, 2.0f, INK_HOT, sin(PI.toFloat() * h))
        pen.line(hx - 0.2f, hy - 1.6f, hx + 0.6f, hy - 0.4f, 0.4f, INK_BODY, sin(PI.toFloat() * h)); pen.line(hx + 0.6f, hy - 0.4f, hx - 0.4f, hy + 0.8f, 0.4f, INK_BODY, sin(PI.toFloat() * h))
    }

    // ------------------------------------------------------------------------------------------------- ambient
    /**
     * Soft particles over the whole player (hearts for love songs, sparks for rock, rain for sad ones ...).
     * Coordinates here are 0..100 across and 0..[h] down, in the same units as the pen is scaled for.
     */
    fun ambient(kind: StickKind, h: Float, strength: Float) {
        if (strength <= 0.01f) return
        val n = 16
        for (i in 0 until n) {
            val speed: Float; val rise: Boolean
            when (kind) {
                StickKind.COUPLE, StickKind.POP, StickKind.CLASSICAL, StickKind.JAZZ, StickKind.CHILL, StickKind.REGGAE, StickKind.ROCK, StickKind.SUFI, StickKind.COUNTRY -> { speed = 0.045f + hash01(i, 1) * 0.04f; rise = true }
                else -> { speed = 0.06f + hash01(i, 1) * 0.06f; rise = false }
            }
            val ph = hash01(i, 2)
            val p = fr(t * speed + ph)
            val x = 4f + hash01(i, 3) * 92f + sin(t * (0.5f + hash01(i, 4)) + i * 3f) * (2f + 3f * hash01(i, 5))
            val y = if (rise) h * (1.04f - 1.08f * p) else h * (-0.04f + 1.08f * p)
            val fade = (sin(PI.toFloat() * p)).coerceIn(0f, 1f) * strength * 0.55f
            val sz = 0.8f + hash01(i, 6) * 1.1f
            when (kind) {
                StickKind.COUPLE -> pen.heart(x, y, 1.6f * sz, if (i % 3 == 0) INK_WARM else INK_HOT, fade)
                StickKind.POP -> if (i % 2 == 0) sparkle(x, y, 1.5f * sz, INK_WARM, fade) else note(x, y, 1.1f * sz, INK_ACCENT, fade)
                StickKind.CLASSICAL, StickKind.JAZZ -> note(x, y, 1.2f * sz, if (i % 2 == 0) INK_ACCENT else INK_WARM, fade)
                StickKind.ROCK -> pen.dot(x, y, 0.45f * sz, if (i % 2 == 0) INK_WARM else INK_HOT, fade * 1.2f)
                StickKind.RAP -> sparkle(x, y, 1.3f * sz, INK_WARM, fade * (0.5f + 0.5f * sin(t * 4f + i)))
                StickKind.DANCE, StickKind.LATIN -> { val an = t * 4f + i; pen.line(x, y, x + cos(an) * 1.5f * sz, y + sin(an) * 1.5f * sz, 0.9f, pal(i), fade * 1.4f) }
                StickKind.BHANGRA -> { val an = t * 3f + i; pen.line(x, y, x + cos(an) * 1.4f, y + sin(an) * 1.4f, 1.2f, if (i % 2 == 0) INK_WARM else INK_HOT, fade * 1.4f) }
                StickKind.SUFI -> pen.dot(x, y, 0.55f * sz * (0.6f + 0.4f * sin(t * 3f + i)), INK_WARM, fade * 1.2f)
                StickKind.COUNTRY, StickKind.REGGAE -> pen.dot(x, y, 0.5f * sz * (0.6f + 0.6f * abs(sin(t * 2f + i))), if (i % 2 == 0) INK_WARM else INK_GREEN, fade * 1.2f)
                StickKind.CHILL -> pen.dot(x, y, 0.5f * sz * (0.5f + 0.5f * abs(sin(t * 1.2f + i))), INK_WARM, fade * 1.3f)
                StickKind.MISHAP -> pen.dot(x, y, 0.5f * sz * (0.6f + 0.6f * abs(sin(t * 2f + i))), pal(i), fade * 1.2f)
                StickKind.SAD -> { val yy = h * (-0.04f + 1.08f * fr(t * 0.8f + ph)); pen.line(x, yy, x - 0.5f, yy + 1.6f, 0.35f, INK_COOL, strength * 0.5f) }
            }
        }
    }
}
