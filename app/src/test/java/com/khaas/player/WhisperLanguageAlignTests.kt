package com.khaas.player

import com.khaas.player.lyrics.*
import org.junit.Assert.*
import org.junit.Test

/** Mapping of heard words onto known lyrics for the scripts Khaas users sing in. Whisper's output is simulated; the mapping code is real. */
class WhisperLanguageAlignTests {
    private fun lyr(vararg lines: Pair<Long, String>) = Lyrics(lines.map { LyricLine(it.first, it.second) }, true, "LRCLIB")
    private fun heard(startMs: Long, vararg words: String, step: Long = 400L, p: Float = 0.9f) =
        words.mapIndexed { i, w -> WWord(w, startMs + i * step, startMs + i * step + 320L, p) }

    private fun wordsOf(o: AlignOutcome, line: Int) = o.lyrics.lines[line].words!!

    private fun assertOrdered(ws: List<LyricWord>) {
        for ((a, b) in ws.zipWithNext()) {
            assertTrue("start ${a.startMs} >= ${b.startMs}", a.startMs < b.startMs)
            assertTrue("end ${a.endMs} > next start ${b.startMs}", (a.endMs ?: 0L) <= b.startMs)
            assertTrue((a.endMs ?: 0L) > a.startMs)
        }
    }

    @Test fun devanagariLyricsAreTimedFromDevanagariRecognition() {
        val l = lyr(1000L to "तेरा नाम है", 6000L to "मेरी जान, मेरी जान!")
        val h = heard(1100, "तेरा", "नाम", "है") + heard(6100, "मेरी", "जान", "मेरी", "जान")
        val o = LyricMatch.align(l, h, 12_000)
        assertTrue(o.reason, o.accepted)
        assertEquals(listOf("तेरा ", "नाम ", "है"), wordsOf(o, 0).map { it.text })
        assertEquals(listOf("मेरी ", "जान, ", "मेरी ", "जान!"), wordsOf(o, 1).map { it.text })      // the person's own punctuation is kept
        assertEquals(1100L, wordsOf(o, 0)[0].startMs)
        assertEquals(1900L, wordsOf(o, 0)[2].startMs)
        wordsOf(o, 0).let(::assertOrdered); wordsOf(o, 1).let(::assertOrdered)
    }

    @Test fun devanagariLyricsAreTimedFromRomanisedRecognition() {
        // Whisper often writes Hindi in Latin letters; "teraa / tera / तेरा" must all be the same word
        val l = lyr(1000L to "तेरा नाम है", 6000L to "ਤੇਰਾ ਨਾਮ ਹੈ")
        val h = heard(1100, "tera", "naam", "hai") + heard(6100, "teraa", "naam", "hai")
        val o = LyricMatch.align(l, h, 12_000)
        assertTrue(o.reason, o.accepted)
        assertEquals(2, o.linesWordTimed)
        assertEquals(3, wordsOf(o, 0).size); assertEquals(3, wordsOf(o, 1).size)
        assertEquals(6100L, wordsOf(o, 1)[0].startMs)
    }

    @Test fun gurmukhiLyricsAreTimedFromGurmukhiRecognition() {
        val l = lyr(2000L to "ਤੇਰਾ ਨਾਮ ਹੈ", 7000L to "ਮੇਰੀ ਜਾਨ")
        val h = heard(2050, "ਤੇਰਾ", "ਨਾਮ", "ਹੈ") + heard(7050, "ਮੇਰੀ", "ਜਾਨ")
        val o = LyricMatch.align(l, h, 12_000)
        assertTrue(o.reason, o.accepted)
        assertEquals(listOf("ਤੇਰਾ ", "ਨਾਮ ", "ਹੈ"), wordsOf(o, 0).map { it.text })
        assertEquals(2050L, wordsOf(o, 0)[0].startMs)
    }

    @Test fun romanisedHindiAndPunjabiSpellingVariantsStillMatch() {
        val l = lyr(1000L to "Tera naam hai, tera naam", 6000L to "Kithe gaya tu, sohneya")
        val h = heard(1050, "teraa", "naam", "hai", "teraa", "naam") + heard(6050, "kithey", "gaya", "tu", "sohniya")
        val o = LyricMatch.align(l, h, 12_000)
        assertTrue(o.reason, o.accepted)
        assertEquals(listOf("Tera ", "naam ", "hai, ", "tera ", "naam"), wordsOf(o, 0).map { it.text })
        assertEquals(4, wordsOf(o, 1).size)
        assertEquals(1, o.lyrics.lines[0].words!!.count { it.text.startsWith("hai") })
    }

    @Test fun englishPunctuationApostrophesAndEllipsesSurvive() {
        val l = lyr(1000L to "Don't stop, believin'...", 5000L to "\"Hold on!\" (to that feelin')")
        val h = heard(1050, "don't", "stop", "believing") + heard(5050, "hold", "on", "to", "that", "feeling")
        val o = LyricMatch.align(l, h, 10_000)
        assertTrue(o.reason, o.accepted)
        assertEquals(listOf("Don't ", "stop, ", "believin'..."), wordsOf(o, 0).map { it.text })
        assertEquals(listOf("\"Hold ", "on!\" ", "(to ", "that ", "feelin')"), wordsOf(o, 1).map { it.text })
        assertEquals("Don't stop, believin'...", wordsOf(o, 0).joinToString("") { it.text })
    }

    @Test fun repeatedWordsGetDistinctIncreasingTimes() {
        val l = lyr(1000L to "na na na na", 5000L to "hey hey hey")
        val h = heard(1000, "na", "na", "na", "na", step = 350) + heard(5000, "hey", "hey", "hey", step = 350)
        val o = LyricMatch.align(l, h, 10_000)
        assertTrue(o.reason, o.accepted)
        assertEquals(listOf(1000L, 1350L, 1700L, 2050L), wordsOf(o, 0).map { it.startMs })
        assertEquals(listOf(5000L, 5350L, 5700L), wordsOf(o, 1).map { it.startMs })
        // a chorus heard twice must not pull the second line onto the first one's words
        assertOrdered(wordsOf(o, 0)); assertOrdered(wordsOf(o, 1))
    }

    @Test fun invented_words_and_adlibs_are_dropped_not_added() {
        val l = lyr(1000L to "hello my world", 6000L to "goodbye for now")
        val h = heard(1000, "hello", "my", "world") + heard(3000, "thank", "you", "for", "watching") + heard(6000, "goodbye", "for", "now")
        val o = LyricMatch.align(l, h, 10_000)
        assertTrue(o.reason, o.accepted)
        assertEquals("hello my world", wordsOf(o, 0).joinToString("") { it.text })
        assertEquals(3, wordsOf(o, 0).size)
        assertEquals("goodbye for now", wordsOf(o, 1).joinToString("") { it.text })
        assertEquals("Whisper's words are never copied into the lyrics", "hello my world", o.lyrics.lines[0].text)
    }

    @Test fun instrumentalLineGetsNoInventedWordTimes() {
        val l = lyr(1000L to "first line here", 20_000L to "instrumental hum part", 40_000L to "last line here")
        val h = heard(1000, "first", "line", "here") + heard(40_000, "last", "line", "here")   // nothing sung in the middle
        val o = LyricMatch.align(l, h, 60_000)
        assertTrue(o.reason, o.accepted)
        assertNull(o.lyrics.lines[1].words)                       // stays a plain line
        assertEquals(20_000L, o.lyrics.lines[1].timeMs)           // and keeps its original line time
        assertEquals(2, o.linesWordTimed); assertEquals(3, o.linesTotal)
    }

    @Test fun lowConfidenceOrUnrelatedRecognitionKeepsTheOriginalLyrics() {
        val l = lyr(1000L to "tera naam hai", 5000L to "mera dil tera hai", 9000L to "bas itna kaafi")
        val unrelated = heard(1000, "the", "quick", "brown", "fox", "jumps", "over") + heard(5000, "lazy", "dogs", "again")
        val o = LyricMatch.align(l, unrelated, 12_000)
        assertFalse(o.accepted)
        assertSame(l, o.lyrics)                                   // returned unchanged: the caller keeps its line-synced lyrics
        assertEquals(0, o.linesWordTimed)
        val tooFew = LyricMatch.align(l, heard(1000, "tera", "naam"), 12_000)
        assertFalse(tooFew.accepted); assertSame(l, tooFew.lyrics)
    }

    @Test fun missingOrBlankLyricsAreRefusedCleanly() {
        val empty = Lyrics(emptyList(), true, "x")
        val a = LyricMatch.align(empty, heard(0, "a", "b", "c", "d"), 10_000)
        assertFalse(a.accepted); assertEquals("no lyrics", a.reason)
        val blank = Lyrics(listOf(LyricLine(1000, "  "), LyricLine(2000, "")), true, "x")
        assertFalse(LyricMatch.align(blank, heard(0, "a", "b", "c", "d"), 10_000).accepted)
        val nothingHeard = LyricMatch.align(lyr(1000L to "hello world again friend"), emptyList(), 10_000)
        assertFalse(nothingHeard.accepted)
    }

    @Test fun halfHeardLineStillGetsTimesButMissingWordsAreSpreadBetweenTheirNeighbours() {
        val l = lyr(1000L to "one two three four", 6000L to "five six seven eight")
        val h = heard(1000, "one", "two", "four", step = 500) + heard(6000, "five", "six", "seven", "eight")
        val o = LyricMatch.align(l, h, 12_000)
        assertTrue(o.reason, o.accepted)
        val w = wordsOf(o, 0)
        assertEquals(4, w.size)
        assertTrue("three sits between two and four", w[2].startMs > w[1].startMs && w[2].startMs < w[3].startMs)
        assertOrdered(w)
    }

    @Test fun hindiThroughTheWholeAlignerFromTsvToWordTimes() {
        // engine output in the native tab-separated format, Devanagari text and all
        val l = lyr(500L to "तेरा नाम है", 4000L to "मेरी जान")
        val tsv = listOf("L\thi", "S\t60\t90\t0.0\t0.92\tतेरा", "S\t95\t120\t0.0\t0.9\tनाम", "S\t125\t150\t0.0\t0.88\tहै",
            "S\t410\t440\t0.0\t0.9\tमेरी", "S\t445\t480\t0.0\t0.91\tजान").joinToString("\n")
        var prompt = ""; var lang = ""
        val a = WhisperAligner(l, 8_000, AsrEngine { _, lg, pr -> lang = lg; prompt = pr; tsv })
        repeat(16_000 * 8) { a.feed(0.2f) }
        val run = a.finish()
        assertEquals("hi", lang)                                   // the lyrics' script chooses the language
        assertTrue(prompt.contains("तेरा नाम है"))                 // and the lyrics are given as spelling context
        assertEquals("hi", run.language)
        assertTrue(run.outcome.accepted)
        assertEquals(600L, run.outcome.lyrics.lines[0].words!![0].startMs)
        assertEquals(4100L, run.outcome.lyrics.lines[1].words!![0].startMs)
    }

    @Test fun languageHintFollowsTheScript() {
        assertEquals("hi", WhisperLang.hint(lyr(0L to "तेरा नाम है मेरी जान")))
        assertEquals("pa", WhisperLang.hint(lyr(0L to "ਤੇਰਾ ਨਾਮ ਹੈ ਮੇਰੀ ਜਾਨ")))
        assertEquals("ko", WhisperLang.hint(lyr(0L to "사랑해 사랑해 너를")))
        assertEquals("ja", WhisperLang.hint(lyr(0L to "ありがとうさようなら")))
    }

    @Test fun longSongHasNoDriftBetweenOverlappingWindows() {
        // 5 minutes: line k is sung 10 s into the window that starts at 25 s * k. The fake engine hears it at window-relative 10 s.
        val windows = 12
        val lines = (0 until windows).map { k -> LyricLine(25_000L * k + 10_000L, "word$k") }
        val l = Lyrics(lines, true, "LRCLIB")
        var n = 0
        val a = WhisperAligner(l, 300_000, AsrEngine { _, _, _ -> "L\ten\nS\t1000\t1040\t0.0\t0.9\tword${n++}" })
        repeat(16_000 * 300) { a.feed(0.2f) }
        val run = a.finish()
        assertTrue(run.outcome.accepted)
        assertEquals(n, run.windowsSent)
        for (k in 0 until windows) {
            val w = run.outcome.lyrics.lines[k].words
            assertNotNull("line $k", w)
            assertEquals("line $k must start at its absolute time", 25_000L * k + 10_000L, w!![0].startMs)
        }
    }

    @Test fun aWordHeardInTwoOverlappingWindowsAppearsOnce() {
        val c1 = WChunk(0, 30_000, listOf(WWord("hello", 27_000, 27_400, .9f), WWord("early", 1_000, 1_300, .9f)), "en")
        val c2 = WChunk(25_000, 55_000, listOf(WWord("hello", 27_020, 27_410, .9f), WWord("late", 40_000, 40_300, .9f)), "en")
        val m = ChunkMerge.merge(listOf(c1, c2))
        assertEquals(listOf("early", "hello", "late"), m.map { it.text })
    }
}
