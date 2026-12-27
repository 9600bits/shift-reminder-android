package com.shiftreminder.app

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider
import java.time.*

val light =
    lightColorScheme(
        primary = Color(0xFF245DE3),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFE8EFFF),
        onPrimaryContainer = Color(0xFF1746AD),
        background = Color(0xFFF5F7FB),
        surface = Color.White,
        onBackground = Color(0xFF101B33),
        onSurface = Color(0xFF101B33),
        onSurfaceVariant = Color(0xFF54647B),
        outlineVariant = Color(0xFFE5EAF3),
        outline = Color(0xFF74829B),
        surfaceContainer = Color(0xFFF0F4FA),
        secondaryContainer = Color(0xFFE8EFFF),
        onSecondaryContainer = Color(0xFF184AB2),
    )
val dark =
    darkColorScheme(
        primary = Color(0xFF9AB9FF),
        onPrimary = Color(0xFF09255B),
        primaryContainer = Color(0xFF203864),
        onPrimaryContainer = Color(0xFFCCDCFF),
        background = Color(0xFF0F141E),
        surface = Color(0xFF192130),
        onBackground = Color(0xFFE9EFFA),
        onSurface = Color(0xFFE9EFFA),
        onSurfaceVariant = Color(0xFFB5C1D5),
        outlineVariant = Color(0xFF2D394D),
        surfaceContainer = Color(0xFF242F43),
        secondaryContainer = Color(0xFF203864),
        onSecondaryContainer = Color(0xFFD5E2FF),
    )
val palette
    @Composable get() = MaterialTheme.colorScheme
val muted
    @Composable get() = palette.onSurfaceVariant

@Composable
fun ink(index: Int): Color {
    val colors =
        if (palette.surface.luminance() > .5f)
            listOf(
                0xFF205BCE,
                0xFF7344CB,
                0xFF087859,
                0xFF9D5700,
                0xFF006E89,
                0xFFB43A64,
                0xFF535F76,
            )
        else
            listOf(
                0xFFA4C2FF,
                0xFFC9ADFF,
                0xFF6FE2B9,
                0xFFFFCD83,
                0xFF70DBF7,
                0xFFFFABC9,
                0xFFCCD6E6,
            )
    return Color(colors[index])
}

@Composable
fun Sheet(
    title: String,
    close: () -> Unit,
    footer: (@Composable () -> Unit)? = null,
    body: @Composable ColumnScope.() -> Unit,
) {
    val dismiss by rememberUpdatedState(close)
    val hostBars = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    androidx.compose.ui.window.Dialog(
        onDismissRequest = close,
        properties =
            androidx.compose.ui.window.DialogProperties(
                usePlatformDefaultWidth = true,
                decorFitsSystemWindows = false,
            ),
    ) {
        // Compose 1.7's custom-width dialog measures against display height even if
        // the window is shorter. Use the window's actual constraints instead.
        val window = (LocalView.current.parent as DialogWindowProvider).window
        SideEffect {
            if (window.attributes.width != MATCH_PARENT || window.attributes.height != MATCH_PARENT)
                window.setLayout(MATCH_PARENT, MATCH_PARENT)
        }
        Box(Modifier.fillMaxSize()) {
            Spacer(
                Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { dismiss() } }
            )
            // Read the dialog window's insets. The activity's scaffold is in a separate window.
            val protected =
                WindowInsets.safeDrawing.union(WindowInsets.mandatorySystemGestures).union(hostBars)
            SheetFrame(title, close, footer, protected, body)
        }
    }
}

@Composable
internal fun SheetFrame(
    title: String,
    close: () -> Unit,
    footer: (@Composable () -> Unit)?,
    insets: WindowInsets,
    body: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(
        Modifier.fillMaxSize()
            .windowInsetsPadding(insets)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        val short = maxHeight < 280.dp
        val inset = if (short) 8.dp else 16.dp
        Surface(
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier.widthIn(max = 500.dp).fillMaxWidth().dialogEntrance(),
        ) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = inset)) {
                // Only the form scrolls. With a landscape keyboard the header moves into the
                // scroll area so that it cannot push the primary action out of the window.
                val header: @Composable () -> Unit = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            title,
                            modifier = Modifier.weight(1f),
                            fontWeight = FontWeight.Bold,
                            fontSize = 20.sp,
                        )
                        IconButton(close) { Icon(Icons.Outlined.Close, "关闭") }
                    }
                }
                if (!short) header()
                val scroll = key(title) { rememberScrollState() }
                Column(
                    Modifier.weight(1f, fill = false)
                        .fillMaxWidth()
                        .testTag("sheet-body")
                        .verticalScroll(scroll)
                        .padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (short) header()
                    body()
                }
                if (footer != null) {
                    Column(Modifier.fillMaxWidth().testTag("sheet-footer")) {
                        HorizontalDivider(color = palette.outlineVariant)
                        Spacer(Modifier.height(if (short) 5.dp else 12.dp))
                        footer()
                    }
                }
            }
        }
    }
}

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}

@Composable
fun Page(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        content = content,
    )
}

@Composable
fun Title(text: String, end: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f), fontSize = 25.sp, fontWeight = FontWeight.Bold)
        end()
    }
}

@Composable
fun Caption(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, fontSize = 13.sp, lineHeight = 19.sp, color = muted)
}

@Composable
fun Label(text: String) {
    Text(text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
}

@Composable
fun Line(
    label: String,
    value: String = "",
    icon: ImageVector? = null,
    click: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth()
            .then(if (click != null) Modifier.clickable(onClick = click) else Modifier)
            .heightIn(min = if (click != null) 48.dp else 30.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        icon?.let { Icon(it, null, tint = palette.primary, modifier = Modifier.size(21.dp)) }
        Text(label, Modifier.weight(1f), fontSize = 15.sp)
        if (value.isNotEmpty())
            Text(
                value,
                color = muted,
                fontSize = 14.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 175.dp),
            )
        if (click != null)
            Icon(Icons.Outlined.ChevronRight, null, tint = muted, modifier = Modifier.size(18.dp))
    }
}

@Composable
fun Toggle(title: String, state: Boolean, set: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), fontSize = 15.sp)
        Switch(state, set)
    }
}

@Composable
fun Action(label: String, enabled: Boolean = true, click: () -> Unit) {
    Button(
        click,
        Modifier.fillMaxWidth().heightIn(min = 50.dp),
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
    ) {
        Text(label, fontSize = 16.sp)
    }
}

@Composable
fun Choice(label: String, selected: Boolean, color: Color = palette.primary, onClick: () -> Unit) {
    FilterChip(
        selected,
        onClick,
        label = { Text(label, fontWeight = FontWeight.Medium) },
        colors =
            FilterChipDefaults.filterChipColors(
                selectedContainerColor = color.copy(alpha = .13f),
                selectedLabelColor = color,
            ),
        shape = RoundedCornerShape(10.dp),
    )
}

@Composable
fun Field(name: String, value: String, set: (String) -> Unit) {
    OutlinedTextField(
        value,
        set,
        label = { Text(name) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
    )
}

@Composable
fun PickDay(title: String, date: LocalDate, set: (LocalDate) -> Unit) {
    val c = LocalContext.current
    Line(title, date.toString(), Icons.Outlined.CalendarToday) {
        DatePickerDialog(
                c,
                { _, y, m, d -> set(LocalDate.of(y, m + 1, d)) },
                date.year,
                date.monthValue - 1,
                date.dayOfMonth,
            )
            .show()
    }
}

fun pickTime(context: android.content.Context, time: String, set: (String) -> Unit) {
    val t = LocalTime.parse(time)
    TimePickerDialog(
            context,
            { _, h, m -> set(LocalTime.of(h, m).format(timeFormatter)) },
            t.hour,
            t.minute,
            true,
        )
        .show()
}

@Composable
fun PairTime(duty: Duty, set: (Duty) -> Unit) {
    val context = LocalContext.current
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            { pickTime(context, duty.start) { set(duty.copy(start = it)) } },
            Modifier.weight(1f),
        ) {
            Text("上班 ${duty.start}")
        }
        OutlinedButton(
            { pickTime(context, duty.end) { set(duty.copy(end = it)) } },
            Modifier.weight(1f),
        ) {
            Text("下班 ${duty.end}")
        }
    }
    Toggle("次日下班", duty.overnight) { set(duty.copy(overnight = it)) }
    if (!duty.valid) Text("请核对班次名称、上下班时间与休息时长", color = palette.error)
}

@Composable
fun Confirm(title: String, note: String, close: () -> Unit, yes: () -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text(title) },
        text = { Text(note) },
        confirmButton = { TextButton(yes) { Text("确认") } },
        dismissButton = { TextButton(close) { Text("取消") } },
    )
}
