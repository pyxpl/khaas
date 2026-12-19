package com.khaas.player.ui

import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.viewModels
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.LocalOverscrollConfiguration
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import com.khaas.player.settings.ExtraStore
import com.khaas.player.playback.PlaybackCmd

class MainActivity : ComponentActivity() {
    private val guardVm: PlayerVM by viewModels()
    internal var refreshBoost: RefreshBoost? = null
    /** True when the playback service brought Khaas up only to show the lock-screen player (Settings > Lock screen). */
    internal var lockLaunched by androidx.compose.runtime.mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // started for the lock screen: it must be allowed to show above the phone's own lock screen from the very first frame
        if (intent?.action == PlaybackCmd.LOCK_SHOW) { setShowWhenLocked(guardVm.now != null); lockLaunched = true }
        if (savedInstanceState == null) handleViewIntent(intent)
        addOnNewIntentListener { handleViewIntent(it) }      // singleTask: a second "Open with" while the app is already open
        setContent {
            val vm: PlayerVM = viewModel()
            com.khaas.player.ui.MotionRoot { KhaasApp(vm) }
            com.khaas.player.CrashReportDialog()
        }
    }
    /** "Open with Khaas": play the tapped audio file. */
    private fun handleViewIntent(i: Intent?) {
        val action = i?.action
        when (action) {
            Intent.ACTION_VIEW -> i?.data?.let { guardVm.playExternal(it) }
            PlaybackCmd.NOTIF_UP_NEXT,
            PlaybackCmd.NOTIF_DOWNLOAD_LYRICS,
            PlaybackCmd.NOTIF_EDIT_LYRICS -> guardVm.requestNotificationAction(action)
            PlaybackCmd.LOCK_SHOW -> { setShowWhenLocked(guardVm.now != null); lockLaunched = true }
            PlaybackCmd.WIDGET_SHUFFLE -> guardVm.shuffleAll()
        }
    }
    override fun onDestroy() {
        // back button / finish with "Exit completely when closed": stop the music and the service too
        if (isFinishing && guardVm.rawPrefs.value.exitOnClose) guardVm.exitApp()
        super.onDestroy()
    }
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN || ev.actionMasked == android.view.MotionEvent.ACTION_MOVE) refreshBoost?.touch()
        return super.dispatchTouchEvent(ev)
    }
    override fun onStart() { super.onStart(); AppState.updateForeground(true); guardVm.syncNow()
        lifecycleScope.launch { runCatching { com.khaas.player.lyrics.WhisperRunner.persist(applicationContext) } }
    }
    override fun onStop() {
        super.onStop()
        AppState.updatePagerMoving(false)
        AppState.updateForeground(false)
        com.khaas.player.data.Backup.auto(this)
    }
    override fun onTrimMemory(level: Int) { super.onTrimMemory(level); guardVm.trimMemory(level) }
}

/** Asks the screen for 60 / 90 / 120 Hz (0 = leave it to Android). */
fun applyRefresh(act: ComponentActivity, fps: Int) {
    val w = act.window
    val lp = w.attributes
    if (fps <= 0) {
        lp.preferredDisplayModeId = 0
        lp.preferredRefreshRate = 0f
    } else {
        val d = act.display
        if (d != null) {
            val cur = d.mode
            val best = d.supportedModes
                .filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
                .minByOrNull { abs(it.refreshRate - fps) }
            if (best != null) lp.preferredDisplayModeId = best.modeId
        }
        lp.preferredRefreshRate = fps.toFloat()
    }
    w.attributes = lp
}

@OptIn(ExperimentalFoundationApi::class)
@Composable fun KhaasApp(vm: PlayerVM) {
    val p by vm.prefs.collectAsState()
    val theme = remember(p.theme) { themeOf(p.theme) }
    val sysDark = isSystemInDarkTheme()
    val dark = when (p.appearance) { "LIGHT" -> false; "DARK" -> true; else -> sysDark }
    val xp by rememberExtra()
    val now = vm.now
    val act = LocalContext.current as ComponentActivity
    // Power saver keeps its full reduced-motion mode. During a tab swipe we temporarily pause decorative motion only.
    val saver = p.powerSaver
    val xpUsed = if (saver) xp.copy(colorProfile = false) else xp

    LaunchedEffect(dark) {
        val t = android.graphics.Color.TRANSPARENT
        val st = if (dark) SystemBarStyle.dark(t) else SystemBarStyle.light(t, t)
        act.enableEdgeToEdge(st, st)
    }
    LaunchedEffect(p.fps) { applyRefresh(act, p.fps) }
    // Smoothness without the battery bill: with "Auto" refresh the screen is asked for its fastest mode only while a finger
    // is moving or something animates, then it goes back to the system's own choice a moment later. The power saver never boosts.
    DisposableEffect(act, p.fps, saver) {
        val boost = if (p.fps == 0 && !saver) RefreshBoost(act) else null
        (act as? MainActivity)?.refreshBoost = boost
        onDispose { (act as? MainActivity)?.refreshBoost = null; boost?.stop() }
    }
    // the lock-screen player may show over the phone's own lock screen
    LaunchedEffect(p.lockScreenPlayer, now != null) { act.setShowWhenLocked(p.lockScreenPlayer && now != null) }

    val songTagsOn by rememberExtra()          // read once here, so song rows do not each open their own settings reader
    // our own spring-bounce replaces Android's default stretch overscroll
    CompositionLocalProvider(
        LocalShowSongTags provides songTagsOn.showSongTags,
        LocalOverscrollConfiguration provides null,
        LocalGlassHaptics provides (theme.isLensLayout && p.glassHaptics),
        LocalReduceMotion provides saver
    ) {
        KhaasTheme(theme, dark,
            when {
                theme.isLensLayout -> if (dark) LensAccent else LensAccentLight
                theme == AppTheme.CLASSIC -> ColorProfile.accent(xpUsed, now?.accent)
                theme == AppTheme.DOODLE -> doodleAccent(dark)
                theme == AppTheme.SPIDER -> spiderAccent(dark)
                theme.isPack -> packAccent(theme, dark)
                else -> now?.accent ?: DefaultAccent
            }, p.blurGlass, vm.glassOpacity) {
            Surface(Modifier.fillMaxSize(), color = Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground) {
                val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { vm.autoScan() }
                var cachePreparationStarted by rememberSaveable { mutableStateOf(false) }
                val animationFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
                    if (uri != null) {
                        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        val persisted = runCatching { act.contentResolver.takePersistableUriPermission(uri, flags) }.isSuccess
                        if (persisted) {
                            p.animationCacheTreeUri?.takeIf { it != uri.toString() }?.let { old ->
                                runCatching { act.contentResolver.releasePersistableUriPermission(Uri.parse(old), flags) }
                            }
                            vm.update { it.copy(animationCacheTreeUri = uri.toString(), animationSetupDone = true) }
                            AnimationCache.enqueue(act.applicationContext, uri.toString())
                            cachePreparationStarted = true
                        } else {
                            android.widget.Toast.makeText(act, "Khaas couldn't keep access to that folder. Please choose another folder or use private storage.", android.widget.Toast.LENGTH_LONG).show()
                        }
                    }
                }
                // WorkManager (a small database) is only started once the first screen is already drawn
                val cacheWorkInfos by produceState<List<WorkInfo>>(emptyList(), act) {
                    delay(1200)
                    WorkManager.getInstance(act).getWorkInfosForUniqueWorkFlow(AnimationCache.WORK_NAME).collect { value = it }
                }
                val cacheSucceeded = cacheWorkInfos.count { it.state == WorkInfo.State.SUCCEEDED }
                val cacheRunning = cacheWorkInfos.any { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED }
                val cacheProgress = maxOf(
                    cacheWorkInfos.maxOfOrNull { it.progress.getInt("progress", 0) } ?: 0,
                    cacheSucceeded * 100 / cacheWorkInfos.size.coerceAtLeast(1)
                ).coerceIn(0, 100)
                val cacheError = cacheWorkInfos.firstOrNull { it.state == WorkInfo.State.FAILED }?.outputData?.getString("error")
                // 0 Home · 1 Library · 2 EQ · 3 Settings. The start page comes from Settings; -1 = not read yet (a few ms).
                var tab by rememberSaveable { mutableIntStateOf(-1) }
                val extra by rememberExtra()
                val startPage by produceState<String?>(null) { value = ExtraStore.flow(act.applicationContext).first().startPage }
                val homeOn = extra.homeEnabled
                LaunchedEffect(startPage) { if (tab < 0 && startPage != null) tab = if (startPage == "LIBRARY" || !homeOn) 1 else 0 }
                // Home switched off in Settings: if we were on it, fall to Library. Library / EQ / Settings keep their own numbers.
                LaunchedEffect(homeOn) { if (!homeOn && tab == 0) tab = 1 }
                val tabNow = if (!homeOn && tab <= 0) 1 else tab.coerceAtLeast(0)
                // swipe left / right on a screen to move to the next / previous tab (rows that scroll sideways keep their own swipe)
                val tabOrder = remember(homeOn) { if (homeOn) listOf(0, 1, 2, 3) else listOf(1, 2, 3) }
                // power saver only: a plain threshold swipe, no finger-following animation
                val swipeTab: (Int) -> Unit = { dir ->
                    tabOrder.getOrNull(tabOrder.indexOf(tabNow) + dir)?.let { tab = it }
                }
                val miniOrb = when (extra.miniStyle) { "ORB" -> true; "SLAB" -> false; else -> theme.isLensLayout }
                var locateRequest by rememberSaveable { mutableIntStateOf(0) }
                var showPlayer by rememberSaveable { mutableStateOf(false) }
                LaunchedEffect(vm.pendingDetail) { if (vm.pendingDetail != null) { tab = 1; showPlayer = false } }
                val pendingNotificationAction = vm.pendingNotificationAction
                LaunchedEffect(pendingNotificationAction, now?.mediaId) {
                    if (pendingNotificationAction != null && now != null) {
                        showPlayer = true
                        when (pendingNotificationAction) {
                            PlaybackCmd.NOTIF_DOWNLOAD_LYRICS -> {
                                vm.searchOnlineLyrics()
                                vm.consumeNotificationAction()
                            }
                            PlaybackCmd.NOTIF_EDIT_LYRICS -> {
                                vm.openEditor()
                                vm.consumeNotificationAction()
                            }
                            // Up next is consumed by the player surface so it can open the correct tab for the active theme.
                        }
                    }
                }
                var showKhaasWelcome by rememberSaveable { mutableStateOf(true) }
                // The tabs are only composed once the welcome has preloaded Home's data, so the welcome animation owns the CPU
                // and the first real screen appears complete, not half-drawn.
                var uiReady by rememberSaveable { mutableStateOf(false) }
                val screenFor: @Composable (Int) -> Unit = { t ->
                  if (showKhaasWelcome && !uiReady) Box(Modifier.fillMaxSize()) else
                    when (t) {
                        0 -> HomeScreen(vm, onLibrary = { tab = 1 }, onOpenPlayer = { showPlayer = true })
                        1 -> LibraryScreen(vm, locateRequest)
                        2 -> EqScreen(vm)
                        else -> SettingsScreen(vm)
                    }
                }
                var miniHidden by rememberSaveable { mutableStateOf(false) }
                LaunchedEffect(now?.mediaId) { miniHidden = false }
                LaunchedEffect(vm.playing) { if (vm.playing) miniHidden = false }
                val miniVisible = now != null && !miniHidden
                val locateCurrent: () -> Unit = { tab = 1; locateRequest++ }
                var showAnimationSetup by rememberSaveable { mutableStateOf(false) }
                LaunchedEffect(showKhaasWelcome, p.animationSetupDone) {
                    // live animations are the default now: no more cache prompt on first start
                    if (!showKhaasWelcome && !p.animationSetupDone) vm.update { it.copy(animationSetupDone = true) }
                    if (!showKhaasWelcome && p.animationSetupDone) {
                        perms.launch(arrayOf(Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.POST_NOTIFICATIONS))
                    }
                }
                val view = LocalView.current
                val fullApp = extra.fullScreenApp
                LaunchedEffect(showPlayer, p.hideStatusBar, fullApp) {
                    val c = WindowCompat.getInsetsController(act.window, view)
                    // Let content use the camera cutout area while the status bar is hidden.
                    act.window.attributes = act.window.attributes.also {
                        it.layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
                    if (fullApp || (showPlayer && p.hideStatusBar)) {
                        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                        c.hide(WindowInsetsCompat.Type.statusBars())
                    } else c.show(WindowInsetsCompat.Type.statusBars())
                }

                SideEffect { LensPlayState.playing = vm.playing; SongProgress.enabled = xp.songFill; FxMode.animations = xp.fxAnim; FxMode.optimized = xp.fxOptimized; FxPace.fps = if (saver) 60 else p.fps }
                val warmDensity = androidx.compose.ui.platform.LocalDensity.current.density
                LaunchedEffect(Unit) {
                    FxBitmaps.init(act.applicationContext)          // Doodle / Spider-Verse pictures are stored in Khaas storage and only loaded
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                        kotlinx.coroutines.delay(700)          // after the first frames: bake the glass switch thumbs once, so no switch ever draws them live
                        ThumbSprites.warm(act.applicationContext, warmDensity)
                    }
                }
                // Glass cache: every theme restores the baked glass pieces from the user's folder (after reinstall) and mirrors them back;
                LaunchedEffect(p.animationCacheTreeUri) {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        LensCache.restoreFrom(act, p.animationCacheTreeUri)
                        LensCache.mirrorTo(act, p.animationCacheTreeUri)
                    }
                }
                // First start: draw the chosen style's stories once, behind a "please be patient" screen. The other style waits for an idle phone.
                val renderUi by AnimationRender.ui.collectAsState()
                var renderChecked by remember { mutableStateOf(false) }
                LaunchedEffect(showKhaasWelcome, saver) {
                    if (showKhaasWelcome || renderChecked || saver) return@LaunchedEffect
                    renderChecked = true
                    val styles = listOf(if (extra.charStyle == "BEAN") STYLE_BEAN else STYLE_STICK)
                    val need = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { AnimationRender.needsRender(act.applicationContext, styles) }
                    if (need) AnimationRender.start(act.applicationContext, p.animationCacheTreeUri, styles)
                }
                // Prepared animations: top up whatever is missing (today's hat, the other character style) quietly in the background.
                LaunchedEffect(p.animationCacheTreeUri, extra.charStyle, saver, showKhaasWelcome, renderUi.busy) {
                    if (!saver && !showKhaasWelcome && !renderUi.busy) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        AnimationCache.ensureVariants(act.applicationContext, p.animationCacheTreeUri, if (extra.charStyle == "BEAN") STYLE_BEAN else STYLE_STICK)
                    }
                }
                val gameOn = com.khaas.player.games.Games.open
                SideEffect { AppState.updateGameOpen(gameOn) }
                Box(Modifier.fillMaxSize()) {
                    // While a game is open nothing underneath is composed at all: no background animation, no pager,
                    // no lists, no glass. The games draw on their own opaque background and get the whole CPU.
                    if (!gameOn) AppBackground(theme, now, p, animate = AppState.foreground && !p.lite && !showPlayer, auroraHere = false)
                    if (gameOn) {
                        // intentionally empty
                    } else if (theme.isLensLayout) {
                        // Lens Glass: the bars FLOAT over the content, so lists slide under the glass and get refracted.
                        val lensZones = remember { LensZones() }
                        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                        val lensBottom = 62.dp + navBottom + (if (miniVisible && !miniOrb) 70.dp else 0.dp)   // circle = inside the bar row; slab = its own row above it
                        CompositionLocalProvider(
                            LocalLensZones provides (if (p.blurGlass && theme == AppTheme.LENS) lensZones else null),
                            LocalLensInset provides lensBottom
                        ) {
                            Box(Modifier.fillMaxSize()) {
                                // Everything the glass bends lives in this one layer: the aurora AND the screens.
                                Box(Modifier.fillMaxSize().nestedScroll(listScrollWatcher).lensed(enabled = !showPlayer)) {   // refraction stays on while swiping / scrolling
                                    if (p.lensBackdrop != "OFF") {
                                        GatedAurora(vm.playing && !showPlayer && AppState.foreground && !p.lite)
                                    }
                                    Box(Modifier.fillMaxSize().then(if (fullApp) Modifier.windowInsetsPadding(WindowInsets.displayCutout) else Modifier.topBarsPadding())) {
                                        TabContent(tabOrder, tabNow, saver, swipeTab, { tab = it }, screenFor, onPagerScrollChange = { AppState.updatePagerMoving(it) }, swipeGain = extra.swipeGain)
                                    }
                                }
                                Box(Modifier.fillMaxSize().then(if (fullApp) Modifier.windowInsetsPadding(WindowInsets.displayCutout) else Modifier.topBarsPadding())) {
                                Column(Modifier.align(Alignment.BottomCenter)) {
                                    SelectionDockBar()
                                    AnimatedVisibility(miniVisible && !miniOrb && now != null, enter = if (saver) EnterTransition.None else slideInVertically { it } + fadeIn(), exit = if (saver) ExitTransition.None else slideOutVertically { it } + fadeOut()) {
                                        if (now != null) MiniPlayer(vm, now, onOpen = { showPlayer = true }, onDismiss = { miniHidden = true })
                                    }
                                    BottomBar(tabNow, showHome = homeOn, trailing = {
                                        AnimatedVisibility(
                                            miniVisible && miniOrb && now != null,
                                            enter = if (saver) EnterTransition.None else expandHorizontally(spring(dampingRatio = 0.75f, stiffness = 400f)) + scaleIn(spring(dampingRatio = 0.6f, stiffness = 400f)) + fadeIn(),
                                            exit = if (saver) ExitTransition.None else shrinkHorizontally() + scaleOut() + fadeOut()
                                        ) {
                                            if (now != null) MiniOrb(vm, now, onOpen = { showPlayer = true }, onDismiss = { miniHidden = true })
                                        }
                                    }) { tab = it }
                                }
                                if (tabNow == 1 && p.quickFab) QuickFab(
                                    bottomInset = lensBottom + (if (SelectionDock.actions.isNotEmpty()) 70.dp else 0.dp), hasPlaying = now != null,
                                    onTop = { vm.requestScrollTop() }, onLocate = locateCurrent, onShuffle = { vm.shuffleAll() }
                                )
                                }
                            }
                        }
                    } else {
                        Column(Modifier.fillMaxSize().then(if (fullApp) Modifier.windowInsetsPadding(WindowInsets.displayCutout) else Modifier.topBarsPadding())) {
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            TabContent(tabOrder, tabNow, saver, swipeTab, { tab = it }, screenFor, onPagerScrollChange = { AppState.updatePagerMoving(it) }, swipeGain = extra.swipeGain)
                        }
                        SelectionDockBar()
                        AnimatedVisibility(miniVisible && !miniOrb, enter = if (saver) EnterTransition.None else slideInVertically { it } + fadeIn(), exit = if (saver) ExitTransition.None else slideOutVertically { it } + fadeOut()) {
                            if (now != null) MiniPlayer(vm, now, onOpen = { showPlayer = true }, onDismiss = { miniHidden = true })
                        }
                        BottomBar(tabNow, showHome = homeOn, trailing = {
                            AnimatedVisibility(
                                miniVisible && miniOrb && now != null,
                                enter = expandHorizontally(spring(dampingRatio = 0.75f, stiffness = 400f)) + scaleIn(spring(dampingRatio = 0.6f, stiffness = 400f)) + fadeIn(),
                                exit = shrinkHorizontally() + scaleOut() + fadeOut()
                            ) { if (now != null) MiniOrb(vm, now, onOpen = { showPlayer = true }, onDismiss = { miniHidden = true }) }
                        }) { tab = it }
                        }
                        if (tabNow == 1 && p.quickFab) QuickFab(
                            bottomInset = (if (miniVisible && !miniOrb) 70.dp else 0.dp) + (if (SelectionDock.actions.isNotEmpty()) 70.dp else 0.dp) + 62.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
                            hasPlaying = now != null, onTop = { vm.requestScrollTop() },
                            onLocate = locateCurrent, onShuffle = { vm.shuffleAll() }
                        )
                    }
                    SideEffect { Morph.open = showPlayer && now != null; Morph.enabled = !saver; AppState.updatePlayerOpen(showPlayer && now != null) }
                    AnimatedVisibility(
                        visible = showPlayer && now != null,
                        enter = if (saver) EnterTransition.None else slideInVertically(spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow)) { it / 6 } + fadeIn(),
                        exit = if (saver) ExitTransition.None else slideOutVertically(spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMedium)) { it / 6 } + fadeOut()
                    ) {
                        PredictiveClose({ showPlayer = false }) { PlayerScreen(vm, theme, p) { showPlayer = false } }
                    }
                    if (com.khaas.player.games.Games.open) com.khaas.player.games.GamesPanel(vm)
                    SleepyOverlay()
                    // Lock screen player: replaces the app screen while the phone is locked
                    val km = remember { act.getSystemService(android.app.KeyguardManager::class.java) }
                    var locked by remember { mutableStateOf(km?.isKeyguardLocked == true) }
                    // Once the user has unlocked, the overlay must go and stay gone until the screen turns off again.
                    // (isKeyguardLocked can keep saying "true" for a while when an activity is shown over the keyguard, so it must not decide alone.)
                    var unlockedSinceOff by remember { mutableStateOf(km?.isKeyguardLocked != true) }
                    // the screen on/off listener only exists while the lock-screen player is switched on
                    DisposableEffect(p.lockScreenPlayer) {
                        if (!p.lockScreenPlayer) { locked = false; return@DisposableEffect onDispose { } }
                        val main = android.os.Handler(android.os.Looper.getMainLooper())
                        val rx = object : android.content.BroadcastReceiver() {
                            override fun onReceive(c: android.content.Context, i: Intent) {
                                when (i.action) {
                                    Intent.ACTION_USER_PRESENT -> { unlockedSinceOff = true; locked = false }
                                    Intent.ACTION_SCREEN_OFF -> {
                                        unlockedSinceOff = false
                                        locked = true
                                        main.postDelayed({ if (!unlockedSinceOff) locked = km?.isKeyguardLocked == true }, 400)   // the keyguard engages a moment after the screen turns off
                                    }
                                    else -> if (!unlockedSinceOff) locked = km?.isKeyguardLocked == true
                                }
                            }
                        }
                        val f = android.content.IntentFilter().apply {
                            addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_USER_PRESENT)
                        }
                        androidx.core.content.ContextCompat.registerReceiver(act, rx, f, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
                        onDispose { main.removeCallbacksAndMessages(null); runCatching { act.unregisterReceiver(rx) } }
                    }
                    LaunchedEffect(AppState.foreground) {
                        if (km?.isKeyguardLocked != true) { unlockedSinceOff = true; locked = false }
                        else if (!unlockedSinceOff) locked = true
                    }
                    // Biometric authentication can unlock the device while Android still displays its final swipe-up keyguard.
                    // isKeyguardLocked stays true in that state; isDeviceLocked is the important distinction. Never ask Android
                    // to bypass authentication: request dismissal only after Android itself reports that authentication succeeded.
                    val lockShown = locked && p.lockScreenPlayer && now != null
                    val appFront = AppState.foreground
                    LaunchedEffect(lockShown, appFront) {
                        if (!lockShown || !appFront || km == null || !km.isDeviceSecure) return@LaunchedEffect
                        var requestPending = false
                        var lastRequestAt = 0L
                        // Keep checking for as long as this lock-screen surface is visible. The user may authenticate
                        // long after waking the display; a short fixed retry window would miss that later fingerprint/face event.
                        while (locked && AppState.foreground) {
                            if (!km.isDeviceLocked) {
                                if (!km.isKeyguardLocked) {
                                    unlockedSinceOff = true
                                    locked = false
                                    break
                                }
                                val nowMs = android.os.SystemClock.uptimeMillis()
                                if (!requestPending && nowMs - lastRequestAt >= 1500L) {
                                    requestPending = true
                                    lastRequestAt = nowMs
                                    km.requestDismissKeyguard(act, object : android.app.KeyguardManager.KeyguardDismissCallback() {
                                        override fun onDismissSucceeded() {
                                            unlockedSinceOff = true
                                            locked = false
                                        }
                                        override fun onDismissCancelled() { requestPending = false }
                                        override fun onDismissError() { requestPending = false }
                                    })
                                }
                            }
                            kotlinx.coroutines.delay(400)
                        }
                    }
                    // Brought up only for the lock screen: once the phone is unlocked, step back to whatever was open before.
                    val mainAct = act as? MainActivity
                    LaunchedEffect(locked, p.lockScreenPlayer, mainAct?.lockLaunched, extra.lockReturn) {
                        if (!locked && p.lockScreenPlayer && mainAct != null && mainAct.lockLaunched) {
                            mainAct.lockLaunched = false
                            if (extra.lockReturn) mainAct.moveTaskToBack(true)
                        }
                    }
                    if (locked && p.lockScreenPlayer && now != null) LockScreenPlayer(vm, now, extra) {
                        km?.requestDismissKeyguard(act, object : android.app.KeyguardManager.KeyguardDismissCallback() {
                            override fun onDismissSucceeded() { unlockedSinceOff = true; locked = false }
                        })
                    }
                    // Never leave Home, Library, Settings or Backup reachable over Keyguard when there is no track to show.
                    // A notification can create a fresh Activity before its MediaController has connected. Keep only this
                    // opaque placeholder during that short connection window; do not mistake "not connected yet" for an empty queue.
                    val lockBlocked = locked && p.lockScreenPlayer && now == null
                    val waitingForLockSession = mainAct?.lockLaunched == true && vm.controller == null
                    LaunchedEffect(lockBlocked, waitingForLockSession) {
                        if (lockBlocked) {
                            act.setShowWhenLocked(false)
                            if (waitingForLockSession) {
                                var attempts = 0
                                while (attempts < 20 && locked && now == null && vm.controller == null) {
                                    kotlinx.coroutines.delay(100)
                                    attempts++
                                }
                            }
                            if (locked && p.lockScreenPlayer && now == null) {
                                mainAct?.lockLaunched = false
                                act.moveTaskToBack(true)
                            }
                        }
                    }
                    if (lockBlocked) Box(
                        Modifier.fillMaxSize().background(Color.Black)
                            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } }
                    )
                    BackupPrompts(vm, ready = !showKhaasWelcome && p.animationSetupDone && !lockBlocked)
                    if (renderUi.busy && !showKhaasWelcome && !lockBlocked) AnimationRenderScreen(renderUi) { AnimationRender.skip() }
                    if (showKhaasWelcome && !lockBlocked) KhaasWelcomeOverlay(
                        preload = { HomePreload.run(act.applicationContext, vm.db) },
                        onReady = { uiReady = true },
                        onFinished = { showKhaasWelcome = false; uiReady = true }
                    )
                    if (showAnimationSetup && !lockBlocked) {
                        AlertDialog(
                            onDismissRequest = {
                                if (!cachePreparationStarted) {
                                    vm.update { it.copy(animationSetupDone = true) }
                                    showAnimationSetup = false
                                }
                            },
                            title = { Text(if (cachePreparationStarted) "Preparing Khaas animations" else "Give Khaas its own space") },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    if (!cachePreparationStarted) {
                                        Text("Khaas can prepare all its stickman and bean stories once at a 90 FPS master rate, then reuse the prepared drawing data during playback. A full prepared library measured about 50 MB in a local render test; the final size can vary slightly.")
                                        Text("Choose one folder for the prepared stickman animation library, or keep it in private app storage. Artwork and lyrics caches remain inside Khaas private app storage. Khaas does not need access to your whole device, and your music files are never modified.")
                                    } else {
                                        Text("Preparing the animation library. You can continue using Khaas while the remaining episodes are prepared in the background.")
                                        LinearProgressIndicator(progress = cacheProgress / 100f, modifier = Modifier.fillMaxWidth())
                                        Text("$cacheProgress% · ${cacheSucceeded} of ${cacheWorkInfos.size} episodes completed")
                                        if (!cacheError.isNullOrBlank()) Text("Preparation stopped: $cacheError")
                                        if (!cacheRunning && cacheWorkInfos.isNotEmpty() && cacheSucceeded == cacheWorkInfos.size) Text("All episodes are ready.")
                                    }
                                }
                            },
                            confirmButton = {
                                if (!cachePreparationStarted) {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Button(onClick = { animationFolderPicker.launch(null) }, modifier = Modifier.fillMaxWidth()) { Text("Choose a Khaas folder") }
                                        OutlinedButton(onClick = {
                                            p.animationCacheTreeUri?.let { old ->
                                                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                                                runCatching { act.contentResolver.releasePersistableUriPermission(Uri.parse(old), flags) }
                                            }
                                            vm.update { it.copy(animationCacheTreeUri = null, animationSetupDone = true) }
                                            AnimationCache.enqueue(act.applicationContext, null)
                                            cachePreparationStarted = true
                                        }, modifier = Modifier.fillMaxWidth()) { Text("Use private app storage") }
                                    }
                                } else {
                                    TextButton(onClick = { showAnimationSetup = false }) { Text("Continue to Khaas") }
                                }
                            },
                            dismissButton = {
                                if (!cachePreparationStarted) TextButton(onClick = {
                                    vm.update { it.copy(animationSetupDone = true) }
                                    showAnimationSetup = false
                                }) { Text("Not now") }
                                else if (!cacheError.isNullOrBlank()) TextButton(onClick = {
                                    AnimationCache.enqueue(act.applicationContext, p.animationCacheTreeUri)
                                }) { Text("Retry preparation") }
                            }
                        )
                    }
                }
            }
        }
    }
}


/** One finger sideways = next / previous tab. Only fires for drags nobody else used (a scrolling row keeps its own). */
private fun Modifier.tabSwipe(onSwipe: (Int) -> Unit, gain: Float = 1f): Modifier = this.composed {
    val cb = androidx.compose.runtime.rememberUpdatedState(onSwipe)
    this.pointerInput(gain) {
        var dx = 0f
        detectHorizontalDragGestures(
            onDragStart = { dx = 0f },
            onDragEnd = {
                val t = 90.dp.toPx() / gain.coerceIn(1f, 3f)
                if (dx < -t) cb.value(1) else if (dx > t) cb.value(-1)
                dx = 0f
            },
            onDragCancel = { dx = 0f }
        ) { _, d -> dx += d }
    }
}

/** Status bar height, or the camera notch if that is taller (the bar may be hidden in "Full screen app"). */
private fun Modifier.topBarsPadding(): Modifier = this.composed {
    this.windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout))
}

/**
 * Page swipe feel. A drag that belongs to the pager itself moves the page [gain] times as far as the finger. The gain is constant
 * (no speed-based acceleration), so the same stroke always moves the page the same distance.
 * A row that scrolls sideways (covers, chips, options) keeps the whole swipe, also at its end or when everything already fits,
 * so reaching for more options never flips the page. Swipe outside such a row to change tabs.
 * One swipe can never jump more than one page.
 */
@OptIn(ExperimentalFoundationApi::class)
private class SwipeBoost(private val state: androidx.compose.foundation.pager.PagerState) {
    var gain = 2f

    // Whatever a sideways row did not use stops here, so it can never move the page.
    val inner = object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
        override fun onPostScroll(
            consumed: androidx.compose.ui.geometry.Offset,
            available: androidx.compose.ui.geometry.Offset,
            source: androidx.compose.ui.input.nestedscroll.NestedScrollSource
        ): androidx.compose.ui.geometry.Offset = androidx.compose.ui.geometry.Offset(available.x, 0f)

        override suspend fun onPostFling(
            consumed: androidx.compose.ui.unit.Velocity,
            available: androidx.compose.ui.unit.Velocity
        ): androidx.compose.ui.unit.Velocity = androidx.compose.ui.unit.Velocity(available.x, 0f)
    }

    val outer = object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
        override fun onPreScroll(
            available: androidx.compose.ui.geometry.Offset,
            source: androidx.compose.ui.input.nestedscroll.NestedScrollSource
        ): androidx.compose.ui.geometry.Offset {
            val zero = androidx.compose.ui.geometry.Offset.Zero
            // Only speed up a page that is already moving under the finger (a row's swipe leaves the page at rest).
            if (state.currentPageOffsetFraction == 0f) return zero
            if (source != androidx.compose.ui.input.nestedscroll.NestedScrollSource.Drag || available.x == 0f) return zero
            if (gain <= 1.01f) return zero
            val w = (state.layoutInfo.pageSize + state.layoutInfo.pageSpacing).toFloat()
            if (w <= 0f) return zero
            val pos = state.currentPage + state.currentPageOffsetFraction
            val anchor = state.settledPage.toFloat()
            val room = if (available.x < 0f) (anchor + 1f - pos) * w else (pos - (anchor - 1f)) * w
            val extra = kotlin.math.abs(available.x) * (gain - 1f)
            val use = extra.coerceAtMost(room.coerceAtLeast(0f))
            if (use > 0f) state.dispatchRawDelta(if (available.x < 0f) use else -use)
            return zero
        }
    }
}

/**
 * The tab area. Normal mode: a pager, so the screens follow your finger: drag half way and half of each screen shows.
 * Rows that scroll sideways (covers, chips) keep their swipes.
 * Power saver: the plain screen with the old threshold swipe, no movement animation at all.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TabContent(
    order: List<Int>, tab: Int, saver: Boolean,
    swipe: (Int) -> Unit, onTab: (Int) -> Unit, screen: @Composable (Int) -> Unit,
    onPagerScrollChange: (Boolean) -> Unit = {},
    swipeGain: Float = 2f
) {
    if (saver) {
        Box(Modifier.fillMaxSize().tabSwipe(swipe, swipeGain)) { screen(tab) }
        return
    }
    val target = order.indexOf(tab).coerceAtLeast(0)
    val state = key(order) { rememberPagerState(initialPage = target) { order.size } }
    val onTabNow by rememberUpdatedState(onTab)
    val orderNow by rememberUpdatedState(order)
    val onScrollNow by rememberUpdatedState(onPagerScrollChange)
    val fling = PagerDefaults.flingBehavior(
        state = state,
        snapAnimationSpec = spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow)
    )
    DisposableEffect(state) { onDispose { onScrollNow(false) } }
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress }.collect { onScrollNow(it) }
    }
    // a tap on the bottom bar (or "locate current song") slides to the page
    LaunchedEffect(target, state) {
        if (state.targetPage != target) {
            state.animateScrollToPage(target, animationSpec = tween(durationMillis = 270, easing = FastOutSlowInEasing))
        }
    }
    // a swipe: the bottom bar follows as soon as the other page is the likely landing spot
    LaunchedEffect(state) {
        snapshotFlow { state.targetPage }.collect { page -> orderNow.getOrNull(page)?.let { onTabNow(it) } }
    }
    val boost = remember(state) { SwipeBoost(state) }
    boost.gain = swipeGain
    Box(Modifier.fillMaxSize().nestedScroll(boost.outer)) {
        HorizontalPager(
            state = state,
            modifier = Modifier.fillMaxSize(),
            key = { order.getOrElse(it) { -1 } },
            flingBehavior = fling,
            // Keep the pager's lazy prefetching: only the entering page is prepared, not the whole tab stack.
        ) { page -> Box(Modifier.fillMaxSize().nestedScroll(boost.inner)) { screen(order.getOrElse(page) { 1 }) } }
    }
}

/**
 * "Auto" refresh rate without the battery bill. A touch asks for the panel's fastest refresh rate; 2.5 s after the last touch the
 * request is dropped and Android's own refresh policy takes over again (it lowers the rate by itself when nothing moves).
 * Only the seamless "preferred refresh rate" hint is used (never a fixed display mode), so the screen cannot blink.
 */
internal class RefreshBoost(private val act: ComponentActivity) {
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var boosted = false
    private var lastTouch = 0L
    private val release = Runnable { set(false) }
    private val maxHz: Float by lazy {
        val d = act.display
        val cur = d?.mode
        d?.supportedModes?.filter { cur == null || (it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight) }
            ?.maxOfOrNull { it.refreshRate } ?: 0f
    }

    private fun set(on: Boolean) {
        if (boosted == on) return
        if (on && maxHz < 61f) return                       // a 60 Hz phone has nothing to boost
        boosted = on
        val w = act.window; val lp = w.attributes
        lp.preferredRefreshRate = if (on) maxHz else 0f
        w.attributes = lp
    }

    fun touch() {
        val now = android.os.SystemClock.uptimeMillis()
        if (boosted && now - lastTouch < 400) return
        lastTouch = now
        set(true)
        handler.removeCallbacks(release); handler.postDelayed(release, 2500)
    }

    fun stop() { handler.removeCallbacks(release); set(false) }
}

/** The aurora pauses while a page swipes. Reading the flag HERE keeps the recomposition inside this tiny wrapper. */
@Composable private fun GatedAurora(base: Boolean) {
    LensAurora(animate = base && !AppState.pagerMoving && !AppState.listScrolling)
}

/** Tells [AppState] when any list below is being dragged / flung, without consuming anything. */
private val listScrollWatcher = object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
    override fun onPreScroll(available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
        if (available != androidx.compose.ui.geometry.Offset.Zero) AppState.updateListScrolling(true)
        return androidx.compose.ui.geometry.Offset.Zero
    }
    override suspend fun onPostFling(consumed: androidx.compose.ui.unit.Velocity, available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity {
        AppState.updateListScrolling(false)
        return androidx.compose.ui.unit.Velocity.Zero
    }
}
