package com.khaas.player

import com.khaas.player.reel.KinMath
import org.junit.Assert.*
import org.junit.Test

class ReelKineticTests {
    @Test fun wordStartsAreWeightedMonotonicAndInsideTheLine() {
        val s = KinMath.starts(intArrayOf(3, 5, 2))
        assertEquals(3, s.size)
        assertEquals(0f, s[0], 1e-6f)
        assertEquals(5f / 16f, s[1], 1e-6f)
        assertEquals(12f / 16f, s[2], 1e-6f)
        for (i in 1 until s.size) assertTrue(s[i] > s[i - 1])
        assertTrue(s.last() < 1f)
    }

    @Test fun emptyAndSingleWordLines() {
        assertEquals(0, KinMath.starts(IntArray(0)).size)
        val one = KinMath.starts(intArrayOf(7))
        assertEquals(1, one.size)
        assertEquals(0f, one[0], 0f)
    }

    @Test fun longerWordsGetMoreTimeBeforeTheNextOne() {
        val s = KinMath.starts(intArrayOf(1, 10, 1))
        assertTrue((s[2] - s[1]) > (s[1] - s[0]))
    }

    @Test fun spanIsClampedToAWatchableRange() {
        assertEquals(1160f, KinMath.span(10000f, 3), 1e-3f)
        assertEquals(360f, KinMath.span(500f, 3), 1e-3f)
        assertEquals(300f, KinMath.span(100f, 1), 1e-3f)
        assertEquals(300f, KinMath.span(100f, 0), 1e-3f)
    }
}
