package com.khaas.player.ui

import android.content.Context
import android.graphics.Bitmap
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawOutline
import kotlin.math.PI
import kotlin.math.sin
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * Lens Glass: real refraction for floating glass (Android 13+).
 *
 * How it works: floating glass (bottom bar, mini player, lyrics sheet) registers its on-screen rectangle as a "zone".
 * The content BEHIND it (lists, cover, titles) lives in a layer marked with Modifier.lensed(). That layer gets a small
 * GPU shader which, only inside the zones, magnifies and gently bends the picture, with optional colour dispersion in Crystal mode. Then the glass itself (tint, rim light) is drawn on top. Nothing outside the zones is touched, and the
 * glass is never part of the layer it refracts, so there is no feedback loop.
 */

/** Fixed, cool accent for the Lens Glass theme: album art never recolours the app. */
val LensAccent = Color(0xFFBFD9FF)
/** The same accent for Lens light mode, deep enough to read on white. */
val LensAccentLight = Color(0xFF2F5FB3)

/** True while music plays: the glass then comes alive (light sweep, breathing rim, drifting cover). */
object LensPlayState { var playing by mutableStateOf(false) }

val LocalLens = compositionLocalOf { false }
val LocalLensOpacity = compositionLocalOf { 0.35f }
val LocalLensInset = compositionLocalOf { 0.dp }
val LocalLensZones = compositionLocalOf<LensZones?> { null }
val LocalLensFocusLyrics = compositionLocalOf { false }
/** Lens only: pressing a glass button gives a light tick (see [pressScale]). */
val LocalGlassHaptics = compositionLocalOf { false }

/** Extra bottom space lists need so their last row can scroll clear of the floating bars (0 in other themes). */
@Composable fun lensInset(): Dp = LocalLensInset.current

private const val LENS_AGSL = """
uniform shader uContent;
uniform float4 uZ0;
uniform float4 uZ1;
uniform float4 uZ2;
uniform float4 uZ3;
uniform float4 uZ4;
uniform float4 uZ5;
uniform float4 uZ6;
uniform float4 uZ7;
uniform float4 uRad0;
uniform float4 uRad1;
uniform float2 uSize;
uniform float uDepth;
uniform float uBevel;
uniform float uZoom;
uniform float uDisp;
uniform float uMaxHalf;

float sdRound(float2 p, float2 hs, float r) {
  float2 q = abs(p) - hs + float2(r, r);
  return length(max(q, float2(0.0, 0.0))) + min(max(q.x, q.y), 0.0) - r;
}

// Small glass pills only. Inside: a faint magnification that fades to nothing at the rim (so there is never a jump).
// At the rim: a very gentle inward pull, limited so the picture can never stretch more than about 1.4x or fold over.
float2 zoneShift(float2 c, float4 z, float rad) {
  float2 hs = (z.zw - z.xy) * 0.5;
  if (hs.x < 1.0 || hs.y < 1.0) return float2(0.0, 0.0);
  float sh = min(hs.x, hs.y);
  if (sh > uMaxHalf) return float2(0.0, 0.0);
  float2 p = c - (z.xy + z.zw) * 0.5;
  float r = min(rad, sh);
  float d = sdRound(p, hs, r);
  if (d > 0.0) return float2(0.0, 0.0);
  float bevel = min(uBevel, sh);
  float inside = clamp(-d / bevel, 0.0, 1.0);
  float2 mag = -p * (uZoom - 1.0) * smoothstep(0.0, 1.0, inside);
  float edge = pow(1.0 - inside, 2.0);
  float e = 1.0;
  float2 g = float2(
    sdRound(p + float2(e, 0.0), hs, r) - sdRound(p - float2(e, 0.0), hs, r),
    sdRound(p + float2(0.0, e), hs, r) - sdRound(p - float2(0.0, e), hs, r));
  float2 n = g / max(length(g), 0.0001);
  return mag - n * edge * min(uDepth, bevel * 0.18);
}

half4 main(float2 c) {
  float2 s = zoneShift(c, uZ0, uRad0.x) + zoneShift(c, uZ1, uRad0.y)
           + zoneShift(c, uZ2, uRad0.z) + zoneShift(c, uZ3, uRad0.w)
           + zoneShift(c, uZ4, uRad1.x) + zoneShift(c, uZ5, uRad1.y)
           + zoneShift(c, uZ6, uRad1.z) + zoneShift(c, uZ7, uRad1.w);
  float2 lo = float2(0.5, 0.5);
  float2 hi = max(uSize - float2(0.5, 0.5), lo);
  float2 q = clamp(c + s, lo, hi);
  // Crystal glass separates the red and blue samples only where a lens zone bends the image.
  // Outside the registered glass rectangles s is zero, so the rest of the screen is unchanged.
  float fringe = uDisp * smoothstep(0.75, 4.0, length(s));
  if (fringe <= 0.0) return uContent.eval(q);
  half4 green = uContent.eval(q);
  half4 red = uContent.eval(clamp(c + s * (1.0 + fringe), lo, hi));
  half4 blue = uContent.eval(clamp(c + s * (1.0 - fringe), lo, hi));
  return half4(red.r, green.g, blue.b, green.a);
}
"""

/** The eight glass rectangles currently on screen (window pixels). Shared by the glass and the layers behind it. */
@Stable
class LensZones {
    data class Zone(val l: Float, val t: Float, val r: Float, val b: Float, val radius: Float)

    private val map = mutableStateMapOf<Any, Zone>()
    @Volatile private var snapshot: List<Zone> = emptyList()

    /** One compiled shader for the whole app; null if the device refuses it (then glass simply has no refraction). */
    internal val shader: RuntimeShader? by lazy { runCatching { RuntimeShader(LENS_AGSL) }.getOrNull() }

    fun put(key: Any, z: Zone) {
        if (map[key] != z) { map[key] = z; snapshot = map.values.toList() }
    }
    fun remove(key: Any) {
        if (map.remove(key) != null) snapshot = map.values.toList()
    }
    fun list(): List<Zone> = snapshot
}

/**
 * Marks the layer whose pixels get refracted under the glass zones. Put it on the container of the scrolling content,
 * never on the glass itself. [enabled] = false removes the effect completely (no offscreen pass).
 */
@Composable
fun Modifier.lensed(enabled: Boolean = true, paused: () -> Boolean = { false }): Modifier {
    val zones = LocalLensZones.current
    val density = LocalDensity.current.density
    var origin by remember { mutableStateOf(Offset.Zero) }
    if (zones == null || !enabled) return this
    return this
        .onGloballyPositioned { val p = it.positionInWindow(); if (p != origin) origin = p }
        .graphicsLayer {
            val sh = zones.shader
            val list = zones.list()
            // [paused] is optional and the main screen no longer uses it: the glass must keep bending the picture WHILE it moves.
            if (sh == null || list.isEmpty() || paused()) {
                renderEffect = null
            } else {
                val o = origin
                fun l(i: Int, f: (LensZones.Zone) -> Float) = if (i < list.size) f(list[i]) else 0f
                for (i in 0 until 8) {
                    sh.setFloatUniform(
                        "uZ$i",
                        l(i) { it.l } - o.x, l(i) { it.t } - o.y, l(i) { it.r } - o.x, l(i) { it.b } - o.y
                    )
                }
                sh.setFloatUniform("uRad0", l(0) { it.radius }, l(1) { it.radius }, l(2) { it.radius }, l(3) { it.radius })
                sh.setFloatUniform("uRad1", l(4) { it.radius }, l(5) { it.radius }, l(6) { it.radius }, l(7) { it.radius })
                sh.setFloatUniform("uSize", size.width, size.height)
                // Crystal look, fixed: stronger bend + fine colour fringe on the glass rim
                sh.setFloatUniform("uDepth", 6.5f * density)     // rim pull (px); capped inside the shader
                sh.setFloatUniform("uBevel", 32f * density)      // how wide the rim band is
                sh.setFloatUniform("uZoom", 1.085f)              // magnification under the glass
                sh.setFloatUniform("uDisp", 0.28f)               // colour fringe at the rim
                sh.setFloatUniform("uMaxHalf", 34f * density)    // only pills up to ~68dp tall are ever refracted
                renderEffect = RenderEffect.createRuntimeShaderEffect(sh, "uContent").asComposeRenderEffect()
            }
        }
}

/**
 * The glass itself: registers its rectangle as a refraction zone and draws the tinted body, rim light and edge.
 * [opacity] = how strong the tint behind the icons is (0 = clearest). [backingMin]/[backingMax] set the tint range.
 */
@Composable
fun Modifier.lensGlass(
    shape: Shape,
    radiusDp: Float = 999f,
    strength: Float = 1f,
    opacity: Float? = null,
    backingMin: Float = 0.10f,
    backingMax: Float = 0.6f
): Modifier {
    val zones = LocalLensZones.current
    val key = remember { Any() }
    val density = LocalDensity.current.density
    val a = (opacity ?: LocalLensOpacity.current).coerceIn(0f, 1f)
    if (zones != null) DisposableEffect(zones) { onDispose { zones.remove(key) } }
    val register = if (zones == null) Modifier else Modifier.onGloballyPositioned { c ->
        val p = c.positionInWindow()
        zones.put(key, LensZones.Zone(p.x, p.y, p.x + c.size.width, p.y + c.size.height, radiusDp * density))
    }
    val dark = LocalDark.current
    return this.then(register).liquid(
        shape, dark, MaterialTheme.colorScheme.primary, strength.coerceIn(0.3f, 1.3f),
        backing = (if (dark) Color(0xFF0B0E14) else Color(0xFFFFFFFF)).copy(alpha = backingMin + (backingMax - backingMin) * a),
        shadow = false, surfaceOpacity = 1f
    )
}

/** Bottom bar / mini player glass: real lens glass in the Lens theme, the theme's normal glass everywhere else. */
@Composable
fun Modifier.floatingGlass(shape: Shape, radiusDp: Float = 999f): Modifier =
    if (LocalLens.current) lensGlass(shape, radiusDp) else glass(shape)
