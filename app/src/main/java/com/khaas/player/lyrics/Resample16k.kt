package com.khaas.player.lyrics

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Receives one resampled value. A fun interface, so the Float is passed as a primitive (a plain lambda would box it). */
fun interface SampleSink { fun accept(x: Float) }

/** Receives a run of resampled values: [block] is reused, only the first [count] entries are valid during the call. */
fun interface BlockSink { fun accept(block: FloatArray, count: Int) }

/**
 * Pure Kotlin: streams mono samples at [srcRate] and collects them at 16 kHz (windowed-sinc low-pass, so nothing above 8 kHz
 * folds back into the voice band). Without a sink it collects output; with a sink it streams samples directly
 * and avoids retaining a full decoded song in memory.
 *
 * The filter is polyphase: for a whole-number rate ratio only a few fractional positions exist (160 for 44.1 kHz, 1 for
 * 48 kHz), so their weights are computed once and each output is just 32 multiply-adds. Positions are tracked as exact
 * fractions, so there is no drift over a long song.
 */
class Resample16k private constructor(
    private val srcRate: Int,
    private val dstRate: Int,
    private val sink: SampleSink?,
    private val blockSink: BlockSink?
) {
    constructor(srcRate: Int, dstRate: Int = 16_000, sink: SampleSink? = null) : this(srcRate, dstRate, sink, null)

    companion object {
        private const val MAX_PHASES = 2048      // every common audio rate needs at most 640
        private const val BLOCK = 1024
        /** Streams to [sink] in blocks. The last partial block is delivered by [finish]. */
        fun blocks(srcRate: Int, sink: BlockSink): Resample16k = Resample16k(srcRate, 16_000, null, sink)
        private tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)
    }

    init {
        require(srcRate > 0) { "source sample rate must be positive" }
        require(dstRate > 0) { "destination sample rate must be positive" }
    }

    private val up = dstRate / gcd(srcRate, dstRate)          // number of distinct fractional positions
    private val down = srcRate / gcd(srcRate, dstRate)
    private val cutoff = min(1.0, dstRate.toDouble() / srcRate) * 0.94   // relative to the source Nyquist, a little under the target Nyquist
    private val half = if (srcRate == dstRate) 0 else 16
    private val taps = 2 * half
    private val ring = FloatArray(4096)                         // power of two
    private val mask = ring.size - 1
    private val cached = half != 0 && up <= MAX_PHASES
    private val table = if (cached) DoubleArray(up * taps).also { for (p in 0 until up) weights(p, it, p * taps) }
        else DoubleArray(taps)
    private var total = 0L                                      // samples received
    private var index = 0L                                      // whole part of the next output's source position
    private var phase = 0                                       // fractional part, in 1/up
    private val block = if (blockSink != null) FloatArray(BLOCK) else null
    private var blockN = 0
    private var out = FloatArray(if (sink == null && blockSink == null) 1 shl 16 else 0); private var n = 0
    private var finished = false

    /** Number of output samples produced so far (including any still waiting in a partial block). */
    var produced = 0L
        private set

    /** Normalised Hann-windowed sinc weights for fractional position [p] / up, written to [dst] from [at]. */
    private fun weights(p: Int, dst: DoubleArray, at: Int) {
        val frac = p.toDouble() / up
        var norm = 0.0
        for (j in 0 until taps) {
            val d = (j - half + 1) - frac
            val w = 0.5 + 0.5 * cos(PI * d / (half + 1))      // Hann window over the taps
            val h = if (abs(d) < 1e-9) cutoff else sin(PI * cutoff * d) / (PI * d)
            dst[at + j] = h * w
            norm += h * w
        }
        if (norm > 1e-6) for (j in 0 until taps) dst[at + j] /= norm
    }

    fun add(x: Float) {
        check(!finished) { "resampler has already been finished" }
        push(x)
    }

    /** Block form of [add]. */
    fun add(samples: FloatArray, count: Int = samples.size) {
        check(!finished) { "resampler has already been finished" }
        for (i in 0 until count) push(samples[i])
    }

    private fun push(x: Float) {
        ring[(total and mask.toLong()).toInt()] = x
        total++
        while (index + half + 1 < total) {
            emit(if (half == 0) ring[(index and mask.toLong()).toInt()] else filter())
            val step = phase.toLong() + down
            index += step / up
            phase = (step % up).toInt()
        }
    }

    private fun filter(): Float {
        val at = if (cached) phase * taps else { weights(phase, table, 0); 0 }
        val first = index - half + 1
        var acc = 0.0
        if (first >= 0) {
            var r = (first and mask.toLong()).toInt()
            for (j in 0 until taps) { acc += ring[r] * table[at + j]; r = (r + 1) and mask }
            return acc.toFloat()
        }
        // the first few outputs have no samples before the start: renormalise over the taps that exist
        var norm = 0.0
        for (j in 0 until taps) {
            val i = first + j
            if (i < 0) continue
            acc += ring[(i and mask.toLong()).toInt()] * table[at + j]; norm += table[at + j]
        }
        return (if (norm > 1e-6) acc / norm else acc).toFloat()
    }

    private fun emit(value: Float) {
        produced++
        if (sink != null) { sink.accept(value); return }
        val b = block
        if (b != null) {
            b[blockN++] = value
            if (blockN == b.size) flushBlock()
            return
        }
        if (n == out.size) out = out.copyOf(out.size * 2)
        out[n++] = value
    }

    private fun flushBlock() {
        if (blockN == 0) return
        val count = blockN
        blockN = 0
        blockSink!!.accept(block!!, count)
    }

    /** Flush the finite filter tail once. In streaming mode the last samples go directly to the sink. */
    fun finish(): FloatArray {
        if (!finished) {
            finished = true
            repeat(half + 1) { push(0f) }
            flushBlock()
        }
        return if (sink == null && blockSink == null) out.copyOf(n) else FloatArray(0)
    }
}
