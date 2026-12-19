package com.khaas.player.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.widget.RemoteViews
import com.khaas.player.R

/** Khaas Poster: a big-cover widget. It is refreshed by [PlayerWidget.update] (song or play / pause change) and never on a timer. */
class PosterWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = push(context, manager, ids)

    companion object {
        fun placed(ctx: Context): Boolean =
            AppWidgetManager.getInstance(ctx).getAppWidgetIds(ComponentName(ctx, PosterWidget::class.java)).isNotEmpty()

        fun refresh(ctx: Context) {
            val manager = AppWidgetManager.getInstance(ctx)
            push(ctx, manager, manager.getAppWidgetIds(ComponentName(ctx, PosterWidget::class.java)))
        }

        private fun push(ctx: Context, manager: AppWidgetManager, ids: IntArray) {
            if (ids.isEmpty()) return
            val rv = RemoteViews(ctx.packageName, R.layout.widget_poster)
            WidgetHub.poster(ctx, rv, WidgetHub.state(ctx), WidgetHub.cover(ctx))
            manager.updateAppWidget(ids, rv)
        }
    }
}
