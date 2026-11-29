package com.ledgerflow.app.ui.components

import com.ledgerflow.app.i18n.tr
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.outlined.Shield
import androidx.core.graphics.toColorInt
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CardGiftcard
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Coffee
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.DirectionsTransit
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Flight
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Hotel
import androidx.compose.material.icons.outlined.LocalGasStation
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material.icons.outlined.Spa
import androidx.compose.material.icons.outlined.WorkOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ledgerflow.app.ui.theme.BorderSubtle
import com.ledgerflow.app.ui.theme.EmeraldDark
import com.ledgerflow.app.ui.theme.EmeraldPrimary
import com.ledgerflow.app.ui.theme.EmeraldSoft
import com.ledgerflow.app.ui.theme.LedgerThemeColors
import com.ledgerflow.app.ui.theme.MutedSlate
import com.ledgerflow.app.ui.theme.SkySoft
import com.ledgerflow.app.ui.theme.SkySync
import com.ledgerflow.app.ui.theme.SlateInk
import com.ledgerflow.app.ui.theme.SlateTint
import com.ledgerflow.app.ui.theme.SurfaceCard
import com.ledgerflow.app.ui.theme.AmberSoft
import com.ledgerflow.app.ui.theme.AmberWarn

@Composable
fun CleanCard(
    modifier: Modifier = Modifier,
    containerColor: Color = SurfaceCard,
    borderColor: Color = BorderSubtle,
    padding: Dp = 16.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = containerColor,
            border = BorderStroke(1.dp, borderColor),
        ) {
            Column(modifier = Modifier.padding(padding), content = content)
        }
    } else {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = containerColor,
            border = BorderStroke(1.dp, borderColor),
        ) {
            Column(modifier = Modifier.padding(padding), content = content)
        }
    }
}

@Composable
fun StatusPill(
    text: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    dotColor: Color? = null,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (dotColor != null) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                )
            }
            Text(
                text = text,
                color = contentColor,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun SyncBadge(
    isOnline: Boolean,
    hasCloudSession: Boolean,
    pendingCount: Int,
) {
    val (label, bg, fg, dot) = when {
        !isOnline -> Quad(tr("Offline Local"), SlateTint, MutedSlate, MutedSlate)
        hasCloudSession && pendingCount == 0 -> Quad(tr("Vault Synced"), EmeraldSoft, EmeraldDark, EmeraldPrimary)
        hasCloudSession -> Quad(tr("Syncing (%s)", pendingCount), SkySoft, SkySync, SkySync)
        else -> Quad(tr("Local Vault"), EmeraldSoft, EmeraldDark, EmeraldPrimary)
    }
    StatusPill(text = label, containerColor = bg, contentColor = fg, dotColor = dot)
}

@Composable
fun SourceTagBadge(sourceTag: String, paymentAppName: String = "") {
    val palette = LedgerThemeColors
    val cleanApp = paymentAppName.trim()
    val (label, bg, fg) = when {
        cleanApp.isNotEmpty() -> Triple(cleanApp, SkySoft, SkySync)
        sourceTag == "GPAY_AUTO" -> Triple(tr("Auto-Detected"), SkySoft, SkySync)
        sourceTag == "BANK_SYNC" -> Triple(tr("Bank Auto"), EmeraldSoft, EmeraldDark)
        sourceTag == "PLANNED" -> Triple(tr("Planned"), palette.indigoSoft, palette.indigoStrong)
        sourceTag == "IMPORT" -> Triple(tr("Imported"), AmberSoft, AmberWarn)
        else -> return
    }
    StatusPill(text = label, containerColor = bg, contentColor = fg)
}

fun categoryIcon(iconKey: String): ImageVector = when (iconKey) {
    "cafe", "coffee" -> Icons.Outlined.Coffee
    "restaurant", "dining" -> Icons.Outlined.Restaurant
    "shopping_cart" -> Icons.Outlined.ShoppingCart
    "shopping_bag" -> Icons.Outlined.ShoppingBag
    "fuel", "local_gas_station" -> Icons.Outlined.LocalGasStation
    "directions_car", "car" -> Icons.Outlined.DirectionsCar
    "directions_transit" -> Icons.Outlined.DirectionsTransit
    "auto_awesome" -> Icons.Outlined.AutoAwesome
    "home" -> Icons.Outlined.Home
    "bolt", "utilities" -> Icons.Outlined.Bolt
    "build", "maintenance" -> Icons.Outlined.Build
    "payments", "debt" -> Icons.Outlined.Payments
    "medical_services" -> Icons.Outlined.MedicalServices
    "security", "insurance" -> Icons.Outlined.Security
    "movie" -> Icons.Outlined.Movie
    "flight" -> Icons.Outlined.Flight
    "hotel", "hostel" -> Icons.Outlined.Hotel
    "school" -> Icons.Outlined.School
    "menu_book", "book", "books" -> Icons.AutoMirrored.Outlined.MenuBook
    "fitness_center", "fitness" -> Icons.Outlined.FitnessCenter
    "spa" -> Icons.Outlined.Spa
    "work" -> Icons.Outlined.WorkOutline
    "gift", "card_giftcard" -> Icons.Outlined.CardGiftcard
    "credit_card" -> Icons.Outlined.CreditCard
    "loan" -> Icons.AutoMirrored.Outlined.ReceiptLong
    "bank" -> Icons.Outlined.AccountBalance
    "savings" -> Icons.Outlined.Savings
    "shield" -> Icons.Outlined.Shield
    "trending" -> Icons.AutoMirrored.Outlined.TrendingUp
    "flag" -> Icons.Outlined.Flag
    "checklist", "shopping_list" -> Icons.Outlined.Checklist
    else -> Icons.Outlined.Category
}

@Composable
fun CategoryIconBadge(
    iconKey: String,
    tintHex: String = "#059669",
    size: Dp = 40.dp,
) {
    val isDark = LedgerThemeColors.isDark
    val rawColor = runCatching { Color(tintHex.toColorInt()) }.getOrDefault(EmeraldPrimary)
    val color = if (isDark && (tintHex.equals("#475569", ignoreCase = true) || tintHex.equals("#64748B", ignoreCase = true))) {
        Color(0xFF94A3B8)
    } else {
        rawColor
    }
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(12.dp))
            .background(color.copy(alpha = if (isDark) 0.22f else 0.12f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = categoryIcon(iconKey),
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
fun SectionHeader(
    title: String,
    actionText: String? = null,
    onActionClick: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            color = SlateInk,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
        )
        if (actionText != null && onActionClick != null) {
            Surface(
                onClick = onActionClick,
                color = Color.Transparent,
            ) {
                Text(
                    text = actionText,
                    color = EmeraldPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(vertical = 4.dp, horizontal = 2.dp),
                )
            }
        }
    }
}

private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

@Composable
fun EmptyPlaceholder(title: String, subtitle: String) {
    CleanCard {
        Text(text = title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = SlateInk)
        Spacer(Modifier.width(4.dp))
        Text(text = subtitle, fontSize = 13.sp, color = MutedSlate, modifier = Modifier.padding(top = 4.dp))
    }
}
