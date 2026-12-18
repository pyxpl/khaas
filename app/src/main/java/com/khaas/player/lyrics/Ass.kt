package com.khaas.player.lyrics

import java.util.Locale

/**
 * Advanced SubStation Alpha (ASS, "v4.00+") for Khaas lyrics. Pure Kotlin (no Android types), unit-tested on the JVM.
 *
 * ASS is the one common lyrics format of the app: every source (ELRC, LRC, Whisper alignment) is turned into a [LyricsTimeline],
 * written as an .ass document with karaoke tags, and everything that shows or plays lyrics reads the timeline back from that document.
 *
 * Karaoke: the colour a word has BEFORE it is sung is SecondaryColour, and the colour it fills to is PrimaryColour (`\kf`, the smooth
 * left-to-right fill; `\k` is an instant switch). Durations are in centiseconds. All times are written from ONE running centisecond
 * position per line, so rounding can never add up to a drift, and a word is never shorter than 1 cs.
 */

/** Bump when the generated layout changes: older cached files are then rebuilt. */
const val ASS_GEN_VERSION = 1

// ───────────────────────── colours ─────────────────────────

/** 0xAARRGGBB (alpha 255 = opaque) -> ASS `&HAABBGGRR` (ASS alpha 0 = opaque). */
fun assColor(argb: Int): String {
    val a = 255 - ((argb ushr 24) and 0xFF); val r = (argb shr 16) and 0xFF; val g = (argb shr 8) and 0xFF; val b = argb and 0xFF
    return String.format(Locale.ROOT, "&H%02X%02X%02X%02X", a, b, g, r)
}

fun parseAssColor(s: String): Int? {
    val t = s.trim().removePrefix("&H").removePrefix("&h").removeSuffix("&")
    val v = t.toLongOrNull(16) ?: return null
    val a = 255 - ((v shr 24) and 0xFF).toInt(); val b = ((v shr 16) and 0xFF).toInt(); val g = ((v shr 8) and 0xFF).toInt(); val r = (v and 0xFF).toInt()
    return (a shl 24) or (r shl 16) or (g shl 8) or b
}

// ───────────────────────── model ─────────────────────────

data class AssStyle(
    val name: String,
    val font: String = "Noto Sans",
    val size: Int = 64,
    val primary: Int = 0xFFFFD54F.toInt(),      // karaoke: the colour a word fills TO (sung)
    val secondary: Int = 0xFFFFFFFF.toInt(),    // karaoke: the colour BEFORE the fill
    val outlineColour: Int = 0xFF000000.toInt(),
    val backColour: Int = 0x64000000,
    val bold: Boolean = false, val italic: Boolean = false, val underline: Boolean = false, val strike: Boolean = false,
    val scaleX: Int = 100, val scaleY: Int = 100, val spacing: Int = 0, val angle: Int = 0,
    val borderStyle: Int = 1, val outline: Double = 2.0, val shadow: Double = 1.0,
    val alignment: Int = 2,                     // numpad layout: 2 = bottom centre, 8 = top centre, 5 = middle centre
    val marginL: Int = 60, val marginR: Int = 60, val marginV: Int = 80, val encoding: Int = 1
)

/** One line of the [Events] section. [text] is the raw ASS text (override blocks included). */
data class AssEvent(
    val layer: Int, val startMs: Long, val endMs: Long, val style: String, val name: String = "",
    val marginL: Int = 0, val marginR: Int = 0, val marginV: Int = 0, val effect: String = "",
    val text: String, val comment: Boolean = false
)

/** What Khaas stores in the header so a cached file is never mixed up with another song or an older version. */
data class AssMeta(
    val songId: Long, val title: String, val artist: String, val durationMs: Long,
    val origin: String,         // ELRC | WHISPER | LRC
    val provider: String,       // the lyric source it was made from ("LRCLIB", "Embedded", ...)
    val lang: String, val textHash: String,
    val gen: Int = ASS_GEN_VERSION, val createdMs: Long = 0L,
    val confidence: Int = 100   // 0..100, only meaningful for WHISPER
)

data class AssDocument(val info: LinkedHashMap<String, String>, val meta: AssMeta?, val styles: List<AssStyle>, val events: List<AssEvent>)

/** How the generated document looks. Everything that is not word timing is free to change without touching the timing. */
data class AssOptions(
    val playResX: Int = 1920, val playResY: Int = 1080,
    val font: String = "Noto Sans", val fontSize: Int = 64, val translationSize: Int = 40,
    val highlight: Int = 0xFFFFD54F.toInt(), val base: Int = 0xFFFFFFFF.toInt(),
    val translationColour: Int = 0xFFB8C0CC.toInt(),
    val fadeInMs: Int = 150, val fadeOutMs: Int = 150,
    val popScalePercent: Int = 0,               // > 100: the line grows briefly when it appears (\t transform)
    val sweep: Boolean = true,                  // true = \kf (smooth fill), false = \k (instant)
    val alignment: Int = 2, val marginV: Int = 110,
    val linePos: Pair<Int, Int>? = null,        // absolute position (\pos) instead of the style's alignment
    val holdMs: Long = 2000L                    // how long a finished line stays on screen if the next one is later
)

// ───────────────────────── escaping ─────────────────────────

object AssText {
    /** Text -> what may stand inside a Dialogue line: braces are escaped, a backslash cannot be written and becomes a full-width one, newlines become \N. */
    fun escape(s: String): String {
        val sb = StringBuilder(s.length + 8)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when (c) {
                '\\' -> sb.append('＼')
                '{' -> sb.append("\\{")
                '}' -> sb.append("\\}")
                '\r' -> { if (s.getOrNull(i + 1) == '\n') i++; sb.append("\\N") }
                '\n' -> sb.append("\\N")
                '\u0000', '\t' -> sb.append(' ')
                else -> sb.append(c)
            }
            i++
        }
        return sb.toString()
    }

    /** Raw event text -> plain text (override blocks removed, \N and \h resolved). */
    fun plain(raw: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            when {
                c == '{' -> { val e = raw.indexOf('}', i); i = if (e < 0) raw.length else e + 1; continue }
                c == '\\' && i + 1 < raw.length -> {
                    when (raw[i + 1]) { 'N', 'n' -> sb.append(' '); 'h' -> sb.append(' '); '{' -> sb.append('{'); '}' -> sb.append('}'); else -> { sb.append(c); sb.append(raw[i + 1]) } }
                    i += 2; continue
                }
                else -> sb.append(c)
            }
            i++
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }
}

// ───────────────────────── time ─────────────────────────

object AssTime {
    /** ms -> `H:MM:SS.cc` (rounded to the nearest centisecond, never negative). */
    fun format(ms: Long): String {
        val cs = ((ms.coerceAtLeast(0L) + 5) / 10)
        return String.format(Locale.ROOT, "%d:%02d:%02d.%02d", cs / 360000, cs / 6000 % 60, cs / 100 % 60, cs % 100)
    }

    fun parse(s: String): Long? {
        val m = Regex("""^\s*(\d+):(\d{1,2}):(\d{1,2})(?:[.:](\d{1,3}))?\s*$""").find(s) ?: return null
        val frac = m.groupValues[4]
        val ms = when (frac.length) { 0 -> 0L; 1 -> frac.toLong() * 100; 2 -> frac.toLong() * 10; else -> frac.take(3).toLong() }
        return m.groupValues[1].toLong() * 3_600_000 + m.groupValues[2].toLong() * 60_000 + m.groupValues[3].toLong() * 1000 + ms
    }
}

// ───────────────────────── writer ─────────────────────────

object AssWriter {
    private const val STYLE_FORMAT = "Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding"
    private const val EVENT_FORMAT = "Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text"

    private fun b(v: Boolean) = if (v) "-1" else "0"
    private fun n(d: Double) = String.format(Locale.ROOT, "%s", if (d == Math.floor(d)) d.toInt().toString() else d.toString())

    /** One header value on one line (no newlines, so it can never break the file). */
    private fun oneLine(s: String) = s.replace(Regex("[\\r\\n]+"), " ").trim()

    fun write(doc: AssDocument): String {
        val sb = StringBuilder(4096)
        sb.append("[Script Info]\n")
        for ((k, v) in doc.info) sb.append(k).append(": ").append(oneLine(v)).append('\n')
        doc.meta?.let { m ->
            sb.append("; Khaas-Gen: ").append(m.gen).append('\n')
            sb.append("; Khaas-Song: ").append(m.songId).append('\n')
            sb.append("; Khaas-Title: ").append(oneLine(m.title)).append('\n')
            sb.append("; Khaas-Artist: ").append(oneLine(m.artist)).append('\n')
            sb.append("; Khaas-DurationMs: ").append(m.durationMs).append('\n')
            sb.append("; Khaas-Origin: ").append(oneLine(m.origin)).append('\n')
            sb.append("; Khaas-Provider: ").append(oneLine(m.provider)).append('\n')
            sb.append("; Khaas-Lang: ").append(oneLine(m.lang)).append('\n')
            sb.append("; Khaas-TextHash: ").append(oneLine(m.textHash)).append('\n')
            sb.append("; Khaas-Confidence: ").append(m.confidence).append('\n')
            sb.append("; Khaas-Created: ").append(m.createdMs).append('\n')
        }
        sb.append("\n[V4+ Styles]\nFormat: ").append(STYLE_FORMAT).append('\n')
        for (s in doc.styles) {
            sb.append("Style: ").append(oneLine(s.name).replace(",", " ")).append(',').append(oneLine(s.font).replace(",", " ")).append(',').append(s.size).append(',')
                .append(assColor(s.primary)).append(',').append(assColor(s.secondary)).append(',').append(assColor(s.outlineColour)).append(',').append(assColor(s.backColour)).append(',')
                .append(b(s.bold)).append(',').append(b(s.italic)).append(',').append(b(s.underline)).append(',').append(b(s.strike)).append(',')
                .append(s.scaleX).append(',').append(s.scaleY).append(',').append(s.spacing).append(',').append(s.angle).append(',')
                .append(s.borderStyle).append(',').append(n(s.outline)).append(',').append(n(s.shadow)).append(',').append(s.alignment).append(',')
                .append(s.marginL).append(',').append(s.marginR).append(',').append(s.marginV).append(',').append(s.encoding).append('\n')
        }
        sb.append("\n[Events]\nFormat: ").append(EVENT_FORMAT).append('\n')
        for (e in doc.events) {
            sb.append(if (e.comment) "Comment: " else "Dialogue: ").append(e.layer).append(',')
                .append(AssTime.format(e.startMs)).append(',').append(AssTime.format(maxOf(e.endMs, e.startMs))).append(',')
                .append(e.style.replace(",", " ")).append(',').append(e.name.replace(",", " ")).append(',')
                .append(e.marginL).append(',').append(e.marginR).append(',').append(e.marginV).append(',').append(e.effect.replace(",", " ")).append(',')
                .append(e.text).append('\n')
        }
        return sb.toString()
    }
}

// ───────────────────────── building a document from a timeline ─────────────────────────

object AssBuilder {
    const val STYLE_MAIN = "Khaas"
    const val STYLE_TR = "Khaas Translation"

    fun styles(o: AssOptions) = listOf(
        AssStyle(STYLE_MAIN, o.font, o.fontSize, primary = o.highlight, secondary = o.base, alignment = o.alignment, marginV = o.marginV, bold = true),
        AssStyle(STYLE_TR, o.font, o.translationSize, primary = o.translationColour, secondary = o.translationColour, alignment = o.alignment, marginV = maxOf(20, o.marginV - o.fontSize - 10), outline = 1.5)
    )

    fun info(meta: AssMeta, o: AssOptions): LinkedHashMap<String, String> = linkedMapOf(
        "Title" to (if (meta.artist.isBlank()) meta.title else "${meta.title} - ${meta.artist}"),
        "ScriptType" to "v4.00+",
        "WrapStyle" to "0",
        "ScaledBorderAndShadow" to "yes",
        "PlayResX" to o.playResX.toString(),
        "PlayResY" to o.playResY.toString(),
        "YCbCr Matrix" to "None",
        "Original Script" to "Khaas",
        "Update Details" to "Generated by Khaas lyrics engine ${meta.gen}"
    )

    fun build(tl: LyricsTimeline, meta: AssMeta, o: AssOptions = AssOptions()): AssDocument {
        val events = ArrayList<AssEvent>(tl.lines.size * 2)
        val lines = tl.lines
        for ((i, ln) in lines.withIndex()) {
            // Preserve blank timestamp markers as empty Dialogue events. They render nothing,
            // but retain section pauses for the shared lyrics/Reels timeline after ASS round-trip.
            val nextStart = lines.getOrNull(i + 1)?.startMs
            val lastWordEnd = ln.words.lastOrNull()?.endMs
            // visible until the next line starts (never longer than holdMs after the last word), and at least a little while
            val hardEnd = nextStart ?: Long.MAX_VALUE
            val visibleEnd = when {
                ln.endMs > ln.startMs -> ln.endMs
                lastWordEnd != null -> minOf(hardEnd, lastWordEnd + o.holdMs)
                else -> minOf(hardEnd, ln.startMs + 4000L)
            }.coerceAtLeast(ln.startMs + 300L)
            events += AssEvent(0, ln.startMs, visibleEnd, STYLE_MAIN, text = lineText(ln, o))
            if (!ln.tr.isNullOrBlank()) {
                events += AssEvent(1, ln.startMs, visibleEnd, STYLE_TR, text = prefix(o, false) + AssText.escape(ln.tr))
            }
        }
        return AssDocument(info(meta, o), meta, styles(o), events)
    }

    private fun prefix(o: AssOptions, main: Boolean): String {
        val sb = StringBuilder()
        if (o.fadeInMs > 0 || o.fadeOutMs > 0) sb.append("\\fad(${o.fadeInMs},${o.fadeOutMs})")
        if (main && o.linePos != null) sb.append("\\an${o.alignment}\\pos(${o.linePos.first},${o.linePos.second})")
        if (main && o.popScalePercent > 100) sb.append("\\fscx${o.popScalePercent}\\fscy${o.popScalePercent}\\t(0,180,\\fscx100\\fscy100)")
        return if (sb.isEmpty()) "" else "{$sb}"
    }

    /** `{\fad..}{\kf45}Hello {\k12}{\kf60}world` — one running centisecond position, so nothing drifts. */
    fun lineText(ln: TlLine, o: AssOptions): String {
        val sb = StringBuilder(prefix(o, true))
        if (ln.words.isEmpty()) return sb.append(AssText.escape(ln.text)).toString()
        val tag = if (o.sweep) "kf" else "k"
        val startCs = (ln.startMs + 5) / 10
        var cursor = 0L
        fun rel(t: Long) = ((t + 5) / 10) - startCs
        for ((wi, w) in ln.words.withIndex()) {
            val syl = if (w.syl.isNotEmpty()) w.syl else listOf(TlSyl(w.startMs, w.endMs, w.text))
            for ((si, s) in syl.withIndex()) {
                val bs = maxOf(cursor, rel(s.startMs))
                val be = maxOf(bs + 1, rel(s.endMs))
                if (bs > cursor) sb.append("{\\k").append(bs - cursor).append('}')            // a pause: nothing sung
                var text = s.text
                val lastOfWord = si == syl.size - 1
                if (lastOfWord && wi < ln.words.size - 1 && !text.endsWith(" ")) text += " "
                sb.append("{\\").append(tag).append(be - bs).append('}').append(AssText.escape(text))
                cursor = be
            }
        }
        return sb.toString()
    }
}

// ───────────────────────── parser ─────────────────────────

object AssParser {
    private val khaas = Regex("""^;\s*Khaas-([A-Za-z]+)\s*:\s*(.*)$""")

    /** Null when [text] is not an ASS file we can read (no events at all, or an unknown script type). */
    fun parse(textIn: String): AssDocument? {
        val text = textIn.removePrefix("\uFEFF")
        var section = ""
        val info = LinkedHashMap<String, String>()
        val kv = HashMap<String, String>()
        val styles = ArrayList<AssStyle>(); val events = ArrayList<AssEvent>()
        var styleFmt: List<String> = emptyList(); var eventFmt: List<String> = emptyList()
        for (raw in text.split('\n')) {
            val line = raw.trimEnd('\r')
            if (line.isBlank()) continue
            if (line.startsWith("[") && line.trimEnd().endsWith("]")) { section = line.trim().lowercase(); continue }
            when (section) {
                "[script info]" -> {
                    khaas.find(line)?.let { kv[it.groupValues[1].lowercase()] = it.groupValues[2].trim(); return@let }
                    if (line.startsWith(";")) continue
                    val i = line.indexOf(':'); if (i > 0) info[line.substring(0, i).trim()] = line.substring(i + 1).trim()
                }
                "[v4+ styles]", "[v4 styles]" -> {
                    if (line.startsWith("Format:", true)) styleFmt = line.substringAfter(':').split(',').map { it.trim().lowercase() }
                    else if (line.startsWith("Style:", true)) parseStyle(line.substringAfter(':').trimStart(), styleFmt)?.let { styles += it }
                }
                "[events]" -> {
                    if (line.startsWith("Format:", true)) eventFmt = line.substringAfter(':').split(',').map { it.trim().lowercase() }
                    else if (line.startsWith("Dialogue:", true) || line.startsWith("Comment:", true)) parseEvent(line, eventFmt)?.let { events += it }
                }
            }
        }
        if (events.none { !it.comment }) return null
        val st = info["ScriptType"]?.lowercase()
        if (st != null && st != "v4.00+" && st != "v4.00") return null
        return AssDocument(info, readMeta(kv), styles, events)
    }

    private fun readMeta(kv: Map<String, String>): AssMeta? {
        val gen = kv["gen"]?.toIntOrNull() ?: return null
        return AssMeta(
            songId = kv["song"]?.toLongOrNull() ?: return null, title = kv["title"].orEmpty(), artist = kv["artist"].orEmpty(),
            durationMs = kv["durationms"]?.toLongOrNull() ?: return null, origin = kv["origin"] ?: return null, provider = kv["provider"].orEmpty(),
            lang = kv["lang"].orEmpty(), textHash = kv["texthash"] ?: return null, gen = gen,
            createdMs = kv["created"]?.toLongOrNull() ?: 0L, confidence = kv["confidence"]?.toIntOrNull() ?: 100
        )
    }

    private fun parseStyle(body: String, fmt: List<String>): AssStyle? {
        val f = body.split(',').map { it.trim() }
        fun get(k: String) = fmt.indexOf(k).let { if (it in f.indices) f[it] else null }
        val name = get("name") ?: return null
        fun bool(k: String) = get(k)?.toIntOrNull()?.let { it != 0 } ?: false
        return AssStyle(
            name, get("fontname") ?: "Noto Sans", get("fontsize")?.toDoubleOrNull()?.toInt() ?: 64,
            get("primarycolour")?.let(::parseAssColor) ?: 0xFFFFFFFF.toInt(), get("secondarycolour")?.let(::parseAssColor) ?: 0xFFFFFFFF.toInt(),
            get("outlinecolour")?.let(::parseAssColor) ?: 0xFF000000.toInt(), get("backcolour")?.let(::parseAssColor) ?: 0x64000000,
            bool("bold"), bool("italic"), bool("underline"), bool("strikeout"),
            get("scalex")?.toDoubleOrNull()?.toInt() ?: 100, get("scaley")?.toDoubleOrNull()?.toInt() ?: 100,
            get("spacing")?.toDoubleOrNull()?.toInt() ?: 0, get("angle")?.toDoubleOrNull()?.toInt() ?: 0,
            get("borderstyle")?.toIntOrNull() ?: 1, get("outline")?.toDoubleOrNull() ?: 2.0, get("shadow")?.toDoubleOrNull() ?: 1.0,
            get("alignment")?.toIntOrNull() ?: 2, get("marginl")?.toIntOrNull() ?: 0, get("marginr")?.toIntOrNull() ?: 0,
            get("marginv")?.toIntOrNull() ?: 0, get("encoding")?.toIntOrNull() ?: 1
        )
    }

    private fun parseEvent(line: String, fmt: List<String>): AssEvent? {
        val comment = line.startsWith("Comment:", true)
        val body = line.substringAfter(':').trimStart()
        val cols = if (fmt.isEmpty()) listOf("layer", "start", "end", "style", "name", "marginl", "marginr", "marginv", "effect", "text") else fmt
        val parts = ArrayList<String>(cols.size)
        var from = 0
        for (i in 0 until cols.size - 1) {                      // Text is the last column and may contain commas
            val j = body.indexOf(',', from); if (j < 0) return null
            parts += body.substring(from, j); from = j + 1
        }
        parts += body.substring(from)
        fun get(k: String) = cols.indexOf(k).let { if (it in parts.indices) parts[it] else null }
        val s = AssTime.parse(get("start") ?: return null) ?: return null
        val e = AssTime.parse(get("end") ?: return null) ?: return null
        return AssEvent(
            get("layer")?.trim()?.toIntOrNull() ?: 0, s, e, get("style")?.trim().orEmpty(), get("name")?.trim().orEmpty(),
            get("marginl")?.trim()?.toIntOrNull() ?: 0, get("marginr")?.trim()?.toIntOrNull() ?: 0, get("marginv")?.trim()?.toIntOrNull() ?: 0,
            get("effect")?.trim().orEmpty(), get("text") ?: "", comment
        )
    }

    private val kTag = Regex("""\\(kf|ko|k|K)(-?\d+)""")

    /** One timed piece of a line: [cs] centiseconds of singing (or of silence when [text] is empty). */
    private class Piece(val cs: Int, val text: String)

    /** Splits one event's raw text into karaoke pieces. Null when the text has no karaoke tag at all. */
    private fun pieces(raw: String): List<Piece>? {
        val out = ArrayList<Piece>()
        var cur: StringBuilder? = null; var curCs = 0; var any = false
        val lead = StringBuilder()
        var i = 0
        fun flush() { val c = cur; if (c != null) out += Piece(curCs, c.toString()) }
        while (i < raw.length) {
            val c = raw[i]
            if (c == '{') {
                val e = raw.indexOf('}', i); val block = if (e < 0) raw.substring(i + 1) else raw.substring(i + 1, e)
                val k = kTag.findAll(block).lastOrNull()
                if (k != null) { any = true; flush(); cur = StringBuilder(); curCs = k.groupValues[2].toInt().coerceAtLeast(0) }
                i = if (e < 0) raw.length else e + 1; continue
            }
            val sb = cur ?: lead
            if (c == '\\' && i + 1 < raw.length) {
                when (raw[i + 1]) { 'N', 'n', 'h' -> sb.append(' '); '{' -> sb.append('{'); '}' -> sb.append('}'); else -> { sb.append(c); sb.append(raw[i + 1]) } }
                i += 2; continue
            }
            sb.append(c); i++
        }
        flush()
        if (!any) return null
        return out
    }

    /** The document as a [LyricsTimeline]: karaoke words / syllables where the file has them, plain lines where it does not. */
    fun timeline(doc: AssDocument): LyricsTimeline {
        val main = doc.events.filter { !it.comment && !isTranslation(it) && it.layer == (doc.events.filter { e -> !e.comment && !isTranslation(e) }.minOfOrNull { e -> e.layer } ?: 0) }
            .sortedBy { it.startMs }
        val trEvents = doc.events.filter { !it.comment && isTranslation(it) }
        val lines = ArrayList<TlLine>(main.size)
        for (e in main) {
            val tr = trEvents.firstOrNull { Math.abs(it.startMs - e.startMs) <= 60 }?.let { AssText.plain(it.text) }?.takeIf { it.isNotBlank() }
            val pcs = pieces(e.text)
            if (pcs == null) {
                val t = AssText.plain(e.text)
                if (t.isNotBlank() || e.endMs > e.startMs) lines += TlLine(e.startMs, e.endMs, t, emptyList(), tr)
                continue
            }
            val words = ArrayList<TlWord>()
            var t = e.startMs
            var wordSyl = ArrayList<TlSyl>(); var wordText = StringBuilder(); var lastSylEnd = -1L
            fun flushWord() {
                if (wordSyl.isEmpty()) { wordText = StringBuilder(); return }
                val text = wordText.toString().replace(Regex("[\\s\\u00A0]+"), " ")
                if (text.isNotBlank()) words += TlWord(wordSyl.first().startMs, lastSylEnd, text, if (wordSyl.size > 1) wordSyl.toList() else emptyList())
                wordSyl = ArrayList(); wordText = StringBuilder(); lastSylEnd = -1L
            }
            for (p in pcs) {
                val start = t; val end = t + p.cs * 10L; t = end
                val txt = p.text
                if (txt.isEmpty()) { flushWord(); continue }                              // pure silence
                if (txt.isBlank()) { if (wordSyl.isNotEmpty()) wordText.append(" "); flushWord(); continue }
                if (txt.first().isWhitespace()) flushWord()
                wordSyl += TlSyl(start, end, txt); wordText.append(txt); lastSylEnd = end
                if (txt.last().isWhitespace()) flushWord()
            }
            flushWord()
            val text = AssText.plain(e.text)
            if (text.isBlank() && e.endMs <= e.startMs) continue
            lines += TlLine(e.startMs, e.endMs, text, words, tr)
        }
        return LyricsTimeline(lines, doc.meta)
    }

    private fun isTranslation(e: AssEvent) = e.style.contains("transl", ignoreCase = true)
}
