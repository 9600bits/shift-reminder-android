package com.shiftreminder.app

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.*
import java.time.Duration
import java.util.concurrent.FutureTask
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "zh-rCN-w384dp-h853dp-450dpi")
class FirstScheduleTest {
    private fun owner(view: View): RootForTest? {
        if (view is RootForTest) return view
        if (view is ViewGroup)
            for (i in 0 until view.childCount) owner(view.getChildAt(i))?.let {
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
    fun choosePreviewAndActivateWithoutSampleData() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        var main = activity.window.decorView
        fun settle() {
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350))
        }
        fun awaitText(label: String, dialog: Boolean = false): SemanticsNode {
            repeat(60) {
                settle()
                val view = if (dialog) ShadowDialog.getLatestDialog()?.window?.decorView else main
                val tree = view?.let { owner(it) }?.semanticsOwner?.rootSemanticsNode
                if (tree != null)
                    find(tree, label)?.let {
                        return it
                    }
                Thread.sleep(15)
            }
            error("Missing text $label")
        }
        fun click(label: String, dialog: Boolean = false) {
            val target = awaitText(label, dialog)
            check(target.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke() == true) {
                "Cannot click $label"
            }
            settle()
        }
        awaitText("选择倒班模板")
        click("手动排班")
        awaitText("设置班表", true)
        ShadowDialog.getLatestDialog().onBackPressed()
        settle()
        check(!ShadowDialog.getLatestDialog().isShowing)
        controller.recreate()
        main = controller.get().window.decorView
        awaitText("选择倒班模板")
        click("按周")
        click("周日单休")
        click("不提醒", true)
        click("预览 30 天", true)
        awaitText("上班提醒 · 不提醒", true)
        click("保存并启用", true)
        awaitText("排班")
        val read = FutureTask { ShiftStore(activity).load() }
        Thread(read).start()
        val result = read.get()
        check(result.boards.single().name == Template.SIX_DAYS.title)
        check(result.current.duties.none { !it.off && it.advance >= 0 })
        controller.recreate()
        main = controller.get().window.decorView
        awaitText("排班")
        click("设置")
        click("倒班模板")
        click("手动排班", true)
        click("1", true)
        click("夜班", true)
        click("2", true)
        click("休息", true)
        click("3", true)
        click("不提醒", true)
        click("预览所选月份", true)
        click("保存并启用", true)
        awaitText("手动排班")
        val second = FutureTask { ShiftStore(activity).load() }
        Thread(second).start()
        val after = second.get()
        check(after.boards.size == 2 && after.current.manual)
        check(
            after.current.changes.toSortedMap().values.map { it.duty.id } ==
                listOf("DAY", "NIGHT", REST)
        )
        activity.restoreMarker.createNewFile()
        controller.recreate()
        main = controller.get().window.decorView
        awaitText("选择倒班模板")
        awaitText("已恢复 2 张班表")
        click("沿用已恢复班表")
        awaitText("排班")
        check(!activity.restoreMarker.exists())
        val restored = FutureTask { ShiftStore(activity).load() }
        Thread(restored).start()
        check(restored.get() == after)
        controller.pause().stop().destroy()
    }
}
