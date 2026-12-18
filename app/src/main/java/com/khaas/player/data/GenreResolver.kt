package com.khaas.player.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import org.json.JSONObject
import java.util.Locale
import okhttp3.OkHttpClient

/**
 * Multi-source genre resolver. Local metadata is preferred; online sources are only used when
 * the local value is missing or too generic. Language is returned separately so a useful
 * Hindi/English/etc. hint is not lost when an online service only reports the broad genre "Pop".
 */
object GenreResolver {
    data class Result(
        val genre: String,
        val source: String,
        val confidence: Int,
        val language: SongLang = SongLang.UNKNOWN
    )

    private val generic = setOf("music", "audio", "unknown", "other", "misc", "miscellaneous", "general")

    private val rules = linkedMapOf(
        "hip hop" to listOf("hip hop", "hip-hop", "hiphop", "rap", "trap", "drill", "grime"),
        "rock" to listOf("classic rock", "hard rock", "alternative rock", "indie rock", "rock", "metal", "punk", "grunge", "hardcore", "emo", "shoegaze"),
        "pop" to listOf("indie pop", "k-pop", "kpop", "j-pop", "jpop", "synthpop", "dance pop", "pop"),
        "electronic" to listOf("edm", "electronic", "electro", "house", "techno", "trance", "dubstep", "drum and bass", "dnb", "hardstyle", "synthwave", "phonk"),
        "r&b / soul" to listOf("r&b", "rnb", "rhythm and blues", "soul", "neo-soul", "neo soul", "motown", "funk"),
        "jazz" to listOf("jazz", "bebop", "bebob", "swing", "big band", "acid jazz"),
        "blues" to listOf("blues"),
        "classical" to listOf("classical", "orchestra", "orchestral", "symphony", "opera", "baroque", "chamber", "concerto", "sonata"),
        "country" to listOf("country", "bluegrass", "americana", "southern rock"),
        "folk" to listOf("folk", "singer-songwriter", "singer songwriter", "acoustic", "celtic", "world folk"),
        "latin" to listOf("latin", "salsa", "bachata", "reggaeton", "tango", "merengue", "cumbia", "flamenco", "samba", "bossa nova"),
        "reggae" to listOf("reggae", "ska", "dancehall", "dub"),
        "indian / bollywood" to listOf("bollywood", "filmi", "hindi film", "indian pop", "indian music", "hindustani", "haryanvi"),
        "punjabi / bhangra" to listOf("bhangra", "dhol", "garba", "dandiya"),
        "sufi / devotional" to listOf("sufi", "qawwali", "qawali", "ghazal", "devotional", "bhajan", "kirtan", "gospel", "spiritual", "nasheed", "hymn", "mantra"),
        "ambient / chill" to listOf("ambient", "chill", "lo-fi", "lofi", "downtempo", "lounge", "new age", "meditation", "sleep", "easy listening", "trip hop", "dream pop"),
        "afro" to listOf("afrobeats", "afrobeat", "afropop", "amapiano")
    )

    /** Common ID3v1 numeric genre IDs. Some files expose these instead of a readable genre string. */
    private val id3Genres = listOf(
        "blues", "classic rock", "country", "dance", "disco", "funk", "grunge", "hip hop", "jazz", "metal",
        "new age", "oldies", "other", "pop", "r&b", "rap", "reggae", "rock", "techno", "industrial",
        "alternative", "ska", "death metal", "other", "soundtrack", "euro techno", "ambient", "trip hop", "vocal",
        "jazz funk", "fusion", "trance", "classical", "instrumental", "acid", "house", "game", "sound clip",
        "gospel", "noise", "alternative rock", "bass", "soul", "punk", "space", "meditative", "instrumental pop",
        "instrumental rock", "ethnic", "gothic", "darkwave", "techno industrial", "electronic", "pop folk",
        "eurodance", "dream", "southern rock", "comedy", "cult", "gangsta", "top 40", "christian rap", "pop funk",
        "jungle", "native american", "cabaret", "new wave", "psychedelic", "rave", "showtunes", "trailer",
        "lo-fi", "tribal", "acid punk", "acid jazz", "polka", "retro", "musical", "rock and roll", "hard rock",
        "folk", "folk rock", "national folk", "swing", "fast fusion", "bebop", "latin", "revival", "celtic",
        "bluegrass", "avantgarde", "gothic rock", "progressive rock", "psychedelic rock", "symphonic rock", "slow rock",
        "big band", "chorus", "easy listening", "acoustic", "humour", "speech", "chanson", "opera", "chamber music",
        "sonata", "symphony", "booty bass", "primus", "porn groove", "satire", "slow jam", "club", "tango",
        "samba", "folklore", "ballad", "power ballad", "rhythmic soul", "freestyle", "duet", "punk rock",
        "drum solo", "a cappella", "euro house", "dancehall"
    )

    private fun containsPhrase(haystack: List<String>, phrase: String): Boolean {
        val needle = TextFold.tokens(phrase, keepSingle = true)
        if (needle.isEmpty() || needle.size > haystack.size) return false
        for (i in 0..haystack.size - needle.size) {
            var match = true
            for (j in needle.indices) if (haystack[i + j] != needle[j]) { match = false; break }
            if (match) return true
        }
        return false
    }

    private fun numericGenre(raw: String): String? {
        val match = Regex("(?:^|\\()\\s*(\\d{1,3})\\s*\\)?$").find(raw.trim()) ?: return null
        val index = match.groupValues[1].toIntOrNull() ?: return null
        return id3Genres.getOrNull(index)
    }

    private fun languageLabel(language: SongLang): String? = when (language) {
        SongLang.HINDI -> "Hindi"
        SongLang.PUNJABI -> "Punjabi"
        SongLang.SOUTH_INDIAN -> "South Indian"
        SongLang.ENGLISH -> "English"
        SongLang.SPANISH -> "Spanish"
        SongLang.KOREAN -> "Korean"
        SongLang.JAPANESE -> "Japanese"
        SongLang.OTHER, SongLang.UNKNOWN -> null
    }

    private fun withLanguagePrefix(genre: String, language: SongLang): String {
        val label = languageLabel(language) ?: return genre
        val sameFamily = language == SongLang.HINDI && genre == "indian / bollywood"
        val languageGenre = language == SongLang.PUNJABI && genre == "punjabi / bhangra"
        return when {
            genre.equals(label, ignoreCase = true) || sameFamily -> label
            languageGenre -> "$label / bhangra"
            genre.startsWith("$label /", ignoreCase = true) -> genre
            else -> "$label / $genre"
        }
    }

    fun normalize(raw: String?): String? {
        val original = raw?.trim().orEmpty()
        if (original.isBlank()) return null
        val expanded = numericGenre(original) ?: original
        val tokens = TextFold.tokens(expanded, keepSingle = true)
        if (tokens.isEmpty() || tokens.all { it in generic }) return null

        val genre = rules.entries.firstOrNull { (_, keys) -> keys.any { containsPhrase(tokens, it) } }?.key
            ?: if (tokens.size == 1 && tokens[0] in setOf("alternative", "indie")) "rock" else null
        val language = LangDetect.fromTag(expanded)
        val label = language?.let(::languageLabel)
        if (label != null) return withLanguagePrefix(genre ?: label, language)
        if (genre != null) return genre
        return expanded.trim().takeIf { it.isNotEmpty() }
            ?.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }
    }

    fun localEmbedded(ctx: Context, uri: Uri): String? = runCatching {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(ctx, uri)
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)?.takeIf { it.isNotBlank() }
        } finally {
            r.release()
        }
    }.getOrNull()

    private fun languageFor(track: Track, embedded: String?): SongLang {
        return LangDetect.fromTag(embedded.orEmpty())
            ?: LangDetect.fromTag(track.genre)
            ?: LangDetect.fromTag(track.folder)
            ?: LangDetect.fromTag(track.album)
            ?: LangDetect.detect("${track.title} ${track.artist} ${track.album} ${track.folder}")
    }

    suspend fun resolve(ctx: Context, http: OkHttpClient, track: Track, allowOnline: Boolean = true): Result {
        val embedded = localEmbedded(ctx, Uri.parse(track.uri))
        val language = languageFor(track, embedded)
        normalize(embedded)?.let { return Result(withLanguagePrefix(it, language), "embedded tag", 95, language) }
        normalize(track.genre)?.let { return Result(withLanguagePrefix(it, language), "MediaStore", 88, language) }
        if (!allowOnline) return fallback(track, language)

        val cleanTitle = Clean.title(track.title)
        val cleanArtist = Clean.artist(track.artist)

        deezer(http, cleanArtist, cleanTitle)?.let { return Result(withLanguagePrefix(it, language), "Deezer", 86, language) }
        itunes(http, cleanArtist, cleanTitle)?.let { return Result(withLanguagePrefix(it, language), "Apple/iTunes", 82, language) }
        musicBrainz(http, cleanArtist, cleanTitle)?.let { return Result(withLanguagePrefix(it, language), "MusicBrainz", 76, language) }
        return fallback(track, language)
    }

    private fun fallback(track: Track, knownLanguage: SongLang): Result {
        val text = TextFold.tokens("${track.title} ${track.artist} ${track.album} ${track.folder}", keepSingle = true)
        val keys = linkedMapOf(
            "punjabi / bhangra" to listOf("bhangra", "punjabi", "dhol", "jatt", "garba", "dandiya", "gidda", "gabru"),
            "sufi / devotional" to listOf("sufi", "qawwali", "qawali", "bhajan", "aarti", "allah", "krishna", "hanuman", "maula", "devotional"),
            "hip hop" to listOf("rap", "freestyle", "cypher", "drill", "trap", "gangsta", "hip hop", "hip-hop"),
            "rock" to listOf("rock", "rockstar", "guitar", "metal", "punk", "grunge"),
            "latin" to listOf("salsa", "tango", "bachata", "samba", "flamenco", "reggaeton"),
            "reggae" to listOf("reggae", "jamaica", "dancehall", "ska"),
            "jazz" to listOf("jazz", "blues", "swing", "bebop"),
            "classical" to listOf("symphony", "sonata", "concerto", "orchestra", "classical"),
            "electronic" to listOf("edm", "house", "techno", "trance", "dj", "remix", "rave", "electronic"),
            "romantic ballad" to listOf("love", "romance", "romantic", "ishq", "pyar", "pyaar", "mohabbat", "dilbar", "sanam"),
            "sad" to listOf("sad", "heartbreak", "bewafa", "judai", "dard", "tanha", "alvida", "lonely"),
            "pop" to listOf("pop", "kpop", "jpop")
        )
        keys.entries.firstOrNull { (_, words) -> words.any { containsPhrase(text, it) } }
            ?.let { return Result(withLanguagePrefix(it.key, knownLanguage), "title/metadata hint", 45, knownLanguage) }
        val languageGenre = languageLabel(knownLanguage)
        return if (languageGenre == null) Result("other", "fallback", 10, knownLanguage)
        else Result(languageGenre, "language hint", 30, knownLanguage)
    }

    private fun deezer(http: OkHttpClient, artist: String, title: String): String? = runCatching {
        val q = enc("artist:\"$artist\" track:\"$title\"")
        val root = JSONObject(http.fetchStringOrNull("https://api.deezer.com/search?q=$q&limit=1") ?: return null)
        val albumId = root.optJSONArray("data")?.optJSONObject(0)?.optJSONObject("album")?.optLong("id") ?: 0L
        if (albumId <= 0L) return null
        val album = JSONObject(http.fetchStringOrNull("https://api.deezer.com/album/$albumId") ?: return null)
        normalize(album.optJSONObject("genres")?.optJSONArray("data")?.optJSONObject(0)?.optString("name"))
    }.getOrNull()

    private fun itunes(http: OkHttpClient, artist: String, title: String): String? = runCatching {
        val q = enc("$artist $title")
        val root = JSONObject(http.fetchStringOrNull("https://itunes.apple.com/search?term=$q&entity=song&limit=1") ?: return null)
        normalize(root.optJSONArray("results")?.optJSONObject(0)?.optString("primaryGenreName"))
    }.getOrNull()

    private fun musicBrainz(http: OkHttpClient, artist: String, title: String): String? = runCatching {
        if (artist.isBlank() || title.isBlank()) return null
        val q = enc("artist:\"$artist\" AND recording:\"$title\"")
        val root = JSONObject(http.fetchStringOrNull("https://musicbrainz.org/ws/2/recording/?query=$q&fmt=json&limit=1") ?: return null)
        val id = root.optJSONArray("recordings")?.optJSONObject(0)?.optString("id")?.takeIf { it.isNotBlank() } ?: return null
        val detail = JSONObject(http.fetchStringOrNull("https://musicbrainz.org/ws/2/recording/$id?inc=tags&fmt=json") ?: return null)
        val tags = detail.optJSONArray("tags") ?: return null
        for (i in 0 until tags.length()) normalize(tags.optJSONObject(i)?.optString("name"))?.let { return it }
        null
    }.getOrNull()
}
