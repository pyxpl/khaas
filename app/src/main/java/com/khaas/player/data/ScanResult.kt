package com.khaas.player.data

/** Outcome of a library scan, so the UI can tell the user what happened instead of silently showing an empty list. */
sealed interface ScanResult {
    data class Ok(val total: Int, val visible: Int, val added: Int, val removed: Int, val ms: Long, val note: String? = null) : ScanResult {
        fun message(): String = note ?: "$total songs ($visible shown) · +$added −$removed · ${ms} ms"
    }
    data class Failed(val reason: String) : ScanResult

    companion object {
        /** MediaStore returning nothing while we already hold a library almost always means a glitch, not a wipe. */
        fun looksLikeGlitch(found: Int, existing: Int) = found == 0 && existing > 0
    }
}
