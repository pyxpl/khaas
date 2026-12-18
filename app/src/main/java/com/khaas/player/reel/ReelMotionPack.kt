package com.khaas.player.reel

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Motion-heavy template collection for Khaas.
 * These are live Canvas compositions driven by the song timeline, not rendered video files.
 * All decorative paths/paints are retained by the template instance to avoid per-frame allocations.
 */
private class MotionInk {
    private val path = Path()
    private val partial = Path()
    private val measure = PathMeasure()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private fun draw(c: Canvas, color: Int, alpha: Float, width: Float, progress: Float) {
        if (alpha <= 0.002f || width <= 0.2f || progress <= 0f) return
        measure.setPath(path, false)
        val length = measure.length
        if (length <= 0.2f) return
        partial.reset()
        measure.getSegment(0f, length * Ease.clamp01(progress), partial, true)
        paint.color = Col.withAlpha(color, alpha)
        paint.strokeWidth = width
        c.drawPath(partial, paint)
    }

    fun curve(
        c: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float,
        x3: Float, y3: Float, color: Int, alpha: Float, width: Float, progress: Float = 1f
    ) {
        path.reset(); path.moveTo(x0, y0); path.cubicTo(x1, y1, x2, y2, x3, y3)
        draw(c, color, alpha, width, progress)
    }

    fun heart(c: Canvas, x: Float, y: Float, size: Float, rotation: Float, color: Int, alpha: Float, progress: Float) {
        c.save(); c.translate(x, y); c.rotate(rotation)
        path.reset(); path.moveTo(0f, size * 0.34f)
        path.cubicTo(-size * 1.15f, -size * 0.25f, -size * 0.88f, -size * 1.02f, 0f, -size * 0.43f)
        path.cubicTo(size * 0.88f, -size * 1.02f, size * 1.15f, -size * 0.25f, 0f, size * 0.34f)
        draw(c, color, alpha, max(1f, size * 0.075f), progress)
        c.restore()
    }

    fun star(c: Canvas, x: Float, y: Float, radius: Float, rotation: Float, color: Int, alpha: Float, progress: Float) {
        c.save(); c.translate(x, y); c.rotate(rotation)
        path.reset()
        for (i in 0 until 10) {
            val a = -PI.toFloat() / 2f + i * PI.toFloat() / 5f
            val r = if (i % 2 == 0) radius else radius * 0.38f
            val px = cos(a) * r; val py = sin(a) * r
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        draw(c, color, alpha, max(1f, radius * 0.065f), progress)
        c.restore()
    }

    fun loop(c: Canvas, x: Float, y: Float, rx: Float, ry: Float, rotation: Float, color: Int, alpha: Float, progress: Float) {
        c.save(); c.translate(x, y); c.rotate(rotation)
        path.reset(); path.moveTo(-rx, 0f)
        path.cubicTo(-rx * 1.2f, -ry * 1.45f, rx * 1.05f, -ry * 1.45f, rx, 0f)
        path.cubicTo(rx * 1.18f, ry * 1.35f, -rx * 1.05f, ry * 1.2f, -rx, 0f)
        draw(c, color, alpha, max(1f, min(rx, ry) * 0.06f), progress)
        c.restore()
    }

    fun arrow(c: Canvas, x: Float, y: Float, length: Float, rotation: Float, color: Int, alpha: Float, progress: Float) {
        c.save(); c.translate(x, y); c.rotate(rotation)
        path.reset(); path.moveTo(-length * 0.55f, length * 0.18f)
        path.cubicTo(-length * 0.18f, -length * 0.22f, length * 0.12f, -length * 0.28f, length * 0.48f, -length * 0.05f)
        path.lineTo(length * 0.18f, -length * 0.31f)
        path.moveTo(length * 0.48f, -length * 0.05f)
        path.lineTo(length * 0.22f, length * 0.22f)
        draw(c, color, alpha, max(1f, length * 0.055f), progress)
        c.restore()
    }
}

/** Shared layout and typography helpers. Each template still owns its own composition and motion language. */
abstract class MotionTemplate(
    id: String, label: String, tagline: String, swatchA: Int, swatchB: Int
) : ReelTemplate(id, label, tagline, swatchA, swatchB) {
    protected fun centered(b: Beat, e: Env, face: android.graphics.Typeface, wordScale: Float = 0.29f, lineScale: Float = 0.145f): Comp {
        val p = ReelLayout.paint(face, if (b.complex) 0f else -0.015f)
        val main = ReelLayout.fit(
            p, b.tokens, e.box(0.075f, 0.32f, 0.925f, 0.69f),
            if (b.kind == Beat.Kind.WORD) e.m * wordScale else e.m * lineScale,
            Al.C, 0.5f, 1.04f, balanced = true, split = !b.complex
        )
        val next = TU.small(
            ReelLayout.paint(Faces.medium, if (b.complex) 0f else 0.01f), b.nextText,
            e.box(0.12f, 0.79f, 0.88f, 0.86f), e.m * 0.034f, Al.C
        )
        return Comp(arrayOf(main, next), FloatArray(0), b.seed, arrayOf(TU.counter(b)))
    }

    protected fun drawNext(f: Frame, color: Int, alpha: Float = 0.58f) {
        val b = f.comp.b(1)
        if (b.isEmpty) return
        TU.label(f, "NEXT", f.w * 0.5f, f.h * 0.755f, f.dp * 8f, color, alpha * 0.65f, Faces.mono, 0.1f, Paint.Align.CENTER)
        f.fx.text(Faces.medium, if (f.beat.complex) 0f else 0.01f, color, alpha * Ease.seg(f.t, 350f, 850f))
        f.fx.block(f.c, b)
    }

    protected fun drawPlainWords(f: Frame, face: android.graphics.Typeface, base: Int, hot: Int, alpha: Float = 1f) {
        val fx = f.fx; val main = f.comp.b(0); val emph = main.emphasis()
        for (i in main.words.indices) {
            val w = main.words[i]
            val p = Ease.outBack(f.stag(i, main.words.size, 58f, 420f))
            if (p <= 0.002f) continue
            fx.text(face, if (f.beat.complex) 0f else -0.015f, TU.hot(f, i, emph, hot, base), alpha * Ease.clamp01(p))
            fx.wordXf(f.c, w, p.coerceIn(0f, 1.08f), p.coerceIn(0f, 1.08f), 0f, 0f, (1f - p.coerceIn(0f, 1f)) * w.size * 0.24f)
        }
    }
}

// 34. DOODLE POP — a central lyric card surrounded by animated hand-drawn hearts, stars, loops and arrows.
class DoodlePopTemplate : MotionTemplate("DOODLE", "Doodle Pop", "Centre-stage lyrics with animated hand-drawn doodles", 0xFFFF6B72.toInt(), 0xFFFFF1D8.toInt()) {
    override val bgColor = 0xFFFFF1D8.toInt()
    private val ink = MotionInk()
    private val coral = 0xFFFF626B.toInt(); private val blue = 0xFF4A8FE8.toInt(); private val green = 0xFF42A88B.toInt(); private val dark = 0xFF25242A.toInt()

    override fun compose(b: Beat, e: Env) = centered(b, e, Faces.black, 0.30f, 0.145f)

    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val d = f.dp; val m = f.env.m
        fx.fill(c, bgColor)
        fx.grain(c, f.w, f.h, 0.075f, f.frameNo / 4)
        // Soft notebook-like rules, kept deliberately subtle.
        for (i in 0..7) fx.line(c, f.w * 0.055f, f.h * (0.17f + i * 0.095f), f.w * 0.945f, f.h * (0.17f + i * 0.095f), d * 0.7f, 0xFFB7AFA4.toInt(), 0.13f)
        val cardIn = Ease.outBack(f.seg(0f, 620f))
        c.save(); c.rotate(-1.1f * (1f - cardIn) + 0.25f * sin(f.clock * 0.7f), f.w * 0.5f, f.h * 0.5f)
        fx.rrect(c, f.w * 0.075f, f.h * 0.315f + d * 5f, f.w * 0.925f, f.h * 0.705f + d * 5f, d * 18f, 0xFF796B5D.toInt(), 0.16f)
        fx.rrect(c, f.w * 0.075f, f.h * 0.315f, f.w * 0.925f, f.h * 0.705f, d * 18f, 0xFFFFFFFF.toInt(), 0.98f)
        fx.rrect(c, f.w * 0.075f, f.h * 0.315f, f.w * 0.925f, f.h * 0.705f, d * 18f, 0xFFE9DCC8.toInt(), 0.35f)
        c.restore()
        val p = Ease.outCubic(f.seg(120f, 850f))
        // Decorative doodles live around the lyric, not on top of the words.
        ink.heart(c, f.w * 0.16f, f.h * 0.265f, m * 0.075f, -16f + 5f * sin(f.clock * 1.1f), coral, 0.95f, p)
        ink.star(c, f.w * 0.82f, f.h * 0.255f, m * 0.07f, f.clock * 13f, blue, 0.95f, p)
        ink.loop(c, f.w * 0.14f, f.h * 0.755f, m * 0.075f, m * 0.04f, -13f, green, 0.9f, Ease.outCubic(f.seg(180f, 1050f)))
        ink.arrow(c, f.w * 0.84f, f.h * 0.755f, m * 0.15f, -18f + 8f * sin(f.clock), coral, 0.95f, p)
        ink.star(c, f.w * 0.5f, f.h * 0.235f, m * 0.025f, -f.clock * 24f, 0xFFE4A83B.toInt(), 0.8f, p)
        // Little hand-drawn sparkle marks animate in sequence.
        for (i in 0..3) {
            val x = f.w * (0.27f + i * 0.15f); val y = f.h * (0.79f + 0.025f * sin(f.clock * 1.5f + i))
            fx.line(c, x - d * 4f, y, x + d * 4f, y, d * 1.5f, if (i % 2 == 0) coral else blue, 0.7f * p)
            fx.line(c, x, y - d * 4f, x, y + d * 4f, d * 1.5f, if (i % 2 == 0) coral else blue, 0.7f * p)
        }
        TU.label(f, "KHAAS / DOODLE CLUB", f.w * 0.5f, f.h * 0.13f, d * 9f, dark, 0.55f, Faces.mono, 0.08f, Paint.Align.CENTER)
    }

    override fun foreground(f: Frame) {
        val main = f.comp.b(0); val fx = f.fx; val alpha = 1f - Ease.inCubic(f.out)
        for (i in main.words.indices) {
            val w = main.words[i]; val p = Ease.outBack(f.stag(i, main.words.size, 75f, 460f))
            val wobble = sin(f.clock * 2.3f + i * 0.75f) * 1.1f
            fx.text(Faces.black, if (f.beat.complex) 0f else -0.015f, TU.hot(f, i, main.emphasis(), coral, dark), alpha * Ease.clamp01(p))
            fx.wordXf(f.c, w, 0.9f + 0.1f * Ease.clamp01(p), 0.9f + 0.1f * Ease.clamp01(p), wobble, 0f, (1f - Ease.clamp01(p)) * w.size * 0.28f)
        }
        drawNext(f, dark, 0.55f * alpha)
    }
}

// 35. GRAVITY TYPE — each word drops under gravity, hits a baseline and rebounds with damped spring energy.
class GravityTypeTemplate : MotionTemplate("GRAVITY", "Gravity Type", "Heavy words fall, collide and bounce into place", 0xFFFFC857.toInt(), 0xFF101116.toInt()) {
    override val bgColor = 0xFF101116.toInt()
    private val white = 0xFFF6F3EA.toInt(); private val yellow = 0xFFFFC857.toInt()
    override fun compose(b: Beat, e: Env) = centered(b, e, Faces.condensed, 0.34f, 0.16f)
    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val d = f.dp
        // Keep the ground plane fixed; using the current lyric's measured bottom made it jump at line changes/gaps.
        val floorY = f.h * 0.69f + d * 8f
        fx.vGradient(c, f.w, f.h, 0xFF20232C.toInt(), bgColor)
        for (i in 0..12) fx.line(c, f.w * (0.06f + i * 0.073f), f.h * 0.12f, f.w * (0.06f + i * 0.073f), f.h * 0.86f, d * 0.65f, 0xFF667080.toInt(), 0.1f)
        fx.line(c, f.w * 0.09f, floorY, f.w * 0.91f, floorY, d * 2f, yellow, 0.72f)
        fx.line(c, f.w * 0.16f, floorY + d * 5f, f.w * 0.84f, floorY + d * 5f, d, white, 0.15f)
        for (i in 0..5) fx.ring(c, f.w * (0.18f + i * 0.13f), floorY + d * 20f, d * (5f + i), d, yellow, 0.07f)
        TU.label(f, "MASS / MOTION", f.w * 0.08f, f.h * 0.13f, d * 9f, yellow, 0.75f, Faces.mono, 0.1f)
    }
    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val main = f.comp.b(0)
        val alpha = 1f - Ease.inCubic(f.out)
        val floorY = f.h * 0.69f + f.dp * 8f
        val drop = f.h * 0.40f; val gravity = f.h * 5.2f
        for (i in main.words.indices) {
            val w = main.words[i]
            val time = ((f.t - i * 54f).coerceAtLeast(0f)) / 1000f
            val fallTime = sqrt((2f * drop / gravity).coerceAtLeast(0.001f))
            var y = -drop + 0.5f * gravity * time * time
            var impactAge = -1f
            if (time >= fallTime) {
                var remain = time - fallTime
                var velocity = sqrt(2f * gravity * drop) * 0.53f
                y = 0f
                impactAge = (time - fallTime) * 1000f
                for (bounce in 0..4) {
                    val flight = 2f * velocity / gravity
                    if (remain < flight) { y = -velocity * remain + 0.5f * gravity * remain * remain; break }
                    remain -= flight
                    velocity *= 0.48f
                }
            }
            val hit = if (impactAge in 0f..150f) Ease.hit(impactAge, 150f) else 0f
            val enter = Ease.outCubic(f.stag(i, main.words.size, 55f, 260f))
            val sx = 1f + 0.23f * hit
            val sy = 1f - 0.22f * hit
            val rot = (if (i % 2 == 0) -1f else 1f) * 10f * (1f - enter) + sin(f.clock * 2.1f + i) * 0.7f
            val col = TU.hot(f, i, main.emphasis(), yellow, white)
            fx.text(Faces.condensed, if (f.beat.complex) 0f else -0.02f, col, alpha)
            fx.wordXf(c, w, sx * (0.78f + 0.22f * enter), sy * (0.78f + 0.22f * enter), rot, 0f, y + (1f - enter) * w.size * 0.13f)
            val shadowWidth = w.w * (1f - min(0.7f, abs(y) / max(1f, drop)) * 0.45f)
            fx.rrect(c, w.cx - shadowWidth * 0.5f, floorY + f.dp * 7f, w.cx + shadowWidth * 0.5f, floorY + f.dp * 10f, f.dp * 3f, 0xFF000000.toInt(), 0.25f * alpha)
        }
        drawNext(f, white, 0.4f * (1f - f.out))
    }
}

// 36. FRACTURE — a sharp impact sends the lyric into displaced slices before it snaps back together.
class FractureTemplate : MotionTemplate("FRACTURE", "Fracture", "Lyrics burst into moving fragments and reform", 0xFFFF5F49.toInt(), 0xFF090B12.toInt()) {
    override val bgColor = 0xFF090B12.toInt()
    private val ink = MotionInk(); private val white = 0xFFF4F4F6.toInt(); private val hot = 0xFFFF604E.toInt()
    override fun compose(b: Beat, e: Env) = centered(b, e, Faces.black, 0.31f, 0.15f)
    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val d = f.dp; val cx = f.w * 0.5f; val cy = f.h * 0.5f
        fx.fill(c, bgColor); fx.glow(c, cx, cy, f.env.m * 0.68f, hot, 0.09f, add = true)
        fx.dashRing(c, cx, cy, f.env.m * 0.29f, d, d * 2f, d * 9f, f.clock * 22f, hot, 0.26f)
        fx.ring(c, cx, cy, f.env.m * 0.39f, d, white, 0.075f)
        val hit = Ease.hit(f.t, 330f) * if (f.active) 1f else 0f
        for (i in 0..11) {
            val a = i * PI.toFloat() / 6f + f.clock * 0.25f
            val r0 = f.env.m * 0.28f; val r1 = r0 + f.env.m * (0.035f + hit * 0.12f)
            fx.line(c, cx + cos(a) * r0, cy + sin(a) * r0, cx + cos(a) * r1, cy + sin(a) * r1, d * (1f + hit), if (i % 2 == 0) hot else white, 0.3f + hit * 0.5f)
        }
        ink.star(c, cx, cy, f.env.m * (0.11f + hit * 0.035f), f.clock * 18f, hot, 0.28f, 1f)
    }
    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val main = f.comp.b(0); val alpha = 1f - Ease.inCubic(f.out)
        val impactAt = min(620f, f.dur * 0.28f)
        val burst = Ease.seg(f.t, impactAt, impactAt + 120f) * (1f - Ease.seg(f.t, impactAt + 120f, impactAt + 820f))
        val shake = burst * f.dp * (if (f.calm) 1.5f else 4.5f)
        c.save()
        c.translate(Rng.s(main.words.size + f.beat.seed, (f.t / 28f).toInt()) * shake, Rng.s(f.beat.seed, (f.t / 28f).toInt() + 14) * shake)
        if (burst > 0.03f) {
            fx.text(Faces.black, if (f.beat.complex) 0f else -0.015f, white, alpha)
            fx.fragments(c, main.left, main.top, main.right, main.bottom, 8, f.env.m * 0.10f * burst, main.words.size + f.beat.seed) { fx.block(c, main) }
            fx.particles(c, f.w, f.h, 18, f.beat.seed, f.clock * 1.4f, hot, burst * 0.8f, f.dp, f.dp * 2.6f, 0f, 0f)
        } else {
            for (i in main.words.indices) {
                val w = main.words[i]; val p = Ease.outBack(f.stag(i, main.words.size, 54f, 390f))
                val angle = Rng.f(f.beat.seed, i * 7) * 360f - 180f
                val drift = (1f - p) * w.size * 0.32f
                fx.text(Faces.black, if (f.beat.complex) 0f else -0.015f, TU.hot(f, i, main.emphasis(), hot, white), alpha * Ease.clamp01(p))
                fx.wordXf(c, w, 0.94f + 0.06f * p, 0.94f + 0.06f * p, (1f - p) * angle * 0.13f, cos(angle * PI.toFloat() / 180f) * drift, sin(angle * PI.toFloat() / 180f) * drift)
            }
        }
        drawNext(f, white, 0.38f * alpha)
        c.restore()
    }
}

// 37. PARTICLE VORTEX — particles orbit, compress toward the lyric and burst with the music.
class ParticleVortexTemplate : MotionTemplate("VORTEX", "Particle Vortex", "A moving particle field that breathes with the music", 0xFF6DE6D2.toInt(), 0xFF11152C.toInt()) {
    override val bgColor = 0xFF080D19.toInt()
    override val usesLevel = true
    private val white = 0xFFF2F7FF.toInt()
    override fun compose(b: Beat, e: Env) = centered(b, e, Faces.medium, 0.31f, 0.145f)
    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val d = f.dp; val cx = f.w * 0.5f; val cy = f.h * 0.5f
        val pulse = 0.35f + f.level * 0.85f
        fx.vGradient(c, f.w, f.h, 0xFF172D43.toInt(), bgColor)
        fx.glow(c, cx, cy, f.env.m * (0.62f + pulse * 0.12f), f.env.bright, 0.16f + pulse * 0.08f, add = true)
        fx.dashRing(c, cx, cy, f.env.m * 0.32f, d, d * 1.5f, d * 7f, f.clock * 30f, f.env.bright, 0.4f)
        fx.ring(c, cx, cy, f.env.m * 0.44f, d, white, 0.12f)
        val gather = Ease.outCubic(Ease.seg(f.t, 0f, 1150f))
        val burstStart = min(1100f, f.dur * 0.34f)
        val burst = Ease.seg(f.t, burstStart, burstStart + 90f) * (1f - Ease.seg(f.t, burstStart + 90f, burstStart + 760f))
        val particleCount = if (f.lite) 22 else 44
        for (i in 0 until particleCount) {
            val seed = f.beat.seed
            val angle = Rng.f(seed, i * 3) * 6.2831855f + f.clock * (0.35f + Rng.f(seed, i + 81) * 0.55f)
            val outer = f.env.m * (0.23f + Rng.f(seed, i * 3 + 2) * 0.35f)
            val inner = f.env.m * (0.1f + Rng.f(seed, i + 127) * 0.17f)
            val radius = (outer + (inner - outer) * gather) + burst * f.env.m * 0.18f
            val x = cx + cos(angle) * radius
            val y = cy + sin(angle) * radius * 1.2f
            val twinkle = 0.35f + 0.65f * (0.5f + 0.5f * sin(f.clock * 3f + i * 1.7f))
            fx.dot(c, x, y, d * (0.8f + Rng.f(seed, i + 213) * 2.0f), if (i % 4 == 0) white else f.env.bright, twinkle * (0.35f + f.level * 0.45f))
        }
        fx.vignette(c, f.w, f.h, 0.38f)
    }
    override fun foreground(f: Frame) {
        val main = f.comp.b(0); val fx = f.fx; val alpha = 1f - Ease.inCubic(f.out)
        for (i in main.words.indices) {
            val w = main.words[i]; val p = Ease.outExpo(f.stag(i, main.words.size, 80f, 520f))
            val pulse = 1f + 0.018f * f.level * sin(f.clock * 5f + i)
            fx.text(Faces.medium, if (f.beat.complex) 0f else -0.01f, TU.hot(f, i, main.emphasis(), f.env.bright, white), alpha * p)
            fx.wordXf(f.c, w, pulse * (0.9f + 0.1f * p), pulse * (0.9f + 0.1f * p), 0f, 0f, (1f - p) * w.size * 0.18f)
        }
        drawNext(f, white, 0.38f * alpha)
    }
}

// 39. RIBBON WORLD — flexible light ribbons orbit and weave behind a steady lyric centre.
class RibbonWorldTemplate : MotionTemplate("RIBBON", "Ribbon World", "Flowing 3D-like ribbons weave around the lyric", 0xFFFF83B8.toInt(), 0xFF101226.toInt()) {
    override val bgColor = 0xFF090D1D.toInt()
    private val ink = MotionInk(); private val white = 0xFFF8F4FF.toInt()
    override fun compose(b: Beat, e: Env) = centered(b, e, Faces.light, 0.31f, 0.145f)
    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val d = f.dp; val cx = f.w * 0.5f; val cy = f.h * 0.5f
        fx.vGradient(c, f.w, f.h, 0xFF23234A.toInt(), bgColor)
        fx.glow(c, cx - f.w * 0.25f * sin(f.clock * 0.31f), cy, f.env.m * 0.58f, 0xFF8A63F6.toInt(), 0.22f, add = true)
        fx.glow(c, cx + f.w * 0.24f * cos(f.clock * 0.26f), cy + f.h * 0.12f, f.env.m * 0.52f, 0xFFFF6FA8.toInt(), 0.16f, add = true)
        for (i in 0..4) {
            val phase = f.clock * (0.6f + i * 0.08f) + i * 1.2f
            val y0 = f.h * (0.2f + i * 0.14f)
            ink.curve(c, -f.w * 0.08f, y0, f.w * (0.18f + 0.04f * sin(phase)), y0 - f.h * (0.28f + 0.08f * cos(phase)), f.w * (0.72f + 0.05f * cos(phase)), y0 + f.h * (0.26f + 0.07f * sin(phase)), f.w * 1.08f, y0 + f.h * 0.03f * sin(phase * 1.3f), if (i % 2 == 0) 0xFFFF79B5.toInt() else 0xFF6E9BFF.toInt(), 0.42f, d * (1.5f + i * 0.35f), Ease.outCubic(Rng.frac(phase * 0.12f + 0.32f)))
        }
        fx.dashRing(c, cx, cy, f.env.m * 0.38f, d, d * 2f, d * 12f, -f.clock * 18f, white, 0.13f)
    }
    override fun foreground(f: Frame) {
        val main = f.comp.b(0); val fx = f.fx; val c = f.c; val alpha = 1f - Ease.inCubic(f.out)
        fx.glow(c, f.w * 0.5f, main.cy, f.env.m * 0.36f, f.env.bright, 0.16f, add = true)
        fx.text(Faces.light, if (f.beat.complex) 0f else 0.01f, white, alpha)
        for (i in main.words.indices) {
            val w = main.words[i]; val p = Ease.outCubic(f.stag(i, main.words.size, 78f, 520f))
            val sway = sin(f.clock * 1.8f + i * 0.9f) * 2.6f
            fx.textColor(TU.hot(f, i, main.emphasis(), f.env.bright, white), alpha * p)
            fx.wordXf(c, w, 0.98f + 0.02f * p, 1f + 0.015f * sin(f.clock * 2f + i), sway, 0f, (1f - p) * w.size * 0.2f)
        }
        drawNext(f, white, 0.35f * alpha)
    }
}

// 40. COMIC IMPACT — halftone, explosive burst shapes and oversized type that punches into view.
class ComicImpactTemplate : MotionTemplate("COMIC", "Comic Impact", "Oversized comic typography with impact bursts and punchy motion", 0xFFFFE44D.toInt(), 0xFFE9484D.toInt()) {
    override val bgColor = 0xFFFFE44D.toInt()
    private val ink = MotionInk(); private val black = 0xFF19191D.toInt(); private val red = 0xFFE9484D.toInt(); private val blue = 0xFF287CB8.toInt()
    override fun compose(b: Beat, e: Env) = centered(b, e, Faces.black, 0.36f, 0.17f)
    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val d = f.dp; val cx = f.w * 0.5f; val cy = f.h * 0.5f
        fx.fill(c, bgColor); fx.halftone(c, f.w, f.h, 0.13f, d)
        val hit = if (f.active) Ease.hit(f.t, 420f) else 0f
        val radius = f.env.m * (0.34f + hit * 0.13f)
        ink.star(c, cx, cy, radius, f.clock * 7f, red, 0.95f, 1f)
        ink.star(c, cx, cy, radius * 0.77f, -f.clock * 5f, 0xFFFFFFFF.toInt(), 0.75f, 1f)
        for (i in 0..17) {
            val a = i * PI.toFloat() / 9f + f.clock * 0.13f
            val r0 = radius * 0.94f; val r1 = radius * (1.08f + hit * 0.18f)
            fx.line(c, cx + cos(a) * r0, cy + sin(a) * r0, cx + cos(a) * r1, cy + sin(a) * r1, d * (1.5f + hit), black, 0.65f)
        }
        TU.label(f, "KHAAS!", f.w * 0.08f, f.h * 0.13f, d * 12f, black, 0.9f, Faces.black, -0.02f)
    }
    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val main = f.comp.b(0); val alpha = 1f - Ease.inCubic(f.out)
        for (i in main.words.indices) {
            val w = main.words[i]; val p = Ease.outBack(f.stag(i, main.words.size, 38f, 330f), 2.2f)
            val pulse = 1f + 0.035f * Ease.hit(f.t - i * 65f, 200f)
            // Small offset print layers create a tactile, printed extrusion.
            fx.text(Faces.black, if (f.beat.complex) 0f else -0.02f, black, 0.5f * alpha)
            fx.wordXf(c, w, pulse, pulse, 0f, f.dp * 4f, f.dp * 5f)
            fx.text(Faces.black, if (f.beat.complex) 0f else -0.02f, TU.hot(f, i, main.emphasis(), red, 0xFF19191D.toInt()), alpha * Ease.clamp01(p))
            fx.wordXf(c, w, pulse * (0.82f + 0.18f * p.coerceIn(0f, 1f)), pulse * (0.82f + 0.18f * p.coerceIn(0f, 1f)), (1f - p.coerceIn(0f, 1f)) * (if (i % 2 == 0) -8f else 8f), 0f, (1f - p.coerceIn(0f, 1f)) * w.size * 0.2f)
        }
        drawNext(f, black, 0.45f * alpha)
    }
}

// 41. ELASTIC TYPE — each word has its own damped spring, squash and overshoot.
class ElasticTypeTemplate : MotionTemplate("ELASTIC", "Elastic Type", "Rubber-like words stretch, squash and rebound", 0xFF8CE1D0.toInt(), 0xFF20133A.toInt()) {
    override val bgColor = 0xFF17112D.toInt()
    private val white = 0xFFFFF8F1.toInt(); private val mint = 0xFF8CE1D0.toInt()
    override fun compose(b: Beat, e: Env) = centered(b, e, Faces.condensed, 0.34f, 0.16f)
    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val d = f.dp; val cx = f.w * 0.5f; val cy = f.h * 0.5f
        fx.vGradient(c, f.w, f.h, 0xFF342054.toInt(), bgColor)
        val pulse = 1f + 0.035f * sin(f.clock * 3f)
        fx.ring(c, cx, cy, f.env.m * 0.31f * pulse, d * 2f, mint, 0.28f)
        fx.dashRing(c, cx, cy, f.env.m * 0.43f, d, d * 3f, d * 13f, f.clock * 34f, white, 0.18f)
        fx.arc(c, cx, cy, f.env.m * (0.52f + 0.025f * sin(f.clock * 2.2f)), 185f + f.clock * 20f, 140f, d * 3f, mint, 0.45f)
        for (i in 0..5) {
            val x = f.w * (0.12f + i * 0.15f); val y = f.h * (0.22f + 0.045f * sin(f.clock * 2f + i))
            fx.dot(c, x, y, d * (2f + (i % 2)), if (i % 2 == 0) mint else white, 0.5f)
        }
    }
    override fun foreground(f: Frame) {
        val fx = f.fx; val main = f.comp.b(0); val alpha = 1f - Ease.inCubic(f.out)
        for (i in main.words.indices) {
            val w = main.words[i]; val age = (f.t - i * 68f).coerceAtLeast(0f)
            val settle = Ease.outCubic(age / 720f)
            val spring = sin(age * 0.018f) * kotlin.math.exp(-age * 0.0045f)
            val sx = (0.70f + 0.30f * settle) + spring * 0.18f
            val sy = (0.70f + 0.30f * settle) - spring * 0.15f
            val rot = (1f - settle) * (if (i % 2 == 0) -11f else 11f) + spring * 3f
            fx.text(Faces.condensed, if (f.beat.complex) 0f else -0.02f, TU.hot(f, i, main.emphasis(), mint, white), alpha)
            fx.wordXf(f.c, w, sx.coerceIn(0.55f, 1.22f), sy.coerceIn(0.55f, 1.22f), rot, 0f, (1f - settle) * w.size * 0.22f)
        }
        drawNext(f, white, 0.38f * alpha)
    }
}

// 42. WAVE TYPE — a flowing field moves through the lyrics; each word rides a different point on the wave.
class WaveTypeTemplate : MotionTemplate("WAVE", "Wave Type", "Lyrics flow through animated wave fields", 0xFF67C8F2.toInt(), 0xFF0B1830.toInt()) {
    override val bgColor = 0xFF071526.toInt()
    private val white = 0xFFEAF7FF.toInt(); private val aqua = 0xFF67C8F2.toInt(); private val ink = MotionInk()
    override fun compose(b: Beat, e: Env) = centered(b, e, Faces.medium, 0.32f, 0.15f)
    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val d = f.dp
        fx.vGradient(c, f.w, f.h, 0xFF143A5B.toInt(), bgColor)
        for (row in 0..3) {
            val base = f.h * (0.22f + row * 0.19f)
            val amp = f.h * (0.025f + row * 0.004f)
            var px = 0f; var py = base + sin(f.clock * 1.5f + row) * amp
            for (step in 1..17) {
                val x = f.w * step / 17f
                val y = base + sin(step * 0.57f + f.clock * (1.2f + row * 0.08f) + row * 1.7f) * amp
                fx.line(c, px, py, x, y, d * (1f + row * 0.25f), if (row % 2 == 0) aqua else 0xFF9D8CFF.toInt(), 0.18f)
                px = x; py = y
            }
        }
        ink.loop(c, f.w * 0.16f, f.h * 0.22f, f.env.m * 0.09f, f.env.m * 0.045f, f.clock * 8f, aqua, 0.5f, 0.9f)
        ink.loop(c, f.w * 0.84f, f.h * 0.78f, f.env.m * 0.08f, f.env.m * 0.04f, -f.clock * 10f, white, 0.4f, 0.8f)
        fx.glow(c, f.w * 0.5f, f.h * 0.5f, f.env.m * 0.55f, aqua, 0.09f, add = true)
    }
    override fun foreground(f: Frame) {
        val fx = f.fx; val main = f.comp.b(0); val alpha = 1f - Ease.inCubic(f.out)
        for (i in main.words.indices) {
            val w = main.words[i]; val p = Ease.outCubic(f.stag(i, main.words.size, 55f, 420f))
            val phase = f.clock * 2.1f + i * 0.8f
            val dy = sin(phase) * f.dp * 8f + (1f - p) * w.size * 0.18f
            val rot = sin(phase * 0.7f) * 2.1f
            val sc = 0.94f + 0.06f * p + 0.025f * sin(phase)
            fx.text(Faces.medium, if (f.beat.complex) 0f else -0.01f, TU.hot(f, i, main.emphasis(), aqua, white), alpha * p)
            fx.wordXf(f.c, w, sc, sc, rot, 0f, dy)
        }
        drawNext(f, white, 0.4f * alpha)
    }
}

// 43. STICKER STORY — paper layers and sticker-like labels slide, rotate and pop around centre-stage lyrics.
class StickerStoryTemplate : MotionTemplate("STICKER", "Sticker Story", "Layered paper stickers, doodles and playful motion", 0xFFFF8C68.toInt(), 0xFFFFE7B8.toInt()) {
    override val bgColor = 0xFFFFE7B8.toInt()
    private val ink = MotionInk(); private val dark = 0xFF28232C.toInt(); private val coral = 0xFFFF765F.toInt(); private val blue = 0xFF4F8DD8.toInt()
    override fun compose(b: Beat, e: Env) = centered(b, e, Faces.black, 0.30f, 0.145f)
    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val d = f.dp; val m = f.env.m
        fx.fill(c, bgColor); fx.grain(c, f.w, f.h, 0.1f, f.frameNo / 5)
        for (i in 0..8) fx.dot(c, f.w * Rng.f(73, i), f.h * Rng.f(83, i), d * (1.2f + i % 3), 0xFFB89C78.toInt(), 0.22f)
        val p = Ease.outBack(f.seg(0f, 700f))
        c.save(); c.rotate(-7f * (1f - p) - 3f, f.w * 0.5f, f.h * 0.52f)
        fx.rrect(c, f.w * 0.12f + d * 5f, f.h * 0.32f + d * 7f, f.w * 0.88f + d * 5f, f.h * 0.7f + d * 7f, d * 12f, dark, 0.13f)
        fx.rrect(c, f.w * 0.12f, f.h * 0.32f, f.w * 0.88f, f.h * 0.7f, d * 12f, 0xFFFFFFFF.toInt(), 1f)
        fx.rect(c, f.w * 0.12f, f.h * 0.32f, f.w * 0.88f, f.h * 0.38f, 0xFFFFF7E8.toInt(), 1f)
        c.restore()
        c.save(); c.rotate(8f * (1f - p) + 7f, f.w * 0.79f, f.h * 0.265f)
        fx.rrect(c, f.w * 0.64f, f.h * 0.19f, f.w * 0.92f, f.h * 0.29f, d * 7f, coral, 1f)
        TU.label(f, "NEW FEELING", f.w * 0.78f, f.h * 0.245f, d * 8f, 0xFFFFFFFF.toInt(), 1f, Faces.black, 0.03f, Paint.Align.CENTER)
        c.restore()
        c.save(); c.rotate(-10f * (1f - p) - 8f, f.w * 0.2f, f.h * 0.73f)
        fx.rrect(c, f.w * 0.07f, f.h * 0.68f, f.w * 0.34f, f.h * 0.77f, d * 5f, blue, 1f)
        TU.label(f, "SIDE A", f.w * 0.205f, f.h * 0.735f, d * 9f, 0xFFFFFFFF.toInt(), 1f, Faces.mono, 0.05f, Paint.Align.CENTER)
        c.restore()
        ink.star(c, f.w * 0.15f, f.h * 0.25f, m * 0.055f, f.clock * 12f, coral, 0.95f, Ease.outCubic(f.seg(200f, 850f)))
        ink.heart(c, f.w * 0.84f, f.h * 0.76f, m * 0.06f, 12f + 4f * sin(f.clock), coral, 0.9f, p)
        ink.arrow(c, f.w * 0.48f, f.h * 0.79f, m * 0.12f, 8f, dark, 0.65f, p)
    }
    override fun foreground(f: Frame) {
        val main = f.comp.b(0); val fx = f.fx; val alpha = 1f - Ease.inCubic(f.out)
        for (i in main.words.indices) {
            val w = main.words[i]; val p = Ease.outBack(f.stag(i, main.words.size, 70f, 440f), 2.0f)
            val wobble = sin(f.clock * 2f + i) * 1.3f
            fx.text(Faces.black, if (f.beat.complex) 0f else -0.015f, TU.hot(f, i, main.emphasis(), coral, dark), alpha * Ease.clamp01(p))
            fx.wordXf(f.c, w, 0.88f + 0.12f * p.coerceIn(0f, 1f), 0.88f + 0.12f * p.coerceIn(0f, 1f), wobble, 0f, (1f - p.coerceIn(0f, 1f)) * w.size * 0.22f)
        }
        drawNext(f, dark, 0.45f * alpha)
    }
}
