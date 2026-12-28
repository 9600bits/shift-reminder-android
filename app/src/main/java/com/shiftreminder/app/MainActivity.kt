package com.shiftreminder.app

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.AlarmClock
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import java.time.*
import kotlinx.coroutines.*

class MainActivity : ComponentActivity() {
    var notificationsAllowed by mutableStateOf(false)
        private set

    var exactAllowed by mutableStateOf(false)
        private set

    private fun refreshPermissions() {
        val notifications = getSystemService(android.app.NotificationManager::class.java)
        notificationsAllowed =
            notifications.areNotificationsEnabled() &&
                notifications.getNotificationChannel(reminderChannelId)?.importance !=
                    android.app.NotificationManager.IMPORTANCE_NONE
        exactAllowed =
            android.os.Build.VERSION.SDK_INT < 31 ||
                getSystemService(android.app.AlarmManager::class.java).canScheduleExactAlarms()
    }

    override fun onResume() {
        super.onResume()
        refreshPermissions()
    }

    private val notification =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            refreshPermissions()
            if (!granted) message("通知未开启，可在设置中开启上班提醒")
        }
    private var pending: (() -> Unit)? = null
    private val calendar =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            if (CalendarSyncManager(this).hasCalendarPermission()) pending?.invoke()
            else message("需要日历权限才能同步")
            pending = null
        }

    fun message(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    fun calendars(action: () -> Unit) {
        if (CalendarSyncManager(this).hasCalendarPermission()) action()
        else {
            pending = action
            calendar.launch(
                arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
            )
        }
    }

    fun permissions(exact: Boolean) {
        val intent =
            if (exact && android.os.Build.VERSION.SDK_INT >= 31)
                Intent(
                    Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                    Uri.parse("package:$packageName"),
                )
            else
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        runCatching { startActivity(intent) }.onFailure { message("请到系统设置中查看应用权限") }
    }

    fun clock(time: String, name: String) {
        val t = LocalTime.parse(time)
        runCatching {
                startActivity(
                    Intent(AlarmClock.ACTION_SET_ALARM)
                        .putExtra(AlarmClock.EXTRA_HOUR, t.hour)
                        .putExtra(AlarmClock.EXTRA_MINUTES, t.minute)
                        .putExtra(AlarmClock.EXTRA_MESSAGE, name)
                )
            }
            .onFailure { message("无法打开系统闹钟") }
    }

    fun requestNotifications() {
        if (
            android.os.Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                    android.content.pm.PackageManager.PERMISSION_GRANTED
        )
            notification.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val scope = rememberCoroutineScope()
            var planner by remember { mutableStateOf<Planner?>(null) }
            var failed by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                val library =
                    runCatching {
                            withContext(Dispatchers.IO) { ShiftStore(applicationContext).load() }
                        }
                        .getOrElse {
                            failed = true
                            return@LaunchedEffect
                        }
                planner = Planner(this@MainActivity, scope, library)
                withContext(Dispatchers.IO) {
                    ReminderScheduler(applicationContext).scheduleNextThirtyDays()
                }
            }
            planner?.let { PlannerApp(it) }
                ?: Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (failed) Text("班表暂时无法读取，请重试。原数据已保留。") else CircularProgressIndicator()
                }
        }
    }
}

enum class Tab(val title: String, val icon: ImageVector) {
    HOME("排班", Icons.Outlined.CalendarMonth),
    TRADES("换班", Icons.Outlined.SwapHoriz),
    ALARM("闹钟", Icons.Outlined.Alarm),
    SETTINGS("设置", Icons.Outlined.Settings),
}

enum class Popup {
    BOARDS,
    TEMPLATES,
    EDIT,
    STATS,
    DATE,
    TRADE,
    CALENDAR,
    DUTIES,
    PAY,
    COMPARE,
    FILES,
    IMAGE,
    SCAN,
}

class Planner(val activity: MainActivity, val scope: CoroutineScope, start: Library) {
    val store = ShiftStore(activity.applicationContext)
    val repo = HolidayRepository(activity.applicationContext)
    private val prefs = activity.getSharedPreferences("appearance", 0)
    var lunar by mutableStateOf(prefs.getBoolean("lunar", true))
        private set

    fun showLunar(value: Boolean) {
        lunar = value
        prefs.edit().putBoolean("lunar", value).apply()
    }

    var theme by mutableIntStateOf(prefs.getInt("mode", 0))

    fun theme(value: Int) {
        theme = value
        prefs.edit().putInt("mode", value).apply()
    }

    var library by mutableStateOf(start)
    val board
        get() = library.current

    var now by mutableStateOf(LocalDateTime.now())
    val today
        get() = now.toLocalDate()

    var month by mutableStateOf(YearMonth.from(today))
    var days by mutableStateOf<Map<LocalDate, HolidayInfo>>(emptyMap())
    val scheduler by derivedStateOf { ShiftScheduler(board, days) }
    var tab by mutableStateOf(Tab.HOME)
    var popup by mutableStateOf<Popup?>(null)
    // The highlighted calendar date is independent of editor drafts and today's countdown.
    var calendarDay by mutableStateOf<LocalDate?>(null)
    var day by mutableStateOf(today)
    var draft by mutableStateOf(if (start.needsSetup) null else start.current)
    var settlement by mutableStateOf<Trade?>(null)
    var refreshing by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var update by mutableStateOf<List<YearMonth>>(emptyList())

    fun refreshClock(time: LocalDateTime = LocalDateTime.now()) {
        val before = today
        now = time
        if (before != today && popup == null && (calendarDay == null || calendarDay == before)) {
            if (day == before) day = today
            if (month == YearMonth.from(before)) {
                month = YearMonth.from(today)
                calendarDay = null
            }
        }
    }

    fun close() {
        popup = null
    }

    fun message(s: String) = activity.message(s)

    var creating = false
        private set

    fun newSchedule(template: Template) {
        val b = template.create(today)
        edit(if (template == Template.HYBRID) b else b.withReminder(60))
        creating = true
    }

    var draftMonth: YearMonth? = null
        private set

    fun editScan(b: Board, month: YearMonth) {
        edit(b)
        draftMonth = month
        creating = true
    }

    fun edit(b: Board) {
        draftMonth = null
        creating = false
        draft = b
        popup = Popup.EDIT
    }

    fun swap(date: LocalDate, trade: Trade? = null) {
        day = date
        settlement = trade
        popup = Popup.TRADE
    }

    fun refresh(year: Int) {
        if (refreshing) return
        refreshing = true
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { repo.refreshYear(year) } }
                .onSuccess { result ->
                    val old = if (library.needsSetup) null else scheduler
                    days = days.filterKeys { it.year != year } + result.holidays
                    message(result.message)
                    if (old != null) recalc(old)
                }
                .onFailure { message("更新失败，保留本地数据") }
            refreshing = false
        }
    }

    private suspend fun recalc(old: ShiftScheduler) {
        val current = scheduler
        val refs = store.calendarEventRefs()
        val months =
            refs.filter { !it.date.isBefore(today) }.map { YearMonth.from(it.date) }.distinct()
        update =
            months.filter { m ->
                current.month(m).any { e ->
                    val previous = old.shiftFor(e.date)
                    !e.date.isBefore(today) &&
                        (old.board.id != current.board.id || !e.sameScheduleAs(previous))
                }
            }
        withContext(Dispatchers.IO) {
            ReminderScheduler(activity.applicationContext)
                .scheduleNextThirtyDays(true, previous = old)
        }
    }

    fun save(next: Library, dismiss: Boolean = true, onSaved: () -> Unit = {}) {
        if (busy) {
            message("上一次操作尚未完成，请稍后重试")
            return
        }
        val validateCurrent = library.needsSetup || next.current != board
        val expected = library
        val old = if (library.needsSetup) null else scheduler
        busy = true
        scope.launch {
            try {
                if (validateCurrent) {
                    val known = days
                    val extras =
                        withContext(Dispatchers.IO) {
                            val missing =
                                next.current.exceptionYears() - known.keys.map { it.year }.toSet()
                            missing
                                .flatMap { repo.cachedYear(it).entries }
                                .associate { it.toPair() }
                        }
                    if (extras.isNotEmpty()) days = extras + days
                    val problem =
                        next.current.validate() ?: ShiftScheduler(next.current, days).conflict()
                    if (problem != null) {
                        message(problem)
                        return@launch
                    }
                }
                val saved = withContext(Dispatchers.IO) { store.saveIfCurrent(expected, next) }
                if (!saved) {
                    message("其他窗口已更新班表，本次未保存。已重新加载最新班表。")
                    activity.recreate()
                    return@launch
                }
                library = next
                onSaved()
                if (dismiss) close()
                if (old?.board?.id != board.id && board.duties.any { !it.off && it.advance >= 0 })
                    activity.requestNotifications()
                if (old == null) {
                    withContext(Dispatchers.IO) {
                        ReminderScheduler(activity.applicationContext).scheduleNextThirtyDays(true)
                    }
                } else if (next.current != old.board) recalc(old)
            } catch (e: Exception) {
                message(if (library == next) "已保存，请检查提醒权限" else "保存失败，请重试")
            } finally {
                busy = false
            }
        }
    }

    fun sync(months: List<YearMonth>, delete: Boolean = false, future: Boolean = false) {
        if (busy) return
        activity.calendars {
            busy = true
            scope.launch {
                val b = board
                try {
                    val result =
                        withContext(Dispatchers.IO) {
                            val manager = CalendarSyncManager(activity)
                            months.map { m ->
                                val entries = ShiftScheduler(b, repo.cachedYear(m.year)).month(m)
                                if (delete) manager.deleteMonth(m)
                                else manager.syncMonth(entries, m, future)
                            }
                        }
                    message(
                        result.firstOrNull { !it.success }?.message
                            ?: if (result.size == 1) result.first().message
                            else "已同步 ${result.size} 个月"
                    )
                } catch (e: Exception) {
                    message("日历同步未完成，请检查权限后重试")
                } finally {
                    busy = false
                }
            }
        }
    }
}

@Composable
fun PlannerApp(p: Planner) {
    val night =
        when (p.theme) {
            1 -> false
            2 -> true
            else -> isSystemInDarkTheme()
        }
    val window = p.activity.window
    SideEffect {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !night
            isAppearanceLightNavigationBars = !night
        }
    }
    DisposableEffect(p) {
        // Sleep pauses the delay clock. Refresh immediately when the user returns.
        var paused = false
        val lifecycle = p.activity.lifecycle
        val observer =
            androidx.lifecycle.LifecycleEventObserver { _, event ->
                if (event == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) paused = true
                if (paused && event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                    p.refreshClock()
                    paused = false
                }
            }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(p) {
        while (true) {
            delay(1000L * (60 - LocalTime.now().second))
            p.refreshClock()
        }
    }
    val exceptionYears =
        remember(p.library, p.draft, p.popup) {
            val active = if (p.library.needsSetup) emptySet() else p.board.exceptionYears()
            if (p.popup == Popup.EDIT) active + p.draft?.exceptionYears().orEmpty() else active
        }
    LaunchedEffect(p.month.year, p.today.year, p.day.year, p.library.needsSetup, exceptionYears) {
        val years =
            setOf(
                p.month.year,
                p.today.year,
                p.today.year + 1,
                p.today.year - 1,
                p.day.year,
                p.day.year - 1,
                p.day.year + 1,
            ) + exceptionYears
        val dates =
            withContext(Dispatchers.IO) {
                years.flatMap { p.repo.cachedYear(it).entries }.associate { it.toPair() }
            }
        p.days = dates + p.days
        if (!p.library.needsSetup && dates.keys.none { it.year == p.month.year })
            p.refresh(p.month.year)
    }
    MaterialTheme(colorScheme = if (night) dark else light, typography = miTypography) {
        if (p.library.needsSetup) {
            FirstSchedule(p)
            if (p.popup == Popup.EDIT) BoardEditor(p)
            if (p.popup == Popup.FILES) FileSheet(p)
            if (p.popup == Popup.SCAN) ScanSheet(p)
            return@MaterialTheme
        }
        Scaffold(
            containerColor = palette.background,
            bottomBar = {
                NavigationBar(containerColor = palette.surface, tonalElevation = 0.dp) {
                    Tab.entries.forEach { t ->
                        NavigationBarItem(
                            p.tab == t,
                            { p.tab = t },
                            icon = { Icon(t.icon, null) },
                            label = { Text(t.title) },
                            colors =
                                NavigationBarItemDefaults.colors(
                                    selectedIconColor = palette.primary,
                                    selectedTextColor = palette.primary,
                                    indicatorColor = palette.primaryContainer,
                                    unselectedIconColor = muted,
                                    unselectedTextColor = muted,
                                ),
                        )
                    }
                }
            },
        ) { inset ->
            Box(Modifier.padding(inset)) {
                TabTransition(p.tab) { tab ->
                    when (tab) {
                        Tab.HOME -> Home(p)
                        Tab.TRADES -> Trades(p)
                        Tab.ALARM -> Alarms(p)
                        Tab.SETTINGS -> SettingsPage(p)
                    }
                }
                if (p.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        when (p.popup) {
            Popup.PAY -> PaySheet(p)
            Popup.COMPARE -> Comparison(p)
            Popup.FILES -> FileSheet(p)
            Popup.IMAGE -> ImageSheet(p)
            Popup.SCAN -> ScanSheet(p)
            Popup.STATS -> Stats(p)
            Popup.DATE -> DaySheet(p)
            Popup.TRADE -> TradeSheet(p)
            Popup.BOARDS -> Boards(p)
            Popup.TEMPLATES -> Templates(p)
            Popup.EDIT -> BoardEditor(p)
            Popup.CALENDAR -> CalendarSheet(p)
            Popup.DUTIES -> Duties(p)
            null -> Unit
        }
        if (p.update.isNotEmpty() && !p.busy)
            Confirm(
                "更新系统日历？",
                "涉及 ${p.update.joinToString()}。仅替换本应用同步的未来日程。取消后，旧日程仍可能提醒。系统闹钟请另行检查。",
                { p.update = emptyList() },
            ) {
                val list = p.update
                p.update = emptyList()
                p.sync(list, future = true)
            }
    }
}
