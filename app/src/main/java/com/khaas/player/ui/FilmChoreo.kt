package com.khaas.player.ui

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/**
 * The choreography of the About film (pure maths, no Compose): two stick fighters on a rain-soaked rooftop.
 * Every fighter is a skeleton of 10 angles; keyframes blend between named poses, the feet are snapped to the floor
 * (unless the fighter is in the air), and nothing is stored or pre-rendered: the frame is computed from the clock.
 *
 * Units: 1 unit = about a third of a fighter's height. x runs right, y runs DOWN, the roof is y = 0. Times are in seconds.
 */
internal object Film {
    const val LOOP = 17f

    // pose = [lean, head, frontArm upper, lower, backArm upper, lower, frontLeg upper, lower, rearLeg upper, lower]
    // Limb angles: 0 = hanging straight down, +90 = pointing forward, 180 = straight up, negative = backwards.
    private val POSES = arrayOf(
        floatArrayOf(10f, 0f, 55f, 145f, 25f, 160f, 40f, 5f, -35f, -5f),        // 0 STANCE  (guard up)
        floatArrayOf(-6f, 4f, 100f, 185f, 15f, 40f, 25f, 0f, -25f, 0f),         // 1 TAUNT   (come on!)
        floatArrayOf(38f, -10f, 70f, 120f, 40f, 110f, 80f, -20f, 60f, -30f),    // 2 DUCK
        floatArrayOf(25f, -5f, 90f, 90f, 30f, 150f, 55f, -5f, -50f, -50f),      // 3 PUNCH
        floatArrayOf(15f, 0f, 20f, 40f, 30f, 150f, 70f, -10f, -40f, -30f),      // 4 WIND    (wind-up)
        floatArrayOf(-8f, 6f, 160f, 175f, 20f, 150f, 40f, 0f, -45f, -45f),      // 5 UPPER   (uppercut)
        floatArrayOf(-32f, -22f, -70f, -130f, -40f, -110f, 20f, -20f, -20f, -40f), // 6 HIT
        floatArrayOf(-58f, 10f, 120f, 130f, -60f, -90f, 95f, 95f, 20f, -80f),   // 7 FLYKICK
        floatArrayOf(-10f, 0f, 100f, 100f, -100f, -100f, 92f, 92f, -10f, -5f),  // 8 SPIN    (side kick, arms out)
        floatArrayOf(0f, 0f, 40f, 60f, -40f, -60f, 15f, 10f, -15f, -10f),       // 9 KO
        floatArrayOf(5f, 0f, 95f, 178f, 20f, 60f, 28f, 0f, -28f, 0f),           // 10 WIPE   (thumb across the nose)
        floatArrayOf(30f, -5f, 60f, 100f, 30f, 80f, 75f, -15f, -60f, -30f),     // 11 LAND   (crouch)
        floatArrayOf(-20f, 0f, 140f, 150f, -50f, -80f, 80f, 20f, 10f, -60f)     // 12 JUMP
    )
    const val STANCE = 0; const val TAUNT = 1; const val DUCK = 2; const val PUNCH = 3; const val WIND = 4; const val UPPER = 5
    const val HIT = 6; const val FLYKICK = 7; const val SPIN = 8; const val KO = 9; const val WIPE = 10; const val LAND = 11; const val JUMP = 12
    const val WALK = 100; const val RUN = 101

    class Key(val t: Float, val pose: Int, val x: Float, val air: Float = 0f, val rot: Float = 0f)

    private fun k(t: Float, pose: Int, x: Float, air: Float = 0f, rot: Float = 0f) = Key(t, pose, x, air, rot)

    val HERO = arrayOf(
        k(0f, WALK, -8f), k(2.2f, WALK, -3.4f), k(2.7f, STANCE, -3.2f), k(3.6f, STANCE, -3.2f),
        k(3.9f, DUCK, -3.3f), k(4.4f, DUCK, -3.3f), k(4.6f, WIND, -3.0f), k(4.8f, UPPER, -2.3f), k(4.95f, UPPER, -2.3f),
        k(5.5f, STANCE, -2.2f), k(6.3f, WALK, -1.3f), k(6.6f, LAND, -1.1f), k(6.95f, JUMP, -0.9f, 0.9f, -5f),
        k(7.45f, SPIN, -0.6f, 1.8f, -15f), k(7.65f, SPIN, -0.6f, 1.85f, -15f),
        k(8.3f, JUMP, -1.5f, 2.0f, -200f), k(8.9f, LAND, -2.0f, 0f, -360f), k(8.9001f, LAND, -2.0f, 0f, 0f),
        k(9.4f, STANCE, -2.0f), k(9.9f, WIPE, -2.0f), k(10.7f, WIPE, -2.0f),
        k(11.0f, WALK, -2.0f), k(14.5f, WALK, -9.0f), k(17f, WALK, -9.0f)
    )
    val VILLAIN = arrayOf(
        k(0f, STANCE, 4.2f), k(1.1f, STANCE, 4.2f), k(1.4f, TAUNT, 4.2f), k(2.6f, TAUNT, 4.2f),
        k(2.9f, STANCE, 4.2f), k(3.0f, RUN, 4.0f), k(3.7f, RUN, -0.4f), k(3.95f, PUNCH, -0.9f), k(4.4f, PUNCH, -0.9f),
        k(4.7f, STANCE, -0.9f), k(4.8f, HIT, -0.9f), k(4.95f, HIT, -0.9f, 0.15f, -5f),
        k(5.4f, HIT, 1.8f, 2.0f, -200f), k(5.9f, LAND, 3.3f, 0f, -360f), k(5.9001f, LAND, 3.3f, 0f, 0f),
        k(6.4f, STANCE, 3.6f), k(6.7f, LAND, 3.6f), k(6.95f, JUMP, 3.3f, 0.9f, 5f),
        k(7.45f, FLYKICK, 2.7f, 1.8f, 5f), k(7.65f, FLYKICK, 2.7f, 1.85f, 5f),
        k(8.1f, HIT, 5.2f, 1.6f, -90f), k(8.4f, HIT, 6.7f, 1.0f, -130f), k(8.7f, KO, 7.4f, 0f, -90f),
        k(11.2f, KO, 7.5f, 0f, -90f), k(11.35f, HIT, 7.6f, 0.3f, -90f), k(11.9f, HIT, 10.5f, 3.2f, -300f), k(17f, HIT, 10.5f, 3.2f, -300f)
    )

    /** Big moments: time, x, height above the roof, strength. Each one gets a burst, a ring, a camera kick and a quick flash. */
    val IMPACTS = arrayOf(
        floatArrayOf(4.8f, -1.6f, 2.6f, 1.0f),     // the uppercut
        floatArrayOf(7.55f, 0.9f, 2.2f, 1.6f),     // the mid-air kick clash
        floatArrayOf(8.4f, 6.7f, 1.2f, 1.0f)       // the crate
    )
    const val CRATE_T = 8.4f
    const val BOOM_T = 11.2f
    const val BOOM_X = 5.4f
    const val CRATE_X = 6.8f
    const val BARREL_X = 5.4f
    const val KO_FROM = 8.8f
    const val TURN_T = 11.15f

    class Fighter {
        val pose = FloatArray(10)
        var x = 0f; var air = 0f; var rot = 0f
        /** hip, shoulder, head, front elbow/hand, back elbow/hand, front knee/foot, rear knee/foot: 11 points as x,y pairs. */
        val j = FloatArray(22)
    }
    const val J_HIP = 0; const val J_SH = 1; const val J_HEAD = 2; const val J_FE = 3; const val J_FH = 4
    const val J_BE = 5; const val J_BH = 6; const val J_FK = 7; const val J_FF = 8; const val J_RK = 9; const val J_RF = 10

    fun clamp01(x: Float) = if (x < 0f) 0f else if (x > 1f) 1f else x
    fun smooth(x: Float): Float { val c = clamp01(x); return c * c * (3f - 2f * c) }
    fun lerp(a: Float, b: Float, k: Float) = a + (b - a) * k
    private fun rad(d: Float) = d * 0.017453292f
    private fun phase(x: Float) = abs(x) * 2.1f

    private fun walk(ph: Float): FloatArray {
        val s = sin(ph); val c = cos(ph); val fl = 32f * s; val rl = -32f * s
        return floatArrayOf(6f, 0f, -26f * s, -26f * s + 25f, 26f * s, 26f * s + 25f, fl, fl - 35f * maxOf(0f, c), rl, rl - 35f * maxOf(0f, -c))
    }
    private fun run(ph: Float): FloatArray {
        val s = sin(ph); val c = cos(ph); val fl = 55f * s; val rl = -55f * s
        return floatArrayOf(28f, 0f, -60f * s, -60f * s + 80f, 60f * s, 60f * s + 80f, fl, fl - 70f * maxOf(0f, c), rl, rl - 70f * maxOf(0f, -c))
    }
    private fun resolve(pose: Int, ph: Float): FloatArray = when (pose) { WALK -> walk(ph); RUN -> run(ph); else -> POSES[pose] }

    /** Where this fighter is, and what it is doing, at time [t]. */
    fun sample(keys: Array<Key>, t: Float, f: Fighter) {
        val last = keys[keys.size - 1]
        if (t >= last.t) {
            f.x = last.x; f.air = last.air; f.rot = last.rot
            resolve(last.pose, phase(f.x)).copyInto(f.pose)
            return
        }
        var i = 0
        while (keys[i + 1].t <= t) i++
        val a = keys[i]; val b = keys[i + 1]
        val u = (t - a.t) / (b.t - a.t); val e = smooth(u)
        val travelling = a.pose >= WALK || b.pose >= WALK            // walking and running move at a steady pace
        f.x = lerp(a.x, b.x, if (travelling) u else e)
        f.air = lerp(a.air, b.air, e)
        f.rot = lerp(a.rot, b.rot, e)
        val ph = phase(f.x)
        val pa = resolve(a.pose, ph); val pb = resolve(b.pose, ph)
        for (n in 0 until 10) f.pose[n] = lerp(pa[n], pb[n], e)
    }

    fun heroFacing(t: Float) = if (t >= TURN_T) -1f else 1f

    private fun limb(o: FloatArray, at: Int, ox: Float, oy: Float, a1: Float, a2: Float, l1: Float, l2: Float) {
        val r1 = rad(a1); val r2 = rad(a2)
        val ex = ox + sin(r1) * l1; val ey = oy + cos(r1) * l1
        o[at] = ex; o[at + 1] = ey
        o[at + 2] = ex + sin(r2) * l2; o[at + 3] = ey + cos(r2) * l2
    }

    /** Skeleton -> points. The lowest point is put on the roof; [air] lifts the whole body off it; [facing] mirrors it. */
    fun skeleton(f: Fighter, facing: Float) {
        val pv = f.pose; val o = f.j
        val lean = rad(pv[0]); val hd = rad(pv[0] + pv[1])
        o[0] = 0f; o[1] = 0f
        o[2] = sin(lean); o[3] = -cos(lean)
        o[4] = o[2] + sin(hd) * 0.62f; o[5] = o[3] - cos(hd) * 0.62f
        limb(o, 6, o[2], o[3], pv[2], pv[3], 0.62f, 0.6f)
        limb(o, 10, o[2], o[3], pv[4], pv[5], 0.62f, 0.6f)
        limb(o, 14, 0f, 0f, pv[6], pv[7], 0.85f, 0.85f)
        limb(o, 18, 0f, 0f, pv[8], pv[9], 0.85f, 0.85f)
        if (f.rot != 0f) {
            val r = rad(f.rot); val c = cos(r); val s = sin(r)
            var n = 0
            while (n < 22) {
                val dx = o[n]; val dy = o[n + 1] + 0.9f
                o[n] = dx * c - dy * s; o[n + 1] = dx * s + dy * c - 0.9f
                n += 2
            }
        }
        var low = o[5] + 0.3f                                              // the head, with its radius
        var n = 0
        while (n < 11) { if (n != J_HEAD && o[n * 2 + 1] > low) low = o[n * 2 + 1]; n++ }
        n = 0
        while (n < 11) { o[n * 2] = f.x + o[n * 2] * facing; o[n * 2 + 1] = o[n * 2 + 1] - low - f.air; n++ }
    }

    fun camX(hx: Float, vx: Float, t: Float): Float {
        val base = (0.5f * (hx + vx)).coerceIn(-3f, 3f)
        return if (t > 11f) lerp(base, 1.6f, smooth((t - 11f) / 0.8f)) else base
    }

    /** Shake offsets, zoom and white flash from all impacts and the explosion at time [t]. */
    class Kick { var zoom = 1f; var sx = 0f; var sy = 0f; var flash = 0f }
    fun kick(t: Float, o: Kick) {
        o.zoom = 1f; o.sx = 0f; o.sy = 0f; o.flash = 0f
        for (im in IMPACTS) {
            val age = t - im[0]; val pw = im[3]
            if (age in 0f..1.5f) {
                o.zoom += 0.10f * pw * exp(-age * 5f)
                o.sx += pw * 0.12f * exp(-age * 7f) * sin(age * 80f)
                o.sy += pw * 0.08f * exp(-age * 7f) * cos(age * 66f)
                o.flash = maxOf(o.flash, pw * 0.16f * exp(-age * 14f))
            }
        }
        val ea = t - BOOM_T
        if (ea in 0f..2f) {
            o.zoom += 0.12f * exp(-ea * 4f)
            o.sx += 0.22f * exp(-ea * 5f) * sin(ea * 70f)
            o.sy += 0.14f * exp(-ea * 5f) * cos(ea * 58f)
            o.flash = maxOf(o.flash, 0.55f * exp(-ea * 7f))
        }
    }

    /** 1 = black. Fades in at the start, out after the explosion, stays black for the end card, then the loop restarts. */
    fun blackout(t: Float): Float = when {
        t < 0.6f -> 1f - smooth(t / 0.6f)
        t < 12.6f -> 0f
        else -> smooth((t - 12.6f) / 0.7f)
    }
    private fun window(t: Float, a: Float, b: Float, c: Float, d: Float) = smooth((t - a) / (b - a)) * (1f - smooth((t - c) / (d - c)))
    fun titleAlpha(t: Float) = window(t, 0.5f, 1.1f, 2.4f, 3.0f)
    fun endAlpha(t: Float) = window(t, 13.5f, 14.3f, 16.0f, 16.8f)
}