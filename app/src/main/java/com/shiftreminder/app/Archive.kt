package com.shiftreminder.app

import com.google.gson.Gson
import java.io.InputStream
import java.time.*

private const val FORMAT = "shift-reminder/1"
private const val PLACE_FORMAT = "shift-reminder/2"
private const val LIMIT = 16 * 1024 * 1024

// Only schedule data is portable. Calendar event IDs and system permissions belong to the device.
data class Archive(
    val format: String,
    val kind: String,
    val boards: List<Board>,
    val activeId: String,
) {
    val backup
        get() = kind == "backup"

    fun mergeInto(current: Library): Library {
        val names = current.boards.map { it.name }.toMutableSet()
        var active = current.activeId
        val copies =
            boards.map { board ->
                var label = board.name
                var i = 1
                while (!names.add(label)) label = board.name.take(20) + " (" + (++i) + ")"
                val copy = board.copy(id = uid(), name = label)
                if (current.needsSetup && board.id == activeId) active = copy.id
                copy
            }
        return Library(current.boards + copies, active, current.setup && !current.needsSetup)
    }
}

fun Board.shareable(): Board {
    fun stripped(d: Duty) =
        d.copy(
            wake = null,
            punch = null,
            alarms = emptyList(),
            advance = -1,
            previousAdvance = null,
        )
    val dates =
        if (manual)
            changes.mapValues { (_, c) ->
                Change(
                    stripped(
                        if (c.followDuty) duty(c.duty.id)
                        else c.duty.copy(rule = duty(c.duty.id).rule)
                    ),
                    c.place,
                    followDuty = c.followDuty,
                )
            }
        else emptyMap()
    return copy(
            id = "schedule",
            duties = duties.map(::stripped),
            changes = dates,
            trades = emptyList(),
            pay = null,
        )
        .withUsedPlaces()
}

object Archives {
    private val gson = Gson()

    fun encode(library: Library, backup: Boolean): ByteArray {
        val data =
            if (backup) Archive(FORMAT, "backup", library.boards, library.activeId)
            else Archive(FORMAT, "schedule", listOf(library.current.shareable()), "schedule")
        // Older clients would silently read a custom place as "SITE".
        val output =
            if (data.boards.any { !it.customPlaces.isNullOrEmpty() })
                data.copy(format = PLACE_FORMAT)
            else data
        val bytes = gson.toJson(output).toByteArray()
        require(bytes.size <= LIMIT)
        return bytes
    }

    fun decode(
        stream: InputStream,
        holidaysForYear: (Int) -> Map<LocalDate, HolidayInfo> = { emptyMap() },
    ): Archive {
        val buffer = java.io.ByteArrayOutputStream()
        val block = ByteArray(8192)
        while (true) {
            val n = stream.read(block)
            if (n < 0) break
            require(buffer.size() + n <= LIMIT)
            buffer.write(block, 0, n)
        }
        val data = gson.fromJson(buffer.toString("UTF-8"), Archive::class.java)
        require(
            (data.format == FORMAT || data.format == PLACE_FORMAT) &&
                (data.backup || data.kind == "schedule" && data.boards.size == 1)
        )
        require(
            data.boards.isNotEmpty() &&
                data.boards.map { it.id }.distinct().size == data.boards.size
        )
        require(data.boards.any { it.id == data.activeId })
        val years = mutableMapOf<Int, Map<LocalDate, HolidayInfo>>()
        data.boards.forEach { board ->
            validate(board) { year -> years.getOrPut(year) { holidaysForYear(year) } }
        }
        return if (data.backup) data
        else data.copy(boards = listOf(data.boards.single().shareable()), activeId = "schedule")
    }

    private fun validate(b: Board, holidaysForYear: (Int) -> Map<LocalDate, HolidayInfo>) {
        fun date(value: String) {
            require(LocalDate.parse(value).year in 1..9999)
        }
        fun time(value: String) {
            require(LocalTime.parse(value).format(timeFormatter) == value)
        }
        date(b.anchor)
        require(b.id.isNotBlank() && b.name.isNotBlank())
        val ids = b.duties.map { it.id }.toSet()
        require(ids.size == b.duties.size && REST in ids && b.workDuties.isNotEmpty())
        require(b.sequence.all { it in ids } && (!b.weekly || b.sequence.size == 7))
        val places = b.locations
        require(
            places.distinctBy { it.label.lowercase() }.size == places.size &&
                places.none { it == Workplace.TRIP }
        )
        b.customPlaces.orEmpty().forEach { require(Workplace.custom(it.label) == it) }
        fun duty(d: Duty) {
            require(
                d.id.isNotBlank() &&
                    d.id in ids &&
                    d.color in 0..6 &&
                    d.name.isNotBlank() &&
                    d.short.isNotBlank()
            )
            require(
                d.advance in -1..1440 && (d.previousAdvance == null || d.previousAdvance in 0..1440)
            )
            if (!d.off) {
                time(d.start)
                time(d.end)
            } else require(!d.overnight && d.breakMinutes == 0)
            require(d.valid)
            require(WorkDay.entries.all { d.rule[it] in places })
            d.wake?.let(::time)
            d.punch?.let(::time)
            d.alarms.forEach {
                require(it.id.isNotBlank() && it.name.isNotBlank())
                time(it.time)
            }
        }
        fun change(c: Change) {
            duty(c.duty)
            require(c.place == null || c.place in places || c.place == Workplace.TRIP)
            require(c.attendance == null || !c.duty.off)
            if (c.followDuty) require(c.attendance == null)
            if (c.wholeExtra)
                require(
                    c.attendance == Attendance.EXTRA &&
                        c.extraMinutes.toLong() == c.duty.duration - c.duty.breakMinutes
                )
            require(
                if (c.attendance == Attendance.EXTRA) c.extraMinutes in 1..1440
                else c.extraMinutes == 0
            )
        }
        b.duties.forEach(::duty)
        b.changes.forEach { (key, c) ->
            date(key)
            change(c)
        }
        val taken = mutableSetOf<String>()
        require(b.trades.distinctBy { it.id }.size == b.trades.size)
        b.trades.forEach { t ->
            require(t.id.isNotBlank() && t.person.isNotBlank())
            requireNotNull(t.kind)
            requireNotNull(t.note)
            listOfNotNull(t.first, t.payback).forEach {
                date(it.date)
                if (!t.canceled) require(taken.add(it.date))
                change(it.before)
                change(it.after)
            }
            requireNotNull(t.first)
        }
        b.pay?.let { r ->
            require(listOf(r.hourly, r.overtime, r.allowance).all { it in 0..999999999L })
            require(r.nights.all { it in ids && it != REST })
        }
        require(b.validate() == null)
        val holidays =
            b.exceptionYears().flatMap { holidaysForYear(it).entries }.associate { it.toPair() }
        require(ShiftScheduler(b, holidays).conflict() == null)
    }
}
