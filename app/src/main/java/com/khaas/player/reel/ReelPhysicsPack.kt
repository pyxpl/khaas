package com.khaas.player.reel

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Physics and particle templates. The lyric is split into letters (or words) that really move: they fall, collide, float,
 * swing, topple, fly together and react to the phone's tilt and shake. Simulations are deterministic ([ReelPhysics.kt]):
 * the ones that can be replayed are recorded once on the background thread, the live ones step a small world per frame.
 */

/** Letter-sized units of one composed block: where each letter's centre is at rest, and how big it is. */
internal class Letters(
    val n: Int, val word: IntArray, val cl: IntArray, val hx: FloatArray, val hy: FloatArray,
    val cw: FloatArray, val size: FloatArray
)

internal object PU {
    const val RAD = 57.29578f

    fun letters(main: Block): Letters {
        var n = 0
        for (w in main.words) n += w.n
        val word = IntArray(n); val cl = IntArray(n); val hx = FloatArray(n); val hy = FloatArray(n)
        val cw = FloatArray(n); val sz = FloatArray(n)
        var g = 0
        for (wi in main.words.indices) {
            val w = main.words[wi]
            for (k in 0 until w.n) {
                word[g] = wi; cl[g] = k
                cw[g] = w.cuts[k + 1] - w.cuts[k]
                hx[g] = w.x + w.cuts[k] + cw[g] / 2f
                hy[g] = w.y - w.size * 0.33f
                sz[g] = w.size
                g++
            }
        }
        return Letters(n, word, cl, hx, hy, cw, sz)
    }

    fun radius(l: Letters, i: Int): Float = max(l.size[i] * 0.22f, l.cw[i] * 0.46f)

    /** Draws letter [i] centred on (x, y), turned by [rot] radians. The text paint (face, colour) is set by the caller. */
    fun draw(f: Frame, main: Block, l: Letters, i: Int, x: Float, y: Float, rot: Float, sx: Float = 1f, sy: Float = 1f) {
        val w = main.words[l.word[i]]
        val c = f.c
        c.save(); c.translate(x, y)
        if (rot != 0f) c.rotate(rot * RAD)
        if (sx != 1f || sy != 1f) c.scale(sx, sy)
        f.fx.cluster(c, w, l.cl[i], -(w.x + w.cuts[l.cl[i]]) - l.cw[i] / 2f, -w.y + w.size * 0.33f)
        c.restore()
    }

    fun nextLine(f: Frame, face: android.graphics.Typeface, color: Int, alpha: Float) {
        val nxt = f.comp.b(1)
        if (nxt.isEmpty || alpha <= 0.01f) return
        f.fx.text(face, 0f, color, alpha); f.fx.block(f.c, nxt)
    }
}

// ====================================================================================================== SWARM
/** A cloud of particles sampled from the real shape of the words swirls in, shimmers with the music and blows apart. */
class SwarmTemplate : ReelTemplate("SWARM", "Swarm", "Hundreds of particles swirl into the words", 0xFF6DE6D2.toInt(), 0xFF05100F.toInt()) {
    override val bgColor = 0xFF050B0E.toInt()
    override val usesLevel = true
    override val heavy = true
    override val badge = "PARTICLES"
    private val ink = 0xFFEFFFFB.toInt()

    private class Data(
        val n: Int, val tx: FloatArray, val ty: FloatArray, val sx: FloatArray, val sy: FloatArray,
        val dl: FloatArray, val ph: FloatArray, val posA: FloatArray, val posB: FloatArray, val cx: Float, val cy: Float
    )

    /** Renders the words into a small alpha bitmap and keeps ~1000 of the inked pixels as particle targets (x, y pairs, screen px). */
    private fun sample(main: Block, face: android.graphics.Typeface, spacing: Float, seed: Int): FloatArray {
        val s = 0.34f
        val pad = 4f
        val bw = ((main.right - main.left + pad * 2f) * s).toInt().coerceAtLeast(8)
        val bh = ((main.bottom - main.top + pad * 2f) * s).toInt().coerceAtLeast(8)
        val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ALPHA_8)
        val cv = Canvas(bmp)
        val pt = Paint(Paint.ANTI_ALIAS_FLAG)
        pt.typeface = face; pt.color = -1; pt.letterSpacing = spacing
        for (w in main.words) {
            pt.textSize = w.size * s
            cv.drawText(w.text, (w.x - main.left + pad) * s, (w.y - main.top + pad) * s, pt)
        }
        val px = IntArray(bw * bh)
        bmp.getPixels(px, 0, bw, 0, 0, bw, bh)
        bmp.recycle()
        var ink = 0
        for (v in px) if ((v ushr 24) > 110) ink++
        if (ink == 0) return FloatArray(0)
        val stride = max(1, ink / 1000)
        val out = FloatArray(2 * (ink / stride + 2))
        var o = 0; var seen = 0
        for (y in 0 until bh) for (x in 0 until bw) {
            if ((px[y * bw + x] ushr 24) <= 110) continue
            if (seen++ % stride != 0) continue
            out[o++] = main.left - pad + (x + 0.5f + Rng.s(seed, o) * 0.5f) / s
            out[o++] = main.top - pad + (y + 0.5f + Rng.s(seed, o + 1) * 0.5f) / s
        }
        return out.copyOf(o)
    }

    override fun compose(b: Beat, e: Env): Comp {
        val box = if (e.landscape) e.box(0.08f, 0.26f, 0.92f, 0.74f) else e.box(0.07f, 0.32f, 0.93f, 0.66f)
        val sp = if (b.complex) 0f else -0.01f
        val main = ReelLayout.fit(ReelLayout.paint(Faces.black, sp), TU.toks(b, true), box,
            if (b.kind == Beat.Kind.WORD) e.m * 0.3f else e.m * 0.13f, Al.C, 0.5f, 1.04f, true, false)
        val nxt = TU.small(ReelLayout.paint(Faces.medium, 0f), b.nextText, e.box(0.14f, 0.82f, 0.86f, 0.88f), e.m * 0.03f, Al.C)
        val pts = if (main.isEmpty) FloatArray(0) else sample(main, Faces.black, sp, b.seed)
        val n = pts.size / 2
        val tx = FloatArray(n) { pts[it * 2] }; val ty = FloatArray(n) { pts[it * 2 + 1] }
        val sx = FloatArray(n); val sy = FloatArray(n); val dl = FloatArray(n); val ph = FloatArray(n)
        val cx = main.cx; val cy = main.cy
        for (i in 0 until n) {
            val a = Rng.f(b.seed, i) * 6.2831855f
            val r = e.m * (0.55f + 0.65f * Rng.f(b.seed, i + 5000))
            sx[i] = cx + cos(a) * r * 1.3f; sy[i] = cy + sin(a) * r
            dl[i] = 20f + 260f * Rng.f(b.seed, i + 9000) + 190f * (tx[i] / e.w)
            ph[i] = Rng.f(b.seed, i + 13000) * 6.2831855f
        }
        val d = Data(n, tx, ty, sx, sy, dl, ph, FloatArray(n * 2), FloatArray(n * 2), cx, cy)
        return Comp(arrayOf(main, nxt), FloatArray(0), b.seed, emptyArray(), n * 56 + 8000).also { it.extra = d }
    }

    override fun background(f: Frame) {
        val fx = f.fx; val e = f.env
        fx.vGradient(f.c, f.w, f.h, Col.mix(e.deep, TU.BLACK, 0.9f), 0xFF03070A.toInt())
        val lv = f.level
        fx.glow(f.c, f.w * 0.5f, f.h * 0.46f, e.m * (0.7f + 0.25f * lv), e.deep, 0.24f + 0.2f * lv, add = true)
        fx.particles(f.c, f.w, f.h, 30, 41, f.clock, TU.WHITE, 0.4f, 0.6f * f.dp, 1.6f * f.dp, 0.012f, 0.005f)
        fx.vignette(f.c, f.w, f.h, 0.6f)
    }

    override fun foreground(f: Frame) {
        val d = f.comp.extra as? Data ?: return
        val fx = f.fx; val c = f.c; val acc = f.env.bright
        val ex = Ease.inQuad(f.out)
        val shimmer = f.dp * (1.0f + 3.4f * f.level)
        val step = if (f.lite) 2 else 1
        var na = 0; var nb = 0
        var i = 0
        while (i < d.n) {
            val q = Ease.seg(f.t, d.dl[i], d.dl[i] + 820f)
            val k = Ease.outCubic(q)
            var x = Ease.lerp(d.sx[i], d.tx[i], k); var y = Ease.lerp(d.sy[i], d.ty[i], k)
            // curved flight: sideways bulge that vanishes on arrival
            val bulge = sin(q * PI.toFloat()) * 0.32f
            x += -(d.ty[i] - d.sy[i]) * bulge; y += (d.tx[i] - d.sx[i]) * bulge
            if (q >= 1f) { x += sin(f.clock * 2.6f + d.ph[i]) * shimmer; y += cos(f.clock * 2.1f + d.ph[i] * 1.3f) * shimmer }
            if (ex > 0f) {
                var dx = d.tx[i] - d.cx; var dy = d.ty[i] - d.cy
                val dd = sqrt(dx * dx + dy * dy) + 1f
                dx /= dd; dy /= dd
                val sp = f.w * (0.25f + 0.4f * (d.ph[i] / 6.2831855f))
                x += dx * ex * sp; y += dy * ex * sp + ex * ex * f.h * 0.3f
            }
            if (i % 3 == 0) { d.posB[nb++] = x; d.posB[nb++] = y } else { d.posA[na++] = x; d.posA[na++] = y }
            i += step
        }
        val a = 1f - ex
        fx.points(c, d.posB, nb / 2, 8f * f.dp, acc, 0.1f * a, add = true)
        fx.points(c, d.posA, na / 2, 2.5f * f.dp, ink, 0.95f * a)
        fx.points(c, d.posB, nb / 2, 2.8f * f.dp, acc, 0.95f * a)
        PU.nextLine(f, Faces.medium, ink, 0.4f * f.seg(1000f, 1400f) * a)
    }
}

// ====================================================================================================== SWING
/** Every word is a paper tag on two strings from a rail: they swing in with real pendulum timing; tilt leans them, shake sets them off. */
class SwingTemplate : ReelTemplate("SWING", "Swing", "Word tags swing on strings. Tilt and shake them", 0xFFFFD27A.toInt(), 0xFF15110C.toInt()) {
    override val bgColor = 0xFF100D0A.toInt()
    override val usesTilt = true
    override val badge = "PHYSICS"
    private val paper = 0xFFF3EDE0.toInt()
    private val dark = 0xFF1C1B20.toInt()
    private class Kick { var at = -1e9f; var amp = 0f }

    override fun compose(b: Beat, e: Env): Comp {
        val sp = if (b.complex) 0f else -0.01f
        val box = if (e.landscape) e.box(0.08f, 0.36f, 0.92f, 0.7f) else e.box(0.07f, 0.4f, 0.93f, 0.68f)
        val main = ReelLayout.fit(ReelLayout.paint(Faces.black, sp), TU.toks(b, true), box,
            if (b.kind == Beat.Kind.WORD) e.m * 0.2f else e.m * 0.09f, Al.C, 0.5f, 1.55f, true, false)
        val nxt = TU.small(ReelLayout.paint(Faces.medium, 0f), b.nextText, e.box(0.14f, 0.84f, 0.86f, 0.9f), e.m * 0.028f, Al.C)
        return Comp(arrayOf(main, nxt), FloatArray(0), b.seed).also { it.extra = Kick() }
    }

    override fun background(f: Frame) {
        val fx = f.fx; val e = f.env
        fx.vGradient(f.c, f.w, f.h, Col.mix(e.deep, 0xFF1A130C.toInt(), 0.6f), 0xFF090705.toInt())
        fx.glow(f.c, f.w * 0.5f, -f.h * 0.04f, e.m * 1.1f, e.bright, 0.2f, add = true)
        fx.vignette(f.c, f.w, f.h, 0.6f)
    }

    override fun foreground(f: Frame) {
        val kick = f.comp.extra as? Kick ?: return
        val fx = f.fx; val c = f.c; val dp = f.dp; val main = f.comp.b(0); val acc = f.env.bright
        if (f.shake > 0f) { kick.at = f.t; kick.amp = 0.9f }
        val ao = 1f - Ease.inQuad(f.out)
        val barY = main.top - f.env.m * 0.1f
        val inA = Ease.outCubic(f.seg(0f, 220f)) * ao
        val l = f.w * 0.06f; val r = f.w * 0.94f
        fx.rect(c, l, barY - dp * 1.5f, r, barY + dp * 1.5f, 0xFFB9B2A6.toInt(), inA)
        fx.rect(c, l - dp * 2f, barY - dp * 11f, l + dp * 2f, barY + dp * 11f, 0xFF8C857A.toInt(), inA)
        fx.rect(c, r - dp * 2f, barY - dp * 11f, r + dp * 2f, barY + dp * 11f, 0xFF8C857A.toInt(), inA)
        val emph = main.emphasis()
        val tt = f.t / 1000f
        val eq = if (f.tiltLive) f.tiltX.coerceIn(-0.7f, 0.7f) * 0.42f else 0f
        val kt = (f.t - kick.at) / 1000f
        val spacing = if (f.beat.complex) 0f else -0.01f
        for (i in main.words.indices) {
            val w = main.words[i]
            val len = max(f.env.m * 0.1f, w.cy - barY)
            val om = 4.49f * sqrt(0.3f * f.env.m / len)
            val sign = if (i % 2 == 0) 1f else -1f
            var th = eq + sign * 0.62f * (0.6f + 0.4f * f.beat.energy) * exp(-tt / 1.7f) * cos(om * tt)
            if (kick.amp > 0f && kt >= 0f) th += kick.amp * sign * exp(-kt / 1.1f) * sin(om * kt)
            th += Ease.inCubic(f.out) * sign * 0.5f
            val pad = w.size * 0.2f
            val top = w.top + w.size * 0.06f; val bot = w.bottom - w.size * 0.04f
            val hot = if (f.hasWordTiming) f.activeWord() == i else i == emph
            c.save()
            c.rotate(th * PU.RAD, w.cx, barY)
            fx.line(c, w.cx, barY, w.x - pad * 0.6f, top, dp * 1.1f, 0xFFD9D2C4.toInt(), 0.7f * ao)
            fx.line(c, w.cx, barY, w.x + w.w + pad * 0.6f, top, dp * 1.1f, 0xFFD9D2C4.toInt(), 0.7f * ao)
            fx.rrect(c, w.x - pad + dp * 3f, top + dp * 4f, w.x + w.w + pad + dp * 3f, bot + dp * 4f, dp * 6f, TU.BLACK, 0.3f * ao)
            fx.rrect(c, w.x - pad, top, w.x + w.w + pad, bot, dp * 6f, if (hot) acc else paper, ao)
            fx.dot(c, w.cx, top + dp * 5f, dp * 2.2f, bgColor, ao)
            fx.text(Faces.black, spacing, dark, ao)
            fx.word(c, w)
            c.restore()
        }
        PU.nextLine(f, Faces.medium, paper, 0.45f * f.seg(900f, 1300f) * ao)
    }
}

// ====================================================================================================== WATER
/** Letters drop into a pool: splash, sink, bob back up and float on the waves while ripples spread from every impact. */
class WaterTemplate : ReelTemplate("WATER", "Water", "Letters splash into a pool and float on the waves", 0xFF4CC9F0.toInt(), 0xFF04121F.toInt()) {
    override val bgColor = 0xFF06182A.toInt()
    override val usesLevel = true
    override val badge = "PHYSICS"
    private val ink = 0xFFF4FBFF.toInt()

    private fun surf(x: Float, clock: Float, a: Float): Float =
        a * sin(x * 0.011f + clock * 1.3f) + a * 0.6f * sin(x * 0.021f - clock * 1.9f)

    override fun compose(b: Beat, e: Env): Comp {
        val sp = if (b.complex) 0f else -0.01f
        val box = if (e.landscape) e.box(0.08f, 0.26f, 0.92f, 0.72f) else e.box(0.07f, 0.3f, 0.93f, 0.62f)
        val main = ReelLayout.fit(ReelLayout.paint(Faces.black, sp), TU.toks(b, true), box,
            if (b.kind == Beat.Kind.WORD) e.m * 0.3f else e.m * 0.125f, Al.C, 0.5f, 1.08f, true, !b.complex)
        val nxt = TU.small(ReelLayout.paint(Faces.medium, 0f), b.nextText, e.box(0.14f, 0.9f, 0.86f, 0.945f), e.m * 0.028f, Al.C)
        val l = PU.letters(main)
        return Comp(arrayOf(main, nxt), FloatArray(0), b.seed, emptyArray(), l.n * 60 + 6000).also { it.extra = l }
    }

    private fun waterLine(f: Frame): Float {
        val main = f.comp.b(0)
        return if (main.isEmpty) f.h * 0.55f else main.top + main.height * 0.62f
    }

    override fun background(f: Frame) {
        val fx = f.fx; val e = f.env
        fx.vGradient(f.c, f.w, f.h, Col.mix(e.cool, 0xFF0A2A4A.toInt(), 0.6f), 0xFF03101C.toInt())
        fx.glow(f.c, f.w * 0.5f, f.h * 0.12f, e.m * 0.9f, e.bright, 0.14f, add = true)
    }

    override fun foreground(f: Frame) {
        val l = f.comp.extra as? Letters ?: return
        val fx = f.fx; val c = f.c; val dp = f.dp; val e = f.env
        val main = f.comp.b(0)
        val wy = waterLine(f)
        val waveA = e.m * (0.011f + 0.012f * f.level)
        val g = f.h * 2.2f
        val ex = Ease.inQuad(f.out)
        val seed = f.comp.seed
        val emph = main.emphasis()
        val sp = if (f.beat.complex) 0f else -0.01f
        val acc = e.bright
        for (i in 0 until l.n) {
            val delay = min(i * 0.045f, 0.9f) + Rng.f(seed, i) * 0.05f
            val tt = f.t / 1000f - delay
            if (tt < 0f) continue
            val height = f.h * (0.42f + 0.22f * Rng.f(seed, i + 50))
            val tf = sqrt(2f * height / g)
            val spin0 = Rng.s(seed, i + 9) * 1.3f
            var y: Float; var rot: Float
            if (tt < tf) {
                y = l.hy[i] - height + 0.5f * g * tt * tt; rot = spin0 * (1f - tt / tf)
            } else {
                val tau = tt - tf
                val wd = 6.8f; val z = 0.2f
                val amp = l.size[i] * (0.55f + 0.4f * Rng.f(seed, i + 20))
                y = l.hy[i] + amp * exp(-z * wd * tau) * sin(wd * sqrt(1f - z * z) * tau)
                rot = spin0 * 0.25f * exp(-tau * 2.4f)
                val settle = Ease.clamp01(tau / 1.1f)
                y += sin(f.clock * 1.6f + l.hx[i] * 0.012f + i * 0.4f) * l.size[i] * 0.035f * settle
                val slope = (surf(l.hx[i] + 6f, f.clock, waveA) - surf(l.hx[i] - 6f, f.clock, waveA)) / 12f
                rot += slope * 0.7f * settle
                // ripple spreading from where this letter hit the surface
                if (tau < 1.5f) {
                    val q = tau / 1.5f
                    c.save(); c.translate(l.hx[i], wy + surf(l.hx[i], f.clock, waveA)); c.scale(1f, 0.24f)
                    fx.ring(c, 0f, 0f, l.size[i] * (0.3f + 2.2f * q), dp * 1.6f, TU.WHITE, 0.5f * (1f - q) * (1f - ex))
                    c.restore()
                }
            }
            y += ex * l.size[i] * 1.6f
            fx.text(Faces.black, sp, TU.hot(f, l.word[i], emph, acc, ink), 1f - ex)
            PU.draw(f, main, l, i, l.hx[i], y, rot)
        }
        // the water itself, drawn over the letters so their lower half sits under the surface
        val step = max(16f * dp, 8f)
        val p = fx.path
        for (layer in 0 until (if (f.lite) 1 else 2)) {
            p.reset()
            val off = layer * 1.7f
            p.moveTo(0f, f.h)
            var x = 0f
            while (x <= f.w + step) { p.lineTo(x, wy + surf(x + off * 90f, f.clock + off, waveA * (1f - layer * 0.3f)) + layer * dp * 5f); x += step }
            p.lineTo(f.w + step, f.h); p.close()
            fx.fillPath(c, if (layer == 0) Col.mix(e.deep, e.cool, 0.5f) else e.cool, if (layer == 0) 0.55f else 0.3f)
        }
        p.reset()
        var x = 0f
        p.moveTo(0f, wy + surf(0f, f.clock, waveA))
        while (x <= f.w + step) { x += step; p.lineTo(x, wy + surf(x, f.clock, waveA)) }
        fx.strokePath(c, TU.WHITE, 0.45f, dp * 1.6f)
        c.save(); c.clipRect(0f, wy, f.w, f.h)
        fx.particles(c, f.w, f.h, 16, 77, f.clock, TU.WHITE, 0.3f, 0.8f * dp, 2.6f * dp, 0.05f, 0.002f)
        c.restore()
        PU.nextLine(f, Faces.medium, ink, 0.45f * f.seg(1200f, 1600f) * (1f - ex))
    }
}

// ====================================================================================================== BALLOON
/** Each word is a balloon on a string that rises, sways and bobs; when the line ends they pop in turn with a burst of confetti. */
class BalloonTemplate : ReelTemplate("BALLOON", "Balloon", "Word balloons float up, then pop into confetti", 0xFFFF6B8A.toInt(), 0xFF1A1030.toInt()) {
    override val bgColor = 0xFF140E28.toInt()
    override val badge = "PHYSICS"
    private val dark = 0xFF1A1A22.toInt()

    private fun color(e: Env, i: Int): Int = when (i % 5) {
        0 -> e.bright; 1 -> 0xFFFFD166.toInt(); 2 -> e.alt; 3 -> 0xFFFF6B8A.toInt(); else -> e.cool
    }

    override fun compose(b: Beat, e: Env): Comp {
        val sp = if (b.complex) 0f else -0.01f
        val box = if (e.landscape) e.box(0.14f, 0.22f, 0.86f, 0.6f) else e.box(0.12f, 0.26f, 0.88f, 0.58f)
        val main = ReelLayout.fit(ReelLayout.paint(Faces.black, sp), b.tokens, box,
            if (b.kind == Beat.Kind.WORD) e.m * 0.2f else e.m * 0.085f, Al.C, 0.5f, 2.1f, true, false)
        val nxt = TU.small(ReelLayout.paint(Faces.medium, 0f), b.nextText, e.box(0.14f, 0.92f, 0.86f, 0.965f), e.m * 0.026f, Al.C)
        return Comp(arrayOf(main, nxt), FloatArray(0), b.seed)
    }

    override fun background(f: Frame) {
        val fx = f.fx; val e = f.env
        fx.vGradient(f.c, f.w, f.h, Col.mix(e.deep, 0xFF241848.toInt(), 0.55f), 0xFF0A0716.toInt())
        fx.glow(f.c, f.w * 0.5f, f.h * 0.35f, e.m * 0.9f, e.alt, 0.16f, add = true)
        fx.particles(f.c, f.w, f.h, 18, 61, f.clock, TU.WHITE, 0.3f, 0.7f * f.dp, 2f * f.dp, 0.02f, 0.004f)
    }

    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val dp = f.dp; val e = f.env; val main = f.comp.b(0)
        val n = main.words.size
        val ax = f.w * 0.5f; val ay = f.h * 0.9f
        val emph = main.emphasis()
        val seed = f.comp.seed
        val sp = if (f.beat.complex) 0f else -0.01f
        val p = fx.path
        for (i in 0 until n) {
            val w = main.words[i]
            val rise = Ease.outBack(f.stag(i, n, 90f, 760f))
            if (rise <= 0.002f) continue
            val popStart = (i + 1f) / (n + 1f) * 0.6f
            val popped = f.out > popStart
            val bx = w.cx + sin(f.clock * 1.1f + i * 1.7f) * w.size * 0.1f
            val by = w.cy + (1f - rise) * f.h * 0.75f + sin(f.clock * 1.5f + i * 1.3f) * w.size * 0.07f
            val rx = w.w * 0.5f + w.size * 0.4f; val ry = w.size * 0.82f
            val col = color(e, i)
            if (!popped) {
                // string down to the hand at the bottom of the screen
                p.reset(); p.moveTo(bx, by + ry)
                p.quadTo((bx + ax) / 2f + sin(f.clock * 1.4f + i) * dp * 10f, (by + ay) / 2f, ax, ay)
                fx.strokePath(c, 0xFFEDEDED.toInt(), 0.55f, dp * 1.1f)
                fx.oval(c, bx - rx, by - ry, bx + rx, by + ry, col, 1f)
                fx.oval(c, bx - rx * 0.62f, by - ry * 0.74f, bx - rx * 0.2f, by - ry * 0.34f, TU.WHITE, 0.32f)
                p.reset(); p.moveTo(bx, by + ry - dp); p.lineTo(bx - dp * 4f, by + ry + dp * 5f); p.lineTo(bx + dp * 4f, by + ry + dp * 5f); p.close()
                fx.fillPath(c, col, 1f)
                val hot = if (f.hasWordTiming) f.activeWord() == i else i == emph
                fx.text(Faces.black, sp, if (hot) TU.WHITE else dark, 1f)
                c.save(); c.translate(bx - w.cx, by - w.cy); fx.word(c, w); c.restore()
            } else {
                val q = Ease.clamp01((f.out - popStart) / 0.3f)
                if (q < 0.25f) fx.ring(c, bx, by, ry * (1f + 2f * q), dp * 2.5f, TU.WHITE, 0.8f * (1f - q * 4f))
                for (k in 0 until 14) {
                    val ang = Rng.f(seed, i * 17 + k) * 6.2831855f
                    val spd = (0.5f + Rng.f(seed, i * 17 + k + 400)) * w.size * 3.2f
                    val px = bx + cos(ang) * spd * q
                    val py = by + sin(ang) * spd * q + w.size * 4f * q * q
                    fx.dot(c, px, py, dp * 3.2f * (1f - q * 0.6f), color(e, k + i), 1f - q)
                }
            }
        }
        PU.nextLine(f, Faces.medium, TU.WHITE, 0.5f * f.seg(1000f, 1400f) * (1f - Ease.inQuad(f.out)))
    }
}

// ====================================================================================================== DOMINO
/** Every letter is a domino lying on the floor; they stand up one after another with a little overshoot, and topple when the line ends. */
class DominoTemplate : ReelTemplate("DOMINO", "Domino", "Letters stand up like a falling wave of dominoes", 0xFFF3EEE4.toInt(), 0xFF1B1722.toInt()) {
    override val bgColor = 0xFF14111B.toInt()
    override val badge = "PHYSICS"
    private val paper = 0xFFF3EEE4.toInt()
    private val dark = 0xFF1C1B20.toInt()

    override fun compose(b: Beat, e: Env): Comp {
        val sp = if (b.complex) 0f else -0.01f
        val box = if (e.landscape) e.box(0.08f, 0.26f, 0.92f, 0.72f) else e.box(0.06f, 0.32f, 0.94f, 0.66f)
        val main = ReelLayout.fit(ReelLayout.paint(Faces.black, sp), TU.toks(b, true), box,
            if (b.kind == Beat.Kind.WORD) e.m * 0.3f else e.m * 0.12f, Al.C, 0.5f, 1.3f, true, !b.complex)
        val nxt = TU.small(ReelLayout.paint(Faces.medium, 0f), b.nextText, e.box(0.14f, 0.86f, 0.86f, 0.915f), e.m * 0.028f, Al.C)
        val l = PU.letters(main)
        return Comp(arrayOf(main, nxt), FloatArray(0), b.seed, emptyArray(), l.n * 40 + 6000).also { it.extra = l }
    }

    override fun background(f: Frame) {
        val fx = f.fx; val e = f.env
        fx.vGradient(f.c, f.w, f.h, Col.mix(e.deep, 0xFF1D1830.toInt(), 0.6f), 0xFF0A0810.toInt())
        fx.glow(f.c, f.w * 0.5f, f.h * 0.3f, e.m * 0.9f, e.alt, 0.13f, add = true)
        fx.vignette(f.c, f.w, f.h, 0.55f)
    }

    override fun foreground(f: Frame) {
        val l = f.comp.extra as? Letters ?: return
        val fx = f.fx; val c = f.c; val dp = f.dp; val main = f.comp.b(0); val acc = f.env.bright
        val total = max(1, l.n)
        val emph = main.emphasis()
        val sp = if (f.beat.complex) 0f else -0.01f
        val stepMs = min(34f, 520f / total)
        for (ln in 0 until main.lines) {
            // the floor under each line
            val w0 = main.words.firstOrNull { it.line == ln } ?: continue
            fx.line(c, main.left - dp * 6f, w0.y + w0.size * 0.2f, main.right + dp * 6f, w0.y + w0.size * 0.2f, dp * 1.2f, TU.WHITE, 0.2f * (1f - Ease.inQuad(f.out)))
        }
        for (i in 0 until l.n) {
            val w = main.words[l.word[i]]
            val x0 = w.x + w.cuts[l.cl[i]] + w.size * 0.02f
            val x1 = w.x + w.cuts[l.cl[i] + 1] - w.size * 0.02f
            val top = w.y - w.size * 0.82f; val bot = w.y + w.size * 0.2f
            val pIn = Ease.seg(f.t * f.speed, i * stepMs, i * stepMs + 640f)
            val ang: Float; val px: Float
            val pOut = Ease.seg(f.out, i.toFloat() / total * 0.55f, i.toFloat() / total * 0.55f + 0.45f)
            if (pOut > 0f) { ang = 90f * Ease.inQuad(pOut); px = x1 } else { ang = -90f * (1f - Ease.outBack(pIn, 2.4f)); px = x0 }
            val a = 1f - Ease.inCubic(pOut)
            val hot = TU.hot(f, l.word[i], emph, acc, paper)
            c.save()
            c.rotate(ang, px, bot)
            fx.rrect(c, x0 + dp * 2f, top + dp * 3f, x1 + dp * 2f, bot + dp * 3f, dp * 3f, TU.BLACK, 0.3f * a)
            fx.rrect(c, x0, top, x1, bot, dp * 3f, hot, a)
            fx.line(c, x0 + dp * 2f, top + dp * 1.5f, x1 - dp * 2f, top + dp * 1.5f, dp, TU.WHITE, 0.45f * a)
            fx.text(Faces.black, sp, dark, a)
            fx.cluster(c, w, l.cl[i])
            c.restore()
        }
        PU.nextLine(f, Faces.medium, paper, 0.45f * f.seg(1000f, 1400f) * (1f - Ease.inQuad(f.out)))
    }
}
