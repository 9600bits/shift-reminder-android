package com.shiftreminder.app

import com.google.gson.Gson
import java.time.*
import org.junit.Assert.*
import org.junit.Test

class VersionThreeTest {
    private val start = LocalDate.of(2026, 12, 1)
    private val source = Template.HYBRID.create(start)
    private val day = source.duty("DAY")
    private val night = source.duty("NIGHT")
    private val rest = source.duty(REST)
    private val month = YearMonth.from(start)
    private val board =
        source.copy(
            changes =
                mapOf(
                    start.toString() to Change(day, attendance = Attendance.LEAVE, note = "请假备注"),
                    start.plusDays(1).toString() to
                        Change(night, attendance = Attendance.EXTRA, extraMinutes = 90),
                    start.plusDays(3).toString() to Change(day, attendance = Attendance.TRAVEL),
                ),
            pay = PayRates(2000, 3500, 8000),
        )

    @Test
    fun attendanceAndPay() {
        val all = ShiftScheduler(board).range(start, 4)
        assertEquals("请假", all[0].label)
        assertNull(all[0].reminderAt)
        assertEquals(0L, all[0].minutes)
        assertFalse(all[0].rest)
        assertEquals(Workplace.TRIP, all.last().place)
        val pay = estimate(all, board.pay!!)
        assertEquals(1440L, pay.minutes)
        assertEquals(90L, pay.extra)
        assertEquals(1, pay.nights)
        assertEquals("612.50", pay.total.yuan())
        assertEquals(0, estimate(all, PayRates(nights = emptyList())).nights)
    }

    @Test
    fun manualUnassignedAndSharedRest() {
        val manual =
            Template.MANUAL.create(start)
                .copy(
                    changes =
                        mapOf(
                            "2026-12-02" to Change(night),
                            "2026-12-03" to Change(rest),
                            "2026-12-04" to Change(rest),
                            "2027-04-01" to Change(day),
                        )
                )
        assertNull(manual.validate())
        val s = ShiftScheduler(manual)
        assertTrue(s.shiftFor(start).pending)
        assertFalse(s.freeAllDay(start))
        assertNull(s.shiftFor(start).reminderAt)
        assertFalse(s.freeAllDay(start.plusDays(2)))
        assertTrue(s.freeAllDay(start.plusDays(3)))
        assertEquals(LocalDate.parse("2027-04-01"), s.next(start.plusDays(3).atStartOfDay())!!.date)
        assertEquals(
            listOf(start.plusDays(3)),
            sharedDaysOff(
                month,
                listOf(s, ShiftScheduler(source), ShiftScheduler(source.copy(id = uid()))),
            ),
        )
        assertTrue(sharedDaysOff(month, listOf(s, ShiftScheduler(board))).isEmpty())
    }

    @Test
    fun lunarAndTerms() {
        assertEquals("农历正月初一", lunarLabel(LocalDate.parse("2026-02-17"))!!.full)
        assertEquals("冬至", lunarLabel(LocalDate.parse("2026-12-22"))!!.compact)
        assertEquals("清明", lunarLabel(LocalDate.parse("2026-04-05"))!!.term)
        assertNull(lunarLabel(LocalDate.of(1800, 1, 1)))
    }

    @Test
    fun earlierBoardWithoutNewFields() {
        val gson = Gson()
        val data =
            gson
                .toJsonTree(source.copy(changes = mapOf(start.toString() to Change(night))))
                .asJsonObject
        data.remove("manual")
        data.getAsJsonObject("changes").getAsJsonObject(start.toString()).remove("extraMinutes")
        val read = gson.fromJson(data, Board::class.java)
        assertNull(read.pay)
        assertFalse(read.manual)
        assertEquals("夜班", ShiftScheduler(read).shiftFor(start).label)
        assertEquals(0, ShiftScheduler(read).shiftFor(start).extraMinutes)
    }

    @Test
    fun backupRoundTripAndSafeMerge() {
        val deal = Trade("同事李", Deal.COVER, Leg("2026-12-07", Change(rest), Change(day)), "私密记录")
        val original =
            board.copy(trades = listOf(deal)).edit(day.copy(alarms = listOf(Bell("叫醒", "08:00"))))
        val manual = Template.MANUAL.create(start)
        val library = Library(listOf(manual, original), original.id)
        val json = Archives.encode(library, true)
        val decoded = Archives.decode(json.inputStream())
        assertEquals(library.boards, decoded.boards)
        val restored = decoded.mergeInto(Library(emptyList(), ""))
        assertEquals(original, restored.current.copy(id = original.id))
        val merged = decoded.mergeInto(library)
        assertEquals(4, merged.boards.map { it.id }.distinct().size)
        assertEquals(library.current, merged.current)
        val public = Archives.encode(library, false)
        val text = String(public)
        listOf("叫醒", "私密记录", "同事李", "请假备注", "hourly").forEach { assertFalse(text.contains(it)) }
        val shared = Archives.decode(public.inputStream()).boards.single()
        assertTrue(shared.duties.all { it.advance < 0 })
        assertTrue(shared.trades.isEmpty() && shared.changes.isEmpty())
        assertEquals(original.sequence, shared.sequence)
        assertEquals(day.rule, shared.duty("DAY").rule)
    }

    @Test
    fun damagedFilesRejected() {
        for (wrong in listOf("{}", "null", "[]", "{")) assertTrue(
            runCatching { Archives.decode(wrong.byteInputStream()) }.isFailure
        )
        val invalid = board.copy(sequence = listOf("unknown"))
        assertTrue(
            runCatching {
                    Archives.decode(
                        Archives.encode(Library(listOf(invalid), invalid.id), true).inputStream()
                    )
                }
                .isFailure
        )
    }

    @Test
    fun manualSharingPreservesDatesWithoutNotes() {
        val manual = Template.MANUAL.create(start).copy(changes = board.changes)
        val archive =
            Archives.decode(
                Archives.encode(Library(listOf(manual), manual.id), false).inputStream()
            )
        val copy = archive.boards.single()
        assertTrue(copy.manual)
        assertEquals(manual.changes.keys, copy.changes.keys)
        assertTrue(
            copy.changes.values.all {
                it.attendance == null && it.note == null && it.extraMinutes == 0
            }
        )
    }

    @Test
    fun manualDutyCorrectionsAndFullShiftOvertime() {
        val b =
            Template.MANUAL.create(start)
                .copy(
                    changes =
                        mapOf(
                            start.toString() to Change(day, followDuty = true),
                            start.plusDays(1).toString() to
                                Change(
                                    day,
                                    attendance = Attendance.EXTRA,
                                    extraMinutes = 720,
                                    wholeExtra = true,
                                ),
                        )
                )
                .edit(day.copy(start = "12:00"))
        val pair = ShiftScheduler(b).range(start, 2)
        assertEquals("12:00", pair.first().type.start)
        assertEquals("10:00", pair.last().type.start)
        val pay = estimate(pair, PayRates(1000, 1500, 0))
        assertEquals(600L, pay.minutes)
        assertEquals(720L, pay.extra)
        assertEquals("280.00", pay.total.yuan())
        val library = Library(listOf(b), b.id)
        assertEquals(
            b,
            Archives.decode(Archives.encode(library, true).inputStream()).boards.single(),
        )
    }

    @Test
    fun weeklyBackupChecksNightAgainstRealHolidayAndMakeupDay() {
        val mayDay = LocalDate.of(2026, 5, 1)
        val makeup = LocalDate.of(2026, 5, 9)
        val data =
            mapOf(
                mayDay to HolidayInfo(mayDay, "劳动节", true),
                makeup to HolidayInfo(makeup, "补班", false),
            )
        val weekdays = Template.WEEKDAYS.create(mayDay)
        fun backup(before: LocalDate): ByteArray {
            val original =
                weekdays.copy(changes = mapOf(before.minusDays(1).toString() to Change(night)))
            return Archives.encode(Library(listOf(original), original.id), true)
        }
        val ok = Archives.decode(backup(mayDay).inputStream()) { data }
        assertNull(ShiftScheduler(ok.boards.single(), data).conflict())
        assertTrue(runCatching { Archives.decode(backup(makeup).inputStream()) { data } }.isFailure)
    }

    @Test
    fun duplicateActiveTradeDatesAreRejectedButCanceledHistoryIsAllowed() {
        val first = Trade("小李", Deal.ASK, Leg(start.toString(), Change(day), Change(rest)))
        val second = first.copy(id = uid(), person = "小王")
        fun decode(other: Trade): Archive {
            val original = source.copy(trades = listOf(first, other))
            return Archives.decode(
                Archives.encode(Library(listOf(original), original.id), true).inputStream()
            )
        }
        assertTrue(runCatching { decode(second) }.isFailure)
        assertEquals(2, decode(second.copy(canceled = true)).boards.single().trades.size)
    }
}
