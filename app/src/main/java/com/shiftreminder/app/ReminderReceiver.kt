package com.shiftreminder.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.time.LocalDate

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val date = intent.getStringExtra("date")?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?: LocalDate.now()
        val type = intent.getStringExtra("shift")?.let { runCatching { ShiftType.valueOf(it) }.getOrNull() }
            ?: ShiftType.DAY
        showShiftNotification(context, ShiftEntry(date, type))
    }
}
