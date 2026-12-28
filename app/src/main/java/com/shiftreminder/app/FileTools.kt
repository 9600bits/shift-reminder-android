package com.shiftreminder.app

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.FileProvider
import java.io.File
import kotlinx.coroutines.*

private fun Planner.fileTask(block: suspend () -> Unit) {
    if (busy) return
    busy = true
    scope.launch {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            message("操作未完成，请检查文件格式、存储空间或权限")
        } finally {
            busy = false
        }
    }
}

private fun Planner.writeFile(uri: Uri, bytes: () -> ByteArray) = fileTask {
    withContext(Dispatchers.IO) {
        val data = bytes()
        checkNotNull(activity.contentResolver.openOutputStream(uri, "wt")).use { it.write(data) }
    }
    message("文件已保存")
}

private fun Planner.sendFile(name: String, mime: String, bytes: () -> ByteArray) = fileTask {
    val uri =
        withContext(Dispatchers.IO) {
            val dir = File(activity.cacheDir, "outgoing").apply { mkdirs() }
            dir.listFiles()
                ?.filter { it.lastModified() < System.currentTimeMillis() - 86400000L }
                ?.forEach { it.delete() }
            val file = File(dir, name)
            file.writeBytes(bytes())
            FileProvider.getUriForFile(activity, activity.packageName + ".files", file)
        }
    val send =
        Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = android.content.ClipData.newUri(activity.contentResolver, name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    activity.startActivity(Intent.createChooser(send, "分享班表"))
}

@Composable
fun FileSheet(p: Planner) {
    var preview by remember { mutableStateOf<Archive?>(null) }
    val library = p.library
    val restore =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null)
                p.fileTask {
                    preview =
                        withContext(Dispatchers.IO) {
                            checkNotNull(p.activity.contentResolver.openInputStream(uri)).use {
                                Archives.decode(it, p.repo::cachedYear)
                            }
                        }
                }
        }
    val backup =
        rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/json")
        ) { uri ->
            if (uri != null) p.writeFile(uri) { Archives.encode(library, true) }
        }
    val export =
        rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/json")
        ) { uri ->
            if (uri != null) p.writeFile(uri) { Archives.encode(library, false) }
        }
    val archive = preview
    if (archive != null) {
        Sheet(
            if (archive.backup) "恢复备份" else "导入班表",
            { preview = null },
            footer = {
                Action("确认添加 ${archive.boards.size} 张班表", !p.busy) {
                    p.save(archive.mergeInto(p.library)) { p.message("已添加到我的班表") }
                }
            },
        ) {
            Caption(
                if (library.needsSetup) "将启用文件中的当前班表。请在启用后核对提醒设置。"
                else "另存为新班表，重名自动编号。当前班表和已有记录不会被替换。"
            )
            archive.boards.forEach { b ->
                Label(b.name)
                Caption(
                    when {
                        b.manual -> "手动排班 · ${b.changes.size} 天"
                        b.weekly -> "按自然周 · " + b.sequence.joinToString(" ") { b.duty(it).short }
                        else -> "${b.sequence.size} 天循环 · 起始日 ${b.anchor}"
                    }
                )
                b.workDuties
                    .filter { it.id in b.sequence || b.manual }
                    .forEach { Caption(it.name + "  " + it.interval) }
                if (archive.backup) Caption("换班 ${b.trades.size} 条 · 单日安排 ${b.changes.size} 条")
                HorizontalDivider()
            }
            if (!archive.backup) Caption("共享班表的提醒默认关闭，可在「闹钟」中开启。")
        }
        return
    }
    val saveBackup: (@Composable () -> Unit)? =
        if (library.needsSetup) null
        else
            ({
                OutlinedButton(
                    { backup.launch("倒班提醒-备份-${p.today}.json") },
                    Modifier.fillMaxWidth(),
                    enabled = !p.busy,
                ) {
                    Text("保存完整备份")
                }
            })
    Sheet("备份与班表分享", p::close, footer = saveBackup) {
        if (p.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Label("导入与恢复")
        Caption("选择由本应用生成的 JSON 文件，先预览再添加。")
        Action("选择班表或备份文件", !p.busy) { restore.launch(arrayOf("*/*")) }
        if (!library.needsSetup) {
            HorizontalDivider()
            Label("分享 · " + p.board.name)
            Caption("包含班表名称、班次和工作地点规则（含使用中的自定义地点名称）。手动班表还包含日期安排。排除换班、出勤标记、备注、闹钟和工资。")
            if (remember(p.board) { !p.board.shareable().customPlaces.isNullOrEmpty() })
                Caption("含自定义地点，接收方需使用 v3.3.0 或更新版本。")
            Line("保存班表文件", "JSON", Icons.Outlined.Download) {
                if (!p.busy) export.launch("班表-${p.today}.json")
            }
            Line("分享班表文件", "", Icons.Outlined.Share) {
                p.sendFile("班表-${uid().take(8)}.json", "application/json") {
                    Archives.encode(library, false)
                }
            }
            HorizontalDivider()
            Label("完整备份 · ${library.boards.size} 张班表")
            Caption("明文文件包含全部班表、换班记录、出勤备注、应用内闹钟及工资设置。请妥善保管。系统日历、手机时钟和系统权限不随备份迁移。")
        }
    }
}

@Composable
fun ImageSheet(p: Planner) {
    val m = p.month
    val board = p.board
    val entries = remember(p.scheduler, m) { p.scheduler.month(m) }
    var showName by remember { mutableStateOf(false) }
    var image by remember(m, entries, showName) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(m, entries, showName) {
        val name = if (showName) board.name else "本月排班"
        image = withContext(Dispatchers.Default) { monthPicture(p.activity, m, name, entries) }
    }
    fun png(): ByteArray {
        val bitmap = checkNotNull(image)
        return java.io.ByteArrayOutputStream().use { stream ->
            check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, stream))
            stream.toByteArray()
        }
    }
    val save =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri
            ->
            if (uri != null) p.writeFile(uri, ::png)
        }
    Sheet(
        "导出月班表",
        p::close,
        footer = { Action("保存图片", image != null && !p.busy) { save.launch("排班-$m.png") } },
    ) {
        Toggle("显示班表名称", showName) { showName = it }
        Caption("导出内容以预览为准，不包含同事姓名、工作地点、备注或工资。")
        image?.let { bitmap ->
            androidx.compose.foundation.Image(
                bitmap.asImageBitmap(),
                "排班图片预览",
                Modifier.fillMaxWidth(),
            )
        } ?: CircularProgressIndicator()
        OutlinedButton(
            { p.sendFile("排班-$m-${uid().take(8)}.png", "image/png", ::png) },
            Modifier.fillMaxWidth(),
            enabled = image != null && !p.busy,
        ) {
            Text("分享图片")
        }
    }
}
