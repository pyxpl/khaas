package com.khaas.player.lyrics

import com.khaas.player.data.AppHttp

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.khaas.player.stems.StemStore
import com.khaas.player.stems.openStem
import com.khaas.player.stems.vocalsFor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit

/** Android integration for Whisper: verified model download, streaming audio decode, and ASS cache writing. */
object WhisperRunner {
    sealed interface Result {
        data class Success(val lyrics: Lyrics, val run: AlignRun) : Result
        data class Rejected(val run: AlignRun) : Result
        data class Failure(val message: String) : Result
        data object MissingModel : Result
        data object Cancelled : Result
    }

    private val http by lazy {
        AppHttp.client.newBuilder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS) // fail stalled connections without imposing a total download-time limit
            .followRedirects(true)
            .build()
    }

    private val transport by lazy {
        object : ModelTransport {
            override fun open(url: String, from: Long): ModelTransport.Reply {
                val builder = Request.Builder()
                    .url(url)
                    .header("User-Agent", "Khaas-Android/1.0")
                if (from > 0L) builder.header("Range", "bytes=$from-")
                val response = http.newCall(builder.build()).execute()
                val body = response.body
                if (body == null) {
                    response.close()
                    throw IOException("empty model download response")
                }
                return ModelTransport.Reply(
                    code = response.code,
                    contentLength = body.contentLength(),
                    contentRange = response.header("Content-Range"),
                    stream = body.byteStream(),
                    onClose = { response.close() }
                )
            }
        }
    }

    private fun privateStore(context: Context) = ModelStore(File(context.applicationContext.filesDir, "models"))
    /** Lives outside the app (Internal storage / Khaas / models), so it survives uninstall. Needs "All files access". */
    private fun permanentStore() = ModelStore(File(android.os.Environment.getExternalStorageDirectory(), "Khaas/models"))

    /** The active executable model always lives in app-private storage. Shared storage is import-only. */
    fun store(context: Context): ModelStore = privateStore(context)

    /** Imports an older shared-storage model only after a full SHA-256 verification; never moves active use back outside. */
    suspend fun persist(context: Context) = withContext(Dispatchers.IO) {
        val private = privateStore(context)
        if (private.verify()) return@withContext
        if (!com.khaas.player.data.Backup.hasAccess()) return@withContext
        private.copyFrom(permanentStore())
    }
    fun isReady(context: Context): Boolean = store(context).isReady()
    fun nativeAvailable(): Boolean = WhisperNative.available()
    fun usesVocalStem(mediaId: Long): Boolean = StemStore.vocalsFor(mediaId) != null

    suspend fun download(context: Context, onProgress: (Long, Long) -> Unit) = withContext(Dispatchers.IO) {
        val jobContext = currentCoroutineContext()
        store(context).download(transport, isCancelled = { !jobContext.isActive }, onProgress = onProgress)
    }

    suspend fun deleteModel(context: Context) {
        WhisperEngine.unload()
        withContext(Dispatchers.IO) {
            privateStore(context).delete()
            if (com.khaas.player.data.Backup.hasAccess()) permanentStore().delete()
        }
    }

    suspend fun run(
        context: Context,
        mediaId: Long,
        uri: String,
        sourceLyrics: Lyrics,
        key: SongKey,
        assStore: AssStore,
        powerSaver: Boolean,
        onStatus: (String) -> Unit
    ): Result {
        return try {
            withContext(Dispatchers.Default) {
                val modelStore = privateStore(context)
                // Import legacy files into private storage and hash the exact bytes immediately before native use.
                val verified = withContext(Dispatchers.IO) {
                    if (modelStore.verify()) true
                    else if (com.khaas.player.data.Backup.hasAccess()) modelStore.copyFrom(permanentStore())
                    else false
                }
                if (!verified) return@withContext Result.MissingModel
                if (!WhisperNative.available()) return@withContext Result.Failure("Whisper's native engine is unavailable in this build.")
                if (!sourceLyrics.synced || sourceLyrics.lines.none { it.text.isNotBlank() }) {
                    return@withContext Result.Failure("Whisper alignment needs existing synced lyrics.")
                }

                val parentJob = currentCoroutineContext()[kotlinx.coroutines.Job]
                WhisperEngine.withModel(modelStore.file, powerSaver) { engine ->
                    var result: AlignRun? = null
                    val stem = StemStore.vocalsFor(mediaId)
                    if (stem != null) {
                        onStatus("Listening to separated vocals…")
                        result = try {
                            feedStem(stem, newAligner(sourceLyrics, key, engine, parentJob, onStatus))
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null // corrupted or incomplete stem: safely fall back to the original track
                        }
                    }
                    if (result == null) {
                        onStatus("Listening to the song…")
                        result = try {
                            feedSong(context.applicationContext, Uri.parse(uri), newAligner(sourceLyrics, key, engine, parentJob, onStatus))
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            return@withModel Result.Failure("Couldn't decode this song's audio: ${e.message ?: "unknown audio error"}")
                        }
                    }

                    currentCoroutineContext().ensureActive()
                    val completed = result ?: return@withModel Result.Failure("Couldn't read this song's audio.")
                    val sourceHash = LyricsHash.of(sourceLyrics)
                    WhisperBench.append(File(context.applicationContext.filesDir, WhisperBench.FILE_NAME), BenchRecord(
                        atMs = System.currentTimeMillis(), model = WhisperSpec.FILE_NAME, language = completed.language, audioMs = key.durMs,
                        elapsedMs = completed.elapsedMs, windowsSent = completed.windowsSent, windowsSkipped = completed.windowsSkipped,
                        heardWords = completed.heardWords, linesTotal = completed.outcome.linesTotal, linesTimed = completed.outcome.linesWordTimed,
                        confidence = completed.outcome.confidence, accepted = completed.outcome.accepted, usedStem = stem != null,
                        threads = WhisperEngine.threads(powerSaver), powerSaver = powerSaver, pssMb = android.os.Debug.getPss().toInt() / 1024, auto = false
                    ))
                    if (!completed.outcome.accepted) {
                        assStore.markFailed(mediaId, sourceHash)
                        return@withModel Result.Rejected(completed)
                    }

                    val timeline = LyricsTimeline.fromLyrics(completed.outcome.lyrics, key.durMs)
                    val meta = AssMeta(
                        songId = key.id,
                        title = key.title,
                        artist = key.artist,
                        durationMs = key.durMs,
                        origin = AssOrigin.WHISPER.tag,
                        provider = sourceLyrics.source.baseSource(),
                        lang = completed.language,
                        textHash = sourceHash,
                        gen = ASS_GEN_VERSION,
                        createdMs = System.currentTimeMillis(),
                        confidence = completed.outcome.confidence
                    )
                    val assText = AssWriter.write(AssBuilder.build(timeline, meta))
                    if (!assStore.write(mediaId, assText)) {
                        return@withModel Result.Failure("Couldn't save the generated ASS lyrics.")
                    }
                    assStore.clearFailed(mediaId)
                    val fromDisk = assStore.read(mediaId)
                        ?: return@withModel Result.Failure("The generated ASS file could not be read back.")
                    val shown = AssParser.timeline(fromDisk).toLyrics(WHISPER_PREFIX + sourceLyrics.source.baseSource())
                    Result.Success(shown, completed)
                }
            }
        } catch (e: CancellationException) {
            Result.Cancelled
        } catch (e: Exception) {
            Result.Failure("Whisper alignment failed: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun newAligner(
        lyrics: Lyrics,
        key: SongKey,
        engine: AsrEngine,
        job: kotlinx.coroutines.Job?,
        onStatus: (String) -> Unit
    ): WhisperAligner = WhisperAligner(
        lyrics = lyrics,
        durMs = key.durMs,
        engine = engine,
        isCancelled = { job?.isActive == false },
        onProgress = { done, total -> onStatus("Timing words… $done / $total audio sections") }
    )

    /** Feed stereo 44.1 kHz stem PCM into the 16 kHz streaming resampler. */
    private suspend fun feedStem(file: File, aligner: WhisperAligner): AlignRun {
        val source = openStem(file)
        try {
            val resampler = Resample16k.blocks(44_100) { block, n -> for (i in 0 until n) aligner.feed(block[i]) }
            val buffer = ShortArray(4096 * 2)
            val mono = FloatArray(4096)
            while (true) {
                currentCoroutineContext().ensureActive()
                val frames = source.read(buffer, 4096)
                if (frames <= 0) break
                for (i in 0 until frames) mono[i] = (buffer[i * 2].toInt() + buffer[i * 2 + 1].toInt()) / 65_536f
                resampler.add(mono, frames)
            }
            if (resampler.produced < 16_000L * 5L) throw IOException("vocal stem is too short")
            resampler.finish() // flush the resampler's filter tail into the aligner
            return aligner.finish()
        } finally {
            source.close()
        }
    }

    /** Decode the original track with MediaCodec; no full-song PCM buffer is allocated. */
    private suspend fun feedSong(context: Context, uri: Uri, aligner: WhisperAligner): AlignRun {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            var selectedTrack = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                if (format.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    selectedTrack = i
                    inputFormat = format
                    break
                }
            }
            if (selectedTrack < 0 || inputFormat == null) throw IOException("no decodable audio track")
            extractor.selectTrack(selectedTrack)
            codec = MediaCodec.createDecoderByType(inputFormat.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(inputFormat, null, null, 0)
            codec.start()

            val info = MediaCodec.BufferInfo()
            var sampleRate = inputFormat.getIntegerOrNull(MediaFormat.KEY_SAMPLE_RATE) ?: 44_100
            var channels = inputFormat.getIntegerOrNull(MediaFormat.KEY_CHANNEL_COUNT) ?: 2
            var pcmFloat = false
            var resampler: Resample16k? = null
            var monoBlock = FloatArray(4096)                 // reused for every decoder buffer
            var inputDone = false
            var outputDone = false
            var drainGuard = 0

            while (!outputDone) {
                currentCoroutineContext().ensureActive()
                if (!inputDone) {
                    val inputIndex = codec.dequeueInputBuffer(5_000)
                    if (inputIndex >= 0) {
                        val inputBuffer = codec.getInputBuffer(inputIndex) ?: throw IOException("decoder input buffer unavailable")
                        inputBuffer.clear()
                        val count = extractor.readSampleData(inputBuffer, 0)
                        if (count < 0) {
                            codec.queueInputBuffer(inputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inputIndex, 0, count, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                val outputIndex = codec.dequeueOutputBuffer(info, 5_000)
                when {
                    outputIndex >= 0 -> {
                        if (info.size > 0) {
                            val output = codec.getOutputBuffer(outputIndex)?.order(ByteOrder.nativeOrder())
                                ?: throw IOException("decoder output buffer unavailable")
                            val bytesPerSample = if (pcmFloat) 4 else 2
                            val channelCount = channels.coerceAtLeast(1)
                            val frameCount = info.size / (bytesPerSample * channelCount)
                            val stream = resampler ?: Resample16k.blocks(sampleRate) { block, n -> for (i in 0 until n) aligner.feed(block[i]) }
                                .also { resampler = it }
                            if (monoBlock.size < frameCount) monoBlock = FloatArray(frameCount)
                            for (frame in 0 until frameCount) {
                                val offset = info.offset + frame * channelCount * bytesPerSample
                                var mono = 0f
                                for (channel in 0 until channelCount) {
                                    val sample = if (pcmFloat) output.getFloat(offset + channel * 4)
                                    else output.getShort(offset + channel * 2) / 32768f
                                    mono += sample
                                }
                                monoBlock[frame] = mono / channelCount
                            }
                            stream.add(monoBlock, frameCount)
                        }
                        codec.releaseOutputBuffer(outputIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                    outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val format = codec.outputFormat
                        sampleRate = format.getIntegerOrNull(MediaFormat.KEY_SAMPLE_RATE) ?: sampleRate
                        channels = format.getIntegerOrNull(MediaFormat.KEY_CHANNEL_COUNT) ?: channels
                        pcmFloat = format.getIntegerOrNull(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                        // A decoder may only reveal its real output format after configuration. Do not resample old-format frames.
                        if (resampler == null && sampleRate <= 0) throw IOException("invalid decoded sample rate")
                    }
                    outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (inputDone && ++drainGuard > 500) throw IOException("audio decoder stalled before end of stream")
                    }
                }
            }
            if ((resampler?.produced ?: 0L) < 16_000L * 5L) throw IOException("audio is too short")
            resampler?.finish()
            currentCoroutineContext().ensureActive()
            return aligner.finish()
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun MediaFormat.getIntegerOrNull(key: String): Int? =
        if (containsKey(key)) runCatching { getInteger(key) }.getOrNull() else null
}
