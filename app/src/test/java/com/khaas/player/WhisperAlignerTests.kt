package com.khaas.player

import com.khaas.player.lyrics.*
import org.junit.Assert.*
import org.junit.Test

/** Pure JVM tests for streaming/window decisions and mapping Whisper output onto known lyric text. */
class WhisperAlignerTests {
    @Test fun slicerKeepsTheFiveSecondStyleOverlap() {
        val windows = ArrayList<Pair<Long, FloatArray>>()
        val slicer = WindowSlicer(rate = 1000, lenMs = 1000, overlapMs = 200) { start, pcm -> windows += start to pcm }
        for (i in 0 until 1800) slicer.add(i.toFloat())
        assertEquals(2, windows.size)
        assertEquals(0L, windows[0].first)
        assertEquals(800L, windows[1].first)
        assertEquals(1000, windows[0].second.size)
        assertEquals(1000, windows[1].second.size)
        assertEquals(800f, windows[1].second[0], 0.001f)
    }

    @Test fun slicerEmitsLastWindowOnlyWhenItAddsOneSecond() {
        val starts = ArrayList<Long>()
        val slicer = WindowSlicer(rate = 1000, lenMs = 1000, overlapMs = 200) { start, _ -> starts += start }
        repeat(1600) { slicer.add(0.25f) } // first full window + 600 ms fresh audio
        slicer.finish()
        assertEquals(listOf(0L), starts)

        val slicer2 = WindowSlicer(rate = 1000, lenMs = 1000, overlapMs = 200) { start, _ -> starts += start }
        repeat(2000) { slicer2.add(0.25f) } // second full window at 800 ms
        repeat(1000) { slicer2.add(0.25f) } // final 1 second of new audio
        slicer2.finish()
        assertEquals(listOf(0L, 0L, 800L, 1600L), starts)
    }

    @Test fun silentAudioIsNotSentToTheRecognizer() {
        val lyrics = Lyrics(listOf(LyricLine(0L, "hello world")), true, "LRCLIB")
        val aligner = WhisperAligner(lyrics, 1000L, AsrEngine { _, _, _ -> throw AssertionError("silent windows must not reach Whisper") })
        repeat(16_000) { aligner.feed(0f) }
        val result = aligner.finish()
        assertEquals(0, result.windowsSent)
        assertTrue(result.windowsSkipped > 0)
        assertFalse(result.outcome.accepted)
    }


    @Test fun nativeNoSpeechProbabilityFiltersInstrumentalHallucinations() {
        val chunk = WhisperOut.parse(
            "L\ten\nS\t0\t80\t0.91\t0.99\tI can hear you",
            chunkStartMs = 5_000L,
            chunkEndMs = 13_000L
        )
        assertTrue(chunk.words.isEmpty())
    }

    @Test fun parserMakesWhisperTimestampsAbsoluteAndClampsToTheWindow() {
        val chunk = WhisperOut.parse(
            "L\thi\nS\t10\t1200\t0.02\t0.82\tnamaste",
            chunkStartMs = 20_000L,
            chunkEndMs = 30_000L
        )
        assertEquals("hi", chunk.lang)
        assertEquals(1, chunk.words.size)
        assertEquals(20_100L, chunk.words.single().t0Ms)
        assertEquals(30_000L, chunk.words.single().t1Ms)
    }

    @Test fun malformedOrZeroLengthWordSegmentsAreDiscarded() {
        val chunk = WhisperOut.parse(
            "L\ten\nS\t30\t20\t0.0\t0.9\tbackwards\nS\t2\t2\t0.0\t0.9\tempty",
            chunkStartMs = 0L,
            chunkEndMs = 10_000L
        )
        assertTrue(chunk.words.isEmpty())
    }

    @Test fun veryLowConfidenceRecognitionsCannotCreateAnAlignment() {
        val lyrics = Lyrics(listOf(LyricLine(0L, "hello my little world")), true, "LRCLIB")
        val heard = listOf("hello", "my", "little", "world").mapIndexed { index, text ->
            WWord(text, index * 250L, index * 250L + 200L, 0.001f)
        }
        val result = LyricMatch.align(lyrics, heard, 2_000L)
        assertFalse(result.accepted)
        assertNull(result.lyrics.lines.single().words)
    }

    @Test fun recognizerWordsAreMappedBackToTheOriginalTranscript() {
        val lyrics = Lyrics(listOf(LyricLine(0L, "hello my little world")), true, "LRCLIB")
        val engine = AsrEngine { _, _, _ ->
            listOf(
                "L\ten",
                "S\t0\t18\t0.0\t0.95\thello",
                "S\t20\t32\t0.0\t0.93\tmy",
                "S\t35\t55\t0.0\t0.91\tlittle",
                "S\t58\t82\t0.0\t0.94\tworld"
            ).joinToString("\n")
        }
        val aligner = WhisperAligner(lyrics, 1000L, engine)
        repeat(16_000) { aligner.feed(0.2f) }
        val result = aligner.finish()
        assertEquals(1, result.windowsSent)
        assertTrue(result.outcome.accepted)
        val words = result.outcome.lyrics.lines.single().words!!
        assertEquals(listOf("hello ", "my ", "little ", "world"), words.map { it.text })
        assertTrue(words.zipWithNext().all { (a, b) -> a.startMs < b.startMs && (a.endMs ?: 0L) <= b.startMs })
    }
}
