package com.khaas.player

import com.khaas.player.ui.SongProgress
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class SongProgressTests {
    @Before fun resetProgress() = SongProgress.reset()

    @Test fun fillTracksPlaybackPercentageAndSeeking() {
        SongProgress.note(10L, 25_000L, 100_000L)
        assertEquals(0.25f, SongProgress.fraction(10L), 0.001f)

        // A seek changes the fill to the new playback position; it does not preserve only-heard slices.
        SongProgress.note(10L, 70_000L, 100_000L)
        assertEquals(0.70f, SongProgress.fraction(10L), 0.001f)
    }

    @Test fun switchingTracksClearsThePreviousRow() {
        SongProgress.note(10L, 60_000L, 100_000L)
        SongProgress.note(11L, 5_000L, 100_000L)

        assertEquals(0f, SongProgress.fraction(10L), 0.001f)
        assertEquals(0.05f, SongProgress.fraction(11L), 0.001f)
    }

    @Test fun completedTrackDoesNotStayFull() {
        SongProgress.note(10L, 100_000L, 100_000L)
        assertEquals(0f, SongProgress.fraction(10L), 0.001f)
    }
}
