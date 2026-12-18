package com.khaas.player.reel

import android.graphics.Canvas
import android.graphics.Paint
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Kinetic-typography pack: Instagram / CapCut style lyric edits where the WORDS (and letters) are the animation.
 * Every template here moves its type on a per-word or per-letter timeline (slam, flip, pop, roll, assemble, camera
 * punch-in, motion-blur slide). Stateless, deterministic from the song clock, no per-frame allocation, complex-script
 * safe (those scripts are animated per word, never cut into letters).
 */

/** Pure timing maths (no Android types) so it can be unit tested on the JVM. */
object KinMath {
    /** Relative time weight of a word: short words still get a beat, long words get more. */
    fun weight(len: Int): Float = 2f + len.coerceAtLeast(0)

    /** Start of each word as a 0..1 fraction of the sung part of the line, by letter weight. */
    fun starts(lengths: IntArray): FloatArray {
        val n = lengths.size
        val out = FloatArray(n)
        var total = 0f
        for (l in lengths) total += weight(l)
        var acc = 0f
        for (i in 0 until n) {
            out[i] = if (total > 0f) acc / total else 0f
            acc += weight(lengths[i])
        }
        return out
    }

    /** How many ms the words of a line are spread over (the singer rarely uses the whole hold). */
    fun span(durMs: Float, words: Int): Float {
        val cap = 380f + 260f * words.coerceAtLeast(1)
        return max(300f, min(durMs * 0.72f, cap))
    }
}

internal object KX {
    val WHITE = 0xFFFFFFFF.toInt()
    val BLACK = 0xFF000000.toInt()
    private val one = CharArray(1)

    fun starts(toks: List<Tok>): FloatArray = KinMath.starts(IntArray(toks.size) { toks[it].text.length })

    /** Fade-out factor for the end of a line. */
    fun ao(f: Frame): Float = 1f - Ease.inCubic(f.out)

    fun sgn(seed: Int, i: Int): Float = if (Rng.f(seed, i) < 0.5f) -1f else 1f

    /** Milliseconds since word [i] began: real ELRC timing when present, else a letter-weighted spread over the line. Negative = not yet. */
    fun age(f: Frame, i: Int): Float {
        if (f.hasWordTiming) return f.wordAge(i)
        return f.t - f.comp.p(i) * KinMath.span(f.dur, max(1, f.comp.params.size))
    }

    /** Length in ms of the slot word [i] is sung in. */
    fun slot(f: Frame, i: Int, n: Int): Float {
        val ws = f.beat.words
        if (ws != null && i in ws.indices) return (ws[i].endMs - ws[i].startMs).toFloat()
        return KinMath.span(f.dur, max(1, n)) / max(1, n)
    }

    /** Index of the word being sung right now (-1 before the first word). */
    fun active(f: Frame, n: Int): Int {
        var r = -1
        for (i in 0 until n) { if (age(f, i) >= 0f) r = i else break }
        return r
    }

    /** One letter (grapheme cluster) of [w] drawn scaled / rotated about its own centre. The caller set the text paint. */
    fun letter(c: Canvas, fx: Fx, w: PlacedWord, i: Int, sx: Float, sy: Float, rot: Float, dx: Float, dy: Float) {
        val cx = w.x + (w.cuts[i] + w.cuts[i + 1]) * 0.5f
        val cy = w.cy
        c.save()
        c.translate(cx + dx, cy + dy)
        if (rot != 0f) c.rotate(rot)
        c.scale(sx, sy)
        c.translate(-cx, -cy)
        fx.cluster(c, w, i)
        c.restore()
    }

    /** Cluster [i] of [w] centred on [cx]. */
    fun clusterCentered(c: Canvas, fx: Fx, w: PlacedWord, i: Int, cx: Float, y: Float) {
        fx.tp.textSize = w.size
        fx.tp.textAlign = Paint.Align.CENTER
        c.drawText(w.text, w.bounds[i], w.bounds[i + 1], cx, y, fx.tp)
        fx.tp.textAlign = Paint.Align.LEFT
    }

    fun glyphCentered(c: Canvas, fx: Fx, ch: Char, cx: Float, y: Float, size: Float) {
        one[0] = ch
        fx.tp.textSize = size
        fx.tp.textAlign = Paint.Align.CENTER
        c.drawText(one, 0, 1, cx, y, fx.tp)
        fx.tp.textAlign = Paint.Align.LEFT
    }

    fun strCentered(c: Canvas, fx: Fx, s: String, cx: Float, y: Float, size: Float) {
        fx.tp.textSize = size
        fx.tp.textAlign = Paint.Align.CENTER
        c.drawText(s, cx, y, fx.tp)
        fx.tp.textAlign = Paint.Align.LEFT
    }

    fun pal(e: Env, k: Int): Int = when (k and 3) { 0 -> e.bright; 1 -> e.alt; 2 -> e.cool; else -> WHITE }
}

// ====================================================================================================== 1. WORD SLAM
/** One huge word at a time. Hard colour cuts, punch zoom, duotone offset shadow, speed lines on every hit. */
class WordSlamTemplate : ReelTemplate(
    "SLAM", "Word Slam", "One huge word per beat, hard colour cuts, punch zoom",
    0xFFFF3B30.toInt(), 0xFF0B0B10.toInt()
) {
    override val bgColor = 0xFF0B0B10.toInt()
    override val usesLevel = true
    override val badge = "KINETIC"
    private val paper = 0xFFF3EFE4.toInt()

    override fun compose(b: Beat, e: Env): Comp {
        val toks = TU.toks(b, true)
        val n = toks.size
        val sp = if (b.complex) 0f else -0.02f
        val p = ReelLayout.paint(Faces.black, sp)
        val box = if (e.landscape) e.box(0.08f, 0.2f, 0.92f, 0.74f) else e.box(0.04f, 0.27f, 0.96f, 0.70f)
        val capBox = e.box(0.08f, 0.80f, 0.92f, 0.91f)
        val capPaint = ReelLayout.paint(Faces.condensed, 0f)
        val blocks = Array(n + 1) { i ->
            if (i < n) {
                val len = toks[i].text.length
                val maxS = e.m * (if (len <= 3) 0.62f else if (len <= 6) 0.46f else 0.36f)
                ReelLayout.fit(p, toks.subList(i, i + 1), box, maxS, Al.C, 0.5f, 1f, balanced = false, split = false)
            } else TU.small(capPaint, b.text, capBox, e.m * 0.05f, Al.C, true)
        }
        return Comp(blocks, KX.starts(toks), b.seed)
    }

    private fun bgOf(f: Frame, s: Int): Int = when (s) { 0 -> bgColor; 1 -> f.env.bright; else -> paper }
    private fun inkOf(f: Frame, s: Int): Int = when (s) { 0 -> paper; 1 -> KX.BLACK; else -> f.env.deep }
    private fun stateOf(f: Frame, k: Int): Int = (max(0, k) + f.beat.index) % 3

    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val e = f.env
        fx.noShadow()
        if (!f.active) {
            fx.fill(c, bgColor)
            val br = 0.5f + 0.5f * sin(f.clock * 2f)
            fx.glow(c, f.w * 0.5f, f.h * 0.46f, e.m * (0.5f + 0.1f * br), e.bright, 0.12f, add = true)
            fx.vignette(c, f.w, f.h, 0.5f)
            return
        }
        val n = f.comp.blocks.size - 1
        val k = KX.active(f, n)
        val s = stateOf(f, k)
        fx.fill(c, bgOf(f, s))
        val a = if (k >= 0) KX.age(f, k) else 0f
        val hit = Ease.hit(a, 170f)
        if (!f.calm && k >= 0) {
            val cnt = if (f.lite) 8 else 16
            val cx = f.w * 0.5f; val cy = f.h * 0.5f
            val ink = inkOf(f, s)
            for (i in 0 until cnt) {
                val ang = (i + Rng.f(f.comp.seed, k * 31 + i) * 0.7f) * (2f * PI.toFloat() / cnt)
                val r0 = e.m * (0.30f + 0.55f * (1f - hit))
                val r1 = r0 + e.m * 0.38f * hit
                fx.line(c, cx + cos(ang) * r0, cy + sin(ang) * r0, cx + cos(ang) * r1, cy + sin(ang) * r1, 2.2f * f.dp, ink, 0.5f * hit)
            }
            fx.rect(c, 0f, 0f, f.w, f.h, KX.WHITE, 0.16f * hit)
        }
        if (s != 2) fx.glow(c, f.w * 0.5f, f.h * 0.48f, e.m * 0.85f, e.bright, 0.05f + 0.10f * f.level, add = true)
    }

    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val comp = f.comp; val dp = f.dp
        val n = comp.blocks.size - 1
        if (n <= 0) return
        val k = KX.active(f, n)
        val ao = KX.ao(f)
        val s = stateOf(f, k)
        val ink = inkOf(f, s)
        val sp = if (f.beat.complex) 0f else -0.02f
        fx.noShadow()
        // progress rail + counter
        val l = f.w * 0.08f; val r = f.w * 0.92f; val y = f.h * 0.075f
        fx.rect(c, l, y, r, y + 3f * dp, ink, 0.18f * ao)
        fx.rect(c, l, y, l + (r - l) * ((k + 1).coerceAtLeast(0).toFloat() / n), y + 3f * dp, ink, 0.9f * ao)
        TU.label(f, TU.counter(f.beat), l, y + 20f * dp, 10f * dp, ink, 0.6f * ao, Faces.mono, 0.1f)
        if (k < 0) return
        val blk = comp.b(k)
        if (blk.isEmpty) return
        val wd = blk.words[0]
        val a = KX.age(f, k)
        val pop = Ease.outExpo(Ease.seg(a, 0f, 190f))
        val sc = Ease.lerp(1.75f, 1f, pop) + 0.02f * sin(a * 0.02f) * (1f - Ease.seg(a, 0f, 500f))
        val rot = KX.sgn(comp.seed, k) * (1f - pop) * 7f
        val st = floor(a / 26f).toInt()
        val shk = Ease.hit(a, 130f) * (if (f.calm) 0f else 1f)
        val dx = Rng.s(comp.seed, st * 2 + k) * shk * 9f * dp
        val dy = Rng.s(comp.seed, st * 2 + k + 77) * shk * 7f * dp
        val hit = Ease.hit(a, 220f)
        if (hit > 0.02f && !f.lite) {
            for (g in 3 downTo 1) {
                val gs = sc * (1f + 0.14f * g * hit)
                fx.text(Faces.black, sp, ink, 0.16f * hit / g * ao)
                fx.wordXf(c, wd, gs, gs, rot, dx, dy)
            }
        }
        val shadowCol = if (s == 1) KX.BLACK else f.env.bright
        fx.text(Faces.black, sp, shadowCol, ao)
        fx.wordXf(c, wd, sc, sc, rot, dx + 5f * dp, dy + 6f * dp)
        fx.text(Faces.black, sp, ink, ao)
        fx.wordXf(c, wd, sc, sc, rot, dx, dy)
        // whole line as a small caption, sung words lit
        val cap = comp.b(n)
        if (!cap.isEmpty) {
            val hot = if (s == 1) KX.BLACK else f.env.bright
            fx.text(Faces.condensed, 0f, ink, 0.4f * ao)
            for (i in cap.words.indices) {
                val al = if (i < k) 0.85f else if (i == k) 1f else 0.38f
                fx.textColor(if (i == k) hot else ink, al * ao)
                fx.word(c, cap.words[i])
            }
        }
    }
}

// ====================================================================================================== 2. SPLIT FLAP
/** Airport departure board: every letter is a tile that flips through random glyphs before landing on the lyric. */
class SplitFlapTemplate : ReelTemplate(
    "FLIP", "Split Flap", "Departure-board letters flip into the lyric",
    0xFFFFC83D.toInt(), 0xFF101114.toInt()
) {
    override val bgColor = 0xFF101114.toInt()
    override val usesLevel = true
    override val badge = "KINETIC"
    private val tile = 0xFF1F2126.toInt()
    private val flipMs = 110f

    override fun compose(b: Beat, e: Env): Comp {
        val toks = TU.toks(b, true)
        val p = ReelLayout.paint(Faces.condensed, 0f)
        val box = if (e.landscape) e.box(0.08f, 0.2f, 0.92f, 0.78f) else e.box(0.05f, 0.3f, 0.95f, 0.70f)
        val main = ReelLayout.fit(
            p, toks, box, if (b.kind == Beat.Kind.WORD) e.m * 0.34f else e.m * 0.17f,
            Al.C, 0.5f, 1.22f, balanced = true, split = !b.complex
        )
        val nxt = TU.small(ReelLayout.paint(Faces.mono, 0f), b.nextText, e.box(0.1f, 0.8f, 0.9f, 0.87f), e.m * 0.03f, Al.C, true)
        return Comp(arrayOf(main, nxt), KX.starts(toks), b.seed)
    }

    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val e = f.env; val dp = f.dp
        fx.noShadow()
        fx.vGradient(c, f.w, f.h, 0xFF18191E.toInt(), bgColor)
        fx.glow(c, f.w * 0.5f, f.h * 0.5f, e.m * 0.9f, e.bright, 0.07f + 0.10f * f.level, add = true)
        fx.rect(c, 0f, f.h * 0.085f, f.w, f.h * 0.085f + 2f * dp, e.bright, 0.55f)
        TU.label(f, "KHAAS  •  DEPARTURES", f.w * 0.06f, f.h * 0.066f, 11f * dp, KX.WHITE, 0.7f, Faces.mono, 0.14f)
        TU.label(f, f.timeText, f.w * 0.94f, f.h * 0.066f, 11f * dp, e.bright, 0.95f, Faces.mono, 0.1f, Paint.Align.RIGHT)
        val blink = if (sin(f.clock * 5f) > 0f) 0.95f else 0.25f
        fx.dot(c, f.w * 0.06f, f.h * 0.915f, 4f * dp, e.bright, blink)
        TU.label(f, "NOW BOARDING", f.w * 0.06f + 12f * dp, f.h * 0.92f, 10f * dp, KX.WHITE, 0.55f, Faces.mono, 0.14f)
        fx.vignette(c, f.w, f.h, 0.5f)
    }

    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val main = f.comp.b(0); val dp = f.dp
        val ao = KX.ao(f)
        val complex = f.beat.complex
        val acc = f.env.bright
        val flips = if (complex) 1 else 3
        val total = flips * flipMs
        var gi = 0
        fx.noShadow()
        for (wi in main.words.indices) {
            val w = main.words[wi]
            val base = KX.age(f, wi)
            val timedHot = f.hasWordTiming && f.activeWord() == wi
            for (i in 0 until w.n) {
                val a = base - i * 34f
                gi++
                if (a < -240f) continue
                val x0 = w.x + w.cuts[i] + dp * 1.2f
                val x1 = w.x + w.cuts[i + 1] - dp * 1.2f
                if (x1 <= x0) continue
                val top = w.y - w.size * 0.80f
                val bot = w.y + w.size * 0.17f
                val cx = (x0 + x1) * 0.5f
                val cy = (top + bot) * 0.5f
                var sy = 1f
                var random = false
                var step = flips
                var shown = flips
                if (a >= 0f && a < total) {
                    step = (a / flipMs).toInt()
                    val fp = a / flipMs - step
                    sy = max(0.04f, abs(cos(fp * PI.toFloat())))
                    shown = if (fp < 0.5f) step else step + 1
                    random = shown < flips
                } else if (a < 0f) step = -1
                c.save()
                c.translate(cx, cy); c.scale(1f, sy); c.translate(-cx, -cy)
                fx.rrect(c, x0, top, x1, bot, 4f * dp, tile, ao)
                if (sy < 0.98f) fx.rrect(c, x0, top, x1, bot, 4f * dp, KX.BLACK, (1f - sy) * 0.55f * ao)
                if (step >= 0) {
                    val land = Ease.seg(a, total, total + 380f)
                    val col = if (timedHot) acc else Col.mix(acc, KX.WHITE, land)
                    fx.text(Faces.condensed, 0f, col, ao)
                    val real = w.text[w.bounds[i]]
                    if (random && real.isLetter() && !complex) {
                        val r = (Rng.hash(f.comp.seed + gi * 31 + shown * 977) ushr 3) % 26
                        KX.glyphCentered(c, fx, ('A'.code + r).toChar(), cx, w.y, w.size)
                    } else KX.clusterCentered(c, fx, w, i, cx, w.y)
                }
                fx.rect(c, x0, cy - dp * 0.6f, x1, cy + dp * 0.6f, KX.BLACK, 0.85f * ao)
                c.restore()
            }
        }
        val nxt = f.comp.b(1)
        if (!nxt.isEmpty) {
            fx.text(Faces.mono, 0f, KX.WHITE, 0.4f * ao * Ease.seg(f.t, 500f, 800f))
            fx.block(c, nxt)
        }
    }
}

// ====================================================================================================== 3. LETTER POP
/** Each letter springs out of nothing with its own colour, spin and bounce, then breathes with the music. */
class LetterPopTemplate : ReelTemplate(
    "POPCHAR", "Letter Pop", "Every letter springs in with its own colour and spin",
    0xFFFF5CA8.toInt(), 0xFF140B24.toInt()
) {
    override val bgColor = 0xFF140B24.toInt()
    override val usesLevel = true
    override val badge = "KINETIC"

    override fun compose(b: Beat, e: Env): Comp {
        val toks = b.tokens
        val p = ReelLayout.paint(Faces.black, if (b.complex) 0f else -0.01f)
        val box = if (e.landscape) e.box(0.08f, 0.2f, 0.92f, 0.78f) else e.box(0.06f, 0.30f, 0.94f, 0.70f)
        val main = ReelLayout.fit(
            p, toks, box, if (b.kind == Beat.Kind.WORD) e.m * 0.30f else e.m * 0.14f,
            Al.C, 0.5f, 1.16f, balanced = true, split = !b.complex
        )
        val nxt = TU.small(ReelLayout.paint(Faces.medium, 0f), b.nextText, e.box(0.1f, 0.8f, 0.9f, 0.87f), e.m * 0.032f, Al.C)
        return Comp(arrayOf(main, nxt), KX.starts(toks), b.seed)
    }

    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val e = f.env; val dp = f.dp
        fx.noShadow()
        fx.vGradient(c, f.w, f.h, Col.mix(e.deep, 0xFF2A1048.toInt(), 0.5f), bgColor)
        fx.ring(c, f.w * 0.5f, f.h * 0.5f, e.m * (0.42f + 0.12f * f.level), 3f * dp, e.bright, 0.22f)
        fx.ring(c, f.w * 0.5f, f.h * 0.5f, e.m * (0.68f + 0.08f * sin(f.clock * 1.3f)), 2f * dp, e.alt, 0.14f)
        fx.glow(c, f.w * 0.5f, f.h * 0.5f, e.m * 0.8f, e.alt, 0.10f + 0.10f * f.level, add = true)
        fx.particles(c, f.w, f.h, 26, 11, f.clock * (1f + f.level), KX.WHITE, 0.4f, 1f * dp, 3.2f * dp, 0.035f, 0.01f)
        fx.vignette(c, f.w, f.h, 0.5f)
    }

    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val main = f.comp.b(0); val e = f.env; val dp = f.dp
        val ao = KX.ao(f)
        val sp = if (f.beat.complex) 0f else -0.01f
        var tot = 0
        for (w in main.words) tot += w.n
        val step = min(26f, 620f / max(1, tot))
        val emph = main.emphasis()
        val live = if (f.calm) 0f else f.level
        var gi = 0
        fx.noShadow()
        for (wi in main.words.indices) {
            val w = main.words[wi]
            val base = KX.age(f, wi)
            val timedHot = f.hasWordTiming && f.activeWord() == wi
            for (i in 0 until w.n) {
                val a = base - i * step
                gi++
                if (a <= 0f) continue
                val pop = Ease.outElastic(Ease.clamp01(a / 560f))
                val rise = 1f - Ease.outCubic(Ease.clamp01(a / 320f))
                var sc = max(0.01f, pop)
                sc *= 1f + 0.07f * live * (0.6f + 0.4f * sin(f.clock * 9f + gi * 0.9f))
                val wob = if (f.calm) 0f else sin(f.clock * 3f + gi) * 1.4f
                val rot = KX.sgn(f.comp.seed, gi) * (1f - Ease.clamp01(a / 500f)) * 24f + wob
                val dy = rise * w.size * 0.55f
                val hotCol = KX.pal(e, gi + wi)
                val keep = (!f.hasWordTiming && wi == emph) || timedHot
                val col = if (keep) hotCol else Col.mix(hotCol, KX.WHITE, Ease.seg(a, 250f, 900f))
                fx.text(Faces.black, sp, KX.BLACK, 0.35f * ao)
                KX.letter(c, fx, w, i, sc, sc, rot, 0f, dy + 5f * dp)
                fx.text(Faces.black, sp, col, ao)
                KX.letter(c, fx, w, i, sc, sc, rot, 0f, dy)
            }
        }
        val nxt = f.comp.b(1)
        if (!nxt.isEmpty) {
            fx.text(Faces.medium, 0f, KX.WHITE, 0.4f * ao * Ease.seg(f.t, 500f, 800f))
            fx.block(c, nxt)
        }
    }
}

// ====================================================================================================== 4. KARAOKE BAR
/** Huge left-aligned stack. A colour bar sweeps behind each word the moment it is sung and the word flips to black on it. */
class KaraokeBarTemplate : ReelTemplate(
    "HILITE", "Karaoke Bar", "A colour bar sweeps each word as it is sung",
    0xFF7CFF6B.toInt(), 0xFF0A0B10.toInt()
) {
    override val bgColor = 0xFF0A0B10.toInt()
    override val usesLevel = true
    override val badge = "KINETIC"

    override fun compose(b: Beat, e: Env): Comp {
        val toks = TU.toks(b, true)
        val p = ReelLayout.paint(Faces.black, if (b.complex) 0f else -0.025f)
        val box = if (e.landscape) e.box(0.07f, 0.18f, 0.93f, 0.76f) else e.box(0.07f, 0.24f, 0.93f, 0.74f)
        val ratios = when ((b.variant + b.index) % 3) {
            0 -> floatArrayOf(1f, 0.78f, 0.94f, 0.7f)
            1 -> floatArrayOf(0.82f, 1f, 0.72f, 0.92f)
            else -> floatArrayOf(0.96f, 0.84f, 1f, 0.66f)
        }
        val main = ReelLayout.stack(p, toks, box, ratios, intArrayOf(Al.L), 4, e.m * 0.24f, 0.98f, 0.5f, !b.complex)
        val nxt = TU.small(ReelLayout.paint(Faces.medium, 0f), b.nextText, e.box(0.07f, 0.82f, 0.93f, 0.90f), e.m * 0.03f, Al.L)
        return Comp(arrayOf(main, nxt), KX.starts(toks), b.seed)
    }

    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val e = f.env
        fx.noShadow()
        fx.vGradient(c, f.w, f.h, 0xFF14161F.toInt(), bgColor)
        fx.glow(c, f.w * 0.15f, f.h * 0.12f, e.m * 0.9f, e.bright, 0.10f, add = true)
        val bars = if (f.lite) 20 else 36
        val bw = f.w / bars
        for (i in 0 until bars) {
            val lv = f.levelAt((i - bars / 2) * 55f)
            val bh = f.h * 0.16f * (0.08f + 0.92f * lv)
            fx.rect(c, i * bw + bw * 0.18f, f.h - bh, (i + 1) * bw - bw * 0.18f, f.h, e.bright, 0.14f + 0.2f * lv)
        }
        fx.vignette(c, f.w, f.h, 0.45f)
    }

    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val main = f.comp.b(0)
        val ao = KX.ao(f)
        val n = main.words.size
        val sp = if (f.beat.complex) 0f else -0.025f
        val acc = f.env.bright
        val rise = (1f - Ease.outCubic(f.seg(0f, 340f))) * f.h * 0.05f
        fx.noShadow()
        c.save()
        c.translate(0f, rise)
        for (i in 0 until n) {
            val w = main.words[i]
            val a = KX.age(f, i)
            val nextA = if (i + 1 < n) KX.age(f, i + 1) else -1f
            val sung = if (a < 0f) 0.28f else Ease.lerp(0.28f, 1f, Ease.seg(a, 0f, 160f))
            fx.text(Faces.black, sp, KX.WHITE, sung * ao)
            fx.word(c, w)
            if (a >= 0f) {
                val barA = if (nextA >= 0f) 1f - Ease.seg(nextA, 0f, 200f) else 1f
                if (barA > 0.01f) {
                    val pad = w.size * 0.07f
                    val bl = w.x - pad
                    val br = w.x + w.w + pad
                    val sweep = Ease.outCubic(Ease.seg(a, 0f, 150f))
                    c.save()
                    c.clipRect(bl, w.top, bl + (br - bl) * sweep, w.bottom)
                    fx.rect(c, bl, w.top + w.size * 0.05f, br, w.bottom - w.size * 0.01f, acc, barA * ao)
                    fx.text(Faces.black, sp, KX.BLACK, barA * ao)
                    fx.word(c, w)
                    c.restore()
                }
            }
        }
        c.restore()
        val nxt = f.comp.b(1)
        if (!nxt.isEmpty) {
            fx.text(Faces.medium, 0f, KX.WHITE, 0.4f * ao * Ease.seg(f.t, 500f, 800f))
            fx.block(c, nxt)
        }
    }
}

// ====================================================================================================== 5. SLOT ROLL
/** Every word is a slot-machine reel: other words of the line blur past, then the real word locks in with a bounce. */
class SlotRollTemplate : ReelTemplate(
    "ROLL", "Slot Roll", "Words spin like slot reels and lock in",
    0xFFFFD23F.toInt(), 0xFF0E1018.toInt()
) {
    override val bgColor = 0xFF0E1018.toInt()
    override val usesLevel = true
    override val badge = "KINETIC"

    override fun compose(b: Beat, e: Env): Comp {
        val toks = TU.toks(b, true)
        val p = ReelLayout.paint(Faces.black, if (b.complex) 0f else -0.015f)
        val box = if (e.landscape) e.box(0.08f, 0.2f, 0.92f, 0.78f) else e.box(0.06f, 0.28f, 0.94f, 0.72f)
        val main = ReelLayout.fit(
            p, toks, box, if (b.kind == Beat.Kind.WORD) e.m * 0.30f else e.m * 0.16f,
            Al.C, 0.5f, 1.32f, balanced = true, split = false
        )
        return Comp(arrayOf(main), KX.starts(toks), b.seed)
    }

    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val e = f.env; val dp = f.dp
        fx.noShadow()
        fx.vGradient(c, f.w, f.h, 0xFF1A1D2B.toInt(), bgColor)
        fx.glow(c, f.w * 0.5f, f.h * 0.5f, e.m * 0.9f, e.bright, 0.06f + 0.10f * f.level, add = true)
        val chase = floor(f.clock * 8f).toInt()
        for (i in 0 until 12) {
            val on = (chase + i) % 12 < 3
            val x = f.w * (0.1f + 0.8f * i / 11f)
            fx.dot(c, x, f.h * 0.1f, 3.2f * dp, e.bright, if (on) 0.95f else 0.18f)
            fx.dot(c, f.w - x, f.h * 0.9f, 3.2f * dp, e.bright, if (on) 0.95f else 0.18f)
        }
        TU.label(f, "K H A A S   S L O T S", f.w * 0.5f, f.h * 0.15f, 10f * dp, KX.WHITE, 0.45f, Faces.mono, 0.1f, Paint.Align.CENTER)
        fx.vignette(c, f.w, f.h, 0.5f)
    }

    private fun strip(
        f: Frame, main: Block, wi: Int, w: PlacedWord, offset: Float, pitch: Float,
        alpha: Float, real: Int, ao: Float, sp: Float
    ) {
        val fx = f.fx; val c = f.c; val n = main.words.size
        for (k in 0..4) {
            val y = w.y + offset - k * pitch
            val it0 = y + (w.top - w.y)
            val it1 = y + (w.bottom - w.y)
            if (it1 < w.top || it0 > w.bottom) continue
            val s = if (k == 0 || n <= 1) w.text else main.words[(wi + k) % n].text
            if (k == 0) fx.text(Faces.black, sp, real, alpha * ao) else fx.text(Faces.black, sp, KX.WHITE, alpha * ao * 0.45f)
            KX.strCentered(c, fx, s, w.cx, y, w.size)
        }
    }

    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val main = f.comp.b(0); val dp = f.dp; val e = f.env
        val ao = KX.ao(f)
        val sp = if (f.beat.complex) 0f else -0.015f
        val emph = main.emphasis()
        fx.noShadow()
        for (wi in main.words.indices) {
            val w = main.words[wi]
            val a = KX.age(f, wi)
            val pad = w.size * 0.06f
            val left = w.x - pad
            val right = w.x + w.w + pad
            val top = w.top - w.size * 0.02f
            val bottom = w.bottom + w.size * 0.02f
            val pitch = bottom - top
            fx.rect(c, left, top, right, bottom, KX.WHITE, 0.05f * ao)
            fx.rect(c, left, bottom - 2f * dp, right, bottom, e.bright, 0.35f * ao)
            if (a < 0f) continue
            val prog = Ease.seg(a, 0f, 560f)
            val ob = Ease.outBack(prog, 1.25f)
            val offset = (1f - ob) * pitch * 4.2f
            val speed = 1f - Ease.outCubic(prog)
            val hot = if (f.hasWordTiming) f.activeWord() == wi else wi == emph
            val land = Ease.seg(a, 560f, 940f)
            val realCol = if (hot) e.bright else Col.mix(e.bright, KX.WHITE, land)
            c.save()
            c.clipRect(left, top, right, bottom)
            if (speed > 0.06f && !f.lite) {
                val blur = speed * pitch * 0.14f
                strip(f, main, wi, w, offset - blur, pitch, 0.30f * speed, realCol, ao, sp)
                strip(f, main, wi, w, offset + blur, pitch, 0.30f * speed, realCol, ao, sp)
            }
            strip(f, main, wi, w, offset, pitch, 1f, realCol, ao, sp)
            c.restore()
            // lock flash
            val flash = Ease.hit(a - 540f, 260f)
            if (a > 540f && flash > 0.02f) fx.rect(c, left, top, right, bottom, KX.WHITE, 0.16f * flash * ao)
        }
    }
}

// ====================================================================================================== 6. ECHO ZOOM
/** Words slam in from huge; outline echoes of the whole line blast outward from every hit and settle into a tight stack. */
class EchoZoomTemplate : ReelTemplate(
    "ECHO", "Echo Zoom", "Outline echoes blast outward from every slam",
    0xFF35E0FF.toInt(), 0xFF05070D.toInt()
) {
    override val bgColor = 0xFF05070D.toInt()
    override val usesLevel = true
    override val badge = "KINETIC"

    override fun compose(b: Beat, e: Env): Comp {
        val toks = TU.toks(b, true)
        val p = ReelLayout.paint(Faces.black, if (b.complex) 0f else -0.02f)
        val box = if (e.landscape) e.box(0.1f, 0.2f, 0.9f, 0.76f) else e.box(0.07f, 0.28f, 0.93f, 0.72f)
        val main = ReelLayout.fit(
            p, toks, box, if (b.kind == Beat.Kind.WORD) e.m * 0.32f else e.m * 0.15f,
            Al.C, 0.5f, 1.05f, balanced = true, split = false
        )
        val nxt = TU.small(ReelLayout.paint(Faces.medium, 0f), b.nextText, e.box(0.1f, 0.81f, 0.9f, 0.88f), e.m * 0.03f, Al.C, true)
        return Comp(arrayOf(main, nxt), KX.starts(toks), b.seed)
    }

    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val e = f.env
        fx.noShadow()
        fx.vGradient(c, f.w, f.h, 0xFF0B1224.toInt(), bgColor)
        val cx = f.w * 0.5f; val cy = f.h * 0.48f
        fx.rays(c, cx, cy, e.m * 1.4f, f.clock * 7f, e.bright, 0.08f + 0.12f * f.level)
        fx.glow(c, cx, cy, e.m * 0.8f, e.alt, 0.10f, add = true)
        fx.vignette(c, f.w, f.h, 0.55f)
    }

    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val main = f.comp.b(0); val e = f.env; val dp = f.dp
        val ao = KX.ao(f)
        val sp = if (f.beat.complex) 0f else -0.02f
        val cx = main.cx; val cy = main.cy
        val acc = e.bright; val alt = e.alt
        val live = if (f.calm) 0f else f.level
        val burst = 1f - Ease.outExpo(Ease.seg(f.t, 0f, 620f))
        val sw = Ease.outExpo(Ease.seg(f.t, 0f, 700f))
        val dir = KX.sgn(f.comp.seed, 1)
        fx.noShadow()
        fx.ring(c, cx, cy, e.m * (0.15f + 0.9f * sw), 3.5f * dp * (1f - sw) + 0.5f * dp, acc, 0.6f * (1f - sw) * ao)
        val g0 = if (f.lite) 3 else 6
        fx.tp.strokeJoin = Paint.Join.ROUND
        for (g in g0 downTo 1) {
            val sg = 1f + g * (0.10f + 0.16f * burst) + 0.012f * live * g
            c.save()
            c.translate(cx, cy)
            c.rotate(dir * g * 1.4f * burst)
            c.scale(sg, sg)
            c.translate(-cx, -cy)
            fx.text(Faces.black, sp, if (g % 2 == 0) alt else acc, 0.5f * (1f - (g - 1f) / g0) * ao)
            fx.outline(1.6f * dp)
            fx.block(c, main)
            c.restore()
        }
        fx.tp.strokeJoin = Paint.Join.MITER
        for (i in main.words.indices) {
            val w = main.words[i]
            val a = KX.age(f, i)
            if (a < 0f) continue
            val pop = Ease.outExpo(Ease.seg(a, 0f, 230f))
            val sc = Ease.lerp(2.3f, 1f, pop) * (1f + 0.025f * live)
            val rot = KX.sgn(f.comp.seed, i + 3) * (1f - pop) * 9f
            val hot = f.hasWordTiming && f.activeWord() == i
            fx.text(Faces.black, sp, if (hot) acc else KX.WHITE, ao * Ease.seg(a, 0f, 70f))
            fx.wordXf(c, w, sc, sc, rot, 0f, 0f)
        }
        val nxt = f.comp.b(1)
        if (!nxt.isEmpty) {
            fx.text(Faces.medium, 0f, KX.WHITE, 0.4f * ao * Ease.seg(f.t, 600f, 900f))
            fx.block(c, nxt)
        }
    }
}

// ====================================================================================================== 7. ASSEMBLE
/** Letters fly in from all over the screen with spin and motion blur, snap into the lyric, then scatter out. */
class AssembleTemplate : ReelTemplate(
    "ASSEMBLE", "Assemble", "Letters fly in from everywhere and snap into place",
    0xFFB5FF3C.toInt(), 0xFF090A0F.toInt()
) {
    override val bgColor = 0xFF090A0F.toInt()
    override val usesLevel = true
    override val badge = "KINETIC"

    override fun compose(b: Beat, e: Env): Comp {
        val toks = TU.toks(b, true)
        val p = ReelLayout.paint(Faces.black, if (b.complex) 0f else -0.015f)
        val box = if (e.landscape) e.box(0.08f, 0.2f, 0.92f, 0.78f) else e.box(0.06f, 0.30f, 0.94f, 0.70f)
        val main = ReelLayout.fit(
            p, toks, box, if (b.kind == Beat.Kind.WORD) e.m * 0.30f else e.m * 0.15f,
            Al.C, 0.5f, 1.1f, balanced = true, split = !b.complex
        )
        return Comp(arrayOf(main), KX.starts(toks), b.seed)
    }

    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val e = f.env; val dp = f.dp
        fx.noShadow()
        fx.vGradient(c, f.w, f.h, 0xFF12141C.toInt(), bgColor)
        fx.glow(c, f.w * 0.5f, f.h * 0.5f, e.m * 0.9f, e.bright, 0.05f + 0.09f * f.level, add = true)
        fx.particles(c, f.w, f.h, 30, 23, f.clock, KX.WHITE, 0.35f, 0.8f * dp, 2.4f * dp, 0.02f, 0.006f)
        fx.vignette(c, f.w, f.h, 0.5f)
    }

    private fun put(f: Frame, w: PlacedWord, i: Int, id: Int, a: Float, alpha: Float, col: Int, sp: Float, eo: Float) {
        val seed = f.comp.seed
        val p = Ease.outExpo(Ease.clamp01(a / 520f))
        var dx = Ease.lerp(Rng.s(seed, id * 5) * f.w * 0.9f, 0f, p)
        var dy = Ease.lerp(Rng.s(seed, id * 5 + 1) * f.h * 0.7f, 0f, p)
        var rot = Ease.lerp(Rng.s(seed, id * 5 + 2) * 200f, 0f, p)
        val sc = Ease.lerp(0.4f + 1.6f * Rng.f(seed, id * 5 + 3), 1f, p)
        if (eo > 0f) {
            dx += Rng.s(seed, id * 5 + 5) * f.w * 0.7f * eo
            dy += (Rng.s(seed, id * 5 + 6) * f.h * 0.5f - f.h * 0.1f) * eo
            rot += Rng.s(seed, id * 5 + 7) * 120f * eo
        } else if (p >= 1f && !f.calm) dy += sin(f.clock * 11f + id) * f.level * 2f * f.dp
        f.fx.text(Faces.black, sp, col, alpha)
        KX.letter(f.c, f.fx, w, i, sc, sc, rot, dx, dy)
    }

    override fun foreground(f: Frame) {
        val fx = f.fx; val main = f.comp.b(0)
        val ao = KX.ao(f)
        val eo = Ease.inCubic(f.out)
        val sp = if (f.beat.complex) 0f else -0.015f
        val acc = f.env.bright
        var gi = 0
        fx.noShadow()
        for (wi in main.words.indices) {
            val w = main.words[wi]
            val base = KX.age(f, wi)
            val timedHot = f.hasWordTiming && f.activeWord() == wi
            for (i in 0 until w.n) {
                val id = gi++
                val a = base - Rng.f(f.comp.seed, id * 5 + 4) * 220f
                if (a <= 0f) continue
                val col = if (timedHot) acc else Col.mix(acc, KX.WHITE, Ease.seg(a, 350f, 800f))
                val alpha = ao * Ease.seg(a, 0f, 60f)
                if (a < 560f && !f.lite) {
                    put(f, w, i, id, a - 30f, alpha * 0.22f, col, sp, eo)
                    put(f, w, i, id, a - 60f, alpha * 0.12f, col, sp, eo)
                }
                put(f, w, i, id, a, alpha, col, sp, eo)
            }
        }
    }
}

// ====================================================================================================== 8. TICKER WALL
/** The whole screen is rows of the lyric scrolling in opposite directions; the line itself is revealed through masks on top. */
class TickerWallTemplate : ReelTemplate(
    "TICKER", "Ticker Wall", "Rows of scrolling type behind a masked-reveal headline",
    0xFFFF8A3C.toInt(), 0xFF08090C.toInt()
) {
    override val bgColor = 0xFF08090C.toInt()
    override val usesLevel = true
    override val badge = "KINETIC"

    override fun compose(b: Beat, e: Env): Comp {
        val toks = TU.toks(b, true)
        val p = ReelLayout.paint(Faces.condensed, if (b.complex) 0f else -0.02f)
        val box = if (e.landscape) e.box(0.1f, 0.24f, 0.9f, 0.76f) else e.box(0.08f, 0.32f, 0.92f, 0.68f)
        val main = ReelLayout.fit(
            p, toks, box, if (b.kind == Beat.Kind.WORD) e.m * 0.30f else e.m * 0.16f,
            Al.C, 0.5f, 1.04f, balanced = true, split = false
        )
        val label = (if (b.complex) b.text else b.text.uppercase()) + "   \u25CF   "
        val rowSize = e.m * 0.17f
        val rp = ReelLayout.paint(Faces.condensed, 0f)
        rp.textSize = rowSize
        val rw = rp.measureText(label)
        return Comp(arrayOf(main), floatArrayOf(rowSize, rw), b.seed, arrayOf(label))
    }

    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val e = f.env; val dp = f.dp
        fx.noShadow()
        fx.fill(c, bgColor)
        val rowSize = f.comp.p(0)
        val rw = f.comp.p(1)
        val label = f.comp.s(0)
        if (f.active && rowSize > 4f && rw > 8f && label.isNotEmpty()) {
            val rows = ceil(f.h / rowSize).toInt() + 1
            fx.text(Faces.condensed, 0f, KX.WHITE, 1f)
            fx.outline(1.4f * dp)
            fx.tp.strokeJoin = Paint.Join.ROUND
            fx.tp.textSize = rowSize
            for (r in 0 until rows) {
                if (f.lite && r % 2 == 1) continue
                val dir = if (r % 2 == 0) 1f else -1f
                val speed = (28f + 22f * ((r * 7) % 5) / 4f) * dp * (1f + 1.5f * f.level)
                val u = Rng.frac(dir * f.clock * speed / rw + r * 0.37f)
                val col = when (r % 3) { 0 -> e.bright; 1 -> e.alt; else -> KX.WHITE }
                fx.textColor(col, 0.14f + 0.12f * f.level + (if (r % 3 == 2) 0.04f else 0.1f))
                val y = r * rowSize + rowSize * 0.82f
                var x = -u * rw
                while (x < f.w) {
                    c.drawText(label, x, y, fx.tp)
                    x += rw
                }
            }
            fx.filled()
            fx.tp.strokeJoin = Paint.Join.MITER
        }
        fx.vignette(c, f.w, f.h, 0.55f)
    }

    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val main = f.comp.b(0); val e = f.env
        val ao = KX.ao(f)
        val sp = if (f.beat.complex) 0f else -0.02f
        val n = main.words.size
        val pad = e.m * 0.03f
        val acc = e.bright
        val hi = if (f.hasWordTiming) f.activeWord() else main.emphasis()
        fx.noShadow()
        val plate = Ease.outExpo(Ease.seg(f.t, 0f, 320f))
        val l = main.left - pad; val r = main.right + pad
        fx.rect(c, l, main.top - pad * 0.6f, l + (r - l) * plate, main.bottom + pad * 0.6f, KX.BLACK, 0.74f * ao)
        fx.rect(c, l, main.top - pad * 0.6f, l + pad * 0.35f, main.bottom + pad * 0.6f, acc, ao * plate)
        for (i in 0 until n) {
            val w = main.words[i]
            val p = Ease.outExpo(f.stag(i, n, 60f, 380f))
            if (p <= 0.002f) continue
            val wp = w.size * 0.05f
            c.save()
            c.clipRect(w.x - wp, w.top, w.x + w.w + wp, w.bottom + w.size * 0.05f)
            if (i == hi) {
                val slab = Ease.outExpo(Ease.seg(if (f.hasWordTiming) f.wordAge(i) else f.t - 380f, 0f, 220f))
                if (slab > 0f) fx.rect(c, w.x - wp, w.top + w.size * 0.08f, w.x - wp + (w.w + wp * 2f) * slab, w.bottom, acc, ao)
                fx.text(Faces.condensed, sp, if (slab > 0.5f) KX.BLACK else KX.WHITE, ao)
            } else fx.text(Faces.condensed, sp, KX.WHITE, ao)
            fx.word(c, w, 0f, (1f - p) * w.size * 1.05f)
            c.restore()
        }
    }
}

// ====================================================================================================== 9. CAMERA FOCUS
/** The whole line sits on screen and a handheld camera punches in on each word as it is sung, with parallax dots behind. */
class CameraFocusTemplate : ReelTemplate(
    "FOCUS", "Camera Focus", "A camera punches in on every sung word",
    0xFFFF4D6D.toInt(), 0xFF0B0C11.toInt()
) {
    override val bgColor = 0xFF0B0C11.toInt()
    override val usesLevel = true
    override val badge = "KINETIC"

    override fun compose(b: Beat, e: Env): Comp {
        val toks = TU.toks(b, true)
        val p = ReelLayout.paint(Faces.black, if (b.complex) 0f else -0.02f)
        val box = if (e.landscape) e.box(0.1f, 0.24f, 0.9f, 0.76f) else e.box(0.06f, 0.32f, 0.94f, 0.68f)
        val main = ReelLayout.fit(
            p, toks, box, if (b.kind == Beat.Kind.WORD) e.m * 0.30f else e.m * 0.14f,
            Al.C, 0.5f, 1.12f, balanced = true, split = false
        )
        return Comp(arrayOf(main), KX.starts(toks), b.seed)
    }

    private fun zoomFor(f: Frame, w: PlacedWord): Float = (f.w * 0.64f / max(1f, w.w)).coerceIn(1f, 2.4f)

    /** scratch: 0 zoom, 1 cx, 2 cy, 3 rot, 4 active word. */
    private fun cam(f: Frame, main: Block) {
        val s = f.scratch
        val n = main.words.size
        val k = KX.active(f, n)
        var z = 1f; var cx = main.cx; var cy = main.cy; var rot = 0f
        if (k >= 0) {
            val w = main.words[k]
            val a = KX.age(f, k)
            val e = Ease.outExpo(Ease.seg(a, 0f, 340f))
            val pz: Float; val pcx: Float; val pcy: Float
            if (k > 0) {
                val pw = main.words[k - 1]
                pz = zoomFor(f, pw); pcx = pw.cx; pcy = pw.cy
            } else { pz = 1f; pcx = main.cx; pcy = main.cy }
            z = Ease.lerp(pz, zoomFor(f, w), e)
            cx = Ease.lerp(pcx, w.cx, e)
            cy = Ease.lerp(pcy, w.cy, e)
            rot = KX.sgn(f.comp.seed, k) * Ease.hit(a, 300f) * 1.8f * (if (f.calm) 0f else 1f)
        }
        val o = Ease.inOutCubic(f.out)
        s[0] = Ease.lerp(z, 1f, o); s[1] = Ease.lerp(cx, main.cx, o); s[2] = Ease.lerp(cy, main.cy, o)
        s[3] = rot; s[4] = k.toFloat()
    }

    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val e = f.env; val dp = f.dp
        fx.noShadow()
        fx.vGradient(c, f.w, f.h, 0xFF15161D.toInt(), bgColor)
        var z = 1f; var cx = 0f; var cy = 0f
        if (f.active) {
            cam(f, f.comp.b(0))
            z = f.scratch[0]; cx = f.scratch[1]; cy = f.scratch[2]
        }
        val gap = 46f * dp * (if (f.lite) 1.6f else 1f)
        val ox = -(cx * z * 0.25f)
        val oy = -(cy * z * 0.25f)
        val gx = ox - floor(ox / gap) * gap
        val gy = oy - floor(oy / gap) * gap
        val cols = (f.w / gap).toInt() + 2
        val rows = (f.h / gap).toInt() + 2
        val al = 0.14f + 0.10f * f.level
        for (r in 0 until rows) for (q in 0 until cols) fx.dot(c, gx + (q - 1) * gap, gy + (r - 1) * gap, 1.5f * dp, KX.WHITE, al)
        fx.glow(c, f.w * 0.5f, f.h * 0.5f, e.m * (0.7f + 0.15f * (z - 1f)), e.bright, 0.08f + 0.08f * f.level, add = true)
        fx.vignette(c, f.w, f.h, 0.55f)
    }

    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val main = f.comp.b(0); val dp = f.dp; val e = f.env
        val ao = KX.ao(f)
        val sp = if (f.beat.complex) 0f else -0.02f
        val acc = e.bright
        cam(f, main)
        val z = f.scratch[0]; val cx = f.scratch[1]; val cy = f.scratch[2]; val rot = f.scratch[3]; val k = f.scratch[4].toInt()
        val intro = Ease.seg(f.t, 0f, 260f)
        fx.noShadow()
        c.save()
        c.translate(f.w * 0.5f, f.h * 0.5f)
        if (rot != 0f) c.rotate(rot)
        c.scale(z, z)
        c.translate(-cx, -cy)
        for (i in main.words.indices) {
            val w = main.words[i]
            val a = KX.age(f, i)
            if (i == k) {
                val hit = Ease.hit(a, 240f)
                fx.glow(c, w.cx, w.cy, w.size * 1.7f, acc, 0.30f * ao * intro, add = true)
                val sc = 1f + 0.07f * hit
                fx.text(Faces.black, sp, KX.WHITE, ao * intro)
                fx.wordXf(c, w, sc, sc, 0f, 0f, 0f)
                val u = Ease.outExpo(Ease.seg(a, 0f, 260f))
                fx.rect(c, w.x, w.bottom - w.size * 0.05f, w.x + w.w * u, w.bottom + w.size * 0.02f, acc, ao)
            } else {
                val al = if (k >= 0 && i < k) 0.5f else 0.2f
                fx.text(Faces.black, sp, KX.WHITE, al * ao * intro)
                fx.word(c, w)
            }
        }
        c.restore()
        // viewfinder
        val m = 18f * dp; val len = 22f * dp; val sw = 2f * dp
        val l = f.w * 0.05f; val r = f.w * 0.95f; val t = f.h * 0.1f; val b = f.h * 0.9f
        fx.line(c, l, t, l + len, t, sw, KX.WHITE, 0.5f * ao); fx.line(c, l, t, l, t + len, sw, KX.WHITE, 0.5f * ao)
        fx.line(c, r, t, r - len, t, sw, KX.WHITE, 0.5f * ao); fx.line(c, r, t, r, t + len, sw, KX.WHITE, 0.5f * ao)
        fx.line(c, l, b, l + len, b, sw, KX.WHITE, 0.5f * ao); fx.line(c, l, b, l, b - len, sw, KX.WHITE, 0.5f * ao)
        fx.line(c, r, b, r - len, b, sw, KX.WHITE, 0.5f * ao); fx.line(c, r, b, r, b - len, sw, KX.WHITE, 0.5f * ao)
        val rec = if (sin(f.clock * 4f) > 0f) 0.95f else 0.3f
        fx.dot(c, l + m, t + m + 6f * dp, 4f * dp, acc, rec * ao)
        TU.label(f, "REC", l + m + 12f * dp, t + m + 10f * dp, 10f * dp, KX.WHITE, 0.7f * ao, Faces.mono, 0.14f)
        TU.label(f, f.timeText, r - m, t + m + 10f * dp, 10f * dp, KX.WHITE, 0.7f * ao, Faces.mono, 0.1f, Paint.Align.RIGHT)
    }
}

// ====================================================================================================== 10. SPEED STACK
/** Stacked lines hurtle in from alternating sides with motion-blur trails, skew and speed lines; one word gets a colour slab. */
class SpeedStackTemplate : ReelTemplate(
    "SPEEDSTACK", "Speed Stack", "Lines hurtle in with motion blur and speed lines",
    0xFF6C5CFF.toInt(), 0xFF0C0C0E.toInt()
) {
    override val bgColor = 0xFF0C0C0E.toInt()
    override val usesLevel = true
    override val badge = "KINETIC"

    override fun compose(b: Beat, e: Env): Comp {
        val toks = TU.toks(b, true)
        val p = ReelLayout.paint(Faces.condensed, if (b.complex) 0f else -0.02f)
        val box = if (e.landscape) e.box(0.06f, 0.16f, 0.94f, 0.82f) else e.box(0.05f, 0.24f, 0.95f, 0.76f)
        val main = ReelLayout.stack(
            p, toks, box, floatArrayOf(1f, 0.8f, 0.95f, 0.7f), intArrayOf(Al.L, Al.R), 4, e.m * 0.3f, 0.96f, 0.5f, false
        )
        return Comp(arrayOf(main), FloatArray(0), b.seed)
    }

    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val e = f.env
        fx.fill(c, bgColor)
        fx.noShadow()
        c.save()
        c.rotate(-14f, f.w * 0.5f, f.h * 0.5f)
        val sw = e.m * 0.22f
        val off = Rng.frac(f.clock * 0.05f) * sw * 2f
        var x = -f.w * 0.5f - sw * 2f + off
        var j = 0
        while (x < f.w * 1.6f) {
            if (j % 2 == 0) fx.rect(c, x, -f.h * 0.5f, x + sw, f.h * 1.5f, e.deep, 0.28f + 0.12f * f.level)
            x += sw; j++
        }
        c.restore()
        fx.vignette(c, f.w, f.h, 0.55f)
    }

    private fun lineColor(e: Env, l: Int): Int = when (l % 3) { 0 -> KX.WHITE; 1 -> e.bright; else -> e.alt }

    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val main = f.comp.b(0); val e = f.env; val dp = f.dp
        val ao = KX.ao(f)
        val sp = if (f.beat.complex) 0f else -0.02f
        val tt = f.t * f.speed
        val hi = if (f.hasWordTiming) f.activeWord() else main.emphasis()
        val outP = Ease.inCubic(f.out)
        fx.noShadow()
        // speed lines
        for (j in 0 until 6) {
            val pos = Ease.outExpo(Ease.seg(f.t, j * 40f, j * 40f + 420f))
            if (pos <= 0f || pos >= 1f) continue
            val y = f.h * (0.18f + 0.64f * Rng.f(f.comp.seed, j))
            val len = f.w * (0.25f + 0.5f * Rng.f(f.comp.seed, j + 20))
            val x = if (j % 2 == 0) Ease.lerp(-len, f.w, pos) else Ease.lerp(f.w, -len, pos)
            fx.line(c, x, y, x + len, y, 2f * dp, KX.WHITE, 0.35f * (1f - pos) * ao)
        }
        for (i in main.words.indices) {
            val w = main.words[i]
            val l = w.line
            val dir = if (l % 2 == 0) -1f else 1f
            val delay = l * 85f
            val sIn = Ease.seg(tt, delay, delay + 380f)
            val pIn = Ease.outBack(sIn, 1.2f)
            val vel = max(1f - Ease.outCubic(sIn), outP)
            val dx = dir * (1f - pIn) * f.w * 1.15f - dir * outP * f.w * 1.2f
            if (sIn <= 0f) continue
            val col = lineColor(e, l)
            val isHi = i == hi
            if (vel > 0.05f && !f.lite) {
                for (g in 1..4) {
                    fx.text(Faces.condensed, sp, col, 0.2f * vel / g * ao)
                    drawSkewed(c, fx, w, dx + dir * g * vel * w.size * 0.3f)
                }
            }
            if (isHi) {
                val slab = Ease.outExpo(Ease.seg(if (f.hasWordTiming) f.wordAge(i) else f.t - 420f, 0f, 220f))
                val pad = w.size * 0.05f
                if (slab > 0f) fx.rect(c, w.x - pad + dx, w.top + w.size * 0.08f, w.x - pad + dx + (w.w + pad * 2f) * slab, w.bottom, e.bright, ao)
                fx.text(Faces.condensed, sp, if (slab > 0.5f) KX.BLACK else col, ao)
            } else fx.text(Faces.condensed, sp, col, ao)
            drawSkewed(c, fx, w, dx)
        }
    }

    private fun drawSkewed(c: Canvas, fx: Fx, w: PlacedWord, dx: Float) {
        c.save()
        c.translate(dx, 0f)
        c.translate(w.cx, w.cy)
        c.skew(-0.14f, 0f)
        c.translate(-w.cx, -w.cy)
        fx.word(c, w)
        c.restore()
    }
}
