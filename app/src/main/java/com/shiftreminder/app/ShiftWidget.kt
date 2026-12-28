package com.shiftreminder.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import java.time.LocalDate
import java.time.ZonedDateTime
import kotlin.concurrent.thread

fun widgetLine(entry: ShiftEntry): String =
    if (entry.type.off) entry.label
    else listOfNotNull(entry.label, entry.type.interval, entry.place?.label).joinToString("  ")

open class ShiftWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        requestRefresh(context)
    }

    protected fun requestRefresh(context: Context) {
        val pending = goAsync()
        thread {
            try {
                refresh(
                    context.applicationContext,
                    largeOnly = this@ShiftWidget is LargeShiftWidget,
                )
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        @Synchronized
        fun refresh(context: Context, largeOnly: Boolean = false) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids =
                if (largeOnly) intArrayOf()
                else manager.getAppWidgetIds(ComponentName(context, ShiftWidget::class.java))
            val large = LargeShiftWidget.instances(context, manager)
            if (ids.isEmpty() && large.isEmpty()) return
            val scheduler = ShiftStore(context).scheduler()
            val now = ZonedDateTime.now()
            if (ids.isNotEmpty())
                manager.updateAppWidget(ids, views(context, scheduler, now.toLocalDate()))
            if (large.isNotEmpty()) {
                val state =
                    widgetState(scheduler, now, LargeShiftWidget.canScheduleExactly(context))
                for ((largeIds, translucent) in large) {
                    manager.updateAppWidget(
                        largeIds,
                        LargeShiftWidget.views(context, scheduler, now, state, translucent),
                    )
                }
                LargeShiftWidget.schedule(context, state.nextUpdate, state.stopTimerAt)
            }
        }

        fun views(
            context: Context,
            scheduler: ShiftScheduler?,
            date: LocalDate,
            layout: Int = R.layout.shift_widget,
        ): RemoteViews {
            val launch =
                PendingIntent.getActivity(
                    context,
                    0,
                    Intent(context, MainActivity::class.java)
                        .addFlags(
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                        ),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            return RemoteViews(context.packageName, layout).apply {
                setOnClickPendingIntent(R.id.widget_root, launch)
                setTextViewText(R.id.widget_title, date.dayLabel())
                fun line(day: LocalDate): String {
                    if (scheduler == null) return "点击设置班表"
                    val entry = scheduler.shiftFor(day)
                    val last = scheduler.shiftFor(day.minusDays(1))
                    val tail =
                        if (last.type.overnight && last.type.end != "00:00")
                            last.type.end + " 下班 · "
                        else ""
                    return tail + widgetLine(entry)
                }
                setTextViewText(R.id.widget_today, "今天   " + line(date))
                setTextViewText(
                    R.id.widget_next,
                    if (scheduler == null) "选择班表后在此查看明日安排" else "明天   " + line(date.plusDays(1)),
                )
            }
        }
    }
}
