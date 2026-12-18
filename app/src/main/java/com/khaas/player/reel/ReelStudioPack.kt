package com.khaas.player.reel

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Studio pack: four lyric-edit styles built around one idea each.
 *  - STAGE     a follow-spot glides from word to word across a dark stage
 *  - MARKER    a highlighter sweeps under every word as it is sung, on ruled notebook paper
 *  - SNAPSHOT  each line is a handwritten Polaroid that lands on a stack of the previous ones
 *  - WAVERIDER a living waveform line with a bead that rides under the sung word
 *  - AESTHETIC pastel dreamcore: soft light, sparkles, a handwritten swoosh under the sung word
 *
 * All templates are stateless, allocate nothing per frame, never add letter spacing to complex scripts,
 * honour lite / calm (reduced motion) and use real ELRC word timing when it exists.
 */
internal object StudioKit {
    private val artPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val src = Rect()
    private val dst = RectF()

    /** Word being sung: real timing when available, otherwise spread across the first 82% of the line. */
    fun cur(f: Frame, n: Int): Int {
        if (n <= 0) return -1
        if (f.hasWordTiming) return f.activeWord()
        val span = (f.beat.durMs * 0.82f).coerceAtLeast(300f)
        return ((f.t / span) * n).toInt().coerceIn(0, n - 1)
    }

    /** Milliseconds since word [i] began (negative before it starts). */
    fun age(f: Frame, i: Int, n: Int): Float {
        if (f.hasWordTiming) return f.wordAge(i)
        val span = (f.beat.durMs * 0.82f).coerceAtLeast(300f)
        return f.t - i * span / max(1, n)
    }

    /** True for the word currently being sung. */
    fun live(f: Frame, i: Int, n: Int): Boolean =
        age(f, i, n) >= 0f && (i == n - 1 || age(f, i + 1, n) < 0f)

    /** Smoothly travelling point between the previous word and the current one. Result in f.scratch[0], [1]. */
    fun spot(f: Frame, main: Block): Boolean {
        val n = main.words.size
        if (n == 0) return false
        val i = cur(f, n)
        val ws = main.words
        val now = ws[max(i, 0)]
        val prev = if (i > 0) ws[i - 1] else now
        val k = Ease.outCubic(Ease.seg(age(f, i, n), 0f, 260f))
        f.scratch[0] = Ease.lerp(prev.cx, now.cx, k)
        f.scratch[1] = Ease.lerp(prev.cy, now.cy, k)
        return true
    }

    /** A soft four-point sparkle centred on ([x], [y]). */
    fun sparkle(fx: Fx, c: Canvas, x: Float, y: Float, r: Float, color: Int, alpha: Float) {
        if (alpha <= 0.003f || r <= 0.5f) return
        val p = fx.path
        p.reset()
        p.moveTo(x, y - r)
        p.quadTo(x, y, x + r, y)
        p.quadTo(x, y, x, y + r)
        p.quadTo(x, y, x - r, y)
        p.quadTo(x, y, x, y - r)
        p.close()
        fx.fillPath(c, color, alpha)
    }

    /** Centre-crops [bmp] into the box. */
    fun cover(c: Canvas, bmp: Bitmap?, l: Float, t: Float, r: Float, b: Float, alpha: Float) {
        if (bmp == null || bmp.isRecycled || r <= l || b <= t || alpha <= 0.003f) return
        val target = (r - l) / (b - t)
        val bw = bmp.width.toFloat(); val bh = bmp.height.toFloat()
        if (bw / bh > target) {
            val cw = bh * target; val sx = (bw - cw) / 2f
            src.set(sx.toInt(), 0, (sx + cw).toInt(), bh.toInt())
        } else {
            val ch = bw / target; val sy = (bh - ch) / 2f
            src.set(0, sy.toInt(), bw.toInt(), (sy + ch).toInt())
        }
        dst.set(l, t, r, b)
        artPaint.alpha = (Ease.clamp01(alpha) * 255f).toInt()
        c.drawBitmap(bmp, src, dst, artPaint)
    }
}

// ====================================================================================================== STAGE LIGHT
/** A dark stage. Two beams from the rig lock onto the word being sung and glide to the next one. */
class StageLightTemplate : ReelTemplate(
    "STAGE", "Stage Light", "A follow-spot glides from word to word",
    0xFFFFD27A.toInt(), 0xFF07060B.toInt()
) {
    override val bgColor = 0xFF07060B.toInt()
    override val usesLevel = true
    private val ink = 0xFFFFF8EC.toInt()
    private val beam = 0xFFFFE7B0.toInt()

    override fun compose(b: Beat, e: Env): Comp {
        val sp = if (b.complex) 0f else -0.01f
        val box = if (e.landscape) e.box(0.10f, 0.26f, 0.90f, 0.66f) else e.box(0.07f, 0.30f, 0.93f, 0.64f)
        val main = ReelLayout.fit(
            ReelLayout.paint(Faces.black, sp), b.tokens, box,
            if (b.kind == Beat.Kind.WORD) e.m * 0.26f else e.m * 0.12f, Al.C, 0.5f, 1.1f, true, !b.complex
        )
        val nxt = TU.small(ReelLayout.paint(Faces.light, 0f), b.nextText, e.box(0.14f, 0.82f, 0.86f, 0.89f), e.m * 0.03f, Al.C)
        return Comp(arrayOf(main, nxt), FloatArray(0), b.seed)
    }

    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val e = f.env; val dp = f.dp
        fx.noShadow()
        fx.vGradient(c, f.w, f.h, 0xFF0D0A12.toInt(), 0xFF030205.toInt())
        val main = f.comp.b(0)
        val tracking = f.active && StudioKit.spot(f, main)
        val sx = if (tracking) f.scratch[0] else f.w * 0.5f
        val sy = if (tracking) f.scratch[1] else f.h * 0.5f
        val on = if (f.active) 1f - Ease.inCubic(f.out) else 0.55f
        val lv = if (f.calm) 0f else f.level
        val reach = e.m * (0.34f + 0.05f * lv)
        val baseY = sy + e.m * 0.26f
        val path = fx.path
        for (k in 0..1) {
            val ox = if (k == 0) f.w * 0.12f else f.w * 0.88f
            path.reset()
            path.moveTo(ox - 8f * dp, -4f * dp)
            path.lineTo(ox + 8f * dp, -4f * dp)
            path.lineTo(sx + reach, baseY)
            path.lineTo(sx - reach, baseY)
            path.close()
            fx.fillPath(c, beam, (if (f.lite) 0.05f else 0.075f) * on)
        }
        fx.glow(c, sx, sy, e.m * (0.55f + 0.08f * lv), e.bright, (if (f.lite) 0.16f else 0.26f) * on, add = true)
        fx.oval(c, sx - reach, baseY - reach * 0.16f, sx + reach, baseY + reach * 0.16f, beam, 0.10f * on)
        if (!f.lite && !f.calm) {
            for (i in 0 until 14) {
                val px = sx + Rng.s(41, i) * reach * 0.9f
                val rise = (f.clock * (9f + 11f * Rng.f(43, i)) * dp) % f.h
                val py = ((Rng.f(42, i) * f.h - rise) % f.h + f.h) % f.h
                fx.dot(c, px, py, (0.8f + 1.4f * Rng.f(44, i)) * dp, beam, 0.22f * on)
            }
        }
        fx.vignette(c, f.w, f.h, 0.55f)
        TU2.labelFit(f, f.titleUp, f.w * 0.5f, f.h * 0.10f, 10.5f * dp, ink, 0.5f, Faces.mono, 0.14f, Paint.Align.CENTER, f.w * 0.78f)
    }

    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val main = f.comp.b(0); val nxt = f.comp.b(1)
        val e = f.env
        fx.noShadow()
        val sp = if (f.beat.complex) 0f else -0.01f
        val ao = 1f - Ease.inCubic(f.out)
        val n = main.words.size
        for (i in 0 until n) {
            val w = main.words[i]
            val p = if (f.calm) 1f else Ease.outCubic(f.stag(i, n, 45f, 360f))
            if (p <= 0.002f) continue
            val age = StudioKit.age(f, i, n)
            val live = StudioKit.live(f, i, n)
            val col = if (live) 0xFFFFFFFF.toInt() else if (age >= 0f) Col.mix(ink, e.alt, 0.18f) else ink
            val a = if (live) 1f else if (age >= 0f) 0.62f else 0.26f
            fx.text(Faces.black, sp, col, a * p * ao)
            val sc = if (live && !f.calm) 1f + 0.07f * Ease.hit(age, 320f) else 1f
            if (live && !f.lite) fx.shadow(w.size * 0.35f, Col.withAlpha(e.bright, 0.9f))
            fx.wordXf(c, w, sc, sc, 0f, 0f, (1f - p) * w.size * 0.18f)
            if (live && !f.lite) fx.noShadow()
        }
        val na = f.seg(480f, 900f) * ao
        if (!nxt.isEmpty && na > 0.01f) { fx.text(Faces.light, 0f, ink, 0.42f * na); fx.block(c, nxt) }
    }

    override fun idle(f: Frame) {
        val e = f.env
        val pulse = if (f.calm) 0f else f.level
        f.fx.ring(f.c, f.w * 0.5f, f.h * 0.5f, e.m * (0.10f + 0.03f * pulse), 2f * f.dp, e.bright, 0.45f)
    }
}

// ====================================================================================================== HIGHLIGHTER
/** Ruled notebook paper. A marker swipes under each word the moment it is sung and leaves a faint trail behind. */
class HighlighterTemplate : ReelTemplate(
    "MARKER", "Highlighter", "A marker swipes under every word as it is sung",
    0xFFFFE04A.toInt(), 0xFF14131A.toInt()
) {
    override val bgColor = 0xFF14131A.toInt()
    private val ink = 0xFFF6F3EC.toInt()
    private val dark = 0xFF16141C.toInt()

    override fun compose(b: Beat, e: Env): Comp {
        val sp = if (b.complex) 0f else -0.01f
        val box = if (e.landscape) e.box(0.12f, 0.24f, 0.88f, 0.70f) else e.box(0.11f, 0.28f, 0.90f, 0.66f)
        val main = ReelLayout.fit(
            ReelLayout.paint(Faces.black, sp), b.tokens, box,
            if (b.kind == Beat.Kind.WORD) e.m * 0.22f else e.m * 0.11f, Al.L, 0.5f, 1.3f, true, !b.complex
        )
        val nxt = TU.small(ReelLayout.paint(Faces.regular, 0f), b.nextText, e.box(0.11f, 0.80f, 0.90f, 0.87f), e.m * 0.03f, Al.L)
        return Comp(arrayOf(main, nxt), FloatArray(0), b.seed)
    }

    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val e = f.env; val dp = f.dp
        fx.noShadow()
        fx.vGradient(c, f.w, f.h, 0xFF17161F.toInt(), 0xFF0E0D13.toInt())
        fx.glow(c, f.w * 0.9f, f.h * 0.08f, e.m * 0.7f, e.bright, if (f.lite) 0.07f else 0.12f, add = true)
        val step = e.m * 0.085f
        var y = step
        while (y < f.h) {
            fx.line(c, f.w * 0.04f, y, f.w, y, 1f * dp, 0xFFFFFFFF.toInt(), 0.045f)
            y += step
        }
        fx.line(c, f.w * 0.085f, 0f, f.w * 0.085f, f.h, 1.4f * dp, e.alt, 0.22f)
        fx.vignette(c, f.w, f.h, 0.45f)
        TU2.labelFit(f, f.titleUp, f.w * 0.11f, f.h * 0.10f, 10.5f * dp, ink, 0.45f, Faces.mono, 0.12f, Paint.Align.LEFT, f.w * 0.78f)
    }

    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val main = f.comp.b(0); val nxt = f.comp.b(1)
        val e = f.env; val dp = f.dp
        fx.noShadow()
        val sp = if (f.beat.complex) 0f else -0.01f
        val ao = 1f - Ease.inCubic(f.out)
        val n = main.words.size
        for (i in 0 until n) {
            val w = main.words[i]
            val p = if (f.calm) 1f else Ease.outCubic(f.stag(i, n, 40f, 300f))
            if (p <= 0.002f) continue
            val age = StudioKit.age(f, i, n)
            val sweep = if (age < 0f) 0f else if (f.calm) 1f else Ease.outExpo(Ease.seg(age, 0f, 240f))
            val live = sweep > 0f && StudioKit.live(f, i, n)
            if (sweep > 0f) {
                val pad = w.size * 0.10f
                val gh = w.bottom - w.top
                val l = w.x - pad
                fx.rrect(
                    c, l, w.top + gh * 0.30f, l + (w.w + 2f * pad) * sweep, w.bottom - gh * 0.02f,
                    w.size * 0.12f, e.bright, (if (live) 0.95f else 0.30f) * ao * p
                )
            }
            val col = if (live) Col.mix(ink, dark, sweep) else ink
            fx.text(Faces.black, sp, col, (if (age < 0f) 0.62f else 1f) * p * ao)
            fx.wordXf(c, w, 1f, 1f, 0f, 0f, (1f - p) * w.size * 0.15f)
        }
        // A hand-drawn squiggle under repeated (chorus) lines.
        if (f.beat.chorus && !main.isEmpty) {
            val grow = f.seg(220f, 700f)
            if (grow > 0.01f) {
                val path = fx.path
                path.reset()
                val y0 = main.bottom + 8f * dp
                val x1 = main.left + (main.right - main.left) * grow
                var x = main.left
                var up = true
                path.moveTo(x, y0)
                while (x < x1) {
                    x = min(x + 10f * dp, x1)
                    path.lineTo(x, y0 + if (up) -3.2f * dp else 3.2f * dp)
                    up = !up
                }
                fx.strokePath(c, e.alt, 0.75f * ao, 2.4f * dp)
            }
        }
        val na = f.seg(480f, 900f) * ao
        if (!nxt.isEmpty && na > 0.01f) { fx.text(Faces.regular, 0f, ink, 0.4f * na); fx.block(c, nxt) }
    }

    override fun idle(f: Frame) {
        val e = f.env
        val w = f.w * 0.2f
        f.fx.rrect(f.c, f.w * 0.11f, f.h * 0.5f - 5f * f.dp, f.w * 0.11f + w, f.h * 0.5f + 5f * f.dp, 5f * f.dp, e.bright, 0.55f)
    }
}

// ====================================================================================================== SNAPSHOT
/** Every line is a Polaroid with the lyric written in the caption. It drops onto a stack of the earlier ones. */
class SnapshotTemplate : ReelTemplate(
    "SNAPSHOT", "Snapshot", "Handwritten Polaroids landing on a stack",
    0xFFF3E9D8.toInt(), 0xFF1B1713.toInt()
) {
    override val bgColor = 0xFF171310.toInt()
    override val usesLastLine = true
    private val paper = 0xFFF7F1E6.toInt()
    private val paperOld = 0xFFE4DBCB.toInt()
    private val pen = 0xFF1F1A15.toInt()
    private val tape = 0xFFFFE6A0.toInt()

    override fun compose(b: Beat, e: Env): Comp {
        val cw = min(e.w * 0.80f, e.h * 0.50f)
        val mar = cw * 0.06f
        val photo = cw - 2f * mar
        val capH = cw * 0.29f
        val ch = mar + photo + capH + mar * 0.5f
        val cl = (e.w - cw) / 2f
        val ct = e.h * 0.46f - ch / 2f
        val box = RectF(cl + mar * 1.2f, ct + mar + photo + mar * 0.35f, cl + cw - mar * 1.2f, ct + ch - mar * 0.45f)
        val main = ReelLayout.fit(ReelLayout.paint(Faces.serifItalic, 0f), b.tokens, box, cw * 0.10f, Al.C, 0.5f, 1.15f, true, false)
        val nxt = TU.small(ReelLayout.paint(Faces.serifItalic, 0f), b.nextText, e.box(0.12f, 0.85f, 0.88f, 0.91f), e.m * 0.03f, Al.C)
        return Comp(arrayOf(main, nxt), floatArrayOf(cl, ct, cw, ch, mar, photo), b.seed)
    }

    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val e = f.env; val dp = f.dp
        fx.noShadow()
        fx.vGradient(c, f.w, f.h, Col.mix(e.deep, 0xFF1B1713.toInt(), 0.72f), 0xFF0C0A08.toInt())
        fx.glow(c, f.w * 0.5f, f.h * 0.44f, e.m * 0.95f, e.bright, if (f.lite) 0.10f else 0.17f, add = true)
        fx.vignette(c, f.w, f.h, 0.6f)
        TU2.labelFit(f, f.titleUp, f.w * 0.5f, f.h * 0.10f, 10.5f * dp, paper, 0.5f, Faces.mono, 0.14f, Paint.Align.CENTER, f.w * 0.78f)
    }

    override fun foreground(f: Frame) {
        val ao = 1f - Ease.inCubic(f.out)
        val p = if (f.calm) 1f else f.seg(0f, 520f)
        drawStack(f, f.comp, f.beat.index, p, ao, true)
        val nxt = f.comp.b(1)
        val na = f.seg(520f, 920f) * ao
        if (!nxt.isEmpty && na > 0.01f) { f.fx.noShadow(); f.fx.text(Faces.serifItalic, 0f, paper, 0.45f * na); f.fx.block(f.c, nxt) }
    }

    /** Between lines the last photo and its stack stay on screen, caption left blank. */
    override fun idle(f: Frame) {
        drawStack(f, f.lastComp, f.lastBeat.index, 1f, 1f, false)
    }

    private fun rot(idx: Int): Float = Rng.s(11, idx) * 4f

    private fun drawStack(f: Frame, comp: Comp, idx: Int, p: Float, ao: Float, caption: Boolean) {
        val cw = comp.p(2)
        if (cw <= 1f) return
        val cl = comp.p(0); val ct = comp.p(1); val ch = comp.p(3); val mar = comp.p(4); val photo = comp.p(5)
        val cx = cl + cw / 2f
        val cy = ct + ch / 2f
        val ep = Ease.outBack(p)
        val settle = Ease.outCubic(p)
        val maxGhost = if (f.lite) 2 else 3
        for (k in maxGhost downTo 1) {
            val ci = idx - k
            if (ci < 0) continue
            val fromX = offX(ci, k - 1, cw); val fromY = offY(ci, k - 1, cw)
            val toX = offX(ci, k, cw); val toY = offY(ci, k, cw)
            val a = if (k == 3) 1f - settle else 1f
            val shade = 0.12f + 0.16f * min(k, 2).toFloat()
            card(
                f, cl, ct, cw, ch, mar, photo,
                cx + Ease.lerp(fromX, toX, settle), cy + Ease.lerp(fromY, toY, settle),
                rot(ci), 1f, a * ao, paperOld, shade, false
            )
            f.c.restore()
        }
        val enter = if (f.calm) 0f else (1f - ep)
        val x = cx + f.out * f.w * 0.18f
        val y = cy - enter * f.h * 0.35f + f.out * f.h * 0.04f
        val alpha = min(1f, p * 3f) * ao
        card(f, cl, ct, cw, ch, mar, photo, x, y, rot(idx) - enter * 10f + f.out * 8f, 1f, alpha, paper, 0f, true)
        if (caption) {
            val main = comp.b(0)
            val fx = f.fx
            fx.noShadow()
            for (i in main.words.indices) {
                val w = main.words[i]
                val wp = if (f.calm) 1f else Ease.outCubic(f.stag(i, main.words.size, 55f, 340f))
                if (wp <= 0.002f) continue
                val live = StudioKit.live(f, i, main.words.size)
                fx.text(Faces.serifItalic, 0f, if (live) Col.mix(pen, f.env.deep, 0.65f) else pen, (if (StudioKit.age(f, i, main.words.size) < 0f) 0.5f else 1f) * wp * ao)
                fx.word(f.c, w, 0f, (1f - wp) * w.size * 0.2f)
            }
        }
        f.c.restore()
    }

    private fun offX(card: Int, rank: Int, cw: Float): Float = if (rank == 0) 0f else Rng.s(12, card) * cw * 0.05f * rank
    private fun offY(card: Int, rank: Int, cw: Float): Float = if (rank == 0) 0f else -cw * 0.035f * rank + Rng.s(13, card) * cw * 0.015f

    /**
     * Saves the canvas, moves it so the card is drawn at ([x], [y]) rotated by [rot], draws shadow, paper, photo and tape.
     * The caller draws anything that belongs on the card and then calls restore().
     */
    private fun card(
        f: Frame, cl: Float, ct: Float, cw: Float, ch: Float, mar: Float, photo: Float,
        x: Float, y: Float, rot: Float, sc: Float, alpha: Float, paper: Int, shade: Float, taped: Boolean
    ) {
        if (alpha <= 0.003f) { f.c.save(); return }
        val c = f.c; val fx = f.fx; val dp = f.dp
        c.save()
        c.translate(x, y)
        c.rotate(rot)
        c.scale(sc, sc)
        c.translate(-(cl + cw / 2f), -(ct + ch / 2f))
        fx.rrect(c, cl + 4f * dp, ct + 9f * dp, cl + cw + 4f * dp, ct + ch + 9f * dp, 5f * dp, 0xFF000000.toInt(), 0.38f * alpha)
        fx.rrect(c, cl, ct, cl + cw, ct + ch, 4f * dp, paper, alpha)
        val pl = cl + mar; val pt = ct + mar
        val art = f.art
        if (art != null) StudioKit.cover(c, art, pl, pt, pl + photo, pt + photo, alpha)
        else fx.rect(c, pl, pt, pl + photo, pt + photo, Col.mix(f.env.deep, f.env.alt, 0.5f), alpha)
        if (shade > 0f) fx.rect(c, pl, pt, pl + photo, pt + photo, 0xFF000000.toInt(), shade * alpha)
        if (taped) {
            val tw = cw * 0.22f; val th = cw * 0.07f
            fx.rrect(c, cl + cw / 2f - tw / 2f, ct - th * 0.45f, cl + cw / 2f + tw / 2f, ct + th * 0.55f, 2f * dp, tape, 0.6f * alpha)
        }
    }
}

// ====================================================================================================== WAVE RIDER
/** A living waveform runs through the screen. The lyric sits on it and a bead rides under the word being sung. */
class WaveRiderTemplate : ReelTemplate(
    "WAVERIDER", "Wave Rider", "A bead rides the waveform under the sung word",
    0xFF6FE3FF.toInt(), 0xFF080B16.toInt()
) {
    override val bgColor = 0xFF060813.toInt()
    override val usesLevel = true
    private val ink = 0xFFEAF6FF.toInt()

    override fun compose(b: Beat, e: Env): Comp {
        val sp = if (b.complex) 0f else -0.005f
        val box = if (e.landscape) e.box(0.08f, 0.18f, 0.92f, 0.44f) else e.box(0.07f, 0.24f, 0.93f, 0.49f)
        val main = ReelLayout.fit(
            ReelLayout.paint(Faces.medium, sp), b.tokens, box,
            if (b.kind == Beat.Kind.WORD) e.m * 0.24f else e.m * 0.10f, Al.C, 1f, 1.14f, true, !b.complex
        )
        val nxt = TU.small(ReelLayout.paint(Faces.light, 0f), b.nextText, e.box(0.14f, 0.65f, 0.86f, 0.72f), e.m * 0.03f, Al.C)
        return Comp(arrayOf(main, nxt), FloatArray(0), b.seed)
    }

    private fun lineY(f: Frame): Float = f.h * 0.545f

    private fun amp(f: Frame): Float = f.env.m * (if (f.calm) 0.014f else 0.012f + 0.05f * f.level)

    private fun wave(f: Frame, x: Float, amp: Float, phase: Float): Float {
        val u = x / f.w
        val env = sin(PI.toFloat() * u)
        return (sin(u * 11f + f.clock * 1.6f + phase) + 0.35f * sin(u * 23f - f.clock * 2.3f + phase)) * amp * env
    }

    private fun trace(f: Frame, phase: Float, amp: Float, scale: Float) {
        val n = if (f.lite) 28 else 56
        val path = f.fx.path
        path.reset()
        val y0 = lineY(f)
        for (k in 0..n) {
            val x = f.w * k / n
            val y = y0 + wave(f, x, amp * scale, phase)
            if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
    }

    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val e = f.env; val dp = f.dp
        fx.noShadow()
        fx.vGradient(c, f.w, f.h, 0xFF0A0E1E.toInt(), 0xFF020309.toInt())
        val a = amp(f)
        fx.glow(c, f.w * 0.5f, lineY(f), e.m * (0.7f + (if (f.calm) 0f else 0.15f * f.level)), e.bright, if (f.lite) 0.10f else 0.17f, add = true)
        trace(f, 1.7f, a, 0.8f)
        fx.strokePath(c, e.alt, 0.42f, 1.6f * dp)
        trace(f, 0f, a, 1f)
        fx.strokePath(c, e.bright, 0.92f, 2.6f * dp)
        fx.vignette(c, f.w, f.h, 0.5f)
        TU2.labelFit(f, f.titleUp, f.w * 0.5f, f.h * 0.10f, 10.5f * dp, ink, 0.5f, Faces.mono, 0.14f, Paint.Align.CENTER, f.w * 0.78f)
    }

    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val main = f.comp.b(0); val nxt = f.comp.b(1)
        val e = f.env; val dp = f.dp
        fx.noShadow()
        val sp = if (f.beat.complex) 0f else -0.005f
        val ao = 1f - Ease.inCubic(f.out)
        val n = main.words.size
        val a = amp(f)
        for (i in 0 until n) {
            val w = main.words[i]
            val p = if (f.calm) 1f else Ease.outCubic(f.stag(i, n, 50f, 360f))
            if (p <= 0.002f) continue
            val age = StudioKit.age(f, i, n)
            val live = StudioKit.live(f, i, n)
            val col = if (live) 0xFFFFFFFF.toInt() else if (age >= 0f) Col.mix(ink, e.bright, 0.22f) else ink
            val al = if (live) 1f else if (age >= 0f) 0.8f else 0.42f
            fx.text(Faces.medium, sp, col, al * p * ao)
            if (live && !f.lite) fx.shadow(w.size * 0.28f, Col.withAlpha(e.bright, 0.85f))
            fx.wordXf(c, w, 1f, 1f, 0f, 0f, (1f - p) * w.size * 0.2f)
            if (live && !f.lite) fx.noShadow()
            // a small bead on the line for every word, brighter once sung
            val bx = w.cx
            fx.dot(c, bx, lineY(f) + wave(f, bx, a, 0f), 2.4f * dp, e.bright, (if (age >= 0f) 0.85f else 0.35f) * p * ao)
        }
        // the rider: follows the sung word, joined to it by a thin stem
        if (n > 0 && StudioKit.spot(f, main)) {
            val bx = f.scratch[0]
            val by = lineY(f) + wave(f, bx, a, 0f)
            val top = main.bottom + 6f * dp
            fx.line(c, bx, top, bx, by, 1.4f * dp, e.bright, 0.55f * ao)
            fx.glow(c, bx, by, 26f * dp, e.bright, (if (f.lite) 0.4f else 0.7f) * ao, add = true)
            fx.dot(c, bx, by, 6f * dp, 0xFFFFFFFF.toInt(), ao)
        }
        val na = f.seg(480f, 900f) * ao
        if (!nxt.isEmpty && na > 0.01f) { fx.text(Faces.light, 0f, ink, 0.42f * na); fx.block(c, nxt) }
    }
}

// ====================================================================================================== AESTHETIC
/** Pastel dreamcore. Colours come from the song, text is lowercase italic, and a hand-drawn swoosh follows the sung word. */
class AestheticTemplate : ReelTemplate(
    "AESTHETIC", "Aesthetic", "Pastel light, sparkles and a handwritten swoosh",
    0xFFE9C6FF.toInt(), 0xFFF6E8F7.toInt()
) {
    override val bgColor = 0xFFF6E8F7.toInt()
    private val ink = 0xFF2B2145.toInt()
    private val white = 0xFFFFFFFF.toInt()

    private fun soft(s: String, complex: Boolean): String = if (complex) s else s.lowercase()

    override fun compose(b: Beat, e: Env): Comp {
        val sp = if (b.complex) 0f else 0.02f
        val toks = if (b.complex) b.tokens else ReelText.tokens(b.text.lowercase())
        val box = if (e.landscape) e.box(0.16f, 0.28f, 0.84f, 0.66f) else e.box(0.14f, 0.34f, 0.86f, 0.62f)
        val main = ReelLayout.fit(
            ReelLayout.paint(Faces.serifItalic, sp), toks, box,
            if (b.kind == Beat.Kind.WORD) e.m * 0.2f else e.m * 0.085f, Al.C, 0.5f, 1.25f, true, false
        )
        val next = b.nextText?.let { soft(it, ReelText.isComplex(it)) }
        val nxt = TU.small(ReelLayout.paint(Faces.serifItalic, 0f), next, e.box(0.18f, 0.74f, 0.82f, 0.80f), e.m * 0.03f, Al.C)
        return Comp(arrayOf(main, nxt), FloatArray(0), b.seed)
    }

    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val e = f.env; val dp = f.dp
        val w = f.w; val h = f.h; val m = e.m
        fx.noShadow()
        val pa = Col.adjust(e.accent, 0f, 0.16f, 0.34f, 0.97f, 1f)
        val pb = Col.adjust(e.accent, 55f, 0.16f, 0.34f, 0.97f, 1f)
        val pc = Col.adjust(e.accent, -50f, 0.22f, 0.42f, 0.95f, 1f)
        val ck = if (f.calm) 0f else f.clock
        fx.vGradient(c, w, h, pa, pb)
        for (i in 0..2) {
            val x = w * (0.25f + 0.5f * Rng.f(61, i)) + sin(ck * 0.13f + i * 2f) * w * 0.08f
            val y = h * (0.20f + 0.60f * Rng.f(62, i)) + kotlin.math.cos(ck * 0.10f + i) * h * 0.04f
            fx.glow(c, x, y, m * (0.55f + 0.12f * i), if (i == 1) pc else white, 0.5f)
        }
        // a soft disc behind the lyric with a slowly turning dashed ring
        val cy = h * 0.48f
        fx.dot(c, w * 0.5f, cy, m * 0.30f, white, 0.28f)
        fx.ring(c, w * 0.5f, cy, m * 0.30f, 1.2f * dp, white, 0.55f)
        fx.dashRing(c, w * 0.5f, cy, m * 0.34f, 1.4f * dp, 6f * dp, 10f * dp, ck * 5f, ink, 0.22f)
        // thin rounded frame
        val inset = m * 0.04f
        val fp = fx.path
        fp.reset()
        fp.addRoundRect(inset, inset, w - inset, h - inset, 22f * dp, 22f * dp, Path.Direction.CW)
        fx.strokePath(c, ink, 0.28f, 1.2f * dp)
        // twinkling sparkles
        for (i in 0 until (if (f.lite) 5 else 9)) {
            val tw = if (f.calm) 0.8f else 0.6f + 0.4f * sin(ck * 2f + i * 1.7f)
            val r = m * (0.008f + 0.014f * Rng.f(73, i)) * tw
            StudioKit.sparkle(fx, c, w * Rng.f(71, i), h * Rng.f(72, i), r, white, 0.85f * tw)
        }
        // now-playing capsule
        val l = w * 0.2f; val r = w * 0.8f; val t = h * 0.07f; val b = t + 34f * dp
        fx.rrect(c, l, t, r, b, 17f * dp, white, 0.55f)
        fp.reset()
        fp.moveTo(l + 14f * dp, t + 9f * dp)
        fp.lineTo(l + 14f * dp, t + 21f * dp)
        fp.lineTo(l + 25f * dp, t + 15f * dp)
        fp.close()
        fx.fillPath(c, ink, 0.8f)
        TU2.labelFit(f, f.title, l + 36f * dp, t + 20f * dp, 11f * dp, ink, 0.85f, Faces.medium, 0.02f, Paint.Align.LEFT, r - l - 52f * dp)
        fx.line(c, l + 14f * dp, b - 5f * dp, l + 14f * dp + (r - l - 28f * dp) * f.songProgress, b - 5f * dp, 1.6f * dp, ink, 0.5f)
        TU.label(f, f.timeText, w * 0.12f, h * 0.93f, 10f * dp, ink, 0.5f, Faces.mono, 0.06f, Paint.Align.LEFT)
        TU.label(f, f.leftText, w * 0.88f, h * 0.93f, 10f * dp, ink, 0.5f, Faces.mono, 0.06f, Paint.Align.RIGHT)
        if (!f.lite) fx.grain(c, w, h, 0.06f, f.frameNo)
    }

    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val main = f.comp.b(0); val nxt = f.comp.b(1)
        val e = f.env; val dp = f.dp
        fx.noShadow()
        val sp = if (f.beat.complex) 0f else 0.02f
        val ao = 1f - Ease.inCubic(f.out)
        val ent = if (f.calm) 1f else f.seg(0f, 420f)
        val n = main.words.size
        if (!main.isEmpty) fx.glow(c, main.cx, main.cy, main.width * 0.6f, white, 0.5f * ent * ao)
        for (i in 0 until n) {
            val w = main.words[i]
            val p = if (f.calm) 1f else Ease.outCubic(f.stag(i, n, 60f, 420f))
            if (p <= 0.002f) continue
            val age = StudioKit.age(f, i, n)
            val live = StudioKit.live(f, i, n)
            fx.text(Faces.serifItalic, sp, ink, (if (live) 1f else if (age >= 0f) 0.92f else 0.5f) * p * ao)
            val sc = if (live && !f.calm) 1f + 0.03f * Ease.hit(age, 360f) else 0.96f + 0.04f * p
            fx.wordXf(c, w, sc, sc, 0f, 0f, (1f - p) * w.size * 0.12f)
            if (live) {
                val sweep = if (f.calm) 1f else Ease.outCubic(Ease.seg(age, 0f, 380f))
                val y = w.bottom - w.size * 0.06f
                val sp0 = fx.path
                sp0.reset()
                sp0.moveTo(w.x, y)
                sp0.quadTo(w.x + w.w * 0.5f, y + 8f * dp, w.x + w.w, y - 2f * dp)
                c.save()
                c.clipRect(w.x - 4f * dp, w.top, w.x + w.w * sweep + 4f * dp, w.bottom + 24f * dp)
                fx.strokePath(c, e.deep, 0.85f * ao, 2.6f * dp)
                c.restore()
            }
        }
        val na = f.seg(520f, 920f) * ao
        if (!nxt.isEmpty && na > 0.01f) { fx.text(Faces.serifItalic, 0f, ink, 0.5f * na); fx.block(c, nxt) }
    }

    override fun idle(f: Frame) {
        StudioKit.sparkle(f.fx, f.c, f.w * 0.5f, f.h * 0.48f, f.env.m * 0.03f, ink, 0.5f)
    }
}
