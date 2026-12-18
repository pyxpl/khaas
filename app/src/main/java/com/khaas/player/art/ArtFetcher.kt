package com.khaas.player.art

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.util.LruCache
import android.util.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.khaas.player.data.*
import com.khaas.player.lyrics.TagWriter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import org.json.JSONObject
import java.io.File
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

data class ArtVisuals(val background: Bitmap?, val accent: Color)

private data class VisualCacheEntry(
    val background: Bitmap?, val accent: Color?,
    val backgroundLoaded: Boolean, val accentLoaded: Boolean
)

class ArtLoader(private val ctx: Context, private val http: OkHttpClient) {
    private val dir = File(ctx.filesDir, "art-cache").apply { mkdirs() }
    private val derivedDir = File(dir, "derived").apply { mkdirs() }
    private val maxMem = Runtime.getRuntime().maxMemory()
    // Small list thumbnails and the currently playing full-size cover have separate, bounded memory caches.
    private val cache = object : LruCache<Long, Bitmap>((maxMem / 32L).toInt()) {
        override fun sizeOf(key: Long, value: Bitmap): Int = value.allocationByteCount
    }
    private val fullCache = object : LruCache<Long, Bitmap>((maxMem / 24L).toInt()) {
        override fun sizeOf(key: Long, value: Bitmap): Int = value.allocationByteCount
    }
    private val fullCachePixels = ConcurrentHashMap<Long, Int>()
    // Derived art is tiny; keep the hottest blur/accent results in RAM so track changes do not decode/recompute them.
    private val visualCache = object : LruCache<String, VisualCacheEntry>((maxMem / 1024L / 64L).toInt().coerceAtLeast(1024)) {
        override fun sizeOf(key: String, value: VisualCacheEntry): Int =
            ((value.background?.allocationByteCount ?: 0) / 1024).coerceAtLeast(1)
    }
    private val visualLocks = Array(32) { Mutex() }
    // Keep only a small number of decoded alternatives; source files remain in the bounded disk cover pool.
    private val coverChoiceCache = object : LruCache<String, Bitmap>((maxMem / 1024L / 32L).toInt().coerceAtLeast(2048)) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.allocationByteCount / 1024).coerceAtLeast(1)
    }
    // Scrolling often asks for album pools that have no online art. Remember empty keys so every fling
    // does not issue repeated directory listings. Bounded: newly saved pools invalidate their key.
    private val emptyCoverPools = object : LruCache<String, Boolean>(1024) {}
    private val coverFileName = Regex("cover-\\d+\\.jpg")
    private val missing = ConcurrentHashMap.newKeySet<Long>()
    private val db by lazy { Db.get(ctx) }
    /** "Save next to music" preference (also needs the All-files permission, checked on every use). */
    @Volatile var sidecarWanted = false

    /** cover.jpg / folder.jpg in the song's folder; only trusted when that folder holds a single album (otherwise it would be the wrong cover for the others). */
    private suspend fun folderCover(id: Long, px: Int): Bitmap? = withContext(Dispatchers.IO) {
        if (!Sidecar.allowed(sidecarWanted)) return@withContext null
        runCatching {
            val t = db.tracks().byId(id) ?: return@runCatching null
            if (db.tracks().albumsInFolder(t.folder) != 1) return@runCatching null
            Sidecar.existingCover(ctx, id)?.let { decodeFile(it, px) }
        }.getOrNull()
    }
    private val pool = Executors.newFixedThreadPool(4).asCoroutineDispatcher()
    /** Row-size thumbnails (128 px) are saved here, so after the first time a cover is a ~1 ms file read, not a slow system call. */
    private val thumbDir = File(dir, "thumbs").apply { mkdirs() }
    /** Distinct album-art alternatives live outside the disposable derived-art cache so Backup can copy them. */
    private val coversDir = File(ctx.filesDir, "art-covers").apply { mkdirs() }
    private val coverSelections = ctx.getSharedPreferences("art-cover-selection", Context.MODE_PRIVATE)
    private val fileNameByFingerprint = ConcurrentHashMap<String, String>()
    private val coverLocks = ConcurrentHashMap<String, Mutex>()
    private val embedScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val embedJobs = ConcurrentHashMap<Long, Job>()
    private val smallFlag = 1L shl 62
    private val maxCoverCandidates = 5
    private val maxCoverPoolBytes = 96L * 1024 * 1024
    private val maxBackupCoverPoolBytes = 512L * 1024 * 1024
    private val poolRefreshMs = 30L * 24 * 60 * 60 * 1000

    fun close() {
        embedJobs.values.forEach { it.cancel() }; embedJobs.clear(); embedScope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
        pool.close()
    }

    fun setLite(lite: Boolean) {
        cache.resize((maxMem / (if (lite) 64L else 32L)).toInt())
        fullCache.resize((maxMem / (if (lite) 48L else 24L)).toInt())
        visualCache.resize((maxMem / 1024L / (if (lite) 96L else 64L)).toInt().coerceAtLeast(768))
        coverChoiceCache.resize((maxMem / 1024L / (if (lite) 48L else 32L)).toInt().coerceAtLeast(1536))
        val retained = fullCache.snapshot().keys
        fullCachePixels.keys.filter { it !in retained }.forEach { fullCachePixels.remove(it) }
    }

    fun cached(id: Long, small: Boolean = false): Bitmap? = cache.get(if (small) id or smallFlag else id)

    private fun putFull(id: Long, px: Int, bitmap: Bitmap) {
        fullCache.put(id, bitmap)
        fullCachePixels[id] = px
        val retained = fullCache.snapshot().keys
        fullCachePixels.keys.filter { it !in retained }.forEach { fullCachePixels.remove(it) }
    }

    /** List thumbnail: system thumbnail first, then a previously downloaded online cover. null => UI draws a coloured placeholder. */
    suspend fun thumb(id: Long, artist: String = "", album: String = "", small: Boolean = false): Bitmap? {
        val key = if (small) id or smallFlag else id
        cache.get(key)?.let { return it }
        val px = if (small) 128 else 256
        val diskFile = File(thumbDir, "$id.jpg")
        if (small) {
            val saved = withContext(pool) {
                if (diskFile.isFile) runCatching { BitmapFactory.decodeFile(diskFile.path) }.getOrNull() else null
            }
            if (saved != null) { cache.put(key, saved); return saved }
        }
        if (!missing.contains(id)) {
            val sys = withContext(pool) { runCatching { ctx.contentResolver.loadThumbnail(audioUri(id), Size(px, px), null) }.getOrNull() }
            if (sys != null) {
                cache.put(key, sys)
                if (small) withContext(pool) { persistBitmap(diskFile, sys, 82) }
                return sys
            }
            val fc = folderCover(id, px)
            if (fc != null) { cache.put(key, fc); return fc }
            missing.add(id)
        }
        if (artist.isNotBlank() && album.isNotBlank()) {
            val o = withContext(pool) { cachedOnline(artist, album) }
            if (o != null) { cache.put(key, o); return o }
        }
        return null
    }

    /** Big cover: embedded picture first, then the system thumbnail. */
    suspend fun local(id: Long, px: Int): Bitmap? {
        fullCache.get(id)?.takeIf { fullCachePixels[id] == px }?.let { return it }
        val loaded = withContext(Dispatchers.IO) {
            val disk = File(dir, "local-$id-$px.jpg")
            if (disk.isFile) {
                val cached = runCatching { decodeFile(disk, px) }.getOrNull()
                if (cached != null) {
                    disk.setLastModified(System.currentTimeMillis())
                    return@withContext cached
                }
                disk.delete()
            }
            val uri = audioUri(id)
            val embedded = runCatching {
                val m = MediaMetadataRetriever()
                try { m.setDataSource(ctx, uri); m.embeddedPicture?.let { decode(it, px) } } finally { m.release() }
            }.getOrNull()
            val fresh = embedded ?: folderCover(id, px) ?: runCatching {
                ctx.contentResolver.loadThumbnail(uri, Size(px, px), null)
            }.getOrNull()
            if (fresh != null) persistBitmap(disk, fresh, 94)
            fresh
        }
        if (loaded != null) putFull(id, px, loaded)
        return loaded
    }

    /**
     * Artwork derivatives are keyed by image fingerprint, memoized in RAM, and persisted on disk.
     * A per-image mutex prevents two rapid track/UI requests from blurring or extracting the same cover twice.
     */
    suspend fun visuals(
        id: Long, source: Bitmap, needBackground: Boolean = true, needAccent: Boolean = true
    ): ArtVisuals = withContext(Dispatchers.IO) {
        if (!needBackground && !needAccent) return@withContext ArtVisuals(null, Color(0xFF8AB4FF))
        val fingerprint = Pal.fingerprint(source)
        val memKey = "${source.width}x${source.height}-$fingerprint"
        val diskKey = "$id-$fingerprint"
        val lock = visualLocks[(memKey.hashCode() and Int.MAX_VALUE) % visualLocks.size]
        lock.withLock {
            var memo = visualCache.get(memKey)
            if (memo == null || (needBackground && !memo.backgroundLoaded) || (needAccent && !memo.accentLoaded)) {
                derivedDir.mkdirs()
                val bgFile = File(derivedDir, "$diskKey.jpg")
                val accentFile = File(derivedDir, "$diskKey.color")
                var bg = memo?.background
                var accent = memo?.accent
                var bgLoaded = memo?.backgroundLoaded == true
                var accentLoaded = memo?.accentLoaded == true

                if (needBackground && !bgLoaded) {
                    bg = if (bgFile.isFile) runCatching { decodeFile(bgFile, 96) }.getOrNull() else null
                    if (bg == null) {
                        bg = runCatching { withContext(Dispatchers.Default) { Pal.blurred(source) } }.getOrNull()
                        if (bg != null) runCatching {
                            val temp = File(bgFile.parentFile, bgFile.name + ".tmp")
                            temp.outputStream().use { bg!!.compress(Bitmap.CompressFormat.JPEG, 86, it) }
                            if (!temp.renameTo(bgFile)) {
                                bgFile.delete()
                                if (!temp.renameTo(bgFile)) temp.delete()
                            }
                        }
                    }
                    bgLoaded = bg != null
                    if (bgLoaded) bgFile.setLastModified(System.currentTimeMillis())
                }
                if (needAccent && !accentLoaded) {
                    accent = if (accentFile.isFile) runCatching {
                        accentFile.readText().trim().toIntOrNull()?.let { Color(it) }
                    }.getOrNull() else null
                    if (accent == null) {
                        accent = runCatching { withContext(Dispatchers.Default) { Pal.accent(source) } }.getOrNull()
                        if (accent != null) runCatching {
                            val temp = File(accentFile.parentFile, accentFile.name + ".tmp")
                            temp.writeText(accent!!.toArgb().toString())
                            if (!temp.renameTo(accentFile)) {
                                accentFile.delete()
                                if (!temp.renameTo(accentFile)) temp.delete()
                            }
                        }
                    }
                    accentLoaded = accent != null
                    if (accentLoaded) accentFile.setLastModified(System.currentTimeMillis())
                }
                memo = VisualCacheEntry(bg, accent, bgLoaded, accentLoaded)
                visualCache.put(memKey, memo)
            }
            ArtVisuals(if (needBackground) memo?.background else null,
                if (needAccent) memo?.accent ?: Color(0xFF8AB4FF) else Color(0xFF8AB4FF))
        }
    }

    /** Stable, collision-resistant album key shared by the local pool and the external backup. */
    fun coverPoolKey(artist: String, album: String, title: String): String {
        val a = Clean.artist(artist).trim().lowercase()
        val al = if (Clean.unknown(album)) "" else album.trim().lowercase()
        val identity = "$a|" + al.ifBlank { Clean.title(title).trim().lowercase() }
        val digest = MessageDigest.getInstance("SHA-256").digest(identity.toByteArray(Charsets.UTF_8))
        return digest.take(16).joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    /** Selection follows the image fingerprint, not its position: embedding the selected image makes it the local cover on next launch. */
    fun selectedCoverIndex(key: String, choices: List<Bitmap>): Int {
        if (choices.isEmpty()) return 0
        val saved = coverSelections.getString("$key:fingerprint", null)
        if (!saved.isNullOrBlank()) {
            val exact = choices.indexOfFirst { runCatching { Pal.fingerprint(it) }.getOrNull() == saved }
            if (exact >= 0) return exact
            // Upgrade selections saved by the old 4x4 fingerprint without losing the user's chosen cover.
            val legacy = choices.indexOfFirst { runCatching { Pal.legacyFingerprint(it) }.getOrNull() == saved }
            if (legacy >= 0) {
                val upgraded = runCatching { Pal.fingerprint(choices[legacy]) }.getOrNull()
                if (!upgraded.isNullOrBlank()) {
                    val edit = coverSelections.edit().putString("$key:fingerprint", upgraded)
                    fileNameByFingerprint["$key:$upgraded"]?.let { edit.putString("$key:file", it) }
                    edit.apply()
                }
                return legacy
            }
        }
        return coverSelections.getInt(key, 0).mod(choices.size)
    }

    /** Keep the old index for the compatibility online() path, but persist the image identity for the player pool. */
    fun selectCoverIndex(key: String, index: Int, choices: List<Bitmap>) {
        val selected = choices.getOrNull(index) ?: return
        if (key.isBlank()) return
        val fingerprint = runCatching { Pal.fingerprint(selected) }.getOrNull()
        val edit = coverSelections.edit().putInt(key, index.coerceAtLeast(0))
        if (!fingerprint.isNullOrBlank()) {
            edit.putString("$key:fingerprint", fingerprint)
            fileNameByFingerprint["$key:$fingerprint"]?.let { edit.putString("$key:file", it) }
        }
        edit.apply()
    }

    fun selectedCoverIndex(key: String, count: Int): Int {
        if (count <= 0) return 0
        return coverSelections.getInt(key, 0).mod(count)
    }

    /** The primary online result remains available to older call sites, but it now comes from the multi-cover pool. */
    suspend fun online(artist: String, album: String, title: String, px: Int = 1000, id: Long = -1L): Bitmap? {
        val files = ensureCoverPool(artist, album, title, forceRefresh = false)
        val key = coverPoolKey(artist, album, title)
        val f = selectedPoolFile(key, files) ?: return null
        val bitmap = withContext(Dispatchers.IO) { runCatching { decode(f.readBytes(), px) }.getOrNull() }
        if (bitmap != null && id > 0) putFull(id, px, bitmap)
        return bitmap
    }

    /**
     * Returns the local/embedded cover first, followed by distinct downloaded alternatives.
     * The first search is performed once per album and the pool is reused on later plays.
     */
    suspend fun coverChoices(
        artist: String, album: String, title: String, px: Int, local: Bitmap?, forceRefresh: Boolean = false
    ): List<Bitmap> = withContext(Dispatchers.IO) {
        val files = ensureCoverPool(artist, album, title, forceRefresh)
        val poolKey = coverPoolKey(artist, album, title)
        val online = ArrayList<Bitmap>(files.size)
        for (file in files) {
            val cacheKey = "$poolKey:$px:${file.name}"
            val bmp = coverChoiceCache.get(cacheKey) ?: runCatching { decodeFile(file, px) }.getOrNull()?.also {
                coverChoiceCache.put(cacheKey, it)
            }
            if (bmp != null) {
                online += bmp
                runCatching { Pal.fingerprint(bmp) }.getOrNull()?.let { fileNameByFingerprint["$poolKey:$it"] = file.name }
            }
        }
        val out = ArrayList<Bitmap>(online.size + (if (local == null) 0 else 1))
        val seen = HashSet<String>()
        local?.let { bmp ->
            out += bmp
            runCatching { Pal.fingerprint(bmp) }.getOrNull()?.let(seen::add)
        }
        for (bmp in online) {
            val fp = runCatching { Pal.fingerprint(bmp) }.getOrNull()
            if (fp == null || !seen.add(fp)) continue
            out += bmp
        }
        out
    }

    /** Force an explicit library-wide refresh; returns how many new alternatives were added. */
    suspend fun fetchMoreCovers(artist: String, album: String, title: String): Int = withContext(Dispatchers.IO) {
        val key = coverPoolKey(artist, album, title)
        val folder = poolFolder(key)
        restorePoolFromBackup(key, folder)
        if (coverPoolFiles(folder).isEmpty()) {
            legacyOnlineFile(artist, album, title)?.let { legacy ->
                runCatching { legacy.copyTo(File(folder, "cover-0.jpg"), overwrite = false) }
            }
        }
        val before = coverPoolFiles(folder).size
        val after = ensureCoverPool(artist, album, title, forceRefresh = true).size
        (after - before).coerceAtLeast(0)
    }

    fun cachedOnline(artist: String, album: String): Bitmap? {
        val key = coverPoolKey(artist, album, "")
        if (emptyCoverPools.get(key) == true) return null
        // Read-only hot path: never create directories, restore backups or walk an absent pool while a LazyColumn flings.
        val folder = File(coversDir, key)
        if (!folder.isDirectory) {
            val legacy = legacyOnlineFile(artist, album, "")?.takeIf { it.isFile }
            if (legacy == null) emptyCoverPools.put(key, true) else emptyCoverPools.remove(key)
            return legacy?.let { runCatching { decodeFile(it, 256) }.getOrNull() }
        }
        val preferred = coverSelections.getString("$key:file", null)
        val chosen = preferred?.takeIf { it.matches(coverFileName) }?.let { File(folder, it) }?.takeIf { it.isFile }
        if (chosen != null) {
            emptyCoverPools.remove(key)
            return runCatching { decodeFile(chosen, 256) }.getOrNull()
        }
        val files = coverPoolFiles(folder)
        if (files.isEmpty()) {
            val legacy = legacyOnlineFile(artist, album, "")?.takeIf { it.isFile }
            if (legacy == null) emptyCoverPools.put(key, true) else emptyCoverPools.remove(key)
            return legacy?.let { runCatching { decodeFile(it, 256) }.getOrNull() }
        }
        emptyCoverPools.remove(key)
        val f = selectedPoolFile(key, files)
        return f?.takeIf { it.isFile }?.let { runCatching { decodeFile(it, 256) }.getOrNull() }
    }

    private fun selectedPoolFile(key: String, files: List<File>): File? {
        if (files.isEmpty()) return null
        // Filename and index are persisted when the user selects a cover. Never read/decode every pool file here:
        // this method is also reached by scrolling thumbnails.
        val savedName = coverSelections.getString("$key:file", null)
        if (!savedName.isNullOrBlank()) files.firstOrNull { it.name == savedName }?.let { return it }
        val selected = files.getOrNull(coverSelections.getInt(key, 0).mod(files.size)) ?: files.firstOrNull()
        // Persist even the automatic first choice; subsequent thumbnail requests can open one file directly.
        selected?.let { coverSelections.edit().putString("$key:file", it.name).apply() }
        return selected
    }

    fun forgetFailures() { failed.clear() }

    fun cacheSize(): Long = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() } +
        coversDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    fun clearAll() {
        dir.listFiles()?.forEach { file -> if (file.isDirectory) file.deleteRecursively() else file.delete() }
        coversDir.deleteRecursively(); coversDir.mkdirs()
        cache.evictAll(); fullCache.evictAll(); fullCachePixels.clear()
        visualCache.evictAll(); coverChoiceCache.evictAll(); emptyCoverPools.evictAll()
        missing.clear(); failed.clear()
        coverSelections.edit().clear().apply()
    }

    private fun poolFolder(key: String) = File(coversDir, key).apply { mkdirs() }

    private fun invalidateCoverChoices(key: String) {
        coverChoiceCache.snapshot().keys.filter { it.startsWith("$key:") }.forEach { coverChoiceCache.remove(it) }
    }

    private fun coverPoolFiles(folder: File): List<File> = folder.listFiles()
        ?.filter { it.isFile && it.name.matches(coverFileName) }
        ?.sortedBy { it.name.substringAfter("cover-").substringBefore('.').toIntOrNull() ?: Int.MAX_VALUE }
        ?: emptyList()

    private fun legacyOnlineFile(artist: String, album: String, title: String): File? {
        val a = Clean.artist(artist)
        if (a.isBlank()) return null
        val al = if (Clean.unknown(album)) "" else album
        val key = ("$a|" + al.ifBlank { title }).lowercase().hashCode()
        return File(dir, "$key.jpg").takeIf { it.isFile }
    }

    private fun restorePoolFromBackup(key: String, folder: File) {
        if (!Backup.hasAccess()) return
        runCatching {
            val backup = File(Backup.folder(), "art-covers/$key")
            if (backup.isDirectory) {
                backup.listFiles()?.filter { it.isFile }?.forEach { source ->
                    val target = File(folder, source.name)
                    if (!target.isFile || source.length() != target.length() || source.lastModified() > target.lastModified()) {
                        source.copyTo(target, overwrite = true)
                    }
                }
                backup.setLastModified(System.currentTimeMillis())
            }
        }
    }

    private fun mirrorPoolToBackup(key: String, folder: File) {
        if (!Backup.hasAccess()) return
        runCatching {
            val root = File(Backup.folder(), "art-covers").apply { mkdirs() }
            val dest = File(root, key).apply { mkdirs() }
            folder.listFiles()?.filter { it.isFile }?.forEach { source ->
                val target = File(dest, source.name)
                if (!target.isFile || source.length() != target.length() || source.lastModified() > target.lastModified()) {
                    source.copyTo(target, overwrite = true)
                }
            }
            dest.setLastModified(System.currentTimeMillis())
            trimBackupCoverPools(root)
        }
    }

    private suspend fun ensureCoverPool(artist: String, album: String, title: String, forceRefresh: Boolean): List<File> {
        val a = Clean.artist(artist)
        if (a.isBlank()) return emptyList()
        val key = coverPoolKey(a, album, title)
        val lock = coverLocks.getOrPut(key) { Mutex() }
        return withContext(Dispatchers.IO) {
            lock.withLock {
                val folder = poolFolder(key)
                restorePoolFromBackup(key, folder)
                var existing = coverPoolFiles(folder)
                if (existing.isNotEmpty()) emptyCoverPools.remove(key) else emptyCoverPools.put(key, true)
                if (existing.isEmpty()) {
                    // Migrate the single-cover cache created by older Khaas versions into the new pool.
                    legacyOnlineFile(a, album, title)?.let { legacy ->
                        runCatching { legacy.copyTo(File(folder, "cover-0.jpg"), overwrite = false) }
                    }
                    existing = coverPoolFiles(folder)
                }
                val searched = File(folder, ".searched")
                val stale = !searched.isFile || System.currentTimeMillis() - searched.lastModified() > poolRefreshMs
                if ((forceRefresh || stale) && existing.size < maxCoverCandidates) {
                    val candidates = runCatching { findCandidateBytes(a, album, Clean.title(title)) }.getOrDefault(emptyList())
                    val fingerprints = HashSet<String>()
                    existing.forEach { f -> imageFingerprint(runCatching { f.readBytes() }.getOrNull())?.let(fingerprints::add) }
                    var next = (existing.maxOfOrNull { it.name.substringAfter("cover-").substringBefore('.').toIntOrNull() ?: -1 } ?: -1) + 1
                    for (bytes in candidates) {
                        if (existing.size >= maxCoverCandidates) break
                        val fp = imageFingerprint(bytes) ?: continue
                        if (!fingerprints.add(fp)) continue
                        val saved = savePoolImage(folder, next++, bytes) ?: continue
                        existing = existing + saved
                    }
                    runCatching { searched.writeText(System.currentTimeMillis().toString()) }
                    invalidateCoverChoices(key)
                    if (existing.isNotEmpty()) emptyCoverPools.remove(key) else emptyCoverPools.put(key, true)
                    trimCoverPools()
                }
                folder.setLastModified(System.currentTimeMillis())
                mirrorPoolToBackup(key, folder)
                existing.sortedBy { it.name.substringAfter("cover-").substringBefore('.').toIntOrNull() ?: Int.MAX_VALUE }
            }
        }
    }

    private fun imageFingerprint(bytes: ByteArray?): String? {
        if (bytes == null || bytes.isEmpty()) return null
        val bmp = runCatching { decode(bytes, 64) }.getOrNull() ?: return null
        return try { Pal.fingerprint(bmp) } finally { bmp.recycle() }
    }

    private fun savePoolImage(folder: File, index: Int, bytes: ByteArray): File? {
        val bmp = runCatching { decode(bytes, 1100) }.getOrNull() ?: return null
        val out = File(folder, "cover-$index.jpg")
        val tmp = File(folder, ".cover-$index-${System.nanoTime()}.tmp")
        return try {
            folder.mkdirs()
            tmp.outputStream().use { stream ->
                if (!bmp.compress(Bitmap.CompressFormat.JPEG, 92, stream)) error("Could not encode cover")
            }
            if (!tmp.renameTo(out)) {
                if (out.exists()) out.delete()
                if (!tmp.renameTo(out)) error("Could not save cover")
            }
            out.setLastModified(System.currentTimeMillis())
            out
        } catch (_: Throwable) {
            tmp.delete(); null
        } finally { bmp.recycle() }
    }

    private fun trimCoverPools() {
        runCatching {
            val folders = coversDir.listFiles()?.filter { it.isDirectory } ?: return
            var total = folders.sumOf { d -> d.walkTopDown().filter { it.isFile }.sumOf { it.length() } }
            if (total <= maxCoverPoolBytes) return
            for (folder in folders.sortedBy { it.lastModified() }) {
                if (total <= maxCoverPoolBytes * 8 / 10) break
                val size = folder.walkTopDown().filter { it.isFile }.sumOf { it.length() }
                folder.deleteRecursively(); total -= size
            }
        }
    }

    private fun trimBackupCoverPools(root: File) {
        val folders = root.listFiles()?.filter { it.isDirectory } ?: return
        var total = folders.sumOf { folder -> folder.walkTopDown().filter { it.isFile }.sumOf { it.length() } }
        if (total <= maxBackupCoverPoolBytes) return
        for (folder in folders.sortedBy { it.lastModified() }) {
            if (total <= maxBackupCoverPoolBytes * 8 / 10) break
            val size = folder.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            folder.deleteRecursively()
            total -= size
        }
    }

    /** Debounced: rapidly choosing several covers rewrites the music file only once, using the final choice. */
    fun embedCoverDebounced(id: Long, bitmap: Bitmap) {
        if (id <= 0 || !android.os.Environment.isExternalStorageManager()) return
        scheduleEmbed(id) {
            ByteArrayOutputStream().use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 94, out)) null else out.toByteArray()
            }
        }
    }

    private fun embedCoverDebounced(id: Long, bytes: ByteArray) {
        if (id <= 0 || !android.os.Environment.isExternalStorageManager()) return
        scheduleEmbed(id) { bytes }
    }

    private fun scheduleEmbed(id: Long, bytes: () -> ByteArray?) {
        embedJobs.remove(id)?.cancel()
        val job = embedScope.launch {
            delay(1_500L)
            val payload = runCatching { bytes() }.getOrNull() ?: return@launch
            val file = Sidecar.audioFile(ctx, id) ?: return@launch
            if (TagWriter.writeCover(file, payload) is TagWriter.Result.Ok) {
                dir.listFiles()?.filter { it.name.startsWith("local-$id-") }?.forEach { it.delete() }
                fullCache.remove(id); fullCachePixels.remove(id)
                android.media.MediaScannerConnection.scanFile(ctx, arrayOf(file.absolutePath), null, null)
            }
        }
        embedJobs[id] = job
        job.invokeOnCompletion { embedJobs.remove(id, job) }
    }

    private val failed = ConcurrentHashMap.newKeySet<Int>()

    private suspend fun findCandidateBytes(a: String, al: String, t: String): List<ByteArray> = coroutineScope {
        val jobs = ArrayList<kotlinx.coroutines.Deferred<List<String>>>()
        if (al.isNotBlank()) jobs += async(Dispatchers.IO) { deezerAlbumUrls(a, al) }
        jobs += async(Dispatchers.IO) { deezerTrackUrls(a, t) }
        jobs += async(Dispatchers.IO) { itunesArtworkUrls(a, al, t) }
        if (al.isNotBlank()) jobs += async(Dispatchers.IO) { musicBrainzCoverUrls(a, al) }
        val urls = jobs.awaitAll().flatten().filter { it.startsWith("https://", ignoreCase = true) }.distinct().take(12)
        val downloaded = urls.chunked(4).flatMap { batch ->
            batch.map { url -> async(Dispatchers.IO) { img(url) } }.awaitAll().filterNotNull()
        }
        val seen = HashSet<String>()
        downloaded.filter { bytes ->
            bytes.size in 2_000..8_000_000 && imageFingerprint(bytes)?.let(seen::add) == true
        }.take(maxCoverCandidates)
    }

    private fun deezerAlbumUrls(a: String, al: String): List<String> = runCatching {
        val json = http.fetchStringOrNull("https://api.deezer.com/search/album?q=${enc("artist:\"$a\" album:\"$al\"")}&limit=10")
        val data = JSONObject(json ?: "{}").optJSONArray("data") ?: return@runCatching emptyList()
        (0 until data.length()).mapNotNull { data.optJSONObject(it)?.optString("cover_xl")?.takeIf { it.isNotBlank() } }
    }.getOrDefault(emptyList())

    private fun deezerTrackUrls(a: String, t: String): List<String> = runCatching {
        if (t.isBlank()) return@runCatching emptyList()
        val json = http.fetchStringOrNull("https://api.deezer.com/search?q=${enc("artist:\"$a\" track:\"$t\"")}&limit=10")
        val data = JSONObject(json ?: "{}").optJSONArray("data") ?: return@runCatching emptyList()
        (0 until data.length()).mapNotNull { data.optJSONObject(it)?.optJSONObject("album")?.optString("cover_xl")?.takeIf { it.isNotBlank() } }
    }.getOrDefault(emptyList())

    private fun itunesArtworkUrls(a: String, al: String, t: String): List<String> = runCatching {
        val term = if (al.isNotBlank()) "$a $al" else "$a $t"
        val entity = if (al.isNotBlank()) "album" else "song"
        val json = http.fetchStringOrNull("https://itunes.apple.com/search?term=${enc(term)}&entity=$entity&limit=10")
        val results = JSONObject(json ?: "{}").optJSONArray("results") ?: return@runCatching emptyList()
        (0 until results.length()).mapNotNull { i ->
            results.optJSONObject(i)?.optString("artworkUrl100")?.takeIf { it.isNotBlank() }
                ?.replace("100x100bb", "1000x1000bb")?.replace("100x100", "1000x1000")
        }
    }.getOrDefault(emptyList())

    private fun musicBrainzCoverUrls(a: String, al: String): List<String> = runCatching {
        val json = http.fetchStringOrNull("https://musicbrainz.org/ws/2/release/?query=${enc("release:\"$al\" AND artist:\"$a\"")}&fmt=json&limit=5")
        val releases = JSONObject(json ?: "{}").optJSONArray("releases") ?: return@runCatching emptyList()
        (0 until releases.length()).mapNotNull { i ->
            releases.optJSONObject(i)?.optString("id")?.takeIf { it.isNotBlank() }
                ?.let { "https://coverartarchive.org/release/$it/front-500" }
        }
    }.getOrDefault(emptyList())

    private val maxDiskBytes = 150L * 1024 * 1024
    private val cacheWrites = AtomicInteger(0)

    /** Persist decoded local covers so MediaMetadataRetriever does not have to extract them after every restart. */
    private fun persistBitmap(file: File, bitmap: Bitmap, quality: Int) {
        if (file.isFile) return
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File.createTempFile("${file.nameWithoutExtension}-", ".tmp", file.parentFile)
            try {
                tmp.outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out) }
                if (!tmp.renameTo(file)) tmp.delete()
            } catch (e: Throwable) {
                tmp.delete()
                throw e
            }
        }
        if (cacheWrites.incrementAndGet() % 32 == 0) trimDisk()
    }

    /** Size-aware eviction: when the disk cache passes its cap, delete least-recently-used files until it is at 80%. */
    private fun trimDisk() {
        val files = dir.walkTopDown().filter { it.isFile }.toList()
        var total = files.sumOf { it.length() }
        if (total <= maxDiskBytes) return
        for (f in files.sortedBy { it.lastModified() }) { if (total <= maxDiskBytes * 8 / 10) break; total -= f.length(); f.delete() }
        trimCoverPools()
    }

    /** Warm the in-memory thumbnails for a few ids. Cheap, cancellable, never blocks the main thread. */
    suspend fun preload(ids: List<Long>) { for (id in ids) { kotlinx.coroutines.yield(); if (cache.get(id) == null) thumb(id) } }

    /** System memory pressure: drop decoded bitmaps (disk cache stays). */
    fun trim(level: Int) {
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) {
            cache.evictAll(); fullCache.evictAll(); fullCachePixels.clear()
            visualCache.evictAll(); coverChoiceCache.evictAll()
        } else if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND || level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            cache.trimToSize(cache.size() / 2)
            fullCache.trimToSize(fullCache.size() / 2)
            visualCache.trimToSize(visualCache.size() / 2)
            coverChoiceCache.trimToSize(coverChoiceCache.size() / 2)
            val retained = fullCache.snapshot().keys
            fullCachePixels.keys.filter { it !in retained }.forEach { fullCachePixels.remove(it) }
        }
    }

    private fun img(u: String?): ByteArray? =
        u?.takeIf { it.startsWith("https://", ignoreCase = true) }?.let { runCatching { http.fetchBytesOrNull(it) }.getOrNull() }

    private fun decode(bytes: ByteArray, max: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        var s = 1
        while (o.outWidth / (s * 2) >= max && o.outHeight / (s * 2) >= max) s *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s })
    }

    private fun decodeFile(file: File, max: Int): Bitmap? {
        if (!file.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= max && bounds.outHeight / (sample * 2) >= max) sample *= 2
        return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}

/** Cheap palette tools: a pre-blurred tiny background bitmap (no live GPU blur = smooth) and an accent colour. */
object Pal {
    private val default = Color(0xFF8AB4FF)

    /** SHA-256 over a 12x12 colour sample. It avoids a full-resolution bitmap read while sharply reducing collisions. */
    fun fingerprint(src: Bitmap): String {
        val grid = 12
        val sample = ByteArray(8 + grid * grid * 4)
        sample[0] = (src.width ushr 24).toByte(); sample[1] = (src.width ushr 16).toByte()
        sample[2] = (src.width ushr 8).toByte(); sample[3] = src.width.toByte()
        sample[4] = (src.height ushr 24).toByte(); sample[5] = (src.height ushr 16).toByte()
        sample[6] = (src.height ushr 8).toByte(); sample[7] = src.height.toByte()
        var at = 8
        for (y in 0 until grid) for (x in 0 until grid) {
            val py = ((y * (src.height - 1)) / (grid - 1)).coerceIn(0, src.height - 1)
            val px = ((x * (src.width - 1)) / (grid - 1)).coerceIn(0, src.width - 1)
            val color = src.getPixel(px, py)
            sample[at++] = (color ushr 24).toByte()
            sample[at++] = (color ushr 16).toByte()
            sample[at++] = (color ushr 8).toByte()
            sample[at++] = color.toByte()
        }
        val hash = MessageDigest.getInstance("SHA-256").digest(sample)
        return "v2:" + hash.joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    /** Compatibility only: reads the pre-v2 4x4 FNV value once when upgrading a saved cover choice. */
    fun legacyFingerprint(src: Bitmap): String {
        var hash = 1469598103934665603L
        for (y in 0..3) for (x in 0..3) {
            val py = ((y * (src.height - 1)) / 3).coerceIn(0, src.height - 1)
            val px = ((x * (src.width - 1)) / 3).coerceIn(0, src.width - 1)
            hash = (hash xor src.getPixel(px, py).toLong()) * 1099511628211L
        }
        return java.lang.Long.toHexString(hash)
    }

    fun blurred(src: Bitmap): Bitmap {
        val w = 64; val h = 64
        val small = Bitmap.createScaledBitmap(src, w, h, true)
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        if (small !== src) small.recycle()
        repeat(3) { boxBlur(px, w, h, 5) }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(px, 0, w, 0, 0, w, h)
        return out
    }

    private fun boxBlur(px: IntArray, w: Int, h: Int, r: Int) {
        val tmp = IntArray(px.size); val n = 2 * r + 1
        for (y in 0 until h) for (x in 0 until w) {
            var rr = 0; var g = 0; var b = 0
            for (k in -r..r) { val c = px[y * w + (x + k).coerceIn(0, w - 1)]; rr += (c shr 16) and 255; g += (c shr 8) and 255; b += c and 255 }
            tmp[y * w + x] = (0xFF shl 24) or ((rr / n) shl 16) or ((g / n) shl 8) or (b / n)
        }
        for (x in 0 until w) for (y in 0 until h) {
            var rr = 0; var g = 0; var b = 0
            for (k in -r..r) { val c = tmp[(y + k).coerceIn(0, h - 1) * w + x]; rr += (c shr 16) and 255; g += (c shr 8) and 255; b += c and 255 }
            px[y * w + x] = (0xFF shl 24) or ((rr / n) shl 16) or ((g / n) shl 8) or (b / n)
        }
    }

    fun accent(src: Bitmap): Color {
        val s = Bitmap.createScaledBitmap(src, 16, 16, true)
        val hsv = FloatArray(3)
        var sx = 0f; var sy = 0f; var satSum = 0f
        for (y in 0 until 16) for (x in 0 until 16) {
            android.graphics.Color.colorToHSV(s.getPixel(x, y), hsv)
            val wgt = hsv[1] * hsv[2] + 0.01f
            val rad = Math.toRadians(hsv[0].toDouble())
            sx += (cos(rad) * wgt).toFloat(); sy += (sin(rad) * wgt).toFloat(); satSum += hsv[1]
        }
        if (s !== src) s.recycle()
        if (satSum / 256f < 0.08f) return default
        val hue = ((Math.toDegrees(atan2(sy.toDouble(), sx.toDouble())).toFloat()) + 360f) % 360f
        val sat = (satSum / 256f * 1.3f).coerceIn(0.45f, 0.85f)
        return Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, 0.95f)))
    }
}
