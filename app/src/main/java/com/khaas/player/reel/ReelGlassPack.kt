package com.khaas.player.reel

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/*
 * Four word-timed (ELRC) reel edits that belong to the four themed looks: Lens Glass, Transparent Glass, Magenta Doodle and Spider-Verse.
 * They are ordinary reel templates registered in [ReelTemplates], so every app theme can pick them like any other edit.
 *
 * Everything that costs something is calculated ONCE, in compose() on the background thread, and carried in Comp.extra:
 * the capsule behind the lyric and one pill per word (gradients, rim, sheen). While the song plays the draw code only
 * picks an already-built capsule and moves it with a canvas matrix: no shader or paint is created per frame.
 */

/** A pre-built capsule: body, top sheen and a rim. Built off the main thread, drawn on it. */
internal class GlassPlate(
    val l: Float, val t: Float, val r: Float, val b: Float, private val rad: Float,
    bodyTop: Int, bodyBottom: Int, rimLight: Int, rimMid: Int, rimDark: Int, private val stroke: Float, sheen: Int
) {
    private val rc = RectF(l, t, r, b)
    private val rcIn = RectF(l + stroke / 2f, t + stroke / 2f, r - stroke / 2f, b - stroke / 2f)
    private val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(0f, t, 0f, b, bodyTop, bodyBottom, Shader.TileMode.CLAMP) }
    private val gloss = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(0f, t, 0f, t + (b - t) * 0.55f, sheen, sheen and 0x00FFFFFF, Shader.TileMode.CLAMP) }
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = stroke
        shader = LinearGradient(l, t, r, b, intArrayOf(rimLight, rimMid, rimDark), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
    }
    val cx: Float get() = (l + r) / 2f
    val cy: Float get() = (t + b) / 2f

    fun draw(c: Canvas, alpha: Float, scale: Float = 1f, dx: Float = 0f, dy: Float = 0f) {
        if (alpha <= 0.003f || scale <= 0.01f) return
        val a = (alpha * 255f).toInt().coerceIn(0, 255)
        body.alpha = a; gloss.alpha = a; rim.alpha = a
        c.save()
        if (dx != 0f || dy != 0f) c.translate(dx, dy)
        if (scale != 1f) { c.translate(cx, cy); c.scale(scale, scale); c.translate(-cx, -cy) }
        c.drawRoundRect(rc, rad, rad, body)
        c.drawRoundRect(rc, rad, rad, gloss)
        val ri = max(0f, rad - stroke / 2f)
        c.drawRoundRect(rcIn, ri, ri, rim)
        c.restore()
    }
}

/** What compose() hands to the draw code: the capsule behind the lyric and one pill for each word. */
internal class GlassSet(val plate: GlassPlate?, val pills: Array<GlassPlate?>)

internal enum class GlassLook { LENS, CLEAR, DOODLE, SPIDER }

private val STAR_UNIT = FloatArray(20).also {
    for (i in 0 until 10) {
        val rr = if (i % 2 == 0) 1f else 0.45f
        val a = Math.toRadians(-90.0 + i * 36.0)
        it[i * 2] = (rr * cos(a)).toFloat(); it[i * 2 + 1] = (rr * sin(a)).toFloat()
    }
}

/** Shared drawing for the four looks; only colours, backdrop and the capsule style differ. */
abstract class GlassElrcTemplate internal constructor(
    id: String, label: String, tagline: String, swA: Int, swB: Int, private val look: GlassLook, private val bg: Int
) : ReelTemplate(id, label, tagline, swA, swB) {
    override val bgColor: Int = bg
    override val badge = "ELRC"
    override val usesLevel = look == GlassLook.SPIDER

    private val white = 0xFFFFFFFF.toInt()
    private val lensTint = 0xFFBFD9FF.toInt()
    private val magenta = 0xFFD1127F.toInt()
    private val hot = 0xFFFF4FB8.toInt()
    private val doodleInk = 0xFF2B2340.toInt()
    private val spiderRed = 0xFFFF2D3D.toInt()
    private val spiderCyan = 0xFF00E5FF.toInt()
    private val spiderPink = 0xFFFF2EA6.toInt()
    private val doodleCols = intArrayOf(0xFFFF4FB8.toInt(), 0xFFF7A8DC.toInt(), 0xFFB06CFF.toInt(), 0xFF35D0E8.toInt(), 0xFFFFC83D.toInt())

    private fun accent(e: Env): Int = when (look) {
        GlassLook.LENS -> lensTint
        GlassLook.CLEAR -> e.bright
        GlassLook.DOODLE -> magenta
        GlassLook.SPIDER -> spiderRed
    }
    private fun ink(): Int = if (look == GlassLook.DOODLE) doodleInk else white
    private fun unsungAlpha(): Float = if (look == GlassLook.DOODLE) 0.38f else 0.30f

    override fun compose(b: Beat, e: Env): Comp {
        val toks = TU.toks(b, true)
        val p = ReelLayout.paint(Faces.black, if (b.complex) 0f else -0.025f)
        val box = if (e.landscape) e.box(0.10f, 0.18f, 0.90f, 0.66f) else e.box(0.11f, 0.22f, 0.89f, 0.70f)
        val ratios = when ((b.variant + b.index) % 3) {
            0 -> floatArrayOf(1f, 0.86f, 0.96f, 0.8f)
            1 -> floatArrayOf(0.9f, 1f, 0.8f, 0.94f)
            else -> floatArrayOf(0.96f, 0.84f, 1f, 0.78f)
        }
        val main = ReelLayout.stack(p, toks, box, ratios, intArrayOf(Al.L), 4, e.m * 0.2f, 0.98f, 0.5f, !b.complex)
        val tr = TU.small(ReelLayout.paint(Faces.medium, 0f), b.tr, e.box(0.11f, 0.75f, 0.89f, 0.84f), e.m * 0.036f, Al.L)
        val nxt = TU.small(ReelLayout.paint(Faces.medium, 0f), b.nextText, e.box(0.11f, 0.87f, 0.89f, 0.93f), e.m * 0.028f, Al.L)
        val set = if (main.isEmpty) GlassSet(null, emptyArray()) else buildSet(main, e)
        val cost = 4096 + main.words.size * 1500
        return Comp(arrayOf(main, tr, nxt), KX.starts(toks), b.seed, cost = cost).also { it.extra = set }
    }

    private fun buildSet(main: Block, e: Env): GlassSet {
        val acc = accent(e)
        val padX = e.m * 0.045f; val padY = e.m * 0.035f
        val edge = e.m * 0.012f
        val pl = max(edge, main.left - padX); val pt = max(edge, main.top - padY)
        val pr = min(e.w - edge, main.right + padX); val pb = min(e.h - edge, main.bottom + padY)
        val rad = when (look) { GlassLook.SPIDER -> e.m * 0.012f; GlassLook.DOODLE -> e.m * 0.05f; else -> min(e.m * 0.075f, (pb - pt) / 2f) }
        val stroke = max(1.5f, e.dp * (if (look == GlassLook.DOODLE || look == GlassLook.SPIDER) 2.4f else 1.4f))
        val plate = when (look) {
            GlassLook.LENS -> GlassPlate(pl, pt, pr, pb, rad, Col.withAlpha(lensTint, 0.075f), Col.withAlpha(lensTint, 0.030f), Col.withAlpha(white, 0.58f), Col.withAlpha(white, 0.16f), Col.withAlpha(white, 0.05f), stroke, Col.withAlpha(white, 0.10f))
            GlassLook.CLEAR -> GlassPlate(pl, pt, pr, pb, rad, Col.withAlpha(white, 0.13f), Col.withAlpha(white, 0.05f), Col.withAlpha(white, 0.62f), Col.withAlpha(white, 0.20f), Col.withAlpha(white, 0.06f), stroke, Col.withAlpha(white, 0.14f))
            GlassLook.DOODLE -> GlassPlate(pl, pt, pr, pb, rad, Col.withAlpha(white, 0.62f), Col.withAlpha(white, 0.40f), Col.withAlpha(magenta, 0.95f), Col.withAlpha(magenta, 0.95f), Col.withAlpha(magenta, 0.95f), stroke, 0x00FFFFFF)
            GlassLook.SPIDER -> GlassPlate(pl, pt, pr, pb, rad, Col.withAlpha(0xFF000000.toInt(), 0.62f), Col.withAlpha(0xFF000000.toInt(), 0.48f), Col.withAlpha(spiderRed, 1f), Col.withAlpha(spiderRed, 0.9f), Col.withAlpha(spiderCyan, 0.9f), stroke, 0x00FFFFFF)
        }
        val pills = arrayOfNulls<GlassPlate>(main.words.size)
        for (i in main.words.indices) {
            val w = main.words[i]
            val px = w.size * 0.14f; val py = w.size * 0.04f
            val l = w.x - px; val r = w.x + w.w + px; val t = w.top - py; val bt = w.bottom + py
            val rr = if (look == GlassLook.SPIDER) w.size * 0.06f else min(w.size * 0.34f, (bt - t) / 2f)
            pills[i] = when (look) {
                GlassLook.LENS -> GlassPlate(l, t, r, bt, rr, Col.withAlpha(acc, 0.22f), Col.withAlpha(acc, 0.08f), Col.withAlpha(white, 0.85f), Col.withAlpha(white, 0.30f), Col.withAlpha(white, 0.10f), max(1.2f, e.dp * 1.2f), Col.withAlpha(white, 0.20f))
                GlassLook.CLEAR -> GlassPlate(l, t, r, bt, rr, Col.withAlpha(white, 0.26f), Col.withAlpha(white, 0.10f), Col.withAlpha(white, 0.90f), Col.withAlpha(white, 0.32f), Col.withAlpha(white, 0.10f), max(1.2f, e.dp * 1.2f), Col.withAlpha(white, 0.24f))
                GlassLook.DOODLE -> GlassPlate(l, t, r, bt, rr, Col.withAlpha(hot, 0.42f), Col.withAlpha(hot, 0.26f), Col.withAlpha(magenta, 0.85f), Col.withAlpha(magenta, 0.85f), Col.withAlpha(magenta, 0.85f), max(1.5f, e.dp * 1.6f), 0x00FFFFFF)
                GlassLook.SPIDER -> GlassPlate(l, t, r, bt, rr, Col.withAlpha(spiderRed, 0.82f), Col.withAlpha(spiderRed, 0.60f), Col.withAlpha(0xFFFFE600.toInt(), 0.95f), Col.withAlpha(0xFFFFE600.toInt(), 0.95f), Col.withAlpha(spiderCyan, 0.95f), max(1.5f, e.dp * 1.6f), 0x00FFFFFF)
            }
        }
        return GlassSet(plate, pills)
    }

    // ------------------------------------------------------------------------------------------ backdrop
    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val e = f.env
        fx.noShadow()
        val t = f.clock
        when (look) {
            GlassLook.LENS -> {
                fx.fill(c, 0xFF000000.toInt())
                if (!f.lite) {
                    fx.glow(c, f.w * (0.22f + 0.16f * sin(t * 0.21f)), f.h * (0.16f + 0.08f * cos(t * 0.15f)), e.m * 1.15f, 0xFF3E7BFF.toInt(), 0.20f, add = true)
                    fx.glow(c, f.w * (0.84f + 0.10f * cos(t * 0.18f + 1.3f)), f.h * (0.52f + 0.12f * sin(t * 0.13f + 0.4f)), e.m * 1.0f, 0xFF8A5CFF.toInt(), 0.15f, add = true)
                    fx.glow(c, f.w * (0.45f + 0.20f * sin(t * 0.11f + 2.4f)), f.h * (0.92f + 0.05f * cos(t * 0.2f + 0.9f)), e.m * 1.05f, 0xFF19D3C5.toInt(), 0.13f, add = true)
                }
            }
            GlassLook.CLEAR -> {
                fx.vGradient(c, f.w, f.h, Col.mix(e.deep, 0xFF0C0F16.toInt(), 0.35f), 0xFF0C0F16.toInt())
                if (!f.lite) {
                    fx.glow(c, f.w * (0.20f + 0.10f * sin(t * 0.2f)), f.h * 0.14f, e.m * 1.1f, e.bright, 0.22f, add = true)
                    fx.glow(c, f.w * 0.88f, f.h * (0.62f + 0.08f * cos(t * 0.17f)), e.m * 1.0f, e.alt, 0.16f, add = true)
                }
                fx.vignette(c, f.w, f.h, 0.30f)
            }
            GlassLook.DOODLE -> {
                fx.vGradient(c, f.w, f.h, 0xFFFFE3F6.toInt(), 0xFFFBC4EA.toInt())
                if (!f.lite) for (i in 0 until 9) {
                    val x = f.w * (0.08f + 0.84f * Rng.f(7, i))
                    val y = f.h * (0.06f + 0.88f * Rng.f(8, i)) + sin(t * 0.9f + i * 1.7f) * e.m * 0.012f
                    val r = e.m * (0.018f + 0.022f * Rng.f(9, i))
                    val col = doodleCols[i % doodleCols.size]
                    c.save(); c.rotate(sin(t * 0.5f + i) * 14f, x, y)
                    if (i % 2 == 0) star(fx, c, x, y, r, col, 0.55f) else heart(fx, c, x, y, r, col, 0.55f)
                    c.restore()
                }
            }
            GlassLook.SPIDER -> {
                fx.vGradient(c, f.w, f.h, 0xFF14111F.toInt(), 0xFF0B0A14.toInt())
                c.save(); c.rotate(-7f, f.w / 2f, f.h / 2f)
                val pulse = 0.14f + 0.10f * f.level
                fx.rect(c, -f.w * 0.1f, f.h * 0.80f, f.w * 1.1f, f.h * 0.80f + e.m * 0.11f, spiderRed, pulse)
                fx.rect(c, -f.w * 0.1f, f.h * 0.80f + e.m * 0.11f, f.w * 1.1f, f.h * 0.80f + e.m * 0.115f, spiderCyan, 0.35f)
                c.restore()
                fx.glow(c, f.w * 0.88f, f.h * 0.10f, e.m * 0.9f, spiderRed, 0.14f, add = true)
                fx.halftone(c, f.w, f.h, 0.10f, f.dp)
                fx.vignette(c, f.w, f.h, 0.45f)
            }
        }
    }

    private fun star(fx: Fx, c: Canvas, cx: Float, cy: Float, r: Float, col: Int, alpha: Float) {
        val p = fx.path; p.reset()
        for (i in 0 until 10) {
            val x = cx + STAR_UNIT[i * 2] * r; val y = cy + STAR_UNIT[i * 2 + 1] * r
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        p.close(); fx.fillPath(c, col, alpha)
    }

    private fun heart(fx: Fx, c: Canvas, cx: Float, cy: Float, r: Float, col: Int, alpha: Float) {
        val p = fx.path; p.reset()
        p.moveTo(cx, cy + r * 0.9f)
        p.cubicTo(cx - r * 1.25f, cy + r * 0.15f, cx - r * 0.95f, cy - r * 0.95f, cx, cy - r * 0.3f)
        p.cubicTo(cx + r * 0.95f, cy - r * 0.95f, cx + r * 1.25f, cy + r * 0.15f, cx, cy + r * 0.9f)
        p.close(); fx.fillPath(c, col, alpha)
    }

    // ------------------------------------------------------------------------------------------ lyric
    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c
        val main = f.comp.b(0)
        val n = main.words.size
        val ao = KX.ao(f)
        val sp = if (f.beat.complex) 0f else -0.025f
        val acc = accent(f.env)
        val ink = ink()
        val set = f.comp.extra as? GlassSet
        val enter = Ease.outCubic(f.seg(0f, 360f))
        val rise = (1f - enter) * f.h * 0.035f

        c.save()
        c.translate(0f, rise)
        set?.plate?.draw(c, enter * ao, 0.97f + 0.03f * enter)
        for (i in 0 until n) {
            val w = main.words[i]
            val age = KX.age(f, i)
            val slot = max(140f, KX.slot(f, i, n))
            val prog = if (age <= 0f) 0f else Ease.clamp01(age / slot)
            // the pill under the word being sung, then it melts away
            if (prog > 0f) {
                val live = if (prog < 1f) Ease.clamp01(age / 120f) else 1f - Ease.seg(age, slot, slot + 300f)
                if (live > 0.01f) set?.pills?.getOrNull(i)?.draw(c, live * ao, 1f + 0.05f * Ease.hit(age, 280f))
            }
            if (look == GlassLook.SPIDER && prog > 0f && age < 240f) {
                val k = 1f - age / 240f
                fx.noShadow()
                fx.text(Faces.black, sp, spiderCyan, 0.65f * k * ao); fx.word(c, w, -f.dp * 5f * k, 0f)
                fx.text(Faces.black, sp, spiderPink, 0.65f * k * ao); fx.word(c, w, f.dp * 5f * k, 0f)
            }
            fx.noShadow()
            fx.text(Faces.black, sp, ink, unsungAlpha() * ao)
            fx.word(c, w)
            if (prog > 0f) {
                val pad = w.size * 0.06f
                c.save()
                c.clipRect(w.x - pad, w.top - pad, w.x + w.w * prog + (if (prog >= 1f) pad else 0f), w.bottom + pad)
                val sung = when (look) {
                    GlassLook.DOODLE -> magenta
                    GlassLook.SPIDER -> white
                    else -> white
                }
                fx.text(Faces.black, sp, if (look == GlassLook.LENS || look == GlassLook.CLEAR) white else sung, ao)
                fx.word(c, w)
                c.restore()
                if (prog < 1f && !f.lite) fx.glow(c, w.x + w.w * prog, (w.top + w.bottom) * 0.5f, w.size * 1.0f, acc, (if (look == GlassLook.DOODLE) 0.16f else 0.22f) * ao, add = look != GlassLook.DOODLE)
            }
        }
        c.restore()

        fx.noShadow()
        val tr = f.comp.b(1)
        if (!tr.isEmpty) {
            fx.text(Faces.medium, 0f, ink, 0.82f * ao * Ease.seg(f.t, 160f, 520f))
            fx.block(c, tr)
        }
        val nxt = f.comp.b(2)
        if (!nxt.isEmpty) {
            fx.text(Faces.medium, 0f, ink, 0.34f * ao * Ease.seg(f.t, 500f, 800f))
            fx.block(c, nxt)
        }
        val tag = when (look) { GlassLook.LENS -> "LENS GLASS"; GlassLook.CLEAR -> "TRANSPARENT GLASS"; GlassLook.DOODLE -> "MAGENTA DOODLE"; GlassLook.SPIDER -> "SPIDER-VERSE" }
        val label = if (f.hasWordTiming && !f.beat.estimated) "$tag · WORD SYNC" else "$tag · ESTIMATED WORDS"
        TU.label(f, label, f.w * 0.11f, f.h * 0.135f, f.dp * 10f, acc, 0.80f * ao * Ease.seg(f.t, 0f, 300f))
    }
}

class LensGlassElrcTemplate : GlassElrcTemplate(
    "ELRC_LENS", "Lens Glass ELRC", "Word-timed glass capsules on a black aurora",
    0xFFBFD9FF.toInt(), 0xFF000000.toInt(), GlassLook.LENS, 0xFF000000.toInt()
)

class ClearGlassElrcTemplate : GlassElrcTemplate(
    "ELRC_CLEAR", "Transparent Glass ELRC", "See-through frosted panes that follow every word",
    0xFFFFFFFF.toInt(), 0xFF0C0F16.toInt(), GlassLook.CLEAR, 0xFF0C0F16.toInt()
)

class DoodleElrcTemplate : GlassElrcTemplate(
    "ELRC_DOODLE", "Magenta Doodle ELRC", "Pink highlighter words, doodle stars and hearts",
    0xFFFF4FB8.toInt(), 0xFFFFE3F6.toInt(), GlassLook.DOODLE, 0xFFFFE3F6.toInt()
)

class SpiderElrcTemplate : GlassElrcTemplate(
    "ELRC_SPIDER", "Spider-Verse ELRC", "Comic slabs, halftone and an RGB glitch on every word",
    0xFFFF2D3D.toInt(), 0xFF0B0A14.toInt(), GlassLook.SPIDER, 0xFF0B0A14.toInt()
)
