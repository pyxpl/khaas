package com.khaas.player.ui

import android.content.Context
import com.khaas.player.data.Bucket
import com.khaas.player.data.Db
import com.khaas.player.data.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** What Home needs for its first frame, filled while the welcome screen plays so Home never opens empty and then pops in. */
object HomeCache {
    @Volatile var recent: List<Track> = emptyList()
    @Volatile var most: List<Track> = emptyList()
    @Volatile var added: List<Track> = emptyList()
    @Volatile var favs: List<Track> = emptyList()
    @Volatile var songCount: Int = 0
    @Volatile var albumCount: Int = 0
    @Volatile var artistCount: Int = 0
    @Volatile var topArtists: List<Bucket> = emptyList()
    @Volatile var byDay: Map<Long, Long> = emptyMap()

    /** Goes up whenever the songs or play counters change. A list loaded at the current version is not queried again. */
    private val version = java.util.concurrent.atomic.AtomicLong(1)
    private val loadedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    @Volatile private var watched: Db? = null

    @Synchronized private fun watch(db: Db) {
        if (watched === db) return
        db.invalidationTracker.addObserver(object : androidx.room.InvalidationTracker.Observer("tracks", "track_stats") {
            override fun onInvalidated(tables: Set<String>) { version.incrementAndGet() }
        })
        watched = db
    }

    /** Call from a background dispatcher. */
    suspend fun <T> fresh(db: Db, key: String, cached: () -> T, store: (T) -> Unit, query: suspend () -> T): T {
        watch(db)
        val now = version.get()
        if (loadedAt[key] == now) return cached()
        val result = query()
        store(result)
        loadedAt[key] = now
        return result
    }

    suspend fun recent(db: Db) = fresh(db, "recent", { recent }, { recent = it }) { db.stats().recentlyPlayed().take(30) }
    suspend fun most(db: Db) = fresh(db, "most", { most }, { most = it }) { db.stats().mostPlayed().take(30) }
    suspend fun added(db: Db) = fresh(db, "added", { added }, { added = it }) { db.tracks().recentlyAdded().take(30) }
    suspend fun favs(db: Db) = fresh(db, "favs", { favs }, { favs = it }) { db.stats().favourites() }
    suspend fun songCount(db: Db) = fresh(db, "songs", { songCount }, { songCount = it }) { db.tracks().songCount() }
    suspend fun albumCount(db: Db) = fresh(db, "albums", { albumCount }, { albumCount = it }) { db.tracks().albumCount() }
    suspend fun artistCount(db: Db) = fresh(db, "artists", { artistCount }, { artistCount = it }) { db.tracks().artistCount() }
    suspend fun topArtists(db: Db) = fresh(db, "topArtists", { topArtists }, { topArtists = it }) { db.tracks().topArtists(20) }

    fun trimMemory() {
        loadedAt.clear()
        recent = emptyList(); most = emptyList(); added = emptyList(); favs = emptyList()
        topArtists = emptyList(); byDay = emptyMap()
        songCount = 0; albumCount = 0; artistCount = 0
    }
}

object HomePreload {
    /** Days of listening history the matrix shows. */
    const val HEAT_DAYS = 15 * 7

    suspend fun run(ctx: Context, db: Db) = withContext(Dispatchers.IO) {
        coroutineScope {
            launch { runCatching { HomeCache.recent(db) } }
            launch { runCatching { HomeCache.most(db) } }
            launch { runCatching { HomeCache.added(db) } }
            launch { runCatching { HomeCache.favs(db) } }
            launch { runCatching {
                HomeCache.songCount(db); HomeCache.albumCount(db); HomeCache.artistCount(db); HomeCache.topArtists(db)
            } }
            launch { GreetingCache.preloadToday(ctx) }
        }
    }

    suspend fun loadHeat(db: Db): Map<Long, Long> {
        val today = LocalDate.now().toEpochDay()
        return db.listen().perDay(today - HEAT_DAYS).associate { it.day to it.ms }
    }
}
