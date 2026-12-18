package com.khaas.player.ui

import java.io.IOException
import java.io.InputStream

/** Longest story is 32 s at 90 FPS (2,880 frames); this leaves room for about 850 shapes in every frame. */
internal const val MAX_EPISODE_BYTES = 64 * 1024 * 1024

/** One drawing command in a .kaf frame: op, five floats, ink, alpha. */
internal const val KAF_RECORD_BYTES = 26

/** Reads the whole stream, but throws as soon as it is longer than [max] bytes. */
internal fun readAtMost(input: InputStream, max: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream(64 * 1024)
    val buf = ByteArray(64 * 1024)
    var total = 0
    while (true) {
        val n = input.read(buf)
        if (n < 0) return out.toByteArray()
        total += n
        if (total > max || total < 0) throw IOException("data is larger than $max bytes")
        out.write(buf, 0, n)
    }
}

/** True when every command in the frame starting at [from] has a known op code (1..6). [length] must already be in bounds. */
internal fun validRecords(raw: ByteArray, from: Int, length: Int): Boolean {
    var p = from
    while (p < from + length) {
        if (raw[p] !in 1..6) return false
        p += KAF_RECORD_BYTES
    }
    return true
}
