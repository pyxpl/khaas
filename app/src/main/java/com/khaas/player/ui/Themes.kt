package com.khaas.player.ui

import kotlin.math.roundToInt
import kotlin.math.pow
import kotlin.math.min
import kotlin.math.max
import kotlin.math.hypot
import kotlin.math.exp
import kotlin.math.abs
import java.io.FileOutputStream
import java.io.File
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.IntOffset
import android.graphics.BitmapFactory
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.khaas.player.settings.Prefs

val DefaultAccent = Color(0xFF8AB4FF)

enum class AppTheme(val label: String) {
    LENS("Lens Glass"), TRANSPARENT("Transparent Glass"), IPOD("iPod Classic"), CLASSIC("Classic"),
    DOODLE("Magenta Doodle"), SPIDER("Spider-Verse"),
    VAPOR("Vaporwave Sunset"), PAPER("Paper Cut"), NEON("Neon Tokyo"), AURORA("Aurora Glass")
}

/** Lens Glass layout: floating bars, AMOLED black (dark) or soft white (light), aurora. */
val AppTheme.isLensLayout: Boolean get() = this == AppTheme.LENS

/** Saved theme names from older versions: Material You became Classic (use the colour profile), Lens Lite became Lens Glass. */
fun themeOf(name: String): AppTheme = when (name) {
    "MATERIAL_YOU" -> AppTheme.CLASSIC
    "EXPERIMENTAL" -> AppTheme.LENS
    else -> runCatching { AppTheme.valueOf(name) }.getOrDefault(AppTheme.LENS)
}

val LocalGlass = compositionLocalOf { true }
val LocalDark = compositionLocalOf { true }

/** Non-null only in the Transparent Glass theme: how solid its panels are (0 = clear, 1 = almost solid). */
val LocalClearGlass = compositionLocalOf<Float?> { null }

/** Bright album accents look washed out on light backgrounds, so darken them there. */
fun accentFor(dark: Boolean, accent: Color): Color {
    if (dark) return accent
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(accent.toArgb(), hsv)
    hsv[1] = maxOf(hsv[1], 0.6f)
    hsv[2] = 0.62f
    return Color(android.graphics.Color.HSVToColor(hsv))
}

@Composable
fun KhaasTheme(theme: AppTheme, dark: Boolean, accent: Color, glass: Boolean, glassOpacity: Float = 0.35f, content: @Composable () -> Unit) {
    val a = accentFor(dark, accent)
    val onP = if (dark) Color.Black else Color.White
    val ctx = LocalContext.current
    val scheme = when (theme) {
        AppTheme.LENS -> if (dark) darkColorScheme(
            primary = LensAccent, onPrimary = Color.Black, secondary = LensAccent, background = Color.Black,
            surface = Color(0xFF0A0A0C), onBackground = Color.White, onSurface = Color.White
        ) else lightColorScheme(
            primary = LensAccentLight, onPrimary = Color.White, secondary = LensAccentLight, background = Color(0xFFF5F7FB),
            surface = Color.White, onBackground = Color(0xFF0B0E14), onSurface = Color(0xFF0B0E14)
        )
        AppTheme.TRANSPARENT -> if (dark) darkColorScheme(
            primary = a, onPrimary = onP, secondary = a, background = Color(0xFF080A10),
            surface = Color(0xFF14171F), onBackground = Color.White, onSurface = Color.White
        ) else lightColorScheme(
            primary = a, onPrimary = onP, secondary = a, background = Color(0xFFEAF0FA),
            surface = Color.White, onBackground = Color(0xFF0F1420), onSurface = Color(0xFF0F1420)
        )
        AppTheme.IPOD -> if (dark) darkColorScheme(
            primary = Color.White, onPrimary = Color.Black, secondary = Color.White,
            background = Color.Black, surface = Color(0xFF0B0B0C),
            onBackground = Color.White, onSurface = Color.White
        ) else lightColorScheme(
            primary = Color.Black, onPrimary = Color.White, secondary = Color.Black,
            background = Color.White, surface = Color.White,
            onBackground = Color.Black, onSurface = Color.Black
        )
        AppTheme.CLASSIC -> if (dark) darkColorScheme(
            primary = a, onPrimary = onP, background = Color.Black, surface = Color(0xFF0E0E0E),
            onBackground = Color.White, onSurface = Color.White
        ) else lightColorScheme(
            primary = a, onPrimary = onP, background = Color(0xFFF6F6F8), surface = Color.White,
            onBackground = Color(0xFF111111), onSurface = Color(0xFF111111)
        )
        // Magenta Doodle: bubblegum pink paper (light) or deep plum (dark), hot-magenta accent
        AppTheme.DOODLE -> if (dark) darkColorScheme(
            primary = DoodleMagentaBright, onPrimary = Color.Black, secondary = DoodlePurple,
            background = Color(0xFF16081C), surface = Color(0xFF22102B),
            onBackground = Color(0xFFFFEAF8), onSurface = Color(0xFFFFEAF8)
        ) else lightColorScheme(
            primary = DoodleMagenta, onPrimary = Color.White, secondary = Color(0xFF8E3FD6),
            background = Color(0xFFFBE3FA), surface = Color(0xFFFFF3FC),
            onBackground = DoodleInk, onSurface = DoodleInk
        )
        // Spider-Verse: comic ink black (dark) or newsprint (light), red accent with cyan / magenta glitch
        AppTheme.SPIDER -> if (dark) darkColorScheme(
            primary = SpiderRedBright, onPrimary = Color.White, secondary = SpiderCyan,
            background = SpiderInk, surface = Color(0xFF15131F),
            onBackground = Color.White, onSurface = Color.White
        ) else lightColorScheme(
            primary = Color(0xFFC8102E), onPrimary = Color.White, secondary = Color(0xFF0097B2),
            background = Color(0xFFF2EEE3), surface = Color(0xFFFBF8EE),
            onBackground = SpiderInk, onSurface = SpiderInk
        )
        AppTheme.VAPOR, AppTheme.PAPER, AppTheme.NEON, AppTheme.AURORA -> packScheme(theme, dark)
    }
    val backdrop = remember { Backdrop() }
    val dens = androidx.compose.ui.platform.LocalDensity.current.density
    // Only Lens and Transparent Glass use these edges; Classic and iPod skip the preparation entirely.
    LaunchedEffect(theme, glass, dens) {
        if (theme == AppTheme.LENS || (theme == AppTheme.TRANSPARENT && glass)) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                GlassSprites.prepare(ctx.applicationContext, dens)
            }
        }
    }
    SideEffect { FxNow.theme = theme; FxNow.dark = dark }
    SharedAnimationClockHost(active = AppState.foreground)
    val clear = if (theme == AppTheme.TRANSPARENT) glassOpacity.coerceIn(0f, 1f) else null
    CompositionLocalProvider(
        LocalGlass provides (theme == AppTheme.TRANSPARENT && glass),
        LocalLens provides theme.isLensLayout,
        LocalLensOpacity provides glassOpacity.coerceIn(0f, 1f),
        LocalClearGlass provides clear,
        LocalDark provides dark, LocalBackdrop provides backdrop,
        LocalAppTheme provides theme
    ) {
        val fontOn by rememberExtra()
        val typo = remember(fontOn.defaultFonts) {
            if (!fontOn.defaultFonts) AppFonts.family(ctx)?.let { AppFonts.typography(it) } ?: androidx.compose.material3.Typography() else androidx.compose.material3.Typography()
        }
        MaterialTheme(colorScheme = scheme, typography = typo, content = content)
    }
}

/**
 * Clear, liquid-inspired material. Geometry and gradient shaders are built in drawWithCache and reused until
 * the component size, shape, tint or density changes. There is deliberately no backdrop blur or multi-pass shadow.
 */
@Composable
fun Modifier.glass(shape: Shape = RoundedCornerShape(24.dp), strength: Float = 1f): Modifier {
    val on = LocalGlass.current
    val dark = LocalDark.current
    val surface = MaterialTheme.colorScheme.surface
    val tint = MaterialTheme.colorScheme.primary
    if (LocalLens.current) {
        // Lens Glass (AMOLED): quiet panels with a glass rim. The real refraction lives on the floating bars and lyrics sheet.
        return liquid(
            shape, dark, tint, strength.coerceIn(0.3f, 1.3f),
            backing = if (dark) Color.White.copy(alpha = 0.045f) else Color.Black.copy(alpha = 0.045f), shadow = false, surfaceOpacity = 0.7f
        )
    }
    val clear = LocalClearGlass.current
    if (clear != null) {
        // Transparent Glass: a see-through pane whose solidity follows the opacity slider.
        if (!on) {
            return this.clip(shape)
                .background(surface.copy(alpha = 0.08f + 0.86f * clear))
                .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f), shape)
        }
        val base = if (dark) Color(0xFF0C0F16) else Color.White
        return liquid(
            shape, dark, tint, strength.coerceIn(0.3f, 1.3f),
            backing = base.copy(alpha = clear * 0.8f), shadow = false, surfaceOpacity = clear
        )
    }
    if (!on) {
        return this.clip(shape)
            .background(surface.copy(alpha = 0.94f))
            .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f), shape)
    }
    return liquid(shape, dark, tint, strength.coerceIn(0.3f, 1.3f), shadow = false)
}

/** The picture behind the glass (blurred album art), shared so every pane can show the same pixels as frosted glass. */
@Stable
class Backdrop {
    var bitmap: Bitmap? by mutableStateOf(null); private set
    var image: ImageBitmap? = null; private set
    var size by mutableStateOf(Size.Zero)
    var origin by mutableStateOf(Offset.Zero)
    fun updateBitmap(b: Bitmap?) {
        if (b === bitmap) return
        image = b?.asImageBitmap()
        bitmap = b
    }
}
val LocalBackdrop = compositionLocalOf { Backdrop() }

/**
 * Pre-rendered glass edges. At app start (or from the on-disk cache after the first run) a handful of small glass
 * "frames" are baked once: a light/dark edge, highlight and inner shadow. They are only a few hundred KB in total.
 * Every pane then just stretches one of them (9-slice), so drawing glass costs a few image draws and no shader.
 */
object GlassSprites {
    class Sprite(val image: ImageBitmap, val corner: Int)

    private val classesDp = intArrayOf(10, 14, 18, 22, 26, 30, 36, 44)
    var ready by mutableStateOf(false); private set
    private val table = arrayOfNulls<Sprite>(classesDp.size * 2)

    fun get(dark: Boolean, cls: Int): Sprite? = table[cls * 2 + (if (dark) 1 else 0)]

    fun nearest(radiusDp: Float): Int {
        var best = 0
        for (i in classesDp.indices) if (abs(classesDp[i] - radiusDp) < abs(classesDp[best] - radiusDp)) best = i
        return best
    }

    /** Call on a background thread. */
    @Synchronized fun prepare(ctx: Context, density: Float) {
        if (ready) return
        LensCache.ensureInstall(ctx)
        val dir = LensCache.dir(ctx)            // persistent (not the purgeable cache folder)
        for (i in classesDp.indices) for (d in 0..1) {
            val c = (classesDp[i] * density).roundToInt().coerceAtLeast(6)
            val f = File(dir, "v3_${d}_$c.png")
            val cached: Bitmap? = if (f.isFile) runCatching { BitmapFactory.decodeFile(f.path) }.getOrNull() else null
            val bmp: Bitmap = if (cached != null && cached.width == 2 * c + 8) cached
            else bake(c, d == 1, density).also { fresh ->
                runCatching { FileOutputStream(f).use { o -> fresh.compress(Bitmap.CompressFormat.PNG, 100, o) } }
            }
            table[i * 2 + d] = Sprite(bmp.asImageBitmap(), c)
        }
        ready = true
    }

    private fun smooth(e0: Float, e1: Float, x: Float): Float {
        val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun over(acc: FloatArray, r: Float, g: Float, b: Float, a: Float) {
        val k = 1f - a
        acc[0] = r * a + acc[0] * k; acc[1] = g * a + acc[1] * k; acc[2] = b * a + acc[2] * k; acc[3] = a + acc[3] * k
    }

    /** One square frame: only the area within the rim is painted, the middle is transparent so it can be stretched. */
    private fun bake(c: Int, dark: Boolean, px: Float): Bitmap {
        val s = 2 * c + 8
        val out = IntArray(s * s)
        val half = s / 2f
        val bx = half - c
        val bezel = c * 0.9f
        val lx = -0.5524f
        val ly = -0.8336f
        val acc = FloatArray(4)
        for (y in 0 until s) for (x in 0 until s) {
            val pxv = x + 0.5f - half
            val pyv = y + 0.5f - half
            val qx = abs(pxv) - bx
            val qy = abs(pyv) - bx
            val d = hypot(max(qx, 0f), max(qy, 0f)) + min(max(qx, qy), 0f) - c
            val depth = -d
            if (depth < -1f) continue
            val cover = (depth + 0.5f).coerceIn(0f, 1f)
            val sx = if (pxv < 0f) -1f else 1f
            val sy = if (pyv < 0f) -1f else 1f
            val nx: Float
            val ny: Float
            if (qx > 0f && qy > 0f) { val l = hypot(qx, qy); nx = qx / l * sx; ny = qy / l * sy }
            else if (qx > qy) { nx = sx; ny = 0f } else { nx = 0f; ny = sy }
            val ndl = nx * lx + ny * ly
            val tl = max(ndl, 0f).pow(1.5f)
            val br = max(-ndl, 0f).pow(2f)
            val rim = 1f - smooth(0f, 1.8f * px, depth)
            val soft = 1f - smooth(0f, bezel * 0.9f, depth)
            acc[0] = 0f; acc[1] = 0f; acc[2] = 0f; acc[3] = 0f
            // plain glass: a thin neutral edge line, a whisper of inner depth, no colour fringe, no hot spots
            over(acc, 1f, 1f, 1f, soft * soft * (if (dark) 0.025f else 0.04f))
            over(acc, 0f, 0f, 0f, ((rim * 0.10f + soft * 0.05f) * br * (if (dark) 1f else 1.4f)).coerceIn(0f, 0.35f))
            val hl = (rim * (0.10f + 0.07f * tl + 0.03f * br)).coerceIn(0f, 0.22f)
            over(acc, 1f, 1f, 1f, hl * (if (dark) 1f else 0.9f))
            val a = acc[3] * cover
            if (a > 0.001f) {
                val r = (acc[0] / acc[3]).coerceIn(0f, 1f)
                val gg = (acc[1] / acc[3]).coerceIn(0f, 1f)
                val bb = (acc[2] / acc[3]).coerceIn(0f, 1f)
                out[y * s + x] = ((a * 255f).roundToInt() shl 24) or ((r * 255f).roundToInt() shl 16) or ((gg * 255f).roundToInt() shl 8) or (bb * 255f).roundToInt()
            }
        }
        return Bitmap.createBitmap(out, s, s, Bitmap.Config.ARGB_8888)
    }
}

/** Draws [sp] stretched to w x h by keeping its four corners and stretching only the straight edges. */
private fun DrawScope.nineSlice(sp: GlassSprites.Sprite, w: Int, h: Int, alpha: Float = 1f) {
    val img = sp.image
    val s = img.width
    val sc = sp.corner
    val c = minOf(sc, w / 2, h / 2)
    val mid = s - 2 * sc
    if (c <= 0 || mid <= 0) return
    fun d(sx: Int, sy: Int, sw: Int, sh: Int, dx: Int, dy: Int, dw: Int, dh: Int) {
        if (dw > 0 && dh > 0) drawImage(
            img, IntOffset(sx, sy), IntSize(sw, sh), IntOffset(dx, dy), IntSize(dw, dh),
            alpha = alpha.coerceIn(0f, 1f), filterQuality = FilterQuality.Low
        )
    }
    d(0, 0, sc, sc, 0, 0, c, c)
    d(sc, 0, mid, sc, c, 0, w - 2 * c, c)
    d(s - sc, 0, sc, sc, w - c, 0, c, c)
    d(0, sc, sc, mid, 0, c, c, h - 2 * c)
    d(s - sc, sc, sc, mid, w - c, c, c, h - 2 * c)
    d(0, s - sc, sc, sc, 0, h - c, c, c)
    d(sc, s - sc, mid, sc, c, h - c, w - 2 * c, c)
    d(s - sc, s - sc, sc, sc, w - c, h - c, c, c)
}

@Composable
fun Modifier.liquid(
    shape: Shape,
    dark: Boolean,
    tint: Color,
    s: Float,
    backing: Color? = null,
    shadow: Boolean = false,
    surfaceOpacity: Float = 1f
): Modifier {
    val backdrop = LocalBackdrop.current
    val density = LocalDensity.current.density
    var origin by remember { mutableStateOf(Offset.Zero) }
    val surfaceAlpha = surfaceOpacity.coerceIn(0f, 1f)
    return this
        .onGloballyPositioned { val p = it.positionInWindow(); if (p != origin) origin = p }
        .then(if (shadow) Modifier.shadow(5.dp, shape, clip = false) else Modifier)
        .clip(shape)
        .then(if (backing != null) Modifier.background(backing) else Modifier)
        .drawWithCache {
            val w = size.width.coerceAtLeast(1f)
            val h = size.height.coerceAtLeast(1f)
            val outline = shape.createOutline(size, layoutDirection, this)
            val path = outline.toPath()
            val rPx = if (outline is Outline.Rounded) {
                val c = outline.roundRect.topLeftCornerRadius
                minOf(c.x, c.y, w / 2f, h / 2f).coerceAtLeast(0f)
            } else 0f
            val cls = GlassSprites.nearest(rPx / density)
            val wi = w.roundToInt()
            val hi = h.roundToInt()
            val frostAlpha = (if (w * h > 1.0e6f) 0.08f else if (dark) 0.18f else 0.14f) * s.coerceIn(0.4f, 1.2f) * surfaceAlpha
            val body = Brush.verticalGradient(
                if (dark) listOf(Color.White.copy(alpha = 0.03f * s * surfaceAlpha), Color.White.copy(alpha = 0.012f * s * surfaceAlpha))
                else listOf(Color.White.copy(alpha = 0.07f * s * surfaceAlpha), Color.White.copy(alpha = 0.03f * s * surfaceAlpha)),
                startY = 0f, endY = h
            )
            val fallbackRim = Brush.linearGradient(
                listOf(Color.White.copy(alpha = 0.20f * surfaceAlpha), Color.White.copy(alpha = 0.06f * surfaceAlpha), Color.White.copy(alpha = 0.12f * surfaceAlpha)),
                start = Offset(0f, 0f), end = Offset(w, h)
            )
            onDrawBehind {
                // frosted body: the blurred album art, vivid, placed exactly where it is on screen
                val bmp = backdrop.bitmap
                val img = backdrop.image
                val vs = backdrop.size
                if (bmp != null && img != null && vs.width > 1f) {
                    val sc = maxOf(vs.width / img.width, vs.height / img.height)
                    val rel = origin - backdrop.origin
                    val ox = (vs.width - img.width * sc) / 2f - rel.x
                    val oy = (vs.height - img.height * sc) / 2f - rel.y
                    drawImage(
                        img, IntOffset.Zero, IntSize(img.width, img.height),
                        IntOffset(ox.roundToInt(), oy.roundToInt()),
                        IntSize((img.width * sc).roundToInt(), (img.height * sc).roundToInt()),
                        alpha = frostAlpha, filterQuality = FilterQuality.Low
                    )
                }
                drawRect(body)
                val sp = if (GlassSprites.ready) GlassSprites.get(dark, cls) else null
                if (sp != null && outline !is Outline.Generic) nineSlice(sp, wi, hi, (0.22f + 0.78f * surfaceAlpha).coerceIn(0f, 1f))
                else drawPath(path, fallbackRim, style = Stroke(width = 1.2.dp.toPx()))
            }
        }
}

private fun Outline.toPath(): Path = Path().also { p ->
    when (this) {
        is Outline.Rectangle -> p.addRect(rect)
        is Outline.Rounded -> p.addRoundRect(roundRect)
        is Outline.Generic -> p.addPath(path)
    }
}

/** Album-colour atmosphere behind the glass. The tiny precomputed artwork bitmap is disk-cached by ArtLoader. */
@Composable
fun GlassBackground(bg: Bitmap?, accent: Color, anim: Boolean) {
    val dark = LocalDark.current
    val base = if (dark) Color(0xFF080B13) else Color(0xFFEAF0FA)
    val backdrop = LocalBackdrop.current
    SideEffect { backdrop.updateBitmap(bg) }
    val image = remember(bg) { bg?.asImageBitmap() }
    val overlayStart = if (dark) Color(0x14070A12) else Color(0x12FFFFFF)
    val overlayEnd = if (dark) Color(0x66070A12) else Color(0x22FFFFFF)
    Box(Modifier.fillMaxSize().background(base).onGloballyPositioned {
        backdrop.origin = it.positionInWindow(); backdrop.size = Size(it.size.width.toFloat(), it.size.height.toFloat())
    }) {
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                alpha = 0.85f,
                colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(1.15f) })
            )
        }
        Box(Modifier.fillMaxSize().drawWithCache {
            val w = size.width.coerceAtLeast(1f)
            val h = size.height.coerceAtLeast(1f)
            val glowA = Brush.radialGradient(
                listOf(accent.copy(alpha = if (dark) 0.16f else 0.12f), Color.Transparent),
                center = Offset(w * 0.12f, h * 0.10f), radius = maxOf(w, h) * 0.88f
            )
            val scrim = Brush.verticalGradient(listOf(overlayStart, overlayEnd), endY = h)
            onDrawBehind {
                drawRect(glowA)
                drawRect(scrim)
            }
        })
    }
}

@Composable
fun AppBackground(theme: AppTheme, now: Now?, p: Prefs, animate: Boolean = false, auroraHere: Boolean = true) {
    if (theme == AppTheme.TRANSPARENT && p.artBlurBg) {
        GlassBackground(now?.bg, now?.accent ?: DefaultAccent, p.bgAnim)
    } else {
        val backdrop = LocalBackdrop.current
        SideEffect { backdrop.updateBitmap(null) }
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            if (auroraHere && theme.isLensLayout && p.lensBackdrop != "OFF") {
                LensAurora(animate = animate && AppState.foreground && !p.lite)
            }
            when (theme) {
                AppTheme.DOODLE -> DoodleBackground(animate = animate && AppState.foreground && !p.lite && !AppState.reelOpen)
                AppTheme.SPIDER -> SpiderBackground(animate = animate && AppState.foreground && !p.lite && !AppState.reelOpen)
                AppTheme.VAPOR -> VaporBackground(animate = animate && AppState.foreground && !p.lite && !AppState.reelOpen)
                AppTheme.PAPER -> PaperBackground(animate = animate && AppState.foreground && !p.lite && !AppState.reelOpen)
                AppTheme.NEON -> NeonBackground(animate = animate && AppState.foreground && !p.lite && !AppState.reelOpen)
                AppTheme.AURORA -> AuroraBackground(animate = animate && AppState.foreground && !p.lite && !AppState.reelOpen)
                else -> {}
            }
        }
    }
}

/**
 * Compact liquid pill shared by chips and tabs. The selected pill is a lit accent glass (soft gradient, bright rim, faint glow);
 * the colours glide between states instead of snapping, and an optional [icon] leads the label.
 */
@Composable
fun GlassChip(
    selected: Boolean, onClick: () -> Unit,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    label: @Composable () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    val ink = MaterialTheme.colorScheme.onSurface
    val shape = RoundedCornerShape(50)
    val lit by androidx.compose.animation.core.animateFloatAsState(
        if (selected) 1f else 0f,
        androidx.compose.animation.core.tween(220), label = "chipLit"
    )
    if (LocalLens.current) {
        // Lens Glass: minimal flat chip. Selection is a brighter fill and outline, without glow or gradient.
        Row(
            Modifier.pressScale().clip(shape)
                .background(ink.copy(alpha = 0.06f + 0.08f * lit))
                .border(1.dp, ink.copy(alpha = 0.14f + 0.16f * lit), shape)
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (icon != null) androidx.compose.material3.Icon(icon, null, Modifier.size(15.dp), tint = ink.copy(alpha = 0.55f + 0.4f * lit))
            label()
        }
        return
    }
    Row(
        Modifier.pressScale()
            .drawBehind {
                // faint accent glow under the lit pill
                if (lit > 0.01f) drawRoundRect(
                    accent.copy(alpha = 0.22f * lit), cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2),
                    size = androidx.compose.ui.geometry.Size(size.width, size.height + 3.dp.toPx()),
                    topLeft = androidx.compose.ui.geometry.Offset(0f, 2.dp.toPx())
                )
            }
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        androidx.compose.ui.graphics.lerp(ink.copy(alpha = 0.10f), accent.copy(alpha = 0.40f), lit),
                        androidx.compose.ui.graphics.lerp(ink.copy(alpha = 0.05f), accent.copy(alpha = 0.18f), lit)
                    )
                )
            )
            .border(
                1.dp,
                Brush.verticalGradient(
                    listOf(
                        androidx.compose.ui.graphics.lerp(ink.copy(alpha = 0.22f), accent.copy(alpha = 0.95f), lit),
                        androidx.compose.ui.graphics.lerp(ink.copy(alpha = 0.08f), accent.copy(alpha = 0.40f), lit)
                    )
                ),
                shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (icon != null) androidx.compose.material3.Icon(
            icon, null, Modifier.size(15.dp),
            tint = androidx.compose.ui.graphics.lerp(ink.copy(alpha = 0.7f), accent, lit)
        )
        label()
    }
}
