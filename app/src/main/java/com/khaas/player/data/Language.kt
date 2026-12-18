package com.khaas.player.data

import java.text.Normalizer

/*
 * Pure Kotlin (no Android imports) so it can be unit tested on the JVM.
 * Used by the genre library ("Hindi", "English" buckets) and by the animation picker.
 */

/** Languages that change which little show suits a song. */
enum class SongLang { HINDI, PUNJABI, SOUTH_INDIAN, ENGLISH, SPANISH, KOREAN, JAPANESE, OTHER, UNKNOWN }

object TextFold {
    /** Lower-case and strip Latin accents and the Devanagari nukta so "Ishq" / "इश्क़" / "corazón" compare equal. */
    fun fold(s: String): String {
        // Most metadata is ASCII. It cannot contain removable combining marks, so avoid Normalizer's large temporary string.
        if (s.all { it.code < 0x80 }) return s.lowercase(java.util.Locale.ROOT)
        val n = Normalizer.normalize(s.lowercase(java.util.Locale.ROOT), Normalizer.Form.NFD)
        val sb = StringBuilder(n.length)
        for (c in n) {
            val x = c.code
            if (x in 0x0300..0x036F) continue
            if (x == 0x093C) continue
            sb.append(c)
        }
        return sb.toString()
    }

    private fun wordCodePoint(cp: Int): Boolean {
        val t = Character.getType(cp)
        return Character.isLetterOrDigit(cp) || t == Character.NON_SPACING_MARK.toInt() ||
            t == Character.COMBINING_SPACING_MARK.toInt() || t == Character.ENCLOSING_MARK.toInt()
    }

    /** Words of [s]. Scans code points directly rather than allocating a Regex split list for every library track. */
    fun tokens(s: String, keepSingle: Boolean = false): List<String> {
        val text = fold(s)
        val out = ArrayList<String>()
        var start = -1
        var i = 0
        while (i < text.length) {
            val cp = Character.codePointAt(text, i)
            val end = i + Character.charCount(cp)
            if (wordCodePoint(cp)) {
                if (start < 0) start = i
            } else if (start >= 0) {
                val token = text.substring(start, i)
                if (keepSingle || token.codePointCount(0, token.length) != 1 || token.codePointAt(0) >= 0x250) out.add(token)
                start = -1
            }
            i = end
        }
        if (start >= 0) {
            val token = text.substring(start)
            if (keepSingle || token.codePointCount(0, token.length) != 1 || token.codePointAt(0) >= 0x250) out.add(token)
        }
        return out
    }
}

object LangDetect {
    private fun wordSet(words: String): HashSet<String> {
        val h = HashSet<String>()
        for (w in words.split(' ')) if (w.isNotEmpty()) h.add(TextFold.fold(w))
        return h
    }

    /** Romanised Hindi / Urdu words that are not ordinary English words. */
    private val hindi = wordSet(
        "hai hain hoon ho hu tha thi the tera tere teri tum tumhe tumhein tumhara tumhari tumhare tumse tujhe tujhse tujhko " +
        "mujhe mujhko mera meri mere kya kyun kyu nahi nahin mein main aur yeh woh jab abhi kabhi kuch pyaar pyar ishq ishk yaar zindagi " +
        "duniya raat aaj phir fir saath saathi bina humein hamein lagta lage rahe raha rahi karna karo chalo aaja " +
        "jaunga jaungi jaane jaana sabse bahut bohot zara thoda dilbar sanam sajna mohabbat nazar nazrein aankhon " +
        "aankhein kaise kahin kahan kyunki magar lekin agar sirf lamhe dil jaan sapna sapne ghar baat baatein dost naam " +
        "ka ki ke ko par hai toh bhi hum ham tumhara pyaari pyari yaarana mehboob mahiya sajni"
    )
    private val punjabi = wordSet(
        "tenu menu kudi kudiye munda munde jatt jatti patiala sohni sohneya heer ranjha tussi sadda saade veere balle gabru " +
        "sanu sada saadi jind jindri ni ve oye gidda bhangra pagg laung chitta"
    )
    private val english = wordSet(
        "the and you your my with that this for are was have but not all can just when what like know from they we our " +
        "its will would there here been were into over out he she him her his of in on is it at by be as an if how who " +
        "why one up down off girl boy baby night day way love life never ever fire time light lights world feel feeling " +
        "dream dreams heart need want make take come get said say tonight again forever somebody someone something " +
        "nothing everything beautiful eyes hands mind soul summer winter rain sky star stars"
    )
    private val spanish = wordSet(
        "que los las amor corazon quiero bailar baila vida noche contigo conmigo tus para como pero eres besos tengo " +
        "mujer cuando donde siempre nunca estoy estas eres quiero quiero vivir cielo alma corazoncito"
    )

    /** Language named by a genre tag, a folder or an album ("Hindi", "Punjabi Pop", "Tamil", "K-Pop"...), else null. */
    fun fromTag(tag: String): SongLang? {
        val t = TextFold.tokens(tag, keepSingle = true)
        if (t.isEmpty()) return null
        val s = HashSet<String>(t)
        return when {
            s.contains("punjabi") || s.contains("bhangra") -> SongLang.PUNJABI
            s.contains("tamil") || s.contains("telugu") || s.contains("kannada") || s.contains("malayalam") ||
                s.contains("kollywood") || s.contains("tollywood") || s.contains("mollywood") ||
                (s.contains("south") && s.contains("indian")) -> SongLang.SOUTH_INDIAN
            s.contains("hindi") || s.contains("bollywood") || s.contains("filmi") || s.contains("desi") ||
                s.contains("hindustani") || s.contains("urdu") || s.contains("indian") || s.contains("bhojpuri") ||
                s.contains("marathi") || s.contains("gujarati") || s.contains("bengali") || s.contains("haryanvi") -> SongLang.HINDI
            s.contains("kpop") || s.contains("korean") || (s.contains("k") && s.contains("pop")) -> SongLang.KOREAN
            s.contains("jpop") || s.contains("japanese") || s.contains("anime") || (s.contains("j") && s.contains("pop")) -> SongLang.JAPANESE
            s.contains("spanish") || s.contains("latino") || s.contains("reggaeton") || s.contains("salsa") || s.contains("bachata") -> SongLang.SPANISH
            s.contains("english") -> SongLang.ENGLISH
            else -> null
        }
    }

    /** Best guess from title / artist / album text and (optionally) lyrics. */
    fun detect(text: String, lyrics: String = ""): SongLang {
        var dev = 0; var gur = 0; var arab = 0; var south = 0; var bengGuj = 0
        var hangul = 0; var kana = 0; var cjk = 0; var cyr = 0
        fun scan(s: String) {
            for (c in s) {
                val x = c.code
                when {
                    x in 0x0900..0x097F -> dev++
                    x in 0x0A00..0x0A7F -> gur++
                    x in 0x0600..0x06FF -> arab++
                    x in 0x0B80..0x0D7F -> south++                                  // Tamil, Telugu, Kannada, Malayalam
                    x in 0x0980..0x09FF || x in 0x0A80..0x0AFF -> bengGuj++
                    x in 0xAC00..0xD7AF || x in 0x1100..0x11FF -> hangul++
                    x in 0x3040..0x30FF -> kana++
                    x in 0x4E00..0x9FFF -> cjk++
                    x in 0x0400..0x04FF -> cyr++
                }
            }
        }
        scan(text); scan(lyrics)
        if (dev >= 2) return SongLang.HINDI
        if (gur >= 2) return SongLang.PUNJABI
        if (south >= 2) return SongLang.SOUTH_INDIAN
        if (bengGuj >= 2) return SongLang.HINDI
        if (hangul >= 2) return SongLang.KOREAN
        if (kana >= 2) return SongLang.JAPANESE
        if (cjk >= 2 || arab >= 3 || cyr >= 3) return SongLang.OTHER

        val toks = TextFold.tokens(text + " " + lyrics)
        if (toks.isEmpty()) return SongLang.UNKNOWN
        var h = 0; var p = 0; var e = 0; var s = 0
        for (t in toks) {
            if (t in hindi) h++
            if (t in punjabi) p++
            if (t in english) e++
            if (t in spanish) s++
        }
        val withLyrics = lyrics.length > 200
        if (withLyrics) {
            if (p >= 5 && p * 2 >= h && p >= e / 2) return SongLang.PUNJABI
            if (h >= 5 && h >= e) return SongLang.HINDI
            if (s >= 5 && s > h && s > e) return SongLang.SPANISH
            if (e >= 8 && e > h && e > p) return SongLang.ENGLISH
        }
        if (p >= 2 && p > e) return SongLang.PUNJABI
        if (h >= 2 && h >= e) return SongLang.HINDI
        if (s >= 2 && s > e && s > h) return SongLang.SPANISH
        if (e >= 3 && e > h && e > p) return SongLang.ENGLISH
        return SongLang.UNKNOWN
    }
}
