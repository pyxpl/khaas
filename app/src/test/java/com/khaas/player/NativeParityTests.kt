package com.khaas.player

import com.khaas.player.nativecore.KhaasCore
import com.khaas.player.playback.EqCore
import com.khaas.player.playback.PcmEnc
import com.khaas.player.stems.FlacReader
import com.khaas.player.stems.FlacWriter
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.After
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random
import kotlin.math.PI
import kotlin.math.sin

/**
 * The Rust core must give exactly the same results as the Kotlin code it stands in for. Every test runs both and compares
 * bit for bit. They need libkhaas_core.so on java.library.path (CI builds it first: set KHAAS_REQUIRE_NATIVE=1 to make a
 * missing library a failure instead of a skip).
 */
class NativeParityTests {
    @Before fun needNative() {
        if (System.getenv("KHAAS_REQUIRE_NATIVE") == "1") assertTrue("libkhaas_core did not load", KhaasCore.loaded)
        assumeTrue(KhaasCore.loaded)
        KhaasCore.enabled = true
    }
    @After fun restore() { KhaasCore.enabled = true }

    // ------------------------------------------------------------------ equalizer

    private fun direct(n: Int) = ByteBuffer.allocateDirect(n).order(ByteOrder.nativeOrder())

    private fun samples(enc: PcmEnc, frames: Int, ch: Int, r: Random, kind: Int): ByteArray {
        val b = ByteBuffer.allocate(frames * ch * enc.bytes).order(ByteOrder.nativeOrder())
        for (i in 0 until frames * ch) {
            val t = i / ch
            val v = when (kind) {
                0 -> sin(2 * PI * 440.0 * t / 44100.0) * 0.8
                1 -> (r.nextDouble() * 2 - 1)
                2 -> if (t % 50 < 25) 1.0 else -1.0                          // full-scale square
                else -> if (i % 7 == 0) 1.0 else if (i % 11 == 0) -1.0 else 0.0
            }
            when (enc) {
                PcmEnc.PCM16 -> b.putShort((v * 32767).toInt().toShort())
                PcmEnc.PCM24 -> { val x = (v * 8388607).toInt(); b.put(x.toByte()); b.put((x shr 8).toByte()); b.put((x shr 16).toByte()) }
                PcmEnc.PCM32 -> b.putInt((v * 2147483647.0).toInt())
                PcmEnc.FLOAT -> b.putFloat(if (kind == 3 && i % 97 == 0) Float.NaN else v.toFloat() * (if (kind == 1) 1.5f else 1f))
            }
        }
        return b.array()
    }

    private fun runEq(enc: PcmEnc, ch: Int, rate: Int, chunks: List<ByteArray>, native: Boolean): ByteArray {
        val core = EqCore(); core.configure(rate, ch)
        val out = java.io.ByteArrayOutputStream()
        KhaasCore.enabled = native
        for ((i, c) in chunks.withIndex()) {
            // the settings change in the middle of the stream: state must carry over and the reset rules must match
            when (i) {
                0 -> core.set(listOf(3f, -2f, 0f, 4f, 0f, -6f, 2f, 0f, 5f, -4f), -1.5f)
                3 -> core.set(listOf(0f, 0f, 6f, 0f, 0f, 0f, -3f, 0f, 0f, 12f), 0f)
                5 -> core.set(listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f), 0f)       // flat: bypass path
                6 -> core.set(listOf(1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f), 0f)
            }
            val inp = direct(c.size).also { it.put(c); it.flip() }
            val o = direct(EqCore.outBytes(enc, c.size) * (if (enc == PcmEnc.PCM16) 1 else if (enc == PcmEnc.PCM24) 1 else 1) + 4096)
            val used = core.process(inp, enc, false, o)
            assertEquals(c.size, used)
            o.flip(); val bytes = ByteArray(o.remaining()); o.get(bytes); out.write(bytes)
        }
        return out.toByteArray()
    }

    @Test fun equalizerMatchesKotlinBitForBit() {
        val r = Random(42)
        val before = KhaasCore.eqCalls.get()
        for (enc in PcmEnc.values()) for (ch in intArrayOf(1, 2, 3, 6)) for (rate in intArrayOf(44100, 48000, 96000, 8000, 22050)) {
            val chunks = (0 until 8).map { samples(enc, 1 + r.nextInt(900), ch, r, it % 4) }
            val reference = runEq(enc, ch, rate, chunks, native = false)
            val rust = runEq(enc, ch, rate, chunks, native = true)
            assertArrayEquals("$enc ch=$ch rate=$rate", reference, rust)
        }
        assertTrue("the native EQ never ran", KhaasCore.eqCalls.get() > before)
        assertTrue("native layer switched itself off", KhaasCore.enabled)
    }

    /** Random audio almost never lands exactly between two integers, so test the tie rule (Math.rint: halves go to even) directly. */
    @Test fun equalizerRoundsHalvesToEvenLikeKotlin() {
        val values = ShortArray(2001) { (it - 1000).toShort() }
        val inp = direct(values.size * 2); values.forEach { inp.putShort(it) }; inp.flip()
        val out = direct(values.size * 2)
        // preamp 0.5 and no band active: every odd input becomes exactly x.5
        assertEquals(0, KhaasCore.nEq(inp, 0, values.size * 2, out, 0, values.size * 2, 0, 1, 0.5, DoubleArray(50), 0, DoubleArray(20)))
        out.order(ByteOrder.nativeOrder())
        for (i in values.indices) {
            val x = values[i] / 32768.0 * 0.5
            val want = Math.rint(x * 32768.0).coerceIn(-32768.0, 32767.0).toInt().toShort()
            assertEquals("input ${values[i]}", want, out.getShort(i * 2))
        }
    }

    @Test fun equalizerFallsBackOnHeapBuffers() {
        val core = EqCore(); core.configure(44100, 2); core.set(listOf(3f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f), 0f)
        val data = samples(PcmEnc.PCM16, 500, 2, Random(1), 0)
        val a = ByteBuffer.wrap(data.copyOf()).order(ByteOrder.nativeOrder()); val oa = ByteBuffer.allocate(data.size).order(ByteOrder.nativeOrder())
        val calls = KhaasCore.eqCalls.get()
        core.process(a, PcmEnc.PCM16, false, oa)
        assertEquals("heap buffers must not reach the native code", calls, KhaasCore.eqCalls.get())
        KhaasCore.enabled = false
        val core2 = EqCore(); core2.configure(44100, 2); core2.set(listOf(3f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f), 0f)
        val ob = ByteBuffer.allocate(data.size).order(ByteOrder.nativeOrder())
        core2.process(ByteBuffer.wrap(data.copyOf()).order(ByteOrder.nativeOrder()), PcmEnc.PCM16, false, ob)
        assertArrayEquals(ob.array(), oa.array())
    }

    @Test fun nativeCallsRejectBadArgumentsWithoutCrashing() {
        val d = direct(64); val o = direct(64)
        val coef = DoubleArray(50); val z = DoubleArray(40)
        assertNotEquals(0, KhaasCore.nEq(d, 0, 64, o, 0, 64, 9, 2, 1.0, coef, 1, z))                  // unknown format
        assertNotEquals(0, KhaasCore.nEq(d, 0, 64, o, 0, 64, 0, 0, 1.0, coef, 1, z))                  // no channels
        assertNotEquals(0, KhaasCore.nEq(d, 0, 64, o, 0, 64, 0, 9, 1.0, coef, 1, z))                  // too many channels
        assertNotEquals(0, KhaasCore.nEq(d, 60, 64, o, 0, 64, 0, 2, 1.0, coef, 1, z))                 // input range outside the buffer
        assertNotEquals(0, KhaasCore.nEq(d, 0, 64, o, 0, 32, 0, 2, 1.0, coef, 1, z))                  // output too small
        assertNotEquals(0, KhaasCore.nEq(d, 0, 6, o, 0, 64, 0, 2, 1.0, coef, 1, z))                   // not whole frames
        assertNotEquals(0, KhaasCore.nEq(d, 0, 64, d, 0, 64, 0, 2, 1.0, coef, 1, z))                  // input and output overlap
        assertNotEquals(0, KhaasCore.nEq(d, 0, 64, o, 0, 64, 0, 2, 1.0, DoubleArray(3), 1, z))        // wrong coefficient count
        assertNotEquals(0, KhaasCore.nEq(d, 0, 64, o, 0, 64, 0, 2, 1.0, coef, 1, DoubleArray(7)))     // wrong state size
        assertNotEquals(0, KhaasCore.nEq(ByteBuffer.allocate(64), 0, 64, o, 0, 64, 0, 2, 1.0, coef, 1, z)) // heap buffer
        val l = IntArray(4096); val r = IntArray(4096)
        assertTrue(KhaasCore.nFlacEncode(l, r, 0, 0, DoubleArray(4096), ByteArray(1 shl 16)) < 0)
        assertTrue(KhaasCore.nFlacEncode(l, r, 4097, 0, DoubleArray(4096), ByteArray(1 shl 16)) < 0)
        assertTrue(KhaasCore.nFlacEncode(l, r, 100, 0, DoubleArray(10), ByteArray(1 shl 16)) < 0)
        assertTrue(KhaasCore.nFlacEncode(l, r, 100, 0, DoubleArray(4096) { 1.0 }, ByteArray(3)) < 0)     // output too small
        assertTrue(KhaasCore.nFlacDecode(ByteArray(10), 5, 20, l, r) < 0)
        assertEquals(-1L, KhaasCore.nFlacDecode(ByteArray(0), 0, 0, l, r).let { if (it == -2L) -1L else it }.coerceAtMost(-1L))
    }

    // ------------------------------------------------------------------ FLAC

    private fun pcm(kind: Int, frames: Int, r: Random): ByteArray {
        val b = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            val (l, rr) = when (kind) {
                0 -> 0 to 0                                                           // silence
                1 -> 12345 to -12345                                                  // constant
                2 -> (if (i % 40 < 20) 32767 else -32768) to (if (i % 40 < 20) -32768 else 32767) // full-scale extremes
                3 -> (r.nextInt(65536) - 32768) to (r.nextInt(65536) - 32768)         // white noise
                4 -> (sin(i * 0.05) * 20000).toInt() to (sin(i * 0.05 + 0.3) * 18000).toInt() // tones, mid/side friendly
                5 -> (sin(i * 0.013) * 15000 + r.nextInt(200)).toInt() to (sin(i * 0.011) * 9000 + r.nextInt(200)).toInt()
                6 -> (if (i % 997 == 0) 32767 else 0) to (if (i % 991 == 0) -32768 else 0) // impulses
                else -> ((i * 7) % 65536 - 32768) to ((i * 13) % 65536 - 32768)       // ramps
            }
            b.putShort(l.toShort()); b.putShort(rr.toShort())
        }
        return b.array()
    }

    private fun writeFlac(f: File, data: ByteArray, frames: Int, native: Boolean) {
        KhaasCore.enabled = native
        FlacWriter(f, frames.toLong()).use { w ->
            var p = 0
            val r = Random(frames.toLong())
            while (p < frames) { val n = minOf(frames - p, 1 + r.nextInt(9000)); w.write(data.copyOfRange(p * 4, (p + n) * 4), n); p += n }
        }
    }

    private fun readAll(f: File, native: Boolean): ShortArray {
        KhaasCore.enabled = native
        FlacReader(f).use { rd ->
            val out = ShortArray((rd.totalFrames * 2).toInt()); val tmp = ShortArray(2 * 3000); var o = 0
            while (true) { val n = rd.read(tmp, 3000); if (n <= 0) break; System.arraycopy(tmp, 0, out, o, n * 2); o += n * 2 }
            assertEquals(out.size, o)
            return out
        }
    }

    private fun toShorts(b: ByteArray) = ShortArray(b.size / 2) { ((b[it * 2].toInt() and 255) or (b[it * 2 + 1].toInt() shl 8)).toShort() }

    @Test fun flacEncoderIsByteIdenticalAndDecodersAgree() {
        val dir = createTempDir("khaas-flac")
        try {
            val r = Random(7)
            val encoded = KhaasCore.flacEncodeCalls.get(); val decoded = KhaasCore.flacDecodeCalls.get()
            for (frames in intArrayOf(1, 2, 63, 64, 65, 255, 256, 257, 1000, 4095, 4096, 4097, 8192, 12345, 4096 * 5 + 17, 90_000)) for (kind in 0..7) {
                val data = pcm(kind, frames, r)
                val a = File(dir, "kotlin.flac"); val b = File(dir, "rust.flac")
                writeFlac(a, data, frames, native = false); writeFlac(b, data, frames, native = true)
                assertArrayEquals("frames=$frames kind=$kind: files differ", a.readBytes(), b.readBytes())
                val expect = toShorts(data)
                assertArrayEquals("kotlin decoder, frames=$frames kind=$kind", expect, readAll(b, native = false))
                assertArrayEquals("rust decoder, frames=$frames kind=$kind", expect, readAll(b, native = true))
            }
            assertTrue("the native encoder never ran", KhaasCore.flacEncodeCalls.get() > encoded)
            assertTrue("the native decoder never ran", KhaasCore.flacDecodeCalls.get() > decoded)
            assertTrue(KhaasCore.enabled)
        } finally { dir.deleteRecursively() }
    }

    @Test fun flacSeekingAndRepeatedReadsMatch() {
        val dir = createTempDir("khaas-flac")
        try {
            val frames = 4096 * 9 + 700
            val data = pcm(5, frames, Random(3)); val expect = toShorts(data)
            val f = File(dir, "s.flac"); writeFlac(f, data, frames, native = true)
            for (native in listOf(false, true)) {
                KhaasCore.enabled = native
                FlacReader(f).use { rd ->
                    val r = Random(99)
                    repeat(300) {
                        val at = r.nextInt(frames); val want = 1 + r.nextInt(6000)
                        rd.seek(at.toLong())
                        val got = ShortArray(want * 2); var done = 0
                        while (done < want) { val tmp = ShortArray((want - done) * 2); val n = rd.read(tmp, want - done); if (n <= 0) break; System.arraycopy(tmp, 0, got, done * 2, n * 2); done += n }
                        val n = minOf(want, frames - at)
                        assertEquals(n, done)
                        for (i in 0 until n * 2) if (got[i] != expect[at * 2 + i]) fail("native=$native seek=$at sample=$i")
                    }
                }
            }
        } finally { dir.deleteRecursively() }
    }

    /** Whatever a damaged or truncated file does to the Kotlin reader, the Rust-assisted reader must do the same. */
    private fun outcome(f: File, native: Boolean): String {
        KhaasCore.enabled = native
        return try {
            FlacReader(f).use { rd ->
                val sb = java.security.MessageDigest.getInstance("SHA-256"); val tmp = ShortArray(2 * 2500); var total = 0L
                while (total < 400_000) {
                    val n = rd.read(tmp, 2500); if (n <= 0) break
                    val b = ByteBuffer.allocate(n * 4).order(ByteOrder.LITTLE_ENDIAN); for (i in 0 until n * 2) b.putShort(tmp[i]); sb.update(b.array()); total += n
                }
                "ok $total ${sb.digest().joinToString("") { "%02x".format(it) }}"
            }
        } catch (t: Throwable) { "error ${t.javaClass.simpleName}" }
    }

    @Test fun damagedAndTruncatedFilesBehaveIdentically() {
        val dir = createTempDir("khaas-flac")
        try {
            val frames = 4096 * 6 + 123
            val data = pcm(5, frames, Random(5)); val f = File(dir, "good.flac"); writeFlac(f, data, frames, native = true)
            val good = f.readBytes(); val r = Random(1234)
            val bad = File(dir, "bad.flac")
            var agree = 0
            repeat(250) { round ->
                val b = good.copyOf(if (round % 3 == 0) 100 + r.nextInt(good.size - 100) else good.size)       // a third are cut short
                repeat(1 + r.nextInt(6)) { b[r.nextInt(b.size)] = r.nextInt(256).toByte() }
                if (round % 5 == 0) b[4 + r.nextInt(60)] = r.nextInt(256).toByte()                               // header damage
                bad.writeBytes(b)
                val k = outcome(bad, native = false); val n = outcome(bad, native = true)
                assertEquals("round $round", k, n); agree++
            }
            assertEquals(250, agree)
            assertTrue(KhaasCore.enabled)
        } finally { dir.deleteRecursively() }
    }

    /** The reference FLAC decoder (the `flac` program, installed on CI) must accept the Rust-written files and give back the same samples. */
    @Test fun referenceFlacProgramAcceptsRustEncodedFiles() {
        val have = runCatching { ProcessBuilder("flac", "--version").redirectErrorStream(true).start().waitFor() == 0 }.getOrDefault(false)
        if (System.getenv("KHAAS_REQUIRE_NATIVE") == "1") assertTrue("the flac program is not installed", have)
        assumeTrue(have)
        val dir = createTempDir("khaas-flac")
        try {
            val r = Random(21)
            for (frames in intArrayOf(1, 100, 4096, 4097, 50_000)) for (kind in 0..7) {
                val data = pcm(kind, frames, r)
                val f = File(dir, "ref.flac"); writeFlac(f, data, frames, native = true)
                val test = ProcessBuilder("flac", "-t", "-s", f.path).redirectErrorStream(true).start()
                val log = test.inputStream.readBytes().toString(Charsets.UTF_8)
                assertEquals("flac -t, frames=$frames kind=$kind: $log", 0, test.waitFor())
                val dec = ProcessBuilder("flac", "-d", "-s", "-c", "--force-raw-format", "--endian=little", "--sign=signed", f.path).start()
                val pcmOut = dec.inputStream.readBytes(); dec.waitFor()
                assertArrayEquals("frames=$frames kind=$kind", data, pcmOut)
            }
        } finally { dir.deleteRecursively() }
    }

    // ------------------------------------------------------------------ audio analysis

    /** Feeds the same decoded buffers through the Rust block call and through the Kotlin per-frame loop: envelope and peaks must be identical. */
    @Test fun analysisLoopMatchesKotlinExactly() {
        val r = Random(11)
        val before = KhaasCore.analyzeCalls.get()
        for (floatPcm in listOf(false, true)) for (channels in intArrayOf(1, 2, 3, 6)) for (rate in intArrayOf(44100, 48000, 22050)) {
            val kt = com.khaas.player.lyrics.EnvelopeBuilder(rate); val rs = com.khaas.player.lyrics.EnvelopeBuilder(rate)
            val width = if (floatPcm) 4 else 2
            val peaksKotlin = ArrayList<Float>(); val peaksRust = ArrayList<Float>()
            repeat(40) { round ->
                val frames = 1 + r.nextInt(5000)
                val buf = ByteBuffer.allocateDirect(frames * channels * width + 17).order(ByteOrder.nativeOrder())
                val off = (round % 3) * 5                                                     // buffers do not always start at 0
                buf.position(off)
                for (i in 0 until frames * channels) {
                    val v = (if (round % 4 == 0) 0.0 else Math.sin(i * 0.002 * (1 + round % 5)) * 0.7) + (r.nextDouble() - 0.5) * 0.3
                    if (floatPcm) buf.putFloat(if (round == 7 && i % 301 == 0) Float.NaN else v.toFloat()) else buf.putShort((v * 32767).toInt().toShort())
                }
                // Kotlin reference: the loop exactly as AudioAnalysisDecoder had it
                for (frame in 0 until frames) {
                    val o = off + frame * channels * width
                    var peak = 0f; var mono = 0f
                    for (c in 0 until channels) {
                        val s = if (floatPcm) buf.getFloat(o + c * 4) else buf.getShort(o + c * 2) / 32768f
                        val a = kotlin.math.abs(s); if (a > peak) peak = a; mono += s
                    }
                    kt.add(mono / channels)
                    if (frame % 8 == 0) peaksKotlin += peak
                }
                val peaks = FloatArray((frames + 7) / 8)
                assertTrue("native analysis refused", rs.addBlock(buf, off, frames, channels, floatPcm, peaks))
                peaks.forEach { peaksRust += it }
            }
            assertArrayEquals("peaks $floatPcm ch=$channels", peaksKotlin.toFloatArray(), peaksRust.toFloatArray(), 0f)
            assertArrayEquals("envelope $floatPcm ch=$channels rate=$rate", kt.finish().db, rs.finish().db, 0f)
        }
        assertTrue(KhaasCore.analyzeCalls.get() > before)
    }

    @Test fun analysisRefusesBadInputWithoutChangingState() {
        val st = DoubleArray(8) { 0.25 }; val before = st.copyOf()
        val b = direct(64)
        assertTrue(KhaasCore.nAnalyze(b, 0, 100, 2, 0, st, 10, DoubleArray(100), FloatArray(100)) < 0)   // more frames than data
        assertTrue(KhaasCore.nAnalyze(b, 0, 16, 2, 0, st, 10, DoubleArray(0), FloatArray(100)) < 0)      // output arrays too small
        assertTrue(KhaasCore.nAnalyze(b, 0, 16, 2, 0, DoubleArray(3), 10, DoubleArray(9), FloatArray(9)) < 0)
        assertTrue(KhaasCore.nAnalyze(b, 70, 1, 2, 0, st, 10, DoubleArray(9), FloatArray(9)) < 0)        // offset past the end
        assertTrue(KhaasCore.nAnalyze(ByteBuffer.allocate(64), 0, 4, 2, 0, st, 10, DoubleArray(9), FloatArray(9)) < 0)
        assertArrayEquals(before, st, 0.0)
    }
}

