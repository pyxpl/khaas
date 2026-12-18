package com.khaas.player.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import kotlinx.coroutines.withContext
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.delay
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.khaas.player.settings.Prefs
import com.khaas.player.playback.PlaybackCmd
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.roundToInt

/**
 * iPod Classic body and click-wheel palette. The LCD palette is deliberately independent from the
 * app theme: a real iPod's back-lit screen stays white in both the silver and black chassis.
 */
@Immutable private class IpodPalette(
    val bg: Color, val fg: Color, val dim: Color, val faint: Color, val track: Color, val line: Color, val wheel: Color,
    val titleTop: Color, val titleBottom: Color, val rule: Color,
    val selTop: Color, val selBottom: Color, val selText: Color,
    val progTop: Color, val progBottom: Color, val fillTop: Color, val fillBottom: Color, val progEdge: Color,
    val stick: Color, val stickAccent: Color
)

/** LCD styles the user can pick (iPod menu > Settings > Screen, or app Settings > Look). */
internal val IPOD_SCREENS = listOf(
    "CLASSIC" to "Classic White", "BLUE" to "Blue Backlight", "NIGHT" to "Night",
    "GREEN" to "Retro Green", "AMBER" to "Amber"
)

private fun lcdPalette(style: String = "CLASSIC") = when (style) {
    "BLUE" -> IpodPalette(
        bg = Color(0xFFBFE3F7), fg = Color(0xFF06243D), dim = Color(0xFF1D4A6E), faint = Color(0xFF3F6E93),
        track = Color(0x22000000), line = Color(0xFF8DB9D6), wheel = Color(0xFFA9D4EE),
        titleTop = Color(0xFFE6F5FD), titleBottom = Color(0xFF86BBDD), rule = Color(0xFF3F7BA6),
        selTop = Color(0xFF2F78C4), selBottom = Color(0xFF0B3D7A), selText = Color.White,
        progTop = Color(0xFF9CC7E3), progBottom = Color(0xFFE2F3FC), fillTop = Color(0xFF3F8DD8), fillBottom = Color(0xFF0F4C9A),
        progEdge = Color(0xFF3F7BA6), stick = Color(0xFF3F7BA6).copy(alpha = 0.5f), stickAccent = Color(0xFF1D4A6E)
    )
    "NIGHT" -> IpodPalette(
        bg = Color(0xFF0B0D12), fg = Color(0xFFF2F4F8), dim = Color(0xFFB4BAC6), faint = Color(0xFF7E8594),
        track = Color(0x33FFFFFF), line = Color(0xFF2B303B), wheel = Color(0xFF1B1F28),
        titleTop = Color(0xFF3A404C), titleBottom = Color(0xFF1A1E27), rule = Color(0xFF4A505C),
        selTop = Color(0xFF3D8EF0), selBottom = Color(0xFF1752B5), selText = Color.White,
        progTop = Color(0xFF1A1E27), progBottom = Color(0xFF2E3440), fillTop = Color(0xFF5AA5F5), fillBottom = Color(0xFF1F63C6),
        progEdge = Color(0xFF59606E), stick = Color(0xFF8A93A6).copy(alpha = 0.5f), stickAccent = Color(0xFFB4BAC6)
    )
    "GREEN" -> IpodPalette(
        bg = Color(0xFFC5DE9A), fg = Color(0xFF1B2A0E), dim = Color(0xFF3A5223), faint = Color(0xFF5C7740),
        track = Color(0x22000000), line = Color(0xFF93AE68), wheel = Color(0xFFB4CE88),
        titleTop = Color(0xFFDDEDBC), titleBottom = Color(0xFF9FBC72), rule = Color(0xFF4C6A2E),
        selTop = Color(0xFF3E5E26), selBottom = Color(0xFF1F3612), selText = Color(0xFFE6F2C8),
        progTop = Color(0xFF9FBC72), progBottom = Color(0xFFDDEDBC), fillTop = Color(0xFF4C6A2E), fillBottom = Color(0xFF1F3612),
        progEdge = Color(0xFF3A5223), stick = Color(0xFF4C6A2E).copy(alpha = 0.55f), stickAccent = Color(0xFF3A5223)
    )
    "AMBER" -> IpodPalette(
        bg = Color(0xFFF6E6C4), fg = Color(0xFF2E1F0B), dim = Color(0xFF5B4326), faint = Color(0xFF86694A),
        track = Color(0x22000000), line = Color(0xFFD3B988), wheel = Color(0xFFEBD6A8),
        titleTop = Color(0xFFFBF1DA), titleBottom = Color(0xFFD9BE88), rule = Color(0xFF9A7B45),
        selTop = Color(0xFFE8A233), selBottom = Color(0xFFC27414), selText = Color.White,
        progTop = Color(0xFFD9BE88), progBottom = Color(0xFFFBF1DA), fillTop = Color(0xFFF0B24A), fillBottom = Color(0xFFC27414),
        progEdge = Color(0xFF9A7B45), stick = Color(0xFF9A7B45).copy(alpha = 0.55f), stickAccent = Color(0xFF5B4326)
    )
    else -> IpodPalette(
        bg = Color.White, fg = Color(0xFF111111), dim = Color(0xFF4A4D55), faint = Color(0xFF7A7E88),
        track = Color(0x1F000000), line = Color(0xFFC4C8D0), wheel = Color(0xFFF0F1F4),
        titleTop = Color(0xFFFDFDFE), titleBottom = Color(0xFFC6CBD5), rule = Color(0xFF7F8591),
        selTop = Color(0xFF63B0F2), selBottom = Color(0xFF1B68C8), selText = Color.White,
        progTop = Color(0xFFE5E7EB), progBottom = Color.White, fillTop = Color(0xFF83B9F2), fillBottom = Color(0xFF2467C4),
        progEdge = Color(0xFF707782), stick = Color(0xFF8A8F99).copy(alpha = 0.55f), stickAccent = Color(0xFF6A6F79)
    )
}

/** Colour of the little dot shown next to a screen style in the iPod menu. */
internal fun ipodScreenSwatch(style: String): Color = lcdPalette(style).bg

@Immutable private class IpodBody(
    val faceTop: Color, val faceBottom: Color, val edge: Color, val shine: Color,
    val wheelTop: Color, val wheelBottom: Color, val wheelEdge: Color, val label: Color,
    val buttonTop: Color, val buttonBottom: Color, val buttonEdge: Color,
    val light: Boolean = true
)

/** Skins the user can pick (iPod menu > Settings > Skin, the round skin key on the iPod, or app Settings > Look). */
internal val IPOD_SKINS = listOf("AUTO" to "Auto", "SILVER" to "Silver", "BLACK" to "Space Black") + IPOD_ART_SKIN_LIST + listOf("CUSTOM" to "My Picture")

/** Skins that are only offered once the user has picked a picture. */
internal fun ipodSkinChoices(customReady: Boolean) = IPOD_SKINS.filter { it.first != "CUSTOM" || customReady }

/** Old saved colours (Pink, U2 ...) no longer exist: they fall back to Auto instead of showing a broken skin. */
internal fun normSkin(skin: String) = if (IPOD_SKINS.any { it.first == skin }) skin else "AUTO"

internal fun ipodSkinSwatch(skin: String): Color = when (skin) {
    "AUTO" -> Color(0xFF9FA3AB)
    "CUSTOM" -> Color(0xFF8E8E93)
    else -> ipodArtSwatch(skin) ?: ipodBody(skin, false).let { androidx.compose.ui.graphics.lerp(it.faceTop, it.faceBottom, 0.5f) }
}

private fun tinted(
    faceTop: Long, faceBottom: Long, edge: Long, shine: Float,
    wheelTop: Long, wheelBottom: Long, wheelEdge: Long, label: Long,
    buttonTop: Long, buttonBottom: Long, buttonEdge: Long, light: Boolean = true
) = IpodBody(
    Color(faceTop), Color(faceBottom), Color(edge), Color.White.copy(alpha = shine),
    Color(wheelTop), Color(wheelBottom), Color(wheelEdge), Color(label),
    Color(buttonTop), Color(buttonBottom), Color(buttonEdge), light
)

private fun ipodBody(skin: String, appDark: Boolean): IpodBody = when (if (skin == "AUTO") (if (appDark) "BLACK" else "SILVER") else skin) {
    "BLACK" -> tinted(
        0xFF303033, 0xFF111113, 0xFF505055, 0.11f, 0xFF242426, 0xFF111113, 0xFF09090A, 0xFFE0E0E3,
        0xFF303034, 0xFF171719, 0xFF080809, light = false
    )
    "SILVER" -> tinted(
        0xFFF6F7F8, 0xFFCACDD2, 0xFF969AA2, 0.72f, 0xFFFFFFFF, 0xFFE4E6E9, 0xFFB3B6BD, 0xFF777B83,
        0xFFF0F1F3, 0xFFD1D3D8, 0xFFADB1B8
    )
    // Cover-art and own-picture skins: the picture IS the body, so the wheel and keys are smoked glass with white marks.
    else -> tinted(
        0xFF16161A, 0xFF050506, 0xFF000000, 0f, 0x73000000, 0xA6000000, 0x59FFFFFF, 0xFFFFFFFF,
        0x40FFFFFF, 0x73000000, 0x66FFFFFF, light = false
    )
}

/** Dark status/navigation-bar icons on a light body, light icons on a dark one, restored when the iPod closes. */
@Composable private fun IpodSystemBars(lightBody: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, lightBody) {
        var host = view.context
        while (host is android.content.ContextWrapper && host !is android.app.Activity) host = host.baseContext
        val window = (host as? android.app.Activity)?.window
        if (window == null) onDispose { } else {
            val ctrl = androidx.core.view.WindowCompat.getInsetsController(window, view)
            val oldStatus = ctrl.isAppearanceLightStatusBars
            val oldNav = ctrl.isAppearanceLightNavigationBars
            ctrl.isAppearanceLightStatusBars = lightBody
            ctrl.isAppearanceLightNavigationBars = lightBody
            onDispose {
                ctrl.isAppearanceLightStatusBars = oldStatus
                ctrl.isAppearanceLightNavigationBars = oldNav
            }
        }
    }
}

@Composable fun IpodPlayer(vm: PlayerVM, now: Now, p: Prefs, onClose: () -> Unit) {
    val dark = LocalDark.current
    val skin = normSkin(p.ipodSkin)
    val body = remember(dark, skin) { ipodBody(skin, dark) }
    val ctx = LocalContext.current
    var toast by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(toast) { if (toast != null) { delay(1400); toast = null } }
    // "My Picture": any image from the phone becomes the iPod's body; the permission is kept so it survives a restart.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            vm.update { it.copy(ipodSkin = "CUSTOM", ipodSkinUri = uri.toString()) }
        }
    }
    // The round skin key on the iPod: next skin, with its name shown for a moment.
    val cycleSkin: () -> Unit = {
        val order = ipodSkinChoices(p.ipodSkinUri != null).map { it.first }
        val next = order[(order.indexOf(skin) + 1) % order.size]
        toast = IPOD_SKINS.first { it.first == next }.second
        vm.update { it.copy(ipodSkin = next) }
    }
    var lyricsMode by rememberSaveable { mutableStateOf(false) }
    var queueMode by rememberSaveable { mutableStateOf(false) }
    var hold by rememberSaveable { mutableStateOf(false) }
    val nav = remember { IpodNav() }
    nav.onQueue = { nav.clear(); queueMode = true; lyricsMode = false }
    nav.onLyrics = { nav.clear(); queueMode = false; lyricsMode = true }
    nav.onClose = onClose
    nav.onHold = { hold = !hold }
    nav.onPickImage = { picker.launch(arrayOf("image/*")) }
    LaunchedEffect(vm.pendingNotificationAction) {
        if (vm.pendingNotificationAction == PlaybackCmd.NOTIF_UP_NEXT) {
            queueMode = true
            lyricsMode = false
            vm.consumeNotificationAction()
        }
    }

    IpodSystemBars(body.light)

    // The whole phone IS the iPod: the body colour runs edge to edge (behind the status and navigation bars), no outer gap.
    Box(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(body.faceTop, body.faceBottom)))
            .then(if (isArtSkin(skin)) Modifier.ipodSkinArt(skin) else Modifier)     // drawn once into a bitmap, free while music plays
            .drawBehind {
                // Subtle metal sheen, confined to the upper face (plain bodies only: art skins have their own light).
                if (body.shine.alpha > 0f) drawRect(Brush.verticalGradient(listOf(body.shine, Color.Transparent), 0f, size.height * 0.34f))
            }
    ) {
        if (skin == "CUSTOM") IpodCustomSkin(p.ipodSkinUri)
        BoxWithConstraints(
            Modifier.fillMaxSize()
                .then(if (p.hideStatusBar) Modifier else Modifier.statusBarsPadding())
                .navigationBarsPadding()
                .padding(horizontal = 10.dp, vertical = 10.dp)
        ) {
            val boxW = maxWidth
            val boxH = maxHeight
            val landscape = boxW > boxH * 1.1f
            val bezelShape = RoundedCornerShape(14.dp)

            val screen: @Composable (Modifier) -> Unit = { mod ->
                Box(
                    mod.clip(bezelShape)
                        .background(Color(0xFF050506))
                        .border(1.dp, Color(0xFF2D2D31), bezelShape)
                        .padding(7.dp)
                ) {
                    IpodScreen(
                        vm, now, p, lyricsMode, dark,
                        Modifier.fillMaxSize(), hold,
                        queueMode = queueMode,
                        onQueueModeChange = { queueMode = it; if (it) lyricsMode = false },
                        nav = nav
                    )
                }
            }
            val wheel: @Composable (Dp) -> Unit = { diameter ->
              Box(Modifier.size(diameter)) {
                ClickWheel(
                    vm, dark, diameter, skin,
                    // MENU = back, like the real thing: Now Playing -> main menu -> ... ; Lyrics / Up Next -> Now Playing
                    onMenu = {
                        when {
                            nav.stack.isNotEmpty() -> nav.pop()
                            lyricsMode || queueMode -> { lyricsMode = false; queueMode = false }
                            else -> nav.push(IpodList("main", "iPod"))
                        }
                    },
                    locked = hold, onHold = { hold = !hold },
                    // in a menu the ring moves the highlight; everywhere else it scrubs the song
                    onScroll = if (nav.stack.isNotEmpty()) ({ d: Int -> nav.step(d) }) else null
                ) {
                    when {
                        nav.stack.isNotEmpty() -> nav.select()
                        queueMode -> queueMode = false
                        else -> lyricsMode = !lyricsMode
                    }
                }
                // Two round keys in the top corners of the wheel: the coffee cup (keep the screen awake; glows red like a lit key)
                // on the left, and the skin key on the right (tap = next skin).
                val key = (diameter * 0.16f).coerceAtLeast(34.dp)
                IpodSideKey(Modifier.align(Alignment.TopStart), key, body, p.keepScreenAwake, Icons.Default.Coffee, "Keep screen on", !hold) {
                    vm.update { it.copy(keepScreenAwake = !it.keepScreenAwake) }
                }
                IpodSideKey(Modifier.align(Alignment.TopEnd), key, body, false, Icons.Default.Palette, "Next skin", !hold, cycleSkin)
              }
            }

            if (landscape) {
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    screen(Modifier.weight(1f).fillMaxHeight())
                    Spacer(Modifier.width(14.dp))
                    wheel(minOf(boxH * 0.94f, boxW * 0.42f))
                }
            } else {
                // The LCD takes every pixel the wheel does not need, so tall phones get a tall screen and no empty strip.
                val wheelSize = minOf(boxW * 0.82f, boxH * 0.41f)
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    screen(Modifier.weight(1f).fillMaxWidth())
                    Spacer(Modifier.height(boxH * 0.025f))
                    wheel(wheelSize)
                    Spacer(Modifier.height(boxH * 0.012f))
                }
            }
        }
        toast?.let { name ->
            Text(
                name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 18.dp)
                    .clip(RoundedCornerShape(50)).background(Color(0xB3000000)).padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
    }
}

/**
 * A round key with an icon. When [lit] it glows red as if a light were behind it: the icon turns red, a soft red light
 * fills the key and spills a little past its edge.
 */
@Composable private fun IpodSideKey(
    modifier: Modifier, size: Dp, body: IpodBody, lit: Boolean, icon: ImageVector, description: String, enabled: Boolean, onClick: () -> Unit
) {
    val glow by animateFloatAsState(if (lit) 1f else 0f, tween(220), label = "keyLight")
    val red = Color(0xFFFF3B30)
    Box(
        modifier.size(size)
            .drawBehind {
                if (glow > 0.01f) {
                    val r = this.size.minDimension * 0.95f
                    drawCircle(Brush.radialGradient(listOf(red.copy(alpha = 0.55f * glow), Color.Transparent), center = center, radius = r), r, center)
                }
            }
            .clip(CircleShape)
            .background(Brush.verticalGradient(listOf(body.buttonTop, body.buttonBottom)))
            .border(1.dp, androidx.compose.ui.graphics.lerp(body.buttonEdge, red, glow), CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (glow > 0.01f) {
            Box(Modifier.matchParentSize().background(Brush.radialGradient(listOf(red.copy(alpha = 0.7f * glow), Color(0xFFB3150E).copy(alpha = 0.30f * glow), Color.Transparent))))
        }
        Icon(icon, description, Modifier.size(size * 0.52f), tint = androidx.compose.ui.graphics.lerp(body.label, red, glow))
    }
}

/** The user's own picture as the iPod body: scaled to cover the screen, darkened toward the bottom so the wheel stays readable. */
@Composable private fun IpodCustomSkin(uri: String?) {
    val ctx = LocalContext.current
    val safeUri = remember(uri) { com.khaas.player.data.UriGuard.restoredSkinUri(uri) }
    val picture by produceState<ImageBitmap?>(null, safeUri) {
        value = if (safeUri == null) null else withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val src = android.graphics.ImageDecoder.createSource(ctx.contentResolver, android.net.Uri.parse(safeUri))
                android.graphics.ImageDecoder.decodeBitmap(src) { dec, info, _ ->
                    dec.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
                    val big = maxOf(info.size.width, info.size.height)
                    if (big > 1800) dec.setTargetSampleSize(big / 1800 + 1)
                }.asImageBitmap()
            }.getOrNull()
        }
    }
    picture?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.40f to Color.Transparent, 1f to Color(0xCC000000))))
}

/** The iPod's back-lit 4:3 LCD. It stays paper-white independently of the phone's dark/light theme. */
@Composable internal fun IpodScreen(
    vm: PlayerVM, now: Now, p: Prefs, lyricsMode: Boolean, dark: Boolean,
    modifier: Modifier, hold: Boolean = false, queueMode: Boolean = false,
    onQueueModeChange: (Boolean) -> Unit = {}, nav: IpodNav? = null
) {
    val c = remember(p.ipodScreen) { lcdPalette(p.ipodScreen) }
    val favs by vm.favIds.collectAsState()
    val fav = now.mediaId in favs
    var mode by rememberSaveable(now.mediaId) { mutableIntStateOf(0) }

    BoxWithConstraints(modifier.clip(RoundedCornerShape(3.dp)).background(c.bg)) {
        val unit = maxWidth.value / 320f
        fun dp(value: Float) = (value * unit).dp
        fun sp(value: Float) = (value * unit).sp

        // Menus (Music, Artists, Albums, Songs, Playlists, Settings ...): the wheel moves the blue highlight.
        val page = nav?.stack?.lastOrNull()
        if (nav != null && page != null) {
            IpodMenuView(vm, now, c, unit, nav, page)
            return@BoxWithConstraints
        }

        // Stick figures stay on the Now Playing screen only; lyrics use the whole LCD without a duplicate scene.
        if (!lyricsMode && vm.stickOn && !p.powerSaver && vm.sceneVisible) {
            IpodStick(
                vm, now, p, c, false,
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.30f)
            )
        }

        // Lyrics screen: ONLY the words. No title bar, no buttons, no tabs, no progress bar (the centre button returns).
        if (lyricsMode && !queueMode) {
            IpodLyricsOnly(vm, now, p, c, unit)
            return@BoxWithConstraints
        }

        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().height(dp(28f))
                    .background(Brush.verticalGradient(listOf(c.titleTop, c.titleBottom)))
                    .padding(horizontal = dp(8f)),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    if (vm.playing) Icons.Default.PlayArrow else Icons.Default.Pause,
                    null, Modifier.size(dp(15f)), tint = c.fg
                )
                Text(
                    when { queueMode -> "Up Next"; lyricsMode -> "Lyrics"; else -> "Now Playing" },
                    color = c.fg, fontSize = sp(15f), fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                // Borderless tap targets are larger than the glyphs, while the original LCD colours stay unchanged.
                Box(Modifier.size(dp(23f)).clickable(enabled = !hold) { onQueueModeChange(!queueMode) }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.QueueMusic, if (queueMode) "Return to player" else "Up next", Modifier.size(dp(15f)), tint = c.fg)
                }
                Box(Modifier.size(dp(23f)).clickable(enabled = !hold) { vm.searchOnlineLyrics() }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.CloudDownload, "Download lyrics", Modifier.size(dp(15f)), tint = c.fg)
                }
                Box(Modifier.size(dp(23f)).clickable(enabled = !hold) { vm.openEditor() }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Edit, "Edit lyrics", Modifier.size(dp(15f)), tint = c.fg)
                }
                Spacer(Modifier.width(dp(6f)))
                if (vm.shuffle) {
                    Icon(Icons.Default.Shuffle, "Shuffle on", Modifier.size(dp(13f)), tint = c.fg)
                    Spacer(Modifier.width(dp(5f)))
                }
                if (vm.repeat != 0) {
                    Icon(
                        if (vm.repeat == 1) Icons.Default.RepeatOne else Icons.Default.Repeat,
                        "Repeat on", Modifier.size(dp(13f)), tint = c.fg
                    )
                    Spacer(Modifier.width(dp(5f)))
                }
                if (hold) {
                    Icon(Icons.Default.Lock, "Buttons locked", Modifier.size(dp(13f)), tint = c.fg)
                    Spacer(Modifier.width(dp(5f)))
                }
                Icon(
                    if (fav) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    if (fav) "Remove from favourites" else "Add to favourites",
                    Modifier.size(dp(14f)).clickable(enabled = !hold) { vm.toggleFav(now.mediaId) }, tint = c.fg
                )
                Spacer(Modifier.width(dp(6f)))
                IpodBatteryBadge(c, unit)
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.rule))

            if (queueMode) {
                IpodUpNextList(vm, now, c, Modifier.weight(1f).fillMaxWidth(), unit)
            } else {
                BoxWithConstraints(
                    Modifier.weight(1f).fillMaxWidth().padding(horizontal = dp(8f), vertical = dp(6f))
                ) {
                    val tall = maxHeight > maxWidth * 0.8f
                    if (tall) {
                        // Portrait LCD: big cover on top, the song details centred underneath.
                        val artSide = minOf(maxWidth * 0.92f, maxHeight * 0.66f)
                        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            IpodArt(now, artSide, c, mode, vm, vm.playing, hold) { mode = (mode + 1) % 4 }
                            Spacer(Modifier.height(dp(10f)))
                            IpodTrackText(vm, now, p, c, hold, unit, true, Modifier.fillMaxWidth())
                        }
                    } else {
                        val artSide = minOf(maxHeight, maxWidth * 0.50f)
                        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                            IpodArt(now, artSide, c, mode, vm, vm.playing, hold) { mode = (mode + 1) % 4 }
                            Spacer(Modifier.width(dp(10f)))
                            IpodTrackText(vm, now, p, c, hold, unit, false, Modifier.weight(1f))
                        }
                    }
                }
            }
            IpodProgress(vm, c, unit)
        }
    }
}

/** Title / artist / album / format (+ cover picker) of the Now Playing screen. */
@Composable private fun IpodTrackText(
    vm: PlayerVM, now: Now, p: Prefs, c: IpodPalette, hold: Boolean, unit: Float, center: Boolean, modifier: Modifier
) {
    val align = if (center) TextAlign.Center else TextAlign.Start
    Column(
        modifier,
        horizontalAlignment = if (center) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            now.title, color = c.fg, fontWeight = FontWeight.Bold, textAlign = align,
            fontSize = (16f * unit).sp, maxLines = 2, overflow = TextOverflow.Ellipsis
        )
        Text(now.artist, color = c.dim, fontSize = (14f * unit).sp, textAlign = align, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(now.album, color = c.faint, fontSize = (11f * unit).sp, textAlign = align, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (now.format.isNotBlank()) {
            Text(now.format, color = c.faint, fontSize = (9f * unit).sp, textAlign = align, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (p.onlineArt && now.artChoices.size > 1) IpodCoverPicker(vm, now, c, hold)
    }
}

/** The iPod's lyrics screen: nothing but the scrolling lyric lines, black on the white LCD, filling the whole screen. */
@Composable private fun IpodLyricsOnly(vm: PlayerVM, now: Now, p: Prefs, c: IpodPalette, unit: Float) {
    Box(Modifier.fillMaxSize()) {
        when (val l = now.lyrics) {
            is LyricsUi.Ready -> key(now.mediaId, l.options.shown) {
                SyncedLyrics(
                    vm, l.lyrics, anim = p.lyricsAnim, blurFar = false, modifier = Modifier.fillMaxSize(),
                    center = true, anchor = 0.38f, bottomPad = (70f * unit).dp, fill = c.fg,
                    scale = (0.72f * unit).coerceAtLeast(0.45f)
                )
            }
            else -> Text(
                if (now.lyrics == LyricsUi.Loading) "…" else "No lyrics",
                color = c.faint, fontSize = (13f * unit).sp, modifier = Modifier.align(Alignment.Center)
            )
        }
    }
}

/** Compact, lazy queue view sized for the iPod LCD. The same tap/remove actions as the main Up next list are retained. */
@Composable private fun IpodUpNextList(vm: PlayerVM, now: Now, c: IpodPalette, modifier: Modifier, unit: Float) {
    fun dp(v: Float) = (v * unit).dp
    fun sp(v: Float) = (v * unit).sp
    val dim = c.dim
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = dp(8f), vertical = dp(4f))
    ) {
        item {
            Text("PLAYING NOW", color = dim, fontSize = sp(9f), fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
            Row(Modifier.fillMaxWidth().padding(top = dp(3f), bottom = dp(7f)), verticalAlignment = Alignment.CenterVertically) {
                Thumb(vm, now.mediaId, Modifier.size(dp(30f)), artist = now.artist, album = now.album, label = now.title, small = true)
                Spacer(Modifier.width(dp(7f)))
                Column(Modifier.weight(1f)) {
                    Text(now.title, color = c.fg, fontSize = sp(10f), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(now.artist, color = dim, fontSize = sp(9f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Text("UP NEXT · ${vm.upNext.size}", color = dim, fontSize = sp(9f), fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
        }
        if (vm.upNext.isEmpty()) {
            item { Text("Nothing else in the queue", color = dim, fontSize = sp(10f), modifier = Modifier.padding(top = dp(9f))) }
        } else {
            itemsIndexed(vm.upNext, key = { _, item -> item.index }) { _, item ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = dp(34f)).clip(RoundedCornerShape(dp(5f)))
                        .clickable { vm.playQueueIndex(item.index) }.padding(vertical = dp(2f)),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Thumb(vm, item.mediaId, Modifier.size(dp(27f)), label = item.title, small = true)
                    Spacer(Modifier.width(dp(6f)))
                    Column(Modifier.weight(1f)) {
                        Text(item.title, color = c.fg, fontSize = sp(10f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(item.artist, color = dim, fontSize = sp(8.5f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = { vm.removeFromQueue(item.index) }, modifier = Modifier.size(dp(26f))) {
                        Icon(Icons.Default.Close, "Remove from queue", tint = dim, modifier = Modifier.size(dp(12f)))
                    }
                }
            }
        }
    }
}

/** Swipe the cover left or right for the next / previous song, like flicking through albums on an iPod. */
private fun Modifier.ipodSwipe(vm: PlayerVM, locked: Boolean): Modifier = pointerInput(locked) {
    var acc = 0f
    detectHorizontalDragGestures(
        onDragStart = { acc = 0f },
        onDragEnd = { if (!locked) { if (acc < -90f) vm.next() else if (acc > 90f) vm.prev() } },
        onDragCancel = { acc = 0f }
    ) { change, dx -> acc += dx; change.consume() }
}

/** The cover. Tap it: it turns into a record that spins while music plays, then into a cassette whose reels turn. */
@Composable private fun IpodCoverPicker(vm: PlayerVM, now: Now, c: IpodPalette, locked: Boolean) {
    Row(
        Modifier.padding(top = 3.dp).clip(RoundedCornerShape(50)).background(c.track).padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = { vm.cycleCover(-1) }, enabled = !locked, modifier = Modifier.size(27.dp)) {
            Icon(Icons.Default.ChevronLeft, "Previous cover", tint = c.fg, modifier = Modifier.size(17.dp))
        }
        Text("${now.artIndex + 1}/${now.artChoices.size}", color = c.dim, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
        IconButton(onClick = { vm.cycleCover(1) }, enabled = !locked, modifier = Modifier.size(27.dp)) {
            Icon(Icons.Default.ChevronRight, "Next cover", tint = c.fg, modifier = Modifier.size(17.dp))
        }
    }
}

@Composable private fun IpodArt(now: Now, side: Dp, c: IpodPalette, mode: Int, vm: PlayerVM, playing: Boolean, locked: Boolean, onTap: () -> Unit) {
    // Keep platter animation state out of composition: layer and Canvas reads invalidate only their own rendering nodes.
    val angle = remember { mutableFloatStateOf(0f) }
    val onScreen = AppState.foreground
    val spinActive = mode != 0 && playing && onScreen && !AppState.reelOpen
    rememberSharedAnimationSubscription(spinActive)
    LaunchedEffect(mode, playing, onScreen, spinActive) {
        if (spinActive) {
            var last = 0L
            SharedAnimationClock.frames.collect { t ->
                if (t == 0L) return@collect
                if (last == 0L) { last = t; return@collect }
                // The platter motion is visually smooth at 30 FPS; don't recompose it at 90 Hz.
                if (t - last >= 33_000_000L) {
                    angle.floatValue = (angle.floatValue + (t - last) / 1_000_000_000f * (if (mode == 2) 140f else 40f)) % 360f
                    last = t
                }
            }
        }
    }
    if (mode == 2) {
        val h = side * 0.66f
        Box(Modifier.size(side, h).clip(RoundedCornerShape(12.dp)).clickable(enabled = !locked, onClick = onTap).ipodSwipe(vm, locked)) {
            Canvas(Modifier.fillMaxSize()) {
                val w = size.width; val hh = size.height
                val angleNow = angle.floatValue
                val corner = CornerRadius(12.dp.toPx())
                drawRoundRect(c.wheel, cornerRadius = corner)
                drawRoundRect(c.line, cornerRadius = corner, style = Stroke(1.5.dp.toPx()))
                // paper label
                drawRoundRect(c.bg, Offset(w * 0.07f, hh * 0.09f), Size(w * 0.86f, hh * 0.42f), CornerRadius(6.dp.toPx()))
                drawRoundRect(c.line, Offset(w * 0.07f, hh * 0.09f), Size(w * 0.86f, hh * 0.42f), CornerRadius(6.dp.toPx()), style = Stroke(1.dp.toPx()))
                // tape window
                val winTL = Offset(w * 0.2f, hh * 0.58f); val winSize = Size(w * 0.6f, hh * 0.28f)
                drawRoundRect(Color.Black.copy(alpha = 0.85f), winTL, winSize, CornerRadius(hh * 0.14f))
                drawRoundRect(c.line, winTL, winSize, CornerRadius(hh * 0.14f), style = Stroke(1.dp.toPx()))
                // the tape moves from the left spool to the right one as the song plays
                val f = (vm.posMs.toFloat() / vm.durMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
                val cy = hh * 0.72f
                val rMax = hh * 0.125f; val rMin = hh * 0.07f
                val reels = listOf(Offset(w * 0.34f, cy) to rMax - (rMax - rMin) * f, Offset(w * 0.66f, cy) to rMin + (rMax - rMin) * f)
                for ((ctr, tape) in reels) {
                    drawCircle(Color.White.copy(alpha = 0.22f), tape, ctr)
                    val hub = hh * 0.055f
                    drawCircle(c.fg.copy(alpha = 0.85f), hub, ctr)
                    for (i in 0 until 6) {
                        val a = Math.toRadians((angleNow + i * 60f).toDouble())
                        drawLine(c.bg, ctr, Offset(ctr.x + (hub * kotlin.math.cos(a)).toFloat(), ctr.y + (hub * kotlin.math.sin(a)).toFloat()), strokeWidth = 1.5.dp.toPx())
                    }
                }
                for (o in listOf(Offset(w * 0.04f, hh * 0.07f), Offset(w * 0.96f, hh * 0.07f), Offset(w * 0.04f, hh * 0.93f), Offset(w * 0.96f, hh * 0.93f))) {
                    drawCircle(c.line, 2.5.dp.toPx(), o)
                }
            }
            Row(
                Modifier.padding(start = side * 0.1f, end = side * 0.1f, top = h * 0.11f).fillMaxWidth().height(h * 0.38f),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ArtBox(now.art, Modifier.size(h * 0.34f), 4.dp)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                    Text(now.title, color = c.fg, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(now.artist, color = c.dim, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    } else if (mode == 3) {
        IpodVinyl(now, side, c, vm, playing, locked, angle, onTap)
    } else {
        val disc = mode == 1
        val shape = if (disc) CircleShape else RoundedCornerShape(12.dp)
        Box(
            Modifier.size(side).graphicsLayer { rotationZ = if (disc) angle.floatValue else 0f }
                
                .shadow(if (disc) 0.dp else 6.dp, shape, clip = false)
                .clip(shape).border(1.dp, c.line, shape).clickable(enabled = !locked, onClick = onTap).ipodSwipe(vm, locked),
            contentAlignment = Alignment.Center
        ) {
            ArtBox(now.art, Modifier.fillMaxSize(), 8.dp)
            if (disc) Box(Modifier.size(side * 0.17f).clip(CircleShape).background(c.bg).border(1.dp, c.line, CircleShape))
        }
    }
}

/**
 * iPod-only "record player": the cover is the label of a spinning record, and a tonearm moves inward as the song progresses.
 * Pause lifts the arm off the record and the record stops; play lowers it again.
 * Fix: lift is clamped to [0,1] because the spring overshoots and a negative value crashed the shadow alpha draw.
 */
@Composable private fun IpodVinyl(now: Now, side: Dp, c: IpodPalette, vm: PlayerVM, playing: Boolean, locked: Boolean, spin: androidx.compose.runtime.State<Float>, onTap: () -> Unit) {
    val liftRaw by animateFloatAsState(if (playing) 0f else 1f, spring(dampingRatio = 0.7f, stiffness = 90f), label = "tonearm")
    val lift = liftRaw.coerceIn(0f, 1f)   // spring overshoots; negative alpha would crash the Canvas draw
    val shape = RoundedCornerShape(12.dp)
    Box(Modifier.size(side).clip(shape).background(c.wheel).border(1.dp, c.line, shape).clickable(enabled = !locked, onClick = onTap).ipodSwipe(vm, locked)) {
        val rec = side * 0.82f
        // the record (only this layer rotates)
        Box(Modifier.align(Alignment.BottomStart).padding(start = side * 0.04f, bottom = side * 0.04f).size(rec).graphicsLayer { rotationZ = spin.value }, contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val r = size.minDimension / 2f
                drawCircle(Color(0xFF0C0C0E), r)
                var g = r * 0.42f
                while (g < r - 2f) { drawCircle(Color.White.copy(alpha = 0.06f), g, style = Stroke(1f)); g += r * 0.045f }
                drawArc(Color.White.copy(alpha = 0.10f), -30f, 40f, true, topLeft = Offset(r * 0.04f, r * 0.04f), size = androidx.compose.ui.geometry.Size(2f * r * 0.96f, 2f * r * 0.96f))
            }
            ArtBox(now.art, Modifier.size(rec * 0.38f).clip(CircleShape), 0.dp)
            Box(Modifier.size(rec * 0.04f).clip(CircleShape).background(c.bg))
        }
        // the tonearm (does not rotate); read position in the draw phase, not composition.
        Canvas(Modifier.fillMaxSize()) {
            val f = (vm.posMs.toFloat() / vm.durMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
            val s = size.width
            val pivot = Offset(s * 0.88f, s * 0.12f)
            val len = s * 0.62f
            val onRecord = 100f + 18f * f
            val deg = onRecord + (80f - onRecord) * lift
            val a = Math.toRadians(deg.toDouble())
            val tip = Offset(pivot.x + len * kotlin.math.cos(a).toFloat(), pivot.y + len * kotlin.math.sin(a).toFloat())
            val tail = Offset(pivot.x - len * 0.16f * kotlin.math.cos(a).toFloat(), pivot.y - len * 0.16f * kotlin.math.sin(a).toFloat())
            val shadowOff = 3f * (1f - lift)
            val shadowAlpha = (0.25f * (1f - lift)).coerceIn(0f, 1f)
            drawLine(Color.Black.copy(alpha = shadowAlpha), Offset(pivot.x + shadowOff, pivot.y + shadowOff), Offset(tip.x + shadowOff, tip.y + shadowOff), 4.dp.toPx(), StrokeCap.Round)
            drawLine(c.fg.copy(alpha = 0.9f), pivot, tip, 3.dp.toPx(), StrokeCap.Round)
            drawLine(c.fg.copy(alpha = 0.9f), pivot, tail, 5.dp.toPx(), StrokeCap.Round)
            drawCircle(c.fg, s * 0.045f, pivot)
            drawCircle(c.bg, s * 0.02f, pivot)
            val hx = kotlin.math.cos(a).toFloat(); val hy = kotlin.math.sin(a).toFloat()
            drawLine(c.fg, tip, Offset(tip.x + hx * s * 0.06f, tip.y + hy * s * 0.06f), 7.dp.toPx(), StrokeCap.Round)
        }
    }
}

/** Isolated so the 200 ms position ticks only recompose this tiny wrapper, never the whole screen. */
@Composable private fun IpodStick(vm: PlayerVM, now: Now, p: Prefs, c: IpodPalette, dark: Boolean, modifier: Modifier) {
    val clock = rememberSceneClock(vm.playing, now.mediaId, p.fps, { vm.posMs }, vm.playing)
    if (vm.sceneVisible) FloorScene(
        vm.stickKind, clock,
        c.stick, c.stickAccent,
        false, modifier, cacheTreeUri = p.animationCacheTreeUri
    )
}

/** Tap or drag to seek. The fill is drawn directly in the draw phase as playback advances. */
@Composable private fun IpodProgress(vm: PlayerVM, c: IpodPalette, unit: Float) {
    var drag by remember { mutableStateOf<Float?>(null) }
    val positionMs by remember {
        derivedStateOf { drag?.let { (it * vm.durMs).toLong() } ?: vm.posMs }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = (12f * unit).dp, vertical = (3f * unit).dp)) {
        Box(
            Modifier.fillMaxWidth().height((22f * unit).dp)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        var fraction = (down.position.x / size.width).coerceIn(0f, 1f)
                        drag = fraction
                        horizontalDrag(down.id) { change ->
                            fraction = (change.position.x / size.width).coerceIn(0f, 1f)
                            drag = fraction
                            change.consume()
                        }
                        vm.seek((fraction * vm.durMs).toLong())
                        drag = null
                    }
                }
                .drawBehind {
                    val fraction = (drag ?: (vm.posMs.toFloat() / vm.durMs.coerceAtLeast(1L)))
                        .coerceIn(0f, 1f)
                    val thickness = 10.dp.toPx() * unit
                    val y = (size.height - thickness) / 2f
                    val radius = CornerRadius(thickness / 2f)
                    drawRoundRect(
                        Brush.verticalGradient(listOf(c.progTop, c.progBottom), y, y + thickness),
                        Offset(0f, y), Size(size.width, thickness), radius
                    )
                    if (fraction > 0f) {
                        val fillWidth = (size.width * fraction).coerceAtLeast(thickness).coerceAtMost(size.width)
                        drawRoundRect(
                            Brush.verticalGradient(listOf(c.fillTop, c.fillBottom), y, y + thickness),
                            Offset(0f, y), Size(fillWidth, thickness), radius
                        )
                        drawRoundRect(
                            Color.White.copy(alpha = 0.42f), Offset(0f, y),
                            Size(fillWidth, thickness * 0.38f), radius
                        )
                    }
                    drawRoundRect(
                        c.progEdge, Offset(0f, y), Size(size.width, thickness), radius,
                        style = Stroke(1.dp.toPx())
                    )
                }
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(fmtTime(positionMs), fontSize = (10f * unit).sp, color = c.fg)
            Text("-" + fmtTime((vm.durMs - positionMs).coerceAtLeast(0L)), fontSize = (10f * unit).sp, color = c.fg)
        }
    }
}

// ---------------------------------------------------------------- real device battery

private data class BatteryInfo(val pct: Int, val charging: Boolean)

private fun readBattery(i: Intent?): BatteryInfo {
    if (i == null) return BatteryInfo(-1, false)
    val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
    val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
    val pct = if (level < 0 || scale <= 0) -1 else (level * 100f / scale).roundToInt().coerceIn(0, 100)
    val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
    return BatteryInfo(pct, charging)
}

/** The phone's battery. ACTION_BATTERY_CHANGED is sticky, so the first value is instant; it needs no permission. */
@Composable private fun rememberBattery(): State<BatteryInfo> {
    val ctx = LocalContext.current.applicationContext
    val state = remember { mutableStateOf(readBattery(ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)))) }
    DisposableEffect(ctx) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) { state.value = readBattery(intent) }
        }
        ctx.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), Context.RECEIVER_NOT_EXPORTED)
        onDispose { runCatching { ctx.unregisterReceiver(receiver) } }
    }
    return state
}

@Composable private fun IpodBatteryBadge(c: IpodPalette, unit: Float = 1f) {
    val battery by rememberBattery()
    if (battery.pct < 0) return
    val low = battery.pct <= 15 && !battery.charging
    val fill = when {
        battery.charging -> Color(0xFF30A94D)
        low -> Color(0xFFD8322A)
        else -> Color(0xFF48A94A)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (battery.charging) {
            Icon(Icons.Default.Bolt, "Charging", Modifier.size((12f * unit).dp), tint = fill)
        }
        Canvas(Modifier.size(width = (25f * unit).dp, height = (12f * unit).dp)) {
            val stroke = 1.dp.toPx()
            val bodyWidth = size.width - 2.dp.toPx()
            val outline = c.fg.copy(alpha = 0.72f)
            drawRoundRect(
                outline, Offset(stroke / 2f, stroke / 2f),
                Size(bodyWidth - stroke, size.height - stroke), CornerRadius(2.dp.toPx()),
                style = Stroke(stroke)
            )
            val inset = 2.dp.toPx()
            val fillWidth = (bodyWidth - inset * 2f) * (battery.pct / 100f)
            if (battery.pct > 0) {
                drawRoundRect(
                    fill, Offset(inset, inset),
                    Size(fillWidth.coerceAtLeast(1.dp.toPx()), size.height - inset * 2f),
                    CornerRadius(1.dp.toPx())
                )
            }
            drawRoundRect(
                outline, Offset(bodyWidth + 0.5.dp.toPx(), size.height * 0.33f),
                Size(1.5.dp.toPx(), size.height * 0.34f), CornerRadius(0.75.dp.toPx())
            )
        }
    }
}

// ---------------------------------------------------------------- click wheel

/**
 * Buttons work like a real iPod; dragging a finger round the ring scrubs the song (one lap = 60 seconds).
 * Hold NEXT / PREVIOUS to skip 15 s, hold MENU for the hold switch (locks everything), hold the centre for shuffle.
 */
@Composable fun ClickWheel(
    vm: PlayerVM, dark: Boolean, diameter: Dp, skin: String = "AUTO", onMenu: () -> Unit,
    locked: Boolean = false, onHold: () -> Unit = {}, onScroll: ((Int) -> Unit)? = null, onCenter: () -> Unit
) {
    val body = remember(dark, skin) { ipodBody(skin, dark) }
    val haptic = LocalHapticFeedback.current
    val scale = diameter.value / 240f

    Box(
        Modifier.size(diameter).clip(CircleShape)
            .background(Brush.verticalGradient(listOf(body.wheelTop, body.wheelBottom)))
            .border(1.dp, body.wheelEdge, CircleShape)
            .pointerInput(locked) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    if (locked) return@awaitEachGesture
                    val centerPoint = Offset(size.width / 2f, size.height / 2f)
                    fun angle(point: Offset): Float = Math.toDegrees(
                        atan2((point.y - centerPoint.y).toDouble(), (point.x - centerPoint.x).toDouble())
                    ).toFloat()
                    var previousAngle = angle(down.position)
                    var pendingMs = 0f
                    drag(down.id) { change ->
                        val currentAngle = angle(change.position)
                        var delta = currentAngle - previousAngle
                        if (delta > 180f) delta -= 360f
                        if (delta < -180f) delta += 360f
                        previousAngle = currentAngle
                        pendingMs += delta / 360f * 60_000f
                        if (abs(pendingMs) >= 1_000f) {
                            vm.seek((vm.posMs + pendingMs.toLong()).coerceIn(0L, vm.durMs.coerceAtLeast(0L)))
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            pendingMs = 0f
                        }
                        change.consume()
                    }
                }
            }
    ) {
        Text(
            "MENU",
            Modifier.align(Alignment.TopCenter)
                .padding(top = diameter * 0.075f)
                .clip(RoundedCornerShape(10.dp))
                .pointerInput(locked) {
                    detectTapGestures(
                        onTap = { if (!locked) onMenu() },
                        onLongPress = {
                            // MENU must remain available while locked so the user can turn Hold off again.
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onHold()
                        }
                    )
                }
                .padding(horizontal = 12.dp, vertical = 6.dp),
            color = body.label, fontWeight = FontWeight.Bold,
            fontSize = (13f * scale).sp, letterSpacing = 0.5.sp
        )
        Icon(
            Icons.Default.SkipPrevious, "Previous",
            Modifier.align(Alignment.CenterStart).padding(start = diameter * 0.06f)
                .size(44.dp).clip(CircleShape)
                .pointerInput(locked) {
                    detectTapGestures(
                        onTap = { if (!locked) vm.prev() },
                        onLongPress = {
                            if (!locked) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                vm.seek((vm.posMs - 15_000L).coerceAtLeast(0L))
                            }
                        }
                    )
                }.padding(8.dp),
            tint = body.label
        )
        Icon(
            Icons.Default.SkipNext, "Next",
            Modifier.align(Alignment.CenterEnd).padding(end = diameter * 0.06f)
                .size(44.dp).clip(CircleShape)
                .pointerInput(locked) {
                    detectTapGestures(
                        onTap = { if (!locked) vm.next() },
                        onLongPress = {
                            if (!locked) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                vm.seek((vm.posMs + 15_000L).coerceAtMost(vm.durMs.coerceAtLeast(0L)))
                            }
                        }
                    )
                }.padding(8.dp),
            tint = body.label
        )
        Icon(
            if (vm.playing) Icons.Default.Pause else Icons.Default.PlayArrow,
            if (vm.playing) "Pause" else "Play",
            Modifier.align(Alignment.BottomCenter).padding(bottom = diameter * 0.06f)
                .size(44.dp).clip(CircleShape)
                .clickable(enabled = !locked) { vm.toggle() }
                .padding(8.dp),
            tint = body.label
        )
        Box(
            Modifier.align(Alignment.Center).size(diameter * 0.37f).clip(CircleShape)
                .background(Brush.verticalGradient(listOf(body.buttonTop, body.buttonBottom)))
                .border(1.dp, body.buttonEdge, CircleShape)
                .pointerInput(locked) {
                    detectTapGestures(
                        onTap = { if (!locked) onCenter() },
                        onLongPress = {
                            if (!locked) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                vm.toggleShuffle()
                            }
                        }
                    )
                }
        )
    }
}

// ---------------------------------------------------------------- iPod menus

/** One menu page. [key]: main | music | artists | albums | songs | playlists | genres | settings | tracks (a song list: kind/name/id as in DetailScreen). */
internal class IpodList(val key: String, val title: String, val kind: Int = -1, val name: String = "", val id: Long = 0L) {
    var sel by mutableIntStateOf(0)
    var rows by mutableStateOf<List<IpodRow>>(emptyList())
}

internal class IpodRow(val label: String, val detail: String? = null, val chevron: Boolean = false, val action: () -> Unit) {
    /** Optional colour dot drawn before the label (used by the Skin and Screen pages). */
    var swatch: Color? = null
}

/** Navigation stack of the iPod menus. Empty = the Now Playing / Lyrics / Up Next screens are showing. */
internal class IpodNav {
    val stack = mutableStateListOf<IpodList>()
    var onQueue: () -> Unit = {}
    var onLyrics: () -> Unit = {}
    var onClose: () -> Unit = {}
    var onHold: () -> Unit = {}
    var onPickImage: () -> Unit = {}
    fun push(page: IpodList) { stack.add(page) }
    fun pop() { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) }
    fun clear() { stack.clear() }
    fun step(d: Int) { stack.lastOrNull()?.let { it.sel = (it.sel + d).coerceIn(0, (it.rows.size - 1).coerceAtLeast(0)) } }
    fun select() { stack.lastOrNull()?.let { it.rows.getOrNull(it.sel)?.action?.invoke() } }
}

private fun sceneChoices() = listOf("AUTO", "NONE", "RANDOM") + StickKind.values().map { it.name }
private fun defaultSceneChoices() = listOf("AUTO", "NONE", "RANDOM", "MISHAP")
private fun sceneLabel(k: String) = when (k) { "MISHAP" -> "Silly Beans"; "AUTO" -> "Auto"; "NONE" -> "None"; "RANDOM" -> "Random"; else -> k.lowercase().replaceFirstChar { it.uppercase() } }

/** The rows of one page. Library pages load from the database, so they appear a moment after opening (never block the wheel). */
@Composable private fun rememberIpodRows(vm: PlayerVM, now: Now, nav: IpodNav, page: IpodList): List<IpodRow> {
    val artists by vm.artists.collectAsState(initial = emptyList())
    val albums by vm.albums.collectAsState(initial = emptyList())
    val lists by vm.playlists.collectAsState(initial = emptyList())
    val genres by vm.genres.collectAsState()
    val prefs by vm.rawPrefs.collectAsState()
    val xp by rememberExtra()
    val xctx = LocalContext.current.applicationContext
    fun open(key: String, title: String) = { nav.push(IpodList(key, title)) }
    fun tracksOf(kind: Int, name: String, title: String, id: Long = 0L) = { nav.push(IpodList("tracks", title, kind, name, id)) }
    return when (page.key) {
        "main" -> buildList {
            add(IpodRow("Music", chevron = true, action = open("music", "Music")))
            if (now.mediaId > 0) add(IpodRow("Now Playing", chevron = true) { nav.clear() })
            add(IpodRow("Shuffle Songs") { vm.shuffleAll(); nav.clear() })
            add(IpodRow("Playlists", chevron = true, action = open("playlists", "Playlists")))
            add(IpodRow("Lyrics", chevron = true) { nav.onLyrics() })
            add(IpodRow("Up Next", chevron = true) { nav.onQueue() })
            add(IpodRow("Effects", chevron = true, action = open("effects", "Effects")))
            add(IpodRow("Settings", chevron = true, action = open("settings", "Settings")))
            add(IpodRow("Exit") { nav.onClose() })
        }
        "music" -> listOf(
            IpodRow("Playlists", chevron = true, action = open("playlists", "Playlists")),
            IpodRow("Artists", chevron = true, action = open("artists", "Artists")),
            IpodRow("Albums", chevron = true, action = open("albums", "Albums")),
            IpodRow("Songs", chevron = true, action = open("songs", "Songs")),
            IpodRow("Genres", chevron = true, action = open("genres", "Genres")),
            IpodRow("Favourites", chevron = true, action = tracksOf(2, "fav", "Favourites")),
            IpodRow("Most Played", chevron = true, action = tracksOf(2, "most", "Most Played")),
            IpodRow("Recently Played", chevron = true, action = tracksOf(2, "recent", "Recently Played")),
            IpodRow("Recently Added", chevron = true, action = tracksOf(2, "added", "Recently Added"))
        )
        "artists" -> artists.map { b -> IpodRow(b.name, "${b.n}", true, tracksOf(1, b.name, b.name)) }
        "albums" -> albums.map { b -> IpodRow(b.name, null, true, tracksOf(0, b.name, b.name)) }
        "playlists" -> lists.map { pl -> IpodRow(pl.name, "${pl.n}", true, tracksOf(3, pl.name, pl.name, pl.id)) }
        "genres" -> genres.map { g -> IpodRow(g.name.replaceFirstChar { it.uppercase() }, "${g.n}", true, tracksOf(4, g.name, g.name.replaceFirstChar { it.uppercase() })) }
        "settings" -> listOf(
            IpodRow("Shuffle", if (vm.shuffle) "On" else "Off") { vm.toggleShuffle() },
            IpodRow("Repeat", when (vm.repeat) { 1 -> "One"; 2 -> "All"; else -> "Off" }) { vm.cycleRepeat() },
            IpodRow("Skin", IPOD_SKINS.firstOrNull { it.first == normSkin(prefs.ipodSkin) }?.second ?: "Auto", true) {
                nav.push(IpodList("skins", "Skin").also { pg -> pg.sel = ipodSkinChoices(prefs.ipodSkinUri != null).indexOfFirst { it.first == normSkin(prefs.ipodSkin) }.coerceAtLeast(0) })
            },
            IpodRow("Screen", IPOD_SCREENS.firstOrNull { it.first == prefs.ipodScreen }?.second ?: "Classic White", true) {
                nav.push(IpodList("screens", "Screen").also { pg -> pg.sel = IPOD_SCREENS.indexOfFirst { it.first == prefs.ipodScreen }.coerceAtLeast(0) })
            },
            IpodRow("Effects", null, true, action = open("effects", "Effects")),
            IpodRow("Buttons Hold", null) { nav.onHold(); nav.clear() }
        )
        "effects" -> listOf(
            IpodRow("This song", sceneLabel(vm.sceneChoiceFor(now.mediaId)), true) {
                nav.push(IpodList("scene_song", "This song").also { pg -> pg.sel = sceneChoices().indexOf(vm.sceneChoiceFor(now.mediaId)).coerceAtLeast(0) })
            },
            IpodRow("All songs", sceneLabel(vm.sceneDefault), true) {
                nav.push(IpodList("scene_default", "All songs").also { pg -> pg.sel = defaultSceneChoices().indexOf(vm.sceneDefault).coerceAtLeast(0) })
            },
            IpodRow("Characters", if (xp.charStyle == "BEAN") "Beans" else "Stickmen") { saveExtra(xctx) { it.copy(charStyle = if (it.charStyle == "BEAN") "STICK" else "BEAN") } },
            IpodRow("Animations", if (vm.stickOn) "On" else "Off") { vm.updateStickOn(!vm.stickOn) }
        )
        "scene_song" -> sceneChoices().map { k ->
            IpodRow(sceneLabel(k), if (vm.sceneChoiceFor(now.mediaId) == k) "\u2713" else null) { vm.setSceneChoice(now.mediaId, k) }
        }
        "scene_default" -> defaultSceneChoices().map { k ->
            IpodRow(sceneLabel(k), if (vm.sceneDefault == k) "\u2713" else null) { vm.updateSceneDefault(k) }
        }
        "skins" -> ipodSkinChoices(prefs.ipodSkinUri != null).map { (k, label) ->
            IpodRow(label, if (normSkin(prefs.ipodSkin) == k) "\u2713" else null) { vm.update { it.copy(ipodSkin = k) } }.also { it.swatch = ipodSkinSwatch(k) }
        } + IpodRow("Choose picture\u2026", null, true) { nav.onPickImage() }
        "screens" -> IPOD_SCREENS.map { (k, label) ->
            IpodRow(label, if (prefs.ipodScreen == k) "\u2713" else null) { vm.update { it.copy(ipodScreen = k) } }.also { it.swatch = ipodScreenSwatch(k) }
        }
        "songs", "tracks" -> {
            val tracks by produceState<List<com.khaas.player.data.Track>?>(null, page) {
                value = when {
                    page.key == "songs" -> withContext(kotlinx.coroutines.Dispatchers.IO) { vm.db.tracks().allSongs() }
                    page.kind == 0 -> withContext(kotlinx.coroutines.Dispatchers.IO) { vm.db.tracks().byAlbum(page.name) }
                    page.kind == 1 -> withContext(kotlinx.coroutines.Dispatchers.IO) { vm.db.tracks().byArtist(page.name) }
                    page.kind == 2 -> vm.smartList(page.name)
                    page.kind == 4 -> vm.genreTracks(page.name)
                    else -> vm.playlistTracks(page.id)
                }
            }
            val list = tracks ?: emptyList()
            remember(list, page) { list.mapIndexed { i, t -> IpodRow(t.title, t.artist.takeIf { page.kind != 1 && it.isNotBlank() }) { vm.playList(list, i); nav.clear() } } }
        }
        else -> emptyList()
    }
}

/** A menu page on the LCD: grey title bar, white rows, the selected row in the classic blue. */
@Composable private fun IpodMenuView(vm: PlayerVM, now: Now, c: IpodPalette, unit: Float, nav: IpodNav, page: IpodList) {
    fun dp(v: Float) = (v * unit).dp
    fun sp(v: Float) = (v * unit).sp
    val rows = rememberIpodRows(vm, now, nav, page)
    SideEffect { page.rows = rows; if (page.sel > (rows.size - 1).coerceAtLeast(0)) page.sel = (rows.size - 1).coerceAtLeast(0) }
    val state = rememberLazyListState()
    // keep the highlighted row on screen while the wheel turns
    LaunchedEffect(page.sel, rows.size) {
        val info = state.layoutInfo.visibleItemsInfo
        if (info.isNotEmpty() && rows.isNotEmpty()) {
            val first = info.first().index; val last = info.last().index
            if (page.sel <= first) state.scrollToItem((page.sel - 1).coerceAtLeast(0))
            else if (page.sel >= last) state.scrollToItem((page.sel - (last - first) + 1).coerceAtLeast(0))
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().height(dp(28f))
                .background(Brush.verticalGradient(listOf(c.titleTop, c.titleBottom)))
                .padding(horizontal = dp(8f)),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(if (vm.playing) Icons.Default.PlayArrow else Icons.Default.Pause, null, Modifier.size(dp(15f)), tint = c.fg)
            Text(page.title, color = c.fg, fontSize = sp(15f), fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            IpodBatteryBadge(c, unit)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.rule))
        if (rows.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("No items", color = c.faint, fontSize = sp(13f))
            }
        } else LazyColumn(state = state, modifier = Modifier.weight(1f).fillMaxWidth()) {
            itemsIndexed(rows) { i, row ->
                val on = i == page.sel
                Row(
                    Modifier.fillMaxWidth().height(dp(27f))
                        .then(if (on) Modifier.background(Brush.verticalGradient(listOf(c.selTop, c.selBottom))) else Modifier)
                        .clickable { page.sel = i; row.action() }
                        .padding(horizontal = dp(10f)),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    row.swatch?.let { sw ->
                        Box(Modifier.size(dp(11f)).clip(CircleShape).background(sw).border(1.dp, c.fg.copy(alpha = 0.35f), CircleShape))
                        Spacer(Modifier.width(dp(7f)))
                    }
                    Text(row.label, color = if (on) c.selText else c.fg, fontSize = sp(14.5f), maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = true))
                    row.detail?.let {
                        Text(it, color = if (on) c.selText.copy(alpha = 0.85f) else c.faint, fontSize = sp(12f), maxLines = 1,
                            modifier = Modifier.padding(start = dp(6f)))
                    }
                    if (row.chevron) Icon(Icons.Default.ChevronRight, null, Modifier.size(dp(16f)), tint = if (on) c.selText else c.dim)
                }
            }
        }
    }
}
