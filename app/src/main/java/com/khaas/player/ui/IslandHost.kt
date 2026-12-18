package com.khaas.player.ui

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.os.SystemClock
import android.provider.Settings
import android.util.Size
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Size as GSize
import com.khaas.player.lyrics.LyricLine
import com.khaas.player.lyrics.LyricSplit
import com.khaas.player.lyrics.LyricsOptions
import com.khaas.player.lyrics.LyricsRepository
import com.khaas.player.lyrics.TrackInfo
import com.khaas.player.settings.SettingsStore
import kotlinx.coroutines.flow.first
import com.khaas.player.data.AppHttp
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.media3.common.Player
import com.khaas.player.data.audioUri
import com.khaas.player.playback.Loudness
import com.khaas.player.settings.ExtraPrefs
import com.khaas.player.settings.ExtraStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.PI
import kotlin.math.sin

/** What the island shows. Plain Compose state, updated by [IslandHost.sync]. */
class IslandModel {
    var id by mutableLongStateOf(-1L)
    var title by mutableStateOf("")
    var artist by mutableStateOf("")
    var art by mutableStateOf<Bitmap?>(null)
    var playing by mutableStateOf(false)
    var pos by mutableLongStateOf(0L)
    var dur by mutableLongStateOf(0L)
    var changeTick by mutableIntStateOf(0)
    var lyric by mutableStateOf("")                       // the current lyric line ("" = none / not synced)
    var accent by mutableStateOf(Color(0xFF8FB8FF))       // dominant colour of the cover, tints the island
    var theme by mutableStateOf("LENS")                    // current app theme, mirrored from SettingsStore for the service overlay
}

class IslandActions(val toggle: () -> Unit, val next: () -> Unit, val prev: () -> Unit, val open: () -> Unit, val tuck: () -> Unit)

private class IslandOwner : LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {
    private val registry = LifecycleRegistry(this)
    private val ssc = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = ssc.savedStateRegistry
    override val viewModelStore: ViewModelStore = ViewModelStore()
    fun create() { ssc.performAttach(); ssc.performRestore(null); registry.currentState = Lifecycle.State.RESUMED }
    fun destroy() { registry.currentState = Lifecycle.State.DESTROYED; viewModelStore.clear() }
}

/**
 * The glass "dynamic island": a small overlay pill drawn over other apps while music plays in the background.
 * It lives inside the playback service (which already keeps the process alive while music plays), costs nothing while hidden,
 * and needs the "Display over other apps" permission, which the user grants in Settings.
 */
class IslandHost(private val ctx: Context, private val player: () -> Player) {
    val model = IslandModel()
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val exState = mutableStateOf(ExtraPrefs())
    private var view: ComposeView? = null
    private var owner: IslandOwner? = null
    private var tuckedId = -1L
    private var lastPlayingAt = 0L
    private var hideJob: Job? = null
    @Volatile private var screenOn = ctx.getSystemService(android.os.PowerManager::class.java)?.isInteractive != false
    private val screenReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            when (i?.action) {
                Intent.ACTION_SCREEN_OFF -> screenOn = false
                Intent.ACTION_SCREEN_ON -> screenOn = ctx.getSystemService(android.os.PowerManager::class.java)?.isInteractive != false
                Intent.ACTION_USER_PRESENT -> screenOn = true
            }
            refresh()
        }
    }
    private var receiverOn = false
    private var pollJob: Job? = null
    private var artId = -1L
    private val lyricRepo by lazy { LyricsRepository(ctx, AppHttp.client) }
    private val settingsStore by lazy { SettingsStore(ctx) }
    private var lyricLines: List<LyricLine> = emptyList()
    private var lyricsForId = -1L
    private var lyricJob: Job? = null

    private val actions = IslandActions(
        toggle = { val p = player(); if (p.isPlaying) p.pause() else p.play() },
        next = { val p = player(); if (p.hasNextMediaItem()) p.seekToNextMediaItem() },
        prev = { val p = player(); if (p.currentPosition > 3000) p.seekTo(0) else p.seekToPreviousMediaItem() },
        open = {
            val i = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            runCatching { PendingIntent.getActivity(ctx, 77, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT).send() }
        },
        tuck = { tuckedId = model.id; refresh() }
    )

    fun start() {
        scope.launch {
            settingsStore.flow.map { it.theme }.distinctUntilChanged().collect { theme ->
                model.theme = theme
                refresh()
            }
        }
        if (!receiverOn) {
            val f = android.content.IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_USER_PRESENT)
            }
            runCatching { ctx.registerReceiver(screenReceiver, f); receiverOn = true }
        }
        scope.launch {
            ExtraStore.flow(ctx).collect {
                exState.value = it
                if (!it.islandLyrics) { lyricLines = emptyList(); lyricsForId = -1L; model.lyric = "" }
                else if (lyricLines.isEmpty() && model.id >= 0) { lyricsForId = -1L; loadLyrics() }
                if (islandUsable()) sync()
                refresh(); relayout()
            }
        }
        scope.launch { AppState.foregroundFlow.collect { refresh() } }
    }

    /** The island only does any work when it is switched on AND Android actually lets it draw (after a restore the setting is on but the permission is not). */
    private fun islandUsable(): Boolean = exState.value.islandEffective != "OFF" && Settings.canDrawOverlays(ctx)

    fun stop() { if (receiverOn) { runCatching { ctx.unregisterReceiver(screenReceiver) }; receiverOn = false }; detach(); scope.cancel() }

    /** Called by the service when the song or the play state changes. */
    fun poke() { if (!islandUsable()) { if (view != null) detach(); return }; sync(); refresh() }       // island off = no cover, no lyrics, no work

    private fun sync() {
        val p = player()
        val item = p.currentMediaItem
        val id = item?.mediaId?.toLongOrNull() ?: -1L
        if (id != model.id) {
            model.id = id
            model.title = item?.mediaMetadata?.title?.toString().orEmpty()
            model.artist = item?.mediaMetadata?.artist?.toString().orEmpty()
            model.art = null
            model.lyric = ""; lyricLines = emptyList()
            if (id >= 0) { model.changeTick++; loadArt(id); loadLyrics() }
            if (id != tuckedId) tuckedId = -1L
        }
        model.playing = p.isPlaying
        if (p.isPlaying) lastPlayingAt = SystemClock.elapsedRealtime()
        model.dur = p.duration.coerceAtLeast(0L)
        model.pos = p.currentPosition.coerceAtLeast(0L)
        if (!AppState.foreground) PlaybackClock.publish(id, model.pos, model.dur, model.playing)
        updateLyricLine()
    }

    /** Local lyrics only (embedded / .lrc / saved): the island never goes online by itself. */
    private fun loadLyrics() {
        val id = model.id
        if (id < 0 || !exState.value.islandLyrics || lyricsForId == id) return
        lyricsForId = id
        lyricJob?.cancel()
        lyricJob = scope.launch {
            val p = runCatching { settingsStore.flow.first() }.getOrNull() ?: return@launch
            val pl = player()
            val info = TrackInfo(id, audioUri(id), model.title, model.artist,
                pl.currentMediaItem?.mediaMetadata?.albumTitle?.toString().orEmpty(), pl.duration.coerceAtLeast(0L))
            val pack = runCatching { lyricRepo.loadLocal(p, info) }.getOrNull() ?: return@launch
            val kind = LyricsOptions.choose(pack.variants, null, pack.edited)
            val l = kind?.let { pack.variants[it] }
            if (model.id == id && l != null && l.synced && l.lines.isNotEmpty()) { lyricLines = l.lines; updateLyricLine() }
        }
    }

    private fun updateLyricLine() {
        val lines = lyricLines
        if (!exState.value.islandLyrics || lines.isEmpty()) { if (model.lyric.isNotEmpty()) model.lyric = ""; return }
        val pos = model.pos
        val line = if (pos + 250 < lines[0].timeMs) "" else lines[currentIndex(lines, pos)].text.trim().ifEmpty { "♪" }
        if (line != model.lyric) model.lyric = line
    }

    private fun loadArt(id: Long) {
        if (artId == id) return
        artId = id
        scope.launch {
            val bmp = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.loadThumbnail(audioUri(id), Size(256, 256), null) }.getOrNull() }
            if (model.id == id) { model.art = bmp; bmp?.let { model.accent = coverAccent(it) } }
        }
    }

    private fun wanted(): Boolean {
        val ex = exState.value
        if (ex.islandEffective == "OFF" || model.id < 0 || model.id == tuckedId) return false
        if (!Settings.canDrawOverlays(ctx)) return false
        // phone locked or screen off: the island never appears (and its polling is cancelled by detach())
        if (!screenOn || ctx.getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked == true) return false
        if (ex.islandEffective == "BACKGROUND" && AppState.foreground) return false
        // while paused it stays for 20 s, so you can resume with a tap, then goes away
        return model.playing || SystemClock.elapsedRealtime() - lastPlayingAt < 20_000L
    }

    private fun refresh() {
        if (wanted()) {
            attach()
            hideJob?.cancel()
            if (!model.playing) hideJob = scope.launch { delay(20_500L); refresh() }
        } else detach()
    }

    /** Foreground uses PlayerVM's shared 5Hz sample. The service-owned overlay polls only when the app is backgrounded. */
    private fun startPolling() {
        if (pollJob?.isActive == true) return
        pollJob = scope.launch {
            AppState.foregroundFlow.collectLatest { foreground ->
                if (foreground) {
                    sync()
                    PlaybackClock.snapshot.collect { sample ->
                        if (sample.mediaId >= 0L && sample.mediaId != model.id) sync()
                        if (sample.mediaId == model.id) {
                            model.playing = sample.playing
                            model.pos = sample.positionMs
                            model.dur = sample.durationMs
                            if (sample.playing) lastPlayingAt = SystemClock.elapsedRealtime()
                            updateLyricLine()
                        }
                    }
                } else {
                    while (true) {
                        sync()
                        delay(if (lyricLines.isNotEmpty()) 250L else 500L)
                    }
                }
            }
        }
    }

    private fun params(): WindowManager.LayoutParams {
        val ex = exState.value
        val d = ctx.resources.displayMetrics.density
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = (if (ex.islandAtBottom) Gravity.BOTTOM else Gravity.TOP) or Gravity.CENTER_HORIZONTAL
            y = (ex.islandOffsetDp * d).toInt()
            if (ex.islandAtBottom) y += 64 * d.toInt()      // clear the gesture bar
            title = "Khaas island"
        }
    }

    private fun relayout() { view?.let { v -> runCatching { wm.updateViewLayout(v, params()) } } }

    private fun attach() {
        if (view != null) { startPolling(); return }
        val o = IslandOwner().also { it.create() }
        val v = ComposeView(ctx).apply {
            setViewTreeLifecycleOwner(o)
            setViewTreeViewModelStoreOwner(o)
            setViewTreeSavedStateRegistryOwner(o)
            setContent { IslandUi(model, exState.value, actions) }
        }
        val ok = runCatching { wm.addView(v, params()) }.isSuccess
        if (ok) { view = v; owner = o; startPolling(); sync() } else o.destroy()
    }

    private fun detach() {
        pollJob?.cancel(); pollJob = null
        view?.let { runCatching { wm.removeView(it) } }
        view = null
        owner?.destroy(); owner = null
    }
}

// ------------------------------------------------------------------------------------------------ the pill itself

/** Average colour of the cover, nudged so it always reads as a rich (not grey, not black) tint. */
private fun coverAccent(b: Bitmap): Color = runCatching {
    val px = Bitmap.createScaledBitmap(b, 1, 1, true).getPixel(0, 0)
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(px, hsv)
    hsv[1] = hsv[1].coerceIn(0.45f, 0.9f); hsv[2] = hsv[2].coerceIn(0.6f, 0.95f)
    Color(android.graphics.Color.HSVToColor(hsv))
}.getOrDefault(Color(0xFF8FB8FF))

@Composable fun IslandUi(m: IslandModel, ex: ExtraPrefs, act: IslandActions) {
    SharedAnimationClockHost(active = !AppState.foreground)
    var expanded by remember { mutableStateOf(false) }
    var expandSeq by remember { mutableIntStateOf(0) }
    var expandMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(expandSeq) { if (expandSeq > 0) { expanded = true; delay(expandMs); expanded = false } }
    LaunchedEffect(m.changeTick) {
        if (m.changeTick > 1 && ex.islandExpandOnChange) { expandMs = 2800L; expandSeq++ }
    }
    fun expandNow() { if (expanded) expanded = false else { expandMs = 6000L; expandSeq++ } }
    fun run(a: String) = when (a) { "EXPAND" -> expandNow(); "OPEN" -> act.open(); "PLAYPAUSE" -> act.toggle(); else -> Unit }

    val sc = ex.islandScale
    val hasLyric = ex.islandLyrics && m.lyric.isNotBlank()
    val lyricRowOpen = ex.islandLyrics && ex.islandLyricsExpanded && m.lyric.isNotBlank()
    // a long line is shown on 2 (collapsed) or up to 3 (stretched) short lines instead of being cut off
    val colParts = if (hasLyric) LyricSplit.split(m.lyric, minOf(ex.lyricParts, 2), 20) else emptyList()
    val expParts = if (lyricRowOpen) LyricSplit.split(m.lyric, ex.lyricParts, 30) else emptyList()
    val w by animateDpAsState(
        when { expanded -> (336 * sc).dp; hasLyric -> (240 * sc).dp; else -> (176 * sc).dp },
        spring(dampingRatio = 0.68f, stiffness = 320f), label = "islandW"
    )
    val h by animateDpAsState(
        when {
            expanded && lyricRowOpen -> ((142 + (expParts.size - 1).coerceAtLeast(0) * 13) * sc).dp
            expanded -> (126 * sc).dp
            else -> (40 * sc).dp
        },
        spring(dampingRatio = 0.68f, stiffness = 320f), label = "islandH"
    )
    val k by animateFloatAsState(if (expanded) 1f else 0f, spring(dampingRatio = 0.8f, stiffness = 300f), label = "islandK")
    val accent by animateColorAsState(m.accent, tween(600), label = "islandAccent")
    val corner = if (expanded) (34 * sc).dp else h / 2
    val doodleIsland = ex.islandFollowTheme && m.theme == AppTheme.DOODLE.name
    val spiderIsland = ex.islandFollowTheme && m.theme == AppTheme.SPIDER.name
    val packIslandTheme = if (ex.islandFollowTheme) packOfName(m.theme) else null
    val shape = when {
        spiderIsland -> CutCornerShape(if (expanded) 14.dp else 9.dp)
        else -> RoundedCornerShape(corner)
    }

    var shift by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    val shown by animateFloatAsState(if (dragging) shift else 0f, spring(dampingRatio = 0.6f, stiffness = 400f), label = "islandShift")
    // Frame clock for the little dancer + bars. Pause it while the main pager is moving, then resume at the next frame.
    val islandAnimationActive = (m.playing || doodleIsland || spiderIsland) && !AppState.pagerMoving && !AppState.reelOpen && !AppState.gameOpen
    rememberSharedAnimationSubscription(islandAnimationActive)
    var time by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(islandAnimationActive) {
        if (!islandAnimationActive) return@LaunchedEffect
        var last = 0L
        SharedAnimationClock.frames.collect { t ->
            if (t == 0L) return@collect
            if (last == 0L) { last = t; return@collect }
            if (t - last >= 33_000_000L) { time += (t - last) / 1_000_000_000f; last = t }
        }
    }

    val a = ex.islandOpacity
    val base = when {
        packIslandTheme != null -> packPal(packIslandTheme, true).bg
        doodleIsland -> Color(0xFF35132F)
        spiderIsland -> SpiderInk
        else -> Color(0xFF0B0B0D)
    }
    val islandBrush = when {
        packIslandTheme != null -> packIslandBrush(packIslandTheme, a)
        doodleIsland -> Brush.verticalGradient(listOf(Color(0xFF68234F).copy(alpha = a), Color(0xFF2B102D).copy(alpha = a)))
        spiderIsland -> Brush.linearGradient(listOf(Color(0xFF202032).copy(alpha = a), Color(0xFF090A13).copy(alpha = a), Color(0xFF17101D).copy(alpha = a)))
        else -> Brush.verticalGradient(listOf(lerp(base, accent, 0.10f + 0.24f * k).copy(alpha = a), Color(0xFF040405).copy(alpha = a)))
    }
    val islandBorder = when {
        packIslandTheme != null -> packIslandBorder(packIslandTheme)
        doodleIsland -> Brush.linearGradient(listOf(DoodlePink.copy(alpha = 0.82f), DoodleMagentaBright.copy(alpha = 0.96f), DoodlePurple.copy(alpha = 0.72f)))
        spiderIsland -> Brush.linearGradient(listOf(SpiderCyan.copy(alpha = 0.92f), SpiderRed.copy(alpha = 0.92f), SpiderPink.copy(alpha = 0.76f)))
        else -> Brush.linearGradient(listOf(Color.White.copy(alpha = 0.30f), accent.copy(alpha = 0.10f + 0.20f * k), Color.White.copy(alpha = 0.12f)))
    }
    Box(
        Modifier.padding(4.dp)
            .graphicsLayer { translationX = shown * 0.45f }
            .width(w).height(h)
            .clip(shape)
            // a clean near-black pill that picks up the cover's colour as it stretches
            .background(islandBrush)
            .border(if (doodleIsland || spiderIsland || packIslandTheme != null) 1.35.dp else 1.dp, islandBorder, shape)
            .pointerInput(ex.islandTap, ex.islandDouble, ex.islandLong) {
                detectTapGestures(onTap = { run(ex.islandTap) }, onDoubleTap = { run(ex.islandDouble) }, onLongPress = { run(ex.islandLong) })
            }
            .pointerInput(ex.islandSwipeX, ex.islandSwipeUp) {
                var dx = 0f; var dy = 0f
                detectDragGestures(
                    onDragStart = { dx = 0f; dy = 0f; dragging = true },
                    onDragEnd = {
                        val t = 48.dp.toPx()
                        if (abs(dx) > abs(dy)) {
                            if (ex.islandSwipeX) { if (dx > t * 1.4f) act.prev() else if (dx < -t * 1.4f) act.next() }
                        } else if (dy < -t) { if (ex.islandSwipeUp) act.tuck() }
                        else if (dy > t) { if (!expanded) { expandMs = 6000L; expandSeq++ } }
                        dragging = false; shift = 0f
                    },
                    onDragCancel = { dragging = false; shift = 0f }
                ) { c, d -> c.consume(); dx += d.x; dy += d.y; shift = dx }
            }
    ) {
        if (doodleIsland || spiderIsland) Canvas(Modifier.fillMaxSize()) {
            if (doodleIsland) {
                // A little drifting heart-and-sparkle signature, kept in the empty end of the pill.
                val x = size.width - 19.dp.toPx() + sin(time * 0.7f) * 2.4.dp.toPx()
                val y = size.height * 0.50f + sin(time * 1.25f) * 2.dp.toPx()
                fxShape(FxPaths.heart, Offset(x, y), 7.1.dp.toPx(), DoodleMagentaBright, 0.90f, sin(time * 1.1f) * 9f)
                fxShape(FxPaths.sparkle, Offset(x - 9.dp.toPx(), y - 9.dp.toPx()), 3.2.dp.toPx(), DoodleYellow, 0.88f, time * 24f)
                fxShape(FxPaths.sparkle, Offset(x + 8.dp.toPx(), y + 8.dp.toPx()), 2.6.dp.toPx(), DoodlePink, 0.82f, -time * 18f)
                drawLine(DoodlePink.copy(alpha = 0.38f), Offset(12.dp.toPx(), size.height - 4.dp.toPx()), Offset(size.width * 0.62f, size.height - 4.dp.toPx()), 1.dp.toPx(), StrokeCap.Round)
            } else {
                // A comic-web corner, plus tiny offset red/cyan ink slashes.
                val origin = Offset(size.width - 10.dp.toPx(), 5.dp.toPx())
                val reach = 31.dp.toPx()
                for (i in 0 until 7) {
                    val angle = (-155f + i * 25f) * (PI.toFloat() / 180f)
                    drawLine(SpiderCyan.copy(alpha = 0.34f), origin, Offset(origin.x + kotlin.math.cos(angle) * reach, origin.y + kotlin.math.sin(angle) * reach), 0.8.dp.toPx(), StrokeCap.Round)
                }
                for (r in floatArrayOf(0.32f, 0.55f, 0.78f, 1f)) {
                    val radius = reach * r
                    val path = Path().apply {
                        for (i in 0 until 6) {
                            val a1 = (-155f + i * 25f) * PI.toFloat() / 180f
                            val a2 = (-155f + (i + 1) * 25f) * PI.toFloat() / 180f
                            val am = (a1 + a2) * 0.5f
                            val sag = radius * 0.90f
                            val start = Offset(origin.x + kotlin.math.cos(a1) * radius, origin.y + kotlin.math.sin(a1) * radius)
                            val end = Offset(origin.x + kotlin.math.cos(a2) * radius, origin.y + kotlin.math.sin(a2) * radius)
                            if (i == 0) moveTo(start.x, start.y)
                            quadraticBezierTo(origin.x + kotlin.math.cos(am) * sag, origin.y + kotlin.math.sin(am) * sag, end.x, end.y)
                        }
                    }
                    drawPath(path, Color.White.copy(alpha = 0.28f), style = Stroke(0.7.dp.toPx()))
                }
                drawRect(SpiderRed.copy(alpha = 0.38f), Offset(9.dp.toPx(), size.height - 4.dp.toPx()), GSize(22.dp.toPx(), 1.5.dp.toPx()))
                drawRect(SpiderCyan.copy(alpha = 0.32f), Offset(31.dp.toPx(), size.height - 4.dp.toPx()), GSize(14.dp.toPx(), 1.5.dp.toPx()))
            }
        }
        if (k < 0.55f) CollapsedRow(m, ex, time, sc, 1f - k * 1.8f, colParts)
        if (k > 0.35f) ExpandedBody(m, ex, act, time, sc, ((k - 0.35f) * 1.6f).coerceIn(0f, 1f), accent, expParts)
    }
}

/** One line that glides up when it changes: the current lyric if there is one, otherwise the song title. */
@Composable private fun OneLine(text: String, color: Color, size: androidx.compose.ui.unit.TextUnit, weight: FontWeight, modifier: Modifier = Modifier) {
    AnimatedContent(
        targetState = text, modifier = modifier.clipToBounds(), label = "islandLine",
        transitionSpec = { (slideInVertically(tween(260)) { it / 2 } + fadeIn(tween(260))) togetherWith (slideOutVertically(tween(200)) { -it / 2 } + fadeOut(tween(160))) }
    ) { t -> Text(t, color = color, fontSize = size, fontWeight = weight, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

/** The current lyric as 1 to 3 stacked short lines; glides up when the line changes. */
@Composable private fun LyricStack(key: String, parts: List<String>, color: Color, sizeSp: Float, weight: FontWeight) {
    AnimatedContent(
        targetState = key to parts, modifier = Modifier.clipToBounds(), label = "islandLyric",
        contentKey = { it.first },
        transitionSpec = { (slideInVertically(tween(260)) { it / 2 } + fadeIn(tween(260))) togetherWith (slideOutVertically(tween(200)) { -it / 2 } + fadeOut(tween(160))) }
    ) { (_, ps) ->
        Column {
            ps.forEach { Text(it, color = color, fontSize = sizeSp.sp, lineHeight = (sizeSp * 1.1f).sp, fontWeight = weight, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

@Composable private fun CollapsedRow(m: IslandModel, ex: ExtraPrefs, time: Float, sc: Float, alpha: Float, parts: List<String>) {
    val hasLyric = parts.isNotEmpty()
    Row(Modifier.fillMaxSize().padding(horizontal = (5 * sc).dp).graphicsLayer { this.alpha = alpha.coerceIn(0f, 1f) }, verticalAlignment = Alignment.CenterVertically) {
        // cover with a thin progress ring around it
        Box(Modifier.size((31 * sc).dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val sw = 2.dp.toPx(); val inset = sw / 2f
                val tl = Offset(inset, inset); val sz = GSize(size.width - sw, size.height - sw)
                drawArc(Color.White.copy(alpha = 0.16f), 0f, 360f, false, tl, sz, style = Stroke(sw))
                val frac = (m.pos.toFloat() / m.dur.coerceAtLeast(1L)).coerceIn(0f, 1f)
                if (frac > 0f) drawArc(Color.White.copy(alpha = 0.9f), -90f, 360f * frac, false, tl, sz, style = Stroke(sw, cap = StrokeCap.Round))
            }
            IslandArt(m.art, (25 * sc).dp, CircleShape)
        }
        Spacer(Modifier.width((8 * sc).dp))
        Box(Modifier.weight(1f).height(((if (parts.size >= 2) 30 else 20) * sc).dp), contentAlignment = Alignment.CenterStart) {
            if (hasLyric) LyricStack(m.lyric, parts, Color.White.copy(alpha = 0.96f), (if (parts.size >= 2) 10.5f else 12.5f) * sc, FontWeight.Medium)
            else OneLine(m.title.ifBlank { "Khaas" }, Color.White, (12 * sc).sp, FontWeight.SemiBold)
        }
        if (ex.islandShowWave && !hasLyric) { Spacer(Modifier.width(6.dp)); MiniBars(m.playing, time, Modifier.size((20 * sc).dp, (16 * sc).dp), 5) }
        if (ex.islandShowStick) { Spacer(Modifier.width(4.dp)); IslandStick(m.playing, time, Modifier.size((24 * sc).dp, (28 * sc).dp)) }
    }
}

@Composable private fun ExpandedBody(m: IslandModel, ex: ExtraPrefs, act: IslandActions, time: Float, sc: Float, alpha: Float, accent: Color, parts: List<String>) {
    val showLyric = parts.isNotEmpty()
    val soft = lerp(accent, Color.White, 0.4f)
    Column(Modifier.fillMaxSize().padding(horizontal = (16 * sc).dp, vertical = (11 * sc).dp).graphicsLayer { this.alpha = alpha }) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            IslandArt(m.art, (56 * sc).dp, RoundedCornerShape((16 * sc).dp))
            Spacer(Modifier.width((12 * sc).dp))
            Column(Modifier.weight(1f)) {
                Text(m.title.ifBlank { "Khaas" }, color = Color.White, fontSize = (15 * sc).sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(m.artist, color = Color.White.copy(alpha = 0.62f), fontSize = (12 * sc).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (showLyric) Box(Modifier.padding(top = (3 * sc).dp).fillMaxWidth().height(((17 + 13 * (parts.size - 1)) * sc).dp), contentAlignment = Alignment.CenterStart) {
                    LyricStack(m.lyric, parts, soft, 12.5f * sc, FontWeight.SemiBold)
                } else if (ex.islandShowWave) MiniBars(m.playing, time, Modifier.padding(top = 5.dp).size((74 * sc).dp, (14 * sc).dp), 14)
            }
            if (ex.islandShowStick) IslandStick(m.playing, time, Modifier.size((38 * sc).dp, (46 * sc).dp))
        }
        // time · bar · time
        Row(Modifier.fillMaxWidth().padding(top = (4 * sc).dp), verticalAlignment = Alignment.CenterVertically) {
            Text(clock(m.pos), color = Color.White.copy(alpha = 0.55f), fontSize = (10 * sc).sp)
            val frac = (m.pos.toFloat() / m.dur.coerceAtLeast(1L)).coerceIn(0f, 1f)
            Box(Modifier.weight(1f).padding(horizontal = 8.dp).height(3.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.16f))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(frac).background(Brush.horizontalGradient(listOf(soft, Color.White))))
            }
            Text(clock(m.dur), color = Color.White.copy(alpha = 0.55f), fontSize = (10 * sc).sp)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            IconButton(act.prev, Modifier.size((36 * sc).dp)) { Icon(Icons.Default.SkipPrevious, "Previous", Modifier.size((24 * sc).dp), tint = Color.White) }
            Spacer(Modifier.width((10 * sc).dp))
            Box(Modifier.size((38 * sc).dp).clip(CircleShape).background(Color.White).pointerInput(Unit) { detectTapGestures(onTap = { act.toggle() }) }, contentAlignment = Alignment.Center) {
                Icon(if (m.playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause", Modifier.size((24 * sc).dp), tint = Color.Black)
            }
            Spacer(Modifier.width((10 * sc).dp))
            IconButton(act.next, Modifier.size((36 * sc).dp)) { Icon(Icons.Default.SkipNext, "Next", Modifier.size((24 * sc).dp), tint = Color.White) }
        }
    }
}

private fun clock(ms: Long): String { val s = (ms / 1000).coerceAtLeast(0); return "%d:%02d".format(s / 60, s % 60) }

@Composable private fun IslandArt(bmp: Bitmap?, size: androidx.compose.ui.unit.Dp, shape: androidx.compose.ui.graphics.Shape) {
    Box(Modifier.size(size).clip(shape).background(Color.White.copy(alpha = 0.1f)), contentAlignment = Alignment.Center) {
        if (bmp != null) { val img = remember(bmp) { bmp.asImageBitmap() }; Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        else Icon(Icons.Default.MusicNote, null, Modifier.size(size / 2), tint = Color.White.copy(alpha = 0.6f))
    }
}

/** A few bars that jump with the real loudness (needs the normal engine; in bit-perfect mode they gently idle). */
@Composable private fun MiniBars(playing: Boolean, time: Float, modifier: Modifier, n: Int) {
    Canvas(modifier) {
        val lvl = if (playing) Loudness.read(SystemClock.elapsedRealtime()) else 0f
        val t = time
        val gap = size.width / (n * 2f - 1f)
        for (i in 0 until n) {
            val idle = if (playing) 0.22f + 0.12f * (0.5f + 0.5f * sin(t * 4f + i * 0.9f)) else 0.12f
            val wob = 0.5f + 0.5f * sin(t * 9f + i * 1.7f)
            val hgt = (size.height * (idle + lvl * (0.35f + 0.5f * wob)).coerceIn(0.1f, 1f))
            drawRoundRect(Color.White.copy(alpha = if (playing) 0.9f else 0.4f), Offset(i * 2 * gap, (size.height - hgt) / 2f), androidx.compose.ui.geometry.Size(gap, hgt), CornerRadius(gap / 2f))
        }
    }
}

/** The same stick figure as the player, tiny: dances while music plays, harder when it's loud. */
@Composable private fun IslandStick(playing: Boolean, time: Float, modifier: Modifier) {
    val pen = remember { DrawPen() }
    val acc = rememberAccessory()
    val painter = remember(pen) { Painter(pen).also { it.withPeekers = false } }
    Canvas(modifier) {
        val u = size.height / 27f
        pen.palette(Color.White, Color(0xFF8FB8FF), true)
        val lvl = if (playing) Loudness.read(SystemClock.elapsedRealtime()) else 0f
        painter.t = time; painter.energy = lvl; painter.react = 0f; painter.accessory = acc
        val s = if (playing) sin(time * 7f) else 0f
        val c = if (playing) sin(time * 7f + 1.6f) else 0f
        pen.begin(this, u, size.width / 2f, size.height - 1.2f * u)
        painter.fig(
            cx = 0f, jump = if (playing) 1.2f * kotlin.math.abs(s) else 0f, lean = 6f * s,
            a1 = 60f + 45f * s, e1 = 20f, a2 = -60f - 45f * c, e2 = 20f,
            t1 = -10f + 10f * s, k1 = 8f, t2 = 10f - 10f * s, k2 = 8f
        )
        pen.end()
    }
}
