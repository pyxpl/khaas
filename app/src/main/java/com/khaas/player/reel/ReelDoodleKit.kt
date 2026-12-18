package com.khaas.player.reel

import android.graphics.*
import java.io.File

/** Doodle art is rendered once, saved as WebP in app storage and reused. Returns null while it is being prepared. */
object Baked {
    @Volatile var dir: File? = null
    private val memory = object : android.util.LruCache<String, Bitmap>(32 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val busy = HashSet<String>()
    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor()

    fun trimMemory() { memory.evictAll() }

    fun get(key: String, w: Int, h: Int, art: (Canvas) -> Unit): Bitmap? {
        memory.get(key)?.let { return it }
        synchronized(busy) { if (!busy.add(key)) return null }
        worker.execute {
            runCatching {
                val file = dir?.let { File(it.apply { mkdirs() }, "v1_$key.webp") }
                val bmp = file?.takeIf { it.isFile }?.let { BitmapFactory.decodeFile(it.path) }
                    ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b ->
                        art(Canvas(b))
                        file?.let { f ->
                            val tmp = File(f.path + ".tmp")
                            tmp.outputStream().use { b.compress(Bitmap.CompressFormat.WEBP_LOSSLESS, 100, it) }
                            tmp.renameTo(f)
                        }
                    }
                memory.put(key, bmp)
            }
            synchronized(busy) { busy.remove(key) }
        }
        return null
    }
}

/** A shaky closed or open line through [p] (x, y pairs). */
private val scribblePath = ThreadLocal.withInitial { Path() }

internal fun scribble(c: Canvas, pen: Paint, p: FloatArray, boil: Int, closed: Boolean, fill: Int, ink: Int, width: Float) {
    val n = p.size / 2
    val path = scribblePath.get().apply { rewind() }
    var seed = boil * 977
    fun j() = (Rng.f(517, seed++) - 0.5f) * width * 1.6f
    path.moveTo(p[0] + j(), p[1] + j())
    for (i in 1 until if (closed) n + 1 else n) {
        val a = (i - 1) % n * 2; val b = i % n * 2
        for (k in 1..5) path.lineTo(p[a] + (p[b] - p[a]) * k / 5f + j(), p[a + 1] + (p[b + 1] - p[a + 1]) * k / 5f + j())
    }
    if (closed) { pen.style = Paint.Style.FILL; pen.color = fill; c.drawPath(path, pen) }
    pen.style = Paint.Style.STROKE; pen.color = ink; pen.strokeWidth = width; c.drawPath(path, pen)
}

/** A new rounded pen. */
internal fun newPen() = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
