package com.khaas.player.lyrics

import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Pure Kotlin (no Android types): streams 16 kHz mono audio through overlapping 30-second windows,
 * skips irrelevant/silent windows, and maps Whisper's recognised words back onto existing lyrics.
 * Android supplies the decoder and native Whisper engine.
 */
fun interface AsrEngine {
    fun transcribe(pcm: FloatArray, lang: String, prompt: String): String?
}

/** A bounded-memory slicer: only one 30-second window is retained at a time. */
class WindowSlicer(
    private val rate: Int = 16_000,
    lenMs: Int = 30_000,
    overlapMs: Int = 5_000,
    private val onWindow: (startMs: Long, pcm: FloatArray) -> Unit
) {
    private val len = rate * lenMs / 1000
    private val overlap = rate * overlapMs / 1000
    private val buf = FloatArray(len)
    private var n = 0
    private var startSample = 0L
    private var fresh = 0

    init {
        require(rate > 0)
        require(lenMs > 0)
        require(overlapMs >= 0 && overlapMs < lenMs)
        require(len > 0)
    }

    fun add(x: Float) {
        if (n >= len) error("window buffer overflow")
        buf[n++] = x
        fresh++
        if (n == len) emit()
    }

    private fun emit() {
        if (n <= 0) return
        onWindow(startSample * 1000L / rate, buf.copyOf(n))
        if (n == len) {
            System.arraycopy(buf, len - overlap, buf, 0, overlap)
            startSample += (len - overlap).toLong()
            n = overlap
            fresh = 0
        } else {
            fresh = 0
        }
    }

    /** Emits the final short window only when it adds at least one second of new audio. */
    fun finish() {
        if (fresh >= rate && n >= rate) emit()
        n = 0
        fresh = 0
    }
}

object Loudness {
    /** RMS level in dB relative to full scale; silence is approximately -100 dB. */
    fun rmsDb(x: FloatArray): Float {
        if (x.isEmpty()) return -100f
        var sum = 0.0
        for (v in x) sum += v.toDouble() * v
        val rms = sqrt(sum / x.size)
        return if (rms < 1e-7) -100f else (20.0 * log10(rms)).toFloat()
    }
}

/** Determines which windows are worth sending to Whisper. */
object WindowGate {
    fun spans(l: Lyrics, maxLineMs: Long = 12_000L, padMs: Long = 2_000L): List<LongRange> {
        if (!l.synced) return emptyList()
        val out = ArrayList<LongRange>()
        for ((i, line) in l.lines.withIndex()) {
            if (line.text.isBlank()) continue
            val next = l.lines.getOrNull(i + 1)?.timeMs ?: Long.MAX_VALUE
            val end = min(next, line.timeMs + maxLineMs)
            out += (line.timeMs - padMs).coerceAtLeast(0L)..(end + padMs)
        }
        return out
    }

    fun overlaps(spans: List<LongRange>, fromMs: Long, toMs: Long): Boolean {
        for (span in spans) {
            if (span.first > toMs) return false
            if (span.last >= fromMs) return true
        }
        return false
    }

    fun worth(
        spans: List<LongRange>,
        synced: Boolean,
        startMs: Long,
        pcm: FloatArray,
        minDb: Float = -58f
    ): Boolean {
        if (pcm.size < 16_000) return false
        if (Loudness.rmsDb(pcm) < minDb) return false
        if (!synced) return true
        val endMs = startMs + pcm.size * 1000L / 16_000L
        return overlaps(spans, startMs, endMs)
    }
}

class AlignRun(
    val outcome: AlignOutcome,
    val windowsSent: Int,
    val windowsSkipped: Int,
    val heardWords: Int,
    val language: String,
    val elapsedMs: Long
)

/**
 * A single-song streaming alignment. Feed every 16 kHz mono sample, in any chunk size, then call [finish].
 * The caller must run this on a background dispatcher. Cancellation is checked between windows and by the
 * native engine while a transcription is in progress.
 */
class WhisperAligner(
    private val lyrics: Lyrics,
    private val durMs: Long,
    private val engine: AsrEngine,
    private val isCancelled: () -> Boolean = { false },
    private val onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    private val now: () -> Long = System::currentTimeMillis
) {
    private val lang = WhisperLang.hint(lyrics)
    private val spans = WindowGate.spans(lyrics)
    private val chunks = ArrayList<WChunk>()
    private var sent = 0
    private var skipped = 0
    private var seen = 0
    private val startedAt = now()
    private val totalWindows = if (durMs <= 0L) 0 else max(1, ((durMs - 5_000L + 24_999L) / 25_000L).toInt())
    private val slicer = WindowSlicer { startMs, pcm -> processWindow(startMs, pcm) }

    fun feed(sample: Float) = slicer.add(sample)

    private fun processWindow(startMs: Long, pcm: FloatArray) {
        if (isCancelled()) throw CancellationException("alignment cancelled")
        seen++
        val endMs = startMs + pcm.size * 1000L / 16_000L
        if (!WindowGate.worth(spans, lyrics.synced, startMs, pcm)) {
            skipped++
            onProgress(seen, max(totalWindows, seen))
            return
        }
        boost(pcm)
        val output = engine.transcribe(pcm, lang, WhisperLang.prompt(lyrics, startMs, endMs))
            ?: throw CancellationException("alignment cancelled")
        chunks += WhisperOut.parse(output, startMs, endMs)
        sent++
        onProgress(seen, max(totalWindows, seen))
    }

    /** Raises quiet vocal stems by at most 12 dB, with a hard peak ceiling to avoid clipping. */
    private fun boost(pcm: FloatArray) {
        val db = Loudness.rmsDb(pcm)
        if (db >= -24f) return
        var peak = 0f
        for (sample in pcm) peak = max(peak, kotlin.math.abs(sample))
        if (peak < 1e-4f) return
        val gain = min(min(Math.pow(10.0, (-24.0 - db) / 20.0).toFloat(), 3.98f), 0.95f / peak)
        if (gain <= 1.05f) return
        for (i in pcm.indices) pcm[i] *= gain
    }

    fun finish(): AlignRun {
        slicer.finish()
        if (isCancelled()) throw CancellationException("alignment cancelled")
        val heard = ChunkMerge.merge(chunks)
        val outcome = LyricMatch.align(lyrics, heard, durMs)
        val detectedLanguage = chunks.firstNotNullOfOrNull { it.lang } ?: lang
        return AlignRun(outcome, sent, skipped, heard.size, detectedLanguage, now() - startedAt)
    }
}
