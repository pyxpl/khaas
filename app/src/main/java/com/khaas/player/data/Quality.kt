package com.khaas.player.data

import java.util.Locale

/** What the file really is: codec, sample rate, bit depth and average bitrate. Pure (unit-tested). Shown subtly in the player and track information. */
data class Quality(val codec: String, val sampleRate: Int, val bits: Int, val kbps: Int) {
    val lossless: Boolean get() = codec in LOSSLESS
    /** Better than CD: more than 16 bits or more than 48 kHz, in a lossless format. */
    val hiRes: Boolean get() = lossless && (bits > 16 || sampleRate > 48000)
    fun badge(): String? = if (hiRes) "Hi-Res" else if (lossless) "Lossless" else null

    /** "FLAC · 24-bit · 96 kHz · 2,304 kbps" (parts that are unknown are left out). */
    fun label(): String {
        val p = ArrayList<String>()
        if (codec.isNotBlank()) p += codec
        if (bits > 0) p += "$bits-bit"
        if (sampleRate > 0) p += String.format(Locale.US, "%.1f", sampleRate / 1000.0).removeSuffix(".0") + " kHz"
        if (kbps > 0) p += String.format(Locale.US, "%,d", kbps) + " kbps"
        return p.joinToString(" · ")
    }
    companion object {
        private val LOSSLESS = setOf("FLAC", "ALAC", "WAV", "AIFF", "PCM")
        /** Average bitrate of the whole file (works for lossless too, where the codec reports no fixed rate). */
        fun kbpsFrom(sizeBytes: Long, durMs: Long): Int =
            if (sizeBytes <= 0 || durMs < 1000) 0 else (sizeBytes * 8.0 / durMs).toInt()
    }
}
