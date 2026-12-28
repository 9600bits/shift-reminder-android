package com.shiftreminder.app

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.time.LocalDate
import java.time.ZoneId

const val reminderChannelId = "shift_reminders"
private const val reminderRequestCodeBase = 83020

class ReminderScheduler(private val context: Context) {
    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    private val store = ShiftStore(context)

    fun ensureChannel() {
        run {
            val channel =
                NotificationChannel(reminderChannelId, "倒班提醒", NotificationManager.IMPORTANCE_HIGH)
                    .apply { description = "按班次设置提前提醒" }
            context
                .getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
    }

    fun scheduleNextThirtyDays(clear: Boolean = false, previous: ShiftScheduler? = null) =
        synchronized(ReminderScheduler::class.java) {
            val scheduler = store.scheduler() ?: return@synchronized
            ensureChannel()
            val today = LocalDate.now()
            val entries = scheduler.range(today, 30)
            // A fee, note or alarm-clock edit must not dismiss an already delivered reminder.
            if (clear)
                entries.forEach { entry ->
                    if (previous == null || !entry.sameScheduleAs(previous.shiftFor(entry.date)))
                        cancel(entry.date)
                }
            val refresh =
                PendingIntent.getBroadcast(
                    context,
                    1,
                    Intent(context, BootReceiver::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            alarmManager.set(
                AlarmManager.RTC_WAKEUP,
                today.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(),
                refresh,
            )
            entries.filter { !it.type.off }.forEach { schedule(it) }
            runCatching { ShiftWidget.refresh(context) }
        }

    fun schedule(entry: ShiftEntry) {
        val reminderAt = entry.reminderAt ?: return
        val triggerMillis = reminderAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        if (triggerMillis <= System.currentTimeMillis()) return

        val intent =
            Intent(context, ReminderReceiver::class.java).apply {
                putExtra("date", entry.date.toString())
                putExtra("when", entry.reminderAt.toString())
            }
        val pendingIntent =
            PendingIntent.getBroadcast(
                context,
                requestCodeFor(entry.date),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()
        ) {
            alarmManager.set(AlarmManager.RTC_WAKEUP, triggerMillis, pendingIntent)
        } else {
            try {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerMillis,
                    pendingIntent,
                )
            } catch (_: SecurityException) {
                alarmManager.set(AlarmManager.RTC_WAKEUP, triggerMillis, pendingIntent)
            }
        }
    }

    fun cancel(date: LocalDate) {
        val intent = Intent(context, ReminderReceiver::class.java)
        val pendingIntent =
            PendingIntent.getBroadcast(
                context,
                requestCodeFor(date),
                intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            )
        if (pendingIntent != null) {
            alarmManager.cancel(pendingIntent)
            pendingIntent.cancel()
        }
        NotificationManagerCompat.from(context).cancel(date.toEpochDay().toInt())
    }

    private fun requestCodeFor(date: LocalDate): Int {
        return reminderRequestCodeBase + date.toEpochDay().toInt()
    }
}

fun showShiftNotification(context: Context, entry: ShiftEntry) {
    val scheduler = ReminderScheduler(context)
    scheduler.ensureChannel()

    val alarmIntent =
        Intent(android.provider.AlarmClock.ACTION_SET_ALARM).apply {
            val startsAt = entry.startsAt
            if (startsAt != null) {
                putExtra(android.provider.AlarmClock.EXTRA_HOUR, startsAt.hour)
                putExtra(android.provider.AlarmClock.EXTRA_MINUTES, startsAt.minute)
                putExtra(android.provider.AlarmClock.EXTRA_MESSAGE, "${entry.label} 上班")
            }
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }

    val alarmPendingIntent =
        PendingIntent.getActivity(
            context,
            entry.date.toEpochDay().toInt(),
            alarmIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    val notification =
        NotificationCompat.Builder(context, reminderChannelId)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("上班提醒 · ${entry.label}")
            .setContentText("${entry.reminderText()}，是否需要设置闹钟？")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText("${entry.reminderText()}，是否需要设置闹钟？")
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .addAction(android.R.drawable.ic_menu_recent_history, "设置闹钟", alarmPendingIntent)
            .build()

    if (
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
    ) {
        NotificationManagerCompat.from(context)
            .notify(entry.date.toEpochDay().toInt(), notification)
    }
}
