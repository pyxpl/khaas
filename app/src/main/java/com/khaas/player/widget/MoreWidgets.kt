package com.khaas.player.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.widget.RemoteViews
import com.khaas.player.R

/** One clean, compact controller for play / pause and track skipping. */
class QuickControlsWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = MoreWidgets.push(context, manager, ids)
}

object MoreWidgets {
    fun anyPlaced(ctx: Context): Boolean {
        val manager = AppWidgetManager.getInstance(ctx)
        val player = manager.getAppWidgetIds(ComponentName(ctx, PlayerWidget::class.java)).isNotEmpty()
        val quick = manager.getAppWidgetIds(ComponentName(ctx, QuickControlsWidget::class.java)).isNotEmpty()
        return player || quick || PosterWidget.placed(ctx)
    }

    fun refreshAll(ctx: Context) {
        val manager = AppWidgetManager.getInstance(ctx)
        val ids = manager.getAppWidgetIds(ComponentName(ctx, QuickControlsWidget::class.java))
        if (ids.isNotEmpty()) push(ctx, manager, ids)
        PosterWidget.refresh(ctx)
    }

    fun push(ctx: Context, manager: AppWidgetManager, ids: IntArray) {
        if (ids.isEmpty()) return
        val state = WidgetHub.state(ctx)
        val rv = RemoteViews(ctx.packageName, R.layout.widget_quickcontrols)
        WidgetHub.quick(ctx, rv, state, WidgetHub.cover(ctx))
        manager.updateAppWidget(ids, rv)
    }
}
