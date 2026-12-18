package com.khaas.player.settings

/** Presets. They only COPY values into the individual preferences; afterwards each switch is independent again. */
object PerfPresets {
    fun apply(p: Prefs, preset: String): Prefs = when (preset) {
        "LITE" -> p.copy(perfPreset = "LITE", lite = true, animations = false, animatedArt = false, artBlurBg = false,
            dynamicColor = false, lyricsAnim = false,
            bgAnim = false, transitionAnim = false, blurGlass = false, artPreload = false,
            hiResArt = false, bgScan = false, onlineArt = false, fps = 60)
        "BALANCED" -> p.copy(perfPreset = "BALANCED", lite = false, animations = true, animatedArt = false, artBlurBg = true,
            dynamicColor = true, lyricsAnim = true,
bgAnim = false, transitionAnim = true, blurGlass = true, artPreload = false,
            hiResArt = false, bgScan = true, onlineArt = true, fps = 0)
        "PREMIUM" -> p.copy(perfPreset = "PREMIUM", lite = false, animations = true, animatedArt = true, artBlurBg = true,
            dynamicColor = true, lyricsAnim = true,
bgAnim = true, transitionAnim = true, blurGlass = true, artPreload = true,
            hiResArt = true, bgScan = true, onlineArt = true, fps = 0)
        else -> p
    }
}

/**
 * Adaptive Performance. Pure and testable. It only ever returns a copy with OPTIONAL VISUAL / BACKGROUND work reduced;
 * audio fields (EQ, Direct output, fades, gapless...) are never touched, and the stored preferences are never modified.
 */
object AdaptivePolicy {
    /**
     * Battery power saver: every optional visual / background effect is off and the look is plain Classic.
     * Only a COPY is returned; the saved choices stay as they were, so switching the saver off brings everything back exactly.
     * Audio (EQ, Direct output, fades, gapless ...) is never touched.
     */
    fun powerSaved(p: Prefs): Prefs = p.copy(
        theme = "CLASSIC", lite = true, animations = false, animatedArt = false, artBlurBg = false,
        dynamicColor = false, lyricsAnim = false, bgAnim = false, transitionAnim = false, blurGlass = false,
        artPreload = false, hiResArt = false, lensBackdrop = "OFF", lensFocusLyrics = false,
        lyricsCharacters = false, glassHaptics = false, fps = 60
    )

    fun effective(p: Prefs, level: Int): Prefs = when {
        p.powerSaver -> powerSaved(p)
        !p.adaptivePerf || level <= 0 -> p
        level == 1 -> p.copy(bgAnim = false, 
            hiResArt = false, artPreload = false)
        else -> p.copy(bgAnim = false, hiResArt = false, artPreload = false,
            animatedArt = false, lyricsAnim = false, transitionAnim = false, blurGlass = false, artBlurBg = false)
    }
}

/** Turns memory / thermal readings into a pressure level 0..2. Worsens at once, recovers only after [calmNeeded] calm readings. */
class PressureTracker(private val calmNeeded: Int = 3) {
    var level = 0; private set
    private var calm = 0
    /** [thermal]: Android PowerManager status (0 none .. 6 shutdown). [availFrac]: availMem / totalMem. */
    fun report(lowMemory: Boolean, availFrac: Double, thermal: Int): Int {
        val target = when {
            thermal >= 3 || (lowMemory && availFrac < 0.08) -> 2      // SEVERE thermal, or really short of RAM
            thermal >= 2 || lowMemory || availFrac < 0.15 -> 1        // MODERATE thermal, or low RAM
            else -> 0
        }
        if (target > level) { level = target; calm = 0 }
        else if (target < level) { if (++calm >= calmNeeded) { level--; calm = 0 } }
        else calm = 0
        return level
    }
}
