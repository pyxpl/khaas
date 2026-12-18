package com.khaas.player.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A-Z fast scroller for the Songs list, on the right edge.
 *  - It shows (# then A to Z) while the list scrolls and hides itself ~1.4 s after you stop.
 *  - Slide a finger over the letters (or tap one) and the list jumps to the songs that start with it; a big letter shows in the middle.
 *  - While hidden it does not catch touches at all, so rows and normal scrolling at the right edge keep working.
 */
@Composable
internal fun AlphaScroller(index: PlayerVM.LetterIndex, listState: LazyListState, itemCount: Int, onScrubbing: (Boolean) -> Unit = {}) {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val still = LocalReduceMotion.current
    var touching by remember { mutableStateOf(false) }
    var dragLetter by remember { mutableIntStateOf(-1) }
    var visible by remember { mutableStateOf(false) }
    // The list's item count and letter table change while Paging loads. Reading them through these keeps the finger's gesture alive.
    val indexNow by rememberUpdatedState(index)
    val countNow by rememberUpdatedState(itemCount)
    var req by remember { mutableStateOf(-1 to 0) }      // (row to jump to, request number): the number makes tapping the same letter twice work
    LaunchedEffect(touching) { onScrubbing(touching) }
    // Sliding over many letters used to fire one jump per letter, each restarting Paging's load. Now only the letter you settle on
    // (for ~45 ms) is jumped to, one jump at a time, and the big letter still follows your finger instantly.
    LaunchedEffect(Unit) {
        snapshotFlow { req }.filter { it.first >= 0 }.collectLatest { (t, _) ->
            delay(45)
            listState.scrollToItem(t.coerceIn(0, (countNow - 1).coerceAtLeast(0)))
        }
    }

    val scrolling = listState.isScrollInProgress
    LaunchedEffect(scrolling, touching) {
        if (scrolling || touching) visible = true else { delay(1400); visible = false }
    }

    // the letter of the first visible row (highlighted while you scroll normally)
    val currentLetter by remember(index) {
        derivedStateOf {
            val first = listState.firstVisibleItemIndex
            var best = -1
            for (i in index.start.indices) if (index.count[i] > 0 && index.start[i] <= first) best = i
            best
        }
    }
    val active = if (touching) dragLetter else currentLetter

    val alpha by animateFloatAsState(if (visible) 1f else 0f, if (still) snap() else tween(220), label = "alphaScrollerShow")
    val ink = MaterialTheme.colorScheme.onSurface
    val primary = MaterialTheme.colorScheme.primary
    val n = index.labels.size

    fun jump(letter: Int) {
        if (letter == dragLetter) return
        dragLetter = letter
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        req = indexNow.start[letter] to req.second + 1
    }

    Box(Modifier.fillMaxSize()) {
        // the big letter while a finger is on the strip
        if (touching && dragLetter in 0 until n) {
            Box(
                Modifier.align(Alignment.Center).size(72.dp).clip(RoundedCornerShape(22.dp))
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)),
                contentAlignment = Alignment.Center
            ) { Text(index.labels[dragLetter], fontSize = 38.sp, fontWeight = FontWeight.Bold, color = primary) }
        }
        Column(
            Modifier.align(Alignment.CenterEnd).fillMaxHeight()
                .padding(top = 10.dp, bottom = 10.dp + lensInset(), end = 1.dp)
                .graphicsLayer { this.alpha = alpha }
                .clip(RoundedCornerShape(50))
                .background(ink.copy(alpha = 0.07f))
                .width(18.dp)
                // only catches touches while it is showing
                .then(
                    if (!visible && !touching) Modifier else Modifier
                        .pointerInput(Unit) {
                            detectVerticalDragGestures(
                                onDragStart = { o -> touching = true; dragLetter = -1; jump((o.y / size.height * indexNow.labels.size).toInt().coerceIn(0, indexNow.labels.size - 1)) },
                                onDragEnd = { touching = false },
                                onDragCancel = { touching = false }
                            ) { ch, _ -> ch.consume(); jump((ch.position.y / size.height * indexNow.labels.size).toInt().coerceIn(0, indexNow.labels.size - 1)) }
                        }
                        .pointerInput(Unit) {
                            detectTapGestures { o ->
                                touching = true; dragLetter = -1
                                jump((o.y / size.height * indexNow.labels.size).toInt().coerceIn(0, indexNow.labels.size - 1))
                                scope.launch { delay(450); touching = false }
                            }
                        }
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceEvenly
        ) {
            for (i in 0 until n) {
                Text(
                    index.labels[i], fontSize = 9.sp, lineHeight = 9.sp, textAlign = TextAlign.Center,
                    fontWeight = if (i == active) FontWeight.ExtraBold else FontWeight.SemiBold,
                    color = when {
                        i == active -> primary
                        index.count[i] == 0 -> ink.copy(alpha = 0.22f)     // no songs start with this letter
                        else -> ink.copy(alpha = 0.7f)
                    }
                )
            }
        }
    }
}
