package com.khaas.player.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.widget.RemoteViews
import com.khaas.player.R

/** Full now-playing card: real cover, track details, live progress and three playback actions. */
class PlayerWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = push(context, manager, ids)

    companion object {
        fun update(ctx: Context, title: String, artist: String, playing: Boolean, art: Bitmap?, positionMs: Long = 0L, durationMs: Long = 0L) {
            WidgetHub.store(ctx, title, artist, playing, art, positionMs, durationMs)
            val manager = AppWidgetManager.getInstance(ctx)
            val ids = manager.getAppWidgetIds(ComponentName(ctx, PlayerWidget::class.java))
            if (ids.isNotEmpty()) push(ctx, manager, ids)
            MoreWidgets.refreshAll(ctx)
        }

        fun updateProgress(ctx: Context, positionMs: Long, durationMs: Long) {
            WidgetHub.storeProgress(ctx, positionMs, durationMs)
            val manager = AppWidgetManager.getInstance(ctx)
            val ids = manager.getAppWidgetIds(ComponentName(ctx, PlayerWidget::class.java))
            if (ids.isEmpty()) return
            val st = WidgetHub.state(ctx)
            val partial = RemoteViews(ctx.packageName, R.layout.widget_nowplaying)
            WidgetHub.progress(ctx, partial, st)
            ids.forEach { manager.partiallyUpdateAppWidget(it, partial) }
        }

        private fun push(ctx: Context, manager: AppWidgetManager, ids: IntArray) {
            if (ids.isEmpty()) return
            val state = WidgetHub.state(ctx)
            val cover = WidgetHub.cover(ctx)
            val rv = RemoteViews(ctx.packageName, R.layout.widget_nowplaying)
            rv.setTextViewText(R.id.w_title, state.title)
            rv.setTextViewText(R.id.w_artist, state.artist)
            WidgetHub.backdrop(ctx, rv, state, 300, 150)
            WidgetHub.art(ctx, rv, cover, state.accent, 200, radiusFrac = 0f)      // edge-to-edge cover, clipped by the widget's own corners
            WidgetHub.play(ctx, rv, state, 44)
            WidgetHub.nav(ctx, rv)
            WidgetHub.progress(ctx, rv, state)
            rv.setOnClickPendingIntent(R.id.w_root, WidgetHub.open(ctx, 100))
            manager.updateAppWidget(ids, rv)
        }
    }
}
