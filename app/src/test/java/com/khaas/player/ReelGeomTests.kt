package com.khaas.player

import com.khaas.player.reel.Geom
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class ReelGeomTests {
    private val hw = 100f; private val hh = 150f; private val r = 20f

    @Test fun perimeterStartsAtTopMiddleHeadingRight() {
        val o = FloatArray(3); Geom.perimeter(hw, hh, r, 0f, o)
        assertEquals(0f, o[0], 0.001f); assertEquals(-hh, o[1], 0.001f); assertEquals(0f, o[2], 0.001f)
    }

    @Test fun perimeterIsContinuousAndWraps() {
        val total = Geom.perimeterLength(hw, hh, r)
        val o = FloatArray(3); var px = 0f; var py = -hh; var s = 1f
        while (s < total + 5f) {
            Geom.perimeter(hw, hh, r, s, o)
            assertTrue(hypot(o[0] - px, o[1] - py) < 1.05f)
            px = o[0]; py = o[1]; s += 1f
        }
        Geom.perimeter(hw, hh, r, total + 40f, o); val a = o[0]
        Geom.perimeter(hw, hh, r, 40f, o); assertEquals(a, o[0], 0.01f)
        Geom.perimeter(hw, hh, r, -40f, o); val b = o[0]
        Geom.perimeter(hw, hh, r, total - 40f, o); assertEquals(b, o[0], 0.01f)
    }

    @Test fun letterDirectionFollowsTheBorder() {
        val total = Geom.perimeterLength(hw, hh, r); val o = FloatArray(3)
        Geom.perimeter(hw, hh, r, total * 0.25f, o); assertTrue(o[2] in 60f..120f && o[0] > hw - 1f)
        Geom.perimeter(hw, hh, r, total * 0.5f, o); assertTrue(o[2] in 150f..210f && o[1] > hh - 1f)
    }

    @Test fun ridgeIsNormalisedAndDeterministic() {
        val a = Geom.ridge(5, 200, 1f)
        assertTrue(a.all { it in 0f..1f }); assertTrue(a.max() > 0.95f); assertTrue(a.min() < 0.3f)
        assertArrayEquals(a, Geom.ridge(5, 200, 1f), 0f)
        assertFalse(Geom.ridge(5, 50, 1f).contentEquals(Geom.ridge(6, 50, 1f)))
    }
}
