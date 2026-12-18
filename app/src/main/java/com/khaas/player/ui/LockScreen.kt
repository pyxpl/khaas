package com.khaas.player.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.os.BatteryManager
import android.os.SystemClock
import android.text.format.DateFormat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.khaas.player.playback.Loudness
import com.khaas.player.settings.ExtraPrefs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Lock-screen player.
 *  - a slow aurora of the song's colours that swells with the bass (Settings > Lock screen > Moving glow)
 *  - a beat halo: a ring of bars around the cover (Settings: Beat halo), coloured by song / prism / white / LED
 *  - the cover as a soft square, a vinyl that spins up and winds down, or a pulsing orb
 *  - a clock whose digits roll like an odometer, the lyric line sliding in, a morphing play button
 *  - pull up and the whole screen follows your finger, lifts away and unlocks (or springs back if you let go early)
 * One shared frame loop drives every moving part, and it stops by itself when the music is paused and everything has settled.
 */
@Composable fun LockScreenPlayer(vm: PlayerVM, now: Now, extra: ExtraPrefs, onUnlock: () -> Unit) {
    val ctx = LocalContext.current
    val density = LocalDensity.current.density
    val is24 = remember { DateFormat.is24HourFormat(ctx) }
    val clockFmt = remember(is24) { DateTimeFormatter.ofPattern(if (is24) "HH:mm" else "h:mm", Locale.getDefault()) }
    val dateFmt = remember { DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault()) }
    var minute by remember { mutableStateOf(LocalDateTime.now()) }
    var queueOpen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(AppState.foreground) {
        while (AppState.foreground) {
            minute = LocalDateTime.now()
            delay(60_000L - (System.currentTimeMillis() % 60_000L) + 50L)
        }
    }
    val accent = now.accent
    val white = Color(0xFFF5F6FA)
    val muted = white.copy(alpha = 0.60f)
    val ink = Color(0xFF080A10)

    val vinyl = extra.lockCover == "ROUND"
    val spinSpeed by animateFloatAsState(if (vm.playing && vinyl) 36f else 0f, tween(1700, easing = FastOutSlowInEasing), label = "vinylSpeed")
    val motionOn = extra.lockEq || extra.lockFlow || vinyl
    val m = rememberLockMotion(motionOn, vm) { spinSpeed }

    // Keep the existing pull-up-to-unlock behaviour and its threshold unchanged.
    val scope = rememberCoroutineScope()
    val pull = remember { Animatable(0f) }
    val unlockPx = 105f * density
    val unlock by rememberUpdatedState(onUnlock)
    val progress: () -> Float = { (pull.value / unlockPx).coerceIn(0f, 1f) }
    val bob = rememberInfiniteTransition(label = "hint").animateFloat(0f, 1f,
        infiniteRepeatable(tween(1300, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "hintBob")

    MaterialTheme(colorScheme = darkColorScheme(primary = accent, onSurface = white, onBackground = white, background = ink, surface = Color(0xFF11131A))) {
        CompositionLocalProvider(LocalDark provides true, LocalContentColor provides white, LocalGlassHaptics provides false) {
            Box(
                Modifier.fillMaxSize().background(ink)
                    .pointerInput(queueOpen) {
                        // Let the Up Next sheet own vertical drags while it is open; otherwise keep the exact unlock gesture.
                        if (!queueOpen) {
                            var total = 0f
                            detectVerticalDragGestures(
                                onDragStart = { total = 0f },
                                onDragEnd = {
                                    scope.launch {
                                        if (total < -105f * density) {
                                            pull.animateTo(unlockPx * 2.2f, tween(170, easing = FastOutSlowInEasing))
                                            unlock()
                                            delay(500); pull.animateTo(0f, spring(0.8f, 300f))
                                        } else pull.animateTo(0f, spring(0.6f, 380f))
                                    }
                                },
                                onDragCancel = { total = 0f; scope.launch { pull.animateTo(0f, spring(0.6f, 380f)) } }
                            ) { change, dy ->
                                change.consume()
                                total += dy
                                scope.launch { pull.snapTo((-total * 0.9f).coerceIn(0f, unlockPx * 2.4f)) }
                            }
                        }
                    }
            ) {
                Box(Modifier.fillMaxSize().graphicsLayer { val p = progress(); scaleX = 1f + 0.04f * p; scaleY = 1f + 0.04f * p }) {
                    LockBackdrop(extra.lockBg, extra.lockFlow, now, accent, ink, m)
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.20f), Color.Transparent, ink.copy(alpha = 0.54f)))))
                }
                Column(
                    Modifier.fillMaxSize()
                        .graphicsLayer { val p = progress(); translationY = -pull.value * 0.6f; alpha = 1f - 0.8f * p; scaleX = 1f - 0.035f * p; scaleY = 1f - 0.035f * p }
                        .statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        PlayingGlyph(m, vm.playing, motionOn, accent, muted)
                        Spacer(Modifier.width(8.dp))
                        Text(if (vm.playing) "NOW PLAYING" else "PAUSED", fontSize = 10.sp, letterSpacing = 1.6.sp, fontWeight = FontWeight.Bold, color = muted)
                        Spacer(Modifier.weight(1f))
                        LockTorchButton(accent = accent, white = white, muted = muted)
                        if (extra.lockBattery) {
                            Spacer(Modifier.width(10.dp))
                            LockBattery(muted)
                        }
                    }

                    if (extra.lockClock) {
                        Spacer(Modifier.height(8.dp))
                        Text(minute.format(dateFmt).uppercase(Locale.getDefault()), fontSize = 10.sp, letterSpacing = 2.0.sp,
                            fontWeight = FontWeight.SemiBold, color = muted, textAlign = TextAlign.Center)
                        RollingClock(minute.format(clockFmt), white, accent)
                    } else Spacer(Modifier.height(10.dp))

                    // Large cover is the visual anchor. Existing cover / halo / backdrop preferences still apply.
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(vertical = 2.dp), contentAlignment = Alignment.Center) {
                        val cs = minOf(maxWidth * 0.84f, maxHeight * 0.88f)
                        val hidden = extra.lockCover == "HIDDEN"
                        val square = extra.lockCover == "SQUARE"
                        Canvas(Modifier.fillMaxSize()) {
                            m.frame.longValue
                            val csPx = min(size.width * 0.84f, size.height * 0.88f)
                            drawHalo(m, csPx, square, extra.lockEq, hidden, accent, extra.lockEqColor, vm.playing)
                        }
                        if (!hidden) {
                            val coverScale by animateFloatAsState(if (vm.playing) 1f else 0.985f, spring(dampingRatio = 0.72f, stiffness = 320f), label = "lockCoverScale")
                            Box(Modifier.size(cs).graphicsLayer {
                                m.frame.longValue
                                val k = coverScale * (1f + 0.020f * m.kick + 0.009f * m.level)
                                scaleX = k; scaleY = k
                            }) {
                                AnimatedContent(
                                    targetState = now.art to now.mediaId,
                                    contentKey = { it.second },
                                    transitionSpec = {
                                        (scaleIn(tween(420, easing = FastOutSlowInEasing), initialScale = 0.92f) + fadeIn(tween(360))) togetherWith
                                            (scaleOut(tween(260), targetScale = 1.05f) + fadeOut(tween(220)))
                                    },
                                    label = "lockCover"
                                ) { (art, _) -> CoverFace(art, vinyl, m, accent, white, muted) }
                                if (vinyl) Canvas(Modifier.fillMaxSize().clip(CircleShape)) {
                                    drawCircle(Brush.sweepGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.14f), Color.Transparent, Color.Transparent, Color.White.copy(alpha = 0.08f), Color.Transparent)))
                                } else Box(Modifier.fillMaxSize().clip(RoundedCornerShape(28.dp))
                                    .background(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.12f), Color.Transparent, Color.Transparent))))
                            }
                        }
                    }

                    AnimatedContent(
                        targetState = now.title to now.artist,
                        modifier = Modifier.fillMaxWidth(),
                        transitionSpec = {
                            (slideInVertically(tween(300, easing = FastOutSlowInEasing)) { it / 4 } + fadeIn(tween(260))) togetherWith
                                (slideOutVertically(tween(180)) { -it / 4 } + fadeOut(tween(140)))
                        },
                        label = "lockTitle"
                    ) { (title, artist) ->
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(title, fontSize = 22.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, color = white, textAlign = TextAlign.Center)
                            Text(artist, fontSize = 14.sp, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 3.dp), textAlign = TextAlign.Center)
                        }
                    }

                    if (extra.lockSeek) {
                        Spacer(Modifier.height(8.dp))
                        MinimalSeek(vm)
                    }
                    if (extra.lockLyrics) LockLyrics(vm, now, accent, white, muted)
                    Spacer(Modifier.height(10.dp))

                    LockTransport(vm, now, accent, white, muted)
                    Spacer(Modifier.height(10.dp))

                    // A single, purposeful action replaces the old shuffle / repeat / favourite control strip.
                    Row(
                        Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(18.dp))
                            .background(Brush.horizontalGradient(listOf(accent.copy(alpha = 0.28f), white.copy(alpha = 0.08f), accent.copy(alpha = 0.16f))))
                            .border(1.dp, white.copy(alpha = 0.13f), RoundedCornerShape(18.dp))
                            .clickable { queueOpen = true }.padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.QueueMusic, null, Modifier.size(21.dp), tint = white)
                        Spacer(Modifier.width(11.dp))
                        Column(Modifier.weight(1f)) {
                            Text("UP NEXT", fontSize = 11.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold, color = white)
                            Text(if (vm.upNext.isEmpty()) "No more songs in the queue" else "${vm.upNext.size} ${if (vm.upNext.size == 1) "song" else "songs"} in queue",
                                fontSize = 11.sp, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Icon(Icons.Default.ChevronRight, null, Modifier.size(22.dp), tint = muted)
                    }
                    Spacer(Modifier.height(8.dp))
                    Column(Modifier.align(Alignment.CenterHorizontally).padding(bottom = 8.dp).graphicsLayer { alpha = 1f - progress() },
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.KeyboardArrowUp, null, Modifier.size(21.dp).graphicsLayer { translationY = -5f * density * bob.value }, tint = white.copy(alpha = 0.48f))
                        Text("Swipe up to unlock", fontSize = 10.sp, letterSpacing = 0.5.sp, color = white.copy(alpha = 0.40f))
                    }
                }

                if (queueOpen) LockUpNextSheet(vm, onDismiss = { queueOpen = false })
            }
        }
    }
}

@Composable private fun LockTorchButton(accent: Color, white: Color, muted: Color) {
    val ctx = LocalContext.current
    val cameraManager = remember(ctx) { ctx.getSystemService(Context.CAMERA_SERVICE) as android.hardware.camera2.CameraManager }
    fun findFlashCamera(): String? = runCatching {
        cameraManager.cameraIdList.firstOrNull { id ->
            cameraManager.getCameraCharacteristics(id).get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
    }.getOrNull()
    var cameraId by remember(cameraManager) { mutableStateOf(findFlashCamera()) }
    var torchOn by remember { mutableStateOf(false) }
    var permissionGranted by remember { mutableStateOf(androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) }
    val permissionRequest = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { granted ->
        permissionGranted = granted
        if (granted) {
            cameraId = findFlashCamera()
            cameraId?.let { id -> runCatching { cameraManager.setTorchMode(id, true); torchOn = true } }
        }
    }
    DisposableEffect(cameraManager, cameraId, permissionGranted) {
        if (!permissionGranted || cameraId == null) return@DisposableEffect onDispose { }
        val callback = object : android.hardware.camera2.CameraManager.TorchCallback() {
            override fun onTorchModeChanged(id: String, enabled: Boolean) {
                if (id == cameraId) torchOn = enabled
            }
        }
        runCatching { cameraManager.registerTorchCallback(callback, android.os.Handler(android.os.Looper.getMainLooper())) }
        onDispose { runCatching { cameraManager.unregisterTorchCallback(callback) } }
    }
    val shape = RoundedCornerShape(50)
    Row(
        Modifier.clip(shape).background(if (torchOn) accent.copy(alpha = 0.24f) else white.copy(alpha = 0.08f))
            .border(1.dp, if (torchOn) accent.copy(alpha = 0.55f) else white.copy(alpha = 0.12f), shape)
            .clickable {
                if (androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    permissionRequest.launch(android.Manifest.permission.CAMERA)
                } else if (cameraId == null) {
                    cameraId = findFlashCamera()
                    val id = cameraId
                    if (id == null) android.widget.Toast.makeText(ctx, "This device has no camera flash", android.widget.Toast.LENGTH_SHORT).show()
                    else runCatching { cameraManager.setTorchMode(id, !torchOn); torchOn = !torchOn }
                        .onFailure { android.widget.Toast.makeText(ctx, "Couldn't toggle the flashlight", android.widget.Toast.LENGTH_SHORT).show() }
                } else {
                    runCatching { cameraManager.setTorchMode(cameraId!!, !torchOn); torchOn = !torchOn }
                        .onFailure { android.widget.Toast.makeText(ctx, "Couldn't toggle the flashlight", android.widget.Toast.LENGTH_SHORT).show() }
                }
            }.padding(horizontal = 11.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(if (torchOn) Icons.Default.FlashOn else Icons.Default.FlashOff, null, Modifier.size(16.dp), tint = if (torchOn) accent else white)
        Spacer(Modifier.width(6.dp))
        Text(if (torchOn) "TORCH ON" else "TORCH", fontSize = 9.sp, letterSpacing = 1.0.sp, fontWeight = FontWeight.Bold, color = if (torchOn) white else muted)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun LockUpNextSheet(vm: PlayerVM, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF11131A),
        contentColor = Color(0xFFF5F6FA),
        scrimColor = Color.Black.copy(alpha = 0.58f),
        dragHandle = { BottomSheetDefaults.DragHandle(color = Color.White.copy(alpha = 0.35f)) }
    ) {
        Column(Modifier.fillMaxWidth().heightIn(max = 560.dp).padding(horizontal = 18.dp)) {
            Text("UP NEXT", fontSize = 11.sp, letterSpacing = 1.6.sp, fontWeight = FontWeight.Bold, color = Color.White.copy(alpha = 0.62f))
            Spacer(Modifier.height(10.dp))
            LazyColumn(contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                item {
                    val now = vm.now
                    if (now != null) LockQueueRow("PLAYING NOW", now.title, now.artist, active = true) { }
                }
                itemsIndexed(vm.upNext, key = { _, item -> item.index }) { _, item ->
                    LockQueueRow("${item.index + 1}", item.title, item.artist, active = false) { vm.playQueueIndex(item.index); onDismiss() }
                }
                if (vm.upNext.isEmpty()) item {
                    Text("Nothing else is queued.", fontSize = 13.sp, color = Color.White.copy(alpha = 0.55f), modifier = Modifier.padding(vertical = 18.dp))
                }
            }
        }
    }
}

@Composable private fun LockQueueRow(label: String, title: String, artist: String, active: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp))
            .background(if (active) Color.White.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.035f))
            .clickable(enabled = !active, onClick = onClick).padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 9.sp, letterSpacing = 0.7.sp, fontWeight = FontWeight.Bold,
            color = if (active) Color(0xFFB8C5FF) else Color.White.copy(alpha = 0.43f), modifier = Modifier.width(78.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(artist, fontSize = 11.sp, color = Color.White.copy(alpha = 0.56f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (active) Icon(Icons.Default.Equalizer, null, Modifier.size(17.dp), tint = Color(0xFFB8C5FF))
    }
}

/** Everything that moves on the lock screen is stepped here, once per frame, in one place. */
private const val BANDS = 30

@Stable private class LockMotion {
    val bands = FloatArray(BANDS)
    var level = 0f; var avg = 0f; var kick = 0f; var t = 0f; var spin = 0f
    val frame = mutableLongStateOf(0L)

    fun step(dt: Float, playing: Boolean, spinSpeed: Float) {
        t += dt
        spin = (spin + spinSpeed * dt) % 360f
        var lvl = if (playing) Loudness.read(SystemClock.elapsedRealtime()) else 0f
        val synthetic = playing && lvl <= 0.001f                         // no level data (bit-perfect mode): a calm breathing motion
        if (synthetic) lvl = 0.5f
        level += (lvl - level) * (1f - exp(-dt * 10f))
        avg += (lvl - avg) * (1f - exp(-dt * 1.6f))
        kick = if (synthetic) 0.35f * (0.5f + 0.5f * sin(t * 3.3f))
        else if (lvl - avg > 0.09f && kick < 0.6f) 1f else kick * exp(-dt * 7f)
        val ms = t * 1000f
        for (i in 0 until BANDS) {
            val a = 0.5f + 0.5f * sin(ms / (130f + i * 17f) + i * 1.9f)
            val b = 0.5f + 0.5f * sin(ms / (310f - i * 4f) + i * 0.7f)
            val low = 1f - 0.40f * i / BANDS                             // the low end hits a little harder
            val target = (level * (0.25f + 0.75f * (a * 0.6f + b * 0.4f)) * low * 1.25f).coerceIn(0f, 1f)
            bands[i] = if (target > bands[i]) bands[i] + (target - bands[i]) * 0.55f else max(target, bands[i] - dt * 1.4f)
        }
    }

    fun settled(): Boolean = kick < 0.01f && level < 0.01f && bands.all { it < 0.01f }
}

@Composable private fun rememberLockMotion(enabled: Boolean, vm: PlayerVM, spinSpeed: () -> Float): LockMotion {
    val m = remember { LockMotion() }
    val fg = AppState.foreground
    val playing = vm.playing
    val speed by rememberUpdatedState(spinSpeed)
    LaunchedEffect(enabled, playing, fg) {
        if (!enabled || !fg) return@LaunchedEffect
        var last = 0L
        while (true) {
            var done = false
            withFrameNanos { ns ->
                val dt = if (last == 0L) 0.016f else ((ns - last) / 1e9f).coerceIn(0.001f, 0.05f)
                last = ns
                val sp = speed()
                m.step(dt, playing, sp)
                m.frame.longValue = ns
                done = !playing && sp < 0.4f && m.settled()
            }
            if (done) break
        }
    }
    return m
}

private fun hueShift(c: Color, deg: Float): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(c.toArgb(), hsv)
    hsv[0] = (hsv[0] + deg + 360f) % 360f
    hsv[1] = hsv[1].coerceAtLeast(0.45f); hsv[2] = hsv[2].coerceAtLeast(0.8f)
    return Color(android.graphics.Color.HSVToColor(hsv))
}

/** Three drifting pools of the song's colour (and two hue-shifted cousins). They swell with the bass. BLACK shows nothing. */
@Composable private fun LockBackdrop(mode: String, flow: Boolean, now: Now, accent: Color, ink: Color, m: LockMotion) {
    if (mode == "BLACK") return
    if (mode == "ART") {
        val cachedBlur = now.bg
        val fallbackBlur = remember(now.art) { now.art?.let { Bitmap.createScaledBitmap(it, 64, 64, true) } }
        val bg = cachedBlur ?: fallbackBlur
        if (bg != null) {
            val img = remember(bg) { bg.asImageBitmap() }
            Image(img, null,
                Modifier.fillMaxSize().then(if (cachedBlur == null) Modifier.blur(48.dp) else Modifier)
                    .graphicsLayer { if (flow) { m.frame.longValue; val s = 1.14f + 0.03f * m.kick; scaleX = s; scaleY = s } },
                contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(ink.copy(alpha = 0.55f), ink.copy(alpha = 0.90f)))))
        }
    }
    val a2 = remember(accent) { hueShift(accent, 48f) }
    val a3 = remember(accent) { hueShift(accent, -52f) }
    Canvas(Modifier.fillMaxSize()) {
        m.frame.longValue
        val t = if (flow) m.t else 0f
        val lv = if (flow) m.level else 0f
        val k = if (flow) m.kick else 0f
        val w = size.width; val h = size.height; val big = max(w, h)
        val base = if (mode == "AURA") 0.30f else 0.20f
        fun blob(c: Color, fx: Float, fy: Float, ph: Float, rad: Float, a: Float) {
            val ctr = Offset(w * (0.5f + 0.38f * sin(t * fx + ph)), h * (0.5f + 0.34f * cos(t * fy + ph * 1.3f)))
            val r = big * rad * (1f + 0.18f * k)
            drawCircle(Brush.radialGradient(listOf(c.copy(alpha = a), Color.Transparent), center = ctr, radius = r), radius = r, center = ctr)
        }
        blob(accent, 0.21f, 0.17f, 0f, 0.62f, base + 0.16f * lv)
        blob(a2, 0.15f, 0.23f, 2.1f, 0.50f, base * 0.8f + 0.12f * lv)
        blob(a3, 0.19f, 0.13f, 4.2f, 0.46f, base * 0.7f + 0.10f * lv)
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, ink.copy(alpha = 0.72f)), startY = h * 0.55f, endY = h))   // keeps the controls readable
    }
}

/** Glow under the cover, plus (when enabled) the ring of bars around it. Drawn relative to the cover size [cs]. */
private fun DrawScope.drawHalo(m: LockMotion, cs: Float, square: Boolean, bars: Boolean, orb: Boolean, accent: Color, mode: String, playing: Boolean) {
    val c = Offset(size.width / 2f, size.height / 2f)
    val glowR = cs * 0.95f
    drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = 0.26f + 0.30f * m.kick), Color.Transparent), center = c, radius = glowR), radius = glowR, center = c)
    if (orb) {                                                         // HIDDEN cover: a breathing orb of light instead of a picture
        val r = cs * 0.30f * (1f + 0.14f * m.kick + 0.06f * m.level)
        drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.95f), lerp(accent, Color.White, 0.3f), accent.copy(alpha = 0f)), center = c, radius = r * 1.9f), radius = r * 1.9f, center = c)
        drawCircle(accent.copy(alpha = 0.5f), radius = r * 1.3f, center = c, style = Stroke(1.5f * density))
    }
    if (!bars) return
    val n = 60
    val r0 = cs * (if (square) 0.70f else if (orb) 0.52f else 0.57f)
    val maxLen = cs * (if (square) 0.14f else 0.20f)
    val sw = (2.0 * PI * r0 / n * 0.46).toFloat()
    val base = 3f * density
    drawCircle(accent.copy(alpha = 0.10f + 0.22f * m.kick), radius = r0 - 5f * density, center = c, style = Stroke(1.2f * density))
    for (i in 0 until n) {
        val k = min(i, n - i).coerceIn(0, BANDS - 1)                  // mirrored left / right
        val b = m.bands[k]
        val ang = -PI / 2.0 + 2.0 * PI * i / n
        val dx = cos(ang).toFloat(); val dy = sin(ang).toFloat()
        val len = base + b * maxLen * (1f + 0.25f * m.kick)
        val col = when (mode) {
            "PRISM" -> Color.hsv((i * 360f / n + m.t * 45f) % 360f, 0.62f, 1f, 0.55f + 0.45f * b)
            "WHITE" -> Color.White.copy(alpha = 0.35f + 0.55f * b)
            "LED" -> (if (b < 0.45f) Color(0xFF39D98A) else if (b < 0.75f) Color(0xFFFFC857) else Color(0xFFFF5D5D)).copy(alpha = 0.9f)
            else -> lerp(accent, Color.White, 0.25f + 0.35f * b).copy(alpha = 0.55f + 0.45f * b)
        }
        drawLine(col, Offset(c.x + dx * r0, c.y + dy * r0), Offset(c.x + dx * (r0 + len), c.y + dy * (r0 + len)), strokeWidth = sw, cap = StrokeCap.Round)
    }
}

/** The cover itself. For the vinyl it turns with the shared spin angle and gets grooves, a rim and a centre label. */
@Composable private fun CoverFace(art: Bitmap?, vinyl: Boolean, m: LockMotion, accent: Color, white: Color, muted: Color) {
    val shape = if (vinyl) CircleShape else RoundedCornerShape(30.dp)
    Box(
        Modifier.fillMaxSize()
            .graphicsLayer { if (vinyl) { m.frame.longValue; rotationZ = m.spin } }
            .clip(shape).border(1.dp, white.copy(alpha = 0.16f), shape)
            .then(if (!vinyl) Modifier else Modifier.drawWithContent {
                drawContent()
                val r = size.minDimension / 2f
                var f = 0.34f
                while (f < 0.98f) { drawCircle(Color.Black.copy(alpha = 0.10f), radius = r * f, style = Stroke(1f)); f += 0.055f }
                drawCircle(Color.Black.copy(alpha = 0.55f), radius = r - 1.5f * density, style = Stroke(3f * density))
                drawCircle(Color(0xFF0B0D14), radius = r * 0.19f)
                drawCircle(accent, radius = r * 0.19f, style = Stroke(2f * density))
                drawCircle(Color.Black, radius = r * 0.035f)
            }),
        contentAlignment = Alignment.Center
    ) {
        if (art != null) {
            val image = remember(art) { art.asImageBitmap() }
            Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Box(Modifier.fillMaxSize().background(Color(0xFF171A22)), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.MusicNote, null, Modifier.size(54.dp), tint = muted)
            }
        }
    }
}

/** The time. Each digit rolls up like an odometer when it changes. The colon stays calm. */
@Composable private fun RollingClock(text: String, white: Color, accent: Color) {
    val style = TextStyle(
        fontSize = 62.sp, lineHeight = 66.sp, fontWeight = FontWeight.ExtraLight, letterSpacing = (-3).sp,
        brush = Brush.verticalGradient(listOf(white, lerp(white, accent, 0.55f)))
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        text.forEachIndexed { i, ch ->
            key(i) {
                if (ch == ':') Text(":", style = style, modifier = Modifier.graphicsLayer { alpha = 0.55f })
                else AnimatedContent(
                    targetState = ch,
                    transitionSpec = {
                        (slideInVertically(tween(480, easing = FastOutSlowInEasing)) { it } + fadeIn(tween(320))) togetherWith
                            (slideOutVertically(tween(480, easing = FastOutSlowInEasing)) { -it } + fadeOut(tween(220)))
                    },
                    label = "digit$i"
                ) { c -> Text(c.toString(), style = style) }
            }
        }
    }
}

/** Three tiny equalizer bars next to NOW PLAYING; they dance with the music, or sit still when motion is off or paused. */
@Composable private fun PlayingGlyph(m: LockMotion, playing: Boolean, motionOn: Boolean, accent: Color, muted: Color) {
    Canvas(Modifier.size(width = 14.dp, height = 12.dp)) {
        if (motionOn) m.frame.longValue
        val bw = 3f * density; val gap = (size.width - bw * 3f) / 2f
        val idx = intArrayOf(1, 8, 17)
        for (j in 0 until 3) {
            val hh = if (playing && motionOn) (0.25f + 0.75f * m.bands[idx[j]]) else if (playing) 0.7f else 0.28f
            val bh = size.height * hh
            drawRoundRect(if (playing) accent else muted, Offset(j * (bw + gap), size.height - bh), androidx.compose.ui.geometry.Size(bw, bh),
                androidx.compose.ui.geometry.CornerRadius(bw / 2f))
        }
    }
}

/** A press shrinks the button a little and springs it back. */
@Composable private fun Modifier.bounceClick(onClick: () -> Unit): Modifier {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) 0.84f else 1f, spring(dampingRatio = 0.5f, stiffness = 650f), label = "press")
    return this.graphicsLayer { scaleX = s; scaleY = s }.clickable(interactionSource = src, indication = null, onClick = onClick)
}

@Composable private fun FavHeart(isFav: Boolean, accent: Color, muted: Color, onClick: () -> Unit) {
    val pop = remember { Animatable(1f) }
    LaunchedEffect(isFav) { if (isFav) { pop.snapTo(0.55f); pop.animateTo(1f, spring(dampingRatio = 0.3f, stiffness = 380f)) } }
    Box(Modifier.size(46.dp).bounceClick(onClick), contentAlignment = Alignment.Center) {
        Icon(if (isFav) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
            if (isFav) "Remove from favourites" else "Add to favourites",
            Modifier.size(25.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value }, tint = if (isFav) accent else muted)
    }
}

/** Shuffle, previous, play, next, repeat. The play button is a circle when paused and relaxes into a squircle while playing. */
@Composable private fun LockControls(vm: PlayerVM, accent: Color, ink: Color, white: Color) {
    val pill = RoundedCornerShape(50)
    val off = white.copy(alpha = 0.5f)
    val shuf by animateColorAsState(if (vm.shuffle) accent else off, tween(220), label = "shuf")
    val rep by animateColorAsState(if (vm.repeat == androidx.media3.common.Player.REPEAT_MODE_OFF) off else accent, tween(220), label = "rep")
    val corner by animateFloatAsState(if (vm.playing) 32f else 50f, spring(dampingRatio = 0.62f, stiffness = 260f), label = "playCorner")
    val glow by animateFloatAsState(if (vm.playing) 0.55f else 0.18f, tween(500), label = "playGlow")
    Row(
        Modifier.fillMaxWidth().clip(pill).background(white.copy(alpha = 0.08f)).border(0.8.dp, white.copy(alpha = 0.13f), pill)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Box(Modifier.size(40.dp).bounceClick { vm.toggleShuffle() }, contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Shuffle, "Shuffle", Modifier.size(19.dp), tint = shuf)
        }
        Box(Modifier.size(50.dp).bounceClick { vm.prev() }, contentAlignment = Alignment.Center) {
            Icon(Icons.Default.SkipPrevious, "Previous", Modifier.size(32.dp), tint = white)
        }
        Box(
            Modifier.size(68.dp)
                .drawBehind { drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = glow), Color.Transparent), radius = size.minDimension * 0.9f), radius = size.minDimension * 0.9f) }
                .bounceClick { vm.toggle() }
                .clip(RoundedCornerShape(percent = corner.toInt().coerceIn(0, 50))).background(accent),
            contentAlignment = Alignment.Center
        ) {
            AnimatedContent(vm.playing, transitionSpec = { (scaleIn(tween(220), 0.5f) + fadeIn(tween(200))) togetherWith (scaleOut(tween(160), 0.5f) + fadeOut(tween(120))) }, label = "playIcon") { p ->
                Icon(if (p) Icons.Default.Pause else Icons.Default.PlayArrow, if (p) "Pause" else "Play", Modifier.size(34.dp),
                    tint = if (accent.luminance() > 0.55f) ink else Color.White)
            }
        }
        Box(Modifier.size(50.dp).bounceClick { vm.next() }, contentAlignment = Alignment.Center) {
            Icon(Icons.Default.SkipNext, "Next", Modifier.size(32.dp), tint = white)
        }
        Box(Modifier.size(40.dp).bounceClick { vm.cycleRepeat() }, contentAlignment = Alignment.Center) {
            Icon(if (vm.repeat == androidx.media3.common.Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat, "Repeat", Modifier.size(19.dp), tint = rep)
        }
    }
}

/** The line being sung (synced lyrics only), sliding up into place, with the next line faintly below it. Only this reads the position. */
@Composable private fun LockLyrics(vm: PlayerVM, now: Now, accent: Color, white: Color, muted: Color) {
    val ready = now.lyrics as? LyricsUi.Ready ?: return
    val ly = ready.lyrics
    val idx by remember(ly, ly.synced) { derivedStateOf { if (ly.synced) currentIndex(ly.lines, vm.posMs) else 0 } }
    AnimatedContent(
        targetState = idx,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        transitionSpec = {
            (slideInVertically(tween(320, easing = FastOutSlowInEasing)) { it / 2 } + fadeIn(tween(300))) togetherWith
                (slideOutVertically(tween(220)) { -it / 2 } + fadeOut(tween(160)))
        },
        label = "lockLyric"
    ) { i ->
        val cur = ly.lines.getOrNull(i)?.text?.trim().orEmpty()
        val next = ly.lines.getOrNull(i + 1)?.text?.trim().orEmpty()
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(cur.ifBlank { "♪" }, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = lerp(accent, white, 0.25f), maxLines = 1,
                overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            Text(next.ifBlank { " " }, fontSize = 12.sp, color = muted.copy(alpha = 0.55f), maxLines = 1,
                overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

/** Battery level as a tiny text, updated by the sticky battery broadcast. */
@Composable private fun LockBattery(color: Color) {
    val ctx = LocalContext.current
    var pct by remember { mutableIntStateOf(-1) }
    DisposableEffect(ctx) {
        val rx = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val l = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1); val sc = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                if (l >= 0 && sc > 0) pct = l * 100 / sc
            }
        }
        val sticky = ctx.registerReceiver(rx, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (sticky != null) rx.onReceive(ctx, sticky)
        onDispose { runCatching { ctx.unregisterReceiver(rx) } }
    }
    if (pct >= 0) Text("$pct%", fontSize = 10.sp, letterSpacing = 1.sp, fontWeight = FontWeight.SemiBold, color = color)
}

/** Lock-screen transport: shuffle, previous, a big play / pause, next and a favourite heart that fills pink. */
@Composable private fun LockTransport(vm: PlayerVM, now: Now, accent: Color, white: Color, muted: Color) {
    val favs by vm.favIds.collectAsState()
    val fav = now.mediaId in favs
    val pink = Color(0xFFFF4FB8)
    val heart by animateFloatAsState(if (fav) 1.12f else 1f, spring(dampingRatio = 0.35f, stiffness = 500f), label = "lockHeart")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).bounceClick { vm.toggleFavNow() }, contentAlignment = Alignment.Center) {
            Icon(if (fav) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Favourite",
                Modifier.size(26.dp).graphicsLayer { scaleX = heart; scaleY = heart }, tint = if (fav) pink else muted)
        }
        Box(Modifier.size(52.dp).bounceClick { vm.prev() }, contentAlignment = Alignment.Center) {
            Icon(Icons.Default.SkipPrevious, "Previous", Modifier.size(36.dp), tint = white)
        }
        Box(Modifier.size(72.dp).clip(CircleShape)
            .background(Brush.linearGradient(listOf(lerp(accent, Color.White, 0.35f), accent)))
            .bounceClick { vm.toggle() }, contentAlignment = Alignment.Center) {
            AnimatedContent(vm.playing, transitionSpec = { (scaleIn(tween(200)) + fadeIn(tween(160))) togetherWith (scaleOut(tween(140)) + fadeOut(tween(120))) }, label = "lockPlay") { p ->
                Icon(if (p) Icons.Default.Pause else Icons.Default.PlayArrow, if (p) "Pause" else "Play", Modifier.size(40.dp), tint = Color(0xFF080A10))
            }
        }
        Box(Modifier.size(52.dp).bounceClick { vm.next() }, contentAlignment = Alignment.Center) {
            Icon(Icons.Default.SkipNext, "Next", Modifier.size(36.dp), tint = white)
        }
        Box(Modifier.size(44.dp).bounceClick { vm.toggleShuffle() }, contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Shuffle, "Shuffle", Modifier.size(22.dp), tint = muted)
        }
    }
}
