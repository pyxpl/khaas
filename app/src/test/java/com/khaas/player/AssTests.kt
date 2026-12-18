package com.khaas.player

import com.khaas.player.lyrics.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

/** Pure-JVM tests for the ASS writer / parser, the shared timeline and ELRC <-> ASS. */
class AssTests {
    private val meta = AssMeta(7, "Tum Hi Ho", "Arijit Singh", 240_000, "ELRC", "LRCLIB", "hi", "abc123", ASS_GEN_VERSION, 1L)

    private fun tl(vararg lines: TlLine) = LyricsTimeline(lines.toList(), null)
    private fun w(s: Long, e: Long, t: String) = TlWord(s, e, t)

    @Test fun escapingBracesBackslashNewline() {
        val e = AssText.escape("a {b} \\c\nd")
        assertEquals("a \\{b\\} ＼c\\Nd", e)
        assertEquals("a {b} ＼c d", AssText.plain(e))
        assertFalse(e.contains("\n"))
    }

    @Test fun timeFormatRoundsToCentisecondsAndParsesBack() {
        assertEquals("0:00:00.00", AssTime.format(0))
        assertEquals("0:00:01.23", AssTime.format(1234))
        assertEquals("0:00:01.24", AssTime.format(1235))
        assertEquals("0:00:00.00", AssTime.format(-50))
        assertEquals(1240L, AssTime.parse("0:00:01.24"))
        assertEquals(3_723_450L, AssTime.parse("1:02:03.45"))
        assertNull(AssTime.parse("nonsense"))
    }

    @Test fun colourRoundTrip() {
        assertEquals("&H004FD5FF", assColor(0xFFFFD54F.toInt()))
        assertEquals(0xFFFFD54F.toInt(), parseAssColor("&H004FD5FF"))
        assertEquals(0x80102030.toInt(), parseAssColor(assColor(0x80102030.toInt())))
    }

    @Test fun headerIsValidAssV4Plus() {
        val doc = AssBuilder.build(tl(TlLine(1000, 0, "Hi there", listOf(w(1000, 1400, "Hi "), w(1500, 2000, "there")))), meta)
        val s = AssWriter.write(doc)
        assertTrue(s.startsWith("[Script Info]\n"))
        for (k in listOf("ScriptType: v4.00+", "PlayResX: 1920", "PlayResY: 1080", "WrapStyle: 0", "[V4+ Styles]", "[Events]", "Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text"))
            assertTrue("missing $k", s.contains(k))
        assertTrue(s.contains("Style: Khaas,Noto Sans,64,"))
        assertTrue(s.contains("\\fad(150,150)"))
        assertTrue(s.contains("; Khaas-Song: 7") && s.contains("; Khaas-Origin: ELRC") && s.contains("; Khaas-TextHash: abc123") && s.contains("; Khaas-Gen: $ASS_GEN_VERSION"))
        // the style has 23 fields as the Format line says
        val style = s.lines().first { it.startsWith("Style: Khaas,") }.substringAfter(": ").split(',')
        assertEquals(23, style.size)
        val dlg = s.lines().first { it.startsWith("Dialogue:") }.substringAfter(": ").split(',', limit = 10)
        assertEquals(10, dlg.size)
    }

    @Test fun karaokeDurationsAddUpWithoutDrift() {
        // 40 words of 33 ms with 7 ms gaps: the running position must stay exact, no rounding error may pile up
        val ws = (0 until 40).map { k -> w(5000L + k * 40L, 5000L + k * 40L + 33L, "w$k ") }
        val line = TlLine(5000, 0, ws.joinToString("") { it.text }.trim(), ws)
        val text = AssBuilder.lineText(line, AssOptions(fadeInMs = 0, fadeOutMs = 0))
        val sum = Regex("""\\(?:kf|k)(\d+)""").findAll(text).sumOf { it.groupValues[1].toLong() }
        val expectedEnd = ((5000L + 39 * 40L + 33L + 5) / 10) - ((5000L + 5) / 10)
        assertEquals(expectedEnd, sum)
        val back = AssParser.timeline(AssParser.parse(AssWriter.write(AssBuilder.build(tl(line), meta, AssOptions(fadeInMs = 0, fadeOutMs = 0))))!!)
        val bw = back.lines.single().words
        assertEquals(40, bw.size)
        for (k in 0 until 40) assertTrue("word $k off by ${bw[k].startMs - ws[k].startMs}", abs(bw[k].startMs - ws[k].startMs) <= 10)
    }

    @Test fun veryShortWordsGetOneCentisecond() {
        val line = TlLine(1000, 0, "a b", listOf(w(1000, 1002, "a "), w(1002, 1500, "b")))
        val text = AssBuilder.lineText(line, AssOptions(fadeInMs = 0, fadeOutMs = 0))
        assertTrue(text, text.startsWith("{\\kf1}a "))
        val ws = AssParser.timeline(AssParser.parse(AssWriter.write(AssBuilder.build(tl(line), meta)))!!).lines.single().words
        assertEquals(2, ws.size)
        assertTrue(ws[0].endMs > ws[0].startMs)
        assertTrue(ws[1].startMs >= ws[0].endMs)
    }

    @Test fun pausesBetweenWordsAreRealGapsNotInventedTiming() {
        val line = TlLine(1000, 0, "Hi you", listOf(w(1500, 1800, "Hi "), w(3000, 3400, "you")))   // 500 ms before, 1.2 s gap
        val text = AssBuilder.lineText(line, AssOptions(fadeInMs = 0, fadeOutMs = 0))
        assertEquals("{\\k50}{\\kf30}Hi {\\k120}{\\kf40}you", text)
        val ws = AssParser.timeline(AssParser.parse(AssWriter.write(AssBuilder.build(tl(line), meta)))!!).lines.single().words
        assertEquals(1500L, ws[0].startMs); assertEquals(1800L, ws[0].endMs); assertEquals(3000L, ws[1].startMs); assertEquals(3400L, ws[1].endMs)
    }

    @Test fun syllableLevelKaraokeIsKept() {
        val ass = """
            [Script Info]
            ScriptType: v4.00+
            [V4+ Styles]
            Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding
            Style: Default,Arial,48,&H00FFFFFF,&H000000FF,&H00000000,&H00000000,0,0,0,0,100,100,0,0,1,2,2,2,10,10,10,1
            [Events]
            Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            Dialogue: 0,0:00:10.00,0:00:14.00,Default,,0,0,0,,{\kf20}Sa{\kf30}ying {\kf40}hi
        """.trimIndent()
        val line = AssParser.timeline(AssParser.parse(ass)!!).lines.single()
        assertEquals(2, line.words.size)
        assertEquals("Saying ", line.words[0].text)
        assertEquals(2, line.words[0].syl.size)
        assertEquals(10_000L, line.words[0].syl[0].startMs); assertEquals(10_200L, line.words[0].syl[0].endMs)
        assertEquals(10_200L, line.words[0].syl[1].startMs); assertEquals(10_500L, line.words[0].syl[1].endMs)
        assertEquals(10_500L, line.words[1].startMs); assertEquals(10_900L, line.words[1].endMs)
        // and written back out, the syllables stay syllables
        val out = AssBuilder.lineText(line, AssOptions(fadeInMs = 0, fadeOutMs = 0))
        assertEquals("{\\kf20}Sa{\\kf30}ying {\\kf40}hi", out)
    }

    @Test fun lineWithoutWordTimingStaysLineLevel() {
        val s = AssWriter.write(AssBuilder.build(tl(TlLine(1000, 0, "Only a line", emptyList()), TlLine(5000, 0, "Next", emptyList())), meta))
        val dlg = s.lines().first { it.startsWith("Dialogue:") }
        assertFalse(dlg.contains("\\kf")); assertFalse(dlg.contains("\\k"))
        val back = AssParser.timeline(AssParser.parse(s)!!)
        assertFalse(back.hasWords)
        assertEquals("Only a line", back.lines[0].text)
        assertEquals(1000L, back.lines[0].startMs)
        assertNull(back.toLyrics("x").lines[0].words)
    }

    @Test fun translationSitsBelowTheOriginalOnItsOwnLayer() {
        val doc = AssBuilder.build(tl(TlLine(1000, 0, "Tera naam", listOf(w(1000, 1400, "Tera "), w(1400, 2000, "naam")), "Your name")), meta)
        val ev = doc.events.filter { !it.comment }
        assertEquals(2, ev.size)
        assertEquals(0, ev[0].layer); assertEquals(1, ev[1].layer)
        assertEquals(AssBuilder.STYLE_MAIN, ev[0].style); assertEquals(AssBuilder.STYLE_TR, ev[1].style)
        val st = doc.styles.associateBy { it.name }
        assertTrue(st.getValue(AssBuilder.STYLE_TR).marginV < st.getValue(AssBuilder.STYLE_MAIN).marginV)       // lower on the screen
        val back = AssParser.timeline(AssParser.parse(AssWriter.write(doc))!!)
        assertEquals(1, back.lines.size)
        assertEquals("Your name", back.lines[0].tr)
    }

    @Test fun multilingualTextSurvivesUtf8() {
        val lines = listOf("तेरा नाम है", "ਤੇਰਾ ਨਾਮ ਹੈ", "tera naam hai ♪", "你好，世界", "مرحبا بالعالم")
        val l = tl(*lines.mapIndexed { i, t -> TlLine(1000L + i * 4000L, 0, t, t.split(' ').mapIndexed { k, x -> w(1000L + i * 4000L + k * 300L, 1000L + i * 4000L + k * 300L + 250L, x + if (k < t.split(' ').size - 1) " " else "") }) }.toTypedArray())
        val bytes = AssWriter.write(AssBuilder.build(l, meta)).toByteArray(Charsets.UTF_8)
        val back = AssParser.timeline(AssParser.parse(String(bytes, Charsets.UTF_8))!!)
        assertEquals(lines, back.lines.map { it.text })
    }

    @Test fun lyricsWithBracesAndBackslashesDoNotBreakTheFile() {
        val l = tl(TlLine(1000, 0, "a {b} c", listOf(w(1000, 1300, "a "), w(1300, 1600, "{b} "), w(1600, 2000, "c"))), TlLine(3000, 0, "x \\ y", emptyList()))
        val s = AssWriter.write(AssBuilder.build(l, meta))
        val back = AssParser.timeline(AssParser.parse(s)!!)
        assertEquals("a {b} c", back.lines[0].text)
        assertEquals(3, back.lines[0].words.size)
        assertEquals("{b} ", back.lines[0].words[1].text)
        assertEquals(2, back.lines.size)
    }

    @Test fun elrcToAssToElrcKeepsEveryWordTime() {
        val elrc = """
            [00:12.34]<00:12.34>Hello <00:12.90>darkness <00:13.80>my <00:14.20>old <00:14.60>friend<00:15.20>
            [00:16.00]<00:16.00>I've <00:16.30>come <00:16.60>to <00:16.80>talk <00:17.30>with <00:17.60>you <00:17.90>again<00:18.70>
        """.trimIndent()
        val src = Lyrics(parseLrc(elrc), true, "LRCLIB")
        assertTrue(src.wordSynced)
        val r = AssResolver(AssStore(java.io.File(System.getProperty("java.io.tmpdir"), "khaas-test-unused")))
        val (back, text) = r.viaAss(src, SongKey(7, "Sound of Silence", "S&G", 200_000), AssOrigin.ELRC, 1L)
        assertTrue(AssParser.parse(text) != null)
        assertEquals(src.lines.size, back.lines.size)
        for ((a, b) in src.lines.zip(back.lines)) {
            assertEquals(a.text, b.text); assertTrue(abs(a.timeMs - b.timeMs) <= 10)
            assertEquals(a.words!!.size, b.words!!.size)
            for ((x, y) in a.words!!.zip(b.words!!)) { assertEquals(x.text.trim(), y.text.trim()); assertTrue(abs(x.startMs - y.startMs) <= 10) }
            assertTrue(abs(a.endMs!! - b.endMs!!) <= 10)
        }
        // deterministic and repeatable
        assertEquals(text, r.viaAss(src, SongKey(7, "Sound of Silence", "S&G", 200_000), AssOrigin.ELRC, 1L).second)
        // ASS -> ELRC export, and that file reads back as word-synced lyrics with the same timing
        val exported = lyricsToElrc(AssParser.timeline(AssParser.parse(text)!!).toLyrics("x"))
        val again = Lyrics(parseLrc(exported), true, "x")
        assertTrue(again.wordSynced)
        for ((a, b) in src.lines.zip(again.lines)) for ((x, y) in a.words!!.zip(b.words!!)) assertTrue(abs(x.startMs - y.startMs) <= 10)
    }

    @Test fun lineSyncedLrcIsConvertedToAssWithoutInventingWordTimes() {
        val source = Lyrics(
            listOf(LyricLine(1_000L, "पहला गीत"), LyricLine(4_000L, "ਦੂਜੀ ਲਾਈਨ")),
            true,
            "Embedded"
        )
        val key = SongKey(7, "Tum Hi Ho", "Arijit Singh", 240_000L)
        val store = AssStore(java.io.File(System.getProperty("java.io.tmpdir"), "khaas-lrc-ass-${System.nanoTime()}"))
        val resolved = AssResolver(store, now = { 123L }).resolve(
            LyricsPack(linkedMapOf(LyricsKind.EMBEDDED to source)), key,
            whisperAllowed = false, onlineChecked = true
        )
        val converted = resolved.pack.variants[LyricsKind.EMBEDDED]
        assertTrue(converted != null)
        assertTrue(converted!!.synced)
        assertFalse(converted.wordSynced)
        assertEquals(source.lines.map { it.text }, converted.lines.map { it.text })
        assertEquals(source.lines.map { it.timeMs }, converted.lines.map { it.timeMs })
        assertTrue(converted.lines.all { it.words == null })

        val ass = AssWriter.write(AssBuilder.build(
            LyricsTimeline.fromLyrics(source, key.durMs),
            AssMeta(key.id, key.title, key.artist, key.durMs, AssOrigin.LRC.tag,
                source.source, "", LyricsHash.of(source), createdMs = 123L)
        ))
        val parsed = AssParser.timeline(AssParser.parse(ass)!!)
        assertFalse(parsed.hasWords)
        assertEquals(source.lines.map { it.timeMs }, parsed.lines.map { it.startMs })
        assertEquals(source.lines.map { it.text }, parsed.lines.map { it.text })
        store.delete(key.id)
    }

    @Test fun invalidFilesAreRejected() {
        assertNull(AssParser.parse("not an ass file"))
        assertNull(AssParser.parse("[Script Info]\nScriptType: v3.00\n[Events]\nFormat: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\nDialogue: 0,0:00:01.00,0:00:02.00,D,,0,0,0,,hi\n"))
        assertNull(AssParser.parse("[Script Info]\nScriptType: v4.00+\n[Events]\nFormat: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\n"))
    }

    @Test fun positionAndAnimationOptions() {
        val line = TlLine(1000, 0, "Hi", listOf(w(1000, 1500, "Hi")))
        val t = AssBuilder.lineText(line, AssOptions(linePos = 960 to 900, popScalePercent = 120))
        assertTrue(t, t.contains("\\pos(960,900)") && t.contains("\\an2") && t.contains("\\t(0,180,\\fscx100\\fscy100)") && t.contains("\\fscx120"))
        assertTrue(AssBuilder.lineText(line, AssOptions(sweep = false, fadeInMs = 0, fadeOutMs = 0)).startsWith("{\\k50}Hi"))
    }

    @Test fun timelineLookupsAreIndexedAndExact() {
        val l = tl(TlLine(1000, 0, "a b", listOf(w(1000, 1400, "a "), w(1500, 2000, "b"))), TlLine(5000, 0, "c", listOf(w(5000, 5400, "c"))))
        assertEquals(-1, l.lineAt(500)); assertEquals(0, l.lineAt(1000)); assertEquals(0, l.lineAt(4999)); assertEquals(1, l.lineAt(5000)); assertEquals(1, l.lineAt(99_999))
        assertEquals(-1, l.wordAt(0, 900)); assertEquals(0, l.wordAt(0, 1450)); assertEquals(1, l.wordAt(0, 1500))
        assertEquals(0f, l.wordFill(0, 0, 900), 0f); assertEquals(0.5f, l.wordFill(0, 0, 1200), 0.01f); assertEquals(1f, l.wordFill(0, 0, 3000), 0f)
    }

    @Test fun oneTimelineGivesTheSameAnswerWhateverIsPlaying() {
        // main player, Stems (vocals, instrumental) and Reels all ask the same timeline with the same song clock
        val l = tl(TlLine(1000, 0, "a b", listOf(w(1000, 1400, "a "), w(1500, 2000, "b"))))
        val asked = listOf("main", "stem-vocals", "stem-instrumental", "reel").map { _ -> (0..3000 step 100).map { p -> l.lineAt(p.toLong()) to l.wordAt(0, p.toLong()) } }
        assertTrue(asked.all { it == asked[0] })
    }

    @Test fun lyricsRoundTripKeepsWhatReelsRead() {
        val src = Lyrics(listOf(LyricLine(1000, "a b", null, listOf(LyricWord(1000, "a ", 1400), LyricWord(1500, "b", 2000)), 2000), LyricLine(5000, "plain line")), true, "X")
        val back = LyricsTimeline.fromLyrics(src, 10_000).toLyrics("X")
        assertEquals(2, back.lines.size)
        assertEquals(listOf(1000L, 1500L), back.lines[0].words!!.map { it.startMs })
        assertEquals(listOf(1400L, 2000L), back.lines[0].words!!.map { it.endMs })
        assertNull(back.lines[1].words)
    }
}
