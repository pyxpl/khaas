package com.khaas.player.lyrics

import java.text.Normalizer

/**
 * Pure Kotlin: Devanagari (Hindi) and Gurmukhi (Punjabi) text to plain Latin letters, by sound, so the English speech model
 * can be used to time lyrics written in those scripts. Not a spelling standard: only meant to sound about right for the model
 * ("तेरा" -> "teraa"). Everything that is not Devanagari / Gurmukhi is passed through unchanged.
 */
object Translit {
    private class Brahmic(
        val range: IntRange, val vowels: Map<Char, String>, val matras: Map<Char, String>, val consonants: Map<Char, String>,
        val nasals: Set<Char>, val virama: Char, val nukta: Char?, val visarga: Char?, val addak: Char?
    )

    private val deva = Brahmic(
        0x0900..0x097F,
        mapOf('अ' to "a", 'आ' to "aa", 'इ' to "i", 'ई' to "ee", 'उ' to "u", 'ऊ' to "oo", 'ऋ' to "ri", 'ए' to "e", 'ऐ' to "ai", 'ओ' to "o", 'औ' to "au", 'ऑ' to "o", 'ऍ' to "e"),
        mapOf('ा' to "aa", 'ि' to "i", 'ी' to "ee", 'ु' to "u", 'ू' to "oo", 'ृ' to "ri", 'े' to "e", 'ै' to "ai", 'ो' to "o", 'ौ' to "au", 'ॉ' to "o", 'ॅ' to "e"),
        mapOf('क' to "k", 'ख' to "kh", 'ग' to "g", 'घ' to "gh", 'ङ' to "n", 'च' to "ch", 'छ' to "chh", 'ज' to "j", 'झ' to "jh", 'ञ' to "n",
            'ट' to "t", 'ठ' to "th", 'ड' to "d", 'ढ' to "dh", 'ण' to "n", 'त' to "t", 'थ' to "th", 'द' to "d", 'ध' to "dh", 'न' to "n",
            'प' to "p", 'फ' to "f", 'ब' to "b", 'भ' to "bh", 'म' to "m", 'य' to "y", 'र' to "r", 'ल' to "l", 'व' to "v", 'श' to "sh", 'ष' to "sh", 'स' to "s", 'ह' to "h"),
        setOf('ं', 'ँ'), '्', '़', 'ः', null
    )

    private val guru = Brahmic(
        0x0A00..0x0A7F,
        mapOf('ਅ' to "a", 'ਆ' to "aa", 'ਇ' to "i", 'ਈ' to "ee", 'ਉ' to "u", 'ਊ' to "oo", 'ਏ' to "e", 'ਐ' to "ai", 'ਓ' to "o", 'ਔ' to "au", 'ੲ' to "i", 'ੳ' to "u"),
        mapOf('ਾ' to "aa", 'ਿ' to "i", 'ੀ' to "ee", 'ੁ' to "u", 'ੂ' to "oo", 'ੇ' to "e", 'ੈ' to "ai", 'ੋ' to "o", 'ੌ' to "au"),
        mapOf('ਕ' to "k", 'ਖ' to "kh", 'ਗ' to "g", 'ਘ' to "gh", 'ਙ' to "n", 'ਚ' to "ch", 'ਛ' to "chh", 'ਜ' to "j", 'ਝ' to "jh", 'ਞ' to "n",
            'ਟ' to "t", 'ਠ' to "th", 'ਡ' to "d", 'ਢ' to "dh", 'ਣ' to "n", 'ਤ' to "t", 'ਥ' to "th", 'ਦ' to "d", 'ਧ' to "dh", 'ਨ' to "n",
            'ਪ' to "p", 'ਫ' to "f", 'ਬ' to "b", 'ਭ' to "bh", 'ਮ' to "m", 'ਯ' to "y", 'ਰ' to "r", 'ਲ' to "l", 'ਵ' to "v", 'ੜ' to "r", 'ਸ' to "s", 'ਹ' to "h"),
        setOf('ਂ', 'ੰ', 'ਁ'), '੍', '਼', null, 'ੱ'
    )

    fun toLatin(text: String): String {
        if (text.none { it.code in deva.range || it.code in guru.range }) return text
        val sb = StringBuilder()
        var i = 0
        val t = Normalizer.normalize(text, Normalizer.Form.NFC)
        while (i < t.length) {
            val c = t[i]
            val sc: Brahmic? = when (c.code) { in deva.range -> deva; in guru.range -> guru; else -> null }
            if (sc == null) { sb.append(c); i++; continue }
            // one run of this script (a word)
            var j = i; while (j < t.length && (t[j].code in sc.range)) j++
            sb.append(word(t.substring(i, j), sc)); i = j
        }
        return sb.toString()
    }

    private fun word(w: String, s: Brahmic): String {
        val out = StringBuilder()
        var k = 0
        while (k < w.length) {
            val c = w[k]
            val v = s.vowels[c]
            if (v != null) { out.append(v); k++; continue }
            var cons = s.consonants[c]
            if (cons != null || c == s.addak) {
                if (c == s.addak) { // gemination: the next consonant is doubled
                    k++; val n = w.getOrNull(k)?.let { s.consonants[it] }; if (n != null) out.append(n[0]); continue
                }
                k++
                // composed nukta forms (क़ ज़ ...) come as base + nukta
                if (s.nukta != null && w.getOrNull(k) == s.nukta) {
                    cons = when (cons) { "k" -> "q"; "j" -> "z"; "d" -> "r"; "dh" -> "rh"; "p" -> "f"; "s" -> "sh"; else -> cons }; k++
                }
                out.append(cons)
                val next = w.getOrNull(k)
                when {
                    next != null && s.matras.containsKey(next) -> { out.append(s.matras[next]); k++ }
                    next == s.virama -> k++                                  // no vowel: a conjunct
                    next == null -> {}                                       // a word-final consonant has no "a"
                    else -> out.append('a')
                }
                continue
            }
            if (c in s.nasals) { out.append('n'); k++; continue }
            if (c == s.visarga) { out.append('h'); k++; continue }
            k++                                                              // digits, danda, marks: nothing to say
        }
        return out.toString()
    }
}
