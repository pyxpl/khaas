package com.khaas.player.lyrics

import android.os.Process
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import kotlin.coroutines.coroutineContext

/** Owns one native Whisper context; it is reused during alignment and released shortly after idle. */
object WhisperEngine {
    private const val IDLE_RELEASE_MS = 45_000L
    private val mutex = Mutex()
    private val idleScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var nativeHandle = 0L
    private var modelPath: String? = null
    private var idleRelease: Job? = null

    fun threads(powerSaver: Boolean): Int = if (powerSaver) 1 else
        (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)

    @OptIn(InternalCoroutinesApi::class)
    suspend fun <T> withModel(model: File, powerSaver: Boolean, block: suspend (AsrEngine) -> T): T = mutex.withLock {
        idleRelease?.cancel()
        idleRelease = null
        check(WhisperNative.available()) { "Whisper native engine is unavailable on this device" }
        if (nativeHandle == 0L || modelPath != model.absolutePath) {
            releaseLocked()
            nativeHandle = WhisperNative.init(model.absolutePath)
            check(nativeHandle != 0L) { "Whisper could not load the downloaded model" }
            modelPath = model.absolutePath
        }
        val handle = nativeHandle
        val job = coroutineContext[Job]
        val cancellationHook = job?.invokeOnCompletion(onCancelling = true, invokeImmediately = true) { cause ->
            if (cause != null && nativeHandle == handle) runCatching { WhisperNative.cancel(handle) }
        }
        val oldPriority = runCatching { Process.getThreadPriority(Process.myTid()) }.getOrNull()
        try {
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) }
            val nThreads = threads(powerSaver)
            block(AsrEngine { pcm, lang, prompt ->
                if (job?.isActive == false) null
                else {
                    // Clear a previous run's cancellation flag before entering native code. A new cancellation after this
                    // point remains visible to whisper.cpp's abort callback.
                    WhisperNative.resetCancel(handle)
                    if (job?.isActive == false) null
                    else WhisperNative.transcribe(handle, pcm, lang, prompt, nThreads)
                }
            })
        } finally {
            cancellationHook?.dispose()
            if (oldPriority != null) runCatching { Process.setThreadPriority(oldPriority) }
            scheduleReleaseLocked()
        }
    }

    private fun scheduleReleaseLocked() {
        idleRelease?.cancel()
        idleRelease = idleScope.launch {
            delay(IDLE_RELEASE_MS)
            mutex.withLock { releaseLocked() }
        }
    }

    private fun releaseLocked() {
        idleRelease?.cancel()
        idleRelease = null
        if (nativeHandle != 0L) runCatching { WhisperNative.free(nativeHandle) }
        nativeHandle = 0L
        modelPath = null
    }

    /** Called from onTrimMemory. A context that is transcribing is never freed under it; an idle one goes at "running low" or worse. */
    fun trimMemory(level: Int) {
        val free = mutex.tryLock()
        if (!free) return
        try { if (WhisperMemory.shouldRelease(level, inUse = false)) releaseLocked() } finally { mutex.unlock() }
    }

    suspend fun unload() {
        mutex.withLock { releaseLocked() }
    }
}
