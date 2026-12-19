package com.khaas.player.data

import android.content.Context
import androidx.paging.PagingSource
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteQuery
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "tracks", indices = [Index("title"), Index("artist"), Index("album"), Index("folder"), Index("allowed"), Index("normalizedGenre"), Index("language"), Index("loveMatched")])
data class Track(
    @PrimaryKey val mediaId: Long, val uri: String, val title: String, val artist: String,
    val album: String, val albumId: Long, val durationMs: Long, val trackNo: Int,
    val folder: String, val mime: String, val allowed: Boolean,
    // added in DB v3 (filled by the scanner)
    val dateAdded: Long = 0, val year: Int = 0, val genre: String = "", val albumArtist: String = "",
    val normalizedGenre: String = "other", val language: String = "UNKNOWN", @ColumnInfo(defaultValue = "0") val loveMatched: Boolean = false
)

/** mode: 0 = only this folder (whitelist), 1 = hide (blacklist). path = MediaStore RELATIVE_PATH, e.g. "Music/Lossless/" */
@Entity(tableName = "folder_rules")
data class FolderRule(@PrimaryKey val path: String, val mode: Int)

/** Per-song counters. Kept in their own table so a library rescan (which replaces track rows) never wipes them. */
@Entity(tableName = "track_stats", indices = [Index("favorite"), Index("plays"), Index("lastPlayed")])
data class TrackStat(@PrimaryKey val mediaId: Long, val plays: Int, val lastPlayed: Long, val favorite: Boolean)

/** How long a song was really listened to on one day (milliseconds). day = local epoch day. Stays on the phone. */
@Entity(tableName = "listen_log", primaryKeys = ["day", "mediaId"])
data class ListenEntry(val day: Long, val mediaId: Long, val ms: Long)

data class ListenRow(val key: String, val label: String, val sub: String, val ms: Long)
data class DayTotal(val day: Long, val ms: Long)
data class ListenTotal(val mediaId: Long, val ms: Long)

@Entity(tableName = "playlists")
data class Playlist(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val createdAt: Long)

@Entity(tableName = "playlist_items", primaryKeys = ["playlistId", "mediaId"])
data class PlaylistItem(val playlistId: Long, val mediaId: Long, val position: Int)

/** A tag the user made (e.g. "Rajasthani") with its own colour (ARGB int). */
@Entity(tableName = "tags")
data class Tag(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val color: Int)

@Entity(tableName = "track_tags", primaryKeys = ["mediaId", "tagId"])
data class TrackTag(val mediaId: Long, val tagId: Long)

data class PlaylistInfo(val id: Long, val name: String, val n: Int)
data class Bucket(val name: String, val sub: String, val rep: Long, val n: Int)
data class FolderInfo(val folder: String, val n: Int, val allowedN: Int)
data class GenreBucket(val name: String, val rep: Long, val n: Int)
data class TrackClassification(val mediaId: Long, val normalizedGenre: String, val language: String)
data class TrackClassificationInput(val mediaId: Long, val genre: String, val title: String, val artist: String, val album: String)
/** Just enough of a song to recognise it again after a reinstall (see Backup.kt). */
data class TrackKey(val mediaId: Long, val title: String, val artist: String, val durationMs: Long)

enum class SortKey(val label: String, val sql: String) {
    TITLE("Title", "title COLLATE NOCASE"),
    ARTIST("Artist", "artist COLLATE NOCASE"),
    ALBUM("Album", "album COLLATE NOCASE"),
    DATE_ADDED("Date added", "dateAdded"),
    DURATION("Duration", "durationMs"),
    YEAR("Year", "year");
    companion object { fun of(s: String): SortKey = values().firstOrNull { it.name == s } ?: TITLE }
}

/** Songs list / ids with search (up to 3 AND-ed words, wildcards escaped) and a whitelisted sort column. */
fun songsQuery(q: String, key: SortKey, asc: Boolean, idsOnly: Boolean = false): SimpleSQLiteQuery {
    val (a, b, c) = SearchTerms.parse(q)
    val args = ArrayList<Any>()
    val sb = StringBuilder(if (idsOnly) "SELECT mediaId FROM tracks WHERE allowed=1" else "SELECT * FROM tracks WHERE allowed=1")
    for (t in listOf(a, b, c)) if (t.isNotEmpty()) {
        sb.append(" AND (title LIKE ? ESCAPE '\\' OR artist LIKE ? ESCAPE '\\' OR album LIKE ? ESCAPE '\\')")
        val p = "%$t%"; args.add(p); args.add(p); args.add(p)
    }
    sb.append(" ORDER BY ").append(key.sql).append(if (asc) " ASC" else " DESC").append(", title COLLATE NOCASE")
    return SimpleSQLiteQuery(sb.toString(), args.toTypedArray())
}

/** How many songs start with each letter (b = "#" for digits / symbols, "A".."Z", "~" for everything after Z, e.g. other scripts). */
data class LetterCount(val b: String, val n: Int)

/** Same search + the column the list is sorted by, grouped by first letter: gives where each letter starts in the Songs list. */
fun songsLetterQuery(q: String, key: SortKey): SimpleSQLiteQuery {
    val (a, b, c) = SearchTerms.parse(q)
    val col = when (key) { SortKey.ARTIST -> "artist"; SortKey.ALBUM -> "album"; else -> "title" }
    val lc = "LOWER(SUBSTR($col,1,1))"
    val args = ArrayList<Any>()
    val sb = StringBuilder("SELECT CASE WHEN $lc < 'a' THEN '#' WHEN $lc <= 'z' THEN UPPER($lc) ELSE '~' END AS b, COUNT(*) AS n FROM tracks WHERE allowed=1")
    for (t in listOf(a, b, c)) if (t.isNotEmpty()) {
        sb.append(" AND (title LIKE ? ESCAPE '\\' OR artist LIKE ? ESCAPE '\\' OR album LIKE ? ESCAPE '\\')")
        val p = "%$t%"; args.add(p); args.add(p); args.add(p)
    }
    sb.append(" GROUP BY b")
    return SimpleSQLiteQuery(sb.toString(), args.toTypedArray())
}

@Dao interface TrackDao {
    @Query("SELECT * FROM tracks WHERE allowed=1 ORDER BY title COLLATE NOCASE") fun songs(): PagingSource<Int, Track>
    @RawQuery(observedEntities = [Track::class]) fun songsRaw(q: SupportSQLiteQuery): PagingSource<Int, Track>
    @RawQuery(observedEntities = [Track::class]) suspend fun idsRaw(q: SupportSQLiteQuery): List<Long>
    @RawQuery(observedEntities = [Track::class]) suspend fun lettersRaw(q: SupportSQLiteQuery): List<LetterCount>
    @Query("SELECT * FROM tracks WHERE allowed=1 AND (title LIKE '%'||:q||'%' OR artist LIKE '%'||:q||'%' OR album LIKE '%'||:q||'%') ORDER BY title COLLATE NOCASE")
    fun search(q: String): PagingSource<Int, Track>
    @Query("SELECT * FROM tracks WHERE allowed=1 ORDER BY title COLLATE NOCASE") suspend fun allSongs(): List<Track>
    @Query("SELECT mediaId, genre, title, artist, album FROM tracks WHERE mediaId > :afterId ORDER BY mediaId LIMIT :limit")
    suspend fun classificationBatch(afterId: Long, limit: Int): List<TrackClassificationInput>
    // light queries for Home: the database does the picking, nothing loads the whole library into memory
    // Random picks shuffle ids only, then load the few chosen rows (no ORDER BY RANDOM() over whole rows).
    @Query("SELECT mediaId FROM tracks WHERE allowed=1") suspend fun allowedIds(): List<Long>
    @Query("SELECT t.mediaId FROM tracks t LEFT JOIN track_stats s ON s.mediaId=t.mediaId WHERE t.allowed=1 AND COALESCE(s.plays,0)=0 AND COALESCE(s.lastPlayed,0)=0")
    suspend fun neverPlayedIds(): List<Long>
    @Transaction suspend fun randomSongs(n: Int): List<Track> = inOrder(allowedIds().shuffled().take(n))
    @Transaction suspend fun neverPlayed(n: Int): List<Track> = inOrder(neverPlayedIds().shuffled().take(n))
    @Transaction suspend fun inOrder(ids: List<Long>): List<Track> {
        val rows = byIds(ids).associateBy { it.mediaId }
        return ids.mapNotNull { rows[it] }
    }
    @Query("SELECT * FROM tracks WHERE allowed=1 AND durationMs >= :minMs AND TRIM(uri) != '' ORDER BY title COLLATE NOCASE")
    suspend fun songsAtLeast(minMs: Long): List<Track>
    @Query("SELECT COUNT(*) FROM tracks WHERE allowed=1") suspend fun songCount(): Int
    @Query("SELECT COUNT(DISTINCT album) FROM tracks WHERE allowed=1") suspend fun albumCount(): Int
    @Query("SELECT COUNT(DISTINCT artist) FROM tracks WHERE allowed=1") suspend fun artistCount(): Int
    @Query("SELECT artist AS name, '' AS sub, MIN(mediaId) AS rep, COUNT(*) AS n FROM tracks WHERE allowed=1 GROUP BY artist ORDER BY n DESC, artist COLLATE NOCASE LIMIT :n")
    suspend fun topArtists(n: Int): List<Bucket>
    @Query("SELECT mediaId, title, artist, durationMs FROM tracks") suspend fun trackKeys(): List<TrackKey>
    @Query("SELECT normalizedGenre AS name, MIN(mediaId) AS rep, COUNT(*) AS n FROM tracks WHERE allowed=1 AND TRIM(genre) != '' GROUP BY normalizedGenre ORDER BY normalizedGenre COLLATE NOCASE") fun genres(): Flow<List<GenreBucket>>
    @Query("SELECT * FROM tracks WHERE allowed=1 AND normalizedGenre=:g ORDER BY artist COLLATE NOCASE, album COLLATE NOCASE, trackNo, title COLLATE NOCASE") suspend fun byGenre(g: String): List<Track>
    @Query("UPDATE tracks SET genre=:genre, normalizedGenre=:normalizedGenre, language=:language WHERE mediaId=:id") suspend fun updateGenre(id: Long, genre: String, normalizedGenre: String, language: String)
    @Query("UPDATE tracks SET normalizedGenre=:normalizedGenre, language=:language WHERE mediaId=:id") suspend fun updateClassification(id: Long, normalizedGenre: String, language: String)
    @Transaction
    suspend fun updateClassifications(rows: List<TrackClassification>) {
        rows.forEach { updateClassification(it.mediaId, it.normalizedGenre, it.language) }
    }
    @Query("SELECT COUNT(*) FROM tracks WHERE allowed=1 AND language='ENGLISH'") suspend fun englishLikeCount(): Int
    @Query("SELECT COUNT(*) FROM tracks WHERE allowed=1 AND loveMatched=1") suspend fun loveMatchedCount(): Int
    @Query("SELECT * FROM tracks WHERE allowed=1 AND album=:a ORDER BY trackNo, title COLLATE NOCASE") suspend fun byAlbum(a: String): List<Track>
    @Query("SELECT * FROM tracks WHERE allowed=1 AND artist=:a ORDER BY album, trackNo, title COLLATE NOCASE") suspend fun byArtist(a: String): List<Track>
    @Query("SELECT * FROM tracks WHERE mediaId=:id") suspend fun byId(id: Long): Track?
    @Query("SELECT * FROM tracks WHERE allowed=1 ORDER BY dateAdded DESC, title COLLATE NOCASE LIMIT 100") suspend fun recentlyAdded(): List<Track>
    @Query("SELECT COUNT(DISTINCT album) FROM tracks WHERE folder=:f") suspend fun albumsInFolder(f: String): Int
    @Query("SELECT album AS name, MIN(artist) AS sub, MIN(mediaId) AS rep, COUNT(*) AS n FROM tracks WHERE allowed=1 GROUP BY album ORDER BY album COLLATE NOCASE")
    fun albums(): Flow<List<Bucket>>
    @Query("SELECT album AS name, MIN(artist) AS sub, MIN(mediaId) AS rep, COUNT(*) AS n FROM tracks WHERE allowed=1 GROUP BY album ORDER BY album COLLATE NOCASE")
    suspend fun albumsOnce(): List<Bucket>
    @Query("SELECT artist AS name, '' AS sub, MIN(mediaId) AS rep, COUNT(*) AS n FROM tracks WHERE allowed=1 GROUP BY artist ORDER BY artist COLLATE NOCASE")
    fun artists(): Flow<List<Bucket>>
    @Query("SELECT folder, COUNT(*) AS n, SUM(allowed) AS allowedN FROM tracks GROUP BY folder ORDER BY folder COLLATE NOCASE")
    fun folders(): Flow<List<FolderInfo>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(t: List<Track>)
    @Query("DELETE FROM tracks") suspend fun clear()
    @Query("SELECT mediaId FROM tracks") suspend fun allIds(): List<Long>
    @Query("SELECT * FROM tracks") suspend fun allRows(): List<Track>
    @Query("SELECT mediaId FROM tracks WHERE allowed=1 ORDER BY title COLLATE NOCASE") suspend fun playableIds(): List<Long>
    @Query("SELECT * FROM tracks WHERE mediaId IN (:ids)") suspend fun byIds(ids: List<Long>): List<Track>
    @Query("DELETE FROM tracks WHERE mediaId IN (:ids)") suspend fun deleteIds(ids: List<Long>)
    /** Rows whose folder starts with [prefix] (any allowed state). Used by the Stems library. */
    @Query("SELECT * FROM tracks WHERE substr(folder, 1, length(:prefix)) = :prefix ORDER BY trackNo, title COLLATE NOCASE") suspend fun underFolder(prefix: String): List<Track>
}

@Dao abstract class StatsDao {
    @Query("SELECT * FROM track_stats WHERE mediaId=:id") abstract suspend fun get(id: Long): TrackStat?
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun put(s: TrackStat)
    @Query("SELECT favorite FROM track_stats WHERE mediaId=:id") abstract fun favFlow(id: Long): Flow<List<Boolean>>
    @Query("SELECT mediaId FROM track_stats WHERE favorite=1") abstract fun favIds(): Flow<List<Long>>
    @Query("SELECT * FROM track_stats") abstract suspend fun allStats(): List<TrackStat>
    @Query("SELECT COUNT(*) FROM track_stats WHERE plays>0 OR favorite=1") abstract suspend fun usedCount(): Int

    @Query("SELECT t.* FROM tracks t JOIN track_stats s ON s.mediaId=t.mediaId WHERE t.allowed=1 AND s.favorite=1 ORDER BY t.title COLLATE NOCASE")
    abstract suspend fun favourites(): List<Track>
    @Query("SELECT t.* FROM tracks t JOIN track_stats s ON s.mediaId=t.mediaId WHERE t.allowed=1 AND s.plays>0 ORDER BY s.plays DESC, s.lastPlayed DESC LIMIT 100")
    abstract suspend fun mostPlayed(): List<Track>
    @Query("SELECT t.* FROM tracks t JOIN track_stats s ON s.mediaId=t.mediaId WHERE t.allowed=1 AND s.lastPlayed>0 ORDER BY s.lastPlayed DESC LIMIT 100")
    abstract suspend fun recentlyPlayed(): List<Track>

    @Transaction open suspend fun toggleFav(id: Long): Boolean {
        val s = get(id) ?: TrackStat(id, 0, 0L, false)
        val n = s.copy(favorite = !s.favorite)
        put(n); return n.favorite
    }
    @Transaction open suspend fun bumpPlay(id: Long, now: Long) {
        val s = get(id) ?: TrackStat(id, 0, 0L, false)
        put(s.copy(plays = s.plays + 1, lastPlayed = now))
    }
}

@Dao abstract class PlaylistDao {
    @Query("SELECT p.id AS id, p.name AS name, COUNT(i.mediaId) AS n FROM playlists p LEFT JOIN playlist_items i ON i.playlistId=p.id GROUP BY p.id ORDER BY p.name COLLATE NOCASE")
    abstract fun all(): Flow<List<PlaylistInfo>>
    @Insert abstract suspend fun create(p: Playlist): Long
    @Query("UPDATE playlists SET name=:n WHERE id=:id") abstract suspend fun rename(id: Long, n: String)
    @Query("DELETE FROM playlists WHERE id=:id") abstract suspend fun deletePlaylistRow(id: Long)
    @Query("DELETE FROM playlist_items WHERE playlistId=:id") abstract suspend fun clearItems(id: Long)
    @Query("SELECT t.* FROM playlist_items i JOIN tracks t ON t.mediaId=i.mediaId WHERE i.playlistId=:id AND t.allowed=1 ORDER BY i.position")
    abstract suspend fun tracks(id: Long): List<Track>
    @Query("SELECT COALESCE(MAX(position), -1) FROM playlist_items WHERE playlistId=:id") abstract suspend fun maxPos(id: Long): Int
    @Query("SELECT * FROM playlists ORDER BY id") abstract suspend fun allPlaylists(): List<Playlist>
    @Query("SELECT * FROM playlist_items ORDER BY playlistId, position") abstract suspend fun allItems(): List<PlaylistItem>
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun addItem(i: PlaylistItem)
    @Query("DELETE FROM playlist_items WHERE playlistId=:p AND mediaId=:m") abstract suspend fun removeItem(p: Long, m: Long)
    @Query("UPDATE playlist_items SET position=:pos WHERE playlistId=:p AND mediaId=:m") abstract suspend fun setPos(p: Long, m: Long, pos: Int)

    @Transaction open suspend fun add(pl: Long, ids: List<Long>) {
        var pos = maxPos(pl) + 1
        for (id in ids) { addItem(PlaylistItem(pl, id, pos)); pos++ }
    }
    @Transaction open suspend fun delete(id: Long) { clearItems(id); deletePlaylistRow(id) }
    @Transaction open suspend fun reorder(pl: Long, ids: List<Long>) { ids.forEachIndexed { i, m -> setPos(pl, m, i) } }
}

@Dao abstract class TagDao {
    @Query("SELECT * FROM tags ORDER BY name COLLATE NOCASE") abstract fun all(): Flow<List<Tag>>
    @Query("SELECT * FROM track_tags") abstract fun links(): Flow<List<TrackTag>>
    @Query("SELECT * FROM tags ORDER BY id") abstract suspend fun allOnce(): List<Tag>
    @Query("SELECT * FROM track_tags") abstract suspend fun linksOnce(): List<TrackTag>
    @Insert abstract suspend fun create(t: Tag): Long
    @Update abstract suspend fun update(t: Tag)
    @Query("DELETE FROM tags WHERE id=:id") abstract suspend fun deleteRow(id: Long)
    @Query("DELETE FROM track_tags WHERE tagId=:id") abstract suspend fun clearLinks(id: Long)
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun addLinks(l: List<TrackTag>)
    @Query("DELETE FROM track_tags WHERE tagId=:tagId AND mediaId IN (:ids)") abstract suspend fun removeLinks(tagId: Long, ids: List<Long>)
    @Query("SELECT t.* FROM tracks t JOIN track_tags l ON l.mediaId=t.mediaId WHERE l.tagId=:id AND t.allowed=1 ORDER BY t.title COLLATE NOCASE")
    abstract suspend fun tracksWith(id: Long): List<Track>
    @Transaction open suspend fun delete(id: Long) { clearLinks(id); deleteRow(id) }
}

@Dao abstract class ListenDao {
    @Query("SELECT ms FROM listen_log WHERE day=:day AND mediaId=:id") abstract suspend fun get(day: Long, id: Long): Long?
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun put(e: ListenEntry)
    @Transaction open suspend fun add(day: Long, id: Long, ms: Long) { put(ListenEntry(day, id, (get(day, id) ?: 0L) + ms)) }

    @Query("SELECT COALESCE(SUM(ms),0) FROM listen_log WHERE day>=:from") abstract suspend fun total(from: Long): Long
    @Query("SELECT day AS day, SUM(ms) AS ms FROM listen_log WHERE day>=:from GROUP BY day ORDER BY day") abstract suspend fun perDay(from: Long): List<DayTotal>
    @Query("SELECT COUNT(DISTINCT mediaId) FROM listen_log WHERE day>=:from") abstract suspend fun songCount(from: Long): Int
    /** Everything ever heard of each song (used once, to seed the library progress fill). */
    @Query("SELECT mediaId AS mediaId, SUM(ms) AS ms FROM listen_log GROUP BY mediaId") abstract suspend fun totals(): List<ListenTotal>
    /** Total listening between two local epoch days, both included (Weekly Wrapped compares this week with the one before). */
    @Query("SELECT COALESCE(SUM(ms),0) FROM listen_log WHERE day>=:from AND day<=:to") abstract suspend fun totalBetween(from: Long, to: Long): Long

    @Query("""SELECT CAST(l.mediaId AS TEXT) AS `key`, COALESCE(t.title,'Unknown song') AS label, COALESCE(t.artist,'') AS sub, SUM(l.ms) AS ms
        FROM listen_log l LEFT JOIN tracks t ON t.mediaId=l.mediaId WHERE l.day>=:from GROUP BY l.mediaId ORDER BY ms DESC LIMIT 8""")
    abstract suspend fun topSongs(from: Long): List<ListenRow>
    @Query("""SELECT COALESCE(t.artist,'Unknown') AS `key`, COALESCE(t.artist,'Unknown') AS label, '' AS sub, SUM(l.ms) AS ms
        FROM listen_log l LEFT JOIN tracks t ON t.mediaId=l.mediaId WHERE l.day>=:from GROUP BY t.artist ORDER BY ms DESC LIMIT 8""")
    abstract suspend fun topArtists(from: Long): List<ListenRow>
    @Query("""SELECT t.genre AS `key`, t.genre AS label, '' AS sub, SUM(l.ms) AS ms
        FROM listen_log l JOIN tracks t ON t.mediaId=l.mediaId WHERE l.day>=:from AND t.genre<>'' GROUP BY t.genre ORDER BY ms DESC LIMIT 6""")
    abstract suspend fun topGenres(from: Long): List<ListenRow>
    @Query("SELECT * FROM listen_log") abstract suspend fun allEntries(): List<ListenEntry>
    @Query("SELECT DISTINCT day FROM listen_log ORDER BY day DESC LIMIT 400") abstract suspend fun activeDays(): List<Long>
    @Query("DELETE FROM listen_log") abstract suspend fun clear()
}

@Dao interface RuleDao {
    @Query("SELECT * FROM folder_rules") suspend fun rules(): List<FolderRule>
    @Query("SELECT * FROM folder_rules") fun flow(): Flow<List<FolderRule>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(r: FolderRule)
    @Query("DELETE FROM folder_rules WHERE path=:p") suspend fun remove(p: String)
    @Query("DELETE FROM folder_rules") suspend fun clear()
}

@Database(
    entities = [Track::class, FolderRule::class, TrackStat::class, Playlist::class, PlaylistItem::class, ListenEntry::class, Tag::class, TrackTag::class],
    version = 8, exportSchema = false
)
abstract class Db : RoomDatabase() {
    abstract fun tracks(): TrackDao
    abstract fun rules(): RuleDao
    abstract fun stats(): StatsDao
    abstract fun playlists(): PlaylistDao
    abstract fun listen(): ListenDao
    abstract fun tags(): TagDao
    companion object {
        @Volatile private var i: Db? = null

        /** v2 -> v3: new track columns (filled on the next scan) + stats / playlists tables. Nothing is deleted. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tracks ADD COLUMN dateAdded INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE tracks ADD COLUMN year INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE tracks ADD COLUMN genre TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE tracks ADD COLUMN albumArtist TEXT NOT NULL DEFAULT ''")
                db.execSQL("CREATE TABLE IF NOT EXISTS track_stats (mediaId INTEGER NOT NULL, plays INTEGER NOT NULL, lastPlayed INTEGER NOT NULL, favorite INTEGER NOT NULL, PRIMARY KEY(mediaId))")
                db.execSQL("CREATE TABLE IF NOT EXISTS playlists (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, createdAt INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS playlist_items (playlistId INTEGER NOT NULL, mediaId INTEGER NOT NULL, position INTEGER NOT NULL, PRIMARY KEY(playlistId, mediaId))")
            }
        }

        /** v3 -> v4: the private listening log. Nothing is touched or deleted. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS listen_log (day INTEGER NOT NULL, mediaId INTEGER NOT NULL, ms INTEGER NOT NULL, PRIMARY KEY(day, mediaId))")
            }
        }

        /** v4 -> v5: user tags and which songs have them. Nothing is touched or deleted. */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS tags (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, color INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS track_tags (mediaId INTEGER NOT NULL, tagId INTEGER NOT NULL, PRIMARY KEY(mediaId, tagId))")
            }
        }

        /** v5 -> v6: cache classification used by Home/Genres so those surfaces no longer scan all Track rows. */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tracks ADD COLUMN normalizedGenre TEXT NOT NULL DEFAULT 'other'")
                db.execSQL("ALTER TABLE tracks ADD COLUMN language TEXT NOT NULL DEFAULT 'UNKNOWN'")
                db.execSQL("UPDATE tracks SET normalizedGenre=LOWER(TRIM(genre)) WHERE TRIM(genre) != ''")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_tracks_normalizedGenre ON tracks(normalizedGenre)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_tracks_language ON tracks(language)")
            }
        }

        /** v6 -> v7: materialise the Home love-match predicate and keep it in sync via narrow triggers. */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tracks ADD COLUMN loveMatched INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_tracks_loveMatched ON tracks(loveMatched)")
                val titleGenre = "(LOWER(COALESCE(title,'')) LIKE '%love%' OR LOWER(COALESCE(title,'')) LIKE '%romance%' OR LOWER(COALESCE(title,'')) LIKE '%romantic%' OR LOWER(COALESCE(title,'')) LIKE '%heart%' OR LOWER(COALESCE(title,'')) LIKE '%kiss%' OR LOWER(COALESCE(genre,'')) LIKE '%love%' OR LOWER(COALESCE(genre,'')) LIKE '%romance%' OR LOWER(COALESCE(genre,'')) LIKE '%romantic%' OR LOWER(COALESCE(genre,'')) LIKE '%heart%' OR LOWER(COALESCE(genre,'')) LIKE '%kiss%')"
                val tags = "EXISTS (SELECT 1 FROM track_tags tt JOIN tags tg ON tg.id=tt.tagId WHERE tt.mediaId=tracks.mediaId AND (LOWER(tg.name) LIKE '%love%' OR LOWER(tg.name) LIKE '%romance%' OR LOWER(tg.name) LIKE '%romantic%'))"
                db.execSQL("UPDATE tracks SET loveMatched=CASE WHEN $titleGenre OR $tags THEN 1 ELSE 0 END")
                db.execSQL("CREATE TRIGGER IF NOT EXISTS trg_tracks_love_insert AFTER INSERT ON tracks BEGIN UPDATE tracks SET loveMatched=CASE WHEN $titleGenre OR $tags THEN 1 ELSE 0 END WHERE mediaId=NEW.mediaId; END")
                db.execSQL("CREATE TRIGGER IF NOT EXISTS trg_tracks_love_update AFTER UPDATE OF title,genre ON tracks BEGIN UPDATE tracks SET loveMatched=CASE WHEN $titleGenre OR $tags THEN 1 ELSE 0 END WHERE mediaId=NEW.mediaId; END")
                db.execSQL("CREATE TRIGGER IF NOT EXISTS trg_track_tags_love_insert AFTER INSERT ON track_tags BEGIN UPDATE tracks SET loveMatched=CASE WHEN $titleGenre OR $tags THEN 1 ELSE 0 END WHERE mediaId=NEW.mediaId; END")
                db.execSQL("CREATE TRIGGER IF NOT EXISTS trg_track_tags_love_delete AFTER DELETE ON track_tags BEGIN UPDATE tracks SET loveMatched=CASE WHEN $titleGenre OR $tags THEN 1 ELSE 0 END WHERE mediaId=OLD.mediaId; END")
                db.execSQL("CREATE TRIGGER IF NOT EXISTS trg_tags_love_rename AFTER UPDATE OF name ON tags BEGIN UPDATE tracks SET loveMatched=CASE WHEN $titleGenre OR $tags THEN 1 ELSE 0 END WHERE mediaId IN (SELECT mediaId FROM track_tags WHERE tagId=NEW.id); END")
            }
        }

        /** v7 -> v8: indices for the Home lists. No data changes. */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                for (col in listOf("favorite", "plays", "lastPlayed"))
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_track_stats_$col ON track_stats($col)")
            }
        }

        fun get(c: Context): Db = i ?: synchronized(this) {
            i ?: Room.databaseBuilder(c.applicationContext, Db::class.java, "khaas.db")
                .addMigrations(MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8)
                // v1 is the only pre-release schema we have no migration for; "tracks" is a rebuildable MediaStore cache.
                .fallbackToDestructiveMigrationFrom(1)
                .build().also { i = it }
        }
    }
}
