package com.khaas.player.games

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.khaas.player.ui.AppState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

private enum class EchoStage { INTRO, SHOWING, INPUT, ROUND_CLEAR, GAME_OVER }

/** Four cached, soft musical tones. AudioTrack.MODE_STATIC avoids allocating a new player per note. */
private class EchoToneBank {
    private val tracks = ArrayList<AudioTrack>(4)

    init {
        try {
            for (hz in listOf(261.63, 329.63, 392.00, 523.25)) {
                val sampleRate = 22_050
                val length = sampleRate * 170 / 1000
                val samples = ShortArray(length) { index ->
                    val t = index.toDouble() / sampleRate
                    val attack = (index / (sampleRate * 0.008)).coerceIn(0.0, 1.0)
                    val releaseStart = length * 0.78
                    val release = ((releaseStart - index) / (length - releaseStart)).coerceIn(0.0, 1.0)
                    val envelope = minOf(attack, release)
                    (sin(2.0 * PI * hz * t) * envelope * 9_000.0).toInt().toShort()
                }
                val track = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(samples.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                val written = track.write(samples, 0, samples.size)
                if (written != samples.size) {
                    track.release()
                    error("Could not prepare Echo tone ($written/${samples.size})")
                }
                tracks += track
            }
        } catch (failure: Throwable) {
            release()
            throw failure
        }
    }

    fun play(index: Int) {
        tracks.getOrNull(index)?.let { track ->
            runCatching {
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING || track.playState == AudioTrack.PLAYSTATE_PAUSED) {
                    track.stop()
                }
                track.reloadStaticData()
                track.play()
            }
        }
    }

    fun release() {
        tracks.forEach { track ->
            runCatching { track.stop() }
            runCatching { track.release() }
        }
        tracks.clear()
    }
}

/** A rhythm-memory game: the player repeats a growing sequence of four musical pitches. */
@Composable
fun EchoGame(onExit: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val tones = remember { runCatching { EchoToneBank() }.getOrNull() }
    val sequence = remember { mutableStateListOf<Int>() }
    var stage by remember { mutableStateOf(EchoStage.INTRO) }
    var activePad by remember { mutableIntStateOf(-1) }
    var inputIndex by remember { mutableIntStateOf(0) }
    var round by remember { mutableIntStateOf(1) }
    var score by remember { mutableIntStateOf(0) }
    var best by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var message by remember { mutableStateOf("Listen to the pattern, then repeat it.") }
    var playbackJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var replaysLeft by remember { mutableIntStateOf(2) }
    val savedBest = remember { context.getSharedPreferences("khaas_games", android.content.Context.MODE_PRIVATE).getInt("echo_best", 0) }

    val colors = remember { listOf(Color(0xFFFF858C), Color(0xFF65C9E8), Color(0xFFFFC857), Color(0xFF9B8CFF)) }
    val labels = remember { listOf("LOW", "MID", "HIGH", "AIR") }

    DisposableEffect(Unit) { onDispose { playbackJob?.cancel(); tones?.release() } }
    BackHandler { playbackJob?.cancel(); onExit() }

    fun finishRun() {
        playbackJob?.cancel()
        stage = EchoStage.GAME_OVER
        activePad = -1
        best = recordBest(context, "echo_best", score)
        scope.launch(Dispatchers.IO) { saveGame(File(context.filesDir, "games"), "Khaas Echo: round $round · score $score") }
    }

    fun showPattern() {
        playbackJob?.cancel()
        stage = EchoStage.SHOWING
        inputIndex = 0
        message = "Listen carefully…"
        playbackJob = scope.launch {
            delay(450)
            val interval = (450L - round * 17L).coerceAtLeast(195L)
            for (pad in sequence) {
                while (!AppState.foreground) delay(150)
                activePad = pad
                tones?.play(pad)
                delay(interval)
                activePad = -1
                delay(85)
            }
            message = "Your turn. Repeat all ${sequence.size} beats."
            stage = EchoStage.INPUT
        }
    }

    fun startRun() {
        playbackJob?.cancel()
        sequence.clear()
        repeat(3) { sequence.add(Random.nextInt(4)) }
        round = 1
        score = 0
        best = null
        replaysLeft = 2
        showPattern()
    }

    fun nextRound() {
        round++
        sequence.add(Random.nextInt(4))
        showPattern()
    }

    fun tapPad(pad: Int) {
        if (stage != EchoStage.INPUT) return
        tones?.play(pad)
        activePad = pad
        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        scope.launch { delay(105); if (activePad == pad) activePad = -1 }
        if (sequence.getOrNull(inputIndex) != pad) {
            message = "Pattern broken at beat ${inputIndex + 1}."
            finishRun()
            return
        }
        inputIndex++
        score += 100 + round * 15
        if (inputIndex == sequence.size) {
            stage = EchoStage.ROUND_CLEAR
            message = "Perfect memory. The next pattern gets longer."
            view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        } else {
            message = "$inputIndex/${sequence.size} correct"
        }
    }

    Column(
        Modifier.fillMaxSize().background(Color(0xFF090B13)).systemBarsPadding().padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Khaas Echo", color = Color.White, fontSize = 29.sp, fontWeight = FontWeight.Black)
            Text("$score pts", color = Color(0xFFFF858C), fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
        }
        Text("RHYTHM MEMORY", color = Color.White.copy(alpha = 0.55f), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("ROUND $round", color = Color.White, fontWeight = FontWeight.Bold)
            Text("${sequence.size} beats", color = Color.White.copy(alpha = 0.65f))
        }
        Text(message, color = Color.White.copy(alpha = 0.82f), textAlign = TextAlign.Center, minLines = 2)

        Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for (row in 0..1) {
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (col in 0..1) {
                        val pad = row * 2 + col
                        val active = activePad == pad
                        Surface(
                            onClick = { tapPad(pad) },
                            enabled = stage == EchoStage.INPUT,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            shape = RoundedCornerShape(26.dp),
                            color = colors[pad].copy(alpha = if (active) 1f else 0.48f),
                            shadowElevation = if (active) 14.dp else 2.dp
                        ) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(labels[pad], color = Color(0xFF10131B), fontSize = 18.sp, fontWeight = FontWeight.Black)
                            }
                        }
                    }
                }
            }
        }

        when (stage) {
            EchoStage.INTRO -> {
                if (savedBest > 0) Text("Your best: $savedBest", color = Color(0xFF7EE0B5), fontWeight = FontWeight.Bold)
                Button(onClick = ::startRun, modifier = Modifier.fillMaxWidth()) { Text("Start Echo") }
            }
            EchoStage.SHOWING -> Text("Listen · don't tap yet", color = Color(0xFFFFC857), fontWeight = FontWeight.Bold)
            EchoStage.INPUT -> {
                Text("Repeat the pattern", color = Color(0xFF75D9FF), fontWeight = FontWeight.Bold)
                if (inputIndex == 0 && replaysLeft > 0) OutlinedButton(onClick = { replaysLeft--; showPattern() }, modifier = Modifier.fillMaxWidth()) { Text("Hear it again ($replaysLeft left)") }
            }
            EchoStage.ROUND_CLEAR -> {
                Text("ROUND CLEARED", color = Color(0xFF7EE0B5), fontWeight = FontWeight.Black)
                Button(onClick = ::nextRound, modifier = Modifier.fillMaxWidth()) { Text("Next round") }
            }
            EchoStage.GAME_OVER -> {
                Text("Final score: $score", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                best?.let { Text(it.second, color = Color(0xFF7EE0B5), textAlign = TextAlign.Center) }
                Button(onClick = ::startRun, modifier = Modifier.fillMaxWidth()) { Text("Try again") }
            }
        }
        OutlinedButton(onClick = onExit, modifier = Modifier.fillMaxWidth()) { Text("Back to games") }
    }
}
