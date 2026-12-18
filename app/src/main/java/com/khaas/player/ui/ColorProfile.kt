package com.khaas.player.ui

import androidx.compose.ui.graphics.Color
import com.khaas.player.settings.ExtraPrefs

/**
 * Colour profile for the Classic style.
 *  - switch OFF: plain Classic (fixed accent, AMOLED black or white).
 *  - switch ON, three ways to pick the colour:
 *      AUTO   = follows the song's artwork
 *      PRESET = one of the ready-made colours
 *      CUSTOM = any colour, picked with the hue and brightness sliders
 */
enum class ColorMode(val label: String) {
    AUTO("From song"), PRESET("Ready-made"), CUSTOM("My colour")
}

object ColorProfile {
    val presets: List<Pair<String, Color>> = listOf(
        "Ocean" to Color(0xFF4F9DFF), "Mint" to Color(0xFF3DDC97), "Material green" to Color(0xFF6DD58C),
        "Lime" to Color(0xFFB6E34A), "Sun" to Color(0xFFFFC857), "Orange" to Color(0xFFFF8A4C),
        "Coral" to Color(0xFFFF6B6B), "Rose" to Color(0xFFFF5FA2), "Orchid" to Color(0xFFC77DFF),
        "Violet" to Color(0xFF8B7BFF), "Teal" to Color(0xFF22C7C7), "Silver" to Color(0xFFC9CED8)
    )

    fun customColor(hue: Float, bright: Float): Color {
        val hsv = floatArrayOf(hue.coerceIn(0f, 360f), 0.62f, bright.coerceIn(0.5f, 1f))
        return Color(android.graphics.Color.HSVToColor(hsv))
    }

    fun mode(x: ExtraPrefs): ColorMode = runCatching { ColorMode.valueOf(x.colorMode) }.getOrDefault(ColorMode.AUTO)

    /** The accent Classic should use right now. [songAccent] is the artwork colour of the playing song. */
    fun accent(x: ExtraPrefs, songAccent: Color?): Color {
        if (!x.colorProfile) return DefaultAccent
        return when (mode(x)) {
            ColorMode.AUTO -> songAccent ?: DefaultAccent
            ColorMode.PRESET -> presets.getOrNull(x.colorPreset)?.second ?: DefaultAccent
            ColorMode.CUSTOM -> customColor(x.colorHue, x.colorBright)
        }
    }
}
