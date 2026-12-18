package com.khaas.player.lyrics

import android.content.Context
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The single in-memory lyrics hand-off used by the player, Reels and Stems.
 *
 * The player publishes the resolved ASS round-trip here. Consumers for another
 * stem-library item may cache a resolved source without changing the active
 * player's song. A small LRU keeps this bounded and avoids rebuilding timelines
 * on every Compose frame.
 */
object LyricsHub {
    private var store: AssStore? = null
    private var resolver: AssResolver? = null

    @Synchronized fun store(c: Context): AssStore =
        store ?: AssStore(File(c.applicationContext.filesDir, "lyrics_ass")).also { store = it }

    @Synchronized fun resolver(c: Context): AssResolver =
        resolver ?: AssResolver(store(c)).also { resolver = it }

    private data class HubEntry(val lyrics: Lyrics, val timeline: LyricsTimeline, val hash: String, val key: SongKey?)

    private val entries = object : LinkedHashMap<Long, HubEntry>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, HubEntry>?): Boolean = size > 4
    }
    private var activeMediaId: Long = Long.MIN_VALUE
    private val _revision = MutableStateFlow(0L)
    /** Emits only when the canonical per-song timeline or active song identity changes. */
    val revision: StateFlow<Long> = _revision.asStateFlow()

    private fun changed() { _revision.value = _revision.value + 1L }

    /** Called by PlayerVM after ASS resolution and after user/source/offset changes. */
    @Synchronized fun publishShown(mediaId: Long, lyrics: Lyrics?, key: SongKey? = null) {
        val activeChanged = activeMediaId != mediaId
        activeMediaId = mediaId
        if (publishForTrackLocked(mediaId, lyrics, key) || activeChanged) changed()
    }

    /** Cache a resolved lyric for a consumer such as Stems without changing the active main-player song. */
    @Synchronized fun publishForTrack(mediaId: Long, lyrics: Lyrics?, key: SongKey? = null) {
        if (publishForTrackLocked(mediaId, lyrics, key)) changed()
    }

    private fun sameIdentity(cached: SongKey?, requested: SongKey?): Boolean {
        if (cached == null || requested == null) return true
        return requested.matchesSong(cached.id, cached.title, cached.artist, cached.durMs)
    }

    /** Returns true only when the cached timeline actually changed. */
    private fun publishForTrackLocked(mediaId: Long, lyrics: Lyrics?, key: SongKey?): Boolean {
        if (mediaId < 0L || lyrics == null || !lyrics.synced || lyrics.lines.none { it.text.isNotBlank() }) {
            return entries.remove(mediaId) != null
        }
        val hash = LyricsHash.of(lyrics)
        val old = entries[mediaId]
        val identityMatches = sameIdentity(old?.key, key)
        if (old?.hash == hash && identityMatches) {
            if (old.key == null && key != null) entries[mediaId] = old.copy(key = key)
            return false
        }
        entries[mediaId] = HubEntry(lyrics, LyricsTimeline.fromLyrics(lyrics), hash, key ?: old?.key)
        return true
    }

    private fun entryFor(mediaId: Long, key: SongKey?): HubEntry? = entries[mediaId]?.takeIf { sameIdentity(it.key, key) }

    /** The main player's currently published source; prevents a stale song being used in Reels. */
    @Synchronized fun shown(mediaId: Long, key: SongKey? = null): Lyrics? =
        if (mediaId == activeMediaId) entryFor(mediaId, key)?.lyrics else null

    /** Resolved source for any cached track, including a non-active Stems library item. */
    @Synchronized fun cached(mediaId: Long, key: SongKey? = null): Lyrics? = entryFor(mediaId, key)?.lyrics

    /** Canonical ASS-derived line/word timing shared with Reels and Stems. */
    @Synchronized fun timelineFor(mediaId: Long, key: SongKey? = null): LyricsTimeline? = entryFor(mediaId, key)?.timeline

    /** Best synced lyric for downstream consumers: genuine word timing before line-only timing. */
    fun preferredSynced(pack: LyricsPack): Lyrics? {
        val candidates = buildList {
            pack.variants[LyricsKind.ELRC]?.let(::add)
            pack.extras.forEach(::add)
            pack.variants[LyricsKind.LRC]?.let(::add)
            pack.variants[LyricsKind.EMBEDDED]?.let(::add)
            pack.variants.values.forEach(::add)
        }
        return candidates.firstOrNull { it.synced && it.wordSynced && !it.isGuess() }
            ?: candidates.firstOrNull { it.synced && !it.isGuess() }
            ?: candidates.firstOrNull { it.synced }
    }
}
