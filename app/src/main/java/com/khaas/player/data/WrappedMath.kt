package com.khaas.player.data

/**
 * Pure Kotlin (no Android types, unit-tested on the JVM): the numbers behind the Weekly Wrapped card.
 * Days are local epoch days, the same unit as [ListenEntry.day].
 */
object WrappedMath {
    /** Consecutive active days ending today. A day not yet played today does not break the streak (it ends yesterday). */
    fun currentStreak(active: Set<Long>, today: Long): Int {
        var day = if (today in active) today else today - 1
        var n = 0
        while (day in active) { n++; day-- }
        return n
    }

    /** Longest run of consecutive active days anywhere in [active]. */
    fun longestStreak(active: Collection<Long>): Int {
        if (active.isEmpty()) return 0
        val sorted = active.toSortedSet().toLongArray()
        var best = 1; var run = 1
        for (i in 1 until sorted.size) {
            run = if (sorted[i] == sorted[i - 1] + 1) run + 1 else 1
            if (run > best) best = run
        }
        return best
    }

    /** Seven flags, oldest first, ending with [today]: was anything listened to on that day? */
    fun weekDots(active: Set<Long>, today: Long): BooleanArray = BooleanArray(7) { (today - 6 + it) in active }

    /** Change versus the week before, in whole percent. Null when there is nothing to compare with. */
    fun percentChange(thisWeekMs: Long, lastWeekMs: Long): Int? {
        if (lastWeekMs <= 0L) return null
        return Math.round((thisWeekMs - lastWeekMs) * 100.0 / lastWeekMs).toInt()
    }

    /** The weekday (0 = oldest day of the 7) with the most listening, or -1 when there was none. */
    fun peakIndex(perDay: Map<Long, Long>, today: Long): Int {
        var best = -1; var bestMs = 0L
        for (i in 0 until 7) {
            val ms = perDay[today - 6 + i] ?: 0L
            if (ms > bestMs) { bestMs = ms; best = i }
        }
        return best
    }

    /** A short, friendly label from how the week was spent. Never negative, never a guilt trip. */
    fun personality(topArtistShare: Float, distinctSongs: Int, activeDays: Int): String = when {
        activeDays == 0 -> "Just getting started"
        topArtistShare >= 0.5f -> "The Loyalist"
        distinctSongs >= 40 -> "The Explorer"
        activeDays >= 7 -> "The Daily Regular"
        distinctSongs <= 6 && activeDays >= 3 -> "On Repeat"
        else -> "The Wanderer"
    }

    /** What the mascot says under the streak. */
    fun mascotLine(streak: Int, longest: Int, activeThisWeek: Int): String = when {
        streak >= 14 -> "$streak days in a row. Unstoppable."
        streak >= 7 -> "A full week without missing a day."
        streak >= 3 -> "$streak days running. Keep it going."
        streak in 1..2 -> if (streak == 1) "Day one of a new streak." else "Two days in. Nice start."
        activeThisWeek > 0 -> "Back after a break. Welcome back."
        longest > 0 -> "Your best streak was $longest days. Beat it?"
        else -> "Press play and start a streak."
    }

    /** m:ss-free duration: "5h 12m", "42m", "<1m". */
    fun duration(ms: Long): String {
        val m = ms / 60_000L
        return when {
            m >= 60 -> "${m / 60}h ${(m % 60).toString().padStart(2, '0')}m"
            m >= 1 -> "${m}m"
            ms > 0 -> "<1m"
            else -> "0m"
        }
    }
}
