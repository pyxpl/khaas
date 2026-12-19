package com.khaas.player.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.horizontalScroll
import com.khaas.player.data.Backup
import kotlinx.coroutines.launch
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.TextUnit
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.Icons
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.khaas.player.settings.PerfPresets
import com.khaas.player.settings.Prefs
import com.khaas.player.settings.homeShows
import kotlin.math.roundToInt

/** Counts the rows of one group so the 2nd, 3rd... row can draw the hairline above itself (iOS grouped-list look). */
private class RowCounter { var n = 0 }
private val LocalRows = compositionLocalOf { RowCounter() }

/** iOS-style grouped section: a small quiet header above, then one liquid-glass card holding the rows. */
/** How many Settings sections are built so far. The page used to build all ~23 in one frame (a visible hitch when swiping to it). */
private val LocalBuilt = compositionLocalOf { mutableIntStateOf(Int.MAX_VALUE) }
private val LocalSearching = compositionLocalOf { false }
private val LocalSectionY = compositionLocalOf { mutableMapOf<String, Float>() }
private class SectionCounter { var n = 0 }
private val LocalSectionCounter = compositionLocalOf { SectionCounter() }

@Composable private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    if (LocalSearching.current) return                       // while searching, only the results are shown
    val order = LocalSectionCounter.current.let { c -> remember { c.n++ } }
    val ys = LocalSectionY.current
    // The first few sections appear at once; the rest follow one per frame, so no single frame has to build the whole page.
    if (order >= 3 && order >= LocalBuilt.current.intValue) { Spacer(Modifier.fillMaxWidth().height(96.dp)); return }
    val counter = remember { RowCounter() }
    Text(
        title.uppercase(), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
        modifier = Modifier.padding(start = 14.dp, top = 12.dp, bottom = 4.dp)
            .onGloballyPositioned { ys[title] = it.positionInParent().y }
    )
    CompositionLocalProvider(LocalRows provides counter) {
        Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(20.dp)).padding(horizontal = 14.dp, vertical = 4.dp)) {
            content()
        }
    }
}

/** The small round "i": press it to read what a setting does. Pressing anywhere else on the row flips the setting. */
/** The search box under the Settings title. */
@Composable private fun SettingsSearchBar(query: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val ink = MaterialTheme.colorScheme.onSurface
    Row(
        modifier.fillMaxWidth().height(42.dp).glass(RoundedCornerShape(50), 0.9f).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.Search, null, Modifier.size(19.dp), tint = ink.copy(alpha = 0.6f))
        Box(Modifier.weight(1f).padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) Text("Search settings", fontSize = 14.sp, color = ink.copy(alpha = 0.45f))
            androidx.compose.foundation.text.BasicTextField(
                value = query, onValueChange = onChange, singleLine = true,
                textStyle = androidx.compose.ui.text.TextStyle(color = ink, fontSize = 14.sp),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (query.isNotEmpty()) Icon(Icons.Default.Close, "Clear search", Modifier.size(20.dp).clip(CircleShape).clickable { onChange("") }, tint = ink.copy(alpha = 0.7f))
    }
}

@Composable private fun InfoDot(open: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Box(Modifier.padding(start = 2.dp).size(26.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Box(Modifier.size(15.dp).clip(CircleShape).background(if (open) c.primary else c.onSurface.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            Text("i", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = if (open) c.onPrimary else c.onSurface.copy(alpha = 0.72f))
        }
    }
}

@Composable private fun Toggle(label: String, sub: String?, v: Boolean, on: (Boolean) -> Unit) {
    val index = LocalRows.current.let { c -> remember { c.n++ } }
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    var info by remember { mutableStateOf(false) }
    val line = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)
    Column(
        Modifier.fillMaxWidth()
            .drawBehind { if (index > 0) drawLine(line, Offset(0f, 0f), Offset(size.width, 0f), 1f * density) }
            .toggleable(v, src, null, role = Role.Switch) { on(it) }          // anywhere on the row
            .padding(vertical = 2.dp)
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 34.dp), verticalAlignment = Alignment.CenterVertically) {
            // The label takes ALL the free width (so it wraps late) and the switch is the last item: always flush right.
            Text(label, Modifier.weight(1f).padding(end = 8.dp), fontSize = 14.sp)
            if (sub != null) InfoDot(info) { info = !info }                        // only the i shows the explanation
            GlassSwitchVisual(v, pressed, scale = 0.78f)
        }
        if (info && sub != null) Text(sub, fontSize = 11.sp, lineHeight = 15.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.66f), modifier = Modifier.padding(top = 0.dp, bottom = 3.dp, end = 44.dp))
    }
}


/** One consistent small heading above a control (all labels share the same left edge, size and spacing). */
@Composable private fun Label(text: String) {
    Text(text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp))
}

/** An explanation. Hidden behind a small "i" unless it is live status ([status] = true), so the menu stays short. */
@Composable private fun Note(text: String, status: Boolean = false) {
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f)
    if (status) {
        Text(text, fontSize = 11.sp, lineHeight = 15.sp, color = dim, modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 4.dp))
        return
    }
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().animateContentSize()) {
        Row(Modifier.clip(RoundedCornerShape(50)).clickable { open = !open }, verticalAlignment = Alignment.CenterVertically) {
            InfoDot(open) { open = !open }
            Text(if (open) "Hide" else "What's this?", fontSize = 11.sp, color = dim, modifier = Modifier.padding(end = 10.dp))
        }
        if (open) Text(text, fontSize = 11.sp, lineHeight = 15.sp, color = dim, modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 4.dp))
    }
}

/** 2–3 options become a sliding glass segmented control; longer lists stay a scrolling row of glass chips. */
@Composable private fun Choices(options: List<Pair<String, String>>, selected: String, onPick: (String) -> Unit) {
    if (options.size <= 3) { GlassSegmented(options, selected, onPick, height = 34.dp, textSize = 12.sp); return }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { (k, label) -> GlassChip(selected = selected == k, onClick = { onPick(k) }, label = { Text(label, fontSize = 12.sp) }) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable fun SettingsScreen(vm: PlayerVM) {
    val p by vm.rawPrefs.collectAsState()
    val ctx = LocalContext.current
    val act = ctx as ComponentActivity
    fun up(f: (Prefs) -> Prefs) = vm.update(f)
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            val persisted = runCatching { ctx.contentResolver.takePersistableUriPermission(uri, flags) }.isSuccess
            if (!persisted) return@rememberLauncherForActivityResult
            p.animationCacheTreeUri?.takeIf { it != uri.toString() }?.let { old ->
                runCatching { ctx.contentResolver.releasePersistableUriPermission(Uri.parse(old), flags) }
            }
            up { it.copy(animationCacheTreeUri = uri.toString()) }
            AnimationCache.enqueue(ctx.applicationContext, uri.toString())
        }
    }
    val cacheWorkInfos by remember(ctx) {
        WorkManager.getInstance(ctx).getWorkInfosForUniqueWorkFlow(AnimationCache.WORK_NAME)
    }.collectAsState(initial = emptyList())
    val cacheSucceeded = cacheWorkInfos.count { it.state == WorkInfo.State.SUCCEEDED }
    val cacheRunning = cacheWorkInfos.any { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED }
    val cacheProgress = maxOf(
        cacheWorkInfos.maxOfOrNull { it.progress.getInt("progress", 0) } ?: 0,
        (cacheSucceeded * 100 / cacheWorkInfos.size.coerceAtLeast(1))
    ).coerceIn(0, 100)
    val cacheFailed = cacheWorkInfos.firstOrNull { it.state == WorkInfo.State.FAILED }
        ?.outputData?.getString("error")
    // Folder checks can be slow (a chosen folder is read through the system's document provider), so they never run on the
    // main thread and never on every recomposition: only when the folder or the build state actually changes.
    val packReadyOnDisk by produceState(false, p.animationCacheTreeUri, cacheRunning) {
        value = if (cacheRunning) false else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { AnimationCache.isPackReady(ctx, p.animationCacheTreeUri) }
    }
    val cacheReady = (cacheWorkInfos.isNotEmpty() && cacheSucceeded == cacheWorkInfos.size) || (!cacheRunning && packReadyOnDisk)
    val rates = remember { act.display?.supportedModes?.map { Math.round(it.refreshRate) }?.distinct()?.sorted() ?: listOf(60) }
    LaunchedEffect(Unit) { vm.refreshCache() }
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
    val built = remember { mutableIntStateOf(3) }
    val sectionCounter = remember { SectionCounter() }
    LaunchedEffect(Unit) { while (built.intValue < 40) { androidx.compose.runtime.withFrameNanos { }; built.intValue += 1 } }
    val scroll = rememberScrollState()
    var query by rememberSaveable { mutableStateOf("") }
    var showAbout by remember { mutableStateOf(false) }
    val searching = query.isNotBlank()
    val sectionY = remember { mutableMapOf<String, Float>() }
    var jumpTo by remember { mutableStateOf<String?>(null) }
    // Tapping a result: show everything again, wait until it has been measured, then slide to that section.
    LaunchedEffect(jumpTo, searching) {
        val target = jumpTo ?: return@LaunchedEffect
        if (searching) return@LaunchedEffect
        built.intValue = 40
        repeat(4) { androidx.compose.runtime.withFrameNanos { } }
        sectionY[target]?.let { scroll.animateScrollTo((it - 8f).toInt().coerceAtLeast(0)) }
        jumpTo = null
    }

    CompositionLocalProvider(LocalBuilt provides built, LocalSectionCounter provides sectionCounter, LocalSearching provides searching, LocalSectionY provides sectionY) {
    Column(Modifier.fillMaxSize().springBounce().verticalScroll(scroll).padding(horizontal = 12.dp).padding(bottom = lensInset())) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 6.dp, top = 12.dp, bottom = 0.dp))
        SettingsSearchBar(query, { query = it }, Modifier.padding(top = 8.dp, bottom = 2.dp))
        if (searching) {
            val words = remember(query) { query.lowercase().split(' ', '-', '/').filter { it.isNotBlank() } }
            val hits = remember(query) {
                SETTINGS_INDEX.filter { h -> val hay = (h.label + " " + h.section + " " + h.keywords).lowercase(); words.all { it in hay } }
                    .sortedBy { h -> if (words.all { it in h.label.lowercase() }) 0 else 1 }.take(40)
            }
            if (hits.isEmpty()) Text("No setting matches \"$query\"", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f), modifier = Modifier.padding(start = 8.dp, top = 14.dp))
            else Column(Modifier.fillMaxWidth().padding(top = 8.dp).glass(RoundedCornerShape(20.dp)).padding(horizontal = 14.dp, vertical = 4.dp)) {
                hits.forEachIndexed { i, h ->
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                            .clickable { jumpTo = h.section; query = "" }
                            .padding(vertical = 9.dp)
                    ) {
                        Text(h.label, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(h.section, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                    }
                    if (i < hits.lastIndex) Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)))
                }
            }
        }

        Section("Battery") {
            Toggle("Power saver",
                "On: Khaas switches to the plain Classic look with no animations at all (no swipe slides, springs, fades, glass effects, aurora, blurred covers, stick figures, island or waveform), caps the screen at 60 Hz and stops optional background work. Music, EQ and playback are not touched. Off: everything comes back exactly as you set it, and Khaas runs at full smoothness (with Auto refresh it asks for your screen's fastest rate only while you touch or scroll, then lets the phone relax again).",
                p.powerSaver) { b -> up { it.copy(powerSaver = b) } }
            Note(if (p.powerSaver) "Power saver is on: Classic look, no animations, 60 Hz. Your own look and effect settings are kept and return when you turn it off."
                 else "Power saver is off: full look, animations and smoothness.", status = true)
        }

        var showFolders by remember { mutableStateOf(false) }
        Section("Folders") {
            Note("Control which folders are included in your library.")
            GlassButton({ showFolders = true }, Modifier.padding(top = 6.dp)) { Text("Manage Folders") }
        }
        if (showFolders) {
            Dialog(
                onDismissRequest = { showFolders = false },
                properties = DialogProperties(usePlatformDefaultWidth = false)
            ) {
                Surface(
                    Modifier.fillMaxWidth(0.95f).fillMaxHeight(0.88f),
                    shape = RoundedCornerShape(30.dp)
                ) {
                    FoldersScreen(vm)
                }
            }
        }

        Section("Audio") {
            Toggle("Direct output (no DSP)",
                "Nothing touches the audio between the decoder and the output: no EQ, no fades. Hi-res files stay hi-res (32-bit float). Android's own mixer may still resample unless you use a USB DAC.",
                p.bitPerfect) { b -> up { it.copy(bitPerfect = b) } }
            Note(if (vm.engineInfo.isBlank()) "Engine: starting…" else vm.engineInfo, status = true)
            var fade by remember(p.fadeSec) { mutableFloatStateOf(p.fadeSec.toFloat()) }
            Label(if (fade.roundToInt() == 0) "Fade in / out: off" else "Fade in / out: ${fade.roundToInt()} s")
            GlassSlider(fade, { fade = it }, onValueChangeFinished = { up { it.copy(fadeSec = fade.roundToInt()) } }, valueRange = 0f..8f, steps = 7)
            Note("Songs fade in at the start and out at the end; pause and play fade too. Off in Direct output mode.")
        }

        Section("Playback") {
            var spd by remember(p.speed) { mutableFloatStateOf(p.speed) }
            Label(String.format(java.util.Locale.US, "Speed: %.2f×", spd))
            GlassSlider(spd, { spd = (it * 20f).roundToInt() / 20f }, onValueChangeFinished = { up { it.copy(speed = spd) } }, valueRange = 0.5f..2f)
            Toggle("Skip silence", "Jumps over silent gaps (useful for podcasts and audiobooks).", p.skipSilence) { b -> up { it.copy(skipSilence = b) } }
            Toggle("Play together with other apps", "Do not pause when another app plays sound (e.g. keep music while a video plays). Off = normal behaviour: the other app takes over.", p.mixWithOthers) { b -> up { it.copy(mixWithOthers = b) } }
            Toggle("Stop when volume reaches 0", "Pauses the music when you turn the media volume all the way down.", p.stopOnZeroVolume) { b -> up { it.copy(stopOnZeroVolume = b) } }
            Toggle("Exit completely when closed", "Closing the app (back button or swiping it away) also stops the music and the background service. Off = music keeps playing.", p.exitOnClose) { b -> up { it.copy(exitOnClose = b) } }
        }

        Section("Notification") {
            Note("Where the music controls live when the app is closed.")
            Choices(listOf("SYSTEM" to "Android player", "CUSTOM" to "Khaas notification"), p.notifStyle) { v -> up { it.copy(notifStyle = v) } }
            Text(
                if (p.notifStyle == "CUSTOM") "Khaas's expanded notification includes Up next, Download lyrics and Edit shortcuts beneath the playback controls. The compact notification keeps the quick playback controls. (Some Android 13+ phones also keep a separate system media card.)"
                else "Android's own media card: the cover as backdrop, in the quick settings and on the lock screen.",
                fontSize = 11.sp, color = dim, modifier = Modifier.padding(top = 2.dp, bottom = 4.dp)
            )
        }

        Section("Notification buttons") {
            Note("Two extra buttons next to previous / play / next in the notification and on the lock screen.")
            val btns = remember(p.notifBtns) { p.notifBtns.split(",").map { it.trim() }.filter { it.isNotEmpty() } + listOf("NONE", "NONE") }
            val opts = listOf("HEART" to "Favourite", "SHUFFLE" to "Shuffle", "REPEAT" to "Repeat", "CLOSE" to "Close", "NONE" to "None")
            fun setBtn(i: Int, v: String) {
                val l = btns.take(2).toMutableList(); l[i] = v
                up { it.copy(notifBtns = l.filter { x -> x != "NONE" }.joinToString(",")) }
            }
            Label("Button 1")
            Choices(opts, btns[0]) { setBtn(0, it) }
            Label("Button 2")
            Choices(opts, btns[1]) { setBtn(1, it) }
        }

        Section("Sleep timer") {
            Note(if (vm.sleepLabel.isBlank()) "No timer running." else "Running: ${vm.sleepLabel}", status = true)
            Choices(listOf("15" to "15 min", "30" to "30 min", "60" to "1 hour", "-1" to "End of song", "0" to "Cancel"), "") { vm.setSleepTimer(it.toInt()) }
            Note("Also available from the player screen (clock icon).")
        }

        Section("Look") {
            val xf by rememberExtra()
            Toggle("Default fonts", "Off: the whole app (and the code-style reel looks) uses Monaspace Radon Bold. On: the phone's normal fonts are used instead.", xf.defaultFonts) { b -> saveExtra(ctx) { it.copy(defaultFonts = b) } }
            Note(remember(xf.defaultFonts) { com.khaas.player.ui.AppFonts.status(ctx, xf.defaultFonts) }, status = true)
            Label("Style")
            val ripple = rememberRipple()
            Choices(AppTheme.values().map { it.name to it.label }, themeOf(p.theme).name) { t -> ripple { up { it.copy(theme = t) } } }
            if (p.powerSaver) Note("Power saver is on, so Khaas shows Classic for now. Your choice above comes back when it is turned off.", status = true)
            if (themeOf(p.theme).isFx) {
                Label("Theme animations")
                Toggle("Animated theme", "Backgrounds, effects, tab icons and buttons of Magenta Doodle, Spider-Verse, Vaporwave Sunset, Paper Cut, Neon Tokyo and Aurora Glass. Off: everything holds still and the battery is spared; the look stays.", xf.fxAnim) { b -> saveExtra(ctx) { it.copy(fxAnim = b) } }
                if (xf.fxAnim) Toggle("Optimized mode", "On (recommended): theme animations are capped at 40 fps and use the lighter drawing, so scrolling and playback stay smooth and the battery lasts longer. Off: they follow your frame-rate setting exactly.", xf.fxOptimized) { b -> saveExtra(ctx) { it.copy(fxOptimized = b) } }
            }
            if (themeOf(p.theme) == AppTheme.IPOD) {
                Label("iPod colour")
                Choices(ipodSkinChoices(p.ipodSkinUri != null), normSkin(p.ipodSkin)) { k -> up { it.copy(ipodSkin = k) } }
                Label("iPod screen")
                Choices(IPOD_SCREENS, p.ipodScreen) { k -> up { it.copy(ipodScreen = k) } }
                Note("Auto = silver in light mode, black in dark mode. You can also change both on the iPod itself: Menu > Settings > Skin / Screen.")
            }
            if (p.theme == AppTheme.TRANSPARENT.name) {
                Label("Glass opacity: ${(vm.glassOpacity * 100).roundToInt()}%")
                GlassSlider(vm.glassOpacity, { vm.updateGlassOpacity((it * 20f).roundToInt() / 20f) }, valueRange = 0f..1f, steps = 19)
                Note("Left: clear glass you can see through. Right: more solid panels, easier to read. The blurred album-art background (Performance & effects) is what shows through the glass.")
            }
            if (themeOf(p.theme) == AppTheme.CLASSIC) {
                Toggle("Colour profile", "On: Classic takes a colour. Off: plain Classic, AMOLED black in dark mode and clean white in light mode.", xf.colorProfile) { b -> saveExtra(ctx) { it.copy(colorProfile = b) } }
                if (xf.colorProfile) {
                    Label("Colour")
                    Choices(ColorMode.values().map { it.name to it.label }, xf.colorMode) { m -> saveExtra(ctx) { it.copy(colorMode = m) } }
                    when (ColorProfile.mode(xf)) {
                        ColorMode.AUTO -> Note("The accent follows the cover of the song that is playing.")
                        ColorMode.PRESET -> {
                            Label("Presets")
                            ColorProfile.presets.withIndex().chunked(6).forEach { rowItems ->
                                Row(Modifier.padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    rowItems.forEach { (i, pr) ->
                                        val sel = xf.colorPreset == i
                                        Box(Modifier.size(38.dp).clip(androidx.compose.foundation.shape.CircleShape).background(pr.second)
                                            .border(if (sel) 3.dp else 1.dp, if (sel) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f), androidx.compose.foundation.shape.CircleShape)
                                            .clickable { saveExtra(ctx) { it.copy(colorPreset = i) } })
                                    }
                                }
                            }
                            Note(ColorProfile.presets.getOrNull(xf.colorPreset)?.first ?: "")
                        }
                        ColorMode.CUSTOM -> {
                            Label("Hue")
                            GlassSlider(xf.colorHue / 360f, { v -> saveExtra(ctx) { it.copy(colorHue = v * 360f) } }, valueRange = 0f..1f, steps = 0)
                            Label("Brightness")
                            GlassSlider((xf.colorBright - 0.5f) / 0.5f, { v -> saveExtra(ctx) { it.copy(colorBright = 0.5f + v * 0.5f) } }, valueRange = 0f..1f, steps = 0)
                            Box(Modifier.fillMaxWidth().height(10.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(5.dp)).background(ColorProfile.customColor(xf.colorHue, xf.colorBright)))
                        }
                    }
                }
            }
            if (themeOf(p.theme) == AppTheme.LENS) {
                Note("Lens Glass is AMOLED black in dark mode and soft white in light mode. The floating bars and lyrics sheet refract the content underneath, while the optional aurora gives the glass something subtle to catch.")
                Toggle("Aurora backdrop", "Soft blue, violet and teal lights drift behind the glass while music plays and hold still when paused. Off = pure AMOLED black.", p.lensBackdrop != "OFF") { value -> up { it.copy(lensBackdrop = if (value) "AURORA" else "OFF") } }
                Toggle("Focus lyrics", "The current synced line glows while lines farther away soften. Needs synced lyrics and Lyrics animation.", p.lensFocusLyrics) { value -> up { it.copy(lensFocusLyrics = value) } }
                Toggle("Glass haptics", "A light tick when you press the glass buttons.", p.glassHaptics) { value -> up { it.copy(glassHaptics = value) } }
                Label("Glass tint: ${(vm.glassOpacity * 100).roundToInt()}%")
                GlassSlider(vm.glassOpacity, { vm.updateGlassOpacity((it * 20f).roundToInt() / 20f) }, valueRange = 0f..1f, steps = 19)
                Note("Left: clearest glass. Right: stronger backing so icons and names stay easy to read.")
            }
            Label("Light or dark")
            Choices(listOf("AUTO" to "Follow phone", "LIGHT" to "Light", "DARK" to "Dark"), p.appearance) { a -> ripple { up { it.copy(appearance = a) } } }
            Toggle("Hide status bar in player", "Full-screen player. Swipe down from the top to peek at the clock.", p.hideStatusBar) { b -> up { it.copy(hideStatusBar = b) } }
        }

        Section("Smoothness & gestures") {
            Label("Screen refresh rate")
            Choices(listOf("0" to "Auto") + rates.map { it.toString() to "$it Hz" }, p.fps.toString()) { r -> up { it.copy(fps = r.toInt()) } }
            Note("Auto = your screen's fastest rate while you touch or scroll, then it relaxes to save battery. A fixed rate stays on all the time (higher = smoother but uses more battery). The power saver always uses 60 Hz. Only rates your screen supports are listed.")
            Toggle("Gestures",
                "Player: swipe the cover left/right for next/previous, double-tap to play/pause, long-press for lyrics, swipe up for lyrics, swipe down to close. Mini player: swipe left/right for songs, up to open the player, down to hide the mini bar without stopping music.",
                p.gestures) { b -> up { it.copy(gestures = b) } }
            Toggle("Shake phone to skip", "Two firm shakes = next song (only while playing).", p.shakeSkip) { b -> up { it.copy(shakeSkip = b) } }
        }

        Section("Music scenes") {
            Label("Default scene behaviour")
            Choices(listOf("AUTO" to "Auto by genre", "NONE" to "None", "RANDOM" to "Random", "MISHAP" to "Silly Beans"), vm.sceneDefault) { vm.updateSceneDefault(it) }
            Note("Individual songs can override this from the sparkle button in the player.")
            Toggle("Animated scenes in every player style", "Lightweight genre-matched scenes: proposals and slow dances for love songs, cartoon rap battles, rock bands, DJs, pop choreography, bhangra, jazz, classical, Latin, country, reggae, Sufi, chill and rainy moods. They emerge behind the cover after a moment; tap the cover to tuck them away.", vm.stickOn) { b -> vm.updateStickOn(b) }
            Toggle("Use multi-source genre finder", "When local tags are missing or generic, checks Deezer, Apple/iTunes and MusicBrainz using artist + title, then falls back to the file title/artist. This also controls the animated scene selection.", vm.stickOnline) { b -> vm.updateStickOnline(b) }
        }

        var showInsights by remember { mutableStateOf(false) }
        Section("Listening insights") {
            Toggle("Track my listening", "Keeps a private log of how long you listen and to what. It stays on this phone and is never uploaded. Off = nothing more is counted.", p.trackListening) { b -> up { it.copy(trackListening = b) } }
            GlassButton({ showInsights = true }, Modifier.padding(top = 8.dp, bottom = 4.dp)) { Text("Open my listening") }
        }
        if (showInsights) InsightsDialog(vm) { showInsights = false }

        Section("Home screen") {
            Note("Choose what Home shows. Nothing is deleted: switch a section back on and it returns.")
            com.khaas.player.settings.HOME_SECTIONS.forEach { (id, title, desc) ->
                Toggle(title, desc, p.homeShows(id)) { on ->
                    up { cur ->
                        val hidden = cur.homeHidden.split(',').filter { it.isNotBlank() && it != id }.toMutableList()
                        if (!on) hidden.add(id)
                        cur.copy(homeHidden = hidden.joinToString(","))
                    }
                }
            }
        }

        Section("Library") {
            val fillPrefs by rememberExtra()
            Toggle("Fill songs by progress", "Each song in the Library fills from the left by how much of it you have really listened to. Every theme draws its own fill: glass capsule, frosted glass, iPod blue bar, crayon hatching, comic halftone. Turn off for plain rows.", fillPrefs.songFill) { b -> saveExtra(ctx) { it.copy(songFill = b) } }
            Toggle("Song tags", "Show small tags next to song names. Tap a tag to see every song that has it. Off = hide them in lists.", fillPrefs.showSongTags) { b -> saveExtra(ctx) { it.copy(showSongTags = b) } }
            Toggle("Floating quick actions", "Show a small Library button for back to top, locate the playing song and shuffle all.", p.quickFab) { b -> up { it.copy(quickFab = b) } }
            Toggle("Download alternative album covers", "When enabled, Khaas looks for up to five distinct covers per album using Deezer, iTunes and Cover Art Archive. All alternatives stay in the app cache and are copied to Internal storage / Khaas / backup when All files access is granted. Use the arrows on the player artwork to cycle; the selected cover is embedded in MP3, FLAC or M4A after you finish switching (All files access required).", p.onlineArt) { b -> up { it.copy(onlineArt = b) } }
            GlassButton(
                onClick = { vm.fetchMissingArt() },
                modifier = Modifier.padding(top = 6.dp, bottom = 4.dp),
                enabled = p.onlineArt && !vm.artFetching
            ) { Text(if (vm.artFetching) "Finding cover alternatives…" else "Find more cover alternatives") }
            if (vm.artStatus.isNotBlank()) Note(vm.artStatus, status = true)
            Toggle("Background library scanning", "Look for new songs automatically when the app opens. Off = only when you tap Rescan.", p.bgScan) { b -> up { it.copy(bgScan = b) } }
        }

        Section("Lyrics") {
            Label("Long lyric lines (small lyrics bar and island)")
            val xl by rememberExtra()
            Choices(listOf("1" to "One line", "2" to "Two lines", "3" to "Three lines"), xl.lyricParts.toString()) { v -> saveExtra(ctx) { it.copy(lyricParts = v.toInt()) } }
            Note("A long line is cut into 2 or 3 short lines at word breaks, so you can read all of it instead of seeing \"...\". Short lines stay as they are.")
            Toggle("Open lyrics panel full-size", "Lyrics start expanded when you open the player", p.lyricsPrimary) { b -> up { it.copy(lyricsPrimary = b) } }
            Label("Expanded panel layout")
            Choices(listOf("OVERLAY" to "Overlay player", "FOCUS" to "Focus on lyrics"), p.lyricsExpand) { mode -> up { it.copy(lyricsExpand = mode) } }
            Text(
                if (p.lyricsExpand == "FOCUS") "Focus: artwork and full controls smoothly collapse; title, lyrics and compact playback controls remain."
                else "Overlay: lyrics slide over the player while the player remains in place.",
                fontSize = 12.sp, color = dim
            )
            Label("Lyrics text size: ${(p.lyricsScale * 100).roundToInt()}%")
            GlassSlider(p.lyricsScale, { v -> up { it.copy(lyricsScale = (v * 20f).roundToInt() / 20f) } }, valueRange = 0.8f..1.5f, steps = 13)
            Toggle("Centre the lyrics", "Centre every line instead of left-aligning it.", p.lyricsCenter) { value -> up { it.copy(lyricsCenter = value) } }
            Toggle("Animated characters on lyrics", "Show the song's genre-matched stick-figure scene along the bottom of the expanded lyrics panel. Independent of the cover animation and works in both panel layouts.", p.lyricsCharacters) { b -> up { it.copy(lyricsCharacters = b) } }
            Label("Lyrics panel opacity: ${(vm.lyricsOpacity * 100).roundToInt()}%")
            GlassSlider(vm.lyricsOpacity, { vm.updateLyricsOpacity(it) }, valueRange = 0f..1f)
            Toggle("Find synced lyrics online automatically", "When a song starts and has no synced lyrics (or when online lyrics come first), ask the lyrics services in the background. Text only, a few KB per song, once per song. Off = only when you tap Fetch online.", p.onlineLyrics) { b -> up { it.copy(onlineLyrics = b) } }
            Label("Which lyrics to show first")
            Choices(listOf("ONLINE_FIRST" to "Online synced first", "EMBEDDED_FIRST" to "Song file first", "ONLINE_ONLY" to "Online only", "EMBEDDED_ONLY" to "Song file only"), p.lyricsSource) { value -> up { it.copy(lyricsSource = value) } }
            Note("Online synced first: a word-synced or line-synced lyric found online is shown before the one in the song file (the file's lyrics stay one tap away above the lyrics). If no word timing exists anywhere, Khaas estimates it from the line timing so word-by-word reels still work. Saving edited lyrics writes them into the music file (needs All files access).")
            Label("Online provider")
            Choices(listOf("AUTO" to "Auto (all sources)", "MUSIXMATCH" to "Musixmatch · word-synced", "LYRICSPLUS" to "LyricsPlus · word-synced", "BETTERLYRICS" to "BetterLyrics · word-synced", "BINIMUM" to "Binimum · word-synced", "LRCRED" to "LRC.red · word-synced", "KUGOU" to "Kugou · word-synced", "NETEASE" to "NetEase · word-synced", "LRCLIB" to "LRCLIB", "MEGALOBIZ" to "Megalobiz · LRC / ELRC files", "QQ" to "QQ Music · line-synced", "SAAVN" to "JioSaavn · plain text", "OVH" to "lyrics.ovh · plain text"), p.lyricsProvider) { value -> up { it.copy(lyricsProvider = value) } }
            Label("Source priority (Auto provider)")
            Choices(listOf(
                "AUTO" to "By language (recommended)",
                "MUSIXMATCH,KUGOU,LYRICSPLUS,BINIMUM,BETTERLYRICS,LRCRED,QQ,NETEASE,LRCLIB,MEGALOBIZ,SAAVN,OVH" to "Indian first",
                "LYRICSPLUS,BETTERLYRICS,BINIMUM,MUSIXMATCH,LRCRED,NETEASE,LRCLIB,KUGOU,QQ,MEGALOBIZ,OVH,SAAVN" to "English first",
                "NETEASE,QQ,KUGOU,MUSIXMATCH,LYRICSPLUS,BETTERLYRICS,BINIMUM,LRCRED,LRCLIB,MEGALOBIZ,OVH,SAAVN" to "Asian first"
            ), com.khaas.player.lyrics.SourcePlan.sanitize(p.elrcSources)) { value -> up { it.copy(elrcSources = value) } }
            Note("When two sources give equally good lyrics, the one higher in this list wins. By language: Hindi, Punjabi, Haryanvi, Rajasthani and Bollywood songs ask Musixmatch, Kugou, LyricsPlus, Binimum, BetterLyrics, LRC.red, QQ Music, NetEase, LRCLIB, Megalobiz, JioSaavn, lyrics.ovh in that order; English and Hollywood songs start with LyricsPlus and Musixmatch; Korean, Japanese and Chinese songs start with NetEase and QQ Music. Every hit is checked against the song's title, artist and length before it is used. Word-synced (ELRC) always beats line-synced, and line-synced always beats plain text, whatever the order.")
            Toggle("Save word-synced lyrics next to the song", "When real word-synced (ELRC) lyrics are found online, store them as Song.elrc in the same folder as the music file (same name, so other players find them too). Your own lyric edits that have word timing are saved there too. A .elrc that is already there is never replaced by a download. Needs \"All files access\".", p.elrcSaveNextToMusic) { b ->
                if (b && !android.os.Environment.isExternalStorageManager()) {
                    ctx.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                up { it.copy(elrcSaveNextToMusic = b) }
            }
            Note("Auto asks every source at the same time and shows the best one: word-synced (ELRC) first, then line-synced, plain text last. The other sources stay as chips above the lyrics so you can switch. Kugou, QQ Music and JioSaavn cover many Hindi, Punjabi, Haryanvi and Rajasthani songs; each song is searched by title + artist, then by title alone, then with every singer.")
            Toggle("Time words automatically", "When a song only has line-synced lyrics, let the on-device Whisper model time each word by itself a few seconds after the song starts. Needs the model below, is skipped on power saver, low battery, very short or very long songs, and never downloads anything. Your original lyrics are never changed.", p.autoAlignWords) { b -> up { it.copy(autoAlignWords = b) } }
            run {
                val tick = vm.whisperModelTick                      // recompose after a delete
                val bytes = remember(tick) { vm.whisperModelBytes() }
                Label(if (bytes > 0L) "Whisper model: ${(bytes / 1_000_000L)} MB on this phone" else "Whisper model: not downloaded")
                if (bytes > 0L) {
                    OutlinedButton({ vm.deleteWhisperModel() }, Modifier.padding(vertical = 4.dp)) { Text("Delete Whisper model") }
                    Note("Frees the space. Word timings that were already made stay; the model is downloaded again (about 78 MB) if you tap Align words later.")
                } else {
                    Note("Tap Align words on a song with line-synced lyrics to download it once (about 78 MB, checked and resumable). It then runs fully on this phone. With \"All files access\" (the same one backup uses) it is kept in Internal storage / Khaas / models, so it is still there after an uninstall and reinstall.")
                }
            }
            Toggle("Translate lyrics", "Show a translation under each line. The original lyric always stays on top.", vm.translateOn) { b -> vm.updateTranslateOn(b) }
            Label("Translate into")
            Choices(listOf("AUTO" to "Auto", "EN" to "English", "HI" to "Hindi", "HINGLISH" to "Hinglish"), vm.translateTo) { value -> vm.updateTranslateTo(value) }
            Note("Auto: English and Hindi lyrics are left alone. Punjabi, Urdu, Bengali and other Indian languages get Hindi below them; Korean, Portuguese, Spanish and every other language get English. Hinglish writes the Hindi in English letters. Needs internet once per song, then it is saved.")
        }

        // ---------------------------------------------------------------- newer features
        val x by rememberExtra()
        fun ux(f: (com.khaas.player.settings.ExtraPrefs) -> com.khaas.player.settings.ExtraPrefs) = saveExtra(ctx, f)

        Section("Home & mini player") {
            Toggle("Home screen", "Turn off to remove the Home tab. Library, EQ and Settings stay exactly as they are.", x.homeEnabled) { b -> ux { it.copy(homeEnabled = b) } }
            if (x.homeEnabled) {
                Toggle("Player card on Home", "A small copy of the player (cover, title, progress, buttons) under the greeting picture. Off = a cleaner Home; tap the mini player at the bottom to open the player.", x.homeHero) { b -> ux { it.copy(homeHero = b) } }
                Toggle("Greeting picture", "The festival or everyday picture at the top of Home. Turn off for a cleaner Home; you can also hide it with the eye button on the picture itself.", x.showGreeting) { b -> ux { it.copy(showGreeting = b) } }
                Label("Open Khaas on")
                Choices(listOf("HOME" to "Home", "LIBRARY" to "Library"), x.startPage) { v -> ux { it.copy(startPage = v) } }
                Note("The first tab you see when the app opens. Home has what's playing, quick lists, your mixes and rows of covers.")
            }
            Label("Mini player style")
            Choices(listOf("AUTO" to "Theme default", "SLAB" to "Long slab", "ORB" to "Small circle"), x.miniStyle) { v -> ux { it.copy(miniStyle = v) } }
            Note("Long slab = the wide bar above the tabs (Transparent look). Small circle = the cover in a ring beside the tabs (Lens look). Works in every theme.")
        }

        Section("Lock screen") {
            Toggle("Lock screen player", "When the phone is locked, Khaas shows its own lock screen (clock, cover, controls) instead of the app. Swipe up to unlock.", p.lockScreenPlayer) { b -> up { it.copy(lockScreenPlayer = b) } }
            if (p.lockScreenPlayer) {
                Toggle("Show over other apps", "Music playing while another app is open (or Khaas is in the background)? When you wake the phone, the lock screen player still appears. After unlocking you go back to what you were doing.", x.lockOverApp) { b -> ux { it.copy(lockOverApp = b) } }
                if (x.lockOverApp) {
                    Toggle("Go back after unlocking", "After unlocking from such a lock screen, return to the app that was open before instead of staying in Khaas.", x.lockReturn) { b -> ux { it.copy(lockReturn = b) } }
                    if (android.os.Build.VERSION.SDK_INT >= 34) {
                        val nm = remember { ctx.getSystemService(android.app.NotificationManager::class.java) }
                        var fsOk by remember { mutableStateOf(nm.canUseFullScreenIntent()) }
                        val fsOwner = LocalLifecycleOwner.current
                        DisposableEffect(fsOwner) {
                            val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) fsOk = nm.canUseFullScreenIntent() }
                            fsOwner.lifecycle.addObserver(o); onDispose { fsOwner.lifecycle.removeObserver(o) }
                        }
                        if (!fsOk) {
                            Note("Android needs one permission for this: \"Full-screen notifications\" for Khaas.", status = true)
                            FilledTonalButton({
                                ctx.startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:" + ctx.packageName)))
                            }, Modifier.padding(vertical = 4.dp)) { Text("Allow full-screen notifications") }
                        }
                    }
                }
                Label("What it shows")
                Toggle("Clock and date", null, x.lockClock) { b -> ux { it.copy(lockClock = b) } }
                Toggle("Beat halo", "A ring of bars around the cover that jumps with the music.", x.lockEq) { b -> ux { it.copy(lockEq = b) } }
                if (x.lockEq) {
                    Label("Halo colour")
                    Choices(listOf("ACCENT" to "Song colour", "PRISM" to "Prism", "WHITE" to "White", "LED" to "LED"), x.lockEqColor) { v -> ux { it.copy(lockEqColor = v) } }
                }
                Toggle("Current lyric line", "The line being sung, when the song has synced lyrics.", x.lockLyrics) { b -> ux { it.copy(lockLyrics = b) } }
                Toggle("Progress bar", null, x.lockSeek) { b -> ux { it.copy(lockSeek = b) } }
                Toggle("Battery level", "A small percentage in the top corner.", x.lockBattery) { b -> ux { it.copy(lockBattery = b) } }
                Label("Cover")
                Choices(listOf("WIDE" to "Full width", "SQUARE" to "Soft square", "ROUND" to "Vinyl", "HIDDEN" to "Glow orb"), x.lockCover) { v -> ux { it.copy(lockCover = v) } }
                Label("Background")
                Choices(listOf("AURA" to "Aurora", "ART" to "Blurred cover", "BLACK" to "Black"), x.lockBg) { v -> ux { it.copy(lockBg = v) } }
                if (x.lockBg != "BLACK") Toggle("Moving glow", "Colour behind the screen drifts slowly and swells with the bass. Turn off for a still background.", x.lockFlow) { b -> ux { it.copy(lockFlow = b) } }
            }
        }

        Section("Screen & swipe") {
            Toggle("Full screen app", "Hides the status bar in the whole app, not only in the player. Swipe down from the top edge to peek at the clock and battery.", x.fullScreenApp) { b ->
                ux { it.copy(fullScreenApp = b) }
            }
            Label("Page swipe speed")
            Choices(
                listOf("1.0" to "Normal", "1.5" to "1.5x", "2.0" to "2x", "2.5" to "2.5x", "3.0" to "3x"),
                "%.1f".format(java.util.Locale.US, x.swipeGain)
            ) { v -> ux { it.copy(swipeGain = v.toFloat()) } }
            Note("How far the page moves for each bit of finger travel when you swipe between Home, Library, EQ and Settings. 2x = you only need to swipe half the screen. Slow and fast swipes move the page the same distance.")
        }

        Section("Backup & restore") {
            var bTick by remember { mutableIntStateOf(0) }
            val bOwner = LocalLifecycleOwner.current
            DisposableEffect(bOwner) {
                val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) bTick++ }
                bOwner.lifecycle.addObserver(o); onDispose { bOwner.lifecycle.removeObserver(o) }
            }
            val bAccess = remember(bTick) { Backup.hasAccess() }
            val bScope = rememberCoroutineScope()
            var bMsg by remember { mutableStateOf<String?>(null) }
            var bBusy by remember { mutableStateOf(false) }
            val last = remember(bTick, bMsg) { Backup.lastBackupMs(ctx) }
            Toggle("Keep my data safe", "Saves your favourites, play counts, playlists, listening stats, saved lyrics and all settings in Internal storage / Khaas / backup, so they are still there after you uninstall and install a new version. It only saves when you leave the app or pause music (at most every 10 minutes); nothing runs in the background and nothing is uploaded. Needs \"All files access\".", x.autoBackup) { b ->
                ux { it.copy(autoBackup = b) }
                if (b && !bAccess) ctx.startActivity(Backup.accessIntent(ctx))
            }
            Note("Privacy: backups are currently unencrypted and stored in shared storage. Other apps with broad file access may be able to read them. Keep the Khaas backup folder private.", status = true)
            Note(
                if (!bAccess) "Not active yet: allow \"All files access\" for Khaas."
                else "Folder: Internal storage / Khaas / backup. " + (if (last > 0) "Last backup: ${android.text.format.DateUtils.getRelativeTimeSpanString(last)}." else "No backup yet."),
                status = true
            )
            if (!bAccess) {
                FilledTonalButton({ ctx.startActivity(Backup.accessIntent(ctx)) }, Modifier.padding(vertical = 4.dp)) { Text("Allow storage access") }
            } else {
                Row(Modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton({ bBusy = true; bScope.launch { bMsg = Backup.backup(ctx) ?: "Backed up just now."; bBusy = false } }, enabled = !bBusy) { Text("Back up now") }
                    OutlinedButton({ bBusy = true; bScope.launch { bMsg = Backup.restore(ctx); bBusy = false } }, enabled = !bBusy) { Text("Restore") }
                }
            }
            bMsg?.let { Note(it, status = true) }
        }

        Section("Seek bar & queue") {
            Toggle("Waveform seek bar", "Shows the song's real waveform instead of a plain line. Computed once per song in the background and cached (about 160 bytes each). Off = the normal bar.", x.waveSeek) { b -> ux { it.copy(waveSeek = b) } }
            Toggle("Up next peek", "The next two songs as small tiles under the player. Hold and drag one onto the other to swap, drag down to remove.", x.peek) { b -> ux { it.copy(peek = b) } }
        }

        Section("Stickmen") {
            Toggle("Bean characters", "Same genre scenes (love, jazz, rap, rock...) and the same themes, but the characters are round, goofy beans: everything is exaggerated, they boing, flail, trip over and pop back up. Off = the classic stickmen.", x.charStyle == "BEAN") { b -> ux { it.copy(charStyle = if (b) "BEAN" else "STICK") } }
            Toggle("Tap to react", "Tap a stickman above the cover: it jumps, the next tap makes it wave.", x.stickReact) { b -> ux { it.copy(stickReact = b) } }
            Toggle("Hats and headphones", "Beanie, sun hat, shades, headphones or a Santa hat, chosen from the time of day and the season.", x.stickAccessories) { b -> ux { it.copy(stickAccessories = b) } }
            Toggle("Dance harder when it's loud", "The prepared scenes bounce to the loudness. Needs the normal audio engine (Bit-perfect mode bypasses the level meter, so they stay calm).", x.stickLoud) { b -> ux { it.copy(stickLoud = b) } }
        }

        Section("Dynamic island") {
            Toggle("Follow app theme", "When Magenta Doodle or Spider-Verse is active, give the floating island its matching pink-heart or comic-web design. Turn this off to keep the normal black glass island.", x.islandFollowTheme) { b -> ux { it.copy(islandFollowTheme = b) } }
            Label("Show the glass island")
            Choices(listOf("OFF" to "Off", "BACKGROUND" to "In background", "ALWAYS" to "Always"), x.islandMode) { mode ->
                ux { it.copy(islandMode = mode) }
                if (mode != "OFF" && !Settings.canDrawOverlays(ctx))
                    ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            if (x.islandMode != "OFF" && !Settings.canDrawOverlays(ctx))
                Note("Needs \"Display over other apps\": tap an option again after allowing Khaas in the screen that opened.", status = true)
            Toggle("Single-line lyrics", "Shows the current lyric line in the island while a synced song plays (lyrics already on your phone; nothing is fetched online).", x.islandLyrics) { b -> ux { it.copy(islandLyrics = b) } }
            if (x.islandLyrics) Toggle("Lyrics in the expanded island", "The same line under the artist when the island is stretched.", x.islandLyricsExpanded) { b -> ux { it.copy(islandLyricsExpanded = b) } }
            Toggle("Stretch on song change", "The pill grows for a moment when the song changes, then shrinks back.", x.islandExpandOnChange) { b -> ux { it.copy(islandExpandOnChange = b) } }
            Toggle("Mini stickman", null, x.islandShowStick) { b -> ux { it.copy(islandShowStick = b) } }
            Toggle("Mini waveform", "Bars that follow the loudness.", x.islandShowWave) { b -> ux { it.copy(islandShowWave = b) } }
            Toggle("Show at the bottom", null, x.islandAtBottom) { b -> ux { it.copy(islandAtBottom = b) } }
            Label("Distance from the edge: ${x.islandOffsetDp} dp")
            GlassSlider(x.islandOffsetDp.toFloat(), { v -> ux { it.copy(islandOffsetDp = v.roundToInt()) } }, valueRange = 0f..120f)
            Label("Size: ${(x.islandScale * 100).roundToInt()}%")
            GlassSlider(x.islandScale, { v -> ux { it.copy(islandScale = (v * 20f).roundToInt() / 20f) } }, valueRange = 0.8f..1.3f)
            Label("Opacity: ${(x.islandOpacity * 100).roundToInt()}%")
            GlassSlider(x.islandOpacity, { v -> ux { it.copy(islandOpacity = v) } }, valueRange = 0f..1f)
            val acts = listOf("EXPAND" to "Expand", "OPEN" to "Open Khaas", "PLAYPAUSE" to "Play / pause", "NONE" to "Nothing")
            Label("Tap"); Choices(acts, x.islandTap) { v -> ux { it.copy(islandTap = v) } }
            Label("Double tap"); Choices(acts, x.islandDouble) { v -> ux { it.copy(islandDouble = v) } }
            Label("Long press"); Choices(acts, x.islandLong) { v -> ux { it.copy(islandLong = v) } }
            Toggle("Swipe left / right", "Next / previous song.", x.islandSwipeX) { b -> ux { it.copy(islandSwipeX = b) } }
            Toggle("Swipe up to tuck away", "Hides the island until the next song. Swipe down expands it.", x.islandSwipeUp) { b -> ux { it.copy(islandSwipeUp = b) } }
        }

        Section("Sleep") {
            Toggle("Pause when I fall asleep", "Phone still and untouched for ${p.sleepMinutes} min, then fades out", p.sleepDetect) { b -> up { it.copy(sleepDetect = b) } }
            var mins by remember(p.sleepMinutes) { mutableFloatStateOf(p.sleepMinutes.toFloat()) }
            GlassSlider(mins, { mins = it }, onValueChangeFinished = { up { it.copy(sleepMinutes = mins.roundToInt()) } }, valueRange = 5f..90f)
        }

        Section("Music file access") {
            var tick by remember { mutableIntStateOf(0) }
            val owner = LocalLifecycleOwner.current
            DisposableEffect(owner) {
                val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
                owner.lifecycle.addObserver(o); onDispose { owner.lifecycle.removeObserver(o) }
            }
            val granted = remember(tick) { android.os.Environment.isExternalStorageManager() }
            Toggle("Read folder cover images",
                "Read cover.jpg / folder.jpg from the music folder. Lyric files (.lrc / .elrc) next to a song are read automatically once \"All files access\" is allowed. New lyric edits and downloaded covers are written into the music file itself. Needs \"All files access\".",
                p.saveNextToMusic) { b ->
                if (b && !granted) {
                    ctx.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                up { it.copy(saveNextToMusic = b) }
            }
            Note(if (granted) "All files access: granted" else "All files access: not granted yet (tap the switch, then allow Khaas)", status = true)
            Note("New lyric edits are embedded in the song file. Downloaded covers are embedded where the music format supports it. Existing .lrc/.elrc files are read (any text encoding); Khaas only creates .elrc files (word-synced lyrics, see Lyrics), never .lrc or cover.jpg files.")
        }

        Section("Animation preparation") {
            Note("Khaas can precompute all its stickman and bean stories at a 90 FPS master rate and reuse the prepared drawings during playback (about 50 MB in a local size test). The original procedural renderer stays available as a fallback.")
            Text(
                if (p.animationCacheTreeUri.isNullOrBlank()) "Storage location: private Khaas app storage"
                else "Storage location: your selected Khaas folder",
                fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp)
            )
            Note("The folder picker grants access only to the directory you choose. Khaas does not need whole-device storage access to prepare animations. Your music files are not modified.")
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassOutlinedButton(onClick = { folderPicker.launch(null) }, modifier = Modifier.weight(1f)) { Text("Choose folder") }
                GlassOutlinedButton(onClick = {
                    p.animationCacheTreeUri?.let { old ->
                        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        runCatching { ctx.contentResolver.releasePersistableUriPermission(Uri.parse(old), flags) }
                    }
                    up { it.copy(animationCacheTreeUri = null) }
                    AnimationCache.enqueue(ctx.applicationContext, null)
                }, modifier = Modifier.weight(1f)) { Text("Use private storage") }
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassButton(onClick = { AnimationCache.enqueue(ctx.applicationContext, p.animationCacheTreeUri) }, enabled = !cacheRunning) {
                    Text(if (cacheReady) "Rebuild animation cache" else "Prepare animations")
                }
                if (cacheRunning) Text("Preparing…", fontSize = 12.sp, color = dim, modifier = Modifier.align(Alignment.CenterVertically))
            }
            if (cacheRunning || cacheProgress > 0 || cacheReady || cacheFailed != null) {
                GlassProgress(cacheProgress / 100f, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                Text(
                    when {
                        cacheRunning -> "$cacheProgress% · ${cacheSucceeded} of ${cacheWorkInfos.size} episodes completed"
                        cacheReady -> "Animation library is ready. Cached frames will be used when available."
                        cacheFailed != null -> "Preparation stopped: $cacheFailed"
                        else -> "$cacheProgress% prepared"
                    },
                    fontSize = 11.sp, color = dim, modifier = Modifier.padding(top = 2.dp, bottom = 4.dp)
                )
            } else {
                Note("Preparation is optional. The procedural animations continue to work while the cache is being prepared or if you skip it.")
            }
        }

        Section("Storage") {
            Text(if (vm.cacheText.isBlank()) "Measuring…" else "Cache: ${vm.cacheText}", fontSize = 13.sp)
            Note("Lens cache (glass edges, aurora) is stored in private app storage: files/khaas/lens-cache. If you chose an animation folder, a copy is kept in its Khaas/LensCache folder, so a reinstall restores it instead of recomputing.")
            Note("Downloaded covers and lyrics can be re-fetched any time. Your own edited lyrics and your music are never touched.")
            FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                GlassButton({ vm.clearCache() }) { Text("Clear cache") }
                GlassOutlinedButton({ vm.clearLensCache() }) { Text("Clear lens cache") }
                GlassOutlinedButton({ vm.scan() }) { Text(if (vm.scanning) "Scanning…" else "Rescan music") }
            }
            vm.scanMessage?.let { Note(it, status = true) }
        }
        Section("Privacy") {
            val priv by rememberExtra()
            Toggle("Offline mode", "Khaas never uses the internet: no online lyrics, covers, translation or downloads. Nothing about your music leaves the phone. Your own files, saved lyrics and everything already downloaded keep working. Off = online features work as set.", priv.offlineMode) { b -> saveExtra(ctx) { it.copy(offlineMode = b) } }
            Note("Khaas has no ads, no tracking and no analytics, and it asks for no camera or contacts. When online features are on, only the song title and artist are sent to the lyrics and cover sites.")
        }
        Section("About") {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 40.dp).clip(RoundedCornerShape(10.dp)).clickable { showAbout = true },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("About", Modifier.weight(1f), fontSize = 14.sp)
                Icon(Icons.Default.ChevronRight, null, Modifier.size(20.dp), tint = dim)
            }
        }
        Spacer(Modifier.height(20.dp))
    }
    }
    if (showAbout) AboutDialog(animate = !p.powerSaver) { showAbout = false }
}
