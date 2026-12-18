@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.khaas.player.stems

import ai.onnxruntime.*
import android.app.ActivityManager
import android.content.Context
import android.media.*
import android.net.Uri
import android.os.PowerManager
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import com.khaas.player.data.AppHttp
import com.khaas.player.data.audioUri
import com.khaas.player.lyrics.LyricsHub
import com.khaas.player.lyrics.isGuess
import com.khaas.player.lyrics.isOnline
import com.khaas.player.lyrics.SongKey
import com.khaas.player.lyrics.LyricsHash
import com.khaas.player.lyrics.LyricsTimeline
import com.khaas.player.lyrics.LyricsPack
import com.khaas.player.lyrics.LyricsRepository
import com.khaas.player.lyrics.TrackInfo
import com.khaas.player.ui.PlayPauseIcon
import com.khaas.player.ui.fmtTime
import com.khaas.player.ui.glassThumb
import com.khaas.player.ui.pressScale
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.khaas.player.data.Backup
import com.khaas.player.ui.GlassSwitch
import com.khaas.player.ui.PlayerVM
import com.khaas.player.ui.Thumb
import com.khaas.player.ui.glass
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Request
import java.io.File
import java.io.RandomAccessFile
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger

private const val URL = "https://huggingface.co/StemSplitio/htdemucs-6s-onnx/resolve/49df9b6989cf2150840ea65b0bef77a2e471b678/htdemucs_6s_fp16weights.onnx"
private const val MODEL_SIZE_BYTES = StemStore.MODEL_SIZE_BYTES
private const val MODEL_SHA256 = StemStore.MODEL_SHA256
private const val SR = 44100
private const val SEG = 343980            // 7.8 s, fixed by the model
private const val FADE = SEG / 10         // overlap between two windows (10%: about 20% fewer model runs than 25%)
private val NAMES = STEM_NAMES            // the model's output order
private val SHOW = listOf("Vocals", "Drums", "Bass", "Other", "Guitar", "Piano")   // the order the toggles are shown in

/** FLAC-encodes finished windows on its own thread while the model works on the next one, so saving costs almost no extra time. */
private class EncodePipe(private val writers: List<FlacWriter>, priority: Int) {
    private val q = java.util.concurrent.ArrayBlockingQueue<Array<ByteArray>>(2)
    private val end = arrayOf<ByteArray>()
    @Volatile private var error: Throwable? = null
    @Volatile private var stop = false
    private val th = Thread {
        android.os.Process.setThreadPriority(priority)
        try {
            while (!stop) {
                val job = q.take()
                if (job === end) break
                for (s in writers.indices) writers[s].write(job[s], job[s].size / 4)
            }
        } catch (_: InterruptedException) { } catch (e: Throwable) { error = e }
    }.apply { start() }

    fun submit(job: Array<ByteArray>) {
        while (!q.offer(job, 300, java.util.concurrent.TimeUnit.MILLISECONDS)) { error?.let { throw it }; if (!th.isAlive) throw IllegalStateException("encoder stopped") }
        error?.let { throw it }
    }
    /** Waits until everything submitted is written. */
    fun finish() { q.put(end); th.join(); error?.let { throw it } }
    fun abort() { stop = true; q.clear(); th.interrupt(); th.join(2000) }
}

/** Lives outside the screen, so switching tabs does not cancel a download or a separation. */
private object Engine {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    var busy by mutableStateOf(false)
    var status by mutableStateOf("")
    var progress by mutableFloatStateOf(-1f)     // 0..1, or -1 when there is nothing to show
    var done by mutableIntStateOf(0)             // bumps when a new song is ready
    var job: Job? = null
    var turboRun by mutableStateOf(false)        // true while a Turbo separation is running: the page shows the "don't touch" screen

    private fun work(c: Context) = File(c.cacheDir, "stemwork")
    fun mode(c: Context): String = c.getSharedPreferences("stems", Context.MODE_PRIVATE).getString("mode", "gentle") ?: "gentle"
    fun setMode(c: Context, v: String) { c.getSharedPreferences("stems", Context.MODE_PRIVATE).edit().putString("mode", v).apply() }
    @android.annotation.SuppressLint("NewApi")
    fun thermal(c: Context): Int = if (android.os.Build.VERSION.SDK_INT >= 29) (c.getSystemService(Context.POWER_SERVICE) as PowerManager).currentThermalStatus else 0
    fun freeMb(c: Context): Long = ActivityManager.MemoryInfo().also { (c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(it) }.availMem / 1_000_000

    fun run(c: Context, body: suspend CoroutineScope.() -> Unit) {
        if (busy) return
        busy = true; progress = -1f
        val lock = (c.applicationContext.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "khaas:stems").apply { setReferenceCounted(false); acquire(90 * 60_000L) }
        job = scope.launch {
            // background priority: the music, the UI and other apps always win over the separation
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            try { body() }
            catch (e: CancellationException) { status = "Cancelled." }
            catch (e: Throwable) { status = "Failed: ${e.message ?: e.javaClass.simpleName}" }
            finally {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DEFAULT)
                turboRun = false; busy = false; progress = -1f
                runCatching { if (lock.isHeld) lock.release() }
                work(c).deleteRecursively()
            }
        }
    }

    fun download(c: Context) = run(c) {
        val target = StemStore.modelTarget(c)
        val part = File(target.path + ".part")
        part.delete()
        try {
            val downloadClient = AppHttp.client.newBuilder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.MINUTES)
                .writeTimeout(30, TimeUnit.MINUTES)
                .build()
            downloadClient.newCall(Request.Builder().url(URL).header("User-Agent", "Khaas/1.0 (Android music player)").build()).execute().use { r ->
                check(r.isSuccessful && r.request.url.isHttps) { "download error ${r.code}; HTTPS is required" }
                val body = r.body ?: error("empty model response")
                val total = body.contentLength()
                check(total == -1L || total == MODEL_SIZE_BYTES) { "model size changed; download refused" }
                val digest = MessageDigest.getInstance("SHA-256")
                var got = 0L
                body.byteStream().use { input ->
                    FileOutputStream(part).use { stream ->
                        val out = stream.buffered()
                        val buf = ByteArray(1 shl 16)
                        while (true) {
                            ensureActive()
                            val n = input.read(buf); if (n < 0) break
                            out.write(buf, 0, n); digest.update(buf, 0, n); got += n
                            progress = (got.toFloat() / MODEL_SIZE_BYTES).coerceIn(0f, 1f)
                            status = "Downloading model: ${got / 1_000_000} MB of ${MODEL_SIZE_BYTES / 1_000_000}"
                        }
                        out.flush(); stream.fd.sync()
                    }
                }
                check(got == MODEL_SIZE_BYTES) { "download was incomplete (size mismatch)" }
                val actualHash = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
                check(actualHash == MODEL_SHA256) { "model checksum mismatch; downloaded file was rejected" }
            }
            check(target.parentFile?.exists() == true || target.parentFile?.mkdirs() == true) { "could not create model folder" }
            if (target.exists()) check(target.delete()) { "could not replace old model" }
            check(part.renameTo(target)) { "could not save the verified model" }
            status = "Model ready."
        } finally { part.delete() }
    }

    /** Song -> raw 44.1 kHz stereo 16-bit file. */
    private fun CoroutineScope.decode(c: Context, uri: Uri, out: File) {
        val ex = MediaExtractor()
        ex.setDataSource(c, uri, null)
        val i = (0 until ex.trackCount).first { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/") }
        var fmt = ex.getTrackFormat(i)
        ex.selectTrack(i)
        val codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
        try {
            codec.configure(fmt, null, null, 0); codec.start()
            val info = MediaCodec.BufferInfo()
            val buf = ByteArray(1 shl 16); var bp = 0
            var inEnd = false; var k = 0L; var pos = 0.0; var pl = 0f; var pr = 0f
            out.outputStream().use { os ->
                fun put(v: Float) {
                    val q = v.toInt().coerceIn(-32768, 32767)
                    buf[bp++] = q.toByte(); buf[bp++] = (q shr 8).toByte()
                }
                while (true) {
                    ensureActive()
                    if (!inEnd) {
                        val x = codec.dequeueInputBuffer(5000)
                        if (x >= 0) {
                            val n = ex.readSampleData(codec.getInputBuffer(x)!!, 0)
                            if (n < 0) { codec.queueInputBuffer(x, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inEnd = true }
                            else { codec.queueInputBuffer(x, 0, n, ex.sampleTime, 0); ex.advance() }
                        }
                    }
                    val o = codec.dequeueOutputBuffer(info, 5000)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) fmt = codec.outputFormat
                    if (o < 0) continue
                    val ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    val step = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).toDouble() / SR
                    val s = codec.getOutputBuffer(o)!!.apply { position(info.offset); limit(info.offset + info.size) }.order(ByteOrder.nativeOrder()).asShortBuffer()
                    while (s.remaining() >= ch) {
                        val l = s.get().toFloat(); val r = if (ch > 1) s.get().toFloat() else l
                        repeat(ch - 2) { s.get() }
                        while (pos <= k) {                          // linear resampling to 44.1 kHz
                            val t = (pos - (k - 1)).toFloat()
                            put(pl + (l - pl) * t); put(pr + (r - pr) * t)
                            pos += step
                            if (bp > buf.size - 8) { os.write(buf, 0, bp); bp = 0 }
                        }
                        pl = l; pr = r; k++
                    }
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
                if (bp > 0) os.write(buf, 0, bp)
            }
        } finally { runCatching { codec.release() }; ex.release() }
    }

    /** Separates [song] and writes the six stems straight into Khaas/stems/<song>: when the last window is done, the song is saved. */
    fun separate(c: Context, song: com.khaas.player.data.Track) = run(c) {
        val started = System.currentTimeMillis()
        check(StemStore.hasAccess()) { "Allow \"All files access\" first, so stems can be saved in the Khaas folder." }
        val model = StemStore.modelOrNull(c) ?: error("Download the model first.")
        check(StemStore.verifyModel(model)) { "The installed stem model failed its integrity check. Download it again." }
        val tmp = work(c).apply { deleteRecursively(); mkdirs() }
        status = "Reading the song…"
        val mix = File(tmp, "mix.pcm")
        decode(c, Uri.parse(song.uri), mix)
        val frames = (mix.length() / 4).toInt()
        check(frames > SR) { "song too short or unreadable" }
        val need = frames * 14L + 100_000_000L
        check(StemStore.root().apply { mkdirs() }.usableSpace > need) { "Not enough free storage: this song needs about ${need / 1_000_000} MB." }
        status = "Loading the model…"
        val chosen = mode(c)
        val turbo = chosen == "turbo"; val fast = chosen != "gentle"
        turboRun = turbo
        // Turbo: normal priority (the screen is covered and the phone is not used), every core but one.
        if (turbo) android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_FOREGROUND)
        val cores = Runtime.getRuntime().availableProcessors()
        val opts = OrtSession.SessionOptions().apply {
            // Gentle (default): 2 threads, leaves the phone smooth. Fast: up to 4. Turbo: all cores but one.
            setIntraOpNumThreads(if (turbo) minOf(7, maxOf(2, cores - 1)) else if (fast) minOf(4, maxOf(2, cores - 2)) else 2)
            setInterOpNumThreads(1)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT)
            setMemoryPatternOptimization(false)   // pre-planned memory pools keep far more RAM than they need
            setCPUArenaAllocator(false)           // give memory back to Android after every window instead of hoarding it
        }
        val dir = StemStore.songDir(song.title, song.artist)
        dir.deleteRecursively(); dir.mkdirs()
        var ok = false
        try {
                val env = OrtEnvironment.getEnvironment()
                // The options hold native memory; the session does not need them once it exists.
                opts.use { env.createSession(model.path, it) }.use { session ->
                    val step = SEG - FADE
                    val acc = Array(6) { FloatArray(SEG * 2) }
                    val weight = FloatArray(SEG)
                    val input = ByteBuffer.allocateDirect(SEG * 8).order(ByteOrder.nativeOrder()).asFloatBuffer()
                    val y = FloatArray(12 * SEG)
                    val chunk = ByteArray(SEG * 4)
                    val outs = NAMES.map { FlacWriter(File(dir, "$it.flac"), frames.toLong()) }   // lossless, written while we go
                    val pipe = EncodePipe(outs, if (turbo) android.os.Process.THREAD_PRIORITY_DEFAULT else android.os.Process.THREAD_PRIORITY_BACKGROUND)
                    try {
                        RandomAccessFile(mix, "r").use { raf ->
                            var start = 0
                            while (start < frames) {
                                ensureActive()
                                // memory guard: if the phone is short on RAM, wait instead of getting the app (or the music) killed
                                var waited = 0
                                while (freeMb(c) < 700 && waited < 60) { status = "Waiting for free memory… close other apps"; delay(2000); waited++; ensureActive() }
                                // heat guard: a hot phone cools down first (never risks the battery or the chip)
                                var hot = 0
                                while (thermal(c) >= PowerManager.THERMAL_STATUS_SEVERE && hot < 150) { status = "Phone is hot, cooling down for a moment…"; delay(2000); hot++; ensureActive() }
                                val warm = thermal(c) >= PowerManager.THERMAL_STATUS_MODERATE
                                val t0 = System.currentTimeMillis()
                                progress = start.toFloat() / frames
                                val secLeft = ((frames - start) / SR)
                                val el = (System.currentTimeMillis() - started) / 1000
                                status = "Separating… ${start * 100L / frames}% · keep Khaas open" +
                                    if (start > 0 && el > 10) " · about ${(el * secLeft / maxOf(1, start / SR) / 60 + 1)} min left" else ""
                                val n = minOf(SEG, frames - start)
                                raf.seek(start * 4L); raf.readFully(chunk, 0, n * 4)
                                val pcm = ByteBuffer.wrap(chunk, 0, n * 4).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                                for (f in 0 until SEG) for (ch in 0..1) input.put(ch * SEG + f, if (f < n) pcm.get(f * 2 + ch) / 32768f else 0f)
                                input.rewind()
                                OnnxTensor.createTensor(env, input, longArrayOf(1, 2, SEG.toLong())).use { t ->
                                    session.run(mapOf("mix" to t)).use { res ->
                                        (res[0] as OnnxTensor).floatBuffer.also { it.rewind() }.get(y)
                                        for (f in 0 until n) {
                                            val w = minOf(1f, (f + 1f) / FADE, (SEG - f).toFloat() / FADE)
                                            weight[f] += w
                                            for (s in 0..5) {
                                                val a = acc[s]
                                                a[f * 2] += w * y[(s * 2) * SEG + f]
                                                a[f * 2 + 1] += w * y[(s * 2 + 1) * SEG + f]
                                            }
                                        }
                                    }
                                }
                                val took = System.currentTimeMillis() - t0
                                if (!fast) delay(took / 3) else if (warm) delay(took / 2)
                                val last = start + step >= frames
                                val flush = if (last) n else step
                                val jobs = Array(6) { ByteArray(flush * 4) }
                                for (s in 0..5) {
                                    var p = 0
                                    val ob = jobs[s]
                                    for (f in 0 until flush) {
                                        val inv = 32767f / maxOf(weight[f], 1e-6f)
                                        for (ch in 0..1) {
                                            val v = (acc[s][f * 2 + ch] * inv).toInt().coerceIn(-32768, 32767)
                                            ob[p++] = v.toByte(); ob[p++] = (v shr 8).toByte()
                                        }
                                    }
                                                                        acc[s].copyInto(acc[s], 0, step * 2); acc[s].fill(0f, (SEG - step) * 2)
                                }
                                pipe.submit(jobs)
                                weight.copyInto(weight, 0, step); weight.fill(0f, SEG - step)
                                if (last) break
                                start += step
                            }
                        }
                        pipe.finish()                                    // wait until the last window is written
                    } catch (e: Throwable) { pipe.abort(); throw e } finally { outs.forEach { runCatching { it.close() } } }
                }
            StemStore.writeInfo(dir, song, frames.toLong())     // written last: its presence = the song is complete
            ok = true
        } finally { if (!ok) dir.deleteRecursively() }
        status = "Done: ${frames / SR}s of audio took ${(System.currentTimeMillis() - started) / 1000}s. Saved in Khaas/stems."
        done++
    }

    /** Turns stems saved as raw PCM by an older version into FLAC. Each file is decoded again and compared before the PCM is deleted. */
    fun shrink(c: Context, songs: List<StemSong>) = run(c) {
        val todo = songs.filter { it.isLegacy }
        todo.forEachIndexed { si, song ->
            for (name in NAMES) {
                ensureActive()
                val pcm = File(song.dir, "$name.pcm"); if (!pcm.isFile) continue
                progress = si.toFloat() / todo.size
                status = "Making stems smaller: ${song.title} · $name (${si + 1}/${todo.size})"
                val part = File(song.dir, "$name.flac.part")
                try {
                    val frames = pcm.length() / 4
                    FlacWriter(part, frames).use { w ->
                        java.io.RandomAccessFile(pcm, "r").use { raf ->
                            val b = ByteArray(65536); var left = frames
                            while (left > 0) { ensureActive(); val n = minOf(left, 16384L).toInt(); raf.readFully(b, 0, n * 4); w.write(b, n); left -= n }
                        }
                    }
                    // verify: decode and compare every sample with the PCM
                    FlacReader(part).use { r ->
                        java.io.RandomAccessFile(pcm, "r").use { raf ->
                            check(r.totalFrames == frames) { "size check failed" }
                            val sh = ShortArray(4096 * 2); val b = ByteArray(4096 * 4); var left = frames
                            while (left > 0) {
                                ensureActive()
                                val n = minOf(left, 4096L).toInt()
                                check(r.read(sh, n) == n) { "read check failed" }
                                raf.readFully(b, 0, n * 4)
                                for (i in 0 until n * 2) check(sh[i] == ((b[i * 2].toInt() and 255) or (b[i * 2 + 1].toInt() shl 8)).toShort()) { "compare failed" }
                                left -= n
                            }
                        }
                    }
                    check(part.renameTo(File(song.dir, "$name.flac"))) { "could not rename" }
                    pcm.delete()
                } finally { part.delete() }
            }
        }
        status = "Done. Older stems are smaller now, with identical sound."
        done++
    }

    /** Writes the chosen stems as AAC (.m4a) files into Music/Khaas Stems/<song>. Up to 3 at a time. */
    fun export(c: Context, song: StemSong, names: List<String>) = run(c) {
        check(StemStore.hasAccess()) { "Allow \"All files access\" first." }
        val out = StemStore.exportDir(song).apply { mkdirs() }
        val tmp = work(c).apply { mkdirs() }
        val finished = AtomicInteger(0)
        val gate = Semaphore(3)
        status = "Exporting 0/${names.size}…"
        val paths = coroutineScope {
            names.map { name ->
                async(Dispatchers.IO) {
                    gate.withPermit {
                        val file = File(out, "${StemStore.safe(song.title)} - $name.m4a")
                        val (read, close) =
                            if (name == "No vocals") StemEncoder.mixSource(NAMES.filter { it != "Vocals" }.map { song.files.getValue(it) })
                            else StemEncoder.fileSource(song.files.getValue(name))
                        try { StemEncoder.encode(file, 192_000, tmp, { ensureActive() }, read) } finally { close() }
                        status = "Exporting ${finished.incrementAndGet()}/${names.size}…"
                        file.absolutePath
                    }
                }
            }.awaitAll()
        }
        MediaScannerConnection.scanFile(c.applicationContext, paths.toTypedArray(), null, null)
        status = "Exported ${names.size} file(s) to Music/Khaas Stems/${out.name}"
    }
}

/** Plays the six stem files together. A muted stem is simply left out of the sum, so a toggle is heard at once. */
private class MixPlayer(private val song: StemSong, private val startFrame: Long, @Volatile var on: BooleanArray, @Volatile var gain: FloatArray) {
    @Volatile var paused = false
    @Volatile var seekTo = -1L
    @Volatile var frame = startFrame
    @Volatile private var alive = true
    var onEnd: () -> Unit = {}

    private val thread = Thread {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO)
        val srcs = NAMES.map { openStem(song.files.getValue(it)) }
        val min = AudioTrack.getMinBufferSize(SR, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(SR).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
            .setBufferSizeInBytes(maxOf(min, 16384) * 2).build()
        val tmp = ShortArray(4096); val sum = IntArray(4096); val out = ShortArray(4096)
        var finished = false
        runCatching {
            srcs.forEach { it.seek(startFrame) }
            track.play()
            var wasPaused = false
            while (alive) {
                val sk = seekTo
                if (sk >= 0) {
                    seekTo = -1
                    val f = sk.coerceIn(0L, (song.frames - 1).coerceAtLeast(0L))
                    srcs.forEach { it.seek(f) }
                    frame = f
                    track.pause(); track.flush(); if (!paused) track.play()
                }
                if (paused) { if (!wasPaused) { track.pause(); wasPaused = true }; Thread.sleep(30); continue }
                if (wasPaused) { track.play(); wasPaused = false }
                java.util.Arrays.fill(sum, 0)
                var count = 0
                for (s in 0..5) {
                    val n = srcs[s].read(tmp, 2048)
                    if (n <= 0) continue
                    count = maxOf(count, n)
                    if (on[s]) {
                        val g = gain[s]
                        for (i in 0 until n * 2) sum[i] += (tmp[i] * g).toInt()
                    }
                }
                if (count == 0) { finished = true; break }
                for (i in 0 until count * 2) out[i] = sum[i].coerceIn(-32768, 32767).toShort()
                track.write(out, 0, count * 2)
                frame += count
            }
            if (finished) runCatching { track.stop() }
        }
        runCatching { track.release() }
        srcs.forEach { runCatching { it.close() } }
        if (finished && alive) onEnd()
    }
    fun start() { thread.start() }
    fun stop() { alive = false }
}

/** The one stem player of the app. Lives outside the screen, so music keeps playing when you switch tabs. */
private object StemPlay {
    var song by mutableStateOf<StemSong?>(null)
    var playing by mutableStateOf(false)
    var posMs by mutableLongStateOf(0L)
    var mask by mutableStateOf(List(6) { true })    // model order: Drums, Bass, Other, Vocals, Guitar, Piano
    var vol by mutableStateOf(List(6) { 1f })       // 0..1.5 per stem, 1 = as separated
    private var mp: MixPlayer? = null
    val totalMs: Long get() = (song?.frames ?: 0L) * 1000L / SR

    private fun startAt(ms: Long) {
        val s = song ?: return
        val m = MixPlayer(s, ms * SR / 1000L, mask.toBooleanArray(), vol.toFloatArray())
        m.onEnd = { if (mp === m) { mp = null; playing = false; posMs = 0 } }
        mp = m; playing = true; m.start()
    }
    fun open(s: StemSong) { mp?.stop(); mp = null; song = s; posMs = 0; startAt(0) }
    fun toggle() { val m = mp; if (m == null) startAt(posMs) else { m.paused = !m.paused; playing = !m.paused } }
    fun pause() { mp?.let { it.paused = true }; playing = false }
    fun seekMs(ms: Long) { val t = ms.coerceIn(0L, totalMs); posMs = t; mp?.seekTo = t * SR / 1000L }
    fun applyMask(v: List<Boolean>) { mask = v; mp?.on = v.toBooleanArray() }
    fun applyVol(i: Int, v: Float) { vol = vol.mapIndexed { k, old -> if (k == i) v else old }; mp?.gain = vol.toFloatArray() }
    fun sync() { mp?.let { posMs = it.frame * 1000L / SR } }
    fun stop() { mp?.stop(); mp = null; song = null; playing = false; posMs = 0 }
}

private fun mb(b: Long) = "%.0f MB".format(b / 1_000_000.0)
private fun clock(sec: Int) = "%d:%02d".format(sec / 60, sec % 60)

/** The "Stems" page inside the EQ tab: a library of separated songs. Tap one to play it and switch any stem on or off. Hold one to export. */
@Composable
fun StemsPage(vm: PlayerVM, bottomInset: androidx.compose.ui.unit.Dp = 0.dp) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(o); onDispose { owner.lifecycle.removeObserver(o) }
    }
    val access = remember(tick) { StemStore.hasAccess() }
    LaunchedEffect(access) { if (access) StemStore.migrateModel(ctx) }
    val hasModel = remember(Engine.busy, access, tick) { StemStore.modelOrNull(ctx) != null }
    var songs by remember { mutableStateOf<List<StemSong>>(emptyList()) }
    LaunchedEffect(access, Engine.done, tick) { songs = StemStore.list() }
    // the main player and the stem player never talk over each other
    LaunchedEffect(vm.playing) { if (vm.playing) StemPlay.pause() }
    LaunchedEffect(StemPlay.playing) { while (StemPlay.playing) { StemPlay.sync(); delay(120) } }
    var menuFor by remember { mutableStateOf<String?>(null) }

    if (Engine.busy && Engine.turboRun) TurboScreen()

    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp + bottomInset)) {
        item {
            Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(20.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Hear only the vocals, drums or any instrument. Everything runs on your phone, and every result is kept in Khaas/stems so updates and reinstalls never remove it. Tap a song to play it, hold a song to export or delete.", style = MaterialTheme.typography.bodyMedium)
                if (!access) {
                    Text("Allow \"All files access\" so stems and the model can be stored in the Khaas folder.", color = MaterialTheme.colorScheme.error)
                    Button({ ctx.startActivity(Backup.accessIntent(ctx)) }) { Text("Allow access") }
                } else if (Engine.busy) {
                    if (Engine.status.isNotEmpty()) Text(Engine.status)
                    if (Engine.progress >= 0f) LinearProgressIndicator(progress = { Engine.progress }, Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth())
                    OutlinedButton({ Engine.job?.cancel() }) { Text("Cancel") }
                } else {
                    if (Engine.status.isNotEmpty()) Text(Engine.status)
                    if (!hasModel) Button({ Engine.download(ctx) }) { Text("Download model (about 136 MB, kept)") }
                    else {
                        val now = vm.now
                        Button({
                            if (now == null) Engine.status = "Play a song first."
                            else Engine.scope.launch {
                                val t = com.khaas.player.data.Db.get(ctx).tracks().byId(now.mediaId)
                                if (t == null) Engine.status = "That song is not in the library."
                                else {
                                    withContext(Dispatchers.Main) { vm.controller?.pause(); StemPlay.pause() }
                                    Engine.separate(ctx, t)
                                }
                            }
                        }) { Text(if (now != null) "Separate: ${now.title}".take(48) else "Separate the playing song") }
                        var mode by remember { mutableStateOf(Engine.mode(ctx)) }
                        fun pick(m: String) { mode = m; Engine.setMode(ctx, m) }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(mode == "gentle", { pick("gentle") }, { Text("Gentle") })
                            FilterChip(mode == "fast", { pick("fast") }, { Text("Fast") })
                            FilterChip(mode == "turbo", { pick("turbo") }, { Text("Turbo") })
                        }
                        Text(when (mode) {
                            "turbo" -> "Turbo: the screen stays on and you don't touch the phone for a few minutes. Uses all the power it safely can, slows down by itself if the phone gets hot."
                            "fast" -> "Fast: 4 CPU threads. Quicker, but the phone can lag a little."
                            else -> "Gentle: 2 CPU threads at low priority with rests, so music and the phone stay smooth."
                        }, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        if (access && !Engine.busy && songs.any { it.isLegacy }) item {
            OutlinedButton({ Engine.shrink(ctx, songs) }, Modifier.fillMaxWidth()) { Text("Make older stems smaller (lossless, same sound)") }
        }
        StemPlay.song?.let { s -> item(key = "panel") { MixPanel(s, vm) } }
        if (access && songs.isEmpty() && !Engine.busy) item {
            Text("No stems yet. Play a song, then tap Separate.", Modifier.padding(8.dp), color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
        }
        items(songs, key = { it.dir.name }) { song ->
            val current = StemPlay.song?.dir == song.dir
            Box {
                Row(
                    Modifier.fillMaxWidth().glass(RoundedCornerShape(20.dp))
                        .combinedClickable(onClick = { vm.controller?.pause(); StemPlay.open(song) }, onLongClick = { menuFor = song.dir.name })
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Thumb(vm, song.origMediaId, Modifier.size(54.dp), radius = 12.dp, artist = song.artist, album = song.album, label = song.title)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(song.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${song.artist} · ${clock((song.frames / SR).toInt())} · ${mb(song.bytes)}", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
                    }
                    Icon(if (current && StemPlay.playing) Icons.Default.Pause else Icons.Default.PlayArrow, null)
                }
                DropdownMenu(menuFor == song.dir.name, { menuFor = null }) {
                    Text("Export as AAC (.m4a) to Music/Khaas Stems", Modifier.padding(horizontal = 16.dp, vertical = 6.dp), style = MaterialTheme.typography.labelMedium)
                    EXPORT_NAMES.forEach { name ->
                        DropdownMenuItem({ Text(name) }, { menuFor = null; if (!Engine.busy) Engine.export(ctx, song, listOf(name)) })
                    }
                    DropdownMenuItem({ Text("All 7 files") }, { menuFor = null; if (!Engine.busy) Engine.export(ctx, song, EXPORT_NAMES) })
                    HorizontalDivider()
                    DropdownMenuItem({ Text("Delete these stems") }, {
                        menuFor = null
                        if (StemPlay.song?.dir == song.dir) StemPlay.stop()
                        scope.launch { StemStore.forget(song); songs = StemStore.list() }
                    })
                }
            }
        }
        if (access && hasModel && !Engine.busy) item {
            TextButton({ StemStore.deleteModel(ctx); Engine.status = "Model deleted (your stems are kept)."; tick++ }) { Text("Delete the model (136 MB)") }
        }
    }
}

/** A thin Khaas-style bar: drag or tap. Used for the seek line and for each stem's volume. */
@Composable
private fun StemBar(value: Float, onChange: (Float) -> Unit, onDone: (Float) -> Unit, modifier: Modifier = Modifier, thick: Float = 4f) {
    var drag by remember { mutableStateOf<Float?>(null) }
    val v = (drag ?: value).coerceIn(0f, 1f)
    val ink = MaterialTheme.colorScheme.onSurface
    val touch by animateFloatAsState(if (drag != null) 1f else 0f, spring(dampingRatio = 0.6f, stiffness = 500f), label = "stemBar")
    Canvas(
        modifier.height(24.dp)
            .pointerInput(Unit) { detectTapGestures { o -> val f = (o.x / size.width).coerceIn(0f, 1f); onChange(f); onDone(f) } }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { o -> val f = (o.x / size.width).coerceIn(0f, 1f); drag = f; onChange(f) },
                    onDragEnd = { drag?.let { onDone(it) }; drag = null },
                    onDragCancel = { drag = null }
                ) { change, _ -> val f = (change.position.x / size.width).coerceIn(0f, 1f); drag = f; onChange(f) }
            }
    ) {
        val h = (thick + 4f * touch).dp.toPx(); val cy = size.height / 2
        val r = CornerRadius(h / 2)
        drawRoundRect(ink.copy(alpha = 0.16f), Offset(0f, cy - h / 2), Size(size.width, h), r)
        drawRoundRect(ink.copy(alpha = 0.92f), Offset(0f, cy - h / 2), Size((size.width * v).coerceAtLeast(h), h), r)
        if (touch > 0.05f) {
            val tw = 24.dp.toPx(); val th = 16.dp.toPx()
            val cx = (size.width * v).coerceIn(tw / 2, size.width - tw / 2)
            glassThumb(cx - tw / 2, cy - th / 2, tw, th, 0.6f)
        }
    }
}

/**
 * The Stems karaoke panel consumes the same ASS-derived timeline as Player and Reels.
 * For a stem-library track that is not the active main-player song, it resolves local
 * and cached/online lyrics through AssResolver before publishing a shared timeline.
 */
@Composable
private fun Karaoke(s: StemSong, vm: PlayerVM) {
    val ctx = LocalContext.current.applicationContext
    val prefs by vm.prefs.collectAsState()
    val songKey = remember(s.origMediaId, s.title, s.artist, s.durationMs) {
        SongKey(s.origMediaId, s.title, s.artist, s.durationMs)
    }
    val currentReady = vm.now?.takeIf { it.mediaId == s.origMediaId }
        ?.let { it.lyrics as? com.khaas.player.ui.LyricsUi.Ready }
    val currentLyrics = currentReady?.let { ready ->
        LyricsHub.preferredSynced(LyricsPack(
            ready.options.variants,
            extras = ready.options.extras
        )) ?: ready.lyrics.takeIf { it.synced }
    }?.takeIf { it.synced }
    val cachedLyrics = LyricsHub.cached(s.origMediaId, songKey)
    val currentHash = currentLyrics?.let(LyricsHash::of)
    val currentShownHash = currentReady?.lyrics?.let(LyricsHash::of)
    val cachedHash = cachedLyrics?.let(LyricsHash::of)
    val hubRevision by LyricsHub.revision.collectAsState()
    var timeline by remember(s.dir, s.origMediaId, s.title, s.artist, s.durationMs) {
        mutableStateOf(LyricsHub.timelineFor(s.origMediaId, songKey))
    }
    var loading by remember(s.dir, s.origMediaId, s.title, s.artist, s.durationMs) { mutableStateOf(false) }
    var resolvedFor by remember(s.dir, s.origMediaId, s.title, s.artist, s.durationMs) { mutableStateOf<String?>(null) }
    val resolutionSignature = listOf(
        s.title, s.artist, s.durationMs, prefs.lyricsProvider, prefs.elrcSources,
        prefs.onlineLyrics, prefs.lyricsSource, currentHash.orEmpty(), currentShownHash.orEmpty()
    ).joinToString("|")

    LaunchedEffect(
        s.dir, s.origMediaId, s.title, s.artist, s.durationMs,
        prefs.lyricsProvider, prefs.elrcSources, prefs.onlineLyrics, prefs.lyricsSource,
        currentHash, currentShownHash, cachedHash, hubRevision
    ) {
        val existing = LyricsHub.timelineFor(s.origMediaId, songKey)
        if (existing != null && resolvedFor == resolutionSignature) {
            timeline = existing
            return@LaunchedEffect
        }

        // When this is the active player track, PlayerVM has already run the full ASS resolver.
        if (currentLyrics != null) {
            LyricsHub.publishForTrack(s.origMediaId, currentLyrics, songKey)
            timeline = LyricsHub.timelineFor(s.origMediaId, songKey)
                ?: LyricsTimeline.fromLyrics(currentLyrics, s.durationMs)
            resolvedFor = resolutionSignature
            return@LaunchedEffect
        }

        loading = true
        try {
            val repo = LyricsRepository(ctx, AppHttp.client)
            val info = TrackInfo(s.origMediaId, audioUri(s.origMediaId), s.title, s.artist, s.album, s.durationMs)
            val local = runCatching { repo.loadLocal(prefs, info) }.getOrNull()
                ?: LyricsPack(emptyMap())

            // Search online when no local/cached genuine ELRC exists. This lets an online ELRC
            // beat a merely line-synchronised local LRC, while respecting the user's offline choice.
            val localCandidates = local.variants.values + local.extras
            val alreadyHasWordTiming = localCandidates.any {
                it.synced && it.wordSynced && !it.isGuess()
            }
            val localSynced = localCandidates.any { it.synced && !it.isGuess() }
            val hasOnlineSynced = localCandidates.any { it.synced && !it.isGuess() && it.isOnline() }
            val shouldSearchOnline = prefs.onlineLyrics && prefs.lyricsSource != "EMBEDDED_ONLY" &&
                !alreadyHasWordTiming && !hasOnlineSynced && (!localSynced || prefs.lyricsSource == "ONLINE_FIRST")
            val online = if (shouldSearchOnline) {
                runCatching { repo.fetchOnline(prefs, info).results }.getOrDefault(emptyList())
            } else emptyList()

            val pack = LyricsPack(
                variants = local.variants,
                edited = local.edited,
                err = local.err,
                extras = (local.extras + online).distinctBy { lyric ->
                    lyric.source + ":" + LyricsHash.of(lyric)
                }
            )
            val resolved = withContext(Dispatchers.Default) {
                LyricsHub.resolver(ctx).resolve(
                    pack = pack,
                    key = songKey,
                    whisperAllowed = false,
                    onlineChecked = true
                )
            }
            val selected = LyricsHub.preferredSynced(resolved.pack)
            if (selected != null) {
                // `resolve` has already round-tripped the chosen source through ASS. Cache that
                // exact result so a later Reels / Stems view doesn't independently choose timing.
                LyricsHub.publishForTrack(s.origMediaId, selected, songKey)
                timeline = LyricsHub.timelineFor(s.origMediaId, songKey)
                    ?: LyricsTimeline.fromLyrics(selected, s.durationMs)
            } else {
                timeline = null
            }
            resolvedFor = resolutionSignature
        } finally {
            loading = false
        }
    }

    val tl = timeline
    Column(
        Modifier.fillMaxWidth().height(170.dp).clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)).padding(12.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        when {
            loading && tl == null -> Text("Preparing ASS lyrics…", color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
            tl == null || tl.lines.isEmpty() -> Text("No synced lyrics found for this song.", color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f), textAlign = TextAlign.Center)
            else -> {
                val idx = tl.lineAt(StemPlay.posMs).coerceIn(0, tl.lines.lastIndex)
                for (i in (idx - 1)..(idx + 2)) {
                    val line = tl.lines.getOrNull(i)
                    val cur = i == idx
                    val activeWord = if (cur && line != null) tl.wordAt(i, StemPlay.posMs) else -1
                    val activeText = if (cur && line != null && line.words.isNotEmpty() &&
                        line.words.joinToString("") { it.text }.trim() == line.text.trim()
                    ) {
                        buildAnnotatedString {
                            line.words.forEachIndexed { wi, word ->
                                val active = wi == activeWord && StemPlay.posMs >= word.startMs && StemPlay.posMs < word.endMs
                                withStyle(SpanStyle(
                                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.76f),
                                    fontWeight = if (active) FontWeight.ExtraBold else FontWeight.Bold
                                )) { append(word.text) }
                            }
                        }
                    } else null
                    Column(
                        Modifier.fillMaxWidth().clickable(enabled = line != null) {
                            line?.let { StemPlay.seekMs(it.startMs) }
                        }.padding(vertical = 3.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (activeText != null) {
                            Text(
                                activeText,
                                fontSize = if (cur) 21.sp else 14.sp,
                                fontWeight = if (cur) FontWeight.Bold else FontWeight.Normal,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                color = if (cur) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                            )
                        } else {
                            Text(
                                line?.text?.ifBlank { "♪" } ?: " ",
                                fontSize = if (cur) 21.sp else 14.sp,
                                fontWeight = if (cur) FontWeight.Bold else FontWeight.Normal,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                color = if (cur) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                            )
                        }
                        line?.tr?.takeIf { cur && it.isNotBlank() }?.let { translation ->
                            Text(
                                translation,
                                fontSize = if (cur) 12.sp else 10.sp,
                                fontWeight = FontWeight.Normal,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (cur) 0.68f else 0.38f)
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Khaas play button + seek line, the lyrics, and for every stem: volume and an on / off switch. Any mix: one stem, two, or all. */
@Composable
private fun MixPanel(s: StemSong, vm: PlayerVM) {
    val accent = MaterialTheme.colorScheme.primary
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(20.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(s.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(s.artist, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton({ StemPlay.stop() }, Modifier.pressScale()) { Icon(Icons.Default.Close, "Close") }
        }
        // seek line + Khaas play button
        val total = StemPlay.totalMs.coerceAtLeast(1L)
        var drag by remember { mutableStateOf<Float?>(null) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(60.dp).pressScale().clip(CircleShape).background(accent.copy(alpha = 0.30f)).glass(CircleShape, 1.2f).clickable { StemPlay.toggle() }, contentAlignment = Alignment.Center) {
                PlayPauseIcon(StemPlay.playing, Modifier.size(34.dp), Color.White)
            }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                StemBar(
                    (drag ?: (StemPlay.posMs.toFloat() / total)), { drag = it }, { StemPlay.seekMs((it * total).toLong()); drag = null }, Modifier.fillMaxWidth()
                )
                Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp)) {
                    Text(fmtTime(drag?.let { (it * total).toLong() } ?: StemPlay.posMs), fontSize = 11.sp, color = dim)
                    Spacer(Modifier.weight(1f))
                    Text(fmtTime(total), fontSize = 11.sp, color = dim)
                }
            }
        }
        Karaoke(s, vm)
        SHOW.forEach { name ->
            val i = NAMES.indexOf(name)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.width(64.dp), maxLines = 1)
                StemBar(StemPlay.vol[i] / 1.5f, { StemPlay.applyVol(i, it * 1.5f) }, {}, Modifier.weight(1f).padding(horizontal = 10.dp), thick = 3f)
                Text("${(StemPlay.vol[i] * 100).toInt()}%", Modifier.width(40.dp), fontSize = 11.sp, color = dim, textAlign = TextAlign.End)
                GlassSwitch(StemPlay.mask[i], { v -> StemPlay.applyMask(StemPlay.mask.mapIndexed { k, old -> if (k == i) v else old }) }, scale = 0.8f)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ StemPlay.applyMask(List(6) { it == NAMES.indexOf("Vocals") }) }) { Text("Only vocals") }
            OutlinedButton({ StemPlay.applyMask(List(6) { it != NAMES.indexOf("Vocals") }) }) { Text("No vocals") }
            OutlinedButton({ StemPlay.applyMask(List(6) { true }); for (k in 0..5) StemPlay.applyVol(k, 1f) }) { Text("Reset") }
        }
    }
}

/** Turbo mode: a plain full screen while the song is separated. The screen stays on; touches and Back are blocked. */
@Composable
private fun TurboScreen() {
    androidx.compose.ui.window.Dialog(
        onDismissRequest = {},
        properties = androidx.compose.ui.window.DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        val view = androidx.compose.ui.platform.LocalView.current
        DisposableEffect(view) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
        var confirmCancel by remember { mutableStateOf(false) }
        Column(
            Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black).padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
        ) {
            val white = androidx.compose.ui.graphics.Color.White
            Text("Turbo mode", style = MaterialTheme.typography.headlineMedium, color = white)
            Spacer(Modifier.height(8.dp))
            Text("Please don't touch the phone for a few minutes.", color = white.copy(alpha = 0.8f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Spacer(Modifier.height(28.dp))
            if (Engine.progress >= 0f) {
                Text("${(Engine.progress * 100).toInt()}%", style = MaterialTheme.typography.displayMedium, color = white)
                Spacer(Modifier.height(12.dp))
                LinearProgressIndicator(progress = { Engine.progress }, Modifier.fillMaxWidth())
            } else LinearProgressIndicator(Modifier.fillMaxWidth())
            Spacer(Modifier.height(16.dp))
            Text(Engine.status, color = white.copy(alpha = 0.7f), style = MaterialTheme.typography.bodySmall, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Spacer(Modifier.height(40.dp))
            if (!confirmCancel) TextButton({ confirmCancel = true }) { Text("Cancel", color = white.copy(alpha = 0.6f)) }
            else Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton({ Engine.job?.cancel() }) { Text("Stop now") }
                TextButton({ confirmCancel = false }) { Text("Keep going") }
            }
        }
    }
}
