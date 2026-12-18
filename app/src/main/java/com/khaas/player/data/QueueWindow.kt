package com.khaas.player.data

/**
 * The play queue can be far larger than what we hand to ExoPlayer. We keep only ids (8 bytes per track) for the
 * whole list and give the player a window of real items around the current one, topping it up in either
 * direction as playback approaches the edge, so a long queue never stops at an arbitrary cut-off and the whole
 * library is never held in memory as full Track objects.
 */
class QueueWindow(val ids: LongArray, startIndex: Int) {
    companion object { const val BACK = 150; const val AHEAD = 600; const val CHUNK = 400; const val TRIGGER = 40 }

    var from: Int = (startIndex - BACK).coerceAtLeast(0); private set
    var to: Int = (startIndex + AHEAD + 1).coerceAtMost(ids.size); private set

    val initialRange: IntRange get() = from until to
    val startOffset: Int = startIndex - from
    val isComplete: Boolean get() = from == 0 && to >= ids.size

    /** [current] = index of the playing item inside the player; [count] = items currently in the player. */
    fun nextForward(current: Int, count: Int): IntRange? {
        if (to >= ids.size || count - 1 - current > TRIGGER) return null
        val e = minOf(ids.size, to + CHUNK); val r = to until e; to = e; return r
    }
    fun nextBackward(current: Int): IntRange? {
        if (from <= 0 || current > TRIGGER) return null
        val s = maxOf(0, from - CHUNK); val r = s until from; from = s; return r
    }
}

/** Search text -> up to three AND-ed terms, with LIKE wildcards escaped so "100%" or "a_b" mean what they say. */
object SearchTerms {
    const val ESC = '\\'
    fun escape(s: String): String = buildString { for (c in s) { if (c == '%' || c == '_' || c == ESC) append(ESC); append(c) } }
    fun parse(q: String): Triple<String, String, String> {
        val t = q.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val a = t.getOrNull(0).orEmpty()
        val b = t.getOrNull(1).orEmpty()
        val c = if (t.size > 2) t.drop(2).joinToString(" ") else ""
        return Triple(escape(a), escape(b), escape(c))
    }
}
