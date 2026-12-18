package com.khaas.player.reel

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.roundToLong

/**
 * Pure Kotlin 2D rigid-circle physics for the lyric reel (no Android types, unit-tested on the JVM).
 *
 * Fixed 1/120 s sub-steps and a fixed update order make every run reproducible: the same inputs always give the same
 * motion, so a template can simulate a whole line once on a background thread, store the result, and replay it frame by
 * frame (a seek or a re-opened line looks identical). The same world can also be stepped live (tilt template).
 * Units: pixels, seconds. Positive rotation is clockwise (Android canvas).
 */
class Body(@JvmField var x: Float, @JvmField var y: Float, @JvmField val r: Float) {
    @JvmField var vx = 0f
    @JvmField var vy = 0f
    @JvmField var rot = 0f
    @JvmField var spin = 0f
    @JvmField var homeX = x
    @JvmField var homeY = y
    @JvmField var mass = 1f
    /** Seconds before this body is released (it hangs at its start position until then). */
    @JvmField var delay = 0f
    @JvmField var floor = Float.MAX_VALUE
}

class PhysWorld(val bodies: Array<Body>, var left: Float, var right: Float, var bottom: Float) {
    var gx = 0f
    var gy = 2400f
    var restitution = 0.42f
    var friction = 0.22f
    var airDrag = 0.35f
    /** Spring back to each body's home position (per axis) and its damping. */
    var springX = 0f
    var springY = 0f
    var dampX = 0f
    var dampY = 0f
    var collide = false
    /** While touching the ground, rotate back to upright and shed spin (letters land flat). */
    var uprightOnLand = false
    var time = 0f
    // Integer nanoseconds avoid frame-batching drift (e.g. 40 ms + 60 ms must equal 100 ms).
    private var accNanos = 0L

    /** Advance by [ms] using fixed sub-steps; leftover time is carried to the next call. */
    fun advance(ms: Float, maxSteps: Int = 12) {
        val deltaNanos = (max(0f, ms).toDouble() * 1_000_000.0).roundToLong()
        accNanos += deltaNanos
        var n = 0
        while (accNanos >= STEP_NANOS && n < maxSteps) {
            step(STEP)
            accNanos -= STEP_NANOS
            n++
        }
        if (n == maxSteps) accNanos = 0L
    }

    /** Reset simulation time and any partial fixed step without changing body positions. */
    fun resetClock() { time = 0f; accNanos = 0L }

    fun step(dt: Float) {
        time += dt
        for (b in bodies) {
            if (time < b.delay) continue
            var ax = gx; var ay = gy
            ax += (b.homeX - b.x) * springX - b.vx * dampX
            ay += (b.homeY - b.y) * springY - b.vy * dampY
            b.vx += ax * dt; b.vy += ay * dt
            val d = 1f / (1f + airDrag * dt)
            b.vx *= d; b.vy *= d
            b.x += b.vx * dt; b.y += b.vy * dt
            b.rot += b.spin * dt
            if (b.x - b.r < left) { b.x = left + b.r; if (b.vx < 0f) b.vx = -b.vx * restitution }
            if (b.x + b.r > right) { b.x = right - b.r; if (b.vx > 0f) b.vx = -b.vx * restitution }
            val lim = min(b.floor, bottom - b.r)
            if (b.y > lim) {
                b.y = lim
                if (b.vy > 0f) b.vy = -b.vy * restitution
                if (abs(b.vy) < 28f) b.vy = 0f
                b.vx *= (1f - friction * 0.5f)
                if (uprightOnLand) {
                    b.rot -= b.rot * min(1f, 11f * dt)
                    b.spin *= 1f - min(1f, 9f * dt)
                } else b.spin += (b.vx / b.r - b.spin) * min(1f, 8f * dt)
            }
        }
        if (collide) collisions()
    }

    private fun collisions() {
        val n = bodies.size
        for (i in 0 until n) {
            val a = bodies[i]
            for (j in i + 1 until n) {
                val b = bodies[j]
                val dx = b.x - a.x; val dy = b.y - a.y
                val rr = a.r + b.r
                val d2 = dx * dx + dy * dy
                if (d2 >= rr * rr || d2 < 1e-6f) continue
                val d = sqrt(d2)
                val nx = dx / d; val ny = dy / d
                val ia = 1f / a.mass; val ib = 1f / b.mass
                val push = (rr - d) / (ia + ib)
                a.x -= nx * push * ia; a.y -= ny * push * ia
                b.x += nx * push * ib; b.y += ny * push * ib
                val vn = (b.vx - a.vx) * nx + (b.vy - a.vy) * ny
                if (vn < 0f) {
                    val j2 = -(1f + restitution) * vn / (ia + ib)
                    a.vx -= j2 * nx * ia; a.vy -= j2 * ny * ia
                    b.vx += j2 * nx * ib; b.vy += j2 * ny * ib
                    val tx = -ny; val ty = nx
                    val vt = (b.vx - a.vx) * tx + (b.vy - a.vy) * ty
                    val s = vt * friction * 0.5f / (ia + ib)
                    a.spin += s / a.r * ia; b.spin -= s / b.r * ib
                }
            }
        }
    }

    /** Largest speed among released bodies (used to detect "everything came to rest"). */
    fun maxSpeed(): Float {
        var m = 0f
        for (b in bodies) { if (time < b.delay) return 1e9f; m = max(m, abs(b.vx) + abs(b.vy)) }
        return m
    }

    companion object { const val STEP = 1f / 120f; const val STEP_NANOS = 1_000_000_000L / 120L }
}

/** A recorded simulation: x, y, rotation of every body at [hz] frames per second. */
class Track(val n: Int, val frames: Int, val hz: Int, private val data: FloatArray) {
    val bytes: Int get() = data.size * 4

    /** Writes x, y, rotation (radians) of body [i] at [tMs] into [out] (3 floats). Holds the last frame afterwards. */
    fun at(i: Int, tMs: Float, out: FloatArray) {
        val ft = max(0f, tMs) * hz / 1000f
        val f0 = min(frames - 1, ft.toInt())
        val f1 = min(frames - 1, f0 + 1)
        val k = if (f0 == f1) 0f else ft - f0
        val a = (f0 * n + i) * 3; val b = (f1 * n + i) * 3
        out[0] = data[a] + (data[b] - data[a]) * k
        out[1] = data[a + 1] + (data[b + 1] - data[a + 1]) * k
        out[2] = data[a + 2] + (data[b + 2] - data[a + 2]) * k
    }

    companion object {
        /** Runs [world] for [seconds] and records it at [hz]. Deterministic. */
        fun record(world: PhysWorld, seconds: Float, hz: Int = 60): Track {
            val n = world.bodies.size
            val frames = max(2, (seconds * hz).toInt() + 1)
            val data = FloatArray(frames * n * 3)
            val msPerFrame = 1000f / hz
            for (f in 0 until frames) {
                for (i in 0 until n) {
                    val b = world.bodies[i]
                    val o = (f * n + i) * 3
                    data[o] = b.x; data[o + 1] = b.y; data[o + 2] = b.rot
                }
                world.advance(msPerFrame, 16)
            }
            return Track(n, frames, hz, data)
        }
    }
}

/** Phone orientation -> gravity direction in screen pixels space (x right, y down), in units of g. */
object TiltMath {
    /**
     * [ax], [ay] are accelerometer readings (m/s^2, device axes: x right, y up). [rotation] is Surface.ROTATION_0/90/180/270
     * (0..3). Upright portrait gives (0, 1). Writes into [out] (2 floats).
     */
    fun screenGravity(ax: Float, ay: Float, rotation: Int, out: FloatArray) {
        val k = 1f / 9.80665f
        when (rotation) {
            1 -> { out[0] = ay * k; out[1] = ax * k }
            2 -> { out[0] = ax * k; out[1] = -ay * k }
            3 -> { out[0] = -ay * k; out[1] = -ax * k }
            else -> { out[0] = -ax * k; out[1] = ay * k }
        }
        val m = sqrt(out[0] * out[0] + out[1] * out[1])
        if (m > 1.6f) { out[0] *= 1.6f / m; out[1] *= 1.6f / m }
    }

    /** 0 when the phone is upright (text readable), 1 when it is tilted well away from upright. */
    fun tiltAmount(gx: Float, gy: Float, uprightY: Float = 1f): Float {
        val dx = gx; val dy = gy - uprightY
        val d = sqrt(dx * dx + dy * dy)
        // A wider dead zone filters normal handheld viewing angles; intentional tilts still ramp smoothly.
        return Ease.clamp01((d - 0.32f) / 0.55f)
    }

    /**
     * Handheld-friendly control mapping for Tilt World. Normal forward/back viewing angles up to roughly
     * 60 degrees do not move the letters; deliberate sideways tilt or a steeper flip does.
     */
    fun handheldAmount(gx: Float, gy: Float): Float {
        val sideways = ((abs(gx) - 0.24f) / 0.42f).coerceIn(0f, 1f)
        val flipped = ((0.42f - gy) / 0.42f).coerceIn(0f, 1f)
        return max(sideways, flipped)
    }
}
