package com.khaas.player.stems

import com.khaas.player.nativecore.KhaasCore
import com.khaas.player.playback.EqCore
import com.khaas.player.playback.PcmEnc
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random
import kotlin.math.sin

fun best(reps: Int, f: () -> Unit): Double { var b = 1e18; repeat(reps) { val t = System.nanoTime(); f(); b = minOf(b, (System.nanoTime() - t) / 1e6) }; return b }

fun music(frames: Int): ByteArray {            // tones + noise, so the codec has real work to do
    val r = Random(1); val b = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
    for (i in 0 until frames) {
        val l = sin(i * 0.031) * 9000 + sin(i * 0.173) * 4000 + sin(i * 0.0071) * 6000 + r.nextGaussian() * 300
        val rr = sin(i * 0.029) * 8500 + sin(i * 0.181) * 4200 + sin(i * 0.0069) * 6200 + r.nextGaussian() * 300
        b.putShort(l.toInt().toShort()); b.putShort(rr.toInt().toShort())
    }
    return b.array()
}

fun main() {
    check(KhaasCore.loaded) { "native library not loaded" }
    println("== Equalizer, 10 active bands, stereo 44.1 kHz, 4096-frame direct buffers (ms per 10,000 buffers = 928 s of audio)")
    for (enc in listOf(PcmEnc.PCM16, PcmEnc.FLOAT, PcmEnc.PCM24)) {
        val frames = 4096; val bytes = frames * 2 * enc.bytes
        val src = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder()); val r = Random(2)
        while (src.remaining() >= enc.bytes) when (enc) { PcmEnc.PCM16 -> src.putShort((r.nextInt(30000) - 15000).toShort()); PcmEnc.FLOAT -> src.putFloat(r.nextFloat() - 0.5f); else -> { src.put(1); src.put(2); src.put((r.nextInt(100) - 50).toByte()) } }
        val out = ByteBuffer.allocateDirect(EqCore.outBytes(enc, bytes) + 64).order(ByteOrder.nativeOrder())
        fun run(native: Boolean): Double {
            KhaasCore.enabled = native
            val core = EqCore(); core.configure(44100, 2); core.set(listOf(3f, -2f, 1f, 4f, -1f, -6f, 2f, 1f, 5f, -4f), -1.5f)
            return best(6) { repeat(10_000) { src.clear(); out.clear(); core.process(src, enc, false, out) } }
        }
        run(false); run(true)
        val k = run(false); val n = run(true)
        println("  %-6s Kotlin %7.0f ms   Rust %7.0f ms   %.2fx".format(enc, k, n, k / n))
    }
    println("== FLAC, 4 minutes of 16-bit stereo 44.1 kHz")
    val frames = 44100 * 240; val data = music(frames); val dir = File("/tmp/bb/flac").also { it.mkdirs() }
    val f = File(dir, "x.flac")
    fun write(native: Boolean) { KhaasCore.enabled = native; FlacWriter(f, frames.toLong()).use { w -> var p = 0; while (p < frames) { val n = minOf(16384, frames - p); w.write(data.copyOfRange(p * 4, (p + n) * 4), n); p += n } } }
    write(false); write(true)
    val ek = best(4) { write(false) }; val en = best(4) { write(true) }
    write(true); val size = f.length()
    println("  encode Kotlin %7.0f ms   Rust %7.0f ms   %.2fx   (file %.1f MB, %.1f%% of raw)".format(ek, en, ek / en, size / 1e6, 100.0 * size / data.size))
    fun read(native: Boolean) { KhaasCore.enabled = native; FlacReader(f).use { rd -> val t = ShortArray(16384 * 2); while (rd.read(t, 16384) > 0) { } } }
    read(false); read(true)
    val dk = best(6) { read(false) }; val dn = best(6) { read(true) }
    println("  decode Kotlin %7.0f ms   Rust %7.0f ms   %.2fx   (one stem; Khaas plays six at once)".format(dk, dn, dk / dn))
    FlacReader(f).use { rd -> val t = ShortArray(2 * 2048); val b = best(30) { rd.seek(44100L * 100); repeat(10) { rd.read(t, 2048) } }; println("  seek+read 10x2048: %.3f ms (Rust path)".format(b)) }
}
