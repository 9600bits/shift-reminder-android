package com.shiftreminder.app

import android.content.Context
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.LocalDate
import java.time.LocalTime

class ShiftStore(context: Context) {
    private val prefs = context.getSharedPreferences("shift_store", Context.MODE_PRIVATE)

    fun startDate(): LocalDate {
        return prefs.getString("start_date", null)?.let(LocalDate::parse) ?: LocalDate.now()
    }

    fun setStartDate(date: LocalDate) {
        prefs.edit().putString("start_date", date.toString()).apply()
    }

    fun pattern(): List<ShiftType> {
        val saved = prefs.getString("pattern", null)
        return if (saved.isNullOrBlank()) {
            listOf(ShiftType.DAY, ShiftType.NIGHT, ShiftType.REST, ShiftType.REST, ShiftType.ADMIN)
        } else {
            saved.split(",").mapNotNull { value ->
                runCatching { ShiftType.valueOf(value) }.getOrNull()
            }.ifEmpty { listOf(ShiftType.DAY, ShiftType.NIGHT, ShiftType.REST, ShiftType.REST, ShiftType.ADMIN) }
        }
    }

    fun setPattern(pattern: List<ShiftType>) {
        prefs.edit().putString("pattern", pattern.joinToString(",") { it.name }).apply()
    }

    fun overrides(): Map<LocalDate, ShiftType> {
        val saved = prefs.getString("overrides", null).orEmpty()
        if (saved.isBlank()) return emptyMap()
        return saved.split("|").mapNotNull { item ->
            val parts = item.split("=")
            if (parts.size != 2) return@mapNotNull null
            val date = runCatching { LocalDate.parse(parts[0]) }.getOrNull() ?: return@mapNotNull null
            val type = runCatching { ShiftType.valueOf(parts[1]) }.getOrNull() ?: return@mapNotNull null
            date to type
        }.toMap()
    }

    fun setOverride(date: LocalDate, type: ShiftType) {
        val next = overrides().toMutableMap()
        next[date] = type
        prefs.edit().putString(
            "overrides",
            next.entries.joinToString("|") { "${it.key}=${it.value.name}" }
        ).apply()
    }

    fun alarmGroupEnabled(): Boolean {
        return prefs.getBoolean("alarm_group_enabled", true)
    }

    fun setAlarmGroupEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("alarm_group_enabled", enabled).apply()
    }

    fun wakeAlarmTime(type: ShiftType, defaultTime: LocalTime): LocalTime {
        return alarmTime("wake_alarm_${type.name}", defaultTime)
    }

    fun setWakeAlarmTime(type: ShiftType, time: LocalTime) {
        setAlarmTime("wake_alarm_${type.name}", time)
    }

    fun punchAlarmTime(type: ShiftType, defaultTime: LocalTime): LocalTime {
        return alarmTime("punch_alarm_${type.name}", defaultTime)
    }

    fun setPunchAlarmTime(type: ShiftType, time: LocalTime) {
        setAlarmTime("punch_alarm_${type.name}", time)
    }

    private fun alarmTime(key: String, defaultTime: LocalTime): LocalTime {
        return prefs.getString(key, null)?.let { saved ->
            runCatching { LocalTime.parse(saved) }.getOrNull()
        } ?: defaultTime
    }

    private fun setAlarmTime(key: String, time: LocalTime) {
        prefs.edit().putString(key, time.toString()).apply()
    }

    fun customAlarmItems(type: ShiftType): List<AlarmItem> {
        val saved = prefs.getString("custom_alarms_${type.name}", null).orEmpty()
        if (saved.isBlank()) return emptyList()
        return saved.split("|").mapNotNull { item ->
            val parts = item.split("~")
            if (parts.size != 3) return@mapNotNull null
            val title = decode(parts[1])
            val time = runCatching { LocalTime.parse(parts[2]) }.getOrNull() ?: return@mapNotNull null
            AlarmItem(parts[0], title, time)
        }
    }

    fun setCustomAlarmItems(type: ShiftType, items: List<AlarmItem>) {
        val saved = items.joinToString("|") { item ->
            "${item.id}~${encode(item.title)}~${item.time}"
        }
        prefs.edit().putString("custom_alarms_${type.name}", saved).apply()
    }

    fun calendarEventRefs(): List<CalendarEventRef> {
        val saved = prefs.getString("calendar_event_refs", null).orEmpty()
        if (saved.isBlank()) return emptyList()
        return saved.split("|").mapNotNull { item ->
            val parts = item.split("=")
            if (parts.size != 2) return@mapNotNull null
            val id = parts[0].toLongOrNull() ?: return@mapNotNull null
            val date = runCatching { LocalDate.parse(parts[1]) }.getOrNull() ?: return@mapNotNull null
            CalendarEventRef(id, date)
        }
    }

    fun addCalendarEventRefs(refs: List<CalendarEventRef>) {
        val merged = (calendarEventRefs() + refs).distinctBy { it.id }
        setCalendarEventRefs(merged)
    }

    fun removeCalendarEventRefs(ids: Set<Long>) {
        setCalendarEventRefs(calendarEventRefs().filterNot { it.id in ids })
    }

    private fun setCalendarEventRefs(refs: List<CalendarEventRef>) {
        val saved = refs.joinToString("|") { "${it.id}=${it.date}" }
        prefs.edit().putString("calendar_event_refs", saved).apply()
    }

    private fun encode(value: String): String {
        return URLEncoder.encode(value, StandardCharsets.UTF_8.name())
    }

    private fun decode(value: String): String {
        return URLDecoder.decode(value, StandardCharsets.UTF_8.name())
    }

    fun scheduler(): ShiftScheduler = ShiftScheduler(startDate(), pattern(), overrides())
}
