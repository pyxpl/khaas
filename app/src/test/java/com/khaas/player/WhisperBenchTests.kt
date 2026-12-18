package com.khaas.player

import com.khaas.player.lyrics.*
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class WhisperBenchTests {
    private fun rec(at: Long, elapsed: Long = 30_000, audio: Long = 120_000) = BenchRecord(at, "ggml-tiny.bin", "hi, with comma", audio, elapsed, 5, 0, 220, 30, 28, 93, true, false, 3, false, 410, false)

    @Test fun realtimeFactorIsElapsedOverAudio() {
        assertEquals(0.25, rec(1).realtimeFactor, 1e-9)
        assertEquals(0.0, rec(1, audio = 0).realtimeFactor, 0.0)
    }

    @Test fun csvLineMatchesTheHeaderAndNeverBreaksOnCommas() {
        val cols = WhisperBench.HEADER.split(',').size
        assertEquals(cols, WhisperBench.line(rec(1)).split(',').size)
        assertTrue(WhisperBench.line(rec(1)).contains("hi; with comma"))
        assertTrue(WhisperBench.line(rec(1)).contains(",0.250,"))
    }

    @Test fun fileIsBoundedAndKeepsTheNewestRuns() {
        val f = Files.createTempDirectory("bench").toFile().resolve(WhisperBench.FILE_NAME)
        for (i in 1..(WhisperBench.MAX_LINES + 25)) WhisperBench.append(f, rec(i.toLong()))
        val lines = f.readLines()
        assertEquals(WhisperBench.HEADER, lines.first())
        assertEquals(WhisperBench.MAX_LINES + 1, lines.size)
        assertTrue(lines.last().startsWith("${WhisperBench.MAX_LINES + 25},"))
        assertTrue(lines[1].startsWith("26,"))
    }

    @Test fun anUnwritablePathIsIgnored() = WhisperBench.append(java.io.File("/proc/definitely/not/here.csv"), rec(1))

    @Test fun memoryTrimRule() {
        assertFalse(WhisperMemory.shouldRelease(5, inUse = false))
        assertTrue(WhisperMemory.shouldRelease(WhisperMemory.TRIM_MEMORY_RUNNING_LOW, inUse = false))
        assertTrue(WhisperMemory.shouldRelease(40, inUse = false))
        assertFalse("never frees a context that is transcribing", WhisperMemory.shouldRelease(80, inUse = true))
    }
}
