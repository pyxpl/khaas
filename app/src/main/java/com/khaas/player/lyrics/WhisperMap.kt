package com.khaas.player.lyrics

import com.khaas.player.data.LangDetect
import com.khaas.player.data.SongLang
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Pure Kotlin (no Android types, unit-tested on the JVM): everything between "Whisper heard these words" and "these lyrics have word times".
 *
 * Whisper is NOT used to replace the lyrics. The lyrics the person already has stay the reference text; Whisper only says WHEN words were
 * sung. Words it heard that are not in the lyrics (hallucinations, ad-libs) are dropped; lyric words it did not hear are placed between the
 * words around them or left without word timing when too little was heard.
 */

/** One recognised word in absolute song time. [p] = Whisper's confidence 0..1. */
data class WWord(val text: String, val t0Ms: Long, val t1Ms: Long, val p: Float)

class WChunk(val startMs: Long, val endMs: Long, val words: List<WWord>, val lang: String?)

// ───────────────────────── reading the native output ─────────────────────────

/**
 * The native side returns plain text, one record per line, tab separated:
 *   `L <lang>`                                  detected language
 *   `S <t0cs> <t1cs> <noSpeech> <p> <text>`      one segment (with word splitting on, one word); times in centiseconds from the chunk start
 */
object WhisperOut {
    // NOTE: plain \W is ASCII-only in Java regex and would classify every Devanagari / Gurmukhi / Hangul / Arabic word as "noise".
    private val noise = Regex("""^[\[(♪*].*[\])♪*]$|^[^\p{L}\p{N}\p{M}]+$""")

    fun parse(tsv: String, chunkStartMs: Long, chunkEndMs: Long, noSpeechCut: Float = 0.6f): WChunk {
        val words = ArrayList<WWord>()
        var lang: String? = null
        for (raw in tsv.split('\n')) {
            val f = raw.trimEnd('\r').split('\t')
            if (f.isEmpty()) continue
            when (f[0]) {
                "L" -> lang = f.getOrNull(1)?.takeIf { it.isNotBlank() }
                "S" -> {
                    if (f.size < 6) continue
                    val t0 = f[1].toLongOrNull() ?: continue
                    val t1 = f[2].toLongOrNull() ?: continue
                    if (t0 < 0L || t1 <= t0) continue
                    val ns = f[3].toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 1f
                    val p = f[4].toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
                    val text = f.subList(5, f.size).joinToString("\t").trim()
                    if (text.isEmpty() || noise.matches(text.replace(" ", ""))) continue
                    if (ns > noSpeechCut) continue                                   // ignore segments the model classified as non-speech
                    val parts = text.split(Regex("\\s+")).filter { it.isNotEmpty() && !noise.matches(it) }
                    if (parts.isEmpty()) continue
                    val rawA = chunkStartMs + t0 * 10L
                    val rawB = chunkStartMs + t1 * 10L
                    val a = rawA.coerceIn(chunkStartMs, chunkEndMs)
                    val b = rawB.coerceIn(a, chunkEndMs)
                    if (b - a < 20L) continue
                    val total = parts.sumOf { it.length }.coerceAtLeast(1)
                    var at = a
                    for (w in parts) {                                                // normally one word; if several, split by length
                        val end = if (parts.size == 1) b else min(b, at + (b - a) * w.length / total)
                        words += WWord(w, at, max(at + 20L, end), p); at = end
                    }
                }
            }
        }
        return WChunk(chunkStartMs, chunkEndMs, words, lang)
    }
}

// ───────────────────────── overlapping windows ─────────────────────────

object ChunkMerge {
    /**
     * Whisper looks at 30 s at a time. Windows overlap, and a word is taken from the window whose CORE contains it (the middle of every overlap is
     * the boundary), because words at the edge of a window are the least reliable and would otherwise appear twice. Times are absolute (window
     * start + time inside the window), so there is no drift from one window to the next.
     */
    fun merge(chunks: List<WChunk>): List<WWord> {
        val out = ArrayList<WWord>()
        for ((i, c) in chunks.withIndex()) {
            val from = if (i == 0) Long.MIN_VALUE else (c.startMs + chunks[i - 1].endMs) / 2
            val to = if (i == chunks.size - 1) Long.MAX_VALUE else (chunks[i + 1].startMs + c.endMs) / 2
            for (w in c.words) { val mid = (w.t0Ms + w.t1Ms) / 2; if (mid in from until to) out += w }
        }
        return dropLoops(out.sortedBy { it.t0Ms })
    }

    /** Whisper sometimes loops on one word over music. Keeps at most two of a run of the same word. */
    fun dropLoops(ws: List<WWord>): List<WWord> {
        val out = ArrayList<WWord>(ws.size); var run = 0; var last = ""
        for (w in ws) {
            val k = WordKey.key(w.text)
            if (k == last) run++ else { run = 1; last = k }
            if (run <= 2 || (w.t1Ms - w.t0Ms) > 600L) out += w
        }
        return out
    }

    /** Window starts for a song: 30 s windows that start every 25 s (5 s overlap). */
    fun windows(totalMs: Long, lenMs: Long = 30_000L, overlapMs: Long = 5_000L): List<LongRange> {
        val out = ArrayList<LongRange>(); var s = 0L
        while (s < totalMs) {
            out += s until min(totalMs, s + lenMs)
            if (s + lenMs >= totalMs) break
            s += lenMs - overlapMs
        }
        return out
    }
}

// ───────────────────────── comparing words across scripts ─────────────────────────

object WordKey {
    private val collapse = Regex("(.)\\1+")

    /** Letters only, lower case, Devanagari / Gurmukhi turned into Latin by sound, then folded so "teraa" ~ "tera" ~ "तेरा". */
    fun key(raw: String): String {
        var s = Normalizer.normalize(raw, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
        s = Translit.toLatin(s)
        s = s.filter { it.isLetterOrDigit() }
        return phon(s)
    }

    /** A rough sound skeleton: long vowels short, aspirates plain, doubled letters single. */
    fun phon(x: String): String {
        var s = x
        s = s.replace("ph", "f").replace("ck", "k").replace("q", "k").replace("x", "ks").replace("w", "v").replace("z", "j")
        s = s.replace(Regex("([bcdgjkpt])h"), "$1")                  // bh dh gh jh kh ph th -> b d g j k p t
        s = s.replace("sh", "s").replace("ch", "c")
        s = s.replace("aa", "a").replace("ee", "i").replace("ii", "i").replace("oo", "u").replace("uu", "u").replace("ou", "u").replace("ai", "e").replace("au", "o")
        s = s.replace("y", "i")
        s = collapse.replace(s) { it.groupValues[1] }
        if (s.length > 2) s = s.trimEnd('h')
        return s
    }

    fun sim(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0
        val d = lev(a, b)
        return 1.0 - d.toDouble() / max(a.length, b.length)
    }

    private fun lev(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }; var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            val t = prev; prev = cur; cur = t
        }
        return prev[b.length]
    }
}

/** Which language to tell Whisper, from the lyrics themselves ("auto" when unsure). */
object WhisperLang {
    fun hint(l: Lyrics): String {
        val text = l.lines.joinToString(" ") { it.text }.take(4000)
        var deva = 0; var guru = 0; var arab = 0; var latin = 0; var hang = 0; var kana = 0
        for (c in text) when (c.code) {
            in 0x0900..0x097F -> deva++; in 0x0A00..0x0A7F -> guru++; in 0x0600..0x06FF -> arab++
            in 0xAC00..0xD7AF -> hang++; in 0x3040..0x30FF -> kana++
            else -> if (c in 'A'..'Z' || c in 'a'..'z') latin++
        }
        val top = maxOf(deva, guru, arab, hang, kana)
        if (top > latin / 2 && top > 5) return when (top) { deva -> "hi"; guru -> "pa"; arab -> "ur"; hang -> "ko"; else -> "ja" }
        return when (runCatching { LangDetect.detect("", text) }.getOrDefault(SongLang.UNKNOWN)) {
            SongLang.HINDI -> "hi"; SongLang.PUNJABI -> "pa"; SongLang.ENGLISH -> "en"; SongLang.SPANISH -> "es"
            SongLang.KOREAN -> "ko"; SongLang.JAPANESE -> "ja"; else -> "auto"
        }
    }

    /** The lyric lines heard in a window: given to Whisper as context so it spells words the way the lyrics do. Short on purpose. */
    fun prompt(l: Lyrics, fromMs: Long, toMs: Long, maxChars: Int = 220): String {
        val sb = StringBuilder()
        for ((i, ln) in l.lines.withIndex()) {
            val end = l.lines.getOrNull(i + 1)?.timeMs ?: Long.MAX_VALUE
            if (l.synced && (end < fromMs || ln.timeMs > toMs)) continue
            if (ln.text.isBlank()) continue
            if (sb.length + ln.text.length + 1 > maxChars) break
            sb.append(ln.text.trim()).append(' ')
            if (!l.synced && sb.length > maxChars / 2) break
        }
        return sb.toString().trim()
    }
}

// ───────────────────────── the mapping ─────────────────────────

class AlignOutcome(
    val lyrics: Lyrics, val accepted: Boolean,
    val linesTotal: Int, val linesWordTimed: Int, val wordsTotal: Int, val wordsMatched: Int, val reason: String
) {
    /** 0..100: the share of lines that got word timing. */
    val confidence: Int get() = if (linesTotal == 0) 0 else linesWordTimed * 100 / linesTotal
}

object LyricMatch {
    private class LW(val line: Int, val idx: Int, val text: String, val key: String, val winFrom: Long, val winTo: Long)

    const val MIN_SIM = 0.55
    private const val SKIP_LYRIC = -0.25f
    private const val SKIP_HEARD = -0.10f

    /**
     * Times the words of [lyrics] with the words Whisper heard. Returns the lyrics unchanged (accepted = false) when too little matched:
     * a line is only given word timing when at least half of its words were really heard, and the whole song only when enough lines were.
     */
    fun align(lyrics: Lyrics, heardRaw: List<WWord>, durMs: Long = 0L): AlignOutcome {
        val srcLines = lyrics.lines
        val real = srcLines.indices.filter { srcLines[it].text.isNotBlank() }
        if (real.isEmpty()) return AlignOutcome(lyrics, false, 0, 0, 0, 0, "no lyrics")
        val heard = heardRaw.filter { WordKey.key(it.text).isNotEmpty() }.sortedBy { it.t0Ms }
        if (heard.size < 4) return AlignOutcome(lyrics, false, real.size, 0, 0, 0, "nothing sung was heard")

        // flatten the lyric words
        val lw = ArrayList<LW>()
        val perLine = HashMap<Int, MutableList<Int>>()
        for (li in real) {
            val ln = srcLines[li]
            val from = if (lyrics.synced) ln.timeMs - 1500L else Long.MIN_VALUE
            val nextStart = srcLines.getOrNull(li + 1)?.timeMs ?: if (durMs > 0) durMs else Long.MAX_VALUE
            val to = if (lyrics.synced) nextStart + 1500L else Long.MAX_VALUE
            for ((k, tok) in ln.text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.withIndex()) {
                val key = WordKey.key(tok)
                if (key.isEmpty()) continue
                perLine.getOrPut(li) { ArrayList() } += lw.size
                lw += LW(li, k, tok, key, from, to)
            }
        }
        if (lw.isEmpty()) return AlignOutcome(lyrics, false, real.size, 0, 0, 0, "no words")
        val hk = heard.map { WordKey.key(it.text) }
        val n = lw.size; val m = heard.size

        // global alignment (Needleman-Wunsch), a byte per cell for the way back
        val dirs = ByteArray(n * m)     // 1 = match, 2 = skip lyric word, 3 = skip heard word
        var prev = FloatArray(m + 1) { it * SKIP_HEARD }; var cur = FloatArray(m + 1)
        for (i in 1..n) {
            cur[0] = i * SKIP_LYRIC
            val a = lw[i - 1]
            for (j in 1..m) {
                val w = heard[j - 1]
                var best = prev[j] + SKIP_LYRIC; var d: Byte = 2
                val l = cur[j - 1] + SKIP_HEARD
                if (l > best) { best = l; d = 3 }
                val s = score(a, w, hk[j - 1])
                if (s > -9f) { val c = prev[j - 1] + s; if (c >= best) { best = c; d = 1 } }
                cur[j] = best; dirs[(i - 1) * m + (j - 1)] = d
            }
            val t = prev; prev = cur; cur = t
        }
        // trace back
        val matchOf = IntArray(n) { -1 }
        var i = n; var j = m
        while (i > 0 && j > 0) {
            when (dirs[(i - 1) * m + (j - 1)].toInt()) { 1 -> { matchOf[i - 1] = j - 1; i--; j-- }; 2 -> i--; else -> j-- }
        }

        // times for every lyric word: heard ones keep their time, the others are spread between their neighbours
        val start = LongArray(n) { -1L }; val end = LongArray(n) { -1L }
        for (k in 0 until n) if (matchOf[k] >= 0) {
            val w = heard[matchOf[k]]; start[k] = w.t0Ms; end[k] = max(w.t1Ms, w.t0Ms + 120L)
        }
        val matchedTotal = matchOf.count { it >= 0 }
        var k = 0
        while (k < n) {
            if (matchOf[k] >= 0) { k++; continue }
            var e = k; while (e < n && matchOf[e] < 0) e++
            val leftEnd = if (k > 0 && end[k - 1] >= 0) end[k - 1] else -1L
            val rightStart = if (e < n && start[e] >= 0) start[e] else -1L
            val group = k until e
            val chars = group.sumOf { lw[it].text.length.coerceAtLeast(1) }
            val (a, b) = when {
                leftEnd >= 0 && rightStart >= 0 -> leftEnd to max(leftEnd + 30L * group.count(), rightStart)
                rightStart >= 0 -> max(0L, rightStart - 220L * group.count()) to rightStart
                leftEnd >= 0 -> leftEnd to leftEnd + 220L * group.count()
                else -> -1L to -1L
            }
            if (a >= 0) {
                var at = a; val span = (b - a).coerceAtLeast(30L * group.count())
                for (g in group) { val len = span * lw[g].text.length.coerceAtLeast(1) / chars; start[g] = at; end[g] = at + len; at += len }
            }
            k = e
        }

        // build the lines: only lines with at least half of their words heard get word timing
        var linesTimed = 0
        val outLines = ArrayList<LyricLine>(srcLines.size)
        var prevLineEnd = 0L
        for ((li, ln) in srcLines.withIndex()) {
            val idxs = perLine[li]
            if (idxs == null || idxs.isEmpty()) { outLines += ln; continue }
            val heardCount = idxs.count { matchOf[it] >= 0 }
            val okLine = heardCount * 2 >= idxs.size && idxs.all { start[it] >= 0 }
            if (!okLine) { outLines += ln.copy(words = null, endMs = null); continue }
            linesTimed++
            val lineStart = if (lyrics.synced) ln.timeMs else start[idxs.first()]
            val nextLine = srcLines.getOrNull(li + 1)?.timeMs ?: if (durMs > 0) durMs else Long.MAX_VALUE
            val words = ArrayList<LyricWord>(idxs.size)
            var floor = if (lyrics.synced) max(lineStart - 250L, 0L) else max(prevLineEnd, 0L)
            for ((q, wi) in idxs.withIndex()) {
                var s = max(start[wi], floor)
                if (lyrics.synced && s >= nextLine) s = max(floor, nextLine - 60L)
                val nextS = idxs.getOrNull(q + 1)?.let { max(start[it], s + 40L) }
                var e = max(end[wi], s + 60L)
                if (nextS != null && e > nextS) e = nextS
                if (lyrics.synced) e = min(e, max(nextLine, s + 60L))
                words += LyricWord(s, tokenText(ln.text, q) + if (q < idxs.size - 1) " " else "", e)
                floor = s + 40L
            }
            val lineEnd = words.last().endMs ?: words.last().startMs
            prevLineEnd = lineEnd
            outLines += ln.copy(timeMs = if (lyrics.synced) ln.timeMs else words.first().startMs, words = words, endMs = lineEnd)
        }
        val total = real.size
        val accepted = linesTimed * 100 >= total * 40 && matchedTotal * 100 >= lw.size * 25
        val reason = if (accepted) "ok" else "only $linesTimed of $total lines could be heard clearly"
        return if (accepted) AlignOutcome(Lyrics(outLines, true, lyrics.source), true, total, linesTimed, lw.size, matchedTotal, reason)
        else AlignOutcome(lyrics, false, total, linesTimed, lw.size, matchedTotal, reason)
    }

    /** The q-th whitespace-separated word of a line, with the person's own spelling and punctuation. */
    private fun tokenText(text: String, q: Int): String = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.getOrNull(q).orEmpty()

    private fun score(a: LW, w: WWord, hk: String): Float {
        val s = WordKey.sim(a.key, hk)
        if (s < MIN_SIM) return -10f
        // Whisper token confidence is useful evidence, but singing is harder than speech; use it as a soft signal,
        // not a hard threshold that would discard quiet or masked vocals.
        val probability = w.p.coerceIn(0f, 1f)
        if (probability < 0.015f) return -10f
        val confidenceBonus = ((probability - 0.35f) * 0.45f).coerceIn(-0.16f, 0.22f)
        var pen = -confidenceBonus
        val mid = (w.t0Ms + w.t1Ms) / 2
        if (a.winFrom != Long.MIN_VALUE) {
            val d = when { mid < a.winFrom -> a.winFrom - mid; mid > a.winTo -> mid - a.winTo; else -> 0L }
            if (d > 8000L) return -10f
            pen = min(2.5f, d / 1000f * 0.8f)
        }
        return (s * 3.0 - 1.0).toFloat() - pen
    }
}
