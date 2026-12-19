package com.khaas.player.settings

import android.content.Context
import androidx.datastore.preferences.core.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Settings for newer features.
 * Uses the same DataStore file as [Prefs] but its own keys so Prefs.copy() calls stay untouched.
 */
data class ExtraPrefs(
    val waveSeek: Boolean = false,
    val stickReact: Boolean = true,
    val stickAccessories: Boolean = true,
    val charStyle: String = "STICK",           // STICK | BEAN (round chunky characters)
    val stickLoud: Boolean = true,
    val islandMode: String = "OFF",           // OFF | BACKGROUND | ALWAYS
    val islandFollowTheme: Boolean = true,      // use Magenta Doodle / Spider-Verse island styling when that app theme is active
    val islandExpandOnChange: Boolean = true,
    val islandShowStick: Boolean = true,
    val islandShowWave: Boolean = true,
    val islandAtBottom: Boolean = false,
    val islandOffsetDp: Int = 6,
    val islandScale: Float = 1f,
    val islandOpacity: Float = 0.92f,
    val islandTap: String = "EXPAND",         // EXPAND | OPEN | PLAYPAUSE | NONE
    val islandDouble: String = "PLAYPAUSE",
    val islandLong: String = "OPEN",
    val islandSwipeX: Boolean = true,
    val islandSwipeUp: Boolean = true,
    val peek: Boolean = true,
    val miniStyle: String = "AUTO",           // AUTO = the theme's own (slab, or the circle in Lens) | SLAB = long bar | ORB = small circle
    val defaultFonts: Boolean = false,        // true = the phone's normal fonts; false = Monaspace Radon Bold for the whole app
    val lyricParts: Int = 2,                  // a long lyric line is split into at most this many short lines (1 = keep one line)
    val autoBackup: Boolean = true,           // keep a copy of your data in the Khaas folder so it survives uninstalling
    val offlineMode: Boolean = false,         // true = Khaas never uses the internet (lyrics search, covers, translation, downloads)
    val homeHero: Boolean = false,            // the "now playing" player card under the greeting picture on Home (off by default)
    val showGreeting: Boolean = true,         // false = Home has no festival / daily greeting picture
    val fxAnim: Boolean = true,               // theme animations (backgrounds, effects, buttons) on / off for the six fx themes
    val fxOptimized: Boolean = true,          // optimized: theme animations capped at 40 fps, lighter drawing
    val showSongTags: Boolean = true,         // small clickable tags next to song names in lists
    val songFill: Boolean = true,             // Library rows fill from the left by how much of the song was heard (every theme has its own look)
    val homeEnabled: Boolean = true,          // false = no Home tab at all; the other tabs stay exactly as they are
    val islandLyrics: Boolean = true,         // island shows the current lyric line (single line) when the song has synced lyrics
    val islandLyricsExpanded: Boolean = true, // ...and also inside the expanded island
    val startPage: String = "HOME",           // HOME | LIBRARY  — which capsule tab opens on launch
    val shareStyle: String = "POSTER",
    val shareRatio: String = "STORY",
    val shareTint: String = "AUTO",          // AUTO | VIOLET | BLUE | ROSE | AMBER | MINT | WHITE
    val shareFont: String = "STYLE",          // STYLE | SANS | SERIF | MONO
    val shareTextAlign: String = "AUTO",      // AUTO | LEFT | CENTER
    val shareShowTrack: Boolean = true,
    val shareShowAlbum: Boolean = true,
    val shareShowBrand: Boolean = true,
    val shareShowProgress: Boolean = true,
    val shareWave: Boolean = true,
    val shareFormat: Boolean = true,
    val shareTextScale: Float = 1f,
    val shareLyricScale: Float = 1f,
    val shareCoverScale: Float = 1f,
    // ---- colour profile (Classic style) ----
    val colorProfile: Boolean = false,        // false = plain Classic (AMOLED / white)
    val colorMode: String = "AUTO",           // AUTO (from the song) | PRESET | CUSTOM
    val colorPreset: Int = 0,
    val colorHue: Float = 210f,
    val colorBright: Float = 0.95f,
    // ---- lyric reel (live motion-graphics lyrics) ----
    val reelTemplate: String = "TYPOGRAPH",      // id of the last template used in the lyric reel
    val reelOled: Boolean = false,               // true = every reel edit draws on pure OLED black, without its own backdrop (no moving shapes or figures behind the lyric)
    val reelCamera: Boolean = true,              // true = camera-following templates push in and drift toward the word being sung
    // ---- screen + swipe ----
    val fullScreenApp: Boolean = false,       // true = hide the status bar across the whole app
    val swipeGain: Float = 2f,                // 1 = normal; 2 = half the finger travel
    // ---- lock screen player (its own section in Settings) ----
    val lockOverApp: Boolean = true,          // show the lock screen player when the screen wakes while music plays, even if Khaas is in the background
    val lockReturn: Boolean = true,           // after unlocking from such a lock screen, go back to the app that was open before
    val lockClock: Boolean = true,            // clock + date
    val lockEq: Boolean = false,              // beat halo: a ring of bars around the cover (off by default: a still lock screen uses far less battery)
    val lockEqColor: String = "ACCENT",       // ACCENT | PRISM (colours roll around the ring) | WHITE | LED
    val lockLyrics: Boolean = true,           // the current lyric line (when the song has synced lyrics)
    val lockSeek: Boolean = true,             // progress bar
    val lockBattery: Boolean = false,         // battery level in the top corner
    val lockCover: String = "WIDE",           // WIDE (full-width, up behind the clock) | SQUARE (soft square) | ROUND (vinyl: spins up and winds down) | HIDDEN (pulsing orb)
    val lockBg: String = "ART",               // AURA (accent glow) | ART (blurred cover) | BLACK
    val lockFlow: Boolean = false,            // slow moving, beat-reactive colour behind everything (off by default = still, saves battery)
    /** Read-only mirror of the Battery power saver switch (stored by [com.khaas.player.settings.SettingsStore]); never written from here. */
    val powerSaver: Boolean = false,
) {
    /** The island mode that is really used: nothing floats over other apps while the power saver is on (your choice is kept). */
    val islandEffective: String get() = if (powerSaver) "OFF" else islandMode
    val waveSeekEffective: Boolean get() = waveSeek && !powerSaver
}

object ExtraStore {
    private val waveSeek      = booleanPreferencesKey("x_waveSeek")
    private val stickReact    = booleanPreferencesKey("x_stickReact")
    private val stickAcc      = booleanPreferencesKey("x_stickAcc")
    private val charStyleKey  = stringPreferencesKey("x_charStyle")
    private val stickLoud     = booleanPreferencesKey("x_stickLoud")
    private val islandMode    = stringPreferencesKey("x_islandMode")
    private val islandFollowTheme = booleanPreferencesKey("x_islandFollowTheme")
    private val islandChange  = booleanPreferencesKey("x_islandChange")
    private val islandStick   = booleanPreferencesKey("x_islandStick")
    private val islandWave    = booleanPreferencesKey("x_islandWave")
    private val islandBottom  = booleanPreferencesKey("x_islandBottom")
    private val islandOffset  = intPreferencesKey("x_islandOffset")
    private val islandScale   = floatPreferencesKey("x_islandScale")
    private val islandOpacity = floatPreferencesKey("x_islandOpacity")
    private val islandTap     = stringPreferencesKey("x_islandTap")
    private val islandDouble  = stringPreferencesKey("x_islandDouble")
    private val islandLong    = stringPreferencesKey("x_islandLong")
    private val islandSwipeX  = booleanPreferencesKey("x_islandSwipeX")
    private val islandSwipeUp = booleanPreferencesKey("x_islandSwipeUp")
    private val peek          = booleanPreferencesKey("x_peek")
    private val miniStyleK    = stringPreferencesKey("x_miniStyle")
    private val startPageK    = stringPreferencesKey("x_startPage")
    private val homeOnK       = booleanPreferencesKey("x_homeEnabled")
    private val offlineK      = booleanPreferencesKey("x_offlineMode")
    private val homeHeroK     = booleanPreferencesKey("x_homeHero")
    private val greetK        = booleanPreferencesKey("x_showGreeting")
    private val showSongTagsK = booleanPreferencesKey("x_showSongTags")
    private val songFillK     = booleanPreferencesKey("x_songFill")
    private val fxAnimK       = booleanPreferencesKey("x_fxAnim")
    private val fxOptK        = booleanPreferencesKey("x_fxOptimized")
    private val autoBackupK   = booleanPreferencesKey("x_autoBackup")
    private val lyricPartsK   = intPreferencesKey("x_lyricParts")
    private val defaultFontsK = booleanPreferencesKey("x_defaultFonts")
    private val islandLyK     = booleanPreferencesKey("x_islandLyrics")
    private val islandLyXK    = booleanPreferencesKey("x_islandLyricsX")
    private val shStyle       = stringPreferencesKey("x_shStyle")
    private val shRatio       = stringPreferencesKey("x_shRatio")
    private val shTint        = stringPreferencesKey("x_shTint")
    private val shFont        = stringPreferencesKey("x_shFont")
    private val shTextAlign   = stringPreferencesKey("x_shTextAlign")
    private val shTrack       = booleanPreferencesKey("x_shTrack")
    private val shAlbum       = booleanPreferencesKey("x_shAlbum")
    private val shBrand       = booleanPreferencesKey("x_shBrand")
    private val shProgress    = booleanPreferencesKey("x_shProgress")
    private val shWave        = booleanPreferencesKey("x_shWave")
    private val shFormat      = booleanPreferencesKey("x_shFormat")
    private val shTextScale   = floatPreferencesKey("x_shTextScale")
    private val shLyricScale  = floatPreferencesKey("x_shLyricScale")
    private val shCoverScale  = floatPreferencesKey("x_shCoverScale")
    private val cpOn          = booleanPreferencesKey("x_cpOn")
    private val cpMode        = stringPreferencesKey("x_cpMode")
    private val cpPreset      = intPreferencesKey("x_cpPreset")
    private val cpHue         = floatPreferencesKey("x_cpHue")
    private val cpBright      = floatPreferencesKey("x_cpBright")
    private val reelTplK      = stringPreferencesKey("x_reelTemplate")
    private val reelOledK     = booleanPreferencesKey("x_reelOled")
    private val reelCameraK   = booleanPreferencesKey("x_reelCamera")
    private val fullScreenK   = booleanPreferencesKey("x_fullScreenApp")
    private val swipeGainK    = floatPreferencesKey("x_swipeGain")
    private val lockOverK     = booleanPreferencesKey("x_lockOver")
    private val lockReturnK   = booleanPreferencesKey("x_lockReturn")
    private val lockClockK    = booleanPreferencesKey("x_lockClock")
    private val lockEqK       = booleanPreferencesKey("x_lockEq")
    private val lockEqColorK  = stringPreferencesKey("x_lockEqColor")
    private val lockLyricsK   = booleanPreferencesKey("x_lockLyrics")
    private val lockSeekK     = booleanPreferencesKey("x_lockSeek")
    private val lockBatteryK  = booleanPreferencesKey("x_lockBattery")
    private val lockCoverK    = stringPreferencesKey("x_lockCover")
    private val lockBgK       = stringPreferencesKey("x_lockBg")
    private val lockFlowK     = booleanPreferencesKey("x_lockFlow")
    private val saverKey      = booleanPreferencesKey("powerSaver")   // same key SettingsStore writes

    private fun read(p: Preferences): ExtraPrefs {
        val d = ExtraPrefs()
        return ExtraPrefs(
            waveSeek           = p[waveSeek]      ?: d.waveSeek,
            stickReact         = p[stickReact]    ?: d.stickReact,
            stickAccessories   = p[stickAcc]      ?: d.stickAccessories,
            charStyle          = p[charStyleKey]  ?: d.charStyle,
            stickLoud          = p[stickLoud]      ?: d.stickLoud,
            islandMode         = p[islandMode]    ?: d.islandMode,
            islandFollowTheme   = p[islandFollowTheme] ?: d.islandFollowTheme,
            islandExpandOnChange = p[islandChange] ?: d.islandExpandOnChange,
            islandShowStick    = p[islandStick]   ?: d.islandShowStick,
            islandShowWave     = p[islandWave]    ?: d.islandShowWave,
            islandAtBottom     = p[islandBottom]  ?: d.islandAtBottom,
            islandOffsetDp     = p[islandOffset]  ?: d.islandOffsetDp,
            islandScale        = p[islandScale]   ?: d.islandScale,
            islandOpacity      = p[islandOpacity] ?: d.islandOpacity,
            islandTap          = p[islandTap]     ?: d.islandTap,
            islandDouble       = p[islandDouble]  ?: d.islandDouble,
            islandLong         = p[islandLong]    ?: d.islandLong,
            islandSwipeX       = p[islandSwipeX]  ?: d.islandSwipeX,
            islandSwipeUp      = p[islandSwipeUp] ?: d.islandSwipeUp,
            peek               = p[peek]          ?: d.peek,
            miniStyle          = p[miniStyleK]    ?: d.miniStyle,
            startPage          = p[startPageK]    ?: d.startPage,
            homeEnabled        = p[homeOnK]       ?: d.homeEnabled,
            offlineMode        = p[offlineK]      ?: d.offlineMode,
            homeHero           = p[homeHeroK]     ?: d.homeHero,
            showGreeting       = p[greetK]        ?: d.showGreeting,
            showSongTags       = p[showSongTagsK] ?: d.showSongTags,
            songFill           = p[songFillK]     ?: d.songFill,
            fxAnim             = p[fxAnimK]       ?: d.fxAnim,
            fxOptimized        = p[fxOptK]        ?: d.fxOptimized,
            autoBackup         = p[autoBackupK]   ?: d.autoBackup,
            defaultFonts       = p[defaultFontsK] ?: d.defaultFonts,
            lyricParts         = (p[lyricPartsK]  ?: d.lyricParts).coerceIn(1, 3),
            islandLyrics       = p[islandLyK]     ?: d.islandLyrics,
            islandLyricsExpanded = p[islandLyXK]  ?: d.islandLyricsExpanded,
            shareStyle         = p[shStyle]       ?: d.shareStyle,
            shareRatio         = p[shRatio]       ?: d.shareRatio,
            shareTint          = p[shTint]        ?: d.shareTint,
            shareFont          = p[shFont]        ?: d.shareFont,
            shareTextAlign     = p[shTextAlign]   ?: d.shareTextAlign,
            shareShowTrack     = p[shTrack]       ?: d.shareShowTrack,
            shareShowAlbum     = p[shAlbum]       ?: d.shareShowAlbum,
            shareShowBrand     = p[shBrand]       ?: d.shareShowBrand,
            shareShowProgress  = p[shProgress]    ?: d.shareShowProgress,
            shareWave           = p[shWave]        ?: d.shareWave,
            shareFormat         = p[shFormat]      ?: d.shareFormat,
            shareTextScale     = (p[shTextScale]  ?: d.shareTextScale).coerceIn(0.8f, 1.25f),
            shareLyricScale    = (p[shLyricScale] ?: d.shareLyricScale).coerceIn(0.8f, 1.3f),
            shareCoverScale    = (p[shCoverScale] ?: d.shareCoverScale).coerceIn(0.8f, 1.18f),
            colorProfile       = p[cpOn]          ?: d.colorProfile,
            colorMode          = p[cpMode]        ?: d.colorMode,
            colorPreset        = (p[cpPreset]     ?: d.colorPreset).coerceAtLeast(0),
            colorHue           = (p[cpHue]        ?: d.colorHue).coerceIn(0f, 360f),
            colorBright        = (p[cpBright]     ?: d.colorBright).coerceIn(0.5f, 1f),
            reelTemplate       = p[reelTplK]      ?: d.reelTemplate,
            reelOled           = p[reelOledK]     ?: d.reelOled,
            reelCamera         = p[reelCameraK]   ?: d.reelCamera,
            fullScreenApp      = p[fullScreenK]   ?: d.fullScreenApp,
            swipeGain          = (p[swipeGainK] ?: d.swipeGain).coerceIn(1f, 3f),
            lockOverApp        = p[lockOverK] ?: d.lockOverApp,
            lockReturn         = p[lockReturnK] ?: d.lockReturn,
            lockClock          = p[lockClockK] ?: d.lockClock,
            lockEq             = p[lockEqK] ?: d.lockEq,
            lockEqColor        = (p[lockEqColorK] ?: d.lockEqColor).takeIf { it in setOf("ACCENT", "PRISM", "WHITE", "LED") } ?: d.lockEqColor,
            lockLyrics         = p[lockLyricsK] ?: d.lockLyrics,
            lockSeek           = p[lockSeekK] ?: d.lockSeek,
            lockBattery        = p[lockBatteryK] ?: d.lockBattery,
            lockCover          = (p[lockCoverK] ?: d.lockCover).takeIf { it in setOf("WIDE", "SQUARE", "ROUND", "HIDDEN") } ?: d.lockCover,
            lockBg             = (p[lockBgK] ?: d.lockBg).takeIf { it in setOf("AURA", "ART", "BLACK") } ?: d.lockBg,
            lockFlow           = p[lockFlowK] ?: d.lockFlow,
            powerSaver         = p[saverKey] ?: false,
        )
    }

    fun flow(c: Context): Flow<ExtraPrefs> = c.applicationContext.ds.data.map { read(it) }

    suspend fun update(c: Context, f: (ExtraPrefs) -> ExtraPrefs) {
        c.applicationContext.ds.edit { e ->
            val n = f(read(e))
            e[waveSeek]      = n.waveSeek
            e[stickReact]    = n.stickReact
            e[stickAcc]      = n.stickAccessories
            e[charStyleKey]  = n.charStyle
            e[stickLoud]     = n.stickLoud
            e[islandMode]    = n.islandMode
            e[islandFollowTheme] = n.islandFollowTheme
            e[islandChange]  = n.islandExpandOnChange
            e[islandStick]   = n.islandShowStick
            e[islandWave]    = n.islandShowWave
            e[islandBottom]  = n.islandAtBottom
            e[islandOffset]  = n.islandOffsetDp
            e[islandScale]   = n.islandScale
            e[islandOpacity] = n.islandOpacity
            e[islandTap]     = n.islandTap
            e[islandDouble]  = n.islandDouble
            e[islandLong]    = n.islandLong
            e[islandSwipeX]  = n.islandSwipeX
            e[islandSwipeUp] = n.islandSwipeUp
            e[peek]          = n.peek
            // Remove legacy, unused Chamber-only values (including the old PIN hash).
            e.remove(booleanPreferencesKey("x_chTested"))
            e.remove(stringPreferencesKey("x_chPin"))
            e.remove(booleanPreferencesKey("x_chLock"))
            e[miniStyleK]    = n.miniStyle
            e[startPageK]    = n.startPage
            e[homeOnK]       = n.homeEnabled
            e[offlineK]      = n.offlineMode
            e[homeHeroK]     = n.homeHero
            e[greetK]        = n.showGreeting
            e[showSongTagsK] = n.showSongTags
            e[songFillK]     = n.songFill
            e[fxAnimK]       = n.fxAnim
            e[fxOptK]        = n.fxOptimized
            e[autoBackupK]   = n.autoBackup
            e[lyricPartsK]   = n.lyricParts
            e[defaultFontsK] = n.defaultFonts
            e[islandLyK]     = n.islandLyrics
            e[islandLyXK]    = n.islandLyricsExpanded
            e[shStyle]       = n.shareStyle
            e[shRatio]       = n.shareRatio
            e[shTint]        = n.shareTint
            e[shFont]        = n.shareFont
            e[shTextAlign]   = n.shareTextAlign
            e[shTrack]       = n.shareShowTrack
            e[shAlbum]       = n.shareShowAlbum
            e[shBrand]       = n.shareShowBrand
            e[shProgress]    = n.shareShowProgress
            e[shWave]        = n.shareWave
            e[shFormat]      = n.shareFormat
            e[shTextScale]   = n.shareTextScale.coerceIn(0.8f, 1.25f)
            e[shLyricScale]  = n.shareLyricScale.coerceIn(0.8f, 1.3f)
            e[shCoverScale]  = n.shareCoverScale.coerceIn(0.8f, 1.18f)
            e[cpOn]          = n.colorProfile
            e[cpMode]        = n.colorMode
            e[cpPreset]      = n.colorPreset
            e[cpHue]         = n.colorHue
            e[cpBright]      = n.colorBright
            e[reelTplK]      = n.reelTemplate
            e[reelOledK]     = n.reelOled
            e[reelCameraK]   = n.reelCamera
            e[fullScreenK]   = n.fullScreenApp
            e[swipeGainK]    = n.swipeGain.coerceIn(1f, 3f)
            e[lockOverK]     = n.lockOverApp
            e[lockReturnK]   = n.lockReturn
            e[lockClockK]    = n.lockClock
            e[lockEqK]       = n.lockEq
            e[lockEqColorK]  = n.lockEqColor
            e[lockLyricsK]   = n.lockLyrics
            e[lockSeekK]     = n.lockSeek
            e[lockBatteryK]  = n.lockBattery
            e[lockCoverK]    = n.lockCover
            e[lockBgK]       = n.lockBg
            e[lockFlowK]     = n.lockFlow
        }
    }
}
