package com.ledgerflow.app.ui.components

import com.ledgerflow.app.i18n.tr
import kotlin.math.roundToInt
import com.ledgerflow.app.domain.countOf
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.toColorInt
import com.ledgerflow.app.domain.AnalyticsCalculator
import com.ledgerflow.app.domain.MoneyFormatter
import com.ledgerflow.app.domain.TrendPoint
import com.ledgerflow.app.ui.theme.AlabasterBg
import com.ledgerflow.app.ui.theme.BorderSubtle
import com.ledgerflow.app.ui.theme.EmeraldDark
import com.ledgerflow.app.ui.theme.EmeraldPrimary
import com.ledgerflow.app.ui.theme.EmeraldSoft
import com.ledgerflow.app.ui.theme.LedgerThemeColors
import com.ledgerflow.app.ui.theme.MutedSlate
import com.ledgerflow.app.ui.theme.SlateInk
import com.ledgerflow.app.ui.theme.SlateTint
import com.ledgerflow.app.ui.theme.SurfaceCard
import com.ledgerflow.app.ui.theme.TabularStyle
import java.util.Locale

data class PieChartSlice(
    val id: String,
    val label: String,
    val valueMinor: Long,
    val color: Color,
    val ratio: Float,
)

fun parseSliceColor(hex: String, fallback: Color = Color(0xFF059669)): Color =
    runCatching { Color(hex.toColorInt()) }.getOrDefault(fallback)

@Composable
fun CategoryDonutChart(
    slices: List<PieChartSlice>,
    totalMinor: Long,
    currency: String,
    masked: Boolean,
    centerSubtitle: String = tr("Total"),
    emptyMessage: String = tr("No expense or allocation records yet."),
    modifier: Modifier = Modifier,
) {
    val foldedColor = MutedSlate
    val shown = remember(slices, foldedColor) { foldSmallSlices(slices, foldedColor) }

    if (slices.isEmpty() || totalMinor <= 0L) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(SlateTint)
                .padding(16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = emptyMessage,
                fontSize = 12.sp,
                color = MutedSlate,
            )
        }
        return
    }

    var selectedIdx by remember(shown) { mutableIntStateOf(-1) }
    val selected = shown.getOrNull(selectedIdx)

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(176.dp),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(
                modifier = Modifier
                    .size(164.dp)
                    // Touching a slice of the ring selects it, exactly like touching its row below; touching elsewhere clears it.
                    .pointerInput(shown) {
                        detectTapGestures { tap ->
                            val hit = donutSliceAt(
                                tap.x, tap.y, size.width.toFloat(), size.height.toFloat(),
                                shown.map { it.ratio }, 26.dp.toPx(),
                            )
                            selectedIdx = if (hit < 0 || hit == selectedIdx) -1 else hit
                        }
                    },
            ) {
                val strokePx = 26.dp.toPx()
                val arcSize = Size(size.width - strokePx, size.height - strokePx)
                val topLeft = Offset(strokePx / 2f, strokePx / 2f)
                val gapDegrees = if (shown.size > 1) 2f else 0f
                var startAngle = -90f

                shown.forEachIndexed { idx, slice ->
                    val rawSweep = slice.ratio * 360f
                    val sweep = (rawSweep - gapDegrees).coerceAtLeast(if (rawSweep > 0f) 2f else 0f)
                    val isDimmed = selectedIdx >= 0 && selectedIdx != idx
                    val activeStroke = if (selectedIdx == idx) strokePx + 5.dp.toPx() else strokePx
                    val insetDelta = (activeStroke - strokePx) / 2f
                    drawArc(
                        color = if (isDimmed) slice.color.copy(alpha = 0.28f) else slice.color,
                        startAngle = startAngle,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = Offset(topLeft.x - insetDelta, topLeft.y - insetDelta),
                        size = Size(arcSize.width + insetDelta * 2f, arcSize.height + insetDelta * 2f),
                        style = Stroke(width = activeStroke, cap = StrokeCap.Butt),
                    )
                    startAngle += rawSweep
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = selected?.label ?: centerSubtitle,
                    fontSize = 11.sp,
                    color = MutedSlate,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = MoneyFormatter.formatMinor(
                        selected?.valueMinor ?: totalMinor,
                        currency,
                        masked = masked,
                    ),
                    style = TabularStyle,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = SlateInk,
                )
                if (selected != null) {
                    Text(
                        text = String.format(Locale.US, "%.1f%%", selected.ratio * 100f),
                        style = TabularStyle,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = EmeraldDark,
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            shown.forEachIndexed { idx, slice ->
                val isSelected = selectedIdx == idx
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isSelected) SlateTint else Color.Transparent)
                        .clickable { selectedIdx = if (isSelected) -1 else idx }
                        .padding(horizontal = 4.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(slice.color),
                        )
                        Text(
                            text = slice.label,
                            fontSize = 13.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = SlateInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = MoneyFormatter.formatMinor(slice.valueMinor, currency, masked = masked),
                            style = TabularStyle,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = SlateInk,
                        )
                        Text(
                            text = String.format(Locale.US, "%.1f%%", slice.ratio * 100f),
                            style = TabularStyle,
                            fontSize = 11.sp,
                            color = MutedSlate,
                            modifier = Modifier.width(44.dp),
                            textAlign = TextAlign.End,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Which slice of a ring chart a touch at ([x], [y]) lands on, or -1 for the hole, outside the ring or a gap in the data.
 * Slices start at the top and run clockwise, in the order of [ratios]. [slack] is extra reach for fingers.
 */
internal fun donutSliceAt(
    x: Float, y: Float, width: Float, height: Float, ratios: List<Float>, strokePx: Float, slack: Float = 8f,
): Int {
    val cx = width / 2f
    val cy = height / 2f
    val dx = x - cx
    val dy = y - cy
    val distance = kotlin.math.sqrt(dx * dx + dy * dy)
    val outer = width / 2f
    val inner = outer - strokePx - slack
    if (distance < inner || distance > outer + slack) return -1
    // Degrees clockwise from the top.
    val degrees = ((Math.toDegrees(kotlin.math.atan2(dy.toDouble(), dx.toDouble())) + 90.0) % 360.0 + 360.0) % 360.0
    var start = 0.0
    ratios.forEachIndexed { index, ratio ->
        val end = start + ratio * 360.0
        if (degrees >= start && degrees < end) return index
        start = end
    }
    return -1
}

/** A ring with many slivers cannot be read, so everything past the sixth largest becomes "Other". */
private fun foldSmallSlices(slices: List<PieChartSlice>, color: Color): List<PieChartSlice> {
    if (slices.size <= 7) return slices
    val ordered = slices.sortedByDescending { it.valueMinor }
    val rest = ordered.drop(6)
    return ordered.take(6) + PieChartSlice(
        id = "__other__",
        label = tr("Other (%s)", rest.size),
        valueMinor = rest.sumOf { it.valueMinor },
        color = color,
        ratio = rest.fold(0f) { sum, slice -> sum + slice.ratio },
    )
}

@Composable
fun SpendHeatmapCard(
    monthlyData: AnalyticsCalculator.MonthlyHeatmapData,
    rollingData: AnalyticsCalculator.RollingHeatmapData,
    currency: String,
    masked: Boolean,
    allowModeSwitch: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val heatmapPalette = LedgerThemeColors.heatmapLevels
    // Only the strongest fill needs light-on-dark (or dark-on-light) day numbers.
    val onStrongCell = LedgerThemeColors.onEmerald
    val futureCellBg = AlabasterBg
    var mode by remember { mutableIntStateOf(0) } // 0 = Monthly Calendar, 1 = 12-Week GitHub Grid
    var selectedCellDayStart by remember(monthlyData, rollingData, mode) {
        val defaultCell = if (mode == 0) {
            monthlyData.cells.firstOrNull { it.dayOfMonth == monthlyData.todayDayOfMonth }
                ?: monthlyData.cells.lastOrNull { it.totalMinor > 0L }
                ?: monthlyData.cells.firstOrNull()
        } else {
            rollingData.cells.lastOrNull { !it.isFuture && it.totalMinor > 0L }
                ?: rollingData.cells.lastOrNull { !it.isFuture }
        }
        mutableLongStateOf(defaultCell?.dayStartMs ?: -1L)
    }

    val activeCells = if (mode == 0) monthlyData.cells else rollingData.cells
    val inspected = activeCells.firstOrNull { it.dayStartMs == selectedCellDayStart }
    val activeDays = if (mode == 0) monthlyData.activeDays else rollingData.activeDays
    val maxDaily = if (mode == 0) monthlyData.maxDailyMinor else rollingData.maxDailyMinor

    CleanCard(padding = 16.dp, modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(tr("Daily spending"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MutedSlate)
                val total = if (mode == 0) monthlyData.totalMonthMinor else rollingData.cells.sumOf { it.totalMinor }
                Text(
                    text = MoneyFormatter.formatMinor(total, currency, masked = masked),
                    style = TabularStyle,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = SlateInk,
                )
                Text(
                    text = if (mode == 0) {
                        tr("%s • %s with spending", monthlyData.monthLabel, countOf(activeDays, "day"))
                    } else {
                        com.ledgerflow.app.domain.lastWeeksSpendingText(rollingData.weekCount, activeDays)
                    },
                    fontSize = 12.sp,
                    color = MutedSlate,
                )
            }
            if (allowModeSwitch) {
                Surface(shape = RoundedCornerShape(10.dp), color = SlateTint) {
                    Row(modifier = Modifier.padding(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        listOf(tr("Month"), tr("12 weeks")).forEachIndexed { idx, label ->
                            val active = mode == idx
                            Surface(
                                onClick = { mode = idx },
                                shape = RoundedCornerShape(8.dp),
                                color = if (active) SurfaceCard else Color.Transparent,
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 11.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    color = if (active) SlateInk else MutedSlate,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
            } else {
                StatusPill(monthlyData.monthLabel, EmeraldSoft, EmeraldDark)
            }
        }

        Spacer(Modifier.height(12.dp))

        if (mode == 0) {
            val weekdays = listOf("M", "T", "W", "T", "F", "S", "S")
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                weekdays.forEach { d ->
                    Text(
                        text = d,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = MutedSlate,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Spacer(Modifier.height(6.dp))

            val totalSlots = monthlyData.firstDayWeekdayOffset + monthlyData.cells.size
            val rowCount = (totalSlots + 6) / 7
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                for (r in 0 until rowCount) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        for (c in 0 until 7) {
                            val slotIdx = r * 7 + c
                            val dayIdx = slotIdx - monthlyData.firstDayWeekdayOffset
                            val cell = monthlyData.cells.getOrNull(dayIdx)
                            if (cell == null) {
                                Spacer(modifier = Modifier.weight(1f).aspectRatio(1f))
                            } else {
                                val bg = if (cell.isFuture) futureCellBg else heatmapPalette[cell.level.coerceIn(0, 4)]
                                val isToday = cell.dayOfMonth == monthlyData.todayDayOfMonth
                                val isSelected = cell.dayStartMs == selectedCellDayStart
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .aspectRatio(1f)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(bg)
                                        .then(
                                            when {
                                                isSelected -> Modifier.border(1.5.dp, SlateInk, RoundedCornerShape(6.dp))
                                                isToday -> Modifier.border(1.dp, EmeraldDark, RoundedCornerShape(6.dp))
                                                cell.level == 0 -> Modifier.border(1.dp, BorderSubtle, RoundedCornerShape(6.dp))
                                                else -> Modifier
                                            }
                                        )
                                        .clickable { selectedCellDayStart = cell.dayStartMs },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = cell.dayOfMonth.toString(),
                                        fontSize = 10.sp,
                                        fontWeight = if (isToday || isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = when {
                                            cell.isFuture -> MutedSlate.copy(alpha = 0.45f)
                                            cell.level >= 4 -> onStrongCell
                                            else -> SlateInk.copy(alpha = 0.78f)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Classic GitHub 7-row x N-column contribution matrix
            val dayLabels = listOf("M", "T", "W", "T", "F", "S", "S")
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(end = 6.dp)) {
                    dayLabels.forEachIndexed { idx, lbl ->
                        Box(modifier = Modifier.height(16.dp), contentAlignment = Alignment.Center) {
                            Text(
                                text = if (idx % 2 == 0) lbl else "",
                                fontSize = 9.sp,
                                color = MutedSlate,
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    for (w in 0 until rollingData.weekCount) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            for (d in 0 until 7) {
                                val cell = rollingData.cells.getOrNull(w * 7 + d)
                                if (cell != null) {
                                    val bg = if (cell.isFuture) futureCellBg else heatmapPalette[cell.level.coerceIn(0, 4)]
                                    val isSelected = cell.dayStartMs == selectedCellDayStart
                                    Box(
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(bg)
                                            .then(
                                                when {
                                                    isSelected -> Modifier.border(1.5.dp, SlateInk, RoundedCornerShape(4.dp))
                                                    cell.level == 0 -> Modifier.border(1.dp, BorderSubtle, RoundedCornerShape(4.dp))
                                                    else -> Modifier
                                                }
                                            )
                                            .clickable { selectedCellDayStart = cell.dayStartMs },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Inspected day readout + GitHub Less..More legend
        if (inspected != null) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = SlateTint,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (inspected.txCount > 0) {
                            "${inspected.label}: ${countOf(inspected.txCount, "expense")}"
                        } else {
                            tr("%s: No expenses", inspected.label)
                        },
                        fontSize = 12.sp,
                        color = SlateInk,
                    )
                    Text(
                        text = MoneyFormatter.formatMinor(inspected.totalMinor, currency, masked = masked),
                        style = TabularStyle,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (inspected.totalMinor > 0L) EmeraldDark else MutedSlate,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (maxDaily > 0L) {
                    tr("Peak: %s", MoneyFormatter.formatMinor(maxDaily, currency, masked = masked))
                } else {
                    tr("Tap any day to inspect")
                },
                style = TabularStyle,
                fontSize = 11.sp,
                color = MutedSlate,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(tr("Less"), fontSize = 10.sp, color = MutedSlate)
                heatmapPalette.forEachIndexed { idx, col ->
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(col)
                            .then(if (idx == 0) Modifier.border(0.75.dp, BorderSubtle, RoundedCornerShape(2.dp)) else Modifier),
                    )
                }
                Text(tr("More"), fontSize = 10.sp, color = MutedSlate)
            }
        }
    }
}

/**
 * A single-series line over time. With [formatValue] it labels the range, and touching or dragging
 * across it reads out any point.
 */
@Composable
fun BalanceTrendLineChart(
    points: List<TrendPoint>,
    lineColor: Color,
    modifier: Modifier = Modifier,
    chartHeight: Dp = 132.dp,
    formatValue: ((Long) -> String)? = null,
) {
    if (points.size < 2) {
        Text(tr("Not enough history to draw a chart yet."), fontSize = 12.sp, color = MutedSlate)
        return
    }
    val gridColor = BorderSubtle
    val surface = SurfaceCard
    val crosshair = MutedSlate
    var selected by remember(points) { mutableIntStateOf(-1) }
    val minV = points.minOf { it.valueMinor }
    val maxV = points.maxOf { it.valueMinor }
    val shownIndex = if (selected in points.indices) selected else points.lastIndex

    Column(modifier = modifier.fillMaxWidth()) {
        if (formatValue != null) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                val point = points[shownIndex]
                Text(
                    "${point.label}: ${formatValue(point.valueMinor)}",
                    style = TabularStyle,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = SlateInk,
                )
                Text(tr("High %s", formatValue(maxV)), style = TabularStyle, fontSize = 11.sp, color = MutedSlate)
            }
            Spacer(Modifier.height(8.dp))
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(chartHeight)
                .semantics {
                    contentDescription = tr("Line chart from %s to %s", points.first().label, points.last().label)
                }
                .pointerInput(points) {
                    detectTapGestures { selected = nearestIndex(it.x, size.width.toFloat(), points.size) }
                }
                .pointerInput(points) {
                    detectHorizontalDragGestures { change, _ ->
                        selected = nearestIndex(change.position.x, size.width.toFloat(), points.size)
                    }
                },
        ) {
            val pad = 6.dp.toPx()
            val chartH = (size.height - pad * 2).coerceAtLeast(1f)
            val span = (maxV - minV).toFloat()
            val left = pad
            val stepX = (size.width - pad * 2) / (points.size - 1)
            fun yOf(value: Long): Float =
                // A flat series sits in the middle rather than on the floor.
                if (span <= 0f) pad + chartH / 2f else pad + chartH * (1f - (value - minV).toFloat() / span)

            listOf(0f, 0.5f, 1f).forEach { fraction ->
                val y = pad + chartH * fraction
                drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
            }
            if (minV < 0L && maxV > 0L) {
                val zero = yOf(0L)
                drawLine(
                    crosshair,
                    Offset(0f, zero),
                    Offset(size.width, zero),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)),
                )
            }

            val coords = points.mapIndexed { i, point -> Offset(left + i * stepX, yOf(point.valueMinor)) }
            val line = Path()
            coords.forEachIndexed { i, p -> if (i == 0) line.moveTo(p.x, p.y) else line.lineTo(p.x, p.y) }
            val area = Path().apply {
                addPath(line)
                lineTo(coords.last().x, size.height)
                lineTo(coords.first().x, size.height)
                close()
            }
            drawPath(area, Brush.verticalGradient(listOf(lineColor.copy(alpha = 0.14f), Color.Transparent)))
            drawPath(line, lineColor, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))

            val marked = coords[shownIndex]
            if (selected in points.indices) {
                drawLine(crosshair, Offset(marked.x, 0f), Offset(marked.x, size.height), strokeWidth = 1.dp.toPx())
            }
            drawCircle(surface, radius = 6.dp.toPx(), center = marked)
            drawCircle(lineColor, radius = 4.dp.toPx(), center = marked)
        }
        Spacer(Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(points.first().label, fontSize = 11.sp, color = MutedSlate)
            if (points.size > 2) Text(points[points.size / 2].label, fontSize = 11.sp, color = MutedSlate)
            Text(points.last().label, fontSize = 11.sp, color = MutedSlate)
        }
    }
}

private fun nearestIndex(x: Float, width: Float, count: Int): Int =
    if (width <= 0f) 0 else ((x / width) * (count - 1)).roundToInt().coerceIn(0, count - 1)

/** One time period with the two amounts compared in it. */
data class BarGroup(val label: String, val first: Long, val second: Long)

/**
 * Pairs of bars over time on one shared scale. Tapping a period reads its two values; the readout
 * doubles as the legend.
 */
@Composable
fun GroupedBarChart(
    groups: List<BarGroup>,
    firstName: String,
    secondName: String,
    formatValue: (Long) -> String,
    modifier: Modifier = Modifier,
    chartHeight: Dp = 150.dp,
) {
    if (groups.isEmpty()) return
    val firstColor = LedgerThemeColors.chartSeries[0]
    val secondColor = LedgerThemeColors.chartSeries[1]
    val gridColor = BorderSubtle
    val highlight = SlateTint
    var picked by remember(groups) { mutableIntStateOf(-1) }
    val latestWithData = groups.indexOfLast { it.first != 0L || it.second != 0L }
    val shown = when {
        picked in groups.indices -> picked
        latestWithData >= 0 -> latestWithData
        else -> groups.lastIndex
    }
    val maxValue = groups.maxOf { maxOf(it.first, it.second) }.coerceAtLeast(1L)

    Column(modifier = modifier.fillMaxWidth()) {
        Text(groups[shown].label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = SlateInk)
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            ChartKey(firstColor, firstName, formatValue(groups[shown].first))
            ChartKey(secondColor, secondName, formatValue(groups[shown].second))
        }
        Spacer(Modifier.height(12.dp))
        Text(tr("Top of scale %s", formatValue(maxValue)), style = TabularStyle, fontSize = 11.sp, color = MutedSlate)
        Spacer(Modifier.height(4.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(chartHeight)
                .semantics {
                    contentDescription = tr("Bar chart of %s and %s over %s periods", firstName, secondName, groups.size)
                }
                .pointerInput(groups) {
                    detectTapGestures { tap ->
                        picked = (tap.x / (size.width.toFloat() / groups.size)).toInt().coerceIn(0, groups.lastIndex)
                    }
                },
        ) {
            val slot = size.width / groups.size
            val gap = 2.dp.toPx()
            val barWidth = minOf(14.dp.toPx(), (slot - gap * 3) / 2f).coerceAtLeast(1f)
            val corner = CornerRadius(minOf(4.dp.toPx(), barWidth / 2f))
            val base = size.height - 1.dp.toPx()

            drawRoundRect(highlight, Offset(shown * slot, 0f), Size(slot, size.height), CornerRadius(6.dp.toPx()))
            listOf(0f, 0.5f).forEach { fraction ->
                val y = base * fraction
                drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
            }
            groups.forEachIndexed { i, group ->
                val center = i * slot + slot / 2f
                listOf(
                    Triple(group.first, firstColor, center - gap / 2f - barWidth),
                    Triple(group.second, secondColor, center + gap / 2f),
                ).forEach { (value, color, x) ->
                    if (value > 0L) {
                        val height = (value.toFloat() / maxValue * base).coerceAtLeast(2.dp.toPx())
                        // Rounded at the data end, square where it meets the baseline.
                        val bar = Path().apply {
                            addRoundRect(
                                RoundRect(
                                    Rect(Offset(x, base - height), Size(barWidth, height)),
                                    topLeft = corner,
                                    topRight = corner,
                                )
                            )
                        }
                        drawPath(bar, color)
                    }
                }
            }
            drawLine(gridColor, Offset(0f, base), Offset(size.width, base), strokeWidth = 1.5.dp.toPx())
        }
        Spacer(Modifier.height(6.dp))
        // With many periods only some are labelled, each under its own slot.
        val every = (groups.size + 3) / 4
        Row(modifier = Modifier.fillMaxWidth()) {
            if (groups.size <= 5) {
                groups.forEach {
                    Text(it.label, fontSize = 10.sp, color = MutedSlate, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                }
            } else {
                groups.chunked(every).forEach { chunk ->
                    Text(
                        chunk.first().label,
                        fontSize = 10.sp,
                        color = MutedSlate,
                        maxLines = 1,
                        overflow = TextOverflow.Clip,
                        modifier = Modifier.weight(chunk.size.toFloat()),
                    )
                }
            }
        }
    }
}

/** A colour key with its name and value; the text stays in ink, the dot carries the identity. */
@Composable
fun ChartKey(color: Color, name: String, value: String, modifier: Modifier = Modifier) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(name, fontSize = 12.sp, color = MutedSlate)
        Text(value, style = TabularStyle, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = SlateInk)
    }
}
