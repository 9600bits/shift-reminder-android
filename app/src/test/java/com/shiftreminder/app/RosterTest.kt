package com.shiftreminder.app

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class RosterTest {
    private val month = YearMonth.of(2026, 12)

    private fun parse(vararg rows: String) =
        parseRoster(
            rows.flatMapIndexed { y, line ->
                line.split(" ").mapIndexedNotNull { x, t ->
                    if (t == "_") null else ScanWord(t, 60f + 100 * x, 30f + 50 * y, 40f, 22f)
                }
            }
        )

    @Test
    fun rowPeopleAndMissingCells() {
        val table =
            parse("2026年12月排班", "姓名 01 02 03 04 05", "张三 白 夜 休 休 白", "李明 休 _ 白 夜 休", "张三 夜 休 休 白 夜")
        assertEquals(month, table.month)
        val people = table.options.getValue(RosterFormat.ROW)
        assertEquals(listOf("张三", "李明", "张三"), people.map { it.name })
        assertNotEquals(people.first().source, people.last().source)
        assertEquals(mapOf(1 to "休", 3 to "白", 4 to "夜", 5 to "休"), people[1].codes)
    }

    @Test
    fun columnsAndFullDates() {
        val table = parse("日期 张三 李明", "2026/12/01 D N", "2026/12/02 N 休", "2026/12/03 休 D")
        assertEquals(month, table.month)
        val people = table.options.getValue(RosterFormat.COLUMN)
        assertEquals(listOf("张三", "李明"), people.map { it.name })
        assertEquals(mapOf(1 to "N", 2 to "休", 3 to "D"), people[1].codes)
    }

    @Test
    fun namesInCellsAndConflicts() {
        val t = parse("日期 白班 夜班", "1日 小王、小林 小杨", "2日 小林 小王", "3日 小王 小王")
        val people = t.options.getValue(RosterFormat.NAMES)
        val wang = people.single { it.name == "小王" }
        assertEquals(mapOf(1 to "白班", 2 to "夜班"), wang.codes)
        assertEquals(setOf(3), wang.uncertain)
        assertEquals(2, people.single { it.name == "小林" }.codes.size)
    }

    @Test
    fun namePerShiftRow() {
        val table = parse("班次 1 2 3", "白班 张三 李四 张三", "夜班 李四 张三 李四")
        val zhang = table.options.getValue(RosterFormat.NAMES).single { it.name == "张三" }
        assertEquals(mapOf(1 to "白班", 2 to "夜班", 3 to "白班"), zhang.codes)
    }

    @Test
    fun calendar() {
        val table = parse("_ 1 2 3 4 5 6", "_ 白 夜 休 休 白 夜", "7 8 9 10 11 12 13", "休 休 白 夜 休 休 白")
        val days = table.options.getValue(RosterFormat.CALENDAR).single().codes
        assertEquals(13, days.size)
        assertEquals("夜", days[10])
    }

    @Test
    fun datesAndSequentialText() {
        val days =
            parse("12月1日 白班", "12月2日 夜班", "12月3日 休息").options.getValue(RosterFormat.LIST).single()
        assertEquals("夜班", days.codes[2])
        val seq = parse("小明 白夜休休", "小王 夜休休白").options.getValue(RosterFormat.SEQUENCE)
        assertEquals("小王", seq.last().name)
        assertEquals("白", seq.last().codes[4])
    }

    @Test
    fun privateDraftAndMapping() {
        val current = Template.HYBRID.create(month.atDay(1)).copy(pay = PayRates(123, 345, 567))
        val base = scanBase(current, month)
        val result =
            makeScanDraft(
                base,
                month,
                mapOf(1 to "A", 2 to "B", 3 to "?", 4 to "休"),
                mapOf("A" to "DAY", "B" to "NIGHT", "休" to REST),
                29,
            )
        assertNotEquals(result.id, current.id)
        assertNull(result.pay)
        assertTrue(result.manual)
        assertEquals(setOf("2026-12-29", "2026-12-30"), result.changes.keys)
        assertEquals("22:00", ShiftScheduler(result).shiftFor(month.atDay(30)).type.start)
        assertTrue(ShiftScheduler(result).shiftFor(month.atDay(31)).pending)
        assertTrue(current.changes.isEmpty())
        assertNull(dutyCode("A", base))
        assertEquals(REST, dutyCode("休", base))
    }

    @Test
    fun calendarWithPeople() {
        val t =
            parse(
                "1 2 3 4 5 6 7",
                "张三 李四 张三 王五 王五 张三 李四",
                "8 9 10 11 12 13 14",
                "李四 王五 张三 李四 张三 王五 王五",
            )
        assertEquals(RosterFormat.GRID_NAMES, t.options.keys.first())
        val z = t.options.getValue(RosterFormat.GRID_NAMES).single { it.name == "张三" }
        assertEquals(setOf(1, 3, 6, 10, 12), z.codes.keys)
        assertEquals(setOf("值班"), z.codes.values.toSet())
    }

    @Test
    fun perPersonListAndDuplicates() {
        val t = parse("日期 姓名 班次", "12月1日 李明 夜班", "12月2日 张三 白班", "12月3日 张三 早班")
        val z = t.options.getValue(RosterFormat.NAMES).single { it.name == "张三" }
        assertEquals(mapOf(2 to "白班", 3 to "早班"), z.codes)
        assertFalse(t.options.containsKey(RosterFormat.LIST))
    }

    @Test
    fun joinedHeaderAndCodes() {
        val t =
            parseRoster(
                listOf(
                    ScanWord("1234567", 400f, 30f, 700f, 32f),
                    ScanWord("小林", 12f, 90f, 40f, 28f),
                    ScanWord("白夜休休白夜休", 400f, 90f, 700f, 32f),
                )
            )
        val person = t.options.getValue(RosterFormat.ROW).single()
        assertEquals("小林", person.name)
        assertEquals(7, person.codes.size)
        assertEquals("夜", person.codes[6])
    }

    @Test
    fun trailingDaysFromNextMonthCannotOverwriteDayOne() {
        val table =
            parse(
                "2026年12月",
                "30 1 2 3 4 5 6",
                "休 白 夜 休 休 白 夜",
                "7 8 9 10 11 12 13",
                "休 休 白 夜 休 休 白",
                "21 22 23 24 25 26 27",
                "夜 休 休 白 夜 休 休",
                "28 29 30 31 1 2 3",
                "白 夜 休 休 夜 白 白",
            )
        val calendar = table.options.getValue(RosterFormat.CALENDAR).single()
        assertEquals("白", calendar.codes[1])
        assertEquals("夜", calendar.codes[29])
        assertEquals("休", calendar.codes[31])
        assertTrue(calendar.uncertain.isEmpty())
    }

    @Test
    fun multiPersonCalendarIncludesTheLastPartialWeek() {
        val table =
            parse(
                "2026年12月",
                "30 1 2 3 4 5 6",
                "周末 李明 小周 小王 李明 小周 小王",
                "21 22 23 24 25 26 27",
                "小陈 李明 小陈 小陈 小陈 小周 小周",
                "28 29 30 31 1 2 3",
                "李明 小周 小王 李明 小王 小周 李明",
            )
        val li = table.options.getValue(RosterFormat.GRID_NAMES).single { it.name == "李明" }
        assertEquals(setOf(1, 4, 22, 28, 31), li.codes.keys)
    }
}
