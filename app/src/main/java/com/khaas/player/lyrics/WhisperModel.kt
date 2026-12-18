package com.khaas.player.lyrics

import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import kotlin.coroutines.cancellation.CancellationException

/** One downloadable model file: where it comes from, its exact size and its SHA-256. */
class ModelSpec(val fileName: String, val url: String, val sha256: String, val sizeBytes: Long)

/** Fixed, version-pinned multilingual Whisper Tiny model; never silently falls back to tiny.en. */
object WhisperSpec {
    const val FILE_NAME = "ggml-tiny.bin"
    const val URL = "https://huggingface.co/ggerganov/whisper.cpp/resolve/5359861c739e955e79d9a303bcbc70fb988958b1/ggml-tiny.bin"
    const val SHA256 = "be07e048e1e599ad46341c8d2a135645097a538221678b7acdd1b1919c6e1b21"
    const val SIZE_BYTES = 77_691_713L
    const val LABEL = "Whisper Tiny multilingual"
    val TINY = ModelSpec(FILE_NAME, URL, SHA256, SIZE_BYTES)
}

class ModelDownloadException(message: String, val retryable: Boolean) : IOException(message)

interface ModelTransport {
    class Reply(
        val code: Int,
        val contentLength: Long,
        val contentRange: String?,
        val stream: InputStream,
        private val onClose: () -> Unit = {}
    ) : Closeable {
        override fun close() {
            runCatching { stream.close() }
            onClose()
        }
    }

    fun open(url: String, from: Long): Reply
}

/** Private app-storage cache with resumable download and a full SHA-256 check before use. */
class ModelStore(private val dir: File, private val spec: ModelSpec = WhisperSpec.TINY) {
    val file: File get() = File(dir, spec.fileName)
    private val part: File get() = File(dir, "${spec.fileName}.part")
    private val marker: File get() = File(dir, "${spec.fileName}.verified")

    /** Fast UI check only. Executable use must call verify() to hash the actual bytes again. */
    @Synchronized fun isReady(): Boolean {
        val f = file
        if (!f.isFile || f.length() != spec.sizeBytes) return false
        val expectedMarker = "${f.length()}:${spec.sha256}"
        return runCatching { marker.readText(Charsets.UTF_8).trim() == expectedMarker }.getOrDefault(false)
    }

    /** Recomputes SHA-256 from disk; the marker is not trusted because shared storage can be modified externally. */
    @Synchronized fun verify(): Boolean {
        val f = file
        if (!f.isFile || f.length() != spec.sizeBytes) return false
        return try {
            val actual = sha256(f)
            if (!actual.equals(spec.sha256, ignoreCase = true)) {
                marker.delete()
                false
            } else {
                val expectedMarker = "${f.length()}:${spec.sha256}"
                if (!marker.isFile || marker.readText(Charsets.UTF_8).trim() != expectedMarker)
                    marker.writeText(expectedMarker, Charsets.UTF_8)
                true
            }
        } catch (_: IOException) { false }
    }

    fun partialBytes(): Long = part.takeIf(File::isFile)?.length() ?: 0L
    fun sizeOnDisk(): Long = (file.takeIf(File::isFile)?.length() ?: 0L) + partialBytes()

    /** Copies a verified model from [from] into this store (temp file, size check, then rename). */
    @Synchronized fun copyFrom(from: ModelStore): Boolean {
        if (verify()) return true
        if (!from.verify()) return false
        return try {
            dir.mkdirs()
            val tmp = File(dir, "${spec.fileName}.copy")
            from.file.inputStream().use { i -> tmp.outputStream().use { o -> i.copyTo(o, 256 * 1024) } }
            if (tmp.length() != spec.sizeBytes || !sha256(tmp).equals(spec.sha256, true)) { tmp.delete(); return false }
            val backup = File(dir, "${spec.fileName}.copy.bak")
            if (file.exists() && !file.renameTo(backup)) { tmp.delete(); return false }
            if (!tmp.renameTo(file)) {
                if (backup.exists()) backup.renameTo(file)
                tmp.delete(); return false
            }
            marker.writeText("${file.length()}:${spec.sha256}", Charsets.UTF_8)
            val good = verify()
            if (good) backup.delete() else { file.delete(); backup.renameTo(file) }
            good
        } catch (e: java.io.IOException) { false }
    }

    @Synchronized fun delete() {
        file.delete()
        part.delete()
        marker.delete()
    }

    @Synchronized fun download(
        transport: ModelTransport,
        isCancelled: () -> Boolean = { false },
        onProgress: (got: Long, total: Long) -> Unit = { _, _ -> },
        attempts: Int = 3,
        sleep: (Long) -> Unit = { Thread.sleep(it) }
    ) {
        if (verify()) return
        dir.mkdirs()
        var last: Exception? = null
        repeat(attempts.coerceAtLeast(1)) { attempt ->
            if (isCancelled()) throw CancellationException("Whisper download cancelled")
            try {
                downloadAttempt(transport, isCancelled, onProgress)
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: ModelDownloadException) {
                last = e
                if (!e.retryable) throw e
            } catch (e: IOException) {
                last = e
            }
            if (attempt + 1 < attempts) sleep(750L * (attempt + 1))
        }
        throw ModelDownloadException("Whisper download failed: ${last?.message ?: "unknown error"}", true)
    }

    private fun downloadAttempt(
        transport: ModelTransport,
        isCancelled: () -> Boolean,
        onProgress: (Long, Long) -> Unit
    ) {
        var offset = partialBytes()
        if (offset > spec.sizeBytes) {
            part.delete()
            offset = 0L
        }
        transport.open(spec.url, offset).use { reply ->
            when (reply.code) {
                200 -> if (offset > 0L) { part.delete(); offset = 0L }
                206 -> {
                    val rangeStart = Regex("bytes\\s+(\\d+)-", RegexOption.IGNORE_CASE)
                        .find(reply.contentRange.orEmpty())?.groupValues?.get(1)?.toLongOrNull()
                    if (offset <= 0L || rangeStart != offset) {
                        part.delete()
                        throw ModelDownloadException("server returned an unexpected byte range", true)
                    }
                }
                416 -> {
                    if (offset == spec.sizeBytes) {
                        verifyAndCommit()
                        return
                    }
                    part.delete()
                    throw ModelDownloadException("server refused to resume the partial download", true)
                }
                in 400..499 -> throw ModelDownloadException("download returned HTTP ${reply.code}", false)
                else -> throw ModelDownloadException("download returned HTTP ${reply.code}", true)
            }

            val expectedTotal = if (reply.contentLength >= 0L) offset + reply.contentLength else -1L
            if (expectedTotal > 0L && expectedTotal != spec.sizeBytes) {
                if (expectedTotal > spec.sizeBytes) throw ModelDownloadException("model artifact is larger than expected", false)
                // A partial response may report only remaining bytes; it still must end at the known artifact size.
            }
            FileOutputStream(part, offset > 0L).use { out ->
                val buffer = ByteArray(64 * 1024)
                var received = offset
                while (true) {
                    if (isCancelled()) throw CancellationException("Whisper download cancelled")
                    val count = reply.stream.read(buffer)
                    if (count < 0) break
                    if (count == 0) continue
                    received += count
                    if (received > spec.sizeBytes) {
                        out.close()
                        part.delete()
                        throw ModelDownloadException("model artifact exceeded the expected size", false)
                    }
                    out.write(buffer, 0, count)
                    onProgress(received, spec.sizeBytes)
                }
                out.fd.sync()
                if (received != spec.sizeBytes) throw ModelDownloadException("download incomplete ($received bytes)", true)
            }
        }
        verifyAndCommit()
    }

    private fun verifyAndCommit() {
        if (!part.isFile || part.length() != spec.sizeBytes) {
            part.delete()
            throw ModelDownloadException("model size verification failed", true)
        }
        val actual = sha256(part)
        if (!actual.equals(spec.sha256, ignoreCase = true)) {
            part.delete()
            throw ModelDownloadException("Whisper model SHA-256 verification failed", false)
        }
        if (file.exists() && !file.delete()) throw ModelDownloadException("could not replace old model", false)
        if (!part.renameTo(file)) throw ModelDownloadException("could not finalise model file", false)
        marker.writeText("${file.length()}:${spec.sha256}", Charsets.UTF_8)
    }

    companion object {
        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (count > 0) digest.update(buffer, 0, count)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
