@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.shiftreminder.app

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.*

@Composable
fun Boards(p: Planner) {
    var deleting by remember { mutableStateOf<Board?>(null) }
    Sheet("我的班表", p::close, footer = { Action("从模板新建班表") { p.popup = Popup.TEMPLATES } }) {
        p.library.boards.forEach { b ->
            Label(b.name)
            Caption(
                (if (b.id == p.board.id) "正在使用  ·  " else "") +
                    if (b.manual) "手动排班"
                    else if (b.weekly) "按自然周"
                    else
                        "${b.sequence.size} 天循环   " +
                            b.sequence.joinToString(" ") { b.duty(it).short }
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton({ p.edit(b) }) { Text("编辑") }
                TextButton({
                    p.edit(
                        b.copy(
                            name = b.name + " 副本",
                            id = uid(),
                            changes = if (b.manual) b.shareable().changes else emptyMap(),
                            pay = null,
                            trades = emptyList(),
                        )
                    )
                }) {
                    Text("复制")
                }
                if (b.id != p.board.id) {
                    IconButton({ deleting = b }) {
                        Icon(Icons.Outlined.Delete, "删除班表", tint = palette.error)
                    }
                    Spacer(Modifier.weight(1f))
                    FilledTonalButton({ p.edit(b) }) { Text("启用") }
                }
            }
            HorizontalDivider()
        }
        Caption("只提醒启用的班表。复制保留规则与闹钟。手动班表保留排班日期，均不复制换班、工资和出勤记录。")
    }
    deleting?.let { b ->
        Confirm("删除 ${b.name}？", "此班表的换班记录与单日修改也会删除。", { deleting = null }) {
            p.save(p.library.copy(boards = p.library.boards - b), false)
            deleting = null
        }
    }
}

@Composable
private fun DutyList(board: Board, edit: (Duty) -> Unit) {
    board.workDuties.forEach { d ->
        Line(
            d.name,
            d.interval,
            if (d.overnight) Icons.Outlined.DarkMode else Icons.Outlined.Schedule,
        ) {
            edit(d)
        }
    }
    TextButton({ edit(Duty(uid(), "", "", 0, "09:00", "17:00")) }) { Text("＋ 新建班次") }
}

@Composable
fun Duties(p: Planner) {
    var editing by remember { mutableStateOf<Duty?>(null) }
    Sheet("班次与工作地点", p::close) {
        Caption("${p.board.name}  ·  选择一个班次，设置时间和工作地点。")
        DutyList(p.board) { editing = it }
    }
    editing?.let { d ->
        DutyEditor(d, { editing = null }, busy = p.busy) { next ->
            val b = p.board.edit(next)
            val problem = b.validate() ?: ShiftScheduler(b, p.days).conflict()
            if (problem != null) p.message(problem)
            else {
                p.save(p.library.put(b), false) { editing = null }
            }
        }
    }
}

@Composable
internal fun DutyEditor(
    original: Duty,
    close: () -> Unit,
    busy: Boolean = false,
    draftOnly: Boolean = false,
    save: (Duty) -> Unit,
) {
    var d by remember { mutableStateOf(original) }
    Sheet(
        "编辑班次",
        close,
        footer = { Action(if (draftOnly) "应用到班表草稿" else "保存班次", d.valid && !busy) { save(d) } },
    ) {
        Field("班次名称", d.name) { d = d.copy(name = it.take(12)) }
        Field("日历简称（1 个字）", d.short) { d = d.copy(short = it.take(1)) }
        FlowRow {
            repeat(7) { i ->
                IconButton({ d = d.copy(color = i) }) {
                    Box(
                        Modifier.size(28.dp).background(ink(i), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (d.color == i)
                            Icon(
                                Icons.Outlined.Check,
                                "已选颜色",
                                tint = palette.surface,
                                modifier = Modifier.size(18.dp),
                            )
                        else Icon(Icons.Outlined.Circle, "颜色 ${i+1}", tint = ink(i))
                    }
                }
            }
        }
        PairTime(d) { d = it }
        Field("班中不计工时的分钟数", if (d.breakMinutes == 0) "" else d.breakMinutes.toString()) {
            d = d.copy(breakMinutes = it.filter(Char::isDigit).take(4).toIntOrNull() ?: 0)
        }
        Label("工作地点")
        Caption("默认到现场上班。开启对应选项可设为居家办公，调休补班日单独设置。")
        val r = d.rule
        Toggle("普通工作日", r.regular) { d = d.copy(rule = r.copy(regular = it)) }
        Toggle("周六和周日", r.weekend) { d = d.copy(rule = r.copy(weekend = it)) }
        Toggle("节假日及放假期间", r.holiday) { d = d.copy(rule = r.copy(holiday = it)) }
        Toggle("调休补班日", r.makeup) { d = d.copy(rule = r.copy(makeup = it)) }
    }
}

@Composable
fun BoardEditor(p: Planner) {
    var b by remember { mutableStateOf(requireNotNull(p.draft)) }
    var lead by remember { mutableIntStateOf(b.duties.first { !it.off }.advance) }
    var date by remember { mutableStateOf(p.today) }
    var index by remember { mutableIntStateOf(if (b.sequence.isEmpty()) 0 else b.position(date)) }
    var editing by remember { mutableStateOf<Duty?>(null) }
    var manualMonth by remember { mutableStateOf(p.draftMonth ?: p.month) }
    var preview by remember { mutableStateOf(false) }
    LaunchedEffect(preview) { if (preview) p.day = if (b.manual) manualMonth.atDay(1) else p.today }
    val aligned =
        b.copy(anchor = if (b.weekly) b.anchor else date.minusDays(index.toLong()).toString())
    val fixed = if (p.creating) aligned.withReminder(lead) else aligned
    val reminderLabel =
        when (lead) {
            -1 -> "不提醒"
            0 -> "准时提醒"
            else -> "提前" + hoursText(lead.toLong()) + "提醒"
        }
    val problem = fixed.validate() ?: ShiftScheduler(fixed, p.days).conflict()
    Sheet(
        if (preview && b.manual) "确认 $manualMonth 排班" else if (preview) "未来 30 天" else "设置班表",
        p::close,
        footer = {
            if (preview) {
                Action("保存并启用", !p.busy && problem == null) {
                    p.save(p.library.put(fixed, true)) {
                        p.month = if (b.manual) manualMonth else YearMonth.from(p.today)
                        p.calendarDay = null
                    }
                }
            } else
                Action(if (b.manual) "预览所选月份" else "预览 30 天", problem == null && !p.busy) {
                    preview = true
                }
        },
    ) {
        if (preview) {
            Label(fixed.name)
            Caption(
                if (b.manual) "手动排班" else if (b.weekly) "按自然周排班" else "$date  ·  周期第 ${index+1} 天"
            )
            if (p.creating) Caption("上班提醒 · $reminderLabel")
            if (!p.library.needsSetup && b.id != p.board.id)
                OutlinedButton({ p.save(p.library.put(fixed)) }, Modifier.fillMaxWidth()) {
                    Text("仅保存，不启用")
                }
            TextButton({ preview = false }) { Text("返回修改") }
            val schedule = ShiftScheduler(fixed, p.days)
            val previewDates =
                if (b.manual) schedule.month(manualMonth) else schedule.range(p.today, 30)
            previewDates.forEach { e ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(e.date.dayLabel(), fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Text(
                        e.label,
                        color = ink(e.type.color),
                        fontSize = 14.sp,
                        modifier = Modifier.weight(1f),
                        maxLines = 2,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                    Text(
                        e.place?.label ?: "—",
                        color = muted,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(start = 12.dp),
                    )
                }
            }
        } else {
            Field("班表名称", b.name) { b = b.copy(name = it.take(28)) }
            if (b.manual) {
                ManualMonth(
                    b,
                    p.today,
                    manualMonth,
                    {
                        manualMonth = it
                        p.day = it.atDay(1)
                    },
                ) {
                    b = it
                }
            } else if (b.weekly) {
                Label(
                    "每周一至周${if (b.sequence[5] == REST) "五" else "六"}上${b.duty(b.sequence.first()).name}"
                )
                Toggle("跟随法定放假与调休", b.followHolidays) { b = b.copy(followHolidays = it) }
            } else {
                PickDay("参考日期", date) {
                    date = it
                    p.day = it
                }
                Label("这一天在周期中的位置")
                Caption("点选参考日期对应的班次，长按可调整顺序。跨夜班按上班日期计算。")
                Cycle(b, index, { index = it }) { seq, chosen ->
                    b = b.copy(sequence = seq)
                    index = chosen
                }
                Label("点击添加到周期末尾")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    b.duties.forEach { d ->
                        Choice("＋" + d.name, false) { b = b.copy(sequence = b.sequence + d.id) }
                    }
                }
            }
            if (problem != null) Text(problem, color = palette.error)
            HorizontalDivider()
            if (p.creating) {
                Label("上班提醒")
                Caption("所有班次先用同一设置，启用后可在「闹钟」中分别调整。")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((n, label) in initialReminders) {
                        Choice(label, lead == n) { lead = n }
                    }
                }
                HorizontalDivider()
            }
            Label("班次时间与工作地点")
            DutyList(b) { editing = it }
        }
    }
    editing?.let { d ->
        DutyEditor(d, { editing = null }, draftOnly = true) {
            b = b.edit(it)
            editing = null
        }
    }
}

@Composable
private fun Cycle(
    b: Board,
    index: Int,
    select: (Int) -> Unit,
    change: (List<String>, Int) -> Unit,
) {
    val boxes = remember(b.sequence) { mutableMapOf<Int, Rect>() }
    var target by remember { mutableIntStateOf(-1) }
    fun move(from: Int, to: Int) {
        if (to !in b.sequence.indices || from == to) return
        val list = b.sequence.toMutableList()
        list.add(to, list.removeAt(from))
        change(list, to)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        b.sequence.forEachIndexed { i, key ->
            val duty = b.duty(key)
            Box(
                Modifier.onGloballyPositioned { boxes[i] = it.boundsInRoot() }
                    .pointerInput(b.sequence, i) {
                        var offset = androidx.compose.ui.geometry.Offset.Zero
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                offset =
                                    (boxes[i]?.topLeft
                                        ?: androidx.compose.ui.geometry.Offset.Zero) + it
                                select(i)
                            },
                            onDragEnd = {
                                move(i, target)
                                target = -1
                            },
                            onDragCancel = { target = -1 },
                            onDrag = { c, delta ->
                                c.consume()
                                offset += delta
                                target =
                                    boxes.entries.firstOrNull { it.value.contains(offset) }?.key
                                        ?: -1
                            },
                        )
                    }
                    .then(
                        if (target == i)
                            Modifier.border(1.dp, palette.primary, RoundedCornerShape(10.dp))
                        else Modifier
                    )
            ) {
                val label =
                    if (key == REST && b.sequence == listOf("DAY", "NIGHT", REST, REST))
                        if (i == 2) "休一" else "休二"
                    else duty.name
                Choice("${i+1}  $label", index == i, ink(duty.color)) { select(i) }
            }
        }
    }
    if (b.sequence.isNotEmpty())
        Row {
            TextButton({ move(index, index - 1) }, enabled = index > 0) { Text("前移") }
            TextButton({ move(index, index + 1) }, enabled = index < b.sequence.lastIndex) {
                Text("后移")
            }
            TextButton({
                change(
                    b.sequence.filterIndexed { i, _ -> i != index },
                    index.coerceAtMost((b.sequence.size - 2).coerceAtLeast(0)),
                )
            }) {
                Text("移除选中")
            }
        }
}
