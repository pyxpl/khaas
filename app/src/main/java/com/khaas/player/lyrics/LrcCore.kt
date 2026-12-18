package com.khaas.player.lyrics

/**
 * Pure Kotlin (no Android types): LRC / enhanced-LRC (ELRC) model, parser and writer. Unit-tested on the JVM.
 *
 * [LyricLine.endMs] is the moment the last word of the line stops (the trailing `<mm:ss.xx>` tag of an enhanced LRC line).
 * It lets word timing data stop a word at the right time instead of stretching it over a long instrumental gap.
 */
/** One timed word from an enhanced-LRC source. Retained as data even though the player uses a line-based reader. */
data class LyricWord(val startMs: Long, val text: String, val endMs: Long? = null)

data class LyricLine(
    val timeMs: Long, val text: String, val tr: String? = null,
    val words: List<LyricWord>? = null, val endMs: Long? = null
)
data class Lyrics(val lines: List<LyricLine>, val synced: Boolean, val source: String) {
    /** True when at least half of the non-blank lines carry real per-word timings. This indicates useful per-word timing is available for enhanced-LRC export and metadata. */
    val wordSynced: Boolean get() {
        val real = lines.filter { it.text.isNotBlank() }
        if (real.isEmpty() || !synced) return false
        return real.count { !it.words.isNullOrEmpty() } * 2 >= real.size
    }
}

private val wordTag = Regex("""<(\d+):(\d+)(?:[.:](\d+))?>""")
private val lineStamp = Regex("""\[(\d+):(\d+)(?:[.:](\d+))?]""")

private fun tagMs(m: MatchResult): Long {
    val frac = m.groupValues[3].padEnd(3, '0').take(3).toLong()
    return m.groupValues[1].toLong() * 60000 + m.groupValues[2].toLong() * 1000 + frac
}

private val offsetTag = Regex("""\[\s*offset\s*:\s*([+-]?\d+)\s*]""", RegexOption.IGNORE_CASE)

/**
 * Reads standard LRC and enhanced ("A2") LRC; `<mm:ss.xx>` tags inside a line become per-word timings.
 * The `[offset:+/-ms]` header is honoured: a positive offset means the lyrics should show that much sooner.
 */
fun parseLrc(raw: String): List<LyricLine> {
    val offset = offsetTag.find(raw)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
    val lines = parseLrcRaw(raw.removePrefix("\uFEFF"))
    if (offset == 0L) return lines
    fun m(t: Long) = (t - offset).coerceAtLeast(0L)
    return lines.map { ln ->
        ln.copy(timeMs = m(ln.timeMs), endMs = ln.endMs?.let(::m),
            words = ln.words?.map { w -> w.copy(startMs = m(w.startMs), endMs = w.endMs?.let(::m)) })
    }.sortedBy { it.timeMs }
}

/** Only stamps at the very start of a line are line stamps; `[00:12.50]` after text marks a word (some enhanced files write words that way). */
private val leadStamps = Regex("""^\s*(?:\[\d+:\d+(?:[.:]\d+)?]\s*)+""")
/** `v1:` / `v2:` / `bg:` singer markers that some enhanced files put in front of a line. They are not lyrics. */
// The second \s* lives inside the optional stamp group: same matches and captures, but no quadratic backtracking on long blank runs.
private val singerTag = Regex("""^(\s*(?:<\d+:\d+(?:[.:]\d+)?>\s*)?)(?:v\d{1,2}|bg)\s*:\s*""", RegexOption.IGNORE_CASE)

private fun parseLrcRaw(raw: String): List<LyricLine> {
    val out = ArrayList<LyricLine>()
    for (line in raw.lines()) {
        val lead = leadStamps.find(line) ?: continue
        val ms = lineStamp.findAll(lead.value).toList()
        if (ms.isEmpty()) continue
        var body = line.substring(lead.range.last + 1)
        body = lineStamp.replace(body) { m -> "<" + m.value.substring(1, m.value.length - 1) + ">" }
        body = singerTag.replace(body, "$1")
        val tags = wordTag.findAll(body).toList()
        var endMs: Long? = null
        val words: List<LyricWord>? = if (tags.isEmpty()) null else {
            val ws = ArrayList<LyricWord>()
            // text before the first tag is a word too; it starts with the line
            val head = body.substring(0, tags.first().range.first)
            if (head.isNotBlank()) ws += LyricWord(tagMs(ms.first()), head)
            for ((i, t) in tags.withIndex()) {
                val segEnd = if (i + 1 < tags.size) tags[i + 1].range.first else body.length
                val seg = body.substring(t.range.last + 1, segEnd)
                if (seg.isBlank()) {
                    if (seg.isEmpty() && i == tags.size - 1) endMs = tagMs(t)      // trailing tag = end of the last word
                    else if (ws.isNotEmpty() && seg.isNotEmpty()) ws[ws.size - 1] = ws.last().copy(text = ws.last().text + seg)
                    continue
                }
                ws += LyricWord(tagMs(t), seg)
            }
            ws.takeIf { it.isNotEmpty() }
        }
        val text = wordTag.replace(body, "").trim()
        for (m in ms) out += LyricLine(tagMs(m), text, null, words, if (words != null) endMs else null)
    }
    return out.sortedBy { it.timeMs }
}

/** LRC text (with [mm:ss.xx] stamps) or plain text -> Lyrics. */
fun lyricsFromText(t: String, source: String): Lyrics =
    if (Regex("""\[\d+:\d+""").containsMatchIn(t)) Lyrics(parseLrc(t), true, source) else Lyrics(plainLines(t), false, source)

fun plainLines(raw: String): List<LyricLine> = raw.replace("\r\n", "\n").lines().map { LyricLine(0, it.trim()) }

fun stamp(ms: Long): String {
    val m = ms / 60000; val s = (ms % 60000) / 1000; val cs = (ms % 1000) / 10
    return "%02d:%02d.%02d".format(m, s, cs)
}

fun lyricsToText(l: Lyrics): String =
    if (!l.synced) l.lines.joinToString("\n") { it.text } else l.lines.joinToString("\n") { "[" + stamp(it.timeMs) + "]" + it.text }

/** Enhanced LRC: `[mm:ss.xx]<mm:ss.xx>word <mm:ss.xx>word <mm:ss.xx>` (the last tag is where the line stops). Lines without words stay plain. */
fun lyricsToElrc(l: Lyrics): String = l.lines.joinToString("\n") { ln ->
    val ws = ln.words
    if (ws.isNullOrEmpty()) "[" + stamp(ln.timeMs) + "]" + ln.text
    else buildString {
        append('[').append(stamp(ln.timeMs)).append(']')
        for (w in ws) append('<').append(stamp(w.startMs)).append('>').append(w.text)
        ln.endMs?.let { append('<').append(stamp(it)).append('>') }
    }
}

/** Moves every [mm:ss.xx] line stamp and every <mm:ss.xx> word stamp in the text by delta milliseconds. */
fun shiftLrc(text: String, delta: Long): String =
    wordTag.replace(lineStamp.replace(text) { m ->
        val ms = (tagMs(m) + delta).coerceAtLeast(0L)
        "[" + stamp(ms) + "]"
    }) { m ->                                  // enhanced LRC: the <mm:ss.xx> word stamps move with their line
        "<" + stamp((tagMs(m) + delta).coerceAtLeast(0L)) + ">"
    }

private val yrcLine = Regex("""^\[(\d+),(\d+)]""")
private val yrcSeg = Regex("""\((\d+),(\d+),-?\d+\)""")
private val cjkChar = Regex("[\\u3040-\\u30ff\\u3400-\\u4dbf\\u4e00-\\u9fff\\uac00-\\ud7af]")

/**
 * NetEase "YRC" word-timed lyrics: `[lineStart,lineDur](wordStart,wordDur,0)text...` (all timestamps are absolute ms).
 * Syllable pieces of one Latin word ("Hel" + "lo") are merged back into one word; CJK keeps one piece per character.
 */
fun parseYrc(raw: String): List<LyricLine> {
    val out = ArrayList<LyricLine>()
    for (line in raw.lines()) {
        val head = yrcLine.find(line.trim()) ?: continue
        val lineStart = head.groupValues[1].toLong(); val lineDur = head.groupValues[2].toLong()
        val body = line.trim().substring(head.range.last + 1)
        val segs = yrcSeg.findAll(body).toList()
        if (segs.isEmpty()) continue
        val ws = ArrayList<LyricWord>()
        var lastEnd = lineStart + lineDur
        for ((i, s) in segs.withIndex()) {
            val textEnd = if (i + 1 < segs.size) segs[i + 1].range.first else body.length
            val text = body.substring(s.range.last + 1, textEnd)
            if (text.isEmpty()) continue
            // YRC word starts are absolute audio timestamps (unlike Kugou KRC offsets).
            val start = s.groupValues[1].toLong()
            val wordEnd = start + s.groupValues[2].toLong().coerceAtLeast(1L)
            lastEnd = wordEnd
            val prev = ws.lastOrNull()
            val joinable = prev != null && !prev.text.last().isWhitespace() && !text.first().isWhitespace() &&
                prev.text.last().isLetterOrDigit() && text.first().isLetterOrDigit() &&
                !cjkChar.containsMatchIn(prev.text) && !cjkChar.containsMatchIn(text)
            if (joinable) ws[ws.size - 1] = prev!!.copy(text = prev.text + text, endMs = wordEnd)
            else ws += LyricWord(start, text, wordEnd)
        }
        if (ws.isEmpty()) continue
        out += LyricLine(ws.first().startMs, ws.joinToString("") { it.text }.trim(), null, ws, lastEnd)
    }
    return out.sortedBy { it.timeMs }
}


private val krcLine = Regex("""^\[(\d+),(\d+)]""")
private val krcSegment = Regex("""<(\d+),(\d+),-?\d+>""")
private val krcXorKey = intArrayOf(64, 71, 97, 119, 94, 50, 116, 71, 81, 54, 49, 45, 206, 210, 110, 105)

/** Largest KRC body Khaas will inflate. Real files are a few KB; this stops a "zip bomb" from the network. */
const val MAX_KRC_INFLATED = 4 * 1024 * 1024

/** Decodes a Kugou KRC payload (krc1 header, XOR-obfuscated zlib body). Returns null if it would inflate past [MAX_KRC_INFLATED]. */
fun decodeKrc(raw: ByteArray): String? {
    if (raw.size < 8 || raw[0] != 'k'.code.toByte() || raw[1] != 'r'.code.toByte() || raw[2] != 'c'.code.toByte()) return null
    val body = ByteArray(raw.size - 4) { index ->
        ((raw[index + 4].toInt() and 0xff) xor krcXorKey[index % krcXorKey.size]).toByte()
    }
    val inflater = java.util.zip.Inflater()
    return try {
        inflater.setInput(body)
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8_192)
        while (!inflater.finished()) {
            val count = inflater.inflate(buffer)
            if (count > 0) {
                if (output.size() + count > MAX_KRC_INFLATED) return null
                output.write(buffer, 0, count)
            } else if (inflater.needsInput() || inflater.needsDictionary()) break
            else break
        }
        output.toByteArray().takeIf { it.isNotEmpty() }?.toString(Charsets.UTF_8)?.removePrefix("\uFEFF")
    } catch (_: Exception) {
        null
    } finally {
        inflater.end()
    }
}

/** Parses KRC word timing. KRC offsets are relative to each line's start, and durations are in milliseconds. */
fun parseKrc(raw: String): List<LyricLine> {
    val output = ArrayList<LyricLine>()
    for (rawLine in raw.lines()) {
        val line = rawLine.trim()
        val header = krcLine.find(line) ?: continue
        val lineStart = header.groupValues[1].toLongOrNull() ?: continue
        val lineDuration = header.groupValues[2].toLongOrNull() ?: continue
        val body = line.substring(header.range.last + 1)
        val segments = krcSegment.findAll(body).toList()
        if (segments.isEmpty()) continue
        val words = ArrayList<LyricWord>()
        var endMs: Long? = null
        for ((index, segment) in segments.withIndex()) {
            val textEnd = segments.getOrNull(index + 1)?.range?.first ?: body.length
            val text = body.substring(segment.range.last + 1, textEnd)
            if (text.isEmpty()) continue
            val offset = segment.groupValues[1].toLongOrNull() ?: continue
            val duration = segment.groupValues[2].toLongOrNull() ?: 0L
            val wordStart = lineStart + offset
            // End at the final segment's actual end, not at the header's full line window;
            // the latter can include a silent tail before the next lyric line.
            endMs = wordStart + duration.coerceAtLeast(1L)
            val previous = words.lastOrNull()
            val canJoin = previous != null && previous.text.isNotEmpty() &&
                !previous.text.last().isWhitespace() && !text.first().isWhitespace() &&
                previous.text.last().isLetterOrDigit() && text.first().isLetterOrDigit() &&
                !cjkChar.containsMatchIn(previous.text) && !cjkChar.containsMatchIn(text)
            if (canJoin) words[words.lastIndex] = previous!!.copy(text = previous.text + text, endMs = endMs)
            else words += LyricWord(wordStart, text, endMs)
        }
        if (words.isEmpty()) continue
        val lyricText = words.joinToString("") { it.text }.trim()
        output += LyricLine(
            words.first().startMs,
            lyricText,
            words = words,
            endMs = maxOf(endMs ?: (lineStart + lineDuration), words.last().startMs + 1L)
        )
    }
    return output.sortedBy { it.timeMs }
}


/** A Musixmatch richsync line. Offsets are in seconds from the line start. */
data class RichLine(val ts: Double, val te: Double, val text: String, val pieces: List<Pair<Double, String>>)

/** Reassembles syllable-level richsync fragments into readable word-level timings. */
fun richLinesToLyrics(rows: List<RichLine>): List<LyricLine> {
    val output = ArrayList<LyricLine>()
    for (row in rows) {
        val words = ArrayList<LyricWord>()
        for ((offsetSeconds, fragment) in row.pieces) {
            if (fragment.isEmpty()) continue
            if (fragment.isBlank() && words.isNotEmpty()) {
                words[words.lastIndex] = words.last().copy(text = words.last().text + fragment)
                continue
            }
            val previous = words.lastOrNull()
            val canJoin = previous != null && previous.text.isNotEmpty() && fragment.isNotEmpty() &&
                !previous.text.last().isWhitespace() && !fragment.first().isWhitespace() &&
                previous.text.last().isLetterOrDigit() && fragment.first().isLetterOrDigit() &&
                !cjkChar.containsMatchIn(previous.text) && !cjkChar.containsMatchIn(fragment)
            if (canJoin) words[words.lastIndex] = previous!!.copy(text = previous.text + fragment)
            else words += LyricWord(((row.ts + offsetSeconds) * 1000.0).toLong().coerceAtLeast(0L), fragment)
        }
        if (words.isEmpty()) continue
        output += LyricLine(
            words.first().startMs,
            words.joinToString("") { it.text }.trim(),
            words = words,
            endMs = (row.te * 1000.0).toLong().takeIf { it > words.last().startMs }
        )
    }
    return output.sortedBy { it.timeMs }
}

/** Largest lyrics file Khaas reads from shared storage. */
const val MAX_SIDECAR_BYTES = 8L * 1024 * 1024
