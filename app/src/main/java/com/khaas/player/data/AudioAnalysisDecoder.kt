package com.khaas.player.data

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.khaas.player.lyrics.AudioEnvelope
import com.khaas.player.lyrics.EnvelopeBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext

/**
 * Shares the one MediaCodec pass used to build the waveform and the line-alignment envelope.
 * The first feature that requests either cache writes both, so opening the other feature later
 * does not decode the complete audio file a second time.
 */
internal object AudioAnalysisDecoder {
    val gate = Mutex()

    data class Result(val waveform: FloatArray?, val envelope: AudioEnvelope?)

    suspend fun decode(ctx: Context, uri: Uri, durationMs: Long): Result? {
        if (durationMs <= 0L) return null
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(ctx, uri, null)
            var track = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val candidate = extractor.getTrackFormat(i)
                if (candidate.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    track = i
                    format = candidate
                    break
                }
            }
            if (track < 0 || format == null) return null
            extractor.selectTrack(track)
            val totalUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION)
                else durationMs * 1_000L
            val waveform = WaveformMath.Accumulator(totalUs.coerceAtLeast(1L))
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(format, null, null, 0)
            codec.start()

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44_100
            var channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 2
            var floatPcm = false
            var envelopeBuilder: EnvelopeBuilder? = null
            var sampledPeaks = FloatArray(0)
            var guard = 0
            while (!outputDone && coroutineContext.isActive) {
                if (!inputDone) {
                    val inputIndex = codec.dequeueInputBuffer(5_000)
                    if (inputIndex >= 0) {
                        val input = codec.getInputBuffer(inputIndex) ?: throw IllegalStateException("decoder input buffer unavailable")
                        val bytes = extractor.readSampleData(input, 0)
                        if (bytes < 0) {
                            codec.queueInputBuffer(inputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inputIndex, 0, bytes, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                val outputIndex = codec.dequeueOutputBuffer(info, 5_000)
                when {
                    outputIndex >= 0 -> {
                        if (info.size > 0) {
                            val output = codec.getOutputBuffer(outputIndex)?.order(ByteOrder.nativeOrder())
                                ?: throw IllegalStateException("decoder output buffer unavailable")
                            val bytesPerSample = if (floatPcm) 4 else 2
                            val channelCount = channels.coerceAtLeast(1)
                            val frames = info.size / (bytesPerSample * channelCount)
                            val builder = envelopeBuilder ?: EnvelopeBuilder(sampleRate.coerceAtLeast(1)).also { envelopeBuilder = it }
                            var frame = 0
                            // Rust runs the per-frame loop for the whole buffer; if it is unavailable the Kotlin loop below does the same.
                            if (output.isDirect && frames > 0) {
                                if (sampledPeaks.size < (frames + 7) / 8) sampledPeaks = FloatArray((frames + 7) / 8)
                                if (builder.addBlock(output, info.offset, frames, channelCount, floatPcm, sampledPeaks)) {
                                    for (k in 0 until (frames + 7) / 8) {
                                        waveform.add(info.presentationTimeUs + (k * 8) * 1_000_000L / sampleRate.coerceAtLeast(1), sampledPeaks[k])
                                    }
                                    frame = frames
                                }
                            }
                            while (frame < frames) {
                                val offset = info.offset + frame * channelCount * bytesPerSample
                                var peak = 0f
                                var mono = 0f
                                for (channel in 0 until channelCount) {
                                    val sample = if (floatPcm) output.getFloat(offset + channel * 4)
                                        else output.getShort(offset + channel * 2) / 32768f
                                    val absolute = kotlin.math.abs(sample)
                                    if (absolute > peak) peak = absolute
                                    mono += sample
                                }
                                // Envelope uses every decoded frame; waveform deliberately samples every eighth frame.
                                builder.add(mono / channelCount)
                                if (frame % 8 == 0) {
                                    waveform.add(info.presentationTimeUs + frame * 1_000_000L / sampleRate.coerceAtLeast(1), peak)
                                }
                                frame++
                            }
                        }
                        codec.releaseOutputBuffer(outputIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                    outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outputFormat = codec.outputFormat
                        if (outputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sampleRate = outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        if (outputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channels = outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        floatPcm = outputFormat.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            outputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    }
                    outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (inputDone && ++guard > 400) outputDone = true
                    }
                }
            }
            if (!coroutineContext.isActive) return null
            return Result(waveform.finish(), envelopeBuilder?.finish()?.takeIf { it.size >= 20 })
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    suspend fun save(ctx: Context, id: Long, durationMs: Long, result: Result) = withContext(Dispatchers.IO) {
        result.waveform?.let { bars ->
            runCatching {
                val key = "${id}_${durationMs / 1000}_${WaveformMath.BUCKETS}"
                val dir = File(ctx.filesDir, "waves").also { it.mkdirs() }
                File(dir, "$key.wf").writeBytes(WaveformMath.encode(bars))
            }
        }
        result.envelope?.let { envelope ->
            runCatching {
                val dir = File(ctx.filesDir, "envs").also { it.mkdirs() }
                File(dir, "v2m_${id}_${durationMs / 1000}.env").writeBytes(envelope.encode())
            }
        }
    }
}
