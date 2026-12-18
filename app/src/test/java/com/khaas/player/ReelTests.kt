package com.khaas.player

import com.khaas.player.lyrics.LyricLine
import com.khaas.player.lyrics.LyricWord
import com.khaas.player.lyrics.Lyrics
import com.khaas.player.lyrics.LyricsTimeline
import com.khaas.player.lyrics.ASS_GEN_VERSION
import com.khaas.player.lyrics.AssWriter
import com.khaas.player.lyrics.AssParser
import com.khaas.player.lyrics.AssOptions
import com.khaas.player.lyrics.AssMeta
import com.khaas.player.lyrics.AssBuilder
import com.khaas.player.reel.Beat
import com.khaas.player.reel.Col
import com.khaas.player.reel.Ease
import com.khaas.player.reel.FramePacer
import com.khaas.player.reel.ReelText
import com.khaas.player.reel.ReelTimeline
import com.khaas.player.reel.Rng
import org.junit.Assert.*
import org.junit.Test

class ReelTests {
    private fun lyr(vararg l: LyricLine, synced: Boolean = true) = Lyrics(l.toList(), synced, "test")
    private fun ln(t: Long, s: String, words: List<LyricWord>? = null, end: Long? = null) = LyricLine(t, s, null, words, end)

    @Test fun framePacerKeepsRequestedRateOnNonIntegerRefreshRatios() {
        fun count(displayHz: Int, targetHz: Int, frames: Int): Int {
            val pacer = FramePacer()
            return (0 until frames).count { pacer.shouldRender(displayHz, targetHz) }
        }
        assertEquals(60, count(90, 60, 90))
        assertEquals(45, count(90, 45, 90))
        assertEquals(90, count(120, 90, 120))
        assertEquals(60, count(120, 60, 120))
        assertEquals(60, count(60, 60, 60))
    }

    @Test fun framePacerAdaptsWhenRefreshBoostChangesDisplayMode() {
        val pacer = FramePacer()
        assertEquals(60, (0 until 90).count { pacer.shouldRender(90, 60) })
        // RefreshBoost returns to 60 Hz; every new vsync should now render at a 60 Hz target.
        assertEquals(60, (0 until 60).count { pacer.shouldRender(60, 60) })
    }

    @Test fun tokensSplitOnWhitespaceAndKeepLatinWordsWhole() {
        val t = ReelText.tokens("  hello   brave new world ")
        assertEquals(listOf("hello", "brave", "new", "world"), t.map { it.text })
        assertTrue(t.none { it.glue })
    }

    @Test fun cjkIsLaidOutCharacterByCharacter() {
        val t = ReelText.tokens("君の名は")
        assertEquals(4, t.size)
        assertFalse(t[0].glue)
        assertTrue(t[1].glue && t[2].glue && t[3].glue)
    }

    @Test fun complexScriptsAreDetected() {
        assertTrue(ReelText.isComplex("नमस्ते"))
        assertTrue(ReelText.isComplex("مرحبا"))
        assertFalse(ReelText.isComplex("hello"))
        assertFalse(ReelText.isComplex("君の名は"))
    }

    @Test fun timelineUsesRealLineTimesAndSkipsBlankLines() {
        val tl = ReelTimeline.build(lyr(ln(1000, "one"), ln(3000, ""), ln(5000, "two"), ln(9000, "three")))
        assertEquals(3, tl.beats.size)
        assertEquals(listOf(1000L, 5000L, 9000L), tl.beats.map { it.startMs })
        assertEquals(3000L, tl.beats[0].holdEndMs)      // the blank line ends it
        assertEquals(5000L, tl.beats[0].nextStartMs)    // but the next lyric is still "two"
        assertEquals(9000L, tl.beats[1].holdEndMs)
        assertEquals(listOf("two", "three"), tl.beats[0].after.drop(0).take(2).let { listOf(it[0], it[1]) })
    }

    @Test fun indexAtFindsTheLastStartedLine() {
        val tl = ReelTimeline.build(lyr(ln(1000, "a"), ln(2000, "b"), ln(3000, "c")))
        assertEquals(-1, tl.indexAt(999))
        assertEquals(0, tl.indexAt(1000))
        assertEquals(1, tl.indexAt(2999))
        assertEquals(2, tl.indexAt(99999))
    }

    @Test fun lastLineHoldIsBounded() {
        val tl = ReelTimeline.build(lyr(ln(0, "only line here")))
        val d = tl.beats[0].durMs
        assertTrue(d in 2500L..7000L)
    }

    @Test fun elrcEndTimeShortensTheHold() {
        val tl = ReelTimeline.build(lyr(ln(0, "hi there", end = 1000), ln(20000, "next")))
        assertEquals(1400L, tl.beats[0].holdEndMs)
    }

    @Test fun wordTimingsOnlyWhenTheyMatchTheVisibleWords() {
        val ok = ln(0, "la la la", listOf(LyricWord(0, "la"), LyricWord(400, "la"), LyricWord(800, "la", 1100)))
        val bad = ln(5000, "la la la", listOf(LyricWord(5000, "la")))
        val tl = ReelTimeline.build(lyr(ok, bad, ln(9000, "end")))
        assertNotNull(tl.beats[0].words)
        assertEquals(400L, tl.beats[0].words!![1].startMs)
        assertNull(tl.beats[1].words)   // never invents word times
    }

    @Test fun repeatedLinesAreChorusVariants() {
        val tl = ReelTimeline.build(lyr(ln(0, "Oh, oh!"), ln(3000, "verse"), ln(6000, "oh oh"), ln(9000, "x")))
        assertEquals(2, tl.beats[0].repeats)
        assertEquals(0, tl.beats[0].variant)
        assertEquals(1, tl.beats[2].variant)
        assertTrue(tl.beats[0].chorus)
        assertFalse(tl.beats[1].chorus)
    }

    @Test fun lineKindFollowsLength() {
        val tl = ReelTimeline.build(lyr(
            ln(0, "Run"), ln(2000, "hold me close"), ln(4000, "we were walking down the old road tonight again"),
            ln(6000, "a very long line of words that keeps going and going well past any normal lyric length for sure yes")
        ))
        assertEquals(Beat.Kind.WORD, tl.beats[0].kind)
        assertEquals(Beat.Kind.SHORT, tl.beats[1].kind)
        assertEquals(Beat.Kind.NORMAL, tl.beats[2].kind)
        assertEquals(Beat.Kind.LONG, tl.beats[3].kind)
    }

    @Test fun energyStaysInRangeAndShoutsAreStronger() {
        val tl = ReelTimeline.build(lyr(ln(0, "we are LOUD!"), ln(5000, "(softly...)"), ln(9000, "x")))
        tl.beats.forEach { assertTrue(it.energy in 0f..1f) }
        assertTrue(tl.beats[0].energy > tl.beats[1].energy)
        assertTrue(tl.beats[0].speed > tl.beats[1].speed)
    }

    @Test fun neighbourLinesAreProvidedForCurrentAndNextPresentation() {
        val tl = ReelTimeline.build(lyr(ln(0, "a"), ln(1000, "b"), ln(2000, "c"), ln(3000, "d"), ln(4000, "e")))
        val b = tl.beats[2]
        assertEquals(listOf("a", "b"), b.before)
        assertEquals("d", b.nextText)
        assertEquals(listOf("d", "e"), b.after)
        assertNull(tl.beats[4].nextText)
    }


    @Test fun reelTimelineConsumesWordTimesFromTheCanonicalAssDocument() {
        val original = lyr(
            ln(1000, "hello world", listOf(
                LyricWord(1000, "hello ", 1450),
                LyricWord(1500, "world", 2050)
            ), end = 2300),
            ln(2300, ""), // silent section marker must survive the ASS round-trip
            ln(3000, "next line")
        )
        val key = com.khaas.player.lyrics.SongKey(7L, "Track", "Artist", 10_000L)
        val meta = AssMeta(
            songId = key.id, title = key.title, artist = key.artist, durationMs = key.durMs,
            origin = "ELRC", provider = "Test", lang = "en",
            textHash = com.khaas.player.lyrics.LyricsHash.of(original), gen = ASS_GEN_VERSION
        )
        val canonical = LyricsTimeline.fromLyrics(original, key.durMs)
        val text = AssWriter.write(AssBuilder.build(canonical, meta, AssOptions()))
        val parsed = AssParser.parse(text) ?: error("ASS output did not parse")
        val assTimeline = AssParser.timeline(parsed)
        val reel = ReelTimeline.build(assTimeline, "ELRC")

        assertEquals(2, reel.beats.size)
        assertEquals(2300L, reel.beats[0].holdEndMs) // the blank marker preserves the intentional pause
        assertNotNull(reel.beats[0].words)
        assertEquals(1000L, reel.beats[0].words!![0].startMs)
        assertEquals(1500L, reel.beats[0].words!![1].startMs)
        assertEquals(2050L, reel.beats[0].words!![1].endMs)
        assertFalse(reel.beats[0].estimated)
    }

    @Test fun timelinesGetDistinctIds() {
        val a = ReelTimeline.build(lyr(ln(0, "a")))
        val b = ReelTimeline.build(lyr(ln(0, "a")))
        assertNotEquals(a.id, b.id)
    }

    @Test fun easingEndpoints() {
        listOf<(Float) -> Float>({ Ease.outCubic(it) }, { Ease.inOutCubic(it) }, { Ease.outExpo(it) }, { Ease.outBack(it) }, { Ease.outElastic(it) }, { Ease.inOutSine(it) }, { Ease.outQuad(it) })
            .forEach { f -> assertEquals(0f, f(0f), 1e-4f); assertEquals(1f, f(1f), 1e-3f) }
        assertTrue(Ease.outBack(0.8f) > 1f)           // overshoots then settles
        assertEquals(0.5f, Ease.seg(5f, 0f, 10f), 1e-5f)
        assertEquals(1f, Ease.hit(0f, 100f), 1e-5f)
        assertEquals(0f, Ease.hit(100f, 100f), 1e-5f)
    }

    @Test fun noiseIsDeterministicAndInRange() {
        for (i in 0 until 200) {
            val v = Rng.f(42, i)
            assertTrue(v >= 0f && v < 1f)
            assertEquals(v, Rng.f(42, i), 0f)
            assertTrue(Rng.s(7, i) in -1f..1f)
        }
        assertNotEquals(Rng.f(1, 1), Rng.f(2, 1))
    }

    @Test fun colourHelpers() {
        assertEquals(0xFF808080.toInt(), Col.mix(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0.5f))
        assertEquals(0x80, Col.a(Col.withAlpha(0xFF123456.toInt(), 0.5f)))
        val grey = Col.adjust(0xFF808080.toInt(), 48f, 0.5f, 1f, 0.85f, 1f)
        val r = (grey shr 16) and 255; val g = (grey shr 8) and 255; val b = grey and 255
        assertTrue("a grey accent must stay grey", r == g && g == b)
        val blue = Col.adjust(0xFF3060FF.toInt(), 0f, 0.55f, 1f, 0.92f, 1f)
        assertTrue((blue and 255) > ((blue shr 16) and 255))
        assertEquals(0xFF, blue ushr 24)
    }
}
