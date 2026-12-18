package com.khaas.player.settings

import android.content.Context
import com.khaas.player.data.UriGuard
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first

val Context.ds by preferencesDataStore("settings")

/** The Home sections that can be switched off in Settings: id to (title, what it is). */
val HOME_SECTIONS: List<Triple<String, String, String>> = listOf(
    Triple("pills", "Quick action buttons", "The row of Shuffle all, Favourites, Recent, Top songs, All songs and Games."),
    Triple("week", "This week card", "Your listening time and day streak."),
    Triple("jump", "Jump back in", "Big covers of what you played recently."),
    Triple("mixes", "Made for you", "Random picks, On repeat and Rediscover mixes."),
    Triple("added", "Recently added", "The newest songs in your library."),
    Triple("repeat", "On repeat", "Your most played songs."),
    Triple("favs", "Favourites row", "Songs you hearted."),
    Triple("artists", "Artists", "Your top artists."),
    Triple("genres", "Genres", "Genre shortcuts."),
    Triple("genrechart", "Music mix chart", "A pie chart of your songs by genre / language."),
    Triple("library", "Your library card", "Song, album and artist counts, opens the Library."),
    Triple("upcoming", "Coming up", "Festivals and special days that are coming.")
)

data class Prefs(
    val bitPerfect: Boolean = false,
    val eqEnabled: Boolean = true,
    val eqGains: List<Float> = List(10) { 0f },
    val preampDb: Float = 0f,
    val blurGlass: Boolean = true,
    val animations: Boolean = true,
    val onlineLyrics: Boolean = true,
    val autoAlignWords: Boolean = true,            // time words with the on-device Whisper model by itself when only line-synced lyrics exist (never downloads the model)
    val lyricsSource: String = "ONLINE_FIRST", // EMBEDDED_ONLY | ONLINE_ONLY | EMBEDDED_FIRST | ONLINE_FIRST
    val lyricsProvider: String = "AUTO",         // AUTO | LRCLIB | NETEASE | OVH
    val lyricsPrimary: Boolean = false,
    val onlineArt: Boolean = true,
    val sleepDetect: Boolean = false,
    val sleepMinutes: Int = 20,
    val theme: String = "LENS",                  // LENS | TRANSPARENT | IPOD | CLASSIC (old GLASS / EXPERIMENTAL fall back to LENS, MATERIAL_YOU to CLASSIC)
    val appearance: String = "AUTO",             // AUTO | LIGHT | DARK
    val hideStatusBar: Boolean = true,
    val fps: Int = 0,                            // 0 = system default, else preferred refresh rate
    val lite: Boolean = false,
    val gestures: Boolean = true,
    val fadeSec: Int = 2,
    val desktopLyrics: Boolean = false,
    val lockScreenPlayer: Boolean = false,
    val lyricsOpacity: Float = 0.55f,
    val shakeSkip: Boolean = false,
    // ---- Performance & Effects: every item has its own preference; none overrides another ----
    val perfPreset: String = "CUSTOM",           // CUSTOM | LITE | BALANCED | PREMIUM (just a label for the last preset applied)
    val adaptivePerf: Boolean = true,
    val animatedArt: Boolean = false,
    val artBlurBg: Boolean = true,               // blurred album-art background
    val dynamicColor: Boolean = true,            // accent colour from artwork
    val lyricsAnim: Boolean = true,
    val bgAnim: Boolean = false,
    val transitionAnim: Boolean = true,
    val artPreload: Boolean = false,
    val hiResArt: Boolean = false,
    val bgScan: Boolean = true,
    // ---- playback / system behaviour ----
    val trackListening: Boolean = true,          // keep a private, on-device log of how long you listen and to what
    val notifStyle: String = "SYSTEM",           // SYSTEM = Android's own media player card, CUSTOM = Khaas notification
    val exitOnClose: Boolean = true,            // closing the app (back or swipe from recents) also stops the music and the service
    val stopOnZeroVolume: Boolean = false,       // pause when the media volume reaches 0
    val mixWithOthers: Boolean = false,          // do not take audio focus: play together with other apps
    val speed: Float = 1f,
    val pitch: Float = 1f,
    val skipSilence: Boolean = false,
    val saveNextToMusic: Boolean = false,        // allow reading legacy .lrc/.elrc and folder cover sidecars
    val sortKey: String = "TITLE",               // TITLE | ARTIST | ALBUM | DATE_ADDED | DURATION | YEAR
    val sortAsc: Boolean = true,
    val notifBtns: String = "HEART,SHUFFLE",     // two extra notification buttons: HEART | SHUFFLE | REPEAT | CLOSE
    // Lyrics panel and enhanced-LRC word timing data.
    val lyricsExpand: String = "OVERLAY",        // OVERLAY = sheet overlays the player; FOCUS = player content contracts
    val lyricsCharacters: Boolean = true,          // Genre-matched stick figures animate along the expanded lyrics panel
    val keepScreenAwake: Boolean = false,          // Coffee control: prevent timeout while player is visible
    val animationCacheTreeUri: String? = null,     // SAF folder selected by the user; null = app-private cache
    val animationSetupDone: Boolean = false,       // one-time choice for animation cache storage/preparation
    val elrcSources: String = "AUTO",              // AUTO = by language (see SourcePlan), or a comma list of source keys, first = highest priority
    val elrcSaveNextToMusic: Boolean = true,       // store found / edited word-synced lyrics as Song.elrc in the song's own folder (needs All files access)
    val glassOpacity: Float = 0.35f,               // Transparent / Lens Glass: 0 = clearest, 1 = most solid
    val lyricsArtBlur: Float = 0.6f,               // Lens Glass: blur of the cover art behind expanded lyrics (0 = sharp)
    val homeHidden: String = "",                   // comma-separated Home sections the user switched off (see HOME_SECTIONS)
    val quickFab: Boolean = true,                  // Optional Library quick actions (top, locate, shuffle)
    val lensBackdrop: String = "AURORA",           // OFF | AURORA
    val lensFocusLyrics: Boolean = true,            // Focus glow and distance blur in Lens lyrics
    val lyricsScale: Float = 1f,                    // Lyrics text size multiplier (0.8 .. 1.5)
    val lyricsCenter: Boolean = false,              // Centre the lyrics instead of left-aligned
    val glassHaptics: Boolean = true,               // Lens: a light tick when you press glass buttons
    val powerSaver: Boolean = false,                // Battery power saver: Classic look, no animations, no optional effects (stored choices stay untouched)
    val ipodSkin: String = "AUTO",                  // iPod skin: AUTO (silver in light mode, black in dark mode) | SILVER | BLACK | gradient skins (AURORA, SUNSET, OCEAN, MIDNIGHT, FOREST, ROSE, GRAPHITE, KAWAII, SEA, CATMOUSE, PRANK, LOVE, TIKI) | CUSTOM (own picture)
    val ipodScreen: String = "CLASSIC",             // iPod LCD style: CLASSIC | BLUE | NIGHT | GREEN | AMBER
    val ipodSkinUri: String? = null                 // image the user picked as their own iPod skin (used when ipodSkin = CUSTOM)
)

class SettingsStore(private val c: Context) {
    private val bit = booleanPreferencesKey("bit"); private val eq = booleanPreferencesKey("eq")
    private val gains = stringPreferencesKey("gains"); private val pre = floatPreferencesKey("pre")
    private val blur = booleanPreferencesKey("blur"); private val anim = booleanPreferencesKey("anim")
    private val ol = booleanPreferencesKey("ol"); private val aaw = booleanPreferencesKey("autoAlignWords"); private val src = stringPreferencesKey("src2")   // "src" held the old EMBEDDED_FIRST default; a new key moves everyone to online-first once
    private val prov = stringPreferencesKey("prov"); private val lp = booleanPreferencesKey("lp")
    private val art = booleanPreferencesKey("art"); private val sd = booleanPreferencesKey("sd")
    private val sm = intPreferencesKey("sm"); private val th = stringPreferencesKey("th")
    private val app = stringPreferencesKey("app"); private val hsb = booleanPreferencesKey("hsb")
    private val fps = intPreferencesKey("fps"); private val lite = booleanPreferencesKey("lite")
    private val ges = booleanPreferencesKey("ges"); private val fade = intPreferencesKey("fade")
    private val dl = booleanPreferencesKey("dl"); private val lsp = booleanPreferencesKey("lsp")
    private val lop = floatPreferencesKey("lop"); private val shk = booleanPreferencesKey("shk")

    private val pPreset = stringPreferencesKey("pPreset"); private val pAdapt = booleanPreferencesKey("pAdapt")
    private val pAArt = booleanPreferencesKey("pAArt"); private val pBlurBg = booleanPreferencesKey("pBlurBg")
    private val pDyn = booleanPreferencesKey("pDyn"); private val pLyA = booleanPreferencesKey("pLyA")
    private val pBgA = booleanPreferencesKey("pBgA")
    private val pTr = booleanPreferencesKey("pTr"); private val pPre = booleanPreferencesKey("pPre")
    private val pHi = booleanPreferencesKey("pHi"); private val pScan = booleanPreferencesKey("pScan")
    private val kTrack = booleanPreferencesKey("kTrack"); private val kNStyle = stringPreferencesKey("kNStyle")
    private val kExit = booleanPreferencesKey("kExit"); private val kZero = booleanPreferencesKey("kZero")
    private val kMix = booleanPreferencesKey("kMix"); private val kSpd = floatPreferencesKey("kSpd")
    private val kPch = floatPreferencesKey("kPch"); private val kSil = booleanPreferencesKey("kSil")
    private val kSide = booleanPreferencesKey("kSide"); private val kSort = stringPreferencesKey("kSort")
    private val kAsc = booleanPreferencesKey("kAsc"); private val kNotif = stringPreferencesKey("kNotif")
    private val lxm = stringPreferencesKey("lxm"); private val lch = booleanPreferencesKey("lch")
    private val eSrc = stringPreferencesKey("eSrc"); private val eSave = booleanPreferencesKey("eSave")
    private val gOp = floatPreferencesKey("glassOpacity")
    private val lab = floatPreferencesKey("lyricsArtBlur")
    private val quickFabKey = booleanPreferencesKey("quickFab")
    private val homeHiddenKey = stringPreferencesKey("homeHidden")
    private val lensBackdropKey = stringPreferencesKey("lensBackdrop")
    private val lyricsScaleKey = floatPreferencesKey("lyricsScale")
    private val lyricsCenterKey = booleanPreferencesKey("lyricsCenter")
    private val glassHapticsKey = booleanPreferencesKey("glassHaptics")
    private val lensFocusLyricsKey = booleanPreferencesKey("lensFocusLyrics")
    private val powerSaverKey = booleanPreferencesKey("powerSaver")
    private val ipodSkinKey = stringPreferencesKey("ipodSkin")
    private val ipodScreenKey = stringPreferencesKey("ipodScreen")
    private val ipodSkinUriKey = stringPreferencesKey("ipodSkinUri")
    private val keepAwake = booleanPreferencesKey("keepAwake")
    private val animationTree = stringPreferencesKey("animationTree")
    private val animationSetup = booleanPreferencesKey("animationSetup")
    private val khaasPerfMigrated = booleanPreferencesKey("khaasPerfMigrated")

    private fun read(p: Preferences): Prefs {
        val oldAnim = p[anim] ?: true       // existing installs: new animation switches start from the old single one
        return readWith(p, oldAnim)
    }

    private fun readWith(p: Preferences, oldAnim: Boolean) = Prefs(
        bitPerfect = p[bit] ?: false,
        eqEnabled = p[eq] ?: true,
        eqGains = p[gains]?.split(",")?.mapNotNull { it.toFloatOrNull() }?.takeIf { it.size == 10 } ?: List(10) { 0f },
        preampDb = p[pre] ?: 0f,
        blurGlass = p[blur] ?: true,
        animations = p[anim] ?: true,
        onlineLyrics = p[ol] ?: true,
        autoAlignWords = p[aaw] ?: true,
        lyricsSource = p[src] ?: "ONLINE_FIRST",
        lyricsProvider = p[prov] ?: "AUTO",
        lyricsPrimary = p[lp] ?: false,
        onlineArt = p[art] ?: true,
        sleepDetect = p[sd] ?: false,
        sleepMinutes = p[sm] ?: 20,
        theme = p[th] ?: "LENS",
        appearance = p[app] ?: "AUTO",
        hideStatusBar = p[hsb] ?: true,
        fps = p[fps] ?: 0,
        lite = p[lite] ?: false,
        gestures = p[ges] ?: true,
        fadeSec = p[fade] ?: 2,
        desktopLyrics = p[dl] ?: false,
        lockScreenPlayer = p[lsp] ?: false,
        lyricsOpacity = p[lop] ?: 0.55f,
        shakeSkip = p[shk] ?: false,
        perfPreset = p[pPreset] ?: "CUSTOM", adaptivePerf = p[pAdapt] ?: true,
        animatedArt = p[pAArt] ?: false, artBlurBg = p[pBlurBg] ?: (p[blur] ?: true), dynamicColor = p[pDyn] ?: true,
        lyricsAnim = p[pLyA] ?: oldAnim, bgAnim = p[pBgA] ?: false,
        transitionAnim = p[pTr] ?: oldAnim, artPreload = p[pPre] ?: false,
        hiResArt = p[pHi] ?: false, bgScan = p[pScan] ?: true,
        exitOnClose = p[kExit] ?: true, trackListening = p[kTrack] ?: true, notifStyle = p[kNStyle] ?: "SYSTEM", stopOnZeroVolume = p[kZero] ?: false, mixWithOthers = p[kMix] ?: false,
        speed = p[kSpd] ?: 1f, pitch = p[kPch] ?: 1f, skipSilence = p[kSil] ?: false,
        saveNextToMusic = p[kSide] ?: false, sortKey = p[kSort] ?: "TITLE", sortAsc = p[kAsc] ?: true,
        notifBtns = p[kNotif] ?: "HEART,SHUFFLE",
        lyricsExpand = p[lxm] ?: "OVERLAY",
        lyricsCharacters = p[lch] ?: true,
        keepScreenAwake = p[keepAwake] ?: false,
        animationCacheTreeUri = p[animationTree],
        animationSetupDone = p[animationSetup] ?: false,
        elrcSources = p[eSrc] ?: "AUTO", elrcSaveNextToMusic = p[eSave] ?: true,
        glassOpacity = (p[gOp] ?: 0.35f).coerceIn(0f, 1f),
        lyricsArtBlur = (p[lab] ?: 0.6f).coerceIn(0f, 1f),
        quickFab = p[quickFabKey] ?: true,
        homeHidden = p[homeHiddenKey] ?: "",
        lensBackdrop = if (p[lensBackdropKey] == "OFF") "OFF" else "AURORA",   // the old ALBUM option no longer exists
        lensFocusLyrics = p[lensFocusLyricsKey] ?: true,
        lyricsScale = (p[lyricsScaleKey] ?: 1f).coerceIn(0.8f, 1.5f),
        lyricsCenter = p[lyricsCenterKey] ?: false,
        glassHaptics = p[glassHapticsKey] ?: true,
        powerSaver = p[powerSaverKey] ?: false,
        ipodSkin = p[ipodSkinKey] ?: "AUTO",
        ipodScreen = p[ipodScreenKey] ?: "CLASSIC",
        ipodSkinUri = UriGuard.restoredSkinUri(p[ipodSkinUriKey])
    )

    val flow = c.ds.data.map { read(it) }

    /** See [FirstRunDefaults]. Must run before anything else writes to the settings file. */
    suspend fun applyFirstRunDefaults() {
        val hz = maxRefreshRate()
        c.ds.edit { FirstRunDefaults.apply(it, hz) }
    }

    /** Fastest refresh rate at the screen's current resolution, rounded like the choices in Settings; 0 = unknown. */
    private fun maxRefreshRate(): Int = runCatching {
        val display = c.getSystemService(android.hardware.display.DisplayManager::class.java)
            .getDisplay(android.view.Display.DEFAULT_DISPLAY)
        val cur = display.mode
        display.supportedModes
            .filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
            .maxOf { it.refreshRate }
            .let { Math.round(it) }
    }.getOrDefault(0)

    /** One-time rebrand migration: reduce optional visuals on existing installs, without touching audio or EQ settings. */
    suspend fun migrateKhaasPerformanceDefaults() {
        val done = c.ds.data.map { it[khaasPerfMigrated] == true }.first()
        if (done) return
        update { old ->
            old.copy(
                perfPreset = "CUSTOM",
                adaptivePerf = true,
                animatedArt = false,
                bgAnim = false,
                artPreload = false
            )
        }
        c.ds.edit { it[khaasPerfMigrated] = true }
    }

    suspend fun update(f: (Prefs) -> Prefs) = c.ds.edit { e ->
        val n = f(read(e))
        e[bit] = n.bitPerfect; e[eq] = n.eqEnabled; e[gains] = n.eqGains.joinToString(",")
        e[pre] = n.preampDb; e[blur] = n.blurGlass
        e[anim] = n.animations; e[ol] = n.onlineLyrics; e[aaw] = n.autoAlignWords; e[src] = n.lyricsSource; e[prov] = n.lyricsProvider
        e[lp] = n.lyricsPrimary; e[art] = n.onlineArt; e[sd] = n.sleepDetect; e[sm] = n.sleepMinutes
        e[th] = n.theme; e[app] = n.appearance; e[hsb] = n.hideStatusBar; e[fps] = n.fps
        e[lite] = n.lite; e[ges] = n.gestures; e[fade] = n.fadeSec; e[dl] = n.desktopLyrics; e[lsp] = n.lockScreenPlayer; e[lop] = n.lyricsOpacity; e[shk] = n.shakeSkip
        e[pPreset] = n.perfPreset; e[pAdapt] = n.adaptivePerf; e[pAArt] = n.animatedArt; e[pBlurBg] = n.artBlurBg
        e[pDyn] = n.dynamicColor; e[pLyA] = n.lyricsAnim
        e[pBgA] = n.bgAnim; e[pTr] = n.transitionAnim; e[pPre] = n.artPreload
        e[pHi] = n.hiResArt; e[pScan] = n.bgScan
        e[kTrack] = n.trackListening; e[kNStyle] = n.notifStyle
        e[kExit] = n.exitOnClose; e[kZero] = n.stopOnZeroVolume; e[kMix] = n.mixWithOthers
        e[kSpd] = n.speed; e[kPch] = n.pitch; e[kSil] = n.skipSilence
        e[kSide] = n.saveNextToMusic; e[kSort] = n.sortKey; e[kAsc] = n.sortAsc; e[kNotif] = n.notifBtns
        e[lxm] = if (n.lyricsExpand == "FOCUS") "FOCUS" else "OVERLAY"
        e[lch] = n.lyricsCharacters
        e[keepAwake] = n.keepScreenAwake
        if (n.animationCacheTreeUri == null) e.remove(animationTree) else e[animationTree] = n.animationCacheTreeUri
        e[animationSetup] = n.animationSetupDone
        e[gOp] = n.glassOpacity.coerceIn(0f, 1f)
        e[lab] = n.lyricsArtBlur.coerceIn(0f, 1f)
        e[quickFabKey] = n.quickFab
        e[homeHiddenKey] = n.homeHidden
        e[lensBackdropKey] = n.lensBackdrop
        e[lyricsScaleKey] = n.lyricsScale.coerceIn(0.8f, 1.5f)
        e[lyricsCenterKey] = n.lyricsCenter
        e[glassHapticsKey] = n.glassHaptics
        e[lensFocusLyricsKey] = n.lensFocusLyrics
        e[powerSaverKey] = n.powerSaver
        e[ipodSkinKey] = n.ipodSkin
        e[ipodScreenKey] = n.ipodScreen
        if (n.ipodSkinUri == null) e.remove(ipodSkinUriKey) else e[ipodSkinUriKey] = n.ipodSkinUri
        e[eSrc] = com.khaas.player.lyrics.SourcePlan.sanitize(n.elrcSources); e[eSave] = n.elrcSaveNextToMusic
    }
}


/** True when Home section [id] is switched on (everything is on by default). */
fun Prefs.homeShows(id: String): Boolean = id !in homeHidden.split(',')
