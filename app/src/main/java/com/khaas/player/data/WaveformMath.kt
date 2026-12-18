package com.khaas.player.data

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt

/** Pure maths for the waveform seek bar (JVM-testable). */
object WaveformMath {
    const val BUCKETS = 160

    class Accumulator(private val totalUs: Long, val buckets: Int = BUCKETS) {
        private val peak = FloatArray(buckets)
        private val sumSq = DoubleArray(buckets)
        private val cnt = IntArray(buckets)

        fun add(timeUs: Long, amp: Float) {
            if (totalUs <= 0L) return
            val b = ((timeUs.toDouble() / totalUs) * buckets).toInt().coerceIn(0, buckets - 1)
            val a = abs(amp).coerceIn(0f, 1f)
            if (a > peak[b]) peak[b] = a
            sumSq[b] += (a * a).toDouble(); cnt[b]++
        }

        fun finish(): FloatArray {
            val raw = FloatArray(buckets) { i -> if (cnt[i] == 0) -1f else 0.6f * sqrt(sumSq[i] / cnt[i]).toFloat() + 0.4f * peak[i] }
            var last = 0f
            for (i in raw.indices) { if (raw[i] < 0f) raw[i] = last else last = raw[i] }
            for (i in raw.indices.reversed()) { if (raw[i] < 0f) raw[i] = last else last = raw[i] }
            return normalise(raw)
        }
    }

    fun normalise(raw: FloatArray): FloatArray {
        if (raw.isEmpty()) return raw
        val sorted = raw.sortedArray()
        val p95 = sorted[((sorted.size - 1) * 0.95f).toInt()].coerceAtLeast(1e-4f)
        return FloatArray(raw.size) { (raw[it] / p95).coerceIn(0f, 1f).pow(0.8f) }
    }

    fun encode(bars: FloatArray): ByteArray {
        val out = ByteArray(bars.size + 1)
        out[0] = 1
        for (i in bars.indices) out[i + 1] = (bars[i].coerceIn(0f, 1f) * 255f + 0.5f).toInt().toByte()
        return out
    }

    fun decode(bytes: ByteArray): FloatArray? {
        if (bytes.size < 2 || bytes[0].toInt() != 1) return null
        return FloatArray(bytes.size - 1) { (bytes[it + 1].toInt() and 0xFF) / 255f }
    }
}
