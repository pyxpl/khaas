package com.khaas.player.playback

import java.util.Locale

/** Where the output device sits, as far as Android lets us know. All fields optional. */
data class OutputDevice(val name: String = "", val mixerRateHz: Int = 0, val deviceRatesHz: List<Int> = emptyList())

/**
 * What actually happens to the audio between the decoder and Android's AudioTrack, built from facts we know,
 * not from marketing. Khaas does NOT claim "bit-perfect": Android's mixer sits after us and may resample or mix.
 */
data class AudioPathInfo(
    val decoderOut: PcmEnc?,       // null = compressed pass-through
    val sampleRate: Int,
    val channels: Int,
    val direct: Boolean,           // Direct mode (no DSP in the chain)
    val eqActive: Boolean,         // EQ enabled and not flat
    val device: OutputDevice = OutputDevice()
) {
    /** PCM format handed to AudioTrack. */
    val trackEnc: PcmEnc? get() = decoderOut?.let { enginePcmOut(it, direct) }

    fun resampleNote(): String? {
        if (sampleRate <= 0) return null
        if (device.deviceRatesHz.isNotEmpty() && sampleRate !in device.deviceRatesHz)
            return "Output device does not list ${khz(sampleRate)}, so Android will resample."
        if (device.mixerRateHz > 0 && device.mixerRateHz != sampleRate)
            return "Android's mixer runs at ${khz(device.mixerRateHz)}, so this ${khz(sampleRate)} audio is probably resampled."
        return null
    }

    fun describe(): String {
        val sb = StringBuilder()
        val de = decoderOut
        if (de == null) sb.append("Decoder: compressed pass-through")
        else sb.append("Decoder output: ").append(de.label).append(" · ").append(khz(sampleRate))
            .append(" · ").append(if (channels == 1) "mono" else if (channels == 2) "stereo" else "$channels ch")
        if (de != null) {
            sb.append("\nProcessing: ").append(when {
                direct -> "none (Direct mode)"
                eqActive -> "equaliser"
                else -> "equaliser idle (flat), audio untouched"
            })
            sb.append("\nSent to Android: ").append(trackEnc?.label ?: "?")
        }
        if (device.name.isNotBlank()) sb.append("\nOutput: ").append(device.name)
        resampleNote()?.let { sb.append("\n").append(it) }
        return sb.toString()
    }

    companion object {
        fun khz(hz: Int): String = String.format(Locale.US, "%.1f", hz / 1000.0).removeSuffix(".0") + " kHz"
    }
}

/** What the sink emits for a given decoder output, in each engine. 24/32-bit integer is widened to float in both. */
fun enginePcmOut(input: PcmEnc, direct: Boolean): PcmEnc =
    if (direct) (if (input == PcmEnc.PCM24 || input == PcmEnc.PCM32) PcmEnc.FLOAT else input) else EqCore.outputEnc(input)
