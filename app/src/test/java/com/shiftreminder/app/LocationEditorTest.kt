package com.shiftreminder.app

import android.graphics.*
import android.os.Looper
import android.view.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.*
import java.io.File
import java.time.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "zh-rCN-w384dp-h853dp-450dpi")
class LocationEditorTest {
    private fun owner(view: View): RootForTest? {
        if (view is RootForTest) return view
        if (view is ViewGroup)
            for (i in 0 until view.childCount) owner(view.getChildAt(i))?.let {
                return it
            }
        return null
    }

    private fun nodes(node: SemanticsNode): List<SemanticsNode> =
        listOf(node) + node.children.flatMap { nodes(it) }

    @Test
    fun selectCustomPlaceRenameAndSave() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val a = controller.get()
        val initial = Template.HYBRID.create(LocalDate.of(2026, 12, 7))
        var result: Board? = null
        a.setContentView(
            ComposeView(a).apply {
                setContent {
                    MaterialTheme(colorScheme = light, typography = miTypography) {
                        DutyEditor(initial, initial.duty("DAY"), {}) { result = it }
                    }
                }
            }
        )
        fun settle() {
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
        }
        fun root() = ShadowDialog.getShownDialogs().last { it.isShowing }.window!!.decorView
        fun tree() = nodes(checkNotNull(owner(root())).semanticsOwner.rootSemanticsNode)
        fun click(label: String) {
            settle()
            val target =
                tree().firstOrNull { n ->
                    n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true
                }
                    ?: error(
                        "Missing $label in " +
                            tree().mapNotNull { it.config.getOrNull(SemanticsProperties.Text) }
                    )
            check(target.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke() == true) {
                "Cannot click $label"
            }
            settle()
        }
        fun enter(label: String) {
            settle()
            val edit =
                tree().firstNotNullOf { it.config.getOrNull(SemanticsActions.SetText)?.action }
            check(edit(androidx.compose.ui.text.AnnotatedString(label)))
            settle()
        }
        fun capture(name: String) {
            val v = root()
            repeat(3) {
                settle()
                v.measure(
                    View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
                )
                v.layout(0, 0, 1080, 2400)
                v.draw(Canvas())
            }
            val b = Bitmap.createBitmap(1080, 2400, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(b)
            canvas.drawColor(Color.rgb(39, 41, 41))
            v.draw(canvas)
            val file = File("build/screens/$name.png")
            file.parentFile!!.mkdirs()
            file.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            b.recycle()
        }
        settle()
        click("普通工作日")
        click("新增地点")
        enter("总部")
        click("新增并选用")
        click("管理地点")
        click("改名")
        enter("总部园区")
        click("确定")
        capture("locations-manage")
        ShadowDialog.getShownDialogs().last { it.isShowing }.onBackPressed()
        settle()
        click("调休补班日")
        capture("locations-choose")
        click("总部园区")
        check(result == null && initial.customPlaces == null)
        val scroll =
            tree().firstNotNullOf { it.config.getOrNull(SemanticsActions.ScrollBy)?.action }
        scroll(0f, 5000f)
        settle()
        capture("locations-result")
        click("保存班次")
        val board = requireNotNull(result)
        assertEquals("总部园区", board.duty("DAY").rule.regular.label)
        assertEquals(board.customPlaces!!.single(), board.duty("DAY").rule.makeup)
        assertEquals(Workplace.HOME, board.duty("DAY").rule.weekend)
        controller.pause().stop().destroy()
    }
}
