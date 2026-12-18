package com.khaas.player

import com.khaas.player.ui.TabGlide
import org.junit.Assert.*
import org.junit.Test

class TabGlideTests {
    @Test fun easeIsPinnedAtBothEndsAndMonotonic() {
        assertEquals(0f, TabGlide.ease(0f), 0f)
        assertEquals(1f, TabGlide.ease(1f), 0f)
        var prev = 0f
        for (i in 1..100) { val e = TabGlide.ease(i / 100f); assertTrue(e >= prev); prev = e }
        assertTrue("gentle start", TabGlide.ease(0.1f) < 0.05f)
    }
    @Test fun aFullPageAwayStillReadsAsAPage() {
        assertTrue(TabGlide.MIN_ALPHA in 0.4f..0.8f)
        assertTrue(TabGlide.MIN_SCALE in 0.9f..1f)
    }
}
