package com.khaas.player.lyrics

import android.content.Context
import android.net.Uri
import com.khaas.player.data.*
import com.khaas.player.settings.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

data class TrackInfo(val mediaId: Long, val uri: Uri, val title: String, val artist: String, val album: String, val durMs: Long)

sealed interface LyricsResult {
    data class Found(val lyrics: Lyrics) : LyricsResult
    data class Error(val msg: String) : LyricsResult
    object NotFound : LyricsResult
}

interface LyricsProvider { val name: String; suspend fun fetch(q: TrackInfo): Lyrics? }

private fun JSONObject.str(k: String): String? = if (isNull(k)) null else optString(k).ifEmpty { null }

/** LRCLIB: free, no key, synced + plain lyrics. Tries several queries and always prefers a synced result of the right length. */
class LrcLib(private val http: OkHttpClient) : LyricsProvider {
    override val name = "LRCLIB"
    override suspend fun fetch(q: TrackInfo): Lyrics? {
        val t = Clean.title(q.title); val a = Clean.artist(q.artist); val d = q.durMs / 1000
        var plainFallback: Lyrics? = null
        var exact = "https://lrclib.net/api/get?track_name=${enc(t)}&artist_name=${enc(a)}"
        if (!Clean.unknown(q.album)) exact += "&album_name=${enc(q.album)}"
        if (d > 0) exact += "&duration=$d"
        http.fetchStringOrNull(exact)?.let { s ->
            parse(JSONObject(s))?.let { if (it.synced) return it else plainFallback = it }   // plain-only: keep looking for a synced version
        }
        val queries = buildList {
            if (a.isNotBlank()) add("track_name=${enc(t)}&artist_name=${enc(a)}")
            add("q=${enc("$a $t".trim())}")
            if (d > 0) add("track_name=${enc(t)}")
        }
        var bestSynced: JSONObject? = null; var bestDiff = Double.MAX_VALUE
        var bestPlain: JSONObject? = null; var plainDiff = Double.MAX_VALUE
        for (qs in queries) {
            val s = http.fetchStringOrNull("https://lrclib.net/api/search?$qs") ?: continue
            val arr = runCatching { JSONArray(s) }.getOrNull() ?: continue
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val dur = o.optDouble("duration", 0.0)
                val diff = if (d > 0 && dur > 0) abs(dur - d) else 0.0
                if (d > 0 && diff > 6.0) continue                       // a different recording / edit: its timing would be off
                if (o.str("syncedLyrics") != null) { if (diff < bestDiff) { bestDiff = diff; bestSynced = o } }
                else if (o.str("plainLyrics") != null && diff < plainDiff) { plainDiff = diff; bestPlain = o }
            }
            if (bestSynced != null) break
        }
        return bestSynced?.let { parse(it) } ?: plainFallback ?: bestPlain?.let { parse(it) }
    }
    private fun parse(o: JSONObject): Lyrics? {
        val synced = o.str("syncedLyrics"); val plain = o.str("plainLyrics")
        val lines = synced?.let { parseLrc(it) }.orEmpty()
        return when {
            lines.isNotEmpty() -> Lyrics(lines, true, name)
            plain != null -> Lyrics(plainLines(plain), false, name)
            else -> null
        }
    }
}

private val creditLine = Regex("""^\s*(作词|作曲|编曲|制作人|词|曲|Lyrics?|Music|Words|Composer|Lyricist|Arranger|Producer|Written by|Composed by)\s*[:：]""", RegexOption.IGNORE_CASE)

private fun searchKeys(q: TrackInfo, max: Int = 3): List<String> =
    QueryKeys.build(Clean.title(q.title), Clean.allArtists(q.artist)).take(max)

/** NetEase: strong for Chinese / Japanese / Korean songs. Uses the word-timed (YRC) lyric when it has one, and the translation when available. */
class NetEase(private val http: OkHttpClient) : LyricsProvider {
    override val name = "NetEase"
    private val h = mapOf("Referer" to "https://music.163.com/",
        "User-Agent" to "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36")
    override suspend fun fetch(q: TrackInfo): Lyrics? {
        for (key in searchKeys(q, 2)) fetchFor(q, key)?.let { return it }
        return null
    }
    private fun fetchFor(q: TrackInfo, key: String): Lyrics? {
        val s = http.fetchStringOrNull("https://music.163.com/api/search/get/web?csrf_token=&s=${enc(key)}&type=1&offset=0&limit=5", h) ?: return null
        val songs = JSONObject(s).optJSONObject("result")?.optJSONArray("songs") ?: return null
        var best: JSONObject? = null; var diff = Long.MAX_VALUE
        for (i in 0 until songs.length()) {
            val o = songs.getJSONObject(i)
            val dd = if (q.durMs > 0 && o.optLong("duration") > 0) abs(o.optLong("duration") - q.durMs) else 0L
            if (dd < diff) { diff = dd; best = o }
        }
        val id = best?.optLong("id") ?: return null
        if (diff > 6000) return null
        val body = http.fetchStringOrNull("https://music.163.com/api/song/lyric?id=$id&lv=1&kv=1&tv=-1&yv=1", h) ?: return null
        val j = JSONObject(body)
        val lrc = parseLrc(j.optJSONObject("lrc")?.optString("lyric").orEmpty()).filterNot { it.timeMs < 5000 && creditLine.containsMatchIn(it.text) }
        val yrc = j.optJSONObject("yrc")?.optString("lyric").orEmpty().takeIf { it.isNotBlank() }
            ?.let { runCatching { parseYrc(it) }.getOrDefault(emptyList()) }.orEmpty()
            .filterNot { it.timeMs < 5000 && creditLine.containsMatchIn(it.text) }
        // word-timed lyrics only when they cover (nearly) the whole song, otherwise a half-karaoke result would look broken
        val lines = if (yrc.isNotEmpty() && yrc.size * 10 >= lrc.size * 8) yrc else lrc
        if (lines.isEmpty()) return null
        val tl = j.optJSONObject("tlyric")?.optString("lyric").orEmpty()
        val tr = if (tl.isNotBlank()) parseLrc(tl).filter { it.text.isNotBlank() } else emptyList()
        if (tr.isEmpty()) return Lyrics(lines, true, name)
        return Lyrics(lines.map { ln ->
            val m = tr.minByOrNull { abs(it.timeMs - ln.timeMs) }
            ln.copy(tr = m?.takeIf { abs(it.timeMs - ln.timeMs) <= 800 }?.text)
        }, true, name)
    }
}

/**
 * Kugou: carries word-timed (KRC) lyrics for many Hindi, Punjabi and Bollywood songs, which is where enhanced LRC is hardest to find.
 * Search by name, then pick the lyric whose song length matches.
 */
class Kugou(private val http: OkHttpClient) : LyricsProvider {
    override val name = "Kugou"
    override suspend fun fetch(q: TrackInfo): Lyrics? {
        for (key in searchKeys(q, 3)) fetchFor(q, key)?.let { return it }
        return null
    }
    private fun fetchFor(q: TrackInfo, key: String): Lyrics? {
        val s = http.fetchStringOrNull("https://mobilecdn.kugou.com/api/v3/search/song?format=json&keyword=${enc(key)}&page=1&pagesize=6&showtype=1") ?: return null
        val info = JSONObject(s).optJSONObject("data")?.optJSONArray("info") ?: return null
        val wantSec = q.durMs / 1000
        val picks = (0 until info.length()).map { info.getJSONObject(it) }
            .filter { o -> o.optString("hash").isNotBlank() && (wantSec <= 0 || o.optLong("duration") <= 0 || abs(o.optLong("duration") - wantSec) <= 6) }
            .sortedBy { o -> if (wantSec > 0 && o.optLong("duration") > 0) abs(o.optLong("duration") - wantSec) else 0L }
            .take(3)
        for (o in picks) {
            val cand = http.fetchStringOrNull("https://lyrics.kugou.com/search?ver=1&man=yes&client=pc&keyword=${enc(key)}&duration=${o.optLong("duration") * 1000}&hash=${o.optString("hash")}") ?: continue
            val first = JSONObject(cand).optJSONArray("candidates")?.optJSONObject(0) ?: continue
            val id = first.optString("id"); val access = first.optString("accesskey")
            if (id.isBlank() || access.isBlank()) continue
            // KRC = word-timed. If that cannot be decoded, the plain LRC download of the same lyric is still line-synced.
            download(id, access, "krc")?.let { raw -> decodeKrc(raw)?.let { parseKrc(it) } }?.takeIf { it.isNotEmpty() }?.let { return Lyrics(it, true, name) }
            download(id, access, "lrc")?.let { raw -> parseLrc(decodeLyricBytes(raw)) }?.takeIf { it.isNotEmpty() }?.let { return Lyrics(it, true, name) }
        }
        return null
    }
    private fun download(id: String, access: String, fmt: String): ByteArray? {
        val s = http.fetchStringOrNull("https://lyrics.kugou.com/download?ver=1&client=pc&id=$id&accesskey=$access&fmt=$fmt&charset=utf8") ?: return null
        val c = JSONObject(s).optString("content").takeIf { it.isNotBlank() } ?: return null
        return runCatching { java.util.Base64.getMimeDecoder().decode(c) }.getOrNull()
    }
}

/**
 * QQ Music: very large catalogue (Hindi, Punjabi, Haryanvi and other Indian songs included), line-synced LRC.
 * The search does not give the song length, so the first few matches are fetched and the one that fits the song best wins.
 */
class QQMusic(private val http: OkHttpClient) : LyricsProvider {
    override val name = "QQ Music"
    private val h = mapOf("Referer" to "https://y.qq.com/",
        "User-Agent" to "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36")
    override suspend fun fetch(q: TrackInfo): Lyrics? {
        for (key in searchKeys(q, 2)) fetchFor(q, key)?.let { return it }
        return null
    }
    private fun fetchFor(q: TrackInfo, key: String): Lyrics? {
        val s = http.fetchStringOrNull("https://c.y.qq.com/splcloud/fcgi-bin/smartbox_new.fcg?is_xml=0&format=json&key=${enc(key)}", h) ?: return null
        val list = JSONObject(s).optJSONObject("data")?.optJSONObject("song")?.optJSONArray("itemlist") ?: return null
        var firstFound: Lyrics? = null
        for (i in 0 until minOf(3, list.length())) {
            val mid = list.getJSONObject(i).optString("mid").takeIf { it.isNotBlank() } ?: continue
            val body = http.fetchStringOrNull("https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?songmid=$mid&g_tk=5381&format=json&nobase64=1", h) ?: continue
            var raw = JSONObject(body).optString("lyric")
            if (raw.isBlank()) continue
            if (!raw.contains('[')) raw = runCatching { String(java.util.Base64.getMimeDecoder().decode(raw), Charsets.UTF_8) }.getOrDefault(raw)
            val lines = parseLrc(raw).filterNot { it.timeMs < 5000 && creditLine.containsMatchIn(it.text) }
            if (lines.size < 3) continue
            val ly = Lyrics(lines, true, name)
            if (!LyricsFit.misfit(ly, q.durMs)) return ly
            if (firstFound == null) firstFound = ly
        }
        return firstFound
    }
}

/** JioSaavn: Hindi / Punjabi / Haryanvi / Rajasthani and other Indian songs, plain text only (so it is only used when nothing synced exists). */
class Saavn(private val http: OkHttpClient) : LyricsProvider {
    override val name = "JioSaavn"
    override suspend fun fetch(q: TrackInfo): Lyrics? {
        val t = Clean.title(q.title)
        for (key in searchKeys(q, 2)) fetchFor(q, t, key)?.let { return it }
        return null
    }
    private fun fetchFor(q: TrackInfo, t: String, key: String): Lyrics? {
        val s = http.fetchStringOrNull("https://www.jiosaavn.com/api.php?__call=search.getResults&_format=json&_marker=0&api_version=4&ctx=web6dot0&n=6&p=1&q=${enc(key)}") ?: return null
        val results = JSONObject(s).optJSONArray("results") ?: return null
        val want = q.durMs / 1000
        for (i in 0 until results.length()) {
            val o = results.getJSONObject(i)
            val more = o.optJSONObject("more_info") ?: continue
            if (more.optString("has_lyrics") != "true") continue
            val dur = more.optString("duration").toLongOrNull() ?: 0L
            val sameLength = want > 0 && dur > 0 && abs(dur - want) <= 6
            val sameName = norm(unescape(o.optString("title"))).let { n -> n.isNotEmpty() && norm(t).let { m -> m.isNotEmpty() && (n.contains(m) || m.contains(n)) } }
            if (!sameLength && !(sameName && (want <= 0 || dur <= 0))) continue
            val body = http.fetchStringOrNull("https://www.jiosaavn.com/api.php?__call=lyrics.getLyrics&ctx=web6dot0&api_version=4&_format=json&_marker=0&lyrics_id=${o.optString("id")}") ?: continue
            val txt = JSONObject(body).str("lyrics") ?: continue
            val clean = unescape(txt.replace(Regex("(?i)<br\\s*/?>"), "\n").let(::stripAngleTags)).trim()
            if (clean.isNotBlank()) return Lyrics(plainLines(clean), false, name)
        }
        return null
    }
    private fun norm(x: String) = x.filter { it.isLetterOrDigit() }.lowercase()
    private fun unescape(x: String) = x.replace("&amp;", "&").replace("&quot;", "\"").replace("&#039;", "'").replace("&lt;", "<").replace("&gt;", ">")
}

/** lyrics.ovh: plain text only, any language, very reliable fallback. */
class Ovh(private val http: OkHttpClient) : LyricsProvider {
    override val name = "lyrics.ovh"
    override suspend fun fetch(q: TrackInfo): Lyrics? {
        val a = Clean.artist(q.artist); val t = Clean.title(q.title)
        if (a.isBlank()) return null
        val s = http.fetchStringOrNull("https://api.lyrics.ovh/v1/${enc(a)}/${enc(t)}") ?: return null
        val txt = JSONObject(s).str("lyrics") ?: return null
        return Lyrics(plainLines(txt), false, name)
    }
}

/** What an online search found: every result (best first) and whether the network itself failed. */
class OnlineFetch(val results: List<Lyrics>, val networkFailed: Boolean)

/** Google-translate based lines shown below the lyrics. See [TranslatePlan] for which language goes where. */
class LyricsTranslator(private val http: OkHttpClient) {
    /**
     * One entry per line (null = nothing below that line). Returns null when no translation is needed
     * (English or Hindi lyrics under AUTO). Throws [IOException] when the service cannot be reached, so nothing is cached.
     */
    suspend fun translate(lines: List<String>, choice: String): List<String?>? = withContext(Dispatchers.IO) {
        val sample = lines.filter { it.isNotBlank() }.take(14).joinToString("\n") { it.trim() }.take(600)
        if (sample.isBlank()) return@withContext null
        val script = Scripts.dominant(lines.joinToString(" "))
        val detect = call(sample, "en") ?: throw IOException("Translation service not reachable")
        val target = TranslatePlan.target(detect.detected, choice, script) ?: return@withContext null
        val out = arrayOfNulls<String>(lines.size)
        if (!target.translate) {
            lines.forEachIndexed { i, l -> if (l.isNotBlank()) out[i] = Hinglish.romanize(l.trim()) }
            return@withContext GTranslate.cleanUp(lines, out.toList())
        }
        var okCalls = 0; var calls = 0
        for (batch in GTranslate.batches(lines)) {
            val texts = batch.map { lines[it].trim() }
            calls++
            val resp = call(texts.joinToString("\n"), target.lang)
            val aligned = resp?.let { GTranslate.align(texts, it) }
            if (aligned != null) { okCalls++; batch.forEachIndexed { k, li -> out[li] = aligned[k] } }
            else for (li in batch) {          // pieces did not line up: ask line by line so nothing lands under the wrong line
                calls++
                call(lines[li].trim(), target.lang)?.let { r ->
                    okCalls++
                    out[li] = r.pieces.joinToString(" ") { it.translated.trim() }.takeIf { it.isNotBlank() }
                }
            }
        }
        if (calls > 0 && okCalls == 0) throw IOException("Translation service not reachable")
        val res = if (target.romanize) out.map { it?.let(Hinglish::romanize) } else out.toList()
        GTranslate.cleanUp(lines, res)
    }

    private fun call(q: String, tl: String): TranslateResponse? =
        http.postFormOrNull("https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$tl&dt=t", mapOf("q" to q))
            ?.let(GTranslate::parse)
}

class LyricsRepository(private val ctx: Context, http: OkHttpClient) {
    private val providers: Map<String, LyricsProvider> = linkedMapOf(
        "MUSIXMATCH" to Musixmatch(http), "LYRICSPLUS" to LyricsPlus(http), "BETTERLYRICS" to BetterLyrics(http), "BINIMUM" to Binimum(http), "LRCRED" to LrcRed(http), "KUGOU" to Kugou(http), "NETEASE" to NetEase(http),
        "QQ" to QQMusic(http), "LRCLIB" to LrcLib(http), "MEGALOBIZ" to Megalobiz(http), "SAAVN" to Saavn(http), "OVH" to Ovh(http)
    )
    /** Source names, best first, for the song being worked on (set from the language plan; ties between equal results follow it). */
    @Volatile private var priorityNames: List<String> = SourcePlan.orderedNames(Region.OTHER, "AUTO")

    private fun planFor(p: Prefs, t: TrackInfo): List<String> {
        val region = SourcePlan.region(Clean.title(t.title), t.artist, t.album)
        return SourcePlan.order(region, p.elrcSources).also { priorityNames = it.map { k -> SourcePlan.displayName.getValue(k) } }
    }
    private val providerNames = providers.values.map { it.name }.toSet()
    private val dir = File(ctx.filesDir, "lyrics").apply { mkdirs() }
    private val editDir = File(ctx.filesDir, "lyrics_edited").apply { mkdirs() }
    private fun editedFile(id: Long) = File(editDir, "$id.json")
    private fun cacheFile(id: Long, key: String) = File(dir, "$id.$key.json")

    /** Saves user-edited lyrics. Timed word edits are retained as ELRC; other edits become the LRC variant. */
    /** Edited lyrics are kept in the app's own folder; the player then embeds them inside the music file (no .lrc / .elrc file is written). */
    fun saveEdited(id: Long, text: String): Lyrics {
        val normalized = text.replace("\r\n", "\n").trim()
        val lyrics = lyricsFromText(normalized, "Edited")
        if (lyrics.lines.isEmpty() || normalized.isEmpty()) editedFile(id).delete()
        else {
            writeCache(editedFile(id), lyrics)
        }
        return lyrics
    }

    fun deleteEdited(id: Long) { editedFile(id).delete() }

    // Sidecar files live in shared storage, so their size is not trusted.
    private fun readText(f: File): String {
        require(f.length() <= MAX_SIDECAR_BYTES) { "lyrics file is too large" }
        return decodeLyricBytes(f.readBytes())
    }

    /** Loads local variants independently so the player can switch between Embedded, .lrc and .elrc. */
    suspend fun loadLocal(p: Prefs, track: TrackInfo): LyricsPack = withContext(Dispatchers.IO) {
        val variants = LinkedHashMap<LyricsKind, Lyrics>()
        var editedKind: LyricsKind? = null
        planFor(p, track)

        val editFile = editedFile(track.mediaId)
        val edited = if (editFile.isFile) runCatching { readCache(editFile) }.getOrNull()?.takeIf { it.lines.isNotEmpty() } else null
        if (edited != null) {
            editedKind = if (edited.wordSynced) LyricsKind.ELRC else LyricsKind.LRC
            variants[editedKind] = edited.copy(source = "Edited")
        }

        // .lrc / .elrc next to the song are read whenever "All files access" is granted, in whatever encoding they were saved.
        val canReadFiles = Sidecar.canRead()
        if (LyricsKind.ELRC !in variants && canReadFiles) {
            val localElrc = Sidecar.elrcFile(ctx, track.mediaId)?.takeIf { it.isFile }
                ?.let { file -> runCatching { lyricsFromText(readText(file), "File (.elrc)") }.getOrNull() }
                ?.takeIf { it.wordSynced }
            if (localElrc != null) variants[LyricsKind.ELRC] = localElrc
        }

        if (p.lyricsSource != "ONLINE_ONLY") {
            val embedded = runCatching { TagReader.lyrics(ctx, track.uri) }.getOrNull()
            if (embedded != null && embedded.lines.isNotEmpty()) {
                if (embedded.wordSynced && LyricsKind.ELRC !in variants) {
                    variants[LyricsKind.ELRC] = embedded.copy(source = "Embedded (word-synced)")
                }
                variants[LyricsKind.EMBEDDED] = embedded.copy(source = "Embedded")
            }
        }

        if (canReadFiles) {
            val sidecar = Sidecar.lrcFile(ctx, track.mediaId)?.takeIf { it.isFile }
                ?.let { file -> runCatching { lyricsFromText(readText(file), "File (.lrc)") }.getOrNull() }
                ?.takeIf { it.lines.isNotEmpty() }
            if (sidecar != null) {
                val kind = if (sidecar.wordSynced) LyricsKind.ELRC else LyricsKind.LRC
                if (kind !in variants) variants[kind] = sidecar
            }
        }

        // everything found online earlier (one file per source), merged so synced lyrics always beat plain text
        mergeOnline(LyricsPack(variants, editedKind), cachedOnline(track.mediaId, track.durMs), track.durMs, p.lyricsSource == "ONLINE_FIRST")
    }

    private fun cachedOnline(id: Long, durMs: Long): List<Lyrics> {
        val found = ArrayList<Lyrics>()
        for (key in providers.keys) {
            val f = cacheFile(id, key)
            if (f.isFile) runCatching { readCache(f) }.getOrNull()?.takeIf { it.lines.isNotEmpty() }?.let { found += it }
        }
        val legacy = File(dir, "$id.json")      // one-file cache from older versions
        if (legacy.isFile) runCatching { readCache(legacy) }.getOrNull()?.takeIf { it.lines.isNotEmpty() }?.let { found += it }
        return sortResults(found, durMs)
    }

    /** Best first: word sync that fits the song, line sync that fits, then misfits, plain text last; ties keep the provider order. */
    private fun sortResults(list: List<Lyrics>, durMs: Long = 0L): List<Lyrics> {
        val order = priorityNames
        return list.sortedWith(
            compareByDescending<Lyrics> { LyricsFit.score(it, durMs) }
                .thenBy { order.indexOf(it.source.baseSource()).let { i -> if (i < 0) 99 else i } }
        )
    }

    /**
     * Puts online results into the pack. The best synced result takes the .lrc / .elrc slot (never replacing edited lyrics);
     * plain text only fills the .lrc slot when no synced lyrics exist anywhere. Everything else stays pickable as an extra.
     * With [onlineFirst] an online synced result also takes the slot from a synced file / embedded lyric of the same kind
     * (that one then moves to the extras, so nothing is lost).
     */
    fun mergeOnline(pack: LyricsPack, results: List<Lyrics>, durMs: Long = 0L, onlineFirst: Boolean = false): LyricsPack {
        if (results.isEmpty()) return pack
        val fresh = results.map { it.source }.toSet()
        val variants = LinkedHashMap<LyricsKind, Lyrics>()
        // estimated copies are rebuilt later from whatever is best, so a stale one never blocks a real result
        for ((k, v) in pack.variants) {
            if (v.isGuess()) continue
            if (k == pack.edited || v.source !in providerNames || v.source !in fresh) variants[k] = v
        }
        val extras = ArrayList<Lyrics>(pack.extras.filter { it.source !in fresh && !it.isGuess() })
        for (r in sortResults(results, durMs)) {
            val kind = if (r.wordSynced) LyricsKind.ELRC else LyricsKind.LRC
            val cur = variants[kind]
            val fits = !LyricsFit.misfit(r, durMs)
            val take = when {
                kind == pack.edited -> false
                cur == null -> r.synced || (kind == LyricsKind.LRC && variants.values.none { it.synced })
                !cur.synced && r.synced -> true
                onlineFirst && r.synced && fits && cur.synced && !cur.isOnline() && r.rank() >= cur.rank() -> true
                else -> false
            }
            if (take) {
                cur?.let { old -> if (extras.none { x -> x.source == old.source }) extras += old }
                variants[kind] = r
            } else if (extras.none { it.source == r.source }) extras += r
        }
        return LyricsPack(variants, pack.edited, pack.err, sortResults(extras, durMs))
    }

    /**
     * If nothing in the pack has real word timing, adds an ESTIMATED enhanced-LRC copy built from the best line-synced lyrics,
     * so word-by-word reels and karaoke still work. Idempotent: an older estimate is always replaced, never stacked.
     */
    fun withGuess(pack: LyricsPack, durMs: Long, env: AudioEnvelope? = null): LyricsPack {
        val clean = LinkedHashMap<LyricsKind, Lyrics>()
        for ((k, v) in pack.variants) if (!v.isGuess()) clean[k] = v
        val extras = pack.extras.filter { !it.isGuess() }
        val hasReal = (clean.values + extras).any { it.wordSynced }
        if (hasReal || LyricsKind.ELRC in clean) return LyricsPack(clean, pack.edited, pack.err, extras)
        val base = (clean.values.filter { it.synced && !it.isOnline() } + clean.values.filter { it.synced } + extras.filter { it.synced })
            .firstOrNull { !LyricsFit.misfit(it, durMs) }
            ?: (clean.values + extras).firstOrNull { it.synced }
        var g = base?.let { WordGuess.guess(it, durMs) } ?: return LyricsPack(clean, pack.edited, pack.err, extras)
        // with the song's loudness envelope the even guess is snapped to real gaps between words (falls back to the guess on any problem)
        if (env != null) g = runCatching { LyricAlign.refine(g, env) }.getOrDefault(g)
        clean[LyricsKind.ELRC] = g
        return LyricsPack(clean, pack.edited, pack.err, extras)
    }

    /**
     * Stores the best REAL word-synced result next to the music as `Song.elrc` (never an estimated one, never one for another edit of the
     * song, never over a file that is already there). Returns the file name for the "saved" note, or null when nothing was written.
     */
    suspend fun saveElrcNextToMusic(p: Prefs, track: TrackInfo, results: List<Lyrics>): String? = withContext(Dispatchers.IO) {
        if (!p.elrcSaveNextToMusic || !Sidecar.canRead()) return@withContext null
        val best = results.firstOrNull { it.wordSynced && !it.isGuess() && !LyricsFit.misfit(it, track.durMs) } ?: return@withContext null
        val doc = elrcDocument(best, Clean.title(track.title), Clean.artist(track.artist), track.album.takeUnless { Clean.unknown(it) }.orEmpty(), track.durMs, "Khaas · ${best.source}")
        Sidecar.writeElrc(ctx, track.mediaId, doc, overwrite = false)?.name
    }

    /** The user's own edit of word-timed lyrics: the .elrc file next to the music is replaced by it. */
    suspend fun saveEditedElrcFile(p: Prefs, track: TrackInfo, text: String): String? = withContext(Dispatchers.IO) {
        if (!p.elrcSaveNextToMusic) return@withContext null
        val ly = lyricsFromText(text, "Edited")
        if (!ly.wordSynced) return@withContext null
        val doc = elrcDocument(ly, Clean.title(track.title), Clean.artist(track.artist), track.album.takeUnless { Clean.unknown(it) }.orEmpty(), track.durMs, "Khaas · edited")
        Sidecar.writeElrc(ctx, track.mediaId, doc, overwrite = true)?.name
    }

    /** Asks every source at the same time and returns whatever they found, synced first. Each result is cached on its own. */
    suspend fun fetchOnline(p: Prefs, track: TrackInfo): OnlineFetch = withContext(Dispatchers.IO) {
        val keys = if (p.lyricsProvider in providers) listOf(p.lyricsProvider) else planFor(p, track).filter { it in providers }
        val ioFailed = AtomicBoolean(false)
        val got = coroutineScope {
            keys.map { key ->
                async {
                    val provider = providers.getValue(key)
                    try {
                        withTimeoutOrNull(25_000L) { provider.fetch(track) }
                            ?.takeIf { it.lines.isNotEmpty() && it.lines.any { l -> l.text.isNotBlank() } }
                            ?.also { r -> runCatching { writeCache(cacheFile(track.mediaId, key), r) } }
                    } catch (e: IOException) {
                        ioFailed.set(true); null
                    } catch (_: Exception) {
                        null        // a malformed answer from one service never blocks the others
                    }
                }
            }.awaitAll().filterNotNull()
        }
        OnlineFetch(sortResults(got, track.durMs), ioFailed.get() && got.isEmpty())
    }

    // ---- translations shown below the lyrics (cached so a song is translated once) ----
    private val trDir = File(ctx.filesDir, "lyrics_tr").apply { mkdirs() }
    private fun trFile(key: String) = File(trDir, "$key.json")

    /** Cached translation: a list per line, an empty list = "checked, nothing to translate", null = not cached yet. */
    fun readTranslation(key: String): List<String?>? = runCatching {
        val f = trFile(key); if (!f.isFile) return null
        val a = JSONObject(f.readText()).getJSONArray("t")
        (0 until a.length()).map { if (a.isNull(it)) null else a.getString(it) }
    }.getOrNull()

    fun writeTranslation(key: String, tr: List<String?>) = runCatching {
        val a = JSONArray(); tr.forEach { a.put(it ?: JSONObject.NULL) }
        trFile(key).writeText(JSONObject().put("t", a).toString())
    }

    fun clearTranslations() { trDir.listFiles()?.forEach { it.delete() } }

    private fun writeCache(file: File, lyrics: Lyrics) {
        file.parentFile?.mkdirs()
        val array = JSONArray()
        lyrics.lines.forEach { line ->
            val row = JSONObject().put("t", line.timeMs).put("x", line.text).put("r", line.tr ?: JSONObject.NULL)
            line.words?.let { words -> row.put("w", JSONArray().also { values ->
                words.forEach { word ->
                    values.put(JSONArray().put(word.startMs).put(word.text).also { value -> word.endMs?.let(value::put) })
                }
            }) }
            line.endMs?.let { row.put("e", it) }
            array.put(row)
        }
        file.writeText(JSONObject().put("s", lyrics.synced).put("n", lyrics.source).put("l", array).toString())
    }

    private fun readCache(file: File): Lyrics {
        val root = JSONObject(file.readText())
        val rows = root.getJSONArray("l")
        val lines = (0 until rows.length()).map { index ->
            val row = rows.getJSONObject(index)
            LyricLine(
                row.getLong("t"), row.getString("x"),
                if (row.isNull("r")) null else row.getString("r"),
                row.optJSONArray("w")?.let { words ->
                    (0 until words.length()).map { wi ->
                        words.getJSONArray(wi).let { word ->
                            LyricWord(word.getLong(0), word.getString(1),
                                if (word.length() > 2 && !word.isNull(2)) word.getLong(2) else null)
                        }
                    }
                },
                if (row.has("e")) row.getLong("e") else null
            )
        }
        return Lyrics(lines, root.getBoolean("s"), root.getString("n").removeSuffix(" (saved)"))
    }
}
