package com.khaas.player.data

import android.content.Context
import android.net.Uri
import com.khaas.player.lyrics.AudioEnvelope
import com.khaas.player.lyrics.EnvelopeBuilder
import com.khaas.player.stems.StemStore
import com.khaas.player.stems.openStem
import com.khaas.player.stems.vocalsFor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

/**
 * Voice-band loudness envelope of a song (10 ms steps, ~24 KB on disk), decoded once in the background and cached.
 * Only used to snap estimated word times to real gaps in the singing (see LyricAlign). Needs no model and no network.
 */
object EnvelopeRepo {
    private val gate = AudioAnalysisDecoder.gate
    // "s" = built from the separated voice (clean: the loudness is the singing), "m" = from the whole mix (instruments get in the way).
    // The two are cached apart, so splitting a song later makes the next alignment use the clean one.
    private fun file(ctx: Context, id: Long, durMs: Long, stem: Boolean) =
        File(File(ctx.filesDir, "envs"), "v2${if (stem) "s" else "m"}_${id}_${durMs / 1000}.env")

    fun peek(ctx: Context, id: Long, durMs: Long): AudioEnvelope? {
        val f = file(ctx, id, durMs, StemStore.vocalsFor(id) != null)
        if (!f.exists()) return null
        return runCatching { AudioEnvelope.decode(f.readBytes()) }.getOrNull()
    }

    suspend fun get(ctx: Context, id: Long, uri: String, durMs: Long): AudioEnvelope? {
        if (durMs <= 0L) return null
        return gate.withLock {
            val cachedEnvelope = withContext(Dispatchers.IO) { peek(ctx, id, durMs) }
            val cachedWaveform = withContext(Dispatchers.IO) { WaveformRepo.peek(ctx, id, durMs) }
            if (cachedEnvelope != null && cachedWaveform != null) return@withLock cachedEnvelope

            val stem = withContext(Dispatchers.IO) { StemStore.vocalsFor(id) }
            if (stem != null) {
                val voiceEnvelope = cachedEnvelope ?: withContext(Dispatchers.Default) { runCatching { decodeStem(stem) }.getOrNull() }
                if (cachedWaveform == null) {
                    // A stem envelope is preferable for alignment, but waveform still comes from the original mix.
                    val mix = withContext(Dispatchers.Default) { runCatching { AudioAnalysisDecoder.decode(ctx, Uri.parse(uri), durMs) }.getOrNull() }
                    if (mix != null) withContext(Dispatchers.IO) { AudioAnalysisDecoder.save(ctx, id, durMs, mix) }
                }
                if (voiceEnvelope != null && cachedEnvelope == null) {
                    withContext(Dispatchers.IO) { runCatching { file(ctx, id, durMs, true).apply { parentFile?.mkdirs() }.writeBytes(voiceEnvelope.encode()) } }
                }
                if (voiceEnvelope != null) return@withLock voiceEnvelope
            }

            val analysis = withContext(Dispatchers.Default) { runCatching { AudioAnalysisDecoder.decode(ctx, Uri.parse(uri), durMs) }.getOrNull() }
            if (analysis != null) withContext(Dispatchers.IO) { AudioAnalysisDecoder.save(ctx, id, durMs, analysis) }
            analysis?.envelope ?: cachedEnvelope
        }
    }

    /** Envelope of the separated voice (44.1 kHz stereo FLAC from the stem maker). */
    private suspend fun decodeStem(file: File): AudioEnvelope? {
        val src = openStem(file)
        try {
            val b = EnvelopeBuilder(44_100)
            val buf = ShortArray(8192 * 2)
            while (coroutineContext.isActive) {
                val n = src.read(buf, 8192)
                if (n <= 0) break
                for (i in 0 until n) b.add((buf[i * 2] + buf[i * 2 + 1]) / 65536f)
            }
            if (!coroutineContext.isActive) return null
            return b.finish().takeIf { it.size >= 20 }
        } finally { src.close() }
    }

}
