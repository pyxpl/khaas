package com.khaas.player.playback

/** PCM sample formats Khaas understands. Pure (no Android/media3 types) so the DSP can be unit-tested on the JVM. */
enum class PcmEnc(val bytes: Int, val label: String) {
    PCM16(2, "16-bit"), PCM24(3, "24-bit"), PCM32(4, "32-bit"), FLOAT(4, "32-bit float")
}
