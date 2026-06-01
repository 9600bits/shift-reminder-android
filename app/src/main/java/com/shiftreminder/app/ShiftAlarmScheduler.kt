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
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

const val alarmGroupChannelId = "shift_alarm_group"
private const val wakeRequestOffset = 41000
private const val punchRequestOffset = 42000

class ShiftAlarmScheduler(private val context: Context) {
    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                alarmGroupChannelId,
                "闹钟组提醒",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "起床和打卡闹钟提醒"
            }
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    fun scheduleGroup(entry: ShiftEntry, wakeTime: LocalTime?, punchTime: LocalTime?) {
        if (entry.type == ShiftType.REST) return
        ensureChannel()
        schedule(entry, wakeTime, "起床闹钟", "${entry.type.label} 起床", wakeRequestOffset)
        schedule(entry, punchTime, "打卡闹钟", "${entry.type.label} 打卡", punchRequestOffset)
    }

    fun cancelGroup(entry: ShiftEntry) {
        cancel(entry, wakeRequestOffset)
        cancel(entry, punchRequestOffset)
    }

    private fun schedule(
        entry: ShiftEntry,
        time: LocalTime?,
        title: String,
        message: String,
        requestOffset: Int
    ) {
        if (time == null) return
        val triggerAt = LocalDateTime.of(entry.date, time)
        val triggerMillis = triggerAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        if (triggerMillis <= System.currentTimeMillis()) return

        val pendingIntent = pendingIntent(entry, requestOffset, title, message)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
            alarmManager.set(AlarmManager.RTC_WAKEUP, triggerMillis, pendingIntent)
        } else {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pendingIntent)
        }
    }

    private fun cancel(entry: ShiftEntry, requestOffset: Int) {
        alarmManager.cancel(pendingIntent(entry, requestOffset, "", ""))
    }

    private fun pendingIntent(
        entry: ShiftEntry,
        requestOffset: Int,
        title: String,
        message: String
    ): PendingIntent {
        val intent = Intent(context, AlarmGroupReceiver::class.java).apply {
            putExtra("title", title)
            putExtra("message", message)
            putExtra("date", entry.date.toString())
            putExtra("shift", entry.type.name)
        }
        return PendingIntent.getBroadcast(
            context,
            requestOffset + entry.date.toEpochDay().toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}

fun showAlarmGroupNotification(context: Context, title: String, message: String) {
    ShiftAlarmScheduler(context).ensureChannel()
    val notification = NotificationCompat.Builder(context, alarmGroupChannelId)
        .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
        .setContentTitle(title)
        .setContentText(message)
        .setStyle(NotificationCompat.BigTextStyle().bigText(message))
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setAutoCancel(true)
        .build()

    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    ) {
        NotificationManagerCompat.from(context).notify(System.currentTimeMillis().toInt(), notification)
    }
}
