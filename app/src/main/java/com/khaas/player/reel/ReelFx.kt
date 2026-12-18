package com.khaas.player.reel

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Rect
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The shared effects library. Templates compose these primitives; none of them allocate per frame once warmed up.
 * One [Fx] belongs to the drawing (main) thread. Shaders are unit-sized and positioned with the canvas matrix, so one
 * cached shader serves every size and position. Caches are small and bounded.
 */
class Fx {
    @PublishedApi internal val p = Paint(Paint.ANTI_ALIAS_FLAG)
    /** Text paint. Templates set typeface / spacing / colour through [text] and then draw with the helpers below. */
    @PublishedApi internal val tp = Paint(Paint.ANTI_ALIAS_FLAG)
    val textPaint: Paint get() = tp
    private val rc = RectF()
    /** When true, skip the costliest full-screen texture layers and thin particle fields. */
    var lite: Boolean = false
    /** Reused path for template geometry; the Canvas thread owns this Fx instance. */
    val path = Path()
    private val meshPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    private val glowCache = HashMap<Int, RadialGradient>()
    private val raysCache = HashMap<Int, SweepGradient>()
    private val linCache = HashMap<Long, LinearGradient>()
    private val dashCache = HashMap<Int, DashPathEffect>()
    private var vignetteShader: RadialGradient? = null
    private var scanShader: BitmapShader? = null
    private var grainShader: BitmapShader? = null
    private var dotShader: BitmapShader? = null

    fun clearCaches() {
        glowCache.clear(); raysCache.clear(); linCache.clear(); dashCache.clear()
        vignetteShader = null; scanShader = null; grainShader = null; dotShader = null
        p.shader = null; p.pathEffect = null; p.blendMode = BlendMode.SRC_OVER
        tp.shader = null
    }

    // ------------------------------------------------------------------ paint helpers
    private fun fillPaint(color: Int, alpha: Float) {
        p.shader = null; p.pathEffect = null; p.style = Paint.Style.FILL
        p.blendMode = BlendMode.SRC_OVER
        p.color = Col.withAlpha(color, alpha * (Col.a(color) / 255f))
    }
    private fun strokePaint(color: Int, alpha: Float, sw: Float, round: Boolean = false) {
        p.shader = null; p.pathEffect = null; p.style = Paint.Style.STROKE
        p.blendMode = BlendMode.SRC_OVER
        p.strokeWidth = sw
        p.strokeCap = if (round) Paint.Cap.ROUND else Paint.Cap.BUTT
        p.color = Col.withAlpha(color, alpha * (Col.a(color) / 255f))
    }

    // ------------------------------------------------------------------ shapes
    fun fill(c: Canvas, color: Int) { c.drawColor(color) }
    fun rect(c: Canvas, l: Float, t: Float, r: Float, b: Float, color: Int, alpha: Float = 1f) {
        if (alpha <= 0.002f || r <= l || b <= t) return
        fillPaint(color, alpha); c.drawRect(l, t, r, b, p)
    }
    fun rrect(c: Canvas, l: Float, t: Float, r: Float, b: Float, rad: Float, color: Int, alpha: Float = 1f) {
        if (alpha <= 0.002f || r <= l || b <= t) return
        fillPaint(color, alpha); rc.set(l, t, r, b); c.drawRoundRect(rc, rad, rad, p)
    }
    fun dot(c: Canvas, x: Float, y: Float, r: Float, color: Int, alpha: Float = 1f) {
        if (alpha <= 0.002f || r <= 0.2f) return
        fillPaint(color, alpha); c.drawCircle(x, y, r, p)
    }
    fun ring(c: Canvas, x: Float, y: Float, r: Float, sw: Float, color: Int, alpha: Float = 1f) {
        if (alpha <= 0.002f || r <= 0.5f) return
        strokePaint(color, alpha, sw); c.drawCircle(x, y, r, p)
    }
    fun arc(c: Canvas, x: Float, y: Float, r: Float, startDeg: Float, sweepDeg: Float, sw: Float, color: Int, alpha: Float = 1f) {
        if (alpha <= 0.002f || r <= 0.5f || sweepDeg == 0f) return
        strokePaint(color, alpha, sw, round = true); rc.set(x - r, y - r, x + r, y + r)
        c.drawArc(rc, startDeg, sweepDeg, false, p)
    }
    fun line(c: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, sw: Float, color: Int, alpha: Float = 1f) {
        if (alpha <= 0.002f) return
        strokePaint(color, alpha, sw); c.drawLine(x1, y1, x2, y2, p)
    }
    /** A dashed circle that turns: the dash pattern is fixed and the canvas is rotated. */
    fun dashRing(c: Canvas, x: Float, y: Float, r: Float, sw: Float, on: Float, off: Float, rotDeg: Float, color: Int, alpha: Float = 1f) {
        if (alpha <= 0.002f || r <= 0.5f) return
        strokePaint(color, alpha, sw)
        val key = (on * 8f).toInt() * 4099 + (off * 8f).toInt()
        var d = dashCache[key]
        if (d == null) { if (dashCache.size > 24) dashCache.clear(); d = DashPathEffect(floatArrayOf(on, off), 0f); dashCache[key] = d }
        p.pathEffect = d
        c.save(); c.rotate(rotDeg, x, y); c.drawCircle(x, y, r, p); c.restore()
        p.pathEffect = null
    }
    /** Radial pattern: [levels] (0..1) become bars around a circle. */
    fun radialBars(c: Canvas, x: Float, y: Float, r0: Float, maxLen: Float, levels: FloatArray, rotDeg: Float, sw: Float, color: Int, alpha: Float = 1f) {
        val n = levels.size
        if (n == 0 || alpha <= 0.002f) return
        strokePaint(color, alpha, sw, round = true)
        c.save(); c.rotate(rotDeg, x, y)
        for (i in 0 until n) {
            val a = (i.toFloat() / n) * 6.2831855f
            val cs = kotlin.math.cos(a); val sn = sin(a)
            val l = maxLen * Ease.clamp01(levels[i]) + sw
            c.drawLine(x + cs * r0, y + sn * r0, x + cs * (r0 + l), y + sn * (r0 + l), p)
        }
        c.restore()
    }

    // ------------------------------------------------------------------ geometry helpers for physics / cloth templates
    fun oval(c: Canvas, l: Float, t: Float, r: Float, b: Float, color: Int, alpha: Float = 1f) {
        if (alpha <= 0.002f || r <= l || b <= t) return
        fillPaint(color, alpha); rc.set(l, t, r, b); c.drawOval(rc, p)
    }

    fun fillPath(c: Canvas, color: Int, alpha: Float) {
        if (alpha <= 0.002f) return
        fillPaint(color, alpha); c.drawPath(path, p)
    }

    fun strokePath(c: Canvas, color: Int, alpha: Float, sw: Float) {
        if (alpha <= 0.002f || sw <= 0f) return
        strokePaint(color, alpha, sw, round = true); c.drawPath(path, p)
    }

    /** Draw many round points in a single Canvas call. count is the number of x/y pairs. */
    fun points(c: Canvas, pts: FloatArray, count: Int, size: Float, color: Int, alpha: Float, add: Boolean = false) {
        val pairs = count.coerceIn(0, pts.size / 2)
        if (pairs == 0 || alpha <= 0.002f || size <= 0.2f) return
        p.shader = null; p.pathEffect = null; p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = size
        p.blendMode = if (add) BlendMode.PLUS else BlendMode.SRC_OVER
        p.color = Col.withAlpha(color, alpha * (Col.a(color) / 255f))
        try { c.drawPoints(pts, 0, pairs * 2, p) } finally { p.blendMode = BlendMode.SRC_OVER }
    }

    /** Draw a bitmap over a deformable (cols+1) x (rows+1) mesh. */
    fun mesh(c: Canvas, bmp: Bitmap, cols: Int, rows: Int, verts: FloatArray, colors: IntArray?) {
        if (bmp.isRecycled || cols <= 0 || rows <= 0 || verts.size < (cols + 1) * (rows + 1) * 2) return
        c.drawBitmapMesh(bmp, cols, rows, verts, 0, colors, 0, meshPaint)
    }

    // ------------------------------------------------------------------ lighting
    private fun glowShader(color: Int): RadialGradient {
        val rgb = color and 0x00FFFFFF
        var s = glowCache[rgb]
        if (s == null) {
            if (glowCache.size > 40) glowCache.clear()
            s = RadialGradient(
                0f, 0f, 1f,
                intArrayOf(rgb or (255 shl 24), rgb or (140 shl 24), rgb or (34 shl 24), rgb),
                floatArrayOf(0f, 0.32f, 0.7f, 1f), Shader.TileMode.CLAMP
            )
            glowCache[rgb] = s
        }
        return s
    }

    /** Soft radial light. [add] blends additively (real light) instead of painting over. */
    fun glow(c: Canvas, x: Float, y: Float, r: Float, color: Int, alpha: Float, add: Boolean = false) {
        if (alpha <= 0.003f || r <= 1f) return
        p.shader = glowShader(color); p.pathEffect = null; p.style = Paint.Style.FILL
        p.blendMode = if (add) BlendMode.PLUS else BlendMode.SRC_OVER
        p.color = Col.withAlpha(0xFFFFFFFF.toInt(), alpha)
        c.save(); c.translate(x, y); c.scale(r, r); c.drawCircle(0f, 0f, 1f, p); c.restore()
        p.shader = null; p.blendMode = BlendMode.SRC_OVER
    }

    /** A light bloom: tight bright core plus a wide soft halo. */
    fun bloom(c: Canvas, x: Float, y: Float, r: Float, color: Int, alpha: Float) {
        glow(c, x, y, r, color, alpha * 0.55f, add = true)
        glow(c, x, y, r * 0.38f, Col.mix(color, 0xFFFFFFFF.toInt(), 0.55f), alpha, add = true)
    }

    private fun raysShader(color: Int): SweepGradient {
        val rgb = color and 0x00FFFFFF
        var s = raysCache[rgb]
        if (s == null) {
            if (raysCache.size > 12) raysCache.clear()
            val n = 9
            val cols = IntArray(n * 4); val pos = FloatArray(n * 4)
            for (i in 0 until n) {
                val base = i.toFloat() / n
                val a = (60 + 150 * Rng.f(77, i)).toInt()
                cols[i * 4] = rgb; cols[i * 4 + 1] = rgb; cols[i * 4 + 2] = rgb or (a shl 24); cols[i * 4 + 3] = rgb
                pos[i * 4] = base; pos[i * 4 + 1] = base + 0.28f / n; pos[i * 4 + 2] = base + 0.52f / n; pos[i * 4 + 3] = base + 0.78f / n
            }
            s = SweepGradient(0f, 0f, cols, pos)
            raysCache[rgb] = s
        }
        return s
    }

    /** Light rays fanning out of (x, y); [deg] turns them. Keep alpha low and put a glow on top. */
    fun rays(c: Canvas, x: Float, y: Float, len: Float, deg: Float, color: Int, alpha: Float) {
        if (alpha <= 0.003f || lite) return
        p.shader = raysShader(color); p.pathEffect = null; p.style = Paint.Style.FILL
        p.blendMode = BlendMode.PLUS
        p.color = Col.withAlpha(0xFFFFFFFF.toInt(), alpha)
        c.save(); c.translate(x, y); c.rotate(deg); c.drawCircle(0f, 0f, len, p); c.restore()
        p.shader = null; p.blendMode = BlendMode.SRC_OVER
    }

    fun vGradient(c: Canvas, w: Float, h: Float, top: Int, bottom: Int) {
        val key = ((top.toLong() and 0xFFFFFFFFL) * 31L + (bottom.toLong() and 0xFFFFFFFFL)) * 31L + h.toLong()
        var g = linCache[key]
        if (g == null) {
            if (linCache.size > 24) linCache.clear()
            g = LinearGradient(0f, 0f, 0f, h, top, bottom, Shader.TileMode.CLAMP)
            linCache[key] = g
        }
        p.shader = g; p.style = Paint.Style.FILL; p.blendMode = BlendMode.SRC_OVER; p.color = 0xFFFFFFFF.toInt()
        c.drawRect(0f, 0f, w, h, p)
        p.shader = null
    }

    fun vignette(c: Canvas, w: Float, h: Float, alpha: Float) {
        if (alpha <= 0.003f || lite) return
        var s = vignetteShader
        if (s == null) {
            s = RadialGradient(0f, 0f, 1f, intArrayOf(0x00000000, 0x00000000, 0xE6000000.toInt()), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
            vignetteShader = s
        }
        p.shader = s; p.style = Paint.Style.FILL; p.blendMode = BlendMode.SRC_OVER
        p.color = Col.withAlpha(0xFFFFFFFF.toInt(), alpha)
        c.save(); c.translate(w / 2f, h / 2f); c.scale(w * 0.72f, h * 0.72f)
        c.drawRect(-0.75f, -0.75f, 0.75f, 0.75f, p)
        c.restore(); p.shader = null
    }

    // ------------------------------------------------------------------ texture overlays (tiny cached tiles)
    fun scanlines(c: Canvas, w: Float, h: Float, alpha: Float, dp: Float, scroll: Float = 0f) {
        if (alpha <= 0.003f || lite) return
        var s = scanShader
        if (s == null) {
            val b = Bitmap.createBitmap(1, 4, Bitmap.Config.ARGB_8888)
            b.setPixel(0, 0, 0); b.setPixel(0, 1, 0); b.setPixel(0, 2, 0); b.setPixel(0, 3, 0xB0000000.toInt())
            s = BitmapShader(b, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT); scanShader = s
        }
        val k = max(1f, dp * 0.7f)
        p.shader = s; p.style = Paint.Style.FILL; p.blendMode = BlendMode.SRC_OVER
        p.color = Col.withAlpha(0xFFFFFFFF.toInt(), alpha)
        c.save(); c.scale(k, k); c.translate(0f, scroll % 4f)
        c.drawRect(0f, -4f, w / k, h / k, p)
        c.restore(); p.shader = null
    }

    /** Film grain: one 96px noise tile jumped to a random place each call. */
    fun grain(c: Canvas, w: Float, h: Float, alpha: Float, frame: Int) {
        if (alpha <= 0.003f || lite) return
        var s = grainShader
        if (s == null) {
            val n = 96
            val px = IntArray(n * n)
            val rnd = java.util.Random(1234L)
            for (i in px.indices) { val g = rnd.nextInt(256); px[i] = (g shl 24) or (0xFFFFFF) }
            val b = Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888)
            s = BitmapShader(b, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT); grainShader = s
        }
        p.shader = s; p.style = Paint.Style.FILL; p.blendMode = BlendMode.SRC_OVER
        p.color = Col.withAlpha(0xFFFFFFFF.toInt(), alpha)
        c.save(); c.translate(Rng.f(5, frame) * 96f, Rng.f(6, frame) * 96f)
        c.drawRect(-96f, -96f, w + 96f, h + 96f, p)
        c.restore(); p.shader = null
    }

    /** Halftone newsprint dots. */
    fun halftone(c: Canvas, w: Float, h: Float, alpha: Float, dp: Float) {
        if (alpha <= 0.003f || lite) return
        var s = dotShader
        if (s == null) {
            val b = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
            val cv = Canvas(b)
            val pp = Paint(Paint.ANTI_ALIAS_FLAG); pp.color = 0xFF000000.toInt()
            cv.drawCircle(2f, 2f, 1.1f, pp); cv.drawCircle(6f, 6f, 1.1f, pp)
            s = BitmapShader(b, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT); dotShader = s
        }
        val k = max(1f, dp * 0.8f)
        p.shader = s; p.style = Paint.Style.FILL; p.blendMode = BlendMode.SRC_OVER
        p.color = Col.withAlpha(0xFFFFFFFF.toInt(), alpha)
        c.save(); c.scale(k, k); c.drawRect(0f, 0f, w / k, h / k, p); c.restore(); p.shader = null
    }

    // ------------------------------------------------------------------ photo (newsprint cover)
    private val photoPaint: Paint by lazy {
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            val cm = ColorMatrix(); cm.setSaturation(0f)
            cm.postConcat(ColorMatrix(floatArrayOf(1.3f, 0f, 0f, 0f, -34f, 0f, 1.3f, 0f, 0f, -34f, 0f, 0f, 1.3f, 0f, -34f, 0f, 0f, 0f, 1f, 0f)))
            colorFilter = ColorMatrixColorFilter(cm)
        }
    }
    private val srcR = Rect()
    private val dstR = RectF()
    /** Black-and-white, high-contrast, centre-cropped picture (the cover art as a press photo). */
    fun photo(c: Canvas, bmp: Bitmap?, l: Float, t: Float, r: Float, b: Float, alpha: Float) {
        if (bmp == null || bmp.isRecycled || r <= l || b <= t || alpha <= 0.003f) return
        val target = (r - l) / (b - t)
        val bw = bmp.width.toFloat(); val bh = bmp.height.toFloat()
        if (bw / bh > target) { val cw = bh * target; val sx = (bw - cw) / 2f; srcR.set(sx.toInt(), 0, (sx + cw).toInt(), bh.toInt()) }
        else { val ch = bw / target; val sy = (bh - ch) / 2f; srcR.set(0, sy.toInt(), bw.toInt(), (sy + ch).toInt()) }
        dstR.set(l, t, r, b)
        photoPaint.alpha = (alpha * 255f).toInt().coerceIn(0, 255)
        c.drawBitmap(bmp, srcR, dstR, photoPaint)
    }

    // ------------------------------------------------------------------ particles
    /** Floating particles, fully deterministic from [clock]. */
    fun particles(
        c: Canvas, w: Float, h: Float, n: Int, seed: Int, clock: Float, color: Int, alpha: Float,
        rMin: Float, rMax: Float, riseY: Float = 0.02f, driftX: Float = 0.01f
    ) {
        if (alpha <= 0.003f) return
        val count = if (lite) max(1, n / 2) else n
        for (i in 0 until count) {
            val depth = Rng.f(seed, i * 3 + 2)
            val r = Ease.lerp(rMin, rMax, depth)
            val x = Rng.frac(Rng.f(seed, i * 3) + clock * driftX * (0.4f + depth) + sin(clock * 0.3f + i) * 0.015f) * w
            val y = Rng.frac(Rng.f(seed, i * 3 + 1) - clock * riseY * (0.4f + depth)) * h
            val tw = 0.45f + 0.55f * sin(clock * 1.4f + i * 1.7f) * 0.5f + 0.275f
            dot(c, x, y, r, color, alpha * tw * (0.4f + 0.6f * depth))
        }
    }

    /** Short bursts of digital noise: small random rectangles. */
    fun noiseBlocks(c: Canvas, w: Float, h: Float, n: Int, seed: Int, frame: Int, color: Int, alpha: Float, maxW: Float, maxH: Float) {
        if (alpha <= 0.003f) return
        for (i in 0 until n) {
            val s = seed + frame * 13
            val x = Rng.f(s, i * 4) * w; val y = Rng.f(s, i * 4 + 1) * h
            val bw = 4f + Rng.f(s, i * 4 + 2) * maxW; val bh = 2f + Rng.f(s, i * 4 + 3) * maxH
            rect(c, x, y, min(w, x + bw), min(h, y + bh), color, alpha * (0.4f + 0.6f * Rng.f(s, i + 99)))
        }
    }

    // ------------------------------------------------------------------ motion
    /** Camera-like transform: zoom, pan and a little rotation about the screen centre. Wrap in save()/restore(). */
    fun camera(c: Canvas, w: Float, h: Float, zoom: Float, panX: Float, panY: Float, rotDeg: Float) {
        c.translate(w / 2f + panX, h / 2f + panY)
        if (rotDeg != 0f) c.rotate(rotDeg)
        c.scale(zoom, zoom)
        c.translate(-w / 2f, -h / 2f)
    }

    /** Directional wipe: 0 = left to right, 1 = right to left, 2 = top down, 3 = bottom up. */
    inline fun wipe(c: Canvas, l: Float, t: Float, r: Float, b: Float, dir: Int, prog: Float, draw: () -> Unit) {
        val k = Ease.clamp01(prog)
        if (k <= 0f) return
        c.save()
        when (dir) {
            0 -> c.clipRect(l, t, l + (r - l) * k, b)
            1 -> c.clipRect(r - (r - l) * k, t, r, b)
            2 -> c.clipRect(l, t, r, t + (b - t) * k)
            else -> c.clipRect(l, b - (b - t) * k, r, b)
        }
        draw()
        c.restore()
    }

    // ------------------------------------------------------------------ typography
    /** Sets the text paint. Drawing helpers below use it. */
    fun text(face: Typeface, spacingEm: Float, color: Int, alpha: Float = 1f) {
        tp.typeface = face; tp.letterSpacing = spacingEm; tp.style = Paint.Style.FILL; tp.strokeWidth = 0f
        tp.shader = null; tp.blendMode = BlendMode.SRC_OVER
        tp.color = Col.withAlpha(color, alpha * (Col.a(color) / 255f))
    }
    fun textColor(color: Int, alpha: Float = 1f) { tp.color = Col.withAlpha(color, alpha * (Col.a(color) / 255f)) }
    fun outline(sw: Float) { tp.style = Paint.Style.STROKE; tp.strokeWidth = sw }
    fun filled() { tp.style = Paint.Style.FILL; tp.strokeWidth = 0f }
    fun shadow(radius: Float, color: Int) { tp.setShadowLayer(radius, 0f, 0f, color) }
    fun noShadow() { tp.clearShadowLayer() }

    fun word(c: Canvas, w: PlacedWord, dx: Float = 0f, dy: Float = 0f) {
        tp.textSize = w.size
        c.drawText(w.text, w.x + dx, w.y + dy, tp)
    }
    fun cluster(c: Canvas, w: PlacedWord, i: Int, dx: Float = 0f, dy: Float = 0f) {
        tp.textSize = w.size
        c.drawText(w.text, w.bounds[i], w.bounds[i + 1], w.x + w.cuts[i] + dx, w.y + dy, tp)
    }
    fun block(c: Canvas, b: Block, dx: Float = 0f, dy: Float = 0f) {
        for (w in b.words) word(c, w, dx, dy)
    }
    /** Draws one word scaled / rotated about its own centre (kinetic punches, stamps). */
    fun wordXf(c: Canvas, w: PlacedWord, sx: Float, sy: Float, rotDeg: Float, dx: Float, dy: Float) {
        c.save()
        c.translate(w.cx + dx, w.cy + dy)
        if (rotDeg != 0f) c.rotate(rotDeg)
        c.scale(sx, sy)
        c.translate(-w.cx, -w.cy)
        word(c, w)
        c.restore()
    }
    fun wordRect(w: PlacedWord, out: RectF): RectF { out.set(w.x, w.top, w.x + w.w, w.bottom); return out }

    // ------------------------------------------------------------------ glitch
    fun bandY(top: Float, bottom: Float, seed: Int, k: Int): Float = top + (bottom - top) * Rng.f(seed, k * 2)
    fun bandH(top: Float, bottom: Float, seed: Int, k: Int): Float = (bottom - top) * (0.05f + 0.16f * Rng.f(seed, k * 2 + 1))

    /** Chromatic aberration / RGB channel separation. [draw] receives the pure channel colour; draw with it, additively blended. */
    inline fun rgbSplit(c: Canvas, ox: Float, oy: Float, draw: (Int) -> Unit) {
        tp.blendMode = BlendMode.PLUS
        c.save(); c.translate(-ox, -oy); draw(0xFFFF0000.toInt()); c.restore()
        draw(0xFF00FF00.toInt())
        c.save(); c.translate(ox, oy); draw(0xFF0000FF.toInt()); c.restore()
        tp.blendMode = BlendMode.SRC_OVER
    }

    /** Horizontal glitch displacement: [n] random horizontal bands are cut out and drawn shifted. */
    inline fun slices(c: Canvas, w: Float, top: Float, bottom: Float, n: Int, maxDx: Float, seed: Int, draw: () -> Unit) {
        if (n <= 0 || maxDx == 0f) { draw(); return }
        c.save()
        for (k in 0 until n) { val y = bandY(top, bottom, seed, k); c.clipOutRect(0f, y, w, y + bandH(top, bottom, seed, k)) }
        draw()
        c.restore()
        for (k in 0 until n) {
            val y = bandY(top, bottom, seed, k)
            c.save(); c.clipRect(0f, y, w, y + bandH(top, bottom, seed, k)); c.translate(Rng.s(seed, k + 91) * maxDx, 0f)
            draw()
            c.restore()
        }
    }

    /** Pixel fragmentation: [n] random rectangles inside the box are lifted out and nudged. */
    inline fun fragments(c: Canvas, l: Float, t: Float, r: Float, b: Float, n: Int, amount: Float, seed: Int, draw: () -> Unit) {
        if (n <= 0 || amount == 0f) { draw(); return }
        c.save()
        for (k in 0 until n) c.clipOutRect(frag(l, t, r, b, seed, k, 0), frag(l, t, r, b, seed, k, 1), frag(l, t, r, b, seed, k, 2), frag(l, t, r, b, seed, k, 3))
        draw()
        c.restore()
        for (k in 0 until n) {
            c.save()
            c.clipRect(frag(l, t, r, b, seed, k, 0), frag(l, t, r, b, seed, k, 1), frag(l, t, r, b, seed, k, 2), frag(l, t, r, b, seed, k, 3))
            c.translate(Rng.s(seed, k + 301) * amount, Rng.s(seed, k + 407) * amount * 0.5f)
            draw()
            c.restore()
        }
    }
    fun frag(l: Float, t: Float, r: Float, b: Float, seed: Int, k: Int, i: Int): Float {
        val x0 = l + (r - l) * Rng.f(seed + 7, k * 4); val y0 = t + (b - t) * Rng.f(seed + 7, k * 4 + 1)
        val x1 = min(r, x0 + (r - l) * (0.06f + 0.18f * Rng.f(seed + 7, k * 4 + 2)))
        val y1 = min(b, y0 + (b - t) * (0.12f + 0.3f * Rng.f(seed + 7, k * 4 + 3)))
        return when (i) { 0 -> x0; 1 -> y0; 2 -> x1; else -> y1 }
    }

    /** Text duplication and echo: [draw] is called once per ghost with its alpha, farthest first. */
    inline fun echo(c: Canvas, n: Int, dx: Float, dy: Float, a0: Float, draw: (Float) -> Unit) {
        for (k in n downTo 1) {
            c.save(); c.translate(dx * k, dy * k)
            draw(a0 * (1f - k.toFloat() / (n + 1)))
            c.restore()
        }
    }
}
