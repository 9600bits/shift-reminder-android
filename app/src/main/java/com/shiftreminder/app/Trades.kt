@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.shiftreminder.app

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.*

@Composable
fun Trades(p: Planner) {
    val all = p.board.trades
    var filter by remember { mutableIntStateOf(0) }
    var cancel by remember { mutableStateOf<Trade?>(null) }
    val pending = all.filter { it.pending }
    Page {
        Title("换班") { FilledTonalButton({ p.swap(p.today) }) { Text("＋  登记") } }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(Deal.ASK, Deal.COVER).forEachIndexed { i, kind ->
                val list = pending.filter { it.kind == kind }
                Panel(Modifier.weight(1f)) {
                    Caption(if (i == 0) "我欠的班" else "同事欠我的班")
                    Text(
                        "${list.size} 次",
                        fontSize = 27.sp,
                        fontWeight = FontWeight.Bold,
                        color = ink(if (i == 0) 1 else 0),
                    )
                    Caption(hoursText(list.sumOf { it.minutes }))
                }
            }
        }
        if (pending.isNotEmpty())
            Panel {
                Label("按同事汇总")
                pending
                    .groupBy { it.person }
                    .forEach { (name, items) ->
                        Text(name, fontWeight = FontWeight.Medium)
                        items
                            .groupBy { it.kind }
                            .forEach { (kind, part) ->
                                Caption(
                                    (if (kind == Deal.ASK) "我欠 " else "对方欠 ") +
                                        "${part.size} 次 · ${hoursText(part.sumOf{it.minutes})}"
                                )
                            }
                    }
            }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("全部", "待还班", "已完成", "已撤销").forEachIndexed { i, s ->
                Choice(s, filter == i) { filter = i }
            }
        }
        DetailTransition(filter) { activeFilter ->
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                val visible =
                    all.filter {
                        when (activeFilter) {
                            1 -> it.pending
                            2 -> !it.pending && !it.canceled
                            3 -> it.canceled
                            else -> true
                        }
                    }
                if (visible.isEmpty())
                    Panel {
                        Icon(
                            Icons.Outlined.SwapHoriz,
                            null,
                            tint = palette.primary,
                            modifier = Modifier.size(36.dp),
                        )
                        Label(if (activeFilter == 0) "还没有换班记录" else "暂无相关记录")
                        Caption("可以从月历选择日期，也可以在这里登记换班。代班后随时回来登记还班。")
                    }
                visible.forEach { t ->
                    Panel {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                t.person,
                                Modifier.weight(1f),
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp,
                            )
                            Text(
                                when {
                                    t.canceled -> "已撤销"
                                    t.pending -> "待还班"
                                    else -> "已完成"
                                },
                                color = if (t.pending) ink(3) else muted,
                            )
                        }
                        Text("${t.first.date}   ${t.kind.label}")
                        listOfNotNull(t.first, t.payback).forEach { leg ->
                            val work = if (leg.after.duty.off) leg.before.duty else leg.after.duty
                            Caption(
                                (if (leg == t.first) "" else "还班 ${leg.date}  ") +
                                    "${leg.before.duty.name} → ${leg.after.duty.name}  ·  ${work.interval}"
                            )
                        }
                        if (t.note.isNotBlank()) Caption(t.note)
                        if (!t.canceled)
                            Row {
                                TextButton({ cancel = t }) { Text("撤销记录", color = muted) }
                                Spacer(Modifier.weight(1f))
                                if (t.pending)
                                    FilledTonalButton({
                                        p.swap(
                                            maxOf(
                                                p.today,
                                                LocalDate.parse(t.first.date).plusDays(1),
                                            ),
                                            t,
                                        )
                                    }) {
                                        Text("登记还班")
                                    }
                            }
                    }
                }
            }
        }
    }
    cancel?.let { trade ->
        Confirm("撤销与 ${trade.person} 的换班？", "恢复原来的班表。已登记的还班也会一并撤销。", { cancel = null }) {
            p.save(
                p.library.put(
                    p.board.copy(
                        trades = all.map { if (it.id == trade.id) it.copy(canceled = true) else it }
                    )
                )
            )
            cancel = null
        }
    }
}

@Composable
private fun DutyPicker(board: Board, duty: Duty, includeRest: Boolean = true, set: (Duty) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        board.duties
            .filter { includeRest || !it.off }
            .forEach { d -> Choice(d.name, duty.id == d.id, ink(d.color)) { set(d) } }
    }
}

@Composable
private fun Locations(board: Board, place: Workplace?, change: (Workplace?) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Choice("自动", place == null) { change(null) }
        board.locations.forEach { w -> Choice(w.label, w == place) { change(w) } }
    }
}

@Composable
fun DaySheet(p: Planner) {
    val e = p.scheduler.shiftFor(p.day)
    val previous = p.scheduler.shiftFor(p.day.minusDays(1))
    val saved = p.board.changes[p.day.toString()]
    var duty by remember { mutableStateOf(p.board.editableDuty(saved, e)) }
    var attendance by remember { mutableStateOf(saved?.attendance) }
    var note by remember { mutableStateOf(saved?.note.orEmpty()) }
    var extra by remember {
        mutableStateOf(saved?.extraMinutes?.takeIf { it > 0 }?.toString().orEmpty())
    }
    var whole by remember { mutableStateOf(saved?.wholeExtra ?: e.type.off) }
    val wholeExtra = attendance == Attendance.EXTRA && whole
    val minutes =
        when {
            wholeExtra -> (duty.duration - duty.breakMinutes).toInt()
            attendance == Attendance.EXTRA -> extra.toIntOrNull() ?: 0
            else -> 0
        }
    val valid =
        (attendance == null || !duty.off) && (attendance != Attendance.EXTRA || minutes in 1..1440)
    var place by remember {
        mutableStateOf(
            if (e.trade == null) saved?.place else e.trade.leg(p.day.toString())?.after?.place
        )
    }
    val key = p.day.toString()
    val applyChange: (@Composable () -> Unit)? =
        if (e.trade != null && !e.type.off)
            ({
                Action("保存换班地点", !p.busy) {
                    p.save(p.library.put(p.board.updateTradePlace(p.day, place)))
                }
            })
        else if (e.trade != null) null
        else
            ({
                Action("保存当天安排", valid && duty.valid && !p.busy) {
                    val changes =
                        p.board.changes +
                            (key to
                                Change(
                                    duty,
                                    if (duty.off) null else place,
                                    attendance,
                                    minutes,
                                    note.trim().ifBlank { null },
                                    wholeExtra,
                                    followDuty =
                                        attendance == null &&
                                            duty == p.board.duty(duty.id) &&
                                            (saved == null ||
                                                saved.followDuty ||
                                                saved.duty.id != duty.id),
                                ))
                    p.save(p.library.put(p.board.copy(changes = changes)))
                }
            })
    Sheet(p.day.dayLabel(), p::close, footer = applyChange) {
        Label(e.label + "  ·  " + e.interval)
        if (previous.type.overnight) Caption("今天 ${previous.type.end} 结束前一天的${previous.type.name}")
        if (e.info != null) Caption(e.info.name + if (e.info.isHoliday) " · 放假" else " · 调休补班")
        if (e.trade != null) {
            Caption("与 ${e.trade.person} 的换班记录  ·  ${e.trade.kind.label}")
            if (!e.type.off) {
                Label("工作地点")
                Locations(p.board, place) { place = it }
                Caption("当日地点  ·  ${(place ?: e.type.rule.resolve(p.day, e.info)).label}")
            }
            Action("查看换班记录") {
                p.tab = Tab.TRADES
                p.close()
            }
        } else {
            DutyPicker(p.board, duty) { duty = it }
            Label("出勤记录")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Choice("正常", attendance == null) { attendance = null }
                Attendance.entries.forEach { a ->
                    Choice(a.label, attendance == a) { attendance = a }
                }
            }
            if (attendance != null && duty.off) Caption("请先选择对应的工作班次。")
            if (attendance == Attendance.LEAVE) Caption("当天按整班请假，暂停该班提醒，不计工时。")
            if (attendance == Attendance.EXTRA) {
                Toggle("整班按加班计算", whole) { whole = it }
                if (whole) Caption("按所选班次扣除休息后的时长计算加班，不重复计入正常工时。")
                else {
                    Field("额外加班分钟数（1–1440）", extra) { extra = it.filter(Char::isDigit).take(4) }
                    Caption("仅计入额外工时和工资，不会改变排班的上下班时间。")
                }
            }
            Field("当天备注（选填）", note) { note = it.take(120) }
            if (!duty.off && attendance != Attendance.LEAVE) {
                PairTime(duty) { duty = it }
                if (attendance != Attendance.TRAVEL) {
                    Label("工作地点")
                    Locations(p.board, place) { place = it }
                    Caption("当日地点  ·  ${(place ?: duty.rule.resolve(p.day,e.info)).label}")
                }
            }
            if (e.attendance == null)
                OutlinedButton({ p.swap(p.day) }, Modifier.fillMaxWidth()) { Text("与同事换班") }
            if (e.adjusted)
                TextButton({
                    p.save(p.library.put(p.board.copy(changes = p.board.changes - key)))
                }) {
                    Text(if (p.board.manual) "清除当天安排" else "恢复原排班")
                }
        }
    }
}

@Composable
fun TradeSheet(p: Planner) {
    val current = p.scheduler.shiftFor(p.day)
    val old = p.settlement
    var person by remember { mutableStateOf(old?.person.orEmpty()) }
    var note by remember { mutableStateOf("") }
    var kind by
        remember(p.day) {
            mutableStateOf(
                when {
                    old != null -> if (old.kind == Deal.ASK) Deal.COVER else Deal.ASK
                    current.type.off -> Deal.COVER
                    else -> Deal.EXCHANGE
                }
            )
        }
    var work by
        remember(p.day, kind) {
            mutableStateOf(
                p.board.workDuties.firstOrNull { it.id != current.type.id }
                    ?: p.board.workDuties.first()
            )
        }
    var place by remember(p.day, kind) { mutableStateOf<Workplace?>(null) }
    val after = if (kind == Deal.ASK) Change(p.board.duty(REST)) else Change(work, place)
    val error =
        when {
            current.attendance != null -> "请先处理当天的出勤记录再换班。"
            current.trade != null -> "该日期已换班，请先撤销原记录。"
            old != null && p.day <= LocalDate.parse(old.first.date) -> "还班日期应晚于代班日。"
            current.type.off && kind != Deal.COVER -> "应选择自己有班的日期。"
            !current.type.off && kind == Deal.COVER -> "请选休息日代班，避免覆盖原有工作。"
            kind == Deal.EXCHANGE && work.id == current.type.id -> "请选择不同的班次。"
            else -> null
        }
    Sheet(
        if (old != null) "登记还班" else "与同事换班",
        p::close,
        footer = {
            Action(
                if (old == null) "确认换班" else "确认还班",
                error == null && person.isNotBlank() && !p.busy,
            ) {
                val leg = Leg(p.day.toString(), current.snapshot(), after)
                val trades =
                    if (old == null) listOf(Trade(person.trim(), kind, leg, note)) + p.board.trades
                    else
                        p.board.trades.map {
                            if (it.id == old.id)
                                it.copy(
                                    payback = leg,
                                    note =
                                        listOf(it.note, note)
                                            .filter(String::isNotBlank)
                                            .joinToString(" · "),
                                )
                            else it
                        }
                p.save(p.library.put(p.board.copy(trades = trades)))
            }
        },
    ) {
        if (old == null) Field("同事姓名", person) { person = it.take(30) }
        else Label("$person · ${old.first.date} 的代班")
        PickDay("日期", p.day) { p.day = it }
        Caption("原排班  ${current.label}  ·  ${current.type.interval}")
        if (old == null)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Deal.entries.forEach { v -> Choice(v.label, v == kind) { kind = v } }
            }
        else Label(kind.label + "上班")
        if (kind != Deal.ASK) {
            Label("我实际上的班")
            DutyPicker(p.board, work, false) { work = it }
            Caption(work.interval)
            Label("工作地点")
            Locations(p.board, place) { place = it }
        } else Caption("当前班次由同事接替，当天改为休息。")
        if (error != null) Text(error, color = palette.error)
        Field("备注（选填）", note) { note = it }
    }
}
