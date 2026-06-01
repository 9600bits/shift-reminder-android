package com.shiftreminder.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class AlarmGroupReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val title = intent.getStringExtra("title").orEmpty().ifBlank { "闹钟提醒" }
        val message = intent.getStringExtra("message").orEmpty().ifBlank { "该起床或打卡了" }
        showAlarmGroupNotification(context, title, message)
    }
}
