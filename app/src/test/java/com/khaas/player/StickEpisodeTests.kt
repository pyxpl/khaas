package com.khaas.player

import com.khaas.player.ui.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StickEpisodeTests {
    private class CountingPen : Pen {
        var operations = 0
        override fun line(x1: Float, y1: Float, x2: Float, y2: Float, w: Float, ink: Int, a: Float) { operations++ }
        override fun dot(x: Float, y: Float, r: Float, ink: Int, a: Float) { operations++ }
        override fun ring(x: Float, y: Float, r: Float, w: Float, ink: Int, a: Float) { operations++ }
        override fun oval(x: Float, y: Float, rx: Float, ry: Float, w: Float, ink: Int, a: Float) { operations++ }
        override fun heart(x: Float, y: Float, s: Float, ink: Int, a: Float) { operations++ }
    }

    @Test fun everyGenreHasFourRenderableEpisodes() {
        val pen = CountingPen()
        val painter = Painter(pen)
        StickKind.values().forEach { kind ->
            assertEquals("$kind should have four episodes", 4, stickEpisodeCount(kind))
            for (episode in 0 until stickEpisodeCount(kind)) {
                pen.operations = 0
                painter.renderEpisode(kind, episode, 8f)
                assertTrue("$kind episode $episode should draw something", pen.operations > 0)
            }
        }
    }

    @Test fun trackSeedAlwaysSelectsAValidEpisode() {
        StickKind.values().forEach { kind ->
            val seed = SceneSeed.seedFor(123456L)
            assertTrue(Math.floorMod(seed, stickEpisodeCount(kind)) in 0 until 4)
        }
    }
}
