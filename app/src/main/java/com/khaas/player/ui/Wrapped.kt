package com.khaas.player.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextUtils
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.khaas.player.data.Db
import com.khaas.player.data.ListenRow
import com.khaas.player.data.WrappedMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** Everything on the Weekly Wrapped card. "Week" = the last 7 days ending today. All of it comes from the on-phone listen log. */
class WrappedData(
    val totalMs: Long,
    val lastWeekMs: Long,
    val songs: Int,
    val activeDays: Int,
    val streak: Int,
    val longest: Int,
    val dots: BooleanArray,
    val dayLetters: List<String>,
    val peakIndex: Int,
    val topSongs: List<ListenRow>,
    val topArtists: List<ListenRow>,
    val topGenre: String?,
    val personality: String,
    val mascot: String,
    val range: String
) {
    val empty: Boolean get() = totalMs <= 0L
}

object WrappedLoader {
    suspend fun load(db: Db): WrappedData = withContext(Dispatchers.IO) {
        val today = LocalDate.now().toEpochDay()
        val from = today - 6
        val d = db.listen()
        val activeAll = d.activeDays().toHashSet()
        val perDay = d.perDay(from).associate { it.day to it.ms }
        val total = d.total(from)
        val lastWeek = d.totalBetween(today - 13, today - 7)
        val artists = d.topArtists(from)
        val dots = WrappedMath.weekDots(activeAll, today)
        val activeThisWeek = dots.count { it }
        val topShare = if (total > 0L && artists.isNotEmpty()) artists.first().ms.toFloat() / total else 0f
        val songs = d.songCount(from)
        val streak = WrappedMath.currentStreak(activeAll, today)
        val longest = WrappedMath.longestStreak(activeAll)
        val fmt = java.time.format.DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())
        WrappedData(
            totalMs = total, lastWeekMs = lastWeek, songs = songs, activeDays = activeThisWeek,
            streak = streak, longest = longest, dots = dots,
            dayLetters = (0 until 7).map { LocalDate.ofEpochDay(from + it).dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()) },
            peakIndex = WrappedMath.peakIndex(perDay, today),
            topSongs = d.topSongs(from).take(3), topArtists = artists.take(3),
            topGenre = d.topGenres(from).firstOrNull()?.label,
            personality = WrappedMath.personality(topShare, songs, activeThisWeek),
            mascot = WrappedMath.mascotLine(streak, longest, activeThisWeek),
            range = LocalDate.ofEpochDay(from).format(fmt) + " – " + LocalDate.ofEpochDay(today).format(fmt)
        )
    }
}

/** Draws the story-sized (1080 x 1920) Wrapped picture. One renderer feeds both the preview and the shared PNG. */
object WrappedRender {
    const val W = 1080
    const val H = 1920

    private fun paint(size: Float, color: Int, face: Typeface, align: Paint.Align = Paint.Align.LEFT) =
        Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; this.color = color; typeface = face; textAlign = align }

    /** Shrinks a line to fit [maxW]; ellipsises only if even the smallest size does not fit. */
    private fun fit(text: String, p: Paint, maxW: Float, minSize: Float): String {
        while (p.measureText(text) > maxW && p.textSize > minSize) p.textSize -= 2f
        return if (p.measureText(text) <= maxW) text else TextUtils.ellipsize(text, android.text.TextPaint(p), maxW, TextUtils.TruncateAt.END).toString()
    }

    fun render(d: WrappedData, accent: Int): Bitmap {
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val white = 0xFFFFFFFF.toInt()
        val dim = 0x99FFFFFF.toInt()
        val black = Typeface.create("sans-serif-black", Typeface.NORMAL)
        val bold = Typeface.create("sans-serif-medium", Typeface.BOLD)
        val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val pad = 84f
        val inner = W - pad * 2

        // OLED black with two soft accent glows
        c.drawColor(0xFF000000.toInt())
        val glow = Paint(Paint.ANTI_ALIAS_FLAG)
        glow.shader = RadialGradient(W * 0.88f, H * 0.06f, 760f, (accent and 0x00FFFFFF) or 0x66000000, 0x00000000, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), glow)
        glow.shader = RadialGradient(W * 0.05f, H * 0.97f, 700f, (accent and 0x00FFFFFF) or 0x44000000, 0x00000000, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), glow)

        // header
        c.drawText("KHAAS WRAPPED", pad, 150f, paint(34f, accent, bold).apply { letterSpacing = 0.22f })
        c.drawText(d.range, pad, 200f, paint(32f, dim, medium))

        // total time + change vs last week
        c.drawText("You listened for", pad, 330f, paint(40f, dim, medium))
        val big = paint(172f, white, black)
        c.drawText(fit(WrappedMath.duration(d.totalMs), big, inner, 90f), pad, 500f, big)
        val delta = WrappedMath.percentChange(d.totalMs, d.lastWeekMs)
        val deltaText = when {
            delta == null -> "${d.songs} different songs"
            delta >= 0 -> "+$delta% vs last week  ·  ${d.songs} songs"
            else -> "$delta% vs last week  ·  ${d.songs} songs"
        }
        c.drawText(deltaText, pad, 568f, paint(38f, accent, bold))

        // streak card
        val card = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x1AFFFFFF }
        val cardTop = 650f; val cardBottom = 1008f
        c.drawRoundRect(RectF(pad, cardTop, W - pad, cardBottom), 52f, 52f, card)
        c.drawText("DAY STREAK", pad + 48f, cardTop + 76f, paint(30f, dim, bold).apply { letterSpacing = 0.16f })
        val streakP = paint(120f, white, black)
        c.drawText(d.streak.toString(), pad + 48f, cardTop + 196f, streakP)
        val sx = pad + 48f + streakP.measureText(d.streak.toString()) + 24f
        c.drawText(if (d.streak == 1) "day" else "days", sx, cardTop + 196f, paint(44f, white, bold))
        c.drawText("Longest: ${d.longest}", W - pad - 48f, cardTop + 76f, paint(32f, dim, medium, Paint.Align.RIGHT))
        // seven dots, oldest to today
        val gap = (inner - 96f) / 6f
        val dotY = cardTop + 258f
        for (i in 0 until 7) {
            val x = pad + 48f + gap * i
            val on = d.dots[i]
            val dp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (on) accent else 0x33FFFFFF }
            c.drawCircle(x, dotY, if (i == d.peakIndex) 27f else 22f, dp)
            c.drawText(d.dayLetters.getOrElse(i) { "" }, x, dotY + 66f, paint(28f, if (on) white else dim, medium, Paint.Align.CENTER))
        }
        val mp = paint(34f, white, medium)
        c.drawText(fit(d.mascot, mp, inner - 96f, 24f), pad + 48f, cardBottom - 16f, mp.apply { alpha = 200 })

        // top artist + top songs
        var y = 1090f
        if (d.topArtists.isNotEmpty()) {
            c.drawText("TOP ARTIST", pad, y, paint(30f, dim, bold).apply { letterSpacing = 0.16f })
            val ap = paint(78f, white, black)
            c.drawText(fit(d.topArtists.first().label, ap, inner, 40f), pad, y + 86f, ap)
            y += 176f
        }
        if (d.topSongs.isNotEmpty()) {
            c.drawText("TOP SONGS", pad, y, paint(30f, dim, bold).apply { letterSpacing = 0.16f })
            y += 30f
            d.topSongs.forEachIndexed { i, r ->
                val ry = y + 66f + i * 92f
                c.drawText("${i + 1}", pad, ry, paint(48f, accent, black))
                val tp = paint(42f, white, bold)
                val label = if (r.sub.isNotBlank()) "${r.label}  ·  ${r.sub}" else r.label
                c.drawText(fit(label, tp, inner - 70f, 28f), pad + 70f, ry, tp)
            }
            y += 66f + d.topSongs.size * 92f
        }

        // personality chip
        val chipY = (y + 20f).coerceAtMost(H - 250f)
        val chipP = paint(40f, 0xFF000000.toInt(), black)
        val label = d.personality + (d.topGenre?.let { "  ·  $it" } ?: "")
        val shown = fit(label, chipP, inner - 80f, 26f)
        val cw = chipP.measureText(shown) + 80f
        val chip = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(pad, 0f, pad + cw, 0f, accent, (accent and 0x00FFFFFF) or 0xCC000000.toInt(), Shader.TileMode.CLAMP)
        }
        c.drawRoundRect(RectF(pad, chipY, pad + cw, chipY + 96f), 48f, 48f, chip)
        c.drawText(shown, pad + 40f, chipY + 63f, chipP)

        // footer
        c.drawText("khaas", pad, H - 90f, paint(40f, accent, black))
        c.drawText("stays on this phone", W - pad, H - 90f, paint(30f, dim, medium, Paint.Align.RIGHT))
        return bmp
    }
}

/** Full-screen preview of the Weekly Wrapped card with Share and Save. */
@Composable fun WrappedDialog(vm: PlayerVM, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val accent = MaterialTheme.colorScheme.primary.toArgb()
    var data by remember { mutableStateOf<WrappedData?>(null) }
    var bmp by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(Unit) {
        val d = WrappedLoader.load(vm.db)
        data = d
        if (!d.empty) bmp = withContext(Dispatchers.Default) { WrappedRender.render(d, accent) }
    }
    fun export(share: Boolean) {
        val b = bmp ?: return
        scope.launch {
            val uri = withContext(Dispatchers.IO) { ShareCardImages.save(ctx.applicationContext, b, "khaas_wrapped_" + System.currentTimeMillis() / 1000) }
            if (uri == null) Toast.makeText(ctx, "Could not save the picture.", Toast.LENGTH_SHORT).show()
            else if (share) ShareCardImages.share(ctx, uri, "My week in music on Khaas")
            else Toast.makeText(ctx, "Saved to Pictures/Khaas", Toast.LENGTH_SHORT).show()
        }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 16.dp)) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Weekly Wrapped", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).padding(start = 6.dp))
                    IconButton(onClose) { Icon(Icons.Default.Close, "Close") }
                }
                val d = data
                val b = bmp
                when {
                    d == null -> Box(Modifier.weight(1f).fillMaxWidth())
                    d.empty -> Text(
                        "Nothing listened to in the last 7 days. Play some music and come back: your Wrapped is built from what you really listen to, on this phone only.",
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f), modifier = Modifier.padding(top = 28.dp, start = 6.dp, end = 6.dp)
                    )
                    b != null -> {
                        Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                            Image(b.asImageBitmap(), "Your weekly Wrapped card", Modifier.clip(RoundedCornerShape(28.dp)), contentScale = ContentScale.Fit)
                        }
                        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            GlassOutlinedButton({ export(false) }, Modifier.weight(1f)) { Text("Save") }
                            GlassOutlinedButton({ export(true) }, Modifier.weight(1f)) { Text("Share") }
                        }
                    }
                    else -> Box(Modifier.weight(1f).fillMaxWidth())
                }
            }
        }
    }
}
