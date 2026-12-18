package com.khaas.player.ui

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One process-wide playback sample shared by the foreground player and the service-owned island. */
data class PlaybackSnapshot(
    val mediaId: Long = -1L,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playing: Boolean = false,
    val sampledAtElapsedMs: Long = 0L
)

object PlaybackClock {
    private val _snapshot = MutableStateFlow(PlaybackSnapshot())
    val snapshot = _snapshot.asStateFlow()

    fun publish(mediaId: Long, positionMs: Long, durationMs: Long, playing: Boolean) {
        _snapshot.value = PlaybackSnapshot(
            mediaId = mediaId,
            positionMs = positionMs.coerceAtLeast(0L),
            durationMs = durationMs.coerceAtLeast(0L),
            playing = playing,
            sampledAtElapsedMs = SystemClock.elapsedRealtime()
        )
    }
}
