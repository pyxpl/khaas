package com.khaas.player.lyrics

import java.io.File

/**
 * One measured alignment run. The Android side appends it to filesDir/whisper_bench.csv (pull it with
 * `adb shell run-as <package> cat files/whisper_bench.csv`) so real load time, processing time, memory and accuracy figures
 * on real phones and real songs can be collected without a debugger. Pure formatting here, so it is unit-tested on the host.
 */
data class BenchRecord(
    val atMs: Long, val model: String, val language: String, val audioMs: Long,
    val elapsedMs: Long, val windowsSent: Int, val windowsSkipped: Int, val heardWords: Int,
    val linesTotal: Int, val linesTimed: Int, val confidence: Int, val accepted: Boolean,
    val usedStem: Boolean, val threads: Int, val powerSaver: Boolean, val pssMb: Int, val auto: Boolean
) {
    /** elapsed / audio: below 1.0 is faster than real time. */
    val realtimeFactor: Double get() = if (audioMs > 0) elapsedMs.toDouble() / audioMs else 0.0
}

object WhisperBench {
    const val FILE_NAME = "whisper_bench.csv"
    const val MAX_LINES = 300
    val HEADER = "at_ms,model,lang,audio_ms,elapsed_ms,rtf,windows_sent,windows_skipped,heard_words,lines_total,lines_timed,confidence,accepted,stem,threads,power_saver,pss_mb,auto"

    fun line(r: BenchRecord): String = listOf(
        r.atMs, r.model, r.language, r.audioMs, r.elapsedMs, "%.3f".format(java.util.Locale.ROOT, r.realtimeFactor), r.windowsSent, r.windowsSkipped,
        r.heardWords, r.linesTotal, r.linesTimed, r.confidence, r.accepted, r.usedStem, r.threads, r.powerSaver, r.pssMb, r.auto
    ).joinToString(",") { it.toString().replace(',', ';').replace('\n', ' ') }

    /** Appends one record, keeping the file bounded. Never throws: a benchmark must not break an alignment. */
    fun append(file: File, r: BenchRecord) {
        runCatching {
            val old = if (file.isFile) file.readLines().drop(1) else emptyList()
            val keep = (old + line(r)).takeLast(MAX_LINES)
            file.writeText((listOf(HEADER) + keep).joinToString("\n") + "\n")
        }
    }
}
