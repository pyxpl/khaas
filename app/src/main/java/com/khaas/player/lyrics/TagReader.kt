package com.khaas.player.lyrics

import android.content.Context
import android.net.Uri
import java.io.BufferedInputStream
import java.io.InputStream
import java.nio.ByteBuffer

/** Reads lyrics embedded in the file: MP3 (ID3 USLT and SYLT), FLAC / OGG / OPUS (Vorbis comments), M4A (©lyr). No library needed. */
object TagReader {
    fun lyrics(ctx: Context, uri: Uri): Lyrics? = try {
        ctx.contentResolver.openInputStream(uri)?.use { parse(it) }
    } catch (e: Exception) { null }

    /** Used to check a freshly written file before it replaces the original. */
    fun lyricsFromFile(f: java.io.File): Lyrics? = try {
        java.io.FileInputStream(f).use { parse(it) }
    } catch (e: Exception) { null }

    fun fromText(raw: String): Lyrics = build(raw)

    private fun parse(raw: InputStream): Lyrics? {
        val s = BufferedInputStream(raw, 64 * 1024)
        s.mark(16)
        val h = ByteArray(10)
        val ok = readFully(s, h, 10)
        s.reset()
        return if (!ok) null else {
            val text = when {
                h[0] == 'I'.code.toByte() && h[1] == 'D'.code.toByte() && h[2] == '3'.code.toByte() -> id3(s)
                h[0] == 'f'.code.toByte() && h[1] == 'L'.code.toByte() && h[2] == 'a'.code.toByte() && h[3] == 'C'.code.toByte() -> flac(s)
                h[4] == 'f'.code.toByte() && h[5] == 't'.code.toByte() && h[6] == 'y'.code.toByte() && h[7] == 'p'.code.toByte() -> m4a(s)
                h[0] == 'O'.code.toByte() && h[1] == 'g'.code.toByte() && h[2] == 'g'.code.toByte() && h[3] == 'S'.code.toByte() -> ogg(s)
                else -> null
            }
            text?.takeIf { it.isNotBlank() }?.let { build(it) }
        }
    }

    private fun build(raw: String): Lyrics {
        val t = raw.replace("\r\n", "\n").replace('\r', '\n').trim()
        return if (timedMark.containsMatchIn(t)) Lyrics(parseLrc(t), true, "Embedded")
        else Lyrics(plainLines(t), false, "Embedded")
    }

    // ---------- MP3 / ID3v2 ----------
    private val timedMark = Regex("""\[\d+:\d+""")

    private fun id3(s: InputStream): String? {
        val h = ByteArray(10); if (!readFully(s, h, 10)) return null
        val ver = h[3].toInt(); val flags = h[5].toInt()
        val size = syncsafe(h, 6)
        if (size <= 0 || size > 16 * 1024 * 1024) return null
        var b = ByteArray(size); if (!readFully(s, b, size)) return null
        // tag-wide "unsynchronisation" (0xFF 0x00 pairs) must be undone first, or frame sizes and text are corrupted
        if ((flags and 0x80) != 0 && ver != 4) b = deUnsync(b)
        val total = b.size
        var p = 0
        if (ver >= 3 && (flags and 0x40) != 0 && total >= 4) p = if (ver == 4) syncsafe(b, 0) else be32(b, 0) + 4
        val idLen = if (ver == 2) 3 else 4
        val hdr = if (ver == 2) 6 else 10
        var plain: String? = null       // first non-empty unsynced lyrics
        var timedText: String? = null   // unsynced lyrics that already carry [mm:ss] stamps
        var syltText: String? = null    // synchronised lyrics frame
        while (p + hdr <= total) {
            if (b[p] == 0.toByte()) break
            val id = String(b, p, idLen, Charsets.ISO_8859_1)
            val fs = when (ver) {
                2 -> ((b[p + 3].toInt() and 255) shl 16) or ((b[p + 4].toInt() and 255) shl 8) or (b[p + 5].toInt() and 255)
                4 -> syncsafe(b, p + 4)
                else -> be32(b, p + 4)
            }
            val start = p + hdr; val end = start + fs
            if (fs < 0 || end > total) break
            when (id) {
                "USLT", "ULT" -> uslt(b, start, end)?.takeIf { it.isNotBlank() }?.let { t ->
                    if (plain == null) plain = t
                    if (timedText == null && timedMark.containsMatchIn(t)) timedText = t
                }
                "SYLT" -> if (syltText == null) syltText = sylt(b, start, end)
            }
            p = end
        }
        // a real timed lyric wins, whichever frame it came in
        return timedText ?: syltText ?: plain
    }

    private fun deUnsync(b: ByteArray): ByteArray {
        val out = java.io.ByteArrayOutputStream(b.size)
        var i = 0
        while (i < b.size) {
            val x = b[i]
            out.write(x.toInt())
            if (x == 0xFF.toByte() && i + 1 < b.size && b[i + 1] == 0.toByte()) i += 2 else i++
        }
        return out.toByteArray()
    }

    /** ID3 SYLT: text + 4-byte timestamp pairs. Only millisecond stamps (format 2) are turned into LRC lines. */
    private fun sylt(b: ByteArray, start: Int, end: Int): String? {
        if (end - start < 8) return null
        val enc = b[start].toInt()
        val fmt = b[start + 4].toInt()
        if (fmt != 2) return null
        val wide = enc == 1 || enc == 2
        val term = if (wide) 2 else 1
        val cs = when (enc) { 0 -> Charsets.ISO_8859_1; 1 -> Charsets.UTF_16; 2 -> Charsets.UTF_16BE; else -> Charsets.UTF_8 }
        var i = termIdx(b, start + 6, end, wide) + term           // skip the content descriptor
        val sb = StringBuilder()
        var n = 0
        while (i < end) {
            val t = termIdx(b, i, end, wide)
            if (t >= end) break
            val text = String(b, i, t - i, cs).trim('\n', '\r', '\u0000')
            i = t + term
            if (i + 4 > end) break
            val ms = be32(b, i).toLong() and 0xFFFFFFFFL
            i += 4
            if (text.isNotEmpty()) { sb.append('[').append(stamp(ms)).append(']').append(text).append('\n'); n++ }
        }
        return if (n >= 2) sb.toString().trim() else null
    }

    private fun uslt(b: ByteArray, start: Int, end: Int): String? {
        if (end - start < 5) return null
        val enc = b[start].toInt()
        val wide = enc == 1 || enc == 2
        val idx = start + 4
        val t = termIdx(b, idx, end, wide)
        val ts = t + (if (wide) 2 else 1)
        if (ts > end) return null
        val cs = when (enc) { 0 -> Charsets.ISO_8859_1; 1 -> Charsets.UTF_16; 2 -> Charsets.UTF_16BE; else -> Charsets.UTF_8 }
        return String(b, ts, end - ts, cs).trim('\u0000', ' ', '\n')
    }

    private fun termIdx(b: ByteArray, from: Int, end: Int, wide: Boolean): Int {
        var i = from
        if (!wide) { while (i < end && b[i] != 0.toByte()) i++; return i }
        while (i + 1 < end && !(b[i] == 0.toByte() && b[i + 1] == 0.toByte())) i += 2
        return i
    }

    // ---------- FLAC ----------
    private fun flac(s: InputStream): String? {
        skipFully(s, 4)
        while (true) {
            val hd = ByteArray(4); if (!readFully(s, hd, 4)) return null
            val last = (hd[0].toInt() and 0x80) != 0
            val type = hd[0].toInt() and 0x7F
            val len = ((hd[1].toInt() and 255) shl 16) or ((hd[2].toInt() and 255) shl 8) or (hd[3].toInt() and 255)
            if (type == 4) {
                if (len > 8 * 1024 * 1024) return null
                val b = ByteArray(len); if (!readFully(s, b, len)) return null
                return vorbis(b)
            } else skipFully(s, len.toLong())
            if (last) return null
        }
    }

    private val lyricKeys = setOf("LYRICS", "UNSYNCEDLYRICS", "SYNCEDLYRICS", "LYRICS_SYNCED", "LYRICS-SYNCED", "LRC", "LYRICSLRC")

    private fun vorbis(b: ByteArray): String? {
        var p = 0
        if (b.size < 8) return null
        p += 4 + le32(b, p)
        if (p + 4 > b.size) return null
        val n = le32(b, p); p += 4
        var first: String? = null
        var timed: String? = null
        for (k in 0 until n) {
            if (p + 4 > b.size) break
            val l = le32(b, p); p += 4
            if (l < 0 || p + l > b.size) break
            val kv = String(b, p, l, Charsets.UTF_8); p += l
            val i = kv.indexOf('=')
            if (i > 0) {
                val key = kv.substring(0, i).uppercase()
                if (key in lyricKeys || key.startsWith("LYRICS")) {
                    val v = kv.substring(i + 1)
                    if (v.isBlank()) continue
                    if (first == null) first = v
                    if (timed == null && timedMark.containsMatchIn(v)) timed = v
                }
            }
        }
        return timed ?: first
    }

    // ---------- OGG (Vorbis / Opus) ----------
    private fun ogg(s: InputStream): String? {
        // the comment header sits in the first pages; read a generous slice and look for its marker
        val buf = ByteArray(512 * 1024)
        var n = 0
        while (n < buf.size) { val r = s.read(buf, n, buf.size - n); if (r < 0) break; n += r }
        if (n < 64) return null
        val b = buf.copyOf(n)
        val opus = indexOf(b, "OpusTags".toByteArray(Charsets.ISO_8859_1))
        val at = if (opus >= 0) opus + 8
            else indexOf(b, byteArrayOf(3, 'v'.code.toByte(), 'o'.code.toByte(), 'r'.code.toByte(), 'b'.code.toByte(), 'i'.code.toByte(), 's'.code.toByte())).let { if (it >= 0) it + 7 else -1 }
        if (at < 0 || at >= b.size) return null
        return vorbis(b.copyOfRange(at, b.size))
    }

    private fun indexOf(b: ByteArray, key: ByteArray): Int {
        var i = 0
        outer@ while (i + key.size <= b.size) {
            for (j in key.indices) if (b[i + j] != key[j]) { i++; continue@outer }
            return i
        }
        return -1
    }

    // ---------- M4A / AAC / ALAC ----------
    private fun m4a(s: InputStream): String? {
        while (true) {
            val h = ByteArray(8); if (!readFully(s, h, 8)) return null
            var size = be32(h, 0).toLong() and 0xFFFFFFFFL
            val type = String(h, 4, 4, Charsets.ISO_8859_1)
            var hdr = 8L
            if (size == 1L) {
                val e = ByteArray(8); if (!readFully(s, e, 8)) return null
                size = ByteBuffer.wrap(e).long; hdr = 16L
            }
            if (size == 0L) return null
            if (type == "moov") {
                val n = size - hdr
                if (n <= 0 || n > 32L * 1024 * 1024) return null
                val b = ByteArray(n.toInt()); if (!readFully(s, b, n.toInt())) return null
                return ilst(b)
            }
            skipFully(s, size - hdr)
        }
    }

    private fun ilst(b: ByteArray): String? {
        var i = 0
        while (i + 24 < b.size) {
            if (b[i] == 0xA9.toByte() && b[i + 1] == 'l'.code.toByte() && b[i + 2] == 'y'.code.toByte() && b[i + 3] == 'r'.code.toByte()) {
                val ds = i + 4
                val dsz = be32(b, ds)
                if (dsz > 16 && ds + dsz <= b.size) return String(b, ds + 16, dsz - 16, Charsets.UTF_8)
            }
            i++
        }
        return null
    }

    // ---------- helpers ----------
    private fun readFully(s: InputStream, b: ByteArray, n: Int): Boolean {
        var o = 0
        while (o < n) { val r = s.read(b, o, n - o); if (r < 0) return false; o += r }
        return true
    }
    private fun skipFully(s: InputStream, n: Long) {
        var left = n
        while (left > 0) {
            val k = s.skip(left)
            if (k <= 0) { if (s.read() < 0) return; left-- } else left -= k
        }
    }
    private fun syncsafe(b: ByteArray, o: Int) =
        ((b[o].toInt() and 0x7F) shl 21) or ((b[o + 1].toInt() and 0x7F) shl 14) or ((b[o + 2].toInt() and 0x7F) shl 7) or (b[o + 3].toInt() and 0x7F)
    private fun be32(b: ByteArray, o: Int) =
        ((b[o].toInt() and 255) shl 24) or ((b[o + 1].toInt() and 255) shl 16) or ((b[o + 2].toInt() and 255) shl 8) or (b[o + 3].toInt() and 255)
    private fun le32(b: ByteArray, o: Int) =
        (b[o].toInt() and 255) or ((b[o + 1].toInt() and 255) shl 8) or ((b[o + 2].toInt() and 255) shl 16) or ((b[o + 3].toInt() and 255) shl 24)
}
