package com.khaas.player.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.pager.PagerState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.abs

/**
 * Tab swipe (Home / Library / EQ / Settings): a quiet "glide". While the pager slides a page sideways, the page that is leaving or
 * arriving also softens (opacity), settles in (a few percent of scale) and trails the swipe a little (parallax), so the pages feel
 * like layers of depth.
 *
 * Why it is cheap: ONE graphicsLayer per page, plain float maths, nothing else. No clip, no rounded shape, no 3D camera, no gradient
 * or rim drawn over the page, and alpha uses ModulateAlpha so the page is never rendered into an off-screen buffer. A resting page is
 * not touched at all. Values are read inside the layer lambda, so a swipe never recomposes the pages: a few float operations per frame,
 * which keeps a 90 Hz panel at 90 fps with almost no extra GPU or battery cost.
 */
object TabGlide {
    const val MIN_ALPHA = 0.55f       // opacity of a page a full page away
    const val MIN_SCALE = 0.955f      // size of a page a full page away
    const val PARALLAX = 0.14f        // a page trails the swipe by this share of its width

    /** 0 = resting, 1 = a full page away; smooth at both ends so nothing jumps in the first pixels of a drag. */
    fun ease(a: Float): Float = a * a * (3f - 2f * a)
}

@OptIn(ExperimentalFoundationApi::class)
fun Modifier.glidePage(state: PagerState, page: Int): Modifier = graphicsLayer {
    val pos = (page - state.currentPage) - state.currentPageOffsetFraction
    val a = abs(pos).coerceIn(0f, 1f)
    if (a < 0.001f) return@graphicsLayer          // resting: leave the page exactly as it was
    val e = TabGlide.ease(a)
    compositingStrategy = CompositingStrategy.ModulateAlpha
    alpha = 1f - (1f - TabGlide.MIN_ALPHA) * e
    val s = 1f - (1f - TabGlide.MIN_SCALE) * e
    scaleX = s; scaleY = s
    translationX = -pos.coerceIn(-1f, 1f) * size.width * TabGlide.PARALLAX * e
}
