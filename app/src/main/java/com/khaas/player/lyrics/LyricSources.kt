package com.khaas.player.lyrics

import com.khaas.player.data.LangDetect
import com.khaas.player.data.SongLang
import com.khaas.player.data.TextFold
import kotlin.math.abs

/**
 * Pure Kotlin (no Android types, unit-tested on the JVM): everything the ELRC source layer decides without touching the network.
 *  - [LyricsMatch]: is this search hit really THIS song? (title, artist and length together)
 *  - [SourcePlan]: which source is asked / preferred first, by language (Rajasthani, Punjabi, Haryanvi, Bollywood, English ...)
 *  - parsers for Musixmatch (richsync = word timing), LyricsPlus (word timing) and Megalobiz (user-made LRC / ELRC files)
 *  - [elrcDocument]: the text that is stored as `Song.elrc` next to the music
 */

// ───────────────────────────── matching ─────────────────────────────

object LyricsMatch {
    /** Words that say "which version" and not "which song": they must not make two titles look different. */
    private val noise = setOf("feat", "ft", "remix", "remastered", "remaster", "version", "edit", "live", "official", "video", "audio",
        "lyric", "lyrics", "from", "film", "movie", "soundtrack", "ost", "original", "motion", "picture", "bonus", "track", "the")

    private fun cleanTitle(s: String): String = s
        .replace(Regex("""[(\[][^)\]]*[)\]]"""), " ")
        .replace(Regex("""(?<!\s)\s+-\s+.*$"""), " ")

    private fun toks(s: String): List<String> = TextFold.tokens(cleanTitle(s), keepSingle = true).filter { it !in noise }

    /** 0..1. Same words in any order = 1; one title inside the other = 0.85; otherwise the share of shared words. */
    fun titleSim(want: String, cand: String): Double {
        val a = toks(want); val b = toks(cand)
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val sa = a.toSet(); val sb = b.toSet()
        val inter = sa.intersect(sb).size.toDouble()
        val union = sa.union(sb).size.toDouble()
        val jac = inter / union
        val joinedA = a.joinToString(""); val joinedB = b.joinToString("")
        val contained = (joinedA.contains(joinedB) || joinedB.contains(joinedA)) && minOf(joinedA.length, joinedB.length) >= 3
        return if (jac >= 0.999) 1.0 else maxOf(jac, if (contained) 0.85 else 0.0)
    }

    /** 1 when any wanted artist shares a name word with the candidate's artist text, 0 when none does, 0.5 when either side is unknown. */
    fun artistSim(want: List<String>, cand: String): Double {
        if (want.isEmpty() || cand.isBlank()) return 0.5
        val c = TextFold.tokens(cand, keepSingle = false).toSet()
        if (c.isEmpty()) return 0.5
        for (w in want) {
            val t = TextFold.tokens(w, keepSingle = false)
            if (t.isNotEmpty() && t.any { it in c }) return 1.0
        }
        return 0.0
    }

    /** 1 within 2 s, falling to 0 at 8 s. -1 when a length is unknown. */
    fun durationSim(wantSec: Long, candSec: Long): Double {
        if (wantSec <= 0 || candSec <= 0) return -1.0
        val d = abs(wantSec - candSec).toDouble()
        return when { d <= 2.0 -> 1.0; d >= 8.0 -> 0.0; else -> 1.0 - (d - 2.0) / 6.0 }
    }

    /** Overall 0..1 (title 50 %, length 30 %, artist 20 %). Unknown parts are left out instead of counting as a miss. */
    fun score(wantTitle: String, wantArtists: List<String>, wantSec: Long, candTitle: String, candArtist: String, candSec: Long): Double {
        val t = titleSim(wantTitle, candTitle)
        val a = artistSim(wantArtists, candArtist)
        val d = durationSim(wantSec, candSec)
        var sum = 0.5 * t; var w = 0.5
        if (wantArtists.isNotEmpty() && candArtist.isNotBlank()) { sum += 0.2 * a; w += 0.2 }
        if (d >= 0) { sum += 0.3 * d; w += 0.3 }
        return sum / w
    }

    /** A hit is accepted only when the title really matches, the length (when both are known) is within 6 s, and the overall score is high. */
    fun accept(wantTitle: String, wantArtists: List<String>, wantSec: Long, candTitle: String, candArtist: String, candSec: Long): Boolean {
        if (titleSim(wantTitle, candTitle) < 0.6) return false
        if (wantSec > 0 && candSec > 0 && abs(wantSec - candSec) > 6) return false
        return score(wantTitle, wantArtists, wantSec, candTitle, candArtist, candSec) >= 0.62
    }
}

// ───────────────────────────── priority by language ─────────────────────────────

enum class Region { INDIAN, ENGLISH, EAST_ASIAN, OTHER }

object SourcePlan {
    /** Source keys, in the order they are asked and preferred when two results are equally good. */
    val ALL = listOf("MUSIXMATCH", "LYRICSPLUS", "BETTERLYRICS", "BINIMUM", "LRCRED", "KUGOU", "NETEASE", "QQ", "LRCLIB", "MEGALOBIZ", "SAAVN", "OVH")

    val displayName: Map<String, String> = linkedMapOf(
        "MUSIXMATCH" to "Musixmatch", "LYRICSPLUS" to "LyricsPlus", "BETTERLYRICS" to "BetterLyrics", "BINIMUM" to "Binimum", "LRCRED" to "LRC.red", "KUGOU" to "Kugou", "NETEASE" to "NetEase", "QQ" to "QQ Music",
        "LRCLIB" to "LRCLIB", "MEGALOBIZ" to "Megalobiz", "SAAVN" to "JioSaavn", "OVH" to "lyrics.ovh"
    )

    /** What the settings used to store as the default; it is treated as "Auto" so the language plan below applies. */
    private const val LEGACY_DEFAULT = "NETEASE,KUGOU,MUSIXMATCH,LRCLIB"

    private val order: Map<Region, List<String>> = mapOf(
        // Hindi / Punjabi / Haryanvi / Rajasthani / Bollywood: Musixmatch richsync and Kugou KRC carry the most word timing
        Region.INDIAN to listOf("MUSIXMATCH", "KUGOU", "LYRICSPLUS", "BINIMUM", "BETTERLYRICS", "LRCRED", "QQ", "NETEASE", "LRCLIB", "MEGALOBIZ", "SAAVN", "OVH"),
        // English / Hollywood: Apple-style word sync (LyricsPlus) and Musixmatch first
        Region.ENGLISH to listOf("LYRICSPLUS", "BETTERLYRICS", "BINIMUM", "MUSIXMATCH", "LRCRED", "NETEASE", "KUGOU", "QQ", "LRCLIB", "MEGALOBIZ", "OVH", "SAAVN"),
        Region.EAST_ASIAN to listOf("NETEASE", "QQ", "KUGOU", "MUSIXMATCH", "LYRICSPLUS", "BETTERLYRICS", "BINIMUM", "LRCRED", "LRCLIB", "MEGALOBIZ", "OVH", "SAAVN"),
        Region.OTHER to listOf("MUSIXMATCH", "LYRICSPLUS", "BETTERLYRICS", "BINIMUM", "LRCRED", "NETEASE", "KUGOU", "QQ", "LRCLIB", "MEGALOBIZ", "OVH", "SAAVN")
    )

    /** Names that are not in [com.khaas.player.data.LangDetect]'s word lists but clearly mean a North-Indian regional song. */
    private val indianHints = setOf(
        "haryanvi", "haryanavi", "rajasthani", "marwadi", "marwari", "mewati", "bhojpuri", "punjabi", "pahari", "garhwali", "kumaoni",
        "sapna", "choudhary", "chaudhary", "renuka", "panwar", "masoom", "sharma", "diler", "kharkiya", "ajay", "hooda", "pranjal", "dahiya",
        "mame", "khan", "seema", "mishra", "gazi", "ila", "arun", "swaroop", "kalbeliya", "anil", "kadela", "sumit", "goswami", "vijay", "varma",
        "gulzaar", "chhaniwala", "amit", "saini", "raju", "punjabi", "sidhu", "moosewala", "diljit", "dosanjh", "karan", "aujla", "ap", "dhillon", "babbu", "maan"
    )

    fun region(title: String, artist: String, album: String = "", extra: String = ""): Region {
        val all = "$title $artist $album $extra"
        var cjk = 0
        for (c in all) { val x = c.code; if (x in 0x3040..0x30FF || x in 0x4E00..0x9FFF || x in 0xAC00..0xD7AF) cjk++ }
        if (cjk >= 2) return Region.EAST_ASIAN
        return when (LangDetect.detect(all)) {
            SongLang.HINDI, SongLang.PUNJABI, SongLang.SOUTH_INDIAN -> Region.INDIAN
            SongLang.KOREAN, SongLang.JAPANESE -> Region.EAST_ASIAN
            SongLang.ENGLISH -> Region.ENGLISH
            else -> {
                val t = TextFold.tokens(all, keepSingle = false)
                // hint words only count when the song is not recognisably English
                if (t.any { it in indianHints && it.length >= 4 }) Region.INDIAN else Region.OTHER
            }
        }
    }

    /**
     * The final order. [custom] is the user's saved list (`AUTO`, empty or the old default = use the language plan);
     * a custom list goes first and every source it left out follows in language order, so nothing is ever lost.
     */
    fun order(region: Region, custom: String): List<String> {
        val base = order.getValue(region)
        val c = custom.trim().uppercase()
        if (c.isEmpty() || c == "AUTO" || c == LEGACY_DEFAULT) return base
        val chosen = c.split(",").map { it.trim() }.filter { it in ALL }.distinct()
        if (chosen.isEmpty()) return base
        return chosen + base.filter { it !in chosen }
    }

    fun orderedNames(region: Region, custom: String): List<String> = order(region, custom).map { displayName.getValue(it) }

    fun sanitize(custom: String): String {
        val c = custom.trim().uppercase()
        if (c.isEmpty() || c == "AUTO") return "AUTO"
        return c.split(",").map { it.trim() }.filter { it in ALL }.distinct().joinToString(",").ifEmpty { "AUTO" }
    }
}

// ───────────────────────────── Musixmatch ─────────────────────────────

class MxmResult(
    val statusCode: Int, val trackName: String?, val artist: String?, val lengthSec: Long?,
    val rich: List<LyricLine>, val line: List<LyricLine>
)

private fun Any?.asMap(): Map<*, *>? = this as? Map<*, *>
private fun Any?.asList(): List<*>? = this as? List<*>
private fun Any?.asDouble(): Double? = when (this) { is Double -> this; is Number -> toDouble(); is String -> toDoubleOrNull(); else -> null }

/** Musixmatch richsync body: a JSON array of `{ts, te, x, l:[{c, o}]}`; offsets `o` are seconds from the line start. */
fun parseMxmRichsync(body: String): List<LyricLine> {
    val arr = MiniJson.parse(body).asList() ?: return emptyList()
    val rows = ArrayList<RichLine>()
    for (r in arr) {
        val m = r.asMap() ?: continue
        val ts = m["ts"].asDouble() ?: continue
        val te = m["te"].asDouble() ?: continue
        val pieces = (m["l"].asList() ?: continue).mapNotNull { p ->
            val pm = p.asMap() ?: return@mapNotNull null
            val o = pm["o"].asDouble() ?: return@mapNotNull null
            (pm["c"] as? String)?.let { o to it }
        }
        if (pieces.isEmpty()) continue
        rows += RichLine(ts, te, (m["x"] as? String).orEmpty(), pieces)
    }
    return richLinesToLyrics(rows)
}

/** Musixmatch line-synced subtitle body: `[{text, time:{total}}]` with `total` in seconds. */
fun parseMxmSubtitle(body: String): List<LyricLine> {
    val arr = MiniJson.parse(body).asList() ?: return emptyList()
    val out = ArrayList<LyricLine>()
    for (r in arr) {
        val m = r.asMap() ?: continue
        val t = m["time"].asMap()?.get("total").asDouble() ?: continue
        out += LyricLine((t * 1000.0).toLong().coerceAtLeast(0L), (m["text"] as? String).orEmpty().trim())
    }
    return out.sortedBy { it.timeMs }
}

/** The answer of Musixmatch `macro.subtitles.get` (richsync + subtitles + the matched track in one call). Null when it is not valid JSON. */
fun parseMxmMacro(json: String): MxmResult? {
    val root = MiniJson.parse(json).asMap() ?: return null
    val msg = root["message"].asMap() ?: return null
    val status = msg["header"].asMap()?.get("status_code").asDouble()?.toInt() ?: 0
    val calls = msg["body"].asMap()?.get("macro_calls").asMap() ?: return MxmResult(status, null, null, null, emptyList(), emptyList())
    fun body(name: String): Map<*, *>? = calls[name].asMap()?.get("message").asMap()?.get("body").asMap()
    val track = body("matcher.track.get")?.get("track").asMap()
    val richText = body("track.richsync.get")?.get("richsync").asMap()?.get("richsync_body") as? String
    val subText = body("track.subtitles.get")?.get("subtitle_list").asList()?.firstOrNull().asMap()?.get("subtitle").asMap()?.get("subtitle_body") as? String
    return MxmResult(
        status, track?.get("track_name") as? String, track?.get("artist_name") as? String, track?.get("track_length").asDouble()?.toLong(),
        richText?.let { runCatching { parseMxmRichsync(it) }.getOrDefault(emptyList()) }.orEmpty(),
        subText?.let { runCatching { parseMxmSubtitle(it) }.getOrDefault(emptyList()) }.orEmpty()
    )
}

// ───────────────────────────── LyricsPlus ─────────────────────────────

/**
 * LyricsPlus answer: `{ "type": "Word" | "Line", "lyrics": [ { "time", "duration", "text", "syllabus": [ { "time", "duration", "text", "isBackground" } ] } ] }`,
 * all times in milliseconds. Background vocals overlap the lead voice, so they are left out of the word list when the line has lead words.
 */
fun parseLyricsPlus(json: String): List<LyricLine> {
    val root = MiniJson.parse(json).asMap() ?: return emptyList()
    val rows = root["lyrics"].asList() ?: return emptyList()
    val out = ArrayList<LyricLine>()
    for (r in rows) {
        val m = r.asMap() ?: continue
        val time = m["time"].asDouble()?.toLong() ?: continue
        val dur = m["duration"].asDouble()?.toLong() ?: 0L
        val text = (m["text"] as? String).orEmpty().trim()
        val syl = m["syllabus"].asList().orEmpty().mapNotNull { it.asMap() }
        val lead = syl.filter { it["isBackground"] != true }.ifEmpty { syl }
        val pieces = lead.mapNotNull { s ->
            val st = s["time"].asDouble()?.toLong() ?: return@mapNotNull null
            val tx = s["text"] as? String ?: return@mapNotNull null
            Triple(st, tx, st + (s["duration"].asDouble()?.toLong() ?: 0L).coerceAtLeast(1L))
        }
        val words = mergeSyllables(pieces)
        if (words.isEmpty()) {
            if (text.isNotEmpty()) out += LyricLine(time, text)
            continue
        }
        out += LyricLine(words.first().startMs, words.joinToString("") { it.text }.trim(), words = words, endMs = words.last().endMs ?: (time + dur))
    }
    return out.sortedBy { it.timeMs }
}

private val cjkLike = Regex("[\\u3040-\\u30ff\\u3400-\\u4dbf\\u4e00-\\u9fff\\uac00-\\ud7af]")

/** Joins syllable pieces of one Latin word ("Hel" + "lo") back together; CJK keeps one piece per character. */
fun mergeSyllables(pieces: List<Triple<Long, String, Long>>): List<LyricWord> {
    val words = ArrayList<LyricWord>()
    for ((start, text, end) in pieces) {
        if (text.isEmpty()) continue
        if (text.isBlank() && words.isNotEmpty()) { words[words.lastIndex] = words.last().copy(text = words.last().text + text); continue }
        val prev = words.lastOrNull()
        val join = prev != null && prev.text.isNotEmpty() && !prev.text.last().isWhitespace() && !text.first().isWhitespace() &&
            prev.text.last().isLetterOrDigit() && text.first().isLetterOrDigit() &&
            !cjkLike.containsMatchIn(prev.text) && !cjkLike.containsMatchIn(text)
        if (join) words[words.lastIndex] = prev!!.copy(text = prev.text + text, endMs = end)
        else words += LyricWord(start, text, end)
    }
    return words
}

// ───────────────────────────── Megalobiz ─────────────────────────────

class MegaHit(val path: String, val label: String, val durSec: Long?)

/** Same result as replacing the regex `<[^>]+>` with "", but linear time even on hostile pages full of unclosed `<`. */
internal fun stripAngleTags(s: String): String {
    var lt = s.indexOf('<')
    if (lt < 0) return s
    val out = StringBuilder(s.length)
    var copied = 0
    while (lt >= 0) {
        val gt = s.indexOf('>', lt + 1)
        if (gt < 0) break
        if (gt == lt + 1) { lt = s.indexOf('<', lt + 1); continue }     // "<>" is not a tag
        out.append(s, copied, lt)
        copied = gt + 1
        lt = s.indexOf('<', copied)
    }
    return out.append(s, copied, s.length).toString()
}

private fun stripTags(s: String): String = s.replace(Regex("(?is)<br\\s*/?>"), "\n").let(::stripAngleTags)
private fun unescapeHtml(x: String): String = x.replace("&amp;", "&").replace("&quot;", "\"").replace("&#039;", "'").replace("&#39;", "'")
    .replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ")

/** Search page -> hits (`/lrc/maker/...` links). The page names each file like `Artist - Title (03:21)`, which gives the length. */
fun parseMegalobizSearch(html: String): List<MegaHit> {
    val out = ArrayList<MegaHit>()
    val re = Regex("""<a[^>]*href="(/lrc/maker/[^"]+)"[^>]*>(.*?)</a>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    for (m in re.findAll(html)) {
        val label = unescapeHtml(stripTags(m.groupValues[2])).replace(Regex("\\s+"), " ").trim()
        if (label.isEmpty() || out.any { it.path == m.groupValues[1] }) continue
        val d = Regex("""\((\d+):(\d{2})\)""").findAll(label).lastOrNull()?.let { it.groupValues[1].toLong() * 60 + it.groupValues[2].toLong() }
        out += MegaHit(m.groupValues[1], label, d)
    }
    return out
}

/** A Megalobiz lyric page -> the LRC / ELRC text of the file. */
fun parseMegalobizPage(html: String): String? {
    val m = Regex("""<span[^>]*id="lrc_\d+_lyrics"[^>]*>(.*?)</span>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).find(html)
        ?: Regex("""<div[^>]*class="[^"]*lyrics_details[^"]*"[^>]*>(.*?)</div>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).find(html)
        ?: return null
    val text = unescapeHtml(stripTags(m.groupValues[1])).replace("\r", "").trim()
    return text.takeIf { it.isNotEmpty() && Regex("""\[\d+:\d+""").containsMatchIn(it) }
}

/** The part of a hit label that names the title: `Artist - Title (03:21)` -> `Title`. */
fun megalobizTitle(label: String): String =
    label.replace(Regex("""\(\d+:\d{2}\)\s*$"""), "").trim().let { s -> if (s.contains(" - ")) s.substringAfter(" - ") else s }.trim()

fun megalobizArtist(label: String): String =
    label.replace(Regex("""\(\d+:\d{2}\)\s*$"""), "").trim().let { s -> if (s.contains(" - ")) s.substringBefore(" - ") else "" }.trim()

// ───────────────────────────── the .elrc file ─────────────────────────────

/** `[mm:ss]` for the header of an .elrc file. */
private fun lengthStamp(ms: Long): String = "%02d:%02d".format(ms / 60000, (ms % 60000) / 1000)

/**
 * The text stored as `Song.elrc`: ID tags (title, artist, album, length, where it came from) then the enhanced LRC lines.
 * Readers that do not know the tags skip them; [parseLrc] ignores them too.
 */
fun elrcDocument(l: Lyrics, title: String, artist: String, album: String, durMs: Long, by: String): String = buildString {
    fun tag(k: String, v: String) { val s = v.replace("\n", " ").replace("]", ")").trim(); if (s.isNotEmpty()) append('[').append(k).append(':').append(s).append("]\n") }
    tag("ti", title); tag("ar", artist); tag("al", album)
    if (durMs > 0) tag("length", lengthStamp(durMs))
    tag("by", by)
    append(lyricsToElrc(l))
    append('\n')
}
