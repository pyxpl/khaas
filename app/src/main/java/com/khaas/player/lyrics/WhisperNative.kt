package com.khaas.player.lyrics

/** JNI bridge to whisper.cpp. All blocking calls are made from a background coroutine. */
internal object WhisperNative {
    @Volatile private var loaded: Boolean? = null

    fun available(): Boolean = loaded ?: synchronized(this) {
        loaded ?: runCatching {
            System.loadLibrary("khaas_whisper")
            true
        }.getOrDefault(false).also { loaded = it }
    }

    external fun init(modelPath: String): Long
    external fun free(handle: Long)
    external fun cancel(handle: Long)
    external fun resetCancel(handle: Long)
    external fun transcribe(handle: Long, pcm: FloatArray, lang: String, prompt: String, threads: Int): String?
}
