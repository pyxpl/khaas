package com.khaas.player.lyrics

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.util.zip.CRC32

/**
 * Writes lyrics and cover art INTO the audio file (MP3 / FLAC / M4A). No library.
 *
 * Safety: the new file is built next to the original under a temporary name. Before the original is replaced, the audio
 * data is compared byte-for-byte (CRC) with the original and the new tag is read back. If any check fails the original
 * is never touched. Needs "All files access" because it writes the file directly.
 */
object TagWriter {
    sealed interface Result {
        object Ok : Result
        class Fail(val reason: String) : Result
    }

    /** lyrics == null: leave as is. Blank lyrics: remove them from the file. */
    private class Change(val lyrics: String?, val cover: ByteArray?, val mime: String?)

    fun writeLyrics(file: File, text: String): Result =
        rewriteFile(file, Change(text.replace("\r\n", "\n").trim(), null, null))

    /** Adds [image] as the front cover. Returns Ok without changing anything if the format is not JPEG or PNG. */
    fun writeCover(file: File, image: ByteArray): Result {
        val mime = when {
            image.size > 4 && u(image, 0) == 0xFF && u(image, 1) == 0xD8 -> "image/jpeg"
            image.size > 8 && u(image, 1) == 'P'.code && u(image, 2) == 'N'.code && u(image, 3) == 'G'.code -> "image/png"
            else -> return Result.Fail("The cover is not a JPEG or PNG image.")
        }
        return rewriteFile(file, Change(null, image, mime))
    }

    private fun rewriteFile(file: File, c: Change): Result {
        if (!file.isFile || !file.canWrite()) return Result.Fail("Can't write to this music file (no permission).")
        val tmp = File(file.parentFile, "." + file.name + ".khaas.tmp")
        val backup = File(file.parentFile, "." + file.name + ".khaas.bak")
        try {
            // Recover the untouched original if a previous fallback copy was interrupted or the process died mid-replace.
            if (backup.exists()) {
                if (file.exists() && !file.delete()) return Result.Fail("A previous safe-save backup needs recovery; the original was preserved.")
                if (!backup.renameTo(file)) return Result.Fail("Couldn't recover the original music file; its backup was preserved.")
            }
            val head = ByteArray(12)
            val n = RandomAccessFile(file, "r").use { it.read(head) }
            if (n < 12) return Result.Fail("This file is too small to hold tags.")
            val fmt = when {
                head[0] == 'I'.code.toByte() && head[1] == 'D'.code.toByte() && head[2] == '3'.code.toByte() -> "mp3"
                head[0] == 'f'.code.toByte() && head[1] == 'L'.code.toByte() && head[2] == 'a'.code.toByte() && head[3] == 'C'.code.toByte() -> "flac"
                head[4] == 'f'.code.toByte() && head[5] == 't'.code.toByte() && head[6] == 'y'.code.toByte() && head[7] == 'p'.code.toByte() -> "m4a"
                u(head, 0) == 0xFF && (u(head, 1) and 0xE0) == 0xE0 -> "mp3"
                else -> return Result.Fail("This file type can't hold embedded tags. MP3, FLAC and M4A are supported.")
            }
            var same = false
            when (fmt) {
                "mp3" -> { val (o, nw) = Mp3.rewrite(file, tmp, c); same = sameAudio(file, o, tmp, nw) }
                "flac" -> { val (o, nw) = Flac.rewrite(file, tmp, c); same = sameAudio(file, o, tmp, nw) }
                else -> { M4a.rewrite(file, tmp, c); same = M4a.sameMdat(file, tmp) }
            }
            if (!same) { tmp.delete(); return Result.Fail("Safety check failed. The music file was left untouched.") }
            if (c.lyrics != null) {
                val got = TagReader.lyricsFromFile(tmp)
                val ok = if (c.lyrics.isBlank()) got == null
                else got != null && got.lines.size == TagReader.fromText(c.lyrics).lines.size
                if (!ok) { tmp.delete(); return Result.Fail("Safety check failed. The music file was left untouched.") }
            }
            if (!tmp.renameTo(file)) {
                // Some document providers / filesystems refuse replacing an existing file with renameTo().
                // Move the original aside first; never stream over the only copy of the user's music.
                if (!file.renameTo(backup)) return Result.Fail("The safe replacement was unavailable; the original music file was left untouched.")
                try {
                    tmp.copyTo(file, overwrite = false)
                    if (!file.isFile || file.length() != tmp.length() ||
                        crc(file, 0L, file.length()) != crc(tmp, 0L, tmp.length())) {
                        throw IOException("replacement copy failed its integrity check")
                    }
                    tmp.delete()
                } catch (copyError: Throwable) {
                    file.delete()
                    if (!backup.renameTo(file)) throw IOException("replacement failed and the original backup could not be restored", copyError)
                    throw copyError
                }
            }
            backup.delete()
            return Result.Ok
        } catch (e: IOException) {
            tmp.delete()
            if (backup.exists() && !file.exists()) backup.renameTo(file)
            return Result.Fail(e.message ?: "Couldn't write to the music file.")
        } catch (e: Throwable) {
            tmp.delete()
            if (backup.exists() && !file.exists()) backup.renameTo(file)
            return Result.Fail("Couldn't write to the music file. The original was preserved.")
        }
    }

    // ------------------------------------------------------------------ MP3 (ID3v2.3 / v2.4)
    private object Mp3 {
        /** Returns (audio start in the old file, audio start in the new file). */
        fun rewrite(src: File, dst: File, c: Change): Pair<Long, Long> {
            RandomAccessFile(src, "r").use { raf ->
                val h = ByteArray(10)
                var ver = 4
                var oldAudio = 0L
                val kept = ArrayList<ByteArray>()
                val hasTag = raf.read(h) == 10 && h[0] == 'I'.code.toByte() && h[1] == 'D'.code.toByte() && h[2] == '3'.code.toByte()
                if (hasTag) {
                    ver = h[3].toInt()
                    val flags = u(h, 5)
                    if (ver != 3 && ver != 4) throw IOException("This MP3 has an old ID3v2.$ver tag that can't be edited safely.")
                    if ((flags and 0x80) != 0) throw IOException("This MP3's tag uses unsynchronisation and can't be edited safely.")
                    val size = syncsafe(h, 6)
                    if (size < 0 || size > 64 * 1024 * 1024) throw IOException("This MP3's tag looks damaged.")
                    val body = ByteArray(size)
                    raf.readFully(body)
                    oldAudio = 10L + size + (if (ver == 4 && (flags and 0x10) != 0) 10 else 0)
                    var p = 0
                    if ((flags and 0x40) != 0 && size >= 4) p = if (ver == 4) syncsafe(body, 0) else be32(body, 0) + 4
                    while (p + 10 <= size) {
                        if (body[p] == 0.toByte()) break
                        val id = String(body, p, 4, Charsets.ISO_8859_1)
                        val fs = if (ver == 4) syncsafe(body, p + 4) else be32(body, p + 4)
                        val end = p + 10 + fs
                        if (fs < 0 || end > size) break
                        val drop = (c.lyrics != null && id == "USLT") || (c.cover != null && id == "APIC")
                        if (!drop) kept.add(body.copyOfRange(p, end))
                        p = end
                    }
                }
                val frames = ArrayList<ByteArray>(kept)
                val lyr = c.lyrics
                if (lyr != null && lyr.isNotBlank()) frames.add(usltFrame(lyr, ver))
                if (c.cover != null) frames.add(apicFrame(c.cover, c.mime ?: "image/jpeg", ver))
                val payload = frames.sumOf { it.size }
                val padding = 512
                val tagSize = payload + padding
                BufferedOutputStream(FileOutputStream(dst), 64 * 1024).use { out ->
                    out.write(byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), ver.toByte(), 0, 0))
                    out.write(syncsafeBytes(tagSize))
                    frames.forEach { out.write(it) }
                    out.write(ByteArray(padding))
                    copyRange(raf, oldAudio, raf.length(), out)
                }
                return oldAudio to (10L + tagSize)
            }
        }

        private fun frame(id: String, body: ByteArray, ver: Int): ByteArray {
            val size = if (ver == 4) syncsafeBytes(body.size) else be32Bytes(body.size)
            return id.toByteArray(Charsets.ISO_8859_1) + size + byteArrayOf(0, 0) + body
        }

        private fun usltFrame(text: String, ver: Int): ByteArray {
            val lang = "eng".toByteArray(Charsets.ISO_8859_1)
            val body = if (ver == 4) {
                byteArrayOf(3) + lang + byteArrayOf(0) + text.toByteArray(Charsets.UTF_8)
            } else {
                byteArrayOf(1) + lang + byteArrayOf(0, 0) + byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + text.toByteArray(Charsets.UTF_16LE)
            }
            return frame("USLT", body, ver)
        }

        private fun apicFrame(img: ByteArray, mime: String, ver: Int): ByteArray {
            val body = byteArrayOf(0) + mime.toByteArray(Charsets.ISO_8859_1) + byteArrayOf(0, 3, 0) + img
            return frame("APIC", body, ver)
        }
    }

    // ------------------------------------------------------------------ FLAC
    private object Flac {
        private class Blk(val type: Int, val data: ByteArray)

        fun rewrite(src: File, dst: File, c: Change): Pair<Long, Long> {
            RandomAccessFile(src, "r").use { raf ->
                val magic = ByteArray(4)
                raf.readFully(magic)
                val blocks = ArrayList<Blk>()
                while (true) {
                    val hd = ByteArray(4)
                    raf.readFully(hd)
                    val last = (u(hd, 0) and 0x80) != 0
                    val type = u(hd, 0) and 0x7F
                    val len = (u(hd, 1) shl 16) or (u(hd, 2) shl 8) or u(hd, 3)
                    if (len > 32 * 1024 * 1024) throw IOException("This FLAC's metadata looks damaged.")
                    val data = ByteArray(len)
                    raf.readFully(data)
                    blocks.add(Blk(type, data))
                    if (last) break
                }
                val oldAudio = raf.filePointer
                val out = ArrayList<Blk>()
                var vorbisDone = false
                val lyr = c.lyrics
                for (b in blocks) {
                    when {
                        b.type == 1 -> {}
                        b.type == 6 && c.cover != null -> {}
                        b.type == 4 && lyr != null -> { out.add(Blk(4, vorbis(b.data, lyr))); vorbisDone = true }
                        else -> out.add(b)
                    }
                }
                if (lyr != null && !vorbisDone && lyr.isNotBlank()) out.add(Blk(4, vorbis(null, lyr)))
                if (c.cover != null) out.add(Blk(6, picture(c.cover, c.mime ?: "image/jpeg")))
                out.add(Blk(1, ByteArray(1024)))
                var total = 4L
                BufferedOutputStream(FileOutputStream(dst), 64 * 1024).use { o ->
                    o.write(magic)
                    for ((i, b) in out.withIndex()) {
                        if (b.data.size > 0xFFFFFF) throw IOException("A tag block is too large for FLAC.")
                        val flag = if (i == out.size - 1) 0x80 else 0
                        o.write(byteArrayOf((flag or b.type).toByte(), (b.data.size ushr 16).toByte(), (b.data.size ushr 8).toByte(), b.data.size.toByte()))
                        o.write(b.data)
                        total += 4 + b.data.size
                    }
                    copyRange(raf, oldAudio, raf.length(), o)
                }
                return oldAudio to total
            }
        }

        private fun vorbis(old: ByteArray?, lyrics: String): ByteArray {
            var vendor = "Khaas".toByteArray(Charsets.UTF_8)
            val comments = ArrayList<ByteArray>()
            if (old != null && old.size >= 8) {
                var p = 0
                val vl = le32(old, p)
                if (vl >= 0 && 4 + vl + 4 <= old.size) {
                    vendor = old.copyOfRange(4, 4 + vl)
                    p = 4 + vl
                    val n = le32(old, p); p += 4
                    var i = 0
                    while (i < n && p + 4 <= old.size) {
                        val l = le32(old, p); p += 4
                        if (l < 0 || p + l > old.size) break
                        val item = old.copyOfRange(p, p + l); p += l
                        val eq = item.indexOf('='.code.toByte())
                        val key = if (eq > 0) String(item, 0, eq, Charsets.UTF_8).uppercase() else ""
                        val isLyric = key == "LYRICS" || key == "UNSYNCEDLYRICS" || key == "SYNCEDLYRICS" || key == "LYRICS_SYNCED"
                        if (!isLyric) comments.add(item)
                        i++
                    }
                }
            }
            if (lyrics.isNotBlank()) comments.add("LYRICS=$lyrics".toByteArray(Charsets.UTF_8))
            val bos = java.io.ByteArrayOutputStream()
            bos.write(le32Bytes(vendor.size)); bos.write(vendor)
            bos.write(le32Bytes(comments.size))
            for (cm in comments) { bos.write(le32Bytes(cm.size)); bos.write(cm) }
            return bos.toByteArray()
        }

        private fun picture(img: ByteArray, mime: String): ByteArray {
            val m = mime.toByteArray(Charsets.ISO_8859_1)
            val bos = java.io.ByteArrayOutputStream()
            bos.write(be32Bytes(3))
            bos.write(be32Bytes(m.size)); bos.write(m)
            bos.write(be32Bytes(0))
            bos.write(be32Bytes(0)); bos.write(be32Bytes(0)); bos.write(be32Bytes(0)); bos.write(be32Bytes(0))
            bos.write(be32Bytes(img.size)); bos.write(img)
            return bos.toByteArray()
        }
    }

    // ------------------------------------------------------------------ M4A / AAC / ALAC
    private object M4a {
        private class Box(val type: String, var payload: ByteArray)
        private class Top(val type: String, val pos: Long, val size: Long, val hdr: Long)

        private val HDLR = byteArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 'm'.code.toByte(), 'd'.code.toByte(), 'i'.code.toByte(), 'r'.code.toByte(),
            'a'.code.toByte(), 'p'.code.toByte(), 'p'.code.toByte(), 'l'.code.toByte(), 0, 0, 0, 0, 0, 0, 0, 0, 0)

        private fun tops(raf: RandomAccessFile): List<Top> {
            val len = raf.length()
            val list = ArrayList<Top>()
            var pos = 0L
            while (pos + 8 <= len) {
                raf.seek(pos)
                val h = ByteArray(8)
                raf.readFully(h)
                var size = be32(h, 0).toLong() and 0xFFFFFFFFL
                val type = String(h, 4, 4, Charsets.ISO_8859_1)
                var hdr = 8L
                if (size == 1L) {
                    val e = ByteArray(8); raf.readFully(e)
                    size = ByteBuffer.wrap(e).long; hdr = 16L
                } else if (size == 0L) size = len - pos
                if (size < hdr || pos + size > len) throw IOException("This M4A file's structure can't be read safely.")
                list.add(Top(type, pos, size, hdr))
                pos += size
            }
            if (pos != len) throw IOException("This M4A file has extra data and can't be edited safely.")
            return list
        }

        fun rewrite(src: File, dst: File, c: Change) {
            RandomAccessFile(src, "r").use { raf ->
                val all = tops(raf)
                if (all.any { it.type == "moof" }) throw IOException("Fragmented M4A files can't be edited.")
                val moovBox = all.firstOrNull { it.type == "moov" } ?: throw IOException("This M4A has no metadata section.")
                if (moovBox.hdr != 8L || moovBox.size > 64L * 1024 * 1024) throw IOException("This M4A's metadata can't be edited safely.")
                val mdatPos = all.firstOrNull { it.type == "mdat" }?.pos ?: -1L
                val moov = ByteArray(moovBox.size.toInt())
                raf.seek(moovBox.pos); raf.readFully(moov)
                val newMoov = editMoov(moov, c)
                val delta = newMoov.size - moov.size
                if (delta != 0 && mdatPos > moovBox.pos) patchOffsets(newMoov, 8, newMoov.size, delta)
                BufferedOutputStream(FileOutputStream(dst), 64 * 1024).use { out ->
                    copyRange(raf, 0, moovBox.pos, out)
                    out.write(newMoov)
                    copyRange(raf, moovBox.pos + moovBox.size, raf.length(), out)
                }
            }
        }

        fun sameMdat(a: File, b: File): Boolean {
            val (pa, sa) = mdat(a) ?: return false
            val (pb, sb) = mdat(b) ?: return false
            return sa == sb && crc(a, pa, pa + sa) == crc(b, pb, pb + sb)
        }

        private fun mdat(f: File): Pair<Long, Long>? = RandomAccessFile(f, "r").use { raf ->
            tops(raf).firstOrNull { it.type == "mdat" }?.let { (it.pos + it.hdr) to (it.size - it.hdr) }
        }

        private fun parse(b: ByteArray, from: Int, to: Int): MutableList<Box> {
            val list = ArrayList<Box>()
            var p = from
            while (p + 8 <= to) {
                val size = be32(b, p)
                if (size < 8 || p + size > to) throw IOException("This M4A's metadata can't be read safely.")
                list.add(Box(String(b, p + 4, 4, Charsets.ISO_8859_1), b.copyOfRange(p + 8, p + size)))
                p += size
            }
            return list
        }

        private fun ser(list: List<Box>): ByteArray {
            val bos = java.io.ByteArrayOutputStream()
            for (bx in list) {
                bos.write(be32Bytes(8 + bx.payload.size))
                bos.write(bx.type.toByteArray(Charsets.ISO_8859_1))
                bos.write(bx.payload)
            }
            return bos.toByteArray()
        }

        private fun item(type: String, dataType: Int, bytes: ByteArray): Box {
            val data = Box("data", byteArrayOf(0, 0, 0, dataType.toByte(), 0, 0, 0, 0) + bytes)
            return Box(type, ser(listOf(data)))
        }

        private fun editMoov(moov: ByteArray, c: Change): ByteArray {
            val top = parse(moov, 8, moov.size)
            var udta = top.firstOrNull { it.type == "udta" }
            if (udta == null) { udta = Box("udta", ByteArray(0)); top.add(udta) }
            val uKids = parse(udta.payload, 0, udta.payload.size)
            var meta = uKids.firstOrNull { it.type == "meta" }
            val mKids: MutableList<Box>
            if (meta == null) {
                meta = Box("meta", ByteArray(4)); uKids.add(meta)
                mKids = mutableListOf(Box("hdlr", HDLR))
            } else {
                if (meta.payload.size < 4) throw IOException("This M4A's metadata can't be read safely.")
                mKids = parse(meta.payload, 4, meta.payload.size)
            }
            var ilst = mKids.firstOrNull { it.type == "ilst" }
            if (ilst == null) { ilst = Box("ilst", ByteArray(0)); mKids.add(ilst) }
            val items = parse(ilst.payload, 0, ilst.payload.size)
            val lyr = c.lyrics
            if (lyr != null) {
                items.removeAll { it.type == "\u00A9lyr" }
                if (lyr.isNotBlank()) items.add(item("\u00A9lyr", 1, lyr.toByteArray(Charsets.UTF_8)))
            }
            if (c.cover != null) {
                items.removeAll { it.type == "covr" }
                items.add(item("covr", if (c.mime == "image/png") 14 else 13, c.cover))
            }
            ilst.payload = ser(items)
            meta.payload = meta.payload.copyOfRange(0, 4) + ser(mKids)
            udta.payload = ser(uKids)
            val inner = ser(top)
            return be32Bytes(8 + inner.size) + "moov".toByteArray(Charsets.ISO_8859_1) + inner
        }

        /** When the metadata grows or shrinks and the audio comes after it, every chunk offset must move by the same amount. */
        private fun patchOffsets(b: ByteArray, from: Int, to: Int, delta: Int) {
            var p = from
            while (p + 8 <= to) {
                val size = be32(b, p)
                if (size < 8 || p + size > to) return
                when (String(b, p + 4, 4, Charsets.ISO_8859_1)) {
                    "trak", "mdia", "minf", "stbl" -> patchOffsets(b, p + 8, p + size, delta)
                    "stco" -> {
                        val n = be32(b, p + 12)
                        var q = p + 16
                        repeat(n) { putBe32(b, q, be32(b, q) + delta); q += 4 }
                    }
                    "co64" -> {
                        val n = be32(b, p + 12)
                        var q = p + 16
                        repeat(n) {
                            val v = ByteBuffer.wrap(b, q, 8).long + delta
                            ByteBuffer.wrap(b, q, 8).putLong(v)
                            q += 8
                        }
                    }
                }
                p += size
            }
        }
    }

    // ------------------------------------------------------------------ helpers
    private fun sameAudio(a: File, aStart: Long, b: File, bStart: Long): Boolean =
        (a.length() - aStart) == (b.length() - bStart) && crc(a, aStart, a.length()) == crc(b, bStart, b.length())

    private fun crc(f: File, from: Long, to: Long): Long {
        val c = CRC32()
        RandomAccessFile(f, "r").use { raf ->
            raf.seek(from)
            var left = to - from
            val buf = ByteArray(64 * 1024)
            while (left > 0) {
                val n = raf.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                if (n < 0) break
                c.update(buf, 0, n)
                left -= n
            }
        }
        return c.value
    }

    private fun copyRange(raf: RandomAccessFile, from: Long, to: Long, out: java.io.OutputStream) {
        raf.seek(from)
        var left = to - from
        val buf = ByteArray(64 * 1024)
        while (left > 0) {
            val n = raf.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            if (n < 0) throw IOException("Unexpected end of the music file.")
            out.write(buf, 0, n)
            left -= n
        }
    }

    private fun u(b: ByteArray, i: Int) = b[i].toInt() and 255
    private fun syncsafe(b: ByteArray, o: Int) = (u(b, o) and 0x7F shl 21) or (u(b, o + 1) and 0x7F shl 14) or (u(b, o + 2) and 0x7F shl 7) or (u(b, o + 3) and 0x7F)
    private fun syncsafeBytes(n: Int) = byteArrayOf(((n shr 21) and 0x7F).toByte(), ((n shr 14) and 0x7F).toByte(), ((n shr 7) and 0x7F).toByte(), (n and 0x7F).toByte())
    private fun be32(b: ByteArray, o: Int) = (u(b, o) shl 24) or (u(b, o + 1) shl 16) or (u(b, o + 2) shl 8) or u(b, o + 3)
    private fun le32(b: ByteArray, o: Int) = u(b, o) or (u(b, o + 1) shl 8) or (u(b, o + 2) shl 16) or (u(b, o + 3) shl 24)
    private fun be32Bytes(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())
    private fun le32Bytes(v: Int) = byteArrayOf(v.toByte(), (v ushr 8).toByte(), (v ushr 16).toByte(), (v ushr 24).toByte())
    private fun putBe32(b: ByteArray, o: Int, v: Int) { b[o] = (v ushr 24).toByte(); b[o + 1] = (v ushr 16).toByte(); b[o + 2] = (v ushr 8).toByte(); b[o + 3] = v.toByte() }
}
