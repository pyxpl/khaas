package com.khaas.player.reel

import android.graphics.*
import kotlin.math.*

private const val W = -1
private val CHALK = 0xFFF1F5E9.toInt()
private val SPRAY = intArrayOf(0xFFFF4FA3.toInt(), 0xFF4DE1FF.toInt(), 0xFFFFE14D.toInt(), 0xFF7CFF6B.toInt())

/** Shared base: one centred word block, and art that is baked to storage once. */
abstract class StoryEdit(id: String, label: String, tag: String, a: Int, b: Int) : ReelTemplate(id, label, tag, a, b) {
    override val bgColor = b
    protected val pen = newPen()
    private val box = RectF()
    override fun compose(b: Beat, e: Env): Comp {
        val toks = TU.toks(b, true)
        val main = ReelLayout.stack(ReelLayout.paint(Faces.black, 0f), toks, e.box(0.12f, 0.24f, 0.88f, 0.58f), floatArrayOf(1f, 0.9f), intArrayOf(Al.C), 5, e.m * 0.15f, 0.98f, 0.5f, !b.complex)
        return Comp(arrayOf(main), KX.starts(toks), b.seed)
    }
    override fun background(f: Frame) {}
    override fun idle(f: Frame) { scene(f, false) }
    override fun foreground(f: Frame) { scene(f, true) }
    abstract fun scene(f: Frame, text: Boolean)

    protected fun art(f: Frame, key: String, draw: (Canvas) -> Unit) {
        val bmp = Baked.get(key, 720, 1280, draw)
        box.set(0f, 0f, f.w, f.h)
        pen.style = Paint.Style.FILL; pen.color = W
        if (bmp != null) f.c.drawBitmap(bmp, null, box, pen)
        else { f.c.save(); f.c.scale(f.w / 720f, f.h / 1280f); draw(f.c); f.c.restore() }
    }
    protected fun line(f: Frame, color: Int, width: Float, vararg p: Float) = scribble(f.c, pen, p, 0, false, 0, color, width)
}

private fun rect(c: Canvas, p: Paint, l: Float, t: Float, r: Float, b: Float, fill: Int, ink: Int = fill) =
    scribble(c, p, floatArrayOf(l, t, r, t, r, b, l, b), 0, true, fill, ink, 5f)

class ChalkboardTemplate : StoryEdit("CHALK", "Chalkboard Classroom", "A hand chalks each word, a duster wipes it away", CHALK, 0xFF1F4A38.toInt()) {
    private fun board(c: Canvas, v: Int) {
        val p = newPen()
        c.drawColor(0xFF1F4A38.toInt())
        p.style = Paint.Style.STROKE; p.strokeWidth = 46f; p.color = 0xFF8A5A32.toInt(); c.drawRect(23f, 23f, 697f, 1180f, p)
        rect(c, p, 0f, 1180f, 720f, 1280f, 0xFF6E4527.toInt())
        rect(c, p, 90f, 1165f, 170f, 1185f, CHALK)
        fun s(vararg q: Float) = scribble(c, p, q, v, false, 0, 0x99F1F5E9.toInt(), 4f)
        // corner sketches: star, music note, sun or house
        s(90f, 180f, 120f, 90f, 150f, 180f, 75f, 125f, 165f, 125f, 90f, 180f)
        s(600f, 170f, 600f, 80f, 650f, 100f); s(600f, 170f, 575f, 160f, 570f, 180f, 600f, 170f)
        if (v == 0) { s(80f, 1100f, 80f, 1030f, 130f, 990f, 180f, 1030f, 180f, 1100f, 80f, 1100f) }
        else { s(600f, 1030f, 640f, 1050f, 630f, 1095f, 585f, 1095f, 570f, 1050f, 600f, 1030f); for (k in 0..7) s(605f + cos(k * 0.785f) * 55f, 1065f + sin(k * 0.785f) * 55f, 605f + cos(k * 0.785f) * 80f, 1065f + sin(k * 0.785f) * 80f) }
    }

    override fun scene(f: Frame, text: Boolean) {
        val v = if (f.active) Math.floorMod(f.beat.index, 2) else 0
        art(f, "board_$v") { board(it, v) }
        if (!text || f.comp === Comp.NONE) return
        val c = f.c; val w = f.w; val u = w / 720f
        val dur = (f.beat.holdEndMs - f.beat.startMs).toFloat()
        val wipe = ((f.t - (dur - 380f)) / 380f).coerceIn(0f, 1f)
        var hx = -1f; var hy = 0f
        c.save(); c.clipRect(wipe * w, 0f, w, f.h)
        val words = f.comp.b(0).words
        for (i in words.indices) {
            val wd = words[i]; val k = (KX.age(f, i) / 320f).coerceAtMost(1f)
            if (k <= 0f) continue
            c.save(); c.clipRect(wd.x, wd.top - 20f * u, wd.x + wd.w * k + 4f * u, wd.bottom + 20f * u)
            f.fx.text(Faces.serifItalic, 0f, CHALK, 0.95f); f.fx.word(c, wd)
            c.restore()
            if (k < 1f) { hx = wd.x + wd.w * k; hy = wd.bottom }
        }
        c.restore()
        if (hx >= 0f) { // the writing hand
            line(f, CHALK, 12f * u, hx, hy, hx + 30f * u, hy + 40f * u)
            scribble(c, pen, floatArrayOf(hx + 18f * u, hy + 24f * u, hx + 70f * u, hy + 40f * u, hx + 150f * u, hy + 170f * u, hx + 90f * u, hy + 200f * u, hx + 20f * u, hy + 80f * u), (f.clock * 8f).toInt() % 3, true, 0xFFE8B48C.toInt(), 0xFF5A3423.toInt(), 4f * u)
        }
        if (wipe > 0f && wipe < 1f) rect(c, pen, wipe * w - 60f * u, f.h * 0.34f + sin(wipe * 19f) * f.h * 0.08f, wipe * w + 60f * u, f.h * 0.46f + sin(wipe * 19f) * f.h * 0.08f, 0xFFC9A26B.toInt(), 0xFF4A3018.toInt())
    }
}

class GraffitiTemplate : StoryEdit("GRAFFITI", "Street Wall Graffiti", "Walk past a wall as each word gets sprayed", SPRAY[0], 0xFF5B3434.toInt()) {
    private fun bricks(c: Canvas) {
        val p = newPen()
        c.drawColor(0xFF3A2626.toInt())
        for (row in 0 until 20) for (col in -1..6) {
            val x = col * 120f + (row % 2) * 60f; val y = row * 58f
            p.color = if (Rng.f(row, col + 2) > 0.5f) 0xFF6B3D38.toInt() else 0xFF5B3434.toInt()
            c.drawRect(x + 4f, y + 4f, x + 118f, y + 55f, p)
        }
        rect(c, p, -10f, 1130f, 730f, 1290f, 0xFF2B2B31.toInt())
    }

    override fun scene(f: Frame, text: Boolean) {
        val c = f.c; val w = f.w; val h = f.h
        val enter = if (f.active) Ease.outCubic(f.seg(0f, 650f)) else 1f
        val walk = (f.clock * w * 0.08f) % w
        c.save(); c.translate(-walk, sin(f.clock * 7f) * f.dp * 2f); art(f, "wall") { bricks(it) }; c.translate(w, 0f); art(f, "wall") { bricks(it) }; c.restore()
        if (!text || f.comp === Comp.NONE) return
        val mural = f.beat.chorus
        c.save(); c.translate((1f - enter) * w, 0f)
        if (mural) {
            for (k in 0 until 12) f.fx.dot(c, w * (0.15f + 0.7f * Rng.f(7, k)), h * (0.22f + 0.36f * Rng.f(8, k)), w * (0.08f + 0.09f * Rng.f(9, k)), SPRAY[k % 4], 0.28f)
            c.scale(1.12f, 1.12f, w / 2f, h * 0.41f)
        }
        val words = f.comp.b(0).words
        for (i in words.indices) {
            val wd = words[i]; val k = ((KX.age(f, i) + 220f) / 300f).coerceIn(0f, 1f)
            if (k <= 0f) continue
            val col = SPRAY[(f.beat.index + if (mural) i else 0).mod(4)]
            if (k < 1f) for (n in 0 until 24) f.fx.dot(c, wd.x + wd.w * k + (Rng.f(i, n) - 0.5f) * f.dp * 50f, wd.top + (wd.bottom - wd.top) * Rng.f(n, i), f.dp * 2f, col, 0.7f)
            c.save(); c.clipRect(wd.x - 30f, wd.top - 40f, wd.x + wd.w * k + 8f, wd.bottom + 40f)
            f.fx.shadow(f.dp * 9f, 0xFF000000.toInt()); f.fx.text(Faces.black, 0f, col, 1f); f.fx.word(c, wd); f.fx.noShadow()
            c.restore()
        }
        c.restore()
    }
}
