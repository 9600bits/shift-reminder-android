package com.shiftreminder.app

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import java.time.YearMonth
import kotlinx.coroutines.launch

// Use Compose's frame clock, which respects the system animator duration scale.
private const val MONTHS = 9999 * 12
private val origin = YearMonth.of(1, 1)
private val YearMonth.page
    get() = (year - 1) * 12 + monthValue - 1

/**
 * The same pager drives both calendar surfaces. Commit only complete turns, so a partial drag never
 * changes stats, sync targets or the year being fetched.
 */
@Composable
fun MonthPager(p: Planner, body: @Composable ColumnScope.(YearMonth, List<ShiftEntry>) -> Unit) {
    val state = rememberPagerState(initialPage = p.month.page, pageCount = { MONTHS })
    val scope = rememberCoroutineScope()
    val scheduler = p.scheduler
    LaunchedEffect(p.month) {
        // Follow changes made from the other calendar, or at midnight.
        if (state.settledPage != p.month.page) state.scrollToPage(p.month.page)
    }
    LaunchedEffect(state) {
        snapshotFlow { state.settledPage }
            .collect { page -> p.month = origin.plusMonths(page.toLong()) }
    }
    HorizontalPager(
        state = state,
        modifier = Modifier.fillMaxWidth().animateContentSize(tween(200)),
        verticalAlignment = Alignment.Top,
        pageSpacing = 8.dp,
        flingBehavior =
            PagerDefaults.flingBehavior(
                state = state,
                pagerSnapDistance = PagerSnapDistance.atMost(1),
                snapAnimationSpec = tween(230),
                snapPositionalThreshold = 0.2f,
            ),
    ) { page ->
        val month = origin.plusMonths(page.toLong())
        val entries = remember(scheduler, month) { scheduler.month(month) }
        Column(Modifier.fillMaxWidth()) {
            MonthHeader(month, p.today) { target, selectToday ->
                if (selectToday) p.calendarDay = p.today
                scope.launch {
                    if (target.page in 0 until MONTHS) {
                        state.animateScrollToPage(target.page, animationSpec = tween(260))
                    }
                }
            }
            body(month, entries)
        }
    }
}

@Composable
fun TabTransition(tab: Tab, content: @Composable (Tab) -> Unit) {
    AnimatedContent(
        targetState = tab,
        transitionSpec = {
            val direction = if (targetState.ordinal > initialState.ordinal) 1 else -1
            (slideInHorizontally(tween(235)) { direction * it / 10 } +
                fadeIn(tween(185, 35))) togetherWith
                (slideOutHorizontally(tween(170)) { -direction * it / 14 } + fadeOut(tween(125)))
        },
        label = "底部导航切换",
    ) {
        content(it)
    }
}

@Composable
fun <T> DetailTransition(
    value: T,
    modifier: Modifier = Modifier,
    content: @Composable (T) -> Unit,
) {
    AnimatedContent(
        targetState = value,
        modifier = modifier,
        transitionSpec = {
            ((fadeIn(tween(150, 45)) +
                    slideInVertically(tween(195)) { it.coerceAtMost(96) / 5 }) togetherWith
                    fadeOut(tween(100)))
                .using(SizeTransform { _, _ -> tween(190) })
        },
        label = "内容更新",
    ) {
        content(it)
    }
}

@Composable
fun enterProgress(duration: Int = 200): State<Float> {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(progress) {
        progress.animateTo(1f, tween(duration, easing = LinearOutSlowInEasing))
    }
    return progress.asState()
}

@Composable
fun Modifier.dialogEntrance(): Modifier {
    val progress = enterProgress()
    return graphicsLayer {
        alpha = progress.value
        translationY = (1 - progress.value) * 14.dp.toPx()
        scaleX = .975f + progress.value * .025f
        scaleY = scaleX
    }
}
