package com.khaas.player

import com.khaas.player.lyrics.*
import org.junit.Assert.*
import org.junit.Test

/** Pure-JVM tests for lyric file reading, ranking, fit-to-song, estimated word timing, translation planning and Hinglish. */
class LyricsSyncTests {
    private fun line(t: Long, s: String) = LyricLine(t, s)
    private fun synced(src: String, n: Int, step: Long = 4000) = Lyrics((0 until n).map { line(it * step, "la la word$it") }, true, src)

    @Test fun offsetTagShiftsLyricsEarlier() {
        val l = parseLrc("[offset:+500]\n[00:10.00]hello\n[00:12.50]world")
        assertEquals(9500L, l[0].timeMs); assertEquals(12000L, l[1].timeMs)
    }

    @Test fun lyricFilesInAnyEncodingAreRead() {
        val txt = "[00:01.00]नमस्ते\n[00:02.00]café"
        assertEquals(txt, decodeLyricBytes(txt.toByteArray()))
        assertEquals(txt, decodeLyricBytes(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + txt.toByteArray()))
        assertEquals(txt, decodeLyricBytes(byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + txt.toByteArray(Charsets.UTF_16LE)))
        assertEquals("[00:01.00]café", decodeLyricBytes("[00:01.00]café".toByteArray(charset("windows-1252"))))
    }

    @Test fun fitVerdict() {
        val dur = 200_000L
        assertEquals(Fit.OK, LyricsFit.verdict(synced("a", 45), dur))
        assertEquals(Fit.TOO_LONG, LyricsFit.verdict(synced("a", 70), dur))
        assertEquals(Fit.TOO_SHORT, LyricsFit.verdict(synced("a", 10), dur))
        assertTrue(LyricsFit.score(synced("a", 45), dur) > LyricsFit.score(synced("a", 70), dur))
        assertTrue(LyricsFit.score(synced("a", 70), dur) > LyricsFit.score(Lyrics(listOf(line(0, "x")), false, "p"), dur))
    }

    @Test fun guessedWordsStayInsideTheirLineAndAreFlagged() {
        val g = WordGuess.guess(synced("LRCLIB", 45), 200_000L)!!
        assertTrue(g.isGuess()); assertTrue(g.wordSynced); assertEquals(2, g.rank())
        val l0 = g.lines[0]
        assertEquals(3, l0.words!!.size)
        assertTrue(l0.endMs!! <= 4000L)
        assertEquals(l0.text, l0.words!!.joinToString("") { it.text }.trim())
        assertNull(WordGuess.guess(g, 200_000L))
        assertEquals(4, WordGuess.guess(Lyrics(listOf(line(0, "你好世界"), line(5000, "x")), true, "NetEase"), 200_000L)!!.lines[0].words!!.size)
    }

    @Test fun searchKeysTryTitleAloneAndAllSingers() {
        assertEquals(listOf("Tum Hi Ho Arijit Singh", "Tum Hi Ho", "Tum Hi Ho Arijit Singh Mithoon"),
            QueryKeys.build("Tum Hi Ho", listOf("Arijit Singh", "Mithoon")))
    }

    @Test fun translationPlan() {
        assertNull(TranslatePlan.target("en", "AUTO", Script.LATIN))
        assertNull(TranslatePlan.target("hi", "AUTO", Script.DEVANAGARI))
        assertEquals(TranslateTarget("hi", false), TranslatePlan.target("pa", "AUTO", Script.GURMUKHI))
        assertEquals(TranslateTarget("en", false), TranslatePlan.target("ko", "AUTO", Script.HANGUL))
        assertEquals(TranslateTarget("en", false), TranslatePlan.target("pt", "AUTO", Script.LATIN))
        assertEquals(TranslateTarget("hi", true, false), TranslatePlan.target("hi", "HINGLISH", Script.DEVANAGARI))
    }

    @Test fun googleResponseIsPutBackOnTheRightLines() {
        val lines = listOf("Hola amigo", "", "Te quiero mucho", "Adios")
        val json = """[[["Hello friend\n","Hola amigo\n",null,null,10],["\n","\n",null,null,10],["I love you a lot\n","Te quiero mucho\n",null,null,10],["Goodbye","Adios",null,null,10]],null,"es"]"""
        val r = GTranslate.parse(json)!!
        assertEquals("es", r.detected)
        assertEquals(listOf("Hello friend", null, "I love you a lot", "Goodbye"), GTranslate.align(lines, r))
        val merged = """[[["Hello friend I love you\n","Hola amigo\nTe quiero mucho\n",null,null,10],["Goodbye","Adios",null,null,10]],null,"es"]"""
        assertNull(GTranslate.align(listOf("Hola amigo", "Te quiero mucho", "Adios"), GTranslate.parse(merged)!!))
    }

    @Test fun hinglish() {
        val cases = mapOf("मेरा दिल" to "mera dil", "तुम ही हो" to "tum hi ho", "प्यार" to "pyaar", "कमला" to "kamla",
            "समझना" to "samajhna", "है" to "hai", "ज़िन्दगी" to "zindagi", "हमें" to "hamein", "ज्ञान" to "gyaan", "ना" to "na")
        for ((k, v) in cases) assertEquals(k, v, Hinglish.romanize(k))
    }
}
