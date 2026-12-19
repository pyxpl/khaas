package com.khaas.player.ui
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.Layout
import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition

import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.khaas.player.lyrics.LyricLine
import com.khaas.player.lyrics.LyricSplit
import com.khaas.player.lyrics.Lyrics
import com.khaas.player.lyrics.LyricsKind
import com.khaas.player.lyrics.isGuess
import com.khaas.player.lyrics.isWhisper
import com.khaas.player.settings.Prefs
import com.khaas.player.playback.PlaybackCmd
import kotlinx.coroutines.launch

@Composable fun PlayerScreen(vm: PlayerVM, theme: AppTheme, p: Prefs, onClose: () -> Unit) {
    val now = vm.now
    if (now == null) { LaunchedEffect(Unit) { onClose() }; return }
    val crowd = rememberCrowd(vm, theme, now.mediaId, p)
    val hostView = LocalView.current
    val isForeground = AppState.foreground
    SideEffect { hostView.keepScreenOn = p.keepScreenAwake && isForeground }
    DisposableEffect(hostView) { onDispose { hostView.keepScreenOn = false } }
    val playerZones = remember { LensZones() }
    // Lyric reel (live motion-graphics lyrics). The buttons live in the lyrics panels; the overlay covers the whole player.
    val reelOpen = rememberSaveable { mutableStateOf(false) }
    val openReel: () -> Unit = remember {
        { reelOpen.value = true; AppState.updateReelOpen(true) }
    }
    val closeReel: () -> Unit = remember {
        { reelOpen.value = false; AppState.updateReelOpen(false) }
    }
    SideEffect { AppState.updateReelOpen(reelOpen.value) }
    DisposableEffect(Unit) { onDispose { AppState.updateReelOpen(false) } }
    CompositionLocalProvider(
        LocalLensZones provides null,
        LocalLensFocusLyrics provides p.lensFocusLyrics,
        LocalOpenReel provides openReel
    ) {
        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }) {
            AppBackground(theme, now, p, animate = AppState.foreground && !p.lite && !AppState.reelOpen)
            if (crowd != null && vm.sceneVisible && !AppState.reelOpen) AmbientFx(vm.stickKind, crowd.clock, crowd.ambient, Modifier.fillMaxSize())
            if (theme == AppTheme.IPOD) IpodPlayer(vm, now, p, onClose)
            else if (LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE) LandscapePlayer(vm, now, p, onClose, crowd)
            else PortraitPlayer(vm, now, p, onClose, crowd)
            LyricsEditor(vm)
            AnimatedVisibility(
                visible = reelOpen.value, modifier = Modifier.fillMaxSize(),
                enter = fadeIn(tween(240)), exit = fadeOut(tween(180))
            ) { ReelOverlay(vm, now, p, closeReel) }
        }
    }
}

class ArtGestures(val onPrev: () -> Unit, val onNext: () -> Unit, val onToggle: () -> Unit, val onLong: () -> Unit)

/** Panel background with an adjustable opacity (0 = see-through, 1 = solid) plus a glass edge. */
/**
 * Liquid-glass lyrics panel. The opacity slider controls a clear backing layer UNDER the glass (0 = see-through),
 * so the panel never turns into a frosted slab. With glass off it falls back to a plain translucent panel.
 */
@Composable fun Modifier.lyricsPanel(shape: Shape, opacity: Float): Modifier {
    val dark = LocalDark.current
    val glass = LocalGlass.current
    val base = if (dark) Color(0xFF0C0F16) else Color.White
    val a = opacity.coerceIn(0f, 1f)
    // Lens Glass: a real glass sheet. 0 = clear lens over the player, 1 = nearly solid. The cover art fades in behind the words.
    if (LocalLens.current) return this.lensGlass(shape, 30f, 1f, opacity = a, backingMin = 0f, backingMax = 0.9f)
    if (glass) return this.liquid(
        shape, dark, MaterialTheme.colorScheme.primary, 1f,
        backing = base.copy(alpha = a * 0.07f), surfaceOpacity = a
    )
    return this.clip(shape).background(base.copy(alpha = a * 0.94f)).border(1.dp, Color.White.copy(alpha = 0.25f), shape)
}

/** Height of the collapsed lyrics panel (handle + two peek lines). */
private val PeekH = 84.dp

private enum class Slot { TOP, ART, INFO, CTRL, LYRICS }

/**
 * Portrait layout with five slots. [progress] (0 = lyrics peek, 1 = lyrics open) is read only in the PLACEMENT phase,
 * so dragging or animating the sheet never recomposes or remeasures anything: it only moves layers (smooth, GPU only).
 *
 *  - the peek is part of the layout (it has its own row at the bottom), so it can never cover the player buttons.
 *  - OVERLAY ([focus] = false): the panel slides up OVER the player, which stays where it is and dims slightly.
 *  - FOCUS ([focus] = true): the cover and the controls squish away as the panel grows; only title + lyrics remain.
 */
@Composable private fun PlayerSheetLayout(
    progress: () -> Float, focus: Boolean, modifier: Modifier,
    top: @Composable () -> Unit, art: @Composable () -> Unit, info: @Composable () -> Unit,
    ctrl: @Composable () -> Unit, lyrics: @Composable () -> Unit
) {
    val lensTheme = LocalLens.current
    Layout(
        content = {
            // Nothing in the player is refracted: bending a big cover / buttons / title bar looks broken.
            Box(Modifier.layoutId(Slot.TOP)) { top() }
            Box(Modifier.layoutId(Slot.ART)) { art() }
            Box(Modifier.layoutId(Slot.INFO)) { info() }
            Box(Modifier.layoutId(Slot.CTRL)) { ctrl() }
            Box(Modifier.layoutId(Slot.LYRICS)) { lyrics() }
        },
        modifier = modifier
    ) { ms, c ->
        val w = c.maxWidth; val h = c.maxHeight
        val loose = Constraints(minWidth = w, maxWidth = w, minHeight = 0, maxHeight = h)
        fun slot(s: Slot) = ms.first { it.layoutId == s }
        val topP = slot(Slot.TOP).measure(loose)
        val infoP = slot(Slot.INFO).measure(loose)
        val ctrlP = slot(Slot.CTRL).measure(loose)
        val peek = PeekH.roundToPx()
        val gap = 6.dp.roundToPx()
        val artH = (h - topP.height - infoP.height - ctrlP.height - peek - gap * 2).coerceAtLeast(0)
        val artP = slot(Slot.ART).measure(Constraints.fixed(w, artH))
        val panelH = (if (focus) h - topP.height - infoP.height else if (lensTheme) h - topP.height - gap else (h * 0.86f).roundToInt()).coerceAtLeast(peek)
        val lyrP = slot(Slot.LYRICS).measure(Constraints.fixed(w, panelH))
        layout(w, h) {
            val p = progress().coerceIn(0f, 1f)
            val k = if (focus) 1f - p else 1f                 // how much of cover + controls is still there (FOCUS squishes them)
            val dim = if (focus) 1f else 1f - 0.45f * p        // OVERLAY: the player behind dims a little
            val sc = if (focus) 1f else 1f - 0.04f * p
            topP.placeRelative(0, 0)
            val artY = topP.height
            artP.placeRelativeWithLayer(0, artY) {
                transformOrigin = TransformOrigin(0.5f, 0f)
                val s = (if (focus) 0.35f + 0.65f * k else sc)
                scaleX = s; scaleY = if (focus) k else s
                alpha = if (focus) (k * k) else dim
            }
            val infoY = artY + ((artH + gap) * k).roundToInt()
            infoP.placeRelativeWithLayer(0, infoY) { alpha = dim; scaleX = sc; scaleY = sc }
            val ctrlY = infoY + infoP.height + (gap * k).roundToInt()
            ctrlP.placeRelativeWithLayer(0, ctrlY) {
                transformOrigin = TransformOrigin(0.5f, 0f)
                scaleX = if (focus) 0.9f + 0.1f * k else sc; scaleY = if (focus) k else sc
                alpha = if (focus) (k * k * k) else dim
            }
            // the panel is measured once at full size and only MOVED: y = peek line at p=0, full height at p=1
            lyrP.placeRelative(0, (h - peek - p * (panelH - peek)).roundToInt(), 2f)
        }
    }
}

// ---------------------------------------------------------------- portrait
@Composable fun PortraitPlayer(vm: PlayerVM, now: Now, p: Prefs, onClose: () -> Unit, crowd: CrowdUi? = null) {
    var expanded by rememberSaveable { mutableStateOf(p.lyricsPrimary) }
    val sheet = remember { mutableFloatStateOf(if (expanded) 1f else 0f) }
    var dragY by remember { mutableFloatStateOf(0f) }
    // Separate from the expandable sheet: the lyrics can take over the entire player surface.
    var fullLyrics by rememberSaveable { mutableStateOf(false) }
    var notificationQueueRequested by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(vm.pendingNotificationAction) {
        if (vm.pendingNotificationAction == PlaybackCmd.NOTIF_UP_NEXT) {
            notificationQueueRequested = true
            expanded = true
            vm.consumeNotificationAction()
        }
    }
    val scope = rememberCoroutineScope()
    val expandedNow by rememberUpdatedState(expanded)
    val fullLyricsNow by rememberUpdatedState(fullLyrics)
    val gesturesOn by rememberUpdatedState(p.gestures)
    val focus = p.lyricsExpand == "FOCUS"
    val artGestures = if (p.gestures) ArtGestures({ vm.prev() }, { vm.next() }, { vm.toggle() }, { expanded = true }) else null
    BackHandler(enabled = fullLyrics) { fullLyrics = false } // full lyrics -> expanded sheet
    BackHandler(enabled = expanded && !fullLyrics) { expanded = false } // expanded sheet -> player

    Box(
        Modifier.fillMaxSize()
            .graphicsLayer { translationY = dragY.coerceAtLeast(0f) * 0.9f }
            .pointerInput(Unit) {
                // swipe down = close player (or fold the lyrics first), swipe up = open lyrics
                var acc = 0f
                detectVerticalDragGestures(
                    onDragStart = { acc = 0f },
                    onDragEnd = {
                        val a = acc
                        if (gesturesOn && !fullLyricsNow) {
                            if (a > 150f) { if (expandedNow) expanded = false else onClose() }
                            else if (a < -90f && !expandedNow) expanded = true
                        }
                        scope.launch { animate(dragY, 0f, 0f, spring(dampingRatio = 0.7f, stiffness = 400f)) { v, _ -> dragY = v } }
                    },
                    onDragCancel = { scope.launch { animate(dragY, 0f, 0f, spring(dampingRatio = 0.7f, stiffness = 400f)) { v, _ -> dragY = v } } }
                ) { _, dy -> acc += dy; if (gesturesOn && !expandedNow) dragY = acc.coerceAtLeast(0f) }
            }
    ) {
        PlayerSheetLayout(
            progress = { sheet.floatValue }, focus = focus,
            modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
            top = { PlayerTopBar(vm, now, onClose) },
            art = {
                BoxWithConstraints(Modifier.fillMaxSize().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                    val side = minOf(maxWidth, maxHeight)
                    ArtWithCrowd(vm, now, p.animatedArt, Modifier.size(side).morph("art", true), artGestures, crowd, p.onlineArt)
                }
            },
            info = {
                Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                    Box(Modifier.morph("title", true)) { TitleBlock(now, vm, onArtist = { vm.openArtist(now.artist); onClose() }, onTag = { vm.openTag(it); onClose() }) }
                }
            },
            ctrl = {
                // one liquid-glass card holds seek bar + transport + extras, so they read as one object
                Column(Modifier.fillMaxWidth().padding(top = 4.dp).glass(RoundedCornerShape(30.dp), 0.9f).padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 4.dp)) {
                    SeekBar(vm)
                    Controls(vm, now)
                    ExtraControls(vm)
                    UpNextPeek(vm)
                }
            },
            lyrics = {
                FloatingLyrics(
                    vm, now, p, expanded, { expanded = it }, sheet, focus,
                    Modifier.fillMaxSize(), onFullScreen = { fullLyrics = true },
                    initialTab = if (notificationQueueRequested) 1 else 0
                )
            }
        )
        AnimatedVisibility(
            visible = fullLyrics,
            modifier = Modifier.fillMaxSize(),
            enter = if (LocalReduceMotion.current) EnterTransition.None
                else slideInVertically(spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow)) { it } + fadeIn(),
            exit = if (LocalReduceMotion.current) ExitTransition.None
                else slideOutVertically(spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMedium)) { it } + fadeOut()
        ) {
            FullScreenLyrics(vm, now, p) { fullLyrics = false }
        }
    }
}

/**
 * Immersive lyrics reader. It replaces the player and the floating sheet without changing either one's state;
 * leaving it returns to the already-open lyrics sheet. The compact transport remains available at the bottom.
 */
@Composable private fun FullScreenLyrics(vm: PlayerVM, now: Now, p: Prefs, onClose: () -> Unit) {
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f)
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 6.dp, vertical = 2.dp)
                    .pointerInput(onClose) {
                        var distance = 0f
                        detectVerticalDragGestures(
                            onDragStart = { distance = 0f },
                            onDragEnd = { if (distance > 56f) onClose() },
                            onDragCancel = { distance = 0f }
                        ) { change, dy ->
                            distance += dy
                            change.consume()
                        }
                    },
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Default.KeyboardArrowDown, "Return to the player", Modifier.size(32.dp))
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(now.title, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(now.artist, fontSize = 12.sp, color = dim,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { vm.openEditor() }) {
                    Icon(Icons.Default.Edit, "Edit lyrics", Modifier.size(20.dp))
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                LyricsBody(vm, now, p, big = true, focusBar = true, showCharacters = false)
            }
        }
    }
}


// ---------------------------------------------------------------- landscape
@Composable fun LandscapePlayer(vm: PlayerVM, now: Now, p: Prefs, onClose: () -> Unit, crowd: CrowdUi? = null) {
    val gestures = if (p.gestures) ArtGestures({ vm.prev() }, { vm.next() }, { vm.toggle() }, { }) else null
    Row(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f).fillMaxHeight()) {
            PlayerTopBar(vm, now, onClose)
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
                ArtWithCrowd(vm, now, p.animatedArt, Modifier.size(minOf(maxWidth, maxHeight)).morph("art", true), gestures, crowd, p.onlineArt)
            }
            Box(Modifier.morph("title", true)) { TitleBlock(now, vm, onArtist = { vm.openArtist(now.artist); onClose() }, onTag = { vm.openTag(it); onClose() }) }
            SeekBar(vm)
            Controls(vm, now)
            ExtraControls(vm)
        }
        Column(Modifier.weight(1f).fillMaxHeight().lyricsPanel(RoundedCornerShape(30.dp), vm.lyricsOpacity)) {
            LyricsBody(vm, now, p, true)
        }
    }
}

@Composable fun PlayerTopBar(vm: PlayerVM, now: Now, onClose: () -> Unit) {
    // the close button on the left is balanced by an empty box of the same size on the right, so NOW PLAYING sits exactly in the centre
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClose) { Icon(Icons.Default.KeyboardArrowDown, null, Modifier.size(32.dp)) }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("NOW PLAYING", fontSize = 11.sp, letterSpacing = 1.5.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
            Text(now.album, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.size(48.dp))
    }
}

/** The cover plus the crowd that lives behind it (see [CrowdStage]); both follow the same "breathing" scale so the figures stand exactly on the cover's edge. */
@Composable fun ArtWithCrowd(vm: PlayerVM, now: Now, anim: Boolean, modifier: Modifier, gestures: ArtGestures?, crowd: CrowdUi?, allowCycle: Boolean = true) {
    val breathe = animateFloatAsState(if (vm.playing || !anim) 1f else 0.93f, spring(dampingRatio = 0.6f, stiffness = 300f), label = "artScale")
    Box(modifier) {
        if (crowd != null && vm.sceneVisible) CrowdStage(vm.stickKind, crowd.clock, crowd.out, breathe, Modifier.fillMaxSize(), crowd.cacheTreeUri)
        ArtCard(now.art, vm.playing, anim, Modifier.fillMaxSize(), gestures, breathe, crowd)
        if (allowCycle && now.artChoices.size > 1) {
            Row(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp)
                    .clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.62f))
                    .padding(horizontal = 3.dp, vertical = 1.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { vm.cycleCover(-1) }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.ChevronLeft, "Previous cover", tint = Color.White, modifier = Modifier.size(19.dp))
                }
                Text("${now.artIndex + 1}/${now.artChoices.size}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                IconButton(onClick = { vm.cycleCover(1) }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.ChevronRight, "Next cover", tint = Color.White, modifier = Modifier.size(19.dp))
                }
            }
        }
    }
}

/**
 * Album art with gestures: swipe left/right = next/previous (springs back), double-tap = play/pause, long-press = open lyrics.
 * With a [crowd], the cover also shrinks towards its bottom edge while the crowd is out, and a single tap sends them back behind it.
 */
@Composable fun ArtCard(
    bmp: Bitmap?, playing: Boolean, anim: Boolean, modifier: Modifier, gestures: ArtGestures? = null,
    breathe: State<Float>? = null, crowd: CrowdUi? = null
) {
    val own = animateFloatAsState(if (playing || !anim) 1f else 0.93f, spring(dampingRatio = 0.6f, stiffness = 300f), label = "artScale")
    val scale = breathe ?: own
    var dragX by remember { mutableStateOf(0f) }
    val scope = rememberCoroutineScope()
    val g by rememberUpdatedState(gestures)
    val tap by rememberUpdatedState(crowd?.toggle)
    val outState = crowd?.out
    val shape = RoundedCornerShape(34.dp)
    val lensArtwork = LocalLens.current
    val glowColor = MaterialTheme.colorScheme.primary
    var mod = modifier
        .graphicsLayer {
            val k = crowdK(outState?.value ?: 0f)
            val sc = scale.value * (1f - CARD_SHRINK * k)
            scaleX = sc; scaleY = sc; translationX = dragX; rotationZ = dragX / 45f
            transformOrigin = TransformOrigin(0.5f, 0.5f + 0.5f * minOf(k, 1f))
        }
        .then(if (lensArtwork) Modifier else Modifier.shadow(28.dp, shape, ambientColor = glowColor.copy(alpha = 0.5f), spotColor = glowColor))
        .clip(shape)
        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
        .then(
            if (lensArtwork) Modifier.border(1.dp, Color.White.copy(alpha = 0.12f), shape)
            else Modifier.border(1.5.dp, Brush.linearGradient(listOf(Color.White.copy(alpha = 0.7f), Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.35f))), shape)
        )
    if (gestures != null || crowd != null) {
        val hasGestures = gestures != null
        mod = mod.pointerInput(hasGestures) {
            detectTapGestures(
                onTap = { tap?.invoke() },
                onDoubleTap = if (hasGestures) { _ -> g?.onToggle?.invoke() } else null,
                onLongPress = if (hasGestures) { _ -> g?.onLong?.invoke() } else null
            )
        }
    }
    if (gestures != null) {
        mod = mod.pointerInput(Unit) {
            detectHorizontalDragGestures(
                onDragEnd = {
                    val d = dragX
                    if (d > 150f) g?.onPrev?.invoke() else if (d < -150f) g?.onNext?.invoke()
                    scope.launch {
                        animate(dragX, 0f, animationSpec = spring(dampingRatio = 0.58f, stiffness = 300f)) { value, _ -> dragX = value }
                    }
                },
                onDragCancel = {
                    val start = dragX
                    scope.launch {
                        animate(start, 0f, animationSpec = spring(dampingRatio = 0.58f, stiffness = 300f)) { value, _ -> dragX = value }
                    }
                }
            ) { _, dx -> dragX = (dragX + dx * 0.9f).coerceIn(-220f, 220f) }
        }
    }
    Box(mod, contentAlignment = Alignment.Center) {
        AnimatedContent(
            targetState = bmp,
            transitionSpec = {
                val dir = TrackMotion.dir
                if (!anim) androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
                else androidx.compose.animation.slideInHorizontally(tween(500)) { it * dir } togetherWith
                    androidx.compose.animation.slideOutHorizontally(tween(500)) { -it * dir }
            },
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
            label = "cover"
        ) { art ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (art != null) {
                    val img = remember(art) { art.asImageBitmap() }
                    Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                } else Icon(Icons.Default.MusicNote, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f))
            }
        }
        if (anim) StickHandover(bmp, Modifier.fillMaxSize())
    }
}

@Composable fun TitleBlock(now: Now, vm: PlayerVM? = null, onArtist: (() -> Unit)? = null, onTag: ((com.khaas.player.data.Tag) -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Text(now.title, fontSize = 23.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(now.artist, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f),
            modifier = if (onArtist != null) Modifier.clickable(onClick = onArtist) else Modifier)
        if (vm != null && LocalShowSongTags.current) {
            val tagMap by vm.tagMap.collectAsState()
            val tags = tagMap[now.mediaId].orEmpty()
            // little clickable tags under the artist: tap one to see every song with that tag
            if (tags.isNotEmpty()) Box(Modifier.padding(top = 5.dp)) { CompactTags(tags) { tg -> onTag?.invoke(tg) } }
        }
        now.quality?.let { q ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 3.dp)) {
                q.badge()?.let { Text(it, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary) }
                if (q.badge() != null) Spacer(Modifier.width(6.dp))
                Text(q.label(), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.52f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Only this composable reads the playback position, so the rest of the screen never redraws while playing. */
@Composable fun SeekBar(vm: PlayerVM) {
    val wave = rememberWaveform(vm)                      // null unless the waveform toggle is on and the song is analysed
    var drag by remember { mutableStateOf<Float?>(null) }
    val dur = vm.durMs.coerceAtLeast(1L)
    val valueAtDraw: () -> Float = { (drag ?: (vm.posMs.toFloat() / dur)).coerceIn(0f, 1f) }
    var elapsedSeconds by remember(vm.now?.mediaId) { mutableLongStateOf(vm.posMs / 1000L) }
    LaunchedEffect(vm.now?.mediaId) {
        androidx.compose.runtime.snapshotFlow { vm.posMs / 1000L }.distinctUntilChanged().collect { elapsedSeconds = it }
    }
    val primary = MaterialTheme.colorScheme.primary
    val track by animateFloatAsState(if (drag != null) 14f else 8f, spring(dampingRatio = 0.5f, stiffness = 500f), label = "seekH")
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
    val loopA = vm.loopA; val loopB = vm.loopB
    val lensTheme = LocalLens.current
    val glassHaptics = LocalGlassHaptics.current
    val haptics = LocalHapticFeedback.current
    // while scrubbing: which lyric line is at the finger? shown under the bar, with a tick each time it changes
    val scrubLyrics = (vm.now?.lyrics as? LyricsUi.Ready)?.lyrics?.takeIf { it.synced }
    val scrubIdx = if (drag != null && scrubLyrics != null) currentIndex(scrubLyrics.lines, (drag!! * dur).toLong()) else -1
    LaunchedEffect(scrubIdx) { if (scrubIdx >= 0 && glassHaptics) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    val scrubLine = if (scrubIdx >= 0) scrubLyrics?.lines?.getOrNull(scrubIdx)?.text?.ifBlank { "♪" } else null
    Column(Modifier.fillMaxWidth()) {
        Box(
            Modifier.fillMaxWidth().height(if (wave != null) 40.dp else 28.dp)
                .drawWithContent {
                    drawContent()
                    if (lensTheme && wave == null) {
                        // Lens: a clear glass bead rides the track and swells while you drag (no glow, no haze)
                        val bw = (24f + (track - 8f) * 1.6f).dp.toPx(); val bh = (16f + (track - 8f)).dp.toPx()
                        val cx = (size.width * valueAtDraw()).coerceIn(bw / 2, size.width - bw / 2)
                        glassThumb(cx - bw / 2, size.height / 2f - bh / 2f, bw, bh, 0.7f)
                    }
                }
                .pointerInput(dur) { detectTapGestures { o -> vm.seek((o.x / size.width * dur).toLong().coerceIn(0L, dur)) } }
                .pointerInput(dur) {
                    detectHorizontalDragGestures(
                        onDragStart = { o -> drag = (o.x / size.width).coerceIn(0f, 1f) },
                        onDragEnd = { drag?.let { vm.seek((it * dur).toLong()) }; drag = null },
                        onDragCancel = { drag = null }
                    ) { change, _ -> drag = (change.position.x / size.width).coerceIn(0f, 1f) }
                },
            contentAlignment = Alignment.CenterStart
        ) {
            if (wave != null) WaveTrack(wave, valueAtDraw, drag != null, loopA, loopB, dur, primary, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.22f)) else if (LocalAppTheme.current.isFx) FxSeekTrack(valueAtDraw, drag != null, Modifier.fillMaxWidth().height(28.dp)) else Box(Modifier.fillMaxWidth().height(track.dp).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f))
                .drawWithContent {
                    drawContent()
                    val v = valueAtDraw()
                    drawRect(Brush.horizontalGradient(listOf(primary.copy(alpha = 0.75f), Color.White)), size = Size(size.width * v, size.height))
                    // A-B loop: the looped stretch is lightened and both ends get a gold marker
                    if (loopA >= 0L) {
                        val x1 = size.width * (loopA.toFloat() / dur).coerceIn(0f, 1f)
                        val x2 = if (loopB > loopA) size.width * (loopB.toFloat() / dur).coerceIn(0f, 1f) else x1
                        if (x2 > x1) drawRect(Color.White.copy(alpha = 0.25f), Offset(x1, 0f), Size(x2 - x1, size.height))
                        val m = 3.dp.toPx()
                        drawRect(Color(0xFFFFC857), Offset(x1 - m / 2f, 0f), Size(m, size.height))
                        if (x2 > x1) drawRect(Color(0xFFFFC857), Offset(x2 - m / 2f, 0f), Size(m, size.height))
                    }
                })
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(fmtTime(drag?.let { (it * dur).toLong() } ?: (elapsedSeconds * 1000L)), fontSize = 11.sp, color = dim)
            if (scrubLine != null) Text(scrubLine, Modifier.weight(1f).padding(horizontal = 10.dp), fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurface)
            else Spacer(Modifier.weight(1f))
            Text(fmtTime(vm.durMs), fontSize = 11.sp, color = dim)
        }
    }
}

@Composable fun Controls(vm: PlayerVM, now: Now) {
    val fx = LocalAppTheme.current.isFx
    val accent = MaterialTheme.colorScheme.primary
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
    var showScenePicker by remember(now.mediaId) { mutableStateOf(false) }
    var showShare by remember(now.mediaId) { mutableStateOf(false) }
    // repeat · shuffle · previous · play · next · share · animation  (small icons are the same size on both sides)
    Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 0.dp), horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
        IconButton({ vm.cycleRepeat() }, Modifier.size(32.dp).pressScale()) {
            Icon(if (vm.repeat == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat, null, Modifier.size(17.dp),
                tint = if (vm.repeat == Player.REPEAT_MODE_OFF) dim else accent)
        }
        IconButton({ vm.toggleShuffle() }, Modifier.size(32.dp).pressScale()) { Icon(Icons.Default.Shuffle, null, Modifier.size(17.dp), tint = if (vm.shuffle) accent else dim) }
        if (fx) FxSkipButton(false, 46.dp, 26.dp, MaterialTheme.colorScheme.onSurface) { vm.prev() }
        else IconButton({ vm.prev() }, Modifier.size(42.dp).pressScale()) { Icon(Icons.Default.SkipPrevious, null, Modifier.size(28.dp)) }
        if (fx) FxPlayButton(vm.playing, 60.dp, 34.dp) { vm.toggle() }
        else Box(Modifier.size(60.dp).pressScale().clip(CircleShape).background(accent.copy(alpha = 0.30f)).glass(CircleShape, 1.2f).clickable { vm.toggle() }, contentAlignment = Alignment.Center) {
            PlayPauseIcon(vm.playing, Modifier.size(34.dp), Color.White)
        }
        if (fx) FxSkipButton(true, 46.dp, 26.dp, MaterialTheme.colorScheme.onSurface, Modifier.shake(vm.shakeTick)) { vm.next() }
        else IconButton({ vm.next() }, Modifier.size(42.dp).shake(vm.shakeTick).pressScale()) { Icon(Icons.Default.SkipNext, null, Modifier.size(28.dp)) }
        IconButton({ showShare = true }, Modifier.size(32.dp).pressScale()) { Icon(Icons.Default.Share, "Share this song as a card", Modifier.size(17.dp), tint = dim) }
        IconButton({ showScenePicker = true }, Modifier.size(32.dp).pressScale()) { Icon(Icons.Default.AutoAwesome, "Choose animation for this song", Modifier.size(17.dp), tint = dim) }
    }
    if (showShare) ShareCardDialog(vm, now) { showShare = false }
    if (showScenePicker) SceneChoiceDialog(vm, now, onDismiss = { showScenePicker = false })
}

@Composable fun Pill(text: String, strong: Boolean = false) {
    Text(text, Modifier.glass(RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp), fontSize = 11.sp,
        fontWeight = if (strong) FontWeight.Bold else FontWeight.Normal,
        color = if (strong) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f))
}


// ---------------------------------------------------------------- liquid-glass lyrics panel (GPU-only animation = smooth)
/** The panel is as tall as the layout gives it; the layout slides it. Dragging the handle (or tapping the peek) opens and folds it. */
@Composable fun FloatingLyrics(
    vm: PlayerVM, now: Now, p: Prefs, expanded: Boolean, setExpanded: (Boolean) -> Unit,
    sheet: MutableFloatState, focusMode: Boolean, modifier: Modifier, onFullScreen: () -> Unit = {},
    initialTab: Int = 0
) {
    val density = LocalDensity.current
    var dragging by remember { mutableStateOf(false) }
    val set by rememberUpdatedState(setExpanded)
    val expandedNow by rememberUpdatedState(expanded)
    val showFull by rememberUpdatedState(onFullScreen)
    val anim = p.transitionAnim

    LaunchedEffect(expanded, dragging) {
        if (!dragging) {
            val to = if (expanded) 1f else 0f
            if (anim) animate(sheet.floatValue, to, 0f, spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)) { v, _ -> sheet.floatValue = v }
            else sheet.floatValue = to
        }
    }
    val showList by remember { derivedStateOf { sheet.floatValue > 0.02f } }
    val showPeek by remember { derivedStateOf { sheet.floatValue < 0.46f } }

    BoxWithConstraints(modifier) {
        val travel by rememberUpdatedState(with(density) { (maxHeight - PeekH).toPx() }.coerceAtLeast(1f))
        Box(Modifier.fillMaxSize().shake(vm.lyricsShake)) {
            // The glass sheet is only there once the panel is being opened. Collapsed, the lyrics sit directly on the player
            // (no card, no pill), so the peek reads as text and not as a button.
            Box(Modifier.matchParentSize().graphicsLayer { alpha = (sheet.floatValue * 3.5f).coerceIn(0f, 1f) }.lyricsPanel(RoundedCornerShape(30.dp), vm.lyricsOpacity))
            Column(Modifier.fillMaxSize()) {
                Box(
                    Modifier.fillMaxWidth().height(28.dp)
                        .pointerInput(Unit) {
                            var acc = 0f
                            var wasOpen = false
                            detectVerticalDragGestures(
                                onDragStart = { acc = 0f; dragging = true; wasOpen = expandedNow && sheet.floatValue > 0.9f },
                                onDragEnd = {
                                    dragging = false
                                    if (wasOpen && acc < -40f) {
                                        // A second upward pull from the open panel's handle enters immersive lyrics.
                                        showFull()
                                    } else {
                                        set(if (acc < -24f) true else if (acc > 24f) false else sheet.floatValue > 0.5f)
                                    }
                                },
                                onDragCancel = { dragging = false }
                            ) { change, dy ->
                                acc += dy
                                change.consume()
                                sheet.floatValue = (sheet.floatValue - dy / travel).coerceIn(0f, 1f)
                            }
                        }
                        .clickable { set(!expanded) },
                    contentAlignment = Alignment.Center
                ) {
                    Box(Modifier.width(40.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)))
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    // Collapsed strip is dropped from composition once the sheet is opening, so its buttons
                    // can never swallow taps meant for the expanded panel's header icons.
                    if (showPeek) Row(
                        Modifier.fillMaxWidth().height(PeekH - 28.dp).align(Alignment.TopCenter)
                            .graphicsLayer { alpha = 1f - (sheet.floatValue * 2.2f).coerceIn(0f, 1f) },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier.weight(1f).fillMaxHeight()
                                .then(if (!showList) Modifier.clickable { set(true) } else Modifier)
                        ) { LyricsBody(vm, now, p, false) }
                        ReelButton(now.lyrics, Modifier.padding(start = 6.dp, end = 6.dp), 36.dp, 19.dp)
                    }
                    if (showList) {
                        Box(Modifier.fillMaxSize().graphicsLayer { alpha = ((sheet.floatValue - 0.2f) / 0.8f).coerceIn(0f, 1f) }) {
                            LyricsBody(vm, now, p, true, focusBar = focusMode, onSwipeUp = { showFull() }, initialTab = initialTab)
                        }
                    }
                }
            }
        }
    }
}

/**
 * big = false: the small peek. big = true: the full panel: Lyrics / Up next tabs, a source switch
 * (Embedded / .lrc / .elrc), find-online, edit, opacity. [focusBar] adds a compact transport bar (used when the player is squished away).
 */
@Composable private fun LyricsToolButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    selected: Boolean = false,
    onClick: () -> Unit
) {
    if (LocalLens.current) {
        val ink = MaterialTheme.colorScheme.onSurface
        Box(
            Modifier.size(34.dp).clip(CircleShape)
                .background(if (selected) ink.copy(alpha = 0.10f) else Color.Transparent)
                .clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, description, Modifier.size(18.dp), tint = ink.copy(alpha = if (selected) 0.95f else 0.68f))
        }
    } else {
        IconButton(onClick, Modifier.size(38.dp).pressScale()) {
            Icon(icon, description, Modifier.size(20.dp), tint = if (selected) MaterialTheme.colorScheme.primary else LocalContentColor.current)
        }
    }
}

@Composable fun LyricsBody(
    vm: PlayerVM, now: Now, p: Prefs, big: Boolean, focusBar: Boolean = false,
    showCharacters: Boolean = true, onSwipeUp: (() -> Unit)? = null, initialTab: Int = 0
) {
    if (!big) {
        when (val l = now.lyrics) {
            is LyricsUi.Ready -> LyricsPeek(vm, l.lyrics)
            LyricsUi.Loading -> LyricsStatus("Searching lyrics…", null)
            LyricsUi.None -> LyricsStatus("No lyrics inside this song file", vm)
            is LyricsUi.Err -> LyricsStatus(l.msg, vm)
        }
        return
    }
    var tab by rememberSaveable(now.mediaId, initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 1)) }
    var showOpacity by remember { mutableStateOf(false) }
    val ready = now.lyrics as? LyricsUi.Ready
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 6.dp)
                    .padding(start = 8.dp, end = 4.dp)
                    .then(if (onSwipeUp == null) Modifier else Modifier.pointerInput(onSwipeUp) {
                        var distance = 0f
                        detectVerticalDragGestures(
                            onDragStart = { distance = 0f },
                            onDragEnd = { if (distance < -40f) onSwipeUp() },
                            onDragCancel = { distance = 0f }
                        ) { change, dy ->
                            distance += dy
                            change.consume()
                        }
                    }),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextTab("Lyrics", tab == 0) { tab = 0 }
                TextTab("Up next", tab == 1) { tab = 1 }
                Spacer(Modifier.weight(1f))
                LyricsToolButton(Icons.Default.CloudDownload, "Fetch lyrics online", onClick = { vm.searchOnlineLyrics() })
                LyricsToolButton(Icons.Default.Edit, "Edit lyrics", onClick = { vm.openEditor() })
                LyricsToolButton(Icons.Default.Translate, if (vm.translateOn) "Hide translation" else "Show translation",
                    selected = vm.translateOn, onClick = { vm.updateTranslateOn(!vm.translateOn) })
                LyricsToolButton(Icons.Default.Opacity, "Opacity", selected = showOpacity, onClick = { showOpacity = !showOpacity })
            }
            if (showOpacity) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Opacity", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
                    GlassSlider(vm.lyricsOpacity, { vm.updateLyricsOpacity(it) }, Modifier.weight(1f).padding(start = 8.dp), valueRange = 0f..1f)
                }
            }
            if (tab == 1) UpNextList(vm, Modifier.weight(1f).pointerInput(tab) {
                var acc = 0f
                detectHorizontalDragGestures(
                    onDragStart = { acc = 0f },
                    onDragEnd = { if (acc > 100f) tab = 0 }
                ) { _, dx -> acc += dx }
            })
            else Column(Modifier.weight(1f).fillMaxWidth().pointerInput(tab) {
                var acc = 0f
                detectHorizontalDragGestures(
                    onDragStart = { acc = 0f },
                    onDragEnd = { if (acc < -100f) tab = 1 }
                ) { _, dx -> acc += dx }
            }) {
                when (val l = now.lyrics) {
                    is LyricsUi.Ready -> {
                        SourceRow(vm, l)
                        LyricsInfoLine(vm, now, l)
                        // a new variant (embedded / .lrc / .elrc) or a new song starts at the top again
                        key(now.mediaId, l.options.shown, l.options.shownExtra) {
                            SyncedLyrics(vm, l.lyrics, p.lyricsAnim, p.lyricsAnim, Modifier.weight(1f).fillMaxWidth(), center = p.lyricsCenter, scale = p.lyricsScale,
                                big = focusBar, bottomPad = (if (focusBar) 200.dp else 160.dp) + if (showCharacters && p.lyricsCharacters) 112.dp else 0.dp)
                        }
                    }
                    LyricsUi.Loading -> { LyricsNote(vm); LyricsStatus("Searching lyrics…", null) }
                    LyricsUi.None -> { LyricsNote(vm); LyricsStatus("No lyrics inside this song file", vm) }
                    is LyricsUi.Err -> { LyricsNote(vm); LyricsStatus(l.msg, vm) }
                }
            }
        }
        // not composed at all (no clock, no episode loading) while the feature is off or this song has its scene hidden
        if (showCharacters && p.lyricsCharacters && vm.sceneVisible) {
            LyricsCrowdStage(
                kind = vm.stickKind,
                visible = p.lyricsCharacters && vm.sceneVisible && tab == 0,
                playing = vm.playing,
                trackId = now.mediaId,
                positionMs = { vm.posMs },
                fps = p.fps,
                cacheTreeUri = p.animationCacheTreeUri,
                modifier = Modifier.align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(bottom = if (focusBar && tab == 0) 96.dp else 0.dp)
                    .height(104.dp)
            )
        }
        if (tab == 0) ReelButton(
            now.lyrics,
            Modifier.align(Alignment.BottomEnd).padding(
                end = 16.dp,
                bottom = (if (focusBar) 96.dp else 0.dp) + (if (showCharacters && p.lyricsCharacters) 116.dp else 16.dp)
            ),
            44.dp, 22.dp
        )
        if (focusBar && tab == 0) FocusBar(vm, Modifier.align(Alignment.BottomCenter))
    }
}

/**
 * Pick which lyrics the panel shows: Embedded / .lrc / .elrc, plus every online source that was found (LRCLIB, Kugou, NetEase, ...).
 * One small chip shows the current choice; tapping it opens a dropdown with all of them. Each online entry says what kind it
 * is: word (ELRC), line (LRC) or text (plain).
 */
@Composable private fun SourceRow(vm: PlayerVM, l: LyricsUi.Ready) {
    val o = l.options
    if (o.variants.size + o.extras.size < 2) return
    var open by remember { mutableStateOf(false) }
    fun kindOf(ex: com.khaas.player.lyrics.Lyrics) = if (ex.wordSynced) "word" else if (ex.synced) "line" else "text"
    fun kindLabel(k: LyricsKind) = if (o.variants[k]?.isGuess() == true) "${k.label} · estimated" else k.label
    val current = if (o.shownExtra in o.extras.indices) o.extras[o.shownExtra].let { "${it.source} · ${kindOf(it)}" } else kindLabel(o.shown)
    Box(Modifier.padding(horizontal = 14.dp, vertical = 2.dp)) {
        // same look as the "Lyrics" and "Up next" tabs: bold text with the accent underline
        TextTab("$current  ▾", true, maxLines = 1) { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            LyricsKind.values().filter { o.has(it) }.forEach { k ->
                val sel = o.shownExtra < 0 && o.shown == k
                DropdownMenuItem(
                    text = { Text(kindLabel(k), fontSize = 14.sp, color = if (sel) MaterialTheme.colorScheme.primary else Color.Unspecified) },
                    trailingIcon = if (sel) ({ Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.primary) }) else null,
                    onClick = { open = false; vm.pickLyrics(k) }
                )
            }
            o.extras.forEachIndexed { i, ex ->
                val sel = o.shownExtra == i
                DropdownMenuItem(
                    text = { Text("${ex.source} · ${kindOf(ex)}", fontSize = 14.sp, color = if (sel) MaterialTheme.colorScheme.primary else Color.Unspecified) },
                    trailingIcon = if (sel) ({ Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.primary) }) else null,
                    onClick = { open = false; vm.pickExtra(ex.source) }
                )
            }
        }
    }
}

/** Where the shown lyrics came from + a live status while a search or the audio aligner is running. */
@Composable private fun LyricsInfoLine(vm: PlayerVM, now: Now, l: LyricsUi.Ready) {
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
    val busy = l.busy
    val aligning = vm.alignStatus
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 14.dp, top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        if (aligning != null) {
            // the speech model is timing the words (download first time, then a minute or less per song)
            CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
            Text(aligning, fontSize = 11.sp, color = dim, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Text("Cancel", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clip(CircleShape).clickable { vm.cancelAlign() }.padding(horizontal = 10.dp, vertical = 4.dp))
        } else if (busy != null) {
            CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
            Text(busy, fontSize = 11.sp, color = dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        } else {
            val ly = l.lyrics
            Text("${ly.source} · ${when { ly.isWhisper() -> "Whisper word timing"; ly.isGuess() -> if (ly.source.startsWith(com.khaas.player.lyrics.ALIGNED_PREFIX)) "word timing estimated from audio" else "word timing estimated from line sync"; ly.wordSynced -> "enhanced LRC"; ly.synced -> "line-synced"; else -> "plain text" }}", fontSize = 11.sp, color = dim,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (ly.synced && vm.canAlignWordsWithModel()) {
                // Whisper Tiny multilingual runs locally; first use downloads the ~78 MB model once.
                Spacer(Modifier.width(8.dp))
                Row(Modifier.clip(CircleShape).clickable { vm.alignWordsWithModel() }.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.AutoAwesome, null, Modifier.size(13.dp), tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(4.dp))
                    Text(if (ly.isWhisper()) "Re-align" else "Align words", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                }
            }
            if (ly.synced) {
                // Lyrics early or late for this song? Nudge them. Saved per song.
                val off = vm.lyricsOffsetMs
                Spacer(Modifier.width(10.dp))
                Text("−", fontSize = 16.sp, color = dim, modifier = Modifier.clip(CircleShape).clickable { vm.nudgeLyrics(-200L) }.padding(horizontal = 8.dp))
                Text(if (off == 0L) "sync" else "%+.1fs".format(off / 1000f), fontSize = 11.sp, color = if (off == 0L) dim else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable(enabled = off != 0L) { vm.nudgeLyrics(0L) })
                Text("+", fontSize = 16.sp, color = dim, modifier = Modifier.clip(CircleShape).clickable { vm.nudgeLyrics(200L) }.padding(horizontal = 8.dp))
            }
        }
    }
    LyricsNote(vm)
}

/** One-line message from the lyrics system ("No .lrc found online." ...). Disappears after a few seconds. */
@Composable private fun LyricsNote(vm: PlayerVM) {
    val note = vm.lyricsNote ?: return
    LaunchedEffect(note) { delay(5000); if (vm.lyricsNote == note) vm.lyricsNote = null }
    Text(note, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 20.dp, end = 14.dp, top = 2.dp).clickable { vm.lyricsNote = null })
}

/** Borderless soft glass for the transport bar: a faint milky gradient, no outline, nothing else. */
@Composable private fun Modifier.softGlass(shape: Shape): Modifier {
    val dark = LocalDark.current
    val top = if (dark) 0.16f else 0.60f
    val bottom = if (dark) 0.07f else 0.38f
    return this.clip(shape).background(Brush.verticalGradient(listOf(Color.White.copy(alpha = top), Color.White.copy(alpha = bottom))))
}

/** Thin seek line without a handle: it thickens while you touch it and a clear glass bead appears under your finger. */
@Composable internal fun MinimalSeek(vm: PlayerVM) {
    var drag by remember { mutableStateOf<Float?>(null) }
    val dur = vm.durMs.coerceAtLeast(1L)
    val valueAtDraw: () -> Float = { (drag ?: (vm.posMs.toFloat() / dur)).coerceIn(0f, 1f) }
    var elapsedSeconds by remember(vm.now?.mediaId) { mutableLongStateOf(vm.posMs / 1000L) }
    LaunchedEffect(vm.now?.mediaId) {
        androidx.compose.runtime.snapshotFlow { vm.posMs / 1000L }.distinctUntilChanged().collect { elapsedSeconds = it }
    }
    val ink = MaterialTheme.colorScheme.onSurface
    val touch by animateFloatAsState(if (drag != null) 1f else 0f, spring(dampingRatio = 0.6f, stiffness = 500f), label = "miniSeek")
    val fxSeek = LocalAppTheme.current.isFx
    val fxDoodle = LocalAppTheme.current == AppTheme.DOODLE
    val fxAccent = MaterialTheme.colorScheme.primary
    val fxInkColor = fxInk()
    Column(Modifier.fillMaxWidth()) {
        androidx.compose.foundation.Canvas(
            Modifier.fillMaxWidth().height(24.dp)
                .pointerInput(dur) { detectTapGestures { o -> vm.seek((o.x / size.width * dur).toLong().coerceIn(0L, dur)) } }
                .pointerInput(dur) {
                    detectHorizontalDragGestures(
                        onDragStart = { o -> drag = (o.x / size.width).coerceIn(0f, 1f) },
                        onDragEnd = { drag?.let { vm.seek((it * dur).toLong()) }; drag = null },
                        onDragCancel = { drag = null }
                    ) { change, _ -> drag = (change.position.x / size.width).coerceIn(0f, 1f) }
                }
        ) {
            if (fxSeek) { drawFxSeek(fxDoodle, fxAccent, fxInkColor, valueAtDraw(), 0f, touch); return@Canvas }
            val h = (4f + 4f * touch).dp.toPx(); val cy = size.height / 2
            val r = androidx.compose.ui.geometry.CornerRadius(h / 2)
            drawRoundRect(ink.copy(alpha = 0.16f), Offset(0f, cy - h / 2), Size(size.width, h), r)
            val v = valueAtDraw()
            drawRoundRect(ink.copy(alpha = 0.92f), Offset(0f, cy - h / 2), Size((size.width * v).coerceAtLeast(h), h), r)
            if (touch > 0.05f) {
                val tw = 24.dp.toPx(); val th = 16.dp.toPx()
                val cx = (size.width * v).coerceIn(tw / 2, size.width - tw / 2)
                glassThumb(cx - tw / 2, cy - th / 2, tw, th, 0.6f)
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp)) {
            Text(fmtTime(drag?.let { (it * dur).toLong() } ?: (elapsedSeconds * 1000L)), fontSize = 11.sp, color = ink.copy(alpha = 0.6f))
            Spacer(Modifier.weight(1f))
            Text(fmtTime(vm.durMs), fontSize = 11.sp, color = ink.copy(alpha = 0.6f))
        }
    }
}

/** Seek + previous / play / next for the full-screen lyrics (when the player is squished away). Minimal: no borders, no extra buttons. */
@Composable private fun FocusBar(vm: PlayerVM, modifier: Modifier) {
    val lens = LocalLens.current
    Column(
        modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
            .then(if (lens) Modifier.clip(RoundedCornerShape(26.dp)).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.045f))
                  else Modifier.softGlass(RoundedCornerShape(30.dp)))
            .padding(horizontal = 20.dp, vertical = 8.dp)
    ) {
        MinimalSeek(vm)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            FocusTransportButton(Icons.Default.SkipPrevious, "Previous", 30.dp, 46.dp, lens) { vm.prev() }
            Spacer(Modifier.width(22.dp))
            if (lens) {
                Box(Modifier.size(52.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f))
                    .clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) { vm.toggle() },
                    contentAlignment = Alignment.Center) {
                    PlayPauseIcon(vm.playing, Modifier.size(32.dp), MaterialTheme.colorScheme.onSurface)
                }
            } else IconButton({ vm.toggle() }, Modifier.size(56.dp).pressScale()) {
                PlayPauseIcon(vm.playing, Modifier.size(40.dp), LocalContentColor.current)
            }
            Spacer(Modifier.width(22.dp))
            FocusTransportButton(Icons.Default.SkipNext, "Next", 30.dp, 46.dp, lens) { vm.next() }
        }
    }
}

@Composable private fun FocusTransportButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector, description: String,
    iconSize: Dp, buttonSize: Dp, minimal: Boolean, onClick: () -> Unit
) {
    if (minimal) {
        Box(Modifier.size(buttonSize).clip(CircleShape)
            .clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, onClick = onClick),
            contentAlignment = Alignment.Center) {
            Icon(icon, description, Modifier.size(iconSize), tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.82f))
        }
    } else IconButton(onClick, Modifier.size(buttonSize).pressScale()) {
        Icon(icon, description, Modifier.size(iconSize))
    }
}

@Composable fun LyricsStatus(msg: String, vm: PlayerVM?) {
    Column(Modifier.fillMaxSize().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(msg, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f))
        if (vm != null) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton({ vm.searchOnlineLyrics() }) { Icon(Icons.Default.CloudDownload, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Fetch online") }
            TextButton({ vm.openEditor() }) { Icon(Icons.Default.Edit, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Edit lyrics") }
        }
    }
}

fun currentIndex(lines: List<LyricLine>, pos: Long): Int {
    var r = 0
    val t = pos + 250
    for (i in lines.indices) { if (lines[i].timeMs <= t) r = i else break }
    return r
}

/** A plain text tab with an accent underline that grows in when selected. No pill, no box. */
@Composable private fun TextTab(label: String, selected: Boolean, maxLines: Int = Int.MAX_VALUE, onClick: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    val on by androidx.compose.animation.core.animateFloatAsState(if (selected) 1f else 0f, tween(200), label = "textTab")
    Text(
        label, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.42f + 0.58f * on),
        modifier = Modifier.clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp).drawBehind {
            val w = size.width * 0.46f * on
            drawRoundRect(accent, Offset((size.width - w) / 2f, size.height - 4.dp.toPx()), androidx.compose.ui.geometry.Size(w, 3.dp.toPx()), CornerRadius(2.dp.toPx()))
        }
    )
}

@Composable fun LyricsPeek(vm: PlayerVM, l: Lyrics) {
    val bright = MaterialTheme.colorScheme.onSurface
    val dim = bright.copy(alpha = 0.45f)
    val x by rememberExtra()
    val idx by remember(l) { derivedStateOf { currentIndex(l.lines, vm.posMs) } }
    Row(
        Modifier.fillMaxSize().padding(start = 20.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
            if (!l.synced) {
                val preview = remember(l) { l.lines.asSequence().map { it.text.trim() }.filter { it.isNotEmpty() }.take(2).toList() }
                Column(horizontalAlignment = Alignment.Start, verticalArrangement = Arrangement.Center) {
                    Text(preview.getOrNull(0) ?: "Lyrics available · tap to read", fontSize = 14.sp,
                        lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    preview.getOrNull(1)?.let {
                        Text(it, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, color = dim)
                    }
                }
            } else {
                AnimatedContent(
                    targetState = idx,
                    transitionSpec = { (slideInVertically(tween(260)) { it / 3 } + fadeIn(tween(220))) togetherWith (slideOutVertically(tween(180)) { -it / 3 } + fadeOut(tween(140))) },
                    label = "peekLine"
                ) { i ->
                    // a long line is cut into 2 (or 3) short lines; a short one keeps the next line dimmed underneath
                    val cur = l.lines.getOrNull(i)?.text?.ifBlank { "♪" } ?: "♪"
                    val parts = LyricSplit.split(cur, x.lyricParts, 30)
                    val big = if (parts.size >= 3) 15.sp else 18.sp
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.Center) {
                        parts.forEach { part ->
                            Text(part, fontSize = big, lineHeight = if (parts.size >= 3) 18.sp else 22.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, color = bright)
                        }
                        if (parts.size <= 1) l.lines.getOrNull(i + 1)?.text?.takeIf { it.isNotBlank() }?.let {
                            Text(it, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, color = dim)
                        }
                    }
                }
            }
        }
    }
}

@Composable fun UpNextList(vm: PlayerVM, modifier: Modifier = Modifier) {
    val now = vm.now
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
    LazyColumn(modifier.springBounce(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 160.dp)) {
        if (now != null) {
            item {
              Column {
                Text("PLAYING NOW", fontSize = 11.sp, letterSpacing = 1.2.sp, color = dim, modifier = Modifier.padding(start = 8.dp, bottom = 4.dp))
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)).padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Thumb(vm, now.mediaId, Modifier.size(44.dp), artist = now.artist, album = now.album, label = now.album.ifBlank { now.title }, small = true)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(now.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(now.artist, fontSize = 12.sp, color = dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Text(if (vm.upNext.isEmpty()) "NOTHING ELSE IN THE QUEUE" else "UP NEXT · ${vm.upNext.size}", fontSize = 11.sp, letterSpacing = 1.2.sp, color = dim,
                    modifier = Modifier.padding(start = 8.dp, top = 12.dp, bottom = 4.dp))
              }
            }
        }
        itemsIndexed(vm.upNext, key = { _, q -> q.index }) { _, q ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { vm.playQueueIndex(q.index) }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Thumb(vm, q.mediaId, Modifier.size(44.dp), artist = q.artist, album = q.album, label = q.album.ifBlank { q.title }, small = true)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(q.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                    Text(q.artist, fontSize = 12.sp, color = dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton({ vm.removeFromQueue(q.index) }, Modifier.size(36.dp)) { Icon(Icons.Default.Close, "Remove", Modifier.size(18.dp), tint = dim) }
            }
        }
    }
}
