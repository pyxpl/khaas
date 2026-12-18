package com.khaas.player.ui

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkContinuation
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Offline, precompiled stickman drawing-command cache.
 * The procedural engine remains the source of truth and fallback. Episodes are compiled separately so WorkManager can
 * resume between episodes without one very long worker. Playback decodes only the current episode into a small LRU.
 */
object AnimationCache {
    const val MASTER_FPS = 90
    /** Prepared clips are used whenever a matching file exists (hat + character style are baked in); the live engine is the fallback. */
    const val USE_FOR_PLAYBACK = true
    const val WORK_NAME = "khaas-animation-cache-v1"
    private const val VERSION = 2          // 2 = clips also store every head position (for hats / headphones)
    private const val MAGIC = 0x4B484153 // KHAS
    private val _revision = MutableStateFlow(0L)
    val revision = _revision.asStateFlow()
    private val memory = object : android.util.LruCache<String, CachedEpisode>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: CachedEpisode): Int = value.byteCount
    }

    fun notifyPrepared() { _revision.value = _revision.value + 1L }

    /** Create a resumable 56-step WorkManager chain; each episode is a separate bounded task. */
    /** Episodes of one variant (all genres). */
    val episodesPerVariant: Int get() = StickKind.values().sumOf { stickEpisodeCount(it) }

    /** Character styles worth preparing, the chosen one first, so switching Stickmen <-> Beans is instant too. */
    fun wantedVariants(style: Int): List<Int> = listOf(style, if (style == STYLE_BEAN) STYLE_STICK else STYLE_BEAN)

    fun variantReady(context: Context, treeUri: String?, style: Int): Boolean = runCatching {
        val names: Set<String> = if (treeUri.isNullOrBlank()) privateDir(context).list()?.toSet().orEmpty()
        else treeVersionDir(context, treeUri, create = false)?.listFiles()?.mapNotNull { it.name }?.toSet().orEmpty()
        StickKind.values().all { k -> (0 until stickEpisodeCount(k)).all { fileName(k, it, style) in names } }
    }.getOrDefault(false)

    /** Background top-up: prepares only what is missing (for example the other character style). Cheap when everything exists. */
    fun ensureVariants(context: Context, treeUri: String?, style: Int) {
        val missing = wantedVariants(style).filter { !variantReady(context, treeUri, it) }
        if (missing.isEmpty()) return
        // A missing chosen style replaces a chain that may be waiting for the phone to be idle.
        val policy = if (style in missing) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
        enqueue(context, treeUri, missing, policy, style)
    }

    /**
     * One resumable WorkManager chain: the character styles run one after another (the chosen one first), and inside a style
     * every episode is its own bounded task. Hats and headphones need no extra files: every head position is stored in the clip.
     */
    fun enqueue(
        context: Context, treeUri: String?,
        variants: List<Int> = listOf(STYLE_STICK, STYLE_BEAN),
        policy: ExistingWorkPolicy = ExistingWorkPolicy.REPLACE,
        /** When set, every other style waits until the phone is idle and cool. Null (a manual "prepare") runs everything now. */
        selected: Int? = null
    ) {
        if (variants.isEmpty()) return
        val manager = WorkManager.getInstance(context.applicationContext)
        val total = variants.size * episodesPerVariant
        var index = 0
        var chain: WorkContinuation? = null
        for (style in variants) {
            val stage = ArrayList<OneTimeWorkRequest>(episodesPerVariant)
            for (kind in StickKind.values()) {
                for (episode in 0 until stickEpisodeCount(kind)) {
                    val deferred = selected != null && style != selected
                    stage += OneTimeWorkRequestBuilder<AnimationCacheWorker>()
                        .setConstraints(Constraints.Builder().setRequiresStorageNotLow(true).setRequiresBatteryNotLow(true)
                            .setRequiresDeviceIdle(deferred).build())
                        .setInputData(workDataOf(
                            AnimationCacheWorker.KEY_TREE_URI to treeUri.orEmpty(),
                            AnimationCacheWorker.KEY_KIND to kind.ordinal,
                            AnimationCacheWorker.KEY_EPISODE to episode,
                            AnimationCacheWorker.KEY_INDEX to index,
                            AnimationCacheWorker.KEY_TOTAL to total,
                            AnimationCacheWorker.KEY_STYLE to style,
                            AnimationCacheWorker.KEY_DEFERRED to deferred
                        ))
                        .addTag(WORK_NAME)
                        .build()
                    index++
                }
            }
            chain = chain?.then(stage) ?: manager.beginUniqueWork(WORK_NAME, policy, stage)
        }
        chain?.enqueue()
    }

    /**
     * Draws one whole episode into [rawOut] (gzip, the same .kaf format playback reads). Needs no Android context and shares nothing
     * with other calls (every call has its own painter), so many episodes can be drawn on many threads at the same moment.
     * [onFrames] is told how many frames were just finished (every 30), [check] may throw to stop early.
     */
    internal fun writeEpisode(
        kind: StickKind, episode: Int, style: Int, rawOut: java.io.OutputStream,
        onFrames: (Int) -> Unit = {}, check: () -> Unit = {}
    ) {
        val duration = stickEpisodeLen(kind, episode)
        val frames = (duration * MASTER_FPS).toInt().coerceAtLeast(1)
        val recorder = RecordingPen()
        val painter = Painter(recorder).also { it.withPeekers = false; it.accessory = 0; it.style = style; it.recordHeads = true }
        DataOutputStream(GZIPOutputStream(BufferedOutputStream(rawOut, 64 * 1024), 64 * 1024)).use { out ->
            out.writeInt(MAGIC)
            out.writeInt(VERSION)
            out.writeInt(MASTER_FPS)
            out.writeInt(kind.ordinal)
            out.writeInt(episode)
            out.writeInt(frames)
            out.writeLong((duration * 1000f).toLong())
            var pending = 0
            for (frame in 0 until frames) {
                recorder.clearFrame()
                painter.renderEpisode(kind, episode, frame.toFloat() / MASTER_FPS)
                recorder.writeFrame(out)
                if (++pending == 30) { check(); onFrames(pending); pending = 0 }
            }
            if (pending > 0) onFrames(pending)
        }
    }

    fun trimMemory(level: Int) {
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) memory.evictAll()
        else if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND || level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            memory.trimToSize(memory.size() / 2)
        }
    }

    suspend fun loadEpisode(context: Context, treeUri: String?, kind: StickKind, episode: Int, style: Int = 0): CachedEpisode? = withContext(Dispatchers.IO) {
        val key = "${treeUri.orEmpty()}|${kind.name}|$episode|$style"
        memory.get(key)?.let { return@withContext it }
        val input = openEpisodeInput(context, treeUri, kind, episode, style) ?: return@withContext null
        // The cache may sit in a user-picked folder: never inflate more than a real episode can be.
        val raw = runCatching { GZIPInputStream(input.buffered()).use { readAtMost(it, MAX_EPISODE_BYTES) } }.getOrNull() ?: return@withContext null
        val parsed = runCatching {
            val b = ByteBuffer.wrap(raw).order(ByteOrder.BIG_ENDIAN)
            require(b.int == MAGIC)
            require(b.int == VERSION)
            val fps = b.int
            require(fps == MASTER_FPS)
            val kindOrdinal = b.int
            val ep = b.int
            val count = b.int
            val durationMs = b.long
            require(kindOrdinal == kind.ordinal && ep == episode && count > 0 && count < 200_000)
            val offsets = IntArray(count)
            val ends = IntArray(count)
            repeat(count) { i ->
                require(b.remaining() >= 4)
                val length = b.int
                require(length >= 0 && length <= b.remaining() && length % 26 == 0)
                offsets[i] = b.position()
                require(validRecords(raw, offsets[i], length))
                b.position(b.position() + length)
                ends[i] = b.position()
            }
            require(!b.hasRemaining())
            CachedEpisode(raw, offsets, ends, durationMs, fps)
        }.getOrNull() ?: return@withContext null
        memory.put(key, parsed)
        parsed
    }

    private fun openEpisodeInput(context: Context, treeUri: String?, kind: StickKind, episode: Int, style: Int): InputStream? = runCatching {
        val name = fileName(kind, episode, style)
        if (treeUri.isNullOrBlank()) {
            val file = File(privateDir(context), name)
            if (file.isFile) file.inputStream() else null
        } else {
            val version = treeVersionDir(context, treeUri, create = false) ?: return@runCatching null
            val file = version.findFile(name) ?: return@runCatching null
            context.contentResolver.openInputStream(file.uri)
        }
    }.getOrNull()

    internal fun privateDir(context: Context): File = File(context.filesDir, "khaas/AnimationEngine/v1").apply { mkdirs() }

    internal fun treeVersionDir(context: Context, treeUri: String, create: Boolean = true): DocumentFile? = runCatching {
        val root = DocumentFile.fromTreeUri(context, Uri.parse(treeUri)) ?: return@runCatching null
        fun child(parent: DocumentFile, name: String): DocumentFile? =
            parent.findFile(name) ?: if (create) parent.createDirectory(name) else null
        val khaas = child(root, "Khaas") ?: return@runCatching null
        val engine = child(khaas, "AnimationEngine") ?: return@runCatching null
        child(engine, "v1")
    }.getOrNull()

    internal fun fileName(kind: StickKind, episode: Int, style: Int = 0) =
        if (style == 0) "${kind.name.lowercase()}_${episode}.kaf" else "${kind.name.lowercase()}_${episode}_s${style}.kaf"

    fun isPackReady(context: Context, treeUri: String?): Boolean = runCatching {
        if (treeUri.isNullOrBlank()) {
            File(privateDir(context), "manifest-v1.txt").isFile
        } else {
            val version = treeVersionDir(context, treeUri, create = false) ?: return@runCatching false
            version.findFile("manifest-v1.txt")?.length()?.let { it > 0L } == true
        }
    }.getOrDefault(false)
}

/** One decompressed episode. Only the active/nearby episode is retained in RAM. */
class CachedEpisode internal constructor(
    private val bytes: ByteArray,
    private val offsets: IntArray,
    private val ends: IntArray,
    val durationMs: Long,
    val fps: Int
) {
    val frameCount: Int get() = offsets.size
    internal val byteCount: Int get() = (bytes.size.toLong() + offsets.size.toLong() * 8L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    private val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)

    @Synchronized fun drawFrame(frame: Int, pen: Pen, onHead: ((Float, Float, Float, Float, Float, Int, Float) -> Unit)? = null) {
        if (frame !in offsets.indices) return
        buffer.position(offsets[frame])
        val end = ends[frame]
        while (buffer.position() < end) {
            val op = buffer.get().toInt()
            val a = buffer.float
            val b = buffer.float
            val c = buffer.float
            val d = buffer.float
            val e = buffer.float
            val ink = buffer.get().toInt()
            val alpha = buffer.float
            when (op) {
                1 -> pen.line(a, b, c, d, e, ink, alpha)
                2 -> pen.dot(a, b, c, ink, alpha)
                3 -> pen.ring(a, b, c, d, ink, alpha)
                4 -> pen.oval(a, b, c, d, e, ink, alpha)
                5 -> pen.heart(a, b, c, ink, alpha)
                6 -> onHead?.invoke(a, b, c, d, e, ink, alpha)
            }
        }
    }
}

private class RecordingPen : Pen {
    private val buffer = ByteArrayOutputStream(8192)
    private val out = DataOutputStream(buffer)

    fun clearFrame() = buffer.reset()
    fun writeFrame(target: DataOutputStream) {
        target.writeInt(buffer.size())
        buffer.writeTo(target)
    }
    private fun command(op: Int, a: Float, b: Float, c: Float, d: Float, e: Float, ink: Int, alpha: Float) {
        if (alpha <= 0.01f) return
        out.writeByte(op)
        out.writeFloat(a); out.writeFloat(b); out.writeFloat(c); out.writeFloat(d); out.writeFloat(e)
        out.writeByte(ink); out.writeFloat(alpha.coerceIn(0f, 1f))
    }
    override fun line(x1: Float, y1: Float, x2: Float, y2: Float, w: Float, ink: Int, a: Float) = command(1, x1, y1, x2, y2, w, ink, a)
    override fun dot(x: Float, y: Float, r: Float, ink: Int, a: Float) = command(2, x, y, r, 0f, 0f, ink, a)
    override fun ring(x: Float, y: Float, r: Float, w: Float, ink: Int, a: Float) = command(3, x, y, r, w, 0f, ink, a)
    override fun oval(x: Float, y: Float, rx: Float, ry: Float, w: Float, ink: Int, a: Float) = command(4, x, y, rx, ry, w, ink, a)
    override fun heart(x: Float, y: Float, s: Float, ink: Int, a: Float) = command(5, x, y, s, 0f, 0f, ink, a)
    override fun head(x: Float, y: Float, hr: Float, face: Float, s: Float, ink: Int, a: Float) = command(6, x, y, hr, face, s, ink, a)
}

/** One episode per task keeps the work interruptible and lets Android resume the remaining chain later. */
class AnimationCacheWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    companion object {
        const val KEY_TREE_URI = "tree_uri"
        const val KEY_KIND = "kind"
        const val KEY_EPISODE = "episode"
        const val KEY_INDEX = "index"
        const val KEY_TOTAL = "total"
        const val KEY_STYLE = "style"
        const val KEY_DEFERRED = "deferred"
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.Default) {
        val treeUri = inputData.getString(KEY_TREE_URI).orEmpty().ifBlank { null }
        val kindOrdinal = inputData.getInt(KEY_KIND, -1)
        val episode = inputData.getInt(KEY_EPISODE, -1)
        val index = inputData.getInt(KEY_INDEX, -1)
        val total = inputData.getInt(KEY_TOTAL, 56).coerceAtLeast(1)
        val style = inputData.getInt(KEY_STYLE, 0)
        if (inputData.getBoolean(KEY_DEFERRED, false)) {
            val power = applicationContext.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
            if (power.currentThermalStatus >= android.os.PowerManager.THERMAL_STATUS_MODERATE) return@withContext Result.retry()
        }
        val kind = StickKind.values().getOrNull(kindOrdinal) ?: return@withContext Result.failure(workDataOf("error" to "Invalid animation kind."))
        if (episode !in 0 until stickEpisodeCount(kind) || index !in 0 until total) return@withContext Result.failure(workDataOf("error" to "Invalid animation episode."))

        val privateDir = if (treeUri == null) AnimationCache.privateDir(applicationContext) else null
        val treeDir = if (treeUri != null) AnimationCache.treeVersionDir(applicationContext, treeUri) else null
        if (treeUri != null && treeDir == null) return@withContext Result.failure(workDataOf("error" to "Khaas cannot access the selected folder. Please choose it again."))
        val name = AnimationCache.fileName(kind, episode, style)
        val finalInternal = privateDir?.let { File(it, name) }
        val existingDocument = treeDir?.findFile(name)
        val ready = AnimationCache.loadEpisode(applicationContext, treeUri, kind, episode, style) != null
        try {
            if (!ready) {
                val duration = stickEpisodeLen(kind, episode)
                val frames = (duration * AnimationCache.MASTER_FPS).toInt().coerceAtLeast(1)
                val tempName = "$name.part"
                val tempInternal = finalInternal?.let { File(it.parentFile, tempName) }
                val tempDocument = if (treeDir != null) {
                    treeDir.findFile(tempName)?.delete()
                    treeDir.createFile("application/octet-stream", tempName)
                } else null
                val rawOut = when {
                    tempInternal != null -> tempInternal.outputStream()
                    tempDocument != null -> applicationContext.contentResolver.openOutputStream(tempDocument.uri, "w")
                    else -> null
                }
                if (rawOut == null) {
                    tempInternal?.delete(); tempDocument?.delete()
                    return@withContext Result.failure(workDataOf("error" to "Could not create the animation cache file: $name"))
                }

                try {
                    val recorder = RecordingPen()
                    val painter = Painter(recorder).also { it.withPeekers = false; it.accessory = 0; it.style = style; it.recordHeads = true }
                    DataOutputStream(GZIPOutputStream(BufferedOutputStream(rawOut, 64 * 1024), 64 * 1024)).use { out ->
                        out.writeInt(0x4B484153)
                        out.writeInt(2)
                        out.writeInt(AnimationCache.MASTER_FPS)
                        out.writeInt(kind.ordinal)
                        out.writeInt(episode)
                        out.writeInt(frames)
                        out.writeLong((duration * 1000f).toLong())
                        for (frame in 0 until frames) {
                            if (frame % 30 == 0) currentCoroutineContext().ensureActive()
                            recorder.clearFrame()
                            painter.renderEpisode(kind, episode, frame.toFloat() / AnimationCache.MASTER_FPS)
                            recorder.writeFrame(out)
                            if (frame % 180 == 179 || frame == frames - 1) {
                                val fraction = (frame + 1).toFloat() / frames
                                val progress = (((index + fraction) / total) * 100f).toInt().coerceIn(0, 99)
                                setProgress(workDataOf("progress" to progress, "completed" to index, "total" to total, "episode" to name))
                            }
                        }
                    }
                    if (tempInternal != null && finalInternal != null) {
                        if (finalInternal.exists()) finalInternal.delete()
                        if (!tempInternal.renameTo(finalInternal)) throw IllegalStateException("Could not finalize $name")
                    } else if (tempDocument != null) {
                        existingDocument?.delete()
                        if (!tempDocument.renameTo(name)) throw IllegalStateException("Could not finalize $name")
                    }
                } catch (e: Throwable) {
                    tempInternal?.delete()
                    tempDocument?.delete()
                    throw e
                }
            }

            val completed = index + 1
            setProgress(workDataOf("progress" to (completed * 100 / total), "completed" to completed, "total" to total, "episode" to name))
            if (completed == total) {
                val manifest = "KHAAS_ANIMATION_CACHE\nversion=1\nmasterFps=${AnimationCache.MASTER_FPS}\nepisodes=$total\n"
                if (privateDir != null) File(privateDir, "manifest-v1.txt").writeText(manifest)
                else {
                    val doc = treeDir?.findFile("manifest-v1.txt")?.also { it.delete() } ?: treeDir?.createFile("text/plain", "manifest-v1.txt")
                    if (doc != null) applicationContext.contentResolver.openOutputStream(doc.uri, "w")?.bufferedWriter()?.use { it.write(manifest) }
                }
            }
            AnimationCache.notifyPrepared()
            Result.success(workDataOf("completed" to completed, "total" to total))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(workDataOf("error" to (e.message ?: "Animation preparation failed"), "episode" to name, "index" to index))
        }
    }
}
