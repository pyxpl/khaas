package com.khaas.player.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/*
 * Liquid-glass controls for the settings panel: a stretchy glass-thumb switch, a capsule-thumb slider, a sliding
 * segmented control, pill buttons and a progress bar. Everything is drawn in the draw phase from animated state,
 * so a moving control redraws itself only (no recomposition, no shaders, no blur) and costs nothing when idle.
 */

private val SwitchSpring = spring<Float>(dampingRatio = 0.62f, stiffness = 420f)

/** The accent colour as a track / fill: slightly deepened so a white glass thumb stays readable on pale accents. */
@Composable private fun trackOn(): Color {
    val a = MaterialTheme.colorScheme.primary
    return if (LocalDark.current) lerp(a, Color.Black, 0.22f) else a
}

@Composable private fun rememberTick(): () -> Unit {
    val haptics = LocalHapticFeedback.current
    val on = rememberUpdatedState(LocalGlassHaptics.current)
    return remember { { if (on.value) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) } }
}

// ───────────────────────── Switch ─────────────────────────

/** iOS green (a touch brighter in dark mode). The switch is green on purpose, whatever the theme accent is. */
private val SwitchGreenLight = Color(0xFF34C759)
private val SwitchGreenDark = Color(0xFF30D158)

/**
 * A clear glass capsule: you see the track (and its colour) THROUGH it. Only a faint milky tint, a bright rim that fades
 * toward the bottom, a glint in the upper left and a little light gathered along the lower edge. The soft shadow is drawn
 * only OUTSIDE the capsule (clip difference) so it never darkens what is seen through the glass. [k] = 1 at rest,
 * smaller while pressed: the glass gets clearer as it stretches.
 */
internal fun DrawScope.glassThumb(x: Float, y: Float, w: Float, h: Float, k: Float) {
    val d = density
    val r = CornerRadius(h / 2)
    val shape = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(x, y, x + w, y + h, h / 2, h / 2)) }
    clipPath(shape, ClipOp.Difference) {
        drawRoundRect(Color.Black.copy(alpha = 0.09f), Offset(x - 2f * d, y + 1f * d), Size(w + 4f * d, h + 4.5f * d), CornerRadius(h / 2 + 2f * d))
        drawRoundRect(Color.Black.copy(alpha = 0.13f), Offset(x - 0.6f * d, y + 1.4f * d), Size(w + 1.2f * d, h + 1.4f * d), CornerRadius(h / 2 + 0.6f * d))
    }
    // milky clear body
    drawRoundRect(
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.40f * k), Color.White.copy(alpha = 0.16f * k)), y, y + h),
        Offset(x, y), Size(w, h), r
    )
    // lens glint, upper left
    drawRoundRect(
        Brush.radialGradient(listOf(Color.White.copy(alpha = 0.55f * k), Color.Transparent), Offset(x + w * 0.28f, y + h * 0.26f), h * 0.85f),
        Offset(x, y), Size(w, h), r
    )
    // light gathered along the lower inside edge
    drawRoundRect(
        Brush.verticalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.30f * k)), y + h * 0.5f, y + h),
        Offset(x, y), Size(w, h), r
    )
    // bright rim fading downward + a hairline so the edge still reads on light backgrounds
    drawRoundRect(
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.95f), Color.White.copy(alpha = 0.30f)), y, y + h),
        Offset(x + 0.6f * d, y + 0.6f * d), Size(w - 1.2f * d, h - 1.2f * d), CornerRadius(h / 2 - 0.6f * d), style = Stroke(1.3f * d)
    )
    drawRoundRect(Color.Black.copy(alpha = 0.10f), Offset(x - 0.4f * d, y - 0.4f * d), Size(w + 0.8f * d, h + 0.8f * d), CornerRadius(h / 2 + 0.4f * d), style = Stroke(0.7f * d))
}

/** Visual only: used inside rows that are themselves toggleable. The thumb stretches and turns clearer while pressed. */
@Composable fun GlassSwitchVisual(checked: Boolean, pressed: Boolean, enabled: Boolean = true, scale: Float = 1f) {
    if (LocalAppTheme.current.isFx) { FxSwitchVisual(checked, pressed, enabled, scale); return }
    val still = LocalReduceMotion.current          // power saver: the switch just flips
    val pos = animateFloatAsState(if (checked) 1f else 0f, if (still) snap() else SwitchSpring, label = "swPos")
    val wide = animateFloatAsState(if (pressed && !still) 46f * scale else 36f * scale, spring(dampingRatio = 0.55f, stiffness = 500f), label = "swWide")
    val clear = animateFloatAsState(if (pressed && !still) 0.55f else 1f, spring(stiffness = 600f), label = "swClear")
    val off = Color(0xFF787880).copy(alpha = 0.36f)
    val on = if (LocalDark.current) SwitchGreenDark else SwitchGreenLight
    Canvas(Modifier.size(60.dp * scale, 36.dp * scale).graphicsLayer { alpha = if (enabled) 1f else 0.45f }) {
        val d = density
        val p = pos.value
        val h = size.height
        // track: flat colour that cross-fades off -> green (clamped: the spring overshoots, colour blending must not)
        drawRoundRect(lerp(off, on, p.coerceIn(0f, 1f)), cornerRadius = CornerRadius(h / 2))
        // recessed look: a little shade along the top inside edge
        drawRoundRect(
            Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.14f), Color.Transparent), 0f, h * 0.55f),
            cornerRadius = CornerRadius(h / 2)
        )
        val tw = wide.value * d; val th = 30f * scale * d; val pad = 3f * scale * d
        val x = pad + p * (size.width - 2 * pad - tw)   // unclamped: this is where the bounce shows
        glassThumbBaked(x, (h - th) / 2, tw, th, clear.value)
    }
}

@Composable fun GlassSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true, scale: Float = 1f) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val tick = rememberTick()
    val m = if (onCheckedChange == null) modifier
    else modifier.toggleable(checked, src, null, enabled, Role.Switch) { tick(); onCheckedChange(it) }
    Box(m) { GlassSwitchVisual(checked, pressed, enabled, scale) }
}

// ───────────────────────── Slider ─────────────────────────

/**
 * The Khaas slider: the same look as the player's seek bar everywhere (opacity, size, speed, ...). A soft track, a fill that runs from
 * the accent to white and a clear glass bead; the track and bead swell while you drag. Same parameters as Material's Slider so it drops in;
 * [steps] adds a quiet dot on every step.
 */
@Composable fun GlassSlider(
    value: Float, onValueChange: (Float) -> Unit, modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f, steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null
) {
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1e-6f)
    val frac = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    var dragging by remember { mutableStateOf(false) }
    val still = LocalReduceMotion.current
    val swell = animateFloatAsState(if (dragging) 1f else 0f, if (still) snap() else spring(dampingRatio = 0.5f, stiffness = 500f), label = "slSwell")
    val tick = rememberTick()
    val curChange = rememberUpdatedState(onValueChange)
    val curFinish = rememberUpdatedState(onValueChangeFinished)
    val lastStep = remember { mutableIntStateOf(-1) }
    val trackBg = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)
    val accent = MaterialTheme.colorScheme.primary
    var widthPx by remember { mutableFloatStateOf(1f) }
    val d = LocalDensity.current.density
    val beadW = 24f   // dp, at rest (same as the player's bead)
    val fxOn = LocalAppTheme.current.isFx
    val fxDoodle = LocalAppTheme.current == AppTheme.DOODLE
    val fxTime = rememberFxTime(fxOn && dragging && !still)
    val fxInkColor = fxInk()

    fun valueAt(x: Float): Float {
        val tw = beadW * d
        var f = ((x - tw / 2) / (widthPx - tw).coerceAtLeast(1f)).coerceIn(0f, 1f)
        if (steps > 0) {
            val idx = (f * (steps + 1)).roundToInt()
            f = idx / (steps + 1f)
            if (idx != lastStep.intValue) { if (lastStep.intValue >= 0) tick(); lastStep.intValue = idx }
        }
        return valueRange.start + f * span
    }

    Canvas(
        modifier.fillMaxWidth().height(32.dp)
            .onSizeChanged { widthPx = it.width.toFloat() }
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(value.coerceIn(valueRange), valueRange, steps)
                setProgress { v -> curChange.value(v.coerceIn(valueRange)); curFinish.value?.invoke(); true }
            }
            .pointerInput(valueRange, steps) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    dragging = true; lastStep.intValue = -1
                    curChange.value(valueAt(down.position.x))
                    drag(down.id) { c -> curChange.value(valueAt(c.position.x)); c.consume() }
                    dragging = false
                    curFinish.value?.invoke()
                }
            }
    ) {
        val sw = swell.value
        if (fxOn) { drawFxSeek(fxDoodle, accent, fxInkColor, frac, fxTime.floatValue, sw); return@Canvas }
        val h = (8f + 6f * sw) * density; val cy = size.height / 2
        val bw = (24f + 9.6f * sw) * density; val bh = (16f + 6f * sw) * density
        val cx = (bw / 2 + frac * (size.width - bw)).coerceIn(bw / 2, size.width - bw / 2)
        drawRoundRect(trackBg, Offset(0f, cy - h / 2), Size(size.width, h), CornerRadius(h / 2))
        val fillW = cx.coerceAtLeast(h)
        drawRoundRect(
            Brush.horizontalGradient(listOf(accent.copy(alpha = 0.75f), Color.White), 0f, fillW.coerceAtLeast(1f)),
            Offset(0f, cy - h / 2), Size(fillW, h), CornerRadius(h / 2)
        )
        if (steps in 1..24) for (i in 0..steps + 1) {                // quiet step dots on the empty part of the track
            val x = bw / 2 + i / (steps + 1f) * (size.width - bw)
            if (x > cx + bw / 2) drawCircle(Color.White.copy(alpha = 0.3f), 1.5f * density, Offset(x, cy))
        }
        glassThumb(cx - bw / 2, cy - bh / 2, bw, bh, 0.7f)
    }
}

// ───────────────────────── Segmented control ─────────────────────────

/** 2–3 short options in one glass capsule with a lens that slides to the picked one. */
@Composable fun GlassSegmented(options: List<Pair<String, String>>, selected: String, onPick: (String) -> Unit, modifier: Modifier = Modifier, height: androidx.compose.ui.unit.Dp = 42.dp, textSize: androidx.compose.ui.unit.TextUnit = 13.sp) {
    val idx = options.indexOfFirst { it.first == selected }
    val pos = animateFloatAsState(idx.coerceAtLeast(0).toFloat(), spring(dampingRatio = 0.68f, stiffness = 520f), label = "segPos")
    val dark = LocalDark.current
    val onSurface = MaterialTheme.colorScheme.onSurface
    val accent = MaterialTheme.colorScheme.primary
    val tick = rememberTick()
    val shape = RoundedCornerShape(50)
    Box(
        modifier.fillMaxWidth().padding(vertical = 3.dp).height(height).clip(shape)
            .background(onSurface.copy(alpha = if (dark) 0.10f else 0.07f))
            .border(1.dp, onSurface.copy(alpha = 0.12f), shape)
            .drawBehind {
                if (idx < 0) return@drawBehind
                val pad = 3f * density
                val segW = (size.width - 2 * pad) / options.size
                val x = pad + pos.value * segW
                val h = size.height - 2 * pad
                val r = CornerRadius(h / 2)
                drawRoundRect(Color.Black.copy(alpha = if (dark) 0.28f else 0.10f), Offset(x, pad + 1.2f * density), Size(segW, h), r)
                drawRoundRect(
                    if (dark) Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.26f), Color.White.copy(alpha = 0.14f)), pad, pad + h)
                    else Brush.verticalGradient(listOf(Color.White, Color(0xFFF1F4F9)), pad, pad + h),
                    Offset(x, pad), Size(segW, h), r
                )
                drawRoundRect(accent.copy(alpha = if (dark) 0.14f else 0.10f), Offset(x, pad), Size(segW, h), r)
                drawRoundRect(
                    Brush.verticalGradient(listOf(Color.White.copy(alpha = if (dark) 0.55f else 0.9f), Color.White.copy(alpha = 0f)), pad, pad + h * 0.7f),
                    Offset(x + density, pad + density), Size(segW - 2 * density, h - 2 * density), CornerRadius(h / 2 - density), style = Stroke(1.1f * density)
                )
            }
    ) {
        Row(Modifier.fillMaxSize().padding(3.dp)) {
            options.forEachIndexed { i, (k, label) ->
                val on = i == idx
                Box(
                    Modifier.weight(1f).fillMaxHeight().clip(shape)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.RadioButton) { if (!on) tick(); onPick(k) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        label, fontSize = textSize, maxLines = 1, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (on) (if (dark) Color.White else Color(0xFF111418)) else onSurface.copy(alpha = 0.72f)
                    )
                }
            }
        }
    }
}

// ───────────────────────── Buttons ─────────────────────────

enum class GlassButtonStyle { Filled, Tonal, Outline }

@Composable fun GlassButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, style: GlassButtonStyle = GlassButtonStyle.Filled,
    enabled: Boolean = true, content: @Composable RowScope.() -> Unit
) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val sc = animateFloatAsState(if (pressed) 0.95f else 1f, spring(dampingRatio = 0.5f, stiffness = 600f), label = "btnScale")
    val tick = rememberTick()
    val accent = MaterialTheme.colorScheme.primary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val dark = LocalDark.current
    val fillTop = if (dark) lerp(accent, Color.White, 0.12f) else lerp(accent, Color.White, 0.10f)
    val fillBottom = if (dark) lerp(accent, Color.Black, 0.18f) else lerp(accent, Color.Black, 0.10f)
    val fg = when (style) {
        GlassButtonStyle.Filled -> MaterialTheme.colorScheme.onPrimary
        else -> accent
    }
    val shape = RoundedCornerShape(50)
    val body: Modifier = when (style) {
        GlassButtonStyle.Filled -> Modifier.background(Brush.verticalGradient(listOf(fillTop, fillBottom)))
            .drawBehind {
                drawRoundRect(
                    Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0f)), 0f, size.height * 0.6f),
                    Offset(density, density), Size(size.width - 2 * density, size.height - 2 * density),
                    CornerRadius(size.height / 2 - density), style = Stroke(1.2f * density)
                )
            }
        GlassButtonStyle.Tonal -> Modifier.background(accent.copy(alpha = 0.16f)).border(1.dp, accent.copy(alpha = 0.40f), shape)
        GlassButtonStyle.Outline -> Modifier.background(onSurface.copy(alpha = 0.05f)).border(1.dp, onSurface.copy(alpha = 0.22f), shape)
    }
    Box(
        modifier.graphicsLayer { scaleX = sc.value; scaleY = sc.value; alpha = if (enabled) 1f else 0.4f }
            .heightIn(min = 44.dp).clip(shape).then(body)
            .clickable(src, null, enabled, role = Role.Button) { tick(); onClick() }
            .padding(horizontal = 20.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        CompositionLocalProvider(LocalContentColor provides fg) {
            ProvideTextStyle(MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 14.sp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically, content = content)
            }
        }
    }
}

@Composable fun GlassOutlinedButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    GlassButton(onClick, modifier, GlassButtonStyle.Outline, enabled, content)

@Composable fun GlassTonalButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    GlassButton(onClick, modifier, GlassButtonStyle.Tonal, enabled, content)

// ───────────────────────── Progress ─────────────────────────

@Composable fun GlassProgress(progress: Float, modifier: Modifier = Modifier) {
    val p = animateFloatAsState(progress.coerceIn(0f, 1f), spring(stiffness = 200f), label = "prog")
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)
    val fill = trackOn()
    Canvas(modifier.height(8.dp)) {
        val r = CornerRadius(size.height / 2)
        drawRoundRect(track, cornerRadius = r)
        val w = size.width * p.value
        if (w > 0f) {
            drawRoundRect(fill, Offset.Zero, Size(w.coerceAtLeast(size.height), size.height), r)
            drawRoundRect(
                Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.40f), Color.Transparent), 0f, size.height),
                Offset.Zero, Size(w.coerceAtLeast(size.height), size.height), r
            )
        }
    }
}
