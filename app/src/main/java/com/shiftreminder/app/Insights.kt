package com.shiftreminder.app

import com.nlf.calendar.Solar
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.*

data class PayRates(
    val hourly: Long = 0,
    val overtime: Long = 0,
    val allowance: Long = 0,
    val nights: List<String> = listOf("NIGHT"),
)

data class PaySummary(
    val minutes: Long,
    val extra: Long,
    val nights: Int,
    val basic: Long,
    val overtime: Long,
    val subsidy: Long,
) {
    val total
        get() = basic + overtime + subsidy
}

fun Long.yuan() = BigDecimal.valueOf(this, 2).toPlainString()

fun estimate(entries: List<ShiftEntry>, rates: PayRates): PaySummary {
    val minutes = entries.sumOf { it.minutes }
    val extra = entries.sumOf { it.extraMinutes.toLong() }
    val nights = entries.count { !it.type.off && it.type.id in rates.nights }
    fun amount(rate: Long, duration: Long) =
        BigDecimal.valueOf(rate)
            .multiply(BigDecimal.valueOf(duration))
            .divide(BigDecimal.valueOf(60L), 0, RoundingMode.HALF_UP)
            .longValueExact()
    return PaySummary(
        minutes,
        extra,
        nights,
        amount(rates.hourly, minutes),
        amount(rates.overtime, extra),
        rates.allowance * nights,
    )
}

data class LunarLabel(val month: String, val day: String, val term: String) {
    val compact
        get() = term.ifBlank { if (day == "初一") month else day }

    val full
        get() = "农历$month$day" + if (term.isEmpty()) "" else " · $term"
}

fun lunarLabel(date: LocalDate): LunarLabel? {
    if (date.year !in 1901..2099) return null
    val lunar = Solar.fromYmd(date.year, date.monthValue, date.dayOfMonth).lunar
    return LunarLabel(lunar.monthInChinese + "月", lunar.dayInChinese, lunar.jieQi.orEmpty())
}

fun ShiftScheduler.freeAllDay(date: LocalDate): Boolean {
    if (!shiftFor(date).rest) return false
    return shiftFor(date.minusDays(1)).endsAt?.isAfter(date.atStartOfDay()) != true
}

fun sharedDaysOff(month: YearMonth, schedules: List<ShiftScheduler>): List<LocalDate> =
    if (schedules.size < 2) emptyList()
    else
        (1..month.lengthOfMonth()).map(month::atDay).filter { day ->
            schedules.all { it.freeAllDay(day) }
        }
