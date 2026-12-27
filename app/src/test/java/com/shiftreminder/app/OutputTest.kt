package com.shiftreminder.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import java.io.File
import java.time.*
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "zh-rCN-w412dp-h915dp-xxhdpi")
class OutputTest {
    @Test
    fun sharedArchiveAndProviderConfiguration() {
        val context = RuntimeEnvironment.getApplication()
        val board = Template.WEEKDAYS.create(LocalDate.now())
        val dir = File(context.cacheDir, "outgoing").apply { mkdirs() }
        val file = File(dir, "班表.json")
        file.writeBytes(Archives.encode(Library(listOf(board), board.id), false))
        val authority = context.packageName + ".files"
        val provider =
            checkNotNull(
                context.packageManager.resolveContentProvider(
                    authority,
                    android.content.pm.PackageManager.GET_META_DATA,
                )
            )
        check(!provider.exported && provider.grantUriPermissions)
        val xml =
            checkNotNull(
                provider.loadXmlMetaData(
                    context.packageManager,
                    "android.support.FILE_PROVIDER_PATHS",
                )
            )
        val paths = mutableListOf<Pair<String, String>>()
        xml.use {
            while (xml.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                if (xml.eventType == org.xmlpull.v1.XmlPullParser.START_TAG && xml.name != "paths")
                    paths.add(xml.name to xml.getAttributeValue(null, "path"))
            }
        }
        check(paths == listOf("cache-path" to "outgoing/"))
        val fromDisk = file.inputStream().use(Archives::decode)
        check(fromDisk.boards.single().weekly)
        // AndroidX 1.15 compares canonical paths using '/'. Robolectric delegates
        // these to the host JVM, so only POSIX hosts support the URI round trip.
        if (File.separatorChar != '/') return
        val uri =
            androidx.core.content.FileProvider.getUriForFile(
                context,
                context.packageName + ".files",
                file,
            )
        check(uri.scheme == "content")
        val archive =
            checkNotNull(context.contentResolver.openInputStream(uri)).use { Archives.decode(it) }
        check(archive.boards.single().weekly)
    }

    @Test
    fun widgetAndExport() {
        val context = RuntimeEnvironment.getApplication()
        val first = LocalDate.of(2026, 12, 1)
        val month = YearMonth.from(first)
        val board = Template.HYBRID.create(first)
        val s = ShiftScheduler(board)
        fun capture(name: String, bitmap: Bitmap) {
            val file = File("build/screens/$name.png")
            file.parentFile!!.mkdirs()
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            bitmap.recycle()
            check(file.length() > 2000)
        }
        val image = monthPicture(context, month, "本月排班", s.month(month))
        check(image.width == 1400 && image.height > 1000)
        capture("export", image)
        val view = ShiftWidget.views(context, s, first).apply(context, FrameLayout(context))
        check(view.findViewById<TextView>(R.id.widget_today).text.contains("白班"))
        check(view.findViewById<TextView>(R.id.widget_next).text.contains("夜班"))
        view.measure(
            View.MeasureSpec.makeMeasureSpec(1020, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(405, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, 1020, 405)
        val bmp = Bitmap.createBitmap(1020, 405, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bmp))
        capture("widget", bmp)
        ShiftWidget.views(context, s, first.plusDays(2)).reapply(context, view)
        check(view.findViewById<TextView>(R.id.widget_today).text.contains("10:00 下班"))
        ShiftWidget.views(context, null, first).reapply(context, view)
        check(view.findViewById<TextView>(R.id.widget_today).text.contains("设置班表"))
    }
}
