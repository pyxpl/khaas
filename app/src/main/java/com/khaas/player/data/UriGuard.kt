package com.khaas.player.data

import android.content.Context
import android.net.Uri
import java.io.File

/** Guards file/content URIs crossing the app boundary. Never let external intents read Khaas private files. */
object UriGuard {
    fun allowExternal(uri: Uri, context: Context): Boolean {
        if (uri.scheme.equals("file", ignoreCase = true)) {
            val raw = uri.path ?: return false
            return try {
                val candidate = File(raw).canonicalFile
                val privateRoots = buildList {
                    add(File(context.applicationInfo.dataDir).canonicalFile)
                    runCatching { add(File(context.applicationInfo.deviceProtectedDataDir).canonicalFile) }
                    context.filesDir?.parentFile?.let { add(it.canonicalFile) }
                    context.noBackupFilesDir?.parentFile?.let { add(it.canonicalFile) }
                    context.cacheDir?.parentFile?.let { add(it.canonicalFile) }
                }.distinctBy { it.path }
                privateRoots.none { root -> candidate == root || candidate.path.startsWith(root.path + File.separator) }
            } catch (_: Exception) { false }
        }
        return uri.scheme.equals("content", ignoreCase = true) || uri.scheme.equals("android.resource", ignoreCase = true)
    }

    fun restoredSkinUri(value: String?): String? {
        if (value.isNullOrBlank()) return null
        return runCatching {
            val uri = Uri.parse(value)
            value.takeIf { uri.scheme.equals("content", ignoreCase = true) && !uri.authority.isNullOrBlank() }
        }.getOrNull()
    }
}
