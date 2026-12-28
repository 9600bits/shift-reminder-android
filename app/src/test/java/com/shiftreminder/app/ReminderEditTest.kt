package com.shiftreminder.app

import android.app.Notification
import android.app.NotificationManager
import java.time.LocalDate
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ReminderEditTest {
    @Test
    fun editingPayDoesNotWithdrawTodaysReminder() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val a = controller.get()
        val date = LocalDate.now()
        val b = Template.DAY_NIGHT.create(date)
        val lib = Library(listOf(b), b.id)
        val reminders = ReminderScheduler(a)
        runBlocking(Dispatchers.IO) {
            ShiftStore(a).save(lib)
            reminders.scheduleNextThirtyDays()
        }
        val nm = a.getSystemService(NotificationManager::class.java)
        fun post(day: LocalDate) {
            nm.notify(
                day.toEpochDay().toInt(),
                Notification.Builder(a, reminderChannelId)
                    .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                    .setContentTitle("上班提醒")
                    .build(),
            )
        }
        post(date)
        post(date.plusDays(1))
        assertEquals(2, nm.activeNotifications.size)
        val pay = lib.put(b.copy(pay = PayRates(hourly = 3200)))
        runBlocking { Planner(a, this, lib).save(pay) }
        assertEquals(2, nm.activeNotifications.size)
        val off = b.duty(REST)
        val changed = pay.put(pay.current.copy(changes = mapOf(date.toString() to Change(off))))
        runBlocking { Planner(a, this, pay).save(changed) }
        assertEquals(
            listOf(date.plusDays(1).toEpochDay().toInt()),
            nm.activeNotifications.map { it.id },
        )
        controller.pause().stop().destroy()
    }
}
