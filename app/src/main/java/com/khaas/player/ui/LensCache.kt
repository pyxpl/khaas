package com.khaas.player.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color as AColor
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Everything the Lens look needs that is expensive to compute is computed ONCE and kept on disk, then only read back:
 *  - glass edge sprites (rim light, bevel, colour fringe), baked pixel by pixel
 *
 * Where it lives:
 *  1. Private app storage: internal app storage, files/khaas/lens-cache/v1  (never purged by Android,
 *     unlike the normal cache folder, and removed only by "Clear lens cache" or by uninstalling).
 *  2. A copy in the folder you gave Khaas access to (Khaas/LensCache/v1), if you chose one: a reinstall or "Clear data"
 *     restores from there instead of baking again.
 */
object LensCache {
    fun dir(ctx: Context): File = File(ctx.filesDir, "khaas/lens-cache/v1").apply { mkdirs() }

    /** Short tag of this install (app version + install time). Baked file names carry it, so an old install's files never match. */
    fun tag(ctx: Context): String = InstallStamp.get(ctx).hashCode().toUInt().toString(16)

    /** Every install / update gets a fresh set: when the stamp changed since the last run, the old baked files are deleted. */
    @Synchronized fun ensureInstall(ctx: Context) {
        if (InstallStamp.changed(ctx, "lens")) { clear(ctx); InstallStamp.accept(ctx, "lens") }
    }

    fun sizeBytes(ctx: Context): Long = dir(ctx).listFiles()?.sumOf { it.length() } ?: 0L

    fun clear(ctx: Context) { dir(ctx).listFiles()?.forEach { it.delete() } }

    // ----- mirror to the user-chosen folder (SAF) -----
    private fun treeDir(ctx: Context, treeUri: String, create: Boolean): DocumentFile? = runCatching {
        val root = DocumentFile.fromTreeUri(ctx, Uri.parse(treeUri)) ?: return@runCatching null
        fun child(p: DocumentFile, n: String) = p.findFile(n) ?: if (create) p.createDirectory(n) else null
        child(root, "Khaas")?.let { child(it, "LensCache") }?.let { child(it, "v1") }
    }.getOrNull()

    /** Brings back files that exist in the chosen folder but not in private storage (after reinstall / cleared data). */
    fun restoreFrom(ctx: Context, treeUri: String?) {
        if (treeUri.isNullOrBlank()) return
        runCatching {
            val src = treeDir(ctx, treeUri, create = false) ?: return
            val dst = dir(ctx)
            for (f in src.listFiles()) {
                val name = f.name ?: continue
                val out = File(dst, name)
                if (out.isFile || !f.isFile) continue
                ctx.contentResolver.openInputStream(f.uri)?.use { i -> out.outputStream().use { o -> i.copyTo(o) } }
            }
        }
    }

    /** Copies private files that are missing in the chosen folder. Cheap when everything is already there. */
    fun mirrorTo(ctx: Context, treeUri: String?) {
        if (treeUri.isNullOrBlank()) return
        runCatching {
            val dst = treeDir(ctx, treeUri, create = true) ?: return
            val have = dst.listFiles().mapNotNull { it.name }.toHashSet()
            for (f in dir(ctx).listFiles() ?: emptyArray()) {
                if (f.name in have) continue
                val t = dst.createFile("application/octet-stream", f.name) ?: continue
                ctx.contentResolver.openOutputStream(t.uri)?.use { o -> f.inputStream().use { it.copyTo(o) } }
            }
        }
    }
}
