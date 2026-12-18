package com.khaas.player.lyrics

/**
 * When Whisper may start by itself (Priority 4: the song has line-synced lyrics only and no genuine ELRC exists anywhere).
 *
 * Automatic means "without a tap", never "without consent". It never downloads the 78 MB model (that stays an explicit
 * tap on "Align words"), never runs on a low battery / power saver / metered-and-unplugged phone, and never retries lyrics
 * that Whisper already rejected until the person edits them. Pure function so every rule is unit-tested on the host.
 */
object WhisperAutoPolicy {
    class Input(
        val enabled: Boolean,                // Settings > Lyrics > "Time words automatically"
        val powerSaver: Boolean,
        val modelReady: Boolean,             // verified model on disk, native library loaded
        val hasWhisperBase: Boolean,         // resolver.whisperBase(pack) != null : line-synced source, no genuine ELRC
        val cachedWhisperIsValid: Boolean,   // an ASS cache for exactly these lyrics already holds Whisper timing
        val rejectedBefore: Boolean,         // AssStore.hasFailed(id, hash of these lyrics)
        val attemptedThisSession: Boolean,   // already tried this song with these lyrics since the app started
        val busy: Boolean,                   // another alignment is running
        val durationMs: Long,
        val batteryPercent: Int,             // 0..100, -1 = unknown
        val charging: Boolean
    )

    enum class Verdict { RUN, OFF, POWER_SAVER, NO_MODEL, NOT_NEEDED, ALREADY_DONE, REJECTED_BEFORE, TRIED_ALREADY, BUSY, TOO_SHORT, TOO_LONG, LOW_BATTERY }

    const val MIN_MS = 30_000L
    const val MAX_MS = 12 * 60_000L        // a 12 minute song is about 30 windows; longer files are left to the explicit button
    const val MIN_BATTERY = 30

    fun decide(i: Input): Verdict = when {
        !i.enabled -> Verdict.OFF
        i.powerSaver -> Verdict.POWER_SAVER
        !i.hasWhisperBase -> Verdict.NOT_NEEDED
        i.cachedWhisperIsValid -> Verdict.ALREADY_DONE
        !i.modelReady -> Verdict.NO_MODEL
        i.busy -> Verdict.BUSY
        i.rejectedBefore -> Verdict.REJECTED_BEFORE
        i.attemptedThisSession -> Verdict.TRIED_ALREADY
        i.durationMs in 1 until MIN_MS -> Verdict.TOO_SHORT
        i.durationMs > MAX_MS -> Verdict.TOO_LONG
        !i.charging && i.batteryPercent in 0 until MIN_BATTERY -> Verdict.LOW_BATTERY
        else -> Verdict.RUN
    }
}

/** Android's onTrimMemory levels, and when the idle native Whisper context (about 150 MB resident) should be dropped. */
object WhisperMemory {
    const val TRIM_MEMORY_RUNNING_LOW = 10
    /** Free the model on any memory warning of "running low" or worse, and whenever the app goes to the background-trim levels. Never while in use. */
    fun shouldRelease(level: Int, inUse: Boolean): Boolean = !inUse && level >= TRIM_MEMORY_RUNNING_LOW
}
