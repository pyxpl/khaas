package com.khaas.player.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch

/** Next two songs as glass tiles: tap = play now · hold then drag onto the other tile = swap · hold then drag down = remove. */
@Composable fun UpNextPeek(vm: PlayerVM) {
    val extra by rememberExtra()
    val items = vm.upNext.take(2)
    if (!extra.peek || items.isEmpty()) return
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Text("UP NEXT", fontSize = 10.sp, letterSpacing = 1.2.sp, color = dim, modifier = Modifier.padding(start = 10.dp, bottom = 3.dp))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val gap = 8.dp
            val tileW = if (items.size == 2) (maxWidth - gap) / 2 else maxWidth
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                items.forEachIndexed { slot, q -> PeekTile(vm, q, slot, tileW.value, items.getOrNull(1 - slot), Modifier.width(tileW)) }
            }
        }
    }
}

@Composable private fun PeekTile(vm: PlayerVM, q: QItem, slot: Int, widthDp: Float, other: QItem?, modifier: Modifier) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val dx = remember(q.index) { Animatable(0f) }
    val dy = remember(q.index) { Animatable(0f) }
    var dragging by remember(q.index) { mutableStateOf(false) }
    var willRemove by remember(q.index) { mutableStateOf(false) }
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
    val shape = RoundedCornerShape(18.dp)
    val tint = if (willRemove) Color(0xFFFF5D73).copy(alpha = 0.28f) else Color.White.copy(alpha = if (dragging) 0.20f else 0.10f)
    val currentOther by rememberUpdatedState(other)
    val currentQ by rememberUpdatedState(q)
    val spr = spring<Float>(dampingRatio = 0.65f, stiffness = 420f)
    Row(
        modifier
            .zIndex(if (dragging) 1f else 0f)
            .graphicsLayer {
                translationX = dx.value; translationY = dy.value
                val k = if (dragging) 1.06f else 1f
                scaleX = k; scaleY = k
                alpha = if (willRemove) 0.7f else 1f
            }
            .clip(shape).background(tint)
            .clickable { vm.playQueueIndex(q.index) }
            .pointerInput(q.index, slot) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { dragging = true; haptics.performHapticFeedback(HapticFeedbackType.LongPress) },
                    onDrag = { change, amount ->
                        change.consume()
                        scope.launch { dx.snapTo(dx.value + amount.x); dy.snapTo((dy.value + amount.y).coerceAtLeast(-12f)) }
                        willRemove = dy.value + amount.y > 70f
                    },
                    onDragEnd = {
                        val o = currentOther
                        val widthPx = widthDp * density
                        val swap = o != null && ((slot == 0 && dx.value > widthPx * 0.4f) || (slot == 1 && dx.value < -widthPx * 0.4f))
                        if (willRemove) { haptics.performHapticFeedback(HapticFeedbackType.LongPress); vm.removeFromQueue(currentQ.index) }
                        else if (swap && o != null) { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); vm.moveQueueItem(currentQ.index, o.index) }
                        dragging = false; willRemove = false
                        scope.launch { launch { dx.animateTo(0f, spr) }; dy.animateTo(0f, spr) }
                    },
                    onDragCancel = {
                        dragging = false; willRemove = false
                        scope.launch { launch { dx.animateTo(0f, spr) }; dy.animateTo(0f, spr) }
                    }
                )
            }
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Thumb(vm, q.mediaId, Modifier.size(46.dp), label = q.title, small = true)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(q.title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (willRemove) "Release to remove" else q.artist, fontSize = 10.sp, color = if (willRemove) Color(0xFFFF8A9B) else dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
