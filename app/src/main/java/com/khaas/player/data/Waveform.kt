package com.khaas.player.data

import android.content.Context
import android.net.Uri
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** Real waveform of a song, computed once in the background and cached on disk (~160 bytes per song). Runs only when the toggle is on. */
object WaveformRepo {
    private val mem = LruCache<String, FloatArray>(24)
    private val gate = AudioAnalysisDecoder.gate

    private fun key(id: Long, durMs: Long) = "${id}_${durMs / 1000}_${WaveformMath.BUCKETS}"

    fun peek(ctx: Context, id: Long, durMs: Long): FloatArray? {
        val k = key(id, durMs)
        mem.get(k)?.let { return it }
        val f = File(File(ctx.filesDir, "waves"), "$k.wf")
        if (!f.exists()) return null
        return runCatching { WaveformMath.decode(f.readBytes()) }.getOrNull()?.also { mem.put(k, it) }
    }

    suspend fun get(ctx: Context, id: Long, uri: String, durMs: Long): FloatArray? {
        withContext(Dispatchers.IO) { peek(ctx, id, durMs) }?.let { return it }
        if (durMs <= 0L) return null
        return gate.withLock {
            val cachedBars = withContext(Dispatchers.IO) { peek(ctx, id, durMs) }
            // Keep waveform and envelope as a pair: when an older install has only one cached artifact,
            // this decode creates just the missing counterpart during the same MediaCodec pass.
            val cachedEnvelope = withContext(Dispatchers.IO) { EnvelopeRepo.peek(ctx, id, durMs) }
            if (cachedBars != null && cachedEnvelope != null) return@withLock cachedBars
            val analysis = withContext(Dispatchers.Default) { runCatching { AudioAnalysisDecoder.decode(ctx, Uri.parse(uri), durMs) }.getOrNull() }
            if (analysis != null) withContext(Dispatchers.IO) { AudioAnalysisDecoder.save(ctx, id, durMs, analysis) }
            val bars = analysis?.waveform ?: cachedBars
            bars?.let { mem.put(key(id, durMs), it) }
            bars
        }
    }

}
