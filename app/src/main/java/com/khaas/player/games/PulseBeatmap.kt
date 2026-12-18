package com.khaas.player.games

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** Difficulty controls subdivision density and the optional mechanics in the generated beatmap. */
enum class PulseDifficulty(val label: String, val subdivisions: Int, val minimumGapMs: Long) {
    CHILL("Chill", 1, 260L), GROOVE("Groove", 2, 190L), RUSH("Rush", 2, 165L)
}

enum class PulseNoteKind { TAP, HOLD, SLIDE, DOUBLE }

data class PulseNoteSpec(
    val timeMs: Long,
    val lane: Int,
    val kind: PulseNoteKind = PulseNoteKind.TAP,
    val durationMs: Long = 0L,
    val endLane: Int = lane,
    val pairLane: Int = -1
)

data class PulseBeatmap(val bpm: Int, val offsetMs: Long, val notes: List<PulseNoteSpec>)

/**
 * Builds a playable grid from the cached 10 ms voice-band envelope. It combines onset strength with
 * tempo autocorrelation and phase fitting; it deliberately does not equate every loudness jump to a note.
 */
object PulseBeatmapGenerator {
    /** Deterministic practice grid used only when the device codec cannot analyse a local track. */
    fun fallback(durationMs: Long, difficulty: PulseDifficulty): PulseBeatmap {
        val bpm = 110
        val beatMs = 60_000L / bpm
        val notes = ArrayList<PulseNoteSpec>()
        var time = beatMs
        var beat = 0
        while (time < durationMs && notes.size < 100_000) {
            val lane = laneFor(beat)
            val kind = when {
                difficulty == PulseDifficulty.RUSH && beat % 8 == 6 -> PulseNoteKind.SLIDE
                difficulty != PulseDifficulty.CHILL && beat % 8 == 2 -> PulseNoteKind.HOLD
                difficulty == PulseDifficulty.RUSH && beat % 8 == 4 -> PulseNoteKind.DOUBLE
                else -> PulseNoteKind.TAP
            }
            val duration = when (kind) {
                PulseNoteKind.HOLD -> (beatMs * 0.8).toLong()
                PulseNoteKind.SLIDE -> (beatMs * 0.7).toLong()
                else -> 0L
            }
            val endLane = if (kind == PulseNoteKind.SLIDE) (lane + 1) % 4 else lane
            notes += PulseNoteSpec(time, lane, kind, duration, endLane)
            if (kind == PulseNoteKind.DOUBLE) notes += PulseNoteSpec(time, (lane + 2) % 4, PulseNoteKind.DOUBLE)
            time += beatMs
            beat++
        }
        return PulseBeatmap(bpm, 0L, separate(notes))
    }

    /** Same-lane clearance (ms) between the end of one tile and the start of the next, so tiles never overlap on screen. */
    const val LANE_CLEARANCE_MS = 300L

    /**
     * Guarantees that no two tiles share a lane closer than [LANE_CLEARANCE_MS], that a slide/hold reserves
     * its lanes for its whole length, and that paired (double) notes always sit in different lanes.
     * Notes that cannot be placed without overlapping are dropped rather than drawn on top of each other.
     */
    fun separate(input: List<PulseNoteSpec>): List<PulseNoteSpec> {
        val sorted = input.sortedWith(compareBy<PulseNoteSpec> { it.timeMs }.thenBy { if (it.kind == PulseNoteKind.DOUBLE) 1 else 0 })
        val freeAt = LongArray(4) { Long.MIN_VALUE / 4 }
        val out = ArrayList<PulseNoteSpec>(sorted.size)
        fun isFree(lane: Int, at: Long) = at - freeAt[lane] >= LANE_CLEARANCE_MS
        for (note in sorted) {
            val at = note.timeMs
            val order = (0..3).map { (note.lane + it) % 4 }
            val lane = order.firstOrNull { isFree(it, at) } ?: continue
            var kind = note.kind
            var duration = note.durationMs
            var endLane = lane
            if (kind == PulseNoteKind.SLIDE) {
                val target = (1..3).map { (note.endLane.coerceIn(0, 3) + it - 1) % 4 }
                    .firstOrNull { it != lane && isFree(it, at) }
                if (target == null) { kind = PulseNoteKind.TAP; duration = 0L } else endLane = target
            }
            val end = at + duration
            freeAt[lane] = end
            if (kind == PulseNoteKind.SLIDE) freeAt[endLane] = end
            out += PulseNoteSpec(at, lane, kind, duration, endLane, note.pairLane)
        }
        return out
    }

    fun generate(
        db: FloatArray,
        hopMs: Int,
        fromMs: Long,
        toMs: Long,
        difficulty: PulseDifficulty
    ): PulseBeatmap {
        if (db.size < 20 || hopMs <= 0 || toMs <= fromMs) return PulseBeatmap(110, fromMs, emptyList())

        val smooth = FloatArray(db.size)
        for (i in db.indices) {
            smooth[i] = (db[max(0, i - 1)] + db[i] * 2f + db[min(db.lastIndex, i + 1)]) * 0.25f
        }
        val onset = FloatArray(db.size)
        for (i in 3 until db.size) onset[i] = max(0f, smooth[i] - smooth[i - 3])

        val fromFrame = (fromMs / hopMs).toInt().coerceIn(0, db.lastIndex)
        val toFrame = (toMs / hopMs).toInt().coerceIn(fromFrame + 1, db.size)
        val coarseBpm = estimateBpm(onset, fromFrame, toFrame, hopMs)
        val (beatMs, phaseMs) = refineGrid(onset, fromFrame, toFrame, hopMs, coarseBpm)
        val bpm = (60_000.0 / beatMs).toInt().coerceIn(70, 180)
        val meanOnset = onset.copyOfRange(fromFrame, toFrame).average().toFloat()
        val strongThreshold = max(0.8f, meanOnset * 1.45f)

        val result = ArrayList<PulseNoteSpec>()
        var lastTime = Long.MIN_VALUE / 2
        var beatIndex = 0
        val firstBeat = ceil((fromMs - phaseMs) / beatMs).toLong().coerceAtLeast(0L)
        var gridTime = (phaseMs + firstBeat * beatMs).toLong()
        while (gridTime < toMs) {
            val candidates = ArrayList<Pair<Long, Int>>()
            candidates += gridTime to 0
            if (difficulty.subdivisions > 1) {
                val offBeat = gridTime + (beatMs / 2.0).toLong()
                if (offBeat < toMs && peakNear(onset, (offBeat / hopMs).toInt(), 7) >= strongThreshold) {
                    candidates += offBeat to 1
                }
            }

            for ((at, subdivision) in candidates) {
                if (at !in fromMs until toMs || at - lastTime < difficulty.minimumGapMs) continue
                val frame = (at / hopMs).toInt()
                val strength = peakNear(onset, frame, 7)
                val lane = laneFor(beatIndex + subdivision)
                val canAddSpecial = subdivision == 0 && beatIndex % 8 in 2..6 && strength >= strongThreshold
                val kind = when {
                    difficulty == PulseDifficulty.RUSH && canAddSpecial && beatIndex % 8 == 6 -> PulseNoteKind.SLIDE
                    difficulty != PulseDifficulty.CHILL && canAddSpecial && beatIndex % 8 == 3 -> PulseNoteKind.HOLD
                    else -> PulseNoteKind.TAP
                }
                val duration = when (kind) {
                    PulseNoteKind.HOLD -> (beatMs * 0.82).toLong().coerceIn(260L, 900L)
                    PulseNoteKind.SLIDE -> (beatMs * 0.72).toLong().coerceIn(220L, 700L)
                    else -> 0L
                }
                val endLane = if (kind == PulseNoteKind.SLIDE) (lane + 1 + (beatIndex % 2)) % 4 else lane
                val pairLane = if (difficulty == PulseDifficulty.RUSH && subdivision == 0 && beatIndex % 8 == 4 && strength >= strongThreshold * 1.25f) (lane + 2) % 4 else -1
                result += PulseNoteSpec(at, lane, kind, duration, endLane, pairLane)
                if (pairLane >= 0) result += PulseNoteSpec(at, pairLane, PulseNoteKind.DOUBLE)
                lastTime = at
            }
            beatIndex++
            // Multiply instead of accumulating a truncated beat length: no timing drift over a full song.
            gridTime = (phaseMs + (firstBeat + beatIndex) * beatMs).toLong()
        }

        // Extremely quiet or unusual recordings still get a modest, playable beat grid.
        if (result.isEmpty()) {
            var i = 0
            while (fromMs + 500L + (i * beatMs).toLong() < toMs) {
                result += PulseNoteSpec(fromMs + 500L + (i * beatMs).toLong(), laneFor(i))
                i++
            }
        }
        return PulseBeatmap(bpm, phaseMs.toLong().coerceAtLeast(0L), separate(result))
    }

    private fun estimateBpm(onset: FloatArray, from: Int, to: Int, hopMs: Int): Int {
        val minLag = max(2, (60_000.0 / 180.0 / hopMs).toInt())
        val maxLag = max(minLag + 1, (60_000.0 / 70.0 / hopMs).toInt())
        val mean = onset.copyOfRange(from, to).average().toFloat()
        var bestLag = (60_000.0 / 110.0 / hopMs).toInt()
        var bestScore = Double.NEGATIVE_INFINITY
        for (lag in minLag..min(maxLag, (to - from) / 2)) {
            var dot = 0.0
            var left = 0.0
            var right = 0.0
            var i = from + lag
            while (i < to) {
                val a = (onset[i] - mean).toDouble()
                val b = (onset[i - lag] - mean).toDouble()
                dot += a * b
                left += a * a
                right += b * b
                i++
            }
            val score = if (left > 1e-8 && right > 1e-8) dot / kotlin.math.sqrt(left * right) else 0.0
            if (score > bestScore) { bestScore = score; bestLag = lag }
        }
        return (60_000.0 / (bestLag * hopMs)).toInt().coerceIn(70, 180)
    }

    /** Fine-tunes tempo in 0.1 BPM steps (10 ms autocorrelation lags are far too coarse over a whole song). */
    private fun refineGrid(onset: FloatArray, from: Int, to: Int, hopMs: Int, coarseBpm: Int): Pair<Double, Double> {
        var bestBeat = 60_000.0 / coarseBpm
        var bestPhase = 0.0
        var bestScore = Double.NEGATIVE_INFINITY
        var bpm = max(70.0, coarseBpm - 3.0)
        val maxBpm = min(180.0, coarseBpm + 3.0)
        while (bpm <= maxBpm + 1e-6) {
            val beat = 60_000.0 / bpm
            val (phase, score) = estimatePhase(onset, from, to, hopMs, beat)
            if (score > bestScore) { bestScore = score; bestBeat = beat; bestPhase = phase }
            bpm += 0.1
        }
        return bestBeat to bestPhase
    }

    private fun estimatePhase(onset: FloatArray, from: Int, to: Int, hopMs: Int, beatMs: Double): Pair<Double, Double> {
        var bestPhase = 0.0
        var bestScore = Double.NEGATIVE_INFINITY
        var phase = 0.0
        val endMs = to.toLong() * hopMs
        while (phase < beatMs) {
            var score = 0.0
            var count = 0
            var t = phase
            while (t < endMs) {
                if (t >= from.toLong() * hopMs) {
                    score += peakNear(onset, (t / hopMs).toInt(), 3)
                    count++
                }
                t += beatMs
            }
            val normalized = if (count > 0) score / count else 0.0
            if (normalized > bestScore) { bestScore = normalized; bestPhase = phase }
            phase += hopMs.toDouble()
        }
        return bestPhase to bestScore
    }

    private fun peakNear(values: FloatArray, center: Int, radius: Int): Float {
        var best = 0f
        for (i in max(0, center - radius)..min(values.lastIndex, center + radius)) best = max(best, values[i])
        return best
    }

    private val LANE_PATTERN = intArrayOf(0, 2, 1, 3, 1, 2, 0, 3)
    private fun laneFor(index: Int): Int = LANE_PATTERN[Math.floorMod(index, LANE_PATTERN.size)]
}

/** Small versioned on-device beatmap cache. Corrupt/old files are ignored and rebuilt. */
internal object PulseBeatmapCache {
    private const val MAGIC = 0x4B50554C // KPUL
    private const val VERSION = 3

    fun file(directory: File, mediaId: Long, durationMs: Long, difficulty: PulseDifficulty): File =
        File(File(directory, "beatmaps"), "${mediaId}_${durationMs / 1000}_${difficulty.name.lowercase()}_v$VERSION.map")

    fun read(file: File): PulseBeatmap? = runCatching {
        DataInputStream(file.inputStream().buffered()).use { input ->
            require(input.readInt() == MAGIC && input.readInt() == VERSION)
            val bpm = input.readInt().coerceIn(70, 180)
            val offset = input.readLong().coerceAtLeast(0L)
            val count = input.readInt().also { require(it in 0..100_000) }
            val notes = ArrayList<PulseNoteSpec>(count)
            repeat(count) {
                val time = input.readLong()
                val lane = input.readUnsignedByte()
                val kind = PulseNoteKind.values().getOrNull(input.readUnsignedByte()) ?: error("Invalid note kind")
                val duration = input.readLong()
                val endLane = input.readUnsignedByte()
                val pairLane = input.readByte().toInt()
                require(lane in 0..3 && endLane in 0..3 && pairLane in -1..3 && duration >= 0L)
                notes += PulseNoteSpec(time, lane, kind, duration, endLane, pairLane)
            }
            PulseBeatmap(bpm, offset, notes)
        }
    }.getOrNull()

    fun write(file: File, beatmap: PulseBeatmap) {
        runCatching {
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, file.name + ".tmp")
            DataOutputStream(temp.outputStream().buffered()).use { output ->
                output.writeInt(MAGIC)
                output.writeInt(VERSION)
                output.writeInt(beatmap.bpm)
                output.writeLong(beatmap.offsetMs)
                output.writeInt(beatmap.notes.size)
                beatmap.notes.forEach { note ->
                    output.writeLong(note.timeMs)
                    output.writeByte(note.lane)
                    output.writeByte(note.kind.ordinal)
                    output.writeLong(note.durationMs)
                    output.writeByte(note.endLane)
                    output.writeByte(note.pairLane)
                }
            }
            if (file.exists()) file.delete()
            temp.renameTo(file)
        }
    }
}
