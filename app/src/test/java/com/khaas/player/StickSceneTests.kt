package com.khaas.player

import com.khaas.player.ui.StickKind
import com.khaas.player.ui.stickKindFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StickSceneTests {
    @Test fun genreFamiliesSelectTheirOwnScenes() {
        assertEquals(StickKind.COUPLE, stickKindFor("romantic ballad"))
        assertEquals(StickKind.RAP, stickKindFor("hip-hop / drill"))
        assertEquals(StickKind.ROCK, stickKindFor("alternative rock"))
        assertEquals(StickKind.DANCE, stickKindFor("Afrobeats"))
        assertEquals(StickKind.POP, stickKindFor("K-pop"))
        assertEquals(StickKind.BHANGRA, stickKindFor("Punjabi bhangra"))
        assertEquals(StickKind.SUFI, stickKindFor("Qawwali"))
        assertEquals(StickKind.CLASSICAL, stickKindFor("orchestral classical"))
        assertEquals(StickKind.JAZZ, stickKindFor("bebop jazz"))
        assertEquals(StickKind.COUNTRY, stickKindFor("bluegrass country"))
        assertEquals(StickKind.LATIN, stickKindFor("salsa"))
        assertEquals(StickKind.REGGAE, stickKindFor("reggae"))
        assertEquals(StickKind.SAD, stickKindFor("melancholic"))
        assertEquals(StickKind.CHILL, stickKindFor("ambient"))
    }

    @Test fun titleFallbackWorksWhenGenreIsMissing() {
        assertEquals(StickKind.COUPLE, stickKindFor("", "Tera Ban Jaunga"))
        assertEquals(StickKind.RAP, stickKindFor("", "Gangsta Paradise"))
        assertEquals(StickKind.BHANGRA, stickKindFor("", "Bhangra Pa Le"))
        assertEquals(StickKind.DANCE, stickKindFor("", "Dancing in the Moonlight"))
        assertNotEquals(StickKind.CHILL, stickKindFor("", "Untitled Track"))
        assertNotEquals(stickKindFor("other", "Unknown Song 1"), stickKindFor("other", "Unknown Song 2"))
    }

    @Test fun clearMoodsOverrideBroadGenreTags() {
        assertEquals(StickKind.COUPLE, stickKindFor("Pop", "Ishq Wala Love"))
        assertEquals(StickKind.COUPLE, stickKindFor("Hindi", "Tera Ban Jaunga"))
        assertEquals(StickKind.SAD, stickKindFor("Pop", "Bewafa"))
        assertEquals(StickKind.DANCE, stickKindFor("English", "Party All Night"))
    }

    @Test fun lyricsCanRefineAWeakOrMissingTitle() {
        assertEquals(
            StickKind.COUPLE,
            stickKindFor("Hindi", "Untitled", lyrics = """
                Tera mera pyaar amar, dil mein ishq mohabbat aur sanam
                Tum hi ho, tum hi ho, meri jaan
            """.trimIndent())
        )
    }

    @Test fun languageTagsUseLanguageSpecificFallbackPools() {
        val hindi = (1L..18L).map { stickKindFor("Hindi", "Untitled", trackId = it) }
        val english = (1L..18L).map { stickKindFor("English", "Untitled", trackId = it) }
        assertTrue(hindi.distinct().size >= 5)
        assertTrue(english.distinct().size >= 5)
        assertEquals(hindi, english)  // unknown songs spread across all scenes, whatever the language
    }

    @Test fun cachedSceneOrdinalsStayCompatible() {
        assertEquals(
            listOf("COUPLE", "RAP", "ROCK", "DANCE", "POP", "BHANGRA", "SUFI", "CLASSICAL", "JAZZ", "COUNTRY", "LATIN", "REGGAE", "CHILL", "SAD", "MISHAP"),
            StickKind.values().map { it.name }
        )
    }

    @Test fun unknownSongsAreStableButDistributedAcrossScenes() {
        val scenes = (100L..129L).map { stickKindFor("other", "Unclassified", artist = "Unknown Artist", trackId = it) }
        assertEquals(scenes, (100L..129L).map { stickKindFor("other", "Unclassified", artist = "Unknown Artist", trackId = it) })
        assertTrue(scenes.distinct().size >= 8)
    }
}
