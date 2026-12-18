package com.khaas.player.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint as AndroidPaint
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/*
 * Everything the glass themes would otherwise calculate while you use the app is baked here, once, and then only moved:
 *  - the aurora lights behind Lens Glass: three soft radial sprites. The app only MOVES them (a GPU texture draw),
 *    it never builds or fills a gradient again;
 *  - the glass capsule thumb of every switch: shadow, milky body, glint and rim in one picture that is stretched like a 9-slice.
 * Baked pieces are kept in Khaas' own storage (LensCache) and are replaced by a fresh set on every install / update.
 */

/** Soft light sprites for the Lens Glass backdrop: the same radial gradients the backdrop used to fill every tick, drawn once. */
internal object AuroraSprites {
    class Set(val blue: Bitmap, val purple: Bitmap, val teal: Bitmap)

    private const val SIZE = 192
    private val memo = arrayOfNulls<Set>(2)

    fun cached(dark: Boolean): Set? = memo[if (dark) 1 else 0]

    /** Call off the main thread. */
    @Synchronized fun get(ctx: Context, dark: Boolean): Set {
        memo[if (dark) 1 else 0]?.let { return it }
        LensCache.ensureInstall(ctx)
        val tag = LensCache.tag(ctx)
        val k = if (dark) 1f else 0.55f
        val dir = LensCache.dir(ctx)
        fun sprite(name: String, color: Int, alpha: Float): Bitmap {
            val f = File(dir, "aurora_${tag}_${if (dark) 1 else 0}_$name.png")
            val cached: Bitmap? = if (f.isFile) runCatching { BitmapFactory.decodeFile(f.path) }.getOrNull() else null
            if (cached != null && cached.width == SIZE) return cached
            val bmp = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
            val c = SIZE / 2f
            val a = ((alpha * 255f).toInt() and 255) shl 24
            val p = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(c, c, c, intArrayOf((color and 0x00FFFFFF) or a, android.graphics.Color.TRANSPARENT), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
            }
            AndroidCanvas(bmp).drawRect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), p)
            runCatching { FileOutputStream(f).use { o -> bmp.compress(Bitmap.CompressFormat.PNG, 100, o) } }
            return bmp
        }
        val set = Set(
            sprite("blue", 0xFF3E7BFF.toInt(), 0.24f * k),
            sprite("purple", 0xFF8A5CFF.toInt(), 0.18f * k),
            sprite("teal", 0xFF19D3C5.toInt(), 0.16f * k)
        )
        memo[if (dark) 1 else 0] = set
        return set
    }
}

/**
 * Pre-drawn glass switch thumb. One picture per (height, clearness) is drawn with the very same [glassThumb] code,
 * then stretched as a 9-slice: only the straight middle grows, so the rim, glint and shadow stay exactly as designed.
 */
internal object ThumbSprites {
    class Sprite(val image: ImageBitmap, val margin: Int, val half: Int)

    @Volatile private var appCtx: Context? = null
    private val ready = ConcurrentHashMap<Int, Sprite>()
    private val pending = ConcurrentHashMap.newKeySet<Int>()
    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "khaas-glass-bake").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }

    fun init(ctx: Context) { appCtx = ctx.applicationContext }

    private fun key(hPx: Int, kq: Int) = hPx * 64 + kq

    fun cached(hPx: Int, kq: Int): Sprite? = ready[key(hPx, kq)]

    /** Starts baking on a background thread (once); the caller keeps using the live drawing until it is ready. */
    fun request(hPx: Int, kq: Int, density: Float) {
        val key = key(hPx, kq)
        if (ready.containsKey(key) || !pending.add(key)) return
        worker.execute { runCatching { bakeNow(hPx, kq, density) }; pending.remove(key) }
    }

    /** Bakes every clearness the switch animation can pass through, so even the first press needs no drawing. */
    fun warm(ctx: Context, density: Float, scale: Float = 1f) {
        init(ctx)
        val hPx = (30f * scale * density).roundToInt()
        for (kq in 11..20) if (!ready.containsKey(key(hPx, kq))) runCatching { bakeNow(hPx, kq, density) }
    }

    @Synchronized private fun bakeNow(hPx: Int, kq: Int, density: Float) {
        val key = key(hPx, kq)
        if (ready.containsKey(key)) return
        val margin = ceil(6f * density).toInt()
        val half = hPx / 2
        val w = hPx * 2; val wTot = w + 2 * margin; val hTot = hPx + 2 * margin
        var bmp: Bitmap? = null
        val ctx = appCtx
        var file: File? = null
        if (ctx != null) {
            LensCache.ensureInstall(ctx)
            file = File(LensCache.dir(ctx), "thumb_${LensCache.tag(ctx)}_${hPx}_$kq.png")
            if (file.isFile) bmp = runCatching { BitmapFactory.decodeFile(file.path) }.getOrNull()?.takeIf { it.width == wTot && it.height == hTot }
        }
        val image: ImageBitmap
        if (bmp != null) image = bmp.asImageBitmap()
        else {
            image = ImageBitmap(wTot, hTot)
            CanvasDrawScope().draw(Density(density), LayoutDirection.Ltr, Canvas(image), Size(wTot.toFloat(), hTot.toFloat())) {
                glassThumb(margin.toFloat(), margin.toFloat(), w.toFloat(), hPx.toFloat(), kq / 20f)
            }
            if (file != null) runCatching { FileOutputStream(file).use { o -> image.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, o) } }
        }
        ready[key] = Sprite(image, margin, half)
    }

    /** Draws the thumb from its pre-baked picture. Returns false (and queues the bake) when it is not ready yet. */
    fun draw(scope: DrawScope, x: Float, y: Float, w: Float, h: Float, k: Float): Boolean {
        val hPx = h.roundToInt()
        val kq = (k * 20f).roundToInt().coerceIn(1, 20)
        val sp = cached(hPx, kq)
        if (sp == null) { request(hPx, kq, scope.density); return false }
        val half = sp.half; val m = sp.margin
        val midW = (w - 2 * half).roundToInt()
        if (midW <= 0) return false
        val capL = m + half
        val img = sp.image
        val ox = x - m; val oy = y - m
        val ix = floor(ox).toInt(); val iy = floor(oy).toInt()
        val th = img.height
        scope.translate(ox - ix, oy - iy) {
            drawImage(img, IntOffset(0, 0), IntSize(capL, th), IntOffset(ix, iy), IntSize(capL, th), filterQuality = FilterQuality.Low)
            drawImage(img, IntOffset(capL + (hPx - half), 0), IntSize(2, th), IntOffset(ix + capL, iy), IntSize(midW, th), filterQuality = FilterQuality.Low)
            drawImage(img, IntOffset(img.width - capL, 0), IntSize(capL, th), IntOffset(ix + capL + midW, iy), IntSize(capL, th), filterQuality = FilterQuality.Low)
        }
        return true
    }
}

/** Same picture as [glassThumb], from the baked sprite when it exists. */
internal fun DrawScope.glassThumbBaked(x: Float, y: Float, w: Float, h: Float, k: Float) {
    if (!ThumbSprites.draw(this, x, y, w, h, k)) glassThumb(x, y, w, h, k)
}
