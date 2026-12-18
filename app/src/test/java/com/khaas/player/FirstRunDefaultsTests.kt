package com.khaas.player

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.khaas.player.settings.FirstRunDefaults
import org.junit.Assert.*
import org.junit.Test

class FirstRunDefaultsTests {
    private fun bool(n: String) = booleanPreferencesKey(n)
    private fun float(n: String) = floatPreferencesKey(n)

    @Test fun aFreshInstallGetsEveryNewDefault() {
        val p = mutablePreferencesOf()
        assertTrue(FirstRunDefaults.apply(p, 120))
        assertEquals(true, p[bool("x_fullScreenApp")])
        assertEquals(true, p[bool("x_defaultFonts")])
        assertEquals(false, p[bool("x_peek")])
        assertEquals(false, p[bool("x_waveSeek")])
        assertEquals(false, p[bool("x_islandWave")])
        assertEquals(false, p[bool("x_shWave")])
        assertEquals(true, p[bool("lensFocusLyrics")])
        assertEquals(120, p[intPreferencesKey("fps")])
        assertEquals(0f, p[float("glassOpacity")])
        assertEquals(0f, p[float("lop")])
        assertEquals(0f, p[float("x_islandOpacity")])
        assertEquals("ORB", p[stringPreferencesKey("x_miniStyle")])
    }

    @Test fun anExistingUsersValuesAreLeftAlone() {
        val p = mutablePreferencesOf(float("glassOpacity") to 0.7f, bool("x_peek") to true)
        assertFalse(FirstRunDefaults.apply(p, 120))
        assertEquals(0.7f, p[float("glassOpacity")])
        assertEquals(true, p[bool("x_peek")])
        assertNull(p[bool("x_fullScreenApp")])
        assertNull(p[intPreferencesKey("fps")])
    }

    @Test fun itRunsOnlyOnceSoLaterChoicesStick() {
        val p = mutablePreferencesOf()
        FirstRunDefaults.apply(p, 90)
        p[bool("x_peek")] = true
        assertFalse(FirstRunDefaults.apply(p, 90))
        assertEquals(true, p[bool("x_peek")])
    }

    @Test fun theOldPinHashIsRemoved() {
        val pin = stringPreferencesKey("x_chPin")
        val p = mutablePreferencesOf(pin to "old")
        FirstRunDefaults.apply(p, 60)
        assertNull(p[pin])
    }
}
