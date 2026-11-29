package com.ledgerflow.app.ui.components

import com.ledgerflow.app.i18n.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ledgerflow.app.ui.theme.BorderSubtle
import com.ledgerflow.app.ui.theme.EmeraldPrimary
import com.ledgerflow.app.ui.theme.MutedSlate
import com.ledgerflow.app.ui.theme.OnEmerald
import com.ledgerflow.app.ui.theme.RoseOutflow
import com.ledgerflow.app.ui.theme.SlateInk
import com.ledgerflow.app.ui.theme.SlateTint

/*
 * The shared layout vocabulary. Spacing is in steps of four: 16dp from the screen edge and inside a
 * card, 12dp between cards, 24dp between groups.
 */
object Spacing {
    val screen = 16.dp
    val betweenCards = 12.dp
    val betweenGroups = 24.dp
}

/** The top bar every main screen uses: menu or back, the title, then the screen's own actions. */
@Composable
fun ScreenHeader(
    title: String,
    onNavigate: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    navigationIcon: ImageVector = Icons.Outlined.Menu,
    navigationLabel: String = tr("Open menu"),
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onNavigate) {
            Icon(navigationIcon, contentDescription = navigationLabel, tint = SlateInk)
        }
        Column(modifier = Modifier.weight(1f).padding(start = 4.dp)) {
            Text(
                title,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = SlateInk,
                modifier = Modifier.semantics { heading() },
            )
            if (subtitle != null) Text(subtitle, fontSize = 12.sp, color = MutedSlate)
        }
        actions()
    }
}

/** A card with its title inside, and optionally a link to the full screen. */
@Composable
fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
    borderColor: Color = BorderSubtle,
    content: @Composable ColumnScope.() -> Unit,
) {
    CleanCard(modifier = modifier, padding = 0.dp, borderColor = borderColor) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = SlateInk,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            if (actionText != null && onAction != null) {
                TextButton(onClick = onAction) { Text(actionText, fontSize = 13.sp) }
            }
        }
        Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp), content = content)
    }
}

/** A titled group: a small heading above one bordered card whose rows are separated by lines. */
@Composable
fun SettingsGroup(
    title: String,
    modifier: Modifier = Modifier,
    footnote: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            title,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = MutedSlate,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp).semantics { heading() },
        )
        CleanCard(padding = 0.dp, content = content)
        if (footnote != null) {
            Text(
                footnote,
                fontSize = 12.sp,
                color = MutedSlate,
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp),
            )
        }
    }
}

/** The line between two rows of a group, inset to line up with their text. */
@Composable
fun RowDivider() {
    HorizontalDivider(color = BorderSubtle, modifier = Modifier.padding(start = 64.dp))
}

@Composable
private fun RowIcon(icon: ImageVector, danger: Boolean) {
    Box(
        modifier = Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(SlateTint),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = if (danger) RoseOutflow else SlateInk, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun RowScope.RowText(title: String, subtitle: String?, danger: Boolean) {
    Column(modifier = Modifier.weight(1f)) {
        Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = if (danger) RoseOutflow else SlateInk)
        if (subtitle != null) Text(subtitle, fontSize = 12.sp, color = MutedSlate)
    }
}

/** A row that opens something. [value] shows the current choice at the end. */
@Composable
fun ActionRow(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit,
    subtitle: String? = null,
    value: String? = null,
    enabled: Boolean = true,
    danger: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 64.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        RowIcon(icon, danger)
        RowText(title, subtitle, danger)
        if (value != null) Text(value, fontSize = 13.sp, color = MutedSlate)
        Icon(
            Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = MutedSlate,
            modifier = Modifier.size(20.dp),
        )
    }
}

/** A row that turns something on or off; the whole row is the switch. */
@Composable
fun SwitchRow(
    icon: ImageVector,
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .heightIn(min = 64.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        RowIcon(icon, danger = false)
        RowText(title, subtitle, danger = false)
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** A tick box with its explanation; the whole row toggles it. */
@Composable
fun CheckRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onCheckedChange)
            .heightIn(min = 48.dp)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = SlateInk)
            if (subtitle != null) Text(subtitle, fontSize = 12.sp, color = MutedSlate)
        }
    }
}

/** The one main action of a form. */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth().heightIn(min = 50.dp),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary, contentColor = OnEmerald),
    ) {
        Text(text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}
