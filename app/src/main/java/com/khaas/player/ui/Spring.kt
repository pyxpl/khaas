package com.khaas.player.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Velocity
import kotlin.math.abs

/** iOS-style rubber-band: dragging past the end stretches the content, releasing springs it back. Put it BEFORE the scrollable in the chain. */
fun Modifier.springBounce(): Modifier = composed {
    if (LocalReduceMotion.current) return@composed this
    var off by remember { mutableFloatStateOf(0f) }
    val conn = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.Drag && off != 0f && off * available.y < 0f) {
                    val r = 0.5f / (1f + abs(off) / 300f)
                    val n = off + available.y * r
                    return if (n * off <= 0f) { val used = -off / r; off = 0f; Offset(0f, used) }
                    else { off = n; Offset(0f, available.y) }
                }
                return Offset.Zero
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.Drag && available.y != 0f) {
                    off += available.y * (0.5f / (1f + abs(off) / 300f))
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }
            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                val from = off
                val v = if (from == 0f) available.y * 0.12f else 0f
                if (from != 0f || v != 0f) animate(from, 0f, v, spring(dampingRatio = 0.55f, stiffness = 170f)) { x, _ -> off = x }
                return available
            }
        }
    }
    this.nestedScroll(conn).graphicsLayer { translationY = off }
}

/** True while the Battery power saver is on: springs, bounces and slides are skipped, things simply change. */
val LocalReduceMotion = compositionLocalOf { false }

/** Springy "squish" while a finger is down. Put it BEFORE clickable. */
fun Modifier.pressScale(): Modifier = composed {
    var pressed by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    val hapticsOn = rememberUpdatedState(LocalGlassHaptics.current)
    val reduce = LocalReduceMotion.current
    val s by animateFloatAsState(if (pressed && !reduce) 0.9f else 1f, spring(dampingRatio = 0.45f, stiffness = 600f), label = "press")
    this.graphicsLayer { scaleX = s; scaleY = s }
        .pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                pressed = true
                if (hapticsOn.value) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                waitForUpOrCancellation()
                pressed = false
            }
        }
}

/** Quick left-right wobble (like iOS "no" shake). Bump [tick] to trigger. */
fun Modifier.shake(tick: Int): Modifier = composed {
    val x = remember { Animatable(0f) }
    LaunchedEffect(tick) {
        if (tick > 0) {
            repeat(3) { x.animateTo(14f, tween(45)); x.animateTo(-14f, tween(45)) }
            x.animateTo(0f, spring(dampingRatio = 0.4f, stiffness = 500f))
        }
    }
    this.graphicsLayer { translationX = x.value }
}
