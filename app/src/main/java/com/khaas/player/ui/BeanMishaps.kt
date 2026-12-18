package com.khaas.player.ui

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * "Silly Beans": four original, light-hearted clumsy-gag stories (no licensed characters, nobody gets hurt).
 * They are ordinary scenes of the engine, so they are recorded into the prepared animation files like every other scene
 * (one file per hat and per character style) and played back from disk: nothing is drawn live while the files exist.
 * They look best in the Beans character style but also work with stickmen.
 */
private const val PIM = 3.1415927f

private fun Painter.ball(x: Float, y: Float, ink: Int, a: Float = 1f) { pen.dot(x, y, 1.5f, ink, a); pen.dot(x - 0.4f, y - 0.5f, 0.45f, INK_WHITE, a * 0.8f) }

/** A banana peel, a confident walk, a big slip, stars, a bow and off again. 12 s loop. */
internal fun Painter.mishapSlip() {
    val u = t % 12f
    pen.oval(52f, F - 0.6f, 2.2f, 0.7f, 0.5f, INK_WARM, 1f); pen.line(50.4f, F - 0.9f, 49.4f, F - 2.4f, 0.5f, INK_WARM, 1f)
    when {
        u < 4f -> walker(lp(8f, 49f, u / 4f), 1f, u * 1.6f)
        u < 5.6f -> {
            val k = (u - 4f) / 1.6f
            val air = sin(PIM * k)
            fig(lp(49f, 60f, k), jump = 11f * air, lean = -70f * sm(k * 1.3f), tilt = 10f * air, a1 = 130f * air, e1 = 30f, a2 = -120f * air, e2 = 30f,
                t1 = 60f * air, k1 = 20f, t2 = 20f - 30f * air, k2 = 40f, sing = air, seed = 702)
        }
        u < 7.6f -> {
            val k = (u - 5.6f) / 2f
            sit(60f, face = 1f, lean = -6f, tilt = 12f * sin(TAU * k * 1.5f), a1 = 40f, e1 = 20f, a2 = 20f, e2 = 20f, seed = 703)
            for (i in 0 until 3) { val an = TAU * (k * 0.9f + i / 3f); pen.dot(60f + cos(an) * 4.5f, -13f + sin(an) * 1.3f, 0.55f, INK_WARM, 1f) }
        }
        u < 9f -> {
            val k = (u - 7.6f) / 1.4f
            val bow = sin(PIM * k)
            fig(60f, lean = 38f * bow, tilt = 6f * bow, a1 = 20f + 30f * bow, e1 = 15f, a2 = -20f, e2 = 15f, seed = 704)
        }
        else -> walker(lp(60f, 98f, (u - 9f) / 3f), 1f, u * 1.6f)
    }
}

/** Juggling three balls; one gets away, bounces off and comes back. 12 s loop. */
internal fun Painter.mishapJuggle() {
    val u = t % 12f
    val dropping = u in 6f..10f
    val sw = sin(TAU * u * 1.2f)
    fig(50f, lean = 1f, a1 = 62f + 28f * sw, e1 = 40f, a2 = 62f - 28f * sw, e2 = 40f, sing = if (dropping) 0.8f else 0f, tilt = if (dropping) -8f else 0f, seed = 711)
    for (i in 0 until 3) {
        if (i == 2 && dropping) {
            val k = u - 6f
            val bounce = abs(sin(PIM * k * 0.75f)) * (1f - k / 4f)
            ball(lp(58f, 68f, k / 4f), F - 1.6f - 9f * bounce, INK_HOT)
            continue
        }
        val q = (u * 0.7f + i / 3f) % 1f
        val x = if (q < 0.5f) lp(43f, 57f, q * 2f) else lp(57f, 43f, (q - 0.5f) * 2f)
        val y = -9f - 11f * sin(PIM * ((q * 2f) % 1f))
        ball(x, y, when (i) { 0 -> INK_WARM; 1 -> INK_COOL; else -> INK_HOT })
    }
}

/** A balloon that lifts a bean off the ground for a lazy float while a friend waves. 12 s loop. */
internal fun Painter.mishapBalloon() {
    val u = t % 12f
    val lift = 9f * sm((u - 2f) / 2f) * sm((11f - u) / 2f)
    val sway = sin(TAU * u / 3f)
    val j = fig(38f + 3f * sway * (lift / 9f), jump = lift, lean = 2f * sway, a1 = 150f, e1 = 8f, a2 = -12f, e2 = 14f,
        t1 = -6f + 14f * sway * (lift / 9f), t2 = 6f - 14f * sway * (lift / 9f), sing = if (lift > 4f) 0.6f else 0f, seed = 721)
    val bx = j.ahx + 1.5f * sway; val by = j.ahy - 11f
    pen.line(j.ahx, j.ahy, bx, by + 3f, 0.3f, INK_BODY, 0.8f)
    pen.oval(bx, by, 3.2f, 3.8f, 1.1f, INK_HOT, 1f); pen.dot(bx - 1f, by - 1.2f, 0.7f, INK_WHITE, 0.8f)
    val wave = 80f + 60f * sin(TAU * u * 1.3f)
    fig(74f, face = -1f, lean = 0f, a1 = wave, e1 = 25f, a2 = -10f, e2 = 12f, seed = 722, sing = if (lift > 4f) 0.7f else 0f)
}

/** Three friends chat; the middle one sneezes, his party hat flies off and everybody jumps. 10 s loop. */
internal fun Painter.mishapSneeze() {
    val u = t % 10f
    val sn = if (u in 5f..6.4f) (u - 5f) / 1.4f else -1f
    val back = if (sn in 0f..0.5f) sm(sn * 2f) else if (sn > 0.5f) 1f - sm((sn - 0.5f) * 4f) else 0f
    val jump = if (sn > 0.45f && sn < 0.9f) 2.5f * sin(PIM * (sn - 0.45f) / 0.45f) else 0f
    val talk = if (u < 5f || u > 7.5f) 0.6f * abs(sin(TAU * u * 0.9f)) else 0f
    fig(28f, face = 1f, lean = if (sn >= 0f) -8f * sm(sn * 3f) else 2f, jump = if (sn > 0.5f) 3f * sin(PIM * (sn - 0.5f) / 0.5f) else 0f,
        a1 = 30f, e1 = 20f, a2 = -15f, e2 = 15f, sing = talk, seed = 731)
    val mid = fig(50f, face = -1f, jump = jump, lean = if (sn >= 0f) -25f * back + 30f * (if (sn > 0.5f) sm((sn - 0.5f) * 3f) else 0f) else 1f,
        a1 = 40f - 25f * back, e1 = 25f, a2 = -15f, e2 = 14f, sing = if (sn > 0.45f && sn < 0.9f) 1f else talk, seed = 732)
    fig(72f, face = -1f, lean = if (sn >= 0f) 8f * sm(sn * 3f) else 2f, jump = if (sn > 0.55f) 3f * sin(PIM * (sn - 0.55f) / 0.45f) else 0f,
        a1 = 25f, e1 = 20f, a2 = -20f, e2 = 15f, sing = talk, seed = 733)
    if (sn in 0.45f..1f) {
        val k = (sn - 0.45f) / 0.55f
        for (i in -2..2) pen.line(mid.cx - 4f, mid.cy + 1f, mid.cx - 4f - 8f * k, mid.cy + 1f + i * 1.8f * k, 0.5f, INK_COOL, 1f - k)
    }
    // the party hat: on his head until the sneeze, then it flies up and lands on the floor
    val hx: Float; val hy: Float
    if (sn < 0.45f) { hx = mid.cx; hy = mid.cy - 3.2f }
    else { val k = ((sn - 0.45f) / 0.55f).coerceIn(0f, 1f); hx = lp(mid.cx, 36f, k); hy = lp(mid.cy - 3.2f, F - 1.5f, k) - 14f * sin(PIM * k) }
    pen.line(hx - 1.6f, hy + 1.6f, hx, hy - 3f, 0.7f, INK_HOT, 1f); pen.line(hx + 1.6f, hy + 1.6f, hx, hy - 3f, 0.7f, INK_HOT, 1f)
    pen.line(hx - 1.6f, hy + 1.6f, hx + 1.6f, hy + 1.6f, 0.7f, INK_HOT, 1f); pen.dot(hx, hy - 3.2f, 0.5f, INK_WARM, 1f)
}
