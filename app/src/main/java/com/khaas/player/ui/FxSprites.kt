package com.khaas.player.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Pictures for the Magenta Doodle and Spider-Verse looks that are drawn ONCE, kept as PNG files in Khaas' own storage
 * (LensCache, replaced on every install / update) and from then on only loaded and blitted: the same idea as the stickman cache.
 * A picture that is not ready yet is baked on a background thread; callers draw the live version until it arrives.
 */
internal object FxBitmaps {
    private val mem = ConcurrentHashMap<String, ImageBitmap>()
    private val pending = ConcurrentHashMap.newKeySet<String>()
    /** Bumped when a picture became available. Read it in a draw block to repaint then. */
    val version = mutableIntStateOf(0)
    @Volatile private var appCtx: Context? = null
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "khaas-fx-bake").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }

    fun init(ctx: Context) { appCtx = ctx.applicationContext }

    fun peek(key: String): ImageBitmap? = mem[key]

    /** [key] may only contain letters, digits and "_" (it becomes part of a file name). */
    fun request(key: String, w: Int, h: Int, density: Float, onReady: (ImageBitmap) -> Unit = {}, bake: DrawScope.() -> Unit) {
        if (mem.containsKey(key) || !pending.add(key)) return
        worker.execute {
            try {
                val ctx = appCtx
                var file: File? = null
                var img: ImageBitmap? = null
                if (ctx != null) {
                    LensCache.ensureInstall(ctx)
                    file = File(LensCache.dir(ctx), "fx_${LensCache.tag(ctx)}_$key.png")
                    if (file.isFile) img = runCatching { BitmapFactory.decodeFile(file.path) }.getOrNull()?.takeIf { it.width == w && it.height == h }?.asImageBitmap()
                }
                if (img == null) {
                    val bmp = ImageBitmap(w, h)
                    CanvasDrawScope().draw(Density(density), LayoutDirection.Ltr, Canvas(bmp), Size(w.toFloat(), h.toFloat()), bake)
                    img = bmp
                    if (file != null) runCatching { FileOutputStream(file).use { o -> bmp.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, o) } }
                }
                mem[key] = img
                onReady(img)
                version.intValue = version.intValue + 1
            } catch (_: Throwable) {
            } finally { pending.remove(key) }
        }
    }
}

/** Every doodle / comic shape as a white picture (fill, outline, or a line of a fixed width); tinted when drawn. */
internal object FxSprites {
    private const val E = 1.3f                                   // the pictures cover -E..E units
    private val ready = arrayOfNulls<ImageBitmap>(9 * 8)
    private val tried = BooleanArray(9 * 8)
    private val widths = floatArrayOf(0f, 0.14f, 0.34f, 0.22f, 0.16f, 0.20f, 0.13f, 0.10f)
    private val tints = ConcurrentHashMap<Int, ColorFilter>()

    /** 0 = filled, 1 = outline (0.14), 2.. = line of one of the widths the themes use, -1 = no picture for that width. */
    fun slotOfWidth(w: Float): Int = when (w) { 0.34f -> 2; 0.22f -> 3; 0.16f -> 4; 0.20f -> 5; 0.13f -> 6; 0.10f -> 7; else -> -1 }

    /** Picture pixels per unit (the big treble clef gets more). */
    fun unitPx(id: Int): Float = if (id == 7) 160f else 96f

    fun tint(c: Color): ColorFilter {
        val k = c.copy(alpha = 1f).toArgb()
        return tints.getOrPut(k) { ColorFilter.tint(Color(k)) }
    }

    fun get(id: Int, slot: Int): ImageBitmap? {
        val i = id * 8 + slot
        ready[i]?.let { return it }
        if (tried[i]) return null
        tried[i] = true
        val px = ((2f * E * unitPx(id)).toInt() / 2) * 2
        FxBitmaps.request("shape_${id}_$slot", px, px, 1f, onReady = { ready[i] = it }) { bake(id, slot) }
        return null
    }

    private fun DrawScope.bake(id: Int, slot: Int) {
        val path = FxPaths.byId(id)
        val s = unitPx(id)
        withTransform({ translate(size.width / 2f, size.height / 2f); scale(s, s, Offset.Zero) }) {
            when (slot) {
                0 -> drawPath(path, Color.White)
                1 -> drawPath(path, Color.White, style = Stroke(0.14f, join = StrokeJoin.Round))
                else -> drawPath(path, Color.White, style = Stroke(widths[slot], cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}
