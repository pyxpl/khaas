package com.khaas.player.playback

import kotlin.math.abs

/**
 * "Two firm shakes" detector, free of Android types.
 * A shake is a spike of acceleration away from 1 g. After a spike the signal must settle (re-arm) before the next
 * spike counts, so one long, sustained shake doesn't fire; two distinct spikes 120-900 ms apart do.
 */
class ShakeLogic(
    private val peak: Float = 1.8f, private val calm: Float = 0.8f,
    private val minGapMs: Long = 120, private val maxGapMs: Long = 900, private val cooldownMs: Long = 1500
) {
    private var armed = true
    private var firstPeakAt = -1L
    private var lastFire = Long.MIN_VALUE / 2

    /** [g] = total acceleration magnitude in units of gravity (1.0 at rest). */
    fun onSample(tMs: Long, g: Float): Boolean {
        if (tMs - lastFire < cooldownMs) return false
        if (firstPeakAt >= 0 && tMs - firstPeakAt > maxGapMs) firstPeakAt = -1
        val dev = abs(g - 1f)
        if (dev >= peak) {
            if (armed) {
                armed = false
                if (firstPeakAt < 0) firstPeakAt = tMs
                else if (tMs - firstPeakAt >= minGapMs) { firstPeakAt = -1; lastFire = tMs; return true }
            }
        } else if (dev <= calm) armed = true
        return false
    }
}

/**
 * "Phone has been still and untouched for N minutes" tracker.
 * Fires once per still period; re-arms on movement, on [reset] (any touch, or playback resuming).
 */
class StillnessTracker(var minutes: Int = 20, private val moveThreshold: Float = 0.25f) {
    private var last: FloatArray? = null
    private var stillSince = 0L
    private var armed = true

    fun reset(nowMs: Long) { stillSince = nowMs; armed = true }

    fun onSample(nowMs: Long, x: Float, y: Float, z: Float): Boolean {
        val l = last
        if (l == null) { last = floatArrayOf(x, y, z); stillSince = nowMs; return false }
        val d = abs(x - l[0]) + abs(y - l[1]) + abs(z - l[2])
        l[0] = x; l[1] = y; l[2] = z
        if (d > moveThreshold) { stillSince = nowMs; armed = true; return false }
        if (!armed) return false
        if (nowMs - stillSince >= minutes * 60_000L) { armed = false; return true }
        return false
    }
}

/**
 * Decides when a play "counts" for Recently/Most played: after min(30 s, half the track) of actual listening,
 * once per start of the track. Pausing stops the clock.
 */
class ListenTracker {
    private var id = -1L
    private var threshold = 30_000L
    private var acc = 0L
    private var since = -1L
    private var counted = false

    fun start(mediaId: Long, durMs: Long, playing: Boolean, nowMs: Long) {
        id = mediaId; acc = 0; counted = false
        threshold = if (durMs > 0) minOf(30_000L, durMs / 2).coerceAtLeast(1_000L) else 30_000L
        since = if (playing) nowMs else -1L
    }
    fun setPlaying(playing: Boolean, nowMs: Long) {
        if (playing && since < 0) since = nowMs
        else if (!playing && since >= 0) { acc += nowMs - since; since = -1 }
    }
    fun listened(nowMs: Long): Long = acc + if (since >= 0) nowMs - since else 0
    /** Milliseconds of further listening needed before this play counts; null if already counted or nothing is playing. */
    fun msUntilCounts(nowMs: Long): Long? = if (id < 0 || counted) null else (threshold - listened(nowMs)).coerceAtLeast(0)
    fun markCounted(): Long? { if (id < 0 || counted) return null; counted = true; return id }
    val currentId: Long get() = id
}
