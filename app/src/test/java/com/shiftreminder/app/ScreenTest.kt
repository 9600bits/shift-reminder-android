package com.shiftreminder.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.activity.compose.setContent
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import java.io.File
import java.time.*
import kotlinx.coroutines.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "zh-rCN-w412dp-h915dp-xxhdpi")
class ScreenTest {
    @Test
    fun renderScreens() {
        // Keep both configurations on the same Android looper and Compose frame clock.
        renderSuite(false)
        renderSuite(true)
    }

    private fun renderSuite(compact: Boolean) {
        val resolver = RuntimeEnvironment.getApplication().contentResolver
        val durationKey = android.provider.Settings.Global.ANIMATOR_DURATION_SCALE
        val previous = android.provider.Settings.Global.getFloat(resolver, durationKey, 1f)
        if (compact) android.provider.Settings.Global.putFloat(resolver, durationKey, 0f)
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val a = controller.get()
        val monday = LocalDate.of(2026, 12, 28)
        val base = Template.HYBRID.create(monday)
        val leg = Leg("2026-12-24", Change(base.duty("DAY")), Change(base.duty(REST)))
        val board = base.copy(trades = listOf(Trade("小林", Deal.ASK, leg)))
        val scope = MainScope()
        val p = Planner(a, scope, Library(listOf(board), board.id))
        p.now = monday.atTime(16, 28)
        p.day = monday
        p.month = YearMonth.from(monday)
        p.days = p.repo.cachedYear(2026)
        p.theme = 1
        a.setContentView(
            androidx.compose.ui.platform.ComposeView(a).apply {
                setContent {
                    val density = androidx.compose.ui.platform.LocalDensity.current
                    val config = android.content.res.Configuration(a.resources.configuration)
                    if (compact) {
                        config.screenWidthDp = 320
                        config.screenHeightDp = 672
                    }
                    androidx.compose.runtime.CompositionLocalProvider(
                        androidx.compose.ui.platform.LocalConfiguration provides config,
                        androidx.compose.ui.platform.LocalDensity provides
                            androidx.compose.ui.unit.Density(
                                density.density,
                                if (compact) 1.3f else 1f,
                            ),
                    ) {
                        PlannerApp(p)
                    }
                }
            }
        )
        val root = a.findViewById<android.view.ViewGroup>(android.R.id.content)!!.getChildAt(0)!!
        fun settle() {
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350))
        }
        var frameNumber = 0
        fun frame() {
            if (compact || System.getenv("SHIFT_CAPTURE") != "1") return
            val image = Bitmap.createBitmap(412, 915, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(image)
            canvas.scale(412f / root.width, 915f / root.height)
            root.draw(canvas)
            val file = File("build/screens/motion/%03d.png".format(frameNumber++))
            file.parentFile!!.mkdirs()
            file.outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            image.recycle()
        }

        fun swipe(surface: View, dx: Float, dy: Float = 0f, record: Boolean = false) {
            val looper = Shadows.shadowOf(Looper.getMainLooper())
            val start = SystemClock.uptimeMillis()
            fun send(action: Int, f: Float) {
                val event =
                    MotionEvent.obtain(
                        start,
                        SystemClock.uptimeMillis(),
                        action,
                        surface.width * (.5f + dx * (f - .5f)),
                        surface.height * (.54f + dy * (f - .5f)),
                        0,
                    )
                surface.dispatchTouchEvent(event)
                event.recycle()
            }
            if (record) frame()
            send(MotionEvent.ACTION_DOWN, 0f)
            repeat(12) { i ->
                looper.idleFor(Duration.ofMillis(32))
                send(MotionEvent.ACTION_MOVE, (i + 1) / 12f)
                if (record) frame()
            }
            send(MotionEvent.ACTION_UP, 1f)
            repeat(16) {
                looper.idleFor(Duration.ofMillis(32))
                if (record) frame()
            }
            settle()
        }

        fun render(name: String) {
            val w =
                if (compact) (320 * a.resources.displayMetrics.density).toInt()
                else a.resources.displayMetrics.widthPixels
            val h =
                if (compact) (672 * a.resources.displayMetrics.density).toInt()
                else a.resources.displayMetrics.heightPixels
            repeat(3) {
                settle()
                root.measure(
                    View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
                )
                root.layout(0, 0, w, h)
            }
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bitmap))
            val file = File("build/screens/" + (if (compact) "small-" else "") + name + ".png")
            file.parentFile!!.mkdirs()
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            check(
                (0 until h step 7).sumOf { y ->
                    (0 until w step 7).count { x ->
                        val pixel = bitmap.getPixel(x, y)
                        android.graphics.Color.blue(pixel) - android.graphics.Color.red(pixel) > 50
                    }
                } > 10
            ) {
                "missing screen $name"
            }
        }
        val configured = p.library
        p.library = Library(emptyList(), "")
        render("welcome")
        p.library = configured
        render("home")
        // Allow the off-main lunar calculation to commit before capturing a reference frame.
        repeat(6) {
            Thread.sleep(45)
            settle()
        }
        render("home")
        if (compact) {
            val before = p.month
            swipe(root, -.64f)
            check(p.month == before.plusMonths(1)) { "compact next month" }
            swipe(root, .64f)
            check(p.month == before) { "compact previous month" }
            swipe(root, .02f, -.20f)
            check(p.month == before && p.calendarDay == null && p.popup == null) {
                "vertical drag changed month"
            }
        }
        if (!compact) {
            // Drive real touch events at the measured calendar cells, including the long-press
            // timeout.
            fun find(node: SemanticsNode, label: String): SemanticsNode? {
                if (
                    node.config.getOrNull(SemanticsProperties.ContentDescription)?.any {
                        it.startsWith(label)
                    } == true
                )
                    return node
                return node.children.firstNotNullOfOrNull { find(it, label) }
            }
            fun press(date: LocalDate, long: Boolean) {
                val owner =
                    ((root as android.view.ViewGroup).getChildAt(0) as RootForTest).semanticsOwner
                val point =
                    checkNotNull(find(owner.rootSemanticsNode, date.dayLabel())).boundsInRoot.center
                val start = SystemClock.uptimeMillis()
                fun event(action: Int) {
                    val e =
                        MotionEvent.obtain(
                            start,
                            SystemClock.uptimeMillis(),
                            action,
                            point.x,
                            point.y,
                            0,
                        )
                    root.dispatchTouchEvent(e)
                    e.recycle()
                }
                event(MotionEvent.ACTION_DOWN)
                val looper = Shadows.shadowOf(Looper.getMainLooper())
                repeat(if (long) 75 else 6) {
                    looper.idleFor(Duration.ofMillis(10))
                    if (long && p.popup == null) Thread.sleep(10)
                }
                event(MotionEvent.ACTION_UP)
                settle()
            }
            val december = YearMonth.from(monday)
            swipe(root, -.055f)
            check(p.month == december && p.calendarDay == null && p.popup == null) {
                "small drag changed selection"
            }
            swipe(root, -.69f, record = true)
            check(p.month == december.plusMonths(1) && p.calendarDay == null && p.popup == null) {
                "failed next month: ${p.month}"
            }
            render("january")
            swipe(root, .69f, record = true)
            check(p.month == december && p.popup == null) { "failed previous month: ${p.month}" }
            render("returned")
            val owner =
                ((root as android.view.ViewGroup).getChildAt(0) as RootForTest).semanticsOwner
            fun hasText(node: SemanticsNode, prefix: String): Boolean =
                node.config.getOrNull(SemanticsProperties.Text)?.any {
                    it.text.startsWith(prefix)
                } == true || node.children.any { hasText(it, prefix) }

            val workingTime = p.now
            p.now = monday.atTime(9, 29, 59)
            render("home-before")
            check(!hasText(owner.rootSemanticsNode, "距上班"))
            p.now = monday.atTime(9, 30)
            render("home-counting")
            check(hasText(owner.rootSemanticsNode, "距上班"))
            p.now = workingTime
            repeat(3) { settle() }
            check(hasText(owner.rootSemanticsNode, "距下班"))

            fun clickControl(label: String) {
                val node = checkNotNull(find(owner.rootSemanticsNode, label))
                check(
                    node.config[androidx.compose.ui.semantics.SemanticsActions.OnClick]
                        .action
                        ?.invoke() == true
                )
                repeat(3) { settle() }
            }
            clickControl("下月")
            check(p.month == december.plusMonths(1))
            clickControl("上月")
            check(p.month == december)
            press(monday.plusDays(1), false)
            check(p.calendarDay == monday.plusDays(1) && p.popup == null && p.day == monday)
            render("selected")
            press(monday.plusDays(2), true)
            check(
                p.calendarDay == monday.plusDays(2) &&
                    p.popup == Popup.DATE &&
                    p.day == monday.plusDays(2)
            ) {
                "long-press ${p.calendarDay} ${p.popup} ${p.day} ${android.view.ViewConfiguration.getLongPressTimeout()}"
            }
            check(p.board.changes.isEmpty())
            p.close()
            p.calendarDay = null
            settle()
        }
        p.now = monday.plusDays(1).atTime(23, 12)
        p.day = p.today
        p.theme = 2
        render("night")
        p.theme = 1
        for (t in listOf(Tab.TRADES, Tab.ALARM, Tab.SETTINGS)) {
            p.tab = t
            render(t.name.lowercase())
        }
        p.tab = Tab.HOME
        p.library = p.library.put(Template.WEEKDAYS.create(monday))
        fun snapshotSheet(name: String) {
            val view = org.robolectric.shadows.ShadowDialog.getLatestDialog()!!.window!!.decorView
            val w = if (compact) 960 else 1236
            val h = if (compact) 2016 else 2745
            repeat(3) {
                settle()
                view.measure(
                    View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
                )
                view.layout(0, 0, w, h)
                view.draw(Canvas())
            }
            val image = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(image)
            c.drawColor(android.graphics.Color.rgb(50, 58, 71))
            view.draw(c)
            val output = File("build/screens/" + (if (compact) "small-" else "") + name + ".png")
            output.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            image.recycle()
        }
        for (type in Popup.entries) {
            p.popup = type
            settle()
            check(org.robolectric.shadows.ShadowDialog.getLatestDialog()?.isShowing == true) {
                "missing dialog $type"
            }
            if (type in listOf(Popup.FILES, Popup.PAY, Popup.COMPARE, Popup.IMAGE, Popup.DATE)) {
                repeat(4) {
                    Thread.sleep(45)
                    settle()
                }
                snapshotSheet(type.name.lowercase())
            }
            if (type == Popup.CALENDAR && !compact) {
                val dialog = checkNotNull(org.robolectric.shadows.ShadowDialog.getLatestDialog())
                val dialogView = dialog.window!!.decorView
                val before = p.month
                swipe(dialogView, -.55f)
                check(p.month == before.plusMonths(1) && p.popup == Popup.CALENDAR) {
                    "calendar sync next: ${p.month}"
                }
                swipe(dialogView, .55f)
                check(p.month == before && p.popup == Popup.CALENDAR) {
                    "calendar sync previous: ${p.month}"
                }
            }
            p.close()
            settle()
        }
        p.newSchedule(Template.MANUAL)
        settle()
        snapshotSheet("manual")
        p.close()
        settle()
        // Resuming on New Year's Day follows today unless the user is browsing another date.
        val yearEnd = LocalDate.of(2026, 12, 31)
        p.now = yearEnd.atTime(23, 59)
        p.day = yearEnd
        p.calendarDay = yearEnd
        p.month = YearMonth.from(yearEnd)
        p.refreshClock(yearEnd.plusDays(1).atStartOfDay())
        check(p.month == YearMonth.of(2027, 1) && p.day == p.today && p.calendarDay == null)
        p.calendarDay = monday
        p.month = YearMonth.from(monday)
        p.refreshClock(yearEnd.plusDays(2).atStartOfDay())
        check(p.month == YearMonth.from(monday) && p.calendarDay == monday)
        scope.cancel()
        controller.pause().stop().destroy()
        if (compact) android.provider.Settings.Global.putFloat(resolver, durationKey, previous)
    }
}
