package com.khaas.player

import com.khaas.player.lyrics.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The resolver and the cache with a REAL AssStore on disk: validity, invalidation after edits, stale files, priority, races. */
class AssCacheResolverTests {
    private val key = SongKey(5, "Tum Hi Ho", "Arijit Singh", 240_000)
    private fun store() = AssStore(Files.createTempDirectory("khaas-ass").toFile())
    private fun lrc(vararg t: Pair<Long, String>) = Lyrics(t.map { LyricLine(it.first, it.second) }, true, "LRCLIB")
    private val base get() = lrc(1000L to "tera naam hai", 5000L to "mera dil tera hai", 9000L to "bas itna kaafi")
    private fun pack(l: Lyrics) = LyricsPack(mapOf(LyricsKind.LRC to l))

    /** What WhisperRunner writes after an accepted alignment. */
    private fun storeWhisper(s: AssStore, k: SongKey, source: Lyrics, confidence: Int = 100) {
        val timed = Lyrics(source.lines.map { ln ->
            val toks = ln.text.split(' ')
            ln.copy(words = toks.mapIndexed { i, t -> LyricWord(ln.timeMs + 100 + i * 400L, t + if (i < toks.size - 1) " " else "", ln.timeMs + 100 + i * 400L + 320L) }, endMs = ln.timeMs + 100 + toks.size * 400L)
        }, true, source.source)
        val meta = AssMeta(k.id, k.title, k.artist, k.durMs, AssOrigin.WHISPER.tag, source.source, "hi", LyricsHash.of(source), ASS_GEN_VERSION, 1L, confidence)
        assertTrue(s.write(k.id, AssWriter.write(AssBuilder.build(LyricsTimeline.fromLyrics(timed, k.durMs), meta))))
    }

    @Test fun validWhisperCacheIsUsedAndTheSourceStaysUntouched() {
        val s = store(); val src = base; storeWhisper(s, key, src)
        val r = AssResolver(s).resolve(pack(src), key)
        assertEquals(LyricsDecision.USE_CACHED_ASS, r.decision)
        assertEquals(AssOrigin.WHISPER, r.origin)
        val shown = r.pack.variants.getValue(LyricsKind.ELRC)
        assertTrue(shown.isWhisper() && shown.wordSynced)
        assertEquals(3, shown.lines[0].words!!.size)
        assertEquals("tera naam hai", shown.lines[0].text)
        assertNull(r.whisperBase)
        // the provider lyric in the pack is exactly what went in: no words added, same lines
        assertTrue(r.pack.variants.getValue(LyricsKind.LRC).lines.all { it.words == null })
        assertEquals(LyricsHash.of(src), LyricsHash.of(pack(src).variants.getValue(LyricsKind.LRC)))
    }

    @Test fun editingTheLyricTextInvalidatesTheCachedAss() {
        val s = store(); storeWhisper(s, key, base)
        val edited = lrc(1000L to "tera naam hai", 5000L to "mera dil tera hai!!", 9000L to "bas itna kaafi")
        val r = AssResolver(s).resolve(pack(edited), key)
        assertEquals(LyricsDecision.WHISPER_ALIGN, r.decision)           // stale words are not shown for the edited text
        assertFalse(r.pack.variants.values.any { it.isWhisper() })
        assertEquals(LyricsHash.of(edited), LyricsHash.of(r.whisperBase!!))
        AssStore.flush()
        val onDisk = s.read(key.id)!!
        assertEquals(AssOrigin.LRC.tag, onDisk.meta!!.origin)            // the Whisper file was replaced by a line-level one
        assertFalse(AssParser.timeline(onDisk).hasWords)
    }

    @Test fun editingTheLineTimingInvalidatesToo() {
        val s = store(); storeWhisper(s, key, base)
        val moved = lrc(1500L to "tera naam hai", 5000L to "mera dil tera hai", 9000L to "bas itna kaafi")
        assertEquals(LyricsDecision.WHISPER_ALIGN, AssResolver(s).resolve(pack(moved), key).decision)
    }

    @Test fun genuineElrcAlwaysBeatsACachedWhisperResult() {
        val s = store(); storeWhisper(s, key, base)
        val elrc = Lyrics(parseLrc("[00:01.00]<00:01.00>tera <00:01.50>naam <00:02.00>hai<00:02.50>\n[00:05.00]<00:05.00>mera <00:05.40>dil <00:05.80>tera <00:06.20>hai<00:06.60>"), true, "Embedded")
        val p = LyricsPack(mapOf(LyricsKind.LRC to base, LyricsKind.ELRC to elrc))
        val r = AssResolver(s).resolve(p, key)
        assertEquals(LyricsDecision.CONVERT_LOCAL_ELRC, r.decision)
        assertEquals(AssOrigin.ELRC, r.origin)
        assertFalse(r.pack.variants.getValue(LyricsKind.ELRC).isWhisper())
        assertEquals(1000L, r.pack.variants.getValue(LyricsKind.ELRC).lines[0].words!![0].startMs)
        AssStore.flush()
        assertEquals(AssOrigin.ELRC.tag, s.read(key.id)!!.meta!!.origin)   // the cache now holds the real timing
    }

    @Test fun editedWordTimingRewritesTheElrcDerivedAss() {
        val s = store(); val res = AssResolver(s)
        val text1 = "[00:01.00]<00:01.00>tera <00:01.50>naam <00:02.00>hai<00:02.50>"
        res.resolve(LyricsPack(mapOf(LyricsKind.ELRC to Lyrics(parseLrc(text1), true, "Embedded"))), key); AssStore.flush()
        val h1 = s.read(key.id)!!.meta!!.textHash
        val text2 = "[00:01.00]<00:01.00>tera <00:01.80>naam <00:02.00>hai<00:02.50>"      // the person nudged one word
        val edited = Lyrics(parseLrc(text2), true, "Edited")
        res.resolve(LyricsPack(mapOf(LyricsKind.ELRC to edited), edited = LyricsKind.ELRC), key); AssStore.flush()
        val doc = s.read(key.id)!!
        assertNotEquals(h1, doc.meta!!.textHash)
        assertEquals(1800L, AssParser.timeline(doc).lines[0].words[1].startMs)
    }

    @Test fun aFileThatBelongsToAnotherSongIsNeverUsed() {
        val s = store(); storeWhisper(s, key, base)
        val other = SongKey(5, "Completely Different", "Someone Else", 240_000)       // same MediaStore id, different song
        val r = AssResolver(s).resolve(pack(base), other)
        assertEquals(LyricsDecision.WHISPER_ALIGN, r.decision)
        assertFalse(r.pack.variants.values.any { it.isWhisper() })
        val wrongLength = SongKey(5, key.title, key.artist, 300_000)
        assertEquals(LyricsDecision.WHISPER_ALIGN, AssResolver(s).resolve(pack(base), wrongLength).decision)
    }

    @Test fun anOlderGenerationOrACorruptFileIsIgnoredWithoutCrashing() {
        val s = store(); storeWhisper(s, key, base)
        val f = s.fileFor(key.id)
        f.writeText(f.readText().replace("; Khaas-Gen: $ASS_GEN_VERSION", "; Khaas-Gen: 0"))
        assertEquals(LyricsDecision.WHISPER_ALIGN, AssResolver(s).resolve(pack(base), key).decision)
        AssStore.flush()                                                     // the resolver queued a fresh line-level file; let it land before corrupting
        f.writeBytes(ByteArray(300) { (it * 7).toByte() })
        assertEquals(LyricsDecision.WHISPER_ALIGN, AssResolver(s).resolve(pack(base), key).decision)
        AssStore.flush()                                                     // again wait for the rebuilt file before emptying it
        f.writeText(""); assertNull(s.read(key.id))
    }

    @Test fun aRejectedAlignmentIsNotRetriedUntilTheLyricsChange() {
        val s = store(); val res = AssResolver(s)
        s.markFailed(key.id, LyricsHash.of(base))
        assertEquals(LyricsDecision.LINE_SYNC_ONLY, res.resolve(pack(base), key).decision)
        val edited = lrc(1000L to "tera naam hai", 5000L to "mera dil tera hai", 9000L to "bas itna kaafi ji")
        assertEquals(LyricsDecision.WHISPER_ALIGN, res.resolve(pack(edited), key).decision)
        AssStore.flush()                                                     // both queued line-level files have landed; the newest one is for the edited lyrics
        s.clearFailed(key.id)
        assertEquals(LyricsDecision.WHISPER_ALIGN, res.resolve(pack(base), key).decision)
    }

    @Test fun whisperIsNotOfferedWhenNotAllowed() {
        assertEquals(LyricsDecision.LINE_SYNC_ONLY, AssResolver(store()).resolve(pack(base), key, whisperAllowed = false).decision)
    }

    @Test fun lineSyncedLyricsBecomeALineLevelAssWithoutFakeWordTiming() {
        val s = store()
        val r = AssResolver(s).resolve(pack(base), key)
        assertEquals(LyricsDecision.WHISPER_ALIGN, r.decision)
        assertEquals(base.lines.size, r.pack.variants.getValue(LyricsKind.LRC).lines.size)
        assertFalse(r.pack.variants.getValue(LyricsKind.LRC).wordSynced)
        AssStore.flush()
        val text = s.fileFor(key.id).readText()
        assertFalse(text.contains("\\kf")); assertFalse(Regex("""\{\\k\d""").containsMatchIn(text))
        assertTrue(text.contains("; Khaas-Origin: LRC"))
    }

    @Test fun aQueuedLineLevelWriteNeverOverwritesAFinishedWhisperResult() {
        val s = store()
        val gate = CountDownLatch(1)
        AssStore.later { gate.await(5, TimeUnit.SECONDS) }                   // hold the writer thread
        AssResolver(s).resolve(pack(base), key)                              // queues a line-level copy behind the blocker
        storeWhisper(s, key, base)                                           // Whisper finishes in the meantime
        gate.countDown(); AssStore.flush()
        assertEquals(AssOrigin.WHISPER.tag, s.read(key.id)!!.meta!!.origin)
    }

    @Test fun deleteRemovesTheFileAndTheFailureMarker() {
        val s = store(); storeWhisper(s, key, base); s.markFailed(key.id, "x")
        s.delete(key.id)
        assertNull(s.read(key.id)); assertFalse(s.hasFailed(key.id, "x"))
    }

    @Test fun sameInputsGiveByteIdenticalAss() {
        val a = AssResolver(store(), now = { 1L }); val b = AssResolver(store(), now = { 1L })
        val elrc = Lyrics(parseLrc("[00:01.00]<00:01.00>tera <00:01.50>naam<00:02.50>"), true, "Embedded")
        assertEquals(a.viaAss(elrc, key, AssOrigin.ELRC, 1L).second, b.viaAss(elrc, key, AssOrigin.ELRC, 1L).second)
    }
}
