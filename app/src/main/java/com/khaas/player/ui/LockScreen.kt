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
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.khaas.player.playback.Loudness
import com.khaas.player.settings.ExtraPrefs
import kotlinx.coroutines.Job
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

// Khaas colours: the cream of the stickman K on the deep navy of the app window (see branding/khaas-mark.svg).
private val LkCream = Color(0xFFFFF4DF)
private val LkInk = Color(0xFF080B13)
private val LkSheet = Color(0xFF11151F)

/**
 * Lock-screen player, "poster" layout.
 *  - the cover is the hero: as wide as the screen allows, with a still glow of the song's colour behind it
 *  - one quiet column of text: the Khaas stickman K and the date on top, the time, the cover, title + artist + heart, a thin seek line,
 *    the lyric line, previous / play / next, and a bottom row with the queue, the unlock hint and the torch
 *  - NOTHING moves by default: no endless hint animation, no beat bars, no drifting glow. A cover that dips a little when paused and a
 *    fade between songs are the only animations, and each one ends by itself
 *  - the optional motion (Settings > Lock screen: Beat halo, Moving glow, Vinyl) still exists, but runs at about 30 frames a second and
 *    stops by itself when the music is paused and everything has settled
 *  - pull up and the whole screen follows your finger, lifts away and unlocks (or springs back if you let go early): unchanged
 */
@Composable fun LockScreenPlayer(vm: PlayerVM, now: Now, extra: ExtraPrefs, onUnlock: () -> Unit) {
    val ctx = LocalContext.current
    val density = LocalDensity.current.density
    val outerTypography = MaterialTheme.typography             // keeps the app font (Settings > Fonts) on the lock screen too
    val is24 = remember { DateFormat.is24HourFormat(ctx) }
    val clockFmt = remember(is24) { DateTimeFormatter.ofPattern(if (is24) "HH:mm" else "h:mm", Locale.getDefault()) }
    val dateFmt = remember { DateTimeFormatter.ofPattern("d MMMM", Locale.getDefault()) }
    val dayFmt = remember { DateTimeFormatter.ofPattern("EEEE", Locale.getDefault()) }
    val shortFmt = remember { DateTimeFormatter.ofPattern("EEE, d MMM", Locale.getDefault()) }
    var minute by remember { mutableStateOf(LocalDateTime.now()) }
    var queueOpen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(AppState.foreground) {
        while (AppState.foreground) {
            minute = LocalDateTime.now()
            delay(60_000L - (System.currentTimeMillis() % 60_000L) + 50L)
        }
    }
    val accent = now.accent
    val cream = LkCream
    val muted = cream.copy(alpha = 0.62f)
    val ink = LkInk

    val vinyl = extra.lockCover == "ROUND"
    val hidden = extra.lockCover == "HIDDEN"
    val wide = extra.lockCover == "WIDE"                       // full-width cover that runs up behind the clock (portrait only)
    val halo = (extra.lockEq && !wide) || hidden
    var infoTopPx by remember { mutableIntStateOf(0) }         // where the title block starts: the wide cover ends just there
    val barTop = with(LocalDensity.current) { maxOf(WindowInsets.statusBars.getTop(this), WindowInsets.displayCutout.getTop(this)) }
    val spinSpeed by animateFloatAsState(if (vm.playing && vinyl) 36f else 0f, tween(1700, easing = FastOutSlowInEasing), label = "vinylSpeed")
    val motionOn = extra.lockEq || extra.lockFlow || vinyl
    val m = rememberLockMotion(motionOn, vm) { spinSpeed }

    // Pull-up-to-unlock: same threshold and feel as before. The finger writes a plain float (no coroutine per touch event);
    // letting go animates that float with animate().
    val scope = rememberCoroutineScope()
    var pullPx by remember { mutableFloatStateOf(0f) }
    var settling by remember { mutableStateOf<Job?>(null) }
    val unlockPx = 105f * density
    val unlock by rememberUpdatedState(onUnlock)
    val progress: () -> Float = { (pullPx / unlockPx).coerceIn(0f, 1f) }

    MaterialTheme(
        colorScheme = darkColorScheme(primary = accent, onSurface = cream, onBackground = cream, background = ink, surface = LkSheet),
        typography = outerTypography
    ) {
        CompositionLocalProvider(LocalDark provides true, LocalContentColor provides cream, LocalGlassHaptics provides false) {
            Box(
                Modifier.fillMaxSize().background(ink)
                    .pointerInput(queueOpen) {
                        // Let the Up Next sheet own vertical drags while it is open; otherwise keep the exact unlock gesture.
                        if (!queueOpen) {
                            var total = 0f
                            detectVerticalDragGestures(
                                onDragStart = { total = 0f; settling?.cancel() },
                                onDragEnd = {
                                    settling = scope.launch {
                                        if (total < -105f * density) {
                                            animate(pullPx, unlockPx * 2.2f, animationSpec = tween(170, easing = FastOutSlowInEasing)) { v, _ -> pullPx = v }
                                            unlock()
                                            delay(500)
                                            animate(pullPx, 0f, animationSpec = spring(dampingRatio = 0.8f, stiffness = 300f)) { v, _ -> pullPx = v }
                                        } else animate(pullPx, 0f, animationSpec = spring(dampingRatio = 0.6f, stiffness = 380f)) { v, _ -> pullPx = v }
                                    }
                                },
                                onDragCancel = {
                                    total = 0f
                                    settling = scope.launch { animate(pullPx, 0f, animationSpec = spring(dampingRatio = 0.6f, stiffness = 380f)) { v, _ -> pullPx = v } }
                                }
                            ) { change, dy ->
                                change.consume()
                                total += dy
                                pullPx = (-total * 0.9f).coerceIn(0f, unlockPx * 2.4f)
                            }
                        }
                    }
            ) {
                Box(Modifier.fillMaxSize().graphicsLayer { val p = progress(); scaleX = 1f + 0.04f * p; scaleY = 1f + 0.04f * p }) {
                    LockBackdrop(extra.lockBg, extra.lockFlow, now, accent, ink, m)
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.22f), Color.Transparent, ink.copy(alpha = 0.62f)))))
                }
                BoxWithConstraints(Modifier.fillMaxSize().graphicsLayer { val p = progress(); translationY = -pullPx * 0.6f; alpha = 1f - 0.8f * p }) {
                    if (wide && maxWidth <= maxHeight * 1.1f) {
                        val coverW = minOf(maxWidth, 560.dp)
                        val want = with(LocalDensity.current) { (infoTopPx + barTop + 24.dp.toPx()).toDp() }
                        val coverH = (if (infoTopPx > 0) want else maxHeight * 0.55f).coerceIn(180.dp, minOf(maxHeight * 0.62f, coverW * 1.12f + with(LocalDensity.current) { barTop.toDp() }))
                        LkWideCover(now, accent, ink, cream, Modifier.width(coverW).height(coverH).align(Alignment.TopCenter))
                    }
                }
                BoxWithConstraints(
                    Modifier.fillMaxSize()
                        .graphicsLayer { val p = progress(); translationY = -pullPx * 0.6f; alpha = 1f - 0.8f * p; scaleX = 1f - 0.035f * p; scaleY = 1f - 0.035f * p }
                        .statusBarsPadding().navigationBarsPadding().displayCutoutPadding()
                ) {
                    // One layout that fits any phone: sizes scale with the usable height, a small phone drops the clock / lyric line to keep the
                    // cover big, a tablet or foldable keeps the column at a phone width, and landscape puts the cover beside the controls.
                    val landscape = maxWidth > maxHeight * 1.1f
                    val s = if (landscape) (maxHeight / 400.dp).coerceIn(0.72f, 1f) else (maxHeight / 740.dp).coerceIn(0.80f, 1.12f)
                    // with the big cover the clock and date move up and become smaller, so the picture gets the space
                    val cs0 = if (wide && !landscape) 0.70f else 1f
                    val showClock = extra.lockClock && (landscape || maxHeight >= 560.dp)
                    val showLyrics = extra.lockLyrics && (landscape || maxHeight >= 620.dp)
                    val favs by vm.favIds.collectAsState()

                    // signature row: the Khaas stickman K and the name (the date takes the name's place when the clock is hidden), battery if asked for
                    val topRow: @Composable () -> Unit = {
                        Row(Modifier.fillMaxWidth().height(28.dp), verticalAlignment = Alignment.CenterVertically) {
                            LkMark(20.dp, cream, accent)
                            Spacer(Modifier.width(9.dp))
                            Text(if (showClock) "KHAAS" else minute.format(shortFmt).uppercase(Locale.getDefault()),
                                fontSize = 11.sp, letterSpacing = 2.sp, fontWeight = FontWeight.SemiBold, color = muted, maxLines = 1)
                            Spacer(Modifier.weight(1f))
                            LockBattery(muted, accent, extra.lockBattery)   // shows whenever the phone is charging, even if the battery option is off
                        }
                    }

                    // the big time on the left, the weekday and date on the right behind a thin bar of the song colour
                    val clockRow: @Composable () -> Unit = {
                        Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                minute.format(clockFmt), maxLines = 1, softWrap = false,
                                style = TextStyle(
                                    fontSize = (58f * s * cs0).sp, lineHeight = (62f * s * cs0).sp, fontWeight = FontWeight.ExtraLight, letterSpacing = (-2).sp,
                                    brush = Brush.verticalGradient(listOf(cream, lerp(cream, accent, 0.45f)))
                                )
                            )
                            Spacer(Modifier.weight(1f))
                            Box(Modifier.width(2.dp).height((34f * s * cs0).dp).clip(RoundedCornerShape(1.dp)).background(accent.copy(alpha = 0.9f)))
                            Spacer(Modifier.width(10.dp))
                            Column(horizontalAlignment = Alignment.End) {
                                Text(minute.format(dayFmt).uppercase(Locale.getDefault()), fontSize = (13f * s * cs0).sp, letterSpacing = 3.sp,
                                    fontWeight = FontWeight.Bold, color = cream, maxLines = 1)
                                Text(minute.format(dateFmt).uppercase(Locale.getDefault()), fontSize = (11f * s * cs0).sp, letterSpacing = 2.sp,
                                    color = muted, maxLines = 1, modifier = Modifier.padding(top = 3.dp))
                            }
                        }
                    }

                    // The cover is the hero. With the optional halo / vinyl it steps back a little to leave room for the bars.
                    val coverBlock: @Composable (Modifier) -> Unit = { mod ->
                        BoxWithConstraints(mod.fillMaxWidth().padding(vertical = (14f * s).dp), contentAlignment = Alignment.Center) {
                            val room = if (halo || vinyl) 0.82f else 1f
                            val cs = minOf(maxWidth, maxHeight) * room
                            if (halo) {
                                Canvas(Modifier.fillMaxSize()) {
                                    m.frame.longValue
                                    val csPx = min(size.width, size.height) * room
                                    drawHalo(m, csPx, extra.lockCover == "SQUARE" || wide, extra.lockEq, hidden, accent, extra.lockEqColor, vm.playing)
                                }
                            } else if (!hidden) {
                                // a still glow of the song colour behind the cover: drawn once, never redrawn
                                Canvas(Modifier.fillMaxSize()) {
                                    val c = Offset(size.width / 2f, size.height / 2f + 10.dp.toPx())
                                    val r = min(size.width, size.height) * 0.64f
                                    drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = 0.36f), Color.Transparent), center = c, radius = r), radius = r, center = c)
                                }
                            }
                            if (!hidden) {
                                val coverScale by animateFloatAsState(if (vm.playing) 1f else 0.95f, spring(dampingRatio = 0.72f, stiffness = 320f), label = "lockCoverScale")
                                Box(Modifier.size(cs).graphicsLayer {
                                    m.frame.longValue
                                    val k = coverScale * (1f + 0.012f * m.kick)
                                    scaleX = k; scaleY = k
                                }) {
                                    // keyed by the song only; the picture is read live, so it shows the moment it finishes loading
                                    AnimatedContent(
                                        targetState = now.mediaId,
                                        transitionSpec = { fadeIn(tween(320)) togetherWith fadeOut(tween(220)) },
                                        label = "lockCover"
                                    ) { _ -> CoverFace(now.art, vinyl, m, accent, cream, muted) }
                                    if (vinyl) Canvas(Modifier.fillMaxSize().clip(CircleShape)) {
                                        drawCircle(Brush.sweepGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.14f), Color.Transparent, Color.Transparent, Color.White.copy(alpha = 0.08f), Color.Transparent)))
                                    } else Box(Modifier.fillMaxSize().clip(RoundedCornerShape(28.dp))
                                        .background(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.10f), Color.Transparent, Color.Transparent))))
                                }
                            }
                        }
                    }

                    // title + artist + heart, seek line, lyric line, previous / play / next, and the bottom row
                    val infoBlock: @Composable ColumnScope.() -> Unit = {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            AnimatedContent(
                                targetState = now.title to now.artist,
                                modifier = Modifier.weight(1f),
                                transitionSpec = { fadeIn(tween(240)) togetherWith fadeOut(tween(140)) },
                                label = "lockTitle"
                            ) { (title, artist) ->
                                Column(Modifier.fillMaxWidth()) {
                                    Text(title, fontSize = (26f * s).sp, lineHeight = (30f * s).sp, fontWeight = FontWeight.Bold, maxLines = 1,
                                        overflow = TextOverflow.Ellipsis, color = cream)
                                    Text(artist, fontSize = (15f * s).sp, color = lerp(cream, accent, 0.35f).copy(alpha = 0.88f), maxLines = 1,
                                        overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                                }
                            }
                            LkHeart(now.mediaId in favs, muted, (46f * s).dp) { vm.toggleFavNow() }
                        }

                        if (extra.lockSeek) {
                            Spacer(Modifier.height(8.dp))
                            MinimalSeek(vm)
                        } else Spacer(Modifier.height(12.dp))
                        if (showLyrics) LockLyrics(vm, now, accent, cream, muted)
                        Spacer(Modifier.height(6.dp))

                        // previous / play / next: nothing else competes with them
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size((56f * s).dp).bounceClick { vm.prev() }, contentAlignment = Alignment.Center) {
                                LkSkip(false, (34f * s).dp, cream)
                            }
                            Spacer(Modifier.width((26f * s).dp))
                            val playCorner by animateFloatAsState(if (vm.playing) 30f else 50f, spring(dampingRatio = 0.7f, stiffness = 380f), label = "lockPlayShape")
                            Box(
                                Modifier.size((76f * s).dp).clip(RoundedCornerShape(playCorner.toInt().coerceIn(0, 50)))
                                    .background(Brush.linearGradient(listOf(lerp(accent, Color.White, 0.30f), accent)))
                                    .bounceClick { vm.toggle() },
                                contentAlignment = Alignment.Center
                            ) {
                                AnimatedContent(vm.playing, transitionSpec = { (scaleIn(tween(200)) + fadeIn(tween(160))) togetherWith (scaleOut(tween(140)) + fadeOut(tween(120))) }, label = "lockPlay") { p ->
                                    LkPlayGlyph(p, (40f * s).dp, ink)
                                }
                            }
                            Spacer(Modifier.width((26f * s).dp))
                            Box(Modifier.size((56f * s).dp).bounceClick { vm.next() }, contentAlignment = Alignment.Center) {
                                LkSkip(true, (34f * s).dp, cream)
                            }
                        }
                        Spacer(Modifier.height(8.dp))

                        // bottom row: queue on the left, a still unlock hint in the middle, torch on the right
                        val round = (46f * s).dp
                        Row(Modifier.fillMaxWidth().height((56f * s).dp).padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            LkRound(Icons.Default.QueueMusic, "Up next", cream, cream.copy(alpha = 0.10f), cream.copy(alpha = 0.14f), round) { queueOpen = true }
                            Column(Modifier.weight(1f).graphicsLayer { alpha = 1f - progress() }, horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(Modifier.width(38.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(cream.copy(alpha = 0.40f)))
                                Spacer(Modifier.height(6.dp))
                                Text("Swipe up to unlock", fontSize = 10.sp, letterSpacing = 0.6.sp, color = cream.copy(alpha = 0.40f), maxLines = 1)
                            }
                            LockTorchButton(accent = accent, cream = cream, size = round)
                        }
                    }

                    if (landscape) {
                        Row(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 6.dp)) {
                            coverBlock(Modifier.weight(1f).fillMaxHeight())
                            Spacer(Modifier.width(24.dp))
                            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
                                topRow()
                                if (showClock) clockRow()
                                Spacer(Modifier.weight(1f))
                                infoBlock()
                            }
                        }
                    } else {
                        Column(Modifier.widthIn(max = 480.dp).fillMaxHeight().align(Alignment.TopCenter).padding(horizontal = 22.dp)) {
                            Spacer(Modifier.height(8.dp))
                            topRow()
                            if (showClock) clockRow()
                            if (wide) Spacer(Modifier.weight(1f)) else coverBlock(Modifier.weight(1f))
                            Column(Modifier.onGloballyPositioned { infoTopPx = it.positionInParent().y.toInt() }) { infoBlock() }
                        }
                    }
                }

                if (queueOpen) LockUpNextSheet(vm, onDismiss = { queueOpen = false })
            }
        }
    }
}

/** The Khaas stickman K (same shape as branding/khaas-mark.svg): the stick figure's head takes the song colour. */
@Composable private fun LkMark(size: Dp, ink: Color, head: Color) {
    Canvas(Modifier.size(size)) {
        val k = this.size.minDimension / 108f
        val body = Path().apply {
            moveTo(34f * k, 34f * k); lineTo(34f * k, 83f * k)
            moveTo(34f * k, 57f * k); lineTo(79f * k, 29f * k)
            moveTo(34f * k, 57f * k); lineTo(79f * k, 86f * k)
        }
        drawPath(body, ink, style = Stroke(width = 8f * k, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(head, radius = 8f * k, center = Offset(34f * k, 23f * k))
    }
}

/** Previous / next in the Khaas line style (round strokes like the stickman K), not the stock Material arrows. */
@Composable private fun LkSkip(forward: Boolean, size: Dp, tint: Color) {
    Canvas(Modifier.size(size)) {
        val k = this.size.minDimension / 108f
        fun x(v: Float) = (if (forward) v else 108f - v) * k
        val chevron = Path().apply { moveTo(x(32f), 30f * k); lineTo(x(62f), 54f * k); lineTo(x(32f), 78f * k) }
        val st = Stroke(width = 9f * k, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawPath(chevron, tint, style = st)
        drawLine(tint, Offset(x(78f), 30f * k), Offset(x(78f), 78f * k), strokeWidth = 9f * k, cap = StrokeCap.Round)
    }
}

/** Play triangle with softly rounded corners, or two rounded pause bars: drawn, so it matches the Khaas look. */
@Composable private fun LkPlayGlyph(playing: Boolean, size: Dp, tint: Color) {
    Canvas(Modifier.size(size)) {
        val s = this.size.minDimension
        if (playing) {
            val bw = s * 0.14f; val r = CornerRadius(bw / 3f)
            drawRoundRect(tint, Offset(s * 0.30f, s * 0.24f), Size(bw, s * 0.52f), r)
            drawRoundRect(tint, Offset(s * 0.56f, s * 0.24f), Size(bw, s * 0.52f), r)
        } else {
            val tri = Path().apply { moveTo(s * 0.36f, s * 0.24f); lineTo(s * 0.36f, s * 0.76f); lineTo(s * 0.78f, s * 0.50f); close() }
            drawPath(tri, tint)
            drawPath(tri, tint, style = Stroke(width = s * 0.07f, join = StrokeJoin.Round))
        }
    }
}

/**
 * The wide cover: the picture runs edge to edge, from the very top of the screen (behind the status bar and the clock) down to the title,
 * and fades into the dark page at the bottom. Its height follows where the title block starts, so it adapts to any screen.
 */
@Composable private fun LkWideCover(now: Now, accent: Color, ink: Color, cream: Color, modifier: Modifier) {
    Box(modifier) {
        AnimatedContent(
            targetState = now.mediaId,
            transitionSpec = { fadeIn(tween(320)) togetherWith fadeOut(tween(220)) },
            label = "lockWideCover"
        ) { _ ->
            val art = now.art
            if (art != null) {
                val image = remember(art) { art.asImageBitmap() }
                Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(lerp(accent, ink, 0.55f), lerp(accent, ink, 0.85f)))), contentAlignment = Alignment.Center) {
                    LkMark(96.dp, cream.copy(alpha = 0.35f), accent)
                }
            }
        }
        // darker at the top so the clock stays readable on any picture, and a long fade into the page at the bottom
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to Color.Black.copy(alpha = 0.50f), 0.26f to Color.Transparent, 0.58f to Color.Transparent,
            0.84f to ink.copy(alpha = 0.72f), 1f to ink)))
    }
}

/** The favourite heart: fills pink with a little pop. */
@Composable private fun LkHeart(fav: Boolean, muted: Color, size: Dp, onClick: () -> Unit) {
    val pink = Color(0xFFFF4FB8)
    val s by animateFloatAsState(if (fav) 1.12f else 1f, spring(dampingRatio = 0.35f, stiffness = 500f), label = "lockHeart")
    Box(Modifier.size(size).bounceClick(onClick), contentAlignment = Alignment.Center) {
        Icon(if (fav) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
            if (fav) "Remove from favourites" else "Add to favourites",
            Modifier.size(size * 0.58f).graphicsLayer { scaleX = s; scaleY = s }, tint = if (fav) pink else muted)
    }
}

/** A round 46 dp icon button with a faint fill and rim. */
@Composable private fun LkRound(icon: ImageVector, description: String, tint: Color, fill: Color, rim: Color, size: Dp, onClick: () -> Unit) {
    Box(
        Modifier.size(size).clip(CircleShape).background(fill).border(1.dp, rim, CircleShape).bounceClick(onClick),
        contentAlignment = Alignment.Center
    ) { Icon(icon, description, Modifier.size(size * 0.46f), tint = tint) }
}

@Composable private fun LockTorchButton(accent: Color, cream: Color, size: Dp) {
    val ctx = LocalContext.current
    val cameraManager = remember(ctx) { ctx.getSystemService(Context.CAMERA_SERVICE) as android.hardware.camera2.CameraManager }
    fun findFlashCamera(): String? = runCatching {
        cameraManager.cameraIdList.firstOrNull { id ->
            cameraManager.getCameraCharacteristics(id).get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
    }.getOrNull()
    var cameraId by remember(cameraManager) { mutableStateOf(findFlashCamera()) }
    var torchOn by remember { mutableStateOf(false) }
    // The torch needs no camera permission (Android lets any app switch the flash on), so Khaas does not ask for one.
    DisposableEffect(cameraManager, cameraId) {
        if (cameraId == null) return@DisposableEffect onDispose { }
        val callback = object : android.hardware.camera2.CameraManager.TorchCallback() {
            override fun onTorchModeChanged(id: String, enabled: Boolean) {
                if (id == cameraId) torchOn = enabled
            }
        }
        runCatching { cameraManager.registerTorchCallback(callback, android.os.Handler(android.os.Looper.getMainLooper())) }
        onDispose { runCatching { cameraManager.unregisterTorchCallback(callback) } }
    }
    Box(
        Modifier.size(size).clip(CircleShape)
            .background(if (torchOn) accent.copy(alpha = 0.30f) else cream.copy(alpha = 0.10f))
            .border(1.dp, if (torchOn) accent.copy(alpha = 0.60f) else cream.copy(alpha = 0.14f), CircleShape)
            .bounceClick {
                if (cameraId == null) cameraId = findFlashCamera()
                val id = cameraId
                if (id == null) android.widget.Toast.makeText(ctx, "This device has no camera flash", android.widget.Toast.LENGTH_SHORT).show()
                else runCatching { cameraManager.setTorchMode(id, !torchOn); torchOn = !torchOn }
                    .onFailure { android.widget.Toast.makeText(ctx, "Couldn't toggle the flashlight", android.widget.Toast.LENGTH_SHORT).show() }
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(if (torchOn) Icons.Default.FlashOn else Icons.Default.FlashOff, if (torchOn) "Torch off" else "Torch on",
            Modifier.size(size * 0.46f), tint = if (torchOn) accent else cream)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun LockUpNextSheet(vm: PlayerVM, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = LkSheet,
        contentColor = LkCream,
        scrimColor = Color.Black.copy(alpha = 0.58f),
        dragHandle = { BottomSheetDefaults.DragHandle(color = LkCream.copy(alpha = 0.35f)) }
    ) {
        Column(Modifier.fillMaxWidth().heightIn(max = 560.dp).padding(horizontal = 18.dp)) {
            Text("UP NEXT", fontSize = 11.sp, letterSpacing = 1.6.sp, fontWeight = FontWeight.Bold, color = LkCream.copy(alpha = 0.62f))
            Spacer(Modifier.height(10.dp))
            LazyColumn(contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                item {
                    val now = vm.now
                    if (now != null) LockQueueRow(vm, now.mediaId, now.album, "PLAYING NOW", now.title, now.artist, active = true) { }
                }
                itemsIndexed(vm.upNext, key = { _, item -> item.index }) { _, item ->
                    LockQueueRow(vm, item.mediaId, item.album, "${item.index + 1}", item.title, item.artist, active = false) { vm.playQueueIndex(item.index); onDismiss() }
                }
                if (vm.upNext.isEmpty()) item {
                    Text("Nothing else is queued.", fontSize = 13.sp, color = LkCream.copy(alpha = 0.55f), modifier = Modifier.padding(vertical = 18.dp))
                }
            }
        }
    }
}

@Composable private fun LockQueueRow(vm: PlayerVM, mediaId: Long, album: String, label: String, title: String, artist: String, active: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp))
            .background(if (active) LkCream.copy(alpha = 0.10f) else LkCream.copy(alpha = 0.035f))
            .clickable(enabled = !active, onClick = onClick).padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Thumb(vm, mediaId, Modifier.size(44.dp), radius = 10.dp, artist = artist, album = album, label = album.ifBlank { title }, small = true)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 9.sp, letterSpacing = 0.7.sp, fontWeight = FontWeight.Bold,
                color = if (active) Color(0xFFFFD9A0) else LkCream.copy(alpha = 0.43f))
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = LkCream, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(artist, fontSize = 11.sp, color = LkCream.copy(alpha = 0.56f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (active) Icon(Icons.Default.Equalizer, null, Modifier.size(17.dp), tint = Color(0xFFFFD9A0))
    }
}

/** Everything that moves on the lock screen (only when a motion option is on) is stepped here, in one place. */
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

/**
 * The motion loop. It runs only while a motion option is on and Khaas is in front, ticks about 30 times a second
 * (one frame, then a short sleep) instead of on every screen refresh, and ends by itself once the music is paused and all has settled.
 */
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
                val dt = if (last == 0L) 0.033f else ((ns - last) / 1e9f).coerceIn(0.001f, 0.08f)
                last = ns
                val sp = speed()
                m.step(dt, playing, sp)
                m.frame.longValue = ns
                done = !playing && sp < 0.4f && m.settled()
            }
            if (done) break
            delay(24L)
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

/** The screen behind everything: the blurred cover (already prepared by the app: no live blur), or three pools of the song's colour. BLACK shows nothing. */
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

/** Glow under the cover, plus (when enabled) the ring of bars around it. Drawn relative to the cover size [cs]. Only used when Beat halo / Glow orb is on. */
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
@Composable private fun CoverFace(art: Bitmap?, vinyl: Boolean, m: LockMotion, accent: Color, cream: Color, muted: Color) {
    val shape = if (vinyl) CircleShape else RoundedCornerShape(28.dp)
    Box(
        Modifier.fillMaxSize()
            .graphicsLayer { if (vinyl) { m.frame.longValue; rotationZ = m.spin } }
            .clip(shape).border(1.dp, cream.copy(alpha = 0.14f), shape)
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

/** A press shrinks the button a little and springs it back. */
@Composable private fun Modifier.bounceClick(onClick: () -> Unit): Modifier {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) 0.88f else 1f, spring(dampingRatio = 0.5f, stiffness = 650f), label = "press")
    return this.graphicsLayer { scaleX = s; scaleY = s }.clickable(interactionSource = src, indication = null, onClick = onClick)
}

/** The line being sung (synced lyrics only), fading into place, with the next line faintly below it. Only this reads the position. */
@Composable private fun LockLyrics(vm: PlayerVM, now: Now, accent: Color, cream: Color, muted: Color) {
    val ready = now.lyrics as? LyricsUi.Ready ?: return
    val ly = ready.lyrics
    val idx by remember(ly, ly.synced) { derivedStateOf { if (ly.synced) currentIndex(ly.lines, vm.posMs) else 0 } }
    AnimatedContent(
        targetState = idx,
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        transitionSpec = {
            (slideInVertically(tween(300, easing = FastOutSlowInEasing)) { it / 3 } + fadeIn(tween(280))) togetherWith
                (slideOutVertically(tween(200)) { -it / 3 } + fadeOut(tween(150)))
        },
        label = "lockLyric"
    ) { i ->
        val cur = ly.lines.getOrNull(i)?.text?.trim().orEmpty()
        val next = ly.lines.getOrNull(i + 1)?.text?.trim().orEmpty()
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.Start) {
            Text(cur.ifBlank { "♪" }, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = lerp(accent, cream, 0.35f), maxLines = 1,
                overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Start)
            Text(next.ifBlank { " " }, fontSize = 12.sp, color = muted.copy(alpha = 0.55f), maxLines = 1,
                overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Start, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

/**
 * A small battery glyph with the level as a number. While the phone is charging it is ALWAYS shown (even when the battery option is off),
 * in the song colour, with a lightning bolt inside and the word CHARGING. The animation is a one-off of under a second when the lock screen
 * appears or the charger is plugged in: the fill sweeps up to the current level and the bolt pops in. After that it is perfectly still
 * (an endless pulse would keep the screen redrawing).
 */
@Composable private fun LockBattery(color: Color, accent: Color, showAlways: Boolean) {
    val ctx = LocalContext.current
    var pct by remember { mutableIntStateOf(-1) }
    var charging by remember { mutableStateOf(false) }
    DisposableEffect(ctx) {
        val rx = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val l = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1); val sc = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                if (l >= 0 && sc > 0) pct = l * 100 / sc
                val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
            }
        }
        val sticky = ctx.registerReceiver(rx, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (sticky != null) rx.onReceive(ctx, sticky)
        onDispose { runCatching { ctx.unregisterReceiver(rx) } }
    }
    val sweep = remember { Animatable(1f) }
    LaunchedEffect(charging) {
        if (charging) { sweep.snapTo(0f); sweep.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) } else sweep.snapTo(1f)
    }
    val bolt by animateFloatAsState(if (charging) 1f else 0f, spring(dampingRatio = 0.45f, stiffness = 380f), label = "boltPop")
    if (pct < 0 || !(showAlways || charging)) return
    val low = pct <= 15 && !charging
    val tint = if (charging) accent else if (low) Color(0xFFFF6B5E) else color
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(width = 24.dp, height = 12.dp)) {
            val stroke = 1.4f * density
            val bodyW = size.width - 3f * density
            val r = 3f * density
            drawRoundRect(tint.copy(alpha = 0.85f), size = Size(bodyW, size.height), cornerRadius = CornerRadius(r), style = Stroke(stroke))
            drawRoundRect(tint.copy(alpha = 0.85f), topLeft = Offset(bodyW + 1f * density, size.height * 0.3f),
                size = Size(1.6f * density, size.height * 0.4f), cornerRadius = CornerRadius(1f * density))
            val pad = stroke + 1f * density
            val fillW = ((bodyW - 2f * pad) * (pct / 100f).coerceIn(0f, 1f) * sweep.value).coerceAtLeast(0f)
            drawRoundRect(tint, topLeft = Offset(pad, pad), size = Size(fillW, size.height - 2f * pad), cornerRadius = CornerRadius(r * 0.5f))
            if (bolt > 0.01f) {
                val cx = bodyW / 2f; val cy = size.height / 2f; val k = bolt * size.height / 12f
                val path = Path().apply {
                    moveTo(cx + 1.2f * k, cy - 5f * k); lineTo(cx - 2.6f * k, cy + 0.6f * k); lineTo(cx - 0.2f * k, cy + 0.6f * k)
                    lineTo(cx - 1.2f * k, cy + 5f * k); lineTo(cx + 2.6f * k, cy - 0.6f * k); lineTo(cx + 0.2f * k, cy - 0.6f * k); close()
                }
                drawPath(path, if (pct >= 55) LkInk else LkCream)         // dark on a full bar, light on an emptier one
            }
        }
        Spacer(Modifier.width(5.dp))
        Text("$pct%", fontSize = 10.sp, letterSpacing = 1.sp, fontWeight = FontWeight.SemiBold, color = tint, maxLines = 1)
        if (charging) Text("  CHARGING", fontSize = 9.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.SemiBold, color = tint.copy(alpha = 0.85f), maxLines = 1)
    }
}
