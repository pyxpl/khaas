package com.khaas.player.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.datastore.preferences.core.*
import com.khaas.player.settings.ExtraStore
import com.khaas.player.settings.ds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Keeps your Khaas data OUTSIDE the app, in  Internal storage / Khaas / backup  , so it survives uninstalling and reinstalling.
 * (Everything inside an app's own folders is deleted by Android when the app is uninstalled; a normal folder is not.)
 *
 * What is saved: favourites and play counts, playlists, the private listening log, folder rules, all Khaas settings,
 * per-song animation / lyric choices, saved lyrics, and downloaded album-art pools. Never your music. Never uploaded anywhere.
 *
 * It only runs when something happens (you leave the app, or music pauses) and at most every 10 minutes: no timers, no service.
 * It needs "All files access" (the same permission lyrics saving uses), which the user grants once.
 */
object Backup {
    private const val FILE = "khaas-backup.json"
    private const val PREV = "khaas-backup.prev.json"
    private const val MIN_GAP_MS = 10 * 60 * 1000L
    private const val MAX_BACKUP_BYTES = 64L * 1024 * 1024      // the file sits in shared storage, so its size is not trusted
    private val SKIP_KEYS = setOf("x_chPin", "animationTree", "animationSetup")   // PIN hash, and a folder grant that does not survive a reinstall
    // Only preferences actually owned by SettingsStore / ExtraStore may be restored. This prevents a crafted backup
    // from injecting arbitrary DataStore keys or overwriting unrelated app state.
    private val RESTORABLE_SETTING_KEYS = setOf(
        "bit", "eq", "gains", "pre", "blur", "anim", "ol", "autoAlignWords", "src2", "prov", "lp", "art", "sd", "sm", "th",
        "app", "hsb", "fps", "lite", "ges", "fade", "dl", "lsp", "lop", "shk", "pPreset", "pAdapt", "pAArt", "pBlurBg",
        "pDyn", "pLyA", "pBgA", "pTr", "pPre", "pHi", "pScan", "kTrack", "kNStyle", "kExit", "kZero", "kMix", "kSpd",
        "kPch", "kSil", "kSide", "kSort", "kAsc", "kNotif", "lxm", "lch", "eSrc", "eSave", "glassOpacity",
        "lyricsArtBlur", "quickFab", "homeHidden", "lensBackdrop", "lyricsScale", "lyricsCenter", "glassHaptics",
        "lensFocusLyrics", "powerSaver", "ipodSkin", "ipodScreen", "ipodSkinUri", "keepAwake", "khaasPerfMigrated",
        "x_waveSeek", "x_stickReact", "x_stickAcc", "x_charStyle", "x_stickLoud", "x_islandMode", "x_islandFollowTheme", "x_islandChange",
        "x_islandStick", "x_islandWave", "x_islandBottom", "x_islandOffset", "x_islandScale", "x_islandOpacity",
        "x_islandTap", "x_islandDouble", "x_islandLong", "x_islandSwipeX", "x_islandSwipeUp", "x_peek",
        "x_miniStyle", "x_startPage", "x_homeEnabled", "x_showGreeting", "x_homeHero", "x_offlineMode", "x_autoBackup",
        "x_lyricParts", "x_defaultFonts", "x_islandLyrics", "x_islandLyricsX", "x_shStyle", "x_shRatio", "x_shTint",
        "x_shFont", "x_shTextAlign", "x_shTrack", "x_shAlbum", "x_shBrand", "x_shProgress", "x_shWave", "x_shFormat",
        "x_shTextScale", "x_shLyricScale", "x_shCoverScale", "x_cpOn", "x_cpMode", "x_cpPreset", "x_cpHue", "x_cpBright",
        "x_reelTemplate", "x_reelOled", "x_reelCamera", "x_fullScreenApp", "x_swipeGain", "x_lockOver", "x_lockReturn",
        "x_lockClock", "x_lockEq", "x_lockEqColor", "x_lockLyrics", "x_lockSeek", "x_lockBattery", "x_showSongTags", "x_lockCover", "x_lockBg", "x_lockFlow", "x_fxAnim", "x_fxOptimized"
    )
    private val SP_FILES = listOf("stickmen", "lyrics_pick", "art-cover-selection", "khaas_games")
    private val FILE_DIRS = listOf("lyrics", "lyrics_edited", "art-covers")

    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var running = false

    class Info(val savedAt: Long, val favourites: Int, val playlists: Int, val listenRows: Int)

    fun folder(): File = File(Environment.getExternalStorageDirectory(), "Khaas/backup")
    fun hasAccess(): Boolean = Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()
    fun accessIntent(ctx: Context): Intent =
        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    // ---- tiny flags that must reset on a fresh install (so they live in app storage on purpose)
    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("backup", Context.MODE_PRIVATE)
    fun lastBackupMs(ctx: Context): Long = sp(ctx).getLong("last", 0L)
    fun restoreHandled(ctx: Context): Boolean = sp(ctx).getBoolean("restoreHandled", false)
    fun setRestoreHandled(ctx: Context) { sp(ctx).edit().putBoolean("restoreHandled", true).apply() }
    fun askedAccess(ctx: Context): Boolean = sp(ctx).getBoolean("askedAccess", false)
    fun setAskedAccess(ctx: Context) { sp(ctx).edit().putBoolean("askedAccess", true).apply() }

    private fun fp(title: String, artist: String, durMs: Long) = "${title.trim().lowercase()}|${artist.trim().lowercase()}|${durMs / 1000}"

    /** What the backup file holds, or null when there is none (or no access to look). */
    suspend fun peek(): Info? = withContext(Dispatchers.IO) {
        if (!hasAccess()) return@withContext null
        val o = readRoot() ?: return@withContext null
        runCatching {
            val st = o.getJSONArray("stats")
            var fav = 0
            for (i in 0 until st.length()) if (st.getJSONObject(i).optBoolean("f")) fav++
            Info(o.optLong("savedAt"), fav, o.getJSONArray("playlists").length(), o.getJSONArray("listen").length())
        }.getOrNull()
    }

    private fun readRoot(): JSONObject? {
        for (name in listOf(FILE, PREV)) {
            val f = File(folder(), name)
            if (f.isFile && f.length() <= MAX_BACKUP_BYTES) runCatching { return JSONObject(f.readText()) }
        }
        return null
    }

    /** Called when something worth saving may have changed (app left, music paused). Does nothing if switched off, no access, or done recently. */
    fun auto(ctx: Context) {
        if (running || !hasAccess()) return
        if (System.currentTimeMillis() - lastBackupMs(ctx) < MIN_GAP_MS) return
        val app = ctx.applicationContext
        scope.launch {
            val on = runCatching { ExtraStore.flow(app).first().autoBackup }.getOrDefault(true)
            if (on) backup(app)
        }
    }

    /** Writes the backup now. Returns null when it worked, otherwise a short reason. */
    suspend fun backup(ctx: Context): String? = withContext(Dispatchers.IO) {
        if (!hasAccess()) return@withContext "Allow \"All files access\" first."
        mutex.withLock {
            running = true
            try {
                val app = ctx.applicationContext
                val db = Db.get(app)
                val keys = db.tracks().trackKeys().associateBy { it.mediaId }
                val songs = JSONObject()
                fun note(id: Long): Long {
                    val k = keys[id]
                    if (k != null && !songs.has(id.toString())) songs.put(id.toString(), JSONArray().put(k.title).put(k.artist).put(k.durationMs / 1000))
                    return id
                }
                val stats = JSONArray()
                db.stats().allStats().forEach { s ->
                    if (s.plays > 0 || s.favorite) stats.put(JSONObject().put("id", note(s.mediaId)).put("p", s.plays).put("l", s.lastPlayed).put("f", s.favorite))
                }
                val items = db.playlists().allItems().groupBy { it.playlistId }
                val lists = JSONArray()
                db.playlists().allPlaylists().forEach { p ->
                    val arr = JSONArray()
                    items[p.id]?.sortedBy { it.position }?.forEach { arr.put(note(it.mediaId)) }
                    lists.put(JSONObject().put("n", p.name).put("c", p.createdAt).put("items", arr))
                }
                val tagLinks = db.tags().linksOnce().groupBy { it.tagId }
                val tagsOut = JSONArray()
                db.tags().allOnce().forEach { t ->
                    val arr = JSONArray()
                    tagLinks[t.id]?.forEach { arr.put(note(it.mediaId)) }
                    tagsOut.put(JSONObject().put("n", t.name).put("c", t.color).put("items", arr))
                }
                val listen = JSONArray()
                db.listen().allEntries().forEach { e -> listen.put(JSONArray().put(e.day).put(note(e.mediaId)).put(e.ms)) }
                val rules = JSONArray()
                db.rules().rules().forEach { rules.put(JSONObject().put("path", it.path).put("mode", it.mode)) }

                val settings = JSONArray()
                app.ds.data.first().asMap().forEach { (k, v) ->
                    if (k.name in SKIP_KEYS) return@forEach
                    val t = when (v) { is Boolean -> "b"; is String -> "s"; is Int -> "i"; is Float -> "f"; is Long -> "l"; is Set<*> -> "ss"; else -> return@forEach }
                    val value: Any = if (v is Set<*>) JSONArray(v.map { it.toString() }) else v
                    settings.put(JSONObject().put("k", k.name).put("t", t).put("v", value))
                }
                val shared = JSONObject()
                SP_FILES.forEach { name ->
                    val o = JSONObject()
                    app.getSharedPreferences(name, Context.MODE_PRIVATE).all.forEach { (k, v) ->
                        val t = when (v) { is Boolean -> "b"; is String -> "s"; is Int -> "i"; is Float -> "f"; is Long -> "l"; else -> return@forEach }
                        o.put(k, JSONObject().put("t", t).put("v", v))
                    }
                    shared.put(name, o)
                }

                val root = JSONObject().put("version", 1).put("savedAt", System.currentTimeMillis())
                    .put("songs", songs).put("stats", stats).put("playlists", lists).put("tags", tagsOut).put("listen", listen)
                    .put("rules", rules).put("settings", settings).put("shared", shared)

                val dir = folder().apply { mkdirs() }
                val tmp = File(dir, "$FILE.tmp")
                tmp.writeText(root.toString())
                val cur = File(dir, FILE)
                if (cur.isFile) runCatching { cur.copyTo(File(dir, PREV), overwrite = true) }
                if (!tmp.renameTo(cur)) { tmp.copyTo(cur, overwrite = true); tmp.delete() }

                // Saved lyrics and downloaded artwork pools: copied only when files are new or changed.
                FILE_DIRS.forEach { d ->
                    val src = File(app.filesDir, d)
                    if (!src.isDirectory) return@forEach
                    val dst = File(dir, d)
                    runCatching { copyTree(src, dst, app.filesDir, dir) }
                }
                sp(app).edit().putLong("last", System.currentTimeMillis()).apply()
                null
            } catch (e: Exception) {
                "Backup failed: ${e.message ?: e.javaClass.simpleName}"
            } finally { running = false }
        }
    }

    /** Merges the backup into the app (never deletes anything that is already there). Returns a message for the user. */
    suspend fun restore(ctx: Context): String = withContext(Dispatchers.IO) {
        if (!hasAccess()) return@withContext "Allow \"All files access\" first."
        val o = readRoot() ?: return@withContext "No backup found in Internal storage / Khaas / backup."
        mutex.withLock {
            try {
                val app = ctx.applicationContext
                val db = Db.get(app)
                val keys = db.tracks().trackKeys()
                if (keys.isEmpty()) return@withContext "Let Khaas finish scanning your music first, then restore again."
                val byId = keys.associateBy { it.mediaId }
                val byFp = HashMap<String, Long>().also { m -> keys.forEach { m.putIfAbsent(fp(it.title, it.artist, it.durationMs), it.mediaId) } }
                val songs = o.optJSONObject("songs") ?: JSONObject()
                fun remap(old: Long): Long? {
                    val rec = songs.optJSONArray(old.toString())
                    val cur = byId[old]
                    if (rec == null) return if (cur != null) old else null
                    val f = fp(rec.optString(0), rec.optString(1), rec.optLong(2) * 1000)
                    if (cur != null && fp(cur.title, cur.artist, cur.durationMs) == f) return old
                    return byFp[f]
                }

                var nStats = 0
                val st = o.optJSONArray("stats") ?: JSONArray()
                for (i in 0 until st.length()) {
                    val r = st.getJSONObject(i)
                    val id = remap(r.getLong("id")) ?: continue
                    val have = db.stats().get(id)
                    val plays = maxOf(r.optInt("p"), have?.plays ?: 0)
                    val last = maxOf(r.optLong("l"), have?.lastPlayed ?: 0L)
                    val fav = r.optBoolean("f") || (have?.favorite ?: false)
                    db.stats().put(TrackStat(id, plays, last, fav)); nStats++
                }

                var nLists = 0
                val existing = db.playlists().allPlaylists().map { it.name }.toHashSet()
                val pls = o.optJSONArray("playlists") ?: JSONArray()
                for (i in 0 until pls.length()) {
                    val r = pls.getJSONObject(i)
                    val name = r.optString("n")
                    if (name.isBlank() || name in existing) continue
                    val id = db.playlists().create(Playlist(name = name, createdAt = r.optLong("c")))
                    val arr = r.optJSONArray("items") ?: JSONArray()
                    val ids = (0 until arr.length()).mapNotNull { remap(arr.getLong(it)) }
                    if (ids.isNotEmpty()) db.playlists().add(id, ids)
                    nLists++
                }

                // tags: merge by name (an existing tag keeps its colour), matching songs like playlists
                val haveTags = db.tags().allOnce().associateBy { it.name.lowercase() }
                val tgs = o.optJSONArray("tags") ?: JSONArray()
                for (i in 0 until tgs.length()) {
                    val r = tgs.getJSONObject(i)
                    val name = r.optString("n").trim()
                    if (name.isBlank()) continue
                    val tagId = haveTags[name.lowercase()]?.id ?: db.tags().create(Tag(name = name, color = r.optInt("c", 0xFF6C8CFF.toInt())))
                    val arr = r.optJSONArray("items") ?: JSONArray()
                    val ids = (0 until arr.length()).mapNotNull { remap(arr.getLong(it)) }
                    if (ids.isNotEmpty()) db.tags().addLinks(ids.map { TrackTag(it, tagId) })
                }

                var nListen = 0
                val ls = o.optJSONArray("listen") ?: JSONArray()
                for (i in 0 until ls.length()) {
                    val r = ls.getJSONArray(i)
                    val id = remap(r.getLong(1)) ?: continue
                    val day = r.getLong(0)
                    val have = db.listen().get(day, id) ?: 0L
                    db.listen().put(ListenEntry(day, id, maxOf(have, r.getLong(2)))); nListen++
                }

                val haveRules = db.rules().rules().map { it.path }.toHashSet()
                val rl = o.optJSONArray("rules") ?: JSONArray()
                for (i in 0 until rl.length()) {
                    val r = rl.getJSONObject(i)
                    if (r.getString("path") !in haveRules) db.rules().put(FolderRule(r.getString("path"), r.getInt("mode")))
                }

                // Restore saved lyrics and cover pools before the player starts reading them.
                FILE_DIRS.forEach { d ->
                    val src = File(folder(), d)
                    if (!src.isDirectory) return@forEach
                    val dst = File(app.filesDir, d)
                    runCatching { copyTree(src, dst, folder(), app.filesDir) }
                }
                val sh = o.optJSONObject("shared")
                sh?.keys()?.forEach { name ->
                    if (name !in SP_FILES) return@forEach
                    val obj = sh.getJSONObject(name)
                    val e = app.getSharedPreferences(name, Context.MODE_PRIVATE).edit()
                    obj.keys().forEach { k ->
                        val r = obj.getJSONObject(k)
                        when (r.getString("t")) {
                            "b" -> e.putBoolean(k, r.getBoolean("v")); "s" -> e.putString(k, r.getString("v"))
                            "i" -> e.putInt(k, r.getInt("v")); "l" -> e.putLong(k, r.getLong("v")); "f" -> e.putFloat(k, r.getDouble("v").toFloat())
                            else -> {}
                        }
                    }
                    e.apply()
                }
                val set = o.optJSONArray("settings") ?: JSONArray()
                app.ds.edit { e ->
                    for (i in 0 until set.length()) {
                        val r = runCatching { set.getJSONObject(i) }.getOrNull() ?: continue
                        val k = r.optString("k")
                        if (k.isBlank() || k !in RESTORABLE_SETTING_KEYS || k in SKIP_KEYS) continue
                        try {
                            when (r.getString("t")) {
                                "b" -> e[booleanPreferencesKey(k)] = r.getBoolean("v")
                                "s" -> {
                                    val raw = r.getString("v")
                                    if (k == "ipodSkinUri") {
                                        UriGuard.restoredSkinUri(raw)?.let { e[stringPreferencesKey(k)] = it }
                                    } else e[stringPreferencesKey(k)] = raw
                                }
                                "i" -> e[intPreferencesKey(k)] = r.getInt("v")
                                "l" -> e[longPreferencesKey(k)] = r.getLong("v")
                                "f" -> e[floatPreferencesKey(k)] = r.getDouble("v").toFloat()
                                "ss" -> { val a = r.getJSONArray("v"); e[stringSetPreferencesKey(k)] = (0 until a.length()).map { a.getString(it) }.toSet() }
                                else -> {}
                            }
                        } catch (_: Exception) { /* one odd value must not stop the rest */ }
                    }
                }
                setRestoreHandled(app)
                "Restored $nStats song stats, $nLists playlists, $nListen listening records and your settings."
            } catch (e: Exception) {
                "Restore failed: ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    /** Recursively copies backup payloads but refuses symlinks/path traversal outside the intended roots. */
    private fun copyTree(source: File, target: File, sourceRoot: File, targetRoot: File) {
        val srcRoot = sourceRoot.canonicalFile
        val dstRoot = targetRoot.canonicalFile
        val src = source.canonicalFile
        val dst = target.canonicalFile
        fun within(file: File, root: File): Boolean = file == root || file.path.startsWith(root.path + File.separator)
        if (!within(src, srcRoot) || !within(dst, dstRoot)) return
        if (!source.exists()) return
        if (source.isDirectory) {
            if (!target.exists() && !target.mkdirs()) return
            source.listFiles()?.forEach { child ->
                // Backup payloads are data files only; reject names that can escape the destination root.
                if (child.name != "." && child.name != ".." && File(child.name).name == child.name)
                    copyTree(child, File(target, child.name), sourceRoot, targetRoot)
            }
            return
        }
        if (source.isFile && (!target.isFile || target.length() != source.length() || source.lastModified() > target.lastModified())) {
            target.parentFile?.mkdirs()
            source.copyTo(target, overwrite = true)
        }
    }

}
