package com.khaas.player.playback

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * How loud the music is right now, 0..1. Written from the audio thread (one float store per buffer), read from the UI.
 * Only sees audio while the EQ processor is in the chain (not bit-perfect); otherwise it decays to 0 and callers stay calm.
 */
object Loudness {
    @Volatile var level = 0f
        private set
    @Volatile private var lastPushMs = 0L
    @Volatile private var lastReadMs = 0L

    /** The meter only does its (tiny) maths while something on screen is actually reading it: no reader = no work in the audio path. */
    fun wanted(nowMs: Long): Boolean = nowMs - lastReadMs < 1500L

    fun push(rms: Float, nowMs: Long) {
        val target = LoudnessCore.shape(rms)
        val cur = level
        level = if (target > cur) cur + (target - cur) * 0.55f else cur + (target - cur) * 0.12f
        lastPushMs = nowMs
    }
    fun read(nowMs: Long): Float { lastReadMs = nowMs; return if (nowMs - lastPushMs > 400L) 0f else level }
    fun reset() { level = 0f; lastPushMs = 0L }
}

object LoudnessCore {
    /** RMS of ~[maxSamples] evenly spaced samples (absolute reads; buffer position is not moved), 0..1 of full scale. */
    fun rms(buf: ByteBuffer, enc: PcmEnc, maxSamples: Int = 256): Float {
        val bytes = enc.bytes
        val start = buf.position()
        val n = (buf.limit() - start) / bytes
        if (n <= 0) return 0f
        val stride = max(1, n / maxSamples)
        val b = buf.duplicate().order(ByteOrder.nativeOrder())
        var sum = 0.0; var count = 0
        var i = 0
        while (i < n) {
            val p = start + i * bytes
            val v: Float = when (enc) {
                PcmEnc.PCM16 -> b.getShort(p) / 32768f
                PcmEnc.PCM24 -> {
                    val raw = (b.get(p).toInt() and 0xFF) or ((b.get(p + 1).toInt() and 0xFF) shl 8) or (b.get(p + 2).toInt() shl 16)
                    raw / 8388608f
                }
                PcmEnc.PCM32 -> b.getInt(p) / 2147483648f
                PcmEnc.FLOAT -> b.getFloat(p)
            }
            sum += (v * v).toDouble(); count++
            i += stride
        }
        return if (count == 0) 0f else sqrt(sum / count).toFloat().coerceIn(0f, 1f)
    }
    fun shape(rms: Float): Float = sqrt(abs(rms).coerceIn(0f, 1f) * 3.2f).coerceIn(0f, 1f)
}
