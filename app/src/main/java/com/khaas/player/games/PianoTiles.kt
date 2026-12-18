package com.khaas.player.games

import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.withFrameNanos
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.khaas.player.data.Db
import com.khaas.player.data.EnvelopeRepo
import com.khaas.player.data.Track
import com.khaas.player.ui.AppState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

private val PULSE_LANE_TINTS = listOf(
    Color(0xFF24233D), Color(0xFF1D293B), Color(0xFF292139), Color(0xFF1C2C32)
)

/** A tile can be hit this long before / after the moment it reaches the line (so tapping the visible tile body works). */
private const val PULSE_EARLY_MS = 650L
private const val PULSE_LATE_MS = 205L

/**
 * One shared, smoothed song clock for drawing, touch and miss detection. MediaPlayer.currentPosition is coarse and
 * jumpy, so between reports we extrapolate with the system clock and only re-sync gently (or hard after a seek).
 */
private class PulseClock(private val player: MediaPlayer, startMs: Long) {
    private var anchorMs = startMs.toDouble()
    private var anchorNs = System.nanoTime()
    var playing = false
        private set

    fun now(): Long {
        val nowNs = System.nanoTime()
        val isPlaying = runCatching { player.isPlaying }.getOrDefault(false)
        val raw = if (isPlaying) runCatching { player.currentPosition.toDouble() }.getOrNull() else null
        if (!isPlaying || raw == null) {
            if (playing) anchorNs = nowNs
            playing = false
            anchorNs = nowNs
            return anchorMs.toLong()
        }
        if (!playing) { playing = true; anchorMs = raw; anchorNs = nowNs; return raw.toLong() }
        val estimate = anchorMs + (nowNs - anchorNs) / 1_000_000.0
        val diff = raw - estimate
        anchorMs = if (kotlin.math.abs(diff) > 90.0) raw else estimate + diff * 0.08
        anchorNs = nowNs
        return anchorMs.toLong()
    }
}

/** Tiles are sorted by time, so everything near "now" is found without scanning the whole song. */
private fun firstTileAtOrAfter(tiles: List<PulseTile>, timeMs: Long): Int {
    var lo = 0
    var hi = tiles.size
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (tiles[mid].note.timeMs < timeMs) lo = mid + 1 else hi = mid
    }
    return lo
}

private enum class HitGrade(val label: String, val points: Int) {
    PERFECT("PERFECT", 100), GREAT("GREAT", 70), GOOD("GOOD", 40)
}

private data class PulseHitEffect(val atMs: Long, val lane: Int, val color: Color)

private class PulseTile(val note: PulseNoteSpec) {
    var state by mutableIntStateOf(0) // 0 waiting, 1 hit, 2 missed, 3 held/slide active
    var finger by mutableLongStateOf(-1L)
    var grade: HitGrade = HitGrade.GOOD
    var slideMoved by mutableStateOf(false)
}

@Composable
fun PianoTiles(onExit: () -> Unit) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var songCount by remember { mutableIntStateOf(1) }
    var lengthSeconds by remember { mutableIntStateOf(30) }
    var customLength by remember { mutableStateOf("") }
    var difficulty by remember { mutableStateOf(PulseDifficulty.GROOVE) }
    var songs by remember { mutableStateOf(emptyList<Track>()) }
    var songIndex by remember { mutableIntStateOf(0) }
    var tiles by remember { mutableStateOf<List<PulseTile>?>(null) }
    var segmentStartMs by remember { mutableLongStateOf(0L) }
    var score by remember { mutableIntStateOf(0) }
    var hits by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(0) }
    var combo by remember { mutableIntStateOf(0) }
    var bestCombo by remember { mutableIntStateOf(0) }
    var perfects by remember { mutableIntStateOf(0) }
    var greats by remember { mutableIntStateOf(0) }
    var goods by remember { mutableIntStateOf(0) }
    var misses by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var lastGrade by remember { mutableStateOf("") }
    var best by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var userPaused by remember { mutableStateOf(false) }
    var sessionJob by remember { mutableStateOf<Job?>(null) }
    var library by remember { mutableStateOf(emptyList<Track>()) }
    var picked by remember { mutableStateOf(emptyList<Track>()) }
    var picking by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        library = withContext(Dispatchers.IO) { Db.get(ctx).tracks().songsAtLeast(20_000L) }
    }

    LaunchedEffect(lastGrade) {
        if (lastGrade.isNotEmpty()) {
            kotlinx.coroutines.delay(850L)
            lastGrade = ""
        }
    }

    fun multiplier(): Int = when {
        combo >= 30 -> 4
        combo >= 16 -> 3
        combo >= 8 -> 2
        else -> 1
    }

    fun registerHit(grade: HitGrade) {
        hits++
        when (grade) { HitGrade.PERFECT -> perfects++; HitGrade.GREAT -> greats++; HitGrade.GOOD -> goods++ }
        combo++
        bestCombo = max(bestCombo, combo)
        score += grade.points * multiplier()
        lastGrade = grade.label
        view.performHapticFeedback(if (grade == HitGrade.PERFECT) HapticFeedbackConstants.LONG_PRESS else HapticFeedbackConstants.KEYBOARD_TAP)
    }

    fun registerMiss(counted: Boolean = true) {
        if (counted) misses++
        combo = 0
        score = max(0, score - 20)
        lastGrade = "MISS"
        view.performHapticFeedback(HapticFeedbackConstants.REJECT)
    }

    fun finishGame() {
        sessionJob = null
        tiles = null
        busy = false
        val accuracy = if (total > 0) hits * 100 / total else 0
        val rank = when { accuracy >= 95 -> "S"; accuracy >= 85 -> "A"; accuracy >= 70 -> "B"; accuracy >= 50 -> "C"; else -> "D" }
        status = "Rank $rank · Score $score · $accuracy% accuracy · best combo $bestCombo\nPerfect $perfects · Great $greats · Good $goods · Miss $misses"
        best = recordBest(ctx, "pulse_${difficulty.name}_${songs.size}_$lengthSeconds", score)
        val line = "Khaas Pulse (${difficulty.label}, ${songs.size} song${if (songs.size == 1) "" else "s"}): $score · $hits/$total · combo $bestCombo"
        scope.launch(Dispatchers.IO) { saveGame(File(ctx.filesDir, "games"), line) }
    }

    fun loadNext() {
        sessionJob = scope.launch {
            busy = true
            val song = songs.getOrNull(songIndex)
            if (song == null) { finishGame(); return@launch }
            status = "Analysing ${song.title}…"
            val selectedLength = if (lengthSeconds == 0) song.durationMs else min(lengthSeconds * 1000L, song.durationMs)
            val maxStart = (song.durationMs - selectedLength).coerceAtLeast(0L)
            val from = if (maxStart == 0L) 0L else Random.nextLong(maxStart + 1L)
            val to = min(song.durationMs, from + selectedLength)
            val cacheFile = PulseBeatmapCache.file(File(ctx.filesDir, "games"), song.mediaId, song.durationMs, difficulty)
            var beatmap = withContext(Dispatchers.IO) { PulseBeatmapCache.read(cacheFile) }
            if (beatmap == null || beatmap.notes.isEmpty()) {
                val envelope = EnvelopeRepo.get(ctx, song.mediaId, song.uri, song.durationMs)
                beatmap = if (envelope != null) {
                    withContext(Dispatchers.Default) {
                        PulseBeatmapGenerator.generate(envelope.db, envelope.hopMs, 0L, song.durationMs, difficulty)
                    }
                } else {
                    // Keep unsupported local formats playable with a clearly approximate practice grid.
                    PulseBeatmapGenerator.fallback(song.durationMs, difficulty)
                }
                withContext(Dispatchers.IO) { PulseBeatmapCache.write(cacheFile, beatmap) }
            }
            val made = beatmap?.notes.orEmpty().filter { it.timeMs in from until to }.map(::PulseTile)
            if (made.isEmpty()) {
                songIndex++
                if (songIndex < songs.size) loadNext() else finishGame()
                return@launch
            }
            total += made.size
            segmentStartMs = from
            tiles = made
            busy = false
            status = ""
            userPaused = false
        }
    }

    fun start() {
        sessionJob?.cancel()
        sessionJob = scope.launch {
            busy = true
            status = "Finding songs in your library…"
            val all = library.ifEmpty {
                withContext(Dispatchers.IO) { Db.get(ctx).tracks().songsAtLeast(20_000L) }
            }
            songs = if (picked.isNotEmpty()) picked else withContext(Dispatchers.Default) { all.shuffled().take(songCount) }
            if (songs.isEmpty()) {
                busy = false
                status = "No playable songs found in your library."
                return@launch
            }
            songIndex = 0
            score = 0; hits = 0; total = 0; combo = 0; bestCombo = 0
            perfects = 0; greats = 0; goods = 0; misses = 0
            best = null
            loadNext()
        }
    }

    fun stopSession() {
        sessionJob?.cancel()
        sessionJob = null
        tiles = null
        busy = false
    }

    BackHandler(enabled = picking) { picking = false }
    BackHandler(enabled = !picking) { if (tiles != null || busy) { stopSession(); status = "" } else onExit() }

    val activeTiles = tiles
    if (activeTiles != null) {
        val song = songs.getOrNull(songIndex)
        if (song == null) { LaunchedEffect(Unit) { finishGame() }; return }
        val mp = remember(activeTiles) { MediaPlayer() }
        var prepared by remember(activeTiles) { mutableStateOf(false) }
        var started by remember(activeTiles) { mutableStateOf(false) }
        var ended by remember(activeTiles) { mutableStateOf(false) }
        var resumeAfterFocus by remember(activeTiles) { mutableStateOf(false) }
        val clock = remember(activeTiles, mp) { PulseClock(mp, segmentStartMs) }

        DisposableEffect(activeTiles) {
            view.keepScreenOn = true
            onDispose { view.keepScreenOn = false }
        }

        DisposableEffect(activeTiles, mp) {
            val manager = ctx.getSystemService(AudioManager::class.java)
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            var focusGranted = false
            val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
                when (change) {
                    AudioManager.AUDIOFOCUS_LOSS,
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                        if (runCatching { mp.isPlaying }.getOrDefault(false)) {
                            resumeAfterFocus = change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
                            runCatching { mp.pause() }
                        }
                    }
                    AudioManager.AUDIOFOCUS_GAIN -> {
                        focusGranted = true
                        if (resumeAfterFocus && AppState.foreground && !userPaused) {
                            resumeAfterFocus = false
                            runCatching { mp.start(); started = true }
                        }
                    }
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> Unit
                }
            }
            val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attrs)
                .setOnAudioFocusChangeListener(focusListener)
                .build()
            focusGranted = manager.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            var disposed = false
            runCatching {
                mp.setAudioAttributes(attrs)
                mp.setDataSource(ctx, Uri.parse(song.uri))
                mp.setOnErrorListener { _, _, _ -> ended = true; true }
                mp.setOnCompletionListener { ended = true }
                mp.setOnPreparedListener { prepared = true; it.seekTo(segmentStartMs.coerceAtLeast(0L), MediaPlayer.SEEK_CLOSEST) }
                mp.setOnSeekCompleteListener {
                    if (!disposed && focusGranted && AppState.foreground && !userPaused) {
                        runCatching { it.start(); started = true }
                    } else if (!disposed) {
                        resumeAfterFocus = true
                    }
                }
                mp.prepareAsync()
            }.onFailure { status = "Couldn't play ${song.title}: ${it.message ?: "unsupported audio"}"; ended = true }
            onDispose {
                disposed = true
                runCatching { mp.setOnPreparedListener(null) }
                runCatching { if (mp.isPlaying) mp.stop() }
                runCatching { mp.release() }
                runCatching { manager.abandonAudioFocusRequest(focusRequest) }
            }
        }

        LaunchedEffect(activeTiles, prepared, started, AppState.foreground, userPaused) {
            if (!prepared) return@LaunchedEffect
            val endMs = min(song.durationMs, activeTiles.last().note.timeMs + activeTiles.last().note.durationMs + 1_300L)
            var scan = 0
            while (isActive && !ended && AppState.foreground) {
                // ~30 Hz is plenty for miss detection; the 60 fps work happens only in the playfield draw.
                kotlinx.coroutines.delay(33L)
                if (!started || userPaused || !runCatching { mp.isPlaying }.getOrDefault(false)) {
                    kotlinx.coroutines.delay(70L)
                    continue
                }
                val position = clock.now()
                // tiles are sorted by time: only the few near "now" can still be missed
                while (scan < activeTiles.size && (activeTiles[scan].state == 1 || activeTiles[scan].state == 2)) scan++
                var i = scan
                while (i < activeTiles.size) {
                    val tile = activeTiles[i]
                    if (tile.note.timeMs > position + PULSE_EARLY_MS + 50L) break
                    if (tile.state == 0 && position - tile.note.timeMs > PULSE_LATE_MS) {
                        tile.state = 2
                        registerMiss()
                    } else if (tile.state == 3 && position - (tile.note.timeMs + tile.note.durationMs) > 260L) {
                        tile.state = 2
                        registerMiss()
                    }
                    i++
                }
                if (position >= endMs || ended) break
            }
            if (isActive && AppState.foreground) {
                activeTiles.forEach { tile ->
                    if (tile.state == 0 || tile.state == 3) { tile.state = 2; registerMiss() }
                }
                songIndex++
                if (songIndex < songs.size) { tiles = null; loadNext() } else finishGame()
            }
        }

        LaunchedEffect(AppState.foreground, activeTiles) {
            if (!AppState.foreground && started && runCatching { mp.isPlaying }.getOrDefault(false)) {
                resumeAfterFocus = true
                runCatching { mp.pause() }
            } else if (AppState.foreground && resumeAfterFocus && !userPaused && prepared) {
                resumeAfterFocus = false
                runCatching { mp.start(); started = true }
            }
        }

        Column(Modifier.fillMaxSize().background(Color(0xFF080A12)).systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text("Khaas Pulse", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                    Text("${song.title} · ${song.artist}", color = Color.White.copy(alpha = 0.68f), maxLines = 1)
                }
                Column(horizontalAlignment = androidx.compose.ui.Alignment.End) {
                    Text(score.toString(), color = Color(0xFFFF858C), fontSize = 24.sp, fontWeight = FontWeight.Black)
                    Text("${if (total > 0) hits * 100 / total else 0}% · x${multiplier()}", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
                }
            }
            if (userPaused) Text("PAUSED", Modifier.fillMaxWidth().padding(bottom = 4.dp), color = Color.White.copy(alpha = 0.8f), textAlign = TextAlign.Center, fontWeight = FontWeight.ExtraBold)
            else if (lastGrade.isNotEmpty()) Text(lastGrade, Modifier.fillMaxWidth().padding(bottom = 4.dp), color = if (lastGrade == "MISS") Color(0xFFFF667A) else Color(0xFFFFD166), textAlign = TextAlign.Center, fontWeight = FontWeight.ExtraBold)
            val targetLeadMs = (1500f - (multiplier() - 1) * 115f).coerceAtLeast(1_050f)
            PulsePlayfield(
                tiles = activeTiles,
                clock = clock,
                startMs = segmentStartMs,
                targetLeadMs = targetLeadMs,
                onHit = { tile, grade -> tile.state = 1; registerHit(grade) },
                onHoldStart = { tile, grade, finger -> tile.state = 3; tile.grade = grade; tile.finger = finger },
                onHoldComplete = { tile -> tile.state = 1; registerHit(tile.grade) },
                onMiss = { tile -> tile.state = 2; registerMiss() },
                onWrongTap = { registerMiss(false) },
                modifier = Modifier.weight(1f).fillMaxWidth()
            )
            Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("${songIndex + 1}/${songs.size} songs · ${difficulty.label}", color = Color.White.copy(alpha = 0.65f))
                TextButton(onClick = {
                    if (runCatching { mp.isPlaying }.getOrDefault(false)) { mp.pause(); userPaused = true }
                    else if (prepared) { runCatching { mp.start() }; userPaused = false; started = true }
                }) { Text(if (userPaused) "Resume" else "Pause") }
                TextButton(onClick = { stopSession(); onExit() }) { Text("Exit") }
            }
        }
        return
    }

    if (picking) {
        val shown = remember(library, query) {
            val q = query.trim()
            if (q.isEmpty()) library else library.filter { it.title.contains(q, true) || it.artist.contains(q, true) || it.album.contains(q, true) }
        }
        Column(Modifier.fillMaxSize().background(Color(0xFF080A12)).systemBarsPadding().padding(16.dp)) {
            Text("Choose songs", fontSize = 26.sp, fontWeight = FontWeight.Black, color = Color.White)
            Text("Tap songs in the order you want to play them (up to 10).", color = Color.White.copy(alpha = 0.7f))
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                label = { Text("Search title, artist or album") },
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
            )
            if (library.isEmpty()) Text("No playable songs found in your library.", color = Color(0xFFFFD166))
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                items(shown, key = { it.mediaId }) { track ->
                    val index = picked.indexOfFirst { it.mediaId == track.mediaId }
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable {
                                picked = if (index >= 0) picked.filterNot { it.mediaId == track.mediaId }
                                else if (picked.size < 10) picked + track else picked
                            }
                            .padding(vertical = 10.dp, horizontal = 4.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                    ) {
                        Text(if (index >= 0) "${index + 1}" else "○", color = if (index >= 0) Color(0xFF7EE0B5) else Color.White.copy(alpha = 0.5f), fontWeight = FontWeight.Bold, modifier = Modifier.width(32.dp))
                        Column(Modifier.weight(1f)) {
                            Text(track.title, color = Color.White, maxLines = 1)
                            Text(track.artist, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, maxLines = 1)
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { picked = emptyList() }, modifier = Modifier.weight(1f)) { Text("Clear") }
                Button(onClick = { picking = false }, modifier = Modifier.weight(1f)) { Text("Done (${picked.size})") }
            }
        }
        return
    }

    Column(
        Modifier.fillMaxSize().background(Color(0xFF080A12)).systemBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Khaas Pulse", fontSize = 32.sp, fontWeight = FontWeight.Black, color = Color.White)
        Text("Play your library as a rhythm game. Notes are placed using tempo and onset analysis, then cached for instant rematches.", color = Color.White.copy(alpha = 0.72f))
        Text("Difficulty", color = Color.White, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PulseDifficulty.values().forEach { option ->
                FilterChip(selected = difficulty == option, onClick = { difficulty = option }, label = { Text(option.label) })
            }
        }
        Text("Songs", color = Color.White, fontWeight = FontWeight.Bold)
        if (picked.isEmpty()) {
            Text("Random songs from your library", color = Color.White.copy(alpha = 0.7f))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1, 2, 3, 5).forEach { option -> FilterChip(selected = songCount == option, onClick = { songCount = option }, label = { Text("$option") }) }
            }
        } else {
            picked.forEachIndexed { i, t ->
                Text("${i + 1}. ${t.title} · ${t.artist}", color = Color(0xFF7EE0B5), maxLines = 1)
            }
        }
        OutlinedButton(onClick = { query = ""; picking = true }, modifier = Modifier.fillMaxWidth()) {
            Text(if (picked.isEmpty()) "Choose songs" else "Change songs (${picked.size})")
        }
        if (picked.isNotEmpty()) TextButton(onClick = { picked = emptyList() }) { Text("Use random songs instead") }
        Text("Length per song", color = Color.White, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(15, 30, 60, 0).forEach { option -> FilterChip(selected = lengthSeconds == option && customLength.isEmpty(), onClick = { lengthSeconds = option; customLength = "" }, label = { Text(if (option == 0) "Full song" else "${option}s") }) }
        }
        OutlinedTextField(
            value = customLength,
            onValueChange = { value -> customLength = value.filter(Char::isDigit).take(4); customLength.toIntOrNull()?.takeIf { it >= 5 }?.let { lengthSeconds = it } },
            label = { Text("Custom seconds (5+)") }, singleLine = true
        )
        if (status.isNotBlank()) Text(status, color = Color(0xFFFFD166))
        best?.let { Text(it.second, color = Color(0xFF7EE0B5), fontWeight = FontWeight.SemiBold) }
        Button(onClick = ::start, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text(if (busy) "Preparing…" else "Start Pulse") }
        best?.let { OutlinedButton(onClick = ::start, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Play again") } }
        OutlinedButton(onClick = onExit, modifier = Modifier.fillMaxWidth()) { Text("Back to games") }
    }
    if (best?.first == true) Confetti()
}

@Composable
private fun PulsePlayfield(
    tiles: List<PulseTile>,
    clock: PulseClock,
    startMs: Long,
    targetLeadMs: Float,
    onHit: (PulseTile, HitGrade) -> Unit,
    onHoldStart: (PulseTile, HitGrade, Long) -> Unit,
    onHoldComplete: (PulseTile) -> Unit,
    onMiss: (PulseTile) -> Unit,
    onWrongTap: () -> Unit,
    modifier: Modifier = Modifier
) {
    val framePosition = remember(tiles) { mutableLongStateOf(startMs) }
    val hitEffects = remember(tiles) { mutableStateListOf<PulseHitEffect>() }
    val holds = remember(tiles) { ArrayList<PulseTile>(4) }
    val density = LocalDensity.current
    val minTileHeight = remember(density) { with(density) { 56.dp.toPx() } }
    val leadMs by animateFloatAsState(targetLeadMs, animationSpec = tween(360), label = "pulse-note-speed")

    fun addHitEffect(lane: Int, atMs: Long, grade: HitGrade) {
        hitEffects.removeAll { atMs - it.atMs > 500L }
        val color = when (grade) {
            HitGrade.PERFECT -> Color(0xFFFFD166)
            HitGrade.GREAT -> Color(0xFF75D9FF)
            HitGrade.GOOD -> Color(0xFFFF858C)
        }
        hitEffects.add(PulseHitEffect(atMs, lane, color))
    }

    LaunchedEffect(tiles, clock) {
        while (isActive) {
            framePosition.longValue = clock.now()
            if (clock.playing) withFrameNanos { } else kotlinx.coroutines.delay(48L)
        }
    }

    Canvas(modifier.pointerInput(tiles) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                val time = clock.now()
                if (!clock.playing) {
                    // not started yet / paused: taps must neither score nor cost points
                    for (change in event.changes) if (change.changedToDown() || change.changedToUpIgnoreConsumed()) change.consume()
                    continue
                }
                for (change in event.changes) {
                    val laneWidth = size.width / 4f
                    val lane = (change.position.x / laneWidth).toInt().coerceIn(0, 3)
                    if (change.changedToDown()) {
                        // Lane based: tapping a visible tile anywhere in its lane counts (not only on the hit line).
                        var tile: PulseTile? = null
                        var k = firstTileAtOrAfter(tiles, time - PULSE_LATE_MS)
                        while (k < tiles.size) {
                            val candidate = tiles[k++]
                            if (candidate.note.timeMs - time > PULSE_EARLY_MS) break
                            if (candidate.state == 0 && candidate.note.lane == lane) { tile = candidate; break }
                        }
                        if (tile == null) {
                            onWrongTap()
                        } else {
                            val delta = abs(tile.note.timeMs - time)
                            val grade = when {
                                delta <= 55L -> HitGrade.PERFECT
                                delta <= 115L -> HitGrade.GREAT
                                else -> HitGrade.GOOD
                            }
                            if (tile.note.kind == PulseNoteKind.HOLD || tile.note.kind == PulseNoteKind.SLIDE) {
                                onHoldStart(tile, grade, change.id.value)
                                holds.removeAll { it.state != 3 }
                                holds.add(tile)
                            } else {
                                addHitEffect(lane, time, grade)
                                onHit(tile, grade)
                            }
                        }
                        change.consume()
                    } else if (change.pressed) {
                        val held = holds.firstOrNull { it.state == 3 && it.finger == change.id.value }
                        if (held?.note?.kind == PulseNoteKind.SLIDE && lane == held.note.endLane) {
                            held.slideMoved = true
                        }
                    } else if (change.changedToUpIgnoreConsumed()) {
                        val held = holds.firstOrNull { it.state == 3 && it.finger == change.id.value }
                        if (held != null) {
                            val releaseDelta = (held.note.timeMs + held.note.durationMs - time)
                            val success = when (held.note.kind) {
                                PulseNoteKind.HOLD -> releaseDelta <= 250L && releaseDelta >= -260L
                                PulseNoteKind.SLIDE -> held.slideMoved && releaseDelta <= 250L && releaseDelta >= -260L
                                else -> false
                            }
                            if (success) {
                                addHitEffect(held.note.lane, time, held.grade)
                                onHoldComplete(held)
                            } else onMiss(held)
                            holds.remove(held)
                        }
                        change.consume()
                    }
                }
            }
        }
    }) {
        val laneWidth = size.width / 4f
        val hitLine = size.height * 0.82f
        val travel = hitLine.coerceAtLeast(1f)
        val now = framePosition.longValue
        drawRect(Color(0xFF090C16))
        for (lane in 0..3) {
            val left = lane * laneWidth
            val tint = PULSE_LANE_TINTS[lane]
            drawRect(tint.copy(alpha = 0.20f), Offset(left, 0f), Size(laneWidth, size.height))
        }
        for (lane in 1..3) drawLine(Color.White.copy(alpha = 0.12f), Offset(lane * laneWidth, 0f), Offset(lane * laneWidth, size.height), 1.2f)
        drawLine(Color(0xFFFF858C), Offset(0f, hitLine), Offset(size.width, hitLine), 4f)
        drawLine(Color(0xFFFF858C).copy(alpha = 0.15f), Offset(0f, hitLine + 5f), Offset(size.width, hitLine + 5f), 12f)
        hitEffects.forEach { effect ->
            val age = (now - effect.atMs).coerceIn(0L, 420L) / 420f
            val center = Offset(effect.lane * laneWidth + laneWidth / 2f, hitLine)
            drawCircle(effect.color.copy(alpha = 0.22f * (1f - age)), radius = 15f + age * 48f, center = center)
            drawCircle(Color.White.copy(alpha = 0.35f * (1f - age)), radius = 3f + age * 8f, center = center)
        }

        val lead = leadMs.coerceAtLeast(700f)
        var index = firstTileAtOrAfter(tiles, now - 1_500L)
        while (index < tiles.size) {
            val tile = tiles[index++]
            if (tile.note.timeMs - now > lead + 250f) break
            if (tile.state == 1 || tile.state == 2) continue
            val until = tile.note.timeMs - now
            val centerY = hitLine - (until / lead) * travel
            val lengthPx = (tile.note.durationMs / lead * travel).coerceAtLeast(0f)
            val heightPx = max(minTileHeight, lengthPx)
            val top = centerY - heightPx
            // A held tile is eaten by the hit line instead of jumping below it.
            val bottom = if (tile.state == 3) min(centerY, hitLine) else centerY
            if (bottom < -20f || top > size.height + 20f || (tile.state == 3 && bottom - top < 6f)) continue
            val laneLeft = tile.note.lane * laneWidth
            val horizontalPad = 7f
            val color = when (tile.note.kind) {
                PulseNoteKind.HOLD -> Color(0xFFFFC857)
                PulseNoteKind.SLIDE -> Color(0xFF75D9FF)
                PulseNoteKind.DOUBLE -> Color(0xFFB59BFF)
                else -> Color(0xFFFF858C)
            }
            drawRoundRect(color.copy(alpha = 0.18f), Offset(laneLeft + 2f, top - 3f), Size(laneWidth - 4f, bottom - top + 6f), CornerRadius(18f))
            drawRoundRect(color, Offset(laneLeft + horizontalPad, top), Size(laneWidth - horizontalPad * 2f, bottom - top), CornerRadius(15f))
            if (tile.note.kind == PulseNoteKind.SLIDE) {
                val endX = tile.note.endLane * laneWidth + laneWidth / 2f
                val startX = laneLeft + laneWidth / 2f
                drawLine(Color(0xFF10202B), Offset(startX, (top + bottom) / 2f), Offset(endX, (top + bottom) / 2f), 5f)
            }
            if (tile.note.kind == PulseNoteKind.DOUBLE) {
                drawCircle(Color.White, radius = 4f, center = Offset(laneLeft + laneWidth / 2f, (top + bottom) / 2f))
            }
        }
    }
}
