package com.khaas.player.reel

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Instagram / CapCut / Alight Motion inspired lyric-edit templates.
 * Stateless, zero per-frame allocations, complex-script safe, with instrumental idle states.
 */
private object IgArt {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val src = Rect()
    private val dst = RectF()
    private val clip = Path()

    fun drawCover(
        c: Canvas, bmp: Bitmap?, l: Float, t: Float, r: Float, b: Float,
        radius: Float, alpha: Float = 1f
    ) {
        if (bmp == null || bmp.isRecycled || r <= l || b <= t || alpha <= 0.003f) return
        val target = (r - l) / (b - t)
        val bw = bmp.width.toFloat()
        val bh = bmp.height.toFloat()
        if (bw / bh > target) {
            val cw = bh * target
            val sx = (bw - cw) / 2f
            src.set(sx.toInt(), 0, (sx + cw).toInt(), bh.toInt())
        } else {
            val ch = bw / target
            val sy = (bh - ch) / 2f
            src.set(0, sy.toInt(), bw.toInt(), (sy + ch).toInt())
        }
        dst.set(l, t, r, b)
        paint.alpha = (Ease.clamp01(alpha) * 255f).toInt()
        if (radius > 0f) {
            clip.reset()
            clip.addRoundRect(dst, radius, radius, Path.Direction.CW)
            val save = c.save()
            try {
                c.clipPath(clip)
                c.drawBitmap(bmp, src, dst, paint)
            } finally {
                c.restoreToCount(save)
            }
        } else {
            c.drawBitmap(bmp, src, dst, paint)
        }
    }
}

// ====================================================================================================== 1. ALBUM CARD
/** Floating full-colour album card, ambient song glow, slim progress bar and IG-story / Apple-style lyric focus. */
class AlbumCardTemplate : ReelTemplate(
    "ALBUMCARD", "Album Card", "Floating cover card and clean IG-story lyrics",
    0xFF5A8BFF.toInt(), 0xFF0E121C.toInt()
) {
    override val bgColor = 0xFF0A0D14.toInt()
    override val usesLevel = true
    override val badge = "IG EDIT"
    private val ink = 0xFFF7F8FC.toInt()
    private val cardRc = RectF()

    override fun compose(b: Beat, e: Env): Comp {
        val land = e.landscape
        val sp = if (b.complex) 0f else -0.01f
        val mainBox = if (land) e.box(0.46f, 0.24f, 0.93f, 0.72f) else e.box(0.09f, 0.55f, 0.91f, 0.80f)
        val main = ReelLayout.fit(
            ReelLayout.paint(Faces.black, sp), b.tokens, mainBox,
            if (b.kind == Beat.Kind.WORD) e.m * 0.20f else e.m * 0.092f,
            if (land) Al.L else Al.C, 0.5f, 1.14f, balanced = true, split = !b.complex
        )
        val prev = TU.small(
            ReelLayout.paint(Faces.medium, 0f), b.before.lastOrNull(),
            if (land) e.box(0.46f, 0.14f, 0.93f, 0.21f) else e.box(0.12f, 0.47f, 0.88f, 0.53f),
            e.m * 0.03f, if (land) Al.L else Al.C
        )
        val next = TU.small(
            ReelLayout.paint(Faces.medium, 0f), b.nextText,
            if (land) e.box(0.46f, 0.75f, 0.93f, 0.83f) else e.box(0.12f, 0.82f, 0.88f, 0.89f),
            e.m * 0.03f, if (land) Al.L else Al.C
        )
        return Comp(arrayOf(main, prev, next), FloatArray(0), b.seed)
    }

    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val e = f.env; val dp = f.dp
        fx.noShadow()
        fx.vGradient(c, f.w, f.h, Col.mix(e.deep, 0xFF141826.toInt(), 0.55f), 0xFF06070B.toInt())
        val lv = f.level
        val glowR = e.m * (0.78f + 0.18f * lv)
        fx.glow(c, f.w * 0.30f, f.h * 0.26f, glowR, e.bright, if (f.lite) 0.13f else 0.24f + 0.14f * lv, add = true)
        if (!f.lite) fx.glow(c, f.w * 0.78f, f.h * 0.68f, e.m * 0.65f, e.alt, 0.16f, add = true)
        fx.vignette(c, f.w, f.h, 0.55f)

        val land = e.landscape
        val side = if (land) min(f.w * 0.30f, f.h * 0.44f) else min(f.w * 0.52f, f.h * 0.25f)
        val cx = if (land) f.w * 0.24f else f.w * 0.5f
        val cy = if (land) f.h * 0.42f else f.h * 0.245f
        val breathe = if (f.calm) 1f else 1f + 0.025f * lv + 0.008f * sin(f.clock * 1.4f)
        val half = side * 0.5f * breathe
        cardRc.set(cx - half, cy - half, cx + half, cy + half)

        fx.rrect(c, cardRc.left, cardRc.top + 8f * dp, cardRc.right, cardRc.bottom + 10f * dp, 20f * dp, TU.BLACK, 0.45f)
        if (f.art != null) IgArt.drawCover(c, f.art, cardRc.left, cardRc.top, cardRc.right, cardRc.bottom, 20f * dp, 1f)
        else fx.rrect(c, cardRc.left, cardRc.top, cardRc.right, cardRc.bottom, 20f * dp, e.deep, 0.9f)

        val infoY = cardRc.bottom + 24f * dp
        val maxInfoW = if (land) f.w * 0.36f else f.w * 0.80f
        TU2.labelFit(f, f.title, cx, infoY, 15f * dp, ink, 0.96f, Faces.black, 0f, Paint.Align.CENTER, maxInfoW)
        TU2.labelFit(f, f.artist, cx, infoY + 18f * dp, 12f * dp, ink, 0.62f, Faces.medium, 0f, Paint.Align.CENTER, maxInfoW)

        val barW = if (land) side * 1.05f else f.w * 0.64f
        val bx0 = cx - barW * 0.5f
        val by = infoY + 32f * dp
        fx.rrect(c, bx0, by, bx0 + barW, by + 3f * dp, 1.5f * dp, ink, 0.16f)
        fx.rrect(c, bx0, by, bx0 + max(3f * dp, barW * f.songProgress), by + 3f * dp, 1.5f * dp, e.bright, 0.92f)
        TU.label(f, f.timeText, bx0, by + 15f * dp, 9.5f * dp, ink, 0.5f, Faces.mono, 0.04f, Paint.Align.LEFT)
        TU.label(f, f.leftText, bx0 + barW, by + 15f * dp, 9.5f * dp, ink, 0.5f, Faces.mono, 0.04f, Paint.Align.RIGHT)
    }

    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val main = f.comp.b(0); val prev = f.comp.b(1); val next = f.comp.b(2)
        fx.noShadow()
        val ao = 1f - Ease.inCubic(f.out)
        val sp = if (f.beat.complex) 0f else -0.01f
        val acc = f.env.bright

        val enterSlide = (1f - Ease.outCubic(f.seg(0f, 380f))) * 14f * f.dp
        if (!prev.isEmpty) { fx.text(Faces.medium, 0f, ink, 0.25f * ao); fx.block(c, prev, 0f, enterSlide) }
        if (!next.isEmpty) { fx.text(Faces.medium, 0f, ink, 0.35f * f.seg(240f, 640f) * ao); fx.block(c, next, 0f, enterSlide) }

        val n = main.words.size
        for (i in 0 until n) {
            val w = main.words[i]
            val p = Ease.outCubic(f.stag(i, n, 45f, 340f))
            if (p <= 0.002f) continue
            val sung = !f.hasWordTiming || f.wordAge(i) >= 0f
            val hot = f.hasWordTiming && f.activeWord() == i
            val col = if (hot) acc else ink
            val alpha = (if (sung) 1f else 0.42f) * p * ao
            fx.text(Faces.black, sp, col, alpha)
            if (hot && !f.lite) fx.shadow(w.size * 0.24f, Col.withAlpha(acc, 0.65f))
            val sc = if (hot) 1.05f else 1f
            fx.wordXf(c, w, sc, sc, 0f, 0f, enterSlide + (1f - p) * w.size * 0.14f)
            if (hot && !f.lite) fx.noShadow()
        }
    }

    override fun idle(f: Frame) {
        val y = if (f.env.landscape) f.h * 0.50f else f.h * 0.68f
        val x = if (f.env.landscape) f.w * 0.69f else f.w * 0.50f
        for (i in -1..1) {
            val ph = if (f.calm) 0.5f else 0.5f + 0.5f * sin(f.clock * 3.2f - i * 0.9f)
            f.fx.dot(f.c, x + i * 14f * f.dp, y, (3f + ph * 2f) * f.dp, f.env.bright, 0.35f + 0.55f * ph)
        }
    }
}

// ====================================================================================================== 2. VELOCITY EDIT
/** CapCut / Alight Motion beat-hit velocity zoom, speed streaks, impact flash and RGB punch. */
class VelocityEditTemplate : ReelTemplate(
    "VELOCITY", "Velocity Edit", "Beat-synced zoom snaps, speed streaks and punchy cuts",
    0xFFFF4D6D.toInt(), 0xFF0A0A10.toInt()
) {
    override val bgColor = 0xFF07070C.toInt()
    override val usesLevel = true
    override val badge = "IG EDIT"
    private val ink = 0xFFFFFFFF.toInt()

    override fun compose(b: Beat, e: Env): Comp {
        val sp = if (b.complex) 0f else -0.025f
        val box = if (e.landscape) e.box(0.08f, 0.22f, 0.92f, 0.78f) else e.box(0.07f, 0.28f, 0.93f, 0.72f)
        val main = ReelLayout.fit(
            ReelLayout.paint(Faces.condensed, sp), TU.toks(b, true), box,
            if (b.kind == Beat.Kind.WORD) e.m * 0.34f else e.m * 0.16f, Al.C, 0.5f, 1.02f, true, !b.complex
        )
        val nxt = TU.small(ReelLayout.paint(Faces.mono, 0f), b.nextText, e.box(0.14f, 0.84f, 0.86f, 0.90f), e.m * 0.028f, Al.C, true)
        return Comp(arrayOf(main, nxt), FloatArray(0), b.seed, arrayOf(TU.counter(b)))
    }

    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val dp = f.dp; val acc = f.env.bright
        fx.noShadow()
        fx.fill(c, bgColor)
        val hit = if (f.active) Ease.hit(f.t, 260f) else 0f
        fx.glow(c, f.w * 0.5f, f.h * 0.5f, f.env.m * (0.6f + 0.35f * f.level + 0.2f * hit), acc, 0.16f + 0.18f * hit, add = true)
        if (!f.calm && !f.lite) {
            for (i in 0 until 10) {
                val y = f.h * Rng.f(19, i)
                val x = Rng.frac(Rng.f(23, i) + f.clock * (1.2f + 1.8f * f.level)) * f.w * 1.4f - f.w * 0.2f
                val len = f.w * (0.08f + 0.24f * hit)
                fx.line(c, x, y, x + len, y - len * 0.15f, 1.4f * dp, if (i % 2 == 0) acc else ink, 0.10f + 0.18f * hit)
            }
        }
        fx.vignette(c, f.w, f.h, 0.65f)
    }

    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val main = f.comp.b(0); val nxt = f.comp.b(1); val acc = f.env.bright
        fx.noShadow()
        val ao = 1f - Ease.inQuad(f.out)
        val sp = if (f.beat.complex) 0f else -0.025f
        val snap = Ease.outExpo(f.seg(0f, 210f))
        val zoom = if (f.calm) 1f else Ease.lerp(1.42f, 1f, snap) + 0.05f * f.level
        val tilt = if (f.calm) 0f else (1f - snap) * (if (f.beat.index % 2 == 0) -6f else 6f)
        val hit = Ease.hit(f.t, 190f)

        TU.label(f, f.titleUp, f.w * 0.08f, f.h * 0.10f, 10f * f.dp, ink, 0.55f * ao, Faces.mono, 0.12f)
        TU.label(f, f.comp.s(0), f.w * 0.92f, f.h * 0.10f, 10f * f.dp, acc, 0.85f * ao, Faces.mono, 0.10f, Paint.Align.RIGHT)

        c.save()
        fx.camera(c, f.w, f.h, zoom, 0f, 0f, tilt)
        fx.text(Faces.condensed, sp, ink, ao)
        if (hit > 0.18f && !f.calm && !f.lite) {
            fx.rgbSplit(c, hit * 5f * f.dp, 0f) { ch ->
                fx.textColor(ch, 0.45f * hit * ao)
                fx.block(c, main)
            }
        }
        val emph = main.emphasis()
        for (i in main.words.indices) {
            val w = main.words[i]
            val p = Ease.outBack(f.stag(i, main.words.size, 32f, 240f))
            if (p <= 0.002f) continue
            fx.textColor(TU.hot(f, i, emph, acc, ink), ao * Ease.clamp01(p))
            val ws = Ease.lerp(1.25f, 1f, p.coerceIn(0f, 1.1f))
            fx.wordXf(c, w, ws, ws, 0f, 0f, 0f)
        }
        c.restore()

        if (hit > 0.05f && !f.calm) fx.rect(c, 0f, 0f, f.w, f.h, ink, 0.18f * hit)
        val na = f.seg(450f, 850f) * ao
        if (!nxt.isEmpty && na > 0.01f) { fx.text(Faces.mono, 0f, ink, 0.45f * na); fx.block(c, nxt) }
    }

    override fun idle(f: Frame) {
        val sc = 1f + 0.15f * f.level
        f.fx.ring(f.c, f.w * 0.5f, f.h * 0.5f, f.env.m * 0.12f * sc, 2.5f * f.dp, f.env.bright, 0.45f)
    }
}

// ====================================================================================================== 3. NEON KARAOKE
/** Moody night-drive neon bloom with floor reflection and word-level glow. */
class NeonKaraokeTemplate : ReelTemplate(
    "NEON", "Neon Glow", "Night-drive neon bloom and glowing lyric highlights",
    0xFF00E5FF.toInt(), 0xFF060612.toInt()
) {
    override val bgColor = 0xFF060713.toInt()
    override val usesLevel = true
    override val badge = "IG EDIT"
    private val ink = 0xFFF2FAFF.toInt()

    override fun compose(b: Beat, e: Env): Comp {
        val sp = if (b.complex) 0f else -0.01f
        val box = if (e.landscape) e.box(0.10f, 0.24f, 0.90f, 0.66f) else e.box(0.08f, 0.30f, 0.92f, 0.62f)
        val main = ReelLayout.fit(
            ReelLayout.paint(Faces.black, sp), b.tokens, box,
            if (b.kind == Beat.Kind.WORD) e.m * 0.28f else e.m * 0.125f, Al.C, 0.5f, 1.08f, true, !b.complex
        )
        val nxt = TU.small(ReelLayout.paint(Faces.light, 0f), b.nextText, e.box(0.14f, 0.80f, 0.86f, 0.87f), e.m * 0.032f, Al.C)
        return Comp(arrayOf(main, nxt), FloatArray(0), b.seed)
    }

    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val e = f.env; val dp = f.dp
        fx.noShadow()
        fx.vGradient(c, f.w, f.h, 0xFF090B1A.toInt(), 0xFF03040A.toInt())
        val lv = if (f.calm) 0f else f.level
        fx.glow(c, f.w * 0.22f, f.h * 0.25f, e.m * (0.65f + 0.15f * lv), e.bright, if (f.lite) 0.11f else 0.20f, add = true)
        if (!f.lite) fx.glow(c, f.w * 0.78f, f.h * 0.62f, e.m * 0.65f, e.alt, 0.18f, add = true)
        // subtle horizon floor line
        val floorY = f.h * 0.66f
        fx.line(c, f.w * 0.08f, floorY, f.w * 0.92f, floorY, dp, e.bright, 0.22f)
        fx.vignette(c, f.w, f.h, 0.6f)
        TU2.labelFit(f, f.titleUp, f.w * 0.5f, f.h * 0.10f, 10.5f * dp, ink, 0.55f, Faces.mono, 0.14f, Paint.Align.CENTER, f.w * 0.78f)
        fx.line(c, f.w * 0.18f, f.h * 0.92f, f.w * (0.18f + 0.64f * f.songProgress), f.h * 0.92f, 2.2f * dp, e.bright, 0.85f)
    }

    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val main = f.comp.b(0); val nxt = f.comp.b(1)
        fx.noShadow()
        val acc = f.env.bright; val alt = f.env.alt
        val ao = 1f - Ease.inCubic(f.out)
        val sp = if (f.beat.complex) 0f else -0.01f
        val emph = main.emphasis()

        // Floor reflection under the lyric block
        if (!f.lite && !main.isEmpty) {
            val floorY = f.h * 0.66f
            c.save()
            c.clipRect(0f, floorY, f.w, floorY + main.height * 0.45f)
            c.translate(0f, floorY * 2f)
            c.scale(1f, -0.35f, f.w * 0.5f, floorY)
            fx.text(Faces.black, sp, acc, 0.16f * ao * f.tin)
            fx.block(c, main)
            c.restore()
        }

        for (i in main.words.indices) {
            val w = main.words[i]
            val p = if (f.calm) 1f else Ease.outCubic(f.stag(i, main.words.size, 55f, 380f))
            if (p <= 0.002f) continue
            val active = if (f.hasWordTiming) f.activeWord() == i else i == emph
            val col = if (active) acc else Col.mix(ink, alt, 0.15f)
            fx.text(Faces.black, sp, col, p * ao)
            if (active && !f.lite) fx.shadow(w.size * 0.30f, Col.withAlpha(acc, 0.9f))
            val sc = if (active && !f.calm) 1.04f + 0.03f * f.level else 1f
            fx.wordXf(c, w, sc, sc, 0f, 0f, (1f - p) * w.size * 0.2f)
            if (active && !f.lite) fx.noShadow()
        }
        val na = f.seg(480f, 880f) * ao
        if (!nxt.isEmpty && na > 0.01f) { fx.text(Faces.light, 0f, ink, 0.45f * na); fx.block(c, nxt) }
    }

    override fun idle(f: Frame) {
        val w = f.w * 0.28f
        val h = if (f.calm) 0f else f.level * 18f * f.dp
        f.fx.line(f.c, f.w * 0.5f - w, f.h * 0.5f, f.w * 0.5f + w, f.h * 0.5f, 2f * f.dp + h * 0.15f, f.env.bright, 0.6f)
    }
}

// ====================================================================================================== 4. SPINNING CD
/** Aesthetic rotating CD / vinyl disc with album-art label, fixed specular gleam and crisp bottom-half lyrics. */
class CdSpinTemplate : ReelTemplate(
    "CDSPIN", "Spinning CD", "Rotating album disc with gleaming grooves and crisp lyrics",
    0xFFFFD166.toInt(), 0xFF141118.toInt()
) {
    override val bgColor = 0xFF0C0A10.toInt()
    override val usesLevel = true
    override val badge = "IG EDIT"
    private val ink = 0xFFFBF7EE.toInt()

    override fun compose(b: Beat, e: Env): Comp {
        val land = e.landscape
        val sp = if (b.complex) 0f else -0.01f
        val box = if (land) e.box(0.46f, 0.22f, 0.93f, 0.78f) else e.box(0.08f, 0.56f, 0.92f, 0.84f)
        val main = ReelLayout.fit(
            ReelLayout.paint(Faces.serifBold, sp), b.tokens, box,
            if (b.kind == Beat.Kind.WORD) e.m * 0.22f else e.m * 0.095f,
            if (land) Al.L else Al.C, 0.5f, 1.16f, true, !b.complex
        )
        val nxt = TU.small(
            ReelLayout.paint(Faces.serifItalic, 0f), b.nextText,
            if (land) e.box(0.46f, 0.82f, 0.93f, 0.90f) else e.box(0.14f, 0.87f, 0.86f, 0.93f),
            e.m * 0.032f, if (land) Al.L else Al.C
        )
        return Comp(arrayOf(main, nxt), FloatArray(0), b.seed)
    }

    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val e = f.env; val dp = f.dp
        fx.noShadow()
        fx.vGradient(c, f.w, f.h, Col.mix(e.deep, 0xFF1A1422.toInt(), 0.62f), 0xFF09070D.toInt())
        val land = e.landscape
        val cx = if (land) f.w * 0.24f else f.w * 0.50f
        val cy = if (land) f.h * 0.45f else f.h * 0.275f
        val rad = if (land) min(f.w * 0.17f, f.h * 0.34f) else min(f.w * 0.31f, f.h * 0.185f)

        fx.glow(c, cx, cy, rad * (1.75f + 0.25f * f.level), e.bright, if (f.lite) 0.11f else 0.22f, add = true)

        // Disc body + grooves
        fx.dot(c, cx, cy, rad, 0xFF141418.toInt(), 1f)
        fx.ring(c, cx, cy, rad, 1.5f * dp, ink, 0.25f)
        if (!f.lite) {
            fx.ring(c, cx, cy, rad * 0.86f, dp * 0.8f, ink, 0.08f)
            fx.ring(c, cx, cy, rad * 0.72f, dp * 0.8f, ink, 0.08f)
            fx.ring(c, cx, cy, rad * 0.58f, dp * 0.8f, ink, 0.08f)
        }

        // Rotating centre label (album art clipped to a circle)
        val spinDeg = if (f.calm) 0f else f.clock * 36f
        val labelR = rad * 0.44f
        c.save()
        c.rotate(spinDeg, cx, cy)
        if (f.art != null) {
            IgArt.drawCover(c, f.art, cx - labelR, cy - labelR, cx + labelR, cy + labelR, labelR, 1f)
        } else {
            fx.dot(c, cx, cy, labelR, e.bright, 0.85f)
        }
        // Subtle marker notch so rotation stays readable even without artwork
        fx.line(c, cx, cy - rad * 0.52f, cx, cy - rad * 0.90f, 1.4f * dp, e.bright, 0.25f)
        c.restore()

        // Spindle hole + fixed specular arcs (light stays still while the disc spins)
        fx.dot(c, cx, cy, rad * 0.09f, bgColor, 1f)
        fx.ring(c, cx, cy, rad * 0.09f, dp, ink, 0.45f)
        fx.arc(c, cx, cy, rad * 0.80f, -135f, 44f, 3.5f * dp, ink, 0.12f)
        fx.arc(c, cx, cy, rad * 0.80f, 45f, 44f, 3.5f * dp, ink, 0.10f)

        // Progress arc around the outer disc edge
        fx.arc(c, cx, cy, rad + 9f * dp, -90f, 360f * f.songProgress, 2.2f * dp, e.bright, 0.85f)

        val metaY = cy + rad + 26f * dp
        val maxW = if (land) f.w * 0.36f else f.w * 0.82f
        TU2.labelFit(f, f.title, cx, metaY, 13.5f * dp, ink, 0.92f, Faces.serifBold, 0f, Paint.Align.CENTER, maxW)
        TU2.labelFit(f, f.artist, cx, metaY + 16f * dp, 11f * dp, ink, 0.60f, Faces.serifItalic, 0f, Paint.Align.CENTER, maxW)
        fx.vignette(c, f.w, f.h, 0.5f)
    }

    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val main = f.comp.b(0); val nxt = f.comp.b(1)
        fx.noShadow()
        val ao = 1f - Ease.inCubic(f.out)
        val sp = if (f.beat.complex) 0f else -0.01f
        val acc = f.env.bright
        val emph = main.emphasis()

        for (i in main.words.indices) {
            val w = main.words[i]
            val p = Ease.outCubic(f.stag(i, main.words.size, 65f, 420f))
            if (p <= 0.002f) continue
            fx.text(Faces.serifBold, sp, TU.hot(f, i, emph, acc, ink), p * ao)
            fx.wordXf(c, w, 1f, 1f, 0f, 0f, (1f - p) * w.size * 0.18f)
        }
        val na = f.seg(520f, 920f) * ao
        if (!nxt.isEmpty && na > 0.01f) { fx.text(Faces.serifItalic, 0f, ink, 0.45f * na); fx.block(c, nxt) }
    }

    override fun idle(f: Frame) {
        val y = if (f.env.landscape) f.h * 0.5f else f.h * 0.70f
        val x = if (f.env.landscape) f.w * 0.69f else f.w * 0.50f
        val pulse = if (f.calm) 0.65f else 0.55f + 0.25f * sin(f.clock * 2f)
        TU.label(f, "♪  ·  ♪", x, y, 14f * f.dp, f.env.bright, pulse, Faces.serifItalic, 0.1f, Paint.Align.CENTER)
    }
}

// ====================================================================================================== 5. GLASS REEL
/** Frosted liquid-glass lyric card over drifting dual-tone mesh glows, with a diagonal light sheen and IG player pill. */
class GlassReelTemplate : ReelTemplate(
    "GLASSREEL", "Glass Card", "Frosted glass lyric card over moving colour blooms",
    0xFF9BF6FF.toInt(), 0xFF141B2D.toInt()
) {
    override val bgColor = 0xFF0A0F1E.toInt()
    override val usesLevel = true
    override val badge = "IG EDIT"
    private val ink = 0xFFFFFFFF.toInt()

    override fun compose(b: Beat, e: Env): Comp {
        val sp = if (b.complex) 0f else -0.015f
        val box = if (e.landscape) e.box(0.14f, 0.28f, 0.86f, 0.68f) else e.box(0.12f, 0.34f, 0.88f, 0.64f)
        val main = ReelLayout.fit(
            ReelLayout.paint(Faces.black, sp), b.tokens, box,
            if (b.kind == Beat.Kind.WORD) e.m * 0.24f else e.m * 0.11f, Al.C, 0.5f, 1.12f, true, !b.complex
        )
        val nxt = TU.small(ReelLayout.paint(Faces.medium, 0f), b.nextText, e.box(0.16f, 0.72f, 0.84f, 0.78f), e.m * 0.028f, Al.C)
        return Comp(arrayOf(main, nxt), FloatArray(0), b.seed)
    }

    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val e = f.env; val dp = f.dp
        fx.noShadow()
        fx.vGradient(c, f.w, f.h, Col.mix(e.deep, 0xFF101935.toInt(), 0.5f), 0xFF060914.toInt())

        // Soft drifting background blobs
        val motionClock = if (f.calm) 0f else f.clock
        val x1 = f.w * (0.28f + 0.16f * sin(motionClock * 0.35f))
        val y1 = f.h * (0.26f + 0.10f * cos(motionClock * 0.28f))
        val x2 = f.w * (0.74f - 0.16f * cos(motionClock * 0.31f))
        val y2 = f.h * (0.72f - 0.10f * sin(motionClock * 0.26f))
        fx.glow(c, x1, y1, e.m * (0.75f + 0.15f * f.level), e.bright, if (f.lite) 0.20f else 0.42f, add = true)
        if (!f.lite) fx.glow(c, x2, y2, e.m * 0.75f, e.alt, 0.35f, add = true)

        // Central frosted glass card
        val l = if (e.landscape) f.w * 0.10f else f.w * 0.075f
        val r = f.w - l
        val t = if (e.landscape) f.h * 0.14f else f.h * 0.20f
        val b = if (e.landscape) f.h * 0.86f else f.h * 0.82f
        val rad = 26f * dp

        fx.rrect(c, l, t + 10f * dp, r, b + 12f * dp, rad, TU.BLACK, 0.32f)
        fx.rrect(c, l, t, r, b, rad, ink, if (f.dark) 0.11f else 0.16f)

        // Glass rim border
        fx.line(c, l + rad, t + dp, r - rad, t + dp, 1.2f * dp, ink, 0.38f)
        fx.line(c, l + rad, b - dp, r - rad, b - dp, 1f * dp, ink, 0.14f)

        // Top mini player header inside card
        val thumbSize = 36f * dp
        val tx = l + 18f * dp
        val ty = t + 18f * dp
        if (f.art != null) IgArt.drawCover(c, f.art, tx, ty, tx + thumbSize, ty + thumbSize, 9f * dp, 1f)
        else fx.rrect(c, tx, ty, tx + thumbSize, ty + thumbSize, 9f * dp, e.bright, 0.7f)

        val metaX = tx + thumbSize + 12f * dp
        val maxMetaW = r - metaX - 58f * dp
        TU2.labelFit(f, f.title, metaX, ty + 15f * dp, 13f * dp, ink, 0.95f, Faces.black, 0f, Paint.Align.LEFT, maxMetaW)
        TU2.labelFit(f, f.artist, metaX, ty + 31f * dp, 11f * dp, ink, 0.65f, Faces.medium, 0f, Paint.Align.LEFT, maxMetaW)
        TU.label(f, f.timeText, r - 18f * dp, ty + 23f * dp, 10f * dp, ink, 0.55f, Faces.mono, 0.04f, Paint.Align.RIGHT)

        // Bottom progress line inside card
        val barL = l + 18f * dp
        val barR = r - 18f * dp
        val barY = b - 20f * dp
        fx.rrect(c, barL, barY, barR, barY + 3f * dp, 1.5f * dp, ink, 0.18f)
        fx.rrect(c, barL, barY, barL + max(3f * dp, (barR - barL) * f.songProgress), barY + 3f * dp, 1.5f * dp, ink, 0.88f)
    }

    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val main = f.comp.b(0); val nxt = f.comp.b(1)
        fx.noShadow()
        val ao = 1f - Ease.inCubic(f.out)
        val sp = if (f.beat.complex) 0f else -0.015f
        val acc = f.env.bright
        val emph = main.emphasis()

        for (i in main.words.indices) {
            val w = main.words[i]
            val p = Ease.outBack(f.stag(i, main.words.size, 52f, 360f))
            if (p <= 0.002f) continue
            val col = TU.hot(f, i, emph, acc, ink)
            fx.text(Faces.black, sp, col, Ease.clamp01(p) * ao)
            val sc = Ease.lerp(0.92f, 1f, p.coerceIn(0f, 1.06f))
            fx.wordXf(c, w, sc, sc, 0f, 0f, (1f - Ease.clamp01(p)) * w.size * 0.16f)
        }
        val na = f.seg(480f, 880f) * ao
        if (!nxt.isEmpty && na > 0.01f) { fx.text(Faces.medium, 0f, ink, 0.45f * na); fx.block(c, nxt) }
    }

    override fun idle(f: Frame) {
        val cx = f.w * 0.5f; val cy = f.h * 0.52f
        val r = (10f + 12f * f.level) * f.dp
        f.fx.ring(f.c, cx, cy, r, 2f * f.dp, ink, 0.4f)
    }
}
