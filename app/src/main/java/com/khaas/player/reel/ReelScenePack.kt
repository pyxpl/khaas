package com.khaas.player.reel

import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/*
 * Three themes built for word-timed (ELRC) lyrics. Real word timing is used when the line has it; otherwise the words are
 * spread over the line exactly like the other kinetic themes, so they work with every synced lyric.
 */

private const val NIGHT = 0xFF060913.toInt()

// ═════════════════════════════════════════════════════════════════════════════
//  WORD CONSTELLATION: every word is a star, joined into a constellation as it is sung
// ═════════════════════════════════════════════════════════════════════════════

class ConstellationTemplate : ReelTemplate(
    "CONSTEL", "Word Constellation", "Words as stars, joined as they are sung",
    0xFFB9C8FF.toInt(), 0xFF070B1A.toInt()
) {
    override val bgColor = NIGHT
    override val badge = "ELRC"

    override fun compose(b: Beat, e: Env): Comp {
        val toks = TU.toks(b, true)
        val p = ReelLayout.paint(Faces.black, if (b.complex) 0f else -0.02f)
        val box = if (e.landscape) e.box(0.12f, 0.16f, 0.88f, 0.74f) else e.box(0.10f, 0.20f, 0.90f, 0.68f)
        // line pitch 1.34: the room between two rows is where the constellation lines run
        val main = ReelLayout.stack(p, toks, box, floatArrayOf(1f, 0.86f, 0.94f, 0.8f), intArrayOf(Al.C), 4, e.m * 0.19f, 1.34f, 0.5f, !b.complex)
        val tr = TU.small(ReelLayout.paint(Faces.medium, 0f), b.tr, e.box(0.08f, 0.76f, 0.92f, 0.84f), e.m * 0.036f, Al.C)
        val nxt = TU.small(ReelLayout.paint(Faces.medium, 0f), b.nextText, e.box(0.08f, 0.88f, 0.92f, 0.94f), e.m * 0.028f, Al.C)
        return Comp(arrayOf(main, tr, nxt), KX.starts(toks), b.seed)
    }

    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val e = f.env
        fx.noShadow()
        fx.vGradient(c, f.w, f.h, 0xFF03050C.toInt(), 0xFF0C1230.toInt())
        // nebula
        fx.glow(c, f.w * 0.18f, f.h * 0.22f, e.m * 0.9f, e.bright, 0.10f, add = true)
        fx.glow(c, f.w * 0.88f, f.h * 0.62f, e.m * 0.8f, e.cool, 0.09f, add = true)
        fx.glow(c, f.w * 0.40f, f.h * 0.98f, e.m * 0.9f, e.alt, 0.07f, add = true)
        skyStars(f)
        shootingStar(f)
        fx.vignette(c, f.w, f.h, 0.45f)
    }

    /** Three layers of fixed stars that twinkle and drift very slowly. Uses the frame's scratch array, allocates nothing. */
    private fun skyStars(f: Frame) {
        val fx = f.fx; val c = f.c
        val sc = f.scratch
        for (g in 0..2) {
            val n = if (g == 0) 18 else if (g == 1) 14 else 8
            val drift = f.clock * (0.002f + 0.0016f * g)
            for (k in 0 until n) {
                val x = (Rng.f(11 + g, k * 2) + drift) % 1f
                sc[k * 2] = x * f.w
                sc[k * 2 + 1] = Rng.f(11 + g, k * 2 + 1) * f.h
            }
            val tw = 0.55f + 0.45f * sin(f.clock * (1.1f + g * 0.7f) + g * 2f)
            fx.points(c, sc, n, f.dp * (0.9f + g * 0.8f), if (g == 2) f.env.bright else 0xFFDCE6FF.toInt(), (0.32f + 0.2f * g) * tw, add = true)
        }
    }

    private fun shootingStar(f: Frame) {
        val period = 8.5f
        val ph = (f.clock % period) / 0.7f
        if (ph >= 1f) return
        val k = (f.clock / period).toInt()
        val x0 = f.w * (0.15f + 0.7f * Rng.f(k, 5)); val y0 = f.h * (0.05f + 0.25f * Rng.f(k, 6))
        val len = f.env.m * 0.32f
        val dx = len * 0.8f; val dy = len * 0.45f
        val hx = x0 + dx * ph; val hy = y0 + dy * ph
        val fade = sin(ph * PI.toFloat())
        f.fx.line(f.c, hx - dx * 0.35f, hy - dy * 0.35f, hx, hy, f.dp * 1.4f, 0xFFFFFFFF.toInt(), 0.7f * fade)
        f.fx.dot(f.c, hx, hy, f.dp * 1.6f, 0xFFFFFFFF.toInt(), fade)
    }

    // node anchors: a bead sits in the gap before and after every word; at a row break it sits just above / below the row
    private fun lx(w: Array<PlacedWord>, i: Int, gap: Float) = w[i].x - gap
    private fun ly(w: Array<PlacedWord>, i: Int) = if (i == 0 || w[i - 1].line == w[i].line) w[i].cy else w[i].top
    private fun rx(w: Array<PlacedWord>, i: Int, gap: Float) = w[i].x + w[i].w + gap
    private fun ry(w: Array<PlacedWord>, i: Int) = if (i == w.lastIndex || w[i + 1].line == w[i].line) w[i].cy else w[i].bottom
    private fun bob(f: Frame, i: Int) = if (f.calm) 0f else sin(f.clock * 1.3f + i * 1.9f) * f.dp * 2.2f

    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val e = f.env
        val main = f.comp.b(0)
        val w = main.words
        val n = w.size
        val ao = KX.ao(f)
        val sp = if (f.beat.complex) 0f else -0.02f
        val gap = e.m * 0.014f
        val line = f.dp * 1.25f
        val bright = e.bright
        val rise = (1f - Ease.outCubic(f.seg(0f, 360f))) * f.h * 0.035f

        c.save()
        c.translate(0f, rise)

        // 1. the lines of the constellation, drawn just before each word arrives
        for (i in 0 until n - 1) {
            val prog = Ease.clamp01((KX.age(f, i + 1) + 240f) / 280f)
            if (prog <= 0f) continue
            val x1 = rx(w, i, gap); val y1 = ry(w, i) + bob(f, i)
            val x2 = lx(w, i + 1, gap); val y2 = ly(w, i + 1) + bob(f, i + 1)
            val ex = x1 + (x2 - x1) * prog; val ey = y1 + (y2 - y1) * prog
            fx.line(c, x1, y1, ex, ey, line * 4f, bright, 0.10f * ao)      // soft halo
            fx.line(c, x1, y1, ex, ey, line, 0xFFE8EEFF.toInt(), 0.78f * ao)
        }

        // 2. the words
        fx.noShadow()
        for (i in 0 until n) {
            val age = KX.age(f, i)
            val hit = if (age < 0f) 0f else Ease.hit(age, 650f)
            val a = if (age < 0f) 0.30f else 0.30f + 0.70f * Ease.clamp01(age / 200f)
            fx.text(Faces.black, sp, Col.mix(KX.WHITE, bright, hit * 0.85f), a * ao)
            val s = 1f + 0.10f * hit
            fx.wordXf(c, w[i], s, s, 0f, 0f, bob(f, i) - hit * f.dp * 2f)
        }

        // 3. the stars (beads) on top, flaring when their word lands
        for (i in 0 until n) {
            val age = KX.age(f, i)
            val litL = if (i == 0) age >= -140f else KX.age(f, i) >= -240f
            val hit = if (age < 0f) 0f else Ease.hit(age, 650f)
            if (litL) bead(f, lx(w, i, gap), ly(w, i) + bob(f, i), hit, ao)
            val nextAge = if (i + 1 < n) KX.age(f, i + 1) else age
            val litR = if (i + 1 < n) nextAge >= -240f else age >= 0f
            if (litR) bead(f, rx(w, i, gap), ry(w, i) + bob(f, i), if (i + 1 < n) 0f else hit, ao)
        }
        c.restore()

        fx.noShadow()
        val tr = f.comp.b(1)
        if (!tr.isEmpty) { fx.text(Faces.medium, 0f, KX.WHITE, 0.82f * ao * Ease.seg(f.t, 160f, 520f)); fx.block(c, tr) }
        val nxt = f.comp.b(2)
        if (!nxt.isEmpty) { fx.text(Faces.medium, 0f, KX.WHITE, 0.30f * ao * Ease.seg(f.t, 500f, 800f)); fx.block(c, nxt) }
        TU.label(f, TU.counter(f.beat), f.w * 0.07f, f.h * 0.115f, f.dp * 10f, 0xFFB9C8FF.toInt(), 0.6f * ao)
    }

    /** A star: soft glow, bright core and, right after its word lands, a four-point sparkle. */
    private fun bead(f: Frame, x: Float, y: Float, hit: Float, ao: Float) {
        val fx = f.fx; val c = f.c
        val r = f.dp * 2.1f
        fx.glow(c, x, y, r * (5f + 5f * hit), f.env.bright, (0.28f + 0.5f * hit) * ao, add = true)
        fx.dot(c, x, y, r, 0xFFFFFFFF.toInt(), ao)
        if (hit > 0.03f) {
            val l = r * (3f + 7f * hit)
            fx.line(c, x - l, y, x + l, y, f.dp * 1.1f, 0xFFFFFFFF.toInt(), 0.9f * hit * ao)
            fx.line(c, x, y - l, x, y + l, f.dp * 1.1f, 0xFFFFFFFF.toInt(), 0.9f * hit * ao)
        }
    }
}

// ═════════════════════════════════════════════════════════════════════════════
//  BORDER CARD: the lyric runs around the border of a card, the card flips and tilts like an Instagram edit
// ═════════════════════════════════════════════════════════════════════════════

class BorderCardTemplate : ReelTemplate(
    "BORDER", "Border Card", "Every letter runs round a tilting card",
    0xFFFFC857.toInt(), 0xFF14101C.toInt()
) {
    override val bgColor = 0xFF0E0B16.toInt()
    override val badge = "ELRC"

    /** What compose prepares so the frame loop only does arithmetic. */
    private class Border(
        val units: Array<String>, val dist: FloatArray, val wordOf: IntArray,
        val cx: Float, val cy: Float, val hw: Float, val hh: Float, val r: Float, val total: Float, val size: Float
    )

    override fun compose(b: Beat, e: Env): Comp {
        val toks = TU.toks(b, true)
        val cw = if (e.landscape) e.m * 0.9f else e.w * 0.74f
        val ch = if (e.landscape) e.m * 0.78f else min(e.h * 0.5f, cw * 1.3f)
        val cx = e.w / 2f
        val cy = if (e.landscape) e.h * 0.5f else e.h * 0.45f
        val corner = cw * 0.1f
        val size = e.m * 0.036f
        val pad = size * 0.95f
        val hw = cw / 2f - pad; val hh = ch / 2f - pad; val r = max(corner - pad, size * 0.4f)
        val total = Geom.perimeterLength(hw, hh, r)

        // 1. the letters (or whole words for scripts that must not be split) and where each one sits on the border
        val face = ReelLayout.paint(Faces.mono, 0.1f)
        face.textSize = size
        val unitText = ArrayList<String>(); val unitWord = ArrayList<Int>()
        val one = ArrayList<String>(); val oneWord = ArrayList<Int>()
        for ((wi, t) in toks.withIndex()) {
            if (b.complex) { one += t.text; oneWord += wi }
            else {
                var i = 0
                while (i < t.text.length) { val cp = t.text.codePointAt(i); one += String(Character.toChars(cp)); oneWord += wi; i += Character.charCount(cp) }
            }
            one += " "; oneWord += -1
        }
        one += "•"; oneWord += -2; one += " "; oneWord += -1
        val adv1 = FloatArray(one.size) { face.measureText(one[it]).let { w -> if (one[it] == " ") size * 0.55f else w + size * 0.16f } }
        val sum1 = adv1.sum().coerceAtLeast(1f)
        val copies = max(1, Math.ceil((total / sum1).toDouble()).toInt())
        for (k in 0 until copies) { unitText += one; unitWord += oneWord }
        val adv = FloatArray(unitText.size) { adv1[it % one.size] }
        val raw = adv.sum()
        val stretch = total / raw                       // spread the letters so the loop closes exactly
        val dist = FloatArray(unitText.size)
        var acc = 0f
        for (i in unitText.indices) { dist[i] = (acc + adv[i] / 2f) * stretch; acc += adv[i] }
        val border = Border(unitText.toTypedArray(), dist, unitWord.toIntArray(), cx, cy, hw, hh, r, total, size)

        // 2. the sung word in the middle of the card, one block per word
        val inner = e.box(0f, 0f, 1f, 1f).also { it.set(cx - cw * 0.40f, cy - ch * 0.22f, cx + cw * 0.40f, cy + ch * 0.22f) }
        val p = ReelLayout.paint(Faces.black, if (b.complex) 0f else -0.02f)
        val blocks = ArrayList<Block>(toks.size + 2)
        for (t in toks) blocks += ReelLayout.stack(p, listOf(t), inner, floatArrayOf(1f), intArrayOf(Al.C), 1, e.m * 0.2f, 0.98f, 0.5f, false)
        val below = cy + ch / 2f
        blocks += TU.small(ReelLayout.paint(Faces.medium, 0f), b.tr, e.box(0.08f, 0f, 0.92f, 1f).also { it.set(e.w * 0.08f, below + e.h * 0.03f, e.w * 0.92f, below + e.h * 0.1f) }, e.m * 0.036f, Al.C)
        blocks += TU.small(ReelLayout.paint(Faces.medium, 0f), b.nextText, e.box(0.08f, 0f, 0.92f, 1f).also { it.set(e.w * 0.08f, below + e.h * 0.115f, e.w * 0.92f, below + e.h * 0.165f) }, e.m * 0.028f, Al.C)
        return Comp(blocks.toTypedArray(), KX.starts(toks), b.seed, emptyArray(), 8000 + border.units.size * 48).also { it.extra = border }
    }

    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val e = f.env
        fx.noShadow()
        fx.vGradient(c, f.w, f.h, 0xFF171126.toInt(), 0xFF0A0810.toInt())
        // a slow colour wash that follows the card's turn
        val sway = sin(f.clock * 0.5f)
        fx.glow(c, f.w * (0.5f + 0.25f * sway), f.h * 0.4f, e.m * 1.05f, e.bright, 0.14f, add = true)
        fx.glow(c, f.w * (0.5f - 0.3f * sway), f.h * 0.8f, e.m * 0.9f, e.cool, 0.10f, add = true)
        fx.vignette(c, f.w, f.h, 0.5f)
    }

    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val e = f.env
        val bd = f.comp.extra as? Border ?: return
        val comp = f.comp
        val n = comp.blocks.size - 2
        if (n <= 0) return
        val ao = KX.ao(f)
        val dir = if ((f.beat.index + f.beat.variant) % 2 == 0) 1f else -1f
        val bright = e.bright

        // card motion: flips in from the side with a bounce, sways while it rests, tips away on exit
        val tin = f.seg(0f, 620f)
        val flip = (1f - Ease.outBack(tin, 1.4f)) * 80f * dir                    // degrees of turn about the vertical axis
        val sx = abs(cos(Math.toRadians(flip.toDouble()).toFloat())).coerceAtLeast(0.04f)
        val sway = if (f.calm) 0f else sin(f.clock * 0.9f + f.beat.index) * 1.6f
        val rest = (if (f.beat.index % 2 == 0) -3.5f else 3.5f)
        val rot = rest + sway + (1f - Ease.outCubic(tin)) * 16f * dir + Ease.inCubic(f.out) * 22f * -dir
        val sc = (0.86f + 0.14f * Ease.outBack(tin, 1.2f)) * (1f - 0.1f * Ease.inCubic(f.out))
        val cw = bd.hw * 2f + bd.size * 1.9f; val ch = bd.hh * 2f + bd.size * 1.9f
        val rad = bd.r + bd.size * 0.95f

        // the cards behind it, like a stack of photos
        for (k in 2 downTo 1) {
            c.save()
            c.translate(bd.cx, bd.cy)
            c.rotate(rot + dir * k * 7.5f)
            c.scale(sc * (1f - 0.035f * k), sc * (1f - 0.035f * k))
            fx.rrect(c, -cw / 2f, -ch / 2f, cw / 2f, ch / 2f, rad, if (k == 1) e.alt else e.cool, 0.10f * ao)
            fx.path.reset(); fx.path.addRoundRect(-cw / 2f, -ch / 2f, cw / 2f, ch / 2f, rad, rad, Path.Direction.CW)
            fx.strokePath(c, if (k == 1) e.alt else e.cool, 0.35f * ao, f.dp * 1.1f)
            c.restore()
        }

        c.save()
        c.translate(bd.cx, bd.cy)
        c.rotate(rot)
        c.scale(sx * sc, sc)
        // card face
        fx.rrect(c, -cw / 2f, -ch / 2f, cw / 2f, ch / 2f, rad, 0xFF1B1530.toInt(), 0.92f * ao)
        fx.rrect(c, -cw / 2f, -ch / 2f, cw / 2f, ch / 2f, rad, bright, 0.07f * ao)
        fx.glow(c, 0f, 0f, ch * 0.5f, bright, 0.10f * ao, add = true)
        fx.path.reset(); fx.path.addRoundRect(-cw / 2f, -ch / 2f, cw / 2f, ch / 2f, rad, rad, Path.Direction.CW)
        fx.strokePath(c, bright, 0.95f * ao, f.dp * 1.8f)

        // the border text: every letter of the line, running round the card; sung words light up
        val act = KX.active(f, n)
        val spin = f.clock * e.m * 0.05f * dir + (1f - Ease.outCubic(tin)) * bd.total * 0.35f * dir
        val tp = fx.textPaint
        tp.textAlign = Paint.Align.CENTER
        val pos = f.scratch
        for (i in bd.units.indices) {
            val u = bd.units[i]
            if (u == " ") continue
            val wi = bd.wordOf[i]
            Geom.perimeter(bd.hw, bd.hh, bd.r, bd.dist[i] + spin, pos)
            val lit = wi in 0..act
            val age = if (wi >= 0) KX.age(f, wi) else -1f
            val hit = if (wi >= 0 && age >= 0f) Ease.hit(age, 600f) else 0f
            val col = when {
                wi == -2 -> bright
                lit -> Col.mix(0xFFFFFFFF.toInt(), bright, hit)
                else -> 0xFFFFFFFF.toInt()
            }
            fx.text(Faces.mono, 0.0f, col, (if (wi == -2) 0.7f else if (lit) 0.98f else 0.32f) * ao)
            tp.textSize = bd.size * (1f + 0.25f * hit)
            c.save()
            c.translate(pos[0], pos[1])
            c.rotate(pos[2])
            c.drawText(u, 0f, bd.size * 0.34f, tp)
            c.restore()
        }
        tp.textAlign = Paint.Align.LEFT

        // the sung word, big in the middle (it pops when it starts), the one before it floats away
        val show = if (act < 0) 0 else act
        val blk = comp.b(show)
        val age = if (act < 0) 0f else KX.age(f, act)
        val pop = 1f + 0.28f * (1f - Ease.outBack(Ease.clamp01(age / 260f), 1.6f)).coerceAtLeast(-0.1f)
        c.translate(-bd.cx, -bd.cy)
        if (act >= 1) {
            val prev = comp.b(act - 1)
            val fade = 1f - Ease.clamp01(age / 260f)
            if (fade > 0.02f) {
                fx.text(Faces.black, 0f, 0xFFFFFFFF.toInt(), 0.35f * fade * ao)
                fx.block(c, prev, 0f, -fade * bd.size * 2.2f)
            }
        }
        c.save()
        c.translate(blk.cx, blk.cy); c.scale(pop, pop); c.translate(-blk.cx, -blk.cy)
        fx.text(Faces.black, if (f.beat.complex) 0f else -0.02f, 0xFFFFFFFF.toInt(), (if (act < 0) 0.35f else 1f) * ao)
        fx.block(c, blk)
        c.restore()
        c.restore()

        fx.noShadow()
        val tr = comp.b(n); val nxt = comp.b(n + 1)
        if (!tr.isEmpty) { fx.text(Faces.medium, 0f, KX.WHITE, 0.85f * ao * Ease.seg(f.t, 200f, 560f)); fx.block(c, tr) }
        if (!nxt.isEmpty) { fx.text(Faces.medium, 0f, KX.WHITE, 0.30f * ao * Ease.seg(f.t, 500f, 800f)); fx.block(c, nxt) }
        TU.label(f, TU.counter(f.beat), f.w * 0.07f, f.h * 0.085f, f.dp * 10f, bright, 0.75f * ao)
    }
}

// ═════════════════════════════════════════════════════════════════════════════
//  BEHIND THE PEAKS: the lyric sits in the scenery, with mountains, a bridge, a skyline or trees in front of it
// ═════════════════════════════════════════════════════════════════════════════

class ScenicTemplate : ReelTemplate(
    "SCENIC", "Behind the Peaks", "Lyrics hide behind mountains, bridges and skylines",
    0xFFFF9A5C.toInt(), 0xFF1A1030.toInt()
) {
    override val bgColor = 0xFF140E24.toInt()
    override val badge = "SCENE"

    private enum class Kind(val label: String) { MOUNTAIN("MOUNTAINS"), LAKE("LAKE"), BRIDGE("BRIDGE"), FOREST("FOREST"), CITY("CITY") }

    /** Everything about one scene. Built once per (line, screen) on the render thread, then only drawn. */
    private class Scene(
        val kind: Kind, val key: Long, val sizeKey: Long,
        val far: Path, val mid: Path, val near: Path,
        val farShader: Shader, val midShader: Shader, val nearShader: Shader,
        val sunX: Float, val sunY: Float,
        val waterY: Float,                       // < 0 when there is no water
        val waterShader: Shader?,
        val lights: FloatArray, val lightCount: Int,   // windows / deck lights / stars (x, y pairs)
        val struct: Path?,                       // bridge cables and hangers (stroked)
        val hangers: FloatArray, val hangerCount: Int
    )

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var scene: Scene? = null

    override fun compose(b: Beat, e: Env): Comp {
        val toks = TU.toks(b, true)
        val p = ReelLayout.paint(Faces.black, if (b.complex) 0f else -0.025f)
        val box = if (e.landscape) e.box(0.1f, 0.14f, 0.9f, 0.62f) else e.box(0.09f, 0.17f, 0.91f, 0.60f)
        val main = ReelLayout.stack(p, toks, box, floatArrayOf(1f, 0.84f, 0.95f, 0.8f), intArrayOf(Al.C), 4, e.m * 0.2f, 0.98f, 0.5f, !b.complex)
        val tr = TU.small(ReelLayout.paint(Faces.medium, 0f), b.tr, e.box(0.08f, 0.07f, 0.92f, 0.13f), e.m * 0.034f, Al.C)
        return Comp(arrayOf(main, tr), KX.starts(toks), b.seed)
    }

    private fun kindOf(f: Frame): Kind = Kind.values()[Math.floorMod(f.beat.index + f.beat.variant * 3 + (f.beat.seed ushr 9) % 2, Kind.values().size)]

    /** The scene for this frame: reuses the last one, builds a new one when the line, the size or the colour changed. */
    private fun sceneFor(f: Frame): Scene {
        val cur = scene
        val sizeKey = (f.w.toLong() * 7919L + f.h.toLong()) and 0xFFFFFFL
        if (!f.active && cur != null && cur.sizeKey == sizeKey) return cur
        val kind = if (f.active) kindOf(f) else cur?.kind ?: Kind.MOUNTAIN
        val seed = if (f.active) f.beat.seed else cur?.let { (it.key and 0xFFFFFFFFL).toInt() } ?: 1
        val key = (sizeKey shl 40) or ((kind.ordinal.toLong() and 0xFFL) shl 32) or (seed.toLong() and 0xFFFFFFFFL)
        if (cur != null && cur.key == key) return cur
        return build(kind, seed, key, sizeKey, f).also { scene = it }
    }

    private fun ridgePath(heights: FloatArray, w: Float, base: Float, amp: Float, closeTo: Float): Path {
        val path = Path()
        val x0 = -w * 0.08f; val span = w * 1.16f
        path.moveTo(x0, closeTo)
        for (i in heights.indices) path.lineTo(x0 + span * i / (heights.size - 1f), base - amp * heights[i])
        path.lineTo(x0 + span, closeTo)
        path.close()
        return path
    }

    private fun build(kind: Kind, seed: Int, key: Long, sizeKey: Long, f: Frame): Scene {
        val w = f.w; val h = f.h; val e = f.env
        val horizon = h * 0.64f
        val far: Path; val mid: Path; val near: Path
        var waterY = -1f
        val lights = FloatArray(160); var lc = 0
        var struct: Path? = null
        val hangers = FloatArray(120); var hc = 0
        val n = 64

        when (kind) {
            Kind.MOUNTAIN -> {
                far = ridgePath(Geom.ridge(seed, n, 1f), w, h * 0.60f, h * 0.17f, h)
                mid = ridgePath(Geom.ridge(seed + 1, n, 1f), w, h * 0.68f, h * 0.17f, h)
                near = ridgePath(Geom.ridge(seed + 2, n, 1.2f, 1.9f), w, h * 0.80f, h * 0.27f, h)
            }
            Kind.LAKE -> {
                waterY = h * 0.70f
                far = ridgePath(Geom.ridge(seed, n, 1f), w, h * 0.60f, h * 0.15f, h)
                mid = ridgePath(Geom.ridge(seed + 1, n, 0.9f), w, h * 0.67f, h * 0.12f, waterY)
                near = ridgePath(Geom.ridge(seed + 2, n, 1.2f, 1.9f), w, waterY + h * 0.012f, h * 0.2f, waterY + h * 0.012f)
            }
            Kind.BRIDGE -> {
                waterY = h * 0.73f
                far = ridgePath(Geom.ridge(seed, n, 1f), w, h * 0.66f, h * 0.07f, waterY)
                mid = ridgePath(Geom.ridge(seed + 1, n, 1f), w, h * 0.70f, h * 0.05f, waterY)
                // piers + deck + towers form the "near" shape, so they hide the text exactly like a mountain would
                near = Path().also { p ->
                    val deckY = h * 0.70f; val deckH = h * 0.014f
                    p.addRect(-w * 0.1f, deckY, w * 1.1f, deckY + deckH, Path.Direction.CW)
                    for (tx in floatArrayOf(w * 0.27f, w * 0.73f)) {
                        val tw = w * 0.026f
                        p.addRect(tx - tw, h * 0.33f, tx + tw, waterY + h * 0.03f, Path.Direction.CW)
                        p.addRect(tx - tw * 2.4f, h * 0.43f, tx + tw * 2.4f, h * 0.43f + h * 0.01f, Path.Direction.CW)   // cross beams
                        p.addRect(tx - tw * 2.2f, h * 0.55f, tx + tw * 2.2f, h * 0.55f + h * 0.01f, Path.Direction.CW)
                    }
                }
                struct = Path().also { p ->
                    val deckY = h * 0.70f
                    val left = w * 0.27f; val right = w * 0.73f; val topY = h * 0.335f
                    // outer spans come down to the deck, the main span sags between the towers
                    p.moveTo(-w * 0.05f, deckY); p.quadTo(w * 0.12f, h * 0.50f, left, topY)
                    p.quadTo(w * 0.5f, h * 0.66f, right, topY)
                    p.quadTo(w * 0.88f, h * 0.50f, w * 1.05f, deckY)
                    // vertical hangers every ~3% of the width, ending on the deck
                    var x = w * 0.03f
                    while (x < w * 0.98f && hc < 56) {
                        val t = (x - left) / (right - left)
                        val cableY = when {
                            x < left -> { val u = (x + w * 0.05f) / (left + w * 0.05f); quad(deckY, h * 0.50f, topY, u) }
                            x > right -> { val u = (x - right) / (w * 1.05f - right); quad(topY, h * 0.50f, deckY, u) }
                            else -> quad(topY, h * 0.66f, topY, t)
                        }
                        hangers[hc * 2] = x; hangers[hc * 2 + 1] = cableY; hc++
                        x += w * 0.03f
                    }
                }
            }
            Kind.FOREST -> {
                far = pines(seed, w, h, h * 0.62f, h * 0.10f, 22, false)
                mid = pines(seed + 1, w, h, h * 0.70f, h * 0.14f, 17, false)
                near = pines(seed + 2, w, h, h * 0.84f, h * 0.30f, 11, true)
            }
            Kind.CITY -> {
                far = Path(); mid = Path()
                skyline(seed, w, h, h * 0.70f, h * 0.20f, 30).let { far.addPath(it) }
                skyline(seed + 1, w, h, h * 0.76f, h * 0.26f, 20).let { mid.addPath(it) }
                near = skyline(seed + 2, w, h, h * 0.86f, h * 0.40f, 13)
                // lit windows across the nearest buildings
                for (k in 0 until 78) {
                    if (lc >= 78) break
                    lights[lc * 2] = Rng.f(seed + 5, k * 2) * w
                    lights[lc * 2 + 1] = h * (0.52f + 0.32f * Rng.f(seed + 5, k * 2 + 1))
                    lc++
                }
            }
        }
        if (kind != Kind.CITY) {
            // stars for the sky of the night scenes, sparkles on the water elsewhere
            for (k in 0 until 40) { lights[lc * 2] = Rng.f(seed + 9, k * 2) * w; lights[lc * 2 + 1] = Rng.f(seed + 9, k * 2 + 1) * h * 0.42f; lc++ }
        }

        // colours: a dusk sky from the song colour; farther layers are lighter and hazier
        val horizonCol = Col.mix(e.bright, 0xFFFFE2B8.toInt(), 0.35f)
        val farCol = Col.mix(e.alt, 0xFF2A2347.toInt(), 0.60f)
        val midCol = Col.mix(e.deep, 0xFF191330.toInt(), 0.62f)
        val nearCol = Col.mix(e.deep, 0xFF07060E.toInt(), 0.88f)
        val farSh = LinearGradient(0f, h * 0.38f, 0f, h * 0.78f, intArrayOf(Col.mix(farCol, horizonCol, 0.45f), farCol), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        val midSh = LinearGradient(0f, h * 0.45f, 0f, h * 0.85f, intArrayOf(Col.mix(midCol, horizonCol, 0.22f), midCol), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        val nearSh = LinearGradient(0f, h * 0.5f, 0f, h, intArrayOf(Col.mix(nearCol, e.bright, 0.08f), nearCol), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        val sunX = w * (0.28f + 0.44f * Rng.f(seed, 40)); val sunY = h * (0.44f + 0.06f * Rng.f(seed, 41))
        val waterSh: Shader? = if (waterY > 0f) LinearGradient(0f, waterY, 0f, h, Col.mix(e.bright, 0xFF0B0A1A.toInt(), 0.62f), 0xFF05040C.toInt(), Shader.TileMode.CLAMP) else null
        return Scene(kind, key, sizeKey, far, mid, near, farSh, midSh, nearSh, sunX, sunY, waterY, waterSh, lights, lc, struct, hangers, hc)
    }

    private fun quad(p0: Float, p1: Float, p2: Float, t: Float): Float { val u = 1f - t; return u * u * p0 + 2f * u * t * p1 + t * t * p2 }

    private fun pines(seed: Int, w: Float, h: Float, base: Float, maxH: Float, count: Int, tall: Boolean): Path {
        val p = Path()
        p.moveTo(-w * 0.1f, h); p.lineTo(-w * 0.1f, base)
        for (i in 0 until count) {
            val cx = w * (-0.04f + 1.08f * (i + Rng.f(seed, i * 3) * 0.7f) / count)
            val th = maxH * (0.45f + 0.55f * Rng.f(seed, i * 3 + 1))
            val tw = th * (0.22f + 0.07f * Rng.f(seed, i * 3 + 2))
            var y = base
            // three stacked tiers per tree, each narrower
            for (tier in 0 until 3) {
                val tierH = th * (if (tier == 0) 0.46f else 0.36f)
                val tierW = tw * (1f - tier * 0.28f)
                p.lineTo(cx - tierW, y); p.lineTo(cx - tierW * 0.45f, y); p.lineTo(cx, y - tierH * 1.15f)
                p.lineTo(cx + tierW * 0.45f, y); p.lineTo(cx + tierW, y)
                y -= tierH * 0.62f
            }
            p.lineTo(cx + tw, base)
        }
        p.lineTo(w * 1.1f, base); p.lineTo(w * 1.1f, h); p.close()
        return p
    }

    private fun skyline(seed: Int, w: Float, h: Float, base: Float, maxH: Float, count: Int): Path {
        val p = Path()
        p.moveTo(-w * 0.05f, h); p.lineTo(-w * 0.05f, base)
        var x = -w * 0.05f
        val step = w * 1.1f / count
        for (i in 0 until count) {
            val bh = maxH * (0.25f + 0.75f * Rng.f(seed, i * 2)) * (if (Rng.f(seed, i * 2 + 1) < 0.18f) 1.0f else 0.78f)
            val bw = step * (0.85f + 0.5f * Rng.f(seed, i * 2 + 1))
            p.lineTo(x, base - bh); p.lineTo(x + bw, base - bh); p.lineTo(x + bw, base)
            x += bw
        }
        p.lineTo(x, base); p.lineTo(w * 1.1f, base); p.lineTo(w * 1.1f, h); p.close()
        return p
    }

    private fun drift(f: Frame, depth: Float): Float = if (f.calm) 0f else sin(f.clock * 0.16f) * f.w * 0.010f * depth

    private fun layer(c: android.graphics.Canvas, path: Path, shader: Shader, dx: Float, dy: Float) {
        paint.shader = shader; paint.style = Paint.Style.FILL; paint.color = 0xFFFFFFFF.toInt()
        c.save(); c.translate(dx, dy); c.drawPath(path, paint); c.restore()
    }

    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val e = f.env
        val sc = sceneFor(f)
        fx.noShadow()
        val horizonCol = Col.mix(e.bright, 0xFFFFE2B8.toInt(), 0.35f)
        val top = Col.mix(e.deep, 0xFF0A0818.toInt(), 0.7f)
        fx.vGradient(c, f.w, f.h, top, Col.mix(top, horizonCol, 0.78f))
        // sun / moon, half hidden by the far range
        fx.glow(c, sc.sunX, sc.sunY, e.m * 0.75f, horizonCol, 0.55f, add = true)
        fx.dot(c, sc.sunX, sc.sunY, e.m * 0.07f, 0xFFFFF3DC.toInt(), 0.95f)
        // stars (all scenes except the city, which has its own lights)
        if (sc.kind != Kind.CITY) {
            val tw = 0.5f + 0.5f * sin(f.clock * 1.4f)
            fx.points(f.c, sc.lights, sc.lightCount, f.dp * 1.3f, 0xFFFFFFFF.toInt(), 0.35f + 0.25f * tw, add = true)
        }
        birds(f)
        layer(c, sc.far, sc.farShader, drift(f, 0.4f), 0f)
        layer(c, sc.mid, sc.midShader, drift(f, 0.7f), 0f)
        // haze between the ranges
        fx.glow(c, f.w * 0.5f, f.h * 0.64f, f.w * 0.9f, horizonCol, 0.10f, add = true)
    }

    private fun birds(f: Frame) {
        val fx = f.fx; val c = f.c
        for (k in 0 until 4) {
            val x = ((f.clock * (0.018f + 0.004f * k) + k * 0.27f) % 1.2f - 0.1f) * f.w
            val y = f.h * (0.27f + 0.05f * k) + sin(f.clock * 1.1f + k) * f.dp * 6f
            val flap = 0.6f + 0.4f * sin(f.clock * 7f + k * 2f)
            val s = f.dp * (6f + k)
            fx.line(c, x - s, y - s * 0.45f * flap, x, y, f.dp * 1.2f, 0xFF140E1E.toInt(), 0.7f)
            fx.line(c, x, y, x + s, y - s * 0.45f * flap, f.dp * 1.2f, 0xFF140E1E.toInt(), 0.7f)
        }
    }

    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val e = f.env
        val sc = sceneFor(f)
        val main = f.comp.b(0)
        val n = main.words.size
        val ao = KX.ao(f)
        val sp = if (f.beat.complex) 0f else -0.025f
        val rise = (1f - Ease.outCubic(f.seg(0f, 520f))) * f.h * 0.05f

        // 1. the lyric, between the far layers and the front ones. Sung words are bright, the rest still glow softly.
        c.save()
        c.translate(0f, rise * 0.4f)
        fx.noShadow()
        drawWords(f, main, n, sp, ao, 1f, 0f)
        c.restore()

        // 2. lake: the same words, upside down in the water, rippled
        if (sc.waterY > 0f) {
            val mirror = sc.waterY * 2f
            c.save()
            c.clipRect(0f, sc.waterY, f.w, f.h)
            for (k in 0..1) {
                c.save()
                c.translate((k * 2 - 1) * f.dp * 1.6f * sin(f.clock * 2.1f), mirror + rise * 0.4f)
                c.scale(1f, -0.92f)
                drawWords(f, main, n, sp, ao, 0.13f, 0f)
                c.restore()
            }
            c.restore()
        }
        if (sc.waterY > 0f) water(f, sc, ao)

        // 3. the front: mountains / bridge / trees / buildings. They rise a little when a new line starts.
        val nearDy = (1f - Ease.outCubic(f.seg(0f, 640f))) * f.h * 0.07f
        drawNear(f, sc, nearDy)
        fx.noShadow()
        val tr = f.comp.b(1)
        if (!tr.isEmpty) { fx.text(Faces.medium, 0f, KX.WHITE, 0.85f * ao * Ease.seg(f.t, 200f, 560f)); fx.block(c, tr) }
        TU.label(f, sc.kind.label, f.w * 0.07f, f.h * 0.94f, f.dp * 10f, 0xFFFFFFFF.toInt(), 0.5f * ao)
    }

    private fun drawWords(f: Frame, main: Block, n: Int, sp: Float, ao: Float, scale: Float, dy: Float) {
        val fx = f.fx; val c = f.c
        for (i in 0 until n) {
            val age = KX.age(f, i)
            val a = if (age < 0f) 0.55f else 0.55f + 0.45f * Ease.clamp01(age / 220f)
            val col = if (age >= 0f) Col.mix(0xFFFFE9C8.toInt(), 0xFFFFFFFF.toInt(), Ease.clamp01(age / 500f)) else 0xFFFFFFFF.toInt()
            fx.text(Faces.black, sp, col, a * ao * scale)
            fx.word(c, main.words[i], 0f, dy)
        }
    }

    private fun water(f: Frame, sc: Scene, ao: Float) {
        val fx = f.fx; val c = f.c
        val ws = sc.waterShader
        if (ws != null) {
            paint.shader = ws; paint.style = Paint.Style.FILL; paint.color = Col.withAlpha(0xFFFFFFFF.toInt(), 0.82f * ao)
            c.drawRect(0f, sc.waterY, f.w, f.h, paint)
            paint.shader = null
        }
        // sun path on the water and ripples
        fx.glow(c, sc.sunX, sc.waterY + (f.h - sc.waterY) * 0.18f, f.env.m * 0.38f, f.env.bright, 0.20f, add = true)
        for (k in 0 until 14) {
            val t = (k + 1) / 15f
            val y = sc.waterY + (f.h - sc.waterY) * t * t
            val x = f.w * Rng.f(77, k) + sin(f.clock * 0.7f + k * 1.7f) * f.w * 0.04f
            val len = f.w * (0.10f + 0.22f * t)
            fx.line(c, x - len / 2f, y, x + len / 2f, y, f.dp * (0.8f + t), 0xFFFFFFFF.toInt(), (0.05f + 0.11f * t) * ao)
        }
    }

    private fun drawNear(f: Frame, sc: Scene, dy: Float) {
        val fx = f.fx; val c = f.c
        layer(c, sc.near, sc.nearShader, drift(f, 1f), dy)
        if (sc.kind == Kind.BRIDGE) {
            val p = sc.struct
            if (p != null) {
                paint.shader = null; paint.style = Paint.Style.STROKE; paint.strokeWidth = f.dp * 1.7f
                paint.color = 0xFF07060E.toInt(); paint.strokeCap = Paint.Cap.ROUND
                c.save(); c.translate(0f, dy); c.drawPath(p, paint)
                paint.strokeWidth = f.dp * 0.9f
                val deckY = f.h * 0.70f
                for (i in 0 until sc.hangerCount) c.drawLine(sc.hangers[i * 2], sc.hangers[i * 2 + 1], sc.hangers[i * 2], deckY, paint)
                c.restore()
                paint.style = Paint.Style.FILL; paint.strokeCap = Paint.Cap.BUTT
            }
            // warm lights along the deck
            val warm = 0xFFFFD79A.toInt()
            for (k in 0 until 24) fx.dot(c, f.w * (k + 0.5f) / 24f, f.h * 0.7f + dy, f.dp * 1.2f, warm, 0.8f)
        }
        if (sc.kind == Kind.CITY) {
            val tw = 0.5f + 0.5f * sin(f.clock * 2f)
            fx.points(c, sc.lights, sc.lightCount, f.dp * 2.2f, 0xFFFFD79A.toInt(), (0.45f + 0.3f * tw) * (1f - dy / f.h * 6f).coerceIn(0f, 1f), add = false)
        }
        // low mist over the foot of the front layer
        fx.glow(c, f.w * 0.5f, f.h * 0.92f, f.w * 0.8f, f.env.bright, 0.10f, add = true)
    }

    override fun idle(f: Frame) {
        // between lines the scenery stays, with its front layer in place
        val sc = sceneFor(f)
        drawNear(f, sc, 0f)
        if (sc.waterY > 0f) water(f, sc, 1f)
    }
}
