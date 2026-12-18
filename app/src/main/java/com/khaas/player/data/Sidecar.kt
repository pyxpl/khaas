package com.khaas.player.data

import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import com.khaas.player.lyrics.findSidecarFile
import java.io.File

/**
 * "Save next to the music": lyrics as `Song.lrc` and covers as `cover.jpg` in the song's own folder, so they live with the music
 * instead of in the app cache (and are picked up by other players). Needs "All files access", which the user grants in system settings.
 */
object Sidecar {
    fun allowed(wanted: Boolean): Boolean = wanted && Environment.isExternalStorageManager()

    /** Lyric files next to a song are always read once the user has granted "All files access" (no extra switch needed). */
    fun canRead(): Boolean = Environment.isExternalStorageManager()

    @Suppress("DEPRECATION")
    fun audioFile(ctx: Context, id: Long): File? = runCatching {
        ctx.contentResolver.query(audioUri(id), arrayOf(MediaStore.Audio.Media.DATA), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.let { File(it) } else null
        }
    }.getOrNull()

    fun lrcFile(ctx: Context, id: Long): File? {
        val f = audioFile(ctx, id) ?: return null
        val dir = f.parentFile ?: return null
        return findSidecarFile(dir, f.nameWithoutExtension, "lrc") ?: File(dir, f.nameWithoutExtension + ".lrc")
    }

    /** Word-timed lyrics (enhanced LRC) next to the song: `Song.elrc`. */
    fun elrcFile(ctx: Context, id: Long): File? {
        val f = audioFile(ctx, id) ?: return null
        val dir = f.parentFile ?: return null
        return findSidecarFile(dir, f.nameWithoutExtension, "elrc") ?: File(dir, f.nameWithoutExtension + ".elrc")
    }

    /**
     * Writes `Song.elrc` into the song's own folder (UTF-8, same base name as the music file) so the word-synced lyrics live with the music
     * and other players / reinstalls find them. An existing file is only replaced when [overwrite] is true (the user's own edit).
     * Returns the file, or null when nothing was written (no permission, folder not writable, or a file is already there).
     */
    fun writeElrc(ctx: Context, id: Long, text: String, overwrite: Boolean): File? {
        if (!canRead() || text.isBlank()) return null
        val f = elrcFile(ctx, id) ?: return null
        if (f.isFile && !overwrite) return null
        return runCatching {
            f.writeText(text, Charsets.UTF_8)
            android.media.MediaScannerConnection.scanFile(ctx, arrayOf(f.absolutePath), null, null)
            f
        }.getOrNull()
    }

    private val coverNames = listOf("cover.jpg", "folder.jpg", "front.jpg", "albumart.jpg", "cover.png", "folder.png")

    fun existingCover(ctx: Context, id: Long): File? {
        val dir = audioFile(ctx, id)?.parentFile ?: return null
        return coverNames.map { File(dir, it) }.firstOrNull { it.isFile }
    }

    /** Never overwrites a cover the user already has. */
    fun writeCover(ctx: Context, id: Long, bytes: ByteArray) {
        val dir = audioFile(ctx, id)?.parentFile ?: return
        if (coverNames.any { File(dir, it).isFile }) return
        File(dir, "cover.jpg").writeBytes(bytes)
    }
}
