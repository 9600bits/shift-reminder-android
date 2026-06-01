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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth

class MainActivity : ComponentActivity() {
    private lateinit var store: ShiftStore
    private val notificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        ReminderScheduler(this).scheduleNextThirtyDays()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = ShiftStore(this)
        requestNotificationPermission()
        ReminderScheduler(this).scheduleNextThirtyDays()

        setContent {
            MaterialTheme {
                ShiftReminderApp(
                    store = store,
                    onReschedule = { ReminderScheduler(this).scheduleNextThirtyDays() },
                    onOpenExactAlarmSettings = { openExactAlarmSettings() },
                    onSetSystemAlarm = { time, message -> openSystemAlarm(time, message) }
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
}

private enum class AppTab(val label: String) {
    REMINDER("提醒"),
    ALARM("闹钟")
}

private data class AlarmSuggestion(
    val title: String,
    val time: LocalDateTime?,
    val message: String
)

@Composable
fun ShiftReminderApp(
    store: ShiftStore,
    onReschedule: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onSetSystemAlarm: (LocalTime, String) -> Unit
) {
    var selectedTab by remember { mutableStateOf(AppTab.REMINDER) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var visibleMonth by remember { mutableStateOf(YearMonth.now()) }
    var selectedDate by remember { mutableStateOf(LocalDate.now()) }
    var alarmGroupEnabled by remember { mutableStateOf(store.alarmGroupEnabled()) }
    val scheduler = remember(refreshKey) { store.scheduler() }
    val entries = remember(refreshKey, visibleMonth) {
        scheduler.range(visibleMonth.atDay(1), visibleMonth.lengthOfMonth())
    }
    val selectedEntry = scheduler.shiftFor(selectedDate)

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFF7F8FA)),
        color = Color(0xFFF7F8FA)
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
                    entry = selectedEntry,
                    groupEnabled = alarmGroupEnabled,
                    onGroupEnabledChange = {
                        alarmGroupEnabled = it
                        store.setAlarmGroupEnabled(it)
                    },
                    onSetSystemAlarm = onSetSystemAlarm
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
                    color = Color(0xFF1C2530)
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
    entry: ShiftEntry,
    groupEnabled: Boolean,
    onGroupEnabledChange: (Boolean) -> Unit,
    onSetSystemAlarm: (LocalTime, String) -> Unit
) {
    val wakeAlarm = wakeAlarmFor(entry)
    val punchAlarm = punchAlarmFor(entry)

    LazyColumn(
        contentPadding = PaddingValues(start = 18.dp, top = 18.dp, end = 18.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            AlarmGroupCard(
                entry = entry,
                groupEnabled = groupEnabled,
                onGroupEnabledChange = onGroupEnabledChange
            )
        }
        item {
            AlarmCard(
                suggestion = wakeAlarm,
                enabled = groupEnabled,
                color = Color(0xFF1D4E89),
                onSetSystemAlarm = onSetSystemAlarm
            )
        }
        item {
            AlarmCard(
                suggestion = punchAlarm,
                enabled = groupEnabled,
                color = Color(0xFF168A6A),
                onSetSystemAlarm = onSetSystemAlarm
            )
        }
    }
}

@Composable
private fun AlarmGroupCard(
    entry: ShiftEntry,
    groupEnabled: Boolean,
    onGroupEnabledChange: (Boolean) -> Unit
) {
    Card(
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "本班闹钟组",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF102033)
            )
            Text(
                text = "匹配：${entry.date.format(dateFormatter)} ${entry.type.label} ${entry.type.timeText()}",
                color = Color(0xFF344054)
            )
            Text(
                text = if (groupEnabled) "状态：已开启" else "状态：已关闭",
                color = if (groupEnabled) Color(0xFF168A6A) else Color(0xFF8A94A6),
                fontWeight = FontWeight.Bold
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    modifier = Modifier.weight(1f),
                    onClick = { onGroupEnabledChange(true) },
                    enabled = !groupEnabled
                ) {
                    Text("批量开启")
                }
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    onClick = { onGroupEnabledChange(false) },
                    enabled = groupEnabled
                ) {
                    Text("批量关闭")
                }
            }
        }
    }
}

@Composable
private fun AlarmCard(
    suggestion: AlarmSuggestion,
    enabled: Boolean,
    color: Color,
    onSetSystemAlarm: (LocalTime, String) -> Unit
) {
    Card(
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = suggestion.title,
                    color = Color(0xFF1C2530),
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = suggestion.time?.let {
                        "${it.toLocalDate().format(dateFormatter)} ${it.toLocalTime().format(timeFormatter)}"
                    } ?: "休息日暂无闹钟",
                    color = if (enabled) color else Color(0xFF8A94A6),
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.headlineSmall
                )
                Text(
                    text = suggestion.message,
                    color = Color(0xFF667085)
                )
            }
            Button(
                onClick = {
                    suggestion.time?.let {
                        onSetSystemAlarm(it.toLocalTime(), suggestion.message)
                    }
                },
                enabled = enabled && suggestion.time != null,
                colors = ButtonDefaults.buttonColors(containerColor = color),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Text("手动设置")
            }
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
            .padding(horizontal = 18.dp, vertical = 12.dp)
            .navigationBarsPadding(),
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            AppTab.entries.forEach { tab ->
                val selected = selectedTab == tab
                Button(
                    modifier = Modifier.weight(1f),
                    onClick = { onSelectTab(tab) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (selected) Color(0xFF1D4E89) else Color(0xFFE9EEF5),
                        contentColor = if (selected) Color.White else Color(0xFF344054)
                    ),
                    contentPadding = PaddingValues(vertical = 12.dp)
                ) {
                    Text(tab.label, fontWeight = FontWeight.Bold)
                }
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
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "倒班提醒",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF102033)
            )
            Text(
                text = "今日：${today.type.label} ${today.type.timeText()}",
                color = Color(0xFF344054)
            )
            Text(
                text = "明日：${tomorrow.type.label} ${tomorrow.type.timeText()}",
                color = Color(0xFF344054)
            )
            Text(
                text = "所有上班班次默认提前 12 小时提醒。",
                color = Color(0xFF667085)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(onClick = onPreviousMonth) {
                    Text("上月")
                }
                Button(onClick = onThisMonth) {
                    Text("${visibleMonth.year}年${visibleMonth.monthValue}月")
                }
                OutlinedButton(onClick = onNextMonth) {
                    Text("下月")
                }
            }
            OutlinedButton(onClick = onOpenExactAlarmSettings) {
                Text("允许精确提醒")
            }
        }
    }
}

@Composable
private fun MonthSummary(entries: List<ShiftEntry>) {
    Card(
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFFEAF3FF)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            SummaryItem("白班", entries.count { it.type == ShiftType.DAY }, ShiftType.DAY)
            SummaryItem("夜班", entries.count { it.type == ShiftType.NIGHT }, ShiftType.NIGHT)
            SummaryItem("行政", entries.count { it.type == ShiftType.ADMIN }, ShiftType.ADMIN)
            SummaryItem("休息", entries.count { it.type == ShiftType.REST }, ShiftType.REST)
        }
    }
}

@Composable
private fun SummaryItem(label: String, count: Int, type: ShiftType) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = Color(0xFF667085), style = MaterialTheme.typography.bodySmall)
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
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "选择班次：${entry.date.format(dateFormatter)} ${entry.type.label}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF1C2530)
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
                            containerColor = if (selected) shiftColor(type) else Color(0xFFE9EEF5),
                            contentColor = if (selected) Color.White else Color(0xFF1C2530)
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text(type.label)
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
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) Color(0xFFEAF3FF) else Color.White
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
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
                    Text(entry.date.format(dateFormatter), fontWeight = FontWeight.Bold, color = Color(0xFF1C2530))
                    Text(entry.type.timeText(), color = Color(0xFF667085))
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(entry.type.label, color = Color(0xFF344054), fontWeight = FontWeight.Medium)
                if (reminder != null) {
                    Text("提醒 ${reminder.toLocalTime().format(timeFormatter)}", color = Color(0xFF667085))
                }
            }
        }
    }
}

private fun wakeAlarmFor(entry: ShiftEntry): AlarmSuggestion {
    val startsAt = entry.startsAt ?: return AlarmSuggestion("起床闹钟", null, "休息日不需要起床闹钟")
    val minutesBefore = if (entry.type == ShiftType.NIGHT) 120L else 90L
    val wakeAt = startsAt.minusMinutes(minutesBefore)
    return AlarmSuggestion("起床闹钟", wakeAt, "${entry.type.label} 起床")
}

private fun punchAlarmFor(entry: ShiftEntry): AlarmSuggestion {
    val startsAt = entry.startsAt ?: return AlarmSuggestion("打卡闹钟", null, "休息日不需要打卡闹钟")
    val punchAt = startsAt.minusMinutes(10)
    return AlarmSuggestion("打卡闹钟", punchAt, "${entry.type.label} 打卡")
}

private fun shiftColor(type: ShiftType): Color {
    return when (type) {
        ShiftType.DAY -> Color(0xFF1D4E89)
        ShiftType.NIGHT -> Color(0xFF6C4AB6)
        ShiftType.ADMIN -> Color(0xFF168A6A)
        ShiftType.REST -> Color(0xFF8A94A6)
    }
}
