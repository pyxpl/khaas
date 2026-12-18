package com.khaas.player.reel

import android.graphics.Canvas
import android.graphics.Path
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Duo pack: two original, fully drawn characters, each lost in thought about the other.
 *  - THINKHIM  a woman with long hair, hearts that swell and shrink around her, and a thought bubble holding the lyric
 *              with a little portrait of him in its corner.
 *  - THINKHER  a bearded man, the same idea, with a little portrait of her.
 * Hair sways, eyes blink and wander toward the bubble, brows lift, the mouth shifts and the blush comes and goes.
 * The layout re-flows for portrait (face below, bubble above) and landscape (face left, bubble right).
 * Stateless, allocation-free per frame, still picture in reduced-motion mode.
 */
private object FaceArt {
    private const val TAU = (2.0 * PI).toFloat()

    fun heart(fx: Fx, c: Canvas, x: Float, y: Float, s: Float, color: Int, alpha: Float) {
        if (alpha <= 0.003f || s <= 0.5f) return
        val p = fx.path
        p.reset()
        p.moveTo(x, y + s * 0.95f)
        p.cubicTo(x - s * 1.5f, y + s * 0.05f, x - s * 0.9f, y - s * 1.0f, x, y - s * 0.35f)
        p.cubicTo(x + s * 0.9f, y - s * 1.0f, x + s * 1.5f, y + s * 0.05f, x, y + s * 0.95f)
        p.close()
        fx.fillPath(c, color, alpha)
    }

    fun landscape(f: Frame): Boolean = f.w > f.h
    fun u(f: Frame): Float = f.env.m * (if (landscape(f)) 0.205f else 0.19f)
    fun cx(f: Frame): Float = if (landscape(f)) f.w * 0.27f else f.w * 0.5f
    fun cy(f: Frame): Float = if (landscape(f)) f.h * 0.52f else f.h * 0.665f

    /** Draws a whole person: hair, face, features. [u] is the head's half-width. */
    fun person(f: Frame, cx: Float, cy: Float, u: Float, male: Boolean, ck: Float) {
        val fx = f.fx; val c = f.c; val p = fx.path
        val skin = if (male) 0xFFEBBB9B.toInt() else 0xFFF8D8C2.toInt()
        val shade = if (male) 0xFFDDA586.toInt() else 0xFFEFBFA6.toInt()
        val hair = if (male) 0xFF3B2A22.toInt() else 0xFF6F4128.toInt()
        val hairHi = if (male) 0xFF5A4034.toInt() else 0xFF9A6240.toInt()
        val top = if (male) 0xFF35507F.toInt() else 0xFFE9A3BE.toInt()
        val ink = 0xFF2A1A1A.toInt()

        val sway = sin(ck * 1.3f)
        val swayB = sin(ck * 1.3f + 0.9f)
        val bs = sin(ck * 1.7f + 0.5f) * 0.04f * u

        // ---- long back hair (woman)
        if (!male) {
            val swR = sway * 0.10f * u
            val swL = swayB * 0.10f * u
            p.reset()
            p.moveTo(cx - 1.12f * u, cy - 0.3f * u)
            p.cubicTo(cx - 1.25f * u, cy - 1.55f * u, cx + 1.25f * u, cy - 1.55f * u, cx + 1.12f * u, cy - 0.3f * u)
            p.cubicTo(cx + 1.30f * u + swR * 0.5f, cy + 0.9f * u, cx + 1.15f * u + swR, cy + 1.9f * u, cx + 1.05f * u + swR * 1.2f, cy + 2.5f * u)
            p.lineTo(cx + 0.55f * u + swR, cy + 2.4f * u)
            p.lineTo(cx - 0.55f * u + swL, cy + 2.4f * u)
            p.lineTo(cx - 1.05f * u + swL * 1.2f, cy + 2.5f * u)
            p.cubicTo(cx - 1.15f * u + swL, cy + 1.9f * u, cx - 1.30f * u + swL * 0.5f, cy + 0.9f * u, cx - 1.12f * u, cy - 0.3f * u)
            p.close()
            fx.fillPath(c, hair, 1f)
        }

        // ---- neck and shoulders
        fx.rrect(c, cx - 0.34f * u, cy + 0.9f * u, cx + 0.34f * u, cy + 1.9f * u, 0.12f * u, shade, 1f)
        val sw = if (male) 1.95f else 1.75f
        fx.oval(c, cx - sw * u, cy + 1.65f * u, cx + sw * u, cy + 4.4f * u, top, 1f)
        fx.oval(c, cx - 0.42f * u, cy + 1.5f * u, cx + 0.42f * u, cy + 2.15f * u, skin, 1f)

        // ---- ears and face
        fx.oval(c, cx - 1.07f * u, cy - 0.15f * u, cx - 0.90f * u, cy + 0.36f * u, shade, 1f)
        fx.oval(c, cx + 0.90f * u, cy - 0.15f * u, cx + 1.07f * u, cy + 0.36f * u, shade, 1f)
        val jaw = if (male) 0.62f else 0.45f
        p.reset()
        p.moveTo(cx - u, cy - 0.1f * u)
        p.cubicTo(cx - u, cy + 0.9f * u, cx - jaw * u, cy + 1.25f * u, cx, cy + 1.25f * u)
        p.cubicTo(cx + jaw * u, cy + 1.25f * u, cx + u, cy + 0.9f * u, cx + u, cy - 0.1f * u)
        p.cubicTo(cx + u, cy - 1.3f * u, cx + 0.5f * u, cy - 1.35f * u, cx, cy - 1.35f * u)
        p.cubicTo(cx - 0.5f * u, cy - 1.35f * u, cx - u, cy - 1.3f * u, cx - u, cy - 0.1f * u)
        p.close()
        fx.fillPath(c, skin, 1f)

        // ---- beard (man)
        if (male) {
            p.reset()
            p.moveTo(cx - 0.97f * u, cy + 0.15f * u)
            p.cubicTo(cx - 0.98f * u, cy + 0.95f * u, cx - 0.5f * u, cy + 1.32f * u, cx, cy + 1.32f * u)
            p.cubicTo(cx + 0.5f * u, cy + 1.32f * u, cx + 0.98f * u, cy + 0.95f * u, cx + 0.97f * u, cy + 0.15f * u)
            p.cubicTo(cx + 0.80f * u, cy + 0.45f * u, cx + 0.50f * u, cy + 0.55f * u, cx + 0.25f * u, cy + 0.58f * u)
            p.lineTo(cx - 0.25f * u, cy + 0.58f * u)
            p.cubicTo(cx - 0.50f * u, cy + 0.55f * u, cx - 0.80f * u, cy + 0.45f * u, cx - 0.97f * u, cy + 0.15f * u)
            p.close()
            fx.fillPath(c, hair, 0.96f)
        }

        // ---- blush: comes and goes
        val bl = if (f.calm) 0.7f else 0.5f + 0.5f * sin(ck * 0.8f)
        val ba = 0.12f + 0.50f * bl
        for (s in -1..1 step 2) {
            val bx = cx + s * 0.58f * u
            val by = cy + 0.40f * u
            fx.glow(c, bx, by, 0.38f * u, 0xFFFF6F91.toInt(), ba * 0.55f)
            fx.oval(c, bx - 0.24f * u, by - 0.12f * u, bx + 0.24f * u, by + 0.12f * u, 0xFFFF7A93.toInt(), ba * 0.55f)
        }

        // ---- nose
        fx.line(c, cx + 0.02f * u, cy + 0.12f * u, cx - 0.06f * u, cy + 0.40f * u, 0.035f * u, 0xFFC98C74.toInt(), 0.6f)
        fx.line(c, cx - 0.06f * u, cy + 0.40f * u, cx + 0.07f * u, cy + 0.42f * u, 0.035f * u, 0xFFC98C74.toInt(), 0.6f)

        // ---- mouth: the smile widens and relaxes
        val sm = 0.5f + 0.5f * sin(ck * 0.5f)
        val my = cy + (if (male) 0.80f else 0.74f) * u
        val mw = (0.20f + 0.07f * sm) * u
        if (male) {
            fx.oval(c, cx - 0.27f * u, cy + 0.56f * u, cx + 0.27f * u, cy + 0.70f * u, hair, 1f)
        }
        p.reset()
        p.moveTo(cx - mw, my)
        p.quadTo(cx, my + (0.10f + 0.12f * sm) * u, cx + mw, my - (if (male) 0.03f * u else 0f))
        fx.strokePath(c, if (male) 0xFFE8A0A0.toInt() else 0xFFC9566E.toInt(), 1f, 0.05f * u)
        if (!male) fx.oval(c, cx - mw * 0.7f, my + 0.02f * u, cx + mw * 0.7f, my + (0.10f + 0.07f * sm) * u, 0xFFFF9DB4.toInt(), 0.55f)

        // ---- eyes: blink, and look toward the thought bubble
        val bt = ck % 4.3f
        val blink = if (bt < 0.16f) sin(bt / 0.16f * PI.toFloat()) else 0f
        val open = 1f - blink
        val land = landscape(f)
        val gdx = if (land) 0.7f else 0f
        val gdy = -1f
        val ew = (if (male) 0.17f else 0.19f) * u
        val eh0 = (if (male) 0.12f else 0.15f) * u
        for (s in -1..1 step 2) {
            val ex = cx + s * 0.42f * u
            val ey = cy + 0.02f * u
            val eh = eh0 * open
            if (open > 0.25f) {
                fx.oval(c, ex - ew, ey - eh, ex + ew, ey + eh, 0xFFFFFFFF.toInt(), 1f)
                val ir = min(0.115f * u, eh)
                val gx = (gdx * 0.045f + sin(ck * 0.7f + s) * 0.018f) * u
                val gy = ((gdy * 0.04f + sin(ck * 0.9f) * 0.012f) * u).coerceIn(-(eh - ir), eh - ir)
                fx.dot(c, ex + gx, ey + gy, ir, if (male) 0xFF5B3A26.toInt() else 0xFF7A4B2E.toInt(), 1f)
                fx.dot(c, ex + gx, ey + gy, ir * 0.52f, ink, 1f)
                fx.dot(c, ex + gx - ir * 0.3f, ey + gy - ir * 0.35f, ir * 0.25f, 0xFFFFFFFF.toInt(), 0.95f)
                if (!male) {
                    fx.line(c, ex - ew, ey - eh * 0.45f, ex, ey - eh * 1.05f, 0.04f * u, ink, 1f)
                    fx.line(c, ex, ey - eh * 1.05f, ex + ew, ey - eh * 0.45f, 0.04f * u, ink, 1f)
                    fx.line(c, ex + s * ew, ey - eh * 0.45f, ex + s * (ew + 0.09f * u), ey - eh * 0.95f - 0.03f * u, 0.035f * u, ink, 1f)
                }
            } else {
                fx.line(c, ex - ew, ey, ex + ew, ey + 0.02f * u, 0.045f * u, ink, 1f)
            }
            // brows: a thoughtful lift, inner end rising
            val lift = 0.03f * u * (if (f.calm) 0.5f else 0.5f + 0.5f * sin(ck * 0.9f + s))
            val by = ey - 0.34f * u - lift
            val inner = lift * 0.8f
            val bw = if (male) 0.065f * u else 0.04f * u
            fx.line(c, ex - s * 0.22f * u, by + 0.03f * u, ex, by - 0.03f * u - inner * 0.5f, bw, hair, 1f)
            fx.line(c, ex, by - 0.03f * u - inner * 0.5f, ex + s * 0.20f * u, by - inner + 0.01f * u, bw, hair, 1f)
        }

        // ---- front hair
        if (!male) {
            val sL = swayB * 0.07f * u
            val sR = sway * 0.07f * u
            p.reset()
            p.moveTo(cx - 0.98f * u, cy - 0.5f * u)
            p.cubicTo(cx - 1.18f * u + sL, cy + 0.6f * u, cx - 1.05f * u + sL * 1.4f, cy + 1.6f * u, cx - 0.95f * u + sL * 1.8f, cy + 2.25f * u)
            p.cubicTo(cx - 0.75f * u + sL * 1.5f, cy + 1.7f * u, cx - 0.80f * u + sL, cy + 0.6f * u, cx - 0.78f * u, cy - 0.3f * u)
            p.close()
            fx.fillPath(c, hair, 1f)
            p.reset()
            p.moveTo(cx + 0.98f * u, cy - 0.5f * u)
            p.cubicTo(cx + 1.18f * u + sR, cy + 0.6f * u, cx + 1.05f * u + sR * 1.4f, cy + 1.6f * u, cx + 0.95f * u + sR * 1.8f, cy + 2.25f * u)
            p.cubicTo(cx + 0.75f * u + sR * 1.5f, cy + 1.7f * u, cx + 0.80f * u + sR, cy + 0.6f * u, cx + 0.78f * u, cy - 0.3f * u)
            p.close()
            fx.fillPath(c, hair, 1f)
            // side-swept bangs
            p.reset()
            p.moveTo(cx - 1.02f * u, cy - 0.35f * u)
            p.cubicTo(cx - 1.0f * u, cy - 1.45f * u, cx + 1.0f * u, cy - 1.5f * u, cx + 1.02f * u, cy - 0.35f * u)
            p.cubicTo(cx + 0.6f * u, cy - 0.9f * u, cx + bs, cy - 0.95f * u, cx - 0.6f * u + bs * 1.2f, cy - 0.25f * u)
            p.cubicTo(cx - 0.8f * u, cy - 0.35f * u, cx - 0.95f * u, cy - 0.3f * u, cx - 1.02f * u, cy - 0.35f * u)
            p.close()
            fx.fillPath(c, hair, 1f)
            fx.line(c, cx - 0.2f * u, cy - 1.25f * u, cx - 0.55f * u + bs, cy - 0.5f * u, 0.04f * u, hairHi, 0.55f)
            fx.line(c, cx + 0.25f * u, cy - 1.28f * u, cx + 0.05f * u + bs, cy - 0.78f * u, 0.04f * u, hairHi, 0.5f)
        } else {
            p.reset()
            p.moveTo(cx - 1.03f * u, cy - 0.25f * u)
            p.cubicTo(cx - 1.12f * u, cy - 1.55f * u, cx + 1.12f * u, cy - 1.55f * u, cx + 1.03f * u, cy - 0.25f * u)
            p.cubicTo(cx + 0.95f * u, cy - 0.7f * u, cx + 0.7f * u, cy - 0.85f * u, cx + 0.35f * u, cy - 0.78f * u)
            p.cubicTo(cx + bs, cy - 0.98f * u, cx - 0.5f * u + bs, cy - 0.88f * u, cx - 0.95f * u, cy - 0.55f * u)
            p.close()
            fx.fillPath(c, hair, 1f)
            // sideburns
            fx.oval(c, cx - 1.02f * u, cy - 0.4f * u, cx - 0.86f * u, cy + 0.2f * u, hair, 1f)
            fx.oval(c, cx + 0.86f * u, cy - 0.4f * u, cx + 1.02f * u, cy + 0.2f * u, hair, 1f)
            // a lock on top that moves in the air
            fx.line(c, cx + 0.1f * u, cy - 1.32f * u, cx + 0.28f * u + bs * 2f, cy - 1.52f * u, 0.07f * u, hair, 1f)
            fx.line(c, cx - 0.3f * u, cy - 1.15f * u, cx - 0.55f * u + bs, cy - 0.85f * u, 0.04f * u, hairHi, 0.5f)
        }
    }

    /** A small round portrait of the person being thought about. */
    fun badge(f: Frame, x: Float, y: Float, rr: Float, male: Boolean, ck: Float) {
        val fx = f.fx; val c = f.c; val p = fx.path
        val skin = if (male) 0xFFEBBB9B.toInt() else 0xFFF8D8C2.toInt()
        val hair = if (male) 0xFF3B2A22.toInt() else 0xFF6F4128.toInt()
        val top = if (male) 0xFF35507F.toInt() else 0xFFE9A3BE.toInt()
        fx.dot(c, x, y, rr + 3f * f.dp, 0xFFFFFFFF.toInt(), 1f)
        c.save()
        p.reset()
        p.addCircle(x, y, rr, Path.Direction.CW)
        c.clipPath(p)
        fx.rect(c, x - rr, y - rr, x + rr, y + rr, if (male) 0xFFCFE0FF.toInt() else 0xFFFFD9E6.toInt(), 1f)
        if (!male) fx.oval(c, x - rr * 0.52f, y - rr * 0.62f, x + rr * 0.52f, y + rr * 0.85f, hair, 1f)
        fx.oval(c, x - rr * 0.95f, y + rr * 0.45f, x + rr * 0.95f, y + rr * 1.6f, top, 1f)
        fx.oval(c, x - rr * 0.36f, y - rr * 0.45f, x + rr * 0.36f, y + rr * 0.30f, skin, 1f)
        if (male) {
            fx.oval(c, x - rr * 0.40f, y - rr * 0.58f, x + rr * 0.40f, y - rr * 0.14f, hair, 1f)
            fx.oval(c, x - rr * 0.34f, y - rr * 0.05f, x + rr * 0.34f, y + rr * 0.40f, hair, 0.9f)
            fx.oval(c, x - rr * 0.31f, y - rr * 0.30f, x + rr * 0.31f, y + rr * 0.10f, skin, 1f)
        } else {
            fx.oval(c, x - rr * 0.40f, y - rr * 0.55f, x + rr * 0.40f, y - rr * 0.18f, hair, 1f)
        }
        fx.dot(c, x - rr * 0.14f, y - rr * 0.1f, rr * 0.045f, 0xFF2A1A1A.toInt(), 1f)
        fx.dot(c, x + rr * 0.14f, y - rr * 0.1f, rr * 0.045f, 0xFF2A1A1A.toInt(), 1f)
        c.restore()
        // a heart that beats above the portrait
        val beat = if (f.calm) 1f else 0.85f + 0.2f * sin(ck * 4f)
        heart(fx, c, x + rr * 0.85f, y - rr * 0.85f, rr * 0.28f * beat, 0xFFFF4F7F.toInt(), 1f)
    }

    /** Scalloped thought bubble: outline pass, then fill pass. */
    fun cloud(f: Frame, l: Float, t: Float, r: Float, b: Float, sr: Float, fill: Int, line: Int, alpha: Float) {
        val fx = f.fx; val c = f.c
        val ow = 2.2f * f.dp
        val step = sr * 1.5f
        for (pass in 0..1) {
            val grow = if (pass == 0) ow else 0f
            val col = if (pass == 0) line else fill
            fx.rrect(c, l - grow, t - grow, r + grow, b + grow, sr, col, alpha)
            var x = l + sr
            while (x < r - sr * 0.5f) {
                fx.dot(c, x, t, sr + grow, col, alpha)
                fx.dot(c, x, b, sr + grow, col, alpha)
                x += step
            }
            var y = t + sr
            while (y < b - sr * 0.5f) {
                fx.dot(c, l, y, sr + grow, col, alpha)
                fx.dot(c, r, y, sr + grow, col, alpha)
                y += step
            }
            fx.dot(c, l, t, sr + grow, col, alpha); fx.dot(c, r, t, sr + grow, col, alpha)
            fx.dot(c, l, b, sr + grow, col, alpha); fx.dot(c, r, b, sr + grow, col, alpha)
        }
    }

    /** Three little circles growing from the head toward the bubble. */
    fun trail(f: Frame, sx: Float, sy: Float, ex: Float, ey: Float, u: Float, fill: Int, line: Int, ck: Float, alpha: Float) {
        val fx = f.fx; val c = f.c
        val ow = 2f * f.dp
        for (k in 0..2) {
            val t = 0.22f + 0.29f * k
            val r = u * (0.07f + 0.045f * k) * (if (f.calm) 1f else 1f + 0.10f * sin(ck * 2.4f + k * 1.2f))
            val x = sx + (ex - sx) * t
            val y = sy + (ey - sy) * t
            fx.dot(c, x, y, r + ow, line, alpha)
            fx.dot(c, x, y, r, fill, alpha)
        }
    }
}

/** Shared behaviour of the two thinking characters. [male] is the character on screen; the badge shows the other person. */
abstract class ThinkingTemplate(
    id: String, label: String, tagline: String, swA: Int, swB: Int,
    private val male: Boolean
) : ReelTemplate(id, label, tagline, swA, swB) {
    override val usesLevel = false
    private val ink = if (male) 0xFF1F2E4D.toInt() else 0xFF3A2440.toInt()
    private val hot = if (male) 0xFF2F6FE0.toInt() else 0xFFE63D6B.toInt()
    private val line = if (male) 0xFF8FB2EA.toInt() else 0xFFF29BB8.toInt()
    private val heartCols = intArrayOf(0xFFFF5C8A.toInt(), 0xFFFF8FB1.toInt(), 0xFFFFB3C7.toInt(), 0xFFE63D6B.toInt())

    override fun compose(b: Beat, e: Env): Comp {
        val sp = if (b.complex) 0f else -0.005f
        val box = if (e.landscape) e.box(0.50f, 0.16f, 0.90f, 0.66f) else e.box(0.14f, 0.11f, 0.86f, 0.33f)
        val main = ReelLayout.fit(
            ReelLayout.paint(Faces.black, sp), b.tokens, box,
            if (b.kind == Beat.Kind.WORD) e.m * 0.17f else e.m * 0.085f, Al.C, 0.5f, 1.15f, true, !b.complex
        )
        return Comp(arrayOf(main), FloatArray(0), b.seed)
    }

    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val e = f.env; val dp = f.dp
        fx.noShadow()
        val ck = if (f.calm) 2.0f else f.clock
        val top = if (male) 0xFFDCEBFF.toInt() else 0xFFFFE6EE.toInt()
        val bot = if (male) 0xFFBFD7F5.toInt() else 0xFFF3D1F2.toInt()
        fx.vGradient(c, f.w, f.h, Col.mix(top, e.bright, 0.10f), Col.mix(bot, e.alt, 0.10f))
        for (i in 0..2) {
            val x = f.w * (0.2f + 0.6f * Rng.f(91, i)) + sin(ck * 0.12f + i * 2f) * f.w * 0.05f
            val y = f.h * (0.2f + 0.6f * Rng.f(92, i)) + cos(ck * 0.10f + i) * f.h * 0.03f
            fx.glow(c, x, y, e.m * 0.6f, 0xFFFFFFFF.toInt(), 0.35f)
        }

        val u = FaceArt.u(f); val cx = FaceArt.cx(f); val cy = headCy(f)

        // hearts that swell and shrink around the head
        val n = if (f.lite) 5 else 9
        for (i in 0 until n) {
            val ang = Rng.f(81, i) * 6.2831855f + ck * 0.15f * (if (i % 2 == 0) 1f else -1f)
            val dist = u * (1.75f + 0.85f * Rng.f(82, i))
            val hx = cx + cos(ang) * dist * 1.15f
            val hy = cy + sin(ang) * dist * 0.9f + sin(ck * 0.9f + i) * u * 0.08f
            val pulse = if (f.calm) 1f else 0.65f + 0.45f * sin(ck * 2.2f + i * 1.9f)
            val s = u * (0.10f + 0.14f * Rng.f(83, i)) * pulse
            FaceArt.heart(fx, c, hx, hy, s, heartCols[i % heartCols.size], 0.85f)
        }

        val fig = LovePics.cutout(if (male) LovePics.MAN else LovePics.WOMAN)
        if (fig != null) {
            val land = FaceArt.landscape(f)
            val fh = if (land) f.h * 0.82f else f.h * 0.60f
            FigureArt.draw(c, fig, figPaint, FaceArt.cx(f), f.h * 0.985f, fh, if (land) f.w * 0.40f else f.w * 0.85f, ck, 0f, if (male) 0.4f else 1.6f, f.calm)
        } else FaceArt.person(f, cx, FaceArt.cy(f), u, male, ck)
    }

    private val figPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)

    /** Where the head sits (the hearts and the thought trail start here), so they follow the cut-out instead of the old drawn face. */
    private fun headCy(f: Frame): Float {
        val land = FaceArt.landscape(f)
        val fh = if (land) f.h * 0.82f else f.h * 0.60f
        return f.h * 0.985f - fh + FaceArt.u(f) * 1.1f
    }

    override fun foreground(f: Frame) {
        val fx = f.fx; val c = f.c; val e = f.env; val dp = f.dp
        val main = f.comp.b(0)
        if (main.isEmpty) return
        val ck = if (f.calm) 2.0f else f.clock
        val ao = 1f - Ease.inCubic(f.out)
        val ent = if (f.calm) 1f else Ease.outBack(f.seg(0f, 420f))
        val pad = max(main.size * 0.45f, 12f * dp)
        val l = main.left - pad; val t = main.top - pad * 0.8f
        val r = main.right + pad; val b = main.bottom + pad * 0.8f
        val sr = max(pad * 0.5f, 6f * dp)
        val u = FaceArt.u(f); val cx = FaceArt.cx(f); val cy = headCy(f)

        // thought trail from the head to the bubble
        val land = FaceArt.landscape(f)
        val sx = if (land) cx + u * 1.05f else cx
        val sy = if (land) cy - u * 1.1f else cy - u * 1.6f
        val ex = if (land) l - sr else (l + r) / 2f
        val ey = if (land) (t + b) / 2f else b + sr
        FaceArt.trail(f, sx, sy, ex, ey, u, 0xFFFFFFFF.toInt(), line, ck, ao)

        val bx = (l + r) / 2f; val by = (t + b) / 2f
        val sc = 0.9f + 0.1f * ent
        c.save()
        c.scale(sc, sc, bx, by)
        FaceArt.cloud(f, l, t, r, b, sr, 0xFFFFFFFF.toInt(), line, 0.97f * ao * min(1f, ent * 2f))

        // portrait of the person being thought about, tucked on the bubble's corner
        val rr = e.m * 0.07f
        val px = min(f.w - rr - 8f * dp, r + sr * 0.2f)
        val py = max(rr + 8f * dp, t - sr * 0.2f)
        val other = LovePics.cutout(if (male) LovePics.WOMAN else LovePics.MAN)
        if (other != null) {
            FigureArt.head(c, other, figPaint, px, py, rr, if (male) 0xFFFFD9E6.toInt() else 0xFFCFE0FF.toInt(), 0xFFFFFFFF.toInt(), 3f * f.dp)
            val beat = if (f.calm) 1f else 0.85f + 0.2f * sin(ck * 4f)
            FaceArt.heart(fx, c, px + rr * 0.85f, py - rr * 0.85f, rr * 0.28f * beat, 0xFFFF4F7F.toInt(), 1f)
        } else FaceArt.badge(f, px, py, rr, !male, ck)

        val sp = if (f.beat.complex) 0f else -0.005f
        val n = main.words.size
        for (i in 0 until n) {
            val w = main.words[i]
            val p = if (f.calm) 1f else Ease.outCubic(f.stag(i, n, 45f, 340f))
            if (p <= 0.002f) continue
            val age = StudioKit.age(f, i, n)
            val live = StudioKit.live(f, i, n)
            fx.text(Faces.black, sp, if (live) hot else ink, (if (age >= 0f) 1f else 0.6f) * p * ao)
            val s = if (live && !f.calm) 1f + 0.06f * Ease.hit(age, 320f) else 1f
            fx.wordXf(c, w, s, s, 0f, 0f, (1f - p) * w.size * 0.15f)
        }
        c.restore()
    }

    /** Between lines: an empty bubble with a heart that keeps beating. */
    override fun idle(f: Frame) {
        val fx = f.fx; val c = f.c
        val ck = if (f.calm) 2.0f else f.clock
        val land = FaceArt.landscape(f)
        val l = if (land) f.w * 0.62f else f.w * 0.32f
        val r = if (land) f.w * 0.82f else f.w * 0.68f
        val t = if (land) f.h * 0.30f else f.h * 0.15f
        val b = if (land) f.h * 0.52f else f.h * 0.26f
        val sr = f.env.m * 0.03f
        val u = FaceArt.u(f); val cx = FaceArt.cx(f); val cy = headCy(f)
        val sx = if (land) cx + u * 1.05f else cx
        val sy = if (land) cy - u * 1.1f else cy - u * 1.6f
        val ex = if (land) l - sr else (l + r) / 2f
        val ey = if (land) (t + b) / 2f else b + sr
        FaceArt.trail(f, sx, sy, ex, ey, u, 0xFFFFFFFF.toInt(), line, ck, 1f)
        FaceArt.cloud(f, l, t, r, b, sr, 0xFFFFFFFF.toInt(), line, 0.97f)
        val beat = if (f.calm) 1f else 0.85f + 0.25f * sin(ck * 4f)
        FaceArt.heart(fx, c, (l + r) / 2f, (t + b) / 2f, (b - t) * 0.28f * beat, 0xFFFF4F7F.toInt(), 1f)
    }
}

/** A woman lost in thought about him. */
class ThinkingOfHimTemplate : ThinkingTemplate(
    "THINKHIM", "Thinking of Him", "She daydreams, hearts swell, the lyric floats in her thought bubble",
    0xFFFF8FB1.toInt(), 0xFFFFE6EE.toInt(), false
) { override val bgColor = 0xFFFFE6EE.toInt() }

/** A man lost in thought about her. */
class ThinkingOfHerTemplate : ThinkingTemplate(
    "THINKHER", "Thinking of Her", "He daydreams, hearts swell, the lyric floats in his thought bubble",
    0xFF6FA3FF.toInt(), 0xFFDCEBFF.toInt(), true
) { override val bgColor = 0xFFDCEBFF.toInt() }
