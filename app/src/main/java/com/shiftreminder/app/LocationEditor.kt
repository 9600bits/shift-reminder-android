package com.shiftreminder.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun LocationEditor(board: Board, duty: Duty, update: (Board) -> Unit) {
    var target by remember { mutableStateOf<WorkDay?>(null) }
    var managing by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Label("工作地点")
        Spacer(Modifier.weight(1f))
        TextButton({ managing = true }) {
            Icon(Icons.Outlined.EditLocationAlt, null, Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("管理地点")
        }
    }
    Surface(shape = RoundedCornerShape(16.dp), color = palette.surfaceContainer) {
        Column {
            WorkDay.entries.forEachIndexed { i, day ->
                if (i > 0)
                    HorizontalDivider(
                        Modifier.padding(horizontal = 14.dp),
                        color = palette.outlineVariant,
                    )
                Row(
                    Modifier.fillMaxWidth()
                        .clickable { target = day }
                        .heightIn(min = 52.dp)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(day.title, Modifier.weight(1.1f), fontSize = 15.sp, lineHeight = 21.sp)
                    Text(
                        duty.rule[day].label,
                        Modifier.weight(1f),
                        color = palette.primary,
                        fontWeight = FontWeight.Medium,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.End,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Icon(
                        Icons.Outlined.ExpandMore,
                        null,
                        Modifier.size(18.dp),
                        tint = palette.primary,
                    )
                }
            }
        }
    }
    Caption("按上班日期匹配地点。遇到放假或调休补班，优先使用对应设置。")
    val day = target
    if (day != null || managing) {
        PlaceSheet(
            board,
            day,
            day?.let { duty.rule[it] },
            close = {
                target = null
                managing = false
            },
        ) { changed, selected ->
            if (day != null && selected != null) {
                val current = changed.duty(duty.id)
                update(changed.edit(current.copy(rule = current.rule.assign(day, selected))))
                target = null
            } else update(changed)
        }
    }
}

@Composable
private fun PlaceSheet(
    board: Board,
    day: WorkDay?,
    selected: Workplace?,
    close: () -> Unit,
    update: (Board, Workplace?) -> Unit,
) {
    var editing by remember { mutableStateOf(false) }
    var original by remember { mutableStateOf<Workplace?>(null) }
    var name by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf<Workplace?>(null) }
    fun edit(place: Workplace?) {
        original = place
        name = place?.label.orEmpty()
        editing = true
    }
    val old = original
    val proposed = name.trim()
    val value = runCatching { Workplace.custom(proposed) }.getOrNull()
    val duplicate =
        board.locations.any { it.label.equals(proposed, ignoreCase = true) && it != old }
    val problem =
        when {
            proposed.isEmpty() -> null
            duplicate -> "已有同名地点，请换一个名称"
            value == null -> "请使用 1 至 16 个字符，避开系统选项名称"
            else -> null
        }
    val title =
        when {
            editing -> if (old == null) "新增地点" else "重命名地点"
            day != null -> day.title + "的地点"
            else -> "管理地点"
        }
    Sheet(
        title,
        { if (editing) editing = false else close() },
        footer = {
            if (editing) {
                Action(
                    if (day != null) "新增并选用" else "确定",
                    value != null && problem == null && value != old,
                ) {
                    val place = requireNotNull(value)
                    val next =
                        if (old == null) board.addPlace(place) else board.replacePlace(old, place)
                    editing = false
                    update(next, if (day != null) place else null)
                }
            } else
                OutlinedButton({ edit(null) }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Icon(Icons.Outlined.Add, null, Modifier.size(20.dp))
                    Text("新增地点")
                }
        },
    ) {
        when {
            editing -> {
                Field("地点名称", name) { name = it }
                if (problem != null) Text(problem, color = palette.error)
                Caption(
                    if (old == null) "例如总部、分公司或园区。保存班次后可在本班表内使用。" else "本班表使用该地点的班次、单日安排和换班记录会一起改名。"
                )
            }
            day != null ->
                board.locations.forEach { place ->
                    val active = selected == place
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (active) palette.primaryContainer else palette.surfaceContainer,
                        modifier = Modifier.fillMaxWidth().clickable { update(board, place) },
                    ) {
                        Row(
                            Modifier.heightIn(min = 52.dp)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                if (place == Workplace.HOME) Icons.Outlined.Home
                                else Icons.Outlined.Place,
                                null,
                                Modifier.size(20.dp),
                                tint = palette.primary,
                            )
                            Text(place.label, Modifier.weight(1f))
                            if (active) Icon(Icons.Outlined.Check, "当前选择", tint = palette.primary)
                        }
                    }
                }
            else -> {
                Caption("自定义地点在这张班表内共用。返回编辑班次后保存才会生效。")
                if (board.customPlaces.isNullOrEmpty()) Label("暂无自定义地点")
                board.customPlaces.orEmpty().forEach { place ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(place.label, Modifier.weight(1f))
                        TextButton({ edit(place) }) { Text("改名") }
                        IconButton({ deleting = place }) {
                            Icon(
                                Icons.Outlined.DeleteOutline,
                                "删除" + place.label,
                                tint = palette.error,
                            )
                        }
                    }
                }
            }
        }
    }
    deleting?.let { place ->
        Confirm(
            "删除「${place.label}」？",
            "保存后，本班表使用该地点的班次、单日安排和换班记录（含历史记录）都会改为现场上班。",
            { deleting = null },
        ) {
            update(board.replacePlace(place, null), null)
            deleting = null
        }
    }
}
