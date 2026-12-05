package com.ledgerflow.app.ui.components

import com.ledgerflow.app.i18n.I18n
import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.material3.SwitchDefaults
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ledgerflow.app.domain.Forecast
import com.ledgerflow.app.domain.ForecastPoint
import com.ledgerflow.app.domain.MoneyFormatter
import com.ledgerflow.app.domain.Readiness
import com.ledgerflow.app.domain.Story
import com.ledgerflow.app.domain.StoryKind
import com.ledgerflow.app.domain.StoryTone
import com.ledgerflow.app.i18n.tr
import com.ledgerflow.app.ui.theme.EmeraldPrimary
import com.ledgerflow.app.ui.theme.MutedSlate
import com.ledgerflow.app.ui.theme.SlateInk
import com.ledgerflow.app.ui.theme.SlateTint
import com.ledgerflow.app.ui.theme.TabularStyle
import com.ledgerflow.app.util.StoryImage
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val STORY_MS = 7_000
private const val TICK_MS = 50L

fun storyLabel(story: Story): String = when (story.kind) {
    StoryKind.LEARNING -> tr("Learning")
    StoryKind.MONTH_END -> tr("Month end")
    StoryKind.TIGHT_DAY -> tr("Tight day")
    StoryKind.COMING_UP -> tr("Next 7 days")
    StoryKind.BUDGET -> story.name
    StoryKind.GOAL -> story.name
    StoryKind.PACE -> tr("Pace")
}

/** The background of a story. All are dark enough for white text. */
fun storyColors(tone: StoryTone): Pair<Long, Long> = when (tone) {
    StoryTone.GOOD -> 0xFF064E3B to 0xFF047857
    StoryTone.WATCH -> 0xFF713F12 to 0xFF9A5B0B
    StoryTone.BAD -> 0xFF881337 to 0xFFB4163F
    StoryTone.INFO -> 0xFF1E1B4B to 0xFF3730A3
}

private fun shortDate(date: LocalDate): String = date.format(DateTimeFormatter.ofPattern("d MMM", I18n.dateLocale()))

/** Round previews across the top of Home; a bright ring marks one not opened today. */
@Composable
fun StoryCircles(stories: List<Story>, seen: Set<String>, today: LocalDate, onOpen: (Int) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        itemsIndexed(stories, key = { _, story -> story.id }) { index, story ->
            val fresh = "${story.id}:$today" !in seen
            val (from, to) = storyColors(story.tone)
            val label = storyLabel(story)
            Column(
                modifier = Modifier
                    .width(68.dp)
                    .clickable(onClickLabel = tr("Open forecast")) { onOpen(index) }
                    .semantics { contentDescription = "$label. ${story.headline}" },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .border(
                            BorderStroke(
                                if (fresh) 2.5.dp else 1.5.dp,
                                if (fresh) {
                                    Brush.sweepGradient(listOf(EmeraldPrimary, Color(0xFFF59E0B), Color(0xFFE11D48), EmeraldPrimary))
                                } else {
                                    Brush.linearGradient(listOf(SlateTint, SlateTint))
                                },
                            ),
                            CircleShape,
                        )
                        .padding(5.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(Color(from), Color(to)))),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(story.emoji, fontSize = 24.sp)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    label,
                    fontSize = 11.sp,
                    color = if (fresh) SlateInk else MutedSlate,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** Full-screen, one forecast at a time: tap right for the next, left to go back, hold to pause. */
@Composable
fun StoryViewer(
    stories: List<Story>,
    start: Int,
    forecast: Forecast,
    masked: Boolean,
    onSeen: (Story) -> Unit,
    onDismiss: () -> Unit,
) {
    if (stories.isEmpty()) return
    val context = LocalContext.current
    val shareScope = androidx.compose.runtime.rememberCoroutineScope()
    var index by rememberSaveable { mutableIntStateOf(start) }
    val current = index.coerceIn(0, stories.lastIndex)
    val story = stories[current]
    var paused by remember { mutableStateOf(false) }
    var showAmounts by rememberSaveable { mutableStateOf(false) }
    var progress by remember(current) { mutableFloatStateOf(0f) }
    // Screen reader users move through at their own pace.
    val timed = remember {
        val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        manager?.isTouchExplorationEnabled != true
    }

    LaunchedEffect(story.id) { onSeen(story) }
    // Counted in real time: an animation would finish at once on phones with animations switched off,
    // and every card would flash past.
    LaunchedEffect(current, paused) {
        if (paused || !timed) return@LaunchedEffect
        while (progress < 1f) {
            delay(TICK_MS)
            progress = (progress + TICK_MS.toFloat() / STORY_MS).coerceAtMost(1f)
        }
        if (current < stories.lastIndex) index = current + 1 else onDismiss()
    }

    fun money(minor: Long) = MoneyFormatter.formatMinor(minor, forecast.currency, masked = masked)
    val (from, to) = storyColors(story.tone)
    val white = Color.White
    val soft = white.copy(alpha = 0.78f)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        // Light status and navigation icons, since every story has a dark background.
        val view = LocalView.current
        SideEffect {
            val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(from), Color(to))))
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                stories.indices.forEach { position ->
                    val filled = when {
                        position < current -> 1f
                        position > current -> 0f
                        timed -> progress
                        else -> 1f
                    }
                    Box(
                        modifier = Modifier.weight(1f).height(3.dp).clip(RoundedCornerShape(2.dp))
                            .background(white.copy(alpha = 0.3f)),
                    ) {
                        Box(modifier = Modifier.fillMaxWidth(filled).height(3.dp).background(white))
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(storyLabel(story), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = white)
                    Text(
                        when (forecast.readiness) {
                            Readiness.LEARNING -> tr("%d days of records so far", forecast.daysOfHistory)
                            Readiness.ROUGH -> tr("Rough estimate from %d days", forecast.daysOfHistory)
                            Readiness.GOOD -> tr("Estimate from your last %d days", forecast.daysOfHistory.coerceAtMost(90))
                        },
                        fontSize = 12.sp,
                        color = soft,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, contentDescription = tr("Close"), tint = white)
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .pointerInput(current, stories.size) {
                        detectTapGestures(
                            onPress = {
                                paused = true
                                tryAwaitRelease()
                                paused = false
                            },
                            // Holding only pauses.
                            onLongPress = {},
                            onTap = { at ->
                                if (at.x < size.width / 3) {
                                    index = (current - 1).coerceAtLeast(0)
                                } else if (current < stories.lastIndex) {
                                    index = current + 1
                                } else {
                                    onDismiss()
                                }
                            },
                        )
                    }
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(story.emoji, fontSize = 56.sp)
                Text(story.headline, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, color = white)
                story.figureMinor?.let {
                    FitText(money(it), style = TabularStyle, fontSize = 44.sp, color = white, modifier = Modifier.fillMaxWidth())
                }
                Text(story.explanation, fontSize = 15.sp, color = soft)
                if (story.kind == StoryKind.MONTH_END) {
                    Text(tr("Next 30 days"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = soft)
                    BalanceChart(forecast.points.take(31), forecast.currency, masked)
                }
                if (story.rows.isNotEmpty()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                            .background(white.copy(alpha = 0.12f)).padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        story.rows.forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(row.label, fontSize = 14.sp, color = soft, modifier = Modifier.weight(1f))
                                val value = listOfNotNull(
                                    row.date?.let { shortDate(it) },
                                    row.amountMinor?.let { money(it) },
                                ).joinToString("  •  ")
                                Text(value, style = TabularStyle, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = white)
                            }
                        }
                    }
                }
                Text(
                    tr("An estimate, not a promise. Income that is not scheduled or regular is not counted."),
                    fontSize = 11.sp,
                    color = white.copy(alpha = 0.65f),
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Switch(
                    checked = showAmounts && !masked,
                    onCheckedChange = { showAmounts = it },
                    enabled = !masked,
                    colors = SwitchDefaults.colors(
                        uncheckedThumbColor = white,
                        uncheckedTrackColor = white.copy(alpha = 0.25f),
                        uncheckedBorderColor = white.copy(alpha = 0.6f),
                        checkedThumbColor = Color(from),
                        checkedTrackColor = white,
                    ),
                )
                Text(tr("Show amounts when sharing"), fontSize = 12.sp, color = soft, modifier = Modifier.weight(1f))
                Button(
                    onClick = {
                        paused = true
                        // Drawing and compressing the picture happens off the main thread.
                        shareScope.launch { StoryImage.share(context, story, forecast.currency, showAmounts && !masked) }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = white, contentColor = Color(from)),
                ) {
                    Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(tr("Share"))
                }
            }
        }
    }
}

/** Expected money in hand day by day, with the likely range shaded and zero marked when it is near. */
@Composable
private fun BalanceChart(points: List<ForecastPoint>, currency: String, masked: Boolean) {
    if (points.size < 2) return
    val low = points.minOf { it.lowMinor }
    val high = points.maxOf { it.highMinor }
    val span = (high - low).coerceAtLeast(1L).toFloat()
    val description = tr("Chart of expected money for the next %d days", points.size - 1)
    Column {
        Canvas(
            modifier = Modifier.fillMaxWidth().height(120.dp).semantics { contentDescription = description },
        ) {
            val step = size.width / (points.size - 1)
            fun y(value: Long) = size.height - (value - low) / span * size.height
            val band = Path().apply {
                moveTo(0f, y(points.first().highMinor))
                points.forEachIndexed { i, p -> lineTo(i * step, y(p.highMinor)) }
                for (i in points.indices.reversed()) lineTo(i * step, y(points[i].lowMinor))
                close()
            }
            drawPath(band, Color.White.copy(alpha = 0.16f))
            if (low < 0L && high > 0L) {
                drawLine(
                    Color.White.copy(alpha = 0.7f), Offset(0f, y(0L)), Offset(size.width, y(0L)),
                    strokeWidth = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f)),
                )
            }
            val line = Path().apply {
                points.forEachIndexed { i, p ->
                    if (i == 0) moveTo(0f, y(p.expectedMinor)) else lineTo(i * step, y(p.expectedMinor))
                }
            }
            drawPath(
                line, Color.White,
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            drawCircle(Color.White, radius = 4.dp.toPx(), center = Offset(size.width, y(points.last().expectedMinor)))
        }
        Row {
            val soft = Color.White.copy(alpha = 0.75f)
            Text(tr("Today"), fontSize = 11.sp, color = soft, modifier = Modifier.weight(1f))
            Text(
                "${shortDate(points.last().date)}: " +
                    MoneyFormatter.formatMinor(points.last().expectedMinor, currency, masked = masked),
                fontSize = 11.sp,
                color = soft,
            )
        }
    }
}
