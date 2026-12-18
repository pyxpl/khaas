package com.khaas.player.ui

import android.content.Intent
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Share
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.khaas.player.data.Festivals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import com.khaas.player.data.AppHttp
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime

/** The everyday pictures (assets/greetings/day_<name>.webp) and the little note that goes with each. One per day, in a fixed rotation. */
private val DAILY = listOf(
    "comfort" to "Home is wherever you hold me.",
    "eating" to "Even the simplest meal is better with you.",
    "eyes" to "I could get lost in your eyes, again and again.",
    "flower" to "Small flowers, big feelings.",
    "hand" to "Your hand in mine. Nothing else needed.",
    "lifting" to "You make me feel like I can fly.",
    "look" to "That look. Every single time.",
    "rain" to "Rain is better when we share the umbrella.",
    "roller" to "Life with you is a roller coaster. I'd ride it forever.",
    "sky" to "Under the same sky, always.",
    "sunset" to "Every sunset is better beside you."
)

/** Pictures already decoded this run, so Home shows the greeting on its very first frame and returning to Home costs nothing. */
object GreetingCache {
    private val map = java.util.concurrent.ConcurrentHashMap<String, ImageBitmap>()
    fun get(name: String, sample: Int): ImageBitmap? = map["$name@$sample"]
    fun trimMemory(level: Int) {
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) map.clear()
        else if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) map.entries.take(map.size / 2).forEach { map.remove(it.key) }
    }
    fun load(ctx: android.content.Context, name: String, sample: Int = 1): ImageBitmap? {
        get(name, sample)?.let { return it }
        val bmp = runCatching {
            val o = BitmapFactory.Options().apply { inSampleSize = sample }
            ctx.assets.open("greetings/$name.webp").use { BitmapFactory.decodeStream(it, null, o) }?.asImageBitmap()
        }.getOrNull()
        if (bmp != null) map["$name@$sample"] = bmp
        return bmp
    }
    /** Called while the welcome screen plays: decodes today's picture (festival or everyday) in the background. */
    suspend fun preloadToday(ctx: android.content.Context) = withContext(Dispatchers.IO) {
        runCatching {
            Festivals.load(ctx)
            val today = LocalDate.now()
            val ev = Festivals.today(today)
            val name = if (ev != null && Festivals.INFO[ev.id] != null) "fest_${ev.id}" else "day_${DAILY[Math.floorMod(today.toEpochDay(), DAILY.size.toLong()).toInt()].first}"
            load(ctx, name)
        }
    }
}

/** Reads one picture from assets/greetings. [sample] > 1 decodes a tiny version (used for the locked previews). */
@Composable private fun rememberGreetingPicture(name: String, sample: Int = 1): ImageBitmap? {
    val ctx = LocalContext.current
    val bmp by produceState<ImageBitmap?>(GreetingCache.get(name, sample), name, sample) {
        value = GreetingCache.get(name, sample) ?: withContext(Dispatchers.IO) { GreetingCache.load(ctx, name, sample) }
    }
    return bmp
}

@Composable private fun GreetingFull(picture: String, title: String?, line: String, share: Boolean, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val bmp = rememberGreetingPicture(picture)
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black).clickable(onClick = onClose)) {
            if (bmp != null) Image(bmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            IconButton(onClose, Modifier.align(Alignment.TopEnd).padding(12.dp)) { Icon(Icons.Default.Close, "Close", tint = Color.White) }
            if (share && title != null) {
                IconButton({
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "$title! $line")
                    ctx.startActivity(Intent.createChooser(send, "Send your wishes").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }, Modifier.align(Alignment.BottomEnd).padding(16.dp).clip(RoundedCornerShape(50)).background(Color(0x66000000))) {
                    Icon(Icons.Default.Share, "Share wishes", tint = Color.White)
                }
            }
        }
    }
}

/** An upcoming festival: its picture with the name and the countdown. Tap to see it full screen. */
@Composable private fun UpcomingPreview(picture: String, name: String, whenText: String, onClick: () -> Unit) {
    val bmp = rememberGreetingPicture(picture, sample = 2)
    Box(Modifier.width(98.dp).aspectRatio(0.62f).clip(RoundedCornerShape(16.dp)).background(Color(0xFF1A1424)).clickable(onClick = onClick)) {
        if (bmp != null) Image(bmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = BiasAlignment(0f, -0.3f))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color(0xCC000000))))
        Column(Modifier.align(Alignment.BottomStart).padding(8.dp)) {
            Text(name, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 2)
            Text(whenText, fontSize = 11.sp, color = Color.White.copy(alpha = 0.85f))
        }
    }
}

// ───────────────────────── Home backdrop version: the picture is the background, nothing sits on top of it ─────────────────────────

/** Today's picture and note, plus the next few festivals as plain text. */
class GreetingInfo(val picture: String, val title: String?, val line: String, val festival: Boolean)
class UpcomingItem(val id: String, val name: String, val whenText: String)
class GreetingModel(val info: GreetingInfo, val upcoming: List<UpcomingItem>)

@Composable fun rememberGreeting(): GreetingModel {
    val ctx = LocalContext.current
    val http = remember { AppHttp.client }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { Festivals.load(ctx) }
        tick++
        if (Festivals.refreshIfStale(ctx, http)) tick++
    }
    val today = LocalDate.now()
    LaunchedEffect(today) {      // roll over at midnight while the app stays open
        delay(Duration.between(LocalDateTime.now(), today.plusDays(1).atStartOfDay()).toMillis() + 1000L)
        tick++
    }
    return remember(today, tick) {
        val event = Festivals.today(today)
        val info = event?.let { Festivals.INFO[it.id] }
        val daily = DAILY[Math.floorMod(today.toEpochDay(), DAILY.size.toLong()).toInt()]
        val g = if (event != null && info != null) GreetingInfo("fest_${event.id}", info.greeting, info.wish, true)
                else GreetingInfo("day_${daily.first}", null, daily.second, false)
        val up = Festivals.upcoming(today, 4).mapNotNull { (ev, days) ->
            Festivals.INFO[ev.id]?.let { UpcomingItem(ev.id, it.name, if (days == 1L) "tomorrow" else "in $days days") }
        }
        GreetingModel(g, up)
    }
}

/**
 * The picture as the top of the page: full width, drifting slower than the content (parallax), fading into whatever background the
 * app has (a real alpha fade, so it works over any theme). [scroll] is read only inside the layer, so scrolling never recomposes it.
 */
@Composable fun GreetingBackdrop(picture: String, scroll: () -> Int, modifier: Modifier = Modifier) {
    val bmp = rememberGreetingPicture(picture)
    Box(modifier) {
        if (bmp != null) Image(
            bmp, null,
            Modifier.fillMaxSize()
                .graphicsLayer {
                    val sy = scroll().toFloat()
                    translationY = -sy * 0.42f
                    alpha = (1f - sy / (size.height * 0.85f)).coerceIn(0f, 1f)
                    compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen
                }
                .drawWithContent {
                    drawContent()
                    drawRect(Brush.verticalGradient(0f to Color.Black, 0.52f to Color.Black, 1f to Color.Transparent), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
                },
            contentScale = ContentScale.Crop, alignment = BiasAlignment(0f, -0.35f)
        )
        // a soft shade at the very top keeps the date and greeting readable on bright pictures
        Box(Modifier.fillMaxWidth().height(170.dp).background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.42f), Color.Transparent))))
    }
}

/** Full-screen view of today's picture (with the share button on festival days). */
@Composable fun GreetingFullView(g: GreetingInfo, onClose: () -> Unit) = GreetingFull(g.picture, g.title, g.line, share = g.festival, onClose = onClose)

/** The next festivals as small picture cards (name + countdown on the picture). Tap one to see its picture full screen. */
@Composable
fun UpcomingChips(items: List<UpcomingItem>) {
    if (items.isEmpty()) return
    var peek by remember { mutableStateOf<String?>(null) }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(horizontal = 2.dp)) {
        items(items, key = { it.id }) { u ->
            UpcomingPreview("fest_${u.id}", u.name, u.whenText.replaceFirstChar { it.uppercase() }) { peek = u.id }
        }
    }
    peek?.let { id ->
        val pi = Festivals.INFO[id]
        if (pi != null) GreetingFull("fest_$id", pi.greeting, pi.wish, share = false) { peek = null }
    }
}
