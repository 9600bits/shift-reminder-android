package com.shiftreminder.app

import com.google.gson.Gson
import java.time.*
import org.junit.Assert.*
import org.junit.Test

class WorkplaceTest {
    private val monday = LocalDate.of(2026, 12, 7)
    private val saturday = monday.plusDays(5)
    private val hq = Workplace.custom("总部")
    private val park = Workplace.custom("西区园区")
    private val original = Template.HYBRID.create(monday)
    private val day = original.duty("DAY")
    private val rest = original.duty(REST)
    private val edited = day.copy(rule = day.rule.copy(regular = hq, makeup = park))
    private val board = original.addPlace(hq).addPlace(park).edit(edited)

    @Test
    fun readsLegacyBooleanRulesAndEnumOverrides() {
        val gson = Gson()
        val rule =
            gson.fromJson(
                """{"regular":false,"weekend":true,"holiday":true,"makeup":false}""",
                LocationRule::class.java,
            )
        assertEquals(day.rule, rule)
        assertEquals(Workplace.HOME, gson.fromJson("\"HOME\"", Workplace::class.java))
        assertEquals(Workplace.SITE, gson.fromJson("\"SITE\"", Workplace::class.java))
        assertTrue(gson.toJson(rule).contains("\"makeup\":false"))
        val old = original.copy(changes = mapOf(monday.toString() to Change(day, Workplace.HOME)))
        val raw = gson.toJson(old)
        assertFalse(raw.contains("customPlaces"))
        assertTrue(raw.contains("\"place\":\"HOME\""))
        val roundTrip = gson.fromJson(raw, Board::class.java)
        assertEquals(old, roundTrip)
        assertEquals(Workplace.defaults, roundTrip.locations)
    }

    @Test
    fun specialDaysAndNightShiftsResolveByStartDate() {
        val r = edited.rule
        assertEquals(hq, r.resolve(monday, null))
        assertEquals(Workplace.HOME, r.resolve(saturday, null))
        assertEquals(park, r.resolve(saturday, HolidayInfo(saturday, "补班", false)))
        assertEquals(Workplace.HOME, r.resolve(monday, HolidayInfo(monday, "放假", true)))
        val dec = LocalDate.of(2026, 12, 31)
        val overnight = board.duty("NIGHT").copy(rule = LocationRule(holiday = park))
        val special =
            board.edit(overnight).copy(changes = mapOf(dec.toString() to Change(overnight)))
        val current =
            ShiftScheduler(special, mapOf(dec to HolidayInfo(dec, "放假", true)))
                .current(dec.plusDays(1).atTime(5, 0))
        assertEquals(park, current.place)
        assertTrue(widgetLine(current).contains(park.label))
        assertTrue(current.reminderText().contains(park.label))
    }

    @Test
    fun manualOverridesKeepTimeButUseLiveAutoRule() {
        val override = Change(day.copy(start = "11:00"))
        val b = board.copy(changes = mapOf(monday.toString() to override))
        val entry = ShiftScheduler(b).shiftFor(monday)
        val editor = b.editableDuty(override, entry)
        assertEquals("11:00", editor.start)
        assertEquals(hq, editor.rule.resolve(monday, null))
        assertEquals(hq, entry.place)
        assertTrue(b.isManualDayProtected(entry))
        val fixed =
            b.copy(changes = mapOf(monday.toString() to Change(day, park, followDuty = true)))
        assertTrue(fixed.isManualDayProtected(ShiftScheduler(fixed).shiftFor(monday)))
        val normal = b.copy(changes = mapOf(monday.toString() to Change(day, followDuty = true)))
        assertFalse(normal.isManualDayProtected(ShiftScheduler(normal).shiftFor(monday)))
    }

    @Test
    fun renameAndDeleteRewriteLegsAndDatesWithoutChangingOtherBoards() {
        val change = Change(edited, hq, note = "保留备注")
        val first = Leg(monday.toString(), Change(rest), change)
        val payback = Leg(saturday.toString(), change, Change(rest))
        val b =
            board.copy(
                changes = mapOf(monday.toString() to change),
                trades = listOf(Trade("小李", Deal.COVER, first, payback = payback)),
            )
        val renamed = b.replacePlace(hq, Workplace.custom("新总部"))
        assertEquals("新总部", renamed.trades.single().payback!!.before.place!!.label)
        assertEquals("新总部", renamed.duty("DAY").rule.regular.label)
        val changed = b.updateTradePlace(monday, park)
        assertEquals(park, ShiftScheduler(changed).shiftFor(monday).place)
        assertEquals(hq, changed.changes.getValue(monday.toString()).place)
        assertEquals(payback, changed.trades.single().payback)
        val removed = b.replacePlace(hq, null)
        assertFalse(Gson().toJson(removed).contains("总部"))
        assertEquals(Workplace.SITE, removed.trades.single().first.after.place)
        assertEquals("保留备注", removed.changes.values.single().note)
        assertEquals(hq, b.duty("DAY").rule.regular)
    }

    @Test
    fun backupIncludesAllButShareAndScanLimitPrivateNames() {
        val privatePlace = Workplace.custom("未用的私人地点")
        val extra = Workplace.custom("临时办公点")
        val b =
            board
                .addPlace(privatePlace)
                .addPlace(extra)
                .copy(
                    manual = true,
                    sequence = listOf(REST),
                    changes = mapOf(monday.toString() to Change(edited, extra, followDuty = true)),
                )
        val lib = Library(listOf(b), b.id)
        val backup = Archives.decode(Archives.encode(lib, true).inputStream())
        assertEquals(b, backup.boards.single())
        assertEquals("shift-reminder/2", backup.format)
        val legacy = Library(listOf(original), original.id)
        assertEquals(
            "shift-reminder/1",
            Archives.decode(Archives.encode(legacy, false).inputStream()).format,
        )
        val shared = Archives.decode(Archives.encode(lib, false).inputStream()).boards.single()
        assertFalse(privatePlace in shared.locations)
        assertTrue(extra in shared.locations)
        assertEquals(extra, ShiftScheduler(shared).shiftFor(monday).place)
        val scan = scanBase(b, YearMonth.from(monday))
        assertEquals(listOf(hq, park), scan.customPlaces)
        assertEquals(edited.rule, scan.duty("DAY").rule)
    }

    @Test
    fun invalidPlacesAndUnknownReferencesAreRejected() {
        for (name in
            listOf("", " 总部", "现场上班", "居家上班", "出差", "自动", "a\nb", "x".repeat(17))) assertTrue(
            runCatching { Workplace.custom(name) }.isFailure
        )
        assertTrue(runCatching { board.addPlace(hq) }.isFailure)
        assertTrue(runCatching { board.replacePlace(hq, park) }.isFailure)
        val invalid = board.copy(customPlaces = null)
        val json = Archives.encode(Library(listOf(invalid), invalid.id), true)
        assertTrue(runCatching { Archives.decode(json.inputStream()) }.isFailure)
    }
}
