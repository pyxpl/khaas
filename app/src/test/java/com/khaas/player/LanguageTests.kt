package com.khaas.player

import com.khaas.player.data.LangDetect
import com.khaas.player.data.SongLang
import org.junit.Assert.assertEquals
import org.junit.Test

class LanguageTests {
    @Test fun explicitLanguageTagsAreRecognized() {
        assertEquals(SongLang.HINDI, LangDetect.fromTag("Hindi Pop"))
        assertEquals(SongLang.ENGLISH, LangDetect.fromTag("English"))
        assertEquals(SongLang.PUNJABI, LangDetect.fromTag("Punjabi Bhangra"))
        assertEquals(SongLang.SOUTH_INDIAN, LangDetect.fromTag("Tamil"))
    }

    @Test fun scriptsAndRomanizedLyricsAreRecognized() {
        assertEquals(SongLang.HINDI, LangDetect.detect("\u0924\u0941\u092e \u0939\u0940 \u0939\u094b"))
        assertEquals(SongLang.HINDI, LangDetect.detect("Tum Hi Ho"))
        assertEquals(SongLang.PUNJABI, LangDetect.detect("Tenu menu kudi jatt"))
    }
}
