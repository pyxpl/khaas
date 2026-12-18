package com.khaas.player.lyrics

import android.util.Xml
import com.khaas.player.data.Clean
import com.khaas.player.data.enc
import com.khaas.player.data.fetchStringOrNull
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader

/*
 * Word-timed sources that answer in TTML (Apple-style syllable lyrics): BetterLyrics, Binimum and lrc.red.
 * Same rules as the other providers: the hit must be the same song, and anything doubtful returns null so the other sources go on.
 */

private val ttmlUa = "Khaas/1.0 (+https://github.com/khaas)"

// ───────────────────────────── TTML parsing ─────────────────────────────

/** TTML clock value → ms. Accepts "12.345", "1:02.345", "00:01:02.345", "1500ms", "12.3s". Null when unreadable. */
internal fun parseTtmlTime(raw: String?): Long? {
    val s = raw?.trim().orEmpty()
    if (s.isEmpty()) return null
    runCatching {
        if (s.endsWith("ms")) return s.dropLast(2).toDouble().toLong()
        if (s.endsWith("s")) return (s.dropLast(1).toDouble() * 1000).toLong()
        val parts = s.split(":")
        var sec = 0.0
        for (p in parts) sec = sec * 60 + p.toDouble()
        return (sec * 1000).toLong()
    }
    return null
}

private class TtmlNode(val skip: Boolean, val begin: Long?, val end: Long?)

private fun String.localName(): String = substringAfter(':')

private fun XmlPullParser.attr(name: String): String? {
    for (i in 0 until attributeCount) if (getAttributeName(i).localName() == name) return getAttributeValue(i)
    return null
}

/**
 * Parses a TTML lyric file into lines. Timed spans become words (syllables of one word are joined again), background-vocal,
 * translation and romanisation spans are left out, and a line without timed spans keeps only its line time.
 */
fun parseTtml(xml: String): List<LyricLine> {
    val out = ArrayList<LyricLine>()
    val p = Xml.newPullParser()
    p.setInput(StringReader(xml.removePrefix("\uFEFF")))
    val stack = ArrayList<TtmlNode>()
    var inP = false
    var pBegin = 0L; var pEnd: Long? = null
    val pieces = ArrayList<Triple<Long, String, Long>>()
    val plain = StringBuilder()
    val skipRoles = setOf("x-bg", "x-translation", "x-roman", "x-transliteration")

    var ev = p.eventType
    while (ev != XmlPullParser.END_DOCUMENT) {
        when (ev) {
            XmlPullParser.START_TAG -> {
                val n = p.name.localName()
                if (n == "p") {
                    inP = true; pieces.clear(); plain.setLength(0)
                    pBegin = parseTtmlTime(p.attr("begin")) ?: 0L
                    pEnd = parseTtmlTime(p.attr("end"))
                    stack.clear()
                } else if (inP && n == "span") {
                    val role = p.attr("role").orEmpty()
                    val parentSkip = stack.lastOrNull()?.skip == true
                    stack += TtmlNode(parentSkip || role in skipRoles, parseTtmlTime(p.attr("begin")), parseTtmlTime(p.attr("end")))
                } else if (inP && n == "br") plain.append(' ')
            }
            XmlPullParser.TEXT -> if (inP && stack.lastOrNull()?.skip != true) {
                val t = p.text.orEmpty().replace("\n", " ").replace(Regex("\\s{2,}"), " ")
                val timed = stack.lastOrNull { it.begin != null }
                if (timed != null && t.isNotEmpty()) {
                    val b = timed.begin!!
                    pieces += Triple(b, t, (timed.end ?: (b + 1)).coerceAtLeast(b + 1))
                } else if (t.isNotBlank()) plain.append(t)
                else if (t.isNotEmpty() && pieces.isNotEmpty()) pieces += Triple(pieces.last().third, " ", pieces.last().third)
            }
            XmlPullParser.END_TAG -> {
                val n = p.name.localName()
                if (n == "span" && stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
                else if (n == "p" && inP) {
                    inP = false
                    val words = mergeSyllables(pieces.toList()).let { w -> if (w.isNotEmpty()) w.dropLastWhile { it.text.isBlank() } else w }
                    if (words.isNotEmpty()) {
                        val text = words.joinToString("") { it.text }.trim()
                        if (text.isNotEmpty()) out += LyricLine(words.first().startMs, text, words = words, endMs = words.last().endMs ?: pEnd)
                    } else {
                        val text = plain.toString().trim()
                        if (text.isNotEmpty()) out += LyricLine(pBegin, text, endMs = pEnd)
                    }
                }
            }
        }
        ev = p.next()
    }
    return out.sortedBy { it.timeMs }
}

/** Looks for a TTML document in a response that is either the document itself or JSON that holds it (possibly nested). */
internal fun extractTtml(body: String, depth: Int = 0): String? {
    val b = body.removePrefix("\uFEFF").trimStart()
    if (b.take(400).contains("<tt")) return b
    if (depth > 3 || (!b.startsWith("{") && !b.startsWith("["))) return null
    return runCatching {
        if (b.startsWith("[")) {
            val a = JSONArray(b)
            (0 until a.length()).firstNotNullOfOrNull { extractTtml(a.opt(it)?.toString().orEmpty(), depth + 1) }
        } else {
            val o = JSONObject(b)
            listOf("ttml", "lyrics", "data", "result", "response").firstNotNullOfOrNull { k ->
                val v = o.opt(k) ?: return@firstNotNullOfOrNull null
                extractTtml(if (v is String) v else v.toString(), depth + 1)
            }
        }
    }.getOrNull()
}

/** TTML text → Lyrics when it holds enough lines and fits the song length; null otherwise. */
private fun ttmlToLyrics(ttml: String, name: String, durMs: Long): Lyrics? {
    val lines = runCatching { parseTtml(ttml) }.getOrNull() ?: return null
    if (lines.size < 3) return null
    val ly = Lyrics(lines, true, name)
    return if (LyricsFit.misfit(ly, durMs)) null else ly
}

// ───────────────────────────── BetterLyrics ─────────────────────────────

/** BetterLyrics: an open service that serves Apple Music syllable lyrics (and Kugou's) as TTML. Strong for English and Western pop. */
class BetterLyrics(private val http: OkHttpClient) : LyricsProvider {
    override val name = "BetterLyrics"
    private val base = "https://lyrics-api.boidu.dev/"
    override suspend fun fetch(q: TrackInfo): Lyrics? {
        val t = Clean.title(q.title); val a = Clean.artist(q.artist); val sec = q.durMs / 1000
        if (t.isBlank() || Clean.unknown(a)) return null
        val qs = "s=${enc(t)}&a=${enc(a)}" + (if (Clean.unknown(q.album)) "" else "&al=${enc(q.album)}") + (if (sec > 0) "&d=$sec" else "")
        for (path in listOf("getLyrics", "kugou/getLyrics")) {
            val body = runCatching { http.fetchStringOrNull("$base$path?$qs", mapOf("User-Agent" to ttmlUa)) }.getOrNull() ?: continue
            val ttml = extractTtml(body) ?: continue
            ttmlToLyrics(ttml, name, q.durMs)?.let { return it }
        }
        return null
    }
}

// ───────────────────────────── Binimum ─────────────────────────────

/** Binimum: a lookup service that points to TTML files; it says which of them have word timing, and those are tried first. */
class Binimum(private val http: OkHttpClient) : LyricsProvider {
    override val name = "Binimum"
    private val base = "https://lyrics-api.binimum.org/"
    override suspend fun fetch(q: TrackInfo): Lyrics? {
        val t = Clean.title(q.title); val a = Clean.artist(q.artist); val sec = q.durMs / 1000
        if (t.isBlank() || Clean.unknown(a)) return null
        val qs = "track=${enc(t)}&artist=${enc(a)}" + (if (Clean.unknown(q.album)) "" else "&album=${enc(q.album)}") + (if (sec > 0) "&duration=$sec" else "")
        val body = runCatching { http.fetchStringOrNull("$base?$qs", mapOf("Accept" to "application/json")) }.getOrNull() ?: return null
        val arr = runCatching { JSONObject(body).optJSONArray("results") }.getOrNull() ?: return null
        class Hit(val url: String, val word: Boolean, val delta: Double)
        val hits = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val url = o.optString("lyricsUrl")
            if (!url.startsWith("https://")) return@mapNotNull null
            val d = if (sec > 0 && o.has("duration") && !o.isNull("duration")) Math.abs(o.optDouble("duration") - sec) else Double.MAX_VALUE
            if (d != Double.MAX_VALUE && d > 8.0) return@mapNotNull null
            Hit(url, o.optString("timing_type") == "word", d)
        }.distinctBy { it.url }.sortedWith(compareByDescending<Hit> { it.word }.thenBy { it.delta }).take(2)
        for (h in hits) {
            val ttml = runCatching { http.fetchStringOrNull(h.url, mapOf("Accept" to "application/ttml+xml, application/xml, text/xml")) }.getOrNull()
                ?.let { extractTtml(it) } ?: continue
            ttmlToLyrics(ttml, name, q.durMs)?.let { return it }
        }
        return null
    }
}

// ───────────────────────────── lrc.red ─────────────────────────────

/** lrc.red: searches by title + artist and serves a TTML file per recording (ISRC). Hits are matched on title, artist and length. */
class LrcRed(private val http: OkHttpClient) : LyricsProvider {
    override val name = "LRC.red"
    private val base = "https://lrc.red/"
    private val isrc = Regex("^[A-Z0-9]{12}$")
    override suspend fun fetch(q: TrackInfo): Lyrics? {
        val t = Clean.title(q.title); val artists = Clean.allArtists(q.artist); val sec = q.durMs / 1000
        if (t.isBlank() || artists.isEmpty()) return null
        val h = mapOf("User-Agent" to ttmlUa, "Accept" to "application/json")
        val body = runCatching { http.fetchStringOrNull("${base}search.json?q=${enc("$t ${artists.first()}")}", h) }.getOrNull() ?: return null
        val arr = runCatching { JSONObject(body).optJSONArray("hits") }.getOrNull() ?: return null
        class Hit(val isrc: String, val score: Double, val model: Boolean)
        val hits = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("isrc")
            if (!isrc.matches(id)) return@mapNotNull null
            val cd = if (o.has("duration") && !o.isNull("duration")) o.optDouble("duration").toLong() else 0L
            val ct = o.optString("title"); val ca = o.optString("artist")
            if (!LyricsMatch.accept(t, artists, sec, ct, ca, cd)) return@mapNotNull null
            Hit(id, LyricsMatch.score(t, artists, sec, ct, ca, cd), o.optBoolean("byModel", false))
        }.distinctBy { it.isrc }.sortedWith(compareBy<Hit> { it.model }.thenByDescending { it.score }).take(3)
        for (hit in hits) {
            val ttml = runCatching {
                http.fetchStringOrNull("${base}s/${hit.isrc}.ttml", mapOf("User-Agent" to ttmlUa, "Accept" to "application/ttml+xml, application/xml, text/xml"))
            }.getOrNull()?.let { extractTtml(it) } ?: continue
            ttmlToLyrics(ttml, name, q.durMs)?.let { return it }
        }
        return null
    }
}
