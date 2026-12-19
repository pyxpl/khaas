package com.khaas.player.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.khaas.player.lyrics.LyricLine
import com.khaas.player.lyrics.Lyrics
import com.khaas.player.lyrics.isGuess
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.runtime.withFrameNanos
import com.khaas.player.lyrics.LyricWord
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlin.math.abs

/**
 * Synced lyric reader. Line sync scrolls and highlights the current line; when the lyrics carry REAL enhanced-LRC (ELRC) word timing,
 * the current line is also filled word by word (sung words bright, the word being sung fading in, the rest dim).
 * Estimated word timing (see WordGuess) is never shown here, so a guess cannot look like real sync.
 */
@Composable fun SyncedLyrics(
    vm: PlayerVM, l: Lyrics, anim: Boolean, blurFar: Boolean,
    modifier: Modifier = Modifier, center: Boolean = false, big: Boolean = false, offsetMs: Long = 0L,
    anchor: Float = 0.30f, bottomPad: Dp = 160.dp, fill: Color = MaterialTheme.colorScheme.onSurface, glow: Color? = null,
    scale: Float = 1f
) {
    val state = rememberLazyListState()
    val focusLens = LocalLens.current && LocalLensFocusLyrics.current && blurFar && l.synced
    val idx by remember(l, offsetMs) { derivedStateOf { if (l.synced) currentIndex(l.lines, vm.posMs + offsetMs) else -1 } }
    var vh by remember { mutableIntStateOf(0) }
    val dragged by state.interactionSource.collectIsDraggedAsState()
    var hold by remember { mutableStateOf(false) }
    LaunchedEffect(dragged) { if (dragged) hold = true else if (hold) { kotlinx.coroutines.delay(2800); hold = false } }

    LaunchedEffect(idx, vh > 0, hold) {
        if (idx < 0 || vh == 0 || hold) return@LaunchedEffect
        val target = vh * anchor
        val info = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == idx }
        if (info == null) {
            state.scrollToItem(idx)
            state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == idx }?.let { state.scrollBy(it.offset - target) }
        } else {
            val delta = info.offset - target
            if (anim) state.animateScrollBy(delta, tween(500, easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f))) else state.scrollBy(delta)
        }
    }

    // built once per size setting, not once per line per recomposition
    val baseStyle = remember(big, scale) {
        TextStyle(fontSize = ((if (big) 30f else 24f) * scale).sp, lineHeight = ((if (big) 38f else 31f) * scale).sp, fontWeight = FontWeight.Bold)
    }
    val activeLensStyle = remember(baseStyle) { baseStyle } // no glow: the current line is distinguished by brightness only
    LazyColumn(
        modifier.onSizeChanged { vh = it.height }.springBounce(), state,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 24.dp, bottom = bottomPad)
    ) {
        itemsIndexed(l.lines, key = { i, _ -> i }) { i, ln ->
            val active = i == idx
            val color = if (!l.synced || active) fill else fill.copy(alpha = if (abs(i - idx) == 1) 0.62f else 0.42f)
            val style = if (focusLens && active) activeLensStyle else baseStyle
            val distance = if (idx >= 0) abs(i - idx) else 0
            // the blur animation only exists while the lens focus effect is on; otherwise no line pays for it
            val lineBlur = if (focusLens) {
                // gentler: at most 3 soft steps, so far lines cost less to draw and the text stays readable
                val blurTarget = if (distance > 1) ((distance - 1).coerceAtMost(3) * 0.7f).dp else 0.dp
                animateDpAsState(blurTarget, animationSpec = tween(260), label = "lensLyricFocus").value
            } else 0.dp
            Column(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(enabled = l.synced) { vm.seek((ln.timeMs - offsetMs).coerceAtLeast(0L)) }
                    .padding(vertical = if (big) 10.dp else 8.dp, horizontal = 4.dp),
                horizontalAlignment = if (center) Alignment.CenterHorizontally else Alignment.Start
            ) {
                val blurMod = if (lineBlur.value > 0.05f) Modifier.blur(lineBlur, BlurredEdgeTreatment.Unbounded) else Modifier
                val words = ln.words
                if (active && l.synced && !l.isGuess() && !words.isNullOrEmpty()) {
                    WordSyncedText(vm, ln, offsetMs, style, fill, if (center) TextAlign.Center else TextAlign.Start, Modifier.fillMaxWidth().then(blurMod))
                } else Text(ln.text.ifBlank { "♪" }, style = style, color = color,
                    textAlign = if (center) TextAlign.Center else TextAlign.Start,
                    modifier = Modifier.fillMaxWidth().then(blurMod))
                // Translation / Hinglish sits BELOW the original line; the original is never replaced.
                ln.tr?.takeIf { it.isNotBlank() }?.let { tr ->
                    Text(tr, fontSize = (15f * scale).sp, lineHeight = (20f * scale).sp, fontStyle = FontStyle.Italic,
                        textAlign = if (center) TextAlign.Center else TextAlign.Start,
                        modifier = Modifier.fillMaxWidth().padding(top = 3.dp).then(blurMod),
                        color = fill.copy(alpha = if (!l.synced || active) 0.82f else 0.42f))
                }
            }
        }
    }
}

/**
 * One line with real word timing. Only the line being sung is built this way.
 *
 * The sweep is drawn, not recomposed: the line is laid out once (dim), and every frame the bright copy is revealed up to the
 * sung position in the draw phase with a soft edge. The playback position (polled a few times a second) is carried forward
 * by the frame clock, so the fill glides at the display's refresh rate instead of stepping.
 */
@Composable private fun WordSyncedText(
    vm: PlayerVM, ln: LyricLine, offsetMs: Long, style: TextStyle, fill: Color, align: TextAlign, modifier: Modifier
) {
    val words = ln.words ?: return
    val dim = fill.copy(alpha = 0.42f)
    val shape = remember(words) { WordShape.of(words, ln.endMs) }
    val text = remember(shape) { shape.text }
    val clock = remember(ln, offsetMs) { mutableLongStateOf(Long.MIN_VALUE) }
    var layout by remember(text) { mutableStateOf<TextLayoutResult?>(null) }
    val layerPaint = remember { Paint() }

    LaunchedEffect(ln, offsetMs) {
        snapshotFlow { vm.playing && AppState.foreground && !AppState.reelOpen }.distinctUntilChanged().collectLatest { active ->
            if (!active) {
                clock.longValue = vm.posMs + offsetMs
                if (!vm.playing) snapshotFlow { vm.posMs }.collect { clock.longValue = it + offsetMs }
                return@collectLatest
            }
            var seen = Long.MIN_VALUE; var base = 0L; var baseNs = 0L; var last = Long.MIN_VALUE
            while (true) {
                withFrameNanos { ns ->
                    val sample = vm.posMs
                    if (sample != seen) { seen = sample; base = sample; baseNs = ns }
                    val speed = vm.rawPrefs.value.speed
                    val p = base + ((ns - baseNs) / 1_000_000f * speed).toLong() + offsetMs
                    // a fresh sample may land a few ms behind the carried-forward position; never let the fill step backwards for that
                    val v = if (last != Long.MIN_VALUE && p < last && last - p < 150L) last else p
                    last = v
                    clock.longValue = v
                }
            }
        }
    }

    Text(
        text, style = style, color = dim, textAlign = align,
        onTextLayout = { layout = it },
        modifier = modifier.drawWithContent {
            drawContent()
            val lay = layout ?: return@drawWithContent
            val pos = clock.longValue                      // read here: a new position redraws, it does not recompose
            val cur = shape.wordAt(pos)
            if (cur < 0) return@drawWithContent
            val frac = shape.fraction(cur, pos)
            val s = shape.starts[cur]; val e = shape.ends[cur]
            if (e <= s || e > lay.layoutInput.text.length) return@drawWithContent
            val line = lay.getLineForOffset(s)
            val first = lay.getBoundingBox(s); val lastBox = lay.getBoundingBox(e - 1)
            val rtl = lay.getParagraphDirection(s) == ResolvedTextDirection.Rtl
            val sameLine = lay.getLineForOffset(e - 1) == line
            val a0 = if (rtl) first.right else first.left
            val a1 = if (!sameLine) (if (rtl) lay.getLineLeft(line) else lay.getLineRight(line)) else if (rtl) lastBox.left else lastBox.right
            val front = a0 + (a1 - a0) * frac
            val top = lay.getLineTop(line); val bottom = lay.getLineBottom(line)
            val feather = 16.dp.toPx()
            drawIntoCanvas { canvas ->
                canvas.saveLayer(Rect(0f, 0f, size.width, size.height), layerPaint)
                drawText(lay, color = fill)
                // nothing below the line being sung
                drawRect(Color.Transparent, Offset(0f, bottom), Size(size.width, (size.height - bottom).coerceAtLeast(0f)), blendMode = BlendMode.DstIn)
                if (!rtl) {
                    val fx = front.coerceIn(0f, size.width)
                    drawRect(Color.Transparent, Offset(fx, top), Size(size.width - fx, bottom - top), blendMode = BlendMode.DstIn)
                    val fs = (fx - feather).coerceAtLeast(0f)
                    if (fx > fs) drawRect(
                        Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = fs, endX = fx),
                        Offset(fs, top), Size(fx - fs, bottom - top), blendMode = BlendMode.DstIn
                    )
                } else {
                    val fx = front.coerceIn(0f, size.width)
                    drawRect(Color.Transparent, Offset(0f, top), Size(fx, bottom - top), blendMode = BlendMode.DstIn)
                    val fe = (fx + feather).coerceAtMost(size.width)
                    if (fe > fx) drawRect(
                        Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), startX = fx, endX = fe),
                        Offset(fx, top), Size(fe - fx, bottom - top), blendMode = BlendMode.DstIn
                    )
                }
                canvas.restore()
            }
        }
    )
}

/** The words of one line reduced to plain arrays: text, character ranges and resolved start/end times. Built once per line. */
private class WordShape private constructor(
    val text: String, val starts: IntArray, val ends: IntArray, private val startMs: LongArray, private val endMs: LongArray
) {
    /** Index of the word being sung at [pos] (the last word that has started), or -1 before the first word. */
    fun wordAt(pos: Long): Int {
        var cur = -1
        for (i in startMs.indices) { if (startMs[i] <= pos) cur = i else break }
        return cur
    }
    fun fraction(i: Int, pos: Long): Float = ((pos - startMs[i]).toFloat() / (endMs[i] - startMs[i]).coerceAtLeast(1L)).coerceIn(0f, 1f)

    companion object {
        fun of(words: List<LyricWord>, lineEnd: Long?): WordShape {
            val sb = StringBuilder()
            val n = words.size
            val starts = IntArray(n); val ends = IntArray(n); val st = LongArray(n); val en = LongArray(n)
            for (i in 0 until n) {
                val w = words[i]
                starts[i] = sb.length
                sb.append(w.text)
                ends[i] = starts[i] + w.text.trimEnd().length
                st[i] = w.startMs
                en[i] = w.endMs?.takeIf { it > w.startMs } ?: words.getOrNull(i + 1)?.startMs ?: lineEnd ?: (w.startMs + 450L)
            }
            return WordShape(sb.toString(), starts, ends, st, en)
        }
    }
}

@Composable fun Gap(h: Dp) = Spacer(Modifier.height(h))
