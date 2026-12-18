package com.khaas.player.lyrics

/**
 * Cuts one long lyric line into 2 or 3 balanced parts at word boundaries, so it can be shown fully on stacked short lines
 * instead of being cut off with "...". Short lines are returned untouched.
 */
object LyricSplit {
    /** [maxParts] 1..3. [perLine] = roughly how many characters fit on one line. */
    fun split(text: String, maxParts: Int, perLine: Int): List<String> {
        val t = text.trim()
        if (t.isEmpty()) return emptyList()
        val words = t.split(Regex("\\s+"))
        if (maxParts <= 1 || t.length <= perLine || words.size < 2) return listOf(t)
        val need = (t.length + perLine - 1) / perLine
        val n = minOf(maxParts.coerceIn(1, 3), words.size, maxOf(2, need))
        val target = t.length / n
        val out = ArrayList<String>(n)
        val cur = StringBuilder()
        for ((i, w) in words.withIndex()) {
            if (cur.isNotEmpty()) cur.append(' ')
            cur.append(w)
            val wordsLeft = words.size - 1 - i
            val partsLeft = n - out.size - 1
            if (cur.length >= target && partsLeft > 0 && wordsLeft >= partsLeft) { out.add(cur.toString()); cur.setLength(0) }
        }
        if (cur.isNotEmpty()) out.add(cur.toString())
        return out
    }
}
