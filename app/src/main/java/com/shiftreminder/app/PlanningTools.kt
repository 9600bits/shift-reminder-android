@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.shiftreminder.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.*

@Composable
fun ManualMonth(
    board: Board,
    today: LocalDate,
    month: YearMonth,
    selectMonth: (YearMonth) -> Unit,
    set: (Board) -> Unit,
) {
    var dutyId by remember { mutableStateOf<String?>(board.workDuties.first().id) }
    val duty = dutyId?.let { board.duty(it) }
    val schedule = ShiftScheduler(board)
    Caption("先选班次，再轻点多个日期排班。选「清除」可撤回。未排班不算休息，换班及出勤记录请长按首页日期修改。")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        board.duties.forEach { d -> Choice(d.name, d.id == dutyId, ink(d.color)) { dutyId = d.id } }
        Choice("清除", duty == null) { dutyId = null }
    }
    MonthHeader(month, today) { m, _ -> selectMonth(m) }
    val offset = month.atDay(1).dayOfWeek.value - 1
    Column {
        Row { "一二三四五六日".forEach { CaptionCentered(it.toString(), Modifier.weight(1f)) } }
        repeat((offset + month.lengthOfMonth() + 6) / 7) { row ->
            Row {
                repeat(7) { col ->
                    val n = row * 7 + col - offset + 1
                    if (n !in 1..month.lengthOfMonth()) Spacer(Modifier.weight(1f))
                    else {
                        val day = month.atDay(n)
                        val entry = schedule.shiftFor(day)
                        val locked =
                            entry.trade != null || entry.attendance != null || entry.note != null
                        val c = if (entry.pending) muted else ink(entry.type.color)
                        Column(
                            Modifier.weight(1f)
                                .padding(1.dp)
                                .background(
                                    c.copy(alpha = if (entry.pending) .04f else .12f),
                                    RoundedCornerShape(9.dp),
                                )
                                .clickable(!locked) {
                                    val key = day.toString()
                                    set(
                                        board.copy(
                                            changes =
                                                if (duty == null) board.changes - key
                                                else
                                                    board.changes +
                                                        (key to Change(duty, followDuty = true))
                                        )
                                    )
                                }
                                .heightIn(min = 48.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(n.toString(), fontSize = 14.sp)
                            Text(
                                if (locked) "已记" else entry.short,
                                color = c,
                                fontSize = 12.sp,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MonthTools(p: Planner) {
    Panel {
        if (p.board.manual) Line("手动排班", "连续点选日期", Icons.Outlined.EditCalendar) { p.edit(p.board) }
        Line("工资估算", "${p.month.monthValue} 月", Icons.Outlined.Payments) { p.popup = Popup.PAY }
        Line("多人班表对比", "共同休息日", Icons.Outlined.Groups) { p.popup = Popup.COMPARE }
        Line("导出月班表", "图片", Icons.Outlined.Image) { p.popup = Popup.IMAGE }
    }
}

@Composable
fun Comparison(p: Planner) {
    var month by remember { mutableStateOf(p.month) }
    var ids by remember {
        mutableStateOf(
            setOfNotNull(p.board.id, p.library.boards.firstOrNull { it.id != p.board.id }?.id)
        )
    }
    val boards = p.library.boards.filter { it.id in ids }
    var days by remember(month.year, p.days) { mutableStateOf<Map<LocalDate, HolidayInfo>?>(null) }
    LaunchedEffect(month.year, p.days) {
        days =
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                p.repo.cachedYear(month.year - 1) + p.repo.cachedYear(month.year) + p.days
            }
    }
    Sheet("多人班表对比", p::close) {
        Caption("为家人或同事各存一张班表，选中两张或更多，查找全天都有空的日期。")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            p.library.boards.forEachIndexed { i, b ->
                Choice("${i+1} · ${b.name}", b.id in ids) {
                    ids = if (b.id in ids) ids - b.id else ids + b.id
                }
            }
        }
        TextButton({ p.popup = Popup.TEMPLATES }) { Text("新建班表") }
        TextButton({ p.popup = Popup.FILES }) { Text("导入他人班表") }
        if (boards.size >= 2 && days != null) {
            MonthHeader(month, p.today) { m, _ -> month = m }
            val schedules = boards.map { ShiftScheduler(it, days!!) }
            val dates = sharedDaysOff(month, schedules)
            Label("共同休息 · ${dates.size} 天")
            Caption("不含未排班、请假及前一天的跨夜工作占用的日期。以下按所选班表顺序显示。")
            if (
                days!!.keys.none { it.year == month.year } &&
                    boards.any { it.weekly && it.followHolidays }
            )
                Caption("缺少当年调休数据，按普通周计算。")
            if (dates.isNotEmpty())
                Text(dates.joinToString("  ") { "${it.dayOfMonth}日" }, color = palette.primary)
            (1..month.lengthOfMonth()).forEach { n ->
                val date = month.atDay(n)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        date.dayLabel(),
                        Modifier.weight(1f),
                        color = if (date in dates) palette.primary else palette.onSurface,
                    )
                    Caption(
                        schedules.joinToString(" / ") { it.shiftFor(date).label },
                        Modifier.weight(1.4f),
                    )
                }
            }
        }
    }
}

private fun parseMoney(text: String): Long? =
    if (text.isEmpty()) 0L
    else if (text.matches(Regex("[0-9]{1,7}([.][0-9]{0,2})?")))
        text.toBigDecimal().movePointRight(2).longValueExact()
    else null

@Composable
fun PaySheet(p: Planner) {
    val rates = p.board.pay ?: PayRates()
    fun initial(value: Long) = if (value == 0L) "" else value.yuan()
    var base by remember { mutableStateOf(initial(rates.hourly)) }
    var extra by remember { mutableStateOf(initial(rates.overtime)) }
    var subsidy by remember { mutableStateOf(initial(rates.allowance)) }
    var nights by remember { mutableStateOf(rates.nights) }
    val amounts = listOf(base, extra, subsidy).map(::parseMoney)
    val valid = amounts.none { it == null }
    val next = PayRates(amounts[0] ?: 0, amounts[1] ?: 0, amounts[2] ?: 0, nights)
    val entries = p.scheduler.month(p.month)
    val pay = estimate(entries, next)
    Sheet(
        "工资估算",
        p::close,
        footer = {
            Action("保存本班表费率", valid && !p.busy) { p.save(p.library.put(p.board.copy(pay = next))) }
        },
    ) {
        Caption("${p.board.name} · ${p.month.year} 年 ${p.month.monthValue} 月")
        Surface(color = palette.primaryContainer, shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Caption("本月预计收入（税前）")
                Title(if (valid) "¥ ${pay.total.yuan()}" else "—")
                if (valid) {
                    Line("正常 · ${hoursText(pay.minutes)}", "¥ ${pay.basic.yuan()}")
                    Line("加班 · ${hoursText(pay.extra)}", "¥ ${pay.overtime.yuan()}")
                    Line("夜班 · ${pay.nights} 次", "¥ ${pay.subsidy.yuan()}")
                }
            }
        }
        Field("正常时薪（元）", base) { base = it.take(11) }
        Field("加班时薪（元）", extra) { extra = it.take(11) }
        Field("每次夜班补贴（元）", subsidy) { subsidy = it.take(11) }
        if (!valid) Text("请输入非负金额，整数最多 7 位，小数最多 2 位。", color = palette.error)
        Label("领取夜班补贴的班次")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            p.board.workDuties.forEach { d ->
                Choice(d.name, d.id in nights, ink(d.color)) {
                    nights = if (d.id in nights) nights - d.id else nights + d.id
                }
            }
        }
        Caption("按开班日期统计整月，扣除班中休息，请假不计薪，出差按正常工时计算。长按日期登记额外加班，避免与排班时间重复。空白费率按 0 元估算。")
    }
}
