package com.khaas.player.reel

import android.content.res.AssetManager
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import java.text.BreakIterator
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

object Al { const val L = 0; const val C = 1; const val R = 2 }

/** Typefaces used by templates. System families only (plus the bundled Monaspace Radon Bold for the mono looks), created once. */
object Faces {
    val black: Typeface by lazy { Typeface.create("sans-serif-black", Typeface.NORMAL) }
    val condensed: Typeface by lazy { Typeface.create("sans-serif-condensed", Typeface.BOLD) }
    val medium: Typeface by lazy { Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    val regular: Typeface by lazy { Typeface.create("sans-serif", Typeface.NORMAL) }
    val light: Typeface by lazy { Typeface.create("sans-serif-light", Typeface.NORMAL) }
    val thin: Typeface by lazy { Typeface.create("sans-serif-thin", Typeface.NORMAL) }
    val serif: Typeface by lazy { Typeface.create(Typeface.SERIF, Typeface.NORMAL) }
    val serifBold: Typeface by lazy { Typeface.create(Typeface.SERIF, Typeface.BOLD) }
    val serifItalic: Typeface by lazy { Typeface.create(Typeface.SERIF, Typeface.ITALIC) }
    val serifBlack: Typeface by lazy { Typeface.create(Typeface.SERIF, 900, false) }
    @Volatile private var monoFace: Typeface? = null
    @Volatile private var monoMed: Typeface? = null
    @Volatile private var monoIt: Typeface? = null
    private val monoFallback: Typeface by lazy { Typeface.create(Typeface.MONOSPACE, Typeface.BOLD) }
    private val monoMedFallback: Typeface by lazy { Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL) }
    private val monoItFallback: Typeface by lazy { Typeface.create(Typeface.MONOSPACE, Typeface.ITALIC) }
    val mono: Typeface get() = monoFace ?: monoFallback
    /** Radon Bold: ordinary code and terminal output (system monospace when "Default fonts" is on). */
    val monoMedium: Typeface get() = monoMed ?: monoMedFallback
    /** Radon Bold Italic: editor keywords and translations. */
    val monoItalic: Typeface get() = monoIt ?: monoItFallback

    /** Touch all typefaces once away from the render loop to avoid lazy first-use work during a lyric transition. */
    fun warm() { black; condensed; medium; regular; light; thin; serif; serifBold; serifItalic; serifBlack; mono; monoMedium; monoItalic }

    /** Installs the bundled Radon faces (or clears them when [defaultFonts] is on); a missing file falls back to system monospace. */
    fun install(assets: AssetManager, defaultFonts: Boolean = false) {
        LovePics.attach(assets)
        if (defaultFonts) { monoFace = null; monoMed = null; monoIt = null; return }
        if (monoFace == null) monoFace = runCatching { Typeface.createFromAsset(assets, "fonts/MonaspaceRadon-Bold.ttf") }.getOrNull()
        if (monoMed == null) monoMed = monoFace
        if (monoIt == null) monoIt = runCatching { Typeface.createFromAsset(assets, "fonts/MonaspaceRadon-BoldItalic.ttf") }.getOrNull()
    }
}

/** One word (or CJK character) placed on the canvas. [bounds] are grapheme-cluster cut points, [cuts] their x offsets. */
class PlacedWord(
    val text: String, val x: Float, val y: Float, val w: Float, val size: Float,
    val index: Int, val line: Int, val top: Float, val bottom: Float,
    val bounds: IntArray, val cuts: FloatArray
) {
    /** Number of clusters (letters) that effects may treat separately. */
    val n: Int get() = bounds.size - 1
    val cx: Float get() = x + w / 2f
    val cy: Float get() = (top + bottom) / 2f
    /** x of cluster [i]'s left edge. */
    fun clusterX(i: Int): Float = x + cuts[i]
}

class Block(
    val words: Array<PlacedWord>,
    val left: Float, val top: Float, val right: Float, val bottom: Float,
    val size: Float, val lines: Int, val lineH: Float
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val cx: Float get() = (left + right) / 2f
    val cy: Float get() = (top + bottom) / 2f
    val isEmpty: Boolean get() = words.isEmpty()

    /** Ink box of one line (all its words). Writes into [out]. */
    fun lineRect(line: Int, out: RectF): RectF {
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        for (w in words) if (w.line == line) { l = min(l, w.x); r = max(r, w.x + w.w); t = min(t, w.top); b = max(b, w.bottom) }
        if (l > r) out.set(left, top, left, top) else out.set(l, t, r, b)
        return out
    }

    /** Index of the widest-looking word worth emphasising (longest text, first on ties). */
    fun emphasis(): Int {
        var best = 0; var len = -1
        for (i in words.indices) { val l = words[i].text.length; if (l > len) { len = l; best = i } }
        return best
    }

    companion object { val EMPTY = Block(emptyArray(), 0f, 0f, 0f, 0f, 0f, 0, 0f) }
}

object ReelLayout {
    fun paint(face: Typeface, spacingEm: Float = 0f): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = face; letterSpacing = spacingEm; textSize = 100f }

    fun upper(s: String): String = s.uppercase()

    private fun clusters(text: String, split: Boolean): IntArray {
        if (!split || text.length <= 1) return intArrayOf(0, text.length)
        val bi = BreakIterator.getCharacterInstance(Locale.ROOT)
        bi.setText(text)
        val list = ArrayList<Int>()
        list.add(0)
        var b = bi.next()
        while (b != BreakIterator.DONE) { list.add(b); b = bi.next() }
        if (list.last() != text.length) list.add(text.length)
        return list.toIntArray()
    }

    private fun widths(p: Paint, toks: List<Tok>, size: Float): FloatArray {
        p.textSize = size
        return FloatArray(toks.size) { p.measureText(toks[it].text) }
    }

    /** Greedy wrap. Returns the index of each line's first token, or null when one token alone is wider than [maxW]. */
    private fun wrap(tw: FloatArray, toks: List<Tok>, space: Float, maxW: Float): IntArray? {
        val starts = ArrayList<Int>()
        starts.add(0)
        var cur = 0f
        var lineStart = 0
        for (i in tw.indices) {
            if (tw[i] > maxW + 0.5f) return null
            if (i == lineStart) { cur = tw[i]; continue }
            val gap = if (toks[i].glue) 0f else space
            if (cur + gap + tw[i] > maxW) { starts.add(i); lineStart = i; cur = tw[i] } else cur += gap + tw[i]
        }
        return starts.toIntArray()
    }

    /** Places tokens [a, b) of one line starting at [x0] on baseline [base]. */
    private fun layLine(
        p: Paint, toks: List<Tok>, a: Int, b: Int, size: Float, x0: Float, base: Float, line: Int,
        split: Boolean, out: ArrayList<PlacedWord>
    ) {
        p.textSize = size
        val fm = p.fontMetrics
        val space = p.measureText(" ")
        var x = x0
        for (i in a until b) {
            if (i > a && !toks[i].glue) x += space
            val t = toks[i].text
            val tw = p.measureText(t)
            val bounds = clusters(t, split)
            val cuts = FloatArray(bounds.size)
            for (k in 1 until bounds.size) cuts[k] = if (k == bounds.size - 1) tw else p.measureText(t, 0, bounds[k])
            out += PlacedWord(t, x, base, tw, size, i, line, base + fm.ascent, base + fm.descent, bounds, cuts)
            x += tw
        }
    }

    private fun lineWidth(tw: FloatArray, toks: List<Tok>, a: Int, b: Int, space: Float): Float {
        var w = 0f
        for (i in a until b) { if (i > a && !toks[i].glue) w += space; w += tw[i] }
        return w
    }

    private fun finish(words: ArrayList<PlacedWord>, size: Float, lines: Int, lineH: Float): Block {
        if (words.isEmpty()) return Block.EMPTY
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        for (w in words) { l = min(l, w.x); r = max(r, w.x + w.w); t = min(t, w.top); b = max(b, w.bottom) }
        return Block(words.toTypedArray(), l, t, r, b, size, lines, lineH)
    }

    /** Lays the tokens out at one fixed [size] inside [box]'s width (no shrinking). */
    fun flow(
        p: Paint, toks: List<Tok>, box: RectF, size: Float, align: Int = Al.L, top: Float = box.top,
        spacing: Float = 1.25f, split: Boolean = false
    ): Block {
        if (toks.isEmpty()) return Block.EMPTY
        val tw = widths(p, toks, size)
        val space = p.measureText(" ")
        val starts = wrap(tw, toks, space, box.width()) ?: IntArray(toks.size) { it }
        return placeLines(p, toks, tw, starts, size, box, align, top, spacing, split)
    }

    private fun placeLines(
        p: Paint, toks: List<Tok>, tw: FloatArray, starts: IntArray, size: Float, box: RectF, align: Int,
        top0: Float, spacing: Float, split: Boolean
    ): Block {
        p.textSize = size
        val fm = p.fontMetrics
        val th = fm.descent - fm.ascent
        val lineH = size * spacing
        val space = p.measureText(" ")
        val out = ArrayList<PlacedWord>(toks.size)
        for (li in starts.indices) {
            val a = starts[li]
            val b = if (li + 1 < starts.size) starts[li + 1] else toks.size
            val lw = lineWidth(tw, toks, a, b, space)
            val x0 = when (align) { Al.C -> box.centerX() - lw / 2f; Al.R -> box.right - lw; else -> box.left }
            val base = top0 + li * lineH + (lineH - th) / 2f - fm.ascent
            layLine(p, toks, a, b, size, x0, base, li, split, out)
        }
        return finish(out, size, starts.size, lineH)
    }

    /**
     * Biggest type that fits [box] without cropping. Balanced breaks avoid a single orphan word on the last line.
     * Never returns text outside the box: it shrinks as far as needed.
     */
    fun fit(
        p: Paint, toks: List<Tok>, box: RectF, maxSize: Float, align: Int = Al.C, vAlign: Float = 0.5f,
        spacing: Float = 1.08f, balanced: Boolean = true, split: Boolean = true
    ): Block {
        if (toks.isEmpty() || box.width() < 4f || box.height() < 4f) return Block.EMPTY
        var lo = 8f
        var hi = max(maxSize, lo + 1f)
        fun feasible(s: Float): Boolean {
            val tw = widths(p, toks, s)
            val st = wrap(tw, toks, p.measureText(" "), box.width()) ?: return false
            return st.size * s * spacing <= box.height()
        }
        if (feasible(hi)) lo = hi else {
            for (k in 0 until 14) { val m = (lo + hi) / 2f; if (feasible(m)) lo = m else hi = m }
        }
        val size = lo
        val tw = widths(p, toks, size)
        val space = p.measureText(" ")
        var starts = wrap(tw, toks, space, box.width()) ?: IntArray(toks.size) { it }
        if (balanced && starts.size >= 2) {
            val lines = starts.size
            var a = max(tw.maxOrNull() ?: 0f, box.width() * 0.45f)
            var b = box.width()
            for (k in 0 until 10) {
                val m = (a + b) / 2f
                val st = wrap(tw, toks, space, m)
                if (st != null && st.size <= lines) b = m else a = m
            }
            starts = wrap(tw, toks, space, b) ?: starts
        }
        val top0 = box.top + (box.height() - starts.size * size * spacing) * vAlign
        return placeLines(p, toks, tw, starts, size, box, align, top0, spacing, split)
    }

    /**
     * Editorial hierarchy: every line gets its own size so the line spans [ratios] of the box width, with alternating alignment.
     * Few words become a few huge lines; long text is grouped into at most [maxLines] lines. Still never leaves the box.
     */
    fun stack(
        p: Paint, toks: List<Tok>, box: RectF, ratios: FloatArray, aligns: IntArray, maxLines: Int, maxSize: Float,
        spacing: Float = 0.98f, vAlign: Float = 0.5f, split: Boolean = true
    ): Block {
        if (toks.isEmpty() || box.width() < 4f || box.height() < 4f) return Block.EMPTY
        val total = toks.sumOf { it.text.length }.coerceAtLeast(1)
        val groups = ArrayList<Int>()
        groups.add(0)
        if (toks.size > maxLines) {
            val target = total.toFloat() / maxLines
            var acc = 0
            for (i in toks.indices) {
                if (i > groups.last() && acc >= target * groups.size && groups.size < maxLines) groups.add(i)
                acc += toks[i].text.length
            }
        } else for (i in 1 until toks.size) groups.add(i)
        val g = groups.size
        val sizes = FloatArray(g)
        p.textSize = 100f
        val space100 = p.measureText(" ")
        val tw100 = widths(p, toks, 100f)
        for (k in 0 until g) {
            val a = groups[k]; val b = if (k + 1 < g) groups[k + 1] else toks.size
            val w100 = max(1f, lineWidth(tw100, toks, a, b, space100))
            sizes[k] = min(maxSize, 100f * box.width() * ratios[k % ratios.size] / w100)
        }
        var sum = 0f
        for (s in sizes) sum += s * spacing
        if (sum > box.height()) { val f = box.height() / sum; for (k in 0 until g) sizes[k] *= f; sum = box.height() }
        val out = ArrayList<PlacedWord>(toks.size)
        var y = box.top + (box.height() - sum) * vAlign
        for (k in 0 until g) {
            val a = groups[k]; val b = if (k + 1 < g) groups[k + 1] else toks.size
            val s = max(6f, sizes[k])
            p.textSize = s
            val fm = p.fontMetrics
            val th = fm.descent - fm.ascent
            val lineH = s * spacing
            val tw = widths(p, toks, s)
            val lw = lineWidth(tw, toks, a, b, p.measureText(" "))
            val al = aligns[k % aligns.size]
            val x0 = when (al) { Al.C -> box.centerX() - lw / 2f; Al.R -> box.right - lw; else -> box.left }
            layLine(p, toks, a, b, s, x0, y + (lineH - th) / 2f - fm.ascent, k, split, out)
            y += lineH
        }
        var big = 0f
        for (s in sizes) big = max(big, s)
        return finish(out, big, g, big * spacing)
    }
}
