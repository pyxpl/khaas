package com.khaas.player.ui

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import android.view.Surface
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.khaas.player.data.WaveformRepo
import com.khaas.player.lyrics.Lyrics
import com.khaas.player.lyrics.LyricsKind
import com.khaas.player.lyrics.LyricsHub
import com.khaas.player.lyrics.SongKey
import com.khaas.player.lyrics.isGuess
import com.khaas.player.playback.ShakeLogic
import com.khaas.player.reel.Faces
import com.khaas.player.reel.FramePacer
import com.khaas.player.reel.ReelEngine
import com.khaas.player.reel.ReelInput
import com.khaas.player.reel.ReelTemplates
import com.khaas.player.reel.ReelTimeline
import com.khaas.player.reel.TiltMath
import com.khaas.player.settings.ExtraStore
import com.khaas.player.settings.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt
import kotlin.math.roundToInt

/**
 * Lyric reel: the lyrics of the playing song turned into live motion graphics. Everything is drawn on the phone with the
 * Android canvas (see the `reel` package); nothing is rendered or stored in advance.
 */

/** Provided by the player screen. Null where the reel cannot be opened. */
val LocalOpenReel = compositionLocalOf<(() -> Unit)?> { null }

/**
 * Reels prefer a genuine word-timed ASS-derived/ELRC timeline even when the main lyrics panel is displaying another variant.
 * If no word timing exists, retain the selected synced line source; the Reel engine may then use its line-sync fallback.
 */
private fun reelLyrics(l: LyricsUi): Lyrics? {
    val ready = l as? LyricsUi.Ready ?: return null
    val options = ready.options
    val selected = options.lyrics
    val candidates = buildList {
        options.variants[LyricsKind.ELRC]?.let(::add)
        options.extras.forEach(::add)
        options.variants.values.forEach(::add)
        add(selected)
    }
    candidates.firstOrNull { it.synced && it.wordSynced && !it.isGuess() }?.let { return it }
    return selected.takeIf { it.synced }
        ?: options.bestSynced()
        ?: options.extras.firstOrNull { it.synced && !it.isGuess() }
}

/** True when the song has time-synced lyrics the reel can follow. Plain lyrics have no timestamps, so nothing is invented for them. */
fun reelAvailable(l: LyricsUi): Boolean =
    reelLyrics(l)?.let { ly -> ly.synced && ly.lines.any { it.text.isNotBlank() } } == true

/** Opens the lyric reel. */
@Composable fun ReelButton(lyrics: LyricsUi, modifier: Modifier = Modifier, size: Dp = 32.dp, icon: Dp = 17.dp) {
    val open = LocalOpenReel.current ?: return
    if (!reelAvailable(lyrics)) return
    val cs = MaterialTheme.colorScheme
    val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val squish by androidx.compose.animation.core.animateFloatAsState(
        if (pressed) 0.88f else 1f,
        androidx.compose.animation.core.spring(dampingRatio = 0.5f, stiffness = 520f), label = "reelGlass"
    )
    // A quiet, see-through circle in every theme, so it does not pull the eye away from the lyrics.
    val ink = cs.onSurface
    Box(
        modifier.size(size)
            .graphicsLayer { scaleX = squish; scaleY = squish }
            .clip(CircleShape)
            .background(ink.copy(alpha = 0.05f))
            .border(1.dp, ink.copy(alpha = 0.10f), CircleShape)
            .clickable(src, null, role = androidx.compose.ui.semantics.Role.Button, onClickLabel = "Open lyric reel", onClick = open),
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Default.AutoAwesome, "Lyric reel", Modifier.size(icon), tint = ink.copy(alpha = 0.6f))
    }
}

@Composable fun ReelOverlay(vm: PlayerVM, now: Now, p: Prefs, onClose: () -> Unit) {
    val ctx = LocalContext.current.applicationContext
    BackHandler(onBack = onClose)
    val dark = LocalDark.current
    val calm = LocalReduceMotion.current || p.powerSaver
    val hostView = LocalView.current

    // the template: the last one used, loaded once, then whatever the user picks (swipe or the strip)
    val saved by produceState<String?>(null) { value = runCatching { ExtraStore.flow(ctx).first().reelTemplate }.getOrDefault(ReelTemplates.DEFAULT) }
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    val id = picked ?: saved
    val kick = remember { LongArray(1) }
    fun choose(next: String) {
        picked = next
        kick[0] = SystemClock.elapsedRealtime()
        saveExtra(ctx) { it.copy(reelTemplate = next) }
    }

    // OLED black: no template backdrop at all (no moving shapes or figures behind the lyric). Remembered for every edit.
    val savedOled by produceState<Boolean?>(null) { value = runCatching { ExtraStore.flow(ctx).first().reelOled }.getOrDefault(false) }
    var oledPick by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val oled = oledPick ?: savedOled ?: false
    fun toggleOled() {
        val next = !oled
        oledPick = next
        kick[0] = SystemClock.elapsedRealtime()   // redraw even while paused
        saveExtra(ctx) { it.copy(reelOled = next) }
    }

    val savedCam by produceState<Boolean?>(null) { value = runCatching { ExtraStore.flow(ctx).first().reelCamera }.getOrDefault(true) }
    var camPick by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val camera = camPick ?: savedCam ?: true
    fun toggleCamera() {
        val next = !camera
        camPick = next
        kick[0] = SystemClock.elapsedRealtime()
        saveExtra(ctx) { it.copy(reelCamera = next) }
    }

    // Observe the shared hub so a late lyric/ASS resolution or source change updates
    // an already-open Reel without requiring the user to close and reopen it.
    val hubRevision by LyricsHub.revision.collectAsState()
    val songKey = remember(now.mediaId, now.title, now.artist, vm.durMs) {
        SongKey(now.mediaId, now.title, now.artist, vm.durMs)
    }
    // Use the same resolved ASS-derived lyrics that PlayerVM published for Stems.
    // That source deliberately prefers genuine ELRC / Whisper word times even if
    // the main lyrics panel is currently showing a different line-only variant.
    val sharedLyrics = LyricsHub.shown(now.mediaId, songKey)?.takeIf { it.synced }
    val sharedTimeline = LyricsHub.timelineFor(now.mediaId, songKey)
    val lyrics = sharedLyrics ?: reelLyrics(now.lyrics)
    val lyricsHash = remember(lyrics) { lyrics?.let(com.khaas.player.lyrics.LyricsHash::of) }
    val timeline by produceState<ReelTimeline?>(null, now.mediaId, hubRevision, sharedTimeline, lyricsHash) {
        value = null
        value = when {
            sharedTimeline != null && sharedLyrics != null -> withContext(Dispatchers.Default) {
                ReelTimeline.build(sharedTimeline, sharedLyrics.source)
            }
            lyrics != null && lyrics.synced && lyrics.lines.isNotEmpty() -> withContext(Dispatchers.Default) {
                ReelTimeline.build(lyrics)
            }
            else -> null
        }
    }

    val engine = remember { ReelEngine() }
    val inp = remember { ReelInput() }
    val tpl = ReelTemplates.byId(id)
    val defFonts by rememberExtra()
    remember {
        com.khaas.player.reel.Baked.dir = java.io.File(ctx.filesDir, "doodle_cache")
        // The old cache belonged to the removed Wiggly edits.
        Thread { runCatching { java.io.File(ctx.filesDir, "wiggly_cache").deleteRecursively() } }.start()
    }
    remember(defFonts.defaultFonts) { Faces.install(ctx.assets, defFonts.defaultFonts) }
    LaunchedEffect(ctx) { withContext(Dispatchers.Default) { Faces.warm() } }

    // Only register the accelerometer for templates that need physical interaction, and only while Khaas is foreground.
    val sensorManager = remember(ctx) { ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager }
    val accelerometer = remember(sensorManager) { sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) }
    val appForeground = AppState.foreground
    DisposableEffect(tpl.usesTilt, appForeground, sensorManager, accelerometer, hostView) {
        if (!tpl.usesTilt || !appForeground || sensorManager == null || accelerometer == null) {
            inp.tiltLive = false
            inp.tiltX = 0f; inp.tiltY = 1f; inp.shake = 0f
            onDispose { }
        } else {
            val logic = ShakeLogic()
            val gravity = FloatArray(2)
            var hasGravity = false
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    if (event.values.size < 3) return
                    TiltMath.screenGravity(
                        event.values[0], event.values[1],
                        hostView.display?.rotation ?: Surface.ROTATION_0, gravity
                    )
                    val previousX = inp.tiltX
                    val previousY = inp.tiltY
                    if (!hasGravity) {
                        inp.tiltX = gravity[0]; inp.tiltY = gravity[1]; hasGravity = true
                    } else {
                        // Low-pass filtering removes hand tremor while retaining intentional phone movement.
                        inp.tiltX += (gravity[0] - inp.tiltX) * 0.22f
                        inp.tiltY += (gravity[1] - inp.tiltY) * 0.22f
                    }
                    inp.tiltLive = true
                    // Wake the paused frame loop only for a meaningful change, not every sensor sample.
                    if (abs(inp.tiltX - previousX) > 0.025f || abs(inp.tiltY - previousY) > 0.025f) {
                        kick[0] = SystemClock.elapsedRealtime()
                    }
                    val magnitude = sqrt(
                        event.values[0] * event.values[0] +
                            event.values[1] * event.values[1] +
                            event.values[2] * event.values[2]
                    ) / SensorManager.GRAVITY_EARTH
                    if (logic.onSample(SystemClock.elapsedRealtime(), magnitude)) {
                        inp.shake = 1f
                        kick[0] = SystemClock.elapsedRealtime()
                    }
                }
                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }
            val registered = sensorManager.registerListener(listener, accelerometer, SensorManager.SENSOR_DELAY_GAME)
            if (!registered) inp.tiltLive = false
            onDispose {
                sensorManager.unregisterListener(listener)
                inp.tiltLive = false; inp.tiltX = 0f; inp.tiltY = 1f; inp.shake = 0f
            }
        }
    }

    DisposableEffect(engine) {
        val cb = object : ComponentCallbacks2 {
            override fun onTrimMemory(level: Int) { engine.trimMemory(level) }
            override fun onConfigurationChanged(newConfig: Configuration) {}
            @Deprecated("Deprecated in Java") override fun onLowMemory() { engine.trimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) }
        }
        ctx.registerComponentCallbacks(cb)
        onDispose { ctx.unregisterComponentCallbacks(cb); engine.release() }
    }


    // loudness is only decoded when the template reacts to it (PULSE)
    val wave by produceState<FloatArray?>(null, now.mediaId, vm.durMs / 1000L, tpl.usesLevel) {
        value = null
        val dur = vm.durMs
        if (!tpl.usesLevel || dur <= 0L) return@produceState
        withContext(Dispatchers.IO) { WaveformRepo.peek(ctx, now.mediaId, dur) }?.let { value = it; return@produceState }
        val uri = vm.db.tracks().byId(now.mediaId)?.uri ?: return@produceState
        value = WaveformRepo.get(ctx, now.mediaId, uri, dur)
    }

    SideEffect {
        inp.timeline = timeline
        inp.accent = now.accent.toArgb()
        inp.dark = dark
        inp.calm = calm
        inp.oled = oled
        inp.camera = camera
        inp.wave = wave
        inp.title = now.title; inp.artist = now.artist; inp.album = now.album
        inp.art = now.art
        inp.durMs = vm.durMs
    }

    // frame loop: smooth playhead (the player only reports it ~5x a second), no frames while paused and nothing is moving
    var tick by remember { mutableLongStateOf(0L) }
    val playingNow by rememberUpdatedState(vm.playing)
    val calmNow by rememberUpdatedState(calm)
    val usesTiltNow by rememberUpdatedState(tpl.usesTilt)
    LaunchedEffect(Unit) {
        var lastPos = vm.posMs
        var anchorPos = lastPos.toFloat()
        var anchorAt = SystemClock.elapsedRealtime()
        var shown = anchorPos
        var lastActive = anchorAt
        var wasPlaying = playingNow
        var lastFrameNanos = 0L
        val framePacer = FramePacer()
        var slowFrames = 0
        var fastFrames = 0
        var lastCompSeq = -1L
        inp.songMs = shown
        while (isActive) {
            val nowMs = SystemClock.elapsedRealtime()
            val displayFps = (hostView.display?.refreshRate ?: 60f).roundToInt().coerceIn(30, 120)
            val readySeq = engine.compReadySeq
            if (readySeq != lastCompSeq) {
                lastCompSeq = readySeq
                lastActive = nowMs
            }
            val pos = vm.posMs
            if (pos != lastPos) { lastPos = pos; anchorPos = pos.toFloat(); anchorAt = nowMs; lastActive = nowMs }
            val pl = playingNow
            if (pl != wasPlaying) { if (pl) anchorAt = nowMs else anchorPos = shown; wasPlaying = pl; lastActive = nowMs }
            lastActive = max(lastActive, kick[0])
            val idleWindowMs = if (usesTiltNow) 2_000L else 800L
            if (!AppState.foreground || (!pl && nowMs - lastActive > idleWindowMs)) {
                lastFrameNanos = 0L
                framePacer.reset()
                delay(60)
                continue
            }
            val nanos = withFrameNanos { it }
            if (lastFrameNanos != 0L && nanos > lastFrameNanos) {
                val frameMs = (nanos - lastFrameNanos) / 1_000_000f
                val budgetMs = 1000f / displayFps
                if (frameMs > max(20f, budgetMs * 1.55f)) {
                    slowFrames++
                    fastFrames = 0
                } else {
                    slowFrames = (slowFrames - 1).coerceAtLeast(0)
                    if (frameMs <= budgetMs * 1.2f) fastFrames++ else fastFrames = 0
                }
                if (slowFrames >= 6) { inp.lite = true; slowFrames = 0; fastFrames = 0 }
                if (inp.lite && fastFrames >= 180) { inp.lite = false; fastFrames = 0; slowFrames = 0 }
            }
            lastFrameNanos = nanos
            // Cap normal work at 90 Hz, use 60 Hz in lite mode, and halve the target in reduce-motion/power-saver mode.
            // This drops exactly the required display frames (e.g. 90 -> 60) rather than accidentally falling to 30 Hz.
            val baseFps = displayFps.coerceAtMost(90)
            val targetFps = when {
                calmNow -> (baseFps / 2).coerceAtLeast(30)
                inp.lite -> displayFps.coerceAtMost(60)
                else -> baseFps
            }
            // Fractional phase pacing preserves the requested ratio on 90/120 Hz displays.
            if (!framePacer.shouldRender(displayFps, targetFps)) continue
            val target = if (pl) anchorPos + (SystemClock.elapsedRealtime() - anchorAt) else anchorPos
            val d = target - shown
            shown = if (abs(d) > 250f) target else shown + d * 0.5f
            inp.songMs = shown
            inp.durMs = vm.durMs
            tick = nanos
        }
    }

    // controls fade away after a few seconds; a tap brings them back
    var chrome by remember { mutableStateOf(true) }
    var poke by remember { mutableLongStateOf(0L) }
    LaunchedEffect(chrome, poke) { if (chrome) { delay(3800); chrome = false } }
    fun step(by: Int) { choose(ReelTemplates.next(tpl.id, by).id); chrome = true; poke++ }

    val message = when {
        timeline != null -> null
        now.lyrics == LyricsUi.Loading -> "Searching lyrics…"
        lyrics != null && lyrics.synced -> null
        lyrics != null -> "These lyrics have no timestamps, so a reel can't follow them."
        else -> "No synced lyrics for this song yet."
    }

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .pointerInput(Unit) { detectTapGestures(onTap = { chrome = !chrome; poke++ }) }
            .pointerInput(tpl.id) {
                var acc = 0f
                detectHorizontalDragGestures(onDragStart = { acc = 0f }, onDragEnd = {
                    if (acc < -90f) step(1) else if (acc > 90f) step(-1)
                }) { change, dx -> acc += dx; change.consume() }
            }
            .pointerInput(Unit) {
                var acc = 0f
                detectVerticalDragGestures(onDragStart = { acc = 0f }, onDragEnd = { if (acc > 150f) onClose() }) { _, dy -> acc += dy }
            }
    ) {
        if (id != null) {
            Canvas(Modifier.fillMaxSize()) {
                val t = tick
                drawIntoCanvas { cv -> engine.render(cv.nativeCanvas, size.width.toInt(), size.height.toInt(), density, tpl, inp, t) }
            }
        }
        if (message != null) {
            Text(message, Modifier.align(Alignment.Center).padding(32.dp), color = Color.White.copy(alpha = 0.75f),
                fontSize = 15.sp, textAlign = TextAlign.Center)
        }

        AnimatedVisibility(chrome, Modifier.align(Alignment.TopCenter), enter = fadeIn(), exit = fadeOut()) {
            Row(
                Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.6f), Color.Transparent)))
                    .statusBarsPadding().padding(start = 6.dp, end = 16.dp, top = 4.dp, bottom = 18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClose) { Icon(Icons.Default.KeyboardArrowDown, "Close the reel", Modifier.size(30.dp), tint = Color.White) }
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(tpl.label.uppercase(), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                        if (tpl.badge.isNotBlank()) {
                            Text("  ·  ${tpl.badge}", color = Color(0xFFFFD166), fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                        }
                    }
                    Text(tpl.tagline, color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton({ toggleOled(); poke++ }) {
                    Icon(
                        if (oled) Icons.Default.LightMode else Icons.Default.DarkMode,
                        if (oled) "Show the edit's own background" else "Pure OLED black background",
                        Modifier.size(22.dp), tint = if (oled) Color(0xFFFFD166) else Color.White
                    )
                }
                IconButton({ toggleCamera(); poke++ }) {
                    Icon(
                        Icons.Default.Videocam,
                        if (camera) "Camera follows the words: on" else "Camera follows the words: off",
                        Modifier.size(22.dp), tint = if (camera) Color(0xFFFFD166) else Color.White.copy(alpha = 0.55f)
                    )
                }
                Text((ReelTemplates.indexOf(tpl.id) + 1).toString() + " / " + ReelTemplates.all.size, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp)
            }
        }

        AnimatedVisibility(chrome, Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) {
            Column(
                Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f))))
                    .navigationBarsPadding().padding(top = 28.dp, bottom = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                val dur = vm.durMs.coerceAtLeast(1L)
                var dragFrac by remember(now.mediaId) { mutableStateOf<Float?>(null) }
                val seekFraction = dragFrac ?: (vm.posMs.toFloat() / dur).coerceIn(0f, 1f)
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(fmtTime(dragFrac?.let { (it * dur).toLong() } ?: vm.posMs), color = Color.White.copy(alpha = 0.72f), fontSize = 10.sp)
                    GlassSlider(
                        value = seekFraction,
                        onValueChange = { dragFrac = it; poke++ },
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                        onValueChangeFinished = {
                            dragFrac?.let { vm.seek((it * dur).toLong().coerceIn(0L, dur)) }
                            dragFrac = null
                            poke++
                        }
                    )
                    Text(fmtTime(vm.durMs), color = Color.White.copy(alpha = 0.72f), fontSize = 10.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    IconButton({ vm.prev(); poke++ }) { Icon(Icons.Default.SkipPrevious, "Previous", Modifier.size(30.dp), tint = Color.White) }
                    Box(
                        Modifier.size(54.dp).pressScale().clip(CircleShape).background(Color.White)
                            .clickable { vm.toggle(); poke++ },
                        contentAlignment = Alignment.Center
                    ) { Icon(if (vm.playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (vm.playing) "Pause" else "Play", Modifier.size(32.dp), tint = Color.Black) }
                    IconButton({ vm.next(); poke++ }) { Icon(Icons.Default.SkipNext, "Next", Modifier.size(30.dp), tint = Color.White) }
                }
                val listState = rememberLazyListState()
                val sel = ReelTemplates.indexOf(tpl.id)
                LaunchedEffect(sel) { listState.animateScrollToItem(max(0, sel - 2)) }
                LazyRow(
                    Modifier.fillMaxWidth().padding(top = 14.dp), state = listState,
                    contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    itemsIndexed(ReelTemplates.all, key = { _, t -> t.id }) { i, t ->
                        Column(
                            Modifier.width(62.dp).clickable { choose(t.id); poke++ },
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                Modifier.size(46.dp).clip(CircleShape)
                                    .background(Brush.linearGradient(listOf(Color(t.swatchA), Color(t.swatchB))))
                                    .border(if (i == sel) 2.dp else 0.5.dp, if (i == sel) Color.White else Color.White.copy(alpha = 0.3f), CircleShape)
                            )
                            Text(t.label, Modifier.padding(top = 5.dp), color = Color.White.copy(alpha = if (i == sel) 1f else 0.65f),
                                fontSize = 11.sp, fontWeight = if (i == sel) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}
