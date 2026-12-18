package com.khaas.player.lyrics

import com.khaas.player.data.Clean
import com.khaas.player.data.enc
import com.khaas.player.data.fetchStringOrNull
import okhttp3.OkHttpClient
import org.json.JSONObject

/*
 * More lyric sources, all keyless web endpoints. Every one of them:
 *  - checks that the hit really is the same song (title + artist + length, see LyricsMatch) before its lyrics are used,
 *  - returns null (never throws a parse error up) when the answer looks wrong, so the other sources are never blocked.
 * Which one is asked first and which one wins a tie is decided by SourcePlan.
 */

private val mobileUa = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"

private fun keys(q: TrackInfo, max: Int): List<String> = QueryKeys.build(Clean.title(q.title), Clean.allArtists(q.artist)).take(max)

/**
 * Musixmatch (desktop app API): real word timing ("richsync") for a huge catalogue, including Bollywood, Punjabi and English hits,
 * with line-synced subtitles as the fallback of the same call. A guest token is fetched once and reused.
 */
class Musixmatch(private val http: OkHttpClient) : LyricsProvider {
    override val name = "Musixmatch"
    @Volatile private var token: String? = null
    private val base = "https://apic-desktop.musixmatch.com/ws/1.1/"
    private val app = "app_id=web-desktop-app-v1.0&format=json"
    private val h = mapOf("Cookie" to "AWSELB=0; AWSELBCORS=0", "User-Agent" to mobileUa)

    private fun newToken(): String? {
        val s = http.fetchStringOrNull("${base}token.get?$app&guid=${java.util.UUID.randomUUID()}&t=${System.currentTimeMillis()}", h) ?: return null
        val msg = runCatching { JSONObject(s).getJSONObject("message") }.getOrNull() ?: return null
        if (msg.optJSONObject("header")?.optInt("status_code") != 200) return null
        return msg.optJSONObject("body")?.optString("user_token")?.takeIf { it.isNotBlank() && it != "UpgradeOnlyUpgradeOnlyUpgradeOnlyUpgradeOnly" }
            ?.also { token = it }
    }

    override suspend fun fetch(q: TrackInfo): Lyrics? {
        val t = Clean.title(q.title); val artists = Clean.allArtists(q.artist); val a = artists.firstOrNull().orEmpty()
        val sec = q.durMs / 1000
        var tok = token ?: newToken() ?: return null
        for (attempt in 0..1) {
            val url = "${base}macro.subtitles.get?$app&namespace=lyrics_richsynched&subtitle_format=mxm&optional_calls=track.richsync" +
                "&q_track=${enc(t)}&q_artist=${enc(a)}&q_album=${enc(if (Clean.unknown(q.album)) "" else q.album)}" +
                "&q_duration=$sec&f_subtitle_length=$sec&f_subtitle_length_max_deviation=6&usertoken=${enc(tok)}"
            val body = http.fetchStringOrNull(url, h) ?: return null
            val r = parseMxmMacro(body) ?: return null
            if (r.statusCode == 401 || r.statusCode == 402) {            // token expired or throttled: one fresh token, one retry
                token = null; if (attempt == 1) return null
                tok = newToken() ?: return null; continue
            }
            if (r.statusCode != 200) return null
            // the hit must be this song (title + artist + length)
            if (r.trackName != null && !LyricsMatch.accept(t, artists, sec, r.trackName, r.artist.orEmpty(), r.lengthSec ?: 0L)) return null
            val lines = when {
                r.rich.isNotEmpty() && (r.line.isEmpty() || r.rich.size * 10 >= r.line.size * 7) -> r.rich      // word timing, when it covers the song
                r.line.isNotEmpty() -> r.line
                else -> return null
            }
            return Lyrics(lines, true, name)
        }
        return null
    }
}

/**
 * LyricsPlus: an open community service that merges Apple-style syllable lyrics with Musixmatch and others and answers in one
 * word-timed JSON. Strong for English / Hollywood and many Indian hits. Times are validated against the song length.
 */
class LyricsPlus(private val http: OkHttpClient) : LyricsProvider {
    override val name = "LyricsPlus"
    private val hosts = listOf("https://lyricsplus.prjktla.workers.dev", "https://lyricsplus.binimum.org")
    override suspend fun fetch(q: TrackInfo): Lyrics? {
        val t = Clean.title(q.title); val a = Clean.artist(q.artist); val sec = q.durMs / 1000
        val qs = "title=${enc(t)}&artist=${enc(a)}" +
            (if (Clean.unknown(q.album)) "" else "&album=${enc(q.album)}") + (if (sec > 0) "&duration=$sec" else "") +
            "&source=apple,lyricsplus,musixmatch,spotify,musixmatch-word"
        for (host in hosts) {
            val body = runCatching { http.fetchStringOrNull("$host/v2/lyrics/get?$qs") }.getOrNull() ?: continue
            val lines = parseLyricsPlus(body)
            if (lines.size < 3) continue
            val ly = Lyrics(lines, true, name)
            if (LyricsFit.misfit(ly, q.durMs)) continue
            return ly
        }
        return null
    }
}

/**
 * Megalobiz: a large library of user-made LRC files and some enhanced (word-timed) ones. The search page names every file with
 * its length, so the right one can be chosen by title + length before it is downloaded.
 */
class Megalobiz(private val http: OkHttpClient) : LyricsProvider {
    override val name = "Megalobiz"
    private val site = "https://www.megalobiz.com"
    private val h = mapOf("Referer" to "$site/", "User-Agent" to mobileUa)
    override suspend fun fetch(q: TrackInfo): Lyrics? {
        val t = Clean.title(q.title); val artists = Clean.allArtists(q.artist); val sec = q.durMs / 1000
        for (key in keys(q, 2)) {
            val html = http.fetchStringOrNull("$site/search/all?qry=${enc(key)}&searchButton.x=0&searchButton.y=0", h) ?: continue
            val hits = parseMegalobizSearch(html)
                .filter { LyricsMatch.accept(t, artists, sec, megalobizTitle(it.label), megalobizArtist(it.label), it.durSec ?: 0L) }
                .sortedByDescending { LyricsMatch.score(t, artists, sec, megalobizTitle(it.label), megalobizArtist(it.label), it.durSec ?: 0L) }
                .take(2)
            for (hit in hits) {
                val page = http.fetchStringOrNull(site + hit.path, h) ?: continue
                val text = parseMegalobizPage(page) ?: continue
                val ly = lyricsFromText(text, name)
                if (!ly.synced || ly.lines.size < 3 || LyricsFit.misfit(ly, q.durMs)) continue
                return ly
            }
        }
        return null
    }
}
