package com.khaas.player

import com.khaas.player.lyrics.*
import org.junit.Assert.*
import org.junit.Test

/** Pure-JVM tests for the ELRC source layer: matching, language priority, Musixmatch / LyricsPlus / Megalobiz parsing, the .elrc file text. */
class LyricSourceTests {
    @Test fun sameSongIsAcceptedOtherSongsAreNot() {
        val a = listOf("Arijit Singh")
        assertTrue(LyricsMatch.accept("Tum Hi Ho", a, 262, "Tum Hi Ho (From \"Aashiqui 2\")", "Arijit Singh", 261))
        assertFalse(LyricsMatch.accept("Tum Hi Ho", a, 262, "Tum Hi Ho", "Arijit Singh", 300))        // another edit: length is 38 s off
        assertFalse(LyricsMatch.accept("Tum Hi Ho", a, 262, "Tum Se Hi", "Arijit Singh", 262))        // another song
        assertTrue(LyricsMatch.titleSim("Love Me Like You Do", "Love Me Like You Do - Remastered") > 0.99)
        assertTrue(LyricsMatch.score("x y", emptyList(), 0, "x y", "", 0) > 0.9)                      // unknown artist / length are not a miss
    }

    @Test fun priorityFollowsTheLanguage() {
        assertEquals(Region.INDIAN, SourcePlan.region("तेरे बिना", "अरिजीत सिंह"))
        assertEquals(Region.INDIAN, SourcePlan.region("52 Gaj Ka Daman", "Renuka Panwar", "Haryanvi hits"))
        assertEquals(Region.EAST_ASIAN, SourcePlan.region("夜に駆ける", "YOASOBI"))
        assertEquals("MUSIXMATCH", SourcePlan.order(Region.INDIAN, "AUTO").first())
        assertEquals("LYRICSPLUS", SourcePlan.order(Region.ENGLISH, "AUTO").first())
        assertEquals("NETEASE", SourcePlan.order(Region.EAST_ASIAN, "AUTO").first())
        // the old stored default is treated as Auto, a custom list goes first and nothing is lost
        assertEquals(SourcePlan.order(Region.INDIAN, "AUTO"), SourcePlan.order(Region.INDIAN, "NETEASE,KUGOU,MUSIXMATCH,LRCLIB"))
        val custom = SourcePlan.order(Region.ENGLISH, "lrclib, kugou, nonsense")
        assertEquals(listOf("LRCLIB", "KUGOU"), custom.take(2))
        assertEquals(SourcePlan.ALL.toSet(), custom.toSet())
        assertEquals("AUTO", SourcePlan.sanitize("nonsense"))
    }

    @Test fun musixmatchRichsyncGivesWordTiming() {
        val body = """[{"ts":10.0,"te":12.5,"x":"Hi you","l":[{"c":"Hi","o":0.0},{"c":" ","o":0.3},{"c":"yo","o":0.5},{"c":"u","o":0.8}]}]"""
        val l = parseMxmRichsync(body)
        assertEquals(1, l.size)
        assertEquals(10000L, l[0].timeMs)
        assertEquals(listOf("Hi ", "you"), l[0].words!!.map { it.text })
        assertEquals(10500L, l[0].words!![1].startMs)
        assertEquals(12500L, l[0].endMs)
    }

    @Test fun musixmatchMacroAnswerIsReadAndMatched() {
        val rich = """[{"ts":1.0,"te":2.0,"x":"a b","l":[{"c":"a","o":0.0},{"c":" ","o":0.2},{"c":"b","o":0.4}]}]""".replace("\"", "\\\"")
        val sub = """[{"text":"a b","time":{"total":1.0}},{"text":"c d","time":{"total":3.5}}]""".replace("\"", "\\\"")
        val json = """{"message":{"header":{"status_code":200},"body":{"macro_calls":{
            "matcher.track.get":{"message":{"body":{"track":{"track_name":"Song","artist_name":"Me","track_length":200}}}},
            "track.richsync.get":{"message":{"body":{"richsync":{"richsync_body":"$rich"}}}},
            "track.subtitles.get":{"message":{"body":{"subtitle_list":[{"subtitle":{"subtitle_body":"$sub"}}]}}}}}}}"""
        val r = parseMxmMacro(json)!!
        assertEquals(200, r.statusCode); assertEquals("Song", r.trackName); assertEquals(200L, r.lengthSec)
        assertEquals(1, r.rich.size); assertTrue(r.rich[0].words != null)
        assertEquals(2, r.line.size); assertEquals(3500L, r.line[1].timeMs)
        assertEquals(401, parseMxmMacro("""{"message":{"header":{"status_code":401},"body":[]}}""")!!.statusCode)
    }

    @Test fun lyricsPlusWordAndLineAnswers() {
        val json = """{"type":"Word","lyrics":[
            {"time":1000,"duration":2000,"text":"Hello world","syllabus":[{"time":1000,"duration":500,"text":"Hel"},{"time":1500,"duration":500,"text":"lo "},{"time":2000,"duration":900,"text":"world"},{"time":2100,"duration":400,"text":"ooh","isBackground":true}]},
            {"time":5000,"duration":1000,"text":"Plain line","syllabus":[]}]}"""
        val l = parseLyricsPlus(json)
        assertEquals(2, l.size)
        assertEquals(listOf("Hello ", "world"), l[0].words!!.map { it.text })
        assertEquals(2900L, l[0].endMs)
        assertTrue(l[1].words == null); assertEquals("Plain line", l[1].text)
    }

    @Test fun megalobizSearchAndPage() {
        val search = """<a class="entity_name" href="/lrc/maker/Tum-Hi-Ho-Arijit-Singh.html" title="x">Arijit Singh - Tum Hi Ho (04:22)</a>
            <a href="/lrc/maker/other.html">Someone - Other (03:00)</a>"""
        val hits = parseMegalobizSearch(search)
        assertEquals(2, hits.size); assertEquals(262L, hits[0].durSec)
        assertEquals("Tum Hi Ho", megalobizTitle(hits[0].label)); assertEquals("Arijit Singh", megalobizArtist(hits[0].label))
        val page = """<div class="lyrics_details entity_more_info"><span id="lrc_123_lyrics">[00:01.00]&lt;00:01.00&gt;Tum <br/>[00:03.00]Hi Ho</span></div>"""
        val txt = parseMegalobizPage(page)!!
        assertTrue(txt.contains("[00:03.00]Hi Ho"))
        assertNull(parseMegalobizPage("<html>no lyrics</html>"))
    }

    @Test fun elrcFileHasTagsAndRoundTrips() {
        val ly = Lyrics(listOf(
            LyricLine(1000, "Hello world", words = listOf(LyricWord(1000, "Hello ", 1400), LyricWord(1500, "world", 2000)), endMs = 2000),
            LyricLine(5000, "Next", words = listOf(LyricWord(5000, "Next", 5600)), endMs = 5600)), true, "Musixmatch")
        val doc = elrcDocument(ly, "Song", "Artist", "", 200_000, "Khaas · Musixmatch")
        assertTrue(doc.startsWith("[ti:Song]\n[ar:Artist]\n[length:03:20]\n[by:Khaas · Musixmatch]\n"))
        val back = lyricsFromText(doc, "File (.elrc)")
        assertTrue(back.wordSynced); assertEquals(2, back.lines.size)
        assertEquals(1500L, back.lines[0].words!![1].startMs)
    }

    @Test fun shiftingMovesWordStampsToo() {
        val shifted = shiftLrc("[00:10.00]<00:10.00>a <00:10.50>b <00:11.00>", 500)
        assertEquals("[00:10.50]<00:10.50>a <00:11.00>b <00:11.50>", shifted)
        assertEquals("[00:00.00]<00:00.00>x", shiftLrc("[00:01.00]<00:01.00>x", -5000))
    }
}
