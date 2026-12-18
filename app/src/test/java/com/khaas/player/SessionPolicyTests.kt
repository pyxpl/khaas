package com.khaas.player

import com.khaas.player.playback.PlaybackCmd
import com.khaas.player.playback.SessionPolicy
import org.junit.Assert.*
import org.junit.Test

class SessionPolicyTests {
    @Test fun trustedControllersKeepEveryButton() {
        assertEquals(setOf(PlaybackCmd.FAV, PlaybackCmd.SHUFFLE, PlaybackCmd.REPEAT, PlaybackCmd.EXIT, PlaybackCmd.SLEEP),
            SessionPolicy.customCommands(true).toSet())
    }
    @Test fun otherAppsGetNoKhaasCommands() = assertTrue(SessionPolicy.customCommands(false).isEmpty())
}
