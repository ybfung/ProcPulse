package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Immutable
data class TelemetryColors(
    val cpuAccent: Color,
    val ramAccent: Color,
    val warnAccent: Color,
    val dangerAccent: Color,
    val fgBadgeBg: Color,
    val fgBadgeText: Color,
    val bgBadgeBg: Color,
    val bgBadgeText: Color,
    val cardBorder: Color,
    val chartGrid: Color
)

val LocalTelemetryColors = staticCompositionLocalOf {
    TelemetryColors(
        cpuAccent = ElectricCyan,
        ramAccent = ElectricEmerald,
        warnAccent = TelemetryAmber,
        dangerAccent = CriticalCoral,
        fgBadgeBg = DeepCyanContainer,
        fgBadgeText = ElectricCyan,
        bgBadgeBg = ObsidianSurfaceHigh,
        bgBadgeText = TextOnDarkSecondary,
        cardBorder = ObsidianOutline,
        chartGrid = Color(0xFF1E293B)
    )
}

private val DarkTelemetryScheme = darkColorScheme(
    primary = ElectricCyan,
    onPrimary = Color(0xFF002026),
    primaryContainer = DeepCyanContainer,
    onPrimaryContainer = Color(0xFFB3F5FF),
    secondary = ElectricEmerald,
    onSecondary = Color(0xFF00210E),
    secondaryContainer = DeepEmeraldContainer,
    onSecondaryContainer = Color(0xFFA7F7C5),
    tertiary = TelemetryAmber,
    onTertiary = Color(0xFF281900),
    tertiaryContainer = DeepAmberContainer,
    onTertiaryContainer = Color(0xFFFFDF9B),
    error = CriticalCoral,
    onError = Color(0xFF2B0002),
    errorContainer = DeepCoralContainer,
    onErrorContainer = Color(0xFFFFDAD6),
    background = ObsidianBg,
    onBackground = TextOnDarkPrimary,
    surface = ObsidianSurface,
    onSurface = TextOnDarkPrimary,
    surfaceVariant = ObsidianSurfaceVariant,
    onSurfaceVariant = TextOnDarkSecondary,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianSurfaceVariant,
    surfaceContainerHigh = ObsidianSurfaceHigh,
    surfaceContainerHighest = Color(0xFF29364B),
    outline = ObsidianOutline,
    outlineVariant = Color(0xFF1F2B3D)
)

private val LightTelemetryScheme = lightColorScheme(
    primary = LightCyanPrimary,
    onPrimary = Color.White,
    primaryContainer = LightCyanContainer,
    onPrimaryContainer = Color(0xFF002730),
    secondary = LightEmeraldSecondary,
    onSecondary = Color.White,
    secondaryContainer = LightEmeraldContainer,
    onSecondaryContainer = Color(0xFF002110),
    tertiary = LightAmberTertiary,
    onTertiary = Color.White,
    tertiaryContainer = LightAmberContainer,
    onTertiaryContainer = Color(0xFF311D00),
    error = LightCoralError,
    onError = Color.White,
    errorContainer = LightCoralContainer,
    onErrorContainer = Color(0xFF410002),
    background = LightSlateBg,
    onBackground = TextOnLightPrimary,
    surface = LightSurface,
    onSurface = TextOnLightPrimary,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = TextOnLightSecondary,
    surfaceContainerLowest = LightSurface,
    surfaceContainerLow = Color(0xFFF8FAFD),
    surfaceContainer = LightSurfaceVariant,
    surfaceContainerHigh = LightSurfaceHigh,
    surfaceContainerHighest = Color(0xFFD0DEEE),
    outline = LightOutline,
    outlineVariant = Color(0xFFD6E2EF)
)

val ProcPulseShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

enum class ThemeMode { DARK, LIGHT, SYSTEM }

@Composable
fun ProcPulseTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }

    val colorScheme = if (isDark) DarkTelemetryScheme else LightTelemetryScheme
    val telemetryColors = if (isDark) {
        TelemetryColors(
            cpuAccent = ElectricCyan,
            ramAccent = ElectricEmerald,
            warnAccent = TelemetryAmber,
            dangerAccent = CriticalCoral,
            fgBadgeBg = DeepCyanContainer,
            fgBadgeText = ElectricCyan,
            bgBadgeBg = ObsidianSurfaceHigh,
            bgBadgeText = TextOnDarkSecondary,
            cardBorder = ObsidianOutline,
            chartGrid = Color(0xFF1F2D42)
        )
    } else {
        TelemetryColors(
            cpuAccent = LightCyanPrimary,
            ramAccent = LightEmeraldSecondary,
            warnAccent = LightAmberTertiary,
            dangerAccent = LightCoralError,
            fgBadgeBg = LightCyanContainer,
            fgBadgeText = LightCyanPrimary,
            bgBadgeBg = LightSurfaceHigh,
            bgBadgeText = TextOnLightSecondary,
            cardBorder = LightOutline,
            chartGrid = Color(0xFFD5E1EE)
        )
    }

    CompositionLocalProvider(LocalTelemetryColors provides telemetryColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = ProcPulseTypography,
            shapes = ProcPulseShapes,
            content = content
        )
    }
}
