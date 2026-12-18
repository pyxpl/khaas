package com.khaas.player.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import java.nio.ByteBuffer

/** Thin media3 adapter around [EqCore] (all maths live there, and are unit-testable). 16-bit stays 16-bit; 24/32-bit and float leave as float. */
class EqProcessor : BaseAudioProcessor() {
    companion object { val FREQS get() = EqCore.FREQS }

    @Volatile var bypass = false
    private val core = EqCore()
    private var enc = PcmEnc.PCM16

    fun set(gainsDb: List<Float>, preampDb: Float) = core.set(gainsDb, preampDb)

    override fun onConfigure(f: AudioFormat): AudioFormat {
        enc = when (f.encoding) {
            C.ENCODING_PCM_16BIT -> PcmEnc.PCM16
            C.ENCODING_PCM_24BIT -> PcmEnc.PCM24
            C.ENCODING_PCM_32BIT -> PcmEnc.PCM32
            C.ENCODING_PCM_FLOAT -> PcmEnc.FLOAT
            else -> throw UnhandledAudioFormatException(f)
        }
        core.configure(f.sampleRate, f.channelCount)
        val outEnc = if (EqCore.outputEnc(enc) == PcmEnc.PCM16) C.ENCODING_PCM_16BIT else C.ENCODING_PCM_FLOAT
        return AudioFormat(f.sampleRate, f.channelCount, outEnc)
    }

    override fun queueInput(input: ByteBuffer) {
        val n = input.remaining()
        if (n == 0) return
        val clock = android.os.SystemClock.elapsedRealtime()
        if (Loudness.wanted(clock)) Loudness.push(LoudnessCore.rms(input, enc), clock)
        val out = replaceOutputBuffer(EqCore.outBytes(enc, n))
        core.process(input, enc, bypass, out)
        input.position(input.limit())        // any partial trailing frame is dropped (sinks deliver whole frames)
        out.flip()
    }
}
