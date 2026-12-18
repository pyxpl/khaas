package com.khaas.player

import com.khaas.player.lyrics.*
import org.junit.Assert.*
import org.junit.Test

/** Real-world enhanced-LRC layouts that used to read badly: stretched last word, square-bracket word tags, singer markers. */
class ElrcParseTests {
    private fun timeline(raw: String, dur: Long = 60_000L) = LyricsTimeline.fromLyrics(Lyrics(parseLrc(raw), true, "File (.elrc)"), dur)

    @Test fun lastWordWithoutEndTagDoesNotRunToTheNextLineOrSongEnd() {
        val tl = timeline("[00:12.00] <00:12.00> Hello <00:12.50> world\n[00:15.00] <00:15.00> Second <00:15.40> line <00:16.00> here")
        val last = tl.lines[1].words.last()
        assertTrue("last word was ${last.endMs - last.startMs} ms long", last.endMs - last.startMs <= 1600L)
        val first = tl.lines[0].words.last()
        assertTrue(first.endMs - first.startMs <= 1600L)
    }

    @Test fun explicitLineEndStillEndsTheLastWord() {
        val tl = timeline("[00:12.00]<00:12.00>Hello <00:12.50>world<00:14.00>\n[00:20.00]<00:20.00>Next<00:21.00>")
        assertEquals(14_000L, tl.lines[0].words.last().endMs)
    }

    @Test fun squareBracketWordTagsAreWordsNotNewLines() {
        val l = parseLrc("[00:12.00]Hello [00:12.50]world [00:13.20]again\n[00:15.00]Second [00:15.40]line")
        assertEquals(2, l.size)
        assertEquals("Hello world again", l[0].text)
        assertEquals(listOf(12_000L, 12_500L, 13_200L), l[0].words!!.map { it.startMs })
    }

    @Test fun leadingStampsStillMeanRepeatedLine() {
        val l = parseLrc("[00:10.00][00:50.00]chorus")
        assertEquals(listOf(10_000L, 50_000L), l.map { it.timeMs })
        assertEquals(listOf("chorus", "chorus"), l.map { it.text })
    }

    @Test fun singerMarkersAreNotShown() {
        val l = parseLrc("[00:12.00]v1: <00:12.00>Hello <00:12.50>world<00:13.00>\n[00:15.00]V2: plain words")
        assertEquals("Hello world", l[0].text)
        assertEquals("Hello ", l[0].words!![0].text)
        assertEquals("plain words", l[1].text)
    }
}
