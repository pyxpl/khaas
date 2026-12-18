package com.khaas.player

import com.khaas.player.lyrics.Resample16k
import org.junit.Assert.*
import org.junit.Test
import java.util.Random
import kotlin.math.*

/** The polyphase resampler must give the same numbers as the direct windowed-sinc formula it replaced. */
class Resample16kTests {
    /** The old per-sample formula, kept here as the reference (away from the two ends of the signal). */
    private fun reference(x: FloatArray, rate: Int, k: Int): Float {
        val pos = k * (rate / 16_000.0)
        val cutoff = min(1.0, 16_000.0 / rate) * 0.94
        val c = floor(pos).toInt()
        var acc = 0.0; var norm = 0.0
        for (i in c - 15..c + 16) {
            val d = i - pos
            val h = (if (abs(d) < 1e-9) cutoff else sin(PI * cutoff * d) / (PI * d)) * (0.5 + 0.5 * cos(PI * d / 17))
            acc += x[i] * h; norm += h
        }
        return (acc / norm).toFloat()
    }

    @Test fun matchesTheReferenceFormula() {
        val r = Random(5)
        for (rate in intArrayOf(8_000, 22_050, 44_100, 48_000, 96_000)) {
            val x = FloatArray(rate) { r.nextFloat() - 0.5f }
            val out = Resample16k(rate).let { it.add(x); it.finish() }
            assertEquals(16_000.0, out.size.toDouble(), 2.0)
            for (k in 100 until 15_900) assertEquals("$rate Hz, sample $k", reference(x, rate, k), out[k], 1e-4f)
        }
    }

    @Test fun blockAndSampleDeliveryAreIdentical() {
        val r = Random(9)
        val x = FloatArray(44_100) { r.nextFloat() - 0.5f }
        val whole = Resample16k(44_100).let { s -> for (v in x) s.add(v); s.finish() }
        val got = ArrayList<Float>()
        val blocks = Resample16k.blocks(44_100) { d, n -> for (i in 0 until n) got.add(d[i]) }
        blocks.add(x)
        blocks.finish()
        assertArrayEquals(whole, got.toFloatArray(), 0f)
        assertEquals(whole.size.toLong(), blocks.produced)
    }
}
