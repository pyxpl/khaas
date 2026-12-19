package com.khaas.player.data

import android.content.Context
import android.provider.MediaStore.Audio.Media as M
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Reads audio from MediaStore and applies folder rules. Rows are written in bounded batches so a very large library
 * does not require holding every Track object plus several duplicate full-library collections in memory.
 */
class LibraryScanner(private val ctx: Context, private val db: Db) {
    suspend fun scan(): ScanResult = withContext(Dispatchers.IO) {
        val t0 = System.currentTimeMillis()
        val rules = db.rules().rules()
        val white = rules.filter { it.mode == 0 }.map { it.path }
        val black = rules.filter { it.mode == 1 }.map { it.path }
        // Old rows by id: a scan only writes the songs that are new or really changed, so the Library lists do not reload and flicker.
        val oldRows = HashMap<Long, Track>()
        db.tracks().allRows().forEach { oldRows[it.mediaId] = it }
        val existing = oldRows.keys.toHashSet()
        val found = HashSet<Long>(maxOf(16, existing.size))
        val batch = ArrayList<Track>(500)
        var count = 0
        var allowedCount = 0
        val projection = arrayOf(
            M._ID, M.TITLE, M.ARTIST, M.ALBUM, M.ALBUM_ID, M.DURATION, M.TRACK,
            M.RELATIVE_PATH, M.MIME_TYPE, M.DATE_ADDED, M.YEAR, M.GENRE, M.ALBUM_ARTIST
        )
        val selection = "(${M.IS_MUSIC}!=0 OR ${M.DURATION}>=60000) AND ${M.IS_RINGTONE}=0 AND ${M.IS_NOTIFICATION}=0 AND ${M.IS_ALARM}=0"
        val cursor = try {
            ctx.contentResolver.query(M.EXTERNAL_CONTENT_URI, projection, selection, null, null)
        } catch (e: SecurityException) {
            return@withContext ScanResult.Failed("No permission to read audio files.")
        } catch (e: Exception) {
            return@withContext ScanResult.Failed(e.message ?: "MediaStore query failed.")
        }
        if (cursor == null) return@withContext ScanResult.Failed("MediaStore returned no cursor.")

        try {
            cursor.use { c ->
                while (c.moveToNext()) {
                    if ((count and 127) == 0) currentCoroutineContext().ensureActive()
                    val folder = c.getString(7) ?: ""
                    // separated stems (Khaas/stems/...) are played from the Stems page, never listed as normal songs
                    val isStem = com.khaas.player.stems.StemStore.isStemFolder(folder)
                    val isAllowed = !isStem && black.none { folder.startsWith(it) } && (white.isEmpty() || white.any { folder.startsWith(it) })
                    val id = c.getLong(0)
                    fun clean(value: String?, fallback: String) = if (value.isNullOrBlank() || value == "<unknown>") fallback else value
                    val title = clean(c.getString(1), "Unknown")
                    val artist = clean(c.getString(2), "Unknown artist")
                    val album = clean(c.getString(3), "Unknown album")
                    val rawGenre = c.getString(11) ?: ""
                    val normalizedGenre = GenreResolver.normalize(rawGenre) ?: "other"
                    val language = LangDetect.fromTag(rawGenre)
                        ?: LangDetect.detect("$title $artist $album $rawGenre")
                    val fresh = Track(
                        id, audioUri(id).toString(), title, artist, album,
                        c.getLong(4), c.getLong(5), c.getInt(6) % 1000, folder,
                        c.getString(8) ?: "", isAllowed, c.getLong(9), c.getInt(10),
                        rawGenre, c.getString(12) ?: "", normalizedGenre, language.name
                    )
                    val old = oldRows[id]
                    // keep the "love matched" flag of an existing row; skip the write completely when nothing changed
                    if (old == null) batch += fresh
                    else if (old != fresh.copy(loveMatched = old.loveMatched)) batch += fresh.copy(loveMatched = old.loveMatched)
                    found += id
                    count++
                    if (isAllowed) allowedCount++
                    if (batch.size >= 500) {
                        db.tracks().upsert(batch.toList())
                        batch.clear()
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Any partial upserts are harmless; importantly, do not delete stale rows after an incomplete scan.
            return@withContext ScanResult.Failed(e.message ?: "MediaStore scan was interrupted; existing library entries were kept.")
        }

        // A zero-row answer while the library is populated is usually a permission/provider glitch: never empty the library.
        if (ScanResult.looksLikeGlitch(count, existing.size)) {
            return@withContext ScanResult.Failed("MediaStore returned 0 songs; kept your existing ${existing.size}.")
        }
        if (batch.isNotEmpty()) db.tracks().upsert(batch.toList())

        val staleCount = existing.count { it !in found }
        existing.asSequence().filter { it !in found }.chunked(500).forEach { ids ->
            currentCoroutineContext().ensureActive()
            db.tracks().deleteIds(ids)
        }
        val added = found.count { it !in existing }
        ScanResult.Ok(count, allowedCount, added, staleCount, System.currentTimeMillis() - t0)
    }
}
