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
fun SettingsPage(p: Planner) {
    var about by remember { mutableStateOf(false) }
    if (about)
        Sheet("数据与权限说明", { about = false }) {
            Label("班表和换班记录")
            Caption("班表、同事称呼和换班备注保存在本机，无需注册。卸载或清除数据会移除本机记录。系统备份取决于手机设置。")
            Label("通知和闹钟")
            Caption("上班提醒需要通知权限。未允许精确提醒时，系统可能推迟通知。通过手机时钟创建的闹钟需在时钟里管理。")
            Label("截图识别")
            Caption("仅在你选图时读取该图片，使用 ML Kit 中文文字识别在本机处理。截图和人员名单不写入班表。")
            Label("备份与分享")
            Caption("完整备份包含工资设置、换班和备注，请妥善保管。分享班表仅导出排班规则或手动排班日期。")
            Label("农历与节气")
            Caption("由 lunar-java 1.7.9 在本机计算，适用范围 1901–2099 年。")
            Label("系统日历")
            Caption("主动同步或删除日程时需要读写日历。日程含班次、时间和工作地点，可能随日历账号同步到其他设备。")
            Label("节假日数据")
            Caption("适用于中国大陆。手动更新或缺少年份数据时，会联网向 holiday-cn、Timor 或 JieJiaRi 请求对应年份的数据，请求不含班表或同事信息。")
        }
    Page {
        Title("设置")
        Caption("班表管理")
        Panel {
            Line("我的班表", p.board.name, Icons.Outlined.CalendarMonth) { p.popup = Popup.BOARDS }
            Line("倒班模板", "${templates.size} 种预设", Icons.Outlined.GridView) {
                p.popup = Popup.TEMPLATES
            }
            ScanEntry(p)
            Line("备份与班表分享", "导入 / 导出", Icons.Outlined.FolderOpen) { p.popup = Popup.FILES }
            Line("编辑当前班表", "", Icons.Outlined.Repeat) { p.edit(p.board) }
            Line("班次与工作地点", "", Icons.Outlined.Home) { p.popup = Popup.DUTIES }
        }
        Caption("工作安排")
        Panel {
            Line("系统日历同步", "", Icons.Outlined.Event) { p.popup = Popup.CALENDAR }
            Line(
                "更新节假日",
                if (p.refreshing) "更新中" else "${p.month.year} 年",
                Icons.Outlined.Refresh,
            ) {
                p.refresh(p.month.year)
            }
            Caption(
                if (p.days.keys.any { it.year == p.month.year }) "已加载中国大陆节假日和调休信息"
                else "暂无本年调休数据，请核对出勤日期和工作地点。"
            )
        }
        Caption("提醒与权限")
        Panel {
            Line("按班次设置提醒", "", Icons.Outlined.Alarm) { p.tab = Tab.ALARM }
            Line(
                "通知权限",
                if (p.activity.notificationsAllowed) "已开启" else "未开启",
                Icons.Outlined.Notifications,
            ) {
                p.activity.permissions(false)
            }
            if (android.os.Build.VERSION.SDK_INT >= 31)
                Line(
                    "精确提醒权限",
                    if (p.activity.exactAllowed) "已开启" else "可能延迟",
                    Icons.Outlined.Schedule,
                ) {
                    p.activity.permissions(true)
                }
        }
        Panel {
            Toggle("月历显示农历和节气", p.lunar, p::showLunar)
            Label("外观")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("跟随系统", "浅色", "深色").forEachIndexed { i, s ->
                    Choice(s, p.theme == i) { p.theme(i) }
                }
            }
            Line("倒班提醒", "v${BuildConfig.VERSION_NAME}")
            Caption("本应用使用小米 MiSans 字体")
            TextButton({ about = true }) { Text("数据与权限说明") }
        }
    }
}

@Composable
fun CalendarSheet(p: Planner) {
    var delete by remember { mutableStateOf<Boolean?>(null) }
    var syncTarget by remember { mutableStateOf(p.month) }
    Sheet("系统日历同步", p::close) {
        MonthPager(p) { month, shifts ->
            val entries = shifts.filterNot { it.type.off }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Label("${entries.size} 个工作日程")
                val count =
                    remember(month, p.busy) {
                        p.store.calendarEventRefs().count { YearMonth.from(it.date) == month }
                    }
                Caption("已同步 $count 个。同步将替换本应用写入的本月日程，按各班次的提前时间添加日历提醒，可能与应用通知重复。")
                Action("同步本月", !p.busy && entries.isNotEmpty()) {
                    syncTarget = month
                    delete = false
                }
                TextButton(
                    {
                        syncTarget = month
                        delete = true
                    },
                    enabled = count > 0 && !p.busy,
                ) {
                    Text("删除本月已同步日程", color = palette.error)
                }
                entries.forEach { e ->
                    Line(e.date.dayLabel(), e.type.short + " · " + e.place?.label.orEmpty())
                }
            }
        }
    }
    delete?.let { remove ->
        Confirm(
            if (remove) "删除本月已同步日程？" else "写入手机日历？",
            "仅处理本应用同步的 $syncTarget 日程。",
            { delete = null },
        ) {
            delete = null
            p.sync(listOf(syncTarget), delete = remove)
        }
    }
}

@Composable
fun Alarms(p: Planner) {
    val b = p.board
    val types = b.workDuties
    var id by
        remember(b.id) {
            mutableStateOf(
                p.scheduler.current(p.now).type.takeUnless { it.off }?.id ?: types.first().id
            )
        }
    val d = b.duty(id)
    var draft by remember(id) { mutableStateOf<Bell?>(null) }
    var lead by remember(id) { mutableStateOf(false) }
    fun save(duty: Duty, onSaved: () -> Unit = {}) {
        p.save(p.library.put(b.edit(duty)), false, onSaved)
    }
    Page {
        Title("闹钟")
        Caption(b.name + "  ·  按班次独立配置")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            types.forEach { t -> Choice(t.name, id == t.id, ink(t.color)) { id = t.id } }
        }
        Panel {
            DetailTransition(d) { shift ->
                Text(
                    shift.name + "   " + shift.interval,
                    color = ink(shift.color),
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Toggle("上班提醒", d.advance >= 0) { enabled ->
                save(d.reminders(enabled)) { if (enabled) p.activity.requestNotifications() }
            }
            AnimatedVisibility(visible = d.advance >= 0) {
                Line(
                    "提前时间",
                    if (d.advance == 0) "准时" else hoursText(d.advance.toLong()),
                    Icons.Outlined.Notifications,
                ) {
                    lead = true
                }
            }
        }
        if (d.advance >= 0 && !p.activity.notificationsAllowed) {
            Line("通知未开启，点此检查", "", Icons.Outlined.NotificationsOff) {
                p.activity.permissions(false)
            }
        } else if (d.advance >= 0 && !p.activity.exactAllowed) {
            Line("提醒可能延迟，点此检查", "", Icons.Outlined.Schedule) { p.activity.permissions(true) }
        }
        Label("系统闹钟")
        Caption("点击时间编辑，点闹钟图标在手机时钟中创建。系统闹钟不会随换班自动调整。")
        listOf(true, false).forEach { wake ->
            val name = if (wake) "起床闹钟" else "打卡闹钟"
            val t = (if (wake) d.wake else d.punch) ?: d.defaultAlarm(wake)
            BellRow(
                name,
                t,
                {
                    pickTime(p.activity, t) {
                        save(if (wake) d.copy(wake = it) else d.copy(punch = it))
                    }
                },
            ) {
                p.activity.clock(t, d.name + " " + name)
            }
        }
        d.alarms.forEach { a ->
            BellRow(a.name, a.time, { draft = a }) {
                p.activity.clock(a.time, d.name + " " + a.name)
            }
        }
        OutlinedButton(
            { draft = Bell("", d.start) },
            Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Text("＋ 添加自定义闹钟")
        }
    }
    if (lead) {
        var text by remember { mutableStateOf(d.advance.toString()) }
        Sheet(
            "提前提醒",
            { lead = false },
            footer = {
                Action("保存", !p.busy && (text.toIntOrNull() ?: -1) in 0..1440) {
                    save(d.copy(advance = text.toInt())) { lead = false }
                }
            },
        ) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(0, 10, 30, 60, 120, 360, 720, 1440).forEach { n ->
                    Choice(
                        when {
                            n == 0 -> "准时"
                            n < 60 -> "$n 分钟"
                            else -> "${n/60} 小时"
                        },
                        text == n.toString(),
                    ) {
                        text = n.toString()
                    }
                }
            }
            Field("提前分钟数（0–1440）", text) { text = it.filter(Char::isDigit).take(4) }
        }
    }
    draft?.let { a ->
        val exists = d.alarms.any { it.id == a.id }
        Sheet(
            "自定义闹钟",
            { draft = null },
            footer = {
                Action("保存", a.name.isNotBlank() && !p.busy) {
                    save(
                        d.copy(
                            alarms =
                                if (exists) d.alarms.map { if (it.id == a.id) a else it }
                                else d.alarms + a
                        )
                    ) {
                        draft = null
                    }
                }
            },
        ) {
            Field("闹钟名称", a.name) { draft = a.copy(name = it) }
            Line("时间", a.time) { pickTime(p.activity, a.time) { draft = a.copy(time = it) } }

            if (exists)
                TextButton({
                    save(d.copy(alarms = d.alarms.filterNot { it.id == a.id })) { draft = null }
                }) {
                    Text("删除", color = palette.error)
                }
        }
    }
}

@Composable
private fun BellRow(name: String, time: String, edit: () -> Unit, clock: () -> Unit) {
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable(onClick = edit)) {
                Caption(name)
                DetailTransition(time) { value ->
                    Text(
                        value,
                        fontSize = 32.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 42.sp,
                    )
                }
            }
            FilledTonalIconButton(clock) { Icon(Icons.Outlined.AlarmAdd, "创建$name") }
        }
    }
}
