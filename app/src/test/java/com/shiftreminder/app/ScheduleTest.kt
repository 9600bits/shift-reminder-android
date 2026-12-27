package com.shiftreminder.app

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class ScheduleTest {
    private val start = LocalDate.of(2026, 12, 31)
    private val board = Template.HYBRID.create(start)
    private val s = ShiftScheduler(board)

    @Test
    fun templatesAndCycle() {
        for (t in templates) {
            val b = t.create(start)
            assertNull(t.title, b.validate())
            assertEquals(
                b.sequence,
                ShiftScheduler(b)
                    .range(
                        if (b.weekly) start.with(java.time.DayOfWeek.MONDAY) else start,
                        b.sequence.size,
                    )
                    .map { it.type.id },
            )
        }
        assertNotNull(Template.CUSTOM.create(start).validate())
        assertEquals(
            listOf("休二", "白班", "夜班", "休一", "休二", "白班"),
            s.range(start.minusDays(1), 6).map { it.label },
        )
    }

    @Test
    fun nightAcrossMidnight() {
        val next = start.plusDays(2)
        assertEquals(start.atTime(10, 0).minusHours(12), s.shiftFor(start).reminderAt)
        assertEquals(start.plusDays(1).atTime(10, 0), s.shiftFor(start.plusDays(1)).reminderAt)
        assertEquals("夜班", s.current(next.atTime(9, 59)).label)
        assertEquals("休一", s.current(next.atTime(10, 0)).label)
        assertEquals(start.plusDays(4), s.next(next.atStartOfDay())!!.date)
        assertEquals(1440L, s.range(start, 4).sumOf { it.minutes })
    }

    @Test
    fun locationsAndMakeup() {
        val weekend = LocalDate.of(2026, 5, 9)
        val holiday = LocalDate.of(2026, 5, 1)
        val monday = LocalDate.of(2026, 5, 11)
        fun at(day: LocalDate, off: Boolean?, shift: Int = 0): ShiftEntry {
            val b = board.copy(anchor = day.minusDays(shift.toLong()).toString())
            return ShiftScheduler(
                    b,
                    if (off == null) emptyMap() else mapOf(day to HolidayInfo(day, "劳动节", off)),
                )
                .shiftFor(day)
        }
        assertEquals(Workplace.SITE, at(monday, null).place)
        assertEquals(Workplace.HOME, at(weekend, null).place)
        assertEquals(Workplace.HOME, at(holiday, true).place)
        assertEquals(Workplace.SITE, at(weekend, false).place)
        assertEquals(Workplace.HOME, at(weekend, false, 1).place)
        assertNull(at(weekend, false, 2).place)
    }

    @Test
    fun administrativeHoliday() {
        val holiday = LocalDate.of(2026, 5, 1)
        val makeup = LocalDate.of(2026, 5, 9)
        val b = Template.WEEKDAYS.create(start)
        val holidays =
            mapOf(
                holiday to HolidayInfo(holiday, "劳动节", true),
                makeup to HolidayInfo(makeup, "补班", false),
            )
        val schedule = ShiftScheduler(b, holidays)
        assertTrue(schedule.shiftFor(holiday).type.off)
        assertEquals(480L, schedule.shiftFor(makeup).minutes)
        assertTrue(
            ShiftScheduler(b.copy(followHolidays = false), holidays).shiftFor(makeup).type.off
        )
    }

    @Test
    fun manualOverrideAndCrossDayConflict() {
        val first =
            board.copy(
                changes = mapOf(start.toString() to Change(board.duty("DAY"), Workplace.HOME))
            )
        assertEquals(Workplace.HOME, ShiftScheduler(first).shiftFor(start).place)
        val bad =
            board.copy(changes = mapOf(start.plusDays(2).toString() to Change(board.duty("EARLY"))))
        assertNotNull(ShiftScheduler(bad).conflict())
        assertNotNull(board.copy(sequence = listOf("EARLY", "NIGHT")).validate())
        assertEquals(s.shiftFor(start.plusDays(3)), ShiftScheduler(bad).shiftFor(start.plusDays(3)))
    }

    @Test
    fun tradeRepaymentAndCancel() {
        val pay = start.plusDays(3)
        val trade =
            Trade(
                "王",
                Deal.ASK,
                Leg(start.toString(), s.shiftFor(start).snapshot(), Change(board.duty(REST))),
            )
        assertTrue(trade.pending)
        assertEquals(720L, trade.minutes)
        val done =
            trade.copy(
                payback = Leg(pay.toString(), s.shiftFor(pay).snapshot(), Change(board.duty("DAY")))
            )
        assertFalse(done.pending)
        val swapped = ShiftScheduler(board.copy(trades = listOf(done)))
        assertNull(swapped.shiftFor(start).reminderAt)
        assertEquals(pay.minusDays(1).atTime(22, 0), swapped.shiftFor(pay).reminderAt)
        assertEquals(
            s.range(start, 4).sumOf { it.minutes },
            swapped.range(start, 4).sumOf { it.minutes },
        )
        val restored = ShiftScheduler(board.copy(trades = listOf(done.copy(canceled = true))))
        assertEquals(s.range(start, 5), restored.range(start, 5))
    }

    @Test
    fun exchangeAndIndependentBoards() {
        val sameDay =
            Trade(
                "李",
                Deal.EXCHANGE,
                Leg(start.toString(), s.shiftFor(start).snapshot(), Change(board.duty("NIGHT"))),
            )
        val first = board.copy(trades = listOf(sameDay))
        val other = Template.ADMIN_ROTATION.create(start)
        val l = Library(listOf(first), first.id).put(other, true)
        assertFalse(sameDay.pending)
        assertTrue(l.current.trades.isEmpty())
        assertEquals("NIGHT", ShiftScheduler(l.put(first, true).current).shiftFor(start).type.id)
        assertEquals("08:30", ShiftScheduler(l.current).shiftFor(start).type.start)
    }

    @Test
    fun disabledReminder() {
        assertNull(
            ShiftScheduler(board.edit(board.duty("DAY").copy(advance = -1)))
                .shiftFor(start)
                .reminderAt
        )
        assertEquals(
            start.atTime(9, 30),
            ShiftScheduler(board.edit(board.duty("DAY").copy(advance = 30)))
                .shiftFor(start)
                .reminderAt,
        )
    }

    @Test
    fun onTimeNotificationSurvivesDispatchLatency() {
        val atStart =
            ShiftScheduler(board.edit(board.duty("DAY").copy(advance = 0))).shiftFor(start)
        val trigger = atStart.reminderAt!!
        assertTrue(atStart.acceptsReminder(trigger.toString(), trigger))
        assertTrue(atStart.acceptsReminder(trigger.toString(), trigger.plusSeconds(1)))
        assertFalse(atStart.acceptsReminder(trigger.toString(), trigger.plusHours(1)))
        assertFalse(atStart.acceptsReminder(trigger.minusMinutes(1).toString(), trigger))
        val ahead = s.shiftFor(start)
        assertFalse(ahead.acceptsReminder(ahead.reminderAt.toString(), trigger))
        val rest = s.shiftFor(start.plusDays(2))
        assertFalse(rest.acceptsReminder(null, trigger))
    }

    @Test
    fun turningRemindersBackOnKeepsTheChosenLeadTime() {
        for (minutes in listOf(0, 45, 720, 1440)) {
            val d = board.duty("NIGHT").copy(advance = minutes)
            val muted = d.reminders(false)
            assertEquals(-1, muted.advance)
            assertEquals(minutes, muted.reminders(true).advance)
        }
    }

    @Test
    fun editedRuleAppliesOnlyToAutomaticLocation() {
        val override = board.duty("DAY").copy(start = "11:00")
        val day = board.duty("DAY").copy(rule = LocationRule(true, true, true, true))
        val automatic = board.edit(day).copy(changes = mapOf(start.toString() to Change(override)))
        val manual =
            automatic.copy(changes = mapOf(start.toString() to Change(override, Workplace.SITE)))
        assertEquals(Workplace.HOME, ShiftScheduler(automatic).shiftFor(start).place)
        assertEquals("11:00", ShiftScheduler(automatic).shiftFor(start).type.start)
        assertEquals(Workplace.SITE, ShiftScheduler(manual).shiftFor(start).place)
    }

    @Test
    fun templatesForNewUsers() {
        val standard = Template.DAY_NIGHT.create(start)
        assertEquals("08:00", standard.duty("DAY").start)
        assertEquals("20:00", standard.duty("NIGHT").start)
        assertEquals(board.sequence, standard.sequence)
        val holiday = HolidayInfo(start, "假期", true)
        val calendar = ShiftScheduler(standard, mapOf(start to holiday))
        assertEquals(Workplace.SITE, calendar.shiftFor(start).place)
        assertEquals(Workplace.SITE, calendar.shiftFor(start.plusDays(1)).place)
        val first = Library(emptyList(), "").put(standard.withReminder(-1), true)
        assertEquals(1, first.boards.size)
        assertTrue(ShiftScheduler(first.current).range(start, 30).all { it.reminderAt == null })
        val saturday = LocalDate.of(2026, 5, 16)
        val single = Template.SIX_DAYS.create(saturday)
        assertEquals(480, ShiftScheduler(single).shiftFor(saturday).minutes)
        assertTrue(ShiftScheduler(single).shiftFor(saturday.plusDays(1)).type.off)
        val makeup = saturday.plusDays(1)
        assertEquals(
            480,
            ShiftScheduler(single, mapOf(makeup to HolidayInfo(makeup, "补班", false)))
                .shiftFor(makeup)
                .minutes,
        )
        val nights = ShiftScheduler(Template.ALTERNATE_NIGHT.create(start))
        assertEquals(start.plusDays(1).atTime(8, 0), nights.shiftFor(start).endsAt)
        assertTrue(nights.shiftFor(start.plusDays(1)).type.off)
    }
}
