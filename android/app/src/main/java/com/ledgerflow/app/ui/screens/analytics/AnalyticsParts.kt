package com.ledgerflow.app.ui.screens.analytics

import com.ledgerflow.app.i18n.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ledgerflow.app.domain.MoneyFormatter
import com.ledgerflow.app.ui.components.CleanCard
import com.ledgerflow.app.ui.components.FitText
import com.ledgerflow.app.ui.theme.BorderSubtle
import com.ledgerflow.app.ui.theme.EmeraldDark
import com.ledgerflow.app.ui.theme.MutedSlate
import com.ledgerflow.app.ui.theme.RoseOutflow
import com.ledgerflow.app.ui.theme.SlateInk
import com.ledgerflow.app.ui.theme.SlateTint
import com.ledgerflow.app.ui.theme.TabularStyle

/** Formats money for one report, honouring the "hide balances" setting. */
class Money(val currency: String, private val masked: Boolean) {
    fun of(minor: Long): String = MoneyFormatter.formatMinor(minor, currency, masked = masked)

    /** With an explicit plus sign on gains. */
    fun signed(minor: Long): String =
        MoneyFormatter.formatMinor(minor, currency, showPlus = minor > 0L, masked = masked)
}

@Composable
fun gainOrLossColor(minor: Long): Color = when {
    minor > 0L -> EmeraldDark
    minor < 0L -> RoseOutflow
    else -> SlateInk
}

/**
 * One question per card: what it is, the answer in large figures, a line of context, then at most
 * one chart or list.
 */
@Composable
fun ChartCard(
    title: String,
    headline: String? = null,
    headlineColor: Color = SlateInk,
    caption: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    CleanCard(padding = 18.dp) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                title,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = MutedSlate,
                modifier = Modifier.weight(1f),
            )
            trailing?.invoke()
        }
        if (headline != null) {
            Spacer(Modifier.height(4.dp))
            FitText(headline, style = TabularStyle, fontSize = 28.sp, color = headlineColor, modifier = Modifier.fillMaxWidth())
        }
        if (caption != null) {
            Spacer(Modifier.height(2.dp))
            Text(caption, fontSize = 12.sp, color = MutedSlate)
        }
        if (content != null) {
            Spacer(Modifier.height(18.dp))
            content()
        }
    }
}

@Composable
fun EmptyNote(message: String) {
    Text(message, fontSize = 13.sp, color = MutedSlate)
}

data class Figure(val label: String, val value: String, val color: Color? = null)

/** A few related numbers side by side. */
@Composable
fun FigureRow(vararg figures: Figure) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        figures.forEach { figure ->
            Column(modifier = Modifier.weight(1f)) {
                Text(figure.label, fontSize = 11.sp, color = MutedSlate)
                Spacer(Modifier.height(2.dp))
                FitText(
                    figure.value,
                    style = TabularStyle,
                    fontSize = 16.sp,
                    color = figure.color ?: SlateInk,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** A thin horizontal bar. [ratio] is its share of the full width. */
@Composable
fun Meter(ratio: Float, color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(SlateTint),
    ) {
        val width = ratio.coerceIn(0f, 1f)
        if (width > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(width.coerceAtLeast(0.01f))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(999.dp))
                    .background(color),
            )
        }
    }
}

/** A labelled value with a bar showing its size next to the others in the same card. */
@Composable
fun BarRow(
    label: String,
    value: String,
    ratio: Float,
    color: Color,
    detail: String? = null,
    valueColor: Color = SlateInk,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                label,
                fontSize = 14.sp,
                color = SlateInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(value, style = TabularStyle, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = valueColor)
        }
        if (detail != null) Text(detail, fontSize = 11.sp, color = MutedSlate)
        Spacer(Modifier.height(6.dp))
        Meter(ratio, color)
    }
}

/** A coloured dot, a name, and its value, for chart legends set out as rows. */
@Composable
fun LegendRow(color: Color, name: String, value: String, share: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(color))
        Text(name, fontSize = 13.sp, color = SlateInk, modifier = Modifier.weight(1f))
        Text(share, style = TabularStyle, fontSize = 12.sp, color = MutedSlate)
        Text(value, style = TabularStyle, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = SlateInk)
    }
}

/** The first [limit] rows, with the rest one tap away. */
@Composable
fun <T> ShortList(
    items: List<T>,
    limit: Int = 4,
    divided: Boolean = false,
    row: @Composable (T) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val visible = if (expanded) items else items.take(limit)
    visible.forEachIndexed { index, item ->
        if (divided && index > 0) HorizontalDivider(color = BorderSubtle)
        row(item)
    }
    if (items.size > limit) {
        TextButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) {
            Text(if (expanded) tr("Show less") else tr("Show all %s", items.size), fontSize = 13.sp)
        }
    }
}
