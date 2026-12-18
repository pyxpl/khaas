package com.khaas.player.playback

import android.app.NotificationChannel
import android.app.PendingIntent
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Size
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.media3.common.Player
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.ListeningExecutorService
import com.google.common.util.concurrent.MoreExecutors
import com.khaas.player.R
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Executors
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * "Khaas notification": a normal notification with its own layout (cover, transport controls, configured extra action,
 * plus Up next / Download lyrics / Edit shortcuts in the expanded view). Android's own media card remains a separate option.
 */
@UnstableApi
class KhaasNotificationProvider(private val ctx: Context) : MediaNotification.Provider {
    @Volatile private var artId: Long? = null
    @Volatile private var art: Bitmap? = null
    private val artGeneration = AtomicLong(0L)
    private val artExecutor = ThreadPoolExecutor(
        1, 1, 30L, TimeUnit.SECONDS, ArrayBlockingQueue<Runnable>(1),
        { task: Runnable -> Thread(task, "khaas-notification-art").apply { isDaemon = true } },
        ThreadPoolExecutor.DiscardOldestPolicy()
    ).apply { allowCoreThreadTimeOut(true) }

    override fun createNotification(
        session: MediaSession, customLayout: ImmutableList<CommandButton>,
        actionFactory: MediaNotification.ActionFactory, onNotificationChangedCallback: MediaNotification.Provider.Callback
    ): MediaNotification {
        ensureChannel()
        val id = session.player.currentMediaItem?.mediaId?.toLongOrNull()
        if (id != null && id != artId) {
            artId = id; art = null
            val generation = artGeneration.incrementAndGet()
            artExecutor.execute {
                val b = runCatching { ctx.contentResolver.loadThumbnail(com.khaas.player.data.audioUri(id), Size(320, 320), null) }.getOrNull()
                if (b != null && artGeneration.get() == generation && artId == id) {
                    art = b
                    Handler(Looper.getMainLooper()).post {
                        if (artGeneration.get() == generation) onNotificationChangedCallback.onNotificationChanged(build(session, customLayout, actionFactory))
                    }
                }
            }
        }
        return build(session, customLayout, actionFactory)
    }

    override fun handleCustomCommand(session: MediaSession, action: String, extras: Bundle): Boolean = false

    fun shutdown() {
        artGeneration.incrementAndGet()
        artExecutor.shutdownNow()
    }

    private fun build(session: MediaSession, customLayout: ImmutableList<CommandButton>, f: MediaNotification.ActionFactory): MediaNotification {
        val player = session.player
        val md = player.mediaMetadata
        val title = md.title?.toString() ?: "Khaas"
        val artist = md.artist?.toString() ?: ""
        val playing = player.playWhenReady
        fun media(icon: Int, label: String, cmd: Int) = f.createMediaAction(session, IconCompat.createWithResource(ctx, icon), label, cmd)
        val prev = media(R.drawable.ic_n_prev, "Previous", Player.COMMAND_SEEK_TO_PREVIOUS)
        val toggle = media(if (playing) R.drawable.ic_n_pause else R.drawable.ic_n_play, if (playing) "Pause" else "Play", Player.COMMAND_PLAY_PAUSE)
        val next = media(R.drawable.ic_n_next, "Next", Player.COMMAND_SEEK_TO_NEXT)
        val extra = customLayout.firstOrNull { it.sessionCommand != null }?.let { b ->
            f.createCustomAction(session, IconCompat.createWithResource(ctx, b.iconResId), b.displayName, b.sessionCommand!!.customAction, b.sessionCommand!!.customExtras)
        }
        fun views(layout: Int, big: Boolean): RemoteViews = RemoteViews(ctx.packageName, layout).also { r ->
            r.setTextViewText(R.id.n_title, title); r.setTextViewText(R.id.n_artist, artist)
            art?.let { r.setImageViewBitmap(R.id.n_art, it) }
            r.setImageViewResource(R.id.n_play, if (playing) R.drawable.ic_n_pause else R.drawable.ic_n_play)
            r.setOnClickPendingIntent(R.id.n_play, toggle.actionIntent)
            if (big) {
                r.setOnClickPendingIntent(R.id.n_prev, prev.actionIntent)
                r.setOnClickPendingIntent(R.id.n_next, next.actionIntent)
                r.setOnClickPendingIntent(R.id.n_queue, notificationAction(PlaybackCmd.NOTIF_UP_NEXT, 1101))
                r.setOnClickPendingIntent(R.id.n_download, notificationAction(PlaybackCmd.NOTIF_DOWNLOAD_LYRICS, 1102))
                r.setOnClickPendingIntent(R.id.n_edit, notificationAction(PlaybackCmd.NOTIF_EDIT_LYRICS, 1103))
                if (extra != null) {
                    r.setImageViewResource(R.id.n_extra, customLayout.first { it.sessionCommand != null }.iconResId)
                    r.setOnClickPendingIntent(R.id.n_extra, extra.actionIntent)
                } else r.setViewVisibility(R.id.n_extra, android.view.View.GONE)
            } else r.setOnClickPendingIntent(R.id.n_next_s, next.actionIntent)
        }
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_khaas).setContentTitle(title).setContentText(artist).setLargeIcon(art)
            .setContentIntent(session.sessionActivity)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(views(R.layout.notif_small, false))
            .setCustomBigContentView(views(R.layout.notif_big, true))
            .setOngoing(playing).setOnlyAlertOnce(true).setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT).setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setDeleteIntent(f.createMediaActionPendingIntent(session, Player.COMMAND_STOP.toLong()))
            .build()
        return MediaNotification(NOTIFICATION_ID, n)
    }

    private fun notificationAction(action: String, requestCode: Int): PendingIntent =
        PendingIntent.getActivity(
            ctx, requestCode,
            Intent(ctx, com.khaas.player.ui.MainActivity::class.java).setAction(action)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    private fun ensureChannel() {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL) == null)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Khaas playback", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
    }

    companion object { const val CHANNEL = "khaas_custom_playback"; const val NOTIFICATION_ID = 1001 }
}

/** Cover art for the notification, lock screen, Bluetooth and the system media card: the song file's own thumbnail. */
@UnstableApi
class ThumbBitmapLoader(private val ctx: Context) : BitmapLoader {
    private val exec: ListeningExecutorService = MoreExecutors.listeningDecorator(Executors.newSingleThreadExecutor())
    override fun supportsMimeType(mimeType: String) = mimeType.startsWith("image/")
    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> =
        exec.submit<Bitmap> { android.graphics.BitmapFactory.decodeByteArray(data, 0, data.size) ?: throw IllegalStateException("bad image") }
    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> =
        exec.submit<Bitmap> { ctx.contentResolver.loadThumbnail(uri, Size(512, 512), null) }

    fun shutdown() { exec.shutdown() }
}
