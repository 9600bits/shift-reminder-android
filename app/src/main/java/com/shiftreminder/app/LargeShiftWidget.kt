package com.shiftreminder.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import java.time.*

internal data class WidgetState(
    val phase: String,
    val target: Instant? = null,
    val idle: String = "",
    val percent: Int? = null,
    val nextUpdate: Instant? = null,
)

// The countdown runs on the launcher. App code only needs to publish changes of state or progress.
internal fun widgetState(scheduler: ShiftScheduler?, now: ZonedDateTime): WidgetState {
    val date = now.toLocalDate()
    val midnight = date.plusDays(1).atStartOfDay(now.zone).toInstant()
    if (scheduler == null) return WidgetState("倒班提醒", idle = "尚未设置", nextUpdate = midnight)
    val entry = scheduler.current(now.toLocalDateTime())
    val start = entry.startsAt?.atZone(now.zone)?.toInstant()
    val end = entry.endsAt?.atZone(now.zone)?.toInstant()
    val instant = now.toInstant()
    if (start != null && end != null) {
        if (instant < start)
            return WidgetState(
                "${entry.type.name} · 距上班",
                start,
                percent = 0,
                nextUpdate = minOf(start, midnight),
            )
        if (instant < end) {
            val total = Duration.between(start, end).toMillis()
            val elapsed = Duration.between(start, instant).toMillis()
            val progress = (elapsed * 100 / total).toInt().coerceIn(0, 99)
            // Round up to the next whole percentage. Limit very short shifts to one update per
            // minute.
            val step = start.plusMillis((total * (progress + 1) + 99) / 100)
            val tick = if (total < 100 * 60_000L) instant.plusSeconds(60) else step
            val next = minOf(midnight, end, tick)
            return WidgetState(
                "${entry.type.name} · 距下班",
                end,
                percent = progress,
                nextUpdate = next,
            )
        }
        return WidgetState(
            "${entry.type.name} · 已下班",
            idle = "今日完成",
            percent = 100,
            nextUpdate = midnight,
        )
    }
    val next = scheduler.next(now.toLocalDateTime())
    return if (next != null)
        WidgetState(
            "${entry.label} · 下次上班",
            idle = "${next.date.monthValue}月${next.date.dayOfMonth}日 ${next.type.start}",
            nextUpdate = midnight,
        )
    else WidgetState("今日安排", idle = entry.label, nextUpdate = midnight)
}

class TranslucentShiftWidget : LargeShiftWidget()

open class LargeShiftWidget : ShiftWidget() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == REFRESH) requestRefresh(context) else super.onReceive(context, intent)
    }

    override fun onDisabled(context: Context) {
        // Both styles share one refresh alarm. Removing one must not stop the other.
        if (instances(context, AppWidgetManager.getInstance(context)).isEmpty())
            schedule(context, null)
    }

    companion object {
        private const val REFRESH = "com.shiftreminder.app.LARGE_WIDGET_REFRESH"

        internal fun instances(
            context: Context,
            manager: AppWidgetManager,
        ): List<Pair<IntArray, Boolean>> =
            listOf(LargeShiftWidget::class.java, TranslucentShiftWidget::class.java).mapNotNull {
                provider ->
                val ids = manager.getAppWidgetIds(ComponentName(context, provider))
                if (ids.isEmpty()) null else ids to (provider == TranslucentShiftWidget::class.java)
            }

        internal fun schedule(context: Context, at: Instant?) {
            val alarm = context.getSystemService(AlarmManager::class.java)
            val intent = Intent(context, LargeShiftWidget::class.java).setAction(REFRESH)
            val pending =
                PendingIntent.getBroadcast(
                    context,
                    0,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            if (at == null) {
                alarm.cancel(pending)
                return
            }
            // Non-wakeup alarms: the widget must not wake a sleeping device to move the bar.
            val time = at.toEpochMilli()
            if (Build.VERSION.SDK_INT < 31 || alarm.canScheduleExactAlarms()) {
                try {
                    alarm.setExact(AlarmManager.RTC, time, pending)
                    return
                } catch (_: SecurityException) {
                    // Permission may have been revoked between the check and scheduling.
                }
            }
            alarm.set(AlarmManager.RTC, time, pending)
        }

        internal fun views(
            context: Context,
            scheduler: ShiftScheduler?,
            now: ZonedDateTime,
            state: WidgetState = widgetState(scheduler, now),
            translucent: Boolean = false,
        ): RemoteViews {
            return ShiftWidget.views(
                    context,
                    scheduler,
                    now.toLocalDate(),
                    if (translucent) R.layout.shift_widget_translucent
                    else R.layout.shift_widget_large,
                )
                .apply {
                    if (translucent) {
                        // Only the card is translucent. Use darker, fully opaque ink over
                        // wallpaper.
                        for (id in
                            intArrayOf(
                                R.id.widget_title,
                                R.id.widget_countdown,
                                R.id.widget_percent,
                                R.id.widget_idle,
                            )) setTextColor(id, 0xFF103C99.toInt())
                        for (id in intArrayOf(R.id.widget_phase, R.id.widget_next)) setTextColor(
                            id,
                            0xFF263754.toInt(),
                        )
                    }
                    setTextViewText(R.id.widget_phase, state.phase)
                    val counting = state.target != null
                    setViewVisibility(
                        R.id.widget_countdown,
                        if (counting) View.VISIBLE else View.GONE,
                    )
                    setViewVisibility(R.id.widget_idle, if (counting) View.GONE else View.VISIBLE)
                    setTextViewText(R.id.widget_idle, state.idle)
                    val remaining =
                        state.target?.let { Duration.between(now.toInstant(), it).toMillis() } ?: 0L
                    setChronometerCountDown(R.id.widget_countdown, true)
                    setChronometer(
                        R.id.widget_countdown,
                        SystemClock.elapsedRealtime() + remaining,
                        null,
                        counting,
                    )
                    setViewVisibility(
                        R.id.widget_progress_row,
                        if (state.percent == null) View.GONE else View.VISIBLE,
                    )
                    setProgressBar(R.id.widget_progress, 100, state.percent ?: 0, false)
                    setTextViewText(R.id.widget_percent, state.percent?.let { "$it%" }.orEmpty())
                }
        }
    }
}
