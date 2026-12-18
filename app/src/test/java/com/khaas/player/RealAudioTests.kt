package com.khaas.player

import com.khaas.player.lyrics.*
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * REAL speech (whisper.cpp's public-domain JFK sample, 11 s, 16 kHz mono) through the audio side of the pipeline: loudness gate, windows,
 * resampler. These tests do not run the Whisper model (that needs the 75 MB model file); they prove the audio plumbing on real signal.
 */
class RealAudioTests {
    private fun clip(): FloatArray {
        val b = javaClass.getResourceAsStream("/jfk.wav")!!.readBytes()
        val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        var p = 12
        while (p + 8 <= b.size) {
            val id = String(b, p, 4, Charsets.US_ASCII); val n = bb.getInt(p + 4)
            if (id == "data") { val out = FloatArray(n / 2); for (i in out.indices) out[i] = bb.getShort(p + 8 + i * 2) / 32768f; return out }
            p += 8 + n + (n and 1)
        }
        error("no data chunk")
    }

    @Test fun theClipIsRealSpeechOfTheExpectedLength() {
        val x = clip()
        assertEquals(176_000L, x.size.toLong())
        val db = Loudness.rmsDb(x)
        assertTrue("speech level $db dB", db in -45f..-10f)
    }

    @Test fun theGateSendsRealSpeechButNotSilenceOrAnInstrumentalGap() {
        val x = clip()
        val sung = Lyrics(listOf(LyricLine(500, "and so my fellow americans"), LyricLine(6000, "ask not what your country can do for you")), true, "x")
        val spans = WindowGate.spans(sung)
        assertTrue(WindowGate.worth(spans, true, 0, x))
        assertFalse(WindowGate.worth(spans, true, 0, FloatArray(x.size)))                          // digital silence
        assertFalse(WindowGate.worth(spans, true, 120_000, x))                                     // loud, but no lyric line is due there
        assertFalse(WindowGate.worth(spans, true, 0, FloatArray(x.size) { x[it] * 0.0005f }))      // far too quiet to hold singing
    }

    @Test fun theAlignerSendsExactlyTheRealWindowAndBoostsNothingLoudEnough() {
        val x = clip()
        val got = ArrayList<FloatArray>()
        val l = Lyrics(listOf(LyricLine(500, "and so my fellow americans")), true, "x")
        val a = WhisperAligner(l, 11_000, AsrEngine { pcm, _, _ -> got += pcm.copyOf(); "L\ten" })
        for (v in x) a.feed(v)
        val run = a.finish()
        assertEquals(1, run.windowsSent); assertEquals(0, run.windowsSkipped)
        assertEquals(x.size, got.single().size)
        var maxDiff = 0f; for (i in x.indices) maxDiff = maxOf(maxDiff, Math.abs(x[i] - got[0][i]))
        assertEquals(0f, maxDiff, 1e-6f)                                                           // loud enough: untouched
    }

    @Test fun aSeventySecondRealSignalIsCutIntoWindowsAtTwentyFiveSecondSteps() {
        val x = clip(); val starts = ArrayList<Long>(); val lens = ArrayList<Int>()
        val s = WindowSlicer { st, pcm -> starts += st; lens += pcm.size }
        var n = 0; while (n < 16_000 * 70) { s.add(x[n % x.size]); n++ }
        s.finish()
        assertEquals(listOf(0L, 25_000L, 50_000L), starts)
        assertEquals(16_000 * 30, lens[0]); assertEquals(16_000 * 30, lens[1]); assertEquals(16_000 * 20, lens[2])
    }

    @Test fun realSpeechSurvivesA44kHzRoundTripThroughTheStreamingResampler() {
        val x = clip()
        val up = FloatArray((x.size * 44_100L / 16_000L).toInt()) { i ->                          // linear upsample = a stand-in for a decoded 44.1 kHz song
            val pos = i * 16_000.0 / 44_100.0; val k = pos.toInt(); val f = (pos - k).toFloat()
            x[k] * (1 - f) + x[minOf(k + 1, x.size - 1)] * f
        }
        val out = ArrayList<Float>()
        val rs = Resample16k(44_100) { out += it }
        for (v in up) rs.add(v)
        assertTrue("length ${out.size}", Math.abs(out.size - x.size) <= 40)
        var num = 0.0; var den = 0.0
        for (i in 800 until minOf(out.size, x.size) - 800) { val d = out[i] - x[i]; num += d * d; den += x[i] * x[i] }
        val rel = Math.sqrt(num / den)
        assertTrue("relative error $rel", rel < 0.25)
        assertEquals(Loudness.rmsDb(x).toDouble(), Loudness.rmsDb(out.toFloatArray()).toDouble(), 1.5)
    }
}
