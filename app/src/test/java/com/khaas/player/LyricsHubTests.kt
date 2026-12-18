package com.khaas.player

import com.khaas.player.lyrics.*
import org.junit.Assert.*
import org.junit.Test

/** Verifies the shared ASS-derived hand-off used by Player, Reels and Stems. */
class LyricsHubTests {
    private fun lineLyrics(source: String = "LRCLIB") = Lyrics(
        listOf(
            LyricLine(1_000L, "hello world", words = null, endMs = 2_100L),
            LyricLine(3_000L, "again")
        ), true, source
    )

    private fun wordLyrics(source: String = "LRCLIB") = Lyrics(
        listOf(
            LyricLine(1_000L, "hello world", words = listOf(
                LyricWord(1_000L, "hello ", 1_500L),
                LyricWord(1_500L, "world", 2_100L)
            ), endMs = 2_100L),
            LyricLine(3_000L, "again", words = listOf(LyricWord(3_000L, "again", 3_700L)), endMs = 3_700L)
        ), true, source
    )

    @Test fun publishesAndClearsTheActiveTimeline() {
        val id = Long.MAX_VALUE - 101L
        val key = SongKey(id, "Song A", "Artist A", 180_000L)
        val source = wordLyrics()
        val before = LyricsHub.revision.value

        LyricsHub.publishShown(id, source, key)
        assertTrue(LyricsHub.revision.value > before)
        assertEquals(source, LyricsHub.shown(id, key))
        val timeline = LyricsHub.timelineFor(id, key)
        assertNotNull(timeline)
        assertEquals(1_000L, timeline!!.lines.first().startMs)
        assertEquals(1_500L, timeline.lines.first().words[1].startMs)

        LyricsHub.publishShown(id, null, key)
        assertNull(LyricsHub.shown(id, key))
        assertNull(LyricsHub.timelineFor(id, key))
    }

    @Test fun nonActiveStemCacheDoesNotReplaceThePlayersActiveSong() {
        val activeId = Long.MAX_VALUE - 111L
        val stemId = Long.MAX_VALUE - 112L
        val activeKey = SongKey(activeId, "Main song", "Main artist", 200_000L)
        val stemKey = SongKey(stemId, "Stem song", "Stem artist", 190_000L)
        val active = lineLyrics("Main local LRC")
        val stem = wordLyrics("Stem online ELRC")

        LyricsHub.publishShown(activeId, active, activeKey)
        LyricsHub.publishForTrack(stemId, stem, stemKey)

        assertEquals(active, LyricsHub.shown(activeId, activeKey))
        assertNull(LyricsHub.shown(stemId, stemKey))
        assertEquals(stem, LyricsHub.cached(stemId, stemKey))
        assertNotNull(LyricsHub.timelineFor(stemId, stemKey))

        LyricsHub.publishShown(activeId, null, activeKey)
        LyricsHub.publishForTrack(stemId, null, stemKey)
    }

    @Test fun staleCacheIsNotReturnedForDifferentSongMetadata() {
        val id = Long.MAX_VALUE - 121L
        val firstKey = SongKey(id, "First title", "First artist", 200_000L)
        val differentKey = SongKey(id, "Replacement title", "Different artist", 200_000L)
        LyricsHub.publishForTrack(id, wordLyrics("First"), firstKey)

        assertNull(LyricsHub.cached(id, differentKey))
        assertNull(LyricsHub.timelineFor(id, differentKey))

        LyricsHub.publishForTrack(id, lineLyrics("Replacement"), differentKey)
        assertEquals("Replacement", LyricsHub.cached(id, differentKey)?.source)
        assertNull(LyricsHub.cached(id, firstKey))
        LyricsHub.publishForTrack(id, null, differentKey)
    }


    @Test fun sameMediaIdAllowsMissingArtistButStillChecksKnownMetadata() {
        val id = Long.MAX_VALUE - 131L
        val key = SongKey(id, "Song with no artist tag", "", 210_000L)
        val lyrics = lineLyrics("Local LRC")
        LyricsHub.publishForTrack(id, lyrics, key)

        assertNotNull(LyricsHub.cached(id, SongKey(id, "Song with no artist tag", "", 210_000L)))
        assertNull(LyricsHub.cached(id, SongKey(id, "Different song", "", 210_000L)))
        val meta = AssMeta(id, "Song with no artist tag", "", 210_000L, "ELRC", "Local", "", LyricsHash.of(lyrics))
        val doc = AssBuilder.build(LyricsTimeline.fromLyrics(lyrics), meta)
        assertEquals(AssCheck.VALID, AssValidity.check(doc, key, LyricsHash.of(lyrics), "ELRC"))
        assertEquals(AssCheck.WRONG_SONG, AssValidity.check(doc, SongKey(id, "Different song", "", 210_000L), LyricsHash.of(lyrics), "ELRC"))
        LyricsHub.publishForTrack(id, null, key)
    }

    @Test fun realWordTimingWinsOverLineTimingAndGuesses() {
        val line = lineLyrics("Local LRC")
        val guessed = wordLyrics("Estimated · Local LRC")
        val genuine = wordLyrics("Online ELRC")
        val pack = LyricsPack(
            variants = mapOf(LyricsKind.LRC to line, LyricsKind.ELRC to guessed),
            extras = listOf(genuine)
        )
        assertEquals(genuine, LyricsHub.preferredSynced(pack))
    }
}
