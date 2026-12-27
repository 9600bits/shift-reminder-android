package com.shiftreminder.app

import android.Manifest
import android.content.*
import android.content.pm.ProviderInfo
import android.database.MatrixCursor
import android.net.Uri
import android.provider.CalendarContract
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Reminders
import java.time.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CalendarTest {
    private class TestCalendar : ContentProvider() {
        val events = mutableMapOf<Long, ContentValues>()
        val alerts = mutableMapOf<Long, Int>()
        var nextId = 1L

        override fun onCreate() = true

        override fun getType(uri: Uri): String? = null

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            args: Array<out String>?,
            sort: String?,
        ): MatrixCursor {
            val result = MatrixCursor(projection!!)
            if (uri == CalendarContract.Calendars.CONTENT_URI)
                result.addRow(arrayOf<Any>(1L, "test"))
            else
                events[ContentUris.parseId(uri)]?.let { event ->
                    result.addRow(projection.map { event.get(it) })
                }
            return result
        }

        override fun insert(uri: Uri, values: ContentValues?): Uri {
            val id = nextId++
            if (uri == Events.CONTENT_URI) events[id] = ContentValues(values!!)
            else
                alerts[values!!.getAsLong(Reminders.EVENT_ID)] =
                    values.getAsInteger(Reminders.MINUTES)
            return ContentUris.withAppendedId(uri, id)
        }

        override fun delete(uri: Uri, where: String?, args: Array<out String>?): Int {
            val id = ContentUris.parseId(uri)
            alerts.remove(id)
            return if (events.remove(id) != null) 1 else 0
        }

        override fun update(
            uri: Uri,
            values: ContentValues?,
            where: String?,
            args: Array<out String>?,
        ) = 0
    }

    @Test
    fun synchronizeFutureWithoutTouchingPastOrOtherEvents() {
        val app = RuntimeEnvironment.getApplication()
        Shadows.shadowOf(app)
            .grantPermissions(Manifest.permission.WRITE_CALENDAR, Manifest.permission.READ_CALENDAR)
        val provider = TestCalendar()
        provider.attachInfo(app, ProviderInfo().apply { authority = CalendarContract.AUTHORITY })
        ShadowContentResolver.registerProviderInternal(CalendarContract.AUTHORITY, provider)
        val manager = CalendarSyncManager(app)
        val first = YearMonth.now().plusMonths(1).atDay(1)
        val b = Template.HYBRID.create(first)
        val s = ShiftScheduler(b)
        val month = YearMonth.from(first)
        val rows = s.range(first, 4)
        assertTrue(manager.syncMonth(rows, month).success)
        assertEquals(2, provider.events.size)
        assertEquals(listOf(720, 720), provider.alerts.values.toList())
        val night = provider.events.values.last()
        assertEquals(43200000L, night.getAsLong(Events.DTEND) - night.getAsLong(Events.DTSTART))
        provider.events.values.first().put(Events.DTSTART, 0L)
        val other =
            ContentUris.parseId(
                provider.insert(
                    Events.CONTENT_URI,
                    ContentValues().apply {
                        put(Events.DESCRIPTION, "unrelated")
                        put(Events.DTSTART, Long.MAX_VALUE)
                    },
                )
            )
        ShiftStore(app).replaceRefs(emptySet(), listOf(CalendarEventRef(other, first)))
        assertTrue(manager.syncMonth(emptyList(), month, true).success)
        assertTrue(provider.events.containsKey(other))
        assertEquals(2, provider.events.size)
        assertTrue(manager.deleteMonth(month).success)
        assertEquals(setOf(other), provider.events.keys)
    }
}
