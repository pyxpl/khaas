package com.khaas.player.stems

import com.khaas.player.nativecore.KhaasCore
import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile

/**
 * Lossless FLAC for the stems. Pure Kotlin (no Android types), so it can be tested on a computer.
 * 16-bit stereo 44.1 kHz only. The files are normal FLAC files (any player opens them) with a seek table, so seeking is instant.
 * What goes in comes out bit for bit: nothing is ever degraded.
 */
internal const val FLAC_BLOCK = 4096
private const val NATIVE_WINDOW = 1 shl 15      // bytes of read-ahead the native frame decoder wants (a 4096-sample frame is at most ~18 KB)

private val CRC8 = IntArray(256).also { t -> for (i in 0..255) { var c = i; repeat(8) { c = if (c and 0x80 != 0) (c shl 1) xor 0x07 else c shl 1 }; t[i] = c and 0xFF } }
private val CRC16 = IntArray(256).also { t -> for (i in 0..255) { var c = i shl 8; repeat(8) { c = if (c and 0x8000 != 0) (c shl 1) xor 0x8005 else c shl 1 }; t[i] = c and 0xFFFF } }

/** Anything the player can pull stereo 16-bit frames from: a FLAC stem, or an older raw PCM stem. */
internal interface StemSource : Closeable {
    val totalFrames: Long
    /** Fills [dst] (interleaved L R) with up to [frames] frames, returns how many (0 = the end). */
    fun read(dst: ShortArray, frames: Int): Int
    fun seek(frame: Long)
}

internal class PcmSource(file: File) : StemSource {
    private val raf = RandomAccessFile(file, "r")
    private val tmp = ByteArray(8192)
    override val totalFrames: Long = file.length() / 4
    override fun read(dst: ShortArray, frames: Int): Int {
        val n = raf.read(tmp, 0, minOf(frames * 4, tmp.size)).let { if (it <= 0) 0 else it / 4 }
        for (i in 0 until n * 2) dst[i] = ((tmp[i * 2].toInt() and 255) or (tmp[i * 2 + 1].toInt() shl 8)).toShort()
        return n
    }
    override fun seek(frame: Long) { raf.seek(frame * 4) }
    override fun close() { runCatching { raf.close() } }
}

internal fun openStem(file: File): StemSource = if (file.name.endsWith(".flac")) FlacReader(file) else PcmSource(file)

// ============================== writer ==============================

private class Bits(cap: Int = 1 shl 16) {
    var buf = ByteArray(cap); var len = 0
    private var acc = 0L; private var n = 0
    private fun ensure(extra: Int) { if (len + extra > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, len + extra)) }
    fun reset() { len = 0; acc = 0; n = 0 }
    fun put(v: Int, bits: Int) {                // v's low [bits] bits, 0..32
        if (bits == 0) return
        acc = (acc shl bits) or (v.toLong() and ((1L shl bits) - 1)); n += bits
        ensure(8)
        while (n >= 8) { buf[len++] = (acc ushr (n - 8)).toByte(); n -= 8 }
        acc = acc and ((1L shl n) - 1)
    }
    fun putLong(v: Long, bits: Int) { if (bits > 32) { put((v ushr 32).toInt(), bits - 32); put(v.toInt(), 32) } else put(v.toInt(), bits) }
    fun unary(q: Int) { var r = q; while (r >= 24) { put(0, 24); r -= 24 }; put(1, r + 1) }   // q zeros, then a one
    fun align() { if (n > 0) put(0, 8 - n) }
    val bitCount: Long get() = len * 8L + n
    val restBits: Int get() = n
    fun tail(): Int = acc.toInt()
}

internal class FlacWriter(private val file: File, private val declaredFrames: Long) : Closeable {
    private val raf = RandomAccessFile(file, "rw")
    private val entries = ((declaredFrames + FLAC_BLOCK - 1) / FLAC_BLOCK).toInt().coerceAtLeast(1)
    private val firstFrame = 4 + 4 + 34 + 4 + 18L * entries
    private val left = IntArray(FLAC_BLOCK); private val right = IntArray(FLAC_BLOCK)
    private var fill = 0
    private var frameNo = 0
    private var offset = 0L                              // bytes written after the metadata
    private var total = 0L
    private var minSize = Int.MAX_VALUE; private var maxSize = 0
    private val seekSample = LongArray(entries) { -1L }; private val seekOff = LongArray(entries); private val seekLen = IntArray(entries)
    private val frame = Bits(); private val sub = Array(2) { Bits() }; private val tryA = Bits(); private val tryB = Bits()
    private val out = ByteArray(1 shl 17); private var outLen = 0
    private val mid = IntArray(FLAC_BLOCK); private val side = IntArray(FLAC_BLOCK)
    private val res = IntArray(FLAC_BLOCK); private val res2 = IntArray(FLAC_BLOCK)
    private val dwin = DoubleArray(FLAC_BLOCK); private val win = DoubleArray(FLAC_BLOCK).also { w ->
        // Tukey(0.5) window, built once for the full block size
        val n = FLAC_BLOCK; val taper = n / 4
        for (i in 0 until n) w[i] = when { i < taper -> 0.5 - 0.5 * Math.cos(Math.PI * i / taper); i >= n - taper -> 0.5 - 0.5 * Math.cos(Math.PI * (n - 1 - i) / taper); else -> 1.0 }
    }
    private val warm = IntArray(0)

    init {
        raf.setLength(0)
        raf.write(ByteArray(firstFrame.toInt()))          // metadata is written for real in close()
        raf.seek(firstFrame)
    }

    /** [frames] frames of interleaved little-endian 16-bit stereo in [pcm]. */
    fun write(pcm: ByteArray, frames: Int) {
        var p = 0
        for (f in 0 until frames) {
            left[fill] = ((pcm[p].toInt() and 255) or (pcm[p + 1].toInt() shl 8)).toShort().toInt()
            right[fill] = ((pcm[p + 2].toInt() and 255) or (pcm[p + 3].toInt() shl 8)).toShort().toInt()
            p += 4
            if (++fill == FLAC_BLOCK) { encodeBlock(FLAC_BLOCK); fill = 0 }
        }
    }

    override fun close() {
        try {
            if (fill > 0) { encodeBlock(fill); fill = 0 }
            flushOut()
            // STREAMINFO
            val h = Bits(64)
            h.put(FLAC_BLOCK, 16); h.put(FLAC_BLOCK, 16)
            h.put(if (minSize == Int.MAX_VALUE) 0 else minSize, 24); h.put(maxSize, 24)
            h.put(44100, 20); h.put(1, 3); h.put(15, 5); h.putLong(total, 36)
            for (i in 0 until 4) h.put(0, 32)               // MD5 unknown (allowed)
            raf.seek(0)
            raf.write(byteArrayOf('f'.code.toByte(), 'L'.code.toByte(), 'a'.code.toByte(), 'C'.code.toByte(), 0, 0, 0, 34))
            raf.write(h.buf, 0, h.len)
            // SEEKTABLE (last metadata block)
            val s = Bits(18 * entries + 8)
            s.put(0x83, 8); s.put(18 * entries, 24)
            for (i in 0 until entries) {
                if (seekSample[i] < 0) { s.put(-1, 32); s.put(-1, 32); s.put(0, 32); s.put(0, 32); s.put(0, 16) }
                else { s.putLong(seekSample[i], 64); s.putLong(seekOff[i], 64); s.put(seekLen[i], 16) }
            }
            raf.write(s.buf, 0, s.len)
        } finally { runCatching { raf.close() } }
    }

    private fun flushOut() { if (outLen > 0) { raf.write(out, 0, outLen); outLen = 0 } }

    private val nativeFrame = ByteArray(1 shl 16)

    private fun encodeBlock(n: Int) {
        // The Rust encoder makes the identical frame (tested byte for byte); Kotlin below stays as the reference and the fallback.
        val nativeLen = KhaasCore.flacEncode(left, right, n, frameNo.toLong(), win, nativeFrame)
        if (nativeLen > 0) { commit(nativeFrame, nativeLen, n); return }
        // pick the stereo mode by a cheap estimate (sum of |2nd difference|), then do the real search on the two channels kept
        for (i in 0 until n) { mid[i] = (left[i] + right[i]) shr 1; side[i] = left[i] - right[i] }
        val el = est(left, n); val er = est(right, n); val em = est(mid, n); val es = est(side, n)
        val indep = el + er; val ls = el + es; val rs = er + es; val ms = em + es
        val best = minOf(indep, ls, rs, ms)
        val assign: Int; val a: IntArray; val b: IntArray
        when (best) {
            ms -> { assign = 10; a = mid; b = side }
            ls -> { assign = 8; a = left; b = side }
            rs -> { assign = 9; a = side; b = right }
            else -> { assign = 1; a = left; b = right }
        }
        val bpsA = if (assign == 9) 17 else 16
        val bpsB = if (assign == 8 || assign == 10) 17 else 16
        encodeSub(a, n, bpsA, sub[0]); encodeSub(b, n, bpsB, sub[1])

        val f = frame; f.reset()
        f.put(0xFFF8, 16)                                     // sync, fixed block size
        val bsCode = when { n == 4096 -> 12; n <= 256 -> 6; else -> 7 }
        f.put(bsCode, 4); f.put(9, 4); f.put(assign, 4); f.put(4, 3); f.put(0, 1)
        utf8(f, frameNo.toLong())
        if (bsCode == 6) f.put(n - 1, 8) else if (bsCode == 7) f.put(n - 1, 16)
        var c8 = 0; for (i in 0 until f.len) c8 = CRC8[c8 xor (f.buf[i].toInt() and 255)]
        f.put(c8, 8)
        append(f, sub[0]); append(f, sub[1])
        f.align()
        var c16 = 0; for (i in 0 until f.len) c16 = ((c16 shl 8) and 0xFFFF) xor CRC16[(c16 ushr 8) xor (f.buf[i].toInt() and 255)]
        f.put(c16, 16)

        commit(f.buf, f.len, n)
    }

    /** Records one finished frame in the seek table and the output. */
    private fun commit(buf: ByteArray, len: Int, n: Int) {
        if (frameNo < entries) { seekSample[frameNo] = total; seekOff[frameNo] = offset; seekLen[frameNo] = n }
        if (outLen + len > out.size) flushOut()
        if (len > out.size) raf.write(buf, 0, len) else { System.arraycopy(buf, 0, out, outLen, len); outLen += len }
        offset += len; total += n; frameNo++
        minSize = minOf(minSize, len); maxSize = maxOf(maxSize, len)
    }

    private fun append(dst: Bits, src: Bits) {                // src is a bit stream that may end mid-byte: copy it bit-exactly
        for (i in 0 until src.len) dst.put(src.buf[i].toInt() and 255, 8)
        if (src.restBits > 0) dst.put(src.tail(), src.restBits)
    }

    private fun utf8(b: Bits, v: Long) {
        if (v < 0x80) { b.put(v.toInt(), 8); return }
        var bytes = 2; while (v >= (1L shl (5 * bytes + 1))) bytes++
        b.put(((0xFF00 shr bytes) and 0xFF) or (v ushr (6 * (bytes - 1))).toInt(), 8)
        for (i in bytes - 2 downTo 0) b.put(0x80 or ((v ushr (6 * i)) and 0x3F).toInt(), 8)
    }

    /** Rough cost: sum of |2nd difference|. Only used to choose the stereo mode. */
    private fun est(x: IntArray, n: Int): Long { var s = 0L; for (i in 2 until n) s += Math.abs(x[i] - 2 * x[i - 1] + x[i - 2]).toLong(); return s }

    // ---- one channel -> a subframe, the smallest of: constant, fixed order 0..4, LPC 8 / 12, verbatim ----
    private fun encodeSub(x: IntArray, n: Int, bps: Int, out: Bits) {
        out.reset()
        var same = true; for (i in 1 until n) if (x[i] != x[0]) { same = false; break }
        if (same) { out.put(0, 8); out.put(x[0], bps); return }

        var bestBits = Long.MAX_VALUE; var bestKind = -1; var bestOrder = 0
        // fixed predictors
        val maxFixed = minOf(4, n - 1)
        for (o in 0..maxFixed) {
            fixedResidual(x, n, o, res)
            val bits = 8L + o * bps + riceBits(res, n, o, null, true)
            if (bits < bestBits) { bestBits = bits; bestKind = 0; bestOrder = o }
        }
        // LPC
        var lpcQ: IntArray? = null; var lpcShift = 0; var lpcPrec = 0
        if (n >= 64) {
            for (i in 0 until n) dwin[i] = x[i] * win[if (n == FLAC_BLOCK) i else (i.toLong() * FLAC_BLOCK / n).toInt()]
            val maxO = 12
            val ac = DoubleArray(maxO + 1)
            for (l in 0..maxO) { var s = 0.0; for (i in l until n) s += dwin[i] * dwin[i - l]; ac[l] = s }
            if (ac[0] > 0) {
                ac[0] *= 1.0 + 1e-9
                val coefs = levinson(ac, maxO)
                for (o in intArrayOf(8, 12)) {
                    val q = quantize(coefs[o - 1], o)
                    lpcResidual(x, n, o, q.first, q.second, res2) ?: continue
                    val bits = 8L + 9 + o * q.third + o * bps + riceBits(res2, n, o, null, true)
                    if (bits < bestBits) { bestBits = bits; bestKind = 1; bestOrder = o; lpcQ = q.first; lpcShift = q.second; lpcPrec = q.third }
                }
            }
        }
        val verbatim = 8L + n.toLong() * bps
        if (verbatim <= bestBits) { out.put(2, 8); for (i in 0 until n) out.put(x[i], bps); return }

        if (bestKind == 0) {
            fixedResidual(x, n, bestOrder, res)
            out.put(0x10 or (bestOrder shl 1), 8)             // 0 | 001ooo | 0
            for (i in 0 until bestOrder) out.put(x[i], bps)
        } else {
            lpcResidual(x, n, bestOrder, lpcQ!!, lpcShift, res)
            out.put(0x40 or ((bestOrder - 1) shl 1), 8)       // 0 | 1ooooo | 0
            for (i in 0 until bestOrder) out.put(x[i], bps)
            out.put(lpcPrec - 1, 4); out.put(lpcShift, 5)
            for (i in 0 until bestOrder) out.put(lpcQ[i], lpcPrec)
        }
        riceBits(res, n, bestOrder, out)
    }

    private fun fixedResidual(x: IntArray, n: Int, o: Int, r: IntArray) {
        when (o) {
            0 -> for (i in 0 until n) r[i] = x[i]
            1 -> for (i in 1 until n) r[i] = x[i] - x[i - 1]
            2 -> for (i in 2 until n) r[i] = x[i] - 2 * x[i - 1] + x[i - 2]
            3 -> for (i in 3 until n) r[i] = x[i] - 3 * x[i - 1] + 3 * x[i - 2] - x[i - 3]
            else -> for (i in 4 until n) r[i] = x[i] - 4 * x[i - 1] + 6 * x[i - 2] - 4 * x[i - 3] + x[i - 4]
        }
    }

    private fun levinson(ac: DoubleArray, maxO: Int): Array<DoubleArray> {
        val out = Array(maxO) { DoubleArray(it + 1) }
        val a = DoubleArray(maxO + 1); val tmp = DoubleArray(maxO + 1)
        var err = ac[0]
        for (m in 1..maxO) {
            var k = ac[m]; for (j in 1 until m) k -= a[j] * ac[m - j]
            k /= err
            for (j in 1 until m) tmp[j] = a[j] - k * a[m - j]
            for (j in 1 until m) a[j] = tmp[j]
            a[m] = k
            err *= (1.0 - k * k); if (err <= 0) err = 1e-9
            for (j in 1..m) out[m - 1][j - 1] = a[j]
        }
        return out
    }

    /** -> (quantised coefficients, shift, precision) */
    private fun quantize(c: DoubleArray, o: Int): Triple<IntArray, Int, Int> {
        val prec = 12
        var mx = 0.0; for (v in c) mx = maxOf(mx, Math.abs(v))
        var shift = prec - 1 - (if (mx <= 0) 0 else Math.getExponent(mx) + 1)
        shift = shift.coerceIn(0, 15)
        val lim = (1 shl (prec - 1)) - 1
        val q = IntArray(o); var e = 0.0
        for (i in 0 until o) { e += c[i] * (1 shl shift); val v = Math.round(e).toInt().coerceIn(-lim - 1, lim); q[i] = v; e -= v }
        return Triple(q, shift, prec)
    }

    private fun lpcResidual(x: IntArray, n: Int, o: Int, q: IntArray, shift: Int, r: IntArray): Unit? {
        for (i in o until n) {
            var s = 0L; for (j in 0 until o) s += q[j].toLong() * x[i - 1 - j]
            val d = x[i].toLong() - (s shr shift)
            if (d > 1_000_000_000L || d < -1_000_000_000L) return null
            r[i] = d.toInt()
        }
        return Unit
    }

    /** Bits needed for the residual (after [o] warm-up samples). With [w] != null also writes it. Rice partitions, parameter field 5 bits. */
    private fun riceBits(r: IntArray, n: Int, o: Int, w: Bits?, quick: Boolean = false): Long {
        var bestP = 0; var bestCost = Long.MAX_VALUE
        var maxP = 0; while (maxP < 6 && n % (1 shl (maxP + 1)) == 0 && (n shr (maxP + 1)) > o) maxP++
        val params = IntArray(1 shl maxP)
        val bestParams = IntArray(1 shl maxP)
        val pFrom = if (quick) minOf(4, maxP) else 0
        val pTo = if (quick) minOf(4, maxP) else maxP
        for (p in pFrom..pTo) {
            val parts = 1 shl p; val size = n shr p
            var cost = 6L
            for (k in 0 until parts) {
                val from = if (k == 0) o else k * size; val to = (k + 1) * size
                var sum = 0L; for (i in from until to) { val v = r[i]; sum += ((v shl 1) xor (v shr 31)).toLong() and 0xFFFFFFFFL }
                val cnt = to - from
                var kk = 0; while (kk < 30 && (cnt.toLong() shl (kk + 1)) <= sum) kk++
                val c0 = cnt.toLong() * (kk + 1) + (sum shr kk)
                val c1 = cnt.toLong() * (kk + 2) + (sum shr (kk + 1))
                if (c1 < c0) { kk++; cost += c1 } else cost += c0
                params[k] = kk; cost += 5
            }
            if (cost < bestCost) { bestCost = cost; bestP = p; System.arraycopy(params, 0, bestParams, 0, parts) }
        }
        if (w != null) {
            w.put(1, 2); w.put(bestP, 4)
            val parts = 1 shl bestP; val size = n shr bestP
            for (k in 0 until parts) {
                val kk = bestParams[k]; w.put(kk, 5)
                val from = if (k == 0) o else k * size
                for (i in from until (k + 1) * size) {
                    val v = r[i]; val u = (v shl 1) xor (v shr 31)
                    w.unary(u ushr kk); w.put(u, kk)
                }
            }
        }
        return bestCost
    }
}

// ============================== reader ==============================

internal class FlacReader(file: File) : StemSource {
    private val raf = RandomAccessFile(file, "r")
    private val buf = ByteArray(1 shl 16); private var bufStart = 0L; private var bufLen = 0; private var bufPos = 0
    override var totalFrames = 0L; private set
    private var blockSize = FLAC_BLOCK
    private var firstFrame = 0L
    private var seekOff = LongArray(0); private var seekCount = 0
    private val ch = Array(2) { IntArray(65536) }
    private var blockN = 0; private var blockPos = 0; private var blockStart = 0L
    private var acc = 0L; private var accBits = 0
    private var nativeOk = true

    init {
        val head = ByteArray(4); raf.readFully(head)
        require(String(head) == "fLaC") { "not a FLAC file" }
        var last = false
        while (!last) {
            val h = raf.readInt(); last = h ushr 31 != 0
            val type = (h ushr 24) and 0x7F; val len = h and 0xFFFFFF
            val data = ByteArray(len); raf.readFully(data)
            if (type == 0) {
                blockSize = ((data[0].toInt() and 255) shl 8) or (data[1].toInt() and 255)
                var t = 0L; for (i in 13..17) t = (t shl 8) or (data[i].toLong() and 255)
                totalFrames = t and 0xFFFFFFFFFL
            } else if (type == 3) {
                seekCount = len / 18; seekOff = LongArray(seekCount)
                for (i in 0 until seekCount) { var o = 0L; for (j in 0 until 8) o = (o shl 8) or (data[i * 18 + 8 + j].toLong() and 255); seekOff[i] = o }
            }
        }
        firstFrame = raf.filePointer
        seek(0)
    }

    private fun nextByte(): Int {
        if (bufPos >= bufLen) {
            bufStart += bufLen; raf.seek(bufStart); bufLen = raf.read(buf).coerceAtLeast(0); bufPos = 0
            if (bufLen == 0) throw java.io.EOFException()
        }
        return buf[bufPos++].toInt() and 255
    }
    /** Moves the unread bytes to the front of [buf] and reads more behind them. The bit reader keeps working on the same fields. */
    private fun fillAhead() {
        val rest = bufLen - bufPos
        if (rest > 0 && bufPos > 0) System.arraycopy(buf, bufPos, buf, 0, rest)
        bufStart += bufPos; bufLen = rest; bufPos = 0
        raf.seek(bufStart + bufLen)
        val got = raf.read(buf, bufLen, buf.size - bufLen)
        if (got > 0) bufLen += got
    }
    private fun position(p: Long) { bufStart = p; bufLen = 0; bufPos = 0; acc = 0; accBits = 0 }
    private fun bits(n: Int): Int {
        if (n == 0) return 0
        while (accBits < n) { acc = (acc shl 8) or nextByte().toLong(); accBits += 8 }
        val v = ((acc ushr (accBits - n)) and ((1L shl n) - 1)).toInt()
        accBits -= n
        return v
    }
    private fun signed(n: Int): Int { val v = bits(n); return if (n == 0) 0 else (v shl (32 - n)) shr (32 - n) }
    private fun unary(): Int {
        var q = 0
        while (true) {
            if (accBits == 0) { acc = nextByte().toLong(); accBits = 8 }
            val avail = acc and ((1L shl accBits) - 1)
            if (avail == 0L) { q += accBits; accBits = 0; continue }
            val lz = accBits - (64 - java.lang.Long.numberOfLeadingZeros(avail))
            q += lz; accBits -= lz + 1
            return q
        }
    }

    override fun seek(frame: Long) {
        val f = frame.coerceIn(0L, maxOf(0L, totalFrames - 1))
        val idx = (f / blockSize).toInt().coerceAtMost(maxOf(0, seekCount - 1))
        position(firstFrame + (if (seekCount > 0) seekOff[idx] else 0L))
        blockStart = idx.toLong() * blockSize; blockN = 0; blockPos = 0
        if (decodeNext()) blockPos = (f - blockStart).toInt().coerceIn(0, blockN)
    }

    override fun read(dst: ShortArray, frames: Int): Int {
        var done = 0
        while (done < frames) {
            if (blockPos >= blockN) { if (blockStart + blockN >= totalFrames || !decodeNext()) break }
            val take = minOf(frames - done, blockN - blockPos)
            val l = ch[0]; val r = ch[1]
            for (i in 0 until take) { dst[(done + i) * 2] = l[blockPos + i].toShort(); dst[(done + i) * 2 + 1] = r[blockPos + i].toShort() }
            blockPos += take; done += take
        }
        return done
    }

    /** Decodes the frame at the current position into ch[0] / ch[1]. */
    private fun decodeNext(): Boolean {
        try {
            blockStart += blockN
            accBits = 0
            if (nativeOk) {
                // Rust decodes the whole frame when it fits the read-ahead window; anything it declines (odd or damaged
                // frames) is decoded by the Kotlin code below, exactly as before.
                if (bufLen - bufPos < NATIVE_WINDOW) fillAhead()
                val avail = bufLen - bufPos
                if (avail > 0) {
                    val r = KhaasCore.flacDecode(buf, bufPos, avail, ch[0], ch[1])
                    if (r >= 0) {
                        bufPos += (r ushr 32).toInt(); blockN = (r and 0xFFFFFFFFL).toInt(); blockPos = 0
                        return true
                    }
                    if (r == -1L && avail < NATIVE_WINDOW) { blockN = 0; return false }     // the file ends inside this frame
                    if (r == -2L) nativeOk = false
                }
            }
            if (bits(14) != 0x3FFE) return false
            bits(1); bits(1)
            val bsCode = bits(4); val srCode = bits(4); val assign = bits(4); val sizeCode = bits(3); bits(1)
            val first = bits(8); if (first >= 0x80) { var c = 0; var m = 0x80; while (first and m != 0) { c++; m = m shr 1 }; repeat(c - 1) { bits(8) } }
            val n = when (bsCode) { 1 -> 192; in 2..5 -> 576 shl (bsCode - 2); 6 -> bits(8) + 1; 7 -> bits(16) + 1; in 8..15 -> 256 shl (bsCode - 8); else -> error("bad block size") }
            when (srCode) { 12 -> bits(8); 13, 14 -> bits(16) }
            bits(8)                                                  // header CRC
            val bps = when (sizeCode) { 4 -> 16; 1 -> 8; 2 -> 12; 5 -> 20; 6 -> 24; else -> 16 }
            val chs = if (assign < 8) assign + 1 else 2
            for (c in 0 until chs) {
                val extra = if ((assign == 8 && c == 1) || (assign == 9 && c == 0) || (assign == 10 && c == 1)) 1 else 0
                subframe(ch[c], n, bps + extra)
            }
            when (assign) {
                8 -> for (i in 0 until n) ch[1][i] = ch[0][i] - ch[1][i]
                9 -> for (i in 0 until n) ch[0][i] = ch[0][i] + ch[1][i]
                10 -> for (i in 0 until n) { val s = ch[1][i]; val m = (ch[0][i] shl 1) or (s and 1); ch[0][i] = (m + s) shr 1; ch[1][i] = (m - s) shr 1 }
            }
            if (chs == 1) System.arraycopy(ch[0], 0, ch[1], 0, n)
            accBits = 0; bits(16)                                    // footer CRC (the stream is byte aligned here)
            blockN = n; blockPos = 0
            return true
        } catch (_: java.io.EOFException) { blockN = 0; return false }
    }

    private fun subframe(x: IntArray, n: Int, bps: Int) {
        bits(1)
        val type = bits(6)
        var wasted = 0
        if (bits(1) == 1) wasted = unary() + 1
        val eff = bps - wasted
        when {
            type == 0 -> { val v = signed(eff); for (i in 0 until n) x[i] = v }
            type == 1 -> for (i in 0 until n) x[i] = signed(eff)
            type in 8..15 -> {
                val o = type - 8
                for (i in 0 until o) x[i] = signed(eff)
                residual(x, n, o)
                when (o) {
                    1 -> for (i in 1 until n) x[i] += x[i - 1]
                    2 -> for (i in 2 until n) x[i] += 2 * x[i - 1] - x[i - 2]
                    3 -> for (i in 3 until n) x[i] += 3 * x[i - 1] - 3 * x[i - 2] + x[i - 3]
                    4 -> for (i in 4 until n) x[i] += 4 * x[i - 1] - 6 * x[i - 2] + 4 * x[i - 3] - x[i - 4]
                }
            }
            type >= 32 -> {
                val o = type - 31
                for (i in 0 until o) x[i] = signed(eff)
                val prec = bits(4) + 1; val shift = signed(5)
                val q = IntArray(o) { signed(prec) }
                residual(x, n, o)
                for (i in o until n) {
                    var s = 0L; for (j in 0 until o) s += q[j].toLong() * x[i - 1 - j]
                    x[i] += (s shr shift).toInt()
                }
            }
            else -> error("unsupported FLAC subframe")
        }
        if (wasted > 0) for (i in 0 until n) x[i] = x[i] shl wasted
    }

    private fun residual(x: IntArray, n: Int, o: Int) {
        val method = bits(2); val pOrder = bits(4)
        val parts = 1 shl pOrder; val size = n shr pOrder
        val pbits = if (method == 0) 4 else 5
        for (k in 0 until parts) {
            val rice = bits(pbits)
            val from = if (k == 0) o else k * size; val to = (k + 1) * size
            if (rice == (1 shl pbits) - 1) {                         // escape: raw numbers
                val rb = bits(5); for (i in from until to) x[i] = signed(rb)
            } else for (i in from until to) {
                val q = unary(); val u = (q shl rice) or bits(rice)
                x[i] = (u ushr 1) xor -(u and 1)
            }
        }
    }

    override fun close() { runCatching { raf.close() } }
}
