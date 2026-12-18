package com.khaas.player

import com.khaas.player.playback.ShakeLogic
import com.khaas.player.reel.Body
import com.khaas.player.reel.PhysWorld
import com.khaas.player.reel.TiltMath
import com.khaas.player.reel.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class ReelPhysicsTests {
    private fun makeWorld(): PhysWorld {
        val body = Body(100f, 0f, 8f).also {
            it.homeX = 100f
            it.homeY = 0f
            it.spin = 0.35f
        }
        return PhysWorld(arrayOf(body), 0f, 500f, 900f).also {
            it.gx = 0f
            it.gy = 980f
            it.airDrag = 0.1f
            it.restitution = 0.35f
        }
    }

    @Test fun fixedStepIsIndependentOfFrameBatching() {
        val oneBatch = makeWorld()
        val splitBatches = makeWorld()
        val manySmallBatches = makeWorld()
        oneBatch.advance(100f)
        splitBatches.advance(40f)
        splitBatches.advance(60f)
        repeat(10) { manySmallBatches.advance(10f) }
        for (other in listOf(splitBatches, manySmallBatches)) {
            assertEquals(oneBatch.bodies[0].x, other.bodies[0].x, 0.0001f)
            assertEquals(oneBatch.bodies[0].y, other.bodies[0].y, 0.0001f)
            assertEquals(oneBatch.bodies[0].vy, other.bodies[0].vy, 0.0001f)
        }
    }

    @Test fun recordedTrackIsDeterministicAndInterpolates() {
        val a = Track.record(makeWorld(), 1.2f, 60)
        val b = Track.record(makeWorld(), 1.2f, 60)
        val pa = FloatArray(3)
        val pb = FloatArray(3)
        a.at(0, 437f, pa)
        b.at(0, 437f, pb)
        for (i in 0..2) assertEquals(pa[i], pb[i], 0.0001f)
        assertTrue("the recorded body should have moved under gravity", pa[1] > 0f)
    }

    @Test fun resettingClockAlsoDropsPartialFixedStep() {
        val world = makeWorld()
        world.advance(4f)
        world.resetClock()
        world.advance(5f)
        assertEquals(0f, world.bodies[0].y, 0f)
    }

    @Test fun tiltMathKeepsUprightPortraitGravityAndClampsExtremeInput() {
        val out = FloatArray(2)
        TiltMath.screenGravity(0f, 9.80665f, 0, out)
        assertEquals(0f, out[0], 0.0001f)
        assertEquals(1f, out[1], 0.0001f)

        TiltMath.screenGravity(30f, 30f, 0, out)
        assertTrue(sqrt(out[0] * out[0] + out[1] * out[1]) <= 1.6001f)
    }

    @Test fun normalHandheldViewingAngleStaysInsideTiltDeadZone() {
        // A one-axis 45-degree viewing angle has a vertical gravity component around 0.71 g.
        assertEquals(0f, TiltMath.tiltAmount(0f, 0.71f), 0.0001f)
        // A clearly intentional 60-degree tilt still produces a response.
        assertTrue(TiltMath.tiltAmount(0f, 0.5f) > 0.25f)
    }

    @Test fun handheldTiltMappingIgnoresNormalViewingAngleAndRequiresIntent() {
        assertEquals(0f, TiltMath.handheldAmount(0f, 0.71f), 0.0001f) // 45 degrees
        assertEquals(0f, TiltMath.handheldAmount(0f, 0.5f), 0.0001f) // 60 degrees
        assertEquals(0f, TiltMath.handheldAmount(0.24f, 1f), 0.0001f) // sideways dead zone
        assertTrue(TiltMath.handheldAmount(0.45f, 1f) > 0.45f)
        assertEquals(1f, TiltMath.handheldAmount(0.8f, 1f), 0.0001f)
        assertTrue(TiltMath.handheldAmount(0f, 0.3f) > 0f) // steep flip
    }

    @Test fun shakeNeedsTwoDistinctPeaksAndRearmsAfterCalm() {
        val detector = ShakeLogic()
        assertFalse(detector.onSample(0L, 3f))
        assertFalse(detector.onSample(150L, 3f)) // same sustained peak is not a second shake
        assertFalse(detector.onSample(250L, 1f)) // calm re-arms it
        assertTrue(detector.onSample(450L, 3f))
    }
}
