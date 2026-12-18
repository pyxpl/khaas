package com.khaas.player.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A single demand-driven Compose frame source for active Khaas visuals. */
object SharedAnimationClock {
    private val _subscribers = MutableStateFlow(0)
    val subscribers = _subscribers.asStateFlow()
    private val _frames = MutableStateFlow(0L)
    val frames = _frames.asStateFlow()

    @Synchronized fun acquire() { _subscribers.value = (_subscribers.value + 1).coerceAtLeast(0) }
    @Synchronized fun release() { _subscribers.value = (_subscribers.value - 1).coerceAtLeast(0) }
    fun publish(frameNanos: Long) { _frames.value = frameNanos }
}

/** Starts only while at least one animated component is subscribed and the owning UI is active. */
@Composable
fun SharedAnimationClockHost(active: Boolean) {
    val count by SharedAnimationClock.subscribers.collectAsState()
    LaunchedEffect(active, count > 0) {
        if (!active || count <= 0) return@LaunchedEffect
        while (true) SharedAnimationClock.publish(withFrameNanos { it })
    }
}

/** Register a visible animation as a demand on the shared frame source. */
@Composable
fun rememberSharedAnimationSubscription(active: Boolean) {
    DisposableEffect(active) {
        if (active) SharedAnimationClock.acquire()
        onDispose { if (active) SharedAnimationClock.release() }
    }
}
