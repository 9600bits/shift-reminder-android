@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.shiftreminder.app

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.*

@Composable
fun ScanEntry(p: Planner) {
    Line("识别班表截图", "", Icons.Outlined.DocumentScanner) { p.popup = Popup.SCAN }
}

@Composable
fun ScanSheet(p: Planner) {
    var picture by remember { mutableStateOf<Bitmap?>(null) }
    var scan by remember { mutableStateOf<ScanTable?>(null) }
    var working by remember { mutableStateOf(false) }
    var cropping by remember { mutableStateOf(false) }
    var issue by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val context = p.activity.applicationContext
    fun process(load: suspend () -> Bitmap) {
        if (working) return
        issue = ""
        scan = null
        cropping = false
        working = true
        scope.launch {
            try {
                val image = load()
                picture = image
                val result = recognizeRoster(image)
                if (result.options.isEmpty()) issue = "没有找到可用的排班。请保留日期和姓名，裁剪掉无关文字后重试。"
                else scan = result
            } catch (t: CancellationException) {
                throw t
            } catch (t: Exception) {
                issue = "未能识别这张图。请换一张清晰的班表截图或重新选择。"
            } finally {
                working = false
            }
        }
    }
    val pick =
        rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) process { loadRosterImage(context, uri) }
        }
    val image = picture
    val result = scan
    if (cropping && image != null) {
        CropRoster(image, { cropping = false }) { part -> process { part } }
    } else if (image != null && result != null) {
        ReviewScan(p, image, result, { pick.launch("image/*") }, { cropping = true })
    } else {
        Sheet(
            "识别班表截图",
            p::close,
            footer = {
                Action(if (working) "正在识别…" else "选择班表图片", !working) { pick.launch("image/*") }
            },
        ) {
            if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (image != null) {
                ScanPreview(image)
                if (!working) OutlinedButton({ cropping = true }) { Text("裁剪后重试") }
            } else {
                Surface(color = palette.primaryContainer, shape = RoundedCornerShape(16.dp)) {
                    Column(
                        Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            Icons.Outlined.DocumentScanner,
                            null,
                            tint = palette.primary,
                            modifier = Modifier.size(32.dp),
                        )
                        Label("从值班表中选出自己的班次")
                        Caption("选图后核对版式、姓名和月份，再逐日检查。确认保存前不会修改现有班表。")
                    }
                }
            }
            if (issue.isNotBlank()) Text(issue, color = palette.error)
            Label("支持哪些排版？")
            Caption("• 姓名在左或在上，日期按列或按行排列\n• 日期旁按白班、夜班等列出值班人员\n• 个人月历、日期清单或连续班序")
            Caption("保留完整表头和姓名，用清晰的原图。分段排班可裁剪到一个区块。纯色块、手写或合并单元格请手动核对。")
            Caption("仅在本机识别。截图和其他人员名单不会保存到班表中。")
            TextButton({ p.newSchedule(Template.MANUAL) }) { Text("改用手动排班") }
        }
    }
}

@Composable
private fun ScanPreview(image: Bitmap) {
    var expanded by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().clickable { expanded = true }) {
        Image(
            image.asImageBitmap(),
            "所选班表截图",
            Modifier.fillMaxWidth().heightIn(max = 180.dp).clip(RoundedCornerShape(10.dp)),
            contentScale = ContentScale.Fit,
        )
        Surface(
            Modifier.align(Alignment.BottomEnd),
            shape = RoundedCornerShape(9.dp),
            color = palette.surface.copy(alpha = .9f),
        ) {
            Icon(
                Icons.Outlined.ZoomIn,
                "放大查看",
                Modifier.padding(5.dp).size(21.dp),
                tint = palette.primary,
            )
        }
    }
    if (expanded)
        Dialog(
            { expanded = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            var zoom by remember { mutableFloatStateOf(1f) }
            var pan by remember { mutableStateOf(Offset.Zero) }
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                Image(
                    image.asImageBitmap(),
                    "双指缩放班表",
                    Modifier.fillMaxSize()
                        .pointerInput(image) {
                            detectTransformGestures { center, delta, factor, _ ->
                                val max = 8f
                                val next = (zoom * factor).coerceIn(1f, max)
                                val translated =
                                    pan +
                                        delta +
                                        (center - Offset(size.width / 2f, size.height / 2f) - pan) *
                                            (1f - next / zoom)
                                val x = size.width * (next - 1) / 2
                                val y = size.height * (next - 1) / 2
                                pan =
                                    Offset(
                                        translated.x.coerceIn(-x, x),
                                        translated.y.coerceIn(-y, y),
                                    )
                                zoom = next
                            }
                        }
                        .graphicsLayer {
                            scaleX = zoom
                            scaleY = zoom
                            translationX = pan.x
                            translationY = pan.y
                        },
                    contentScale = ContentScale.Fit,
                )
                IconButton(
                    { expanded = false },
                    Modifier.align(Alignment.TopEnd).safeDrawingPadding(),
                ) {
                    Icon(Icons.Outlined.Close, "关闭", tint = Color.White)
                }
            }
        }
}

@Composable
private fun CropRoster(image: Bitmap, close: () -> Unit, apply: (Bitmap) -> Unit) {
    var start by remember { mutableStateOf<Offset?>(null) }
    val tint = palette.primary
    Sheet("裁剪识别范围", close) {
        Caption(if (start == null) "点击目标区域的左上角，保留日期、姓名和班次表头。" else "再点右下角，自动识别框内的表格。")
        Box(Modifier.fillMaxWidth().aspectRatio(image.width.toFloat() / image.height)) {
            Image(
                image.asImageBitmap(),
                "点选识别范围",
                Modifier.matchParentSize(),
                contentScale = ContentScale.FillBounds,
            )
            Canvas(
                Modifier.matchParentSize().pointerInput(image) {
                    detectTapGestures { pos ->
                        val point =
                            Offset(
                                (pos.x / size.width).coerceIn(0f, 1f),
                                (pos.y / size.height).coerceIn(0f, 1f),
                            )
                        val a = start
                        if (a == null) start = point
                        else {
                            val x = (a.x * image.width).toInt()
                            val y = (a.y * image.height).toInt()
                            val w = (point.x * image.width).toInt() - x
                            val h = (point.y * image.height).toInt() - y
                            if (w >= 32 && h >= 32) apply(Bitmap.createBitmap(image, x, y, w, h))
                            else start = null
                        }
                    }
                }
            ) {
                start?.let {
                    drawCircle(tint, 6.dp.toPx(), Offset(it.x * size.width, it.y * size.height))
                }
            }
        }
        TextButton({ start = null }) { Text("重新选取") }
    }
}

@Composable
internal fun ReviewScan(
    p: Planner,
    image: Bitmap,
    table: ScanTable,
    replace: () -> Unit,
    crop: () -> Unit,
) {
    var format by remember(table) { mutableStateOf(table.options.keys.first()) }
    var month by remember(table) { mutableStateOf(table.month ?: p.month) }
    val people = table.options.getValue(format)
    var person by remember(format, table) { mutableStateOf<PersonSchedule?>(null) }
    val selected = person
    val base =
        remember(month, p.library) { scanBase(if (p.library.needsSetup) null else p.board, month) }
    var query by remember(format) { mutableStateOf("") }
    var first by remember(selected) { mutableStateOf("1") }
    val offset = if (format == RosterFormat.SEQUENCE) first.toIntOrNull() ?: 0 else 1
    val codes = selected?.codes.orEmpty()
    var mapping by
        remember(selected) {
            mutableStateOf(codes.values.distinct().associateWith { dutyCode(it, base) })
        }
    var editing by remember(selected) { mutableStateOf<String?>(null) }
    val valid = offset in 1..month.lengthOfMonth()
    val draft =
        remember(base, selected, mapping, offset) {
            makeScanDraft(base, month, codes, mapping, offset)
        }
    Sheet(
        if (selected == null) "选择人员与版式" else "核对识别结果",
        p::close,
        footer = {
            if (selected == null) OutlinedButton(replace, Modifier.fillMaxWidth()) { Text("换一张图") }
            else
                Action("核对逐日排班（${draft.changes.size} 天）", valid && draft.changes.isNotEmpty()) {
                    p.editScan(draft, month)
                }
        },
    ) {
        ScanPreview(image)
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(crop) { Text("裁剪重识别") }
            if (selected != null) TextButton({ person = null }) { Text("重选人员或版式") }
        }
        if (selected == null) {
            Label("确认表格版式")
            Caption("轻点原图可放大。请选择与截图相符的版式，再按姓名或行列核对班序。")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                table.options.keys.forEach { f -> Choice(f.label, f == format) { format = f } }
            }
            if (format == RosterFormat.SEQUENCE) Caption("仅适用于没有空格、从起始日连续排到最后一天的班序。中间有漏识别会造成日期错位。")
            if (format == RosterFormat.NAMES || format == RosterFormat.GRID_NAMES)
                Caption("只提取姓名所在的值班格。遇到同名请裁剪后分开识别。")
            Label("选择人员或记录")
            if (people.size > 5) Field("按姓名或行列筛选", query) { query = it.take(32) }
            val shown = people.filter { (it.name + it.source).contains(query.trim(), true) }
            if (shown.isEmpty()) Caption("没有匹配项，请清空搜索或换一种版式。")
            shown.forEach { row ->
                Surface(
                    color = palette.surfaceContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().clickable { person = row },
                ) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Label(row.name)
                            Caption(
                                listOfNotNull(
                                        row.source.takeIf { it != row.name },
                                        "${row.codes.size} 天",
                                    )
                                    .joinToString(" · ")
                            )
                            Caption(
                                row.codes.entries.take(5).joinToString("  ") { (d, c) ->
                                    if (format == RosterFormat.SEQUENCE) c else "${d}日$c"
                                }
                            )
                        }
                        Icon(Icons.Outlined.ChevronRight, null, tint = muted)
                    }
                }
            }
        } else {
            Label(
                listOf(selected.name, selected.source, format.label).distinct().joinToString(" · ")
            )
            Caption(if (table.month == null) "未读到完整年月，请确认排班月份。" else "请核对排班月份，跨月表请按月分别裁剪。")
            MonthHeader(month, p.today) { m, _ -> month = m }
            if (format == RosterFormat.SEQUENCE)
                Field("连续班序从几日开始", first) { first = it.filter(Char::isDigit).take(2) }
            if (!valid) Text("请填写本月的有效日期。", color = palette.error)
            Label("对应班次")
            if (mapping.values.any { it == null })
                Text("请点选未匹配的代号指定班次，否则相应日期留空。", color = palette.primary)
            Caption(if (p.library.needsSetup) "使用默认班次时间，下一步可修改。" else "沿用当前班表的时间和地点规则，点选代号可调整。")
            mapping.forEach { (token, id) ->
                val shift = base.duties.firstOrNull { it.id == id }
                Line("$token  ·  ${codes.values.count { it==token }} 次", shift?.name ?: "未匹配") {
                    editing = token
                }
            }
            if (selected.uncertain.isNotEmpty())
                Text("同日有多种结果，已留空 ${selected.uncertain.joinToString()} 日", color = palette.error)
            val outside = codes.keys.count { it + offset - 1 !in 1..month.lengthOfMonth() }
            if (outside > 0) Caption("超出本月范围的 $outside 项不导入。")
            Caption("下一步可点选日期补录或清除。将新建手动班表，不覆盖已有班表。")
            Label("已匹配 ${draft.changes.size} 天")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                draft.changes.toSortedMap().forEach { (date, change) ->
                    Text(
                        date.takeLast(2) + "日 " + change.duty.short,
                        color = ink(change.duty.color),
                        fontSize = 14.sp,
                    )
                }
            }
        }
    }
    editing?.let { token ->
        Sheet("「$token」对应的班次", { editing = null }) {
            base.duties.forEach { duty ->
                Line(duty.name, duty.interval) {
                    mapping = mapping + (token to duty.id)
                    editing = null
                }
            }
            TextButton({
                mapping = mapping + (token to null)
                editing = null
            }) {
                Text("不导入此代号")
            }
        }
    }
}
