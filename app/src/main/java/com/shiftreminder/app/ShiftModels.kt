package com.shiftreminder.app

import java.time.*
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.UUID

const val REST = "REST"
internal val startCountdownWindow = Duration.ofMinutes(30)

fun uid() = UUID.randomUUID().toString()

val dateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日")
val timeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

fun LocalDate.dayLabel() = format(dateFormatter) + "  周" + "一二三四五六日"[dayOfWeek.value - 1]

fun hoursText(minutes: Long) =
    if (minutes % 60 == 0L) "${minutes / 60} 小时" else "${minutes / 60} 小时 ${minutes % 60} 分"

data class HolidayInfo(val date: LocalDate, val name: String, val isHoliday: Boolean)

data class Bell(val name: String, val time: String, val id: String = uid())

data class Duty(
    val id: String,
    val name: String,
    val short: String,
    val color: Int,
    val start: String = "",
    val end: String = "",
    val overnight: Boolean = false,
    val rule: LocationRule = LocationRule(),
    val advance: Int = 720,
    val wake: String? = null,
    val punch: String? = null,
    val alarms: List<Bell> = emptyList(),
    val breakMinutes: Int = 0,
    val previousAdvance: Int? = null,
) {
    val off
        get() = id == REST

    val interval
        get() = if (off) "全天休息" else "$start – ${if (overnight) "次日 " else ""}$end"

    val duration
        get() =
            if (off) 0L
            else
                ChronoUnit.MINUTES.between(LocalTime.parse(start), LocalTime.parse(end)) +
                    if (overnight) 1440 else 0

    val valid
        get() =
            off ||
                (name.isNotBlank() &&
                    short.isNotBlank() &&
                    duration in 1..1440 &&
                    breakMinutes in 0 until duration)

    fun reminders(enabled: Boolean): Duty =
        when {
            enabled && advance < 0 -> copy(advance = previousAdvance ?: 720)
            !enabled && advance >= 0 -> copy(previousAdvance = advance, advance = -1)
            else -> this
        }

    fun defaultAlarm(isWake: Boolean): String =
        LocalTime.parse(start)
            .minusMinutes(if (!isWake) 10 else if (overnight) 120 else 90)
            .format(timeFormatter)
}

enum class Attendance(val label: String, val mark: String) {
    LEAVE("请假", "请"),
    EXTRA("加班", "加"),
    TRAVEL("出差", "差"),
}

data class Change(
    val duty: Duty,
    val place: Workplace? = null,
    val attendance: Attendance? = null,
    val extraMinutes: Int = 0,
    val note: String? = null,
    val wholeExtra: Boolean = false,
    val followDuty: Boolean = false,
)

enum class Deal(val label: String) {
    EXCHANGE("同日换班"),
    COVER("我替同事"),
    ASK("同事替我"),
}

data class Leg(val date: String, val before: Change, val after: Change)

data class Trade(
    val person: String,
    val kind: Deal,
    val first: Leg,
    val note: String = "",
    val payback: Leg? = null,
    val canceled: Boolean = false,
    val id: String = uid(),
) {
    val pending
        get() = !canceled && kind != Deal.EXCHANGE && payback == null

    val minutes
        get() =
            (if (kind == Deal.ASK) first.before else first.after).duty.let {
                it.duration - it.breakMinutes
            }

    fun leg(date: String) =
        if (canceled) null
        else first.takeIf { it.date == date } ?: payback?.takeIf { it.date == date }
}

data class Board(
    val name: String,
    val anchor: String,
    val sequence: List<String>,
    val duties: List<Duty>,
    val weekly: Boolean = false,
    val followHolidays: Boolean = true,
    val changes: Map<String, Change> = emptyMap(),
    val trades: List<Trade> = emptyList(),
    val id: String = uid(),
    val manual: Boolean = false,
    val pay: PayRates? = null,
    val customPlaces: List<Workplace>? = null,
) {
    val workDuties: List<Duty>
        get() =
            duties
                .filterNot { it.off }
                .sortedBy { d -> sequence.indexOf(d.id).takeIf { it >= 0 } ?: Int.MAX_VALUE }

    fun duty(key: String) = duties.first { it.id == key }

    fun edit(duty: Duty) =
        copy(
            duties =
                if (duties.any { it.id == duty.id })
                    duties.map { if (it.id == duty.id) duty else it }
                else duties + duty
        )

    fun withReminder(minutes: Int) =
        copy(
            duties =
                duties.map {
                    when {
                        it.off -> it
                        minutes < 0 -> it.reminders(false)
                        else -> it.copy(advance = minutes)
                    }
                }
        )

    fun trade(day: LocalDate) = trades.firstOrNull { it.leg(day.toString()) != null }

    fun isManualDayProtected(entry: ShiftEntry): Boolean {
        val change = changes[entry.date.toString()]
        return entry.trade != null ||
            change != null &&
                (change.attendance != null ||
                    change.note != null ||
                    change.place != null ||
                    !change.followDuty)
    }

    // A night shift can cross a year boundary into a holiday or makeup day.
    fun exceptionYears(): Set<Int> {
        if (!weekly || !followHolidays) return emptySet()
        return buildSet {
            fun include(key: String) {
                val d = LocalDate.parse(key)
                add(d.year)
                add(d.minusDays(1).year)
                add(d.plusDays(1).year)
            }
            changes.keys.forEach(::include)
            trades
                .filterNot { it.canceled }
                .forEach {
                    include(it.first.date)
                    it.payback?.let { leg -> include(leg.date) }
                }
        }
    }

    fun position(day: LocalDate): Int =
        if (weekly) day.dayOfWeek.value - 1
        else
            Math.floorMod(
                    ChronoUnit.DAYS.between(LocalDate.parse(anchor), day),
                    sequence.size.toLong(),
                )
                .toInt()

    fun validate(): String? {
        if (name.isBlank()) return "请填写班表名称"
        if (sequence.isEmpty() || (!manual && sequence.all { it == REST })) return "请至少安排一个工作班次"
        if (manual && (weekly || sequence != listOf(REST))) return "手动班表不应包含循环"
        if (duties.any { !it.valid }) return "请检查班次名称和时间"
        for (i in sequence.indices) {
            val next = duty(sequence[(i + 1) % sequence.size])
            val current = duty(sequence[i])
            if (current.overnight && !next.off && current.end > next.start)
                return "第 ${i+1} 天与下一班时间重叠"
        }
        return null
    }
}

data class ShiftEntry(
    val date: LocalDate,
    val type: Duty,
    val place: Workplace?,
    val info: HolidayInfo?,
    val trade: Trade?,
    val adjusted: Boolean,
    val label: String,
    val pending: Boolean = false,
    val attendance: Attendance? = null,
    val extraMinutes: Int = 0,
    val note: String? = null,
    val wholeExtra: Boolean = false,
) {
    val rest
        get() = type.off && !pending && attendance != Attendance.LEAVE

    val short
        get() =
            when {
                pending -> "—"
                attendance == Attendance.LEAVE -> "请"
                else -> type.short
            }

    val interval
        get() =
            when {
                pending -> "待安排"
                attendance == Attendance.LEAVE -> "全天请假"
                else -> type.interval
            }

    val startsAt: LocalDateTime?
        get() = if (type.off) null else date.atTime(LocalTime.parse(type.start))

    val endsAt: LocalDateTime?
        get() = startsAt?.plusMinutes(type.duration)

    val reminderAt
        get() = if (type.advance < 0) null else startsAt?.minusMinutes(type.advance.toLong())

    val minutes
        get() = if (wholeExtra) 0L else type.duration - type.breakMinutes

    // An on-time broadcast normally arrives a few milliseconds after the shift starts.
    fun acceptsReminder(scheduled: String?, now: LocalDateTime): Boolean {
        val expected = reminderAt ?: return false
        if (scheduled != expected.toString() || now < expected) return false
        val start = startsAt ?: return false
        return if (type.advance == 0) now < minOf(start.plusMinutes(15), endsAt!!) else now < start
    }

    // These are the fields visible in a notification or a synced calendar event.
    fun sameScheduleAs(other: ShiftEntry) =
        date == other.date &&
            startsAt == other.startsAt &&
            endsAt == other.endsAt &&
            place == other.place &&
            label == other.label &&
            reminderAt == other.reminderAt

    fun reminderText() =
        "${date.format(dateFormatter)} ${label} ${type.interval} · ${place?.label.orEmpty()}"

    fun snapshot() = Change(type, place)
}

class ShiftScheduler(
    val board: Board,
    private val holidays: Map<LocalDate, HolidayInfo> = emptyMap(),
) {
    fun shiftFor(date: LocalDate): ShiftEntry {
        val key = date.toString()
        val info = holidays[date]
        val trade = board.trade(date)
        val change = trade?.leg(key)?.after ?: board.changes[key]
        val i = board.position(date)
        val base =
            if (board.weekly && board.followHolidays && info != null)
                (if (info.isHoliday) REST else board.sequence.first())
            else board.sequence[i]
        val status = change?.attendance
        val pending = board.manual && change == null
        val raw =
            when {
                status == Attendance.LEAVE -> board.duty(REST)
                change?.followDuty == true -> board.duty(change.duty.id)
                else -> change?.duty ?: board.duty(base)
            }
        // A one-off time edit keeps the times, but follows the current alarm preferences.
        val type =
            if (change == null) raw
            else
                board.duties
                    .find { it.id == raw.id }
                    ?.let {
                        raw.copy(
                            rule = it.rule,
                            advance = it.advance,
                            alarms = it.alarms,
                            wake = it.wake,
                            punch = it.punch,
                        )
                    } ?: raw
        val place =
            if (type.off) null
            else if (status == Attendance.TRAVEL) Workplace.TRIP
            else change?.place ?: type.rule.resolve(date, info)
        val label =
            if (
                !board.weekly &&
                    type.off &&
                    change == null &&
                    board.sequence == listOf("DAY", "NIGHT", REST, REST)
            )
                (if (i == 2) "休一" else "休二")
            else type.name
        val display =
            when {
                pending -> "未排班"
                status == Attendance.LEAVE -> "请假"
                status != null -> "$label·${status.label}"
                else -> label
            }
        return ShiftEntry(
            date,
            type,
            place,
            info,
            trade,
            change != null,
            display,
            pending,
            status,
            change?.extraMinutes ?: 0,
            change?.note,
            change?.wholeExtra == true,
        )
    }

    fun range(from: LocalDate, days: Int) = List(days) { shiftFor(from.plusDays(it.toLong())) }

    fun month(month: YearMonth) = range(month.atDay(1), month.lengthOfMonth())

    fun current(now: LocalDateTime): ShiftEntry {
        val last = shiftFor(now.toLocalDate().minusDays(1))
        return if (last.endsAt?.isAfter(now) == true) last else shiftFor(now.toLocalDate())
    }

    fun next(now: LocalDateTime): ShiftEntry? {
        if (board.manual)
            return (board.changes.keys +
                    board.trades.flatMap { listOfNotNull(it.first.date, it.payback?.date) })
                .asSequence()
                .map { LocalDate.parse(it) }
                .filter { it >= now.toLocalDate() }
                .map(::shiftFor)
                .filter { it.startsAt?.isAfter(now) == true }
                .minByOrNull { it.date }
        val span = board.sequence.size * (board.changes.size + board.trades.size * 2 + 2) + 30
        return (0..span)
            .asSequence()
            .map { shiftFor(now.toLocalDate().plusDays(it.toLong())) }
            .firstOrNull { it.startsAt?.isAfter(now) == true }
    }

    fun conflict(): String? {
        val days =
            board.changes.keys +
                board.trades
                    .filterNot { it.canceled }
                    .flatMap { listOfNotNull(it.first.date, it.payback?.date) }
        for (s in days) {
            val date = LocalDate.parse(s)
            for (d in listOf(date.minusDays(1), date)) {
                val end = shiftFor(d).endsAt ?: continue
                val start = shiftFor(d.plusDays(1)).startsAt ?: continue
                if (end > start) return "$d 的班次与次日重叠，请检查时间"
            }
        }
        return null
    }
}

enum class TemplateGroup(val label: String) {
    ROTATION("轮班"),
    FIXED("固定班"),
    WEEK("按周"),
}

enum class Template(
    val title: String,
    val pattern: String,
    val group: TemplateGroup,
    val detail: String,
) {
    DAY_NIGHT("白夜休休", "DN--", TemplateGroup.ROTATION, "08:00 / 20:00 交班"),
    THREE_TEAMS("三班两倒", "DDNN--", TemplateGroup.ROTATION, "08:00 / 20:00 交班"),
    FOUR_TEAMS("四班两倒", "DDNN----", TemplateGroup.ROTATION, "08:00 / 20:00 交班"),
    THREE_SHIFTS("四班三倒", "EEMMNN--", TemplateGroup.ROTATION, "早 08:00 · 中 16:00 · 夜 00:00"),
    SHORT("白夜休", "DN-", TemplateGroup.ROTATION, "08:00 / 20:00 交班"),
    ADMIN_ROTATION("白夜休休＋行政班", "DN--A", TemplateGroup.ROTATION, "08:30 / 20:30 交班，行政班 08:30–17:30"),
    HYBRID("白夜休休 · 混合办公", "DN--", TemplateGroup.ROTATION, "10:00 / 22:00 交班，夜班居家，白班周末和假期居家、补班到岗"),
    ALTERNATE("上一休一", "D-", TemplateGroup.FIXED, "白班 08:00–20:00"),
    ALTERNATE_NIGHT("夜班上一休一", "N-", TemplateGroup.FIXED, "夜班 20:00–次日 08:00"),
    TWO_TWO("上二休二", "DD--", TemplateGroup.FIXED, "白班 08:00–20:00"),
    TWO_ONE("上二休一", "DD-", TemplateGroup.FIXED, "白班 08:00–20:00"),
    FOUR_TWO("上四休二", "DDDD--", TemplateGroup.FIXED, "白班 08:00–20:00"),
    WEEKDAYS("周末双休", "AAAAA--", TemplateGroup.WEEK, "周一至周五"),
    SIX_DAYS("周日单休", "AAAAAA-", TemplateGroup.WEEK, "周一至周六"),
    MANUAL("手动排班", "-", TemplateGroup.FIXED, "逐日填写，没有固定周期"),
    CUSTOM("自定义排班", "", TemplateGroup.ROTATION, "");

    val weekly
        get() = group == TemplateGroup.WEEK

    val description
        get() =
            when {
                this == CUSTOM -> "自行设置班次和循环顺序"
                weekly -> "$detail · 08:30–17:30，可跟随放假调休"
                else ->
                    "${pattern.length} 天循环 · " +
                        pattern.map { "白夜休行早中"["DN-AEM".indexOf(it)] }.joinToString(" ")
            }

    fun create(day: LocalDate): Board {
        val (d, n) =
            when (this) {
                HYBRID -> "10:00" to "22:00"
                ADMIN_ROTATION -> "08:30" to "20:30"
                else -> "08:00" to "20:00"
            }
        val duties =
            listOf(
                Duty(
                    "DAY",
                    "白班",
                    "白",
                    0,
                    d,
                    n,
                    rule =
                        if (this == HYBRID)
                            LocationRule(weekend = Workplace.HOME, holiday = Workplace.HOME)
                        else LocationRule(),
                ),
                Duty(
                    "NIGHT",
                    "夜班",
                    "夜",
                    1,
                    if (this == THREE_SHIFTS) "00:00" else n,
                    d,
                    this != THREE_SHIFTS,
                    if (this == HYBRID) LocationRule.all(Workplace.HOME) else LocationRule(),
                ),
                Duty(REST, "休息", "休", 2),
                Duty("ADMIN", "行政班", "行", 3, "08:30", "17:30", breakMinutes = 60),
                Duty("EARLY", "早班", "早", 4, "08:00", "16:00"),
                Duty("MID", "中班", "中", 5, "16:00", "00:00", true),
            )
        val seq = pattern.map { duties["DN-AEM".indexOf(it)].id }
        return Board(title, day.toString(), seq, duties, weekly, manual = this == MANUAL)
    }
}

val templates = Template.entries.filterNot { it == Template.CUSTOM || it == Template.MANUAL }

val initialReminders =
    listOf(-1 to "不提醒", 0 to "准时", 30 to "提前 30 分钟", 60 to "提前 1 小时", 720 to "提前 12 小时")
