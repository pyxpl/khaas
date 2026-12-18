package com.khaas.player.games

import android.media.*
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants as Haptic
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.khaas.player.data.*
import com.khaas.player.ui.*
import kotlinx.coroutines.*
import com.khaas.player.lyrics.LyricsRepository
import com.khaas.player.lyrics.TrackInfo
import org.json.JSONObject
import java.io.File

object Games { var open by mutableStateOf(false) }

private enum class Mode(val title: String, val icon: String, val color: Long) {
    SONG("Guess the Song", "🎧", 0xFF6C5CE7), HOOK("Hook Hunt", "🎯", 0xFFFF858C), INTRO("Intro Rush", "⚡", 0xFFE17055), REVERSE("Reverse Audio", "⏪", 0xFF0984E3),
    SLOW("Slowed Mode", "🐢", 0xFF00897B), ARTIST("Artist Match", "🎤", 0xFFB8860B), FILL("Lyric Fill-in", "✍️", 0xFF2E7D32),
    FINISH("Finish the Line", "📜", 0xFFC2185B), DECADE("Guess the Decade", "📅", 0xFF5D4037), LONGER("Which is Longer?", "⏱️", 0xFF455A64);
    val lyric get() = this == FILL || this == FINISH
    val audio get() = !lyric && this != LONGER
}
private enum class Phase { SETUP, READY, PLAY, ANSWER, RESULT }

internal fun saveGame(dir: File, line: String): List<String> {
    dir.mkdirs()
    File(dir, "${System.currentTimeMillis()}.json").writeText(JSONObject().put("line", line).toString())
    return syncHistory(dir)
}

private fun bestHookStartMs(db: FloatArray, hopMs: Int, durationMs: Long): Long {
    if (db.isEmpty() || hopMs <= 0) return (durationMs * 0.28f).toLong()
    val frames = minOf(db.size, (durationMs / hopMs).toInt().coerceAtLeast(1))
    val window = (10_000 / hopMs).coerceAtLeast(1).coerceAtMost(frames)
    val first = ((durationMs * 0.15) / hopMs).toInt().coerceIn(0, (frames - window).coerceAtLeast(0))
    val last = ((durationMs - 10_000L).coerceAtLeast(0L) / hopMs).toInt().coerceIn(first, (frames - window).coerceAtLeast(first))
    val prefix = DoubleArray(frames + 1)
    for (i in 0 until frames) prefix[i + 1] = prefix[i] + db[i]
    var best = first
    var bestMean = Double.NEGATIVE_INFINITY
    for (start in first..last) {
        val mean = (prefix[start + window] - prefix[start]) / window
        if (mean > bestMean) { bestMean = mean; best = start }
    }
    return (best * hopMs.toLong()).coerceIn(0L, (durationMs - 10_000L).coerceAtLeast(0L))
}

/** One file per game, never rewritten or deleted by the app; copied both ways with Khaas/backup/games. */
private fun syncHistory(local: File): List<String> {
    local.mkdirs()
    if (Backup.hasAccess()) runCatching {
        val b = File(Backup.folder(), "games").apply { mkdirs() }
        for ((from, to) in listOf(b to local, local to b))
            from.listFiles()?.forEach { f -> File(to, f.name).let { if (!it.exists()) f.copyTo(it) } }
    }
    return local.listFiles().orEmpty().sortedByDescending { it.name }.take(30)
        .mapNotNull { runCatching { JSONObject(it.readText()).getString("line") }.getOrNull() }
}

@Composable
fun GamesPanel(vm: PlayerVM) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val prefs by vm.prefs.collectAsState()
    val dir = remember { File(ctx.filesDir, "games") }
    var phase by remember { mutableStateOf(Phase.SETUP) }
    var mode by remember { mutableStateOf(Mode.HOOK) }
    var names by remember { mutableStateOf("Player 1") }
    var seconds by remember { mutableIntStateOf(10) }
    var limit by remember { mutableIntStateOf(0) }
    var rounds by remember { mutableIntStateOf(5) }
    var players by remember { mutableStateOf(listOf<String>()) }
    val scores = remember { mutableStateListOf<Int>() }
    var all by remember { mutableStateOf(listOf<Track>()) }
    var queue by remember { mutableStateOf(listOf<Track>()) }
    val used = remember { mutableSetOf<Long>() }
    var turn by remember { mutableIntStateOf(0) }
    var options by remember { mutableStateOf(listOf<String>()) }
    var right by remember { mutableStateOf(false) }
    var replay by remember { mutableIntStateOf(0) }
    var left by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf("") }
    var history by remember { mutableStateOf(listOf<String>()) }
    val tone = remember { runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 70) }.getOrNull() }
    val httpClient = AppHttp.client

    var typed by remember { mutableStateOf("") }
    var gained by remember { mutableIntStateOf(0) }
    var streak by remember { mutableIntStateOf(0) }
    var best by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var piano by remember { mutableStateOf(false) }
    var echo by remember { mutableStateOf(false) }
    var showMoreModes by remember { mutableStateOf(false) }
    var hookStartMs by remember { mutableLongStateOf(0L) }
    var prompt by remember { mutableStateOf("") }
    var correct by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var backwards by remember { mutableStateOf<ReverseClips?>(null) }
    var previewPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    val lines = remember { mutableMapOf<Long, List<String>>() }

    fun good(x: String) = x.length in 10..70 && x.split(" ").size >= 3
    fun pairs(l: List<String>) = (0 until l.size - 1).filter { good(l[it]) && good(l[it + 1]) && l[it] != l[it + 1] }

    suspend fun lyricsOf(t: Track): List<String> {
        val info = TrackInfo(t.mediaId, Uri.parse(t.uri), t.title, t.artist, t.album, t.durationMs)
        val pack = runCatching { LyricsRepository(ctx, httpClient).loadLocal(vm.prefs.value, info) }.getOrNull() ?: return emptyList()
        val found = pack.bestSynced() ?: pack.variants.values.firstOrNull() ?: return emptyList()
        return found.lines.map { it.text.trim() }.filter { it.isNotEmpty() }
    }

    fun label(t: Track) = if (mode == Mode.ARTIST) t.artist else "${t.title} · ${t.artist}"

    val musicWasPlaying = remember { vm.playing }
    LaunchedEffect(Unit) { vm.controller?.pause(); history = withContext(Dispatchers.IO) { syncHistory(dir) } }
    LaunchedEffect(AppState.foreground) {
        if (!AppState.foreground) runCatching { previewPlayer?.pause() }
    }
    DisposableEffect(Unit) { onDispose { tone?.release(); if (musicWasPlaying) runCatching { vm.controller?.play() } } }
    BackHandler { if (phase == Phase.SETUP || phase == Phase.RESULT) Games.open = false else phase = Phase.SETUP }

    fun start() = scope.launch {
        players = names.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        loading = true
        var songs = withContext(Dispatchers.IO) { Db.get(ctx).tracks().songsAtLeast(40_001L) }
        val played = used.toSet()
        var pool = withContext(Dispatchers.Default) {
            if (mode == Mode.DECADE) songs = songs.filter { it.year > 1900 }
            if (mode == Mode.ARTIST) songs = songs.filter { it.artist.isNotBlank() && !it.artist.contains("unknown", true) }
            songs.filter { it.mediaId !in played }.ifEmpty { songs }.shuffled()
        }
        all = songs
        if (mode.lyric) {
            val found = ArrayList<Track>()
            for (t in pool.take(150)) {
                if (found.size >= rounds * players.size) break
                val l = lyricsOf(t)
                if (l.filter { good(it) }.distinct().size >= 6 && pairs(l).isNotEmpty()) { lines[t.mediaId] = l; found.add(t) }
            }
            pool = found
        }
        val each = if (players.isEmpty()) 0 else minOf(rounds, pool.size / players.size)
        val choices = if (mode.audio && mode != Mode.DECADE) songs.map { label(it) }.distinct().size else 10
        val requiredChoices = if (mode == Mode.HOOK) 4 else 10
        message = when {
            players.isEmpty() -> "Enter at least one name."
            choices < requiredChoices -> "This game needs at least $requiredChoices different ${if (mode == Mode.ARTIST) "artists" else "songs"}; you have $choices."
            each == 0 -> if (mode.lyric) "Not enough songs with saved lyrics yet." else "Not enough suitable songs for that many players."
            else -> ""
        }
        loading = false
        if (message.isEmpty()) {
            queue = pool.take(each * players.size)
            used += queue.map { it.mediaId }
            scores.clear(); repeat(players.size) { scores.add(0) }
            turn = 0; streak = 0; phase = Phase.READY
        }
    }

    fun begin() = scope.launch {
        if (loading) return@launch
        loading = true
        val song = queue[turn]
        prompt = ""
        when {
            mode.lyric -> {
                val raw = lines.getValue(song.mediaId)
                val l = raw.filter { good(it) }.distinct()
                if (mode == Mode.FINISH) {
                    val i = pairs(raw).random()
                    prompt = raw[i]; correct = raw[i + 1]
                    // a repeated line can be followed by different lines: none of those may appear as a "wrong" choice
                    val follows = (0 until raw.size - 1).filter { raw[it] == prompt }.map { raw[it + 1] }.toSet()
                    options = (l.filter { it != prompt && it !in follows }.shuffled().take(3) + correct).shuffled()
                } else {
                    fun clean(w: String) = w.trim { !it.isLetterOrDigit() }
                    val line = l.random()
                    val answer = line.split(" ").map { clean(it) }.maxBy { it.length }
                    prompt = line.replace(answer, "_____")
                    correct = answer
                    options = (l.flatMap { it.split(" ") }.map { clean(it) }.filter { it.length > 2 && !it.equals(answer, true) }
                        .distinctBy { it.lowercase() }.shuffled().take(3) + answer).shuffled()
                }
            }
            mode == Mode.HOOK -> {
                correct = label(song)
                prompt = "Identify this song from its hook. Listen carefully; each replay reveals more."
                val envelope = runCatching { EnvelopeRepo.get(ctx, song.mediaId, song.uri, song.durationMs) }.getOrNull()
                hookStartMs = if (envelope != null) {
                    withContext(Dispatchers.Default) { bestHookStartMs(envelope.db, envelope.hopMs, song.durationMs) }
                } else {
                    (song.durationMs * 0.28f).toLong().coerceIn(0L, (song.durationMs - 10_000L).coerceAtLeast(0L))
                }
                options = (all.map { label(it) }.distinct().filter { it != correct }.shuffled().take(3) + correct).shuffled()
            }
            mode == Mode.DECADE -> {
                correct = "${song.year / 10 * 10}s"
                prompt = "${song.title} · which decade?"
                options = (listOf("1960s", "1970s", "1980s", "1990s", "2000s", "2010s", "2020s") + correct).distinct().sorted()
            }
            mode == Mode.LONGER -> {
                val other = all.filter { kotlin.math.abs(it.durationMs - song.durationMs) > 5000 }.randomOrNull() ?: song
                correct = label(if (other.durationMs > song.durationMs) other else song)
                prompt = "Which song is longer?"
                options = listOf(label(song), label(other)).shuffled()
            }
            else -> {
                correct = label(song)
                options = (all.map { label(it) }.distinct().filter { it != correct }.shuffled().take(9) + correct).shuffled()
            }
        }
        if (mode == Mode.REVERSE) backwards = withContext(Dispatchers.Default) { reversedClip(ctx, song.uri, song.durationMs / 4, seconds) }
        if (mode == Mode.REVERSE && backwards == null) message = "That song couldn't be reversed, so it plays normally."
        loading = false
        if (phase != Phase.READY) return@launch
        typed = ""; left = limit; replay = 0; phase = Phase.PLAY
    }

    LaunchedEffect(phase, turn, players.size, loading) {
        if (phase == Phase.READY && players.size == 1 && !loading) begin()
    }

    fun answer(choice: String?) {
        if (phase != Phase.PLAY) return
        right = choice == correct
        streak = if (right) streak + 1 else 0
        val base = if (!right) -2 else when (mode) { Mode.HOOK -> (10 - replay * 2).coerceAtLeast(2); Mode.INTRO -> if (seconds <= 2) 3 else if (seconds <= 5) 2 else 1; else -> 1 }
        // three right answers in a row start paying a +1 streak bonus
        gained = if (right && streak >= 3 && players.size == 1) base + 1 else base
        scores[turn % players.size] += gained
        view.performHapticFeedback(if (right) Haptic.CONFIRM else Haptic.REJECT)
        tone?.startTone(if (right) ToneGenerator.TONE_PROP_ACK else ToneGenerator.TONE_PROP_NACK, 220)
        phase = Phase.ANSWER
    }

    fun next() {
        turn++
        if (turn < queue.size) { phase = Phase.READY; return }
        phase = Phase.RESULT
        best = recordBest(ctx, "${mode.name}_${rounds}_$seconds", scores.maxOrNull() ?: 0)
        val line = "${mode.title}: " + players.indices.joinToString { "${players[it]} ${scores[it]}" }
        scope.launch {
            history = withContext(Dispatchers.IO) { saveGame(dir, line) }
        }
    }

    // the clip: plays while a question is on screen, released as soon as it is answered
    val clips = backwards
    val reversed = clips?.reversed
    DisposableEffect(clips) { onDispose { clips?.release() } }
    // after the answer (right or wrong) the same part is played the normal way round
    if (phase == Phase.ANSWER && mode == Mode.REVERSE && clips != null) DisposableEffect(turn) {
        runCatching { clips.normal.stop(); clips.normal.reloadStaticData(); clips.normal.play() }
        onDispose { runCatching { clips.normal.pause() } }
    }
    if (phase == Phase.PLAY && mode == Mode.REVERSE && reversed != null) DisposableEffect(turn, replay) {
        runCatching { reversed.stop(); reversed.reloadStaticData(); reversed.play() }
        onDispose { runCatching { reversed.pause() } }
    }
    if (phase == Phase.PLAY && mode.audio && (mode != Mode.REVERSE || reversed == null)) DisposableEffect(turn, replay) {
        val song = queue[turn]
        val handler = Handler(Looper.getMainLooper())
        val mp = MediaPlayer()
        val audioManager = ctx.getSystemService(AudioManager::class.java)
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
        var focusGranted = false
        var resumeOnGain = false
        var disposed = false
        fun startPreview() {
            if (disposed) return
            if (!focusGranted || !AppState.foreground) { resumeOnGain = true; return }
            runCatching {
                if (!mp.isPlaying) mp.start()
                if (mode == Mode.SLOW) mp.playbackParams = PlaybackParams().setSpeed(0.65f)
                handler.removeCallbacksAndMessages(null)
                val clipSeconds = if (mode == Mode.HOOK) (2 + replay * 2).coerceAtMost(10) else seconds
                handler.postDelayed({ if (!disposed) runCatching { mp.pause() } }, clipSeconds * 1000L)
            }.onFailure { message = "Audio preview unavailable: ${it.message ?: "playback failed"}." }
        }
        val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
            when (change) {
                AudioManager.AUDIOFOCUS_GAIN -> {
                    focusGranted = true
                    if (resumeOnGain && AppState.foreground) { resumeOnGain = false; startPreview() }
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> if (runCatching { mp.isPlaying }.getOrDefault(false)) {
                    resumeOnGain = true
                    runCatching { mp.pause() }
                }
                AudioManager.AUDIOFOCUS_LOSS -> {
                    resumeOnGain = false
                    runCatching { if (mp.isPlaying) mp.pause() }
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> Unit
            }
        }
        val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attributes).setOnAudioFocusChangeListener(focusListener).build()
        focusGranted = audioManager.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        previewPlayer = mp
        runCatching {
            mp.setAudioAttributes(attributes)
            mp.setDataSource(ctx, Uri.parse(song.uri))
            mp.setOnErrorListener { _, what, extra -> message = "Audio preview unavailable ($what/$extra)."; true }
            mp.setOnPreparedListener { preparedPlayer ->
                preparedPlayer.setOnSeekCompleteListener { startPreview() }
                val startAt = when (mode) { Mode.INTRO -> 0L; Mode.HOOK -> hookStartMs; else -> song.durationMs / 4 }
                preparedPlayer.seekTo(startAt.coerceAtMost((song.durationMs - 1).coerceAtLeast(0L)), MediaPlayer.SEEK_CLOSEST)
            }
            mp.prepareAsync()
        }.onFailure { message = "Audio preview unavailable: ${it.message ?: "could not prepare"}." }
        onDispose {
            disposed = true
            handler.removeCallbacksAndMessages(null)
            if (previewPlayer === mp) previewPlayer = null
            runCatching { mp.release() }
            runCatching { audioManager.abandonAudioFocusRequest(focusRequest) }
        }
    }
    LaunchedEffect(phase, turn) {
        if (phase == Phase.PLAY && limit > 0) { while (left > 0) { delay(1000); left-- }; answer(null) }
    }

    var tick by remember { mutableLongStateOf(0L) }
    var awake by remember { mutableStateOf(false) }
    LaunchedEffect(phase, turn) {
        awake = phase == Phase.ANSWER || phase == Phase.RESULT
        if (awake) { repeat(20) { delay(250); tick += 250 }; awake = false }
    }
    if (piano) { PianoTiles { piano = false }; return }
    if (echo) { EchoGame { echo = false }; return }
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    if (phase == Phase.ANSWER || phase == Phase.RESULT) LyricsCrowdStage(
                        kind = if (phase == Phase.ANSWER && !right) StickKind.SAD else StickKind.DANCE, visible = true, playing = awake, positionMs = { tick },
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(120.dp).navigationBarsPadding(),
                        fps = prefs.fps, cacheTreeUri = prefs.animationCacheTreeUri
                    )
                if (phase == Phase.RESULT && best?.first == true) Confetti()
                AnimatedContent(phase, Modifier.fillMaxSize().systemBarsPadding(), label = "game") { p ->
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp).padding(bottom = 130.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        @Composable fun pill(text: String, on: Boolean = false, click: () -> Unit) = Text(
                            text, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.background(if (on) Color(0xFF3A2D48) else Color(0xFF202331), RoundedCornerShape(24.dp))
                                .border(1.dp, if (on) Color(0xFFFF858C) else Color.White.copy(alpha = 0.12f), RoundedCornerShape(24.dp))
                                .clickable(onClick = click).padding(horizontal = 18.dp, vertical = 12.dp)
                        )
                        @Composable fun choices(title: String, values: List<Int>, selected: Int, pick: (Int) -> Unit) {
                            Text(title)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                values.forEach { v -> pill(if (v == 0) "Off" else "$v", v == selected) { pick(v) } }
                            }
                        }
                        when (p) {
                            Phase.SETUP -> {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text("Games", fontSize = 32.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
                                    Text("✕", fontSize = 24.sp, modifier = Modifier.clickable { Games.open = false }.padding(12.dp))
                                }
                                @Composable fun card(icon: String, name: String, color: Long, on: Boolean, m: Modifier, click: () -> Unit) = Column(
                                    m.height(92.dp).background(Brush.linearGradient(listOf(Color(color), Color(color).copy(alpha = 0.45f))), RoundedCornerShape(22.dp))
                                        .border(if (on) 3.dp else 1.dp, Color.White.copy(alpha = if (on) 1f else 0.2f), RoundedCornerShape(22.dp))
                                        .clickable(onClick = click).padding(12.dp), verticalArrangement = Arrangement.SpaceBetween
                                ) { Text(icon, fontSize = 28.sp); Text(name, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
                                card("🎹", "Khaas Pulse · rhythm", 0xFFFF858C, false, Modifier.fillMaxWidth()) { piano = true }
                                card("🔊", "Khaas Echo · memory", 0xFF65C9E8, false, Modifier.fillMaxWidth()) { echo = true }
                                card("🎯", "Khaas Hook Hunt · song ID", 0xFFFFA36C, mode == Mode.HOOK, Modifier.fillMaxWidth()) { mode = Mode.HOOK }
                                pill(if (showMoreModes) "Hide extra challenges" else "More quick challenges", false) { showMoreModes = !showMoreModes }
                                if (showMoreModes) Mode.values().filter { it != Mode.HOOK }.chunked(2).forEach { pair ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        pair.forEach { m -> card(m.icon, m.title, m.color, m == mode, Modifier.weight(1f)) { mode = m } }
                                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                                    }
                                }
                                Text("Settings for ${mode.title}", fontWeight = FontWeight.Bold)
                                OutlinedTextField(names, { names = it }, label = { Text("Players, separated by commas") })
                                if (mode.audio && mode != Mode.HOOK) choices("Clip seconds", listOf(2, 5, 10, 20), seconds) { seconds = it }
                                choices("Time limit (seconds)", listOf(0, 10, 20, 30), limit) { limit = it }
                                choices("Songs per player", listOf(3, 5, 10), rounds) { rounds = it }
                                Text((if (mode == Mode.HOOK) "First listen is worth 10 points; each replay reduces the reward." else "Right +1, wrong or timeout −2") + (if (players.size <= 1) " · 3 right in a row = +1 streak bonus" else ""))
                                if (message.isNotEmpty()) Text(message, color = Color(0xFFFF8A95))
                                pill(if (loading) "Preparing…" else "Start ${mode.title}", true) { if (!loading) start() }
                                pill("Close") { Games.open = false }
                                if (history.isNotEmpty()) Text("History", fontWeight = FontWeight.Bold)
                                history.take(10).forEach { Text(it, fontSize = 13.sp) }
                            }
                            Phase.READY -> {
                                Text("Pass the phone to")
                                Text(players[turn % players.size], fontSize = 36.sp, fontWeight = FontWeight.ExtraBold)
                                pill(if (loading) "Preparing…" else "Ready?", true) { begin() }
                            }
                            Phase.PLAY -> {
                                Text(if (limit > 0) "Time left: $left s" else if (mode.audio) "Listen and pick" else "Pick one", fontSize = 22.sp)
                                if (prompt.isNotEmpty()) Text(prompt, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                if (mode.audio) pill(if (mode == Mode.HOOK) "Reveal more · replay" else "Replay") { replay++ }
                                if (mode == Mode.INTRO) {
                                    OutlinedTextField(typed, { typed = it }, label = { Text("Or type the title") }, singleLine = true)
                                    pill("Submit typed title") {
                                        fun norm(x: String) = x.substringBefore("(").filter { it.isLetterOrDigit() }.lowercase()
                                        if (typed.isNotBlank()) answer(if (norm(typed) == norm(queue[turn].title)) correct else typed)
                                    }
                                }
                                options.forEach { o -> pill(o) { answer(o) } }
                            }
                            Phase.ANSWER -> {
                                Text(if (right) "Right! +$gained" else "Wrong −2", fontSize = 32.sp, fontWeight = FontWeight.ExtraBold)
                                if (right && streak >= 3 && players.size == 1) Text("🔥 Streak ×$streak (+1 bonus)", color = Color(0xFFFFC857), fontWeight = FontWeight.Bold)
                                Text("Answer: $correct")
                                queue.getOrNull(turn)?.let { Text("${it.title} · ${it.artist}") }
                                if (mode == Mode.REVERSE && backwards != null) Text("🔊 Now playing that part the normal way round")
                                pill("Next", true) { next() }
                            }
                            Phase.RESULT -> {
                                Text("Scores", fontSize = 32.sp, fontWeight = FontWeight.ExtraBold)
                                players.indices.sortedByDescending { scores[it] }.forEach { Text("${players[it]}: ${scores[it]}", fontSize = 20.sp) }
                                best?.let { Text(it.second, fontSize = 18.sp, color = Color(0xFF4ADE80)) }
                                pill("Rematch: new songs", true) { start() }
                                pill("Share result") { shareScores(ctx, mode.title, players.indices.sortedByDescending { scores[it] }.map { "${players[it]}   ${scores[it]}" }) }
                                pill("Done") { phase = Phase.SETUP }
                            }
                        }
                    }
                }
            }
    }
}

private fun shareScores(ctx: android.content.Context, title: String, rows: List<String>) {
    val bmp = android.graphics.Bitmap.createBitmap(1080, 1350, android.graphics.Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    c.drawColor(0xFF1B1740.toInt())
    val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = -1; isFakeBoldText = true; textSize = 80f }
    c.drawText(title, 80f, 200f, p)
    p.textSize = 56f
    rows.take(10).forEachIndexed { i, r -> c.drawText("${i + 1}.  $r", 80f, 360f + i * 90f, p) }
    c.drawText("Played on Khaas", 80f, 1280f, p)
    ShareCardImages.save(ctx, bmp, "khaas_game_${System.currentTimeMillis()}")?.let { ShareCardImages.share(ctx, it, "My $title score on Khaas") }
}
