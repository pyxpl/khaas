package com.khaas.player.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.khaas.player.playback.PlaybackService
import kotlinx.coroutines.delay
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.sin

/** 1 = last skip went forward, -1 = back. */
object TrackMotion { var dir = 1 }

/** The player shrinks with the back swipe, before the finger lifts. */
@Composable fun PredictiveClose(onClose: () -> Unit, content: @Composable () -> Unit) {
    val back = remember { Animatable(0f) }
    PredictiveBackHandler { events ->
        try {
            events.collect { back.snapTo(it.progress) }
            onClose()
        } catch (e: CancellationException) {
            back.animateTo(0f)
        }
    }
    Box(Modifier.graphicsLayer {
        val s = 1f - 0.12f * back.value
        scaleX = s; scaleY = s; translationY = back.value * 60.dp.toPx()
    }) { content() }
}

@Composable fun PlayPauseIcon(playing: Boolean, modifier: Modifier, tint: Color) {
    if (LocalAppTheme.current.isFx && !fxStill()) { FxPlayPauseIcon(playing, modifier, tint); return }
    val t by animateFloatAsState(if (playing) 1f else 0f, spring(stiffness = 500f), label = "playPause")
    Canvas(modifier.semantics { contentDescription = if (playing) "Pause" else "Play" }) {
        fun quad(vararg v: Float) = Path().apply {
            moveTo(v[0] * size.width, v[1] * size.height)
            for (i in 2 until v.size step 2) lineTo(v[i] * size.width, v[i + 1] * size.height)
            close()
        }
        fun mix(a: Float, b: Float) = a + (b - a) * t
        // two halves of the triangle slide apart into the two pause bars
        drawPath(quad(mix(.3f, .25f), .2f, mix(.55f, .42f), mix(.35f, .2f), mix(.55f, .42f), mix(.65f, .8f), mix(.3f, .25f), .8f), tint)
        drawPath(quad(mix(.55f, .58f), mix(.35f, .2f), mix(.8f, .75f), mix(.5f, .2f), mix(.8f, .75f), mix(.5f, .8f), mix(.55f, .58f), mix(.65f, .8f)), tint)
    }
}

private fun DrawScope.stickFigure(x: Float, foot: Float, h: Float, swing: Float, lean: Float, color: Color) {
    val w = h * 0.07f
    val hip = Offset(x, foot - h * 0.4f)
    val neck = Offset(x + lean * h, foot - h * 0.72f)
    fun limb(a: Offset, b: Offset) = drawLine(color, a, b, w, StrokeCap.Round)
    drawCircle(color, h * 0.13f, Offset(neck.x + lean * h * 0.3f, neck.y - h * 0.14f), style = Stroke(w))
    limb(hip, neck)
    limb(hip, Offset(x - swing * h * 0.22f, foot))
    limb(hip, Offset(x + swing * h * 0.22f, foot))
    limb(neck, Offset(neck.x + h * 0.3f * (if (lean < 0f) -1f else 1f), neck.y + h * 0.08f))
}

/** On a cover change a figure runs across, pushing in the direction of the skip. */
@Composable fun StickHandover(key: Any?, modifier: Modifier) {
    val run = remember { Animatable(1f) }
    var last by remember { mutableStateOf(key) }
    LaunchedEffect(key) {
        if (key != last) {
            last = key
            run.snapTo(0f)
            run.animateTo(1f, tween(700, easing = LinearEasing))
        }
    }
    Canvas(modifier) {
        val t = run.value
        if (t < 1f) {
            val dir = TrackMotion.dir
            // forward skip: new cover enters from the right, so the figure pushes right to left
            val x = if (dir > 0) size.width * (1f - t) else size.width * t
            stickFigure(x, size.height * 0.96f, size.height * 0.3f, sin(t * 28f), -0.18f * dir, Color.White)
        }
    }
}

/** Last minute of the sleep timer: the screen dims and a figure dozes off. Touches pass through. */
@Composable fun SleepyOverlay() {
    var left by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            val at = PlaybackService.sleepAtMs
            left = if (at > 0) at - android.os.SystemClock.elapsedRealtime() else 0L
            delay(1000)
        }
    }
    if (left !in 1L..60_000L) return
    val sleepy by animateFloatAsState(1f - left / 60_000f, tween(1000, easing = LinearEasing), label = "sleepy")
    Canvas(Modifier.fillMaxSize()) {
        drawRect(Color.Black.copy(alpha = 0.6f * sleepy))
        val h = 90.dp.toPx()
        val x = size.width / 2f
        val foot = size.height * 0.75f
        stickFigure(x, foot, h, 0.6f, 0.05f + 0.3f * sleepy, Color.White.copy(alpha = 0.8f))
        // three drifting z shapes
        for (i in 0..2) {
            val s = (6 + i * 3).dp.toPx()
            val zx = x + h * 0.5f + i * s * 1.4f
            val zy = foot - h - i * s * 1.6f
            val z = Path().apply { moveTo(zx, zy); lineTo(zx + s, zy); lineTo(zx, zy + s); lineTo(zx + s, zy + s) }
            drawPath(z, Color.White.copy(alpha = sleepy), style = Stroke(2.dp.toPx()))
        }
    }
}
