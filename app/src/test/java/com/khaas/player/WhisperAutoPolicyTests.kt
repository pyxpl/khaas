package com.khaas.player

import com.khaas.player.lyrics.WhisperAutoPolicy
import com.khaas.player.lyrics.WhisperAutoPolicy.Verdict
import org.junit.Assert.*
import org.junit.Test

/** Priority 4 as an automatic trigger: runs only when line-synced lyrics are all there is, and only when it is safe and cheap to do so. */
class WhisperAutoPolicyTests {
    private fun input(
        enabled: Boolean = true, powerSaver: Boolean = false, modelReady: Boolean = true, base: Boolean = true,
        cached: Boolean = false, rejected: Boolean = false, tried: Boolean = false, busy: Boolean = false,
        dur: Long = 210_000, battery: Int = 80, charging: Boolean = false
    ) = WhisperAutoPolicy.Input(enabled, powerSaver, modelReady, base, cached, rejected, tried, busy, dur, battery, charging)

    private fun v(i: WhisperAutoPolicy.Input) = WhisperAutoPolicy.decide(i)

    @Test fun runsForALineSyncedOnlySongWhenEverythingIsReady() = assertEquals(Verdict.RUN, v(input()))

    @Test fun neverRunsWhenSwitchedOffOrOnPowerSaver() {
        assertEquals(Verdict.OFF, v(input(enabled = false)))
        assertEquals(Verdict.POWER_SAVER, v(input(powerSaver = true)))
    }

    @Test fun neverWhenGenuineWordTimingExistsOrAWhisperResultIsAlreadyCached() {
        assertEquals(Verdict.NOT_NEEDED, v(input(base = false)))          // resolver.whisperBase == null : genuine ELRC or no synced lines
        assertEquals(Verdict.ALREADY_DONE, v(input(cached = true)))
    }

    @Test fun neverDownloadsTheModelOnItsOwn() = assertEquals(Verdict.NO_MODEL, v(input(modelReady = false)))

    @Test fun doesNotStackRunsOrRetryRejectedLyrics() {
        assertEquals(Verdict.BUSY, v(input(busy = true)))
        assertEquals(Verdict.REJECTED_BEFORE, v(input(rejected = true)))
        assertEquals(Verdict.TRIED_ALREADY, v(input(tried = true)))
    }

    @Test fun skipsVeryShortAndVeryLongSongs() {
        assertEquals(Verdict.TOO_SHORT, v(input(dur = 20_000)))
        assertEquals(Verdict.RUN, v(input(dur = WhisperAutoPolicy.MAX_MS)))
        assertEquals(Verdict.TOO_LONG, v(input(dur = WhisperAutoPolicy.MAX_MS + 1)))
        assertEquals(Verdict.RUN, v(input(dur = 0)))                      // unknown length while the scan runs: allowed, the aligner handles it
    }

    @Test fun lowBatteryBlocksUnlessChargingOrUnknown() {
        assertEquals(Verdict.LOW_BATTERY, v(input(battery = 20)))
        assertEquals(Verdict.RUN, v(input(battery = 20, charging = true)))
        assertEquals(Verdict.RUN, v(input(battery = -1)))
        assertEquals(Verdict.RUN, v(input(battery = WhisperAutoPolicy.MIN_BATTERY)))
    }

    @Test fun explainsThePriorityOrder() {
        // power saver beats everything else; a missing model beats "busy" (nothing to be busy with)
        assertEquals(Verdict.POWER_SAVER, v(input(powerSaver = true, modelReady = false, busy = true)))
        assertEquals(Verdict.NO_MODEL, v(input(modelReady = false, busy = true)))
    }
}
