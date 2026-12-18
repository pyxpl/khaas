package com.khaas.player.ui

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.khaas.player.data.WaveformRepo
import com.khaas.player.settings.ExtraPrefs
import com.khaas.player.settings.ExtraStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val extraScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

fun saveExtra(ctx: Context, f: (ExtraPrefs) -> ExtraPrefs) { extraScope.launch { ExtraStore.update(ctx, f) } }

@Composable fun rememberExtra(): State<ExtraPrefs> {
    val ctx = LocalContext.current.applicationContext
    val flow = remember(ctx) { ExtraStore.flow(ctx) }
    return flow.collectAsState(initial = ExtraPrefs())
}

/** Waveform of the playing song, or null while computing / toggle off / undecodable. Computed once per song, cached on disk. */
@Composable fun rememberWaveform(vm: PlayerVM): FloatArray? {
    val ctx = LocalContext.current.applicationContext
    val extra by rememberExtra()
    val id = vm.now?.mediaId
    val dur = vm.durMs
    val durKey = dur / 1000L
    var wave by remember { mutableStateOf<FloatArray?>(null) }
    LaunchedEffect(id, durKey, extra.waveSeekEffective) {
        wave = null
        if (!extra.waveSeekEffective || id == null || dur <= 0L) return@LaunchedEffect
        withContext(Dispatchers.IO) { WaveformRepo.peek(ctx, id, dur) }?.let { wave = it; return@LaunchedEffect }
        val uri = vm.db.tracks().byId(id)?.uri ?: return@LaunchedEffect
        wave = WaveformRepo.get(ctx, id, uri, dur)
    }
    return wave
}

@Composable fun WaveTrack(
    wave: FloatArray, value: () -> Float, dragging: Boolean, loopA: Long, loopB: Long, dur: Long,
    played: Color, rest: Color, modifier: Modifier = Modifier
) {
    Canvas(modifier.fillMaxWidth().height(36.dp)) {
        val n = wave.size
        if (n == 0) return@Canvas
        val gap = 1.5.dp.toPx()
        val barW = ((size.width - gap * (n - 1)) / n).coerceAtLeast(1f)
        val minH = 3.dp.toPx()
        val mid = size.height / 2f
        val lift = if (dragging) 1.12f else 1f
        val progress = value()
        for (i in 0 until n) {
            val x = i * (barW + gap)
            val h = (minH + (size.height - minH) * wave[i] * lift).coerceAtMost(size.height)
            val done = (i + 0.5f) / n <= progress
            drawRoundRect(if (done) played else rest, Offset(x, mid - h / 2f), Size(barW, h), CornerRadius(barW / 2f))
        }
        if (loopA >= 0L) {
            val d = dur.coerceAtLeast(1L)
            val x1 = size.width * (loopA.toFloat() / d).coerceIn(0f, 1f)
            val x2 = if (loopB > loopA) size.width * (loopB.toFloat() / d).coerceIn(0f, 1f) else x1
            if (x2 > x1) drawRect(Color.White.copy(alpha = 0.18f), Offset(x1, 0f), Size(x2 - x1, size.height))
            val m = 3.dp.toPx()
            drawRect(Color(0xFFFFC857), Offset(x1 - m / 2f, 0f), Size(m, size.height))
            if (x2 > x1) drawRect(Color(0xFFFFC857), Offset(x2 - m / 2f, 0f), Size(m, size.height))
        }
        val px = (size.width * progress).coerceIn(0f, size.width)
        drawRect(Color.White.copy(alpha = 0.9f), Offset(px - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height))
    }
}
