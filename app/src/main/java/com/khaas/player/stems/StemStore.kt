package com.khaas.player.stems

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Environment
import com.khaas.player.data.Backup
import com.khaas.player.data.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** The six stems in the order the AI model gives them. Each is a lossless 44.1 kHz stereo 16-bit file: <name>.flac (older versions: <name>.pcm) */
internal val STEM_NAMES = listOf("Drums", "Bass", "Other", "Vocals", "Guitar", "Piano")

/** What the export menu offers. "No vocals" = the other five stems added together. */
internal val EXPORT_NAMES = listOf("Vocals", "No vocals", "Drums", "Bass", "Other", "Guitar", "Piano")

/** One separated song as it lives in Internal storage / Khaas / stems / <Artist - Title>. */
class StemSong(
    val dir: File, val title: String, val artist: String, val album: String, val albumId: Long,
    val origMediaId: Long, val durationMs: Long, val year: Int, val genre: String,
    val files: Map<String, File>, val createdAt: Long, val frames: Long
) {
    val bytes: Long get() = files.values.sumOf { it.length() }
    /** Saved by an older version as raw PCM: can be made smaller without any loss. */
    val isLegacy: Boolean get() = files.values.any { it.name.endsWith(".pcm") }
}

/**
 * Stems and the AI model live OUTSIDE the app, in  Internal storage / Khaas / stems  , so an update, a reinstall or
 * "clear data" never removes them. (Needs "All files access", the same permission the backup uses.)
 *
 *   Khaas/stems/model/htdemucs6s.onnx          the downloaded model (about 136 MB, kept)
 *   Khaas/stems/<Artist - Title>/Vocals.flac   six lossless FLAC stems, written while the song is separated (nothing to "save" afterwards)
 *   Khaas/stems/<Artist - Title>/info.json     title / artist / length, written last: its presence = the song is complete
 */
object StemStore {
    const val REL = "Khaas/stems"
    const val MODEL_NAME = "htdemucs6s.onnx"
    const val MODEL_SIZE_BYTES = 136_428_532L
    const val MODEL_SHA256 = "7ce55792e2231c93fbf92de95f5fd5b3a5e6c89f7db690dfd693e8f1dce56869"

    fun hasAccess(): Boolean = Backup.hasAccess()
    fun root(): File = File(Environment.getExternalStorageDirectory(), REL)
    fun modelFile(): File = File(File(root(), "model"), MODEL_NAME)
    private fun legacyModel(c: Context) = File(c.filesDir, "models/$MODEL_NAME")

    fun isStemFolder(relativePath: String) = relativePath.startsWith("$REL/")

    /** The model to run: the permanent copy if there is one, else the old private copy. */
    fun modelOrNull(c: Context): File? =
        (if (hasAccess()) modelFile().takeIf { it.isFile && it.length() > 1_000_000 } else null)
            ?: legacyModel(c).takeIf { it.isFile && it.length() > 1_000_000 }


    /** Verify the complete pinned artifact before it is handed to ONNX Runtime. Runs on IO, never on a UI thread. */
    fun verifyModel(file: File): Boolean {
        if (!file.isFile || file.length() != MODEL_SIZE_BYTES) return false
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered().use { input ->
                val buffer = ByteArray(1 shl 16)
                while (true) { val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
            }
            digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) } == MODEL_SHA256
        }.getOrDefault(false)
    }

    /** Where a new download goes: the permanent folder when allowed, otherwise the app's private folder for now. */
    fun modelTarget(c: Context): File = (if (hasAccess()) modelFile() else legacyModel(c)).also { it.parentFile?.mkdirs() }

    /** Moves a model that was downloaded before into the permanent folder (once access is granted). */
    suspend fun migrateModel(c: Context) = withContext(Dispatchers.IO) {
        val old = legacyModel(c)
        if (!hasAccess() || !old.isFile) return@withContext
        val target = modelFile()
        runCatching {
            if (!target.isFile || target.length() != old.length()) {
                target.parentFile?.mkdirs()
                val part = File(target.path + ".part")
                old.copyTo(part, overwrite = true)
                check(part.length() == old.length())
                if (target.exists()) target.delete()
                check(part.renameTo(target))
            }
            old.delete()
        }
    }

    fun deleteModel(c: Context) { legacyModel(c).delete(); runCatching { modelFile().delete() } }

    internal fun safe(s: String) = s.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().trim('.').take(80).ifBlank { "Unknown" }
    fun songDir(title: String, artist: String) = File(root(), "${safe(artist)} - ${safe(title)}")

    /** Where "Export" puts the AAC files: Internal storage / Music / Khaas Stems / <Artist - Title>. */
    fun exportDir(song: StemSong) = File(File(Environment.getExternalStorageDirectory(), "Music/Khaas Stems"), song.dir.name)

    fun writeInfo(dir: File, t: Track, frames: Long) {
        val o = JSONObject().put("title", t.title).put("artist", t.artist).put("album", t.album).put("albumId", t.albumId)
            .put("mediaId", t.mediaId).put("durationMs", t.durationMs).put("year", t.year).put("genre", t.genre)
            .put("frames", frames).put("createdAt", System.currentTimeMillis())
        File(dir, "info.json").writeText(o.toString())
    }

    /** All finished songs, newest first. Reads folders only: cheap, and it still works after a reinstall. */
    suspend fun list(): List<StemSong> = withContext(Dispatchers.IO) {
        if (!hasAccess()) return@withContext emptyList()
        root().listFiles { f -> f.isDirectory && f.name != "model" }.orEmpty().mapNotNull { dir ->
            val info = File(dir, "info.json")
            val files = STEM_NAMES.associateWith { n -> File(dir, "$n.flac").takeIf { it.isFile } ?: File(dir, "$n.pcm") }
            if (!info.isFile || files.values.any { !it.isFile || it.length() < 4 }) return@mapNotNull null   // unfinished or old format
            val o = runCatching { JSONObject(info.readText()) }.getOrNull()
            val name = dir.name
            val frames = o?.optLong("frames", 0L)?.takeIf { it > 0 }
                ?: runCatching { openStem(files.getValue("Vocals")).use { it.totalFrames } }.getOrDefault(0L)
            StemSong(
                dir, o?.optString("title").takeUnless { it.isNullOrBlank() } ?: name.substringAfter(" - ", name),
                o?.optString("artist").takeUnless { it.isNullOrBlank() } ?: name.substringBefore(" - ", "Unknown artist"),
                o?.optString("album").orEmpty(), o?.optLong("albumId") ?: 0L, o?.optLong("mediaId") ?: 0L,
                o?.optLong("durationMs") ?: 0L, o?.optInt("year") ?: 0, o?.optString("genre").orEmpty(),
                files, o?.optLong("createdAt") ?: dir.lastModified(), frames
            )
        }.sortedByDescending { it.createdAt }
    }

    suspend fun forget(song: StemSong) = withContext(Dispatchers.IO) { song.dir.deleteRecursively() }
}

/** 16-bit stereo 44.1 kHz PCM -> AAC in an .m4a file. Only used by "Export". */
internal object StemEncoder {
    private const val SR = 44100
    private const val CHUNK = 65536

    /**
     * [read] fills the buffer with at most `limit` bytes (a multiple of 4) and returns how many; 0 or less = the end.
     * The file is built in [tmpDir] (fast app storage: the muxer writes thousands of tiny pieces, which is very slow on the
     * shared storage) and copied to [out] in one go at the end.
     */
    fun encode(out: File, bitrate: Int, tmpDir: File, alive: () -> Unit, read: (ByteArray, Int) -> Int) {
        tmpDir.mkdirs()
        val part = File(tmpDir, out.name + ".part")
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SR, 2).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, CHUNK)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        val muxer = MediaMuxer(part.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var track = -1
        var muxing = false
        var ok = false
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val info = MediaCodec.BufferInfo()
            val chunk = ByteArray(CHUNK)
            var bytes = 0L
            var inputDone = false
            var outputDone = false
            while (!outputDone) {
                alive()
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val buf = codec.getInputBuffer(i)!!
                        val limit = minOf(chunk.size, buf.capacity()) and 3.inv()
                        val n = read(chunk, limit)
                        val pts = bytes / 4 * 1_000_000L / SR
                        if (n <= 0) { codec.queueInputBuffer(i, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true }
                        else { buf.clear(); buf.put(chunk, 0, n); codec.queueInputBuffer(i, 0, n, pts, 0); bytes += n }
                    }
                }
                // do not sit and wait for output while there is still input to give
                val o = codec.dequeueOutputBuffer(info, if (inputDone) 10_000 else 0)
                when {
                    o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> { track = muxer.addTrack(codec.outputFormat); muxer.start(); muxing = true }
                    o >= 0 -> {
                        val data = codec.getOutputBuffer(o)!!
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                        if (info.size > 0 && muxing) {
                            data.position(info.offset); data.limit(info.offset + info.size)
                            muxer.writeSampleData(track, data, info)
                        }
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            }
            ok = true
        } finally {
            runCatching { codec.stop() }; runCatching { codec.release() }
            if (muxing) runCatching { muxer.stop() }
            runCatching { muxer.release() }
            if (!ok) part.delete()
        }
        out.parentFile?.mkdirs()
        var copied = false
        try {
            part.inputStream().use { i -> out.outputStream().use { o -> i.copyTo(o, 1 shl 20) } }
            copied = true
        } finally { part.delete(); if (!copied) out.delete() }
    }

    /** Reads one stem (FLAC or raw PCM) as 16-bit little-endian stereo bytes. */
    fun fileSource(file: File): Pair<(ByteArray, Int) -> Int, () -> Unit> {
        val src = openStem(file)
        val tmp = ShortArray(CHUNK / 2)
        val read = { buf: ByteArray, limit: Int ->
            val k = src.read(tmp, limit / 4)
            for (i in 0 until k * 2) { buf[i * 2] = tmp[i].toByte(); buf[i * 2 + 1] = (tmp[i].toInt() shr 8).toByte() }
            k * 4
        }
        return Pair(read, { src.close() })
    }

    /** Several stems added together (used for "No vocals"), with clipping protection. */
    fun mixSource(files: List<File>): Pair<(ByteArray, Int) -> Int, () -> Unit> {
        val inputs = files.map { openStem(it) }
        val tmp = ShortArray(CHUNK / 2)
        val sum = IntArray(CHUNK / 2)
        val read = { buf: ByteArray, limit: Int ->
            val frames = limit / 4
            java.util.Arrays.fill(sum, 0, frames * 2, 0)
            var most = 0
            for (f in inputs) {
                val k = f.read(tmp, frames)
                if (k > 0) { most = maxOf(most, k); for (i in 0 until k * 2) sum[i] += tmp[i].toInt() }
            }
            for (i in 0 until most * 2) { val v = sum[i].coerceIn(-32768, 32767); buf[i * 2] = v.toByte(); buf[i * 2 + 1] = (v shr 8).toByte() }
            most * 4
        }
        return Pair(read, { inputs.forEach { runCatching { it.close() } } })
    }
}

/** The separated voice of a song, when the user has already split it with the stem maker. Cheap: reads only the small info files. */
fun StemStore.vocalsFor(mediaId: Long): File? {
    if (mediaId < 0L || !hasAccess()) return null
    return runCatching {
        root().listFiles { f -> f.isDirectory && f.name != "model" }.orEmpty().firstNotNullOfOrNull { dir ->
            val info = File(dir, "info.json")
            if (!info.isFile) return@firstNotNullOfOrNull null
            if (JSONObject(info.readText()).optLong("mediaId", -1L) != mediaId) return@firstNotNullOfOrNull null
            File(dir, "Vocals.flac").takeIf { it.isFile && it.length() > 4 } ?: File(dir, "Vocals.pcm").takeIf { it.isFile && it.length() > 4 }
        }
    }.getOrNull()
}
