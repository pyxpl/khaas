package com.khaas.player.nativecore

/**
 * Bridge to `libkhaas_core.so` (Rust, see rust/khaas-core). It only speeds up pure number crunching; every caller keeps its
 * Kotlin implementation and uses it whenever this returns "no": the library is missing, [enabled] is off, a buffer is not
 * direct, or the native side refused the input. So a native problem can slow Khaas down but never stop playback.
 */
object KhaasCore {
    /** Rollout switch. Set to false to run the pure Kotlin code everywhere. */
    @JvmField @Volatile var enabled: Boolean = true

    /** True when the native library loaded and answered. */
    @JvmField val loaded: Boolean = try {
        System.loadLibrary("khaas_core")
        nVersion() == 1
    } catch (_: Throwable) { false }

    val available: Boolean get() = enabled && loaded

    /** How many calls the native side really answered (so tests can tell native results from silent fallbacks). */
    val eqCalls = java.util.concurrent.atomic.AtomicLong()
    val flacEncodeCalls = java.util.concurrent.atomic.AtomicLong()
    val flacDecodeCalls = java.util.concurrent.atomic.AtomicLong()
    val analyzeCalls = java.util.concurrent.atomic.AtomicLong()

    @Volatile private var failures = 0
    /** After a few refusals in a row something is wrong with this device's setup: stop asking. */
    internal fun noteResult(ok: Boolean) {
        if (ok) failures = 0 else if (++failures >= 8) enabled = false
    }

    @JvmStatic external fun nVersion(): Int

    @JvmStatic external fun nEq(
        inBuf: java.nio.ByteBuffer, inOff: Int, inLen: Int, outBuf: java.nio.ByteBuffer, outOff: Int, outLen: Int,
        enc: Int, channels: Int, preamp: Double, coef: DoubleArray, active: Int, z: DoubleArray
    ): Int

    @JvmStatic external fun nFlacEncode(left: IntArray, right: IntArray, n: Int, frameNo: Long, window: DoubleArray, out: ByteArray): Int

    @JvmStatic external fun nFlacDecode(data: ByteArray, off: Int, len: Int, left: IntArray, right: IntArray): Long

    @JvmStatic external fun nAnalyze(
        buf: java.nio.ByteBuffer, off: Int, frames: Int, channels: Int, floatPcm: Int, state: DoubleArray, hopLen: Int,
        hops: DoubleArray, peaks: FloatArray
    ): Int

    /** Envelope filter and peaks for one decoded buffer. Returns the hop count, or < 0 (nothing changed): use Kotlin. */
    fun analyze(
        buf: java.nio.ByteBuffer, off: Int, frames: Int, channels: Int, floatPcm: Boolean, state: DoubleArray, hopLen: Int,
        hops: DoubleArray, peaks: FloatArray
    ): Int {
        if (!available || !buf.isDirect) return -1
        return runCatching { nAnalyze(buf, off, frames, channels, if (floatPcm) 1 else 0, state, hopLen, hops, peaks) }
            .getOrDefault(-1).also { noteResult(it >= 0); if (it >= 0) analyzeCalls.incrementAndGet() }
    }

    /** Equalizer for one buffer. 0 = done; anything else = nothing was changed, use Kotlin. */
    fun eq(
        inBuf: java.nio.ByteBuffer, inOff: Int, inLen: Int, outBuf: java.nio.ByteBuffer, outOff: Int, outLen: Int,
        enc: Int, channels: Int, preamp: Double, coef: DoubleArray, active: Int, z: DoubleArray
    ): Int {
        if (!available || !inBuf.isDirect || !outBuf.isDirect) return -1
        return runCatching { nEq(inBuf, inOff, inLen, outBuf, outOff, outLen, enc, channels, preamp, coef, active, z) }
            .getOrDefault(-1).also { noteResult(it == 0); if (it == 0) eqCalls.incrementAndGet() }
    }

    /** One FLAC frame. Returns its length in [out], or <= 0 to use Kotlin. */
    fun flacEncode(left: IntArray, right: IntArray, n: Int, frameNo: Long, window: DoubleArray, out: ByteArray): Int {
        if (!available) return -1
        return runCatching { nFlacEncode(left, right, n, frameNo, window, out) }.getOrDefault(-1).also { noteResult(it > 0); if (it > 0) flacEncodeCalls.incrementAndGet() }
    }

    /** One FLAC frame. See `khaas_flac_decode`: (bytes used shl 32) or samples, -1 = needs more bytes, -2 = use Kotlin. */
    fun flacDecode(data: ByteArray, off: Int, len: Int, left: IntArray, right: IntArray): Long {
        if (!available) return -2
        return runCatching { nFlacDecode(data, off, len, left, right) }.getOrDefault(-2L).also { if (it >= 0) flacDecodeCalls.incrementAndGet() }
    }
}
