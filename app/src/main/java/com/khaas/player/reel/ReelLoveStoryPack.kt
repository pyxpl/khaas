package com.khaas.player.reel

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.util.LruCache
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Lovers pack. ONE template, built from the cut-out couple pictures in assets/lovers (lovers1..7 are couples, lovers8 the man,
 * lovers9 the woman, flower_<name>_1/2 the blooming flowers).
 *
 * Layers, back to front:
 *   1. the lyric, a MOVIE-CREDITS ROLL: the sung line sits high with a word-by-word colour sweep (real ELRC word timing, else spread
 *      over the line); the lines that are coming rise from BEHIND the couple,
 *   2. the cut-out couple, IN FRONT of the lyric, so the lyric visibly passes behind them (the 3D depth),
 *   3. hearts and blooming flowers.
 *
 * The cut-outs are still pictures that get their motion in code (breathing, sway, bob, slow push-in, a soft shadow). They are never video.
 * Every second line a new cut-out couple SLIDES IN OVER the old one. All decoding happens once, on a background thread.
 */
internal object LovePics {
    const val COUPLES = 7          // lovers1..lovers7
    const val MAN = 8              // lovers8
    const val WOMAN = 9            // lovers9
    private val FLOWERS = arrayOf("rose", "lotus", "hibiscus")
    @Volatile private var assets: AssetManager? = null
    @Volatile private var flowersStarted = false
    private val cutouts = object : LruCache<Int, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: Int, value: Bitmap): Int = value.byteCount
    }
    private val loading = ConcurrentHashMap.newKeySet<String>()
    private val flowerBmp = arrayOfNulls<Bitmap>(FLOWERS.size * 2)
    private val pool = Executors.newSingleThreadExecutor { r ->
        Thread(r, "khaas-love-pics").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
    }

    fun trimMemory(level: Int) {
        if (level < android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) return
        cutouts.evictAll()
        synchronized(flowerBmp) { flowerBmp.fill(null) }
        flowersStarted = false
    }

    fun attach(a: AssetManager) {
        if (assets != null) return
        assets = a
        cutout(MAN); cutout(WOMAN)      // the two Thinking edits use these straight away
    }

    /** Cut-out [n] (1..9), or null while it is being decoded. */
    fun cutout(n: Int): Bitmap? {
        cutouts.get(n)?.let { return it }
        val a = assets ?: return null
        if (!loading.add("c$n")) return null
        pool.execute {
            try {
                val o = BitmapFactory.Options(); o.inPreferredConfig = Bitmap.Config.ARGB_8888
                val b = a.open("lovers/lovers$n.webp").use { BitmapFactory.decodeStream(it, null, o) }
                if (b != null) cutouts.put(n, b)
            } catch (_: Throwable) {
            } finally { loading.remove("c$n") }
        }
        return null
    }

    /** Warm the pictures of group [g] and the next one. */
    fun prefetch(g: Int) {
        cutout(coupleNo(g)); cutout(coupleNo(g + 1)); cutout(MAN); cutout(WOMAN)
    }

    fun coupleNo(g: Int): Int = Math.floorMod(g, COUPLES) + 1

    /** [type] 0 rose, 1 lotus, 2 hibiscus; [frame] 0 bud, 1 bloom. Null until decoded. */
    fun flower(type: Int, frame: Int): Bitmap? {
        if (!flowersStarted) startFlowers()
        return flowerBmp[(type % FLOWERS.size) * 2 + frame]
    }

    @Synchronized private fun startFlowers() {
        if (flowersStarted) return
        val a = assets ?: return
        flowersStarted = true
        pool.execute {
            for (t in FLOWERS.indices) for (fr in 0..1) {
                runCatching {
                    val o = BitmapFactory.Options(); o.inPreferredConfig = Bitmap.Config.ARGB_8888
                    flowerBmp[t * 2 + fr] = a.open("lovers/flower_${FLOWERS[t]}_${fr + 1}.webp").use { BitmapFactory.decodeStream(it, null, o) }
                }
            }
        }
    }
}

/** Shared by the Lovers edit and the two Thinking edits: a cut-out figure with a living motion, and a round head portrait. */
internal object FigureArt {
    private val dst = RectF()
    private val srcR = Rect()
    private val shadowP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clipP = Path()
    private val ringP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val fillP = Paint(Paint.ANTI_ALIAS_FLAG)

    /** Size of a cut-out when it must fit [h] tall and [maxW] wide. Returns width. */
    fun fitW(bmp: Bitmap, h: Float, maxW: Float): Float {
        val aspect = bmp.width.toFloat() / bmp.height
        return minOf(h * aspect, maxW)
    }

    /**
     * A cut-out standing on [bottom], centred on [cx], at most [h] tall and [maxW] wide. It breathes, sways a degree or so, bobs and drifts
     * a little, and pushes in slowly with [push] (0..1). [phase] keeps two figures out of step. [still] = reduced-motion mode.
     */
    fun draw(
        c: Canvas, bmp: Bitmap, p: Paint, cx: Float, bottom: Float, h: Float, maxW: Float,
        clock: Float, push: Float, phase: Float, still: Boolean, alpha: Float = 1f,
        life: Float = 1f, lean: Float = 0f, hop: Float = 0f
    ) {
        if (alpha <= 0.003f || bmp.isRecycled) return
        val aspect = bmp.width.toFloat() / bmp.height
        val fh = minOf(h, maxW / aspect)
        val fw = fh * aspect
        val sway = if (still) 0f else sin(clock * 0.9f + phase) * 1.0f * life + lean
        val breathe = if (still) 1f else 1f + 0.012f * life * sin(clock * 1.7f + phase)
        val bob = (if (still) 0f else sin(clock * 1.3f + phase) * fh * 0.004f * life) - hop * fh
        val drift = if (still) 0f else sin(clock * 0.5f + phase) * fw * 0.02f * life
        val zoom = (1f + 0.05f * push) * breathe
        // soft contact shadow on the ground
        shadowP.color = 0xFF000000.toInt()
        shadowP.alpha = (0.28f * alpha.coerceIn(0f, 1f) * 255f).toInt()
        c.drawOval(cx + drift - fw * 0.42f, bottom - fh * 0.012f, cx + drift + fw * 0.42f, bottom + fh * 0.016f, shadowP)
        dst.set(-fw / 2f, -fh, fw / 2f, 0f)
        p.alpha = (alpha.coerceIn(0f, 1f) * 255f).toInt()
        c.save()
        c.translate(cx + drift, bottom + bob)
        c.rotate(sway)
        c.scale(zoom * (1f + hop * 0.9f), zoom * (1f - hop * 0.5f))
        c.drawBitmap(bmp, null, dst, p)
        c.restore()
    }

    /** A round portrait of the head of a cut-out (the top square of the picture), with a ring and a soft backdrop. */
    fun head(c: Canvas, bmp: Bitmap, p: Paint, x: Float, y: Float, rr: Float, back: Int, ring: Int, ringW: Float) {
        if (bmp.isRecycled) return
        fillP.color = back
        c.drawCircle(x, y, rr, fillP)
        c.save()
        clipP.reset(); clipP.addCircle(x, y, rr, Path.Direction.CW)
        c.clipPath(clipP)
        val side = minOf(bmp.width, (bmp.height * 0.30f).toInt()).coerceAtLeast(1)
        srcR.set((bmp.width - side) / 2, 0, (bmp.width + side) / 2, side)
        dst.set(x - rr, y - rr, x + rr, y + rr)
        p.alpha = 255
        c.drawBitmap(bmp, srcR, dst, p)
        c.restore()
        ringP.color = ring
        ringP.strokeWidth = ringW
        c.drawCircle(x, y, rr, ringP)
    }
}

/** The one Lovers edit: cut-out couples in front of a credits-roll lyric, with hearts and flowers that bloom. */
class LoversTemplate : ReelTemplate(
    "LOVERS", "Lovers", "A cut-out couple in front of the lyric, new pictures slide in over the old, flowers bloom",
    0xFFFF7A9C.toInt(), 0xFF150B14.toInt()
) {
    override val bgColor: Int get() = swatchB
    override val badge = "LOVE"
    private val hot = 0xFFFF8FB1.toInt()

    private val fp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val hpaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hp = Path()
    private val dst = RectF()
    private val card = RectF()
    private val scrimP = Paint()
    private var scrimSh: Shader? = null
    private var scrimKey = -1f

    // ------------------------------------------------------------------ geometry (pure functions: compose runs on another thread)
    private fun regL(e: Env): Float = if (e.landscape) e.w * 0.53f else e.w * 0.07f
    private fun regR(e: Env): Float = if (e.landscape) e.w * 0.95f else e.w * 0.93f
    private fun regT(e: Env): Float = if (e.landscape) e.h * 0.10f else e.h * 0.10f
    private fun regH(e: Env): Float = if (e.landscape) e.h * 0.80f else e.h * 0.66f

    private val rowA = floatArrayOf(0f, 0.095f, 0.215f, 0.675f, 0.805f)
    private val rowB = floatArrayOf(0.085f, 0.205f, 0.575f, 0.795f, 0.92f)

    private fun rowTop(e: Env, r: Int): Float = regT(e) + regH(e) * rowA[r]
    private fun rowBottom(e: Env, r: Int): Float = regT(e) + regH(e) * rowB[r]
    private fun rowBox(e: Env, r: Int): RectF = RectF(regL(e), rowTop(e, r), regR(e), rowBottom(e, r))
    private fun trBox(e: Env): RectF = RectF(regL(e), regT(e) + regH(e) * 0.585f, regR(e), regT(e) + regH(e) * 0.655f)

    /** Vertical centre of credits row [r]; rows past the last one continue at the same spacing. */
    private fun rowCy(e: Env, r: Int): Float {
        if (r in 0..4) return (rowTop(e, r) + rowBottom(e, r)) / 2f
        val c4 = rowCy(e, 4); val c3 = rowCy(e, 3)
        return c4 + (r - 4) * (c4 - c3)
    }

    private fun coupleH(e: Env): Float = if (e.landscape) e.h * 0.86f else e.h * 0.55f
    private fun coupleMaxW(e: Env): Float = if (e.landscape) e.w * 0.46f else e.w * 0.94f
    private fun coupleCx(e: Env): Float = if (e.landscape) e.w * 0.28f else e.w * 0.5f
    private fun coupleBottom(e: Env): Float = e.h * 0.975f

    // ------------------------------------------------------------------ composition
    override fun compose(b: Beat, e: Env): Comp {
        LovePics.prefetch(b.index / 2)
        val toks = TU.toks(b, false)
        val p = ReelLayout.paint(Faces.black, if (b.complex) 0f else -0.02f)
        val maxCur = e.m * (if (e.landscape) 0.095f else 0.115f)
        val cur = ReelLayout.fit(p, toks, rowBox(e, 2), maxCur, Al.C, 0.5f, 1.08f, true, false)
        val sp = ReelLayout.paint(Faces.medium, 0.02f)
        val bf = b.before; val af = b.after
        val prev1 = TU.small(sp, bf.lastOrNull(), rowBox(e, 1), e.m * 0.040f, Al.C)
        val prev2 = TU.small(sp, if (bf.size >= 2) bf[bf.size - 2] else null, rowBox(e, 0), e.m * 0.034f, Al.C)
        val next1 = TU.small(sp, af.getOrNull(0), rowBox(e, 3), e.m * 0.040f, Al.C)
        val next2 = TU.small(sp, af.getOrNull(1), rowBox(e, 4), e.m * 0.034f, Al.C)
        val tr = TU.small(ReelLayout.paint(Faces.medium, 0f), b.tr, trBox(e), e.m * 0.030f, Al.C)
        return Comp(arrayOf(cur, prev1, prev2, next1, next2, tr), KX.starts(toks), b.seed)
    }

    // ------------------------------------------------------------------ frame
    override fun background(f: Frame) {
        f.fx.noShadow()
        f.fx.vGradient(f.c, f.w, f.h, 0xFF2A1828.toInt(), 0xFF0E0A12.toInt())
        // one soft, still pink light behind the couple (nothing in the background moves)
        f.fx.glow(f.c, f.w * (if (f.env.landscape) 0.28f else 0.5f), f.h * 0.66f, f.w * 0.62f, hot, 0.10f, add = true)
    }

    override fun idle(f: Frame) {
        val g = f.lastBeat.index / 2
        couple(f, g, 1f, 1f, 0f, 1e6f)
        finish(f)
    }

    override fun foreground(f: Frame) {
        val idx = f.beat.index
        val g = idx / 2
        val u = Ease.clamp01(f.t / max(1f, f.dur))
        // a new group (every second line) slides in over the old one
        val tIn = if (idx % 2 == 0 && idx > 0) Ease.seg(f.t, 0f, 650f) else 1f
        val first = if (idx == 0) Ease.seg(f.t, 0f, 420f) else 1f
        credits(f)
        // the couple of the old group stays put while the new one comes in
        val age = if (idx % 2 == 0) f.t else 1e6f
        if (tIn < 1f) couple(f, g - 1, u, 1f - Ease.outCubic(tIn), 0f, 1e6f)
        couple(f, g, u, first, if (tIn < 1f) (if (g % 2 == 0) 1f else -1f) * (1f - Ease.outCubic(tIn)) else 0f, age)
        if (Math.floorMod(g, 2) == 1) meetBurst(f)
        hearts(f)
        flowers(f)
        finish(f)
    }

    private fun finish(f: Frame) {
        f.fx.vignette(f.c, f.w, f.h, 0.38f)
    }

    // ------------------------------------------------------------------ the cut-out couple (in front of the lyric)
    /**
     * Even groups: the couple picture, now with a heartbeat, a lean and little hops. Odd groups: the man and the woman walk in from both
     * sides and meet in the middle (a burst of hearts when they do), then lean toward each other. [age] = ms since the group began.
     */
    private fun couple(f: Frame, g: Int, u: Float, alpha: Float, slideSide: Float, age: Float) {
        val e = f.env
        val calm = f.calm
        val ck = if (calm) 2f else f.clock
        val bot = coupleBottom(e); val h = coupleH(e)
        val beat = if (calm) 0f else maxOf(0f, sin(ck * 2.1f))
        val man = LovePics.cutout(LovePics.MAN)
        val wom = LovePics.cutout(LovePics.WOMAN)
        if (Math.floorMod(g, 2) == 0 || man == null || wom == null) {
            val bmp = LovePics.cutout(LovePics.coupleNo(g)) ?: return
            FigureArt.draw(
                f.c, bmp, fp, coupleCx(e) + slideSide * f.w * 1.05f, bot, h, coupleMaxW(e), ck, u, g * 1.9f, calm, alpha,
                life = 3.2f, lean = if (calm) 0f else 2.2f * sin(ck * 0.7f + g), hop = 0.012f * beat
            )
            return
        }
        val k = Ease.outCubic(Ease.clamp01(age / 1300f))
        val spread = if (e.landscape) e.w * 0.085f else e.w * 0.17f
        val startOff = if (e.landscape) e.w * 0.30f else e.w * 0.62f
        val walking = k < 0.98f
        val hop = if (walking && !calm) kotlin.math.abs(sin(age * 0.011f)) * 0.025f else 0.010f * beat
        val lean = 2.6f * k
        val cx = coupleCx(e)
        FigureArt.draw(f.c, man, fp, cx - spread - (1f - k) * startOff, bot, h * 0.97f, spread * 2.4f, ck, u, 0.4f, calm, alpha, life = 3f, lean = lean, hop = hop)
        FigureArt.draw(f.c, wom, fp, cx + spread + (1f - k) * startOff, bot, h * 0.93f, spread * 2.4f, ck, u, 1.6f, calm, alpha, life = 3f, lean = -lean, hop = hop * 0.9f)
    }

    /** Hearts that rise from between the two when they meet (odd groups only). */
    private fun meetBurst(f: Frame) {
        if (f.beat.index % 2 != 0) return
        val e = f.env
        val t = f.t - 1150f
        if (t <= 0f || t > 1700f) return
        val u = t / 1700f
        val n = if (f.lite) 5 else 9
        for (i in 0 until n) {
            val ang = -PI.toFloat() / 2f + (i - (n - 1) / 2f) * 0.34f
            val dist = e.m * (0.08f + 0.40f * u) * (0.7f + 0.5f * Rng.f(f.beat.seed, i + 40))
            val x = coupleCx(e) + cos(ang) * dist
            val y = coupleBottom(e) - coupleH(e) * 0.70f + sin(ang) * dist
            val r = e.m * (0.018f + 0.012f * Rng.f(f.beat.seed, i + 60))
            hp.reset()
            hp.moveTo(0f, r * 0.35f)
            hp.cubicTo(-r * 1.3f, -r * 0.5f, -r * 0.5f, -r * 1.2f, 0f, -r * 0.4f)
            hp.cubicTo(r * 0.5f, -r * 1.2f, r * 1.3f, -r * 0.5f, 0f, r * 0.35f)
            hp.close()
            hpaint.color = hot
            hpaint.alpha = ((1f - u) * 0.95f * 255f).toInt().coerceIn(0, 255)
            f.c.save(); f.c.translate(x, y); f.c.rotate((i % 2) * 26f - 13f); f.c.drawPath(hp, hpaint); f.c.restore()
        }
    }

    private fun hearts(f: Frame) {
        val n = if (f.lite) 3 else 6
        val e = f.env
        card.set(e.w * 0.1f, e.h * 0.45f, e.w * 0.9f, e.h * 0.97f)
        for (i in 0 until n) {
            val u = Ease.seg(f.t, 260f + i * 140f, 2100f + i * 140f)
            if (u <= 0f || u >= 1f) continue
            val x = card.left + card.width() * (0.2f + 0.6f * Rng.f(f.beat.seed, i)) + sin(u * 5f + i) * e.m * 0.02f
            val y = card.bottom - card.height() * (0.05f + 0.55f * u)
            val r = e.m * (0.016f + 0.014f * Rng.f(f.beat.seed, i + 20))
            val a = sin(u * PI.toFloat()) * 0.85f
            hp.reset()
            hp.moveTo(0f, r * 0.35f)
            hp.cubicTo(-r * 1.3f, -r * 0.5f, -r * 0.5f, -r * 1.2f, 0f, -r * 0.4f)
            hp.cubicTo(r * 0.5f, -r * 1.2f, r * 1.3f, -r * 0.5f, 0f, r * 0.35f)
            hp.close()
            hpaint.color = hot
            hpaint.alpha = (a.coerceIn(0f, 1f) * 255f).toInt()
            f.c.save(); f.c.translate(x, y); f.c.rotate((i % 2) * 24f - 12f); f.c.drawPath(hp, hpaint); f.c.restore()
        }
    }

    // ------------------------------------------------------------------ blooming flowers (bud frame -> bloom frame)
    private fun flowers(f: Frame) {
        val e = f.env
        card.set(0f, 0f, e.w, e.h)
        val cw = card.width()
        val big = if (e.landscape) 0.16f else 0.30f
        val small = if (e.landscape) 0.13f else 0.24f
        val i = f.beat.index
        bloom(f, Math.floorMod(i, 3), card.left + cw * 0.13f, card.bottom - card.height() * 0.01f, cw * big, 0f, 1f)
        bloom(f, Math.floorMod(i + 1 + f.beat.variant, 3), card.right - cw * 0.11f, card.bottom - card.height() * 0.01f, cw * small, 260f, -1f)
    }

    private fun bloom(f: Frame, type: Int, x: Float, y: Float, size: Float, delay: Float, side: Float) {
        val u = f.t - delay
        if (u <= 0f) return
        val bud = LovePics.flower(type, 0) ?: return
        val open = LovePics.flower(type, 1) ?: return
        val c = f.c
        val ao = 1f - Ease.inCubic(f.out)
        val grow = Ease.outBack(Ease.seg(u, 0f, 380f))
        val op = Ease.seg(u, 380f, 820f)
        val sc = (0.30f + 0.45f * grow) + 0.30f * Ease.outBack(op)
        val h = size * sc
        val rot = side * (3f * sin(f.clock * 1.6f + type) - (1f - grow.coerceIn(0f, 1f)) * 8f)
        c.save()
        c.translate(x, y)
        c.rotate(rot)
        dst.set(-h / 2f, -h * 0.98f, h / 2f, h * 0.02f)
        val budA = (1f - op) * Ease.seg(u, 0f, 160f) * ao
        if (budA > 0.003f) { fp.alpha = (budA * 255f).toInt(); c.drawBitmap(bud, null, dst, fp) }
        val openA = op * ao
        if (openA > 0.003f) { fp.alpha = (openA * 255f).toInt(); c.drawBitmap(open, null, dst, fp) }
        c.restore()
        // a ring of light and petals leaves the flower the moment it opens
        val burst = Ease.seg(u, 380f, 1100f)
        if (burst > 0.01f && burst < 0.99f) {
            val col = when (type) { 0 -> 0xFFFF9AAE.toInt(); 1 -> 0xFFFFD6E6.toInt(); else -> 0xFFFFC08A.toInt() }
            val centerY = y - h * 0.62f
            for (j in 0 until 7) {
                val ang = j * (2f * PI.toFloat() / 7f) + type
                val r = size * 0.55f * Ease.outCubic(burst)
                f.fx.glow(c, x + cos(ang) * r, centerY + sin(ang) * r * 0.8f, size * 0.07f, col, (1f - burst) * 0.8f * ao, add = true)
            }
        }
    }

    // ------------------------------------------------------------------ the credits roll
    private val rowAlpha = floatArrayOf(0.20f, 0.42f, 1f, 0.46f, 0.22f)

    private fun credits(f: Frame) {
        val c = f.c; val fx = f.fx; val e = f.env; val comp = f.comp
        val k = Ease.outCubic(f.seg(0f, 560f))
        val ao = 1f - Ease.inCubic(f.out)
        fx.noShadow()

        // the quiet rows: block index -> row index
        val rowOf = intArrayOf(-1, 1, 0, 3, 4)
        for (bi in 1..4) {
            val bl = comp.b(bi)
            if (bl.isEmpty) continue
            val r = rowOf[bi]
            val from = if (r + 1 <= 4) rowAlpha[r + 1] else 0f
            val a = Ease.lerp(from, rowAlpha[r], k)
            if (a <= 0.01f) continue
            val dy = (1f - k) * (rowCy(e, r + 1) - rowCy(e, r))
            val sc = if (r == 1) Ease.lerp(1.85f, 1f, k) else 1f
            c.save()
            c.translate(0f, dy)
            if (sc != 1f) c.scale(sc, sc, bl.cx, bl.cy)
            fx.text(Faces.medium, 0.02f, KX.WHITE, a)
            fx.block(c, bl)
            c.restore()
        }

        // the sung line: word-by-word colour sweep
        val cur = comp.b(0)
        val n = cur.words.size
        val sp = if (f.beat.complex) 0f else -0.02f
        c.save()
        c.translate(0f, (1f - k) * (rowCy(e, 3) - rowCy(e, 2)))
        val cs = Ease.lerp(0.55f, 1f, k)
        c.scale(cs, cs, cur.cx, cur.cy)
        for (i in 0 until n) {
            val w = cur.words[i]
            val age = KX.age(f, i)
            val slot = max(140f, KX.slot(f, i, n))
            val prog = if (age <= 0f) 0f else Ease.clamp01(age / slot)
            val lift = if (age in 0f..300f) -w.size * 0.07f * Ease.hit(age, 300f) else 0f
            c.save()
            c.translate(0f, lift)
            fx.noShadow()
            fx.text(Faces.black, sp, KX.WHITE, 0.34f * ao)
            fx.word(c, w)
            if (prog > 0f) {
                val pad = w.size * 0.06f
                c.save()
                c.clipRect(w.x - pad, w.top - pad, w.x + w.w * prog + (if (prog >= 1f) pad else 0f), w.bottom + pad)
                fx.text(Faces.black, sp, hot, ao)
                fx.word(c, w)
                c.restore()
                if (prog < 1f) fx.glow(c, w.x + w.w * prog, (w.top + w.bottom) * 0.5f, w.size * 1.0f, hot, 0.22f * ao, add = true)
            }
            c.restore()
        }
        c.restore()

        fx.noShadow()
        val tr = comp.b(5)
        if (!tr.isEmpty) {
            fx.text(Faces.medium, 0f, KX.WHITE, 0.78f * ao * Ease.seg(f.t, 200f, 560f))
            fx.block(c, tr)
        }
        if (!e.landscape && f.titleUp.isNotEmpty()) {
            TU.label(f, f.titleUp, f.w * 0.5f, f.h * 0.982f, e.m * 0.022f, KX.WHITE, 0.32f, Faces.medium, 0.3f, Paint.Align.CENTER)
        }
    }
}
