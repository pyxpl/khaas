package com.khaas.player.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.hypot
import kotlin.random.Random

// ---- small original shapes used by the themed skins (all drawn in code, no licensed characters)
private fun heartPath(cx: Float, cy: Float, s: Float) = Path().apply {
    moveTo(cx, cy + s * 0.9f)
    cubicTo(cx - s * 1.5f, cy - s * 0.1f, cx - s * 0.7f, cy - s * 1.1f, cx, cy - s * 0.35f)
    cubicTo(cx + s * 0.7f, cy - s * 1.1f, cx + s * 1.5f, cy - s * 0.1f, cx, cy + s * 0.9f)
    close()
}
private fun DrawScope.scatter(seed: Int, n: Int, draw: DrawScope.(Float, Float, Float) -> Unit) {
    val r = Random(seed)
    repeat(n) { draw(r.nextFloat() * size.width, r.nextFloat() * size.height, 0.6f + r.nextFloat() * 0.9f) }
}
private fun DrawScope.bow(cx: Float, cy: Float, s: Float, c: Color) {
    val l = Path().apply { moveTo(cx, cy); lineTo(cx - s * 1.5f, cy - s * 0.8f); lineTo(cx - s * 1.5f, cy + s * 0.8f); close() }
    val r = Path().apply { moveTo(cx, cy); lineTo(cx + s * 1.5f, cy - s * 0.8f); lineTo(cx + s * 1.5f, cy + s * 0.8f); close() }
    drawPath(l, c); drawPath(r, c); drawCircle(c.copy(alpha = 1f), s * 0.5f, Offset(cx, cy))
    drawCircle(Color.White.copy(alpha = 0.35f), s * 0.2f, Offset(cx - s * 0.1f, cy - s * 0.1f))
}
private fun DrawScope.cheese(x: Float, y: Float, s: Float) {
    val p = Path().apply { moveTo(x, y); lineTo(x + s * 2f, y + s * 0.6f); lineTo(x + s * 2f, y + s * 1.5f); lineTo(x, y + s * 1.5f); close() }
    drawPath(p, Color(0xFFFFC93C).copy(alpha = 0.85f))
    drawCircle(Color(0xFFE09B16).copy(alpha = 0.8f), s * 0.22f, Offset(x + s * 0.6f, y + s * 1.1f))
    drawCircle(Color(0xFFE09B16).copy(alpha = 0.8f), s * 0.15f, Offset(x + s * 1.4f, y + s * 1.0f))
}
private fun DrawScope.paw(x: Float, y: Float, s: Float, c: Color) {
    drawCircle(c, s * 0.5f, Offset(x, y + s * 0.3f))
    for (i in -1..2) drawCircle(c, s * 0.2f, Offset(x + (i - 0.5f) * s * 0.42f, y - s * 0.3f - (if (i == 0 || i == 1) s * 0.12f else 0f)))
}


/**
 * Gradient skins for the iPod body: calm, modern colour fields (a base gradient, a few soft glows, a gentle sheen and a vignette).
 * No scenes, no characters, nothing busy. The art is rendered ONCE into a bitmap when the size is known, so it costs nothing while music plays.
 */
internal fun isArtSkin(skin: String) = skin in SKIN_LOOKS
private class SkinLook(val base: List<Color>, val glows: List<Triple<Float, Float, Color>>, val swatch: Color, val motif: (DrawScope.() -> Unit)? = null)

private val SKIN_LOOKS: Map<String, SkinLook> = mapOf(
    "AURORA" to SkinLook(
        listOf(Color(0xFF07131F), Color(0xFF0B2A3A), Color(0xFF14123A)),
        listOf(Triple(0.15f, 0.20f, Color(0x9922D3A5)), Triple(0.90f, 0.35f, Color(0x887B5CFF)), Triple(0.45f, 0.75f, Color(0x6619B8E8))),
        Color(0xFF22D3A5)
    ),
    "SUNSET" to SkinLook(
        listOf(Color(0xFF2A0F3D), Color(0xFFB4306A), Color(0xFFFF9A5C)),
        listOf(Triple(0.80f, 0.10f, Color(0x88FFD08A)), Triple(0.10f, 0.60f, Color(0x77FF5E8A)), Triple(0.60f, 0.95f, Color(0x55FFB36B))),
        Color(0xFFFF7A5C)
    ),
    "OCEAN" to SkinLook(
        listOf(Color(0xFF03233A), Color(0xFF0A5C8A), Color(0xFF3CC4D8)),
        listOf(Triple(0.85f, 0.12f, Color(0x88BFF4FF)), Triple(0.10f, 0.45f, Color(0x6620A0D8)), Triple(0.50f, 1.00f, Color(0x66062B52))),
        Color(0xFF2AA9D8)
    ),
    "MIDNIGHT" to SkinLook(
        listOf(Color(0xFF05060F), Color(0xFF0D1030), Color(0xFF1B1550)),
        listOf(Triple(0.85f, 0.15f, Color(0x774A5BFF)), Triple(0.15f, 0.85f, Color(0x55A04DFF))),
        Color(0xFF4A5BFF)
    ),
    "FOREST" to SkinLook(
        listOf(Color(0xFF061A12), Color(0xFF0F3D2A), Color(0xFF2E7D54)),
        listOf(Triple(0.20f, 0.15f, Color(0x77A8F0C0)), Triple(0.90f, 0.70f, Color(0x55126B45))),
        Color(0xFF2E9E6A)
    ),
    "ROSE" to SkinLook(
        listOf(Color(0xFF2B1220), Color(0xFFB04A78), Color(0xFFF2B5C8)),
        listOf(Triple(0.85f, 0.10f, Color(0x88FFE3EC)), Triple(0.10f, 0.70f, Color(0x66D9548A))),
        Color(0xFFE0709C)
    ),
    "GRAPHITE" to SkinLook(
        listOf(Color(0xFF111214), Color(0xFF26282C), Color(0xFF3C3F45)),
        listOf(Triple(0.85f, 0.08f, Color(0x44FFFFFF)), Triple(0.10f, 0.90f, Color(0x22FFFFFF))),
        Color(0xFF6B6F78)
    ),
    "KAWAII" to SkinLook(
        listOf(Color(0xFFFFD6E6), Color(0xFFFF9EC4), Color(0xFFFF6FA8)),
        listOf(Triple(0.85f, 0.10f, Color(0x99FFFFFF)), Triple(0.10f, 0.80f, Color(0x66FFF0F6))),
        Color(0xFFFF7FB3),
        { scatter(3, 9) { x, y, k -> bow(x, y, 9f * density * k, Color(0xFFE8457F).copy(alpha = 0.55f)) }
          scatter(4, 14) { x, y, k -> drawCircle(Color.White.copy(alpha = 0.55f), 2.5f * density * k, Offset(x, y)) } }
    ),
    "SEA" to SkinLook(
        listOf(Color(0xFFFFE45C), Color(0xFF5CC8F0), Color(0xFF0B6FB8)),
        listOf(Triple(0.85f, 0.05f, Color(0x99FFFFFF)), Triple(0.15f, 0.90f, Color(0x66064A8A))),
        Color(0xFF3DB8EE),
        { scatter(8, 26) { x, y, k -> drawCircle(Color.White.copy(alpha = 0.5f), 6f * density * k, Offset(x, y), style = Stroke(1.5f * density)) }
          scatter(9, 16) { x, y, k -> drawCircle(Color(0xFFC9A800).copy(alpha = 0.35f), 3f * density * k, Offset(x, y)) } }
    ),
    "CATMOUSE" to SkinLook(
        listOf(Color(0xFF5F86B8), Color(0xFF3E5F90), Color(0xFF223656)),
        listOf(Triple(0.85f, 0.10f, Color(0x66BFD8FF)), Triple(0.10f, 0.90f, Color(0x55FFC93C))),
        Color(0xFF6F96CC),
        { scatter(12, 6) { x, y, k -> cheese(x, y, 12f * density * k) }
          scatter(13, 12) { x, y, k -> paw(x, y, 9f * density * k, Color.White.copy(alpha = 0.18f)) } }
    ),
    "PRANK" to SkinLook(
        listOf(Color(0xFF38B6FF), Color(0xFF2B7BE0), Color(0xFFFF8A3D)),
        listOf(Triple(0.85f, 0.10f, Color(0x88FFFFFF)), Triple(0.20f, 0.85f, Color(0x77FF7A1A))),
        Color(0xFF2F8FF0),
        { val step = 34f * density
          var x = -size.height
          while (x < size.width + size.height) { drawLine(Color.White.copy(alpha = 0.10f), Offset(x, 0f), Offset(x + size.height, size.height), 12f * density); x += step }
          scatter(15, 10) { x, y, k -> drawCircle(Color(0xFFFFE04A).copy(alpha = 0.55f), 4f * density * k, Offset(x, y)) } }
    ),
    "LOVE" to SkinLook(
        listOf(Color(0xFF3D0A1F), Color(0xFFC21E56), Color(0xFFFF5C8A)),
        listOf(Triple(0.80f, 0.10f, Color(0x88FFB3C8)), Triple(0.15f, 0.75f, Color(0x66FF2E6C))),
        Color(0xFFE63B72),
        { scatter(21, 22) { x, y, k -> drawPath(heartPath(x, y, 8f * density * k), Color.White.copy(alpha = 0.16f + 0.14f * (k - 0.6f))) } }
    ),
    "TIKI" to SkinLook(
        listOf(Color(0xFF2B1608), Color(0xFF8A4A1C), Color(0xFFF0A23C)),
        listOf(Triple(0.80f, 0.08f, Color(0x99FFE08A)), Triple(0.15f, 0.85f, Color(0x55401C06))),
        Color(0xFFE08A2C),
        { val step = 26f * density
          var y = step
          while (y < size.height) { val p = Path().apply { moveTo(0f, y); var x = 0f; while (x < size.width) { quadraticBezierTo(x + step / 2f, y - step * 0.35f, x + step, y); x += step } }
              drawPath(p, Color(0xFFFFE9B8).copy(alpha = 0.10f), style = Stroke(2f * density)); y += step }
          scatter(31, 8) { x, y, k -> drawCircle(Color(0xFFFFE08A).copy(alpha = 0.4f), 5f * density * k, Offset(x, y)) } }
    )
)

internal val IPOD_ART_SKIN_LIST = listOf(
    "AURORA" to "Aurora", "SUNSET" to "Sunset", "OCEAN" to "Ocean", "MIDNIGHT" to "Midnight",
    "FOREST" to "Forest", "ROSE" to "Rose", "GRAPHITE" to "Graphite",
    "KAWAII" to "Kawaii Bows", "SEA" to "Under the Sea", "CATMOUSE" to "Cat & Mouse", "PRANK" to "Prank Pals", "LOVE" to "Love", "TIKI" to "Tiki"
)

internal fun ipodArtSwatch(skin: String): Color? = SKIN_LOOKS[skin]?.swatch

internal fun Modifier.ipodSkinArt(skin: String): Modifier = drawWithCache {
    val wi = size.width.toInt(); val hi = size.height.toInt()
    if (wi < 2 || hi < 2) {
        onDrawBehind { }
    } else {
        val bmp = ImageBitmap(wi, hi)
        CanvasDrawScope().draw(this, layoutDirection, androidx.compose.ui.graphics.Canvas(bmp), size) { drawIpodSkinArt(skin) }
        onDrawBehind { drawImage(bmp) }
    }
}

internal fun DrawScope.drawIpodSkinArt(skin: String) {
    val look = SKIN_LOOKS[skin] ?: return
    val w = size.width; val h = size.height
    // base: a diagonal blend of the three body colours
    drawRect(Brush.linearGradient(look.base, Offset(0f, 0f), Offset(w * 0.6f, h)))
    // soft glows (no hard edges anywhere)
    val big = hypot(w, h)
    look.glows.forEach { (fx, fy, c) ->
        val ctr = Offset(w * fx, h * fy)
        drawCircle(Brush.radialGradient(listOf(c, Color.Transparent), ctr, big * 0.55f), big * 0.55f, ctr)
    }
    look.motif?.invoke(this)
    // a very gentle light sheen across the top, like the glossy face of the real thing
    drawRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.10f), Color.Transparent), 0f, h * 0.35f))
    // vignette: darker edges keep the screen and wheel the focus
    drawRect(Brush.radialGradient(listOf(Color.Transparent, Color(0x66000000)), Offset(w / 2f, h * 0.45f), big * 0.62f))
}
