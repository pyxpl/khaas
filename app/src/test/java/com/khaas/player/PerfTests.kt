package com.khaas.player

import com.khaas.player.playback.StillnessTracker
import com.khaas.player.settings.*
import org.junit.Assert.*
import org.junit.Test

class PerfTests {
    @Test fun presetsOnlyCopyValues_andStayIndependentAfterwards() {
        val lite = PerfPresets.apply(Prefs(), "LITE")
        assertFalse(lite.animations); assertFalse(lite.animatedArt); assertEquals("LITE", lite.perfPreset)
        val tweaked = lite.copy(animatedArt = true)                // manual override after a preset
        assertTrue(tweaked.animatedArt)
        val prem = PerfPresets.apply(lite, "PREMIUM")
        assertTrue(prem.animatedArt && prem.hiResArt && prem.bgAnim); assertEquals("PREMIUM", prem.perfPreset)
    }

    @Test fun presetsNeverTouchAudioSettings() {
        val base = Prefs(bitPerfect = true, eqEnabled = false, preampDb = -3f, fadeSec = 5, eqGains = List(10) { 2f })
        for (k in listOf("LITE", "BALANCED", "PREMIUM")) {
            val r = PerfPresets.apply(base, k)
            assertEquals(base.bitPerfect, r.bitPerfect); assertEquals(base.eqEnabled, r.eqEnabled)
            assertEquals(base.preampDb, r.preampDb, 0f); assertEquals(base.fadeSec, r.fadeSec); assertEquals(base.eqGains, r.eqGains)
        }
    }

    @Test fun adaptiveNeverTouchesAudioAndIsOffByDefault() {
        val p = Prefs(adaptivePerf = true, bitPerfect = true, eqEnabled = true, fadeSec = 3)
        val r = AdaptivePolicy.effective(p, 2)
        assertEquals(p.bitPerfect, r.bitPerfect); assertEquals(p.eqEnabled, r.eqEnabled); assertEquals(p.fadeSec, r.fadeSec)
        assertFalse(r.animatedArt); assertFalse(r.blurGlass)
        val off = Prefs(adaptivePerf = false)
        assertSame(off, AdaptivePolicy.effective(off, 2))
        assertSame(p, AdaptivePolicy.effective(p, 0))
    }

    @Test fun powerSaverGivesPlainClassicWithoutEffects_andKeepsAudioAndStoredChoices() {
        val p = Prefs(powerSaver = true, theme = "LENS", animations = true, transitionAnim = true, lyricsAnim = true, blurGlass = true,
            lensBackdrop = "AURORA", bitPerfect = true, eqEnabled = true, fadeSec = 4, fps = 120, animatedArt = true, bgAnim = true)
        val r = AdaptivePolicy.effective(p, 0)
        assertEquals("CLASSIC", r.theme); assertEquals(60, r.fps)
        assertFalse(r.animations || r.transitionAnim || r.lyricsAnim || r.blurGlass || r.animatedArt || r.bgAnim || r.artBlurBg || r.dynamicColor)
        assertEquals("OFF", r.lensBackdrop); assertTrue(r.powerSaver)
        assertTrue(r.bitPerfect && r.eqEnabled); assertEquals(4, r.fadeSec)           // audio untouched
        assertEquals("LENS", p.theme); assertTrue(p.transitionAnim)                      // the stored copy is never modified
        assertEquals("LENS", AdaptivePolicy.effective(p.copy(powerSaver = false), 0).theme)   // off = normal again
    }

    @Test fun oneSwitchDoesNotAffectOthers() {
        val p = Prefs(animatedArt = true, bgAnim = true)
        val r = p.copy(lyricsAnim = false)
        assertFalse(r.lyricsAnim); assertTrue(r.animatedArt && r.bgAnim && r.transitionAnim && r.blurGlass)
    }

    @Test fun pressureRecoversOnlyAfterCalmReadings() {
        val t = PressureTracker()
        assertEquals(2, t.report(true, 0.05, 0))
        assertEquals(2, t.report(false, 0.5, 0)); assertEquals(2, t.report(false, 0.5, 0))
        assertEquals(1, t.report(false, 0.5, 0))                    // 3rd calm reading steps down once
        assertEquals(1, t.report(false, 0.5, 0)); assertEquals(1, t.report(false, 0.5, 0))
        assertEquals(0, t.report(false, 0.5, 0))
    }

    @Test fun stillnessFiresOnceAndRearmsOnMovement() {
        val s = StillnessTracker(1)
        assertFalse(s.onSample(0, 0f, 0f, 9.8f))
        assertFalse(s.onSample(30_000, 0f, 0f, 9.8f))
        assertTrue(s.onSample(61_000, 0f, 0f, 9.8f))
        assertFalse(s.onSample(90_000, 0f, 0f, 9.8f))              // not again
        assertFalse(s.onSample(100_000, 3f, 0f, 9.8f))             // movement re-arms
        assertTrue(s.onSample(161_000, 3f, 0f, 9.8f))
    }
}
