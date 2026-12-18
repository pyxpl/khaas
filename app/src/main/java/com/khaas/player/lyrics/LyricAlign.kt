package com.khaas.player.lyrics

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min

/**
 * Pure Kotlin (no Android types, unit-tested on the JVM): word alignment from the song's own audio, with no model.
 *
 * Idea: line-synced lyrics tell us when each line starts, and [WordGuess] spreads the words of a line evenly over it. The audio
 * knows better: the voice stops for a moment between words and starts again with a rise in loudness. This file looks at a
 * loudness envelope (one value per 10 ms, in the voice band) and moves every word boundary to the nearest real dip / onset, never
 * far from the even guess, and trims where a line really starts and stops. Where the audio gives no clear evidence (flat, very
 * loud mix, no vocals) the even guess is kept, so the result is never worse than the plain estimate by much.
 *
 * The result is still an ESTIMATE (source starts with [ALIGNED_PREFIX]): it is never written to a file on its own.
 */

/** Loudness of the voice band over time. [db] has one value per [hopMs] milliseconds (about -100 = silence, 0 = full scale). */
class AudioEnvelope(val hopMs: Int, val db: FloatArray) {
    val size: Int get() = db.size
    fun frame(ms: Long): Int = (ms / hopMs).toInt().coerceIn(0, max(0, db.size - 1))
    fun timeMs(frame: Int): Long = frame.toLong() * hopMs

    /** One byte per frame (0..255 maps -100..0 dB): about 24 KB for a four-minute song. */
    fun encode(): ByteArray {
        val out = ByteArray(db.size + 2)
        out[0] = 'E'.code.toByte(); out[1] = hopMs.toByte()
        for (i in db.indices) out[i + 2] = (((db[i] + 100f) / 100f * 255f).toInt().coerceIn(0, 255)).toByte()
        return out
    }

    companion object {
        fun decode(b: ByteArray): AudioEnvelope? {
            if (b.size < 10 || b[0] != 'E'.code.toByte()) return null
            val hop = b[1].toInt() and 0xFF
            if (hop < 1) return null
            return AudioEnvelope(hop, FloatArray(b.size - 2) { (b[it + 2].toInt() and 0xFF) / 255f * 100f - 100f })
        }
    }
}

/** Turns decoded mono samples into an [AudioEnvelope]: band-pass (about 180 Hz to 3.2 kHz, where voices live), then RMS per hop. */
class EnvelopeBuilder(private val sampleRate: Int, private val hopMs: Int = 10) {
    private val hopLen = max(1, sampleRate * hopMs / 1000)
    private val dt = 1.0 / sampleRate
    private val hpA = run { val rc = 1.0 / (2 * PI * 180.0); rc / (rc + dt) }.toFloat()
    private val lpA = run { val rc = 1.0 / (2 * PI * 3200.0); dt / (rc + dt) }.toFloat()
    private var xPrev = 0f; private var hp = 0f; private var l1 = 0f; private var l2 = 0f
    private var sum = 0.0; private var n = 0
    private var buf = FloatArray(4096); private var count = 0

    fun add(x: Float) {
        hp = hpA * (hp + x - xPrev); xPrev = x
        l1 += lpA * (hp - l1); l2 += lpA * (l1 - l2)
        sum += (l2 * l2).toDouble()
        if (++n >= hopLen) { push(sum / n); sum = 0.0; n = 0 }
    }

    private fun push(meanSq: Double) {
        if (count == buf.size) buf = buf.copyOf(buf.size * 2)
        buf[count++] = (10.0 * log10(meanSq + 1e-10)).toFloat().coerceIn(-100f, 0f)
    }

    private val nativeState = DoubleArray(8)
    private var hops = DoubleArray(0)

    /**
     * Feeds one decoded PCM buffer (16-bit or float, [frames] frames from [offset] of a direct buffer) through the Rust copy of
     * [add] and writes the peak of frames 0, 8, 16, ... to [peaks]. Returns false, with nothing changed, when the native code is
     * not available; the caller then loops over the frames itself and calls [add].
     */
    fun addBlock(pcm: java.nio.ByteBuffer, offset: Int, frames: Int, channels: Int, floatPcm: Boolean, peaks: FloatArray): Boolean {
        val need = (n + frames) / hopLen + 1
        if (hops.size < need) hops = DoubleArray(need)
        nativeState[0] = hpA.toDouble(); nativeState[1] = lpA.toDouble(); nativeState[2] = xPrev.toDouble()
        nativeState[3] = hp.toDouble(); nativeState[4] = l1.toDouble(); nativeState[5] = l2.toDouble()
        nativeState[6] = sum; nativeState[7] = n.toDouble()
        val got = com.khaas.player.nativecore.KhaasCore.analyze(pcm, offset, frames, channels, floatPcm, nativeState, hopLen, hops, peaks)
        if (got < 0) return false
        xPrev = nativeState[2].toFloat(); hp = nativeState[3].toFloat(); l1 = nativeState[4].toFloat(); l2 = nativeState[5].toFloat()
        sum = nativeState[6]; n = nativeState[7].toInt()
        for (i in 0 until got) push(hops[i])
        return true
    }

    fun finish(): AudioEnvelope = AudioEnvelope(hopMs, buf.copyOf(count))
}

object LyricAlign {
    private const val MIN_WORD_MS = 60L
    private const val BREATH_MS = 120L
    private const val MIN_CONTRAST_DB = 6f

    /**
     * Refines the words of an estimated lyric ([guessed], from [WordGuess]) with the audio. Lines without usable evidence are returned
     * unchanged. Line times (what the reader scrolls on) never move; only the words inside a line and where it ends.
     */
    fun refine(guessed: Lyrics, env: AudioEnvelope): Lyrics {
        if (env.size < 20) return guessed
        val sm = smooth(env.db)
        val lines = guessed.lines
        val out = ArrayList<LyricLine>(lines.size)
        var prevEnd = 0L
        for ((i, ln) in lines.withIndex()) {
            val ws = ln.words
            if (ws.isNullOrEmpty() || ln.endMs == null) { out += ln; continue }
            val nextStart = lines.getOrNull(i + 1)?.timeMs ?: Long.MAX_VALUE
            val r = refineLine(ln, ws, ln.endMs, nextStart, prevEnd, env, sm) ?: ln
            out += r
            prevEnd = r.endMs ?: prevEnd
        }
        return guessed.copy(lines = out, source = ALIGNED_PREFIX + guessed.source.removePrefix(GUESS_PREFIX))
    }

    private fun smooth(db: FloatArray): FloatArray {
        val o = FloatArray(db.size)
        for (i in db.indices) o[i] = (db[max(0, i - 1)] + db[i] * 2f + db[min(db.size - 1, i + 1)]) / 4f
        return o
    }

    private fun refineLine(
        ln: LyricLine, ws: List<LyricWord>, end0: Long, nextStart: Long, prevEnd: Long, env: AudioEnvelope, sm: FloatArray
    ): LyricLine? {
        val hop = env.hopMs
        val start0 = ws.first().startMs
        // how loud is singing here compared with silence around it
        val a = env.frame(start0 - 400); val b = env.frame(min(end0 + 400, nextStart))
        if (b - a < 8) return null
        val sorted = sm.copyOfRange(a, b + 1).also { it.sort() }
        val floor = sorted[(sorted.size * 0.15f).toInt()]
        val peak = sorted[min(sorted.size - 1, (sorted.size * 0.90f).toInt())]
        val range = peak - floor
        if (range < MIN_CONTRAST_DB) return null
        val thr = floor + 0.35f * range
        fun voiced(f: Int, frames: Int): Boolean { for (k in 0 until frames) if (sm[min(sm.size - 1, f + k)] < thr) return false; return true }
        val hold = max(2, 60 / hop)

        // where the voice really starts: first stable voiced frame near the stamped start (at most 250 ms earlier, 450 ms later)
        var start1 = start0
        run {
            val f0 = env.frame(max(prevEnd, start0 - 250)); val f1 = env.frame(start0 + 450)
            for (f in f0..f1) if (voiced(f, hold)) { start1 = max(env.timeMs(f), prevEnd); return@run }
        }
        // where it really ends: the last voiced frame, searched back from just before the next line (but no more than 1.5 s past the guess)
        val limit = min(min(nextStart - BREATH_MS, end0 + 1500L), env.timeMs(sm.size - 1))
        var end1 = end0
        run {
            var f = env.frame(limit)
            val lowest = env.frame(end0 - 600)
            while (f >= lowest) {
                if (voiced(max(0, f - hold + 1), hold)) {
                    val cand = env.timeMs(f) + hop
                    // extending past the guess is only trusted when the voice never dipped in between (a held note)
                    var held = true
                    if (cand > end0) { for (g in env.frame(end0)..f) if (sm[g] < thr) { held = false; break } }
                    end1 = if (cand > end0 && !held) end0 else cand
                    return@run
                }
                f--
            }
        }
        if (end1 - start1 < 300L || end1 <= start1) { start1 = start0; end1 = end0 }
        val n = ws.size
        val starts = LongArray(n)
        starts[0] = start1
        if (n > 1) {
            // even prior over [start1, end1], weighted like the guess (each word keeps its share of the line)
            val wt = DoubleArray(n) { max(1L, (ws[it].endMs ?: ws.getOrNull(it + 1)?.startMs ?: end0) - ws[it].startMs).toDouble() }
            val tot = wt.sum()
            val prior = LongArray(n)
            var acc = 0.0
            for (k in 0 until n) { prior[k] = start1 + ((end1 - start1) * acc / tot).toLong(); acc += wt[k] }
            val chosen = chooseBoundaries(prior, start1, end1, sm, hop, range, env)
            for (k in 1 until n) starts[k] = chosen[k]
        }
        val words = ArrayList<LyricWord>(n)
        for (k in 0 until n) {
            val e = if (k + 1 < n) starts[k + 1] else end1
            words += ws[k].copy(startMs = starts[k], endMs = max(e, starts[k] + 40L))
        }
        return ln.copy(words = words, endMs = end1)
    }

    /** Viterbi over the n-1 inner boundaries: evidence from the audio, a pull towards the even prior, words keep a minimum length. */
    private fun chooseBoundaries(prior: LongArray, start: Long, end: Long, sm: FloatArray, hop: Int, range: Float, env: AudioEnvelope): LongArray {
        val n = prior.size
        val cand = ArrayList<IntArray>(n)          // candidate frames per boundary (index 0 unused)
        val cost = ArrayList<DoubleArray>(n)
        cand += IntArray(0); cost += DoubleArray(0)
        for (k in 1 until n) {
            val before = prior[k] - prior[k - 1]; val after = (if (k + 1 < n) prior[k + 1] else end) - prior[k]
            val w = max(40L, min(280L, (0.4 * min(before, after)).toLong()))
            val f0 = env.frame(prior[k] - w); val f1 = env.frame(prior[k] + w)
            val frames = IntArray(f1 - f0 + 1) { f0 + it }
            val c = DoubleArray(frames.size) { j ->
                val f = frames[j]
                val dip = dipDepth(sm, f, 6) / range
                val onset = max(0f, sm[min(sm.size - 1, f + 3)] - sm[max(0, f - 1)]) / range
                val e = (dip + 0.7f * onset).coerceIn(0f, 1f)
                val d = (env.timeMs(f) - prior[k]).toDouble() / w
                -2.0 * e + 1.2 * d * d
            }
            cand += frames; cost += c
        }
        val minF = max(1, (MIN_WORD_MS / hop).toInt())
        val best = ArrayList<DoubleArray>(); val from = ArrayList<IntArray>()
        best += DoubleArray(0); from += IntArray(0)
        for (k in 1 until n) {
            val fr = cand[k]
            val bk = DoubleArray(fr.size) { Double.MAX_VALUE }; val pk = IntArray(fr.size) { -1 }
            for (j in fr.indices) {
                if (k == 1) {
                    if (env.timeMs(fr[j]) - start >= MIN_WORD_MS) { bk[j] = cost[k][j] }
                } else {
                    val pf = cand[k - 1]; val pb = best[k - 1]
                    for (q in pf.indices) {
                        if (pb[q] == Double.MAX_VALUE || fr[j] - pf[q] < minF) continue
                        val v = pb[q] + cost[k][j]
                        if (v < bk[j]) { bk[j] = v; pk[j] = q }
                    }
                }
            }
            best += bk; from += pk
        }
        val res = LongArray(n)
        // last boundary must leave room for the last word
        var j = -1; var bv = Double.MAX_VALUE
        for (q in cand[n - 1].indices) if (best[n - 1][q] < bv && end - env.timeMs(cand[n - 1][q]) >= MIN_WORD_MS) { bv = best[n - 1][q]; j = q }
        if (j < 0) { for (k in 1 until n) res[k] = prior[k]; return res }   // constraints impossible: keep the even guess
        for (k in n - 1 downTo 1) {
            res[k] = env.timeMs(cand[k][j])
            if (k > 1) j = from[k][j]
        }
        return res
    }

    /** How far frame [f] lies below the louder of the two sides around it (dB): a gap between two words is deep, a held note is 0. */
    private fun dipDepth(sm: FloatArray, f: Int, w: Int): Float {
        var l = -100f; var r = -100f
        for (k in 2..w) { l = max(l, sm[max(0, f - k)]); r = max(r, sm[min(sm.size - 1, f + k)]) }
        return max(0f, min(l, r) - sm[f])
    }
}
