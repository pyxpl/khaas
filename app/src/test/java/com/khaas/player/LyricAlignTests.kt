package com.khaas.player

import com.khaas.player.lyrics.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

/** Pure-JVM tests for the audio word aligner (synthetic loudness envelopes, no audio files). */
class LyricAlignTests {
    /** One value per 10 ms: [voiced] ranges (ms) at -20 dB, everything else -70 dB. */
    private fun env(totalMs: Int, vararg voiced: LongRange): AudioEnvelope {
        val db = FloatArray(totalMs / 10) { i -> if (voiced.any { (i * 10L) in it }) -20f else -70f }
        return AudioEnvelope(10, db)
    }

    /** One line "a b c d" sung from 1.0 s to 3.0 s, words guessed evenly (500 ms each), then a second line. */
    private fun guessed(): Lyrics {
        val ws = listOf("a ", "b ", "c ", "d").mapIndexed { k, t -> LyricWord(1000L + k * 500L, t, 1500L + k * 500L) }
        return Lyrics(listOf(LyricLine(1000, "a b c d", words = ws, endMs = 3000), LyricLine(7000, "end")), true, GUESS_PREFIX + "LRCLIB")
    }

    @Test fun envelopeRoundTripsThroughBytes() {
        val e = AudioEnvelope(10, FloatArray(50) { -100f + it * 2f })
        val d = AudioEnvelope.decode(e.encode())!!
        assertEquals(10, d.hopMs); assertEquals(50, d.size)
        for (i in 0 until 50) assertEquals(e.db[i], d.db[i], 0.5f)
        assertNull(AudioEnvelope.decode(byteArrayOf(1, 2, 3)))
    }

    @Test fun wordBoundariesSnapToRealGaps() {
        val g = guessed()
        // real singing: 80 ms gaps centred at 1560, 2040 and 2540 ms (the even guess says 1500, 2000, 2500)
        val e = env(10_000, 1000L..1520L, 1600L..2000L, 2080L..2500L, 2580L..3000L)
        val r = LyricAlign.refine(g, e)
        assertTrue(r.source.startsWith(ALIGNED_PREFIX)); assertTrue(r.isGuess())
        val w = r.lines[0].words!!
        assertEquals(4, w.size)
        assertEquals(1560.0, w[1].startMs.toDouble(), 50.0); assertEquals(2040.0, w[2].startMs.toDouble(), 50.0); assertEquals(2540.0, w[3].startMs.toDouble(), 50.0)
        for (k in 1 until w.size) assertTrue(w[k].startMs > w[k - 1].startMs)
        assertEquals(1000L, r.lines[0].timeMs)                       // line times never move
        assertEquals(w[1].startMs, w[0].endMs ?: -1L)                // words stay contiguous
    }

    @Test fun flatAudioKeepsTheEvenGuess() {
        val g = guessed()
        val r = LyricAlign.refine(g, env(10_000))
        assertEquals(g.lines[0].words, r.lines[0].words)
    }

    @Test fun shortEnvelopeIsIgnored() {
        val g = guessed()
        assertSame(g, LyricAlign.refine(g, AudioEnvelope(10, FloatArray(5))))
    }

    @Test fun builderMakesLoudnessFromSamples() {
        val sr = 8000
        val b = EnvelopeBuilder(sr)
        for (i in 0 until sr) b.add(if (i < sr / 2) 0f else (Math.sin(2 * Math.PI * 800 * i / sr) * 0.5).toFloat())
        val e = b.finish()
        assertTrue(e.size in 99..101)
        assertTrue(e.db[20] < -60f); assertTrue(e.db[80] > -30f)
    }
}
