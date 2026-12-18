package com.khaas.player.reel

import com.khaas.player.lyrics.Lyrics
import com.khaas.player.lyrics.LyricsTimeline
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Pure Kotlin (no Android types): everything the motion-graphics engine needs to turn lyrics into a deterministic timeline.
 * Unit-tested on the JVM. Nothing in here invents timing: lines use their LRC time, words only get a time when the ELRC data has one.
 */
object Ease {
    fun clamp01(x: Float): Float = if (x < 0f) 0f else if (x > 1f) 1f else x
    fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
    /** 0 before [a], 1 after [b], linear in between. */
    fun seg(t: Float, a: Float, b: Float): Float = if (b <= a) (if (t >= b) 1f else 0f) else clamp01((t - a) / (b - a))
    fun inQuad(x: Float): Float = x * x
    fun outQuad(x: Float): Float = 1f - (1f - x) * (1f - x)
    fun inCubic(x: Float): Float = x * x * x
    fun outCubic(x: Float): Float { val y = 1f - x; return 1f - y * y * y }
    fun inOutCubic(x: Float): Float = if (x < 0.5f) 4f * x * x * x else { val y = -2f * x + 2f; 1f - y * y * y / 2f }
    fun outExpo(x: Float): Float = if (x >= 1f) 1f else if (x <= 0f) 0f else 1f - 2f.pow(-10f * x)
    fun inOutSine(x: Float): Float = (1f - kotlin.math.cos(PI.toFloat() * x)) / 2f
    /** Overshoots past 1 and settles. */
    fun outBack(x: Float, s: Float = 1.70158f): Float { val c = x - 1f; return c * c * ((s + 1f) * c + s) + 1f }
    fun outElastic(x: Float): Float {
        if (x <= 0f) return 0f
        if (x >= 1f) return 1f
        return 2f.pow(-10f * x) * sin((x * 10f - 0.75f) * (2f * PI.toFloat() / 3f)) + 1f
    }
    /** 1 -> 0 decaying pulse, for "hit" moments. */
    fun hit(t: Float, len: Float): Float = 1f - outCubic(seg(t, 0f, len))
}

/**
 * Display-vsync frame-rate divider. Uses a fractional phase accumulator so 60 FPS on a 90 Hz panel
 * renders two of every three vsyncs (rather than accidentally dropping to 45 FPS).
 */
class FramePacer {
    private var phase = 0
    private var lastDisplayHz = 0
    private var lastTargetHz = 0

    fun reset() {
        phase = 0
        lastDisplayHz = 0
        lastTargetHz = 0
    }

    /** Returns true for the vsyncs on which a render should be issued. */
    fun shouldRender(displayHz: Int, targetHz: Int): Boolean {
        val display = displayHz.coerceAtLeast(1)
        val target = targetHz.coerceIn(1, display)
        if (display != lastDisplayHz || target != lastTargetHz) {
            phase = 0
            lastDisplayHz = display
            lastTargetHz = target
        }
        phase += target
        if (phase < display) return false
        phase -= display
        return true
    }
}

/** Stateless deterministic noise: the same (seed, i) always gives the same value, so every frame of a beat is reproducible. */
object Rng {
    fun hash(a: Int): Int {
        var x = a * 0x9E3779B1.toInt()
        x = x xor (x ushr 15)
        x *= 0x85EBCA6B.toInt()
        x = x xor (x ushr 13)
        x *= 0xC2B2AE35.toInt()
        x = x xor (x ushr 16)
        return x
    }
    /** 0 .. 1 */
    fun f(seed: Int, i: Int): Float = (hash(seed * 31 + i * 7919 + 17) ushr 8) / 16777216f
    /** -1 .. 1 */
    fun s(seed: Int, i: Int): Float = f(seed, i) * 2f - 1f
    fun frac(x: Float): Float = x - kotlin.math.floor(x)
}

/** One word-like unit. [glue] = no space before it (CJK characters are laid out one by one so a line can wrap anywhere). */
class Tok(val text: String, val glue: Boolean)

object ReelText {
    private val complexScripts = setOf(
        Character.UnicodeScript.DEVANAGARI, Character.UnicodeScript.BENGALI, Character.UnicodeScript.GURMUKHI,
        Character.UnicodeScript.GUJARATI, Character.UnicodeScript.ORIYA, Character.UnicodeScript.TAMIL,
        Character.UnicodeScript.TELUGU, Character.UnicodeScript.KANNADA, Character.UnicodeScript.MALAYALAM,
        Character.UnicodeScript.SINHALA, Character.UnicodeScript.THAI, Character.UnicodeScript.LAO,
        Character.UnicodeScript.KHMER, Character.UnicodeScript.MYANMAR, Character.UnicodeScript.TIBETAN,
        Character.UnicodeScript.ARABIC, Character.UnicodeScript.HEBREW, Character.UnicodeScript.SYRIAC,
        Character.UnicodeScript.THAANA
    )

    /** Scripts whose letters join or reorder: never cut a word into single letters, never add letter spacing. */
    fun isComplex(s: String): Boolean {
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            if (cp > 0x2FF && Character.UnicodeScript.of(cp) in complexScripts) return true
            i += Character.charCount(cp)
        }
        return false
    }

    private fun isCjk(cp: Int): Boolean {
        if (cp < 0x2E80) return false
        val sc = Character.UnicodeScript.of(cp)
        return sc == Character.UnicodeScript.HAN || sc == Character.UnicodeScript.HIRAGANA || sc == Character.UnicodeScript.KATAKANA
    }

    fun tokens(text: String): List<Tok> {
        val out = ArrayList<Tok>()
        val raws = text.trim().split(Regex("\\s+"))
        for (raw in raws) {
            if (raw.isEmpty()) continue
            val buf = StringBuilder()
            var glueNext = false
            var i = 0
            while (i < raw.length) {
                val cp = raw.codePointAt(i)
                i += Character.charCount(cp)
                if (isCjk(cp)) {
                    if (buf.isNotEmpty()) { out += Tok(buf.toString(), glueNext); glueNext = true; buf.setLength(0) }
                    out += Tok(String(Character.toChars(cp)), glueNext)
                    glueNext = true
                } else buf.appendCodePoint(cp)
            }
            if (buf.isNotEmpty()) out += Tok(buf.toString(), glueNext)
        }
        return out
    }

    /** Key used to recognise a repeated line (a chorus): letters and digits only, case-insensitive. */
    fun norm(text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text) if (ch.isLetterOrDigit()) sb.append(ch.lowercaseChar())
        return sb.toString()
    }

    fun letterCount(text: String): Int = text.count { it.isLetter() }
}

class BeatWord(val text: String, val startMs: Long, val endMs: Long)

/** One lyric line as a designed composition. Everything a template may adapt to (length, energy, repeats) is decided here. */
class Beat(
    val index: Int, val lineIndex: Int,
    val startMs: Long, val holdEndMs: Long, val nextStartMs: Long,
    val text: String, val tr: String?,
    /** Real ELRC word timings, only when they match the visible words one to one. Otherwise null and the whole line is the unit. */
    val words: List<BeatWord>?,
    val before: List<String>, val after: List<String>,
    val variant: Int, val repeats: Int,
    val energy: Float, val kind: Kind, val complex: Boolean, val total: Int,
    /** True when the word timings were guessed from line timing (not real ELRC data). */
    val estimated: Boolean = false
) {
    enum class Kind { WORD, SHORT, NORMAL, LONG }

    val durMs: Long get() = (holdEndMs - startMs).coerceAtLeast(1L)
    val chorus: Boolean get() = repeats >= 2
    /** Animation speed multiplier: quiet lines breathe slower, powerful lines snap faster. */
    val speed: Float get() = 0.8f + 0.55f * energy
    val tokens: List<Tok> by lazy(LazyThreadSafetyMode.PUBLICATION) { ReelText.tokens(text) }
    val seed: Int get() = text.hashCode() xor (index * 0x2F0B4A27)
    val nextText: String? get() = after.firstOrNull()
}

class ReelTimeline(val beats: List<Beat>, val id: Int) {
    /** Last beat that has started at [ms], or -1 before the first line. */
    fun indexAt(ms: Long): Int {
        var lo = 0; var hi = beats.size - 1; var r = -1
        while (lo <= hi) {
            val m = (lo + hi) ushr 1
            if (beats[m].startMs <= ms) { r = m; lo = m + 1 } else hi = m - 1
        }
        return r
    }

    companion object {
        private var counter = 0
        @Synchronized private fun nextId(): Int { counter += 1; return counter }

        /** Compatibility entry point for callers that still hold the legacy lyrics model. */
        fun build(l: Lyrics): ReelTimeline = build(LyricsTimeline.fromLyrics(l), l.source)

        /**
         * Build the Reels render index directly from the canonical ASS-derived timeline.
         * This is a presentation index only: all line/word timestamps come from the
         * shared timeline and no new timing is guessed here.
         */
        fun build(timeline: LyricsTimeline, source: String = "ASS"): ReelTimeline {
            val lines = timeline.lines
            val real = ArrayList<Int>()
            for (i in lines.indices) if (lines[i].text.isNotBlank()) real += i
            val keys = real.map { ReelText.norm(lines[it].text) }
            val total = HashMap<String, Int>()
            keys.forEach { total[it] = (total[it] ?: 0) + 1 }
            val seen = HashMap<String, Int>()
            val texts = real.map { lines[it].text.trim() }
            val beats = ArrayList<Beat>(real.size)
            for (bi in real.indices) {
                val li = real[bi]
                val ln = lines[li]
                val text = texts[bi]
                val key = keys[bi]
                val start = ln.startMs
                val rawNext = lines.getOrNull(li + 1)?.startMs ?: Long.MAX_VALUE
                val nextReal = if (bi + 1 < real.size) lines[real[bi + 1]].startMs else Long.MAX_VALUE
                val toks = ReelText.tokens(text)
                var hold = rawNext
                if (ln.endMs > start) hold = min(hold, ln.endMs + 400L)
                if (hold == Long.MAX_VALUE) hold = start + (1500L + 280L * toks.size).coerceIn(2500L, 7000L)
                hold = min(hold, start + 12000L)
                hold = max(hold, start + 500L)
                val nextStart = if (nextReal == Long.MAX_VALUE) hold else nextReal

                val cps = text.codePointCount(0, text.length)
                val wc = text.split(Regex("\\s+")).size
                val kind = when {
                    wc == 1 && cps <= 12 -> Beat.Kind.WORD
                    wc > 9 || cps > 56 -> Beat.Kind.LONG
                    wc <= 3 || cps <= 18 -> Beat.Kind.SHORT
                    else -> Beat.Kind.NORMAL
                }
                val variant = seen[key] ?: 0
                seen[key] = variant + 1
                val repeats = total[key] ?: 1

                var e = 0.45f
                if (text.contains('!')) e += 0.2f
                val letters = ReelText.letterCount(text)
                if (letters >= 3 && text == text.uppercase() && text != text.lowercase()) e += 0.2f
                if (text.contains("...") || text.contains('…')) e -= 0.15f
                if (text.startsWith("(") && text.endsWith(")")) e -= 0.2f
                if (repeats >= 2) e += 0.15f + (if (variant > 0) 0.05f else 0f)
                if (kind == Beat.Kind.WORD || kind == Beat.Kind.SHORT) e += 0.1f
                if (kind == Beat.Kind.LONG) e -= 0.1f
                val dur = hold - start
                if (dur < 2000L) e += 0.05f else if (dur > 6000L) e -= 0.1f
                e = Ease.clamp01(e)

                val w = ln.words
                val words = if (w.isNotEmpty() && w.size == toks.size) {
                    w.mapIndexed { wi, word ->
                        BeatWord(toks[wi].text, word.startMs, max(word.endMs, word.startMs + 80L))
                    }
                } else null

                beats += Beat(
                    index = bi, lineIndex = li, startMs = start, holdEndMs = hold, nextStartMs = nextStart,
                    text = text, tr = ln.tr?.trim()?.takeIf { it.isNotEmpty() }, words = words,
                    before = texts.subList(max(0, bi - 3), bi), after = texts.subList(bi + 1, min(texts.size, bi + 4)),
                    variant = variant, repeats = repeats, energy = e, kind = kind,
                    complex = ReelText.isComplex(text), total = real.size, estimated = source.startsWith("Estimated")
                )
            }
            return ReelTimeline(beats, nextId())
        }
    }
}

/** Colour helpers on plain ARGB ints (no Android types, so they are testable). */
object Col {
    fun a(c: Int): Int = c ushr 24
    fun withAlpha(c: Int, alpha: Float): Int = ((Ease.clamp01(alpha) * 255f + 0.5f).toInt() shl 24) or (c and 0x00FFFFFF)
    fun mix(c1: Int, c2: Int, t: Float): Int {
        val k = Ease.clamp01(t)
        fun ch(shift: Int): Int {
            val x = (c1 ushr shift) and 0xFF; val y = (c2 ushr shift) and 0xFF
            return (x + (y - x) * k + 0.5f).toInt().coerceIn(0, 255)
        }
        return (ch(24) shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
    /** HSV adjust on an ARGB colour (result is opaque). A near-grey accent keeps its saturation instead of turning red. */
    fun adjust(c: Int, hueShift: Float, sMin: Float, sMax: Float, vMin: Float, vMax: Float): Int {
        val r = ((c shr 16) and 255) / 255f; val g = ((c shr 8) and 255) / 255f; val b = (c and 255) / 255f
        val mx = max(r, max(g, b)); val mn = min(r, min(g, b)); val d = mx - mn
        var h = when {
            d == 0f -> 0f
            mx == r -> 60f * (((g - b) / d) % 6f)
            mx == g -> 60f * ((b - r) / d + 2f)
            else -> 60f * ((r - g) / d + 4f)
        }
        if (h < 0f) h += 360f
        val s0 = if (mx == 0f) 0f else d / mx
        var s = if (s0 < 0.08f) s0 else s0.coerceIn(sMin, sMax)
        val v = mx.coerceIn(vMin, vMax)
        h = (h + hueShift) % 360f
        if (h < 0f) h += 360f
        s = s.coerceIn(0f, 1f)
        val cc = v * s
        val x = cc * (1f - kotlin.math.abs((h / 60f) % 2f - 1f))
        val m = v - cc
        val sector = (h / 60f).toInt()
        val rr: Float; val gg: Float; val bb: Float
        when (sector) {
            0 -> { rr = cc; gg = x; bb = 0f }
            1 -> { rr = x; gg = cc; bb = 0f }
            2 -> { rr = 0f; gg = cc; bb = x }
            3 -> { rr = 0f; gg = x; bb = cc }
            4 -> { rr = x; gg = 0f; bb = cc }
            else -> { rr = cc; gg = 0f; bb = x }
        }
        fun ch(f: Float): Int = ((f + m) * 255f + 0.5f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch(rr) shl 16) or (ch(gg) shl 8) or ch(bb)
    }
    fun luma(c: Int): Float = (0.2126f * ((c shr 16) and 0xFF) + 0.7152f * ((c shr 8) and 0xFF) + 0.0722f * (c and 0xFF)) / 255f
}
