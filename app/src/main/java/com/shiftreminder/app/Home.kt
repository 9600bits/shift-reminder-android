package com.shiftreminder.app

import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.*
import java.time.temporal.ChronoUnit
import kotlin.math.*

@Composable
fun Home(p: Planner) {
    val compact =
        androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 380 ||
            androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.15f
    val month = p.month
    val entries = remember(month, p.scheduler) { p.scheduler.month(month) }
    Page {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("倒班提醒", fontSize = if (compact) 21.sp else 24.sp, fontWeight = FontWeight.Bold)
                Caption(p.today.dayLabel())
            }
            TextButton(
                { p.popup = Popup.BOARDS },
                Modifier.widthIn(max = if (compact) 138.dp else 194.dp),
            ) {
                Text(
                    p.board.name,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Icon(Icons.Outlined.ExpandMore, null, Modifier.size(19.dp))
            }
        }
        if (p.library.setup) {
            Surface(shape = RoundedCornerShape(14.dp), color = palette.primaryContainer) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("请核对当前班表和排班日期", fontSize = 14.sp, modifier = Modifier.weight(1f))
                    TextButton({ p.edit(p.board) }) { Text("核对班表") }
                    IconButton({ p.save(p.library.copy(setup = false)) }) {
                        Icon(Icons.Outlined.Close, "关闭提示", Modifier.size(18.dp))
                    }
                }
            }
        }
        Today(p)
        Surface(shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.padding(vertical = 8.dp)) {
                MonthPager(p) { shown, pageEntries ->
                    if (p.days.keys.none { it.year == shown.year })
                        Caption("暂无本年调休数据，请核对出勤日期和工作地点", Modifier.padding(start = 14.dp))
                    CalendarGrid(p, shown, pageEntries)
                    HorizontalDivider(
                        Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        color = palette.outlineVariant,
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 15.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val selection = pageEntries.firstOrNull { it.date == p.calendarDay }
                        DetailTransition(selection, Modifier.weight(1f).padding(vertical = 5.dp)) {
                            picked ->
                            Column {
                                if (picked == null) {
                                    Caption("轻点查看，长按修改")
                                } else {
                                    Text(
                                        listOfNotNull(
                                                picked.date.dayLabel(),
                                                picked.label,
                                                picked.place?.label,
                                            )
                                            .joinToString(" · "),
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.sp,
                                        lineHeight = 20.sp,
                                    )
                                    val previous = p.scheduler.shiftFor(picked.date.minusDays(1))
                                    val interval =
                                        if (picked.type.off && previous.type.overnight)
                                            "${previous.type.end} 下${previous.type.name}"
                                        else picked.interval
                                    Caption(
                                        listOfNotNull(
                                                interval,
                                                picked.info?.name,
                                                if (p.lunar) lunarLabel(picked.date)?.full
                                                else null,
                                                picked.note,
                                                if (picked.extraMinutes > 0)
                                                    "加班${picked.extraMinutes}分钟"
                                                else null,
                                                picked.trade?.let { "换班" },
                                            )
                                            .joinToString(" · ")
                                    )
                                }
                            }
                        }
                        TextButton({ p.popup = Popup.CALENDAR }) { Text("日历同步", fontSize = 13.sp) }
                    }
                }
            }
        }
        DetailTransition(entries) { stats ->
            Panel(Modifier.clickable { p.popup = Popup.STATS }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label("本月统计")
                    Spacer(Modifier.weight(1f))
                    Caption(hoursText(stats.sumOf { it.minutes + it.extraMinutes }))
                    Icon(Icons.Outlined.ChevronRight, null, tint = muted)
                }
                Row {
                    listOf(
                            "出勤" to stats.count { !it.type.off },
                            "居家" to stats.count { it.place == Workplace.HOME },
                            "现场" to stats.count { it.place == Workplace.SITE },
                            "休息" to stats.count { it.rest },
                        )
                        .forEach { (s, n) ->
                            Column(
                                Modifier.weight(1f),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    n.toString(),
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 22.sp,
                                )
                                Caption(s)
                            }
                        }
                }
            }
        }
        MonthTools(p)
    }
}

@Composable
fun MonthHeader(month: YearMonth, today: LocalDate, go: (YearMonth, Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BoxWithConstraints(Modifier.weight(1f)) {
            val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale
            val narrow = maxWidth.value < 116f * scale
            Text(
                if (narrow) month.toString() else "${month.year}年${month.monthValue}月",
                fontSize = if (narrow) 14.sp else 17.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
        IconButton({ go(month.minusMonths(1), false) }) { Icon(Icons.Outlined.ChevronLeft, "上月") }
        TextButton(
            { go(YearMonth.from(today), true) },
            Modifier.width(52.dp),
            contentPadding = PaddingValues(0.dp),
        ) {
            Text("今天")
        }
        IconButton({ go(month.plusMonths(1), false) }) { Icon(Icons.Outlined.ChevronRight, "下月") }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CalendarGrid(p: Planner, shown: YearMonth, entries: List<ShiftEntry>) {
    var lunar by remember(shown, p.lunar) { mutableStateOf<Map<LocalDate, LunarLabel>>(emptyMap()) }
    LaunchedEffect(shown, p.lunar) {
        lunar =
            if (!p.lunar) emptyMap()
            else
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    entries.mapNotNull { e -> lunarLabel(e.date)?.let { e.date to it } }.toMap()
                }
    }
    val lead = entries.first().date.dayOfWeek.value - 1
    val rows = (entries.size + lead + 6) / 7
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(vertical = 4.dp)) {
            "一二三四五六日".forEach { CaptionCentered(it.toString(), Modifier.weight(1f)) }
        }
        repeat(rows) { r ->
            Row {
                repeat(7) { i ->
                    val entry = entries.getOrNull(r * 7 + i - lead)
                    val mod = Modifier.weight(1f)
                    if (entry == null) Spacer(mod)
                    else {
                        val today = entry.date == p.today
                        val isPicked = entry.date == p.calendarDay
                        val filled =
                            isPicked ||
                                (today && p.calendarDay?.let { YearMonth.from(it) } != shown)
                        val scale by
                            animateFloatAsState(
                                if (filled) 1f else .955f,
                                tween(170),
                                label = "日期选中",
                            )
                        val cellColor by
                            animateColorAsState(
                                if (filled) palette.primary else palette.primary.copy(alpha = 0f),
                                tween(160),
                                label = "日期底色",
                            )
                        val tint = ink(entry.type.color)
                        val shape = RoundedCornerShape(12.dp)
                        val marker =
                            when {
                                entry.attendance != null && entry.attendance != Attendance.LEAVE ->
                                    entry.attendance.mark
                                entry.trade != null -> "换"
                                entry.info != null -> if (entry.info.isHoliday) "假" else "班"
                                entry.adjusted && !p.board.manual && entry.attendance == null -> "改"
                                else -> ""
                            }
                        Column(
                            mod.padding(1.dp)
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                }
                                .clip(shape)
                                .background(cellColor)
                                .then(
                                    if (today && !filled)
                                        Modifier.border(1.dp, palette.primary, shape)
                                    else Modifier
                                )
                                .combinedClickable(
                                    onClickLabel = "选中日期",
                                    onClick = { p.calendarDay = entry.date },
                                    onLongClickLabel = "修改当天排班",
                                    onLongClick = {
                                        p.calendarDay = entry.date
                                        p.day = entry.date
                                        p.popup = Popup.DATE
                                    },
                                )
                                .semantics(mergeDescendants = true) {
                                    selected = isPicked
                                    contentDescription =
                                        entry.date.dayLabel() +
                                            entry.label +
                                            entry.place?.label.orEmpty() +
                                            marker
                                }
                                .heightIn(min = 54.dp)
                                .padding(vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            val textColor =
                                if (filled) palette.onPrimary
                                else if (today) palette.primary else palette.onSurface
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    entry.date.dayOfMonth.toString(),
                                    color = textColor,
                                    fontSize = 15.sp,
                                    lineHeight = 19.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                if (marker != "")
                                    Text(
                                        marker,
                                        fontSize = 10.sp,
                                        color = if (filled) textColor else ink(3),
                                        lineHeight = 13.sp,
                                    )
                            }
                            if (p.lunar && shown.year in 1901..2099) {
                                val l = lunar[entry.date]
                                Text(
                                    l?.compact ?: " ",
                                    fontSize = 10.sp,
                                    lineHeight = 13.sp,
                                    maxLines = 1,
                                    color =
                                        if (filled) textColor
                                        else if (!l?.term.isNullOrBlank()) ink(3) else muted,
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                val c = if (filled) textColor else tint
                                if (entry.place == Workplace.HOME)
                                    Icon(Icons.Outlined.Home, null, Modifier.size(12.dp), tint = c)
                                Text(
                                    entry.short,
                                    fontSize = 12.sp,
                                    lineHeight = 18.sp,
                                    color = c,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CaptionCentered(s: String, modifier: Modifier) {
    Text(s, modifier, textAlign = TextAlign.Center, color = muted, fontSize = 12.sp)
}

@Composable
private fun Today(p: Planner) {
    val e = p.scheduler.current(p.now)
    val start = e.startsAt
    val end = e.endsAt
    val working = start != null && end != null && !p.now.isBefore(start) && p.now.isBefore(end)
    val next = p.scheduler.next(p.now)
    val target =
        if (working) end
        else next?.startsAt?.takeIf { it <= p.now.plus(startCountdownWindow) }
    val mins = target?.let { (ChronoUnit.SECONDS.between(p.now, it) + 59) / 60 } ?: 0L
    val color = ink(e.type.color)
    val tomorrow = p.scheduler.shiftFor(p.today.plusDays(1))
    val caption =
        when {
            e.date != p.today -> "昨夜开班 · 今天 ${e.type.end} 下班"
            e.pending -> "长按日期安排班次"
            e.type.off ->
                next?.let { "下次上班  ${it.date.format(dateFormatter)}  ${it.type.start}" } ?: "好好休息"
            else -> e.type.interval
        }
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = palette.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(Modifier.background(color.copy(alpha = .085f))) {
            Sky(
                color,
                e.type.overnight,
                Modifier.align(Alignment.TopEnd).padding(top = 6.dp).width(114.dp).height(90.dp),
            )
            Column(
                Modifier.fillMaxWidth().padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Row(
                    Modifier.padding(end = 62.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        e.label,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (e.place != null)
                        Surface(
                            modifier = Modifier.widthIn(max = 132.dp),
                            shape = RoundedCornerShape(14.dp),
                            color = color.copy(alpha = .12f),
                        ) {
                            Row(
                                Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    if (e.place == Workplace.HOME) Icons.Outlined.Home
                                    else Icons.Outlined.Business,
                                    null,
                                    Modifier.size(15.dp),
                                    tint = color,
                                )
                                Text(
                                    " ${e.place.label}",
                                    maxLines = 2,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    color = color,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                }
                Text(caption, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                if (e.trade != null || e.info != null)
                    Caption(
                        listOfNotNull(
                                e.info?.let { it.name + if (it.isHoliday) "放假" else "补班" },
                                e.trade?.let { "与 ${it.person} 换班" },
                            )
                            .joinToString(" · ")
                    )
                if (target != null) {
                    DetailTransition("距${if(working)"下" else "上"}班还有  ${hoursText(mins)}") {
                        countdown ->
                        Text(
                            countdown,
                            fontWeight = FontWeight.SemiBold,
                            color = color,
                            fontSize = 16.sp,
                        )
                    }
                    if (working) {
                        val progress = enterProgress(350)
                        LinearProgressIndicator(
                            progress = {
                                progress.value *
                                    (ChronoUnit.SECONDS.between(start, p.now).toFloat() /
                                            (e.type.duration * 60))
                                        .coerceIn(0f, 1f)
                            },
                            modifier = Modifier.fillMaxWidth().clip(CircleShape),
                            color = color,
                            trackColor = color.copy(alpha = .13f),
                        )
                    }
                }
                HorizontalDivider(color = color.copy(alpha = .13f))
                val later = if (e.date != p.today) p.scheduler.shiftFor(p.today) else tomorrow
                Caption(
                    "${if(e.date!=p.today)"下班后" else "明天"}   ${later.label}" +
                        if (later.type.off) "" else "   ${later.type.start} · ${later.place?.label}"
                )
            }
        }
    }
}

@Composable
private fun Sky(tint: Color, night: Boolean, modifier: Modifier) {
    Canvas(modifier) {
        val x = size.width * .57f
        val y = size.height * .44f
        val r = size.height * .205f
        drawCircle(tint.copy(alpha = .07f), r * 1.9f, Offset(x, y))
        drawCircle(tint.copy(alpha = .10f), r * 1.45f, Offset(x, y))
        if (night) {
            val path =
                Path().apply {
                    moveTo(x, y - r)
                    cubicTo(
                        x - r * 1.7f,
                        y - r * .6f,
                        x - r * .5f,
                        y + r * 1.9f,
                        x + r,
                        y + r * .25f,
                    )
                    cubicTo(x + .15f * r, y + .55f * r, x - .4f * r, y - .34f * r, x, y - r)
                }
            drawPath(path, tint)
            listOf(.32f to .22f, .74f to .25f, .8f to .58f).forEach { (a, b) ->
                val o = Offset(a * size.width, b * size.height)
                drawLine(
                    tint,
                    o - Offset(0f, 4.dp.toPx()),
                    o + Offset(0f, 4.dp.toPx()),
                    1.4.dp.toPx(),
                )
                drawLine(
                    tint,
                    o - Offset(3.dp.toPx(), 0f),
                    o + Offset(3.dp.toPx(), 0f),
                    1.4.dp.toPx(),
                )
            }
        } else {
            drawCircle(Color(0xFFFFB648), r * .88f, Offset(x, y))
            repeat(8) { i ->
                val a = i * PI / 4
                val v = Offset(cos(a).toFloat(), sin(a).toFloat())
                drawLine(
                    Color(0xFFFFB648),
                    Offset(x, y) + v * r * 1.1f,
                    Offset(x, y) + v * r * 1.3f,
                    2.dp.toPx(),
                    androidx.compose.ui.graphics.StrokeCap.Round,
                )
            }
        }
        val cloud = tint.copy(alpha = .32f)
        drawRoundRect(
            cloud,
            Offset(x - r * 2, y + r * .48f),
            androidx.compose.ui.geometry.Size(r * 2.4f, r * .45f),
            androidx.compose.ui.geometry.CornerRadius(r),
        )
        drawRoundRect(
            cloud,
            Offset(x + r * .6f, y + r * 1.15f),
            androidx.compose.ui.geometry.Size(r * 1.2f, r * .23f),
            androidx.compose.ui.geometry.CornerRadius(r),
        )
    }
}

@Composable
fun Stats(p: Planner) {
    val all = p.scheduler.month(p.month)
    val groups =
        all.groupBy {
            if (it.pending || it.attendance == Attendance.LEAVE) it.label else it.type.name
        }
    val parts = groups.values.map { ink(it.first().type.color) to it.size }
    Sheet("${p.month.monthValue} 月统计", p::close) {
        Box(
            Modifier.align(Alignment.CenterHorizontally).size(145.dp),
            contentAlignment = Alignment.Center,
        ) {
            val ring = enterProgress(360)
            Canvas(Modifier.size(122.dp)) {
                var start = -90f
                for ((c, n) in parts) {
                    val angle = n * 360f / all.size
                    drawArc(
                        c,
                        start,
                        (angle - 2f) * ring.value,
                        false,
                        style = Stroke(13.dp.toPx()),
                    )
                    start += angle
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Label("${all.count{!it.type.off}} 天")
                Caption("出勤")
            }
        }
        Line("排班工时", hoursText(all.sumOf { it.minutes }))
        Line("额外加班", hoursText(all.sumOf { it.extraMinutes.toLong() }))
        Line("总工时", hoursText(all.sumOf { it.minutes + it.extraMinutes }))
        Line(
            "工资估算",
            p.board.pay?.let { "¥ " + estimate(all, it).total.yuan() } ?: "设置费率",
            Icons.Outlined.Payments,
        ) {
            p.popup = Popup.PAY
        }
        groups.forEach { (name, list) -> Line(name, "${list.size} 天") }
        (Workplace.builtIn + p.board.customPlaces.orEmpty()).forEach { w ->
            Line(w.label, "${all.count{it.place==w}} 天")
        }
        HorizontalDivider()
        Line("换班涉及", "${all.count{it.trade!=null}} 天")
        val deals =
            p.board.trades.filter {
                !it.canceled && YearMonth.from(LocalDate.parse(it.first.date)) == p.month
            }
        Line("代班 / 待还", "${deals.count{it.kind!=Deal.EXCHANGE}} / ${deals.count{it.pending}} 次")
        Line(
            "剩余工作 / 休息",
            "${all.count{it.date>p.today && !it.type.off}} / ${all.count{it.date>p.today && it.rest}} 天",
        )
        Caption("按开班日统计，扣除设定的班中休息时间。")
    }
}
