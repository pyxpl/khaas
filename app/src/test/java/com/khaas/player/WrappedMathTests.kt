package com.khaas.player

import com.khaas.player.data.WrappedMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WrappedMathTests {
    @Test fun streakEndsTodayOrYesterday() {
        assertEquals(3, WrappedMath.currentStreak(setOf(10L, 9L, 8L), 10L))
        assertEquals(2, WrappedMath.currentStreak(setOf(9L, 8L), 10L))   // today not played yet: streak is alive
        assertEquals(0, WrappedMath.currentStreak(setOf(8L), 10L))       // a missed day breaks it
        assertEquals(0, WrappedMath.currentStreak(emptySet(), 10L))
    }

    @Test fun longestStreak() {
        assertEquals(4, WrappedMath.longestStreak(listOf(1L, 2L, 3L, 7L, 8L, 9L, 10L, 20L)))
        assertEquals(0, WrappedMath.longestStreak(emptyList()))
        assertEquals(1, WrappedMath.longestStreak(listOf(5L)))
    }

    @Test fun weekDotsAreOldestFirst() {
        assertEquals(listOf(false, false, false, false, true, false, true), WrappedMath.weekDots(setOf(10L, 8L), 10L).toList())
    }

    @Test fun percentChange() {
        assertEquals(50, WrappedMath.percentChange(150L, 100L))
        assertEquals(-50, WrappedMath.percentChange(50L, 100L))
        assertNull(WrappedMath.percentChange(5L, 0L))
    }

    @Test fun peakDay() {
        assertEquals(4, WrappedMath.peakIndex(mapOf(10L to 5L, 8L to 9L), 10L))
        assertEquals(-1, WrappedMath.peakIndex(emptyMap(), 10L))
    }

    @Test fun durationText() {
        assertEquals("0m", WrappedMath.duration(0L))
        assertEquals("<1m", WrappedMath.duration(30_000L))
        assertEquals("1h 05m", WrappedMath.duration(3_900_000L))
    }
}
