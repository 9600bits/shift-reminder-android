package com.shiftreminder.app

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

data class CalendarSyncResult(
    val success: Boolean,
    val message: String
)

class CalendarSyncManager(private val context: Context) {
    private val store = ShiftStore(context)
    private val resolver = context.contentResolver
    private val zoneId = ZoneId.systemDefault()

    fun hasCalendarPermission(): Boolean {
        return context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED &&
            context.checkSelfPermission(Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED
    }

    fun syncMonth(entries: List<ShiftEntry>, month: YearMonth): CalendarSyncResult {
        if (!hasCalendarPermission()) return CalendarSyncResult(false, "需要日历权限")
        val calendarId = writableCalendarId() ?: return CalendarSyncResult(false, "未找到可写入的系统日历")

        deleteMonth(month)
        val created = entries
            .filter { it.type != ShiftType.REST }
            .mapNotNull { entry -> insertShiftEvent(calendarId, entry) }

        store.addCalendarEventRefs(created)
        return CalendarSyncResult(true, "已同步 ${created.size} 个日程")
    }

    fun deleteMonth(month: YearMonth): CalendarSyncResult {
        if (!hasCalendarPermission()) return CalendarSyncResult(false, "需要日历权限")
        val refs = store.calendarEventRefs().filter { YearMonth.from(it.date) == month }
        val deletedIds = refs.mapNotNull { ref ->
            val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, ref.id)
            val deleted = resolver.delete(uri, null, null)
            if (deleted > 0) ref.id else null
        }.toSet()

        store.removeCalendarEventRefs(refs.map { it.id }.toSet())
        return CalendarSyncResult(true, "已删除 ${deletedIds.size} 个同步日程")
    }

    private fun writableCalendarId(): Long? {
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME
        )
        val selection = "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ?"
        val selectionArgs = arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString())
        resolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                return cursor.getLong(0)
            }
        }
        return null
    }

    private fun insertShiftEvent(calendarId: Long, entry: ShiftEntry): CalendarEventRef? {
        val start = entry.startsAt ?: return null
        val end = entry.type.end?.let {
            val endDate = if (entry.type.crossesMidnight) entry.date.plusDays(1) else entry.date
            LocalDateTime.of(endDate, it)
        } ?: return null
        val eventValues = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, calendarId)
            put(CalendarContract.Events.TITLE, "倒班提醒-${entry.type.label}")
            put(CalendarContract.Events.DESCRIPTION, "由倒班提醒 App 同步")
            put(CalendarContract.Events.DTSTART, start.atZone(zoneId).toInstant().toEpochMilli())
            put(CalendarContract.Events.DTEND, end.atZone(zoneId).toInstant().toEpochMilli())
            put(CalendarContract.Events.EVENT_TIMEZONE, zoneId.id)
        }
        val eventUri = resolver.insert(CalendarContract.Events.CONTENT_URI, eventValues) ?: return null
        val eventId = ContentUris.parseId(eventUri)

        val reminderValues = ContentValues().apply {
            put(CalendarContract.Reminders.EVENT_ID, eventId)
            put(CalendarContract.Reminders.MINUTES, 720)
            put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
        }
        resolver.insert(CalendarContract.Reminders.CONTENT_URI, reminderValues)
        return CalendarEventRef(eventId, entry.date)
    }
}
