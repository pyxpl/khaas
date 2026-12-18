package com.khaas.player.ui

import android.content.Context
import android.graphics.*
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.ContextCompat
import com.khaas.player.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Random
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** [lyric] may hold several lines separated by "\n". */
class CardSpec(
    val title: String, val artist: String, val album: String, val format: String,
    val lyric: String?, val art: Bitmap?, val accent: Int,
    val posMs: Long, val durMs: Long, val wave: FloatArray?,
    val style: String, val width: Int, val height: Int,
    val showWave: Boolean = true, val showFormat: Boolean = true,
    /** Free text typed by the person. Drawn UNDER the lyric (or in its place when there is no lyric). */
    val note: String? = null,
    val showTrackInfo: Boolean = true,
    val showAlbum: Boolean = true,
    val showBrand: Boolean = true,
    val showProgress: Boolean = true,
    val showLyrics: Boolean = true,
    val font: String = "STYLE",
    val textAlign: String = "AUTO",
    val textScale: Float = 1f,
    val lyricScale: Float = 1f,
    val coverScale: Float = 1f
)

enum class CardStyle(val key: String, val label: String) {
    POSTER("POSTER", "Poster"), AURORA("AURORA", "Aurora"), GLASS("GLASS", "Glass"), NEON("NEON", "Neon"),
    POLAROID("POLAROID", "Polaroid"), TICKET("TICKET", "Ticket"), VINYL("VINYL", "Vinyl"),
    RECEIPT("RECEIPT", "Receipt"), PAPER("PAPER", "Paper"), TYPE("TYPE", "Big type"),
    SUNSET("SUNSET", "Sunset"), MIDNIGHT("MIDNIGHT", "Midnight"), FILM("FILM", "Film"), RETRO("RETRO", "Retro"),
    LOVE("LOVE", "Love"), MINIMAL("MINIMAL", "Minimal"), MONO("MONO", "Mono"),
    OCEAN("OCEAN", "Ocean"), SAKURA("SAKURA", "Sakura"), BLUEPRINT("BLUEPRINT", "Blueprint"), POP("POP", "Pop"),
    CHALK("CHALK", "Chalk"), NEWS("NEWS", "Newspaper"), GOLD("GOLD", "Gold"), CANDY("CANDY", "Candy"),
    // The cards of the four themed looks. Like every other card they are offered in every theme.
    LENSGLASS("LENSGLASS", "Lens Glass"), CLEARGLASS("CLEARGLASS", "Transparent Glass"),
    DOODLE("DOODLE", "Magenta Doodle"), SPIDER("SPIDER", "Spider-Verse");
    companion object { fun of(k: String) = values().firstOrNull { it.key == k } ?: POSTER }
}

enum class CardRatio(val key: String, val label: String, val w: Int, val h: Int) {
    STORY("STORY", "Story 9:16", 1080, 1920),
    PORTRAIT("PORTRAIT", "Post 4:5", 1080, 1350),
    SQUARE("SQUARE", "Square 1:1", 1080, 1080),
    LANDSCAPE("LANDSCAPE", "Wide 16:9", 1920, 1080),
    PHOTO("PHOTO", "Photo 3:2", 1620, 1080),
    PINTEREST("PINTEREST", "Pin 2:3", 1080, 1620),
    WALLPAPER("WALLPAPER", "Wallpaper 9:19.5", 1080, 2340);
    companion object { fun of(k: String) = values().firstOrNull { it.key == k } ?: STORY }
}

/**
 * Draws the share card with the plain Android Canvas, so it is identical on every phone.
 * Every look shares one geometry (see [geo]) that RESERVES a box for the lyric first, so the lyric can never be squeezed out:
 * it is shrunk to fit its box, and only ellipsized as a last resort.
 */
object ShareCardRender {
    private const val WHITE = 0xFFFFFFFF.toInt()

    /**
     * [scale] < 1 draws the very same card into a smaller bitmap (the live preview uses 0.5: a quarter of the pixels, so every
     * tap or slider move re-renders much faster). The saved / shared image always uses scale 1 = full resolution.
     */
    fun render(ctx: Context, s: CardSpec, scale: Float = 1f): Bitmap {
        val k = scale.coerceIn(0.2f, 1f)
        val bmp = Bitmap.createBitmap(max(1, (s.width * k).toInt()), max(1, (s.height * k).toInt()), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        if (k != 1f) c.scale(k, k)
        val g = geo(s)
        val coverScale = s.coverScale.coerceIn(0.8f, 1.18f)
        if (coverScale != 1f) {
            val cx = g.cover.centerX(); val cy = g.cover.centerY()
            val hw = g.cover.width() * coverScale / 2f; val hh = g.cover.height() * coverScale / 2f
            g.cover.set(cx - hw, cy - hh, cx + hw, cy + hh)
        }
        when (CardStyle.of(s.style)) {
            CardStyle.POSTER -> poster(ctx, c, s, g)
            CardStyle.AURORA -> aurora(ctx, c, s, g)
            CardStyle.GLASS -> glass(ctx, c, s, g)
            CardStyle.NEON -> neon(ctx, c, s, g)
            CardStyle.POLAROID -> polaroid(ctx, c, s, g)
            CardStyle.TICKET -> ticket(ctx, c, s, g)
            CardStyle.VINYL -> vinyl(ctx, c, s, g)
            CardStyle.RECEIPT -> receipt(ctx, c, s, g)
            CardStyle.PAPER -> paper(ctx, c, s, g)
            CardStyle.TYPE -> bigType(ctx, c, s, g)
            CardStyle.SUNSET -> sunset(ctx, c, s, g)
            CardStyle.MIDNIGHT -> midnight(ctx, c, s, g)
            CardStyle.FILM -> film(ctx, c, s, g)
            CardStyle.RETRO -> retro(ctx, c, s, g)
            CardStyle.LOVE -> love(ctx, c, s, g)
            CardStyle.MINIMAL -> minimal(ctx, c, s, g)
            CardStyle.MONO -> mono(ctx, c, s, g)
            CardStyle.OCEAN -> ocean(ctx, c, s, g)
            CardStyle.SAKURA -> sakura(ctx, c, s, g)
            CardStyle.BLUEPRINT -> blueprint(ctx, c, s, g)
            CardStyle.POP -> pop(ctx, c, s, g)
            CardStyle.CHALK -> chalk(ctx, c, s, g)
            CardStyle.NEWS -> news(ctx, c, s, g)
            CardStyle.GOLD -> gold(ctx, c, s, g)
            CardStyle.CANDY -> candy(ctx, c, s, g)
            CardStyle.LENSGLASS -> lensGlassCard(ctx, c, s, g)
            CardStyle.CLEARGLASS -> clearGlassCard(ctx, c, s, g)
            CardStyle.DOODLE -> doodleCard(ctx, c, s, g)
            CardStyle.SPIDER -> spiderCard(ctx, c, s, g)
        }
        return bmp
    }

    // ------------------------------------------------------------------------------------------ geometry
    private class Geo(
        val cover: RectF, val tx: Float, val ty: Float, val tw: Int, val lyric: RectF, val bars: RectF,
        val timeY: Float, val footY: Float, val side: Boolean, val square: Boolean,
        val lyricMax: Float, val titleMax: Float, val center: Boolean
    )

    private fun geo(s: CardSpec): Geo {
        val w = s.width.toFloat(); val h = s.height.toFloat(); val m = 84f
        val style = CardStyle.of(s.style)
        val tall = h > 1600; val square = h < 1200
        val center = tall && (style == CardStyle.GLASS || style == CardStyle.POLAROID || style == CardStyle.NEON || style == CardStyle.POSTER ||
            style == CardStyle.SUNSET || style == CardStyle.MIDNIGHT || style == CardStyle.LOVE ||
            style == CardStyle.CANDY || style == CardStyle.LENSGLASS || style == CardStyle.CLEARGLASS || style == CardStyle.DOODLE || style == CardStyle.SAKURA || style == CardStyle.GOLD || style == CardStyle.OCEAN)
        // Landscape layouts use a dedicated two-column composition instead of the portrait geometry.
        if (w / h >= 1.48f) {
            val cs = min(430f, h * 0.43f)
            val left = w * 0.075f
            val top = (h - cs) / 2f - 22f
            val cover = RectF(left, top, left + cs, top + cs)
            val tx = cover.right + 66f
            val right = w - w * 0.07f
            val bars = RectF(w * 0.075f, h - 192f, right, h - 132f)
            return Geo(cover, tx, top + 25f, max(1, (right - tx).toInt()),
                RectF(tx, top + 285f, right, bars.top - 48f), bars, h - 82f, h - 26f,
                false, false, 50f, 62f, false)
        }
        if (style == CardStyle.TYPE) {
            return when {
                tall -> {
                    val coverTop = h * 0.64f
                    val barsTop = h - 345f
                    Geo(RectF(m, coverTop, m + 200f, coverTop + 200f), m + 240f, coverTop + 10f,
                        (w - m - m - 240f).toInt(), RectF(m, h * 0.10f, w - m, h * 0.60f),
                        RectF(m, barsTop, w - m, barsTop + 100f), h * 0.89f, h - 150f, true, false, 112f, 54f, false)
                }
                square -> Geo(RectF(m, 740f, m + 150f, 890f), m + 180f, 745f, (w - 2 * m - 180f).toInt(), RectF(m, 130f, w - m, 690f),
                    RectF(m, 930f, w - m, 990f), 1030f, h - 40f, true, true, 84f, 40f, false)
                else -> Geo(RectF(m, 900f, m + 170f, 1070f), m + 200f, 905f, (w - 2 * m - 200f).toInt(), RectF(m, 160f, w - m, 840f),
                    RectF(m, 1110f, w - m, 1180f), 1225f, h - 70f, true, false, 96f, 46f, false)
            }
        }
        val polaroidDrop = if (style == CardStyle.POLAROID) 40f else 0f
        if (tall) {
            val cs = min(650f, min(w * 0.62f, h * 0.34f))
            val top = h * 0.10f
            val cover = RectF((w - cs) / 2, top, (w + cs) / 2, top + cs)
            val ty = cover.bottom + 56f + polaroidDrop * 1.5f
            val bars = RectF(m, h - 350f, w - m, h - 250f)
            return Geo(cover, m, ty, (w - 2 * m).toInt(), RectF(m, ty + 310f, w - m, bars.top - 40f), bars, h - 200f, h - 150f, false, false, 64f, 74f, center)
        }
        val cs = if (square) 330f else 380f
        val top = if (square) 140f else 170f
        val cover = RectF(m, top, m + cs, top + cs)
        val tx = cover.right + 46f
        val lyricTop = cover.bottom + 50f + polaroidDrop
        return if (square) Geo(cover, tx, top, (w - m - tx).toInt(), RectF(m, lyricTop, w - m, 815f), RectF(m, 850f, w - m, 920f), 968f, h - 92f, true, true, 46f, 58f, false)
        else Geo(cover, tx, top + 6f, (w - m - tx).toInt(), RectF(m, lyricTop, w - m, 1015f), RectF(m, 1055f, w - m, 1135f), 1185f, h - 112f, true, false, 54f, 62f, false)
    }

    // ------------------------------------------------------------------------------------------ small helpers
    /** Typeface.create goes to the font system every time; a card asks for the same few faces dozens of times. */
    private val faces = java.util.concurrent.ConcurrentHashMap<String, Typeface>()
    private fun face(family: String, style: Int): Typeface = faces.getOrPut("$family/$style") { Typeface.create(family, style) }

    private fun paint(color: Int, size: Float = 0f, bold: Boolean = false, family: String = "sans-serif", alpha: Float = 1f, spacing: Float = 0f): TextPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color; this.alpha = (alpha * 255).toInt().coerceIn(0, 255)
            textSize = size; letterSpacing = spacing
            typeface = face(family, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }

    private fun withAlpha(color: Int, a: Float) = (color and 0x00FFFFFF) or ((a * 255).toInt().coerceIn(0, 255) shl 24)
    private fun hsv(color: Int, f: (FloatArray) -> Unit): Int { val h = FloatArray(3); Color.colorToHSV(color, h); f(h); return Color.HSVToColor(h) }
    private fun lighten(color: Int, k: Float) = hsv(color) { it[1] = (it[1] * 0.75f).coerceIn(0f, 1f); it[2] = (it[2] + (1f - it[2]) * k).coerceIn(0f, 1f) }
    private fun darken(color: Int, k: Float) = hsv(color) { it[2] = (it[2] * (1f - k)).coerceIn(0f, 1f) }
    private fun shiftHue(color: Int, deg: Float) = hsv(color) { it[0] = (it[0] + deg + 360f) % 360f }
    private fun vivid(color: Int) = hsv(color) { it[1] = max(it[1], 0.55f); it[2] = max(it[2], 0.85f) }

    private fun cropTo(src: Bitmap, w: Int, h: Int): Bitmap {
        val ar = w.toFloat() / h
        var cw = src.width; var ch = (cw / ar).toInt()
        if (ch > src.height) { ch = src.height; cw = (ch * ar).toInt() }
        return Bitmap.createScaledBitmap(Bitmap.createBitmap(src, (src.width - cw) / 2, (src.height - ch) / 2, max(cw, 1), max(ch, 1)), w, h, true)
    }

    // The soft blurred backdrop only depends on the picture and the card size, so it is computed once and reused.
    private var bdSource: java.lang.ref.WeakReference<Bitmap>? = null
    private var bdSize: Pair<Int, Int>? = null
    private var bdBmp: java.lang.ref.WeakReference<Bitmap>? = null

    /** Draws the blurred cover as the card background. Only a ~100 px bitmap is built; the canvas stretches it (that IS the blur). */
    @Synchronized
    private fun drawBackdrop(c: Canvas, art: Bitmap?, w: Int, h: Int, fallback: Int) {
        if (art == null) { c.drawColor(fallback); return }
        val cachedSource = bdSource?.get()
        val cachedBitmap = bdBmp?.get()
        val mid = if (cachedSource === art && bdSize == (w to h) && cachedBitmap != null && !cachedBitmap.isRecycled) cachedBitmap else {
            Bitmap.createScaledBitmap(cropTo(art, max(w / 40, 8), max(h / 40, 8)), max(w / 10, 8), max(h / 10, 8), true)
                .also {
                    bdSource = java.lang.ref.WeakReference(art)
                    bdSize = w to h
                    bdBmp = java.lang.ref.WeakReference(it)
                }
        }
        c.drawBitmap(mid, null, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
    }

    private fun drawCover(c: Canvas, art: Bitmap?, r: RectF, radius: Float, accent: Int, shadow: Boolean = true, gray: Boolean = false, border: Int = withAlpha(WHITE, 0.28f), borderW: Float = 3f) {
        if (shadow) c.drawRoundRect(r, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF000000.toInt(); setShadowLayer(r.width() * 0.07f, 0f, r.width() * 0.04f, 0x99000000.toInt()) })
        c.save(); c.clipPath(Path().apply { addRoundRect(r, radius, radius, Path.Direction.CW) })
        if (art != null) {
            val side = min(art.width, art.height)
            val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            if (gray) p.colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
            c.drawBitmap(art, Rect((art.width - side) / 2, (art.height - side) / 2, (art.width + side) / 2, (art.height + side) / 2), r, p)
        } else {
            c.drawRect(r, Paint().apply { shader = LinearGradient(r.left, r.top, r.right, r.bottom, lighten(accent, 0.2f), darken(accent, 0.5f), Shader.TileMode.CLAMP) })
            c.drawText("♪", r.centerX(), r.centerY() + r.width() * 0.14f, paint(WHITE, r.width() * 0.4f, alpha = 0.6f).apply { textAlign = Paint.Align.CENTER })
        }
        c.restore()
        if (borderW > 0f) c.drawRoundRect(r, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = borderW; color = border })
    }

    private fun build(text: String, p: TextPaint, width: Int, maxLines: Int, align: Layout.Alignment): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, p, max(width, 1)).setAlignment(align).setMaxLines(maxLines)
            .setEllipsize(TextUtils.TruncateAt.END).setLineSpacing(0f, 1.1f).build()

    /** Largest text size (in steps of 2) that fits in [maxLines] lines, found by halving instead of trying every size. */
    private fun fitted(text: String, p: TextPaint, width: Int, maxLines: Int, minSize: Float, align: Layout.Alignment): StaticLayout {
        val top = p.textSize
        if (top <= minSize) { p.textSize = minSize; return build(text, p, width, maxLines, align) }
        fun fits(sz: Float): StaticLayout? { p.textSize = sz; return build(text, p, width, 40, align).takeIf { it.lineCount <= maxLines } }
        fits(top)?.let { return it }
        var lo = 0; var hi = ((top - minSize) / 2f).toInt()          // sizes: top - 2*i
        var best: StaticLayout? = null
        // i = 0 already failed; find the smallest i that fits (larger i = smaller text)
        lo = 1
        if (hi < 1) { p.textSize = minSize; return build(text, p, width, maxLines, align) }
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val l = fits(top - 2f * mid)
            if (l != null) { best = l; hi = mid - 1 } else lo = mid + 1
        }
        if (best != null) return best
        p.textSize = minSize
        return build(text, p, width, maxLines, align)
    }

    /** The lyric: shrunk until the whole text fits the reserved box; never dropped. Vertically centred in the box. */
    private fun lyricInBox(c: Canvas, text: String, box: RectF, p: TextPaint, maxSize: Float, align: Layout.Alignment, minSize: Float = 24f) {
        val w = box.width().toInt()
        fun at(sz: Float): StaticLayout { p.textSize = sz; return build(text, p, w, 60, align) }
        var l = at(maxSize)
        if (l.height > box.height() && maxSize > minSize) {
            val steps = ((maxSize - minSize) / 2f).toInt()
            var lo = 1; var hi = steps; var best: StaticLayout? = null
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                val t = at(maxSize - 2f * mid)
                if (t.height <= box.height()) { best = t; hi = mid - 1 } else lo = mid + 1
            }
            l = best ?: at(minSize)
        }
        if (l.height > box.height()) {
            val lines = max(1, (box.height() / (p.textSize * 1.1f)).toInt())
            l = build(text, p, w, lines, align)
        }
        val y = box.top + (box.height() - l.height) / 2f
        c.save(); c.translate(box.left, max(box.top, y)); l.draw(c); c.restore()
    }

    private fun draw(c: Canvas, l: StaticLayout, x: Float, y: Float): Float { c.save(); c.translate(x, y); l.draw(c); c.restore(); return y + l.height }

    private fun mmss(ms: Long): String { val t = (ms / 1000).coerceAtLeast(0); return "${t / 60}:${(t % 60).toString().padStart(2, '0')}" }

    private fun brand(ctx: Context, c: Canvas, x: Float, y: Float, size: Float, tint: Int, alpha: Float = 0.95f) {
        ContextCompat.getDrawable(ctx, R.drawable.ic_khaas_mark)?.mutate()?.let {
            it.setTint(withAlpha(tint, alpha)); it.setBounds(x.toInt(), y.toInt(), (x + size).toInt(), (y + size).toInt()); it.draw(c)
        }
        c.drawText("KHAAS", x + size * 1.25f, y + size * 0.72f, paint(tint, size * 0.52f, bold = true, alpha = alpha, spacing = 0.28f))
    }

    private fun waveform(c: Canvas, s: CardSpec, r: RectF, played: Int, rest: Int, head: Int) {
        val frac = if (s.durMs > 0) (s.posMs.toFloat() / s.durMs).coerceIn(0f, 1f) else 0f
        val wave = s.wave; val x = r.left; val w = r.width(); val y = r.top; val h = r.height()
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        if (wave == null || wave.isEmpty() || !s.showWave) {
            p.color = rest; c.drawRoundRect(RectF(x, y + h / 2 - 5f, x + w, y + h / 2 + 5f), 5f, 5f, p)
            p.color = played; c.drawRoundRect(RectF(x, y + h / 2 - 5f, x + w * frac, y + h / 2 + 5f), 5f, 5f, p)
            c.drawCircle(x + w * frac, y + h / 2, 14f, p); return
        }
        val n = wave.size; val gap = w / n * 0.35f; val bw = (w - gap * (n - 1)) / n
        for (i in 0 until n) {
            val bh = max(8f, h * wave[i])
            p.color = if ((i + 0.5f) / n <= frac) played else rest
            val bx = x + i * (bw + gap)
            c.drawRoundRect(RectF(bx, y + h / 2 - bh / 2, bx + bw, y + h / 2 + bh / 2), bw / 2, bw / 2, p)
        }
        p.color = head
        c.drawRoundRect(RectF(x + w * frac - 3f, y - 8f, x + w * frac + 3f, y + h + 8f), 3f, 3f, p)
    }

    private fun today(): String = SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date())

    /** Colours and fonts of one look. */
    private class Pal(
        val ink: Int, val soft: Int, val played: Int, val rest: Int, val quote: Int,
        val quoteFont: String = "serif", val quoteItalic: Boolean = true, val textFont: String = "sans-serif",
        val brandRight: Boolean = false, val quoteGlyph: Boolean = true, val upper: Boolean = false, val lyricBold: Boolean = false
    )

    /** Shared editable content: metadata, lyric/note, progress, and Khaas footer. */
    private fun content(ctx: Context, c: Canvas, s: CardSpec, g: Geo, pal: Pal) {
        val align = when (s.textAlign) {
            "LEFT" -> Layout.Alignment.ALIGN_NORMAL
            "CENTER" -> Layout.Alignment.ALIGN_CENTER
            else -> if (g.center) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL
        }
        val titleFont = when (s.font) {
            "SANS" -> "sans-serif"
            "SERIF" -> "serif"
            "MONO" -> "monospace"
            else -> pal.textFont
        }
        val quoteFont = when (s.font) {
            "SANS" -> "sans-serif"
            "SERIF" -> "serif"
            "MONO" -> "monospace"
            else -> pal.quoteFont
        }
        val titleSize = g.titleMax * s.textScale.coerceIn(0.8f, 1.25f)
        val lyricSize = g.lyricMax * s.lyricScale.coerceIn(0.8f, 1.3f)
        if (s.showTrackInfo) {
            val title = if (pal.upper) s.title.uppercase() else s.title
            val titleLines = if (g.side) 3 else 2
            var y = draw(c, fitted(title, paint(pal.ink, titleSize, bold = true, family = titleFont), g.tw, titleLines, 34f * s.textScale, align), g.tx, g.ty) + 12f
            y = draw(c, fitted(if (pal.upper) s.artist.uppercase() else s.artist, paint(pal.soft, titleSize * 0.55f, family = if (titleFont == "sans-serif") "sans-serif-medium" else titleFont), g.tw, 2, 24f * s.textScale, align), g.tx, y) + 6f
            if (s.showAlbum && s.album.isNotBlank())
                draw(c, fitted(s.album, paint(pal.soft, titleSize * 0.42f, alpha = 0.8f, family = titleFont), g.tw, 1, 20f * s.textScale, align), g.tx, y)
        }

        val lyricRaw = if (s.showLyrics) s.lyric?.trim().orEmpty() else ""
        val note = s.note?.trim().orEmpty()
        val text = lyricRaw.ifBlank { note }
        val both = lyricRaw.isNotBlank() && note.isNotBlank()
        val shown = text.ifBlank { if (s.showLyrics) "Now playing" else "" }
        val lp = paint(pal.quote, lyricSize, bold = pal.lyricBold, family = quoteFont, alpha = if (text.isBlank()) 0.55f else 1f)
        if (!pal.lyricBold) lp.typeface = face(quoteFont, if (pal.quoteItalic && s.font == "STYLE") Typeface.ITALIC else Typeface.NORMAL)
        if (pal.quoteGlyph && text.isNotBlank()) c.drawText("“", g.lyric.left - 8f, g.lyric.top + 120f, paint(withAlpha(pal.played, 0.45f), 200f, bold = true, family = "serif"))
        val full = RectF(g.lyric.left + (if (pal.quoteGlyph && text.isNotBlank()) 6f else 0f), g.lyric.top, g.lyric.right, g.lyric.bottom)
        if (both) {
            val noteH = max(120f, full.height() * 0.32f)
            val box = RectF(full.left, full.top, full.right, full.bottom - noteH)
            lyricInBox(c, shown, box, lp, lyricSize, align, minSize = 24f * s.lyricScale)
            val dx = if (align == Layout.Alignment.ALIGN_CENTER) full.centerX() - 36f else full.left
            c.drawRoundRect(RectF(dx, box.bottom + 4f, dx + 72f, box.bottom + 9f), 3f, 3f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(pal.played, 0.85f) })
            val np = paint(pal.soft, lyricSize * 0.62f, bold = true, family = titleFont)
            lyricInBox(c, note, RectF(full.left, box.bottom + 16f, full.right, full.bottom), np, lyricSize * 0.62f, align, minSize = 22f * s.lyricScale)
        } else if (shown.isNotBlank()) {
            lyricInBox(c, shown, full, lp, lyricSize, align, minSize = 24f * s.lyricScale)
        }

        if (s.showProgress) {
            waveform(c, s, g.bars, pal.played, pal.rest, pal.ink)
            val tp = paint(pal.soft, 30f, alpha = 0.9f, family = titleFont)
            tp.textAlign = Paint.Align.LEFT; c.drawText(mmss(s.posMs), g.bars.left, g.timeY, tp)
            tp.textAlign = Paint.Align.RIGHT; c.drawText(mmss(s.durMs), g.bars.right, g.timeY, tp)
        }

        if (s.showBrand) {
            val bx = if (pal.brandRight) g.bars.right - 200f else g.bars.left
            brand(ctx, c, bx, g.footY - 44f, 44f, pal.ink, 0.9f)
        }
        val fp = paint(pal.soft, 26f, bold = true, spacing = 0.1f, family = titleFont).apply { textAlign = Paint.Align.RIGHT }
        val right = g.bars.right
        val line = listOfNotNull(if (s.showFormat && s.format.isNotBlank()) s.format.uppercase() else null, if (g.square) null else today()).joinToString("  ·  ")
        if (!pal.brandRight && line.isNotBlank()) c.drawText(line, right, g.footY - 8f, fp)
    }

    // ------------------------------------------------------------------------------------------ POSTER
    private fun poster(ctx: Context, c: Canvas, s: CardSpec, g: Geo) {
        val w = s.width.toFloat(); val h = s.height.toFloat()
        drawBackdrop(c, s.art, s.width, s.height, darken(s.accent, 0.6f))
        c.drawRect(0f, 0f, w, h, Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(withAlpha(darken(s.accent, 0.3f), 0.35f), 0x66000000, 0xEE000000.toInt()), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        })
        c.drawCircle(w * 0.95f, h * 0.05f, w * 0.7f, Paint().apply { shader = RadialGradient(w * 0.95f, h * 0.05f, w * 0.7f, withAlpha(lighten(s.accent, 0.3f), 0.35f), 0, Shader.TileMode.CLAMP) })
        c.drawText("NOW PLAYING", w - 84f, 120f, paint(WHITE, 26f, bold = true, alpha = 0.7f, spacing = 0.3f).apply { textAlign = Paint.Align.RIGHT })
        drawCover(c, s.art, g.cover, g.cover.width() * 0.07f, s.accent)
        content(ctx, c, s, g, Pal(WHITE, withAlpha(WHITE, 0.75f), lighten(s.accent, 0.55f), withAlpha(WHITE, 0.28f), WHITE))
    }

    // ------------------------------------------------------------------------------------------ AURORA
    private fun aurora(ctx: Context, c: Canvas, s: CardSpec, g: Geo) {
        val w = s.width.toFloat(); val h = s.height.toFloat()
        val a = vivid(s.accent)
        c.drawRect(0f, 0f, w, h, Paint().apply { shader = LinearGradient(0f, 0f, w, h, intArrayOf(darken(shiftHue(a, -40f), 0.35f), darken(a, 0.2f), darken(shiftHue(a, 50f), 0.45f)), null, Shader.TileMode.CLAMP) })
        val blobs = listOf(Triple(w * 0.1f, h * 0.15f, shiftHue(a, 30f)), Triple(w * 0.95f, h * 0.45f, shiftHue(a, -60f)), Triple(w * 0.3f, h * 0.9f, shiftHue(a, 90f)))
        for ((bx, blobY, col) in blobs) c.drawCircle(bx, blobY, w * 0.8f, Paint().apply { shader = RadialGradient(bx, blobY, w * 0.8f, withAlpha(lighten(col, 0.2f), 0.55f), 0, Shader.TileMode.CLAMP) })
        val rnd = Random(s.title.hashCode().toLong())
        val dots = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(WHITE, 0.07f) }
        repeat(60) { c.drawCircle(rnd.nextFloat() * w, rnd.nextFloat() * h, 2f + rnd.nextFloat() * 5f, dots) }
        drawCover(c, s.art, g.cover, g.cover.width() * 0.12f, s.accent, border = withAlpha(WHITE, 0.8f), borderW = 6f)
        content(ctx, c, s, g, Pal(WHITE, withAlpha(WHITE, 0.82f), WHITE, withAlpha(WHITE, 0.3f), WHITE))
    }

    // ------------------------------------------------------------------------------------------ GLASS
    private fun glass(ctx: Context, c: Canvas, s: CardSpec, g: Geo) {
        val w = s.width.toFloat(); val h = s.height.toFloat()
        c.drawColor(0xFF05060A.toInt())
        val blobs = listOf(Triple(w * 0.15f, h * 0.12f, 0xFF3E7BFF.toInt()), Triple(w * 0.9f, h * 0.38f, 0xFF8A5CFF.toInt()),
            Triple(w * 0.2f, h * 0.85f, 0xFF19D3C5.toInt()), Triple(w * 0.85f, h * 0.92f, shiftHue(s.accent, 20f)))
        for ((bx, blobY, col) in blobs) c.drawCircle(bx, blobY, w * 0.75f, Paint().apply { shader = RadialGradient(bx, blobY, w * 0.75f, withAlpha(col, 0.55f), 0, Shader.TileMode.CLAMP) })
        val panel = RectF(46f, 46f, w - 46f, h - 46f); val pr = 80f
        c.drawRoundRect(panel, pr, pr, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(WHITE, 0.07f) })
        c.drawRoundRect(panel, pr, pr, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 3f
            shader = LinearGradient(panel.left, panel.top, panel.right, panel.bottom, withAlpha(WHITE, 0.55f), withAlpha(WHITE, 0.06f), Shader.TileMode.CLAMP)
        })
        c.save(); c.clipPath(Path().apply { addRoundRect(panel, pr, pr, Path.Direction.CW) })
        c.drawRect(panel.left, panel.top, panel.right, panel.top + panel.height() * 0.4f, Paint().apply {
            shader = LinearGradient(0f, panel.top, 0f, panel.top + panel.height() * 0.4f, withAlpha(WHITE, 0.12f), 0x00FFFFFF, Shader.TileMode.CLAMP)
        })
        c.restore()
        drawCover(c, s.art, g.cover, g.cover.width() * 0.09f, s.accent)
        content(ctx, c, s, g, Pal(WHITE, withAlpha(WHITE, 0.78f), lighten(s.accent, 0.5f), withAlpha(WHITE, 0.25f), WHITE))
    }

    // ------------------------------------------------------------------------------------------ NEON
    private fun neon(ctx: Context, c: Canvas, s: CardSpec, g: Geo) {
        val w = s.width.toFloat(); val h = s.height.toFloat()
        val n = vivid(s.accent)
        c.drawRect(0f, 0f, w, h, Paint().apply { shader = LinearGradient(0f, 0f, 0f, h, 0xFF07040F.toInt(), darken(n, 0.82f), Shader.TileMode.CLAMP) })
        val grid = Paint().apply { color = withAlpha(n, 0.07f); strokeWidth = 2f }
        var gx = 0f; while (gx < w) { c.drawLine(gx, 0f, gx, h, grid); gx += 90f }
        var gy = 0f; while (gy < h) { c.drawLine(0f, gy, w, gy, grid); gy += 90f }
        c.drawCircle(w * 0.5f, h * 0.28f, w * 0.7f, Paint().apply { shader = RadialGradient(w * 0.5f, h * 0.28f, w * 0.7f, withAlpha(n, 0.28f), 0, Shader.TileMode.CLAMP) })
        val frame = RectF(44f, 44f, w - 44f, h - 44f)
        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 8f; color = n; setShadowLayer(34f, 0f, 0f, n) }
        c.drawRoundRect(frame, 60f, 60f, glow)
        c.drawRoundRect(frame, 60f, 60f, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3f; color = lighten(n, 0.6f) })
        val cr = g.cover
        c.drawRoundRect(cr, 30f, 30f, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 10f; color = shiftHue(n, 40f); setShadowLayer(40f, 0f, 0f, shiftHue(n, 40f)) })
        drawCover(c, s.art, cr, 30f, s.accent, shadow = false, border = lighten(shiftHue(n, 40f), 0.5f), borderW = 3f)
        content(ctx, c, s, g, Pal(WHITE, withAlpha(WHITE, 0.75f), lighten(n, 0.35f), withAlpha(WHITE, 0.2f), WHITE, quoteFont = "sans-serif-light", quoteItalic = false, quoteGlyph = false, lyricBold = false))
    }

    // ------------------------------------------------------------------------------------------ POLAROID
    private fun polaroid(ctx: Context, c: Canvas, s: CardSpec, g: Geo) {
        val w = s.width.toFloat(); val h = s.height.toFloat()
        val ink = 0xFF2A2420.toInt(); val soft = 0xFF6F655B.toInt()
        c.drawRect(0f, 0f, w, h, Paint().apply { shader = LinearGradient(0f, 0f, w, h, lighten(darken(s.accent, 0.1f), 0.78f), lighten(shiftHue(s.accent, 30f), 0.65f), Shader.TileMode.CLAMP) })
        val cr = g.cover
        val frame = RectF(cr.left - 26f, cr.top - 26f, cr.right + 26f, cr.bottom + 70f)
        c.save(); c.rotate(-2.5f, cr.centerX(), cr.centerY())
        c.drawRoundRect(frame, 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFDF8.toInt(); setShadowLayer(40f, 0f, 20f, 0x55000000) })
        drawCover(c, s.art, cr, 6f, s.accent, shadow = false, border = withAlpha(ink, 0.15f), borderW = 2f)
        c.drawText("khaas · " + today(), frame.centerX(), frame.bottom - 20f, paint(soft, 28f, family = "serif", alpha = 0.9f).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.create("serif", Typeface.ITALIC) })
        c.save(); c.rotate(-6f, frame.centerX(), frame.top); c.drawRect(frame.centerX() - 90f, frame.top - 24f, frame.centerX() + 90f, frame.top + 22f, Paint().apply { color = withAlpha(0xFFE8D9A8.toInt(), 0.85f) }); c.restore()
        c.restore()
        content(ctx, c, s, g, Pal(ink, soft, darken(vivid(s.accent), 0.15f), withAlpha(ink, 0.15f), ink))
    }

    // ------------------------------------------------------------------------------------------ TICKET
    private fun ticket(ctx: Context, c: Canvas, s: CardSpec, g: Geo) {
        val w = s.width.toFloat(); val h = s.height.toFloat()
        c.drawRect(0f, 0f, w, h, Paint().apply { shader = LinearGradient(0f, 0f, w, h, lighten(s.accent, 0.25f), darken(shiftHue(s.accent, 25f), 0.35f), Shader.TileMode.CLAMP) })
        val paper = 0xFFF6F1E7.toInt(); val ink = 0xFF1A1816.toInt(); val soft = 0xFF6E675C.toInt()
        val t = RectF(30f, 40f, w - 30f, h - 40f)
        val perfY = g.lyric.top - 26f; val notch = 36f
        val path = Path().apply { addRoundRect(t, 44f, 44f, Path.Direction.CW) }
        path.op(Path().apply { addCircle(t.left, perfY, notch, Path.Direction.CW); addCircle(t.right, perfY, notch, Path.Direction.CW) }, Path.Op.DIFFERENCE)
        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = paper; setShadowLayer(36f, 0f, 20f, 0x66000000) })
        c.drawText("ADMIT ONE  ·  TRACK", w / 2, t.top + 56f, paint(soft, 24f, bold = true, spacing = 0.25f).apply { textAlign = Paint.Align.CENTER })
        drawCover(c, s.art, g.cover, 22f, s.accent, shadow = false, border = withAlpha(ink, 0.2f), borderW = 2f)
        c.drawLine(t.left + notch + 12f, perfY, t.right - notch - 12f, perfY, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 4f; color = withAlpha(ink, 0.3f); pathEffect = DashPathEffect(floatArrayOf(18f, 14f), 0f) })
        content(ctx, c, s, g, Pal(ink, soft, darken(s.accent, 0.1f), withAlpha(ink, 0.18f), ink, brandRight = true))
        if (!g.square) {
            val rnd = Random((s.title + s.artist).hashCode().toLong()); var bx = g.bars.left
            val bp = Paint().apply { color = ink }
            while (bx < g.bars.left + g.bars.width() * 0.45f) { val bw = 3f + rnd.nextInt(7); c.drawRect(bx, g.footY - 54f, bx + bw, g.footY + 6f, bp); bx += bw + 3f + rnd.nextInt(6) }
        }
        if (s.showFormat && s.format.isNotBlank()) c.drawText(s.format.uppercase(), g.bars.right, g.footY - 60f, paint(soft, 24f, bold = true).apply { textAlign = Paint.Align.RIGHT })
    }

    // ------------------------------------------------------------------------------------------ VINYL
    private fun vinyl(ctx: Context, c: Canvas, s: CardSpec, g: Geo) {
        val w = s.width.toFloat(); val h = s.height.toFloat()
        drawBackdrop(c, s.art, s.width, s.height, darken(s.accent, 0.7f))
        c.drawRect(0f, 0f, w, h, Paint().apply { color = 0xD8000000.toInt() })
        val cx = g.cover.centerX(); val cy = g.cover.centerY(); val rec = g.cover.width()
        c.drawCircle(cx, cy, rec / 2 + 10f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF000000.toInt(); setShadowLayer(40f, 0f, 24f, 0xAA000000.toInt()) })
        c.drawCircle(cx, cy, rec / 2, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0C0C0E.toInt() })
        val gp = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.6f; color = withAlpha(WHITE, 0.07f) }
        var r = rec * 0.20f; while (r < rec / 2 - 5f) { c.drawCircle(cx, cy, r, gp); r += rec * 0.012f }
        c.drawCircle(cx, cy, rec / 2, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = SweepGradient(cx, cy, intArrayOf(0, withAlpha(WHITE, 0.16f), 0, 0, withAlpha(WHITE, 0.12f), 0), floatArrayOf(0f, 0.08f, 0.2f, 0.5f, 0.58f, 0.7f))
        })
        val lr = rec * 0.18f
        c.save(); c.clipPath(Path().apply { addCircle(cx, cy, lr, Path.Direction.CW) })
        if (s.art != null) { val side = min(s.art.width, s.art.height); c.drawBitmap(s.art, Rect((s.art.width - side) / 2, (s.art.height - side) / 2, (s.art.width + side) / 2, (s.art.height + side) / 2), RectF(cx - lr, cy - lr, cx + lr, cy + lr), Paint(Paint.FILTER_BITMAP_FLAG)) } else c.drawColor(s.accent)
        c.restore()
        c.drawCircle(cx, cy, rec * 0.016f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF111111.toInt() })
        val frac = if (s.durMs > 0) (s.posMs.toFloat() / s.durMs).coerceIn(0f, 1f) else 0f
        val pivot = PointF(cx + rec * 0.56f, cy - rec * 0.5f); val ang = Math.toRadians(112.0 + 20.0 * frac); val len = rec * 0.9f
        val tip = PointF((pivot.x + len * cos(ang)).toFloat(), (pivot.y + len * sin(ang)).toFloat())
        c.drawLine(pivot.x, pivot.y, tip.x, tip.y, Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = rec * 0.018f; color = 0xFFD8D8DC.toInt(); strokeCap = Paint.Cap.ROUND })
        c.drawCircle(pivot.x, pivot.y, rec * 0.055f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2A2A2E.toInt() })
        c.drawCircle(pivot.x, pivot.y, rec * 0.03f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFB9B9BF.toInt() })
        c.drawCircle(tip.x, tip.y, rec * 0.03f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFEDEDF0.toInt() })
        content(ctx, c, s, g, Pal(WHITE, withAlpha(WHITE, 0.75f), lighten(s.accent, 0.5f), withAlpha(WHITE, 0.25f), WHITE))
    }

    // ------------------------------------------------------------------------------------------ RECEIPT
    private fun receipt(ctx: Context, c: Canvas, s: CardSpec, g: Geo) {
        val w = s.width.toFloat(); val h = s.height.toFloat()
        c.drawRect(0f, 0f, w, h, Paint().apply { shader = LinearGradient(0f, 0f, w, h, darken(s.accent, 0.55f), darken(shiftHue(s.accent, 30f), 0.75f), Shader.TileMode.CLAMP) })
        val paper = 0xFFF4F2EC.toInt(); val ink = 0xFF1C1B19.toInt(); val soft = 0xFF5F5C55.toInt()
        val t = RectF(40f, 70f, w - 40f, h - 70f); val tooth = 24f
        val path = Path()
        path.moveTo(t.left, t.top)
        var x = t.left; var up = false
        while (x < t.right) { x += tooth; path.lineTo(min(x, t.right), t.top + if (up) 0f else 16f); up = !up }
        path.lineTo(t.right, t.bottom); x = t.right; up = false
        while (x > t.left) { x -= tooth; path.lineTo(max(x, t.left), t.bottom - if (up) 0f else 16f); up = !up }
        path.close()
        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = paper; setShadowLayer(30f, 0f, 16f, 0x66000000) })
        val mono = "monospace"
        c.drawText("*** KHAAS RECORDS ***", w / 2, t.top + 70f, paint(ink, 30f, bold = true, family = mono).apply { textAlign = Paint.Align.CENTER })
        c.drawText("ORDER #" + (((s.title + s.artist).hashCode() and 0xFFFF).toString().padStart(5, '0')) + " · " + today(), w / 2, t.top + 108f, paint(soft, 24f, family = mono).apply { textAlign = Paint.Align.CENTER })
        drawCover(c, s.art, g.cover, 4f, s.accent, shadow = false, gray = true, border = withAlpha(ink, 0.4f), borderW = 2f)
        val dash = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3f; color = withAlpha(ink, 0.45f); pathEffect = DashPathEffect(floatArrayOf(14f, 10f), 0f) }
        c.drawLine(g.lyric.left, g.lyric.top - 18f, g.lyric.right, g.lyric.top - 18f, dash)
        c.drawLine(g.lyric.left, g.lyric.bottom + 18f, g.lyric.right, g.lyric.bottom + 18f, dash)
        content(ctx, c, s, g, Pal(ink, soft, ink, withAlpha(ink, 0.18f), ink, quoteFont = mono, quoteItalic = false, textFont = mono, quoteGlyph = false, upper = true, brandRight = true))
        c.drawText("THANK YOU FOR LISTENING", g.bars.left, g.footY - 8f, paint(soft, 24f, bold = true, family = mono))
    }

    // ------------------------------------------------------------------------------------------ PAPER
    private fun paper(ctx: Context, c: Canvas, s: CardSpec, g: Geo) {
        val w = s.width.toFloat(); val h = s.height.toFloat()
        val ink = 0xFF111111.toInt(); val soft = 0xFF55514A.toInt()
        c.drawColor(0xFFF3EFE6.toInt())
        val a = vivid(s.accent)
        c.drawCircle(w * 0.92f, g.cover.top + g.cover.height() * 0.2f, w * 0.26f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = lighten(a, 0.2f) })
        c.drawRect(0f, 0f, w, 22f, Paint().apply { color = a })
        val cr = g.cover
        c.drawRect(cr.left + 16f, cr.top + 16f, cr.right + 16f, cr.bottom + 16f, Paint().apply { color = ink })
        drawCover(c, s.art, cr, 0f, s.accent, shadow = false, border = ink, borderW = 5f)
        content(ctx, c, s, g, Pal(ink, soft, ink, withAlpha(ink, 0.15f), ink, quoteFont = "serif", textFont = "serif"))
    }

    // ------------------------------------------------------------------------------------------ BIG TYPE
    private fun bigType(ctx: Context, c: Canvas, s: CardSpec, g: Geo) {
        val w = s.width.toFloat(); val h = s.height.toFloat()
        val a = vivid(s.accent)
        c.drawRect(0f, 0f, w, h, Paint().apply { shader = LinearGradient(0f, 0f, w, h, darken(a, 0.45f), darken(shiftHue(a, 45f), 0.7f), Shader.TileMode.CLAMP) })
        c.drawCircle(w * 1.0f, 0f, w * 0.7f, Paint().apply { shader = RadialGradient(w, 0f, w * 0.7f, withAlpha(lighten(a, 0.2f), 0.4f), 0, Shader.TileMode.CLAMP) })
        c.drawText("“", g.lyric.left - 10f, g.lyric.top + 40f, paint(withAlpha(WHITE, 0.14f), 520f, bold = true, family = "serif"))
        drawCover(c, s.art, g.cover, g.cover.width() * 0.2f, s.accent, border = withAlpha(WHITE, 0.5f), borderW = 3f)
        content(ctx, c, s, g, Pal(WHITE, withAlpha(WHITE, 0.78f), WHITE, withAlpha(WHITE, 0.25f), WHITE, quoteFont = "sans-serif-black", quoteItalic = false, quoteGlyph = false, lyricBold = true))
    }

    // ------------------------------------------------------------------------------------------ small drawing helpers for the newer looks
    private fun heart(c: Canvas, cx: Float, cy: Float, size: Float, p: Paint) {
        val path = Path()
        path.moveTo(cx, cy + size * 0.35f)
        path.cubicTo(cx - size * 0.9f, cy - size * 0.15f, cx - size * 0.45f, cy - size * 0.75f, cx, cy - size * 0.3f)
        path.cubicTo(cx + size * 0.45f, cy - size * 0.75f, cx + size * 0.9f, cy - size * 0.15f, cx, cy + size * 0.35f)
        path.close(); c.drawPath(path, p)
    }

    private fun vGradient(c: Canvas, w: Float, h: Float, colors: IntArray, pos: FloatArray? = null) =
        c.drawRect(0f, 0f, w, h, Paint().apply { shader = LinearGradient(0f, 0f, 0f, h, colors, pos, Shader.TileMode.CLAMP) })

    // ------------------------------------------------------------------------------------------ SUNSET
    private fun sunset(ctx: Context, c: Canvas, s: CardSpec, g: Geo) {
        val w = s.width.toFloat(); val h = s.height.toFloat()
        vGradient(c, w, h, intArrayOf(0xFF2B1055.toInt(), 0xFF7B2F8E.toInt(), 0xFFFF5E7E.toInt(), 0xFFFFB36B.toInt()), floatArrayOf(0f, 0.35f, 0.75f, 1f))
        c.drawRect(0f, 0f, w, h, Paint().apply { color = withAlpha(vivid(s.accent), 0.16f) })
        val sx = w * 0.5f; val sy = h * 0.66f; val sr = w * 0.42f
        c.drawCircle(sx, sy, sr, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(sx, sy - sr, sx, sy + sr, 0xFFFFF1A8.toInt(), 0xFFFF4F8B.toInt(), Shader.TileMode.CLAMP); alpha = 150 })
        c.save(); c.clipPath(Path().apply { addCircle(sx, sy, sr, Path.Direction.CW) })
        var by = sy; var bh = 6f
        while (by < sy + sr) { c.drawRect(sx - sr, by, sx + sr, by + bh, Paint().apply { color = 0xFF7B2F8E.toInt(); alpha = 200 }); by += bh + 26f; bh += 3f }
        c.restore()
        c.drawRect(0f, h * 0.5f, w, h, Paint().apply { shader = LinearGradient(0f, h * 0.5f, 0f, h, 0, 0xAA1A0B2E.toInt(), Shader.TileMode.CLAMP) })
        drawCover(c, s.art, g.cover, g.cover.width() * 0.08f, s.accent, border = withAlpha(WHITE, 0.55f), borderW = 4f)
        content(ctx, c, s, g, Pal(WHITE, withAlpha(WHITE, 0.85f), 0xFFFFE0B0.toInt(), withAlpha(WHITE, 0.3f), WHITE))
    }

    // ------------------------------------------------------------------------------------------ MIDNIGHT
    private fun midnight(ctx: Context, c: Canvas, s: CardSpec, g: Geo) {
        val w = s.width.toFloat(); val h = s.height.toFloat()
        vGradient(c, w, h, intArrayOf(0xFF050B24.toInt(), 0xFF141B55.toInt(), 0xFF2A1A57.toInt()))
        val rnd = Random((s.title + s.artist).hashCode().toLong())
        val star = Paint(Paint.ANTI_ALIAS_FLAG)
        repeat(170) { star.color = withAlpha(WHITE, 0.15f + rnd.nextFloat() * 0.6f); c.drawCircle(rnd.nextFloat() * w, rnd.nextFloat() * h, 1.5f + rnd.nextFloat() * 3f, star) }
        repeat(14) {
            val x = rnd.nextFloat() * w; val y = rnd.nextFloat() * h * 0.6f; val r = 5f + rnd.nextFloat() * 5f
            c.drawCircle(x, y, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = WHITE; setShadowLayer(r * 4f, 0f, 0f, 0xFFB9C4FF.toInt()) })
        }
        val mx = w * 0.84f; val my = 150f
        val moon = Path().apply { addCircle(mx, my, 80f, Path.Direction.CW) }
        moon.op(Path().apply { addCircle(mx + 42f, my - 22f, 72f, Path.Direction.CW) }, Path.Op.DIFFERENCE)
        c.drawPath(moon, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF3EFD8.toInt(); setShadowLayer(50f, 0f, 0f, 0x88F3EFD8.toInt()) })
        drawCover(c, s.art, g.cover, g.cover.width() * 0.1f, s.accent, border = withAlpha(0xFFB9C4FF.toInt(), 0.6f), borderW = 3f)
        content(ctx, c, s, g, Pal(WHITE, 0xCCC8D0FF.toInt(), 0xFFBFC8FF.toInt(), withAlpha(WHITE, 0.22f), WHITE))
    }

    // ------------------------------------------------------------------------------------------ FILM
    private fun film(ctx: Context, c: Canvas, s: CardSpec, g: Geo) {
        val w = s.width.toFloat(); val h = s.height.toFloat()
        val cream = 0xFFF3E9D2.toInt(); val amber = 0xFFE9B44C.toInt()
        c.drawColor(0xFF121110.toInt())
        val strip = Paint().apply { color = 0xFF1E1C1A.toInt() }
        c.drawRect(8f, 0f, 74f, h, strip); c.drawRect(w - 74f, 0f, w - 8f, h, strip)
        val hole = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFEDE6D6.toInt(); alpha = 215 }
        var y = 22f
        while (y < h) { c.drawRoundRect(RectF(25f, y, 57f, y + 44f), 8f, 8f, hole); c.drawRoundRect(RectF(w - 57f, y, w - 25f, y + 44f), 8f, 8f, hole); y += 78f }
        val no = ((s.title + s.artist).hashCode() and 0xFF) % 36 + 1
        c.drawText("KHAAS 400  ▸  $no  ▸  ${no}A", w / 2, 96f, paint(amber, 26f, bold = true, family = "monospace", spacing = 0.2f).apply { textAlign = Paint.Align.CENTER })
        val fr = RectF(g.cover.left - 14f, g.cover.top - 14f, g.cover.right + 14f, g.cover.bottom + 14f)
        c.drawRoundRect(fr, 8f, 8f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2A2825.toInt() })
        drawCover(c, s.art, g.cover, 4f, s.accent, shadow = false, border = amber, borderW = 3f)
        content(ctx, c, s, g, Pal(cream, 0xFFC9B98F.toInt(), amber, withAlpha(cream, 0.2f), cream, quoteFont = "monospace", quoteItalic = false, textFont = "sans-serif-condensed", quoteGlyph = false))
    }

    // ------------------------------------------------------------------------------------------ RETRO
    private fun retro(ctx: Context, c: Canvas, s: CardSpec, g: Geo) {
        val w = s.width.toFloat(); val h = s.height.toFloat()
        vGradient(c, w, h, intArrayOf(0xFF14022B.toInt(), 0xFF3B0A5E.toInt(), 0xFF8A1C8F.toInt()), floatArrayOf(0f, 0.6f, 1f))
        val sx = w * 0.78f; val sy = h * 0.2f; val sr = w * 0.3f
        c.drawCircle(sx, sy, sr, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(sx, sy - sr, sx, sy + sr, 0xFFFFE45E.toInt(), 0xFFFF3D9A.toInt(), Shader.TileMode.CLAMP); alpha = 190 })
        c.save(); c.clipPath(Path().apply { addCircle(sx, sy, sr, Path.Direction.CW) })
        var by = sy; var bh = 5f
        while (by < sy + sr) { c.drawRect(sx - sr, by, sx + sr, by + bh, Paint().apply { color = 0xFF2C0A4A.toInt() }); by += bh + 22f; bh += 3f }
        c.restore()
        val horizon = h * 0.8f; val gp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF3DF2FF.toInt(); alpha = 70; strokeWidth = 3f }
        for (i in -10..10) c.drawLine(w / 2 + i * 34f, horizon, w / 2 + i * 190f, h, gp)
        var gy = horizon; var step = 14f
        while (gy < h) { c.drawLine(0f, gy, w, gy, gp); gy += step; step *= 1.35f }
        drawCover(c, s.art, g.cover, 18f, s.accent, border = 0xFF3DF2FF.toInt(), borderW = 4f)
        content(ctx, c, s, g, Pal(0xFFFFF3FF.toInt(), 0xFFE6B8FF.toInt(), 0xFF3DF2FF.toInt(), withAlpha(WHITE, 0.22f), WHITE, quoteFont = "sans-serif-medium", quoteGlyph = false))
    }

    // ------------------------------------------------------------------------------------------ LOVE
    private fun love(ctx: Context, c: Canvas, s: CardSpec, g: Geo) {
        val w = s.width.toFloat(); val h = s.height.toFloat()
        val rose = 0xFFE63965.toInt(); val ink = 0xFF4A1426.toInt(); val soft = 0xFF8A4A5E.toInt()
        c.drawRect(0f, 0f, w, h, Paint().apply { shader = LinearGradient(0f, 0f, w, h, 0xFFFFE3EA.toInt(), lighten(shiftHue(s.accent, 15f), 0.78f), Shader.TileMode.CLAMP) })
        val rnd = Random((s.title + s.artist).hashCode().toLong()); val hp = Paint(Paint.ANTI_ALIAS_FLAG)
        repeat(26) { hp.color = withAlpha(rose, 0.08f + rnd.nextFloat() * 0.18f); heart(c, rnd.nextFloat() * w, rnd.nextFloat() * h, 40f + rnd.nextFloat() * 120f, hp) }
        val cr = g.cover
        c.drawRoundRect(RectF(cr.left - 14f, cr.top - 14f, cr.right + 14f, cr.bottom + 14f), cr.width() * 0.09f, cr.width() * 0.09f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = WHITE; setShadowLayer(30f, 0f, 14f, 0x44000000) })
        drawCover(c, s.art, cr, cr.width() * 0.07f, s.accent, shadow = false, border = 0, borderW = 0f)
        heart(c, cr.right - 6f, cr.bottom - 6f, 110f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = rose; setShadowLayer(16f, 0f, 6f, 0x55000000) })
        content(ctx, c, s, g, Pal(ink, soft, rose, withAlpha(ink, 0.14f), ink))
    }

    // ------------------------------------------------------------------------------------------ MINIMAL
    private fun minimal(ctx: Context, c: Canvas, s: CardSpec, g: Geo) {
        val w = s.width.toFloat(); val h = s.height.toFloat()
        val ink = 0xFF16181C.toInt(); val soft = 0xFF6B7078.toInt()
        c.drawColor(0xFFFAFAF7.toInt())
        c.drawRect(RectF(40f, 40f, w - 40f, h - 40f), Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f; color = withAlpha(ink, 0.16f) })
        c.drawRect(84f, 70f, 204f, 80f, Paint().apply { color = darken(vivid(s.accent), 0.1f) })
        drawCover(c, s.art, g.cover, 6f, s.accent, shadow = false, border = withAlpha(ink, 0.12f), borderW = 2f)
        content(ctx, c, s, g, Pal(ink, soft, darken(vivid(s.accent), 0.1f), withAlpha(ink, 0.12f), ink, quoteFont = "sans-serif-light", quoteItalic = false, quoteGlyph = false))
    }

    // ------------------------------------------------------------------------------------------ MONO
    private fun mono(ctx: Context, c: Canvas, s: CardSpec, g: Geo) {
        val w = s.width.toFloat(); val h = s.height.toFloat()
        c.drawColor(0xFF0A0A0A.toInt())
        val rnd = Random((s.title + s.artist).hashCode().toLong()); val dot = Paint()
        repeat(2500) { dot.color = withAlpha(WHITE, 0.03f + rnd.nextFloat() * 0.05f); val gx = rnd.nextFloat() * w; val gy = rnd.nextFloat() * h; c.drawRect(gx, gy, gx + 2f, gy + 2f, dot) }
        c.drawRect(RectF(44f, 44f, w - 44f, h - 44f), Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f; color = withAlpha(WHITE, 0.5f) })
        drawCover(c, s.art, g.cover, 0f, s.accent, shadow = false, gray = true, border = withAlpha(WHITE, 0.6f), borderW = 3f)
        content(ctx, c, s, g, Pal(WHITE, 0xFFAAAAAA.toInt(), WHITE, withAlpha(WHITE, 0.22f), WHITE, quoteFont = "serif"))
    }

    // ------------------------------------------------------------------------------------------ OCEAN
    private fun ocean(ctx: Context, c: Canvas, s: CardSpec, g: Geo) {
        val w = s.width.toFloat(); val h = s.height.toFloat()
        vGradient(c, w, h, intArrayOf(0xFF0B7A9E.toInt(), 0xFF0A4F86.toInt(), 0xFF06214F.toInt()))
        c.drawRect(0f, 0f, w, h, Paint().apply { color = withAlpha(vivid(s.accent), 0.12f) })
        val rnd = Random((s.title + s.artist).hashCode().toLong())
        val bub = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3f }
        repeat(26) { bub.color = withAlpha(WHITE, 0.1f + rnd.nextFloat() * 0.25f); c.drawCircle(rnd.nextFloat() * w, rnd.nextFloat() * h, 8f + rnd.nextFloat() * 36f, bub) }
        for (i in 0 until 3) {
            val y0 = h * (0.66f + 0.08f * i); val path = Path(); path.moveTo(0f, h); path.lineTo(0f, y0)
            var x = 0f
            while (x <= w) { path.lineTo(x, y0 + 26f * sin(x / w * 2f * Math.PI.toFloat() * (1.5f + i * 0.4f) + i).toFloat()); x += 12f }
            path.lineTo(w, h); path.close()
            c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(if (i == 0) 0xFF5FD8F0.toInt() else WHITE, 0.10f + 0.04f * i) })
        }
        drawCover(c, s.art, g.cover, g.cover.width() * 0.1f, s.accent, border = withAlpha(WHITE, 0.6f), borderW = 4f)
        content(ctx, c, s, g, Pal(WHITE, withAlpha(WHITE, 0.82f), 0xFF9DF3FF.toInt(), withAlpha(WHITE, 0.26f), WHITE))
    }

    // ------------------------------------------------------------------------------------------ SAKURA
    private fun flower(c: Canvas, cx: Float, cy: Float, r: Float, p: Paint) {
        for (i in 0 until 5) { c.save(); c.translate(cx, cy); c.rotate(i * 72f); c.drawOval(RectF(-r * 0.42f, -r, r * 0.42f, 0f), p); c.restore() }
        c.drawCircle(cx, cy, r * 0.22f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFD36B.toInt() })
    }

    private fun sakura(ctx: Context, c: Canvas, s: CardSpec, g: Geo) {
        val w = s.width.toFloat(); val h = s.height.toFloat()
        val ink = 0xFF3D1F2B.toInt(); val soft = 0xFF86596A.toInt(); val pink = 0xFFFF8FB3.toInt()
        vGradient(c, w, h, intArrayOf(0xFFFFF1F5.toInt(), 0xFFFFD9E4.toInt()))
        val rnd = Random((s.title + s.artist).hashCode().toLong()); val pp = Paint(Paint.ANTI_ALIAS_FLAG)
        repeat(38) {
            pp.color = withAlpha(pink, 0.25f + rnd.nextFloat() * 0.45f)
            c.save(); c.translate(rnd.nextFloat() * w, rnd.nextFloat() * h); c.rotate(rnd.nextFloat() * 360f)
            val k = 0.6f + rnd.nextFloat() * 0.9f; c.drawOval(RectF(-16f * k, -9f * k, 16f * k, 9f * k), pp); c.restore()
        }
        val br = Path().apply { moveTo(w + 20f, 190f); cubicTo(w * 0.8f, 150f, w * 0.62f, 90f, w * 0.38f, 40f) }
        c.drawPath(br, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 11f; strokeCap = Paint.Cap.ROUND; color = 0xFF6B4636.toInt() })
        val fp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFB3CB.toInt() }
        flower(c, w * 0.86f, 176f, 42f, fp); flower(c, w * 0.68f, 112f, 50f, fp); flower(c, w * 0.5f, 62f, 38f, fp); flower(c, w * 0.93f, 262f, 30f, fp)
        drawCover(c, s.art, g.cover, g.cover.width() * 0.1f, s.accent, border = WHITE, borderW = 8f)
        content(ctx, c, s, g, Pal(ink, soft, 0xFFE0457B.toInt(), withAlpha(ink, 0.13f), ink))
    }

    // ------------------------------------------------------------------------------------------ BLUEPRINT
    private fun blueprint(ctx: Context, c: Canvas, s: CardSpec, g: Geo) {
        val w = s.width.toFloat(); val h = s.height.toFloat()
        c.drawColor(0xFF0D3B8C.toInt())
        val thin = Paint().apply { color = withAlpha(WHITE, 0.10f); strokeWidth = 2f }
        val thick = Paint().apply { color = withAlpha(WHITE, 0.22f); strokeWidth = 3f }
        var x = 0f; var i = 0; while (x <= w) { c.drawLine(x, 0f, x, h, if (i % 5 == 0) thick else thin); x += 60f; i++ }
        var y = 0f; i = 0; while (y <= h) { c.drawLine(0f, y, w, y, if (i % 5 == 0) thick else thin); y += 60f; i++ }
        val cr = g.cover; val lp = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3f; color = WHITE }
        val o = RectF(cr.left - 22f, cr.top - 22f, cr.right + 22f, cr.bottom + 22f)
        c.drawRect(o, lp.apply { pathEffect = DashPathEffect(floatArrayOf(16f, 10f), 0f) })
        c.drawText("FIG. 1", o.left, o.top - 12f, paint(WHITE, 24f, bold = true, family = "monospace", alpha = 0.85f))
        c.drawText("${cr.width().toInt()} × ${cr.height().toInt()}", o.right, o.bottom + 32f, paint(WHITE, 22f, family = "monospace", alpha = 0.7f).apply { textAlign = Paint.Align.RIGHT })
        drawCover(c, s.art, cr, 0f, s.accent, shadow = false, border = WHITE, borderW = 3f)
        content(ctx, c, s, g, Pal(WHITE, 0xFFB8D0FF.toInt(), WHITE, withAlpha(WHITE, 0.25f), WHITE, quoteFont = "monospace", quoteItalic = false, textFont = "monospace", quoteGlyph = false))
    }

    // ------------------------------------------------------------------------------------------ POP
    private fun pop(ctx: Context, c: Canvas, s: CardSpec, g: Geo) {
        val w = s.width.toFloat(); val h = s.height.toFloat()
        val red = 0xFFE63946.toInt(); val black = 0xFF111111.toInt()
        c.drawColor(0xFFFFD23F.toInt())
        val dp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = red }
        var yy = 0f; var row = 0
        while (yy < h * 0.5f) {
            var xx = if (row % 2 == 0) 0f else 20f
            while (xx < w + 20f) {
                val d = Math.hypot((w - xx).toDouble(), yy.toDouble()).toFloat()
                val r = 17f * (1f - d / (w * 1.05f)); if (r > 1.5f) c.drawCircle(xx, yy, r, dp)
                xx += 40f
            }
            yy += 20f; row++
        }
        val cr = g.cover
        c.drawRect(cr.left + 18f, cr.top + 18f, cr.right + 18f, cr.bottom + 18f, Paint().apply { color = black })
        drawCover(c, s.art, cr, 0f, s.accent, shadow = false, border = black, borderW = 8f)
        content(ctx, c, s, g, Pal(black, 0xFF3A3A3A.toInt(), red, withAlpha(black, 0.2f), black, quoteFont = "sans-serif-black", quoteItalic = false, quoteGlyph = false, lyricBold = true))
    }

    // ------------------------------------------------------------------------------------------ CHALK
    private fun chalk(ctx: Context, c: Canvas, s: CardSpec, g: Geo) {
        val w = s.width.toFloat(); val h = s.height.toFloat()
        val chalk = 0xFFF1F1E6.toInt()
        c.drawColor(0xFF1F2A26.toInt())
        val rnd = Random((s.title + s.artist).hashCode().toLong()); val smudge = Paint(Paint.ANTI_ALIAS_FLAG)
        repeat(26) { smudge.color = withAlpha(WHITE, 0.012f + rnd.nextFloat() * 0.02f); c.drawCircle(rnd.nextFloat() * w, rnd.nextFloat() * h, 80f + rnd.nextFloat() * 260f, smudge) }
        val wood = Paint().apply { color = 0xFF8B5A2B.toInt() }
        c.drawRect(0f, 0f, w, 26f, wood); c.drawRect(0f, h - 26f, w, h, wood); c.drawRect(0f, 0f, 26f, h, wood); c.drawRect(w - 26f, 0f, w, h, wood)
        val cr = g.cover
        c.drawRect(RectF(cr.left - 16f, cr.top - 16f, cr.right + 16f, cr.bottom + 16f), Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 4f; color = withAlpha(chalk, 0.85f); pathEffect = DashPathEffect(floatArrayOf(22f, 9f), 0f) })
        drawCover(c, s.art, cr, 6f, s.accent, shadow = false, border = withAlpha(chalk, 0.5f), borderW = 2f)
        content(ctx, c, s, g, Pal(chalk, withAlpha(chalk, 0.75f), 0xFFFFE27A.toInt(), withAlpha(chalk, 0.22f), chalk, quoteFont = "cursive", quoteItalic = false, textFont = "sans-serif", quoteGlyph = false))
    }

    // ------------------------------------------------------------------------------------------ NEWSPAPER
    private fun news(ctx: Context, c: Canvas, s: CardSpec, g: Geo) {
        val w = s.width.toFloat(); val h = s.height.toFloat()
        val ink = 0xFF1A1A1A.toInt(); val soft = 0xFF555048.toInt()
        c.drawColor(0xFFEDE6D3.toInt())
        c.drawText("THE KHAAS TIMES", w / 2, 92f, paint(ink, 54f, bold = true, family = "serif", spacing = 0.04f).apply { textAlign = Paint.Align.CENTER })
        val rule = Paint().apply { color = ink }
        c.drawRect(84f, 104f, w - 84f, 108f, rule); c.drawRect(84f, 113f, w - 84f, 115f, rule)
        drawCover(c, s.art, g.cover, 0f, s.accent, shadow = false, gray = true, border = ink, borderW = 3f)
        content(ctx, c, s, g, Pal(ink, soft, ink, withAlpha(ink, 0.16f), ink, quoteFont = "serif", textFont = "serif", quoteGlyph = true))
    }

    // ------------------------------------------------------------------------------------------ GOLD
    private fun gold(ctx: Context, c: Canvas, s: CardSpec, g: Geo) {
        val w = s.width.toFloat(); val h = s.height.toFloat()
        val gold = 0xFFD4AF37.toInt(); val ivory = 0xFFF5E6B8.toInt()
        vGradient(c, w, h, intArrayOf(0xFF171309.toInt(), 0xFF0A0A0A.toInt(), 0xFF1C150A.toInt()))
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = gold }
        c.drawRect(RectF(36f, 36f, w - 36f, h - 36f), line.apply { strokeWidth = 4f })
        c.drawRect(RectF(54f, 54f, w - 54f, h - 54f), line.apply { strokeWidth = 1.5f })
        val dia = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = gold }
        for ((dx, dy) in listOf(36f to 36f, w - 36f to 36f, 36f to h - 36f, w - 36f to h - 36f)) {
            c.save(); c.translate(dx, dy); c.rotate(45f); c.drawRect(-13f, -13f, 13f, 13f, dia); c.restore()
        }
        drawCover(c, s.art, g.cover, 4f, s.accent, shadow = true, border = gold, borderW = 5f)
        content(ctx, c, s, g, Pal(ivory, 0xFFB8A272.toInt(), gold, withAlpha(ivory, 0.2f), ivory, quoteFont = "serif", quoteItalic = true))
    }

    // ------------------------------------------------------------------------------------------ CANDY
    private fun candy(ctx: Context, c: Canvas, s: CardSpec, g: Geo) {
        val w = s.width.toFloat(); val h = s.height.toFloat()
        c.drawRect(0f, 0f, w, h, Paint().apply { shader = LinearGradient(0f, 0f, w, h, intArrayOf(0xFFFFD1F0.toInt(), 0xFFC5E3FF.toInt(), 0xFFFFF3B0.toInt()), null, Shader.TileMode.CLAMP) })
        val blobs = listOf(Triple(w * 0.1f, h * 0.12f, 0xFFFF8AD0.toInt()), Triple(w * 0.95f, h * 0.35f, 0xFF8AC8FF.toInt()), Triple(w * 0.15f, h * 0.88f, 0xFFFFE27A.toInt()))
        for ((bx, by, col) in blobs) c.drawCircle(bx, by, w * 0.55f, Paint().apply { shader = RadialGradient(bx, by, w * 0.55f, withAlpha(col, 0.55f), 0, Shader.TileMode.CLAMP) })
        val cr = g.cover
        c.drawRoundRect(RectF(cr.left - 14f, cr.top - 14f, cr.right + 14f, cr.bottom + 14f), 48f, 48f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = WHITE; setShadowLayer(34f, 0f, 16f, 0x33000000) })
        drawCover(c, s.art, cr, 38f, s.accent, shadow = false, border = 0, borderW = 0f)
        content(ctx, c, s, g, Pal(0xFF3A2A5E.toInt(), 0xFF7C6BA6.toInt(), 0xFFFF5FA2.toInt(), withAlpha(0xFF3A2A5E.toInt(), 0.14f), 0xFF3A2A5E.toInt(), quoteFont = "sans-serif-medium", quoteItalic = false, quoteGlyph = false))
    }

    // ------------------------------------------------------------------------------------------ LENS GLASS / TRANSPARENT GLASS
    /** One glass capsule: faint body, a sheen on the upper half and a rim that fades away from the light. */
    private fun glassPane(c: Canvas, r: RectF, rad: Float, tint: Int, fill: Float, rimW: Float = 3f) {
        val rr = min(rad, min(r.width(), r.height()) / 2f)
        c.drawRoundRect(r, rr, rr, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, r.top, 0f, r.bottom, withAlpha(tint, fill * 1.5f), withAlpha(tint, fill * 0.6f), Shader.TileMode.CLAMP)
        })
        c.save()
        c.clipPath(Path().apply { addRoundRect(r, rr, rr, Path.Direction.CW) })
        c.drawRect(r.left, r.top, r.right, r.top + r.height() * 0.45f, Paint().apply {
            shader = LinearGradient(0f, r.top, 0f, r.top + r.height() * 0.45f, withAlpha(WHITE, 0.11f), 0x00FFFFFF, Shader.TileMode.CLAMP)
        })
        c.restore()
        c.drawRoundRect(r, rr, rr, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = rimW
            shader = LinearGradient(r.left, r.top, r.right, r.bottom, withAlpha(WHITE, 0.62f), withAlpha(WHITE, 0.07f), Shader.TileMode.CLAMP)
        })
    }

    private fun lensGlassCard(ctx: Context, c: Canvas, s: CardSpec, g: Geo) {
        val w = s.width.toFloat(); val h = s.height.toFloat()
        c.drawColor(0xFF000000.toInt())
        // the aurora of the Lens Glass theme: three fixed soft lights, never recoloured by the album
        val big = max(w, h)
        val lights = arrayOf(
            floatArrayOf(w * 0.20f, h * 0.14f, 0.40f), floatArrayOf(w * 0.88f, h * 0.52f, 0.30f), floatArrayOf(w * 0.45f, h * 0.92f, 0.28f)
        )
        val lightCol = intArrayOf(0xFF3E7BFF.toInt(), 0xFF8A5CFF.toInt(), 0xFF19D3C5.toInt())
        for (i in lights.indices) {
            val x = lights[i][0]; val y = lights[i][1]
            c.drawCircle(x, y, big * 0.62f, Paint().apply { shader = RadialGradient(x, y, big * 0.62f, withAlpha(lightCol[i], lights[i][2]), 0x00000000, Shader.TileMode.CLAMP) })
        }
        val tint = 0xFFBFD9FF.toInt()
        // a big capsule behind everything, a smaller one under the lyric
        glassPane(c, RectF(44f, 44f, w - 44f, h - 44f), 90f, tint, 0.05f, 3f)
        glassPane(c, RectF(g.lyric.left - 28f, g.lyric.top - 14f, g.lyric.right + 28f, g.lyric.bottom + 14f), 52f, tint, 0.07f, 2.5f)
        val cr = g.cover
        // the cover sits in a lens: a soft glow ring and a bright rim
        c.drawRoundRect(RectF(cr.left - 12f, cr.top - 12f, cr.right + 12f, cr.bottom + 12f), cr.width() * 0.12f, cr.width() * 0.12f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF000000.toInt(); setShadowLayer(40f, 0f, 18f, withAlpha(tint, 0.28f)) })
        drawCover(c, s.art, cr, cr.width() * 0.10f, s.accent, shadow = false, border = withAlpha(WHITE, 0.55f), borderW = 3.5f)
        // progress as a glass pill
        glassPane(c, RectF(g.bars.left - 10f, g.bars.top - 6f, g.bars.right + 10f, g.bars.bottom + 6f), 60f, tint, 0.05f, 2f)
        content(ctx, c, s, g, Pal(WHITE, withAlpha(WHITE, 0.74f), tint, withAlpha(WHITE, 0.22f), WHITE, quoteFont = "sans-serif-medium", quoteItalic = false, quoteGlyph = false))
    }

    private fun clearGlassCard(ctx: Context, c: Canvas, s: CardSpec, g: Geo) {
        val w = s.width.toFloat(); val h = s.height.toFloat()
        // the picture shines through a frosted pane: this is the see-through look of Transparent Glass
        drawBackdrop(c, s.art, s.width, s.height, darken(s.accent, 0.55f))
        c.drawRect(0f, 0f, w, h, Paint().apply { shader = LinearGradient(0f, 0f, 0f, h, withAlpha(0xFF0C0F16.toInt(), 0.10f), withAlpha(0xFF0C0F16.toInt(), 0.45f), Shader.TileMode.CLAMP) })
        val panel = RectF(48f, 48f, w - 48f, h - 48f)
        glassPane(c, panel, 84f, WHITE, 0.10f, 3.5f)
        // light catching the upper-left edge
        c.save(); c.clipPath(Path().apply { addRoundRect(panel, 84f, 84f, Path.Direction.CW) })
        c.drawCircle(panel.left + 40f, panel.top + 40f, w * 0.55f, Paint().apply { shader = RadialGradient(panel.left + 40f, panel.top + 40f, w * 0.55f, withAlpha(WHITE, 0.16f), 0x00FFFFFF, Shader.TileMode.CLAMP) })
        c.restore()
        val cr = g.cover
        glassPane(c, RectF(cr.left - 18f, cr.top - 18f, cr.right + 18f, cr.bottom + 18f), cr.width() * 0.14f, WHITE, 0.14f, 3f)
        drawCover(c, s.art, cr, cr.width() * 0.09f, s.accent, shadow = true, border = withAlpha(WHITE, 0.45f), borderW = 2.5f)
        glassPane(c, RectF(g.lyric.left - 26f, g.lyric.top - 12f, g.lyric.right + 26f, g.lyric.bottom + 12f), 48f, WHITE, 0.10f, 2.5f)
        content(ctx, c, s, g, Pal(WHITE, withAlpha(WHITE, 0.82f), WHITE, withAlpha(WHITE, 0.28f), WHITE, quoteFont = "sans-serif-medium", quoteItalic = false, quoteGlyph = false))
    }

    // ------------------------------------------------------------------------------------------ MAGENTA DOODLE
    private fun starPath(cx: Float, cy: Float, r: Float, out: Path = Path()): Path {
        out.reset()
        for (i in 0 until 10) {
            val rr = if (i % 2 == 0) r else r * 0.45f
            val a = Math.toRadians(-90.0 + i * 36.0)
            val x = cx + (rr * cos(a)).toFloat(); val y = cy + (rr * sin(a)).toFloat()
            if (i == 0) out.moveTo(x, y) else out.lineTo(x, y)
        }
        out.close(); return out
    }

    private fun heartPath(cx: Float, cy: Float, r: Float): Path = Path().apply {
        moveTo(cx, cy + r * 0.9f)
        cubicTo(cx - r * 1.25f, cy + r * 0.15f, cx - r * 0.95f, cy - r * 0.95f, cx, cy - r * 0.3f)
        cubicTo(cx + r * 0.95f, cy - r * 0.95f, cx + r * 1.25f, cy + r * 0.15f, cx, cy + r * 0.9f)
        close()
    }

    private fun doodleCard(ctx: Context, c: Canvas, s: CardSpec, g: Geo) {
        val w = s.width.toFloat(); val h = s.height.toFloat()
        val ink = 0xFF2B2340.toInt(); val magenta = 0xFFD1127F.toInt(); val hot = 0xFFFF4FB8.toInt(); val pink = 0xFFF7A8DC.toInt()
        c.drawRect(0f, 0f, w, h, Paint().apply { shader = LinearGradient(0f, 0f, w, h, intArrayOf(0xFFFFE3F6.toInt(), 0xFFFBC4EA.toInt(), 0xFFE7C6FF.toInt()), null, Shader.TileMode.CLAMP) })
        // notebook dots
        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(magenta, 0.16f) }
        var gy = 70f
        while (gy < h) { var gx = 70f; while (gx < w) { c.drawCircle(gx, gy, 3.2f, dot); gx += 70f }; gy += 70f }
        // hand-drawn dashed frame
        c.drawRoundRect(RectF(38f, 38f, w - 38f, h - 38f), 56f, 56f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 5f; color = magenta; pathEffect = DashPathEffect(floatArrayOf(26f, 16f), 0f); strokeCap = Paint.Cap.ROUND
        })
        // doodles: stars, hearts, sparkles scattered deterministically around the edges
        val rnd = Random(s.title.hashCode().toLong() xor 0x51D0L)
        val cols = intArrayOf(hot, pink, 0xFFB06CFF.toInt(), 0xFF35D0E8.toInt(), 0xFFFFC83D.toInt())
        val fillP = Paint(Paint.ANTI_ALIAS_FLAG); val strokeP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 4f; color = ink }
        for (i in 0 until 16) {
            val side = i % 4
            val x = when (side) { 0 -> 70f + rnd.nextFloat() * 90f; 1 -> w - 70f - rnd.nextFloat() * 90f; else -> 120f + rnd.nextFloat() * (w - 240f) }
            val y = when (side) { 2 -> 78f + rnd.nextFloat() * 60f; 3 -> h - 78f - rnd.nextFloat() * 60f; else -> 160f + rnd.nextFloat() * (h - 320f) }
            val r = 20f + rnd.nextFloat() * 22f
            fillP.color = cols[i % cols.size]
            c.save(); c.rotate(rnd.nextFloat() * 50f - 25f, x, y)
            val path = if (i % 3 == 0) heartPath(x, y, r) else starPath(x, y, r)
            c.drawPath(path, fillP); c.drawPath(path, strokeP); c.restore()
        }
        // the cover as a sticker: thick ink outline, a little tilt, a hard pink shadow
        val cr = g.cover
        c.save(); c.rotate(-2.6f, cr.centerX(), cr.centerY())
        c.drawRoundRect(RectF(cr.left + 16f, cr.top + 16f, cr.right + 16f, cr.bottom + 16f), 44f, 44f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = hot })
        c.drawRoundRect(RectF(cr.left - 12f, cr.top - 12f, cr.right + 12f, cr.bottom + 12f), 50f, 50f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = WHITE })
        drawCover(c, s.art, cr, 40f, s.accent, shadow = false, border = ink, borderW = 7f)
        c.restore()
        // tape on the cover
        c.save(); c.rotate(-8f, cr.centerX(), cr.top)
        c.drawRect(cr.centerX() - 80f, cr.top - 30f, cr.centerX() + 80f, cr.top + 12f, Paint().apply { color = withAlpha(0xFFFFC83D.toInt(), 0.85f) })
        c.restore()
        content(ctx, c, s, g, Pal(ink, 0xFF6B4F8A.toInt(), magenta, withAlpha(ink, 0.16f), ink, quoteFont = "sans-serif-medium", quoteItalic = false, quoteGlyph = true, textFont = "sans-serif"))
    }

    // ------------------------------------------------------------------------------------------ SPIDER-VERSE
    private fun spiderCard(ctx: Context, c: Canvas, s: CardSpec, g: Geo) {
        val w = s.width.toFloat(); val h = s.height.toFloat()
        val ink = 0xFF0B0A14.toInt(); val red = 0xFFFF2D3D.toInt(); val cyan = 0xFF00E5FF.toInt(); val pink = 0xFFFF2EA6.toInt(); val yellow = 0xFFFFE600.toInt()
        c.drawColor(ink)
        // halftone dots that grow toward the bottom-right
        val dp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(red, 0.30f) }
        val gap = 34f
        var row = 0; var y = 0f
        while (y < h + gap) {
            var x = if (row % 2 == 0) 0f else gap / 2f
            while (x < w + gap) {
                val k = ((x / w) * 0.5f + (y / h) * 0.5f)
                c.drawCircle(x, y, 1.5f + 9f * k * k, dp)
                x += gap
            }
            y += gap * 0.5f; row++
        }
        // diagonal red slab
        c.save(); c.rotate(-7f, w / 2f, h * 0.5f)
        c.drawRect(-60f, h * 0.60f, w + 60f, h * 0.60f + 120f, Paint().apply { color = withAlpha(red, 0.88f) })
        c.drawRect(-60f, h * 0.60f + 120f, w + 60f, h * 0.60f + 132f, Paint().apply { color = cyan })
        c.restore()
        // RGB-split cover: cyan and pink ghosts, then the cover with a hard white border and a black offset shadow
        val cr = g.cover
        for ((dx, col) in listOf(-18f to cyan, 18f to pink)) {
            c.drawRect(RectF(cr.left + dx, cr.top + dx * 0.4f, cr.right + dx, cr.bottom + dx * 0.4f), Paint().apply { color = withAlpha(col, 0.85f) })
        }
        c.drawRect(RectF(cr.left + 22f, cr.top + 22f, cr.right + 22f, cr.bottom + 22f), Paint().apply { color = 0xFF000000.toInt() })
        drawCover(c, s.art, cr, 6f, s.accent, shadow = false, border = WHITE, borderW = 8f)
        // comic burst
        val bx = cr.right - 10f; val by = cr.top + 10f
        val burst = Path()
        for (i in 0 until 24) {
            val rr = if (i % 2 == 0) 92f else 52f
            val a = Math.toRadians(i * 15.0)
            val px = bx + (rr * cos(a)).toFloat(); val py = by + (rr * sin(a)).toFloat()
            if (i == 0) burst.moveTo(px, py) else burst.lineTo(px, py)
        }
        burst.close()
        c.drawPath(burst, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = yellow })
        c.drawPath(burst, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 6f; color = ink })
        c.drawText("♪", bx, by + 30f, paint(ink, 84f, bold = true).apply { textAlign = Paint.Align.CENTER })
        content(ctx, c, s, g, Pal(WHITE, 0xFFD8D4E6.toInt(), cyan, withAlpha(WHITE, 0.2f), WHITE, quoteFont = "sans-serif-black", quoteItalic = false, quoteGlyph = false, textFont = "sans-serif-condensed", upper = true, lyricBold = true))
    }
}
