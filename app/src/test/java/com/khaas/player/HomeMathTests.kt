package com.khaas.player

import com.khaas.player.ui.HomeMath
import org.junit.Assert.*
import org.junit.Test

class HomeMathTests {
    private val min = 60_000L

    @Test fun gridEndsOnTodayAndFutureCellsAreMarked() {
        // today = Wednesday (dow 3): Thursday..Sunday of the last column are still to come
        val h = HomeMath.heat(mapOf(1000L to 10 * min), today = 1000L, todayDow = 3, cols = 4)
        assertEquals(4 * 7, h.level.size)
        assertEquals(3 * 7 + 2, h.todayIndex)
        assertEquals(4, h.level[h.todayIndex])
        for (r in 3..6) assertEquals(-1, h.level[3 * 7 + r])
        for (r in 0..1) assertEquals(0, h.level[3 * 7 + r])
    }

    @Test fun levelsScaleToTheBusiestDay() {
        val d = 500L
        val h = HomeMath.heat(mapOf(d to 100 * min, d - 1 to 50 * min, d - 2 to 1 * min, d - 3 to 80 * min), d, 7, 3)
        val at = { day: Long -> h.level[(2 * 7 + 6) - (d - day).toInt()] }
        assertEquals(4, at(d)); assertEquals(1, at(d - 2)); assertEquals(4, at(d - 3).coerceAtLeast(3))
        assertTrue(at(d - 1) in 2..3)
        assertEquals(4, h.activeDays); assertEquals(100 * min, h.bestMs); assertEquals(231 * min, h.totalMs)
    }

    @Test fun streakSkipsAnUnplayedToday() {
        assertEquals(2, HomeMath.heat(mapOf(9L to min, 8L to min), 10L, 1, 2).streak)
        assertEquals(3, HomeMath.heat(mapOf(10L to min, 9L to min, 8L to min), 10L, 1, 2).streak)
        assertEquals(0, HomeMath.heat(emptyMap(), 10L, 1, 2).streak)
    }

    @Test fun emptyHistoryIsAllZeroNotCrashing() {
        val h = HomeMath.heat(emptyMap(), 10L, 4, 5)
        assertTrue(h.level.all { it == 0 || it == -1 }); assertEquals(0, h.activeDays)
    }

    @Test fun durationAndLastDays() {
        assertEquals("45m", HomeMath.duration(45 * min)); assertEquals("1h 05m", HomeMath.duration(65 * min))
        assertEquals(listOf(0L, 5L, 0L), HomeMath.lastDays(mapOf(9L to 5L), 10L, 3).toList().let { listOf(it[0], it[1], it[2]) })
    }
}
