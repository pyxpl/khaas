package com.khaas.player.lyrics

import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor

/** Reads LRCLIB's open Lyricsfile YAML representation, including word-level timestamps. */
object LyricsfileParser {
    fun parse(raw: String, source: String = "LRCLIB (word-synced)"): Lyrics? = runCatching {
        val yaml = Yaml(SafeConstructor(LoaderOptions()))
        val root = yaml.load<Any?>(raw) as? Map<*, *> ?: return null
        val rawLines = root["lines"] as? List<*> ?: return null
        val lines = rawLines.mapNotNull lineLoop@ { entry ->
            val row = entry as? Map<*, *> ?: return@lineLoop null
            val text = row["text"] as? String ?: return@lineLoop null
            val words = (row["words"] as? List<*>)?.mapNotNull wordLoop@ { rawWord ->
                val word = rawWord as? Map<*, *> ?: return@wordLoop null
                val wordText = word["text"] as? String ?: return@wordLoop null
                val start = (word["start_ms"] as? Number)?.toLong() ?: return@wordLoop null
                val end = (word["end_ms"] as? Number)?.toLong()?.takeIf { it > start }
                LyricWord(start, wordText, end)
            }?.takeIf { it.isNotEmpty() }
            val start = (row["start_ms"] as? Number)?.toLong() ?: words?.firstOrNull()?.startMs ?: 0L
            val end = (row["end_ms"] as? Number)?.toLong()
            LyricLine(start, text, words = words, endMs = end)
        }.sortedBy { it.timeMs }
        if (lines.isEmpty()) null else Lyrics(
            lines,
            lines.any { it.timeMs > 0L || !it.words.isNullOrEmpty() },
            source
        )
    }.getOrNull()
}
