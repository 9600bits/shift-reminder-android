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
class EditorTest {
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
    fun saveRemainsAboveSystemBarsAfterScrollingAndWithIme() {
        verifySize(false)
        verifySize(true)
    }

    private fun verifySize(compact: Boolean) {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val a = controller.get()
        val board = Template.HYBRID.create(LocalDate.now())
        val duty = board.duty("DAY")
        var saved: Duty? = null
        a.setContentView(
            ComposeView(a).apply {
                setContent {
                    val base = androidx.compose.ui.platform.LocalDensity.current
                    androidx.compose.runtime.CompositionLocalProvider(
                        androidx.compose.ui.platform.LocalDensity provides
                            androidx.compose.ui.unit.Density(
                                base.density,
                                if (compact) 1.3f else 1f,
                            )
                    ) {
                        MaterialTheme(colorScheme = light, typography = miTypography) {
                            DutyEditor(board, duty, {}) { saved = it.duty("DAY") }
                        }
                    }
                }
            }
        )
        fun settle() {
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350))
        }
        settle()
        val dialog = checkNotNull(ShadowDialog.getLatestDialog())
        val root = dialog.window!!.decorView
        val density = a.resources.displayMetrics.density
        val w = if (compact) 900 else 1080
        val h = if (compact) 1800 else 2400
        fun layout(ime: Int) {
            val bars =
                WindowInsets.Builder()
                    .setInsets(WindowInsets.Type.statusBars(), Insets.of(0, 131, 0, 0))
                    .setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, 100))
                    .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, ime))
                    .setVisible(WindowInsets.Type.ime(), ime > 0)
                    .build()
            repeat(3) {
                root.dispatchApplyWindowInsets(bars)
                settle()
                root.measure(
                    View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
                )
                root.layout(0, 0, w, h)
                root.draw(Canvas())
            }
        }
        fun find(tag: String) =
            nodes(checkNotNull(owner(root)).semanticsOwner.unmergedRootSemanticsNode).first {
                it.config.getOrNull(SemanticsProperties.TestTag) == tag
            }
        fun inspect(filename: String, bottom: Int): Float {
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.rgb(39, 41, 41))
            root.draw(canvas)
            val file = File("build/screens/" + (if (compact) "small-" else "") + filename + ".png")
            file.parentFile!!.mkdirs()
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val footer = find("sheet-footer").boundsInRoot
            val body = find("sheet-body").boundsInRoot
            val blueBottom =
                (h - 1 downTo 0).first { y ->
                    val color = bitmap.getPixel(w / 3, y)
                    Color.blue(color) > 180 && Color.red(color) < 100
                }
            check(
                blueBottom < h - bottom - 10 * density &&
                    kotlin.math.abs(footer.bottom - blueBottom) < 4
            ) {
                "drawn save button $blueBottom, bounds $footer, inset $bottom"
            }
            bitmap.recycle()
            check(body.bottom <= footer.top + 1 && body.height > 0) {
                "intersecting body=$body footer=$footer"
            }
            check(footer.height >= 48 * density && footer.bottom <= h - bottom - 10 * density) {
                "unsafe footer=$footer, density=$density, inset=$bottom"
            }
            return footer.top
        }
        layout(0)
        val initial = inspect("editor", 100)
        fun scroll() {
            val children = nodes(find("sheet-body"))
            val action =
                children.firstNotNullOf { it.config.getOrNull(SemanticsActions.ScrollBy)?.action }
            action(0f, 5000f)
            repeat(3) { settle() }
        }
        scroll()
        layout(0)
        assertEquals(initial, inspect("editor-bottom", 100), 1f)
        layout(980)
        inspect("editor-ime", 980)
        val button = find("sheet-footer").boundsInRoot
        val start = android.os.SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val e =
                MotionEvent.obtain(
                    start,
                    android.os.SystemClock.uptimeMillis(),
                    action,
                    button.center.x,
                    button.bottom - 24 * density,
                    0,
                )
            root.dispatchTouchEvent(e)
            e.recycle()
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(45))
        }
        settle()
        assertEquals(duty, saved)
        controller.pause().stop().destroy()
    }
}
