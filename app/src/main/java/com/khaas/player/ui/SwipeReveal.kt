package com.khaas.player.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Only one row is open at a time. Touched from the UI thread only. */
private var openRow: SwipeRevealState? = null

class SwipeRevealState(private val scope: CoroutineScope) {
    internal val offset = Animatable(0f)
    val isOpen: Boolean get() = offset.targetValue < 0f

    fun close() { settle(0f) }
    internal fun drag(x: Float) { scope.launch { offset.snapTo(x) } }
    internal fun settle(target: Float) {
        if (target < 0f) { openRow?.takeIf { it !== this }?.close(); openRow = this }
        else if (openRow === this) openRow = null
        scope.launch { offset.animateTo(target, spring(dampingRatio = 0.85f, stiffness = 500f)) }
    }
}

@Composable fun rememberSwipeRevealState(key: Any?): SwipeRevealState {
    val scope = rememberCoroutineScope()
    val state = remember(key) { SwipeRevealState(scope) }
    DisposableEffect(state) { onDispose { if (openRow === state) openRow = null } }
    return state
}

/**
 * Swipe a row left to slide its [actions] in from the right. A right swipe on a closed row is left alone, so it still goes to
 * the previous tab. The row and the actions move side by side, so see-through rows never show the buttons underneath.
 */
@Composable fun SwipeRevealRow(
    state: SwipeRevealState, enabled: Boolean, panelWidth: Dp,
    actions: @Composable RowScope.() -> Unit, content: @Composable () -> Unit
) {
    val panelPx = with(LocalDensity.current) { panelWidth.toPx() }
    val shown by remember(state) { derivedStateOf { state.offset.value < -0.5f } }
    LaunchedEffect(enabled) { if (!enabled) state.close() }
    Box(
        Modifier.fillMaxWidth().clipToBounds().pointerInput(state, enabled, panelPx) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                var x = state.offset.value
                val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                    if (over < 0f || x < 0f) {
                        change.consume()
                        x = (x + over).coerceIn(-panelPx, 0f)
                    }
                } ?: return@awaitEachGesture
                state.drag(x)
                horizontalDrag(start.id) { change ->
                    x = (x + change.positionChange().x).coerceIn(-panelPx, 0f)
                    change.consume()
                    state.drag(x)
                }
                state.settle(if (x < -panelPx * 0.4f) -panelPx else 0f)
            }
        }
    ) {
        Box(Modifier.graphicsLayer { translationX = state.offset.value }) { content() }
        if (shown) Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
            Row(
                Modifier.width(panelWidth).fillMaxHeight().graphicsLayer { translationX = panelPx + state.offset.value },
                verticalAlignment = Alignment.CenterVertically, content = actions
            )
        }
    }
}

@Composable fun RowScope.RevealAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick, Modifier.weight(1f).fillMaxHeight()) { Icon(icon, label, tint = MaterialTheme.colorScheme.primary) }
}
