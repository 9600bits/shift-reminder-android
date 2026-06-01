package com.shiftreminder.app

import android.content.Context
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

    fun scheduler(): ShiftScheduler = ShiftScheduler(startDate(), pattern(), overrides())
}
