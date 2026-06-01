package com.shiftreminder.app

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

enum class ShiftType(
    val label: String,
    val shortLabel: String,
    val start: LocalTime?,
    val end: LocalTime?,
    val crossesMidnight: Boolean
) {
    DAY("白班", "白", LocalTime.of(8, 30), LocalTime.of(20, 30), false),
    NIGHT("夜班", "夜", LocalTime.of(20, 30), LocalTime.of(8, 30), true),
    ADMIN("行政班", "行", LocalTime.of(8, 30), LocalTime.of(17, 30), false),
    REST("休息", "休", null, null, false);

    fun timeText(): String {
        if (start == null || end == null) return "不提醒"
        val endPrefix = if (crossesMidnight) "次日" else ""
        return "${start.format(timeFormatter)}-$endPrefix${end.format(timeFormatter)}"
    }
}

data class ShiftEntry(
    val date: LocalDate,
    val type: ShiftType
) {
    val startsAt: LocalDateTime?
        get() = type.start?.let { LocalDateTime.of(date, it) }

    val reminderAt: LocalDateTime?
        get() = startsAt?.minusHours(12)

    fun reminderText(): String {
        val start = startsAt ?: return "${date.format(dateFormatter)} ${type.label}"
        return "${date.format(dateFormatter)} ${type.label} ${start.toLocalTime().format(timeFormatter)} 上班"
    }
}

val dateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日")
val timeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

class ShiftScheduler(
    private val startDate: LocalDate,
    private val pattern: List<ShiftType>,
    private val overrides: Map<LocalDate, ShiftType>
) {
    fun shiftFor(date: LocalDate): ShiftEntry {
        overrides[date]?.let { return ShiftEntry(date, it) }
        val days = ChronoUnit.DAYS.between(startDate, date)
        val index = Math.floorMod(days.toInt(), pattern.size)
        return ShiftEntry(date, pattern[index])
    }

    fun range(from: LocalDate, days: Int): List<ShiftEntry> {
        return (0 until days).map { shiftFor(from.plusDays(it.toLong())) }
    }
}
