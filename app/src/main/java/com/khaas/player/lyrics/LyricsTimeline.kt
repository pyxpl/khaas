package com.khaas.player.lyrics

import java.io.File
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.Executors

/**
 * THE shared lyrics timeline. Pure Kotlin. The ASS document is the stored form; this is the in-memory form that every screen reads
 * (main lyrics panel, full-screen lyrics, Reels, the Stems player, exports). It is built once per song, indexed for binary search, and
 * never rebuilt per frame.
 */
data class TlSyl(val startMs: Long, val endMs: Long, val text: String)
data class TlWord(val startMs: Long, val endMs: Long, val text: String, val syl: List<TlSyl> = emptyList())
/** [endMs] = how long the line stays visible. The moment its last word stops is `words.last().endMs`. */
data class TlLine(val startMs: Long, val endMs: Long, val text: String, val words: List<TlWord>, val tr: String? = null) {
    val wordEndMs: Long? get() = words.lastOrNull()?.endMs
}

class LyricsTimeline(val lines: List<TlLine>, val meta: AssMeta?) {
    private val starts = LongArray(lines.size) { lines[it].startMs }
    val hasWords: Boolean get() = lines.count { it.words.isNotEmpty() } * 2 >= lines.count { it.text.isNotBlank() }.coerceAtLeast(1) && lines.any { it.words.isNotEmpty() }

    /** Index of the line that is current at [posMs] (the last one that has started), -1 before the first line. Binary search. */
    fun lineAt(posMs: Long): Int {
        var lo = 0; var hi = starts.size - 1; var ans = -1
        while (lo <= hi) { val mid = (lo + hi) ushr 1; if (starts[mid] <= posMs) { ans = mid; lo = mid + 1 } else hi = mid - 1 }
        return ans
    }

    /** Index of the word being sung (or the last one sung) in [line] at [posMs]; -1 before the first word or for a line without words. */
    fun wordAt(line: Int, posMs: Long): Int {
        val ws = lines.getOrNull(line)?.words ?: return -1
        var lo = 0; var hi = ws.size - 1; var ans = -1
        while (lo <= hi) { val mid = (lo + hi) ushr 1; if (ws[mid].startMs <= posMs) { ans = mid; lo = mid + 1 } else hi = mid - 1 }
        return ans
    }

    /** 0..1 fill of a word at [posMs] (what `\kf` paints). */
    fun wordFill(line: Int, word: Int, posMs: Long): Float {
        val w = lines.getOrNull(line)?.words?.getOrNull(word) ?: return 0f
        if (posMs <= w.startMs) return 0f
        if (posMs >= w.endMs) return 1f
        return (posMs - w.startMs).toFloat() / (w.endMs - w.startMs).coerceAtLeast(1L)
    }

    /** Back to the lyrics model the rest of the app already uses, so nothing downstream has to change. */
    fun toLyrics(source: String, synced: Boolean = true): Lyrics = Lyrics(
        lines.map { ln ->
            LyricLine(
                ln.startMs, ln.text, ln.tr,
                if (ln.words.isEmpty()) null else ln.words.map { LyricWord(it.startMs, it.text, it.endMs) },
                ln.endMs.takeIf { it > ln.startMs } ?: ln.wordEndMs
            )
        }, synced, source
    )

    companion object {
        /** Lyrics (LRC / ELRC / estimated / aligned) -> timeline. Missing word ends run up to the next word or line end. */
        fun fromLyrics(l: Lyrics, durMs: Long = 0L): LyricsTimeline {
            val src = l.lines
            val out = ArrayList<TlLine>(src.size)
            for ((i, ln) in src.withIndex()) {
                val nextLineStart = src.getOrNull(i + 1)?.timeMs ?: Long.MAX_VALUE
                if (ln.text.isBlank() && ln.words.isNullOrEmpty()) {
                    // Keep blank timestamp markers: Reels use them to honour deliberate pauses
                    // between lyric sections even though they never draw visible text.
                    val markerEnd = ln.endMs?.takeIf { it > ln.timeMs }
                        ?: nextLineStart.takeIf { it != Long.MAX_VALUE } ?: 0L
                    out += TlLine(ln.timeMs, markerEnd, "", emptyList(), ln.tr)
                    continue
                }
                val hardNext = nextLineStart.takeIf { it != Long.MAX_VALUE }
                    ?: durMs.takeIf { it > ln.timeMs } ?: Long.MAX_VALUE
                val ws = ln.words.orEmpty().filter { it.text.isNotBlank() }.sortedBy { it.startMs }
                val explicitEnd = ln.endMs?.takeIf { it > ln.timeMs }
                // A missing final line end stays missing (0): Reel's existing hold heuristic remains
                // responsible for display duration. Track duration is only a word-timing bound.
                val lineEnd = explicitEnd?.let { if (hardNext == Long.MAX_VALUE) it else minOf(it, hardNext) }
                    ?: nextLineStart.takeIf { it != Long.MAX_VALUE } ?: 0L
                val hardEnd = lineEnd.takeIf { it > ln.timeMs }
                    ?: hardNext.takeIf { it != Long.MAX_VALUE && it > ln.timeMs }

                val words = ArrayList<TlWord>(ws.size)
                for ((k, w) in ws.withIndex()) {
                    val safeStart = w.startMs.coerceAtLeast(ln.timeMs)
                        .let { start -> hardEnd?.let { start.coerceAtMost((it - 10L).coerceAtLeast(ln.timeMs)) } ?: start }
                    val nextWordStart = ws.getOrNull(k + 1)?.startMs?.let { n -> hardEnd?.let(n::coerceAtMost) ?: n }
                    val next = nextWordStart ?: hardEnd ?: (safeStart + 1_500L)
                    var end = w.endMs ?: next
                    if (end > next) end = next
                    hardEnd?.let { if (end > it) end = it }
                    // No end tag: a word is not sung until the next line (or for the rest of the song). Give it a length that fits the word.
                    if (w.endMs == null) {
                        val lastOfLine = k == ws.size - 1
                        if (!(lastOfLine && explicitEnd != null)) {
                            val cap = if (lastOfLine) (300L + 70L * w.text.trim().length).coerceIn(400L, 1600L) else 4_000L
                            if (end - safeStart > cap) end = safeStart + cap
                        }
                    }
                    words += TlWord(safeStart, end.coerceAtLeast(safeStart + 10L), w.text)
                }
                out += TlLine(ln.timeMs, lineEnd, ln.text, words, ln.tr)
            }
            return LyricsTimeline(out, null)
        }
    }
}

// ───────────────────────── identity and change detection ─────────────────────────

/** Which song a cached file belongs to. The file name alone is never trusted. */
data class SongKey(val id: Long, val title: String, val artist: String, val durMs: Long) {
    private fun norm(s: String) = Normalizer.normalize(s, Normalizer.Form.NFKC).lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }
    fun sameSongAs(title: String, artist: String, durMs: Long): Boolean {
        if (norm(title).isEmpty() || norm(artist).isEmpty()) return false
        if (norm(title) != norm(this.title) || norm(artist) != norm(this.artist)) return false
        // Some media providers report duration as zero while the library scan is still running.
        return durMs <= 0L || this.durMs <= 0L || Math.abs(durMs - this.durMs) <= 2_000L
    }

    /** Identity check that can safely use a stable MediaStore id when optional metadata is missing. */
    fun matchesSong(sourceId: Long, title: String, artist: String, durMs: Long): Boolean {
        if (sourceId != id) return sameSongAs(title, artist, durMs)
        val expectedTitle = norm(this.title); val actualTitle = norm(title)
        val expectedArtist = norm(this.artist); val actualArtist = norm(artist)
        if (expectedTitle.isNotEmpty() && actualTitle.isNotEmpty() && expectedTitle != actualTitle) return false
        if (expectedArtist.isNotEmpty() && actualArtist.isNotEmpty() && expectedArtist != actualArtist) return false
        return durMs <= 0L || this.durMs <= 0L || Math.abs(durMs - this.durMs) <= 2_000L
    }
}

object LyricsHash {
    /** Hash of the words, line times and word times of a lyric. Any edit (text or timing) gives another value, so a derived ASS is never reused after one. */
    fun of(l: Lyrics): String {
        val md = MessageDigest.getInstance("SHA-1")
        for (ln in l.lines) {
            // Punctuation and case are part of what is shown (Whisper keeps the person's own spelling), so editing them must invalidate the cache too.
            val t = Normalizer.normalize(ln.text, Normalizer.Form.NFKC).trim().replace(Regex("\\s+"), " ")
            md.update("${ln.timeMs / 10}|$t|".toByteArray(Charsets.UTF_8))
            ln.tr?.let { md.update(Normalizer.normalize(it, Normalizer.Form.NFKC).toByteArray(Charsets.UTF_8)) }
            ln.words?.forEach { w ->
                md.update("|${w.startMs / 10}:${(w.endMs ?: -1L) / 10}:".toByteArray(Charsets.UTF_8))
                md.update(Normalizer.normalize(w.text, Normalizer.Form.NFKC).toByteArray(Charsets.UTF_8))
            }
            md.update(10)
        }
        return md.digest().joinToString("") { "%02x".format(it) }.take(20)
    }
}

enum class AssCheck { VALID, NO_META, WRONG_SONG, WRONG_DURATION, OLD_VERSION, TEXT_CHANGED, ORIGIN_MISMATCH }

object AssValidity {
    /** [expectedHash] = the hash of the lyric it should have been made from (null = do not compare). */
    fun check(doc: AssDocument, key: SongKey, expectedHash: String?, expectedOrigin: String? = null): AssCheck {
        val m = doc.meta ?: return AssCheck.NO_META
        if (m.gen != ASS_GEN_VERSION) return AssCheck.OLD_VERSION
        if (!key.matchesSong(m.songId, m.title, m.artist, m.durationMs)) return AssCheck.WRONG_SONG
        if (key.durMs > 0 && m.durationMs > 0 && Math.abs(m.durationMs - key.durMs) > 2000L) return AssCheck.WRONG_DURATION
        if (expectedOrigin != null && m.origin != expectedOrigin) return AssCheck.ORIGIN_MISMATCH
        if (expectedHash != null && m.textHash != expectedHash) return AssCheck.TEXT_CHANGED
        return AssCheck.VALID
    }
}

// ───────────────────────── cache ─────────────────────────

/** `<dir>/<mediaId>.ass`: one generated file per song, written atomically, read back only when it passes [AssValidity]. */
class AssStore(private val dir: File) {
    private fun file(id: Long) = File(dir, "$id.ass")
    fun fileFor(id: Long): File = file(id)

    fun read(id: Long): AssDocument? = runCatching { file(id).takeIf { it.isFile && it.length() in 1..2_000_000 }?.readText(Charsets.UTF_8)?.let(AssParser::parse) }.getOrNull()

    @Synchronized fun write(id: Long, text: String): Boolean = runCatching {
        dir.mkdirs()
        val tmp = File(dir, "$id.ass.tmp")
        val target = file(id)
        val backup = File(dir, "$id.ass.bak")
        tmp.writeText(text, Charsets.UTF_8)
        if (tmp.length() <= 0L) return@runCatching false
        if (tmp.renameTo(target)) {
            backup.delete()
            return@runCatching true
        }
        // Some Android filesystem implementations do not replace an existing target on renameTo.
        backup.delete()
        if (target.exists() && !target.renameTo(backup)) return@runCatching false
        if (tmp.renameTo(target)) {
            backup.delete()
            true
        } else {
            if (backup.exists()) backup.renameTo(target)
            false
        }
    }.getOrDefault(false)

    private fun failedFile(id: Long) = File(dir, "$id.ass.failed")

    /** Records a rejected source hash so the same unchanged bad lyrics are not re-processed every time the song opens. */
    fun markFailed(id: Long, sourceHash: String) {
        runCatching { dir.mkdirs(); failedFile(id).writeText(sourceHash, Charsets.UTF_8) }
    }

    fun hasFailed(id: Long, sourceHash: String): Boolean =
        runCatching { failedFile(id).takeIf { it.isFile }?.readText(Charsets.UTF_8) == sourceHash }.getOrDefault(false)

    fun clearFailed(id: Long) { runCatching { failedFile(id).delete() } }

    @Synchronized fun delete(id: Long) { runCatching { file(id).delete(); File(dir, "$id.ass.tmp").delete(); File(dir, "$id.ass.bak").delete(); failedFile(id).delete() } }

    /** Total size of the cache, for the storage screen. */
    fun bytes(): Long = dir.listFiles().orEmpty().sumOf { it.length() }

    companion object {
        /** All disk writes of generated files go through one background thread: the caller (often the UI) never waits for the disk. */
        private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "khaas-ass-io").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
        fun later(block: () -> Unit) { io.execute { runCatching(block) } }
        /** Waits until every write queued so far has finished (the writer thread runs them in order). Used by tests and before reading back. */
        fun flush() { runCatching { io.submit { }.get(5, java.util.concurrent.TimeUnit.SECONDS) } }
    }
}

// ───────────────────────── resolver: the source priority ─────────────────────────

enum class AssOrigin(val tag: String) { ELRC("ELRC"), WHISPER("WHISPER"), LRC("LRC") }

/** What the planner decided, in the order of the priority list. */
enum class LyricsDecision {
    USE_CACHED_ASS,         // 1. a valid ASS for this song already exists
    CONVERT_LOCAL_ELRC,     // 2. real word-synced lyrics on the device (file, embedded, cache)
    CONVERT_ONLINE_ELRC,    // 3. real word-synced lyrics found online
    FETCH_ONLINE_ELRC,      // 3. nothing local and online was not asked yet
    WHISPER_ALIGN,          // 4. line-synced lyrics and no word timing anywhere: Whisper can time the words
    LINE_SYNC_ONLY,         // 5. line-synced lyrics, Whisper not possible: show the lines as they are
    PLAIN_ONLY,
    NONE
}

object LyricsPlanner {
    class Input(
        val cachedAssValid: Boolean, val cachedAssOrigin: String?,
        val localElrc: Boolean, val onlineElrc: Boolean, val onlineChecked: Boolean,
        val syncedLines: Boolean, val plain: Boolean, val whisperAllowed: Boolean
    )

    fun decide(i: Input): LyricsDecision {
        val genuineElrc = i.localElrc || i.onlineElrc
        // A cached line-only or Whisper-derived ASS never beats genuine word timing that has appeared since.
        val derivedCache = i.cachedAssOrigin == AssOrigin.WHISPER.tag || i.cachedAssOrigin == AssOrigin.LRC.tag
        if (i.cachedAssValid && !(derivedCache && genuineElrc)) return LyricsDecision.USE_CACHED_ASS
        if (i.localElrc) return LyricsDecision.CONVERT_LOCAL_ELRC
        if (i.onlineElrc) return LyricsDecision.CONVERT_ONLINE_ELRC
        if (!i.onlineChecked) return LyricsDecision.FETCH_ONLINE_ELRC
        if (i.syncedLines) return if (i.whisperAllowed) LyricsDecision.WHISPER_ALIGN else LyricsDecision.LINE_SYNC_ONLY
        return if (i.plain) LyricsDecision.PLAIN_ONLY else LyricsDecision.NONE
    }
}

class AssResolved(
    val pack: LyricsPack,
    val decision: LyricsDecision,
    val origin: AssOrigin?,
    val note: String?,
    /** Best unmodified line-synced source for an explicit Whisper run; null when genuine ELRC already exists. */
    val whisperBase: Lyrics? = null
)

/**
 * Puts the ASS stage into the lyrics pack:
 *  - every genuine word-synced lyric (ELRC from a file, the song, the cache or online) is run through ELRC -> timeline -> ASS -> timeline, so what is
 *    shown is what the ASS says; the original is never touched (the pack still holds the same source, only the timing passes the ASS file),
 *  - a cached Whisper-aligned ASS is used when it is still valid and no real ELRC exists,
 *  - otherwise the pack is returned as it is (line sync stays line sync).
 */
class AssResolver(private val store: AssStore, private val opts: AssOptions = AssOptions(), private val now: () -> Long = System::currentTimeMillis) {

    private fun genuine(l: Lyrics) = l.wordSynced && !l.isGuess() && !l.isWhisper()

    /** ELRC -> ASS text -> back. Deterministic: the same lyrics always give the same ASS. */
    fun viaAss(l: Lyrics, key: SongKey, origin: AssOrigin, createdMs: Long): Pair<Lyrics, String> {
        val tl = LyricsTimeline.fromLyrics(l, key.durMs)
        val meta = AssMeta(key.id, key.title, key.artist, key.durMs, origin.tag, l.source.baseSource(), "", LyricsHash.of(l), ASS_GEN_VERSION, createdMs)
        val text = AssWriter.write(AssBuilder.build(tl, meta, opts))
        val back = AssParser.parse(text)?.let { AssParser.timeline(it).toLyrics(l.source) } ?: l
        return back to text
    }

    /**
     * The original LRC/ELRC pack remains the source of truth. ASS is a derived cache and is read back before presentation.
     * Whisper is only offered when there is a synced transcript and no genuine ELRC result.
     */
    fun resolve(
        pack: LyricsPack,
        key: SongKey,
        whisperAllowed: Boolean = true,
        onlineChecked: Boolean = true
    ): AssResolved {
        val variants = LinkedHashMap(pack.variants.filterValues { !it.isWhisper() })
        val extras = pack.extras.filterNot { it.isWhisper() }.toMutableList()
        val all = variants.values + extras
        val realLocal = variants.values.filter { genuine(it) && !it.isOnline() }
        val realOnline = all.filter { genuine(it) && it.isOnline() }
        val best = realLocal.firstOrNull() ?: realOnline.firstOrNull()
        val syncedBase = all.firstOrNull { it.synced && !it.isGuess() && !genuine(it) }
        val cached = store.read(key.id)
        val expected = when (cached?.meta?.origin) {
            AssOrigin.ELRC.tag -> best
            AssOrigin.WHISPER.tag, AssOrigin.LRC.tag -> if (best == null) syncedBase else null
            else -> null
        }
        val check = if (expected != null) AssValidity.check(cached!!, key, LyricsHash.of(expected), cached.meta?.origin) else AssCheck.ORIGIN_MISMATCH
        val rejectedBefore = syncedBase?.let { store.hasFailed(key.id, LyricsHash.of(it)) } ?: false
        val planned = LyricsPlanner.decide(LyricsPlanner.Input(
            cachedAssValid = check == AssCheck.VALID,
            cachedAssOrigin = cached?.meta?.origin,
            localElrc = realLocal.isNotEmpty(),
            onlineElrc = realOnline.isNotEmpty(),
            onlineChecked = onlineChecked,
            syncedLines = syncedBase != null,
            plain = all.any { !it.synced },
            whisperAllowed = whisperAllowed && !rejectedBefore
        ))

        fun swap(old: Lyrics, new: Lyrics) {
            for ((k, v) in variants) if (v === old) variants[k] = new
            for (i in extras.indices) if (extras[i] === old) extras[i] = new
        }

        var shownOrigin: AssOrigin? = null
        var note: String? = null
        for (l in (realLocal + realOnline)) {
            val isBest = l === best
            // When the exact ELRC hash and ASS version are already valid, read its parsed timeline instead
            // of rebuilding, serialising and reparsing an identical ASS document on every publish.
            val reuseCached = isBest && check == AssCheck.VALID && cached?.meta?.origin == AssOrigin.ELRC.tag
            val cachedTimeline = if (reuseCached) runCatching { AssParser.timeline(cached!!) }.getOrNull() else null
            val (back, text) = if (cachedTimeline?.hasWords == true) cachedTimeline.toLyrics(l.source) to ""
                else viaAss(l, key, AssOrigin.ELRC, now())
            swap(l, back)
            if (isBest) {
                shownOrigin = AssOrigin.ELRC
                if (text.isNotEmpty() && (check != AssCheck.VALID || cached?.meta?.origin != AssOrigin.ELRC.tag)) {
                    AssStore.later { store.write(key.id, text) }
                }
                store.clearFailed(key.id)
                note = "ASS timeline from ${l.source.baseSource()} (original word timing)"
            }
        }

        if (best == null && planned == LyricsDecision.USE_CACHED_ASS && cached != null) {
            val tl = AssParser.timeline(cached)
            val base = syncedBase
            val source = base?.source?.baseSource() ?: cached.meta?.provider.orEmpty()
            if (tl.hasWords) {
                variants[LyricsKind.ELRC] = tl.toLyrics(
                    if (cached.meta?.origin == AssOrigin.WHISPER.tag) WHISPER_PREFIX + source else source
                )
                shownOrigin = if (cached.meta?.origin == AssOrigin.WHISPER.tag) AssOrigin.WHISPER else AssOrigin.ELRC
                note = if (shownOrigin == AssOrigin.WHISPER) "ASS timeline aligned with Whisper (${cached.meta?.confidence ?: 0}% of lines matched)" else "ASS lyrics loaded from cache"
            } else if (tl.lines.isNotEmpty()) {
                variants[LyricsKind.LRC] = tl.toLyrics(source)
                shownOrigin = AssOrigin.LRC
                note = "Line-synchronised ASS lyrics loaded from cache"
            }
        } else if (best == null && syncedBase != null) {
            // Line-synced lyrics also become an ASS document. No word tags are fabricated: ASS remains line-level
            // until genuine ELRC arrives or the user explicitly runs Whisper alignment.
            val (back, text) = viaAss(syncedBase, key, AssOrigin.LRC, now())
            swap(syncedBase, back)
            if (check != AssCheck.VALID || cached?.meta?.origin != AssOrigin.LRC.tag) {
                val baseHash = LyricsHash.of(syncedBase)
                AssStore.later {
                    // a Whisper result for exactly this lyric must never be overwritten by a queued line-level copy
                    val now = store.read(key.id)
                    if (now?.meta?.origin == AssOrigin.WHISPER.tag && now.meta?.textHash == baseHash) return@later
                    store.write(key.id, text)
                }
            }
            shownOrigin = AssOrigin.LRC
            note = "Line-synchronised lyrics converted to ASS (word timing not available)"
        }
        val whisperBase = if (planned == LyricsDecision.WHISPER_ALIGN) syncedBase else null
        return AssResolved(LyricsPack(variants, pack.edited, pack.err, extras), planned, shownOrigin, note, whisperBase)
    }

    /** The unmodified source transcript to send to Whisper; never returns a derived estimate or an already word-timed lyric. */
    fun whisperBase(pack: LyricsPack): Lyrics? {
        val all = pack.variants.values + pack.extras
        if (all.any { genuine(it) }) return null
        return all.firstOrNull { it.synced && !it.isGuess() && !it.isWhisper() }
    }
}
