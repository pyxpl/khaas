package com.khaas.player.ui

import com.khaas.player.data.LangDetect
import com.khaas.player.data.SongLang
import com.khaas.player.data.TextFold

/**
 * Stable scene identifiers. Do not reorder these values: the prerendered KAF cache stores the ordinal.
 * A new scene requires an explicit cache-format migration and a complete prerender, not just another enum value.
 */
enum class StickKind { COUPLE, RAP, ROCK, DANCE, POP, BHANGRA, SUFI, CLASSICAL, JAZZ, COUNTRY, LATIN, REGGAE, CHILL, SAD, MISHAP }

private data class MoodWord(val phrase: String, val weight: Int)

private val moodWords: Map<StickKind, List<MoodWord>> = mapOf(
    StickKind.COUPLE to listOf(
        MoodWord("love", 5), MoodWord("lover", 5), MoodWord("romance", 5), MoodWord("romantic", 5),
        MoodWord("kiss", 4), MoodWord("heart", 3), MoodWord("darling", 4), MoodWord("valentine", 5),
        MoodWord("wedding", 4), MoodWord("shaadi", 4), MoodWord("ishq", 5), MoodWord("ishk", 5),
        MoodWord("pyar", 5), MoodWord("pyaar", 5), MoodWord("mohabbat", 5), MoodWord("muhabbat", 5),
        MoodWord("dil", 3), MoodWord("jaan", 3), MoodWord("sanam", 4), MoodWord("sajna", 4),
        MoodWord("sajni", 4), MoodWord("piya", 4), MoodWord("maahi", 4), MoodWord("mahi", 4),
        MoodWord("dilbar", 4), MoodWord("aashiqui", 5), MoodWord("prem", 4), MoodWord("preet", 4),
        MoodWord("deewana", 4), MoodWord("deewani", 4), MoodWord("humsafar", 4), MoodWord("sohni", 3),
        MoodWord("sohneya", 3), MoodWord("heer ranjha", 5), MoodWord("ranjha", 4), MoodWord("mehboob", 4),
        MoodWord("haseen", 3), MoodWord("husn", 3), MoodWord("baby", 3), MoodWord("meri jaan", 5),
        MoodWord("mere dil", 4), MoodWord("tum se", 4), MoodWord("saath ho", 5), MoodWord("agar tum", 2),
        MoodWord("tum hi ho", 5), MoodWord("ban jaunga", 5), MoodWord("ban jaungi", 5), MoodWord("tere bin", 3),
        MoodWord("tera", 2), MoodWord("tere", 2), MoodWord("teri", 2), MoodWord("tum", 2),
        MoodWord("tumhe", 2), MoodWord("tumhein", 2), MoodWord("mera", 2), MoodWord("meri", 2),
        MoodWord("mere", 2), MoodWord("yaad", 2), MoodWord("yaadein", 3),
        MoodWord("तेरा", 3), MoodWord("तेरी", 3), MoodWord("तुम", 2), MoodWord("प्यार", 5),
        MoodWord("इश्क", 5), MoodWord("मोहब्बत", 5), MoodWord("दिल", 3), MoodWord("जान", 3),
        MoodWord("सनम", 4), MoodWord("सजना", 4), MoodWord("पिया", 4)
    ),
    StickKind.SAD to listOf(
        MoodWord("sad", 4), MoodWord("tears", 4), MoodWord("cry", 4), MoodWord("crying", 4),
        MoodWord("alone", 4), MoodWord("lonely", 4), MoodWord("goodbye", 4), MoodWord("broken", 4),
        MoodWord("heartbreak", 5), MoodWord("breakup", 5), MoodWord("bewafa", 5), MoodWord("judai", 5),
        MoodWord("dard", 4), MoodWord("alvida", 4), MoodWord("tanha", 4), MoodWord("aansu", 4),
        MoodWord("aansoo", 4), MoodWord("toota", 4), MoodWord("gham", 4), MoodWord("bekhayali", 4),
        MoodWord("sorrow", 4), MoodWord("grief", 4), MoodWord("फिराक", 4), MoodWord("दर्द", 4),
        MoodWord("तन्हा", 4), MoodWord("आंसू", 4), MoodWord("बे-वफा", 4), MoodWord("अलविदा", 4)
    ),
    StickKind.DANCE to listOf(
        MoodWord("party", 4), MoodWord("club", 3), MoodWord("dance", 4), MoodWord("dancing", 4),
        MoodWord("nacho", 4), MoodWord("nachdi", 4), MoodWord("nachna", 4), MoodWord("naach", 4),
        MoodWord("dj", 3), MoodWord("remix", 3),
        MoodWord("rave", 4), MoodWord("baila", 4), MoodWord("bailando", 4), MoodWord("amapiano", 4),
        MoodWord("afrobeat", 4), MoodWord("नाच", 4), MoodWord("नाचो", 4)
    ),
    StickKind.RAP to listOf(
        MoodWord("rap", 4), MoodWord("freestyle", 4), MoodWord("cypher", 4), MoodWord("gangsta", 4),
        MoodWord("hustle", 3), MoodWord("ghetto", 3), MoodWord("drill", 4), MoodWord("bars", 3),
        MoodWord("trap", 3), MoodWord("flow", 2), MoodWord("hip hop", 4), MoodWord("hip-hop", 4)
    ),
    StickKind.ROCK to listOf(
        MoodWord("rock", 4), MoodWord("rockstar", 4), MoodWord("metal", 4), MoodWord("thunder", 3),
        MoodWord("fire", 2), MoodWord("guitar", 3), MoodWord("punk", 4), MoodWord("grunge", 4)
    ),
    StickKind.SUFI to listOf(
        MoodWord("sufi", 5), MoodWord("qawwali", 5), MoodWord("qawali", 5), MoodWord("allah", 4),
        MoodWord("krishna", 4), MoodWord("bhajan", 5), MoodWord("aarti", 5), MoodWord("hanuman", 4),
        MoodWord("shiv", 4), MoodWord("maula", 4), MoodWord("khwaja", 4), MoodWord("devotional", 5),
        MoodWord("worship", 4), MoodWord("mantra", 4), MoodWord("राम", 4), MoodWord("कृष्ण", 4),
        MoodWord("भजन", 5), MoodWord("आरती", 5), MoodWord("अल्लाह", 4), MoodWord("शिव", 4)
    ),
    StickKind.BHANGRA to listOf(
        MoodWord("bhangra", 5), MoodWord("punjabi", 5), MoodWord("dhol", 4), MoodWord("garba", 4),
        MoodWord("dandiya", 4), MoodWord("jatt", 4), MoodWord("gidda", 4), MoodWord("gabru", 4),
        MoodWord("balle", 3), MoodWord("kudi", 3), MoodWord("munda", 3), MoodWord("tenu", 2),
        MoodWord("menu", 2), MoodWord("giddha", 4), MoodWord("ਪੰਜਾਬੀ", 5), MoodWord("ਭੰਗੜਾ", 5)
    ),
    StickKind.LATIN to listOf(
        MoodWord("salsa", 4), MoodWord("tango", 4), MoodWord("bachata", 4), MoodWord("samba", 4),
        MoodWord("flamenco", 4), MoodWord("reggaeton", 4), MoodWord("cumbia", 4), MoodWord("baila", 3)
    ),
    StickKind.JAZZ to listOf(
        MoodWord("jazz", 4), MoodWord("blues", 4), MoodWord("swing", 4), MoodWord("bebop", 4),
        MoodWord("saxophone", 3), MoodWord("improv", 3)
    ),
    StickKind.COUNTRY to listOf(
        MoodWord("country", 4), MoodWord("cowboy", 4), MoodWord("western", 3), MoodWord("bluegrass", 4),
        MoodWord("americana", 4), MoodWord("honky tonk", 4)
    ),
    StickKind.REGGAE to listOf(
        MoodWord("reggae", 5), MoodWord("jamaica", 4), MoodWord("island", 2), MoodWord("dancehall", 4),
        MoodWord("ska", 3), MoodWord("roots reggae", 5)
    ),
    StickKind.CLASSICAL to listOf(
        MoodWord("classical", 4), MoodWord("symphony", 4), MoodWord("sonata", 4), MoodWord("concerto", 4),
        MoodWord("orchestra", 4), MoodWord("opera", 4), MoodWord("baroque", 4), MoodWord("piano", 2)
    ),
    StickKind.CHILL to listOf(
        MoodWord("chill", 4), MoodWord("lofi", 4), MoodWord("lo-fi", 4), MoodWord("ambient", 4),
        MoodWord("sleep", 3), MoodWord("meditation", 4), MoodWord("relax", 3), MoodWord("downtempo", 4)
    )
)

private fun tokenSequenceCount(haystack: List<String>, needle: List<String>): Int {
    if (needle.isEmpty() || needle.size > haystack.size) return 0
    var count = 0
    var i = 0
    while (i <= haystack.size - needle.size) {
        var matches = true
        for (j in needle.indices) if (haystack[i + j] != needle[j]) { matches = false; break }
        if (matches) {
            count++
            i += needle.size
        } else i++
    }
    return count
}

private fun moodScore(kind: StickKind, titleTokens: List<String>, lyricTokens: List<String>): Int {
    var score = 0
    for (word in moodWords[kind].orEmpty()) {
        val phrase = TextFold.tokens(word.phrase, keepSingle = true)
        if (phrase.isEmpty()) continue
        val titleHits = tokenSequenceCount(titleTokens, phrase).coerceAtMost(2)
        val lyricHits = tokenSequenceCount(lyricTokens, phrase).coerceAtMost(3)
        score += titleHits * word.weight + lyricHits * maxOf(1, word.weight / 3)
    }
    return score
}

private fun genreKind(genre: String): StickKind? {
    val tokens = TextFold.tokens(genre, keepSingle = true)
    fun has(vararg phrases: String): Boolean = phrases.any {
        tokenSequenceCount(tokens, TextFold.tokens(it, keepSingle = true)) > 0
    }
    return when {
        has("bhangra", "dhol", "garba", "dandiya", "folk dance") -> StickKind.BHANGRA
        has("sufi", "qawwali", "qawali", "ghazal", "devotional", "bhajan", "kirtan", "gospel", "spiritual", "religious", "aarti", "worship", "nasheed", "hymn", "mantra") -> StickKind.SUFI
        has("rap", "hip hop", "hip-hop", "hiphop", "trap", "drill", "grime") -> StickKind.RAP
        has("metal", "punk", "grunge", "rock", "hardcore", "emo", "shoegaze", "post rock") -> StickKind.ROCK
        has("reggae", "ska", "dancehall", "calypso", "roots reggae", "dub") -> StickKind.REGGAE
        has("latin", "salsa", "bachata", "reggaeton", "tango", "merengue", "cumbia", "flamenco", "samba", "bossa nova") -> StickKind.LATIN
        has("sad", "melancholic", "melancholy", "heartbreak", "breakup", "sorrow") -> StickKind.SAD
        has("r&b", "rnb", "soul", "neo soul", "romantic", "romance", "ballad", "love song") -> StickKind.COUPLE
        has("classical", "orchestra", "orchestral", "symphony", "opera", "chamber", "baroque", "piano", "instrumental", "concerto") -> StickKind.CLASSICAL
        has("jazz", "blues", "swing", "bebop", "funk") -> StickKind.JAZZ
        has("country", "folk", "bluegrass", "acoustic", "americana", "singer songwriter") -> StickKind.COUNTRY
        has("electro", "edm", "house", "techno", "trance", "disco", "club", "dubstep", "dance", "rave", "garage", "drum and bass", "dnb", "hardstyle", "afrobeat", "afrobeats", "amapiano", "afropop") -> StickKind.DANCE
        has("pop", "k-pop", "kpop", "j-pop", "jpop", "idol", "synthpop", "bollywood", "filmi", "hindi film", "soundtrack pop") -> StickKind.POP
        has("lo-fi", "lofi", "chill", "ambient", "downtempo", "lounge", "new age", "meditation", "sleep", "easy listening") -> StickKind.CHILL
        has("indie", "alternative") -> StickKind.ROCK
        else -> null
    }
}

private fun isBroadGenre(genre: String): Boolean {
    val tokens = TextFold.tokens(genre, keepSingle = true)
    if (tokens.isEmpty()) return true
    val words = tokens.toSet()
    val knownBroad = setOf("other", "unknown", "music", "audio", "misc", "general", "pop", "bollywood", "filmi", "indian", "hindi", "english", "punjabi")
    return tokens.size == 1 && tokens[0] in knownBroad ||
        words.containsAll(setOf("indian", "bollywood")) ||
        words.contains("hindi") && words.contains("pop") ||
        words.contains("english") && words.contains("pop") ||
        words.contains("punjabi") && !words.contains("bhangra") && !words.contains("dhol")
}

private fun languagePool(language: SongLang): Array<StickKind> = when (language) {
    SongLang.HINDI -> arrayOf(StickKind.COUPLE, StickKind.POP, StickKind.SUFI, StickKind.BHANGRA, StickKind.SAD, StickKind.DANCE, StickKind.CLASSICAL, StickKind.RAP, StickKind.CHILL)
    SongLang.PUNJABI -> arrayOf(StickKind.BHANGRA, StickKind.COUPLE, StickKind.DANCE, StickKind.RAP, StickKind.POP, StickKind.SAD, StickKind.SUFI)
    SongLang.SOUTH_INDIAN -> arrayOf(StickKind.POP, StickKind.DANCE, StickKind.CLASSICAL, StickKind.COUPLE, StickKind.SUFI, StickKind.SAD, StickKind.ROCK)
    SongLang.ENGLISH -> arrayOf(StickKind.POP, StickKind.ROCK, StickKind.COUPLE, StickKind.DANCE, StickKind.RAP, StickKind.CHILL, StickKind.SAD, StickKind.JAZZ, StickKind.COUNTRY, StickKind.CLASSICAL, StickKind.REGGAE)
    SongLang.SPANISH -> arrayOf(StickKind.LATIN, StickKind.COUPLE, StickKind.DANCE, StickKind.POP, StickKind.SAD, StickKind.REGGAE)
    SongLang.KOREAN -> arrayOf(StickKind.POP, StickKind.DANCE, StickKind.COUPLE, StickKind.SAD, StickKind.ROCK, StickKind.RAP, StickKind.CHILL)
    SongLang.JAPANESE -> arrayOf(StickKind.POP, StickKind.ROCK, StickKind.CHILL, StickKind.CLASSICAL, StickKind.DANCE, StickKind.COUPLE)
    SongLang.OTHER, SongLang.UNKNOWN -> StickKind.values()
}

private fun stableHash(trackId: Long, title: String, artist: String, album: String, folder: String, language: SongLang): Int {
    var h = 0x811C9DC5.toInt()
    fun mix(s: String) {
        for (c in TextFold.fold(s)) {
            h = (h xor c.code) * 0x01000193
            h = h xor (h ushr 13)
        }
    }
    mix(language.name)
    mix(title)
    mix(artist)
    mix(album)
    mix(folder)
    if (trackId != 0L) {
        var x = trackId
        x = (x xor (x ushr 33)) * -49064778989728563L
        x = (x xor (x ushr 33)) * -4265267296055464877L
        x = x xor (x ushr 33)
        h = h xor x.toInt() xor (x ushr 32).toInt()
    }
    return h
}

/**
 * Picks the scene used by both the procedural fallback and the existing prerendered KAF cache.
 * Genre tags win when specific; a clear mood in a broadly tagged song (Pop/Hindi/Bollywood/etc.) can
 * override that broad tag. Unknown tracks are distributed across a stable, language-aware pool.
 */
fun stickKindFor(
    genre: String,
    title: String = "",
    artist: String = "",
    album: String = "",
    folder: String = "",
    lyrics: String = "",
    language: SongLang? = null,
    trackId: Long = 0L
): StickKind {
    val titleTokens = TextFold.tokens(title)
    val lyricTokens = TextFold.tokens(lyrics.take(16_000))
    val detectedLanguage = language?.takeIf { it != SongLang.UNKNOWN }
        ?: LangDetect.fromTag(genre)
        ?: LangDetect.fromTag(folder)
        ?: LangDetect.fromTag(album)
        ?: LangDetect.detect("$title $artist $album $folder", lyrics.take(16_000))

    val candidates = listOf(
        StickKind.COUPLE, StickKind.SAD, StickKind.DANCE, StickKind.RAP, StickKind.ROCK,
        StickKind.SUFI, StickKind.BHANGRA, StickKind.LATIN, StickKind.JAZZ, StickKind.COUNTRY,
        StickKind.REGGAE, StickKind.CLASSICAL, StickKind.CHILL
    )
    val bestMood = candidates.map { it to moodScore(it, titleTokens, lyricTokens) }
        .maxByOrNull { it.second }
    val moodThreshold = if (titleTokens.isNotEmpty()) 4 else 7
    val bestMoodScore = bestMood?.second ?: 0
    val strongMood = bestMood?.takeIf { it.second >= moodThreshold }?.first

    val byGenre = genreKind(genre)
    val broadGenre = isBroadGenre(genre)
    if (strongMood != null && (broadGenre || bestMoodScore >= 8)) return strongMood
    if (byGenre != null && !broadGenre) return byGenre
    if (strongMood != null) return strongMood
    if (byGenre != null && detectedLanguage == SongLang.UNKNOWN) return byGenre

    // Nothing matched (no genre, no mood): pick any of the scenes, evenly. The pick is stable per song, so a song
    // keeps its own scene every time it plays, while the whole library spreads across every animation equally.
    val pool = StickKind.values()
    var h = stableHash(trackId, title, artist, album, folder, SongLang.UNKNOWN)
    h = (h xor (h ushr 16)) * 0x45D9F3B
    h = (h xor (h ushr 16)) * 0x45D9F3B
    h = h xor (h ushr 16)
    return pool[Math.floorMod(h, pool.size)]
}
