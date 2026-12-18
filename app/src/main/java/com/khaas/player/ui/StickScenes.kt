package com.khaas.player.ui

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clipToBounds
import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.input.pointer.pointerInput
import com.khaas.player.playback.Loudness
import com.khaas.player.settings.ExtraPrefs
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min

/*
 * Compose side of the "crowd": the little stick-figure shows that live behind the album cover.
 * The drawing itself is in Crowd.kt (pure Kotlin); this file only provides the clock, the Canvas backend and the
 * state that ties the shrinking cover, the stage behind it and the ambient particles together.
 *
 * Cost: no bitmaps, no GIF decoding. One shared song-position clock (up to the selected display rate, using a 90 FPS prepared master) that only runs while a song is playing, and each canvas
 * has its own graphicsLayer so only that tiny layer is re-recorded, never the rest of the player screen.
 */

/** How much the cover shrinks (bottom-anchored) to make room for the crowd standing on its top edge. */
const val CARD_SHRINK = 0.2f

/** 0 = hidden behind the cover, 1 = fully out; the spring may overshoot a little, which gives the pop. */
fun crowdK(out: Float) = out.coerceIn(0f, 1.2f)

@Stable class SceneClock { var t by mutableFloatStateOf(0f) }

/**
 * A song-position clock, not a stopwatch. It interpolates between the ViewModel's coarse position samples while the
 * screen is visible, then immediately resynchronizes after background/foreground transitions or seeks. All active
 * scene composables consume one demand-driven Compose frame source, naturally capped by the physical display refresh rate.
 */
@Composable fun rememberSceneClock(
    active: Boolean,
    resetKey: Long = 0L,
    requestedFps: Int = 90,
    positionMs: () -> Long = { 0L },
    playing: Boolean = active
): SceneClock {
    val clock = remember { SceneClock() }
    val foreground = AppState.foreground
    val reduceMotion = AppState.pagerMoving      // read here: only this scene recomposes, never the app
    val reelOpen = AppState.reelOpen
    val latestPosition by rememberUpdatedState(positionMs)
    // During a tab swipe, release the shared frame clock so scenes do not compete with the pager/GPU.
    val clockActive = active && playing && foreground && !reduceMotion && !reelOpen
    rememberSharedAnimationSubscription(clockActive)
    LaunchedEffect(resetKey) { clock.t = latestPosition().coerceAtLeast(0L) / 1000f }
    LaunchedEffect(active, playing, foreground, requestedFps, resetKey, reduceMotion, reelOpen) {
        clock.t = latestPosition().coerceAtLeast(0L) / 1000f
        if (!clockActive) return@LaunchedEffect
        val targetFps = (if (requestedFps <= 0) AnimationCache.MASTER_FPS else requestedFps).coerceIn(30, AnimationCache.MASTER_FPS)
        val minFrameNanos = 1_000_000_000L / targetFps
        var anchorPositionMs = latestPosition().coerceAtLeast(0L)
        var anchorElapsedMs = SystemClock.elapsedRealtime()
        var lastPublishedFrame = 0L
        SharedAnimationClock.frames.collect { frameNanos ->
            if (frameNanos == 0L) return@collect
            val observedPosition = latestPosition().coerceAtLeast(0L)
            val nowMs = SystemClock.elapsedRealtime()
            // Re-anchor on each shared playback sample, including seeks and track transitions.
            if (kotlin.math.abs(observedPosition - anchorPositionMs) >= 25L) {
                anchorPositionMs = observedPosition
                anchorElapsedMs = nowMs
            }
            if (lastPublishedFrame == 0L || frameNanos - lastPublishedFrame >= minFrameNanos) {
                val extrapolated = if (playing) (nowMs - anchorElapsedMs).coerceIn(0L, 400L) else 0L
                clock.t = (anchorPositionMs + extrapolated).coerceAtLeast(0L) / 1000f
                lastPublishedFrame = frameNanos
            }
        }
    }
    return clock
}

/** Load a compiled episode when available; the procedural painter remains the always-available fallback. */
@Composable private fun rememberCachedEpisode(kind: StickKind, episode: Int, treeUri: String?, x: ExtraPrefs): CachedEpisode? {
    if (!AnimationCache.USE_FOR_PLAYBACK) return null
    val context = LocalContext.current.applicationContext
    val revision by AnimationCache.revision.collectAsState()
    val style = if (x.charStyle == "BEAN") STYLE_BEAN else STYLE_STICK
    val cached by produceState<CachedEpisode?>(null, context, treeUri, kind, episode, style, revision) {
        value = AnimationCache.loadEpisode(context, treeUri, kind, episode, style)
    }
    return cached
}

private fun Painter.drawPreparedOrProcedural(kind: StickKind, position: StickScenePosition, cached: CachedEpisode?) {
    // Prepared clips are used for everything: the character style is part of the file, hats / headphones are drawn from the stored
    // head positions and the loudness bounce is a pen offset. Only the brief tap reaction (about one second) is drawn live.
    // Loudness no longer forces live drawing: the prepared clip is simply made to bounce to the music (pen offset, see below).
    val needsLive = react > 0.001f
    if (needsLive || cached == null || cached.fps != AnimationCache.MASTER_FPS || cached.frameCount <= 0) {
        scene(kind)
        return
    }
    pen.k = position.alpha
    pen.oy = -energy * 1.8f * kotlin.math.abs(kotlin.math.sin(kotlin.math.PI.toFloat() * t / 0.55f))
    val frame = (position.localSeconds * cached.fps).toInt().coerceIn(0, cached.frameCount - 1)
    // the clip stores where every head is, so the hat / headphones of the moment are simply drawn on top: nothing is re-rendered
    cached.drawFrame(frame, pen) { x, y, hr, face, s, ink, a -> if (accessory != 0) accessoryAt(x, y, hr, face, s, ink, a) }
    pen.k = 1f; pen.oy = 0f
    drawSceneDecorations(position)
}


private fun Painter.applyFx(x: ExtraPrefs, accessory: Int, react: Float, reactKind: Int) {
    this.accessory = if (x.stickAccessories) accessory else 0
    this.style = if (x.charStyle == "BEAN") STYLE_BEAN else STYLE_STICK
    this.energy = if (x.stickLoud) Loudness.read(SystemClock.elapsedRealtime()) else 0f
    this.react = if (x.stickReact) react else 0f
    this.reactKind = reactKind
}

@Composable internal fun rememberAccessory(): Int = remember {
    val c = java.util.Calendar.getInstance()
    stickAccessoryFor(c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MONTH) + 1)
}

/** Everything the cover, the stage and the ambient layer share. */
@Stable class CrowdUi(
    val clock: SceneClock, val out: State<Float>, val ambient: State<Float>, val toggle: () -> Unit,
    val cacheTreeUri: String?, val fps: Int
)

/**
 * Creates the shared crowd state for the player screen, or null when scenes are off / the theme is the iPod (which has its own strip).
 * About 1.5 s after a song starts the crowd pops out from behind the cover; tapping the cover sends them back (for that song only).
 */
@Composable fun rememberCrowd(vm: PlayerVM, theme: AppTheme, trackId: Long, p: com.khaas.player.settings.Prefs): CrowdUi? {
    val enabled = vm.stickOn && !p.powerSaver && vm.sceneVisible && theme != AppTheme.IPOD
    val playing = vm.playing
    var up by remember(trackId) { mutableStateOf(false) }
    var hiddenByUser by remember(trackId) { mutableStateOf(false) }
    LaunchedEffect(enabled, playing, hiddenByUser, trackId) {
        if (!enabled) { up = false; return@LaunchedEffect }
        if (playing && !hiddenByUser && !up) { delay(1500); up = true }
    }
    val out = animateFloatAsState(if (enabled && up) 1f else 0f, spring(dampingRatio = 0.5f, stiffness = 150f), label = "crowdOut")
    val calm = animateFloatAsState(if (playing) 1f else 0f, tween(600), label = "crowdCalm")
    val clock = rememberSceneClock(enabled && playing && up, trackId, p.fps, { vm.posMs }, playing)
    val ambient = remember { derivedStateOf { (0.3f + 0.7f * out.value.coerceIn(0f, 1f)) * calm.value } }
    val toggle = remember(trackId) { { if (up) { up = false; hiddenByUser = true } else { up = true; hiddenByUser = false } } }
    return remember(enabled, toggle, p.animationCacheTreeUri, p.fps) {
        if (enabled) CrowdUi(clock, out, ambient, toggle, p.animationCacheTreeUri, p.fps) else null
    }
}

// ------------------------------------------------------------------------------------------------ Canvas backend

/** Maps the engine's [Pen] calls onto a Compose [DrawScope]. One instance is reused for every frame (no allocation per call). */
internal class DrawPen : Pen {
    private var sc: DrawScope? = null
    private var u = 1f; private var ox = 0f; private var oy = 0f; private var minStroke = 1f
    private val colors = Array(8) { Color.White }
    private val strokes = arrayOfNulls<Stroke>(64)
    private val path = Path()

    fun palette(body: Color, accent: Color, dark: Boolean) {
        colors[INK_BODY] = body; colors[INK_ACCENT] = accent
        colors[INK_WARM] = if (dark) Color(0xFFFFD166) else Color(0xFFE39A00)
        colors[INK_HOT] = if (dark) Color(0xFFFF5D73) else Color(0xFFE0334C)
        colors[INK_COOL] = if (dark) Color(0xFF7FD6FF) else Color(0xFF2B8FD6)
        colors[INK_GREEN] = if (dark) Color(0xFF7BE095) else Color(0xFF1F9D55)
        colors[INK_WHITE] = Color.White; colors[INK_DARK] = Color(0xFF151820)
    }
    fun begin(scope: DrawScope, unit: Float, x0: Float, y0: Float) { sc = scope; u = unit; ox = x0; oy = y0; minStroke = 1.1f * scope.density }
    fun end() { sc = null }

    private fun col(ink: Int, a: Float): Color { val c = colors[ink]; return c.copy(alpha = c.alpha * a.coerceIn(0f, 1f)) }
    private fun stroke(wPx: Float): Stroke {
        val k = (wPx * 2f).toInt().coerceIn(1, 63)
        return strokes[k] ?: Stroke(width = k / 2f).also { strokes[k] = it }
    }

    override fun line(x1: Float, y1: Float, x2: Float, y2: Float, w: Float, ink: Int, a: Float) {
        if (a <= 0.01f) return
        sc?.drawLine(col(ink, a), Offset(ox + x1 * u, oy + y1 * u), Offset(ox + x2 * u, oy + y2 * u), strokeWidth = max(w * u, minStroke), cap = StrokeCap.Round)
    }
    override fun dot(x: Float, y: Float, r: Float, ink: Int, a: Float) {
        if (a <= 0.01f) return
        sc?.drawCircle(col(ink, a), radius = max(r * u, minStroke * 0.5f), center = Offset(ox + x * u, oy + y * u))
    }
    override fun ring(x: Float, y: Float, r: Float, w: Float, ink: Int, a: Float) {
        if (a <= 0.01f) return
        sc?.drawCircle(col(ink, a), radius = r * u, center = Offset(ox + x * u, oy + y * u), style = stroke(max(w * u, minStroke)))
    }
    override fun oval(x: Float, y: Float, rx: Float, ry: Float, w: Float, ink: Int, a: Float) {
        if (a <= 0.01f) return
        sc?.drawOval(col(ink, a), topLeft = Offset(ox + (x - rx) * u, oy + (y - ry) * u), size = Size(2f * rx * u, 2f * ry * u), style = stroke(max(w * u, minStroke)))
    }
    override fun heart(x: Float, y: Float, s: Float, ink: Int, a: Float) {
        if (a <= 0.01f) return
        val cx = ox + x * u; val cy = oy + y * u; val k = s * u
        path.reset()
        path.moveTo(cx, cy + k * 0.95f)
        path.cubicTo(cx - k * 1.5f, cy + k * 0.1f, cx - k * 1.1f, cy - k * 1.0f, cx, cy - k * 0.35f)
        path.cubicTo(cx + k * 1.1f, cy - k * 1.0f, cx + k * 1.5f, cy + k * 0.1f, cx, cy + k * 0.95f)
        path.close()
        sc?.drawPath(path, col(ink, a))
    }
}

@Composable private fun rememberPen(): DrawPen {
    val pen = remember { DrawPen() }
    pen.palette(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.93f), MaterialTheme.colorScheme.primary, LocalDark.current)
    return pen
}

/**
 * The crowd that lives behind the album cover. [stage] spans exactly the cover's layout box. While [out] is 0 everything is
 * hidden behind the cover (and nothing is drawn at all); as the cover shrinks towards its bottom edge the figures rise out
 * from behind it and stand on its top edge, with a few more peeking out of the sides.
 */
@Composable fun CrowdStage(
    kind: StickKind, clock: SceneClock, out: State<Float>, breathe: State<Float>, modifier: Modifier = Modifier,
    cacheTreeUri: String? = null
) {
    val pen = rememberPen()
    val painter = remember(pen) { Painter(pen) }
    val position by remember(kind, clock) { derivedStateOf { stickScenePosition(kind, clock.t, SceneSeed.seed) } }
    val extra by rememberExtra()
    val accessory = rememberAccessory()
    val cached = rememberCachedEpisode(kind, position.episode, cacheTreeUri, extra)
    val react = remember { Animatable(0f) }
    var reactKind by remember { mutableIntStateOf(0) }
    val fxScope = rememberCoroutineScope()
    Canvas(
        modifier.graphicsLayer().pointerInput(extra.stickReact) {
            if (extra.stickReact) detectTapGestures {
                if (out.value > 0.5f) {
                    reactKind = (reactKind + 1) % 2
                    fxScope.launch { react.snapTo(1f); react.animateTo(0f, tween(900, easing = LinearEasing)) }
                }
            }
        }
    ) {
        val o = out.value
        if (o <= 0.01f) return@Canvas
        val s = size.width
        val k = crowdK(o)
        val sc = breathe.value * (1f - CARD_SHRINK * k)            // exactly the cover's current scale
        val py = 0.5f + 0.5f * min(k, 1f)                           // exactly the cover's current pivot
        val u = sc * s / 100f
        val x0 = (s - sc * s) / 2f
        val y0 = py * s * (1f - sc) + (1f - min(o, 1f)) * 38f * u   // the cover's top edge, minus how far they still sink behind it
        painter.t = clock.t
        painter.out = o
        painter.applyFx(extra, accessory, react.value, reactKind)
        pen.begin(this, u, x0, y0)
        painter.drawPreparedOrProcedural(kind, position, cached)
        pen.end()
    }
}

/** The same genre scene, now standing on the lower edge of the expanded lyrics panel. */
@Composable fun LyricsCrowdStage(
    kind: StickKind, visible: Boolean, playing: Boolean, modifier: Modifier = Modifier, trackId: Long = 0L,
    positionMs: () -> Long = { 0L }, fps: Int = 90, cacheTreeUri: String? = null
) {
    val clock = rememberSceneClock(visible && playing, trackId, fps, positionMs, playing)
    val reveal by animateFloatAsState(
        if (visible) 1f else 0f,
        spring(dampingRatio = 0.55f, stiffness = 175f),
        label = "lyricsCrowdReveal"
    )
    val pen = rememberPen()
    val painter = remember(pen) { Painter(pen).also { it.withPeekers = false } }
    val position by remember(kind, clock) { derivedStateOf { stickScenePosition(kind, clock.t, SceneSeed.seed) } }
    val extra by rememberExtra()
    val accessory = rememberAccessory()
    val cached = rememberCachedEpisode(kind, position.episode, cacheTreeUri, extra)
    Canvas(
        modifier.clipToBounds().graphicsLayer {
            alpha = reveal
            translationY = size.height * (1f - reveal) * 0.65f
        }
    ) {
        val u = min(size.width / 100f, size.height / 30f)
        if (u <= 0f || reveal <= 0.01f) return@Canvas
        painter.t = clock.t
        painter.out = reveal
        painter.applyFx(extra, accessory, 0f, 0)
        val x0 = (size.width - 100f * u) / 2f
        val floorY = size.height - 1.6f * u + (1f - reveal) * 20f * u
        pen.begin(this, u, x0, floorY)
        painter.drawPreparedOrProcedural(kind, position, cached)
        pen.end()
    }
}

/** Soft particles over the whole player: hearts for love songs, sparks for rock, rain for sad ones, and so on. */
@Composable fun AmbientFx(kind: StickKind, clock: SceneClock, strength: State<Float>, modifier: Modifier = Modifier) {
    val pen = rememberPen()
    val painter = remember(pen) { Painter(pen) }
    Canvas(modifier.graphicsLayer()) {
        val st = strength.value
        if (st <= 0.01f) return@Canvas
        val u = size.width / 100f
        painter.t = clock.t
        pen.begin(this, u, 0f, 0f)
        painter.ambient(kind, size.height / u, st)
        pen.end()
    }
}

/** The iPod Classic keeps its LCD strip: the same scenes, standing on the bottom edge, drawn in the screen's own ink. */
@Composable fun FloorScene(
    kind: StickKind, clock: SceneClock, ink: Color, accent: Color, dark: Boolean, modifier: Modifier = Modifier,
    cacheTreeUri: String? = null
) {
    val pen = remember { DrawPen() }
    pen.palette(ink, accent, dark)
    val painter = remember(pen) { Painter(pen).also { it.withPeekers = false } }
    val position by remember(kind, clock) { derivedStateOf { stickScenePosition(kind, clock.t, SceneSeed.seed) } }
    val extra by rememberExtra()
    val accessory = rememberAccessory()
    val cached = rememberCachedEpisode(kind, position.episode, cacheTreeUri, extra)
    Canvas(modifier.graphicsLayer()) {
        val u = min(size.width / 100f, size.height / 27f)
        if (u <= 0f) return@Canvas
        painter.t = clock.t
        painter.out = 1f
        painter.applyFx(extra, accessory, 0f, 0)
        pen.begin(this, u, (size.width - 100f * u) / 2f, size.height - 1.6f * u)
        painter.drawPreparedOrProcedural(kind, position, cached)
        pen.end()
    }
}
