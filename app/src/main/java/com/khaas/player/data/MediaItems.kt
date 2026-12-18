package com.khaas.player.data

import android.content.ContentUris
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

fun Track.toMediaItem(): MediaItem = MediaItem.Builder()
    .setMediaId(mediaId.toString()).setUri(uri)
    .setMediaMetadata(
        MediaMetadata.Builder().setTitle(title).setArtist(artist).setAlbumTitle(album)
            .setArtworkUri(audioUri(mediaId))
            .build()
    ).build()

/** Items for [ids], in that order. Chunked to stay under SQLite's variable limit. */
suspend fun Db.itemsFor(ids: List<Long>): List<MediaItem> {
    val rows = withContext(Dispatchers.IO) { ids.chunked(500).flatMap { tracks().byIds(it) } }
    return withContext(Dispatchers.Default) { val m = rows.associateBy { it.mediaId }; ids.mapNotNull { m[it] }.map { it.toMediaItem() } }
}
