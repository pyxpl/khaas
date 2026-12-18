package com.khaas.player

import com.khaas.player.data.SortKey
import com.khaas.player.data.songsQuery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DbQueryTests {
    @Test fun noSearchHasNoBindArgs() {
        val q = songsQuery("", SortKey.TITLE, true)
        assertEquals(0, q.argCount)
        assertTrue(q.sql.endsWith("ORDER BY title COLLATE NOCASE ASC, title COLLATE NOCASE"))
    }

    @Test fun eachSearchWordAddsThreeLikeArgs() {
        val q = songsQuery("daft punk", SortKey.ARTIST, true)
        assertEquals(6, q.argCount)
        assertTrue(q.sql.contains("ORDER BY artist COLLATE NOCASE ASC"))
    }

    @Test fun descendingDateAdded() {
        val q = songsQuery("", SortKey.DATE_ADDED, false)
        assertTrue(q.sql.contains("ORDER BY dateAdded DESC"))
    }

    @Test fun idsOnlyQuerySelectsIds() {
        assertTrue(songsQuery("x", SortKey.YEAR, true, idsOnly = true).sql.startsWith("SELECT mediaId FROM tracks"))
    }

    @Test fun unknownSortFallsBackToTitle() {
        assertEquals(SortKey.TITLE, SortKey.of("DROP TABLE tracks"))
    }
}
