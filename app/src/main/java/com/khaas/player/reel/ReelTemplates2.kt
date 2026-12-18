package com.khaas.player.reel

import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Extra helpers for the second batch of templates. */
internal object TU2 {
    /** A one-line label that shrinks (instead of overflowing) when it is wider than [maxW]. */
    fun labelFit(
        f: Frame, s: String, x: Float, y: Float, size: Float, color: Int, alpha: Float,
        face: Typeface, spacing: Float, align: Paint.Align, maxW: Float
    ) {
        if (s.isEmpty() || alpha <= 0.003f) return
        val fx = f.fx
        fx.text(face, spacing, color, alpha)
        fx.tp.textSize = size
        val w = fx.tp.measureText(s)
        if (w > maxW && w > 0f) fx.tp.textSize = size * maxW / w
        fx.tp.textAlign = align
        f.c.drawText(s, x, y, fx.tp)
        fx.tp.textAlign = Paint.Align.LEFT
    }

    /** Lines of the song joined with " / " (the way poetry is quoted in print). */
    fun join(lines: List<String>): String = lines.joinToString(" / ")
}

// ====================================================================================================== 8. DREAM
/** Soft gradients, drifting light and bokeh; the lyric rises out of the haze, slowly. */
class DreamTemplate : ReelTemplate("DREAM", "Dream", "Soft haze, floating light, slow breath", 0xFFB69CFF.toInt(), 0xFF140E24.toInt()) {
    override val bgColor = 0xFF120D20.toInt()
    private val ink = 0xFFFFF6FB.toInt()

    override fun compose(b: Beat, e: Env): Comp {
        val p = ReelLayout.paint(Faces.serifItalic, 0f)
        val box = if (e.landscape) e.box(0.14f, 0.3f, 0.86f, 0.7f) else e.box(0.1f, 0.36f, 0.9f, 0.7f)
        val main = ReelLayout.fit(p, b.tokens, box, if (b.kind == Beat.Kind.WORD) e.m * 0.2f else e.m * 0.09f, Al.C, 0.5f, 1.22f)
        val nxt = TU.small(ReelLayout.paint(Faces.serifItalic, 0f), b.nextText, e.box(0.16f, 0.84f, 0.84f, 0.9f), e.m * 0.03f, Al.C)
        return Comp(arrayOf(main, nxt), FloatArray(0), b.seed)
    }

    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val e = f.env; val dp = f.dp
        fx.vGradient(c, f.w, f.h, Col.mix(e.deep, 0xFF1B1030.toInt(), 0.55f), Col.mix(e.cool, 0xFF07050F.toInt(), 0.82f))
        val breath = 0.5f + 0.5f * sin(f.clock * 0.5f)
        for (i in 0 until 4) {
            val k = 1f + i * 0.3f
            val ox = f.w * (0.2f + 0.6f * Rng.f(21, i)) + f.w * 0.08f * sin(f.clock * 0.11f * k + i * 2f)
            val oy = f.h * (0.15f + 0.7f * Rng.f(22, i)) + f.h * 0.05f * cos(f.clock * 0.09f * k + i)
            val r = e.m * (0.5f + 0.3f * Rng.f(23, i)) * (0.92f + 0.12f * breath)
            val col = when (i % 3) { 0 -> e.bright; 1 -> e.alt; else -> e.cool }
            fx.glow(c, ox, oy, r, col, 0.17f + 0.06f * sin(f.clock * 0.3f + i), add = true)
        }
        // bokeh: soft discs with a faint rim, drifting upward at different depths
        for (i in 0 until 11) {
            val depth = Rng.f(31, i)
            val x = Rng.frac(Rng.f(32, i) + f.clock * 0.004f * (0.5f + depth) + 0.02f * sin(f.clock * 0.2f + i)) * f.w
            val y = Rng.frac(Rng.f(33, i) - f.clock * 0.012f * (0.4f + depth)) * f.h
            val r = (10f + 34f * depth) * dp
            val tw = 0.6f + 0.4f * sin(f.clock * 0.7f + i * 1.9f)
            fx.glow(c, x, y, r, if (i % 2 == 0) TU.WHITE else e.alt, 0.1f * tw, add = true)
            fx.ring(c, x, y, r * 0.5f, dp * 0.8f, TU.WHITE, 0.05f * tw)
        }
        fx.ring(c, f.w * 0.5f, f.h * 0.46f, e.m * 0.44f * (1f + 0.03f * breath), dp, ink, 0.07f)
        fx.particles(c, f.w, f.h, 22, 5, f.clock, TU.WHITE, 0.5f, 0.6f * dp, 1.8f * dp, 0.01f, 0.004f)
        fx.vignette(c, f.w, f.h, 0.55f)
    }

    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val main = f.comp.b(0); val nxt = f.comp.b(1)
        val acc = f.env.bright
        val n = main.words.size
        val ao = 1f - Ease.inQuad(f.out)
        val rise = -Ease.inCubic(f.out) * main.size * 0.35f
        fx.text(Faces.serifItalic, 0f, ink, 1f)
        fx.shadow(main.size * 0.4f, Col.withAlpha(acc, 0.75f))
        for (i in main.words.indices) {
            val w = main.words[i]
            val p = Ease.outQuad(f.stag(i, n, 140f, 900f))
            if (p <= 0.003f) continue
            val live = if (f.hasWordTiming) (if (f.wordAge(i) >= 0f) 1f else 0.55f) else 1f
            fx.textColor(ink, p * ao * live)
            val sc = Ease.lerp(0.94f, 1f, p)
            fx.wordXf(c, w, sc, sc, 0f, 0f, (1f - p) * w.size * 0.3f + rise)
        }
        fx.noShadow()
        val a = f.seg(700f, 1300f) * ao
        if (!nxt.isEmpty && a > 0.01f) { fx.text(Faces.serifItalic, 0f, ink, 0.42f * a); fx.block(c, nxt) }
    }
}

// ====================================================================================================== 9. KINETIC
/** Aggressive word-level type: every word slams in from a side, the key word gets a block, a flash wipes each cut. */
class KineticTemplate : ReelTemplate("KINETIC", "Kinetic", "Words slam in, hard cuts, giant outlines", 0xFFFFE14D.toInt(), 0xFF0B0B0C.toInt()) {
    override val bgColor = 0xFF0B0B0C.toInt()
    private val ink = 0xFFF6F6F2.toInt()

    override fun compose(b: Beat, e: Env): Comp {
        val v = (b.variant + b.index) % 3
        val p = ReelLayout.paint(Faces.condensed, if (b.complex) 0f else -0.02f)
        val box = if (e.landscape) e.box(0.06f, 0.14f, 0.94f, 0.86f) else e.box(0.05f, 0.16f, 0.95f, 0.84f)
        val ratios = when (v) {
            0 -> floatArrayOf(1f, 0.7f, 1f, 0.55f, 0.9f, 0.6f)
            1 -> floatArrayOf(0.6f, 1f, 0.75f, 1f, 0.5f, 0.85f)
            else -> floatArrayOf(0.9f, 0.55f, 1f, 0.8f, 0.6f, 1f)
        }
        val aligns = when (v) { 0 -> intArrayOf(Al.L, Al.R); 1 -> intArrayOf(Al.R, Al.L); else -> intArrayOf(Al.C, Al.L, Al.R) }
        val main = ReelLayout.stack(p, TU.toks(b, true), box, ratios, aligns, 6, if (b.kind == Beat.Kind.WORD) e.m * 0.4f else e.m * 0.27f, 0.94f, 0.5f)
        val nxt = TU.small(ReelLayout.paint(Faces.condensed, 0.04f), b.nextText, e.box(0.1f, 0.9f, 0.94f, 0.945f), e.m * 0.03f, Al.L, true)
        val em = main.emphasis()
        val big = if (main.words.isEmpty()) "" else main.words[em].text
        return Comp(arrayOf(main, nxt), floatArrayOf(em.toFloat()), b.seed, arrayOf(big, TU.counter(b)))
    }

    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val dp = f.dp; val acc = f.env.bright
        fx.fill(c, bgColor)
        // the line's key word, huge, outlined and cropped by the screen edge
        val big = f.comp.s(0)
        if (f.active && big.isNotEmpty()) {
            val prog = Ease.clamp01(f.t / f.dur)
            fx.text(Faces.condensed, 0f, ink, 0.1f)
            fx.outline(1.6f * dp)
            fx.tp.textSize = f.h * 0.46f
            f.c.drawText(big, -f.w * 0.06f - prog * f.w * 0.08f, f.h * 0.64f, fx.tp)
            fx.filled()
        }
        fx.rect(c, 0f, 0f, f.w * f.songProgress, 3f * dp, acc, 1f)
        // a flash wipes across on every cut (only on strong lines)
        if (f.active && f.beat.energy > 0.5f && !f.calm) {
            val p = Ease.seg(f.t, 0f, 280f)
            if (p < 1f) {
                val x = Ease.lerp(-f.w * 0.3f, f.w * 1.3f, Ease.outExpo(p))
                c.save(); c.rotate(-12f, f.w / 2f, f.h / 2f)
                fx.rect(c, x - f.w * 0.5f, -f.h * 0.3f, x, f.h * 1.3f, acc, (1f - p) * 0.85f)
                c.restore()
            }
        }
    }

    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val dp = f.dp; val comp = f.comp
        val main = comp.b(0); val nxt = comp.b(1)
        val acc = f.env.bright
        val n = main.words.size
        val emph = comp.p(0).toInt()
        val hi = if (f.hasWordTiming) f.activeWord() else emph
        val ao = 1f - Ease.inCubic(f.out)
        val shk = Ease.hit(f.t, 170f) * (if (f.beat.energy > 0.55f) 1f else 0.35f) * (if (f.calm) 0f else 1f)
        val st = floor(f.t / 28f).toInt()
        c.save()
        c.translate(Rng.s(comp.seed, st) * shk * 7f * dp, Rng.s(comp.seed, st + 9) * shk * 5f * dp)
        TU.label(f, f.comp.s(1), f.w * 0.05f, f.h * 0.075f, 11f * dp, ink, 0.6f * ao)
        val spacing = if (f.beat.complex) 0f else -0.02f
        for (i in main.words.indices) {
            val w = main.words[i]
            val pc = Ease.outExpo(f.stag(i, n, 75f, 460f))
            if (pc <= 0.001f) continue
            val dir = if (w.line % 2 == 0) -1f else 1f
            val ox = dir * (1f - pc) * f.w * 0.9f - dir * Ease.inCubic(f.out) * f.w * 0.8f
            val sc = 1f + 0.35f * (1f - pc)
            val rot = dir * (1f - pc) * 7f
            if (i == hi) {
                val bw = Ease.outCubic(f.seg(260f, 520f))
                val pad = w.size * 0.07f
                fx.rect(c, w.x - pad + ox, w.top + w.size * 0.08f, w.x - pad + ox + (w.w + pad * 2f) * bw, w.bottom - w.size * 0.02f, acc, ao)
            }
            fx.text(Faces.condensed, spacing, if (i == hi) TU.BLACK else ink, ao)
            fx.wordXf(c, w, sc, sc, rot, ox, 0f)
        }
        c.restore()
        val na = f.seg(500f, 800f) * ao
        if (!nxt.isEmpty && na > 0.01f) {
            TU.label(f, "NEXT", nxt.left, nxt.top - 5f * dp, 9f * dp, acc, na, Faces.condensed, 0.2f)
            fx.text(Faces.condensed, 0.04f, ink, 0.5f * na); fx.block(c, nxt)
        }
    }
}

// ====================================================================================================== 10. CINEMA
/** Letterboxed film frame: warm light leaks, an anamorphic streak, slow subtitles that bloom word by word. */
class CinemaTemplate : ReelTemplate("CINEMA", "Cinema", "Letterbox, light leaks, slow subtitles", 0xFFFFB46B.toInt(), 0xFF000000.toInt()) {
    override val bgColor = 0xFF020203.toInt()
    private val ink = 0xFFF3E9D6.toInt()

    override fun compose(b: Beat, e: Env): Comp {
        val p = ReelLayout.paint(Faces.serif, if (b.complex) 0f else 0.03f)
        val box = if (e.landscape) e.box(0.14f, 0.5f, 0.86f, 0.8f) else e.box(0.1f, 0.54f, 0.9f, 0.79f)
        val main = ReelLayout.fit(p, b.tokens, box, if (b.kind == Beat.Kind.WORD) e.m * 0.15f else e.m * 0.064f, Al.C, 1f, 1.3f)
        val nxt = TU.small(ReelLayout.paint(Faces.serifItalic, 0f), b.nextText, e.box(0.16f, 0.9f, 0.84f, 0.95f), e.m * 0.026f, Al.C)
        return Comp(arrayOf(main, nxt), FloatArray(0), b.seed)
    }

    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val e = f.env; val dp = f.dp
        fx.vGradient(c, f.w, f.h, Col.mix(e.deep, TU.BLACK, 0.82f), 0xFF020203.toInt())
        val warm = Col.mix(e.bright, 0xFFFF9A4D.toInt(), 0.6f)
        val kick = if (f.active) Ease.hit(f.t, 1400f) * (0.4f + 0.6f * f.beat.energy) else 0f
        // light leaks bleeding in from the frame edges
        fx.glow(c, -f.w * 0.04f, f.h * (0.36f + 0.14f * sin(f.clock * 0.13f)), e.m * 0.8f, warm, 0.26f + 0.1f * kick, add = true)
        fx.glow(c, f.w * 1.04f, f.h * (0.62f + 0.1f * cos(f.clock * 0.11f)), e.m * 0.7f, e.cool, 0.16f, add = true)
        // anamorphic streak
        c.save(); c.translate(f.w * (0.5f + 0.06f * sin(f.clock * 0.2f)), f.h * 0.44f); c.scale(1f, 0.035f)
        fx.glow(c, 0f, 0f, f.w * 0.95f, warm, 0.14f + 0.3f * kick, add = true)
        c.restore()
        fx.particles(c, f.w, f.h, 20, 9, f.clock, ink, 0.38f, 0.5f * dp, 1.5f * dp, 0.006f, 0.003f)
        fx.grain(c, f.w, f.h, 0.1f, f.frameNo / 2)
        fx.vignette(c, f.w, f.h, 0.9f)
        // letterbox bars + title card
        val bar = f.h * 0.11f
        fx.rect(c, 0f, 0f, f.w, bar, TU.BLACK, 1f)
        fx.rect(c, 0f, f.h - bar, f.w, f.h, TU.BLACK, 1f)
        TU2.labelFit(f, f.titleUp, f.w * 0.08f, bar * 0.62f, 9.5f * dp, ink, 0.55f, Faces.medium, 0.22f, Paint.Align.LEFT, f.w * 0.55f)
        TU2.labelFit(f, f.timeText, f.w * 0.92f, bar * 0.62f, 9.5f * dp, ink, 0.4f, Faces.mono, 0.15f, Paint.Align.RIGHT, f.w * 0.2f)
    }

    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val dp = f.dp
        val main = f.comp.b(0); val nxt = f.comp.b(1)
        val acc = Col.mix(f.env.bright, 0xFFFFD79A.toInt(), 0.5f)
        val n = main.words.size
        val ao = 1f - Ease.inQuad(f.out)
        val zoom = 1f + 0.04f * Ease.clamp01(f.t / f.dur)
        c.save()
        fx.camera(c, f.w, f.h, zoom, 0f, 0f, 0f)
        // a thin rule grows from the centre above the subtitle
        val rp = Ease.outExpo(f.seg(0f, 700f))
        val cx = f.w / 2f; val half = main.width * 0.5f * rp
        fx.line(c, cx - half, main.top - 12f * dp, cx + half, main.top - 12f * dp, dp, acc, 0.55f * ao)
        fx.text(Faces.serif, if (f.beat.complex) 0f else 0.03f, ink, 1f)
        fx.shadow(main.size * 0.12f, 0xB3000000.toInt())
        for (i in main.words.indices) {
            val w = main.words[i]
            val p = Ease.outQuad(f.stag(i, n, 160f, 1000f))
            if (p <= 0.003f) continue
            val live = if (f.hasWordTiming) (if (f.wordAge(i) >= 0f) 1f else 0.5f) else 1f
            val hot = f.hasWordTiming && f.activeWord() == i
            fx.textColor(if (hot) acc else ink, p * ao * live)
            fx.word(c, w, (1f - p) * w.size * 0.12f * (if (w.cx < cx) -1f else 1f), (1f - p) * w.size * 0.14f)
        }
        fx.noShadow()
        c.restore()
        val a = f.seg(700f, 1300f) * ao
        if (!nxt.isEmpty && a > 0.01f) { fx.text(Faces.serifItalic, 0f, ink, 0.45f * a); fx.block(c, nxt) }
    }
}
