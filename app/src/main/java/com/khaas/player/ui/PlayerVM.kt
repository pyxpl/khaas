package com.khaas.player.ui

import android.app.Application
import android.content.ComponentName
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.Tracks
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.cachedIn
import com.khaas.player.art.ArtLoader
import com.khaas.player.data.*
import com.khaas.player.lyrics.TagWriter
import com.khaas.player.lyrics.*
import com.khaas.player.playback.PlaybackCmd
import com.khaas.player.playback.PlaybackService
import com.khaas.player.settings.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.util.Locale
import java.util.concurrent.TimeUnit

class QItem(val index: Int, val mediaId: Long, val title: String, val artist: String, val album: String = "")

sealed interface LyricsUi {
    object Loading : LyricsUi
    class Ready(val options: LyricsOptions, val busy: String? = null) : LyricsUi {
        constructor(lyrics: Lyrics) : this(LyricsOptions.single(lyrics))
        val lyrics: Lyrics get() = options.lyrics
    }
    object None : LyricsUi
    class Err(val msg: String) : LyricsUi
}

data class Now(
    val mediaId: Long, val title: String, val artist: String, val album: String,
    val art: Bitmap?, val bg: Bitmap?, val accent: Color, val format: String, val lyrics: LyricsUi,
    val quality: Quality? = null,
    val artChoices: List<Bitmap> = emptyList(),
    val artIndex: Int = 0,
    val coverPoolKey: String = ""
)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class PlayerVM(app: Application) : AndroidViewModel(app) {
    private val ctx = app.applicationContext
    val db = Db.get(ctx)
    private val store = SettingsStore(ctx)
    private val http = AppHttp.client.newBuilder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS).build()
    private val lyricsRepo = LyricsRepository(ctx, http)
    val art = ArtLoader(ctx, http)

    /** What the user saved (the Settings screen edits and shows this). */
    val rawPrefs: StateFlow<Prefs> = store.flow.stateIn(viewModelScope, SharingStarted.Eagerly, Prefs())
    private val pressure = MutableStateFlow(0)
    /** What the UI actually uses: saved prefs, minus optional visual work while Adaptive Performance is reducing it. Audio is never affected. */
    val prefs: StateFlow<Prefs> = combine(rawPrefs, pressure) { p, l -> AdaptivePolicy.effective(p, l) }
        .distinctUntilChanged().stateIn(viewModelScope, SharingStarted.Eagerly, Prefs())
    var perfNote by mutableStateOf("")
        private set

    private fun startPerfMonitor() {
        viewModelScope.launch {
            rawPrefs.map { it.adaptivePerf }.distinctUntilChanged().collectLatest { on ->
                if (!on) { pressure.value = 0; perfNote = ""; return@collectLatest }
                val am = ctx.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager
                val pm = ctx.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager
                val tracker = PressureTracker()
                val mi = android.app.ActivityManager.MemoryInfo()
                while (true) {
                    if (!AppState.foreground) AppState.foregroundFlow.first { it }
                    am.getMemoryInfo(mi)
                    val lvl = tracker.report(mi.lowMemory, mi.availMem.toDouble() / mi.totalMem.coerceAtLeast(1), pm.currentThermalStatus)
                    pressure.value = lvl
                    perfNote = when (lvl) { 0 -> "Running at full quality."; 1 -> "Reduced some effects (phone is warm or short on memory)."; else -> "Reduced most effects to keep things smooth. Music is unaffected." }
                    delay(5000)
                }
            }
        }
    }

    /** Called from the Activity on low-memory signals: drop disposable decoded images; disk caches remain intact. */
    fun trimMemory(level: Int) {
        art.trim(level); AnimationCache.trimMemory(level); WhisperEngine.trimMemory(level)
        GreetingCache.trimMemory(level); HomeCache.trimMemory()
        com.khaas.player.reel.LovePics.trimMemory(level)
        com.khaas.player.reel.Baked.trimMemory()
    }

    var controller by mutableStateOf<MediaController?>(null)
        private set
    var now by mutableStateOf<Now?>(null)
        private set
    var playing by mutableStateOf(false)
        private set
    var posMs by mutableLongStateOf(0L)
        private set
    var durMs by mutableLongStateOf(0L)
        private set
    var shuffle by mutableStateOf(false)
        private set
    var repeat by mutableIntStateOf(Player.REPEAT_MODE_OFF)
        private set
    // ----- A-B loop state (declared early: the position ticker in init reads it) -----
    var loopA by mutableLongStateOf(-1L)
        private set
    var loopB by mutableLongStateOf(-1L)
        private set
    var scanning by mutableStateOf(false)
    var scanMessage by mutableStateOf<String?>(null)
        private set

    // ----- library -----
    val query = MutableStateFlow("")
    var scrollTopRequest by mutableIntStateOf(0)
        private set
    var scrollTopPending by mutableStateOf(false)
        private set
    fun requestScrollTop() { scrollTopPending = true; scrollTopRequest++ }
    fun consumeScrollTop() { scrollTopPending = false }

    /** "Open this page in the Library" request (artist name tapped in the player, tag chip tapped on a song). */
    var pendingDetail by mutableStateOf<Detail?>(null)
        private set
    fun openArtist(name: String) { if (name.isNotBlank()) pendingDetail = Detail(1, name) }
    fun openTag(tag: com.khaas.player.data.Tag) { pendingDetail = Detail(5, tag.name, tag.id) }
    fun consumePendingDetail() { pendingDetail = null }
    private val sortFlow = rawPrefs.map { SortKey.of(it.sortKey) to it.sortAsc }.distinctUntilChanged()
    val songs = combine(query.debounce(180), sortFlow) { q, so -> Triple(q, so.first, so.second) }.flatMapLatest { (q, key, asc) ->
        Pager(PagingConfig(pageSize = 60, prefetchDistance = 40, initialLoadSize = 120, enablePlaceholders = true, jumpThreshold = 120)) {
            db.tracks().songsRaw(songsQuery(q, key, asc))
        }.flow
    }.cachedIn(viewModelScope)

    /** Index in the unfiltered Songs tab, respecting the user's active sort order. */
    suspend fun songPositionInLibrary(mediaId: Long): Int {
        val p = rawPrefs.value
        return withContext(Dispatchers.IO) {
            db.tracks().idsRaw(songsQuery("", SortKey.of(p.sortKey), p.sortAsc, idsOnly = true)).indexOf(mediaId)
        }
    }

    /** Where each letter starts in the Songs list (current search and sort), or null when the list is not sorted by a name. */
    class LetterIndex(val labels: List<String>, val start: IntArray, val count: IntArray, val total: Int)

    suspend fun songLetters(): LetterIndex? {
        val p = rawPrefs.value
        val key = SortKey.of(p.sortKey)
        if (key != SortKey.TITLE && key != SortKey.ARTIST && key != SortKey.ALBUM) return null
        val rows = withContext(Dispatchers.IO) { db.tracks().lettersRaw(songsLetterQuery(query.value, key)) }
        val byLetter = rows.associate { it.b to it.n }
        val order = listOf("#") + ('A'..'Z').map { it.toString() } + "~"
        val seq = if (p.sortAsc) order else order.reversed()      // a descending list starts with Z
        val start = IntArray(seq.size); val count = IntArray(seq.size)
        var acc = 0
        seq.forEachIndexed { i, l -> start[i] = acc; count[i] = byLetter[l] ?: 0; acc += count[i] }
        return LetterIndex(seq.map { if (it == "~") "…" else it }, start, count, acc)
    }

    fun setSort(key: SortKey, asc: Boolean) { update { it.copy(sortKey = key.name, sortAsc = asc) } }

    // ----- favourites / playlists / smart lists -----
    val favIds: StateFlow<Set<Long>> = db.stats().favIds().map { it.toSet() }.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())
    val playlists = db.playlists().all()
    fun toggleFav(id: Long) { viewModelScope.launch(Dispatchers.IO) { db.stats().toggleFav(id) } }
    fun toggleFavNow() { now?.let { toggleFav(it.mediaId) } }

    fun createPlaylist(name: String, ids: List<Long> = emptyList()) {
        val n = name.trim().ifEmpty { return }
        viewModelScope.launch(Dispatchers.IO) {
            val id = db.playlists().create(Playlist(name = n, createdAt = System.currentTimeMillis()))
            if (ids.isNotEmpty()) db.playlists().add(id, ids)
        }
    }
    fun addToPlaylist(playlistId: Long, ids: List<Long>) { viewModelScope.launch(Dispatchers.IO) { db.playlists().add(playlistId, ids) } }
    fun removeFromPlaylist(playlistId: Long, mediaId: Long) { viewModelScope.launch(Dispatchers.IO) { db.playlists().removeItem(playlistId, mediaId) } }
    fun renamePlaylist(id: Long, name: String) { val n = name.trim().ifEmpty { return }; viewModelScope.launch(Dispatchers.IO) { db.playlists().rename(id, n) } }
    fun deletePlaylist(id: Long) { viewModelScope.launch(Dispatchers.IO) { db.playlists().delete(id) } }
    fun reorderPlaylist(id: Long, orderedIds: List<Long>) { viewModelScope.launch(Dispatchers.IO) { db.playlists().reorder(id, orderedIds) } }

    /** Tracks of a smart list: "fav", "most", "recent" (played), "added". */
    suspend fun smartList(key: String): List<Track> = withContext(Dispatchers.IO) {
        when (key) {
            "fav" -> db.stats().favourites()
            "most" -> db.stats().mostPlayed()
            "recent" -> db.stats().recentlyPlayed()
            else -> db.tracks().recentlyAdded()
        }
    }
    suspend fun playlistTracks(id: Long): List<Track> = withContext(Dispatchers.IO) { db.playlists().tracks(id) }

    fun playNext(t: Track) { controller?.let { it.addMediaItem(it.currentMediaItemIndex + 1, t.toMediaItem()) } }
    fun addToQueue(t: Track) { controller?.addMediaItem(t.toMediaItem()) }

    /** Several songs right after the playing one, in the order they were picked. */
    fun playNextIds(ids: List<Long>) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val byId = withContext(Dispatchers.IO) { ids.chunked(500).flatMap { db.tracks().byIds(it) } }.associateBy { it.mediaId }
            val items = ids.mapNotNull { byId[it]?.toMediaItem() }
            controller?.let { c -> if (items.isNotEmpty()) c.addMediaItems(c.currentMediaItemIndex + 1, items) }
        }
    }

    // ----- tags (user labels with a colour; visible in Library once the UI is completed) -----
    val tags: StateFlow<List<Tag>> = db.tags().all().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    /** Song id -> its tags. Untagged songs are absent from the map. */
    val tagMap: StateFlow<Map<Long, List<Tag>>> = combine(db.tags().all(), db.tags().links()) { ts, ls ->
        val byId = ts.associateBy { it.id }
        ls.groupBy({ it.mediaId }, { byId[it.tagId] })
            .mapValues { e -> e.value.filterNotNull().sortedBy { it.name.lowercase() } }
            .filterValues { it.isNotEmpty() }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Create a tag (or reuse one with the same name) and associate it with the selected songs. */
    fun createTag(name: String, color: Int, ids: List<Long> = emptyList()) {
        val n = name.trim().take(24).ifEmpty { return }
        viewModelScope.launch(Dispatchers.IO) {
            val have = db.tags().allOnce().firstOrNull { it.name.equals(n, ignoreCase = true) }
            val id = have?.id ?: db.tags().create(Tag(name = n, color = color))
            ids.chunked(500).forEach { c -> db.tags().addLinks(c.map { TrackTag(it, id) }) }
        }
    }
    fun updateTag(t: Tag) {
        val n = t.name.trim().take(24).ifEmpty { return }
        viewModelScope.launch(Dispatchers.IO) { db.tags().update(t.copy(name = n)) }
    }
    fun deleteTag(id: Long) { viewModelScope.launch(Dispatchers.IO) { db.tags().delete(id) } }
    fun tagSongs(tagId: Long, ids: List<Long>, on: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            ids.chunked(500).forEach { c ->
                if (on) db.tags().addLinks(c.map { TrackTag(it, tagId) })
                else db.tags().removeLinks(tagId, c)
            }
        }
    }
    suspend fun tagTracks(tagId: Long): List<Track> = withContext(Dispatchers.IO) { db.tags().tracksWith(tagId) }
    val albums = db.tracks().albums()
    val artists = db.tracks().artists()
    val folders = db.tracks().folders()
    val rules = db.rules().flow()

    // ----- equalizer (applied instantly, saved a moment later) -----
    var eqGains by mutableStateOf(List(10) { 0f })
        private set
    var preamp by mutableFloatStateOf(0f)
        private set
    private var saveJob: Job? = null

    private var loadJob: Job? = null
    private var coverJob: Job? = null

    // ----- queue / editor / shake / engine info -----
    var upNext by mutableStateOf<List<QItem>>(emptyList())
        private set
    var editorOpen by mutableStateOf(false)
        private set
    var pendingNotificationAction by mutableStateOf<String?>(null)
        private set

    fun requestNotificationAction(action: String?) {
        if (action == PlaybackCmd.NOTIF_UP_NEXT || action == PlaybackCmd.NOTIF_DOWNLOAD_LYRICS || action == PlaybackCmd.NOTIF_EDIT_LYRICS) {
            pendingNotificationAction = action
        }
    }

    fun consumeNotificationAction() { pendingNotificationAction = null }
    var lyricsOpacity by mutableFloatStateOf(0.55f)
        private set
    var glassOpacity by mutableFloatStateOf(0.35f)   // Transparent Glass theme opacity (live while the slider moves)
        private set
    private var goJob: Job? = null
    var lyricsArtBlur by mutableFloatStateOf(0.6f)    // Lens Glass: blur of the cover behind expanded lyrics
        private set
    private var labJob: Job? = null
    var shakeTick by mutableIntStateOf(0)
        private set
    var lyricsShake by mutableIntStateOf(0)
        private set
    var engineInfo by mutableStateOf("")
        private set
    private var opJob: Job? = null

    var sleepLabel by mutableStateOf("")
        private set
    private var pendingUri: Uri? = null

    // ----- artwork fetcher + cache tools -----
    var artVersion by mutableIntStateOf(0)
        private set
    var artStatus by mutableStateOf("")
        private set
    var artFetching by mutableStateOf(false)
        private set
    var cacheText by mutableStateOf("")
        private set
    private var artJob: Job? = null

    private val classificationReady = CompletableDeferred<Unit>()

    /** Counts used by Home wait for the one-time genre/language backfill before reading cached columns. */
    suspend fun homeMusicCounts(): HomeMusicCounts = withContext(Dispatchers.IO) {
        classificationReady.await()
        HomeMusicCounts(db.tracks().englishLikeCount(), db.tracks().loveMatchedCount())
    }

    init {
        // One-time local backfill for libraries created before the cached language/genre columns existed.
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val marker = ctx.getSharedPreferences("khaas-library-classification", android.content.Context.MODE_PRIVATE)
                if (!marker.getBoolean("v6", false)) {
                    var afterId = Long.MIN_VALUE
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val batch = db.tracks().classificationBatch(afterId, 250)
                        if (batch.isEmpty()) break
                        val updates = batch.map { track ->
                            val normalized = GenreResolver.normalize(track.genre) ?: "other"
                            val language = LangDetect.fromTag(track.genre)
                                ?: LangDetect.detect("${track.title} ${track.artist} ${track.album} ${track.genre}")
                            TrackClassification(track.mediaId, normalized, language.name)
                        }
                        db.tracks().updateClassifications(updates)
                        afterId = batch.last().mediaId
                    }
                    marker.edit().putBoolean("v6", true).apply()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The next app start retries the idempotent backfill; playback remains available meanwhile.
            } finally {
                classificationReady.complete(Unit)
            }
        }
        viewModelScope.launch {
            store.applyFirstRunDefaults()                    // first: it only acts on an empty settings file
            launch { store.migrateKhaasPerformanceDefaults() }
            val p = store.flow.first(); eqGains = p.eqGains; preamp = p.preampDb; lyricsOpacity = p.lyricsOpacity; glassOpacity = p.glassOpacity; lyricsArtBlur = p.lyricsArtBlur
        }
        viewModelScope.launch { prefs.collect { art.setLite(it.lite); art.sidecarWanted = it.saveNextToMusic } }
        viewModelScope.launch {
            rawPrefs.map { it.lyricsCharacters }.distinctUntilChanged().collectLatest { enabled ->
                if (enabled) now?.let { n -> updateScene(n.mediaId, n.title, n.artist, lyricsText = currentSceneLyrics(n.mediaId), refreshOnline = stickOnline) }
            }
        }
        startPerfMonitor()
        // Connect to the playback service just after the first frame, so starting ExoPlayer does not compete with drawing the first screen.
        viewModelScope.launch {
            delay(120)
            val f = MediaController.Builder(ctx, SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))).buildAsync()
            f.addListener({ runCatching { controller = f.get().also { attach(it) } } }, ContextCompat.getMainExecutor(ctx))
        }
        viewModelScope.launch {
            var lastEngineText: String? = null
            var lastSinkInfo: String? = null
            var lastEngineError: String? = null
            while (true) {
                if (!AppState.foreground) {
                    // Suspend completely in the background; audio continues in PlaybackService.
                    AppState.foregroundFlow.first { it }
                    syncNow()
                    resumeLyricsWork()
                }
                val c = controller
                if (c != null) {
                    val position = c.currentPosition.coerceAtLeast(0L)
                    val duration = c.duration.coerceAtLeast(0L)
                    if (position != posMs) posMs = position
                    if (duration > 0L && duration != durMs) durMs = duration
                    SongProgress.note(c.currentMediaItem?.mediaId?.toLongOrNull() ?: -1L, position, duration)
                    publishPlayback(c)
                }
                if (c != null && loopA >= 0 && loopB > loopA && c.isPlaying && c.currentPosition >= loopB) seek(loopA)
                if (AppState.foreground) {
                    val at = PlaybackService.sleepAtMs
                    val label = when {
                        PlaybackService.sleepEndOfTrack -> "End of song"
                        at > 0 -> { val left = ((at - android.os.SystemClock.elapsedRealtime()) / 1000).coerceAtLeast(0); "%d:%02d".format(left / 60, left % 60) }
                        else -> ""
                    }
                    if (label != sleepLabel) sleepLabel = label
                    val engineText = PlaybackService.engineText
                    val sinkInfo = PlaybackService.sinkInfo
                    val engineError = PlaybackService.lastError
                    if (engineText != lastEngineText || sinkInfo != lastSinkInfo || engineError != lastEngineError) {
                        lastEngineText = engineText; lastSinkInfo = sinkInfo; lastEngineError = engineError
                        val info = buildString {
                            append(engineText)
                            if (sinkInfo.isNotBlank()) append("\nInto the audio output: ").append(sinkInfo)
                            engineError?.let { append("\nLast error: ").append(it) }
                        }
                        if (info != engineInfo) engineInfo = info
                    }
                }
                delay(if (c?.isPlaying == true && loopB > 0L) 60L else if (c?.isPlaying == true) 200L else 1000L)   // 5Hz while playing (the lyric lines already look 0.25 s ahead); 1Hz while paused
            }
        }
    }

    private fun attach(c: MediaController) {
        playing = c.isPlaying; shuffle = c.shuffleModeEnabled; repeat = c.repeatMode
        publishPlayback(c)
        c.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying; publishPlayback(c) }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                syncQueue(c); maybeRefill()
                if (mediaItem != null) {
                    posMs = 0L
                    SongProgress.note(mediaItem.mediaId.toLongOrNull() ?: -1L, c.currentPosition, c.duration)
                    publishPlayback(c)
                    loadNow(mediaItem)
                } else SongProgress.reset()
            }
            override fun onTimelineChanged(timeline: Timeline, reason: Int) { syncQueue(c) }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) { val d = c.duration; if (d > 0) durMs = d }
                if (state == Player.STATE_ENDED) {
                    SongProgress.note(c.currentMediaItem?.mediaId?.toLongOrNull() ?: -1L, c.duration, c.duration)
                }
                publishPlayback(c)
            }
            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) { shuffle = shuffleModeEnabled; syncQueue(c) }
            override fun onRepeatModeChanged(repeatMode: Int) { repeat = repeatMode }
            override fun onTracksChanged(tracks: Tracks) {
                val g = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected } ?: return
                curFormat = g.getTrackFormat(0)
                refreshQuality()
            }
        })
        syncQueue(c)
        c.currentMediaItem?.let { loadNow(it); posMs = c.currentPosition; if (c.duration > 0) durMs = c.duration }
        if (c.mediaItemCount == 0 && pendingUri == null) restoreQueue(c)
        pendingUri?.let { pendingUri = null; playExternal(it) }
    }

    /** After the app was killed: bring back the last queue, song and position (paused, so nothing starts by surprise). */
    private fun restoreQueue(c: MediaController) {
        val saved = QueueStore.load(ctx) ?: return
        val w = QueueWindow(saved.ids, saved.index)
        qWin = w
        viewModelScope.launch {
            val items = loadItems(w.initialRange.map { saved.ids[it] })
            if (qWin !== w || items.isEmpty() || c.mediaItemCount > 0) return@launch
            c.setMediaItems(items, w.startOffset.coerceIn(0, items.size - 1), saved.posMs); c.prepare()
        }
    }

    // ----- "Open with Khaas" -----
    fun playExternal(uri: Uri) {
        if (!UriGuard.allowExternal(uri, ctx)) { pendingUri = null; return }
        val c = controller
        if (c == null) { pendingUri = uri; return }
        viewModelScope.launch {
            val item = withContext(Dispatchers.IO) { externalItem(uri) }
            qWin = null; refillJob?.cancel()
            c.setMediaItems(listOf(item)); c.prepare(); c.play()
        }
    }

    private suspend fun externalItem(uri: Uri): MediaItem {
        val mediaId = if (uri.authority == "media") runCatching { android.content.ContentUris.parseId(uri) }.getOrNull() else null
        val known = mediaId?.let { db.tracks().byId(it) }
        if (known != null) return known.toMediaItem()
        var title: String? = null; var artist: String? = null; var album: String? = null
        val m = android.media.MediaMetadataRetriever()
        try {
            m.setDataSource(ctx, uri)
            title = m.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_TITLE)
            artist = m.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ARTIST)
            album = m.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ALBUM)
        } catch (e: Exception) { /* unreadable tags: fall back to the file name */ } finally { m.release() }
        val fallback = uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.') ?: "Unknown"
        // negative id: never collides with a library song
        val fake = -1L - (uri.toString().hashCode().toLong() and 0x7FFFFFFFL)
        return MediaItem.Builder().setMediaId(fake.toString()).setUri(uri)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(title ?: fallback).setArtist(artist ?: "").setAlbumTitle(album ?: "").build()).build()
    }

    /** Back/close pressed with "Exit completely" on: stop the music and let the service end. */
    // ----- listening insights (all from the private on-device log) -----
    data class Insights(
        val totalMs: Long, val songs: Int, val perDay: List<DayTotal>, val topSongs: List<ListenRow>,
        val topArtists: List<ListenRow>, val topGenres: List<ListenRow>, val todayMs: Long, val streak: Int, val allMs: Long
    )

    /** [days] <= 0 means everything ever logged. */
    suspend fun insights(days: Int): Insights = withContext(Dispatchers.IO) {
        val today = java.time.LocalDate.now().toEpochDay()
        val from = if (days <= 0) 0L else today - days + 1
        val d = db.listen()
        val active = d.activeDays().toHashSet()
        var streak = 0
        var day = if (today in active) today else today - 1       // today not played yet does not break a streak
        while (day in active) { streak++; day-- }
        Insights(d.total(from), d.songCount(from), d.perDay(maxOf(from, today - 13)), d.topSongs(from), d.topArtists(from), d.topGenres(from),
            d.total(today), streak, d.total(0))
    }

    fun clearListening() { viewModelScope.launch(Dispatchers.IO) { db.listen().clear() } }

    fun exitApp() {
        controller?.pause()
        val c = controller
        if (c != null) {
            c.sendCustomCommand(SessionCommand(PlaybackCmd.EXIT, Bundle.EMPTY), Bundle.EMPTY)
        } else {
            ctx.stopService(android.content.Intent(ctx, PlaybackService::class.java))
        }
        (ctx.getSystemService(android.content.Context.NOTIFICATION_SERVICE) as android.app.NotificationManager).cancelAll()
        // The service flushes queued ASS writes before stopping; Android reclaims the process naturally.
    }

    // ----- sleep timer / speed -----
    /** minutes > 0, -1 = end of current song, 0 = cancel */
    fun setSleepTimer(minutes: Int) {
        controller?.sendCustomCommand(SessionCommand(PlaybackCmd.SLEEP, Bundle.EMPTY), Bundle().apply { putInt("min", minutes) })
        sleepLabel = when { minutes == -1 -> "End of song"; minutes > 0 -> "$minutes min"; else -> "" }
    }
    fun setSpeed(speed: Float, pitch: Float = rawPrefs.value.pitch) { update { it.copy(speed = speed, pitch = pitch) } }

    // ----- now playing: art + lyrics follow EVERY track change -----
    private fun loadNow(item: MediaItem) {
        val id = item.mediaId.toLongOrNull() ?: return
        alignJob?.cancel()
        autoAlignJob?.cancel()
        alignStatus = null
        lyricsPack = null
        lyricsSongKey = null
        LyricsHub.publishShown(id, null)
        clearLoop()
        // Give each track a stable opening story and let the small cameos reflect local time.
        SceneSeed.seed = SceneSeed.seedFor(id)
        sceneChoice = selectedSceneChoice(id)
        randomSceneForRun = StickKind.values().random()
        sceneVisible = sceneChoice != "NONE" && (sceneChoice != "AUTO" || sceneDefault != "NONE")
        SceneSeed.night = SceneSeed.isNight(java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY))
        val md = item.mediaMetadata
        val prev = now
        now = Now(id, md.title?.toString() ?: "Unknown", md.artist?.toString() ?: "", md.albumTitle?.toString() ?: "",
            null, prev?.bg, prev?.accent ?: DefaultAccent, prev?.format ?: "", LyricsUi.Loading)
        loadJob?.cancel()
        coverJob?.cancel()
        curFormat = null; avgKbps = 0; probedBits = 0; probedRate = 0
        loadJob = viewModelScope.launch {
            val t = withContext(Dispatchers.IO) { db.tracks().byId(id) }
            launch { probeQuality(id, t?.durationMs ?: 0L) }
            val n = now ?: return@launch
            launch { updateScene(id, t?.title ?: n.title, t?.artist ?: n.artist) }
            // Lyrics start as soon as track metadata is available; they no longer wait for cover-network work.
            launch { fetchLyrics(id, t, false) }
            val pf = prefs.value
            val px = if (pf.hiResArt) 1400 else if (pf.lite) 600 else 900
            val artist = t?.artist ?: n.artist
            val album = t?.album ?: n.album
            val title = t?.title ?: n.title
            val poolKey = art.coverPoolKey(artist, album, title)

            // Best-effort low-resolution hit paints immediately while full artwork is decoded off the UI thread.
            launch {
                val quick = art.thumb(id, artist, album, small = true)
                if (quick != null && now?.mediaId == id && now?.art == null) {
                    patch(id) { it.copy(art = quick, coverPoolKey = poolKey) }
                }
            }

            val localArt = art.local(id, px)
            if (localArt != null) {
                val localVisuals = localArt.takeIf { pf.artBlurBg || pf.dynamicColor }?.let { art.visuals(id, it, pf.artBlurBg, pf.dynamicColor) }
                patch(id) {
                    it.copy(
                        art = localArt,
                        bg = if (pf.artBlurBg) localVisuals?.background else null,
                        accent = if (pf.dynamicColor) localVisuals?.accent ?: DefaultAccent else DefaultAccent,
                        artChoices = listOf(localArt), artIndex = 0, coverPoolKey = poolKey
                    )
                }
            }

            // Online pool lookup/download is deliberately detached from initial track presentation.
            if (pf.onlineArt) {
                coverJob = viewModelScope.launch {
                    if (!AppState.foreground) AppState.foregroundFlow.first { it }
                    if (now?.mediaId != id) return@launch
                    val choices = art.coverChoices(artist, album, title, px, localArt)
                    if (now?.mediaId != id) return@launch
                    val selected = art.selectedCoverIndex(poolKey, choices)
                    val bmp = choices.getOrNull(selected) ?: localArt
                    if (bmp != null && localArt == null) art.embedCoverDebounced(id, bmp)
                    val visuals = bmp?.takeIf { pf.artBlurBg || pf.dynamicColor }?.let { art.visuals(id, it, pf.artBlurBg, pf.dynamicColor) }
                    val bg = if (!pf.artBlurBg) null else visuals?.background
                    val accent = if (!pf.dynamicColor) DefaultAccent else visuals?.accent ?: DefaultAccent
                    patch(id) { it.copy(art = bmp ?: it.art, bg = bg, accent = accent, artChoices = choices, artIndex = selected, coverPoolKey = poolKey) }
                }
            } else {
                val choices = listOfNotNull(localArt)
                patch(id) { it.copy(artChoices = choices, artIndex = 0, coverPoolKey = poolKey) }
            }
        }
        preloadJob?.cancel()                              // obsolete work from the previous track
        if (prefs.value.artPreload) preloadJob = viewModelScope.launch { preloadNeighbours() }
    }

    /** Move through the saved alternatives for the current album; the final choice is embedded after a debounce. */
    fun cycleCover(direction: Int = 1) {
        val current = now ?: return
        val choices = current.artChoices
        if (choices.size < 2) return
        val next = ((current.artIndex + direction) % choices.size + choices.size) % choices.size
        val bitmap = choices[next]
        art.selectCoverIndex(current.coverPoolKey, next, choices)
        patch(current.mediaId) { it.copy(art = bitmap, artIndex = next) }
        art.embedCoverDebounced(current.mediaId, bitmap)
        viewModelScope.launch {
            val pf = prefs.value
            val visual = if (pf.artBlurBg || pf.dynamicColor) art.visuals(current.mediaId, bitmap, pf.artBlurBg, pf.dynamicColor) else null
            if (now?.mediaId != current.mediaId || now?.artIndex != next) return@launch
            patch(current.mediaId) {
                it.copy(
                    bg = if (pf.artBlurBg) visual?.background else null,
                    accent = if (pf.dynamicColor) visual?.accent ?: DefaultAccent else DefaultAccent
                )
            }
        }
    }

    private suspend fun refreshCurrentCoverPool() {
        val current = now ?: return
        val pf = prefs.value
        if (!pf.onlineArt) return
        val track = withContext(Dispatchers.IO) { db.tracks().byId(current.mediaId) }
        val artist = track?.artist ?: current.artist
        val album = track?.album ?: current.album
        val title = track?.title ?: current.title
        val px = if (pf.hiResArt) 1400 else if (pf.lite) 600 else 900
        val local = art.local(current.mediaId, px)
        val choices = art.coverChoices(artist, album, title, px, local)
        if (now?.mediaId != current.mediaId) return
        val key = art.coverPoolKey(artist, album, title)
        val index = art.selectedCoverIndex(key, choices)
        val bitmap = choices.getOrNull(index) ?: local
        val visual = bitmap?.takeIf { pf.artBlurBg || pf.dynamicColor }?.let { art.visuals(current.mediaId, it, pf.artBlurBg, pf.dynamicColor) }
        patch(current.mediaId) {
            it.copy(
                art = bitmap, artChoices = choices, artIndex = index, coverPoolKey = key,
                bg = if (pf.artBlurBg) visual?.background else null,
                accent = if (pf.dynamicColor) visual?.accent ?: DefaultAccent else DefaultAccent
            )
        }
    }

    private var preloadJob: Job? = null
    /** Warms thumbnails for the next few queue items only (never the whole library). */
    private suspend fun preloadNeighbours() {
        val c = controller ?: return
        val from = c.currentMediaItemIndex
        val ids = (from + 1..minOf(from + 4, c.mediaItemCount - 1)).mapNotNull { runCatching { c.getMediaItemAt(it).mediaId.toLongOrNull() }.getOrNull() }
        art.preload(ids)
    }

    private inline fun patch(id: Long, f: (Now) -> Now) { val n = now; if (n != null && n.mediaId == id) now = f(n) }

    // ----- lyrics: keep the embedded / LRC / ELRC variants separate for the player panel -----
    // ----- stickman scenes: the genre decides which little animation plays in the player -----
    private val sceneFile = ctx.getSharedPreferences("stickmen", android.content.Context.MODE_PRIVATE)
    var stickOn by mutableStateOf(sceneFile.getBoolean("on", true)); private set
    var stickOnline by mutableStateOf(sceneFile.getBoolean("online", true)); private set
    var stickKind by mutableStateOf(StickKind.CHILL); private set
    var sceneVisible by mutableStateOf(true); private set
    var sceneDefault by mutableStateOf(sceneFile.getString("default", "AUTO") ?: "AUTO"); private set
    var sceneChoice by mutableStateOf("AUTO"); private set
    private var randomSceneForRun: StickKind = StickKind.values().random()
    private var automaticSceneKind: StickKind = StickKind.CHILL

    private fun selectedSceneChoice(id: Long): String =
        sceneFile.getString("choice_$id", "AUTO")?.takeIf { it == "AUTO" || it == "NONE" || it == "RANDOM" || StickKind.values().any { k -> k.name == it } } ?: "AUTO"

    fun sceneChoiceFor(id: Long): String = selectedSceneChoice(id)

    fun setSceneChoice(id: Long, choice: String) {
        val valid = choice.takeIf { it in setOf("AUTO", "NONE", "RANDOM") || StickKind.values().any { k -> k.name == it } } ?: "AUTO"
        sceneFile.edit().putString("choice_$id", valid).apply()
        if (now?.mediaId == id) {
            sceneChoice = valid
            randomSceneForRun = StickKind.values().random()
            applySceneChoice(id, automaticSceneKind)
        }
    }

    fun updateSceneDefault(choice: String) {
        val valid = choice.takeIf { it in setOf("AUTO", "NONE", "RANDOM") || StickKind.values().any { k -> k.name == it } } ?: "AUTO"
        sceneDefault = valid
        sceneFile.edit().putString("default", valid).apply()
        now?.let { n ->
            if (sceneChoice == "AUTO") {
                randomSceneForRun = StickKind.values().random()
                applySceneChoice(n.mediaId, automaticSceneKind)
            }
        }
    }

    private fun applySceneChoice(id: Long, automatic: StickKind) {
        val choice = if (sceneChoice == "AUTO") sceneDefault else sceneChoice
        sceneVisible = choice != "NONE"
        stickKind = when (choice) {
            "RANDOM" -> randomSceneForRun
            "NONE" -> automatic
            "AUTO" -> automatic
            else -> StickKind.values().firstOrNull { it.name == choice } ?: automatic
        }
    }

    private fun currentSceneLyrics(id: Long): String =
        (now?.takeIf { it.mediaId == id }?.lyrics as? LyricsUi.Ready)?.lyrics?.lines
            ?.asSequence()?.map { it.text }?.filter { it.isNotBlank() }?.joinToString(" ")?.take(16_000).orEmpty()

    private fun inferSceneLanguage(
        track: Track?, genre: String, title: String, artist: String, lyrics: String,
        resolvedHint: SongLang = SongLang.UNKNOWN
    ): SongLang {
        val tagged = LangDetect.fromTag(track?.genre.orEmpty())
            ?: LangDetect.fromTag(track?.folder.orEmpty())
            ?: LangDetect.fromTag(track?.album.orEmpty())
            ?: LangDetect.fromTag(genre)
        if (tagged != null) return tagged
        if (resolvedHint != SongLang.UNKNOWN) return resolvedHint
        return LangDetect.detect("$title $artist ${track?.album.orEmpty()} ${track?.folder.orEmpty()}", lyrics)
    }

    fun updateStickOn(v: Boolean) {
        stickOn = v
        sceneFile.edit().putBoolean("on", v).apply()
        if (v) now?.let { n -> viewModelScope.launch {
            updateScene(n.mediaId, n.title, n.artist, lyricsText = currentSceneLyrics(n.mediaId), refreshOnline = stickOnline)
        } }
    }

    fun updateStickOnline(v: Boolean) {
        stickOnline = v
        sceneFile.edit().putBoolean("online", v).apply()
        if (v && (stickOn || rawPrefs.value.lyricsCharacters)) now?.let { n -> viewModelScope.launch {
            updateScene(n.mediaId, n.title, n.artist, lyricsText = currentSceneLyrics(n.mediaId), refreshOnline = true)
        } }
    }

    private suspend fun updateScene(
        id: Long,
        title: String,
        artist: String,
        lyricsText: String = "",
        refreshOnline: Boolean = false
    ) {
        if (!stickOn && !rawPrefs.value.lyricsCharacters) return
        val track = withContext(Dispatchers.IO) { db.tracks().byId(id) }
        val cached = if (refreshOnline) null else sceneFile.getString("g2_$id", null)
        val cachedLanguage = sceneFile.getString("l1_$id", null)
            ?.let { runCatching { SongLang.valueOf(it) }.getOrNull() }
            ?: SongLang.UNKNOWN
        if (!cached.isNullOrBlank()) {
            val language = inferSceneLanguage(track, cached, title, artist, lyricsText, cachedLanguage)
            if (now?.mediaId == id) {
                val automatic = stickKindFor(
                    cached, title, artist, track?.album.orEmpty(), track?.folder.orEmpty(),
                    lyricsText, language, id
                )
                automaticSceneKind = automatic
                applySceneChoice(id, automatic)
            }
            return
        }

        val resolved = withContext(Dispatchers.IO) {
            GenreResolver.resolve(ctx, http, track ?: Track(id, "", title, artist, "", 0L, 0L, 0, "", "", true), allowOnline = stickOnline)
        }
        val language = inferSceneLanguage(track, resolved.genre, title, artist, lyricsText, resolved.language)
        sceneFile.edit()
            .putString("g2_$id", resolved.genre)
            .putString("l1_$id", language.name)
            .apply()
        if (track != null && (track.genre != resolved.genre || track.normalizedGenre != (GenreResolver.normalize(resolved.genre) ?: "other") || track.language != language.name)) {
            withContext(Dispatchers.IO) {
                db.tracks().updateGenre(id, resolved.genre, GenreResolver.normalize(resolved.genre) ?: "other", language.name)
            }
        }
        if (now?.mediaId == id) {
            val automatic = stickKindFor(
                resolved.genre, title, artist, track?.album.orEmpty(), track?.folder.orEmpty(),
                lyricsText, language, id
            )
            automaticSceneKind = automatic
            applySceneChoice(id, automatic)
        }
    }

    // ----- multi-source genre library -----
    val genres = db.tracks().genres().map { rows ->
        rows.groupBy { GenreResolver.normalize(it.name) ?: "other" }
            .map { (name, group) -> GenreBucket(name, group.first().rep, group.sumOf { it.n }) }
            .sortedBy { it.name.lowercase(Locale.ROOT) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    var genreScanRunning by mutableStateOf(false)
        private set
    var genreScanStatus by mutableStateOf("")
        private set

    suspend fun genreTracks(name: String): List<Track> = withContext(Dispatchers.IO) {
        classificationReady.await()
        db.tracks().byGenre(name)
    }

    fun improveGenres() {
        if (genreScanRunning) return
        genreScanRunning = true
        genreScanStatus = "Checking local tags and online sources…"
        viewModelScope.launch {
            val all = withContext(Dispatchers.IO) { db.tracks().allSongs() }
            val done = java.util.concurrent.atomic.AtomicInteger(0)
            all.chunked(4).forEach { batch ->
                kotlinx.coroutines.coroutineScope {
                    batch.map { track ->
                        async(Dispatchers.IO) {
                            val r = GenreResolver.resolve(ctx, http, track, allowOnline = true)
                            val normalized = GenreResolver.normalize(r.genre) ?: "other"
                            if (track.genre != r.genre || track.normalizedGenre != normalized || track.language != r.language.name) {
                                db.tracks().updateGenre(track.mediaId, r.genre, normalized, r.language.name)
                            }
                            // Drop any result cached before the genre scan so the next play uses the new tag.
                            sceneFile.edit().remove("g2_${track.mediaId}")
                                .putString("l1_${track.mediaId}", r.language.name)
                                .apply()
                            done.incrementAndGet()
                        }
                    }.awaitAll()
                }
                genreScanStatus = "Checked ${done.get()} / ${all.size} songs"
            }
            // Refresh the scene immediately when the song currently playing was reclassified.
            now?.let { n -> updateScene(n.mediaId, n.title, n.artist, lyricsText = currentSceneLyrics(n.mediaId)) }
            genreScanStatus = "Genre library updated — ${done.get()} songs checked across local tags, Deezer, Apple/iTunes and MusicBrainz."
            genreScanRunning = false
        }
    }

    var lyricsNote by mutableStateOf<String?>(null)
    /** Keep provider/source lyrics separate from derived ASS/Whisper presentation data. */
    private var lyricsPack: LyricsPack? = null
    private var lyricsPublishJob: Job? = null
    private var lyricsSongKey: SongKey? = null
    private val lyricsPickPrefs = ctx.getSharedPreferences("lyrics_pick", android.content.Context.MODE_PRIVATE)

    private fun selectedLyricsKind(id: Long): LyricsKind? =
        lyricsPickPrefs.getString(id.toString(), null)?.let { saved ->
            LyricsKind.entries.firstOrNull { it.name == saved }
        }

    /** Name of the online source the user picked for this song ("X:Kugou"), if any. */
    private fun selectedExtra(id: Long): String? =
        lyricsPickPrefs.getString(id.toString(), null)?.takeIf { it.startsWith("X:") }?.removePrefix("X:")

    // ----- sync nudge (per song) and translation below the lyrics -----
    private val translator = LyricsTranslator(http)
    private val trCache = HashMap<String, List<String?>>()
    private val trBusy = HashSet<String>()
    private val trFailed = HashSet<String>()

    /** Lyrics shown this many ms earlier (+) or later (-) than their stamps, for this song only. */
    var lyricsOffsetMs by mutableStateOf(0L); private set
    var translateOn by mutableStateOf(lyricsPickPrefs.getBoolean("tr_on", true)); private set
    /** AUTO | EN | HI | HINGLISH */
    var translateTo by mutableStateOf(lyricsPickPrefs.getString("tr_to", "AUTO") ?: "AUTO"); private set

    private fun republishLyrics() {
        val n = now ?: return
        lyricsPack?.let { publishLyrics(n.mediaId, it, null) }
    }

    fun nudgeLyrics(deltaMs: Long) {
        val n = now ?: return
        val next = if (deltaMs == 0L) 0L else (lyricsPickPrefs.getLong("off_${n.mediaId}", 0L) + deltaMs).coerceIn(-10_000L, 10_000L)
        lyricsPickPrefs.edit().putLong("off_${n.mediaId}", next).apply()
        republishLyrics()
    }

    fun updateTranslateOn(on: Boolean) {
        translateOn = on
        lyricsPickPrefs.edit().putBoolean("tr_on", on).apply()
        republishLyrics()
    }

    fun updateTranslateTo(choice: String) {
        translateTo = choice.takeIf { it in setOf("AUTO", "EN", "HI", "HINGLISH") } ?: "AUTO"
        lyricsPickPrefs.edit().putString("tr_to", translateTo).apply()
        republishLyrics()
    }

    private fun trKey(id: Long, l: Lyrics): String =
        "${id}_${l.lines.joinToString("\n") { it.text }.hashCode().toUInt().toString(16)}_$translateTo"

    /** Translates the shown lyrics once (cached on disk) and shows the result below each line. */
    private fun requestTranslation(id: Long, l: Lyrics) {
        if (!translateOn || !AppState.foreground) return          // nothing is translated while nobody can see it
        val key = trKey(id, l)
        if (trCache.containsKey(key) || key in trBusy || key in trFailed) return
        val texts = l.lines.map { it.text }
        if (texts.none { it.isNotBlank() }) return
        trBusy += key
        viewModelScope.launch {
            var result: List<String?>? = withContext(Dispatchers.IO) { lyricsRepo.readTranslation(key) }
            if (result == null) {
                patch(id) { n -> (n.lyrics as? LyricsUi.Ready)?.let { r -> n.copy(lyrics = LyricsUi.Ready(r.options, "Translating…")) } ?: n }
                result = try {
                    val tr = translator.translate(texts, translateTo) ?: emptyList()      // empty = nothing to translate
                    withContext(Dispatchers.IO) { lyricsRepo.writeTranslation(key, tr) }
                    tr
                } catch (_: Exception) { null }
            }
            trBusy -= key
            if (result != null) trCache[key] = result else {
                trFailed += key
                if (now?.mediaId == id) lyricsNote = "Couldn't translate these lyrics. Check your internet connection."
            }
            if (now?.mediaId == id) lyricsPack?.let { publishLyrics(id, it, null) }
        }
    }

    // loudness envelope of the current song: snaps estimated word times to real gaps in the singing (one song at a time)
    private var alignEnv: AudioEnvelope? = null
    private var alignEnvId = Long.MIN_VALUE
    private var alignBusy = Long.MIN_VALUE
    private var alignFailed = Long.MIN_VALUE

    private fun requestAlignEnvelope(id: Long) {
        val dur = durMs
        if (id < 0L || dur <= 0L || alignBusy == id || alignFailed == id || prefs.value.powerSaver) return
        alignBusy = id
        viewModelScope.launch {
            val env = try {
                withContext(Dispatchers.IO) {
                    EnvelopeRepo.peek(ctx, id, dur)
                        ?: db.tracks().byId(id)?.uri?.let { u -> EnvelopeRepo.get(ctx, id, u, dur) }
                }
            } catch (_: Exception) { null }
            if (alignBusy == id) alignBusy = Long.MIN_VALUE
            if (env == null) { alignFailed = id; return@launch }
            alignEnv = env; alignEnvId = id
            if (now?.mediaId == id) lyricsPack?.let { publishLyrics(id, it, (now?.lyrics as? LyricsUi.Ready)?.busy) }
        }
    }

    private fun publishLyrics(id: Long, rawPack: LyricsPack, busy: String?) {
        if (now?.mediaId != id) return
        // Keep the provider pack as the source of truth. Resolve cached ASS and run word
        // alignment away from Main; only the small final UI publication returns to Main.
        lyricsPack = rawPack
        val current = now ?: return
        val key = lyricsSongKey?.takeIf { it.id == id }
            ?: SongKey(id, current.title, current.artist, durMs)
        val duration = durMs
        val allowWhisper = !prefs.value.powerSaver
        val env = alignEnv?.takeIf { alignEnvId == id }

        lyricsPublishJob?.cancel()
        lyricsPublishJob = viewModelScope.launch {
            // Resolver performs cache/file reads and ASS parsing. Keep it off the UI thread.
            val resolved = withContext(Dispatchers.IO) {
                LyricsHub.resolver(ctx).resolve(
                    rawPack,
                    key,
                    whisperAllowed = allowWhisper,
                    onlineChecked = busy != "Searching online…"
                )
            }
            // Estimated word timing uses CPU-heavy alignment; never run it on Main.
            val pack = withContext(Dispatchers.Default) {
                lyricsRepo.withGuess(resolved.pack, duration, env)
            }
            if (now?.mediaId != id) return@launch

            maybeAutoAlign(id, rawPack, resolved, busy)
            if (env == null && pack.variants[LyricsKind.ELRC]?.isGuess() == true) requestAlignEnvelope(id)

            val selected = selectedLyricsKind(id)
            val extraName = selectedExtra(id)
            val onlineFirst = prefs.value.lyricsSource == "ONLINE_FIRST"
            val offset = lyricsPickPrefs.getLong("off_$id", 0L)
            lyricsOffsetMs = offset
            val translate = translateOn
            fun prep(l: Lyrics): Lyrics {
                var r = l.withOffset(offset)
                if (translate) {
                    r = r.keepReadableTr()
                    trCache[trKey(id, l)]?.takeIf { it.isNotEmpty() }?.let { r = r.withTranslations(it) }
                }
                return r
            }

            var extraIdx = extraName?.let { n -> pack.extras.indexOfFirst { it.source == n } } ?: -1
            var kindPick = LyricsOptions.choose(pack.variants, selected, pack.edited, onlineFirst)
            // "online first" and the user has not chosen: the best synced online result wins,
            // unless genuine word sync is already available locally.
            val localWord = pack.variants[LyricsKind.ELRC]?.let {
                it.wordSynced && !it.isGuess() && !it.isOnline()
            } == true
            if (extraIdx < 0 && onlineFirst && selected == null && pack.edited == null && !localWord) {
                LyricsOptions.bestOnline(pack.variants, pack.extras)?.let { pick ->
                    val k = pick.kind
                    if (k != null) kindPick = k else extraIdx = pick.extraIndex
                }
            }
            if (extraIdx < 0 && kindPick == null && pack.extras.isNotEmpty()) extraIdx = 0
            val kind = kindPick

            // Only the lyric on screen gets its offset / translation applied; other variants
            // are transformed only when picked.
            val variants: Map<LyricsKind, Lyrics> =
                if (extraIdx < 0 && kind != null) {
                    pack.variants + (kind to prep(pack.variants.getValue(kind)))
                } else pack.variants
            val extras = pack.extras.mapIndexed { i, lyric -> if (i == extraIdx) prep(lyric) else lyric }
            val ui: LyricsUi = when {
                extraIdx >= 0 -> LyricsUi.Ready(LyricsOptions(variants, kind ?: LyricsKind.LRC, true, extras, extraIdx), busy)
                kind != null -> LyricsUi.Ready(LyricsOptions(variants, kind, selected == kind, extras), busy)
                busy != null -> LyricsUi.Loading
                pack.err != null -> LyricsUi.Err(pack.err)
                else -> LyricsUi.None
            }
            patch(id) { it.copy(lyrics = ui) }

            // Publish one preferred timeline for Reels and Stems: genuine word timing first,
            // then genuine line-synced timing, never guessed boundaries.
            val sharedWord = pack.variants[LyricsKind.ELRC]?.takeIf {
                it.synced && it.wordSynced && !it.isGuess()
            } ?: pack.extras.firstOrNull { it.synced && it.wordSynced && !it.isGuess() }
                ?: pack.variants.values.firstOrNull { it.synced && it.wordSynced && !it.isGuess() }
            val sharedFallback = pack.variants[LyricsKind.LRC]?.takeIf { it.synced && !it.isGuess() }
                ?: pack.variants[LyricsKind.EMBEDDED]?.takeIf { it.synced && !it.isGuess() }
                ?: pack.extras.firstOrNull { it.synced && !it.isGuess() }
                ?: (ui as? LyricsUi.Ready)?.lyrics?.takeIf { it.synced && !it.isGuess() }
            LyricsHub.publishShown(id, (sharedWord ?: sharedFallback)?.let(::prep), key)

            val shownOriginal: Lyrics? = when {
                extraIdx >= 0 -> pack.extras.getOrNull(extraIdx)
                kind != null -> pack.variants[kind]
                else -> null
            }
            if (shownOriginal != null && busy == null) requestTranslation(id, shownOriginal)

            val lyricText = (ui as? LyricsUi.Ready)?.lyrics?.lines
                ?.asSequence()?.map { it.text }?.filter { it.isNotBlank() }
                ?.joinToString(" ")?.take(16_000).orEmpty()
            // Scene preparation is asynchronous and depends only on lyric text, not sync nudges.
            val sceneKey = "$id:${lyricText.hashCode()}"
            if (lyricText.isNotBlank() && (stickOn || rawPrefs.value.lyricsCharacters) && sceneKey != lastSceneKey) {
                lastSceneKey = sceneKey
                val latest = now?.takeIf { it.mediaId == id }
                if (latest != null) viewModelScope.launch {
                    updateScene(id, latest.title, latest.artist, lyricsText = lyricText)
                }
            }
        }
    }

    private var lastSceneKey = ""

    private suspend fun trackInfo(n: Now): TrackInfo {
        val track = withContext(Dispatchers.IO) { db.tracks().byId(n.mediaId) }
        return TrackInfo(n.mediaId, audioUri(n.mediaId), track?.title ?: n.title, track?.artist ?: n.artist,
            track?.album ?: n.album, track?.durationMs ?: durMs)
    }

    private suspend fun fetchLyrics(id: Long, track: Track?, force: Boolean) {
        val current = now?.takeIf { it.mediaId == id } ?: return
        patch(id) { it.copy(lyrics = LyricsUi.Loading) }
        val info = TrackInfo(id, audioUri(id), track?.title ?: current.title, track?.artist ?: current.artist,
            track?.album ?: current.album, track?.durationMs ?: durMs)
        lyricsSongKey = SongKey(info.mediaId, info.title, info.artist, info.durMs)
        val pref = prefs.value
        val local = lyricsRepo.loadLocal(pref, info)
        val auto = wantsAutoFetch(local, pref, id, force)
        val nothing = local.variants.isEmpty() && local.extras.isEmpty()
        publishLyrics(id, local, if (auto && nothing) "Searching online…" else null)
        if (nothing && !auto) lyricsShake++
        if (auto) autoFetch(id, info, local)
    }

    /**
     * Online lookups happen on their own only when they can help: no synced lyrics yet, or "online first" and no online sync
     * cached yet. Only while the app is on screen, never for edited lyrics, and (after a miss) at most once every 3 days.
     */
    private fun wantsAutoFetch(pack: LyricsPack, p: Prefs, id: Long, force: Boolean = false): Boolean {
        if (!p.onlineLyrics || p.lyricsSource == "EMBEDDED_ONLY" || !AppState.foreground || pack.edited != null) return false
        val all = pack.variants.values + pack.extras
        if (all.any { it.wordSynced && !it.isGuess() }) return false                       // real word sync is already here
        if (all.any { it.synced && !it.isGuess() && it.isOnline() }) return false          // an online sync is already cached
        val localSynced = all.any { it.synced && !it.isGuess() }
        if (localSynced && p.lyricsSource != "ONLINE_FIRST") return false
        if (force) return true
        return System.currentTimeMillis() - lyricsPickPrefs.getLong("tried_$id", 0L) > 3L * 24 * 3600 * 1000
    }

    private suspend fun autoFetch(id: Long, info: TrackInfo, base: LyricsPack) {
        lyricsPickPrefs.edit().putLong("tried_$id", System.currentTimeMillis()).apply()
        val res = try { lyricsRepo.fetchOnline(prefs.value, info) } catch (_: Exception) { null }
        if (res == null || res.results.isEmpty()) {
            if (res == null || res.networkFailed) lyricsPickPrefs.edit().remove("tried_$id").apply()   // offline: try again next time
            if (now?.mediaId == id) {
                val cur = lyricsPack ?: base
                publishLyrics(id, cur, null)
                if (cur.variants.isEmpty() && cur.extras.isEmpty()) lyricsShake++
            }
            return
        }
        if (now?.mediaId != id) return                      // the results are cached on disk and merged when this song plays again
        val merged = lyricsRepo.mergeOnline(lyricsPack ?: base, res.results, info.durMs, prefs.value.lyricsSource == "ONLINE_FIRST")
        publishLyrics(id, merged, null)
        val best = res.results.first()
        val saved = runCatching { lyricsRepo.saveElrcNextToMusic(prefs.value, info, res.results) }.getOrNull()
        if (best.synced) lyricsNote = "Synced lyrics found online: ${best.source}" + (saved?.let { ". Saved $it next to the song." } ?: "")
    }

    /** Back on screen after the app was in the background: finish what was skipped there (translation, online lookup). */
    private fun resumeLyricsWork() {
        val n = now ?: return
        val pack = lyricsPack ?: return
        republishLyrics()
        if (wantsAutoFetch(pack, prefs.value, n.mediaId)) viewModelScope.launch { autoFetch(n.mediaId, trackInfo(n), pack) }
    }

    fun retryLyrics() {
        val current = now ?: return
        viewModelScope.launch {
            fetchLyrics(current.mediaId, withContext(Dispatchers.IO) { db.tracks().byId(current.mediaId) }, true)
        }
    }

    /**
     * Only runs when the user taps "Fetch online". Asks every source at once, keeps every local variant, and shows the best
     * result: word-synced first, then line-synced, plain text last. The other sources stay pickable in the panel.
     */
    fun searchOnlineLyrics() {
        val current = now ?: return
        viewModelScope.launch {
            val before = lyricsPack ?: LyricsPack(emptyMap())
            publishLyrics(current.mediaId, before, "Searching online…")
            val info = trackInfo(current)
            val res = try {
                lyricsRepo.fetchOnline(prefs.value, info)
            } catch (_: Exception) { null }
            if (res == null || res.results.isEmpty()) {
                publishLyrics(current.mediaId, before, null)
                lyricsNote = if (res?.networkFailed == true) "Can't reach the lyrics services. Check your internet connection."
                else "No lyrics were found online for this song."
                return@launch
            }
            val merged = lyricsRepo.mergeOnline(before, res.results, info.durMs, prefs.value.lyricsSource == "ONLINE_FIRST")
            val best = res.results.first()
            if (best.synced && merged.edited == null) {
                val slot = merged.variants.entries.firstOrNull { it.value === best }?.key
                lyricsPickPrefs.edit().putString(current.mediaId.toString(), slot?.name ?: "X:${best.source}").apply()
            }
            translatorReset(current.mediaId)
            publishLyrics(current.mediaId, merged, null)
            val names = res.results.joinToString(", ") { it.source }
            val saved = runCatching { lyricsRepo.saveElrcNextToMusic(prefs.value, info, res.results) }.getOrNull()
            lyricsNote = if (best.synced) "Found synced lyrics: $names. Tap a source above to switch." + (saved?.let { " Saved $it next to the song." } ?: "")
            else "Only plain text found: $names."
        }
    }

    private fun translatorReset(@Suppress("UNUSED_PARAMETER") id: Long) { trFailed.clear() }

    /** Select one of the lyric variants that exists for this song. */
    fun pickLyrics(kind: LyricsKind) {
        val current = now ?: return
        val id = current.mediaId
        val pack = lyricsPack ?: return
        if (kind in pack.variants) {
            lyricsPickPrefs.edit().putString(id.toString(), kind.name).apply()
            publishLyrics(id, pack, (current.lyrics as? LyricsUi.Ready)?.busy)
        }
    }

    /** Show one of the online sources (LRCLIB, Kugou, NetEase, ...) in the lyrics panel. */
    fun pickExtra(source: String) {
        val current = now ?: return
        val id = current.mediaId
        val pack = lyricsPack ?: return
        if (pack.extras.any { it.source == source }) {
            lyricsPickPrefs.edit().putString(id.toString(), "X:$source").apply()
            publishLyrics(id, pack, (current.lyrics as? LyricsUi.Ready)?.busy)
        }
    }

    /** Writes (or, when [text] is blank, removes) the lyrics inside the music file itself. Returns a message for the user. */
    private suspend fun embedLyrics(id: Long, text: String): String = withContext(Dispatchers.IO) {
        if (!android.os.Environment.isExternalStorageManager()) {
            runCatching {
                ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    android.net.Uri.parse("package:${ctx.packageName}")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            return@withContext "Allow \"All files access\" so Khaas can write lyrics into the music file, then save again."
        }
        val file = Sidecar.audioFile(ctx, id) ?: return@withContext "Couldn't find the music file on the phone."
        when (val r = TagWriter.writeLyrics(file, text)) {
            is TagWriter.Result.Ok -> {
                android.media.MediaScannerConnection.scanFile(ctx, arrayOf(file.absolutePath), null, null)
                if (text.isBlank()) "Lyrics removed from the music file." else "Lyrics saved inside the music file."
            }
            is TagWriter.Result.Fail -> r.reason
        }
    }

    private var curFormat: Format? = null
    private var avgKbps = 0
    private var probedBits = 0
    private var probedRate = 0

    /** Combines what the decoder reports (codec, rate, bit depth) with the file's real average bitrate. */
    private fun refreshQuality() {
        val f = curFormat ?: return
        val q = qualityOf(f, avgKbps, probedBits, probedRate)
        now = now?.copy(format = formatLabel(f), quality = q)
    }

    private fun qualityOf(f: Format, kbps: Int, bits: Int, rate: Int): Quality {
        val m = f.sampleMimeType ?: ""
        val codec = when {
            "flac" in m -> "FLAC"; "mpeg" in m -> "MP3"; "opus" in m -> "OPUS"; "vorbis" in m -> "VORBIS"; "alac" in m -> "ALAC"
            "mp4a" in m || "aac" in m -> "AAC"; "raw" in m || "wav" in m -> "WAV"; else -> m.substringAfter('/').uppercase()
        }
        val b = if (bits > 0) bits else when (f.pcmEncoding) { C.ENCODING_PCM_16BIT -> 16; C.ENCODING_PCM_24BIT -> 24; C.ENCODING_PCM_32BIT -> 32; C.ENCODING_PCM_FLOAT -> 32; else -> 0 }
        val lossy = codec in setOf("MP3", "AAC", "OPUS", "VORBIS")
        val rateHz = if (f.sampleRate > 0) f.sampleRate else rate
        val rate_kbps = if (lossy && f.bitrate > 0) f.bitrate / 1000 else kbps
        return Quality(codec, rateHz, if (lossy) 0 else b, rate_kbps)
    }

    /** File size and (for lossless files) the bit depth, read off the main thread. Cheap: one MediaStore row + one tag read. */
    private val qualityCache = ctx.getSharedPreferences("quality_cache", android.content.Context.MODE_PRIVATE)
    private suspend fun probeQuality(id: Long, durMs: Long) {
        val (size, bits, rate) = withContext(Dispatchers.IO) {
            var sz = 0L
            runCatching {
                ctx.contentResolver.query(audioUri(id), arrayOf(android.provider.MediaStore.Audio.Media.SIZE), null, null, null)?.use { c -> if (c.moveToFirst()) sz = c.getLong(0) }
            }
            val hit = qualityCache.getString("q$id", null)?.split(",")?.map { it.toLongOrNull() ?: -1L }
            if (hit != null && hit.size == 3 && sz > 0 && hit[0] == sz) return@withContext Triple(sz, hit[1].toInt(), hit[2].toInt())
            var b = 0; var r = 0
            runCatching {
                val m = android.media.MediaMetadataRetriever()
                try {
                    m.setDataSource(ctx, audioUri(id))
                    b = m.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_BITS_PER_SAMPLE)?.toIntOrNull() ?: 0
                    r = m.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)?.toIntOrNull() ?: 0
                } finally { m.release() }
            }
            if (sz > 0 && (b > 0 || r > 0)) qualityCache.edit().putString("q$id", "$sz,$b,$r").apply()   // keyed by file size: edits invalidate it
            Triple(sz, b, r)
        }
        if (now?.mediaId != id) return
        avgKbps = Quality.kbpsFrom(size, if (durMs > 0) durMs else this.durMs); probedBits = bits; probedRate = rate
        refreshQuality()
    }

    private fun formatLabel(f: Format): String {
        val m = f.sampleMimeType ?: ""
        val codec = when {
            "flac" in m -> "FLAC"
            "mpeg" in m -> "MP3"
            "opus" in m -> "OPUS"
            "vorbis" in m -> "VORBIS"
            "alac" in m -> "ALAC"
            "mp4a" in m || "aac" in m -> "AAC"
            "raw" in m || "wav" in m -> "WAV"
            else -> m.substringAfter('/').uppercase()
        }
        val parts = ArrayList<String>()
        parts.add(codec)
        if (f.sampleRate > 0) parts.add(String.format(Locale.US, "%.1f", f.sampleRate / 1000.0).removeSuffix(".0") + " kHz")
        when (f.pcmEncoding) {
            C.ENCODING_PCM_16BIT -> parts.add("16-bit")
            C.ENCODING_PCM_24BIT -> parts.add("24-bit")
            C.ENCODING_PCM_32BIT -> parts.add("32-bit")
            C.ENCODING_PCM_FLOAT -> parts.add("32-bit float")
        }
        if (f.bitrate > 0 && codec in setOf("MP3", "AAC", "OPUS", "VORBIS")) parts.add("${f.bitrate / 1000} kbps")
        else if (avgKbps > 0) parts.add(String.format(Locale.US, "%,d", avgKbps) + " kbps")
        return parts.joinToString(" · ")
    }

    // ----- playback -----

    private var qWin: QueueWindow? = null
    private var refillJob: Job? = null

    /** Tracks for [ids], in that order. Chunked to stay under SQLite's variable limit. */
    private suspend fun loadItems(ids: List<Long>): List<MediaItem> = db.itemsFor(ids)

    /** Starts a queue from ids only (8 bytes/track). The player gets a window of real items that is topped up as playback nears either edge. */
    fun playIds(ids: LongArray, index: Int) {
        val c = controller ?: return
        if (ids.isEmpty()) return
        val w = QueueWindow(ids, index.coerceIn(0, ids.size - 1))
        qWin = w; refillJob?.cancel()
        QueueStore.saveIds(ctx, ids); QueueStore.savePos(ctx, ids[w.startOffset.coerceAtLeast(0) + w.from], 0L)
        viewModelScope.launch {
            val r = w.initialRange
            val items = loadItems((r.first..r.last).map { ids[it] })
            if (qWin !== w || items.isEmpty()) return@launch
            c.setMediaItems(items, (w.startOffset).coerceIn(0, items.size - 1), 0L); c.prepare(); c.play()
        }
    }

    fun playList(list: List<Track>, index: Int) { if (list.isNotEmpty()) playIds(LongArray(list.size) { list[it].mediaId }, index) }

    /** Called on track changes: extends the player's window in either direction when playback gets close to an edge. */
    private fun maybeRefill() {
        val w = qWin ?: return; val c = controller ?: return
        if (refillJob?.isActive == true) return
        refillJob = viewModelScope.launch {
            w.nextForward(c.currentMediaItemIndex, c.mediaItemCount)?.let { r ->
                val items = loadItems((r.first..r.last).map { w.ids[it] })
                if (qWin === w && items.isNotEmpty()) c.addMediaItems(items)
            }
            w.nextBackward(c.currentMediaItemIndex)?.let { r ->
                val items = loadItems((r.first..r.last).map { w.ids[it] })
                if (qWin === w && items.isNotEmpty()) c.addMediaItems(0, items)
            }
        }
    }

    fun playFromLibrary(t: Track) {
        viewModelScope.launch {
            val p = rawPrefs.value
            val ids = withContext(Dispatchers.IO) { db.tracks().idsRaw(songsQuery(query.value, SortKey.of(p.sortKey), p.sortAsc, idsOnly = true)) }
            val i = ids.indexOf(t.mediaId)
            playIds(ids.toLongArray(), if (i >= 0) i else 0)
        }
    }

    fun shuffleAll() {
        viewModelScope.launch { playIds(withContext(Dispatchers.IO) { db.tracks().playableIds() }.shuffled().toLongArray(), 0) }
    }

    fun toggle() { controller?.let { if (it.isPlaying) it.pause() else it.play() } }
    fun next() {
        TrackMotion.dir = 1
        controller?.let { if (!it.hasNextMediaItem() && it.repeatMode == Player.REPEAT_MODE_OFF) shakeTick++ else it.seekToNextMediaItem() }
    }
    fun prev() { TrackMotion.dir = -1; controller?.let { if (it.currentPosition > 3000) it.seekTo(0) else it.seekToPreviousMediaItem() } }
    fun seek(ms: Long) {
        controller?.let { c ->
            c.seekTo(ms)
            val duration = c.duration
            posMs = if (duration > 0L) ms.coerceIn(0L, duration) else ms.coerceAtLeast(0L)
            SongProgress.note(c.currentMediaItem?.mediaId?.toLongOrNull() ?: -1L, posMs, duration)
            publishPlayback(c)
        } ?: run { posMs = ms }
    }

    // ----- A-B loop: practise a phrase. Tap once = A, again = B (playback then loops A..B), third tap clears. -----
    fun cycleLoop() {
        val pos = controller?.currentPosition ?: posMs
        when {
            loopA < 0 -> loopA = pos
            loopB < 0 -> if (pos - loopA >= 1000L) { loopB = pos; seek(loopA) }   // B must be at least 1 s after A
            else -> clearLoop()
        }
    }
    fun clearLoop() { loopA = -1L; loopB = -1L }


    fun toggleShuffle() { controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled } }
    fun cycleRepeat() {
        controller?.let {
            it.repeatMode = when (it.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
        }
    }

    // ----- settings / eq / folders -----
    fun update(f: (Prefs) -> Prefs) { viewModelScope.launch { store.update(f) } }

    fun setEq(g: List<Float>, pre: Float = preamp) {
        eqGains = g; preamp = pre
        PlaybackService.eq.set(g, pre)
        saveJob?.cancel()
        saveJob = viewModelScope.launch { delay(400); store.update { it.copy(eqGains = g, preampDb = pre) } }
    }

    /** Startup / permission-granted scan. Skipped when Background library scanning is off, unless there is no library yet. */
    fun autoScan() {
        viewModelScope.launch {
            val empty = withContext(Dispatchers.IO) { db.tracks().allIds().isEmpty() }
            if (!(rawPrefs.value.bgScan || empty)) return@launch
            // MediaStore bumps a generation number whenever any audio file is added / removed / edited: unchanged = nothing to recompute.
            if (!empty) {
                val gen = mediaGeneration()
                if (gen >= 0 && gen == scanCache.getLong("gen", -2L)) return@launch
            }
            scan()
        }
    }

    private val scanCache = ctx.getSharedPreferences("scan_cache", android.content.Context.MODE_PRIVATE)
    private suspend fun mediaGeneration(): Long = withContext(Dispatchers.IO) {
        runCatching { android.provider.MediaStore.getGeneration(ctx, android.provider.MediaStore.VOLUME_EXTERNAL) }.getOrDefault(-1L)
    }

    fun scan() {
        viewModelScope.launch {
            classificationReady.await()
            val gen = mediaGeneration()
            scanning = true
            scanMessage = runCatching { LibraryScanner(ctx, db).scan() }.fold(
                { r -> when (r) { is com.khaas.player.data.ScanResult.Ok -> r.message(); is com.khaas.player.data.ScanResult.Failed -> "Scan failed: " + r.reason } },
                { e -> "Scan failed: " + (e.message ?: e.javaClass.simpleName) })
            scanning = false
            if (scanMessage?.startsWith("Scan failed") != true && gen >= 0) scanCache.edit().putLong("gen", gen).apply()
        }
    }

    fun setRule(path: String, mode: Int?) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { if (mode == null) db.rules().remove(path) else db.rules().put(FolderRule(path, mode)) }
            scan()
        }
    }

    fun clearRules() { viewModelScope.launch { withContext(Dispatchers.IO) { db.rules().clear() }; scan() } }

    // ----- up next / queue -----
    private fun syncQueue(c: MediaController) {
        val tl = c.currentTimeline
        if (tl.isEmpty) { upNext = emptyList(); return }
        val out = ArrayList<QItem>()
        var i = c.currentMediaItemIndex
        var guard = 0
        while (guard < 60) {
            i = tl.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, c.shuffleModeEnabled)
            if (i == C.INDEX_UNSET) break
            val mi = c.getMediaItemAt(i)
            out.add(QItem(i, mi.mediaId.toLongOrNull() ?: -1L, mi.mediaMetadata.title?.toString() ?: "", mi.mediaMetadata.artist?.toString() ?: "", mi.mediaMetadata.albumTitle?.toString() ?: ""))
            guard++
        }
        upNext = out
    }

    fun playQueueIndex(i: Int) { controller?.let { it.seekToDefaultPosition(i); it.play() } }
    fun removeFromQueue(i: Int) { controller?.removeMediaItem(i) }
    /** Moves a queued song (drag-to-reorder tiles under the player). */
    fun moveQueueItem(from: Int, to: Int) {
        val c = controller ?: return
        if (from == to || from < 0 || to < 0 || from >= c.mediaItemCount || to >= c.mediaItemCount) return
        c.moveMediaItem(from, to)
    }

    private fun publishPlayback(player: Player) {
        PlaybackClock.publish(
            player.currentMediaItem?.mediaId?.toLongOrNull() ?: -1L,
            player.currentPosition,
            player.duration,
            player.isPlaying
        )
    }

    fun syncNow() {
        controller?.let {
            posMs = it.currentPosition
            val d = it.duration; if (d > 0) durMs = d
            playing = it.isPlaying
            publishPlayback(it)
        }
    }

    // ----- lyrics editor + opacity -----
    fun openEditor() { editorOpen = true }
    fun closeEditor() { editorOpen = false }
    fun lyricsAsText(): String {
        val lyrics = (now?.lyrics as? LyricsUi.Ready)?.lyrics ?: return ""
        if (lyrics.isGuess()) return lyricsToText(lyrics.withoutWords())      // guessed word times are not real data: never saved
        return if (lyrics.wordSynced) lyricsToElrc(lyrics) else lyricsToText(lyrics)
    }

    fun saveLyricsText(text: String) {
        val n = now ?: return
        viewModelScope.launch { applyLyricsText(n, text, embed = true) }
    }

    /** Stores edited / aligned lyrics as the song's own copy, writes the .elrc next to the music, and shows them. [embed] also writes them into the music file. */
    private suspend fun applyLyricsText(n: Now, text: String, embed: Boolean) {
        val ly = withContext(Dispatchers.IO) { lyricsRepo.saveEdited(n.mediaId, text) }
        lyricsNote = if (embed) embedLyrics(n.mediaId, text) else ""
        if (ly.wordSynced) {
            val info = trackInfo(n)
            runCatching { lyricsRepo.saveEditedElrcFile(prefs.value, info, text) }.getOrNull()?.let { lyricsNote += " Also saved $it next to the song." }
        }
        val current = lyricsPack ?: LyricsPack(emptyMap())
        val variants = LinkedHashMap(current.variants)
        current.edited?.let { variants.remove(it) }
        // the editor text already contains any sync nudge, so the nudge is cleared to avoid shifting twice
        lyricsPickPrefs.edit().remove("off_${n.mediaId}").remove(n.mediaId.toString()).apply()
        if (ly.lines.isEmpty()) publishLyrics(n.mediaId, LyricsPack(variants, null, extras = current.extras), null)
        else {
            val kind = if (ly.wordSynced) LyricsKind.ELRC else LyricsKind.LRC
            variants[kind] = ly
            publishLyrics(n.mediaId, LyricsPack(variants, kind, extras = current.extras), null)
        }
    }

    // ----- explicit on-device Whisper word alignment -----
    var alignStatus by mutableStateOf<String?>(null)
        private set
    private var alignJob: Job? = null

    fun alignModelReady(): Boolean = WhisperRunner.isReady(ctx) && WhisperRunner.nativeAvailable()

    /** Only offer Whisper when the raw source pack has synced lyrics and no genuine ELRC already exists. */
    fun canAlignWordsWithModel(): Boolean = lyricsPack?.let { LyricsHub.resolver(ctx).whisperBase(it) != null } == true

    fun cancelAlign() { alignJob?.cancel() }

    // ----- automatic word timing (Priority 4) -----
    private var autoAlignJob: Job? = null
    private val autoTried = HashSet<String>()      // "mediaId:lyricsHash" tried since the app started

    private fun batteryState(): Pair<Int, Boolean> {
        val i = ctx.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED)) ?: return -1 to false
        val level = i.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1); val scale = i.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, -1)
        val status = i.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1)
        val charging = status == android.os.BatteryManager.BATTERY_STATUS_CHARGING || status == android.os.BatteryManager.BATTERY_STATUS_FULL
        return (if (level >= 0 && scale > 0) level * 100 / scale else -1) to charging
    }

    /**
     * Starts Whisper by itself when [WhisperAutoPolicy] says so: the song has only line-synced lyrics, the model is already on the phone
     * (never downloaded automatically), the phone is not on power saver or low battery, and these exact lyrics were not rejected before.
     * Waits a few seconds first so skipping through a playlist does not start a job per song.
     */
    private fun maybeAutoAlign(id: Long, raw: LyricsPack, resolved: AssResolved, busy: String?) {
        if (!prefs.value.autoAlignWords || busy != null) return
        val base = LyricsHub.resolver(ctx).whisperBase(raw) ?: return
        if (autoAlignJob?.isActive == true || alignJob?.isActive == true) return
        autoAlignJob = viewModelScope.launch {
            delay(8_000L)
            if (now?.mediaId != id) return@launch
            val hash = LyricsHash.of(base)
            val rejected = withContext(Dispatchers.IO) { LyricsHub.store(ctx).hasFailed(id, hash) }
            val (pct, charging) = withContext(Dispatchers.IO) { batteryState() }
            val verdict = WhisperAutoPolicy.decide(WhisperAutoPolicy.Input(
                enabled = prefs.value.autoAlignWords,
                powerSaver = prefs.value.powerSaver,
                modelReady = alignModelReady(),
                hasWhisperBase = true,
                cachedWhisperIsValid = resolved.origin == AssOrigin.WHISPER,
                rejectedBefore = rejected,
                attemptedThisSession = "$id:$hash" in autoTried,
                busy = alignJob?.isActive == true,
                durationMs = durMs,
                batteryPercent = pct,
                charging = charging
            ))
            if (verdict != WhisperAutoPolicy.Verdict.RUN) return@launch
            autoTried += "$id:$hash"
            alignWordsWithModel(auto = true)
        }
    }

    // ----- Whisper model storage (Settings) -----
    fun whisperModelBytes(): Long = WhisperRunner.store(ctx).sizeOnDisk()
    fun deleteWhisperModel() {
        alignJob?.cancel()
        viewModelScope.launch { WhisperRunner.deleteModel(ctx); whisperModelTick++ }
    }
    var whisperModelTick by mutableStateOf(0)
        private set

    /** Align the best existing line-synced transcript and persist the result only as a derived ASS cache. */
    fun alignWordsWithModel(auto: Boolean = false) {
        val n = now ?: return
        if (alignJob?.isActive == true) return
        val id = n.mediaId
        val raw = lyricsPack ?: run {
            lyricsNote = "Load lyrics before aligning words."
            return
        }
        val key = lyricsSongKey?.takeIf { it.id == id } ?: SongKey(id, n.title, n.artist, durMs)
        val base = LyricsHub.resolver(ctx).whisperBase(raw)
        if (base == null) {
            lyricsNote = "Genuine word-synced lyrics are already available. Whisper was not run over them."
            return
        }
        if (!base.synced || base.lines.none { it.text.isNotBlank() }) {
            lyricsNote = "Word alignment needs line-synced lyrics first."
            return
        }
        alignJob = viewModelScope.launch {
            try {
                if (!WhisperRunner.nativeAvailable()) {
                    lyricsNote = "Whisper's native engine is not included in this build. Install an updated Khaas build first."
                    return@launch
                }
                if (!WhisperRunner.isReady(ctx)) {
                    if (auto) return@launch                       // the 78 MB download is only ever started by a tap
                    alignStatus = "Downloading Whisper Tiny multilingual…"
                    try {
                        WhisperRunner.download(ctx) { got, total ->
                            val received = got / 1_000_000
                            val size = if (total > 0L) total / 1_000_000 else WhisperSpec.SIZE_BYTES / 1_000_000
                            alignStatus = "Downloading Whisper: $received / $size MB"
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        lyricsNote = "Couldn't download Whisper Tiny (about 78 MB). Check your connection and try again."
                        return@launch
                    }
                }
                if (!WhisperRunner.nativeAvailable()) {
                    lyricsNote = "Whisper's native engine is not included in this build. Install an updated Khaas build first."
                    return@launch
                }
                val trackUri = withContext(Dispatchers.IO) { db.tracks().byId(id)?.uri?.toString() }
                if (trackUri.isNullOrBlank()) {
                    lyricsNote = "Couldn't open this song's audio."
                    return@launch
                }
                alignStatus = "Preparing audio…"
                val result = WhisperRunner.run(
                    context = ctx,
                    mediaId = id,
                    uri = trackUri,
                    sourceLyrics = base,
                    key = key,
                    assStore = LyricsHub.store(ctx),
                    powerSaver = prefs.value.powerSaver,
                    onStatus = { status -> alignStatus = status }
                )
                if (now?.mediaId != id) return@launch
                when (result) {
                    is WhisperRunner.Result.Success -> {
                        publishLyrics(id, lyricsPack ?: raw, null)
                        lyricsNote = (if (auto) "Words timed automatically: " else "Whisper aligned ") + "${result.run.outcome.linesWordTimed} of ${result.run.outcome.linesTotal} lyric lines. Review the word timings; the original LRC/ELRC was preserved."
                    }
                    is WhisperRunner.Result.Rejected -> {
                        if (!auto) lyricsNote = "Whisper couldn't confidently match enough of these lyrics. Your original synced lyrics were kept unchanged."
                    }
                    is WhisperRunner.Result.Failure -> if (!auto) lyricsNote = result.message
                    WhisperRunner.Result.MissingModel -> if (!auto) lyricsNote = "Whisper model is missing. Tap Align words to download it again."
                    WhisperRunner.Result.Cancelled -> Unit
                }
            } finally {
                alignStatus = null
            }
        }
    }

    fun resetLyrics() {
        val n = now ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { lyricsRepo.deleteEdited(n.mediaId) }
            fetchLyrics(n.mediaId, withContext(Dispatchers.IO) { db.tracks().byId(n.mediaId) }, true)
        }
    }

    @JvmName("applyLyricsArtBlur")
    fun updateLyricsArtBlur(v: Float) {
        lyricsArtBlur = v.coerceIn(0f, 1f)
        labJob?.cancel()
        labJob = viewModelScope.launch { delay(400); store.update { it.copy(lyricsArtBlur = lyricsArtBlur) } }
    }

    @JvmName("applyGlassOpacity")
    fun updateGlassOpacity(v: Float) {
        glassOpacity = v.coerceIn(0f, 1f)
        goJob?.cancel()
        goJob = viewModelScope.launch { delay(400); store.update { it.copy(glassOpacity = glassOpacity) } }
    }

    @JvmName("applyLyricsOpacity")
    fun updateLyricsOpacity(v: Float) {
        lyricsOpacity = v
        opJob?.cancel()
        opJob = viewModelScope.launch { delay(400); store.update { it.copy(lyricsOpacity = v) } }
    }

    // ----- fetch multiple cover alternatives for every album -----
    fun fetchMissingArt() {
        if (artJob?.isActive == true) return
        if (!prefs.value.onlineArt) { artStatus = "Turn on online artwork first."; return }
        art.forgetFailures()
        artJob = viewModelScope.launch {
            artFetching = true
            try {
                val list = withContext(Dispatchers.IO) { db.tracks().albumsOnce() }
                var added = 0
                var checked = 0
                for (group in list) {
                    val tracks = withContext(Dispatchers.IO) { db.tracks().byAlbum(group.name) }
                    // Room's album list is grouped by album name; split same-named albums by artist to avoid mixing artwork.
                    for ((artist, artistTracks) in tracks.groupBy { it.artist }) {
                        checked++
                        val title = artistTracks.firstOrNull()?.title.orEmpty()
                        artStatus = "Finding covers $checked · $added new alternatives"
                        added += art.fetchMoreCovers(artist, group.name, title)
                        if (checked % 3 == 0) delay(250)
                    }
                }
                refreshCurrentCoverPool()
                artVersion++
                artStatus = "Done. Added $added alternatives across $checked artist/album sets."
                refreshCache()
            } catch (e: CancellationException) {
                artStatus = "Artwork search cancelled."
                throw e
            } catch (e: Throwable) {
                artStatus = "Artwork search stopped: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                artFetching = false
            }
        }
    }

    fun refreshCache() {
        viewModelScope.launch {
            cacheText = withContext(Dispatchers.IO) {
                fun bytes(path: String): Long = java.io.File(ctx.filesDir, path).let { dir ->
                    if (dir.isDirectory) dir.walkTopDown().filter { it.isFile }.sumOf { it.length() } else 0L
                }
                val artwork = art.cacheSize()
                val lyrics = bytes("lyrics") + bytes("lyrics_tr")
                val derived = listOf("doodle_cache", "waves", "envs", "lyrics_ass", "games/beatmaps").sumOf(::bytes)
                "Artwork ${fmtMb(artwork)} · Lyrics ${fmtMb(lyrics)} · Derived ${fmtMb(derived)} · Lens ${fmtMb(LensCache.sizeBytes(ctx))}"
            }
        }
    }

    fun clearCache() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                art.clearAll()
                java.io.File(ctx.filesDir, "lyrics").deleteRecursively()
                // These are generated assets only. User-edited lyrics_edited and the external backup are never touched.
                listOf("lyrics_tr", "doodle_cache", "waves", "envs", "lyrics_ass", "games/beatmaps")
                    .forEach { java.io.File(ctx.filesDir, it).deleteRecursively() }
                lyricsRepo.clearTranslations()
            }
            trCache.clear(); trFailed.clear()
            artVersion++
            artStatus = ""
            refreshCache()
        }
    }

    fun clearLensCache() {
        viewModelScope.launch { withContext(Dispatchers.IO) { LensCache.clear(ctx) }; refreshCache() }
    }

    private fun fmtMb(b: Long): String = String.format(Locale.US, "%.1f MB", b / 1048576.0)

    override fun onCleared() {
        lyricsPublishJob?.cancel()
        art.close()
        controller?.release()
        super.onCleared()
    }
}
