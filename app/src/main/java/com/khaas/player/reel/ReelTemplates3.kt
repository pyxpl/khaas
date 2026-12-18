package com.khaas.player.reel

import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

// ====================================================================================================== 11. KINDLE
/** An e-reader page: the lines before and after fade on the page, the current line gets highlighted like a selection. */
class KindleTemplate : ReelTemplate("KINDLE", "Kindle", "A page being read, with a highlighter", 0xFFF3EBD7.toInt(), 0xFF1B1A17.toInt()) {
    override val bgColor = 0xFF1B1A17.toInt()
    override fun bg(dark: Boolean): Int = if (dark) 0xFF1B1A17.toInt() else 0xFFF3EBD7.toInt()
    private val rc = RectF()
    private val ribbon = Path()
    private val handle = 0xFF3B82F6.toInt()

    private fun inkOf(dark: Boolean): Int = if (dark) 0xFFD9D3C4.toInt() else 0xFF2A241A.toInt()

    override fun compose(b: Beat, e: Env): Comp {
        val p = ReelLayout.paint(Faces.serif, 0f)
        val sp = ReelLayout.paint(Faces.serif, 0f)
        val l = e.w * (if (e.landscape) 0.14f else 0.09f); val r = e.w * (if (e.landscape) 0.86f else 0.91f)
        val mainBox = RectF(l, e.h * (if (e.landscape) 0.4f else 0.41f), r, e.h * (if (e.landscape) 0.6f else 0.59f))
        val main = ReelLayout.fit(p, b.tokens, mainBox, if (b.kind == Beat.Kind.WORD) e.m * 0.16f else e.m * 0.066f, Al.L, 0.5f, 1.3f)
        val blocks = ArrayList<Block>(7)
        blocks += main
        val gap = e.m * 0.035f
        val boxH = e.m * 0.11f
        val pageTop = e.h * 0.13f; val pageBottom = e.h * 0.87f
        var cursor = (if (main.isEmpty) mainBox.top else main.top) - gap
        for (k in 0 until 3) {
            val text = b.before.getOrNull(b.before.size - 1 - k)
            val top = max(pageTop, cursor - boxH)
            val blk = if (text == null) Block.EMPTY
            else ReelLayout.fit(sp, TU.toksOf(text), RectF(l, top, r, cursor), e.m * 0.04f, Al.L, 1f, 1.3f, balanced = false, split = false)
            blocks += blk
            if (!blk.isEmpty) cursor = blk.top - gap * 0.8f
        }
        cursor = (if (main.isEmpty) mainBox.bottom else main.bottom) + gap
        for (k in 0 until 3) {
            val text = b.after.getOrNull(k)
            val bottom = min(pageBottom, cursor + boxH)
            val blk = if (text == null) Block.EMPTY
            else ReelLayout.fit(sp, TU.toksOf(text), RectF(l, cursor, r, bottom), e.m * 0.04f, Al.L, 0f, 1.3f, balanced = false, split = false)
            blocks += blk
            if (!blk.isEmpty) cursor = blk.bottom + gap * 0.8f
        }
        return Comp(blocks.toTypedArray(), FloatArray(0), b.seed, arrayOf("Line " + (b.index + 1) + " of " + b.total))
    }

    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val dp = f.dp
        val ink = inkOf(f.dark)
        fx.fill(c, bg(f.dark))
        fx.vignette(c, f.w, f.h, if (f.dark) 0.5f else 0.14f)
        val l = f.w * 0.09f; val r = f.w * 0.91f
        // header
        TU2.labelFit(f, f.title, f.w / 2f, f.h * 0.07f, 12f * dp, ink, 0.6f, Faces.serif, 0.02f, Paint.Align.CENTER, f.w * 0.6f)
        fx.line(c, l, f.h * 0.09f, r, f.h * 0.09f, dp * 0.8f, ink, 0.18f)
        // bookmark ribbon
        val rx = r - 16f * dp; val rw = 14f * dp; val rh = f.h * 0.06f
        ribbon.reset(); ribbon.moveTo(rx, 0f); ribbon.lineTo(rx + rw, 0f); ribbon.lineTo(rx + rw, rh); ribbon.lineTo(rx + rw / 2f, rh - rw * 0.55f); ribbon.lineTo(rx, rh); ribbon.close()
        fx.p.shader = null; fx.p.style = Paint.Style.FILL; fx.p.color = Col.withAlpha(f.env.deep, 0.9f)
        c.drawPath(ribbon, fx.p)
        // footer: progress
        val fy = f.h * 0.935f
        fx.line(c, l, fy, r, fy, dp, ink, 0.15f)
        fx.line(c, l, fy, l + (r - l) * f.songProgress, fy, dp * 1.6f, ink, 0.6f)
        TU.label(f, f.leftText, r, fy + 18f * dp, 10.5f * dp, ink, 0.5f, Faces.serif, 0.02f, Paint.Align.RIGHT)
    }

    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val dp = f.dp; val comp = f.comp
        val main = comp.b(0)
        val ink = inkOf(f.dark)
        val ao = 1f - Ease.inCubic(f.out)
        val l = f.w * 0.09f
        TU.label(f, comp.s(0), l, f.h * 0.935f + 18f * dp, 10.5f * dp, ink, 0.5f * ao, Faces.serif, 0.02f)

        // the page turns: everything slides up into place when a new line starts
        val gap = f.env.m * 0.035f
        val slide = (1f - Ease.outCubic(f.seg(0f, 520f))) * (main.height + gap)
        c.save(); c.translate(0f, slide)
        val dimA = floatArrayOf(0.5f, 0.32f, 0.2f)
        val fade = Ease.outQuad(f.seg(0f, 480f))
        for (k in 0 until 3) {
            val bf = comp.b(1 + k); val af = comp.b(4 + k)
            if (!bf.isEmpty) { fx.text(Faces.serif, 0f, ink, dimA[k] * fade * ao); fx.block(c, bf) }
            if (!af.isEmpty) { fx.text(Faces.serif, 0f, ink, dimA[k] * 1.08f * fade * ao); fx.block(c, af) }
        }

        // highlighter: sweeps line by line (or word by word when real ELRC timing exists)
        val yellow = 0xFFFFD54A.toInt()
        val hAlpha = (if (f.dark) 0.3f else 0.72f) * ao
        val sweep = Ease.inOutCubic(f.seg(160f, 160f + min(900f, 320f * main.lines)))
        var lastRect = -1
        if (f.hasWordTiming) {
            for (i in main.words.indices) {
                if (f.wordAge(i) < 0f) continue
                val w = main.words[i]
                fx.rect(c, w.x - 2f * dp, w.top + w.size * 0.12f, w.x + w.w + 2f * dp, w.bottom - w.size * 0.02f, yellow, hAlpha)
            }
        } else {
            for (li in 0 until main.lines) {
                val frac = Ease.clamp01(sweep * main.lines - li)
                if (frac <= 0f) continue
                main.lineRect(li, rc)
                fx.rect(c, rc.left - 3f * dp, rc.top + main.size * 0.12f, rc.left - 3f * dp + (rc.width() + 6f * dp) * frac, rc.bottom - main.size * 0.02f, yellow, hAlpha)
                lastRect = li
            }
        }
        val n = main.words.size
        fx.text(Faces.serif, 0f, ink, 1f)
        for (i in main.words.indices) {
            val w = main.words[i]
            val p = Ease.outQuad(f.stag(i, n, 45f, 420f))
            if (p <= 0.003f) continue
            fx.textColor(ink, p * ao)
            fx.word(c, w, 0f, (1f - p) * w.size * 0.12f)
        }
        // selection handles, once the highlight is complete
        if (!f.hasWordTiming && sweep > 0.98f && lastRect >= 0 && main.lines > 0) {
            val ha = Ease.outQuad(f.seg(900f, 1200f)) * ao
            main.lineRect(0, rc)
            val x1 = rc.left - 3f * dp; val y1 = rc.top + main.size * 0.12f
            fx.line(c, x1, y1, x1, rc.bottom, 1.6f * dp, handle, ha)
            fx.dot(c, x1, y1 - 3f * dp, 4f * dp, handle, ha)
            main.lineRect(main.lines - 1, rc)
            val x2 = rc.right + 3f * dp
            fx.line(c, x2, rc.top + main.size * 0.12f, x2, rc.bottom + 0f, 1.6f * dp, handle, ha)
            fx.dot(c, x2, rc.bottom + 3f * dp, 4f * dp, handle, ha)
        }
        c.restore()
    }
}

// ====================================================================================================== 12. SCRAMBLE
/** Every letter spins through random glyphs and locks into place, left to right, like a decoder. */
class ScrambleTemplate : ReelTemplate("SCRAMBLE", "Scramble", "Letters decode into the lyric", 0xFF5CFFA8.toInt(), 0xFF040806.toInt()) {
    override val bgColor = 0xFF040806.toInt()
    private val ink = 0xFFE9FFF3.toInt()
    private val set = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789#@%&*+=?<>/"
    private val pct = Array(101) { "$it%" }

    override fun compose(b: Beat, e: Env): Comp {
        val p = ReelLayout.paint(Faces.mono, 0f)
        val box = if (e.landscape) e.box(0.07f, 0.26f, 0.93f, 0.74f) else e.box(0.07f, 0.3f, 0.93f, 0.7f)
        val main = ReelLayout.fit(p, TU.toks(b, true), box, if (b.kind == Beat.Kind.WORD) e.m * 0.2f else e.m * 0.1f, Al.L, 0.5f, 1.15f, true, !b.complex)
        val nxt = TU.small(ReelLayout.paint(Faces.mono, 0f), b.nextText, e.box(0.07f, 0.865f, 0.93f, 0.91f), e.m * 0.026f, Al.L, true)
        var total = 0
        for (w in main.words) total += w.n
        return Comp(arrayOf(main, nxt), floatArrayOf(total.toFloat()), b.seed, arrayOf("DECODE " + TU.counter(b)))
    }

    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val dp = f.dp; val acc = f.env.bright
        fx.fill(c, bgColor)
        // faint falling glyph columns
        fx.text(Faces.mono, 0f, acc, 1f)
        fx.tp.textSize = 11f * dp
        val tick = floor(f.clock * 6f).toInt()
        for (col in 0 until 9) {
            val x = f.w * (col + 0.5f) / 9f
            val speed = 0.03f + 0.05f * Rng.f(31, col)
            for (k in 0 until 6) {
                val y = Rng.frac(Rng.f(32, col) + f.clock * speed - k * 0.035f) * f.h
                val idx = Math.floorMod(tick + col * 7 + k * 3, set.length)
                fx.textColor(acc, 0.1f * (1f - k / 6f))
                c.drawText(set, idx, idx + 1, x, y, fx.tp)
            }
        }
        fx.scanlines(c, f.w, f.h, 0.35f, dp, f.clock * 6f)
        fx.vignette(c, f.w, f.h, 0.6f)
    }

    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val dp = f.dp; val comp = f.comp
        val main = comp.b(0); val nxt = comp.b(1)
        val acc = f.env.bright
        val total = max(1, comp.p(0).toInt())
        val step = min(46f, 620f / total)
        val tNom = f.t * f.speed
        val flick = floor(f.t / 50f).toInt()
        val seed = comp.seed
        val complex = f.beat.complex
        var g = 0
        var lastX = main.left; var lastY = main.bottom; var lastS = main.size
        var locked = 0
        for (wi in main.words.indices) {
            val w = main.words[wi]
            val base = TU.hot(f, wi, -1, acc, ink)
            for (i in 0 until w.n) {
                val lockAt = 90f + g * step
                val gi = g
                g++
                if (complex) {
                    val a = Ease.outQuad(Ease.seg(tNom, gi * step * 0.6f, gi * step * 0.6f + 380f)) * (1f - Ease.inCubic(f.out))
                    if (a > 0.003f) { fx.text(Faces.mono, 0f, base, a); fx.cluster(c, w, i) }
                    continue
                }
                val rescramble = f.out > 0f && Rng.f(seed, gi + 500) < f.out * 1.3f
                if (tNom >= lockAt && !rescramble) {
                    locked++
                    lastX = w.x + w.cuts[i + 1]; lastY = w.y; lastS = w.size
                    val flash = 1f - Ease.seg(tNom - lockAt, 0f, 220f)
                    fx.text(Faces.mono, 0f, Col.mix(base, TU.WHITE, flash * 0.8f), 1f)
                    fx.cluster(c, w, i)
                } else {
                    val idx = (Rng.hash(seed + gi * 31 + flick * 97) ushr 1) % set.length
                    fx.text(Faces.mono, 0f, acc, if (rescramble) 0.55f * (1f - f.out) else 0.5f)
                    fx.tp.textSize = w.size
                    c.drawText(set, idx, idx + 1, w.clusterX(i), w.y, fx.tp)
                }
            }
        }
        // blinking block cursor after the last locked letter
        if (!complex && f.out < 0.2f && (floor(f.clock * 2.5f).toInt() % 2 == 0)) {
            fx.rect(c, lastX + lastS * 0.06f, lastY - lastS * 0.72f, lastX + lastS * 0.5f, lastY + lastS * 0.04f, acc, 0.85f)
        }
        val ao = 1f - Ease.inCubic(f.out)
        val pc = min(100, locked * 100 / total)
        TU.label(f, comp.s(0), f.w * 0.07f, f.h * 0.085f, 11f * dp, acc, 0.9f * ao)
        TU.label(f, pct[if (complex) min(100, (Ease.seg(tNom, 0f, total * step * 0.6f + 380f) * 100f).toInt()) else pc], f.w * 0.93f, f.h * 0.085f, 11f * dp, ink, 0.55f * ao, Faces.mono, 0.1f, Paint.Align.RIGHT)
        val na = f.seg(500f, 900f) * ao
        if (!nxt.isEmpty && na > 0.01f) {
            TU.label(f, ">", nxt.left - 16f * dp, nxt.bottom - 2f * dp, 12f * dp, acc, na)
            fx.text(Faces.mono, 0f, ink, 0.5f * na); fx.block(c, nxt)
        }
    }
}

// ====================================================================================================== 13. NEWSPAPER
/** A front page: masthead, a giant headline typeset line by line, a press photo of the cover and the song's own lines as columns. */
class NewspaperTemplate : ReelTemplate("NEWSPAPER", "Newspaper", "Front page, headline, columns, press photo", 0xFFE8E0CC.toInt(), 0xFF1A1712.toInt()) {
    override val bgColor = 0xFFE8E0CC.toInt()
    private val ink = 0xFF1A1712.toInt()
    private val red = 0xFFB3261E.toInt()
    private val rc = RectF()

    override fun compose(b: Beat, e: Env): Comp {
        val land = e.landscape
        val hb = if (land) e.box(0.05f, 0.2f, 0.62f, 0.6f) else e.box(0.06f, 0.18f, 0.94f, 0.45f)
        val hp = ReelLayout.paint(Faces.serifBlack, if (b.complex) 0f else -0.02f)
        val head = ReelLayout.stack(hp, TU.toks(b, true), hb, floatArrayOf(1f, 0.84f, 0.96f, 0.7f), intArrayOf(Al.L), 4, if (b.kind == Beat.Kind.WORD) e.m * 0.3f else e.m * 0.15f, 0.96f, 0f)
        val gap = e.m * 0.015f
        val subTop = (if (head.isEmpty) hb.top else head.bottom) + gap
        val subText = b.tr ?: b.nextText
        val sub = TU.small(ReelLayout.paint(Faces.serifItalic, 0f), subText, RectF(hb.left, subTop, hb.right, subTop + e.m * 0.085f), e.m * 0.032f, Al.L)

        val photo = if (land) e.box(0.66f, 0.2f, 0.95f, 0.5f) else e.box(0.06f, 0.52f, 0.38f, 0.72f)
        val cA = if (land) e.box(0.05f, 0.66f, 0.62f, 0.92f) else e.box(0.42f, 0.54f, 0.94f, 0.72f)
        val cB1 = if (land) e.box(0.66f, 0.56f, 0.95f, 0.72f) else e.box(0.06f, 0.79f, 0.48f, 0.93f)
        val cB2 = if (land) e.box(0.66f, 0.76f, 0.95f, 0.92f) else e.box(0.52f, 0.79f, 0.94f, 0.93f)
        val cp = ReelLayout.paint(Faces.serif, 0f)
        val cs = e.m * 0.03f
        fun col(lines: List<String>, box: RectF): Block =
            if (lines.isEmpty()) Block.EMPTY else ReelLayout.fit(cp, TU.toksOf(TU2.join(lines)), box, cs, Al.L, 0f, 1.25f, balanced = false, split = false)
        val a = col(b.before, cA)
        val b1 = col(b.after.take(1), cB1)
        val b2 = col(b.after.drop(1), cB2)
        return Comp(arrayOf(head, sub, a, b1, b2), floatArrayOf(photo.left, photo.top, photo.right, photo.bottom), b.seed,
            arrayOf("№ " + TU.pad2(b.index + 1), if (b.tr != null) "" else "NEXT ›"))
    }

    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val dp = f.dp
        fx.fill(c, bgColor)
        val l = f.w * 0.06f; val r = f.w * 0.94f
        // masthead, fitted to the page width
        fx.text(Faces.serifBlack, 0f, ink, 1f)
        fx.tp.textSize = 100f
        val mast = "THE KHAAS TIMES"
        val w100 = fx.tp.measureText(mast)
        val ms = min((r - l) / w100 * 100f, f.h * 0.07f)
        fx.tp.textSize = ms
        fx.tp.textAlign = Paint.Align.CENTER
        c.drawText(mast, f.w / 2f, f.h * 0.088f, fx.tp)
        fx.tp.textAlign = Paint.Align.LEFT
        fx.line(c, l, f.h * 0.098f, r, f.h * 0.098f, 2.5f * dp, ink, 0.95f)
        fx.line(c, l, f.h * 0.104f, r, f.h * 0.104f, dp * 0.8f, ink, 0.95f)
        TU2.labelFit(f, f.artistUp, l, f.h * 0.126f, 9.5f * dp, ink, 0.75f, Faces.medium, 0.16f, Paint.Align.LEFT, (r - l) * 0.55f)
        TU2.labelFit(f, f.timeText + " EDITION", r, f.h * 0.126f, 9.5f * dp, ink, 0.75f, Faces.medium, 0.16f, Paint.Align.RIGHT, (r - l) * 0.35f)
        fx.line(c, l, f.h * 0.138f, r, f.h * 0.138f, dp * 0.8f, ink, 0.6f)
        fx.line(c, l, f.h * 0.955f, r, f.h * 0.955f, dp * 0.8f, ink, 0.6f)
        TU2.labelFit(f, "SET IN TYPE LIVE ON YOUR PHONE", f.w / 2f, f.h * 0.977f, 8.5f * dp, ink, 0.5f, Faces.medium, 0.2f, Paint.Align.CENTER, r - l)
        fx.halftone(c, f.w, f.h, 0.05f, dp)
        fx.grain(c, f.w, f.h, 0.08f, f.frameNo / 6)
        fx.vignette(c, f.w, f.h, 0.2f)
    }

    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val dp = f.dp; val comp = f.comp
        val head = comp.b(0); val sub = comp.b(1)
        val ao = 1f - Ease.inCubic(f.out)
        val acc = red
        val n = head.words.size

        // kicker + rule over the headline
        val kp = Ease.outExpo(f.seg(0f, 500f))
        val hl = f.w * 0.06f
        val hr = if (f.env.landscape) f.w * 0.62f else f.w * 0.94f
        TU.label(f, comp.s(0), hl, f.h * 0.168f, 10.5f * dp, acc, ao, Faces.medium, 0.2f)
        fx.line(c, hl, f.h * 0.174f, hl + (hr - hl) * kp, f.h * 0.174f, 1.6f * dp, ink, ao)

        // headline: each word is stamped onto the page
        fx.text(Faces.serifBlack, if (f.beat.complex) 0f else -0.02f, ink, 1f)
        for (i in 0 until n) {
            val w = head.words[i]
            val p = Ease.outCubic(f.stag(i, n, 90f, 420f))
            if (p <= 0.003f) continue
            val hot = f.hasWordTiming && f.activeWord() == i
            fx.textColor(if (hot) acc else ink, p * ao)
            val sc = Ease.lerp(1.12f, 1f, p)
            fx.wordXf(f.c, w, sc, sc, 0f, 0f, 0f)
        }
        // sub-headline
        val sa = f.seg(380f, 760f) * ao
        if (!sub.isEmpty && sa > 0.01f) {
            val pre = comp.s(1)
            if (pre.isNotEmpty()) TU.label(f, pre, sub.left, sub.top - 3f * dp, 8.5f * dp, acc, sa, Faces.medium, 0.18f)
            fx.text(Faces.serifItalic, 0f, ink, 0.85f * sa); fx.block(c, sub)
        }

        // press photo
        val pl = comp.p(0); val pt = comp.p(1); val pr = comp.p(2); val pb = comp.p(3)
        val photoP = Ease.outCubic(f.seg(160f, 760f))
        fx.wipe(c, pl, pt, pr, pb, 2, photoP) {
            if (f.art != null) {
                fx.photo(c, f.art, pl, pt, pr, pb, ao)
                c.save(); c.clipRect(pl, pt, pr, pb); fx.halftone(c, f.w, f.h, 0.35f * ao, dp); c.restore()
            } else fx.rect(c, pl, pt, pr, pb, ink, 0.85f * ao)
        }
        if (photoP > 0.99f) {
            fx.line(c, pl, pt, pr, pt, dp, ink, ao); fx.line(c, pl, pb, pr, pb, dp, ink, ao)
            fx.line(c, pl, pt, pl, pb, dp, ink, ao); fx.line(c, pr, pt, pr, pb, dp, ink, ao)
            TU2.labelFit(f, if (f.album.isNotBlank()) f.album else f.title, pl, pb + 12f * dp, 8.5f * dp, ink, 0.7f * ao, Faces.serifItalic, 0f, Paint.Align.LEFT, pr - pl)
        }

        // columns
        val ca = Ease.outQuad(f.seg(420f, 900f)) * ao
        val cA = comp.b(2); val cB1 = comp.b(3); val cB2 = comp.b(4)
        if (!cA.isEmpty) {
            TU.label(f, "PREVIOUSLY", cA.left, cA.top - 5f * dp, 8.5f * dp, acc, ca, Faces.medium, 0.2f)
            fx.text(Faces.serif, 0f, ink, 0.85f * ca); fx.block(c, cA)
        }
        if (!cB1.isEmpty) {
            TU.label(f, "COMING UP", cB1.left, cB1.top - 5f * dp, 8.5f * dp, acc, ca, Faces.medium, 0.2f)
            fx.text(Faces.serif, 0f, ink, 0.85f * ca); fx.block(c, cB1)
        }
        if (!cB2.isEmpty) { fx.text(Faces.serif, 0f, ink, 0.85f * ca); fx.block(c, cB2) }

        // ink stamp on a repeated line (a chorus coming back)
        if (f.beat.chorus) {
            val sp = f.seg(380f, 640f)
            if (sp > 0f) {
                val sc = Ease.lerp(2.2f, 1f, Ease.outBack(sp))
                c.save()
                c.translate(pr - 46f * dp, pt + 30f * dp); c.rotate(-12f); c.scale(sc, sc)
                fx.text(Faces.condensed, 0.12f, acc, min(1f, sp * 2f) * 0.9f * ao)
                fx.tp.textSize = 15f * dp
                val tw = fx.tp.measureText("ENCORE")
                fx.tp.textAlign = Paint.Align.CENTER
                c.drawText("ENCORE", 0f, 5f * dp, fx.tp)
                fx.tp.textAlign = Paint.Align.LEFT
                val hw = tw / 2f + 8f * dp; val hh = 13f * dp
                fx.line(c, -hw, -hh, hw, -hh, 2f * dp, acc, 0.9f * sp * ao); fx.line(c, -hw, hh, hw, hh, 2f * dp, acc, 0.9f * sp * ao)
                fx.line(c, -hw, -hh, -hw, hh, 2f * dp, acc, 0.9f * sp * ao); fx.line(c, hw, -hh, hw, hh, 2f * dp, acc, 0.9f * sp * ao)
                c.restore()
            }
        }
    }
}
