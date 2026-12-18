package com.khaas.player

import com.khaas.player.data.GenreResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GenreResolverTests {
    @Test fun languageAndGenreTagsStayVisibleAsBuckets() {
        assertEquals("Hindi", GenreResolver.normalize("Hindi"))
        assertEquals("English", GenreResolver.normalize("English"))
        assertEquals("Hindi / pop", GenreResolver.normalize("Hindi Pop"))
        assertEquals("English / pop", GenreResolver.normalize("English Pop"))
        assertEquals("South Indian / pop", GenreResolver.normalize("Tamil Pop"))
        assertEquals("Punjabi / bhangra", GenreResolver.normalize("Punjabi Bhangra"))
        assertEquals("Punjabi", GenreResolver.normalize("Punjabi"))
    }

    @Test fun commonNumericId3TagsAreExpanded() {
        assertEquals("rock", GenreResolver.normalize("17"))
        assertEquals("pop", GenreResolver.normalize("Indie Pop"))
        assertEquals("rock", GenreResolver.normalize("Indie Rock"))
        assertEquals("rock", GenreResolver.normalize("Alternative"))
        assertEquals("pop", GenreResolver.normalize("(13)"))
        assertNull(GenreResolver.normalize("12"))
    }

    @Test fun broadGenericTagsAreIgnored() {
        assertNull(GenreResolver.normalize("Music"))
        assertNull(GenreResolver.normalize("unknown"))
        assertEquals("hip hop", GenreResolver.normalize("Hip-Hop / Drill"))
    }
}
