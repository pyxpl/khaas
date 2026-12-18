package com.khaas.player

import com.khaas.player.games.PulseBeatmapGenerator
import com.khaas.player.games.PulseDifficulty
import com.khaas.player.games.PulseNoteKind
import com.khaas.player.games.PulseBeatmap
import com.khaas.player.games.PulseNoteSpec
import com.khaas.player.games.PulseBeatmapCache
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class PulseBeatmapTests {
    @Test fun detectsSynthetic120BpmPulseTrain() {
        val hop = 10
        val db = FloatArray(30_000) { -48f }
        for (frame in 20 until db.size step 50) {
            db[frame] = -8f
            if (frame + 1 < db.size) db[frame + 1] = -18f
            if (frame + 2 < db.size) db[frame + 2] = -30f
        }
        val map = PulseBeatmapGenerator.generate(db, hop, 0L, 60_000L, PulseDifficulty.GROOVE)
        assertTrue("BPM should be close to 120, got ${map.bpm}", kotlin.math.abs(map.bpm - 120) <= 4)
        assertTrue("Beatmap should contain playable notes", map.notes.size >= 80)
        assertTrue("All lanes should be valid", map.notes.all { it.lane in 0..3 })
    }

    @Test fun beatmapCacheRoundTripsAndUsesVersionedFileName() {
        val directory = File(System.getProperty("java.io.tmpdir"), "khaas-pulse-test-${System.nanoTime()}")
        val file = PulseBeatmapCache.file(directory, 42L, 123_456L, PulseDifficulty.RUSH)
        val original = PulseBeatmap(123, 75L, listOf(
            PulseNoteSpec(500L, 0),
            PulseNoteSpec(1_000L, 1, PulseNoteKind.HOLD, 320L, 1),
            PulseNoteSpec(1_500L, 2, PulseNoteKind.DOUBLE, pairLane = 0)
        ))
        PulseBeatmapCache.write(file, original)
        assertTrue(file.exists())
        assertTrue(PulseBeatmapCache.read(file) == original)
        directory.deleteRecursively()
    }

    @Test fun rushCanGenerateSpecialNotesWithoutInvalidDurations() {
        val db = FloatArray(12_000) { i -> if (i % 50 < 3) -10f else -42f }
        val map = PulseBeatmapGenerator.generate(db, 10, 0L, 120_000L, PulseDifficulty.RUSH)
        assertTrue(map.notes.isNotEmpty())
        assertTrue(map.notes.all { it.durationMs >= 0L && it.endLane in 0..3 })
        assertTrue(map.notes.any { it.kind == PulseNoteKind.HOLD || it.kind == PulseNoteKind.SLIDE || it.kind == PulseNoteKind.DOUBLE })
    }
    @Test fun fallbackGridRemainsPlayableWithoutDecoderFeatures() {
        val map = PulseBeatmapGenerator.fallback(45_000L, PulseDifficulty.RUSH)
        assertTrue(map.bpm == 110)
        assertTrue(map.notes.isNotEmpty())
        assertTrue(map.notes.all { it.timeMs in 0L until 45_000L && it.lane in 0..3 })
        assertTrue(map.notes.any { it.kind == PulseNoteKind.HOLD || it.kind == PulseNoteKind.SLIDE || it.kind == PulseNoteKind.DOUBLE })
    }


    @Test fun generatedTilesNeverOverlapInTheSameLane() {
        for (difficulty in PulseDifficulty.values()) {
            val db = FloatArray(12_000) { i -> if (i % 40 < 3) -10f else -42f }
            val map = PulseBeatmapGenerator.generate(db, 10, 0L, 120_000L, difficulty)
            for (lane in 0..3) {
                val inLane = map.notes.filter { it.lane == lane || (it.kind == PulseNoteKind.SLIDE && it.endLane == lane) }
                    .sortedBy { it.timeMs }
                inLane.zipWithNext().forEach { (a, b) ->
                    assertTrue(
                        "overlap in lane $lane ($difficulty): ${a.timeMs}+${a.durationMs} vs ${b.timeMs}",
                        b.timeMs - (a.timeMs + a.durationMs) >= PulseBeatmapGenerator.LANE_CLEARANCE_MS
                    )
                }
            }
        }
    }

    @Test fun separateKeepsDoublesInDifferentLanesAndDropsUnplaceable() {
        val raw = listOf(
            PulseNoteSpec(1_000L, 1), PulseNoteSpec(1_000L, 1, PulseNoteKind.DOUBLE),
            PulseNoteSpec(1_050L, 1), PulseNoteSpec(1_100L, 1, PulseNoteKind.HOLD, 600L)
        )
        val out = PulseBeatmapGenerator.separate(raw)
        val atOnce = out.filter { it.timeMs == 1_000L }
        assertTrue(atOnce.size == 2 && atOnce[0].lane != atOnce[1].lane)
        assertTrue(out.all { it.lane in 0..3 })
    }

    @Test fun beatGridDoesNotDriftOverLongSongs() {
        // 123.4 BPM pulse train for 4 minutes; last notes must still sit on the beat.
        val beat = 60_000.0 / 123.4
        val db = FloatArray(24_000) { -48f }
        var t = 100.0
        while (t < 239_000) { val f = (t / 10).toInt(); db[f] = -8f; db[f + 1] = -18f; db[f + 2] = -30f; t += beat }
        val map = PulseBeatmapGenerator.generate(db, 10, 0L, 240_000L, PulseDifficulty.CHILL)
        val last = map.notes.last()
        val nearest = Math.round((last.timeMs - 100.0) / beat) * beat + 100.0
        assertTrue("drifted ${kotlin.math.abs(last.timeMs - nearest)} ms", kotlin.math.abs(last.timeMs - nearest) < 45.0)
    }
}
