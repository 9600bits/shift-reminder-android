package com.shiftreminder.app

import android.content.Context
import android.graphics.*
import java.time.YearMonth

fun monthPicture(
    context: Context,
    month: YearMonth,
    title: String,
    entries: List<ShiftEntry>,
): Bitmap {
    val lead = month.atDay(1).dayOfWeek.value - 1
    val rows = (lead + entries.size + 6) / 7
    val height = 440 + rows * 166
    val image = Bitmap.createBitmap(1400, height, Bitmap.Config.ARGB_8888)
    val c = Canvas(image)
    val paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = context.resources.getFont(R.font.misans) }
    val navy = Color.rgb(16, 27, 51)
    val muted = Color.rgb(82, 98, 126)
    val colors =
        listOf("#245DE3", "#7344CB", "#087859", "#9D5700", "#006E89", "#B43A64", "#535F76").map {
            Color.parseColor(it)
        }
    fun text(
        label: String,
        x: Float,
        y: Float,
        size: Float,
        color: Int,
        align: Paint.Align = Paint.Align.CENTER,
        width: Float = 1250f,
    ) {
        paint.color = color
        paint.textAlign = align
        paint.textSize = size
        paint.isFakeBoldText = size >= 40
        val count = paint.breakText(label, true, width, null)
        val fitted =
            if (count == label.length) label else label.take((count - 1).coerceAtLeast(0)) + "…"
        c.drawText(fitted, x, y, paint)
    }
    c.drawColor(Color.WHITE)
    text("${month.year} 年 ${month.monthValue} 月", 70f, 110f, 70f, navy, Paint.Align.LEFT)
    text(title, 72f, 178f, 38f, muted, Paint.Align.LEFT)
    text("倒班提醒", 1328f, 104f, 36f, colors[0], Paint.Align.RIGHT)
    "一二三四五六日"
        .forEachIndexed { i, day ->
            text("周$day", 160f + i * 180, 261f, 32f, if (i > 4) colors[0] else muted)
        }
    entries.forEachIndexed { i, e ->
        val x = 160f + (i + lead) % 7 * 180
        val y = 285f + (i + lead) / 7 * 166
        val color = if (e.pending) muted else colors[e.type.color]
        paint.color = color
        paint.alpha = if (e.pending) 9 else 20
        c.drawRoundRect(x - 84, y, x + 84, y + 155, 24f, 24f, paint)
        text(e.date.dayOfMonth.toString(), x, y + 48, 40f, navy)
        text(if (e.pending) "—" else e.label, x, y + 96, 32f, color, width = 156f)
        if (!e.type.off)
            text(
                e.type.start + "–" + e.type.end + if (e.type.overnight) "⁺" else "",
                x,
                y + 133,
                23f,
                muted,
                width = 158f,
            )
    }
    text(
        "出勤 ${entries.count{!it.type.off}} 天  ·  休息 ${entries.count{it.rest}} 天",
        70f,
        height - 68f,
        34f,
        navy,
        Paint.Align.LEFT,
    )
    text("⁺ 次日下班    — 未排班", 1330f, height - 68f, 29f, muted, Paint.Align.RIGHT)
    return image
}
