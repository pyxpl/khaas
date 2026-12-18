package com.khaas.player.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

val EqPresets = linkedMapOf(
    "Flat" to listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
    "Bass Boost" to listOf(6f, 5f, 4f, 2f, 0f, 0f, 0f, 0f, 0f, 0f),
    "Treble Boost" to listOf(0f, 0f, 0f, 0f, 0f, 1f, 2f, 4f, 5f, 6f),
    "Vocal" to listOf(-2f, -2f, -1f, 1f, 3f, 3f, 2f, 1f, 0f, -1f),
    "Rock" to listOf(5f, 4f, 2f, -1f, -2f, -1f, 2f, 4f, 5f, 5f),
    "Pop" to listOf(-1f, 1f, 3f, 4f, 3f, 0f, -1f, -1f, 1f, 2f),
    "Jazz" to listOf(3f, 2f, 1f, 2f, -2f, -2f, 0f, 1f, 2f, 3f),
    "Classical" to listOf(4f, 3f, 2f, 1f, -1f, -1f, 0f, 2f, 3f, 4f),
    "Electronic" to listOf(5f, 4f, 1f, 0f, -2f, 2f, 1f, 1f, 4f, 5f),
    "Hip-Hop" to listOf(5f, 4f, 1f, 3f, -1f, -1f, 1f, -1f, 2f, 3f),
    "Loudness" to listOf(6f, 4f, 0f, 0f, -2f, 0f, -1f, -4f, 5f, 1f)
)
private val BandLabels = listOf("31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")

@Composable fun EqScreen(vm: PlayerVM) {
    var page by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf("eq") }
    androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()) {
        GlassSegmented(listOf("eq" to "Equalizer", "stems" to "Stems"), page, { page = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp))
        if (page == "eq") EqualizerPage(vm)
        else androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            com.khaas.player.stems.StemsPage(vm, lensInset())
        }
    }
}

@Composable private fun EqualizerPage(vm: PlayerVM) {
    val p by vm.prefs.collectAsState()
    val on = p.eqEnabled && !p.bitPerfect
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
    Column(Modifier.fillMaxSize().springBounce().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = lensInset())) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Equalizer", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            GlassSwitch(checked = on, onCheckedChange = { v -> vm.update { s -> s.copy(eqEnabled = v, bitPerfect = if (v) false else s.bitPerfect) } })
        }
        if (p.bitPerfect) Text("Direct output is on, so the EQ is bypassed. Turning the EQ on switches Direct output off.", fontSize = 12.sp, color = dim, modifier = Modifier.padding(vertical = 6.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 10.dp)) {
            items(EqPresets.keys.toList()) { name ->
                GlassChip(selected = vm.eqGains == EqPresets[name], onClick = { vm.setEq(EqPresets[name]!!, vm.preamp) }, label = { Text(name) })
            }
        }
        Box(Modifier.fillMaxWidth().height(270.dp).glass(RoundedCornerShape(24.dp)).padding(12.dp)) {
            Row(Modifier.fillMaxSize()) {
                for (i in 0 until 10) {
                    VBand(vm.eqGains[i], BandLabels[i], MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onSurface, on,
                        Modifier.weight(1f).fillMaxHeight()) { v -> vm.setEq(vm.eqGains.toMutableList().also { it[i] = v }) }
                }
            }
        }
        Text("Preamp  ${"%.1f".format(vm.preamp)} dB", modifier = Modifier.padding(top = 14.dp))
        GlassSlider(value = vm.preamp, onValueChange = { vm.setEq(vm.eqGains, it) }, valueRange = -12f..12f)
        TextButton({ vm.setEq(EqPresets["Flat"]!!, 0f) }) { Text("Reset") }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable fun VBand(value: Float, label: String, accent: Color, track: Color, enabled: Boolean, modifier: Modifier, onChange: (Float) -> Unit) {
    val cb by rememberUpdatedState(onChange)
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value.roundToInt().toString(), fontSize = 10.sp, color = track.copy(alpha = 0.7f))
        Box(Modifier.weight(1f).fillMaxWidth().pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                fun upd(y: Float) {
                    val f = (y / size.height).coerceIn(0f, 1f)
                    cb((((1f - f) * 24f - 12f) * 2f).roundToInt() / 2f)
                }
                upd(down.position.y)
                drag(down.id) { ch -> upd(ch.position.y); ch.consume() }
            }
        }) {
            Canvas(Modifier.matchParentSize()) {
                val cx = size.width / 2f; val tw = 4.dp.toPx(); val cy = size.height / 2f
                val ty = size.height * (1f - (value + 12f) / 24f)
                val a = if (enabled) 1f else 0.4f
                drawLine(track.copy(alpha = 0.18f), Offset(cx, 0f), Offset(cx, size.height), tw, StrokeCap.Round)
                drawLine(track.copy(alpha = 0.35f), Offset(cx - 10.dp.toPx(), cy), Offset(cx + 10.dp.toPx(), cy), 1.dp.toPx())
                drawLine(accent.copy(alpha = a), Offset(cx, cy), Offset(cx, ty), tw, StrokeCap.Round)
                drawCircle(Color.White.copy(alpha = a), 9.dp.toPx(), Offset(cx, ty))
                drawCircle(accent.copy(alpha = a), 5.dp.toPx(), Offset(cx, ty))
            }
        }
        Text(label, fontSize = 10.sp, color = track.copy(alpha = 0.7f))
    }
}
