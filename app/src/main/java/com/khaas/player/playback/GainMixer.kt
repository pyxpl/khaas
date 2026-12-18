package com.khaas.player.playback

import kotlin.math.PI
import kotlin.math.cos

/**
 * Every volume change in the player goes through ONE product of independent factors, written by ONE function.
 * Previously the track-edge fade, the play/pause ramp and the sleep fade each wrote player.volume directly and
 * overwrote one another.
 */
class GainMixer {
    @Volatile var ramp = 1f      // play / pause ramp
    @Volatile var sleep = 1f     // sleep-timer / sleep-detect fade
    fun total(edge: Float): Float = (edge * ramp * sleep).coerceIn(0f, 1f)

    companion object {
        /** Linear fade in over the first [fadeMs] and out over the last [fadeMs], each optional. */
        fun edge(posMs: Long, durMs: Long, fadeMs: Long, fadeIn: Boolean, fadeOut: Boolean): Float {
            if (fadeMs <= 0 || durMs <= 0) return 1f
            var v = 1f
            if (fadeIn && posMs < fadeMs) v = minOf(v, (posMs.coerceAtLeast(0) / fadeMs.toFloat()))
            val rem = durMs - posMs
            if (fadeOut && rem < fadeMs) v = minOf(v, (rem.coerceAtLeast(0) / fadeMs.toFloat()))
            return v
        }

        /** Equal-power sleep fade: progress 0 -> 1 maps gain 1 -> 0 smoothly (no sudden drop at the end). */
        fun sleepGain(progress: Float): Float = cos(progress.coerceIn(0f, 1f) * (PI / 2).toFloat())
    }
}

/** Enough of a MediaItem to decide whether two tracks run on into each other (so no fade should cut the join). */
data class TrackKey(val album: String, val trackNo: Int) {
    companion object {
        fun continuous(a: TrackKey?, b: TrackKey?): Boolean =
            a != null && b != null && a.album.isNotBlank() && !a.album.equals("Unknown album", true) &&
                a.album == b.album && a.trackNo > 0 && b.trackNo == a.trackNo + 1
    }
}

/** Skips a broken file and carries on with the queue, but gives up after a run of failures so it can't spin forever. */
class SkipGuard(private val max: Int = 5) {
    private var run = 0
    fun onError(hasNext: Boolean): Boolean { run++; return hasNext && run <= max }
    fun onHealthy() { run = 0 }
}
