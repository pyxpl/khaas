package com.khaas.player.reel

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * CHAT: the lyric becomes a text conversation. Lines alternate between "them" (left, grey) and "you" (right, coloured).
 * Just before the other side answers, three typing dots bounce; when the line starts the bubble pops in, the chat scrolls up
 * and the last sent bubble gets its read receipt ("Delivered" then "Read" in iMessage, grey then blue ticks in WhatsApp).
 * The chat window itself is the content; only the screen colour and the bars (header fill, message field) are backdrop,
 * so in OLED mode the conversation floats on pure black.
 */
internal class ChatStyle(
    val id: String, val label: String, val tagline: String, val swatchA: Int, val swatchB: Int,
    val bg: Int, val mine: Int, val theirs: Int, val text: Int, val headerBar: Int?, val field: Int,
    val centeredHeader: Boolean, val tickRead: Int, val badge: String
)

internal val IMESSAGE = ChatStyle(
    "CHAT_IMESSAGE", "iMessage Chat", "Lyrics as a text conversation: typing dots, bubbles, read receipts",
    0xFF0B84FE.toInt(), 0xFF000000.toInt(),
    bg = 0xFF000000.toInt(), mine = 0xFF0B84FE.toInt(), theirs = 0xFF26262A.toInt(), text = 0xFFFFFFFF.toInt(),
    headerBar = null, field = 0xFF1C1C1E.toInt(), centeredHeader = true, tickRead = 0xFF0B84FE.toInt(), badge = "CHAT"
)

internal val WHATSAPP = ChatStyle(
    "CHAT_WHATSAPP", "WhatsApp Chat", "Green bubbles, double ticks that turn blue, typing dots",
    0xFF25D366.toInt(), 0xFF0B141A.toInt(),
    bg = 0xFF0B141A.toInt(), mine = 0xFF005C4B.toInt(), theirs = 0xFF202C33.toInt(), text = 0xFFE9EDEF.toInt(),
    headerBar = 0xFF1F2C34.toInt(), field = 0xFF1F2C34.toInt(), centeredHeader = false, tickRead = 0xFF53BDEB.toInt(), badge = "CHAT"
)

private const val TYPING_OFF = 0
private const val TYPING_TIMED = 1     // dots in the last part of a sung line
private const val TYPING_ALWAYS = 2    // dots all through an intro or instrumental gap
private const val SETTLED_MS = 100000f // "long after the line began": every entrance has finished

/** One prepared bubble: text already wrapped and measured (done once per line, off the UI thread). */
private class ChatBubble(val layout: StaticLayout, val tr: StaticLayout?, val w: Float, val h: Float, val mine: Boolean)

/** Everything [ChatTemplate.compose] prepares for a line: the bubbles (oldest first, the sung line last) and the paint they share. */
private class ChatData(val bubbles: List<ChatBubble>, val paint: TextPaint, val trPaint: TextPaint)

internal abstract class ChatTemplate(private val st: ChatStyle) : ReelTemplate(st.id, st.label, st.tagline, st.swatchA, st.swatchB) {
    final override val bgColor = st.bg
    final override val badge = st.badge
    final override val usesLastLine = true

    /** Odd lines are "you" (right side, coloured), even lines are "them". */
    private fun mineAt(index: Int) = index % 2 == 1

    private fun wrap(text: String, p: TextPaint, maxW: Int, maxLines: Int): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, p, max(8, maxW))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false)
            .setMaxLines(maxLines).setEllipsize(TextUtils.TruncateAt.END).build()

    private fun widest(l: StaticLayout): Float {
        var w = 0f
        for (i in 0 until l.lineCount) w = max(w, l.getLineWidth(i))
        return ceil(w)
    }

    private fun colW(e: Env) = if (e.landscape) min(e.w, e.h * 0.95f) else e.w

    override fun compose(b: Beat, e: Env): Comp {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = e.m * 0.046f; typeface = Faces.regular; color = st.text }
        val trPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = e.m * 0.032f; typeface = Faces.regular; color = st.text }
        val padX = e.m * 0.04f
        val padY = e.m * 0.028f
        val maxBubble = colW(e) * 0.74f
        val texts = ArrayList<String>(4)
        texts.addAll(b.before)
        texts.add(b.text)
        val first = b.index - b.before.size
        val out = ArrayList<ChatBubble>(texts.size)
        var chars = 0
        for ((k, t) in texts.withIndex()) {
            val isCur = k == texts.size - 1
            val l = wrap(t, paint, (maxBubble - padX * 2).toInt(), 6)
            val tl = if (isCur && !b.tr.isNullOrBlank()) wrap(b.tr, trPaint, (maxBubble - padX * 2).toInt(), 3) else null
            var tw = widest(l); var th = l.height.toFloat()
            if (tl != null) { tw = max(tw, widest(tl)); th += e.m * 0.014f + tl.height }
            out += ChatBubble(l, tl, tw + padX * 2, th + padY * 2, mineAt(first + k))
            chars += t.length + (if (isCur) (b.tr?.length ?: 0) else 0)
        }
        val c = Comp(emptyArray(), FloatArray(0), b.seed, emptyArray(), 1024 + chars * 40)
        c.extra = ChatData(out, paint, trPaint)
        return c
    }

    // ---------------------------------------------------------------- backdrop (removed by OLED mode)
    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val e = f.env
        fx.fill(c, st.bg)
        val col = colW(e); val left = (f.w - col) / 2f
        // header bar
        st.headerBar?.let { fx.rect(c, 0f, 0f, f.w, f.h * 0.15f, it, 1f) }
        // message field + send button
        val fy0 = f.h * 0.865f; val fy1 = f.h * 0.93f
        val r = (fy1 - fy0) / 2f
        fx.rrect(c, left + col * 0.04f, fy0, left + col * 0.86f, fy1, r, st.field, 1f)
        fx.dot(c, left + col * 0.93f, (fy0 + fy1) / 2f, r * 0.82f, st.mine, 1f)
        val tp = fx.textPaint
        fx.text(Faces.regular, 0f, st.text, 0.35f)
        tp.textSize = e.m * 0.04f
        c.drawText(if (st === WHATSAPP) "Message" else "iMessage", left + col * 0.09f, (fy0 + fy1) / 2f + e.m * 0.014f, tp)
        // little send arrow
        val ax = left + col * 0.93f; val ay = (fy0 + fy1) / 2f; val s = r * 0.34f
        fx.line(c, ax, ay + s, ax, ay - s, e.m * 0.008f, 0xFFFFFFFF.toInt(), 0.95f)
        fx.line(c, ax - s * 0.8f, ay - s * 0.2f, ax, ay - s, e.m * 0.008f, 0xFFFFFFFF.toInt(), 0.95f)
        fx.line(c, ax + s * 0.8f, ay - s * 0.2f, ax, ay - s, e.m * 0.008f, 0xFFFFFFFF.toInt(), 0.95f)
        tp.textAlign = Paint.Align.LEFT
    }

    // ---------------------------------------------------------------- conversation
    override fun foreground(f: Frame) { draw(f, f.beat, f.comp, f.t, f.dur, if (f.beat.after.isNotEmpty()) TYPING_TIMED else TYPING_OFF) }

    override fun idle(f: Frame) {
        // between lines (intro, instrumental): the chat stays, and the other side is "typing" the next line
        val more = f.lastBeat.after.isNotEmpty() || f.lastComp === Comp.NONE
        draw(f, f.lastBeat, f.lastComp, SETTLED_MS, SETTLED_MS, if (more) TYPING_ALWAYS else TYPING_OFF)
    }

    private val rr = RectF()
    private val srcR = Rect()
    private val dstR = RectF()
    private val avatarPath = Path()
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val radii = FloatArray(8)

    private fun draw(f: Frame, beat: Beat, comp: Comp, t: Float, dur: Float, typingMode: Int) {
        val fx = f.fx; val c = f.c; val e = f.env; val m = e.m
        val col = colW(e); val left = (f.w - col) / 2f
        header(f, left, col)

        val data = comp.extra as? ChatData
        val chatTop = f.h * 0.17f
        val chatBottom = f.h * 0.84f
        val anchor = f.h * 0.725f            // bottom of the sung bubble
        val gap = m * 0.022f
        val margin = col * 0.045f
        val rad = m * 0.045f
        val tailRad = m * 0.012f

        c.save()
        c.clipRect(0f, chatTop, f.w, chatBottom)

        // "Today" label
        fx.text(Faces.medium, 0.02f, st.text, 0.4f)
        fx.textPaint.textSize = m * 0.03f
        fx.textPaint.textAlign = Paint.Align.CENTER
        c.drawText("Today", f.w / 2f, chatTop + m * 0.05f, fx.textPaint)
        fx.textPaint.textAlign = Paint.Align.LEFT

        var curMine = true            // before the first line the "other side" (them) is the one typing
        if (data != null && data.bubbles.isNotEmpty()) {
            val n = data.bubbles.size
            val cur = data.bubbles[n - 1]
            curMine = cur.mine
            val pop = Ease.seg(t, 0f, 300f)
            val slide = Ease.outCubic(Ease.seg(t, 0f, 340f))
            // history starts one bubble lower (where it sat while the previous line was the newest) and scrolls up
            var bottom = anchor - (cur.h + gap) + (cur.h + gap) * (1f - slide)
            for (k in n - 2 downTo 0) {
                val bb = data.bubbles[k]
                val dist = (n - 1) - k
                val base = when (dist) { 1 -> 0.92f; 2 -> 0.62f; else -> 0.38f }
                // the oldest visible bubble leaves as the chat scrolls
                val a = if (dist >= 3) base * (1f - slide) else base
                bubble(f, bb, left, col, bottom, margin, rad, tailRad, 1f, a)
                bottom -= bb.h + gap
            }
            // the sung line pops in
            val s = 0.84f + 0.16f * Ease.outBack(pop)
            bubble(f, cur, left, col, anchor, margin, rad, tailRad, s, Ease.clamp01(pop * 1.6f))
            receipt(f, cur, left, col, anchor, margin, t, dur)
        }

        // typing dots for whoever answers next, in the last part of the line (or all through a gap)
        if (typingMode != TYPING_OFF) {
            val remain = dur - t
            val window = min(1000f, max(0f, dur * 0.42f))
            val show = when {
                typingMode == TYPING_ALWAYS -> 1f
                window < 450f -> 0f                                   // a very short line: no time for dots
                else -> Ease.seg(window - remain, 0f, 200f)
            }
            if (show > 0.01f) typing(f, left, col, anchor + gap * 0.5f, margin, !curMine, show)
        }
        c.restore()
    }

    /** One bubble, bottom edge at [bottom]; the outer bottom corner is squarer, like a message tail. */
    private fun bubble(f: Frame, bb: ChatBubble, left: Float, col: Float, bottom: Float, margin: Float, rad: Float, tailRad: Float, scale: Float, alpha: Float) {
        if (alpha <= 0.01f) return
        val fx = f.fx; val c = f.c
        val top = bottom - bb.h
        val l: Float; val r: Float
        if (bb.mine) { r = left + col - margin; l = r - bb.w } else { l = left + margin; r = l + bb.w }
        val color = if (bb.mine) st.mine else st.theirs
        c.save()
        if (scale != 1f) c.scale(scale, scale, if (bb.mine) r else l, bottom)
        val path = fx.path
        path.reset()
        rr.set(l, top, r, bottom)
        val big = min(rad, bb.h / 2f)
        // corner order for Path.addRoundRect: top-left, top-right, bottom-right, bottom-left (x, y pairs)
        radii[0] = big; radii[1] = big; radii[2] = big; radii[3] = big
        radii[4] = if (bb.mine) tailRad else big; radii[5] = radii[4]
        radii[6] = if (bb.mine) big else tailRad; radii[7] = radii[6]
        path.addRoundRect(rr, radii, Path.Direction.CW)
        fx.fillPath(c, color, alpha)
        // text
        val padX = (bb.w - widestOf(bb)) / 2f
        val padY = f.env.m * 0.028f
        val main = bb.layout
        main.paint.color = Col.withAlpha(st.text, alpha)
        c.save()
        c.translate(l + padX, top + padY)
        main.draw(c)
        c.restore()
        bb.tr?.let { tl ->
            tl.paint.color = Col.withAlpha(st.text, alpha * 0.62f)
            c.save()
            c.translate(l + padX, top + padY + main.height + f.env.m * 0.014f)
            tl.draw(c)
            c.restore()
        }
        c.restore()
    }

    private fun widestOf(bb: ChatBubble): Float {
        var w = 0f
        for (i in 0 until bb.layout.lineCount) w = max(w, bb.layout.getLineWidth(i))
        bb.tr?.let { for (i in 0 until it.lineCount) w = max(w, it.getLineWidth(i)) }
        return ceil(w)
    }

    /** Read receipt under the newest sent bubble. */
    private fun receipt(f: Frame, cur: ChatBubble, left: Float, col: Float, bottom: Float, margin: Float, t: Float, dur: Float) {
        if (!cur.mine) return
        val fx = f.fx; val c = f.c; val m = f.env.m
        val delivered = Ease.seg(t, 260f, 520f)
        if (delivered <= 0f) return
        val read = t > min(dur * 0.45f, 1400f)
        val rx = left + col - margin
        val y = bottom + m * 0.042f
        if (st === WHATSAPP) {
            // two ticks: grey when delivered, blue when read
            val color = if (read) st.tickRead else st.text
            val a = if (read) 1f else 0.5f
            val s = m * 0.016f
            for (k in 0..1) {
                val x = rx - k * s * 1.2f - s
                fx.line(f.c, x - s, y - s * 0.1f, x - s * 0.3f, y + s * 0.7f, m * 0.0055f, color, a * delivered)
                fx.line(f.c, x - s * 0.3f, y + s * 0.7f, x + s, y - s * 0.9f, m * 0.0055f, color, a * delivered)
            }
        } else {
            fx.text(Faces.medium, 0f, st.text, 0.5f * delivered)
            fx.textPaint.textSize = m * 0.029f
            fx.textPaint.textAlign = Paint.Align.RIGHT
            c.drawText(if (read) "Read" else "Delivered", rx, y + m * 0.01f, fx.textPaint)
            fx.textPaint.textAlign = Paint.Align.LEFT
        }
    }

    private fun typing(f: Frame, left: Float, col: Float, top: Float, margin: Float, mine: Boolean, show: Float) {
        val fx = f.fx; val c = f.c; val m = f.env.m
        val w = m * 0.17f; val h = m * 0.08f
        val l = if (mine) left + col - margin - w else left + margin
        val t0 = top + m * 0.012f
        val grow = 0.85f + 0.15f * show
        c.save()
        c.scale(grow, grow, if (mine) l + w else l, t0 + h)
        fx.rrect(c, l, t0, l + w, t0 + h, h / 2f, if (mine) st.mine else st.theirs, show)
        for (i in 0..2) {
            val ph = if (f.calm) 0.5f else max(0f, sin(f.clock * 6.5f - i * 0.9f))
            fx.dot(c, l + w * (0.28f + 0.22f * i), t0 + h / 2f - ph * m * 0.009f, m * 0.0105f, st.text, show * (0.4f + 0.55f * ph))
        }
        c.restore()
    }

    private fun header(f: Frame, left: Float, col: Float) {
        val fx = f.fx; val c = f.c; val m = f.env.m
        val name = if (f.artist.isNotBlank()) f.artist else "Khaas"
        val r = m * 0.05f
        val cx: Float; val cy: Float
        if (st.centeredHeader) { cx = f.w / 2f; cy = f.h * 0.085f } else { cx = left + col * 0.2f; cy = f.h * 0.075f }
        // back chevron
        val bx = left + col * 0.055f; val by = cy
        fx.line(c, bx + m * 0.02f, by - m * 0.03f, bx, by, m * 0.009f, st.mine, 1f)
        fx.line(c, bx, by, bx + m * 0.02f, by + m * 0.03f, m * 0.009f, st.mine, 1f)
        // avatar: the cover, round (or the accent with the first letter)
        val art = f.art
        if (art != null && !art.isRecycled) {
            avatarPath.reset(); avatarPath.addCircle(cx, cy, r, Path.Direction.CW)
            c.save(); c.clipPath(avatarPath)
            cover(c, art, cx - r, cy - r, cx + r, cy + r)
            c.restore()
        } else {
            fx.dot(c, cx, cy, r, f.accent, 1f)
            fx.text(Faces.black, 0f, 0xFFFFFFFF.toInt(), 1f)
            fx.textPaint.textSize = r * 1.05f; fx.textPaint.textAlign = Paint.Align.CENTER
            c.drawText(name.take(1).uppercase(), cx, cy + r * 0.36f, fx.textPaint)
            fx.textPaint.textAlign = Paint.Align.LEFT
        }
        // name (+ song title underneath)
        fx.text(Faces.medium, 0f, st.text, 1f)
        fx.textPaint.textSize = m * 0.036f
        val shown = TextUtils.ellipsize(name, TextPaint(fx.textPaint), col * 0.5f, TextUtils.TruncateAt.END).toString()
        if (st.centeredHeader) {
            fx.textPaint.textAlign = Paint.Align.CENTER
            c.drawText(shown, cx, cy + r + m * 0.045f, fx.textPaint)
            fx.textPaint.textAlign = Paint.Align.LEFT
        } else {
            c.drawText(shown, cx + r + m * 0.03f, cy - m * 0.002f, fx.textPaint)
            fx.text(Faces.regular, 0f, st.text, 0.55f)
            fx.textPaint.textSize = m * 0.027f
            val sub = TextUtils.ellipsize(if (f.title.isNotBlank()) f.title else "online", TextPaint(fx.textPaint), col * 0.5f, TextUtils.TruncateAt.END).toString()
            c.drawText(sub, cx + r + m * 0.03f, cy + m * 0.034f, fx.textPaint)
        }
    }

    /** Centre-cropped colour picture inside the given square. */
    private fun cover(c: android.graphics.Canvas, bmp: Bitmap, l: Float, t: Float, r: Float, b: Float) {
        val bw = bmp.width; val bh = bmp.height
        val side = min(bw, bh)
        srcR.set((bw - side) / 2, (bh - side) / 2, (bw + side) / 2, (bh + side) / 2)
        dstR.set(l, t, r, b)
        c.drawBitmap(bmp, srcR, dstR, bmpPaint)
    }
}

/** The iMessage look: black, blue "you" bubbles, centred contact, Delivered / Read. */
internal class IMessageChatTemplate : ChatTemplate(IMESSAGE)

/** The WhatsApp look: teal-black, green "you" bubbles, left contact bar, grey ticks that turn blue. */
internal class WhatsAppChatTemplate : ChatTemplate(WHATSAPP)
