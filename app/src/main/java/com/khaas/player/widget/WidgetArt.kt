package com.khaas.player.widget

import android.graphics.*
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/** Builds lightweight album-cover, play-button and low-noise accent artwork for the two Khaas widgets. */

object WidgetArt {
    val FALLBACK_ACCENT: Int = Color.parseColor("#FF8C9BFF")
    private val INK = Color.parseColor("#FF0B0D14")

    private fun withAlpha(color: Int, a: Int): Int = (color and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)

    private fun mix(a: Int, b: Int, t: Float): Int = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt())

    private fun hueShift(c: Int, deg: Float): Int {
        val hsv = FloatArray(3); Color.colorToHSV(c, hsv)
        hsv[0] = (hsv[0] + deg + 360f) % 360f
        return Color.HSVToColor(hsv)
    }

    private fun centerSquare(b: Bitmap): Rect {
        val s = minOf(b.width, b.height)
        val l = (b.width - s) / 2; val t = (b.height - s) / 2
        return Rect(l, t, l + s, t + s)
    }

    /** A vivid colour taken from the cover: colourful pixels count more than grey ones, then it is pushed to a bright version of itself. */
    fun accentOf(src: Bitmap): Int {
        val t = Bitmap.createScaledBitmap(src, 16, 16, true)
        val hsv = FloatArray(3)
        var r = 0.0; var g = 0.0; var b = 0.0; var ws = 0.0
        for (y in 0 until 16) for (x in 0 until 16) {
            val px = t.getPixel(x, y)
            Color.colorToHSV(px, hsv)
            val w = (hsv[1] * hsv[2]).toDouble().let { it * it } + 0.002
            r += Color.red(px) * w; g += Color.green(px) * w; b += Color.blue(px) * w; ws += w
        }
        if (t !== src) t.recycle()
        val avg = Color.rgb((r / ws).toInt().coerceIn(0, 255), (g / ws).toInt().coerceIn(0, 255), (b / ws).toInt().coerceIn(0, 255))
        Color.colorToHSV(avg, hsv)
        if (hsv[1] < 0.15f) return FALLBACK_ACCENT                    // a grey cover: keep the house colour instead of a random hue
        hsv[1] = hsv[1].coerceIn(0.5f, 0.9f); hsv[2] = hsv[2].coerceIn(0.82f, 1f)
        return Color.HSVToColor(hsv)
    }

    /** Rounded square cover. radiusFrac 0.5 makes it a circle. */
    fun cover(src: Bitmap, px: Int, radiusFrac: Float = 0.2f): Bitmap {
        val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val r = px * radiusFrac
        c.drawRoundRect(RectF(0f, 0f, px.toFloat(), px.toFloat()), r, r, p)
        p.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        c.drawBitmap(src, centerSquare(src), Rect(0, 0, px, px), p)
        return out
    }

    /** What the cover slot shows when a song has no picture: the song colour with the rings of a record. */
    fun placeholder(px: Int, accent: Int, radiusFrac: Float = 0.2f): Bitmap {
        val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val s = px.toFloat()
        p.shader = LinearGradient(0f, 0f, s, s, accent, mix(accent, INK, 0.75f), Shader.TileMode.CLAMP)
        c.drawRoundRect(RectF(0f, 0f, s, s), s * radiusFrac, s * radiusFrac, p)
        p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = s * 0.012f
        for (k in 1..4) { p.color = withAlpha(Color.WHITE, 46 - k * 7); c.drawCircle(s / 2f, s / 2f, s * 0.10f * k, p) }
        p.style = Paint.Style.FILL; p.color = withAlpha(INK, 230); c.drawCircle(s / 2f, s / 2f, s * 0.07f, p)
        return out
    }

    /**
     * The widget body: dark, washed with the song colour from the top-left and a hue-shifted cousin from the bottom-right,
     * with a waveform skyline along the bottom. [seed] comes from the song, so every song draws its own skyline.
     * Not rounded: the widget's own outline clips it, so it fits any size.
     */
    fun backdrop(accent: Int, seed: Int, w: Int, h: Int): Bitmap {
        val out = Bitmap.createBitmap(w.coerceAtLeast(1), h.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val wf = w.toFloat(); val hf = h.toFloat(); val reach = max(wf, hf) * 0.92f
        paint.shader = LinearGradient(0f, 0f, wf * 0.8f, hf, Color.parseColor("#FF171B25"), INK, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, wf, hf, paint)
        paint.shader = RadialGradient(wf * 0.12f, hf * 0.06f, reach, withAlpha(accent, 118), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, wf, hf, paint)
        paint.shader = RadialGradient(wf * 0.94f, hf * 0.98f, reach * 0.72f, withAlpha(hueShift(accent, 38f), 64), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, wf, hf, paint)
        paint.shader = null
        // Very quiet inset edge: the album cover remains the hero, not a noisy waveform wallpaper.
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = max(1f, wf * 0.002f)
        paint.color = withAlpha(Color.WHITE, 16)
        canvas.drawRoundRect(RectF(1f, 1f, wf - 1f, hf - 1f), max(12f, minOf(wf, hf) * 0.08f), max(12f, minOf(wf, hf) * 0.08f), paint)
        paint.style = Paint.Style.FILL
        paint.color = withAlpha(Color.BLACK, 24)
        canvas.drawRect(0f, 0f, wf, hf, paint)
        return out
    }

    /** Big cover for the poster widget: the picture with the lower part sinking into the song colour so text and buttons stay readable. */
    fun poster(src: Bitmap, px: Int, accent: Int): Bitmap {
        val out = cover(src, px, 0f)
        val c = Canvas(out)
        val p = Paint()
        val s = px.toFloat()
        p.shader = LinearGradient(0f, s * 0.36f, 0f, s, Color.TRANSPARENT, withAlpha(mix(INK, accent, 0.18f), 235), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, s, s, p)
        return out
    }

    /**
     * One picture for a whole widget: the cover runs edge to edge on the left ([coverFrac] of the width) and dissolves into the
     * song-coloured card, so the text on the right never sits on a busy photo. No separate overlay views are needed.
     */
    fun wide(src: Bitmap?, accent: Int, seed: Int, w: Int, h: Int, coverFrac: Float): Bitmap {
        val out = Bitmap.createBitmap(w.coerceAtLeast(2), h.coerceAtLeast(2), Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val cw = (out.width * coverFrac).toInt().coerceIn(1, out.width)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (src != null) {
            val want = cw.toFloat() / out.height
            val sw: Int; val sh: Int
            if (src.width.toFloat() / src.height > want) { sh = src.height; sw = (sh * want).toInt().coerceAtLeast(1) } else { sw = src.width; sh = (sw / want).toInt().coerceAtLeast(1) }
            val l = (src.width - sw) / 2; val t = (src.height - sh) / 2
            c.drawBitmap(src, Rect(l, t, l + sw, t + sh), Rect(0, 0, cw, out.height), p)
        } else {
            p.shader = LinearGradient(0f, 0f, cw.toFloat(), out.height.toFloat(), mix(accent, Color.WHITE, 0.2f), mix(accent, INK, 0.45f), Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, cw.toFloat(), out.height.toFloat(), p)
            p.shader = null
        }
        val back = backdrop(accent, seed, out.width, out.height)
        val layer = c.saveLayer(0f, 0f, out.width.toFloat(), out.height.toFloat(), null)
        c.drawBitmap(back, 0f, 0f, null)
        val m = Paint()
        m.shader = LinearGradient(cw * 0.52f, 0f, cw.toFloat(), 0f, 0x00000000, -0x1000000, Shader.TileMode.CLAMP)
        m.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        c.drawRect(0f, 0f, out.width.toFloat(), out.height.toFloat(), m)
        c.restoreToCount(layer)
        back.recycle()
        return out
    }

    /** A thin Khaas progress line with a small heart where the song is now. Drawn as a picture, so the widget needs no progress-bar view. */
    fun bar(w: Int, h: Int, frac: Float, accent: Int): Bitmap {
        val out = Bitmap.createBitmap(w.coerceAtLeast(8), h.coerceAtLeast(6), Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val cy = out.height / 2f
        val th = max(2f, out.height * 0.2f)
        val x0 = out.height / 2f; val x1 = out.width - out.height / 2f
        val x = x0 + (x1 - x0) * frac.coerceIn(0f, 1f)
        p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = th; p.style = Paint.Style.STROKE
        p.color = Color.parseColor("#44FFF4DF"); c.drawLine(x0, cy, x1, cy, p)
        p.color = Color.parseColor("#FFFF4FB8"); if (x > x0) c.drawLine(x0, cy, x, cy, p)
        c.drawBitmap(heartProgress(out.height, 1f), x - out.height / 2f, 0f, null)
        return out
    }

    /** Previous / next in the Khaas stick-figure line style (round strokes), not the stock Material arrows. */
    fun skip(px: Int, forward: Boolean): Bitmap {
        val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val u = px / 108f
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND
        p.strokeWidth = 9f * u; p.color = Color.parseColor("#FFFFF4DF")
        if (!forward) { c.save(); c.scale(-1f, 1f, px / 2f, px / 2f) }
        val path = Path()
        path.moveTo(32f * u, 30f * u); path.lineTo(62f * u, 54f * u); path.lineTo(32f * u, 78f * u)
        c.drawPath(path, p)
        c.drawLine(78f * u, 30f * u, 78f * u, 78f * u, p)
        if (!forward) c.restore()
        return out
    }

    private fun squirclePath(s: Float, inset: Float, r: Float): RectF = RectF(inset, inset, s - inset, s - inset)

    /** A white heart that fills pink from the bottom by [frac] (0..1). Used as the progress heart of the widgets. */
    fun heartProgress(px: Int, frac: Float): Bitmap {
        val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val s = px.toFloat()
        val r = s * 0.40f
        val heart = Path().apply {
            moveTo(0f, 0.9f)
            cubicTo(-1.25f, 0.15f, -0.95f, -0.95f, 0f, -0.3f)
            cubicTo(0.95f, -0.95f, 1.25f, 0.15f, 0f, 0.9f)
            close()
        }
        val m = Matrix().apply { postScale(r, r); postTranslate(s / 2f, s / 2f - 0.1f * r) }
        heart.transform(m)
        val pink = Color.parseColor("#FFFF4FB8")
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = withAlpha(Color.WHITE, 56); c.drawPath(heart, p)
        val f = frac.coerceIn(0f, 1f)
        if (f > 0.003f) {
            val top = (s / 2f - 0.1f * r + 0.9f * r) - f * 1.5f * r      // from below the tip upward
            c.save(); c.clipRect(0f, top, s, s)
            p.color = pink; c.drawPath(heart, p)
            c.restore()
        }
        p.style = Paint.Style.STROKE; p.strokeWidth = s * 0.07f; p.strokeJoin = Paint.Join.ROUND
        p.color = Color.WHITE; c.drawPath(heart, p)
        return out
    }

    /** The play button: a circle when paused, a squircle with pause bars when playing. The icon is part of the picture. */
    fun playButton(px: Int, accent: Int, playing: Boolean): Bitmap {
        val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val s = px.toFloat()
        val box = squirclePath(s, s * 0.02f, 0f)
        val r = if (playing) s * 0.30f else s * 0.5f
        p.shader = LinearGradient(0f, 0f, 0f, s, mix(accent, Color.WHITE, 0.22f), accent, Shader.TileMode.CLAMP)
        c.drawRoundRect(box, r, r, p)
        p.shader = null
        p.color = INK
        if (playing) {
            val bw = s * 0.12f
            c.drawRoundRect(RectF(s * 0.33f, s * 0.30f, s * 0.33f + bw, s * 0.70f), bw / 3f, bw / 3f, p)
            c.drawRoundRect(RectF(s * 0.55f, s * 0.30f, s * 0.55f + bw, s * 0.70f), bw / 3f, bw / 3f, p)
        } else {
            val path = Path()
            path.moveTo(s * 0.40f, s * 0.29f); path.lineTo(s * 0.40f, s * 0.71f); path.lineTo(s * 0.73f, s * 0.50f); path.close()
            p.pathEffect = CornerPathEffect(s * 0.04f)
            c.drawPath(path, p)
        }
        return out
    }

    /**
     * A vinyl with the cover as its label and a tonearm. Playing: the needle sits on the record. Paused: the arm has swung
     * away to its rest. Every state change redraws it, so the widget shows the arm moving between the two.
     */
    fun vinyl(px: Int, src: Bitmap?, accent: Int, playing: Boolean): Bitmap {
        val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val s = px.toFloat()
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val cx = 0.46f * s; val cy = 0.56f * s; val rr = 0.42f * s
        // soft shadow and the black record
        p.shader = RadialGradient(cx, cy + s * 0.02f, rr * 1.18f, withAlpha(Color.BLACK, 120), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy + s * 0.02f, rr * 1.18f, p)
        p.shader = null; p.color = Color.parseColor("#FF0E0F14")
        c.drawCircle(cx, cy, rr, p)
        // grooves
        p.style = Paint.Style.STROKE; p.strokeWidth = max(1f, s * 0.004f)
        for (k in 0..13) { p.color = withAlpha(Color.WHITE, if (k % 3 == 0) 26 else 14); c.drawCircle(cx, cy, rr * (0.52f + 0.033f * k), p) }
        // two soft highlights of the song colour that sweep over the grooves
        p.style = Paint.Style.FILL
        p.shader = SweepGradient(cx, cy, intArrayOf(Color.TRANSPARENT, withAlpha(accent, 105), Color.TRANSPARENT, Color.TRANSPARENT, withAlpha(Color.WHITE, 55), Color.TRANSPARENT, Color.TRANSPARENT), null)
        val ring = Path().apply { addCircle(cx, cy, rr, Path.Direction.CW); addCircle(cx, cy, rr * 0.5f, Path.Direction.CCW) }
        c.drawPath(ring, p)
        p.shader = null
        // label: the cover, round
        val lr = rr * 0.46f
        val lab = if (src != null) cover(src, (lr * 2f).toInt().coerceAtLeast(2), 0.5f) else placeholder((lr * 2f).toInt().coerceAtLeast(2), accent, 0.5f)
        c.drawBitmap(lab, cx - lr, cy - lr, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = s * 0.008f; p.color = withAlpha(Color.WHITE, 70); c.drawCircle(cx, cy, lr, p)
        p.style = Paint.Style.FILL; p.color = INK; c.drawCircle(cx, cy, s * 0.022f, p)
        p.color = withAlpha(Color.WHITE, 90); c.drawCircle(cx - s * 0.006f, cy - s * 0.006f, s * 0.007f, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = s * 0.006f; p.color = withAlpha(Color.WHITE, 60); c.drawCircle(cx, cy, rr, p)
        // tonearm: pivot top-right; the needle's spot on the record gives the arm its length, and resting is that angle swung outward
        val px0 = 0.90f * s; val py0 = 0.13f * s
        val nx = cx + 0.26f * s * cos(-1.0f); val ny = cy + 0.26f * s * sin(-1.0f)
        val len = sqrt((nx - px0) * (nx - px0) + (ny - py0) * (ny - py0))
        val onAngle = atan2(ny - py0, nx - px0)
        val ang = if (playing) onAngle else onAngle - 1.08f
        val ex = px0 + len * cos(ang); val ey = py0 + len * sin(ang)
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = s * 0.026f; p.color = withAlpha(Color.BLACK, 70)
        c.drawLine(px0 + s * 0.008f, py0 + s * 0.012f, ex + s * 0.008f, ey + s * 0.012f, p)            // shadow
        p.strokeWidth = s * 0.02f; p.color = Color.parseColor("#FFD9DDEA")
        c.drawLine(px0 - cos(ang) * s * 0.07f, py0 - sin(ang) * s * 0.07f, ex, ey, p)               // arm with its counterweight stub
        p.strokeWidth = s * 0.042f; p.color = Color.parseColor("#FFEEF0F7")
        c.drawLine(ex - cos(ang) * s * 0.06f, ey - sin(ang) * s * 0.06f, ex, ey, p)                 // head shell
        p.style = Paint.Style.FILL; p.color = Color.parseColor("#FF2A2E3D"); c.drawCircle(px0, py0, s * 0.055f, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = s * 0.012f; p.color = Color.parseColor("#FFD9DDEA"); c.drawCircle(px0, py0, s * 0.055f, p)
        if (playing) { p.style = Paint.Style.FILL; p.color = accent; c.drawCircle(ex, ey, s * 0.014f, p) }
        return out
    }
}
