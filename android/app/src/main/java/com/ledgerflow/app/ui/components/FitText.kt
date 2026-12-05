package com.ledgerflow.app.ui.components

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/**
 * One line of text that shrinks until it fits, for figures that must never be cut off: a truncated
 * amount reads as a different amount.
 */
@Composable
fun FitText(
    text: String,
    style: TextStyle,
    fontSize: TextUnit,
    color: Color,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight = FontWeight.Bold,
    minFontSize: TextUnit = 11.sp,
) {
    var size by remember(text, fontSize) { mutableStateOf(fontSize) }
    var fits by remember(text, fontSize) { mutableStateOf(false) }
    // Past the smallest readable size the figure goes onto a second line rather than being cut off.
    var wrap by remember(text, fontSize) { mutableStateOf(false) }
    Text(
        text = text,
        style = style,
        fontSize = size,
        fontWeight = fontWeight,
        color = color,
        maxLines = if (wrap) 2 else 1,
        softWrap = wrap,
        overflow = TextOverflow.Clip,
        // Nothing is drawn while still searching for a size, so it does not visibly jump.
        modifier = modifier.drawWithContent { if (fits) drawContent() },
        onTextLayout = { layout ->
            if (layout.didOverflowWidth && size.value > minFontSize.value) {
                size = (size.value * 0.9f).coerceAtLeast(minFontSize.value).sp
            } else if (layout.didOverflowWidth && !wrap) {
                wrap = true
            } else {
                fits = true
            }
        },
    )
}
