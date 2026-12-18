package com.khaas.player.settings

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey

/**
 * The settings a brand-new install starts with. Written once, as ordinary saved values, so Settings shows them and every one
 * can be changed. An install that already has any saved setting is never touched. The `?: default` fallbacks elsewhere are
 * deliberately unchanged, because existing users may rely on them.
 */
object FirstRunDefaults {
    val DONE = booleanPreferencesKey("firstRunDefaultsDone")

    /** [maxHz]: the fastest refresh rate of the screen, or 0 when unknown ("Auto"). Returns true when the defaults were written. */
    fun apply(p: MutablePreferences, maxHz: Int): Boolean {
        val fresh = p.asMap().isEmpty()
        // Left over from a removed feature (it held a PIN hash): drop it now instead of waiting for the next settings change.
        p.remove(stringPreferencesKey("x_chPin"))
        if (p[DONE] == true) return false
        p[DONE] = true
        if (!fresh) return false

        p[booleanPreferencesKey("x_fullScreenApp")] = true          // full screen app
        p[booleanPreferencesKey("x_defaultFonts")] = true           // the phone's default fonts
        p[booleanPreferencesKey("x_peek")] = false                  // "Up next" peek off
        p[booleanPreferencesKey("x_waveSeek")] = false              // waveform seek bar off
        p[booleanPreferencesKey("x_islandWave")] = false            // island mini waveform off
        p[booleanPreferencesKey("x_shWave")] = false                // share card waveform off
        p[booleanPreferencesKey("lensFocusLyrics")] = true          // focus lyrics (a Lens Glass feature)
        p[intPreferencesKey("fps")] = maxHz                         // highest screen refresh rate
        p[floatPreferencesKey("glassOpacity")] = 0f                 // 0 = clearest
        p[floatPreferencesKey("lop")] = 0f                          // lyrics panel opacity
        p[floatPreferencesKey("x_islandOpacity")] = 0f              // dynamic island opacity
        p[stringPreferencesKey("x_miniStyle")] = "ORB"              // mini player: small circle
        return true
    }
}
