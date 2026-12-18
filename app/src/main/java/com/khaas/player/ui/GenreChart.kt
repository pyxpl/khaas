package com.khaas.player.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.khaas.player.data.GenreBucket

private val PIE_COLORS = listOf(
    Color(0xFF6C8CFF), Color(0xFFFF7A9C), Color(0xFF4CD6A5),
    Color(0xFFFFC857), Color(0xFFB07CFF), Color(0xFF52C7E8)
)
private val PIE_OTHER = Color(0xFF8A8F98)

private class Slice(val name: String, val n: Int, val color: Color, val tappable: Boolean, val raw: String = "")

data class HomeMusicCounts(val englishLikely: Int = 0, val loveMatched: Int = 0)

/**
 * Home: a donut chart of what is in the library by genre (the genre names already carry the language).
 * Top 6 genres, the rest folded into "Other", songs with no genre tag into "No genre".
 * Tap a row to open that genre's songs.
 */
@Composable
fun GenreDonut(
    genres: List<GenreBucket>, songCount: Int,
    counts: HomeMusicCounts = HomeMusicCounts(),
    onPick: (String) -> Unit
) {
    val ink = MaterialTheme.colorScheme.onSurface
    val slices = remember(genres, songCount) {
        val sorted = genres.sortedByDescending { it.n }
        val out = ArrayList<Slice>()
        sorted.take(6).forEachIndexed { i, g ->
            out.add(Slice(g.name.replaceFirstChar { it.uppercase() }, g.n, PIE_COLORS[i % PIE_COLORS.size], true, g.name))
        }
        val rest = sorted.drop(6).sumOf { it.n }
        if (rest > 0) out.add(Slice("Other", rest, PIE_OTHER, false))
        val untagged = songCount - sorted.sumOf { it.n }
        if (untagged > 0) out.add(Slice("No genre", untagged, PIE_OTHER.copy(alpha = 0.45f), false))
        out
    }
    val total = slices.sumOf { it.n }.coerceAtLeast(1)
    val sweep = remember { Animatable(0f) }
    LaunchedEffect(slices) {
        sweep.snapTo(0f)
        sweep.animateTo(1f, tween(900, easing = FastOutSlowInEasing))
    }

    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(ink.copy(alpha = 0.06f)).padding(14.dp)
    ) {
      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(126.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val stroke = 24.dp.toPx()
                val d = size.minDimension - stroke
                val gap = if (slices.size > 1) 2f else 0f
                var start = -90f
                for (s in slices) {
                    val full = 360f * s.n / total
                    val sw = full * sweep.value
                    drawArc(
                        s.color, start, (sw - gap * sweep.value).coerceAtLeast(0.4f), false,
                        topLeft = Offset(stroke / 2f, stroke / 2f),
                        size = Size(d, d), style = Stroke(stroke)
                    )
                    start += sw
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("$total", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                Text("songs", fontSize = 11.sp, color = ink.copy(alpha = 0.6f), maxLines = 1)
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            for (s in slices) {
                val pct = (s.n * 100f / total).let { if (it < 1f) "<1%" else "${it.toInt()}%" }
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 30.dp).clip(RoundedCornerShape(8.dp))
                        .then(if (s.tappable) Modifier.clickable { onPick(s.raw) } else Modifier),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(s.color))
                    Spacer(Modifier.width(8.dp))
                    Text(s.name, Modifier.weight(1f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.width(8.dp))
                    Text("${s.n} · $pct", fontSize = 12.sp, color = ink.copy(alpha = 0.6f), maxLines = 1)
                }
            }
        }
      }
      Spacer(Modifier.height(12.dp))
      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          MixCountChip("English songs", counts.englishLikely, "estimated from tags / metadata", Modifier.weight(1f))
          MixCountChip("Love songs", counts.loveMatched, "love / romance markers", Modifier.weight(1f))
      }
      Text(
          "English is estimated from available track metadata. Love count uses Love/Romantic tags, genre labels and clear title markers.",
          Modifier.padding(top = 7.dp), fontSize = 10.sp, color = ink.copy(alpha = 0.55f), lineHeight = 13.sp
      )
    }
}

@Composable private fun MixCountChip(title: String, count: Int, note: String, modifier: Modifier = Modifier) {
    val ink = MaterialTheme.colorScheme.onSurface
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(ink.copy(alpha = 0.045f)).padding(horizontal = 10.dp, vertical = 9.dp)) {
        Text(title, fontSize = 11.sp, color = ink.copy(alpha = 0.65f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(count.toString(), fontSize = 21.sp, fontWeight = FontWeight.Bold, color = ink)
        Text(note, fontSize = 9.sp, color = ink.copy(alpha = 0.48f), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
