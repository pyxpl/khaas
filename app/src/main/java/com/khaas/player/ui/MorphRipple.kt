@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.khaas.player.ui

import android.app.Activity
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import kotlin.math.hypot

object Morph { var open by mutableStateOf(false); var enabled by mutableStateOf(true) }
val LocalMorph = staticCompositionLocalOf<SharedTransitionScope?> { null }

/** Same key on the mini player (full = false) and the player (full = true) makes one morph into the other. */
@Composable fun Modifier.morph(key: String, full: Boolean): Modifier {
    val scope = LocalMorph.current ?: return this
    if (!Morph.enabled) return this
    return with(scope) {
        this@morph.sharedElementWithCallerManagedVisibility(rememberSharedContentState(key), visible = Morph.open == full)
    }
}

object Ripple {
    var shot by mutableStateOf<Bitmap?>(null)
    var origin = Offset.Zero
}

/** Photographs the old look, applies the change, then opens a growing hole in the photo. */
@Composable fun rememberRipple(): (() -> Unit) -> Unit {
    val activity = LocalContext.current as? Activity
    return remember(activity) {
        { change: () -> Unit ->
            val view = activity?.window?.decorView
            if (activity == null || view == null || view.width == 0) change() else {
                val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                PixelCopy.request(activity.window, bmp, { result ->
                    if (result == PixelCopy.SUCCESS) Ripple.shot = bmp
                    change()
                }, Handler(Looper.getMainLooper()))
            }
        }
    }
}

@Composable fun MotionRoot(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.pressed }?.let { Ripple.origin = it.position }
        }
    }) {
        // SharedTransitionLayout (Compose lookahead) is NOT used: with lists inside it Compose 1.7 can crash with
        // "Placement happened before lookahead". LocalMorph stays null, so every .morph() call is a no-op.
        content()
        val shot = Ripple.shot ?: return@Box
        val grow = remember(shot) { Animatable(0f) }
        LaunchedEffect(shot) {
            grow.animateTo(1f, tween(600))
            Ripple.shot = null
        }
        val image = remember(shot) { shot.asImageBitmap() }
        Canvas(Modifier.fillMaxSize()) {
            val hole = Path().apply { addOval(Rect(Ripple.origin, hypot(size.width, size.height) * grow.value)) }
            clipPath(hole, ClipOp.Difference) { drawImage(image) }
        }
    }
}
