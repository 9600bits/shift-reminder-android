package com.shiftreminder.app

import android.content.*
import kotlin.concurrent.thread

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        thread {
            try {
                ReminderScheduler(context).scheduleNextThirtyDays(clear = intent.action != null)
            } finally {
                result.finish()
            }
        }
    }
}
