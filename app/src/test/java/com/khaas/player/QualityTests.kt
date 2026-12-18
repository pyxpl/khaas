package com.khaas.player

import com.khaas.player.data.Quality
import org.junit.Assert.*
import org.junit.Test

class QualityTests {
    @Test fun computesAverageBitrateFromFileSizeAndDuration() {
        assertEquals(1411, Quality.kbpsFrom(10_584_000L, 60_000L))
        assertEquals(0, Quality.kbpsFrom(0L, 60_000L))
        assertEquals(0, Quality.kbpsFrom(10_000L, 500L))
    }

    @Test fun onlyLosslessHighResolutionGetsHiResBadge() {
        assertEquals("Hi-Res", Quality("FLAC", 96_000, 24, 2304).badge())
        assertEquals("Lossless", Quality("FLAC", 44_100, 16, 1411).badge())
        assertNull(Quality("MP3", 44_100, 0, 320).badge())
    }
}
