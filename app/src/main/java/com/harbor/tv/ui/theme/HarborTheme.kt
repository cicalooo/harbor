package com.harbor.tv.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Typography
import androidx.tv.material3.darkColorScheme
import com.harbor.tv.data.settings.HarborThemePreset

data class HarborPalette(
    val bg: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceHighlight: Color,
    val border: Color,
    val accent: Color,
    val accentSoft: Color,
    val onAccent: Color,
    val primaryContainer: Color,
    val hdrSafeAccent: Color,
)

fun HarborThemePreset.toPalette(): HarborPalette = when (this) {
    HarborThemePreset.HARBOR_CYAN -> HarborPalette(
        bg = Color(0xFF0E1014),
        surface = Color(0xFF181B22),
        surfaceElevated = Color(0xFF202530),
        surfaceHighlight = Color(0xFF282F3D),
        border = Color(0xFF2A3140),
        accent = Color(0xFF24B9FA),
        accentSoft = Color(0xFF1474A8),
        onAccent = Color(0xFF06131F),
        primaryContainer = Color(0xFF10374F),
        hdrSafeAccent = Color(0xFF5CA4C7),
    )
    HarborThemePreset.MIDNIGHT_AMBER -> HarborPalette(
        bg = Color(0xFF100E0C),
        surface = Color(0xFF1A1612),
        surfaceElevated = Color(0xFF251F19),
        surfaceHighlight = Color(0xFF322A21),
        border = Color(0xFF3B3126),
        accent = Color(0xFFF59E0B),
        accentSoft = Color(0xFFB45309),
        onAccent = Color(0xFF1A1002),
        primaryContainer = Color(0xFF452706),
        hdrSafeAccent = Color(0xFFC28E3A),
    )
    HarborThemePreset.EMERALD_SLATE -> HarborPalette(
        bg = Color(0xFF0B1210),
        surface = Color(0xFF131D1A),
        surfaceElevated = Color(0xFF1B2924),
        surfaceHighlight = Color(0xFF24362F),
        border = Color(0xFF2B3F37),
        accent = Color(0xFF34D399),
        accentSoft = Color(0xFF059669),
        onAccent = Color(0xFF041D14),
        primaryContainer = Color(0xFF0B3B2B),
        hdrSafeAccent = Color(0xFF55A888),
    )
    HarborThemePreset.CRIMSON_NOIR -> HarborPalette(
        bg = Color(0xFF120C0E),
        surface = Color(0xFF1C1317),
        surfaceElevated = Color(0xFF281A20),
        surfaceHighlight = Color(0xFF35222A),
        border = Color(0xFF3F2831),
        accent = Color(0xFFF43F5E),
        accentSoft = Color(0xFFBE123C),
        onAccent = Color(0xFF1E050A),
        primaryContainer = Color(0xFF4A101E),
        hdrSafeAccent = Color(0xFFC25B6D),
    )
    HarborThemePreset.AMETHYST_DUSK -> HarborPalette(
        bg = Color(0xFF0F0D15),
        surface = Color(0xFF181523),
        surfaceElevated = Color(0xFF221E32),
        surfaceHighlight = Color(0xFF2D2742),
        border = Color(0xFF362F4E),
        accent = Color(0xFFA78BFA),
        accentSoft = Color(0xFF7C3AED),
        onAccent = Color(0xFF150C2B),
        primaryContainer = Color(0xFF2E1E59),
        hdrSafeAccent = Color(0xFF8C7AC2),
    )
    HarborThemePreset.PURE_OLED -> HarborPalette(
        bg = Color(0xFF000000),
        surface = Color(0xFF101215),
        surfaceElevated = Color(0xFF191C21),
        surfaceHighlight = Color(0xFF242830),
        border = Color(0xFF2B303A),
        accent = Color(0xFFE2E8F0),
        accentSoft = Color(0xFF94A3B8),
        onAccent = Color(0xFF090B0E),
        primaryContainer = Color(0xFF2A313D),
        hdrSafeAccent = Color(0xFFA8ADB8),
    )
}

object HarborColors {
    /** App logo color stays constant regardless of theme choice. */
    val LogoCyan = Color(0xFF24B9FA)

    internal var activePalette by mutableStateOf(HarborThemePreset.HARBOR_CYAN.toPalette())

    val Bg: Color get() = activePalette.bg
    val Surface: Color get() = activePalette.surface
    val SurfaceElevated: Color get() = activePalette.surfaceElevated
    val SurfaceHighlight: Color get() = activePalette.surfaceHighlight
    val Border: Color get() = activePalette.border
    val Cyan: Color get() = activePalette.accent
    val CyanSoft: Color get() = activePalette.accentSoft
    val OnAccent: Color get() = activePalette.onAccent
    val HdrSafeAccent: Color get() = activePalette.hdrSafeAccent

    val TextPrimary = Color(0xFFECEFF4)
    val TextSecondary = Color(0xFF9AA3B2)
    val TextMuted = Color(0xFF6B7382)
    val HdrSafeText = Color(0xFFA8ADB8)
    val Success = Color(0xFF34D399)
    val Warning = Color(0xFFFBBF24)
    val Danger = Color(0xFFF87171)
    val BadgeDv = Color(0xFF9D4EDD)
    val BadgeHdr = Color(0xFFF59E0B)
    val Badge4k = Color(0xFF24B9FA)
}

private val HarborTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.4).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        lineHeight = 22.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 19.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.5.sp,
        lineHeight = 19.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
        lineHeight = 14.sp,
    ),
)

val LocalHarborPalette = staticCompositionLocalOf { HarborThemePreset.HARBOR_CYAN.toPalette() }

@Composable
fun HarborTheme(
    themePreset: HarborThemePreset = HarborThemePreset.HARBOR_CYAN,
    content: @Composable () -> Unit,
) {
    val palette = remember(themePreset) { themePreset.toPalette() }
    SideEffect {
        if (HarborColors.activePalette != palette) {
            HarborColors.activePalette = palette
        }
    }
    val colorScheme = remember(palette) {
        darkColorScheme(
            primary = palette.accent,
            onPrimary = palette.onAccent,
            primaryContainer = palette.primaryContainer,
            onPrimaryContainer = HarborColors.TextPrimary,
            secondary = palette.accentSoft,
            onSecondary = HarborColors.TextPrimary,
            background = palette.bg,
            onBackground = HarborColors.TextPrimary,
            surface = palette.surface,
            onSurface = HarborColors.TextPrimary,
            surfaceVariant = palette.surfaceElevated,
            onSurfaceVariant = HarborColors.TextSecondary,
            border = palette.border,
            error = HarborColors.Danger,
        )
    }
    CompositionLocalProvider(LocalHarborPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = HarborTypography,
            content = content,
        )
    }
}
