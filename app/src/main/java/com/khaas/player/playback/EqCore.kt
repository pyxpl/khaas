package com.khaas.player.playback

import com.khaas.player.nativecore.KhaasCore
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** Immutable EQ settings. Replaced as a whole, so the audio thread never sees a half-updated state. */
class EqSnapshot(gainsDb: List<Float>, val preampDb: Float) {
    val gains: FloatArray = FloatArray(EqCore.BANDS) { gainsDb.getOrElse(it) { 0f } }
    val preampLin: Double = 10.0.pow(preampDb / 20.0)
    /** True when the EQ would do nothing: every band 0 dB and preamp 0 dB. Then audio is passed through untouched. */
    val flat: Boolean = gains.all { it == 0f } && preampDb == 0f
}

/**
 * The EQ maths, free of any media3 type.
 *
 * Output formats:  16-bit -> 16-bit,  float -> float,  24-bit / 32-bit -> float.
 * (A float32 holds 24-bit PCM exactly. 32-bit integer PCM can lose its lowest 8 bits; no Android output path
 * carries more than 24 bits anyway.)
 *
 * Transparency: with the EQ bypassed or flat, 16-bit and float audio are copied byte-for-byte, and 24-bit is
 * widened to float exactly. Nothing is scaled, rounded or dithered unless a band is actually boosted/cut.
 */
class EqCore {
    companion object {
        const val BANDS = 10
        const val Q = 1.41
        val FREQS = floatArrayOf(31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)
        fun outputEnc(input: PcmEnc): PcmEnc = if (input == PcmEnc.PCM16) PcmEnc.PCM16 else PcmEnc.FLOAT
        fun outBytes(input: PcmEnc, inBytes: Int): Int = if (input == PcmEnc.PCM24) inBytes / 3 * 4 else inBytes
    }

    @Volatile var snapshot = EqSnapshot(emptyList(), 0f)
        private set
    fun set(gainsDb: List<Float>, preampDb: Float) { snapshot = EqSnapshot(gainsDb, preampDb) }

    private var sampleRate = 44100
    private var channels = 2
    private var applied: EqSnapshot? = null
    private val coef = Array(BANDS) { DoubleArray(5) }
    private val active = BooleanArray(BANDS)
    private val coefFlat = DoubleArray(BANDS * 5)    // the same numbers as coef, in the layout the native code reads
    private var activeMask = 0
    private var z = DoubleArray(0)               // [channel * BANDS * 2 + band * 2 + {0,1}]

    fun configure(sampleRate: Int, channels: Int) {
        this.sampleRate = sampleRate; this.channels = channels.coerceAtLeast(1)
        z = DoubleArray(this.channels * BANDS * 2); applied = null
    }

    private fun prepare(s: EqSnapshot) {
        val fs = sampleRate.toDouble()
        for (b in 0 until BANDS) {
            val g = s.gains[b]
            val usable = g != 0f && FREQS[b] < fs * 0.45        // a band above ~Nyquist can't be realised
            if (usable && !active[b]) for (c in 0 until channels) { z[(c * BANDS + b) * 2] = 0.0; z[(c * BANDS + b) * 2 + 1] = 0.0 }
            active[b] = usable
            if (!usable) continue
            val a = 10.0.pow(g / 40.0); val w = 2 * PI * FREQS[b] / fs
            val alpha = sin(w) / (2 * Q); val cw = cos(w)
            val b0 = 1 + alpha * a; val b1 = -2 * cw; val b2 = 1 - alpha * a
            val a0 = 1 + alpha / a; val a1 = -2 * cw; val a2 = 1 - alpha / a
            coef[b][0] = b0 / a0; coef[b][1] = b1 / a0; coef[b][2] = b2 / a0; coef[b][3] = a1 / a0; coef[b][4] = a2 / a0
        }
        var mask = 0
        for (b in 0 until BANDS) { if (active[b]) mask = mask or (1 shl b); for (k in 0 until 5) coefFlat[b * 5 + k] = coef[b][k] }
        activeMask = mask
        applied = s
    }

    /**
     * Consumes whole frames from [inp] (position advances) and writes the result to [out] (position advances).
     * [out] needs at least outBytes(enc, inp.remaining()) bytes free. Returns the number of input bytes consumed.
     */
    fun process(inp: ByteBuffer, enc: PcmEnc, bypass: Boolean, out: ByteBuffer): Int {
        val ch = channels
        val frames = inp.remaining() / (enc.bytes * ch)
        val n = frames * ch
        if (n == 0) return 0
        inp.order(ByteOrder.nativeOrder()); out.order(ByteOrder.nativeOrder())
        val snap = snapshot
        val start = inp.position()

        if (bypass || snap.flat) {
            when (enc) {
                PcmEnc.PCM16, PcmEnc.FLOAT -> {
                    val lim = inp.limit(); inp.limit(start + n * enc.bytes); out.put(inp); inp.limit(lim)
                }
                PcmEnc.PCM24 -> repeat(n) { out.putFloat(read24(inp) / 8388608f) }
                PcmEnc.PCM32 -> repeat(n) { out.putFloat(inp.int / 2147483648f) }
            }
            return n * enc.bytes
        }

        if (applied !== snap) prepare(snap)
        val pre = snap.preampLin
        // Rust does the same arithmetic in the same order (tested sample for sample), on direct buffers; otherwise or on any refusal, Kotlin below.
        val inLen = n * enc.bytes
        val outLen = n * (if (enc == PcmEnc.PCM16) 2 else 4)
        if (out.remaining() >= outLen && inp.remaining() >= inLen) {
            val code = when (enc) { PcmEnc.PCM16 -> 0; PcmEnc.PCM24 -> 1; PcmEnc.PCM32 -> 2; PcmEnc.FLOAT -> 3 }
            if (KhaasCore.eq(inp, start, inLen, out, out.position(), outLen, code, ch, pre, coefFlat, activeMask, z) == 0) {
                inp.position(start + inLen); out.position(out.position() + outLen)
                return inLen
            }
        }
        var ci = 0
        for (i in 0 until n) {
            var x: Double = when (enc) {
                PcmEnc.PCM16 -> inp.short / 32768.0
                PcmEnc.PCM24 -> read24(inp) / 8388608.0
                PcmEnc.PCM32 -> inp.int / 2147483648.0
                PcmEnc.FLOAT -> inp.float.toDouble()
            } * pre
            val base = ci * BANDS
            for (b in 0 until BANDS) {
                if (!active[b]) continue
                val c = coef[b]; val zi = (base + b) * 2
                val y = c[0] * x + z[zi]
                z[zi] = c[1] * x - c[3] * y + z[zi + 1]
                z[zi + 1] = c[2] * x - c[4] * y
                x = y
            }
            if (++ci == ch) ci = 0
            if (enc == PcmEnc.PCM16) {
                val v = Math.rint(x * 32768.0)
                out.putShort((if (v > 32767.0) 32767.0 else if (v < -32768.0) -32768.0 else v).toInt().toShort())
            } else out.putFloat(if (x > 1.0) 1f else if (x < -1.0) -1f else x.toFloat())
        }
        return n * enc.bytes
    }

    private fun read24(b: ByteBuffer): Int {
        val b0 = b.get().toInt() and 255; val b1 = b.get().toInt() and 255; val b2 = b.get().toInt()
        return (b2 shl 16) or (b1 shl 8) or b0
    }
}
