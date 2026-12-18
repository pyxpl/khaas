package com.khaas.player.reel

import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Small shared helpers for templates. */
internal object TU {
    val WHITE = 0xFFFFFFFF.toInt()
    val BLACK = 0xFF000000.toInt()
    const val DEG = (PI / 180.0).toFloat()

    fun pad2(n: Int): String = if (n < 10) "0$n" else n.toString()
    fun toks(b: Beat, upper: Boolean): List<Tok> = if (upper && !b.complex) ReelText.tokens(b.text.uppercase()) else b.tokens
    fun toksOf(s: String, upper: Boolean = false): List<Tok> = ReelText.tokens(if (upper) s.uppercase() else s)

    /** Small supporting text (next lyric, captions): fits its box, never crops. */
    fun small(p: Paint, text: String?, box: RectF, maxSize: Float, align: Int, upper: Boolean = false): Block {
        if (text.isNullOrBlank()) return Block.EMPTY
        return ReelLayout.fit(p, toksOf(text, upper && !ReelText.isComplex(text)), box, maxSize, align, 0.5f, 1.2f, balanced = false, split = false)
    }

    fun merge(list: List<Block>): Block {
        val ws = ArrayList<PlacedWord>()
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        var size = 0f; var lines = 0; var lh = 0f
        for (bl in list) {
            if (bl.isEmpty) continue
            ws.addAll(bl.words)
            l = min(l, bl.left); t = min(t, bl.top); r = max(r, bl.right); b = max(b, bl.bottom)
            size = max(size, bl.size); lines += bl.lines; lh = max(lh, bl.lineH)
        }
        return if (ws.isEmpty()) Block.EMPTY else Block(ws.toTypedArray(), l, t, r, b, size, lines, lh)
    }

    fun label(
        f: Frame, s: String, x: Float, y: Float, size: Float, color: Int, alpha: Float,
        face: Typeface = Faces.mono, spacing: Float = 0.1f, align: Paint.Align = Paint.Align.LEFT
    ) {
        if (s.isEmpty() || alpha <= 0.003f) return
        val fx = f.fx
        fx.text(face, spacing, color, alpha)
        fx.tp.textSize = size
        fx.tp.textAlign = align
        f.c.drawText(s, x, y, fx.tp)
        fx.tp.textAlign = Paint.Align.LEFT
    }

    /** Colour of a word: the word being sung (real ELRC timing) or the line's emphasis word gets [hot]. */
    fun hot(f: Frame, i: Int, emph: Int, hot: Int, base: Int): Int {
        val a = f.activeWord()
        return if (a >= 0) (if (i == a) hot else base) else if (i == emph) hot else base
    }

    fun counter(b: Beat): String = pad2(b.index + 1) + " / " + pad2(b.total)
}

// ====================================================================================================== 1. TYPOGRAPH
/** Oversized stacked type; a solid disc covers the line, then flies away to reveal the words from behind it. */
class TypographTemplate : ReelTemplate("TYPOGRAPH", "Typograph", "Huge stacked type, a disc that reveals it", 0xFFFF4D2E.toInt(), 0xFF0D0D0F.toInt()) {
    override val bgColor = 0xFF0D0D0F.toInt()
    private val ink = 0xFFF4F1EA.toInt()

    override fun compose(b: Beat, e: Env): Comp {
        val v = (b.variant + b.index) % 3
        val p = ReelLayout.paint(Faces.black, if (b.complex) 0f else -0.02f)
        val box = if (e.landscape) e.box(0.07f, 0.2f, 0.6f, 0.86f) else e.box(0.07f, 0.25f, 0.93f, 0.79f)
        val ratios = when (v) { 0 -> floatArrayOf(1f, 0.74f, 0.92f, 0.62f); 1 -> floatArrayOf(0.8f, 1f, 0.68f, 0.94f); else -> floatArrayOf(1f, 0.86f, 1f, 0.7f) }
        val aligns = when (v) { 0 -> intArrayOf(Al.L, Al.R); 1 -> intArrayOf(Al.R, Al.L); else -> intArrayOf(Al.C) }
        val big = if (b.kind == Beat.Kind.WORD) e.m * 0.62f else e.m * 0.24f
        val main = ReelLayout.stack(p, TU.toks(b, true), box, ratios, aligns, 5, big)
        val np = ReelLayout.paint(Faces.medium, if (b.complex) 0f else 0.06f)
        val nxt = TU.small(np, b.nextText, if (e.landscape) e.box(0.07f, 0.9f, 0.6f, 0.95f) else e.box(0.14f, 0.885f, 0.8f, 0.935f), e.m * 0.03f, Al.L, true)
        return Comp(arrayOf(main, nxt), floatArrayOf(if (v == 1) 0f else 1f), b.seed, arrayOf(TU.counter(b)))
    }

    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val dp = f.dp; val acc = f.env.bright
        fx.fill(c, bgColor)
        val cx = f.w * 0.16f; val cy = f.h * 0.88f; val r = f.env.m * 0.3f
        fx.ring(c, cx, cy, r, dp * 1.2f, ink, 0.07f)
        fx.dashRing(c, cx, cy, r * 0.78f, dp, 3f * dp, 10f * dp, f.clock * 12f, acc, 0.4f)
        for (i in 0 until 4) for (j in 0 until 3) fx.dot(c, f.w * 0.80f + i * 14f * dp, f.h * 0.905f + j * 14f * dp, 1.5f * dp, ink, 0.22f)
    }

    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val dp = f.dp; val comp = f.comp
        val main = comp.b(0); val nxt = comp.b(1)
        val acc = f.env.bright
        val m = f.env.m
        val prog = Ease.clamp01(f.t / f.dur)
        val y0 = f.h * 0.17f
        fx.line(c, f.w * 0.07f, y0, f.w * 0.93f, y0, dp, ink, 0.2f)
        fx.line(c, f.w * 0.07f, y0, f.w * (0.07f + 0.86f * prog), y0, 2f * dp, acc, 1f)
        TU.label(f, comp.s(0), f.w * 0.07f, y0 - 10f * dp, 11f * dp, ink, 0.6f)

        // the disc: covers the line, then shrinks to a corner; on exit it grows back over the words (a cut to the next line)
        val qIn = Ease.outExpo(f.seg(60f, 640f))
        val q = min(qIn, 1f - Ease.inOutCubic(f.out))
        val coverR = hypot(main.width / 2f, main.height / 2f) * 1.12f + 24f * dp
        val side = if (comp.p(0) > 0.5f) 0.84f else 0.16f
        val fx1 = if (f.env.landscape) f.w * 0.82f else f.w * side
        val fy1 = if (f.env.landscape) f.h * 0.5f else f.h * 0.1f
        val dr = Ease.lerp(coverR, m * 0.13f, q)
        val dx = Ease.lerp(main.cx, fx1, q)
        val dy = Ease.lerp(main.cy, fy1, q)

        val discOnTop = q < 0.985f
        if (!discOnTop) drawDisc(f, dx, dy, dr, acc)

        val emph = main.emphasis()
        val n = main.words.size
        for (i in main.words.indices) {
            val w = main.words[i]
            val p = Ease.outExpo(f.stag(i, n, 85f, 540f))
            if (p <= 0.001f) continue
            fx.text(Faces.black, if (f.beat.complex) 0f else -0.02f, TU.hot(f, i, emph, acc, ink))
            if (w.line % 2 == 0) {
                val pad = w.size * 0.12f
                c.save()
                c.clipRect(w.x - pad, w.top - pad, w.x + w.w + pad, w.bottom + pad)
                fx.word(c, w, 0f, (1f - p) * w.size * 1.1f)
                c.restore()
            } else {
                fx.word(c, w, (1f - p) * f.w * 0.45f * (if (w.x > f.w * 0.5f) 1f else -1f), 0f)
            }
        }
        if (discOnTop) drawDisc(f, dx, dy, dr, acc)

        val a = f.seg(420f, 800f) * (1f - Ease.inCubic(f.out))
        if (!nxt.isEmpty && a > 0.01f) {
            TU.label(f, "NEXT", nxt.left, nxt.top - 6f * dp, 9f * dp, acc, a)
            fx.text(Faces.medium, if (f.beat.complex) 0f else 0.06f, ink, 0.55f * a)
            fx.block(c, nxt)
        }
    }

    private fun drawDisc(f: Frame, x: Float, y: Float, r: Float, acc: Int) {
        val fx = f.fx
        fx.dot(f.c, x, y, r, acc, 1f)
        if (r < f.env.m * 0.3f) {
            val a = f.clock * 70f * TU.DEG
            fx.ring(f.c, x, y, r * 1.38f, f.dp, ink, 0.22f)
            fx.dot(f.c, x + cos(a) * r * 1.38f, y + sin(a) * r * 1.38f, 4f * f.dp, ink, 0.9f)
        }
    }
}

// ====================================================================================================== 2. ORBIT
/** Rings, orbiting dots and a progress ring around a centred lyric. */
class OrbitTemplate : ReelTemplate("ORBIT", "Orbit", "Rings, orbiting dots, a progress ring", 0xFF7AA2FF.toInt(), 0xFF080A12.toInt()) {
    override val bgColor = 0xFF06070B.toInt()
    private val ink = 0xFFF2F4FA.toInt()

    private fun cx(e: Env) = e.w / 2f
    private fun cy(e: Env) = if (e.landscape) e.h * 0.5f else e.h * 0.45f
    private fun rad(e: Env) = min(e.m * 0.43f, e.h * 0.4f)

    override fun compose(b: Beat, e: Env): Comp {
        val bw = min(e.w * 0.64f, e.m * 0.78f)
        val cx = cx(e); val cy = cy(e); val r = rad(e)
        val p = ReelLayout.paint(Faces.medium, 0f)
        val box = RectF(cx - bw / 2f, cy - bw * 0.34f, cx + bw / 2f, cy + bw * 0.34f)
        val main = ReelLayout.fit(p, b.tokens, box, if (b.kind == Beat.Kind.WORD) e.m * 0.2f else e.m * 0.092f, Al.C, 0.5f, 1.18f)
        val np = ReelLayout.paint(Faces.light, 0f)
        val nxt = TU.small(np, b.nextText, RectF(cx - bw * 0.55f, cy + r * 1.22f, cx + bw * 0.55f, cy + r * 1.22f + e.m * 0.085f), e.m * 0.034f, Al.C)
        return Comp(arrayOf(main, nxt), FloatArray(0), b.seed)
    }

    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val dp = f.dp; val e = f.env; val acc = e.bright
        fx.vGradient(c, f.w, f.h, Col.mix(e.deep, TU.BLACK, 0.8f), 0xFF05060A.toInt())
        val cx = cx(e); val cy = cy(e); val r = rad(e)
        val prog = if (f.active) Ease.clamp01(f.t / f.dur) else 0f
        val kick = if (f.active) Ease.hit(f.t, 800f) else 0f
        val s = 1f + 0.05f * kick

        fx.glow(c, cx, cy, r * 1.25f, acc, 0.16f, add = true)
        fx.ring(c, cx, cy, r * 0.62f * s, dp, ink, 0.15f)
        fx.ring(c, cx, cy, r * 0.86f * s, dp, ink, 0.12f)
        fx.ring(c, cx, cy, r * 1.12f * s, dp, ink, 0.08f)
        fx.dashRing(c, cx, cy, r * 0.74f, dp, 2f * dp, 11f * dp, f.clock * 9f, acc, 0.5f)
        fx.dashRing(c, cx, cy, r * 1.0f, dp, 1f * dp, 7f * dp, -f.clock * 6f, ink, 0.22f)
        if (f.active) {
            fx.ring(c, cx, cy, r * 0.97f, dp * 2.5f, ink, 0.07f)
            fx.arc(c, cx, cy, r * 0.97f, -90f, 360f * prog, dp * 2.5f, acc, 0.95f)
            val rp = Ease.seg(f.t, 0f, 900f)
            fx.ring(c, cx, cy, r * (0.35f + 0.9f * Ease.outCubic(rp)), 2f * dp, acc, 0.45f * (1f - rp))
        }
        // three orbiting bodies on three orbits, joined by thin lines
        val rr0 = r * 0.62f * s; val rr1 = r * 0.86f * s; val rr2 = r * 1.12f * s
        val a0 = f.clock * 28f * TU.DEG; val a1 = -f.clock * 19f * TU.DEG + 2.1f; val a2 = f.clock * 12f * TU.DEG + 4f
        val x0 = cx + cos(a0) * rr0; val y0 = cy + sin(a0) * rr0
        val x1 = cx + cos(a1) * rr1; val y1 = cy + sin(a1) * rr1
        val x2 = cx + cos(a2) * rr2; val y2 = cy + sin(a2) * rr2
        fx.line(c, x0, y0, x1, y1, dp, ink, 0.2f)
        fx.line(c, x1, y1, x2, y2, dp, ink, 0.14f)
        fx.glow(c, x0, y0, 26f * dp, acc, 0.5f, add = true); fx.dot(c, x0, y0, 4.5f * dp, ink, 1f)
        fx.glow(c, x1, y1, 34f * dp, e.alt, 0.45f, add = true); fx.dot(c, x1, y1, 6f * dp, e.alt, 1f)
        fx.dot(c, x2, y2, 3f * dp, ink, 0.85f)
        fx.particles(c, f.w, f.h, 14, 11, f.clock, ink, 0.4f, 0.8f * dp, 2f * dp, 0.012f, 0.004f)
    }

    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val main = f.comp.b(0); val nxt = f.comp.b(1)
        val acc = f.env.bright
        val n = main.words.size
        val ao = 1f - Ease.inCubic(f.out)
        val so = 1f + 0.07f * Ease.inCubic(f.out)
        c.save()
        c.translate(main.cx, main.cy); c.scale(so, so); c.translate(-main.cx, -main.cy)
        for (i in main.words.indices) {
            val w = main.words[i]
            val p = Ease.outBack(f.stag(i, n, 95f, 560f))
            val a = Ease.clamp01(p) * ao
            if (a <= 0.003f) continue
            val sc = Ease.lerp(0.78f, 1f, p)
            val col = TU.hot(f, i, -1, acc, ink)
            fx.text(Faces.medium, 0f, col, a)
            fx.wordXf(c, w, sc, sc, 0f, 0f, (1f - Ease.clamp01(p)) * w.size * 0.3f)
        }
        c.restore()
        val a = f.seg(450f, 850f) * ao
        if (!nxt.isEmpty && a > 0.01f) { fx.text(Faces.light, 0f, ink, 0.5f * a); fx.block(c, nxt) }
    }
}

// ====================================================================================================== 3. GLOW
/** A drifting luminous orb, light rays and soft blooms; letters resolve out of the light. */
class GlowTemplate : ReelTemplate("GLOW", "Glow", "Cinematic orb, rays, soft blooms", 0xFFFFB86B.toInt(), 0xFF07060C.toInt()) {
    override val bgColor = 0xFF05060A.toInt()
    private val ink = 0xFFFFF8EE.toInt()

    override fun compose(b: Beat, e: Env): Comp {
        val p = ReelLayout.paint(Faces.light, if (b.complex) 0f else 0.01f)
        val box = if (e.landscape) e.box(0.12f, 0.54f, 0.88f, 0.86f) else e.box(0.08f, 0.52f, 0.92f, 0.8f)
        val main = ReelLayout.fit(p, b.tokens, box, if (b.kind == Beat.Kind.WORD) e.m * 0.22f else e.m * 0.088f, Al.C, 0.15f, 1.2f)
        val nxt = TU.small(ReelLayout.paint(Faces.light, 0f), b.nextText, e.box(0.18f, 0.9f, 0.82f, 0.945f), e.m * 0.03f, Al.C)
        return Comp(arrayOf(main, nxt), FloatArray(0), b.seed)
    }

    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val e = f.env; val acc = e.bright
        fx.fill(c, bgColor)
        val pulse = if (f.active) Ease.hit(f.t, 1000f) * (0.4f + 0.6f * f.beat.energy) else 0f
        val ox = f.w * (0.5f + 0.05f * sin(f.clock * 0.21f))
        val oy = f.h * (if (e.landscape) 0.34f else 0.34f + 0.02f * cos(f.clock * 0.17f))
        val r = e.m * 0.62f * (1f + 0.05f * sin(f.clock * 0.9f) + 0.12f * pulse)
        fx.glow(c, ox, oy, r * 1.45f, e.deep, 0.6f)
        fx.glow(c, ox, oy, r * 0.85f, acc, 0.5f + 0.2f * pulse, add = true)
        fx.rays(c, ox, oy, hypot(f.w, f.h), f.clock * 3f, acc, 0.1f + 0.05f * pulse)
        fx.bloom(c, ox, oy, r * 0.5f, acc, 0.55f + 0.35f * pulse)
        fx.glow(c, f.w * 0.84f, f.h * 0.72f, e.m * 0.32f, e.alt, 0.22f, add = true)
        fx.particles(c, f.w, f.h, 26, 3, f.clock, TU.WHITE, 0.5f, 0.7f * f.dp, 2.2f * f.dp, 0.015f, 0.006f)
        fx.vignette(c, f.w, f.h, 0.75f)
    }

    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val main = f.comp.b(0); val nxt = f.comp.b(1)
        val acc = f.env.bright
        var total = 0
        for (w in main.words) total += w.n
        val step = min(34f, 520f / max(1, total))
        val ao = 1f - Ease.inCubic(f.out)
        val so = 1f + 0.012f * sin(f.clock * 0.8f) + 0.04f * Ease.inCubic(f.out)
        c.save()
        c.translate(main.cx, main.cy); c.scale(so, so); c.translate(-main.cx, -main.cy)
        fx.text(Faces.light, if (f.beat.complex) 0f else 0.01f, ink, 1f)
        fx.shadow(main.size * 0.35f, Col.withAlpha(acc, 0.85f))
        var g = 0
        for (wi in main.words.indices) {
            val w = main.words[wi]
            val age = f.wordAge(wi)
            val base = if (f.hasWordTiming) (if (age >= 0f) 1f else 0.55f) else 1f
            for (i in 0 until w.n) {
                val p = Ease.outCubic(Ease.seg(f.t * f.speed, g * step, g * step + 560f))
                g++
                if (p <= 0.003f) continue
                val spread = (w.clusterX(i) - main.cx) * (1f - p) * 0.12f
                fx.textColor(ink, p * ao * base)
                fx.cluster(c, w, i, spread, (1f - p) * w.size * 0.18f)
            }
        }
        fx.noShadow()
        c.restore()
        val a = f.seg(500f, 900f) * ao
        if (!nxt.isEmpty && a > 0.01f) { fx.text(Faces.light, 0f, ink, 0.4f * a); fx.block(c, nxt) }
    }
}

// ====================================================================================================== 4. GLITCH
/** Terminal-grade digital typography. Glitches are timed events (line cut-in, one mid-line twitch, cut-out), never constant. */
class GlitchTemplate : ReelTemplate("GLITCH", "Glitch", "RGB split, slices, timed digital cuts", 0xFF00F0FF.toInt(), 0xFF050607.toInt()) {
    override val bgColor = 0xFF050607.toInt()
    private val ink = 0xFFF5F7F8.toInt()

    override fun compose(b: Beat, e: Env): Comp {
        val p = ReelLayout.paint(Faces.condensed, 0f)
        val box = if (e.landscape) e.box(0.07f, 0.28f, 0.93f, 0.74f) else e.box(0.07f, 0.3f, 0.93f, 0.72f)
        val main = ReelLayout.fit(p, TU.toks(b, true), box, if (b.kind == Beat.Kind.WORD) e.m * 0.34f else e.m * 0.17f, Al.L, 0.5f, 1.0f)
        val nxt = TU.small(ReelLayout.paint(Faces.mono, 0f), b.nextText, e.box(0.07f, 0.865f, 0.93f, 0.91f), e.m * 0.026f, Al.L, true)
        val micro = b.durMs * (0.45f + 0.3f * Rng.f(b.seed, 1))
        val on = if (b.durMs > 1800L && (b.energy > 0.5f || b.chorus)) 1f else 0f
        return Comp(arrayOf(main, nxt), floatArrayOf(micro, on), b.seed, arrayOf("LINE " + TU.counter(b)))
    }

    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val dp = f.dp
        fx.fill(c, bgColor)
        val step = f.env.m / 8f
        var x = step / 2f
        while (x < f.w) { fx.line(c, x, 0f, x, f.h, dp * 0.6f, ink, 0.035f); x += step }
        val roll = Rng.frac(f.clock * 0.1f) * f.h
        fx.rect(c, 0f, roll, f.w, roll + f.h * 0.1f, ink, 0.025f)
        fx.scanlines(c, f.w, f.h, 0.55f, dp, f.clock * 8f)
    }

    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val dp = f.dp; val comp = f.comp
        val main = comp.b(0); val nxt = comp.b(1)
        val acc = f.env.bright
        val seed = comp.seed
        val step = floor(f.t / 45f).toInt()
        var amt = if (f.t < 300f) 1f - f.t / 300f else 0f
        val ma = comp.p(0)
        if (comp.p(1) > 0.5f && f.t >= ma && f.t < ma + 120f) amt = max(amt, 0.5f)
        if (f.out > 0.6f) amt = max(amt, (f.out - 0.6f) / 0.4f)
        amt *= 0.6f + 0.4f * Rng.f(seed, step)
        if (f.calm) amt = 0f

        TU.label(f, "▌" + comp.s(0), f.w * 0.07f, f.h * 0.085f, 11f * dp, acc, 0.9f)
        TU.label(f, f.timeText, f.w * 0.93f, f.h * 0.085f, 11f * dp, ink, 0.5f, align = Paint.Align.RIGHT)

        val reveal = f.seg(0f, 190f)
        fx.wipe(f.c, 0f, 0f, f.w, f.h, 0, reveal) {
            if (amt > 0.04f) {
                val off = amt * f.env.m * 0.022f
                if (amt > 0.3f) fx.echo(c, 2, f.w * 0.022f * amt, 0f, 0.35f) { a -> fx.text(Faces.condensed, 0f, acc, a); fx.block(c, main) }
                fx.text(Faces.condensed, 0f, ink, 1f)
                if (amt > 0.65f) {
                    fx.fragments(c, main.left, main.top, main.right, main.bottom, 4, amt * f.w * 0.05f, seed + step) {
                        fx.rgbSplit(c, off, off * 0.35f) { col -> fx.textColor(col, 1f); fx.block(c, main) }
                    }
                } else {
                    fx.slices(c, f.w, main.top, main.bottom, 1 + (amt * 4f).toInt(), amt * f.w * 0.06f, seed + step) {
                        fx.rgbSplit(c, off, off * 0.35f) { col -> fx.textColor(col, 1f); fx.block(c, main) }
                    }
                }
                if (amt > 0.2f) fx.noiseBlocks(c, f.w, f.h, (amt * 16f).toInt(), seed, step, TU.WHITE, 0.22f, 60f * dp, 4f * dp)
            } else {
                fx.text(Faces.condensed, 0f, ink, 1f)
                val a = f.activeWord()
                if (a >= 0) {
                    for (i in main.words.indices) { fx.textColor(if (i == a) acc else ink, 1f); fx.word(c, main.words[i]) }
                } else fx.block(c, main)
            }
        }
        val na = f.seg(500f, 900f) * (1f - Ease.inCubic(f.out))
        if (!nxt.isEmpty && na > 0.01f) {
            TU.label(f, ">", nxt.left - 16f * dp, nxt.bottom - 2f * dp, 12f * dp, acc, na)
            fx.text(Faces.mono, 0f, ink, 0.5f * na); fx.block(c, nxt)
        }
    }
}

// ====================================================================================================== 5. EDITORIAL
/** Print-magazine layout on paper: rules, a cropped numeral, block-reveal lines and a highlighter on the key word. */
class EditorialTemplate : ReelTemplate("EDITORIAL", "Editorial", "Magazine grid, rules, block reveals", 0xFFD7263D.toInt(), 0xFFEEEAE2.toInt()) {
    override val bgColor = 0xFFEEEAE2.toInt()
    private val ink = 0xFF111111.toInt()
    private val paper = 0xFFEEEAE2.toInt()

    override fun compose(b: Beat, e: Env): Comp {
        val v = (b.variant + b.index) % 3
        val p = ReelLayout.paint(Faces.black, if (b.complex) 0f else -0.03f)
        val box = if (e.landscape) e.box(0.11f, 0.24f, 0.89f, 0.8f) else e.box(0.1f, 0.27f, 0.9f, 0.78f)
        val ratios = when (v) { 0 -> floatArrayOf(1f, 0.66f, 0.86f, 0.6f); 1 -> floatArrayOf(0.7f, 1f, 0.8f, 0.55f); else -> floatArrayOf(0.9f, 0.9f, 1f, 0.5f) }
        val aligns = if (v == 2) intArrayOf(Al.L, Al.R) else intArrayOf(Al.L)
        val main = ReelLayout.stack(p, b.tokens, box, ratios, aligns, 4, if (b.kind == Beat.Kind.WORD) e.m * 0.5f else e.m * 0.2f, 0.98f, 0.5f)
        val nxt = TU.small(ReelLayout.paint(Faces.medium, 0f), b.nextText, e.box(0.2f, 0.87f, 0.9f, 0.915f), e.m * 0.03f, Al.L)
        val r = RectF()
        val pr = FloatArray(2 + main.lines * 2)
        pr[0] = main.emphasis().toFloat()
        for (li in 0 until main.lines) { main.lineRect(li, r); pr[2 + li * 2] = r.left; pr[3 + li * 2] = r.right }
        return Comp(arrayOf(main, nxt), pr, b.seed, arrayOf(TU.pad2(b.index + 1), "/" + TU.pad2(b.total)))
    }

    override fun background(f: Frame) {
        f.fx.fill(f.c, bgColor)
        f.fx.halftone(f.c, f.w, f.h, 0.035f, f.dp)
    }

    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val dp = f.dp; val comp = f.comp; val e = f.env
        val main = comp.b(0); val nxt = comp.b(1)
        val acc = e.deep
        val ao = 1f - Ease.inCubic(f.out)
        val lift = -Ease.inCubic(f.out) * f.h * 0.04f
        // giant cropped numeral
        fx.text(Faces.black, 0f, ink, 0.055f * ao)
        fx.tp.textSize = f.h * 0.5f
        fx.tp.textAlign = Paint.Align.RIGHT
        c.drawText(comp.s(0), f.w * 1.08f, f.h * 0.98f, fx.tp)
        fx.tp.textAlign = Paint.Align.LEFT

        c.save(); c.translate(0f, lift)
        val l = f.w * 0.1f; val r = f.w * 0.9f
        val rule = Ease.outExpo(f.seg(0f, 600f))
        TU.label(f, f.artistUp, l, f.h * 0.07f, 10.5f * dp, ink, 0.75f * ao, Faces.medium, 0.22f)
        TU.label(f, comp.s(0) + " " + comp.s(1), r, f.h * 0.07f, 10.5f * dp, ink, 0.75f * ao, Faces.medium, 0.22f, Paint.Align.RIGHT)
        fx.line(c, l, f.h * 0.085f, l + (r - l) * rule, f.h * 0.085f, 2f * dp, ink, ao)
        fx.line(c, l, f.h * 0.092f, l + (r - l) * rule, f.h * 0.092f, dp * 0.8f, ink, ao)

        // vertical accent bar grows with the block
        val grow = Ease.outExpo(f.seg(80f, 560f))
        fx.rect(c, l - 16f * dp, main.top, l - 10f * dp, main.top + main.height * grow, acc, ao)

        val hi = if (f.hasWordTiming) f.activeWord() else comp.p(0).toInt()
        // highlighter block behind the key word, wiped in after the line has landed
        if (hi in main.words.indices) {
            val w = main.words[hi]
            val pw = Ease.outCubic(f.seg(520f, 900f))
            fx.rrect(c, w.x - 6f * dp, w.top + w.size * 0.06f, w.x - 6f * dp + (w.w + 12f * dp) * pw, w.bottom - w.size * 0.04f, 3f * dp, acc, ao)
        }
        for (i in main.words.indices) {
            val w = main.words[i]
            val li = w.line
            val p = Ease.inOutCubic(Ease.seg(f.t * f.speed, li * 120f, li * 120f + 560f))
            val lx = comp.p(2 + li * 2); val rx = comp.p(3 + li * 2)
            val lw = rx - lx
            val barR = lx + lw * Ease.seg(p, 0f, 0.5f)
            val barL = lx + lw * Ease.seg(p, 0.5f, 1f)
            val onHi = i == hi && Ease.outCubic(f.seg(520f, 900f)) > 0.55f
            fx.text(Faces.black, if (f.beat.complex) 0f else -0.03f, if (onHi) paper else ink, ao)
            val pad = w.size * 0.1f
            c.save(); c.clipRect(lx - pad, w.top - pad, barL, w.bottom + pad)
            fx.word(c, w)
            c.restore()
            if (p in 0.001f..0.999f) fx.rect(c, barL, w.top, barR, w.bottom, acc, ao)
        }
        val na = f.seg(500f, 900f) * ao
        if (!nxt.isEmpty && na > 0.01f) {
            TU.label(f, "NEXT →", l, nxt.bottom - 1f * dp, 10f * dp, acc, na, Faces.medium, 0.18f)
            fx.text(Faces.medium, 0f, ink, 0.7f * na); fx.block(c, nxt)
        }
        c.restore()
    }
}

// ====================================================================================================== 6. MINIMAL
/** Negative space, small light type, one hairline with a travelling dot. Follows the app's light / dark theme. */
class MinimalTemplate : ReelTemplate("MINIMAL", "Minimal", "Quiet type, one line, lots of air", 0xFFEDEDED.toInt(), 0xFF0A0A0B.toInt()) {
    override val bgColor = 0xFF0A0A0B.toInt()
    override fun bg(dark: Boolean): Int = if (dark) 0xFF0A0A0B.toInt() else 0xFFF6F4EF.toInt()

    override fun compose(b: Beat, e: Env): Comp {
        val p = ReelLayout.paint(Faces.light, if (b.complex) 0f else 0.005f)
        val box = if (e.landscape) e.box(0.12f, 0.36f, 0.88f, 0.74f) else e.box(0.1f, 0.46f, 0.9f, 0.76f)
        val main = ReelLayout.fit(p, b.tokens, box, if (b.kind == Beat.Kind.WORD) e.m * 0.17f else e.m * 0.075f, Al.L, 1f, 1.3f)
        val nxt = TU.small(ReelLayout.paint(Faces.light, 0f), b.nextText, e.box(0.1f, 0.865f, 0.9f, 0.9f), e.m * 0.026f, Al.L)
        return Comp(arrayOf(main, nxt), FloatArray(0), b.seed, arrayOf(TU.pad2(b.index + 1)))
    }

    override fun background(f: Frame) { f.fx.fill(f.c, bg(f.dark)) }

    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val dp = f.dp; val main = f.comp.b(0); val nxt = f.comp.b(1)
        val ink = if (f.dark) 0xFFEDEDED.toInt() else 0xFF161616.toInt()
        val acc = if (f.dark) f.env.bright else f.env.deep
        val ao = 1f - Ease.inCubic(f.out)
        val n = main.words.size
        TU.label(f, f.comp.s(0), f.w * 0.1f, f.h * 0.07f, 10f * dp, ink, 0.35f * ao, Faces.mono, 0.2f)
        for (i in main.words.indices) {
            val w = main.words[i]
            val p = Ease.outQuad(f.stag(i, n, 75f, 780f))
            val age = f.wordAge(i)
            val live = if (f.hasWordTiming) (if (age >= 0f) 1f else 0.4f) else 1f
            fx.text(Faces.light, if (f.beat.complex) 0f else 0.005f, ink, p * ao * live)
            fx.word(c, w, 0f, (1f - p) * w.size * 0.22f)
        }
        val y = f.h * 0.8f; val l = f.w * 0.1f; val r = f.w * 0.9f
        val prog = Ease.clamp01(f.t / f.dur)
        fx.line(c, l, y, r, y, dp, ink, 0.14f * ao)
        fx.dot(c, Ease.lerp(l, r, prog), y, 3.2f * dp, acc, ao)
        val na = f.seg(700f, 1200f) * ao
        if (!nxt.isEmpty && na > 0.01f) { fx.text(Faces.light, 0f, ink, 0.4f * na); fx.block(c, nxt) }
    }
}

// ====================================================================================================== 7. PULSE
/** A radial loudness pattern and ripples; the lyric punches on every line and breathes with the music. */
class PulseTemplate : ReelTemplate("PULSE", "Pulse", "Radial bars and ripples that follow the song", 0xFFFF3D81.toInt(), 0xFF0A0610.toInt()) {
    override val bgColor = 0xFF08050D.toInt()
    override val usesLevel = true
    private val ink = 0xFFFFFFFF.toInt()

    private fun cx(e: Env) = if (e.landscape) e.w * 0.26f else e.w * 0.5f
    private fun cy(e: Env) = if (e.landscape) e.h * 0.5f else e.h * 0.29f
    private fun r0(e: Env) = if (e.landscape) e.h * 0.22f else e.m * 0.19f

    override fun compose(b: Beat, e: Env): Comp {
        val p = ReelLayout.paint(Faces.black, if (b.complex) 0f else -0.01f)
        val box = if (e.landscape) e.box(0.52f, 0.2f, 0.94f, 0.8f) else e.box(0.08f, 0.5f, 0.92f, 0.84f)
        val al = if (e.landscape) Al.L else Al.C
        val main = ReelLayout.fit(p, TU.toks(b, true), box, if (b.kind == Beat.Kind.WORD) e.m * 0.24f else e.m * 0.12f, al, 0.5f, 1.02f)
        val nxt = TU.small(ReelLayout.paint(Faces.medium, 0.05f), b.nextText, if (e.landscape) e.box(0.52f, 0.86f, 0.94f, 0.92f) else e.box(0.12f, 0.9f, 0.88f, 0.945f), e.m * 0.028f, al, true)
        return Comp(arrayOf(main, nxt), FloatArray(0), b.seed)
    }

    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val e = f.env; val dp = f.dp; val acc = e.bright
        fx.vGradient(c, f.w, f.h, Col.mix(e.deep, TU.BLACK, 0.82f), 0xFF07040B.toInt())
        val cx = cx(e); val cy = cy(e); val r0 = r0(e)
        val lv = f.level
        fx.glow(c, cx, cy, r0 * (2.6f + 1.2f * lv), acc, 0.28f + 0.3f * lv, add = true)
        val n = 48
        val bars = f.scratch
        val seed = if (f.active) f.comp.seed else 7
        val tick = floor(f.clock * 11f).toInt()
        for (i in 0 until n) {
            val mirror = if (i < n / 2) i else n - 1 - i
            val l = f.levelAt((mirror - n / 4) * 70f)
            bars[i] = (0.18f + 0.82f * l * (0.45f + 0.55f * Rng.f(seed + tick, mirror)))
        }
        // the array has 96 slots: draw only the first n by passing a view-sized copy-free call
        fx.radialBars(c, cx, cy, r0, r0 * 0.9f, if (n == bars.size) bars else barsView(bars, n), f.clock * 6f, 3f * dp, acc, 0.95f)
        fx.ring(c, cx, cy, r0 * 0.9f, 2f * dp, ink, 0.5f)
        if (f.active) {
            val rp = Ease.seg(f.t, 0f, 1100f)
            fx.ring(c, cx, cy, r0 * (1f + 2.4f * Ease.outCubic(rp)), 3f * dp, acc, 0.6f * (1f - rp))
            val rp2 = Ease.seg(f.t, 160f, 1100f)
            fx.ring(c, cx, cy, r0 * (1f + 2.4f * Ease.outCubic(rp2)), 2f * dp, ink, 0.3f * (1f - rp2))
        }
    }

    private val view = FloatArray(48)
    private fun barsView(src: FloatArray, n: Int): FloatArray { System.arraycopy(src, 0, view, 0, n); return view }

    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val main = f.comp.b(0); val nxt = f.comp.b(1)
        val acc = f.env.bright
        val n = main.words.size
        val ao = 1f - Ease.inCubic(f.out)
        val s = 1f + 0.05f * f.level + 0.08f * Ease.hit(f.t, 260f)
        c.save()
        c.translate(main.cx, main.cy); c.scale(s, s); c.translate(-main.cx, -main.cy)
        for (i in main.words.indices) {
            val w = main.words[i]
            val p = Ease.outBack(f.stag(i, n, 55f, 380f))
            val a = Ease.clamp01(p * 2f) * ao
            if (a <= 0.003f) continue
            fx.text(Faces.black, if (f.beat.complex) 0f else -0.01f, TU.hot(f, i, -1, acc, ink), a)
            val sc = Ease.lerp(1.5f, 1f, Ease.clamp01(p))
            fx.wordXf(c, w, sc, sc, 0f, 0f, 0f)
        }
        c.restore()
        val na = f.seg(450f, 850f) * ao
        if (!nxt.isEmpty && na > 0.01f) { fx.text(Faces.medium, 0.05f, ink, 0.5f * na); fx.block(c, nxt) }
    }
}
