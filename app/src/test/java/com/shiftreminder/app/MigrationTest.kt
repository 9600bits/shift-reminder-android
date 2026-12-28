package com.shiftreminder.app

import android.app.*
import java.time.*
import java.util.concurrent.FutureTask
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MigrationTest {
    @Test
    fun legacyToDatabaseRoundTripAndReminders() {
        val app = RuntimeEnvironment.getApplication()
        val task = FutureTask {
            val prefs = app.getSharedPreferences("shift_store", 0)
            val store = ShiftStore(app)
            val empty = store.load()
            assertTrue(empty.isEmpty)
            assertTrue(empty.needsSetup)
            prefs
                .edit()
                .putString("calendar_event_refs", "42=2026-12-27")
                .putString("pattern", "invalid")
                .putString("overrides", "")
                .commit()
            assertTrue(store.load().isEmpty)
            assertNull(store.scheduler())
            ReminderScheduler(app).scheduleNextThirtyDays()
            assertTrue(
                Shadows.shadowOf(app.getSystemService(AlarmManager::class.java))
                    .scheduledAlarms
                    .isEmpty()
            )
            prefs
                .edit()
                .putString("start_date", "2026-12-25")
                .putString("pattern", "DAY,NIGHT,REST,REST,ADMIN")
                .putString("overrides", "2026-12-26=ADMIN|invalid=NO")
                .putString("wake_alarm_DAY", "07:00")
                .putString("punch_alarm_DAY", "08:20")
                .putString("custom_alarms_DAY", "ID~%E6%89%93%E5%8D%A1~08:23")
                .commit()
            val first = store.load()
            assertFalse(first.needsSetup)
            val old = first.current
            assertEquals("2026-12-25", old.anchor)
            assertEquals("ADMIN", old.changes["2026-12-26"]!!.duty.id)
            assertEquals("07:00", old.duty("DAY").wake)
            assertEquals("08:20", old.duty("DAY").punch)
            assertEquals("打卡", old.duty("DAY").alarms.single().name)
            assertEquals(Template.ADMIN_ROTATION.title, old.name)
            val named = old.copy(name = "原版倒班")
            store.save(first.put(named))
            assertEquals(old, store.load().current)
            val custom = old.copy(name = "个人轮班")
            store.save(first.put(custom))
            assertEquals(custom, store.load().current)
            val b = Template.HYBRID.create(LocalDate.now())
            val off = Change(b.duty(REST))
            val t = Trade("同事", Deal.ASK, Leg("2026-12-31", Change(b.duty("DAY")), off))
            val library = first.put(b.copy(trades = listOf(t)), true)
            store.save(library)
            prefs.edit().putString("pattern", "REST").commit()
            assertEquals(library, ShiftStore(app).load())
            assertTrue(store.calendarEventRefs().isNotEmpty())
            app.restoreMarker.createNewFile()
            val restored = store.load()
            assertTrue(restored.needsSetup)
            assertTrue(store.calendarEventRefs().isEmpty())
            assertEquals("REST", prefs.getString("pattern", null))
            assertEquals(library.boards, restored.boards)
            assertNull(store.scheduler())
            val extra = Template.SIX_DAYS.create(LocalDate.now())
            val activated = restored.put(extra, true)
            assertFalse(activated.needsSetup)
            assertEquals(library.boards + extra, activated.boards)
            val imported =
                Archive("shift-reminder/1", "backup", listOf(extra), extra.id).mergeInto(restored)
            assertFalse(imported.needsSetup)
            assertEquals(extra.name, imported.current.name)
            assertTrue(imported.boards.containsAll(library.boards))
            store.save(restored.copy(restored = false))
            assertFalse(app.restoreMarker.exists())
            assertEquals(library, store.load())
            val repo = HolidayRepository(app)
            assertEquals(false, repo.cachedYear(2026)[LocalDate.of(2026, 5, 9)]?.isHoliday)
            assertEquals(false, repo.cachedYear(2027)[LocalDate.of(2027, 1, 31)]?.isHoliday)
            val reminder = ReminderScheduler(app)
            reminder.scheduleNextThirtyDays(true)
            val manager = Shadows.shadowOf(app.getSystemService(AlarmManager::class.java))
            val count = manager.scheduledAlarms.size
            assertTrue(count > 10)
            reminder.scheduleNextThirtyDays(true)
            assertEquals(count, manager.scheduledAlarms.size)
            val silent = b.copy(duties = b.duties.map { it.copy(advance = -1) })
            store.save(library.put(silent, true))
            reminder.scheduleNextThirtyDays(true)
            assertEquals(1, manager.scheduledAlarms.size)
            val office = Workplace.custom("总部")
            val withPlaces =
                b.addPlace(office).edit(b.duty("DAY").copy(rule = LocationRule.all(office)))
            val next = library.put(withPlaces, true)
            assertTrue(store.saveIfCurrent(library.put(silent, true), next))
            assertFalse(store.saveIfCurrent(library, library))
            assertEquals(next, ShiftStore(app).load())
            assertEquals(
                office,
                ShiftStore(app).scheduler()!!.shiftFor(LocalDate.parse(b.anchor)).place,
            )
            val day = withPlaces.duty("DAY")
            val records =
                (1L..3500L).associate { index ->
                    LocalDate.of(2026, 1, 1).plusDays(index).toString() to
                        Change(day, office, note = "备注".repeat(58))
                }
            val large =
                next.put(withPlaces.copy(manual = true, sequence = listOf(REST), changes = records))
            val backup = Archives.encode(large, true)
            assertTrue(backup.size > 2 * 1024 * 1024)
            val copied = Archives.decode(backup.inputStream()).mergeInto(Library(emptyList(), ""))
            store.save(copied)
            assertEquals(copied, ShiftStore(app).load())
        }
        Thread(task).start()
        task.get()
    }
}
