package com.shiftreminder.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.*
import java.io.File
import java.time.*
import kotlinx.coroutines.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "zh-rCN-w412dp-h915dp-xxhdpi")
class RosterReviewTest {
    private fun owner(v: View): RootForTest? {
        if (v is RootForTest) return v
        if (v is ViewGroup)
            for (i in 0 until v.childCount) owner(v.getChildAt(i))?.let {
                return it
            }
        return null
    }

    private fun find(node: SemanticsNode, label: String): SemanticsNode? {
        if (node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true)
            return node
        return node.children.firstNotNullOfOrNull { find(it, label) }
    }

    @Test
    fun chooseOnePersonAndMapTheirCustomCode() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val a = controller.get()
        val month = YearMonth.of(2027, 2)
        val board = Template.HYBRID.create(month.atDay(1))
        val scope = MainScope()
        val p = Planner(a, scope, Library(listOf(board), board.id))
        val image = Bitmap.createBitmap(1040, 360, Bitmap.Config.ARGB_8888)
        val c = Canvas(image)
        c.drawColor(0xfff3f7ff.toInt())
        val paint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textAlign = Paint.Align.CENTER
                textSize = 34f
                color = 0xff1c3555.toInt()
            }
        val words = mutableListOf<ScanWord>()
        val rows =
            listOf("日期 1 2 3 4 5 6 7", "小林 白 夜 休 休 白 夜 休", "小周 休 休 A 夜 休 休 A", "小许 夜 休 休 白 夜 休 休")
        rows.forEachIndexed { y, line ->
            line.split(" ").forEachIndexed { x, text ->
                val cx = 65f + x * 130
                val cy = 45f + y * 90
                paint.color = if (y == 0) 0xff245de3.toInt() else 0xff1c3555.toInt()
                c.drawText(text, cx, cy + 12, paint)
                words += ScanWord(text, cx, cy, paint.measureText(text), 34f)
            }
        }
        val table = parseRoster(words).copy(month = month)
        p.popup = Popup.SCAN
        a.setContentView(
            ComposeView(a).apply {
                setContent {
                    MaterialTheme(colorScheme = light, typography = miTypography) {
                        if (p.popup == Popup.SCAN) ReviewScan(p, image, table, {}, {})
                        else if (p.popup == Popup.EDIT) BoardEditor(p)
                    }
                }
            }
        )
        fun settle() {
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350))
        }
        fun root(): View = ShadowDialog.getShownDialogs().last { it.isShowing }.window!!.decorView
        fun click(label: String) {
            settle()
            val tree = checkNotNull(owner(root())).semanticsOwner.rootSemanticsNode
            val target = checkNotNull(find(tree, label)) { "Missing $label" }
            check(target.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke() == true) {
                "Not clickable $label"
            }
            settle()
        }
        fun capture(name: String) {
            settle()
            val view = root()
            repeat(3) {
                settle()
                view.measure(
                    View.MeasureSpec.makeMeasureSpec(1236, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(2745, View.MeasureSpec.EXACTLY),
                )
                view.layout(0, 0, 1236, 2745)
                view.draw(Canvas())
            }
            val b = Bitmap.createBitmap(1236, 2745, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(b)
            canvas.drawColor(0xff303b4d.toInt())
            view.draw(canvas)
            val file = File("build/screens/$name.png")
            file.parentFile!!.mkdirs()
            file.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            b.recycle()
        }
        capture("roster-people")
        click("小周")
        capture("roster-map")
        click("A  ·  2 次")
        click("白班")
        capture("roster-confirm")
        click("核对逐日排班（7 天）")
        val draft = checkNotNull(p.draft)
        check(p.library.boards.single() == board && p.popup == Popup.EDIT && p.draftMonth == month)
        check(
            draft.changes.values.map { it.duty.id } ==
                listOf(REST, REST, "DAY", "NIGHT", REST, REST, "DAY")
        )
        check(!draft.toString().contains("小林"))
        capture("roster-draft")
        scope.cancel()
        controller.pause().stop().destroy()
    }
}
