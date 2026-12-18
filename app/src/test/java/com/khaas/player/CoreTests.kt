package com.khaas.player

import com.khaas.player.data.QueueWindow
import com.khaas.player.data.ScanResult
import com.khaas.player.data.SearchTerms
import com.khaas.player.playback.*
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class CoreTests {
    private fun pcm16(vararg v: Short): ByteBuffer =
        ByteBuffer.allocate(v.size * 2).order(ByteOrder.nativeOrder()).also { b -> v.forEach { b.putShort(it) }; b.flip() }

    @Test fun flatEqCopies16BitUntouched() {
        val core = EqCore().apply { configure(44100, 2) }
        val inp = pcm16(1, -2, 300, -400)
        val out = ByteBuffer.allocate(8).order(ByteOrder.nativeOrder())
        assertEquals(8, core.process(inp, PcmEnc.PCM16, false, out)); out.flip()
        assertEquals(1.toShort(), out.short); assertEquals((-2).toShort(), out.short)
    }

    @Test fun bypassWidens24BitToFloatExactly() {
        val core = EqCore().apply { configure(48000, 1) }
        val inp = ByteBuffer.wrap(byteArrayOf(0, 0, 0x40)).order(ByteOrder.nativeOrder())   // 0x400000 = 0.5
        val out = ByteBuffer.allocate(4).order(ByteOrder.nativeOrder())
        core.process(inp, PcmEnc.PCM24, true, out); out.flip()
        assertEquals(0.5f, out.float, 0f)
    }

    @Test fun outputFormats() {
        assertEquals(PcmEnc.PCM16, EqCore.outputEnc(PcmEnc.PCM16))
        assertEquals(PcmEnc.FLOAT, EqCore.outputEnc(PcmEnc.PCM24))
        assertEquals(8, EqCore.outBytes(PcmEnc.PCM24, 6))
    }

    @Test fun sleepFadeIsMonotonicAndEndsAtZero() {
        var prev = 1f
        for (i in 0..20) { val g = GainMixer.sleepGain(i / 20f); assertTrue(g <= prev + 1e-6f); prev = g }
        assertEquals(0f, GainMixer.sleepGain(1f), 1e-6f)
        assertEquals(1f, GainMixer.sleepGain(0f), 1e-6f)
    }

    @Test fun mixerMultipliesFactors() {
        val m = GainMixer().apply { ramp = 0.5f; sleep = 0.5f }
        assertEquals(0.25f, m.total(1f), 1e-6f)
    }

    @Test fun queueWindowTopsUp() {
        val w = QueueWindow(LongArray(5000) { it.toLong() }, 1000)
        assertEquals(850, w.from)
        val r = w.nextForward(current = w.to - w.from - 10, count = w.to - w.from)
        assertNotNull(r)
    }

    @Test fun searchEscapesWildcards() {
        assertEquals("100\\%", SearchTerms.parse("100%").first)
    }

    @Test fun scanGlitchGuard() {
        assertTrue(ScanResult.looksLikeGlitch(0, 10)); assertFalse(ScanResult.looksLikeGlitch(0, 0))
    }
}
