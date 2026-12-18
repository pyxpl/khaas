package com.khaas.player.ui

/**
 * Pure maths behind Home's graphs (no Android types, unit-tested on the JVM).
 *
 * The matrix is a calendar grid: [cols] weeks wide, 7 rows tall (Monday on top). Cell index = column * 7 + row.
 * Levels: -1 = a day that has not happened yet, 0 = nothing played, 1..4 = how much, relative to the busiest day shown.
 */
class HeatModel(
    val cols: Int, val level: IntArray, val todayIndex: Int,
    val activeDays: Int, val bestMs: Long, val totalMs: Long, val streak: Int
)

object HomeMath {
    /** [todayDow]: 1 = Monday .. 7 = Sunday (java.time.DayOfWeek.value). [byDay] maps local epoch day -> milliseconds listened. */
    fun heat(byDay: Map<Long, Long>, today: Long, todayDow: Int, cols: Int): HeatModel {
        val rows = 7
        val start = today - (cols - 1) * 7L - (todayDow - 1)
        val total = cols * rows
        var max = 0L
        for (i in 0 until total) { val d = start + (i / rows) * 7L + (i % rows); if (d <= today) max = maxOf(max, byDay[d] ?: 0L) }
        val level = IntArray(total) { -1 }
        var active = 0; var best = 0L; var sum = 0L
        for (i in 0 until total) {
            val d = start + (i / rows) * 7L + (i % rows)
            if (d > today) continue
            val ms = byDay[d] ?: 0L
            sum += ms
            if (ms > 0L) { active++; best = maxOf(best, ms) }
            level[i] = if (ms <= 0L || max <= 0L) 0 else (1 + (ms.toDouble() / max * 3.999).toInt()).coerceIn(1, 4)
        }
        var streak = 0
        var d = if ((byDay[today] ?: 0L) > 0L) today else today - 1     // today not played yet does not break a streak
        while ((byDay[d] ?: 0L) > 0L) { streak++; d-- }
        return HeatModel(cols, level, (cols - 1) * rows + (todayDow - 1), active, best, sum, streak)
    }

    /** 45m, 1h 05m, 12h 00m. */
    fun duration(ms: Long): String {
        val m = ms / 60_000L
        return if (m >= 60) "${m / 60}h ${"%02d".format(m % 60)}m" else "${m}m"
    }

    /** Daily totals for the last [n] days ending today, oldest first (gaps are zero). */
    fun lastDays(byDay: Map<Long, Long>, today: Long, n: Int): LongArray = LongArray(n) { byDay[today - (n - 1) + it] ?: 0L }
}
