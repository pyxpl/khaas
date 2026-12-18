package com.khaas.player.reel

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** Pure geometry for the scenic and card themes (no Android types, unit-tested on the JVM). */
object Geom {
    /** Length of the border of a rounded rectangle with half sizes [hw] x [hh] and corner radius [r]. */
    fun perimeterLength(hw: Float, hh: Float, r: Float): Float {
        val rr = r.coerceIn(0f, minOf(hw, hh))
        return 4f * (hw - rr) + 4f * (hh - rr) + 2f * PI.toFloat() * rr
    }

    /**
     * Point on the border of a rounded rectangle centred on (0, 0). The walk starts at the middle of the top edge and goes
     * clockwise on screen. [out] receives x, y and the direction of travel in degrees (0 = right, 90 = down), so a letter
     * rotated by that angle stands on the border with its top towards the outside of the card.
     * [s] may be any value, it wraps around.
     */
    fun perimeter(hw: Float, hh: Float, r: Float, s: Float, out: FloatArray) {
        val rr = r.coerceIn(0f, minOf(hw, hh))
        val total = perimeterLength(hw, hh, rr)
        var d = s % total; if (d < 0f) d += total
        val half = hw - rr
        val vert = 2f * (hh - rr)
        val hor = 2f * (hw - rr)
        val arc = PI.toFloat() * rr / 2f
        if (d <= half) { out[0] = d; out[1] = -hh; out[2] = 0f; return }
        d -= half
        if (d <= arc) { corner(hw - rr, -(hh - rr), rr, -90f, d / max(rr, 1e-3f), out); return }
        d -= arc
        if (d <= vert) { out[0] = hw; out[1] = -(hh - rr) + d; out[2] = 90f; return }
        d -= vert
        if (d <= arc) { corner(hw - rr, hh - rr, rr, 0f, d / max(rr, 1e-3f), out); return }
        d -= arc
        if (d <= hor) { out[0] = hw - rr - d; out[1] = hh; out[2] = 180f; return }
        d -= hor
        if (d <= arc) { corner(-(hw - rr), hh - rr, rr, 90f, d / max(rr, 1e-3f), out); return }
        d -= arc
        if (d <= vert) { out[0] = -hw; out[1] = hh - rr - d; out[2] = 270f; return }
        d -= vert
        if (d <= arc) { corner(-(hw - rr), -(hh - rr), rr, 180f, d / max(rr, 1e-3f), out); return }
        d -= arc
        out[0] = -(hw - rr) + d; out[1] = -hh; out[2] = 0f
    }

    private fun corner(cx: Float, cy: Float, r: Float, startDeg: Float, angleRad: Float, out: FloatArray) {
        val a = Math.toRadians(startDeg.toDouble()).toFloat() + angleRad
        out[0] = cx + r * cos(a); out[1] = cy + r * sin(a)
        out[2] = startDeg + 90f + Math.toDegrees(angleRad.toDouble()).toFloat()
    }

    /**
     * Heights (0..1, 1 = highest peak) of a mountain ridge at [n] evenly spaced points: a few sine waves of different
     * length and a little noise, so every seed gives its own range. [sharp] > 1 makes the range more peaked.
     */
    fun ridge(seed: Int, n: Int, rough: Float, sharp: Float = 1.6f): FloatArray {
        val ph = FloatArray(5) { Rng.f(seed, it) * 6.2832f }
        val fq = floatArrayOf(1.3f, 2.9f, 4.7f, 11.3f, 23f)
        val low = FloatArray(n); val hi = FloatArray(n)
        var lMin = Float.MAX_VALUE; var lMax = -Float.MAX_VALUE; var hMax = 1e-4f
        for (i in 0 until n) {
            val x = i / max(1f, (n - 1).toFloat())
            val l = sin(x * fq[0] * 6.2832f + ph[0]) + 0.6f * sin(x * fq[1] * 6.2832f + ph[1]) + 0.35f * sin(x * fq[2] * 6.2832f + ph[2])
            val h = 0.6f * sin(x * fq[3] * 6.2832f + ph[3]) + 0.4f * sin(x * fq[4] * 6.2832f + ph[4]) + 0.5f * (Rng.f(seed + 77, i) - 0.5f) * rough
            low[i] = l; hi[i] = h
            if (l < lMin) lMin = l
            if (l > lMax) lMax = l
            if (abs(h) > hMax) hMax = abs(h)
        }
        val lSpan = max(1e-4f, lMax - lMin)
        val out = FloatArray(n)
        var lo = Float.MAX_VALUE; var top = -Float.MAX_VALUE
        val rr = rough.coerceAtMost(1.5f) / 1.5f
        for (i in 0 until n) {
            val envelope = Math.pow(((low[i] - lMin) / lSpan).toDouble(), sharp.toDouble()).toFloat()
            val ridged = 1f - abs(hi[i] / hMax)
            val v = envelope * (0.72f + 0.28f * rr * ridged + 0.28f * (1f - rr) * 0.5f)
            out[i] = v
            if (v < lo) lo = v
            if (v > top) top = v
        }
        val span = max(1e-4f, top - lo)
        for (i in 0 until n) out[i] = ((out[i] - lo) / span).coerceIn(0f, 1f)
        return out
    }
}
