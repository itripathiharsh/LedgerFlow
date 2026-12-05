package com.ledgerflow.app.ui.theme

import com.ledgerflow.app.i18n.tr
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Shapes
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object ThemeModes {
    const val SYSTEM = "SYSTEM"
    const val LIGHT = "LIGHT"
    const val FLOW_DARK = "FLOW_DARK"
    const val PREMIUM_DARK = "PREMIUM_DARK"

    fun normalize(raw: String?): String = when (raw?.trim()?.uppercase()) {
        LIGHT -> LIGHT
        FLOW_DARK, "DARK", "GREEN_DARK" -> FLOW_DARK
        PREMIUM_DARK, "BLACK", "BLACK_DARK", "AMOLED" -> PREMIUM_DARK
        else -> SYSTEM
    }

    fun displayLabel(mode: String): String = when (normalize(mode)) {
        LIGHT -> tr("Light")
        FLOW_DARK -> tr("Flow Dark")
        PREMIUM_DARK -> tr("Premium Black")
        else -> tr("System")
    }
}

@Immutable
data class LedgerPalette(
    val isDark: Boolean,
    val isBlack: Boolean,
    val background: Color,
    val surface: Color,
    val border: Color,
    val tint: Color,
    val emeraldPrimary: Color,
    val emeraldStrong: Color,
    val emeraldSoft: Color,
    val ink: Color,
    val muted: Color,
    val roseOutflow: Color,
    val roseSoft: Color,
    val skySync: Color,
    val skySoft: Color,
    val amberWarn: Color,
    val amberSoft: Color,
    val indigoSoft: Color,
    val indigoStrong: Color,
    val outflowBar: Color,
    val calcOpContainer: Color,
    val heatmapLevels: List<Color>,
    // Text and icons drawn on top of a solid accent fill.
    val onEmerald: Color,
    val onRose: Color,
    val onAmber: Color,
    // Chart series in fixed order: first (money in, needs), second (money out), third, fourth.
    // Checked for colour-blind separation and contrast against each theme's card surface.
    val chartSeries: List<Color> = listOf(
        Color(0xFF047857),
        Color(0xFFC2410C),
        Color(0xFF2563EB),
        Color(0xFFD97706),
        Color(0xFF7C3AED),
    ),
)

private val DarkChartSeries = listOf(
    Color(0xFF059669),
    Color(0xFFEA580C),
    Color(0xFF3B82F6),
    Color(0xFFD97706),
    Color(0xFF8B5CF6),
)

val LightLedgerPalette = LedgerPalette(
    isDark = false,
    isBlack = false,
    background = Color(0xFFF8FAFC),
    surface = Color(0xFFFFFFFF),
    border = Color(0xFFE2E8F0),
    tint = Color(0xFFF1F5F9),
    emeraldPrimary = Color(0xFF047857),
    emeraldStrong = Color(0xFF065F46),
    emeraldSoft = Color(0xFFECFDF5),
    ink = Color(0xFF0F172A),
    muted = Color(0xFF526074),
    roseOutflow = Color(0xFFBE123C),
    roseSoft = Color(0xFFFFF1F2),
    skySync = Color(0xFF0369A1),
    skySoft = Color(0xFFF0F9FF),
    amberWarn = Color(0xFFB45309),
    amberSoft = Color(0xFFFFFBEB),
    indigoSoft = Color(0xFFEEF2FF),
    indigoStrong = Color(0xFF4338CA),
    outflowBar = Color(0xFF8190A6),
    calcOpContainer = Color(0xFFE0E7FF),
    heatmapLevels = listOf(
        Color(0xFFF1F5F9),
        Color(0xFFD1FAE5),
        Color(0xFF6EE7B7),
        Color(0xFF10B981),
        Color(0xFF047857),
    ),
    onEmerald = Color.White,
    onRose = Color.White,
    onAmber = Color.White,
)

// Flow Mode: Emerald-tinted Slate Dark
val FlowDarkLedgerPalette = LedgerPalette(
    isDark = true,
    isBlack = false,
    background = Color(0xFF071310),
    surface = Color(0xFF0F201B),
    border = Color(0xFF1D3830),
    tint = Color(0xFF152B24),
    emeraldPrimary = Color(0xFF10B981),
    emeraldStrong = Color(0xFF34D399),
    emeraldSoft = Color(0xFF0D382B),
    ink = Color(0xFFECFDF5),
    muted = Color(0xFF8FB3A5),
    roseOutflow = Color(0xFFFB7185),
    roseSoft = Color(0xFF3B1622),
    skySync = Color(0xFF38BDF8),
    skySoft = Color(0xFF0E293D),
    amberWarn = Color(0xFFFBBF24),
    amberSoft = Color(0xFF3A280E),
    indigoSoft = Color(0xFF182A36),
    indigoStrong = Color(0xFFA5B4FC),
    outflowBar = Color(0xFF3E5E53),
    calcOpContainer = Color(0xFF17362C),
    heatmapLevels = listOf(
        Color(0xFF152B24),
        Color(0xFF064E3B),
        Color(0xFF065F46),
        Color(0xFF059669),
        Color(0xFF10B981),
    ),
    onEmerald = Color(0xFF042419),
    onRose = Color(0xFF3B0A14),
    onAmber = Color(0xFF2B1C08),
    chartSeries = DarkChartSeries,
)

// Premium Black: Pure OLED Matte Black
val BlackDarkLedgerPalette = LedgerPalette(
    isDark = true,
    isBlack = true,
    background = Color(0xFF000000),
    surface = Color(0xFF0D0D11),
    border = Color(0xFF23232C),
    tint = Color(0xFF16161D),
    emeraldPrimary = Color(0xFF10B981),
    emeraldStrong = Color(0xFF34D399),
    emeraldSoft = Color(0xFF08221A),
    ink = Color(0xFFFAFAFA),
    muted = Color(0xFF9CA3AF),
    roseOutflow = Color(0xFFFB7185),
    roseSoft = Color(0xFF2D0F18),
    skySync = Color(0xFF38BDF8),
    skySoft = Color(0xFF0B1E2E),
    amberWarn = Color(0xFFFBBF24),
    amberSoft = Color(0xFF2B1C08),
    indigoSoft = Color(0xFF161830),
    indigoStrong = Color(0xFFA5B4FC),
    outflowBar = Color(0xFF3F3F46),
    calcOpContainer = Color(0xFF191924),
    heatmapLevels = listOf(
        Color(0xFF16161D),
        Color(0xFF064E3B),
        Color(0xFF065F46),
        Color(0xFF059669),
        Color(0xFF10B981),
    ),
    onEmerald = Color(0xFF042419),
    onRose = Color(0xFF3B0A14),
    onAmber = Color(0xFF2B1C08),
    chartSeries = DarkChartSeries,
)

val LocalLedgerPalette = staticCompositionLocalOf { LightLedgerPalette }

val LedgerThemeColors: LedgerPalette
    @Composable
    @ReadOnlyComposable
    get() = LocalLedgerPalette.current

val AlabasterBg: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalLedgerPalette.current.background

val SurfaceCard: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalLedgerPalette.current.surface

val BorderSubtle: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalLedgerPalette.current.border

val SlateTint: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalLedgerPalette.current.tint

val EmeraldPrimary: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalLedgerPalette.current.emeraldPrimary

val EmeraldDark: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalLedgerPalette.current.emeraldStrong

val EmeraldSoft: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalLedgerPalette.current.emeraldSoft

val SlateInk: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalLedgerPalette.current.ink

val MutedSlate: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalLedgerPalette.current.muted

val RoseOutflow: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalLedgerPalette.current.roseOutflow

val RoseSoft: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalLedgerPalette.current.roseSoft

val SkySync: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalLedgerPalette.current.skySync

val SkySoft: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalLedgerPalette.current.skySoft

val AmberWarn: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalLedgerPalette.current.amberWarn

val AmberSoft: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalLedgerPalette.current.amberSoft

val OnEmerald: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalLedgerPalette.current.onEmerald

val OnRose: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalLedgerPalette.current.onRose

val OnAmber: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalLedgerPalette.current.onAmber

val TabularStyle = TextStyle(fontFeatureSettings = "tnum")

private fun buildColorScheme(p: LedgerPalette) = if (p.isDark) {
    darkColorScheme(
        primary = p.emeraldPrimary,
        onPrimary = Color(0xFF042419),
        primaryContainer = p.emeraldSoft,
        onPrimaryContainer = p.emeraldStrong,
        secondary = p.ink,
        onSecondary = p.background,
        secondaryContainer = p.emeraldSoft,
        onSecondaryContainer = p.emeraldStrong,
        tertiary = p.skySync,
        onTertiary = p.background,
        tertiaryContainer = p.skySoft,
        onTertiaryContainer = p.skySync,
        background = p.background,
        onBackground = p.ink,
        surface = p.surface,
        onSurface = p.ink,
        surfaceVariant = p.tint,
        onSurfaceVariant = p.muted,
        surfaceTint = Color.Transparent,
        surfaceContainerLowest = p.background,
        surfaceContainerLow = p.background,
        surfaceContainer = p.surface,
        surfaceContainerHigh = p.surface,
        surfaceContainerHighest = p.tint,
        inverseSurface = p.tint,
        inverseOnSurface = p.ink,
        outline = p.border,
        outlineVariant = p.border,
        error = p.roseOutflow,
        onError = p.onRose,
        errorContainer = p.roseSoft,
        onErrorContainer = p.roseOutflow,
    )
} else {
    lightColorScheme(
        primary = p.emeraldPrimary,
        onPrimary = Color.White,
        primaryContainer = p.emeraldSoft,
        onPrimaryContainer = p.emeraldStrong,
        secondary = p.ink,
        onSecondary = Color.White,
        secondaryContainer = p.emeraldSoft,
        onSecondaryContainer = p.emeraldStrong,
        tertiary = p.skySync,
        onTertiary = Color.White,
        tertiaryContainer = p.skySoft,
        onTertiaryContainer = p.skySync,
        background = p.background,
        onBackground = p.ink,
        surface = p.surface,
        onSurface = p.ink,
        surfaceVariant = p.tint,
        onSurfaceVariant = p.muted,
        surfaceTint = Color.Transparent,
        surfaceContainerLowest = p.surface,
        surfaceContainerLow = p.background,
        surfaceContainer = p.surface,
        surfaceContainerHigh = p.surface,
        surfaceContainerHighest = p.tint,
        inverseSurface = p.ink,
        inverseOnSurface = Color.White,
        outline = p.border,
        outlineVariant = p.border,
        error = p.roseOutflow,
        onError = p.onRose,
        errorContainer = p.roseSoft,
        onErrorContainer = p.roseOutflow,
    )
}

/*
 * Line height follows the font size. Screens set their own sizes, and a fixed line height (Material's
 * default is 24sp) would leave small labels floating in tall rows.
 */
private fun type(size: Int, weight: FontWeight = FontWeight.Normal, spacing: Double = 0.0) = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = 1.35.em,
    letterSpacing = spacing.sp,
)

private val AppTypography = Typography(
    displayLarge = type(44, FontWeight.Bold, -1.0),
    displayMedium = type(36, FontWeight.Bold, -0.8),
    displaySmall = type(32, FontWeight.Bold, -0.6),
    headlineLarge = type(30, FontWeight.Bold, -0.6),
    headlineMedium = type(22, FontWeight.Bold, -0.3),
    headlineSmall = type(20, FontWeight.Bold, -0.2),
    titleLarge = type(20, FontWeight.Bold, -0.2),
    titleMedium = type(16, FontWeight.SemiBold),
    titleSmall = type(14, FontWeight.SemiBold),
    bodyLarge = type(15),
    bodyMedium = type(14),
    bodySmall = type(12),
    labelLarge = type(14, FontWeight.SemiBold),
    labelMedium = type(12, FontWeight.Medium),
    labelSmall = type(11, FontWeight.SemiBold),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun resolveLedgerPalette(themeMode: String): LedgerPalette {
    val systemDark = isSystemInDarkTheme()
    return resolveLedgerPalette(themeMode = themeMode, systemDark = systemDark)
}

fun resolveLedgerPalette(themeMode: String, systemDark: Boolean): LedgerPalette {
    return when (ThemeModes.normalize(themeMode)) {
        ThemeModes.LIGHT -> LightLedgerPalette
        ThemeModes.FLOW_DARK -> FlowDarkLedgerPalette
        ThemeModes.PREMIUM_DARK -> BlackDarkLedgerPalette
        else -> if (systemDark) FlowDarkLedgerPalette else LightLedgerPalette
    }
}

@Composable
fun resolveIsDarkTheme(themeMode: String): Boolean = resolveLedgerPalette(themeMode).isDark

@Composable
fun LedgerFlowTheme(
    palette: LedgerPalette = LightLedgerPalette,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalLedgerPalette provides palette) {
        MaterialTheme(
            colorScheme = buildColorScheme(palette),
            typography = AppTypography,
            shapes = AppShapes,
            content = content,
        )
    }
}
