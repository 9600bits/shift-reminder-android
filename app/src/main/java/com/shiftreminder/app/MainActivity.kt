package com.shiftreminder.app

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.AlarmClock
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth

class MainActivity : ComponentActivity() {
    private lateinit var store: ShiftStore
    private val notificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        ReminderScheduler(this).scheduleNextThirtyDays()
    }
    private val calendarPermission = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val granted = result[Manifest.permission.READ_CALENDAR] == true &&
            result[Manifest.permission.WRITE_CALENDAR] == true
        Toast.makeText(this, if (granted) "日历权限已允许" else "需要日历权限才能同步", Toast.LENGTH_SHORT).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = ShiftStore(this)
        requestNotificationPermission()
        ReminderScheduler(this).scheduleNextThirtyDays()

        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = ShiftBlue,
                    secondary = ShiftGreen,
                    tertiary = ShiftPurple,
                    background = AppBackground,
                    surface = CardSurface,
                    onPrimary = Color.White,
                    onSurface = Ink
                )
            ) {
                ShiftReminderApp(
                    store = store,
                    onReschedule = { ReminderScheduler(this).scheduleNextThirtyDays() },
                    onOpenExactAlarmSettings = { openExactAlarmSettings() },
                    onSetSystemAlarm = { time, message -> openSystemAlarm(time, message) },
                    onSyncCalendarMonth = { entries, month -> syncCalendarMonth(entries, month) },
                    onDeleteCalendarMonth = { month -> deleteCalendarMonth(month) }
                )
            }
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.parse("package:$packageName")
            })
        }
    }

    private fun openSystemAlarm(time: LocalTime, message: String) {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, time.hour)
            putExtra(AlarmClock.EXTRA_MINUTES, time.minute)
            putExtra(AlarmClock.EXTRA_MESSAGE, message)
        }
        try {
            startActivity(intent)
        } catch (error: ActivityNotFoundException) {
            Toast.makeText(this, "未找到系统闹钟应用", Toast.LENGTH_SHORT).show()
        } catch (error: SecurityException) {
            Toast.makeText(this, "系统不允许打开闹钟设置", Toast.LENGTH_SHORT).show()
        }
    }

    private fun syncCalendarMonth(entries: List<ShiftEntry>, month: YearMonth): String {
        if (!ensureCalendarPermissions()) return "已请求日历权限，请允许后再点一次同步"
        val result = CalendarSyncManager(this).syncMonth(entries, month)
        Toast.makeText(this, result.message, Toast.LENGTH_SHORT).show()
        return result.message
    }

    private fun deleteCalendarMonth(month: YearMonth): String {
        if (!ensureCalendarPermissions()) return "已请求日历权限，请允许后再点一次删除"
        val result = CalendarSyncManager(this).deleteMonth(month)
        Toast.makeText(this, result.message, Toast.LENGTH_SHORT).show()
        return result.message
    }

    private fun ensureCalendarPermissions(): Boolean {
        val hasPermission = checkSelfPermission(Manifest.permission.READ_CALENDAR) == android.content.pm.PackageManager.PERMISSION_GRANTED &&
            checkSelfPermission(Manifest.permission.WRITE_CALENDAR) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!hasPermission) {
            calendarPermission.launch(
                arrayOf(
                    Manifest.permission.READ_CALENDAR,
                    Manifest.permission.WRITE_CALENDAR
                )
            )
        }
        return hasPermission
    }
}

private val AppBackground = Color(0xFFF4F7FB)
private val CardSurface = Color(0xFFFFFFFF)
private val Ink = Color(0xFF102033)
private val MutedInk = Color(0xFF5D6B82)
private val SubtleInk = Color(0xFF8993A5)
private val Line = Color(0xFFE4EAF2)
private val ShiftBlue = Color(0xFF1D4E89)
private val ShiftGreen = Color(0xFF168A6A)
private val ShiftPurple = Color(0xFF6C4AB6)
private val ShiftAmber = Color(0xFFF2A93B)
private val MonetMist = Color(0xFFEAF6F2)
private val MonetBlue = Color(0xFFCFE6F4)
private val MonetLilac = Color(0xFFE8DDF6)
private val MonetGold = Color(0xFFEED28A)

private enum class AppTab(val label: String, val icon: ImageVector) {
    REMINDER("提醒", Icons.Filled.Notifications),
    ALARM("闹钟", Icons.Filled.Alarm),
    CALENDAR("日历", Icons.Filled.DateRange)
}

private data class AlarmDraft(
    val id: String,
    val title: String,
    val timeText: String,
    val removable: Boolean
)

@Composable
fun ShiftReminderApp(
    store: ShiftStore,
    onReschedule: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onSetSystemAlarm: (LocalTime, String) -> Unit,
    onSyncCalendarMonth: (List<ShiftEntry>, YearMonth) -> String,
    onDeleteCalendarMonth: (YearMonth) -> String
) {
    var selectedTab by remember { mutableStateOf(AppTab.REMINDER) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var visibleMonth by remember { mutableStateOf(YearMonth.now()) }
    var selectedDate by remember { mutableStateOf(LocalDate.now()) }
    val scheduler = remember(refreshKey) { store.scheduler() }
    val entries = remember(refreshKey, visibleMonth) {
        scheduler.range(visibleMonth.atDay(1), visibleMonth.lengthOfMonth())
    }
    val selectedEntry = scheduler.shiftFor(selectedDate)

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .background(AppBackground),
        color = AppBackground
    ) {
        Box(Modifier.fillMaxSize()) {
            when (selectedTab) {
                AppTab.REMINDER -> ReminderPage(
                    scheduler = scheduler,
                    entries = entries,
                    visibleMonth = visibleMonth,
                    selectedDate = selectedDate,
                    selectedEntry = selectedEntry,
                    onPreviousMonth = {
                        visibleMonth = visibleMonth.minusMonths(1)
                        selectedDate = visibleMonth.atDay(1)
                    },
                    onNextMonth = {
                        visibleMonth = visibleMonth.plusMonths(1)
                        selectedDate = visibleMonth.atDay(1)
                    },
                    onThisMonth = {
                        visibleMonth = YearMonth.now()
                        selectedDate = LocalDate.now()
                    },
                    onSelectDate = { selectedDate = it },
                    onOpenExactAlarmSettings = onOpenExactAlarmSettings,
                    onShiftSelected = {
                        store.setOverride(selectedDate, it)
                        onReschedule()
                        refreshKey++
                    }
                )
                AppTab.ALARM -> AlarmPage(
                    store = store,
                    entry = selectedEntry,
                    onSetSystemAlarm = onSetSystemAlarm
                )
                AppTab.CALENDAR -> CalendarPage(
                    entries = entries,
                    visibleMonth = visibleMonth,
                    onSyncCalendarMonth = onSyncCalendarMonth,
                    onDeleteCalendarMonth = onDeleteCalendarMonth
                )
            }

            BottomDock(
                selectedTab = selectedTab,
                onSelectTab = { selectedTab = it },
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }
}

@Composable
private fun ReminderPage(
    scheduler: ShiftScheduler,
    entries: List<ShiftEntry>,
    visibleMonth: YearMonth,
    selectedDate: LocalDate,
    selectedEntry: ShiftEntry,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onThisMonth: () -> Unit,
    onSelectDate: (LocalDate) -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onShiftSelected: (ShiftType) -> Unit
) {
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.statusBarsPadding(),
            contentPadding = PaddingValues(start = 18.dp, top = 18.dp, end = 18.dp, bottom = 260.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                HeaderCard(
                    today = scheduler.shiftFor(LocalDate.now()),
                    tomorrow = scheduler.shiftFor(LocalDate.now().plusDays(1)),
                    visibleMonth = visibleMonth,
                    onPreviousMonth = onPreviousMonth,
                    onNextMonth = onNextMonth,
                    onThisMonth = onThisMonth,
                    onOpenExactAlarmSettings = onOpenExactAlarmSettings
                )
            }
            item {
                MonthSummary(entries)
            }
            item {
                Text(
                    text = "${visibleMonth.year}年${visibleMonth.monthValue}月排班",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Ink
                )
            }
            items(entries) { entry ->
                ShiftRow(
                    entry = entry,
                    selected = entry.date == selectedDate,
                    onClick = { onSelectDate(entry.date) }
                )
            }
        }

        ShiftEditor(
            entry = selectedEntry,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(start = 18.dp, end = 18.dp, bottom = 78.dp),
            onShiftSelected = onShiftSelected
        )
    }
}

@Composable
private fun AlarmPage(
    store: ShiftStore,
    entry: ShiftEntry,
    onSetSystemAlarm: (LocalTime, String) -> Unit
) {
    val defaultWakeTime = defaultWakeAlarmTime(entry)
    val defaultPunchTime = defaultPunchAlarmTime(entry)
    val initialWakeText = defaultWakeTime?.let { store.wakeAlarmTime(entry.type, it).format(timeFormatter) }.orEmpty()
    val initialPunchText = defaultPunchTime?.let { store.punchAlarmTime(entry.type, it).format(timeFormatter) }.orEmpty()
    var wakeInput by remember(entry.type) { mutableStateOf(initialWakeText) }
    var punchInput by remember(entry.type) { mutableStateOf(initialPunchText) }
    var customDrafts by remember(entry.type) {
        mutableStateOf(
            store.customAlarmItems(entry.type).map {
                AlarmDraft(it.id, it.title, it.time.format(timeFormatter), true)
            }
        )
    }
    val hasShift = entry.type != ShiftType.REST

    fun persistCustom(next: List<AlarmDraft>) {
        val validCustomItems = next.mapNotNull { draft ->
            val parsed = parseTimeInput(draft.timeText)
            if (parsed != null && draft.title.isNotBlank()) AlarmItem(draft.id, draft.title, parsed) else null
        }
        store.setCustomAlarmItems(entry.type, validCustomItems)
    }

    LazyColumn(
        modifier = Modifier.statusBarsPadding(),
        contentPadding = PaddingValues(start = 18.dp, top = 18.dp, end = 18.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            AlarmHeaderCard(
                entry = entry,
                onAdd = {
                    val next = customDrafts + AlarmDraft(
                        id = "custom_${System.currentTimeMillis()}",
                        title = "自定义闹钟",
                        timeText = "08:00",
                        removable = true
                    )
                    customDrafts = next
                    persistCustom(next)
                }
            )
        }
        item {
            EditableAlarmCard(
                title = "起床闹钟",
                input = wakeInput,
                enabled = hasShift,
                removable = false,
                color = ShiftBlue,
                onTitleChange = {},
                onInputChange = {
                    wakeInput = it
                    parseTimeInput(it)?.let { parsed -> store.setWakeAlarmTime(entry.type, parsed) }
                },
                onAddSystemAlarm = {
                    parseTimeInput(wakeInput)?.let { onSetSystemAlarm(it, "${entry.type.label} 起床闹钟") }
                }
            )
        }
        item {
            EditableAlarmCard(
                title = "打卡闹钟",
                input = punchInput,
                enabled = hasShift,
                removable = false,
                color = ShiftGreen,
                onTitleChange = {},
                onInputChange = {
                    punchInput = it
                    parseTimeInput(it)?.let { parsed -> store.setPunchAlarmTime(entry.type, parsed) }
                },
                onAddSystemAlarm = {
                    parseTimeInput(punchInput)?.let { onSetSystemAlarm(it, "${entry.type.label} 打卡闹钟") }
                }
            )
        }
        items(customDrafts) { draft ->
            EditableAlarmCard(
                title = draft.title,
                input = draft.timeText,
                enabled = hasShift,
                removable = true,
                color = ShiftPurple,
                onTitleChange = { nextTitle ->
                    val next = customDrafts.map {
                        if (it.id == draft.id) it.copy(title = nextTitle) else it
                    }
                    customDrafts = next
                    persistCustom(next)
                },
                onInputChange = { nextTime ->
                    val next = customDrafts.map {
                        if (it.id == draft.id) it.copy(timeText = nextTime) else it
                    }
                    customDrafts = next
                    persistCustom(next)
                },
                onAddSystemAlarm = {
                    parseTimeInput(draft.timeText)?.let { onSetSystemAlarm(it, draft.title.ifBlank { "倒班闹钟" }) }
                },
                onRemove = {
                    val next = customDrafts.filterNot { it.id == draft.id }
                    customDrafts = next
                    persistCustom(next)
                }
            )
        }
    }
}

@Composable
private fun AlarmHeaderCard(
    entry: ShiftEntry,
    onAdd: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = CardSurface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        border = BorderStroke(1.dp, Line)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "本班闹钟组",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = Ink
            )
            Text(
                text = "匹配：${entry.date.format(dateFormatter)} ${entry.type.label} ${entry.type.timeText()}",
                color = MutedInk
            )
            Text(
                text = "只保留添加系统闹钟入口，不再使用 App 内部闹钟提醒。",
                color = SubtleInk
            )
            Button(
                modifier = Modifier.fillMaxWidth(),
                onClick = onAdd,
                enabled = entry.type != ShiftType.REST,
                colors = ButtonDefaults.buttonColors(containerColor = ShiftBlue)
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text("添加")
            }
        }
    }
}

@Composable
private fun EditableAlarmCard(
    title: String,
    input: String,
    enabled: Boolean,
    removable: Boolean,
    color: Color,
    onTitleChange: (String) -> Unit,
    onInputChange: (String) -> Unit,
    onAddSystemAlarm: () -> Unit,
    onRemove: () -> Unit = {}
) {
    val parsedTime = parseTimeInput(input)
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = CardSurface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        border = BorderStroke(1.dp, Line)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    if (removable) {
                        OutlinedTextField(
                            value = title,
                            onValueChange = onTitleChange,
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("闹钟名称") },
                            singleLine = true
                        )
                    } else {
                        Text(
                            text = title,
                            color = Ink,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                }
                Text(
                    text = parsedTime?.format(timeFormatter) ?: "--:--",
                    color = if (enabled) color else SubtleInk,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.headlineSmall
                )
            }
            OutlinedTextField(
                value = input,
                onValueChange = onInputChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("时间 HH:mm") },
                singleLine = true,
                isError = input.isNotBlank() && parsedTime == null
            )
            Button(
                modifier = Modifier.fillMaxWidth(),
                onClick = onAddSystemAlarm,
                enabled = parsedTime != null,
                colors = ButtonDefaults.buttonColors(containerColor = color),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Icon(Icons.Filled.Alarm, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text("添加系统闹钟")
            }
            if (removable) {
                OutlinedButton(
                    onClick = onRemove,
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, Line)
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("删除")
                }
            }
        }
    }
}

@Composable
private fun CalendarPage(
    entries: List<ShiftEntry>,
    visibleMonth: YearMonth,
    onSyncCalendarMonth: (List<ShiftEntry>, YearMonth) -> String,
    onDeleteCalendarMonth: (YearMonth) -> String
) {
    var status by remember { mutableStateOf("尚未同步") }
    val workDays = entries.count { it.type != ShiftType.REST }

    LazyColumn(
        modifier = Modifier.statusBarsPadding(),
        contentPadding = PaddingValues(start = 18.dp, top = 18.dp, end = 18.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = CardSurface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                border = BorderStroke(1.dp, Line)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "系统日历同步",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = Ink
                    )
                    Text(
                        text = "${visibleMonth.year}年${visibleMonth.monthValue}月：${workDays} 个上班日程",
                        color = MutedInk
                    )
                    Text(
                        text = "同步后会写入系统日历，并添加上班前 12 小时提醒。",
                        color = SubtleInk
                    )
                    Text(
                        text = "状态：$status",
                        color = ShiftGreen,
                        fontWeight = FontWeight.Bold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            modifier = Modifier.weight(1f),
                            onClick = { status = onSyncCalendarMonth(entries, visibleMonth) },
                            enabled = workDays > 0,
                            colors = ButtonDefaults.buttonColors(containerColor = ShiftGreen)
                        ) {
                            Icon(Icons.Filled.DateRange, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(8.dp))
                            Text("同步本月")
                        }
                        OutlinedButton(
                            modifier = Modifier.weight(1f),
                            onClick = { status = onDeleteCalendarMonth(visibleMonth) },
                            border = BorderStroke(1.dp, Line)
                        ) {
                            Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(8.dp))
                            Text("删除本月")
                        }
                    }
                }
            }
        }
        items(entries.filter { it.type != ShiftType.REST }) { entry ->
            ShiftRow(
                entry = entry,
                selected = false,
                onClick = {}
            )
        }
    }
}

@Composable
private fun BottomDock(
    selectedTab: AppTab,
    onSelectTab: (AppTab) -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .navigationBarsPadding(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = CardSurface),
        elevation = CardDefaults.cardElevation(defaultElevation = 12.dp),
        border = BorderStroke(1.dp, Line)
    ) {
        NavigationBar(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 74.dp)
                .padding(horizontal = 6.dp),
            containerColor = CardSurface,
            tonalElevation = 0.dp
        ) {
            AppTab.entries.forEach { tab ->
                val selected = selectedTab == tab
                NavigationBarItem(
                    selected = selected,
                    onClick = { onSelectTab(tab) },
                    icon = {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tab.label,
                            modifier = Modifier.size(22.dp)
                        )
                    },
                    label = { Text(tab.label, fontWeight = FontWeight.Bold) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = Color.White,
                        selectedTextColor = ShiftBlue,
                        indicatorColor = ShiftBlue,
                        unselectedIconColor = SubtleInk,
                        unselectedTextColor = MutedInk
                    ),
                    alwaysShowLabel = true
                )
            }
        }
    }
}

@Composable
private fun HeaderCard(
    today: ShiftEntry,
    tomorrow: ShiftEntry,
    visibleMonth: YearMonth,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onThisMonth: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MonetMist),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        border = BorderStroke(1.dp, Color(0xFFCDE2DC))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "倒班提醒",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = Ink
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ShiftStatusChip(
                    modifier = Modifier.weight(1f),
                    label = "今日",
                    value = "${today.type.label} ${today.type.timeText()}",
                    color = shiftColor(today.type),
                    surface = MonetBlue
                )
                ShiftStatusChip(
                    modifier = Modifier.weight(1f),
                    label = "明日",
                    value = "${tomorrow.type.label} ${tomorrow.type.timeText()}",
                    color = shiftColor(tomorrow.type),
                    surface = MonetLilac
                )
            }
            Text(
                text = "所有上班班次提前 12 小时提醒，可同步到系统日历。",
                color = MutedInk
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    modifier = Modifier.width(56.dp),
                    onClick = onPreviousMonth,
                    border = BorderStroke(1.dp, Color(0xFFB9D4CE)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = ShiftBlue),
                    contentPadding = PaddingValues(vertical = 12.dp)
                ) {
                    Icon(Icons.Filled.ChevronLeft, contentDescription = "上月")
                }
                Button(
                    modifier = Modifier.weight(1f),
                    onClick = onThisMonth,
                    colors = ButtonDefaults.buttonColors(containerColor = MonetGold, contentColor = Ink)
                ) {
                    Text("${visibleMonth.year}年${visibleMonth.monthValue}月")
                }
                OutlinedButton(
                    modifier = Modifier.width(56.dp),
                    onClick = onNextMonth,
                    border = BorderStroke(1.dp, Color(0xFFB9D4CE)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = ShiftBlue),
                    contentPadding = PaddingValues(vertical = 12.dp)
                ) {
                    Icon(Icons.Filled.ChevronRight, contentDescription = "下月")
                }
            }
            OutlinedButton(
                onClick = onOpenExactAlarmSettings,
                border = BorderStroke(1.dp, Color(0xFFB9D4CE)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = ShiftBlue)
            ) {
                Text("允许精确提醒")
            }
        }
    }
}

@Composable
private fun ShiftStatusChip(
    label: String,
    value: String,
    color: Color,
    surface: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(surface, RoundedCornerShape(16.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(label, color = MutedInk, style = MaterialTheme.typography.bodySmall)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(color, CircleShape)
            )
            Spacer(Modifier.size(8.dp))
            Text(value, color = Ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun MonthSummary(entries: List<ShiftEntry>) {
    val totalHours = entries.fold(0) { total, entry ->
        total + when (entry.type) {
            ShiftType.DAY, ShiftType.NIGHT -> 12
            ShiftType.ADMIN -> 8
            ShiftType.REST -> 0
        }
    }
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = CardSurface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        border = BorderStroke(1.dp, Line)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "月度概览",
                color = Ink,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleMedium
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SummaryItem("白班", entries.count { it.type == ShiftType.DAY }, ShiftType.DAY, Modifier.weight(1f))
                SummaryItem("夜班", entries.count { it.type == ShiftType.NIGHT }, ShiftType.NIGHT, Modifier.weight(1f))
                SummaryItem("行政", entries.count { it.type == ShiftType.ADMIN }, ShiftType.ADMIN, Modifier.weight(1f))
                SummaryItem("休息", entries.count { it.type == ShiftType.REST }, ShiftType.REST, Modifier.weight(1f))
            }
            Text(
                text = "本月工时：${totalHours}小时",
                color = Ink,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleMedium
            )
        }
    }
}

@Composable
private fun SummaryItem(label: String, count: Int, type: ShiftType, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .background(shiftSoftColor(type), RoundedCornerShape(14.dp))
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(label, color = MutedInk, style = MaterialTheme.typography.bodySmall)
        Text(
            text = "${count}天",
            color = shiftColor(type),
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.titleMedium
        )
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun ShiftEditor(
    entry: ShiftEntry,
    modifier: Modifier = Modifier,
    onShiftSelected: (ShiftType) -> Unit
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = CardSurface),
        elevation = CardDefaults.cardElevation(defaultElevation = 10.dp),
        border = BorderStroke(1.dp, Line)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "选择班次：${entry.date.format(dateFormatter)} ${entry.type.label}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = Ink
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ShiftType.entries.forEach { type ->
                    val selected = type == entry.type
                    Button(
                        onClick = { onShiftSelected(type) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (selected) shiftColor(type) else shiftSoftColor(type),
                            contentColor = if (selected) Color.White else shiftColor(type)
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        Text(type.label, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun ShiftRow(
    entry: ShiftEntry,
    selected: Boolean,
    onClick: () -> Unit
) {
    val reminder = entry.reminderAt
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) shiftSoftColor(entry.type) else CardSurface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = if (selected) 3.dp else 1.dp),
        border = BorderStroke(1.dp, if (selected) shiftColor(entry.type) else Line)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .background(shiftColor(entry.type), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(entry.type.shortLabel, color = Color.White, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.size(12.dp))
                Column {
                    Text(entry.date.format(dateFormatter), fontWeight = FontWeight.Bold, color = Ink)
                    Text(entry.type.timeText(), color = MutedInk)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(entry.type.label, color = shiftColor(entry.type), fontWeight = FontWeight.Bold)
                if (reminder != null) {
                    Text("提醒 ${reminder.toLocalTime().format(timeFormatter)}", color = MutedInk)
                }
            }
        }
    }
}

private fun defaultWakeAlarmTime(entry: ShiftEntry): LocalTime? {
    val startsAt = entry.startsAt ?: return null
    val minutesBefore = if (entry.type == ShiftType.NIGHT) 120L else 90L
    return startsAt.minusMinutes(minutesBefore).toLocalTime()
}

private fun defaultPunchAlarmTime(entry: ShiftEntry): LocalTime? {
    val startsAt = entry.startsAt ?: return null
    return startsAt.minusMinutes(10).toLocalTime()
}

private fun parseTimeInput(input: String): LocalTime? {
    val parts = input.trim().split(":")
    if (parts.size != 2) return null
    val hour = parts[0].toIntOrNull() ?: return null
    val minute = parts[1].toIntOrNull() ?: return null
    if (hour !in 0..23 || minute !in 0..59) return null
    return LocalTime.of(hour, minute)
}

private fun shiftColor(type: ShiftType): Color {
    return when (type) {
        ShiftType.DAY -> ShiftBlue
        ShiftType.NIGHT -> ShiftPurple
        ShiftType.ADMIN -> ShiftGreen
        ShiftType.REST -> SubtleInk
    }
}

private fun shiftSoftColor(type: ShiftType): Color {
    return when (type) {
        ShiftType.DAY -> Color(0xFFEAF3FF)
        ShiftType.NIGHT -> Color(0xFFF0EAFE)
        ShiftType.ADMIN -> Color(0xFFE8F6F0)
        ShiftType.REST -> Color(0xFFF0F3F7)
    }
}
