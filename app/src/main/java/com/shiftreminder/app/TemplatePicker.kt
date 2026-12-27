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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun FirstSchedule(p: Planner) {
    Surface(color = palette.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().padding(horizontal = 18.dp)) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Outlined.CalendarMonth, null, tint = palette.primary)
                    Text("倒班提醒", color = palette.primary, fontWeight = FontWeight.SemiBold)
                }
                Text("选择倒班模板", fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 34.sp)
                Caption("选一个接近的模板，调整时间和工作地点。核对预览后再保存启用。")
                if (p.library.restored) {
                    Surface(shape = RoundedCornerShape(18.dp), color = palette.surface) {
                        Column(
                            Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Label("已恢复 ${p.library.boards.size} 张班表")
                            Caption("上次使用「${p.board.name}」。选择新模板也会保留已恢复的班表。")
                            Action("沿用已恢复班表", !p.busy) { p.save(p.library.copy(restored = false)) }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((label, target) in
                        listOf("识别班表截图" to Popup.SCAN, "导入或恢复" to Popup.FILES)) {
                        FilledTonalButton(
                            { p.popup = target },
                            Modifier.weight(1f).heightIn(min = 48.dp),
                            enabled = !p.busy,
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                        ) {
                            if (
                                androidx.compose.ui.platform.LocalDensity.current.fontScale <= 1.15f
                            ) {
                                Icon(
                                    if (target == Popup.SCAN) Icons.Outlined.DocumentScanner
                                    else Icons.Outlined.FileOpen,
                                    null,
                                    Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(label)
                        }
                    }
                }
                TemplateOptions(p)
                Caption("班表保存在本机，无需注册。启用上班提醒时才申请通知权限。")
            }
            if (p.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            CustomSchedule(p)
        }
    }
}

@Composable
fun Templates(p: Planner) {
    Sheet("倒班模板", p::close, footer = { CustomSchedule(p) }) {
        ScanEntry(p)
        Caption("选择模板新建班表。时间和工作地点均可修改，启用前不会影响当前班表。")
        TemplateOptions(p)
    }
}

@Composable
private fun CustomSchedule(p: Planner) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (t in listOf(Template.MANUAL, Template.CUSTOM)) OutlinedButton(
            { p.newSchedule(t) },
            modifier = Modifier.weight(1f).padding(vertical = 8.dp).heightIn(min = 48.dp),
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
        ) {
            if (androidx.compose.ui.platform.LocalDensity.current.fontScale <= 1.15f) {
                Icon(Icons.Outlined.Add, null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
            }
            Text(t.title)
        }
    }
}

@Composable
private fun TemplateOptions(p: Planner) {
    var group by remember { mutableStateOf<TemplateGroup?>(null) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Choice("全部", group == null) { group = null }
        TemplateGroup.entries.forEach { g -> Choice(g.label, group == g) { group = g } }
    }
    val matches = templates.filter { group == null || it.group == group }
    Surface(shape = RoundedCornerShape(18.dp), color = palette.surface) {
        Column {
            matches.forEachIndexed { i, t ->
                if (i > 0)
                    HorizontalDivider(
                        Modifier.padding(horizontal = 16.dp),
                        color = palette.outlineVariant,
                    )
                Row(
                    Modifier.fillMaxWidth()
                        .clickable { p.newSchedule(t) }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Label(t.title)
                        Text(
                            t.description,
                            color = palette.primary,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        if (!t.weekly) Caption(t.detail)
                    }
                    Icon(
                        Icons.Outlined.ChevronRight,
                        null,
                        tint = muted,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}
