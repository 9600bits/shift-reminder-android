package com.shiftreminder.app

import android.Manifest
import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Reminders
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

data class CalendarSyncResult(val success: Boolean, val message: String)

class CalendarSyncManager(private val context: Context) {
    private val store = ShiftStore(context)
    private val resolver = context.contentResolver
    private val zoneId = ZoneId.systemDefault()

    fun hasCalendarPermission(): Boolean {
        return context.checkSelfPermission(Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED &&
            context.checkSelfPermission(Manifest.permission.WRITE_CALENDAR) ==
                PackageManager.PERMISSION_GRANTED
    }

    private fun writableCalendarId(): Long? {
        val projection =
            arrayOf(
                CalendarContract.Calendars._ID,
                CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            )
        val selection = "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ?"
        val selectionArgs = arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString())
        resolver
            .query(
                CalendarContract.Calendars.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                null,
            )
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    return cursor.getLong(0)
                }
            }
        return null
    }

    fun syncMonth(
        entries: List<ShiftEntry>,
        month: YearMonth,
        futureOnly: Boolean = false,
    ): CalendarSyncResult {
        if (!hasCalendarPermission()) return CalendarSyncResult(false, "需要日历权限")
        val target = writableCalendarId() ?: return CalendarSyncResult(false, "未找到可写入的系统日历")
        return replace(month, futureOnly, target, entries)
    }

    fun deleteMonth(month: YearMonth): CalendarSyncResult {
        if (!hasCalendarPermission()) return CalendarSyncResult(false, "需要日历权限")
        return replace(month, false, null, emptyList())
    }

    // One provider transaction per month. A failed insert must not wipe existing shifts.
    private fun replace(
        month: YearMonth,
        futureOnly: Boolean,
        target: Long?,
        entries: List<ShiftEntry>,
    ): CalendarSyncResult {
        val now = LocalDateTime.now()
        val cut = now.atZone(zoneId).toInstant().toEpochMilli()
        val ops = arrayListOf<ContentProviderOperation>()
        val removed = mutableSetOf<Long>()
        for (ref in store.calendarEventRefs()) {
            if (YearMonth.from(ref.date) != month || (futureOnly && ref.date < now.toLocalDate()))
                continue
            val uri = ContentUris.withAppendedId(Events.CONTENT_URI, ref.id)
            val row =
                resolver.query(uri, arrayOf(Events.DESCRIPTION, Events.DTSTART), null, null, null)
                    ?: return CalendarSyncResult(false, "不能读取原日程")
            row.use {
                if (!it.moveToFirst()) removed += ref.id
                else if (
                    it.getString(0).orEmpty().startsWith("由倒班提醒 App 同步") &&
                        (!futureOnly || it.getLong(1) > cut)
                ) {
                    ops += ContentProviderOperation.newDelete(uri).build()
                    removed += ref.id
                }
            }
        }
        val deleteCount = ops.size
        val created = mutableMapOf<Int, LocalDate>()
        for (entry in entries) {
            val start = entry.startsAt ?: continue
            if (
                target == null ||
                    YearMonth.from(entry.date) != month ||
                    (futureOnly && start <= now)
            )
                continue
            val index = ops.size
            created[index] = entry.date
            ops +=
                ContentProviderOperation.newInsert(Events.CONTENT_URI)
                    .withValue(Events.CALENDAR_ID, target)
                    .withValue(Events.TITLE, "${entry.label} · ${entry.place?.label}")
                    .withValue(Events.DESCRIPTION, "由倒班提醒 App 同步 · ${entry.type.interval}")
                    .withValue(Events.DTSTART, start.atZone(zoneId).toInstant().toEpochMilli())
                    .withValue(
                        Events.DTEND,
                        entry.endsAt!!.atZone(zoneId).toInstant().toEpochMilli(),
                    )
                    .withValue(Events.EVENT_TIMEZONE, zoneId.id)
                    .build()
            if (entry.type.advance >= 0) {
                ops +=
                    ContentProviderOperation.newInsert(Reminders.CONTENT_URI)
                        .withValueBackReference(Reminders.EVENT_ID, index)
                        .withValue(Reminders.MINUTES, entry.type.advance)
                        .withValue(Reminders.METHOD, Reminders.METHOD_ALERT)
                        .build()
            }
        }
        val results = resolver.applyBatch(CalendarContract.AUTHORITY, ops)
        val refs =
            created.map { (index, day) ->
                CalendarEventRef(ContentUris.parseId(results[index].uri!!), day)
            }
        store.replaceRefs(removed, refs)
        return CalendarSyncResult(
            true,
            if (target == null) "已删除 $deleteCount 个日程" else "已同步 ${refs.size} 个日程",
        )
    }
}
