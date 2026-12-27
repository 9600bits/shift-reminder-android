package com.shiftreminder.app

import android.app.AlarmManager
import android.graphics.*
import android.os.SystemClock
import android.view.View
import android.widget.*
import java.io.File
import java.time.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "zh-rCN-w412dp-h915dp-xxhdpi")
class LargeWidgetTest {
    private val start = LocalDate.of(2026, 12, 1)
    private val zone = ZoneId.of("Asia/Shanghai")
    private val board = Template.HYBRID.create(start)
    private val scheduler = ShiftScheduler(board)

    private fun at(days: Long, h: Int, m: Int = 0) = start.plusDays(days).atTime(h, m).atZone(zone)

    @Test
    fun boundariesAndOvernight() {
        val before = widgetState(scheduler, at(0, 9))
        assertEquals(at(0, 10).toInstant(), before.target)
        assertEquals(0, before.percent)
        assertEquals(before.target, before.nextUpdate)
        val open = widgetState(scheduler, at(0, 10))
        assertTrue(open.phase.endsWith("距下班"))
        assertEquals(at(0, 22).toInstant(), open.target)
        assertEquals(0, open.percent)
        val middle = widgetState(scheduler, at(0, 16))
        assertEquals(50, middle.percent)
        assertEquals(at(0, 16).plusSeconds(432).toInstant(), middle.nextUpdate)
        val last = widgetState(scheduler, at(0, 21, 59))
        assertEquals(99, last.percent)
        assertEquals(at(0, 22).toInstant(), last.nextUpdate)
        val done = widgetState(scheduler, at(0, 22))
        assertNull(done.target)
        assertEquals(100, done.percent)
        val late = widgetState(scheduler, at(1, 23, 59))
        assertEquals(at(2, 0).toInstant(), late.nextUpdate)
        val overnight = widgetState(scheduler, at(2, 4))
        assertEquals(50, overnight.percent)
        assertEquals("夜班 · 距下班", overnight.phase)
        assertEquals(at(2, 10).toInstant(), overnight.target)
        val off = widgetState(scheduler, at(2, 10))
        assertNull(off.percent)
        assertNull(off.target)
        assertTrue(off.phase.contains("休一"))
        assertEquals("12月5日 10:00", off.idle)
    }

    @Test
    fun editedShiftsAndDaysOff() {
        val duty =
            board.duty("DAY").copy(start = "09:00", end = "17:00", breakMinutes = 60, advance = -1)
        val one = board.copy(changes = mapOf(start.toString() to Change(duty)))
        val edit = widgetState(ShiftScheduler(one), at(0, 13))
        assertEquals(50, edit.percent)
        assertEquals(at(0, 17).toInstant(), edit.target)
        val leave =
            board.copy(
                changes = mapOf(start.toString() to Change(duty, attendance = Attendance.LEAVE))
            )
        val absent = widgetState(ShiftScheduler(leave), at(0, 13))
        assertTrue(absent.phase.contains("请假"))
        assertNull(absent.target)
        assertNull(widgetState(null, at(0, 12)).target)
        val manual = ShiftScheduler(Template.MANUAL.create(start))
        assertEquals("未排班", widgetState(manual, at(0, 12)).idle)
    }

    @Test
    fun alarmIsSharedAndCancelled() {
        val context = RuntimeEnvironment.getApplication()
        val alarms = Shadows.shadowOf(context.getSystemService(AlarmManager::class.java))
        val time = Instant.now().plusSeconds(500)
        LargeShiftWidget.schedule(context, time)
        LargeShiftWidget.schedule(context, time.plusSeconds(10))
        assertEquals(1, alarms.scheduledAlarms.size)
        assertEquals(AlarmManager.RTC, alarms.scheduledAlarms.single().getType())
        LargeShiftWidget().onDisabled(context)
        assertTrue(alarms.scheduledAlarms.isEmpty())
    }

    @Test
    fun shiftChangeAndNewYear() {
        val dec31 = LocalDate.of(2026, 12, 31)
        val b = Template.HYBRID.create(dec31.minusDays(1))
        val jan1 = dec31.plusDays(1).atTime(5, 0).atZone(zone)
        val afterMidnight = widgetState(ShiftScheduler(b), jan1)
        assertEquals(58, afterMidnight.percent)
        assertEquals(jan1.plusHours(5).toInstant(), afterMidnight.target)
        val trade =
            Trade(
                "小李",
                Deal.ASK,
                Leg(dec31.toString(), Change(b.duty("NIGHT")), Change(b.duty(REST))),
            )
        val covered = widgetState(ShiftScheduler(b.copy(trades = listOf(trade))), jan1)
        assertNull(covered.percent)
        assertNull(covered.target)
    }

    @Test
    fun removingSolidWidgetKeepsTranslucentRefresh() {
        val context = RuntimeEnvironment.getApplication()
        val widgets = android.appwidget.AppWidgetManager.getInstance(context)
        val manager = Shadows.shadowOf(widgets)
        val provider =
            android.appwidget.AppWidgetProviderInfo().apply {
                this.provider =
                    android.content.ComponentName(context, TranslucentShiftWidget::class.java)
                initialLayout = R.layout.shift_widget_translucent
            }
        manager.addBoundWidget(44, provider)
        val remaining = LargeShiftWidget.instances(context, widgets).single()
        assertTrue(remaining.second)
        assertArrayEquals(intArrayOf(44), remaining.first)
        LargeShiftWidget.schedule(context, Instant.now().plusSeconds(360))
        LargeShiftWidget().onDisabled(context)
        val alarms = Shadows.shadowOf(context.getSystemService(AlarmManager::class.java))
        assertEquals(1, alarms.scheduledAlarms.size)
    }

    @Test
    fun launcherCountsDownWithoutRepublishing() {
        val controller = Robolectric.buildActivity(android.app.Activity::class.java).setup()
        val host = controller.get()
        val now = at(0, 16, 28)
        val root = LargeShiftWidget.views(host, scheduler, now).apply(host, FrameLayout(host))
        host.setContentView(root)
        val main = Shadows.shadowOf(android.os.Looper.getMainLooper())
        main.idleFor(Duration.ofMillis(200))
        val timer = root.findViewById<Chronometer>(R.id.widget_countdown)
        val before = timer.text.toString()
        main.idleFor(Duration.ofMillis(2200))
        assertNotEquals(before, timer.text.toString())
        controller.pause().stop().destroy()
    }

    @Test
    fun translucentBackgroundKeepsOpaqueText() {
        val context = RuntimeEnvironment.getApplication()
        val now = at(0, 16, 28)
        val view =
            LargeShiftWidget.views(context, scheduler, now, translucent = true)
                .apply(context, FrameLayout(context))
        val clock = view.findViewById<TextClock>(R.id.widget_clock)
        clock.text = now.format(timeFormatter)
        val w = 1020
        val h = 405
        repeat(3) {
            view.measure(
                View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, w, h)
        }
        val image = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(image))
        assertEquals(184, Color.alpha(image.getPixel(24, h / 2)))
        assertEquals(0, Color.alpha(image.getPixel(0, 0)))
        for (id in
            listOf(
                R.id.widget_today,
                R.id.widget_next,
                R.id.widget_countdown,
                R.id.widget_clock,
                R.id.widget_percent,
            )) {
            val text = view.findViewById<TextView>(id)
            assertEquals(255, Color.alpha(text.currentTextColor))
            assertEquals(1f, text.alpha)
        }
        assertEquals(53, view.findViewById<ProgressBar>(R.id.widget_progress).progress)
        fun save(b: Bitmap, name: String) {
            val file = File("build/screens/$name.png")
            file.parentFile!!.mkdirs()
            file.outputStream().use { check(b.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        }
        save(image, "large-translucent")
        val swatch = Bitmap.createBitmap(w + 144, h + 144, Bitmap.Config.ARGB_8888)
        val c = Canvas(swatch)
        for (light in listOf(true, false)) {
            val tones =
                if (light) intArrayOf(0xFF82B0F3.toInt(), 0xFFF5E8FF.toInt(), 0xFFFDBFA1.toInt())
                else intArrayOf(0xFF103960.toInt(), 0xFF072142.toInt(), 0xFF635DA8.toInt())
            val brush = Paint(Paint.ANTI_ALIAS_FLAG)
            brush.shader = LinearGradient(0f, 0f, 1080f, 680f, tones, null, Shader.TileMode.CLAMP)
            c.drawPaint(brush)
            brush.shader =
                RadialGradient(
                    940f,
                    100f,
                    510f,
                    if (light) 0xFFFFF4D9.toInt() else 0xCC2797BC.toInt(),
                    Color.TRANSPARENT,
                    Shader.TileMode.CLAMP,
                )
            c.drawPaint(brush)
            brush.shader = null
            brush.color = if (light) 0x558CA4EC else 0x771D3066
            c.drawCircle(250f, 1040f, 710f, brush)
            c.drawBitmap(image, 72f, 72f, null)
            save(swatch, if (light) "translucent-light" else "translucent-dark")
        }
        image.recycle()
        swatch.recycle()
    }

    @Test
    fun renderLargeAndReapply() {
        val context = RuntimeEnvironment.getApplication()
        val parent = FrameLayout(context)
        val now = at(0, 16, 28)
        val root = LargeShiftWidget.views(context, scheduler, now).apply(context, parent)
        val timer = root.findViewById<Chronometer>(R.id.widget_countdown)
        val clock = root.findViewById<TextClock>(R.id.widget_clock)
        val bar = root.findViewById<ProgressBar>(R.id.widget_progress)
        assertTrue(timer.isCountDown)
        assertEquals(Duration.ofMinutes(332).toMillis(), timer.base - SystemClock.elapsedRealtime())
        assertEquals(53, bar.progress)
        assertEquals("HH:mm", clock.format24Hour.toString())
        fun capture(name: String, t: ZonedDateTime, w: Int = 1020, h: Int = 405) {
            LargeShiftWidget.views(context, scheduler, t).reapply(context, root)
            // Freeze the simulated launcher clock at the time used for the schedule.
            clock.text = t.format(timeFormatter)
            repeat(3) {
                root.measure(
                    View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
                )
                root.layout(0, 0, w, h)
            }
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bitmap))
            val file = File("build/screens/$name.png")
            file.parentFile!!.mkdirs()
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            bitmap.recycle()
            assertEquals(
                t.toLocalDate().dayLabel(),
                root.findViewById<TextView>(R.id.widget_title).text.toString(),
            )
            val tomorrow = root.findViewById<TextView>(R.id.widget_next)
            check(tomorrow.bottom <= h && tomorrow.height > 0)
            assertTrue(clock.width > 0 && clock.height > 0)
        }
        capture("large-day", now)
        capture("large-night", at(2, 3, 12))
        capture("large-min", at(1, 22, 3), 750, 330)
        capture("large-off", at(2, 11))
        assertEquals(View.GONE, timer.visibility)
        assertEquals(View.GONE, root.findViewById<View>(R.id.widget_progress_row).visibility)
        capture("large-before", at(0, 8, 50))
        assertEquals(View.VISIBLE, timer.visibility)
        assertEquals(0, bar.progress)
        assertEquals(View.VISIBLE, root.findViewById<View>(R.id.widget_progress_row).visibility)
    }
}
