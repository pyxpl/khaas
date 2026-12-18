package com.khaas.player.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

private fun dur(ms: Long): String {
    val m = ms / 60_000L
    return when { m >= 600 -> "${m / 60}h"; m >= 60 -> "${m / 60}h ${(m % 60).toString().padStart(2, '0')}m"; m >= 1 -> "${m}m"; ms > 0 -> "<1m"; else -> "0m" }
}

/** Full-screen "what have I been listening to": totals, a small chart and top songs / artists / genres. Everything is local. */
@Composable fun InsightsDialog(vm: PlayerVM, onClose: () -> Unit) {
    var range by remember { mutableStateOf("7") }
    var data by remember { mutableStateOf<PlayerVM.Insights?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var showWrapped by remember { mutableStateOf(false) }
    LaunchedEffect(range) { data = vm.insights(range.toInt()) }
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Your listening", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).padding(start = 6.dp))
                    IconButton(onClose) { Icon(Icons.Default.Close, "Close") }
                }
                GlassSegmented(listOf("7" to "7 days", "30" to "30 days", "0" to "All time"), range, { range = it })
                val d = data
                if (d == null) { Spacer(Modifier.height(40.dp)); return@Column }
                if (d.allMs == 0L) {
                    Text("Nothing logged yet. Play some music and come back: Khaas counts the time you really listen, on this phone only.",
                        color = dim, modifier = Modifier.padding(top = 28.dp, start = 6.dp, end = 6.dp))
                    return@Column
                }
                Column(Modifier.fillMaxWidth().padding(top = 14.dp).glass(RoundedCornerShape(26.dp)).padding(20.dp)) {
                    Text(when (range) { "7" -> "Listened this week"; "30" -> "Listened this month"; else -> "Listened in total" }, color = dim, fontSize = 13.sp)
                    Text(dur(d.totalMs), fontSize = 44.sp, fontWeight = FontWeight.Bold)
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Stat("Today", dur(d.todayMs), Modifier.weight(1f))
                        Stat("Songs", d.songs.toString(), Modifier.weight(1f))
                        Stat("Streak", if (d.streak == 1) "1 day" else "${d.streak} days", Modifier.weight(1f))
                    }
                }
                Spacer(Modifier.height(10.dp))
                DayChart(d.perDay)
                RankBlock("Top songs", d.topSongs, withSub = true)
                RankBlock("Top artists", d.topArtists)
                if (d.topGenres.isNotEmpty()) RankBlock("Top genres", d.topGenres)
                Spacer(Modifier.height(18.dp))
                GlassOutlinedButton({ showWrapped = true }, Modifier.align(Alignment.CenterHorizontally)) { Text("Weekly Wrapped card") }
                Spacer(Modifier.height(8.dp))
                GlassOutlinedButton({ confirmClear = true }, Modifier.align(Alignment.CenterHorizontally)) { Text("Delete my listening data") }
                Text("Stored only on this phone. Never uploaded.", fontSize = 12.sp, color = dim, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp, bottom = 28.dp))
            }
        }
    }
    if (showWrapped) WrappedDialog(vm) { showWrapped = false }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("Delete listening data?") }, text = { Text("This clears every total, chart and top list. Your music and playlists are not touched.") },
        confirmButton = { TextButton({ vm.clearListening(); confirmClear = false; onClose() }) { Text("Delete") } },
        dismissButton = { TextButton({ confirmClear = false }) { Text("Cancel") } }
    )
}

@Composable private fun Stat(label: String, value: String, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f)).padding(vertical = 10.dp, horizontal = 12.dp)) {
        Text(value, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
    }
}

/** Last days as soft glass bars. */
@Composable private fun DayChart(perDay: List<com.khaas.player.data.DayTotal>) {
    val today = LocalDate.now().toEpochDay()
    val days = (today - 13..today).toList()
    val byDay = perDay.associate { it.day to it.ms }
    val max = (days.maxOf { byDay[it] ?: 0L }).coerceAtLeast(1L)
    val ink = MaterialTheme.colorScheme.onSurface
    val accent = MaterialTheme.colorScheme.primary
    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(26.dp)).padding(horizontal = 18.dp, vertical = 16.dp)) {
        Text("Last 14 days", fontSize = 13.sp, color = ink.copy(alpha = 0.6f))
        Canvas(Modifier.fillMaxWidth().height(110.dp).padding(top = 12.dp)) {
            val gap = 6.dp.toPx(); val bw = (size.width - gap * (days.size - 1)) / days.size
            days.forEachIndexed { i, day ->
                val h = size.height * ((byDay[day] ?: 0L).toFloat() / max).coerceIn(0f, 1f)
                val x = i * (bw + gap)
                drawRoundRect(ink.copy(alpha = 0.08f), Offset(x, 0f), Size(bw, size.height), CornerRadius(bw / 2))
                if (h > 0f) drawRoundRect(
                    Brush.verticalGradient(listOf(accent.copy(alpha = 0.95f), accent.copy(alpha = 0.55f)), size.height - h, size.height),
                    Offset(x, size.height - h), Size(bw, h.coerceAtLeast(bw)), CornerRadius(bw / 2)
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            days.forEach { day ->
                Text(LocalDate.ofEpochDay(day).dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()), Modifier.weight(1f), fontSize = 10.sp,
                    color = ink.copy(alpha = if (day == today) 0.9f else 0.45f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}

@Composable private fun RankBlock(title: String, rows: List<com.khaas.player.data.ListenRow>, withSub: Boolean = false) {
    if (rows.isEmpty()) return
    val ink = MaterialTheme.colorScheme.onSurface
    val accent = MaterialTheme.colorScheme.primary
    val top = rows.first().ms.coerceAtLeast(1L)
    Text(title.uppercase(), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp, color = ink.copy(alpha = 0.55f),
        modifier = Modifier.padding(start = 8.dp, top = 18.dp, bottom = 6.dp))
    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(26.dp)).padding(horizontal = 16.dp, vertical = 8.dp)) {
        rows.forEachIndexed { i, r ->
            Column(Modifier.padding(vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}", fontSize = 13.sp, color = ink.copy(alpha = 0.45f), modifier = Modifier.width(22.dp))
                    Column(Modifier.weight(1f)) {
                        Text(r.label, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (withSub && r.sub.isNotBlank()) Text(r.sub, fontSize = 12.sp, color = ink.copy(alpha = 0.55f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(dur(r.ms), fontSize = 13.sp, color = ink.copy(alpha = 0.65f))
                }
                Box(Modifier.padding(start = 22.dp, top = 6.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)).background(ink.copy(alpha = 0.08f))) {
                    Box(Modifier.fillMaxWidth((r.ms.toFloat() / top).coerceIn(0.03f, 1f)).fillMaxHeight().clip(RoundedCornerShape(50)).background(accent.copy(alpha = 0.85f)))
                }
            }
        }
    }
}
