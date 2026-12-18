package com.craft.capturespace.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.craft.capturespace.App
import com.craft.capturespace.AppLocale
import com.craft.capturespace.R
import com.craft.capturespace.capture.CaptureActivity
import com.craft.capturespace.data.Reminders
import com.craft.capturespace.data.Repo
import com.craft.capturespace.ui.MainActivity

/**
 * Material You Home Screen AppWidget:
 * - Dynamic Android 12+ wallpaper colors with rounded 24 dp corners (and Material 3 light/dark fallback).
 * - Displays the 3 latest incomplete tasks with one-tap check-off directly from the launcher.
 * - Quick Microphone button to immediately start recording a voice note in MindMylo.
 */
class MindMyloWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (widgetId in appWidgetIds) {
            updateSingleWidget(context, appWidgetManager, widgetId)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_COMPLETE_TASK) {
            val itemId = intent.getLongExtra(EXTRA_ITEM_ID, -1L)
            if (itemId > 0L) {
                val repo = if (App.isReady()) App.instance.repo else Repo(context.applicationContext)
                repo.item(itemId)?.let { item ->
                    val updated = item.copy(done = true, suggested = false)
                    repo.updateItem(updated)
                    runCatching { Reminders.cancel(context.applicationContext, item.id) }
                }
            }
            refreshAll(context)
        }
    }

    companion object {
        const val ACTION_COMPLETE_TASK = "com.filmowca.mindmylo.widget.COMPLETE_TASK"
        private const val EXTRA_ITEM_ID = "item_id"

        fun refreshAll(ctx: Context) {
            runCatching {
                val appCtx = ctx.applicationContext
                val mgr = AppWidgetManager.getInstance(appCtx) ?: return
                val ids = mgr.getAppWidgetIds(ComponentName(appCtx, MindMyloWidgetProvider::class.java))
                if (ids != null && ids.isNotEmpty()) {
                    for (id in ids) {
                        updateSingleWidget(appCtx, mgr, id)
                    }
                }
            }
        }

        private fun updateSingleWidget(ctx: Context, mgr: AppWidgetManager, widgetId: Int) {
            val views = RemoteViews(ctx.packageName, R.layout.widget_mindmylo)

            val repo = if (App.isReady()) App.instance.repo else Repo(ctx.applicationContext)
            val incompleteTasks = repo.items("task").filter { !it.done }.take(3)

            views.setTextViewText(R.id.widget_header_title, ctx.getString(R.string.app_name))
            views.setTextViewText(R.id.widget_header_sub, AppLocale.string(ctx, R.string.nav_tasks))
            views.setTextViewText(R.id.widget_empty_text, AppLocale.string(ctx, R.string.widget_no_tasks))

            // Header opens MindMylo Tasks tab
            val openTasksPi = PendingIntent.getActivity(
                ctx,
                700,
                Intent(ctx, MainActivity::class.java)
                    .putExtra("open", "tasks")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_header_click, openTasksPi)

            // Quick microphone button starts voice recording immediately
            val recordVoicePi = PendingIntent.getActivity(
                ctx,
                701,
                Intent(ctx, CaptureActivity::class.java)
                    .setAction(CaptureActivity.ACTION)
                    .putExtra("mode", "voice")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_mic_btn, recordVoicePi)

            val rowIds = intArrayOf(R.id.widget_task_row_1, R.id.widget_task_row_2, R.id.widget_task_row_3)
            val textIds = intArrayOf(R.id.widget_task_text_1, R.id.widget_task_text_2, R.id.widget_task_text_3)

            if (incompleteTasks.isEmpty()) {
                views.setViewVisibility(R.id.widget_empty_text, View.VISIBLE)
                for (rowId in rowIds) views.setViewVisibility(rowId, View.GONE)
            } else {
                views.setViewVisibility(R.id.widget_empty_text, View.GONE)
                for (idx in 0 until 3) {
                    val task = incompleteTasks.getOrNull(idx)
                    if (task == null) {
                        views.setViewVisibility(rowIds[idx], View.GONE)
                    } else {
                        views.setViewVisibility(rowIds[idx], View.VISIBLE)
                        views.setTextViewText(textIds[idx], task.title)
                        val completeIntent = Intent(ctx, MindMyloWidgetProvider::class.java)
                            .setAction(ACTION_COMPLETE_TASK)
                            .putExtra(EXTRA_ITEM_ID, task.id)
                        val completePi = PendingIntent.getBroadcast(
                            ctx,
                            710 + task.id.toInt(),
                            completeIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                        )
                        views.setOnClickPendingIntent(rowIds[idx], completePi)
                    }
                }
            }

            mgr.updateAppWidget(widgetId, views)
        }
    }
}
