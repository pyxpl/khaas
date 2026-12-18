package com.khaas.player

import com.khaas.player.lyrics.*
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Random
import kotlin.coroutines.cancellation.CancellationException

/** Download tests with a fake server: resume, cancel, bad checksum, retry, wrong sizes, tampering. No network. */
class WhisperModelStoreTests {
    private val data = ByteArray(400_000).also { Random(42).nextBytes(it) }
    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private val spec = ModelSpec("t.bin", "http://test/t.bin", sha(data), data.size.toLong())
    private fun dir(): File = Files.createTempDirectory("khaas-model").toFile()

    /** Stream that delivers [limit] bytes, then fails like a dropped connection. */
    private class DropStream(private val inner: InputStream, private var limit: Int) : InputStream() {
        override fun read(): Int = throw UnsupportedOperationException()
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (limit <= 0) throw IOException("connection reset")
            val n = inner.read(b, off, minOf(len, limit, 8192)); if (n > 0) limit -= n; return n
        }
    }

    private class Fake(val body: ByteArray, val ranges: Boolean = true) : ModelTransport {
        val asked = ArrayList<Long>()
        var dropAfter = -1; var dropTimes = 0
        var forceCode: Int? = null; var wrongRange = false
        override fun open(url: String, from: Long): ModelTransport.Reply {
            asked += from
            forceCode?.let { return ModelTransport.Reply(it, 0, null, ByteArrayInputStream(ByteArray(0))) }
            val start = if (ranges) from.toInt() else 0
            val part = body.copyOfRange(start, body.size)
            val code = if (ranges && from > 0) 206 else 200
            val cr = if (code == 206) "bytes ${if (wrongRange) start + 1 else start}-${body.size - 1}/${body.size}" else null
            var s: InputStream = ByteArrayInputStream(part)
            if (dropTimes > 0) { dropTimes--; s = DropStream(s, dropAfter) }
            return ModelTransport.Reply(code, part.size.toLong(), cr, s)
        }
    }

    private fun noSleep(): (Long) -> Unit = { }

    @Test fun freshDownloadIsVerifiedAndReused() {
        val d = dir(); val store = ModelStore(d, spec); val net = Fake(data)
        assertFalse(store.isReady())
        val progress = ArrayList<Long>()
        store.download(net, onProgress = { got, total -> progress += got; assertEquals(spec.sizeBytes, total) })
        assertTrue(store.isReady())
        assertEquals(spec.sizeBytes, store.file.length())
        assertEquals(spec.sizeBytes, progress.last())
        assertTrue(progress.zipWithNext().all { (a, b) -> a < b })
        assertFalse(File(d, "t.bin.part").exists())
        store.download(net)                                  // already there: never touches the network again
        assertEquals(1, net.asked.size)
    }

    @Test fun interruptedDownloadResumesFromTheBytesOnDisk() {
        val d = dir(); val store = ModelStore(d, spec); val net = Fake(data)
        net.dropAfter = 150_000; net.dropTimes = 1
        store.download(net, sleep = noSleep())
        assertTrue(store.isReady())
        assertEquals(2, net.asked.size)
        assertEquals(0L, net.asked[0])
        assertTrue("resumed from ${net.asked[1]}", net.asked[1] in 100_000L..150_000L)
        assertEquals(sha(data), ModelStore.sha256(store.file))
    }

    @Test fun serverThatIgnoresRangeRestartsCleanly() {
        val d = dir(); val store = ModelStore(d, spec); val net = Fake(data, ranges = false)
        net.dropAfter = 120_000; net.dropTimes = 1
        store.download(net, sleep = noSleep())
        assertTrue(store.isReady())
        assertEquals(sha(data), ModelStore.sha256(store.file))   // a 200 reply after a partial file must not be appended to it
    }

    @Test fun cancelKeepsThePartialFileAndTheNextCallResumes() {
        val d = dir(); val store = ModelStore(d, spec); val net = Fake(data)
        var calls = 0
        try { store.download(net, isCancelled = { calls++ > 3 }); fail() } catch (e: CancellationException) { }
        assertFalse(store.isReady())
        val kept = store.partialBytes()
        assertTrue("kept $kept", kept in 1 until spec.sizeBytes)
        store.download(net)
        assertTrue(store.isReady())
        assertEquals(kept, net.asked.last())
    }

    @Test fun cancelBeforeStartDoesNotTouchTheNetwork() {
        val net = Fake(data)
        try { ModelStore(dir(), spec).download(net, isCancelled = { true }); fail() } catch (e: CancellationException) { }
        assertEquals(0, net.asked.size)
    }

    @Test fun wrongChecksumIsRejectedDeletedAndNeverMarkedReady() {
        val d = dir(); val store = ModelStore(d, spec)
        val evil = data.copyOf().also { it[1000] = (it[1000] + 1).toByte() }
        try { store.download(Fake(evil), sleep = noSleep()); fail() } catch (e: ModelDownloadException) { assertFalse(e.retryable) }
        assertFalse(store.isReady())
        assertFalse(File(d, "t.bin").exists())
        assertEquals(0L, store.partialBytes())
    }

    @Test fun oversizedOrTruncatedDownloadsFail() {
        val store = ModelStore(dir(), spec)
        try { store.download(Fake(data + ByteArray(10)), sleep = noSleep()); fail() } catch (e: ModelDownloadException) { }
        assertFalse(store.isReady()); assertEquals(0L, store.partialBytes())
        val short = Fake(data.copyOf(250_000))
        try { store.download(short, attempts = 2, sleep = noSleep()); fail() } catch (e: ModelDownloadException) { }
        assertFalse(store.isReady())
    }

    @Test fun serverErrorsAreRetriedButClientErrorsAreNot() {
        val a = Fake(data).also { it.forceCode = 503 }
        try { ModelStore(dir(), spec).download(a, attempts = 3, sleep = noSleep()); fail() } catch (e: ModelDownloadException) { assertTrue(e.retryable) }
        assertEquals(3, a.asked.size)
        val b = Fake(data).also { it.forceCode = 404 }
        try { ModelStore(dir(), spec).download(b, attempts = 3, sleep = noSleep()); fail() } catch (e: ModelDownloadException) { assertFalse(e.retryable) }
        assertEquals(1, b.asked.size)
    }

    @Test fun aRangeReplyForTheWrongOffsetIsNotAppended() {
        val d = dir(); val store = ModelStore(d, spec); val net = Fake(data)
        net.dropAfter = 100_000; net.dropTimes = 1; net.wrongRange = true
        try { store.download(net, attempts = 2, sleep = noSleep()); fail() } catch (e: ModelDownloadException) { }
        assertFalse(store.isReady())
        // the bad partial data was thrown away, so a good server now gives a clean, verified file
        store.download(Fake(data), sleep = noSleep())
        assertTrue(store.isReady()); assertEquals(sha(data), ModelStore.sha256(store.file))
    }

    @Test fun aTamperedOrReplacedModelFileIsNoLongerReady() {
        val d = dir(); val store = ModelStore(d, spec)
        store.download(Fake(data))
        assertTrue(store.isReady())
        store.file.appendBytes(byteArrayOf(1))               // size changes
        assertFalse(store.isReady())
        store.delete(); store.download(Fake(data)); assertTrue(store.isReady())
        File(d, "t.bin.verified").delete()                   // no proof that it was ever checked
        assertFalse(store.isReady())
    }

    @Test fun deleteRemovesEverything() {
        val d = dir(); val store = ModelStore(d, spec)
        val net = Fake(data); net.dropAfter = 90_000; net.dropTimes = 1
        try { store.download(net, attempts = 1, sleep = noSleep()) } catch (e: IOException) { }
        assertTrue(store.partialBytes() > 0)
        store.delete()
        assertEquals(0L, store.sizeOnDisk())
    }

    @Test fun theShippedSpecIsTheMultilingualTinyModelWithAPinnedHash() {
        val s = WhisperSpec.TINY
        assertEquals("ggml-tiny.bin", s.fileName)                       // not ggml-tiny.en.bin
        assertEquals(64, s.sha256.length)
        assertTrue(s.url.contains("/resolve/") && !s.url.contains("/resolve/main/"))   // pinned revision, not a moving branch
        assertTrue(s.sizeBytes in 75_000_000L..80_000_000L)
    }
}
