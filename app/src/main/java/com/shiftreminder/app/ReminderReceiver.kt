package com.shiftreminder.app

import android.content.*
import java.time.*
import kotlin.concurrent.thread

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val day =
            runCatching { LocalDate.parse(intent.getStringExtra("date")) }.getOrNull() ?: return
        val result = goAsync()
        thread {
            try {
                val entry = ShiftStore(context).scheduler()?.shiftFor(day) ?: return@thread
                if (entry.acceptsReminder(intent.getStringExtra("when"), LocalDateTime.now())) {
                    showShiftNotification(context, entry)
                }
            } finally {
                result.finish()
            }
        }
    }
}
