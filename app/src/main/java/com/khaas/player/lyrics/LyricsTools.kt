package com.khaas.player.lyrics

import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * Pure Kotlin (no Android types, unit-tested on the JVM):
 *  - reading .lrc / .elrc files in whatever encoding they were saved in,
 *  - ranking lyric results so synced lyrics always beat plain text,
 *  - the translation plan (which language goes below which song), the Google response parser + line aligner,
 *  - a Devanagari -> Hinglish romaniser.
 */

// ───────────────────────────── file reading ─────────────────────────────

/**
 * Lyric files are often not UTF-8 (UTF-16 from Windows editors, UTF-8 with BOM, or old Windows-1252 files).
 * Reading them blindly as UTF-8 gives garbage and the file looks like it "was not read".
 */
fun decodeLyricBytes(b: ByteArray): String {
    if (b.isEmpty()) return ""
    fun s(cs: Charset, off: Int) = String(b, off, b.size - off, cs)
    if (b.size >= 3 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte()) return s(Charsets.UTF_8, 3)
    if (b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte()) return s(Charsets.UTF_16LE, 2)
    if (b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte()) return s(Charsets.UTF_16BE, 2)
    // BOM-less UTF-16: ASCII text has a zero byte in every other position.
    if (b.size >= 8) {
        var even = 0; var odd = 0
        val n = minOf(b.size, 400)
        for (i in 0 until n) if (b[i] == 0.toByte()) { if (i % 2 == 0) even++ else odd++ }
        if (odd > n / 4 && even == 0) return s(Charsets.UTF_16LE, 0)
        if (even > n / 4 && odd == 0) return s(Charsets.UTF_16BE, 0)
    }
    return try {
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(b)).toString()
    } catch (_: CharacterCodingException) {
        String(b, runCatching { Charset.forName("windows-1252") }.getOrDefault(Charsets.ISO_8859_1))
    }
}

private val audioExts = setOf("mp3", "flac", "m4a", "aac", "wav", "ogg", "opus", "wma", "alac", "aiff", "ape", "wv")

private fun nameKey(s: String): String = s.filter { it.isLetterOrDigit() }.lowercase()

/**
 * `Song.lrc` next to `Song.mp3`, found even when the extension is `.LRC`, the case differs, the player that saved it wrote
 * `Song.mp3.lrc`, or punctuation / spacing differs ("Song - Name.lrc" vs "Song_Name.mp3").
 */
fun findSidecarFile(dir: File, base: String, ext: String): File? {
    val exact = File(dir, "$base.$ext")
    if (exact.isFile) return exact
    val names = dir.list() ?: return null
    val suffix = ".$ext"
    val mine = names.filter { it.endsWith(suffix, ignoreCase = true) }
    if (mine.isEmpty()) return null
    val want = "$base$suffix"
    fun pick(n: String?): File? = n?.let { File(dir, it) }?.takeIf { it.isFile }
    pick(mine.firstOrNull { it.equals(want, ignoreCase = true) })?.let { return it }
    pick(mine.firstOrNull { n ->
        val stem = n.dropLast(suffix.length)
        stem.substringAfterLast('.', "").lowercase() in audioExts && stem.substringBeforeLast('.').equals(base, ignoreCase = true)
    })?.let { return it }
    val key = nameKey(base)
    if (key.isEmpty()) return null
    return pick(mine.firstOrNull { nameKey(it.dropLast(suffix.length)) == key })
}

// ───────────────────────────── ranking ─────────────────────────────

/** Higher is better: real word-synced (3) > line-synced (2, an estimated-word copy is also 2) > plain text (1). */
fun Lyrics.rank(): Int = when {
    isGuess() -> 2
    wordSynced -> 3
    synced -> 2
    else -> 1
}

/** True for a copy whose word timings were guessed from line timing (see [WordGuess]). Never written into a file. */
fun Lyrics.isGuess(): Boolean = source.startsWith(GUESS_PREFIX) || source.startsWith(ALIGNED_PREFIX)

const val GUESS_PREFIX = "Estimated · "
/** Word times guessed from line sync and then snapped to the song's own audio (see [LyricAlign]). Still an estimate: never written to a file. */
const val ALIGNED_PREFIX = "Estimated (audio) · "

/** Whisper timing is derived data stored in Khaas's ASS cache, not provider ELRC. */
const val WHISPER_PREFIX = "Whisper aligned · "

/** Legacy label kept only so older saved preferences/source labels remain readable. */
const val AI_PREFIX = "AI aligned · "

fun Lyrics.isWhisper(): Boolean = source.startsWith(WHISPER_PREFIX)

/** The provider name behind a source label, with derived timing labels removed. */
fun String.baseSource(): String = removePrefix(WHISPER_PREFIX).removePrefix(AI_PREFIX)
    .removePrefix(ALIGNED_PREFIX).removePrefix(GUESS_PREFIX)

/** Same lines without any word timing (what is written to a file or shown in the editor when the words were only guessed). */
fun Lyrics.withoutWords(): Lyrics = copy(lines = lines.map { it.copy(words = null, endMs = null) })

/** Names of the online services. Lyrics from these (and estimated copies of them) count as "online" for ordering. */
val ONLINE_SOURCES: Set<String> = setOf("Musixmatch", "LyricsPlus", "BetterLyrics", "Binimum", "LRC.red", "Megalobiz", "LRCLIB", "Kugou", "NetEase", "QQ Music", "JioSaavn", "lyrics.ovh")

fun Lyrics.isOnline(): Boolean = !isWhisper() && source.baseSource() in ONLINE_SOURCES

// ───────────────────────────── does it fit the song? ─────────────────────────────

enum class Fit { OK, TOO_LONG, TOO_SHORT, UNKNOWN }

object LyricsFit {
    /**
     * Synced lyrics whose last line lies far beyond the end of the song (or ends long before it) are for another edit of the
     * song. Their timing would run too fast or finish early, so they are ranked below any result that fits.
     */
    fun verdict(l: Lyrics, durMs: Long): Fit {
        if (!l.synced || durMs < 45_000L) return Fit.UNKNOWN
        val last = l.lines.lastOrNull { it.text.isNotBlank() }?.let { maxOf(it.timeMs, it.endMs ?: 0L) } ?: return Fit.UNKNOWN
        return when {
            last > durMs + 6_000L -> Fit.TOO_LONG
            last < durMs * 45L / 100L -> Fit.TOO_SHORT
            else -> Fit.OK
        }
    }

    fun misfit(l: Lyrics, durMs: Long): Boolean = verdict(l, durMs).let { it == Fit.TOO_LONG || it == Fit.TOO_SHORT }

    /** Sort score, higher first: fitting word sync 40, fitting line sync 30, misfit word 25, misfit line 20, plain text 10. */
    fun score(l: Lyrics, durMs: Long): Int {
        val bad = misfit(l, durMs)
        return when (l.rank()) {
            3 -> if (bad) 25 else 40
            2 -> if (bad) 20 else 30
            else -> 10
        }
    }
}

// ───────────────────────────── guess the words ─────────────────────────────

/**
 * Builds word timings for lyrics that only have line timing, so every enhanced-LRC (ELRC) feature still works.
 * Each word gets a share of the sung part of its line in proportion to how many syllables it has. The sung part ends
 * before the next line starts (or after a natural singing pace when there is an instrumental gap).
 * This is an ESTIMATE: it is always labelled as such and is never written to a file.
 */
object WordGuess {
    private const val MS_PER_SYLLABLE = 230L
    private const val BREATH_MS = 120L
    private const val VOWELS = "aeiouyàáâäãåèéêëìíîïòóôöõùúûüāēīōū"

    /** Rough syllable count (Latin: vowel groups; Devanagari and other scripts: letters; CJK: one per character). */
    fun weight(word: String): Float {
        var groups = 0; var inVowel = false; var letters = 0; var latin = 0
        for (ch in word) {
            if (!ch.isLetter()) { inVowel = false; continue }
            letters++
            if (Scripts.of(ch) == Script.LATIN) {
                latin++
                val v = ch.lowercaseChar() in VOWELS
                if (v && !inVowel) groups++
                inVowel = v
            } else inVowel = false
        }
        var w = when {
            letters == 0 -> 0.3f
            latin * 2 >= letters -> maxOf(1, groups).toFloat()
            else -> letters.toFloat()
        }
        val last = word.trimEnd().lastOrNull()
        if (last == ',' || last == ';' || last == ':' || last == '.' || last == '!' || last == '?' || last == '…') w += 0.5f
        return w
    }

    /** Splits like the reel does (whitespace; every CJK character on its own) so the guessed words match the reel's tokens one to one. */
    private fun split(text: String): List<Pair<String, Boolean>> {
        val out = ArrayList<Pair<String, Boolean>>()          // text, glued to the previous piece
        for (raw in text.trim().split(Regex("""\s+"""))) {
            if (raw.isEmpty()) continue
            val buf = StringBuilder(); var glue = false
            var i = 0
            while (i < raw.length) {
                val cp = raw.codePointAt(i); i += Character.charCount(cp)
                if (Scripts.of(String(Character.toChars(cp))[0]) == Script.CJK) {
                    if (buf.isNotEmpty()) { out += buf.toString() to glue; glue = true; buf.setLength(0) }
                    out += String(Character.toChars(cp)) to glue; glue = true
                } else buf.appendCodePoint(cp)
            }
            if (buf.isNotEmpty()) out += buf.toString() to glue
        }
        return out
    }

    fun guess(l: Lyrics, durMs: Long): Lyrics? {
        if (!l.synced || l.wordSynced || l.lines.none { it.text.isNotBlank() }) return null
        val out = ArrayList<LyricLine>(l.lines.size)
        for ((i, ln) in l.lines.withIndex()) {
            if (ln.text.isBlank()) { out += ln; continue }
            val toks = split(ln.text)
            if (toks.isEmpty()) { out += ln; continue }
            val ws = DoubleArray(toks.size) { weight(toks[it].first).toDouble().coerceAtLeast(0.3) }
            val total = ws.sum()
            val nextStart = l.lines.getOrNull(i + 1)?.timeMs
                ?: (if (durMs > ln.timeMs + 1_500L) durMs else ln.timeMs + 6_000L)
            val gap = nextStart - ln.timeMs
            val natural = (total * MS_PER_SYLLABLE).toLong().coerceIn(500L, 9_000L)
            val sung = when {
                gap <= 0L -> natural
                gap - BREATH_MS >= natural -> natural
                else -> maxOf(300L, gap - BREATH_MS)
            }
            val words = ArrayList<LyricWord>(toks.size)
            var acc = 0.0
            for ((k, t) in toks.withIndex()) {
                val start = ln.timeMs + (sung * acc / total).toLong()
                acc += ws[k]
                val end = ln.timeMs + (sung * acc / total).toLong()
                val gluedNext = toks.getOrNull(k + 1)?.second == true
                val text = if (k + 1 < toks.size && !gluedNext) t.first + " " else t.first
                words += LyricWord(start, text, maxOf(end, start + 40L))
            }
            out += ln.copy(words = words, endMs = ln.timeMs + sung)
        }
        return Lyrics(out, true, GUESS_PREFIX + l.source)
    }
}

// ───────────────────────────── search keys ─────────────────────────────

object QueryKeys {
    /**
     * Search strings for one song, most specific first, no duplicates. Indian songs are often tagged with several singers
     * or a film name, so the title alone (and the title with every singer) are tried as well as "title + first artist".
     */
    fun build(title: String, artists: List<String>): List<String> {
        val t = title.trim()
        if (t.isEmpty()) return emptyList()
        val a = artists.map { it.trim() }.filter { it.isNotEmpty() }
        val out = LinkedHashSet<String>()
        if (a.isNotEmpty()) out += "$t ${a.first()}"
        out += t
        if (a.size > 1) out += "$t ${a.take(3).joinToString(" ")}"
        return out.toList()
    }
}

/** Moves every line (and word) by [-offsetMs]: a positive offset makes the lyrics appear that much sooner. */
fun Lyrics.withOffset(offsetMs: Long): Lyrics {
    if (offsetMs == 0L || !synced) return this
    fun m(t: Long) = (t - offsetMs).coerceAtLeast(0L)
    return copy(lines = lines.map { ln ->
        ln.copy(timeMs = m(ln.timeMs), endMs = ln.endMs?.let(::m),
            words = ln.words?.map { w -> w.copy(startMs = m(w.startMs), endMs = w.endMs?.let(::m)) })
    })
}

/** Same lines, with [tr] (one entry per line, null = nothing) shown below them. */
fun Lyrics.withTranslations(tr: List<String?>): Lyrics =
    copy(lines = lines.mapIndexed { i, ln -> val t = tr.getOrNull(i); if (t.isNullOrBlank()) ln else ln.copy(tr = t) })

// ───────────────────────────── scripts ─────────────────────────────

enum class Script { LATIN, DEVANAGARI, GURMUKHI, ARABIC, CJK, HANGUL, CYRILLIC, OTHER_INDIC, OTHER, NONE }

object Scripts {
    fun of(ch: Char): Script {
        val c = ch.code
        return when {
            !ch.isLetter() -> Script.NONE
            c < 0x250 || c in 0x1E00..0x1EFF -> Script.LATIN
            c in 0x0900..0x097F -> Script.DEVANAGARI
            c in 0x0A00..0x0A7F -> Script.GURMUKHI
            c in 0x0980..0x0DFF -> Script.OTHER_INDIC
            c in 0x0600..0x06FF || c in 0x0750..0x077F || c in 0xFB50..0xFDFF || c in 0xFE70..0xFEFF -> Script.ARABIC
            c in 0x3040..0x30FF || c in 0x3400..0x4DBF || c in 0x4E00..0x9FFF -> Script.CJK
            c in 0xAC00..0xD7AF || c in 0x1100..0x11FF -> Script.HANGUL
            c in 0x0400..0x04FF -> Script.CYRILLIC
            else -> Script.OTHER
        }
    }

    /** The script most letters of [text] are written in. */
    fun dominant(text: String): Script {
        val n = IntArray(Script.entries.size)
        for (ch in text) { val s = of(ch); if (s != Script.NONE) n[s.ordinal]++ }
        var best = Script.NONE; var bestN = 0
        for (s in Script.entries) if (s != Script.NONE && n[s.ordinal] > bestN) { best = s; bestN = n[s.ordinal] }
        return best
    }
}

// ───────────────────────────── translation plan ─────────────────────────────

/** [lang] = language to translate INTO; [translate] = false means the text is already Hindi and is only written in Latin letters. */
data class TranslateTarget(val lang: String, val romanize: Boolean, val translate: Boolean = true)

object TranslatePlan {
    /** Languages that read as "Indian" for the AUTO rule: their translation goes below in Hindi, everything else goes to English. */
    private val indic = setOf(
        "pa", "ur", "bn", "gu", "mr", "ta", "te", "kn", "ml", "ne", "si", "sa", "as", "or", "sd", "bho", "mai", "raj", "hne", "doi", "kok", "mni", "ks"
    )

    /**
     * [src] is the language Google detected. [choice]: AUTO | EN | HI | HINGLISH.
     * AUTO: English and Hindi are left alone, Punjabi / Urdu / Bengali / ... get Hindi, every other language gets English.
     * Returns null when nothing should be added below the lyrics.
     */
    fun target(src: String, choice: String, script: Script): TranslateTarget? {
        val s = src.lowercase().substringBefore('-').substringBefore('_')
        return when (choice) {
            "EN" -> if (s == "en") null else TranslateTarget("en", false)
            "HI" -> if (s == "hi") null else TranslateTarget("hi", false)
            "HINGLISH" -> when {
                s == "hi" -> if (script == Script.DEVANAGARI) TranslateTarget("hi", romanize = true, translate = false) else null
                s == "en" -> null
                else -> TranslateTarget("hi", romanize = true)
            }
            else -> when {
                s == "en" || s == "hi" || s.isEmpty() || s == "und" -> null
                s in indic -> TranslateTarget("hi", false)
                else -> TranslateTarget("en", false)
            }
        }
    }
}

// ───────────────────────────── tiny JSON reader ─────────────────────────────

/** Just enough JSON to read Google's nested-array response with no Android dependency. Objects are read as Map. */
object MiniJson {
    fun parse(s: String): Any? = try { P(s).run { ws(); val v = value(); v } } catch (_: Exception) { null }

    private class P(val s: String) {
        var i = 0
        fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }
        fun value(): Any? {
            ws()
            return when (s[i]) {
                '[' -> { i++; val out = ArrayList<Any?>(); ws()
                    if (s[i] == ']') { i++; return out }
                    while (true) { out += value(); ws(); if (s[i] == ',') i++ else { i++; break } }
                    out }
                '{' -> { i++; val out = LinkedHashMap<String, Any?>(); ws()
                    if (s[i] == '}') { i++; return out }
                    while (true) { ws(); val k = str(); ws(); i++; out[k] = value(); ws(); if (s[i] == ',') i++ else { i++; break } }
                    out }
                '"' -> str()
                else -> { val st = i; while (i < s.length && s[i] !in ",]} \n\r\t") i++
                    val t = s.substring(st, i)
                    when (t) { "null" -> null; "true" -> true; "false" -> false; else -> t.toDoubleOrNull() } }
            }
        }
        fun str(): String {
            i++; val sb = StringBuilder()
            while (s[i] != '"') {
                if (s[i] == '\\') {
                    i++
                    when (val e = s[i]) {
                        'n' -> sb.append('\n'); 't' -> sb.append('\t'); 'r' -> sb.append('\r'); 'b' -> sb.append('\b'); 'f' -> sb.append('\u000c')
                        'u' -> { sb.append(s.substring(i + 1, i + 5).toInt(16).toChar()); i += 4 }
                        else -> sb.append(e)
                    }
                } else sb.append(s[i])
                i++
            }
            i++
            return sb.toString()
        }
    }
}

// ───────────────────────────── Google translate response ─────────────────────────────

class TranslatedPiece(val original: String, val translated: String)
class TranslateResponse(val pieces: List<TranslatedPiece>, val detected: String)

object GTranslate {
    /** `[[["hello","namaste",...],...],null,"hi",...]` -> pieces + detected source language. */
    fun parse(json: String): TranslateResponse? {
        val root = MiniJson.parse(json) as? List<*> ?: return null
        val segs = root.getOrNull(0) as? List<*> ?: return null
        val out = ArrayList<TranslatedPiece>()
        for (seg in segs) {
            val a = seg as? List<*> ?: continue
            val t = a.getOrNull(0) as? String ?: continue
            val o = a.getOrNull(1) as? String ?: continue
            out += TranslatedPiece(o, t)
        }
        if (out.isEmpty()) return null
        return TranslateResponse(out, (root.getOrNull(2) as? String).orEmpty())
    }

    /**
     * Google returns one piece per sentence. This puts the pieces back on the lines they came from by walking the
     * original text, never by counting. Returns null when the pieces do not rebuild the sent text exactly or a piece
     * spans several lines, so the caller can translate line by line instead of showing text under the wrong line.
     */
    fun align(lines: List<String>, resp: TranslateResponse): List<String?>? {
        val sent = lines.joinToString("\n")
        val rebuilt = resp.pieces.joinToString("") { it.original }
        if (rebuilt.trimEnd('\n') != sent.trimEnd('\n')) return null
        val starts = IntArray(lines.size)
        var pos = 0
        for (i in lines.indices) { starts[i] = pos; pos += lines[i].length + 1 }
        val result = arrayOfNulls<StringBuilder>(lines.size)
        var at = 0
        for (p in resp.pieces) {
            val body = p.original.trimEnd('\n')
            if (body.isBlank()) { at += p.original.length; continue }
            if (body.trim('\n').contains('\n')) return null
            val lead = p.original.length - p.original.trimStart('\n').length
            val li = lines.indices.lastOrNull { starts[it] <= at + lead } ?: 0
            val sb = result[li] ?: StringBuilder().also { result[li] = it }
            if (sb.isNotEmpty()) sb.append(' ')
            sb.append(p.translated.trim())
            at += p.original.length
        }
        return result.mapIndexed { i, sb -> sb?.toString()?.takeIf { it.isNotBlank() && lines[i].isNotBlank() } }
    }

    /** A line whose "translation" is the same text (already Hindi / English) is not shown twice. */
    fun cleanUp(lines: List<String>, tr: List<String?>): List<String?> = tr.mapIndexed { i, t ->
        val o = lines.getOrNull(i).orEmpty()
        if (t == null || norm(t) == norm(o)) null else t
    }

    private fun norm(s: String) = s.filter { it.isLetterOrDigit() }.lowercase()

    /** Groups non-blank lines into requests of at most [maxChars] characters; returns line-index groups. */
    fun batches(lines: List<String>, maxChars: Int = 700): List<List<Int>> {
        val out = ArrayList<List<Int>>()
        var cur = ArrayList<Int>(); var n = 0
        for ((i, l) in lines.withIndex()) {
            if (l.isBlank()) continue
            if (cur.isNotEmpty() && n + l.length + 1 > maxChars) { out += cur; cur = ArrayList(); n = 0 }
            cur += i; n += l.length + 1
        }
        if (cur.isNotEmpty()) out += cur
        return out
    }
}

// ───────────────────────────── Devanagari -> Hinglish ─────────────────────────────

/** Writes Hindi (Devanagari) in Latin letters the way people type it: "मेरा दिल" -> "mera dil". Everything else is left alone. */
object Hinglish {
    private val cons = mapOf(
        'क' to "k", 'ख' to "kh", 'ग' to "g", 'घ' to "gh", 'ङ' to "ng", 'च' to "ch", 'छ' to "chh", 'ज' to "j", 'झ' to "jh", 'ञ' to "n",
        'ट' to "t", 'ठ' to "th", 'ड' to "d", 'ढ' to "dh", 'ण' to "n", 'त' to "t", 'थ' to "th", 'द' to "d", 'ध' to "dh", 'न' to "n",
        'प' to "p", 'फ' to "ph", 'ब' to "b", 'भ' to "bh", 'म' to "m", 'य' to "y", 'र' to "r", 'ल' to "l", 'व' to "v", 'श' to "sh",
        'ष' to "sh", 'स' to "s", 'ह' to "h", 'ळ' to "l"
    )
    private val nukta = mapOf('क' to "q", 'ख' to "kh", 'ग' to "g", 'ज' to "z", 'ड' to "r", 'ढ' to "rh", 'फ' to "f")
    private val indep = mapOf(
        'अ' to "a", 'आ' to "aa", 'इ' to "i", 'ई' to "i", 'उ' to "u", 'ऊ' to "u", 'ऋ' to "ri", 'ए' to "e", 'ऐ' to "ai",
        'ओ' to "o", 'औ' to "au", 'ऑ' to "o", 'ऍ' to "e"
    )
    private val matra = mapOf(
        'ा' to "aa", 'ि' to "i", 'ी' to "i", 'ु' to "u", 'ू' to "u", 'ृ' to "ri", 'े' to "e", 'ै' to "ai", 'ो' to "o", 'ौ' to "au",
        'ॉ' to "o", 'ॅ' to "e"
    )
    private const val VIRAMA = '\u094D'
    private const val NUKTA = '\u093C'
    private val digits = mapOf('०' to '0', '१' to '1', '२' to '2', '३' to '3', '४' to '4', '५' to '5', '६' to '6', '७' to '7', '८' to '8', '९' to '9')

    private class U(val c: String, var v: String?, val explicit: Boolean, var halant: Boolean = false, var suffix: String = "")

    fun isDevanagari(ch: Char) = ch.code in 0x0900..0x097F

    fun romanize(text: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < text.length) {
            if (!isDevanagari(text[i])) { sb.append(text[i]); i++; continue }
            var j = i
            while (j < text.length && isDevanagari(text[j])) j++
            sb.append(word(text.substring(i, j)))
            i = j
        }
        return sb.toString()
    }

    private fun word(w: String): String {
        val us = ArrayList<U>()
        var i = 0
        while (i < w.length) {
            val ch = w[i]
            when {
                cons.containsKey(ch) -> {
                    var base: String
                    if (ch == 'ज' && w.getOrNull(i + 1) == VIRAMA && w.getOrNull(i + 2) == 'ञ') { base = "gy"; i += 3 }
                    else {
                        base = cons.getValue(ch); i++
                        if (w.getOrNull(i) == NUKTA) { nukta[ch]?.let { base = it }; i++ }
                    }
                    val u = U(base, null, false)
                    val nx = w.getOrNull(i)
                    when {
                        nx == VIRAMA -> { u.halant = true; u.v = ""; i++ }
                        nx != null && matra.containsKey(nx) -> { u.v = matra.getValue(nx); i++ }
                    }
                    us += u; continue
                }
                indep.containsKey(ch) -> us += U("", indep.getValue(ch), true)
                ch == 'ं' || ch == 'ँ' -> { val l = us.lastOrNull(); if (l != null) l.suffix += "n" else us += U("n", "", true) }
                ch == 'ः' -> { val l = us.lastOrNull(); if (l != null) l.suffix += "h" else us += U("h", "", true) }
                ch == '।' || ch == '॥' -> us += U(".", "", true)
                digits.containsKey(ch) -> us += U(digits.getValue(ch).toString(), "", true)
                else -> {}
            }
            i++
        }
        // Schwa deletion: the inherent "a" is not spoken at the end of a word or between two syllables ("kamla", "samjha").
        val pronounced = BooleanArray(us.size)
        val sb = StringBuilder()
        for ((k, u) in us.withIndex()) {
            val v = when {
                u.v != null && u.explicit -> u.v!!
                u.halant -> ""
                u.v != null -> if (u.v == "aa" && k == us.lastIndex && u.c.isNotEmpty()) "a" else u.v!!   // mera, tera: a final long aa is short
                us.size == 1 -> "a"
                k == us.lastIndex && u.suffix.isEmpty() -> ""
                k > 0 && pronounced[k - 1] && us.getOrNull(k + 1)?.let { it.explicit || it.v != null && !it.halant } == true && u.suffix.isEmpty() -> ""
                else -> "a"
            }
            pronounced[k] = v.isNotEmpty() && u.c != "."
            val extra = if (u.suffix == "n" && v == "e") "in" else u.suffix
            sb.append(u.c).append(v).append(extra)
        }
        return sb.toString()
    }
}

/** A translation that came with a source (NetEase ships Chinese ones) is only kept when it is readable: Latin or Devanagari. */
fun Lyrics.keepReadableTr(): Lyrics {
    if (lines.none { it.tr != null }) return this
    return copy(lines = lines.map { ln ->
        val t = ln.tr
        val s = if (t == null) Script.NONE else Scripts.dominant(t)
        if (t != null && s != Script.LATIN && s != Script.DEVANAGARI && s != Script.NONE) ln.copy(tr = null) else ln
    })
}
