package com.jkbms.logger.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val TealPrimary = Color(0xFF0F766E)
val TealContainer = Color(0xFFCCFBF1)
val OnTealContainer = Color(0xFF134E4A)

val ChargeGreen = Color(0xFF15803D)
val ChargeGreenBg = Color(0xFFDCFCE7)
val DischargeOrange = Color(0xFFC2410C)
val DischargeOrangeBg = Color(0xFFFFEDD5)
val IdleGray = Color(0xFF475569)
val IdleGrayBg = Color(0xFFF1F5F9)
val AlarmRed = Color(0xFFB91C1C)
val AlarmRedBg = Color(0xFFFEE2E2)
val MinCellBlue = Color(0xFF1D4ED8)
val MinCellBlueBg = Color(0xFFDBEAFE)
val MaxCellAmber = Color(0xFFB45309)
val MaxCellAmberBg = Color(0xFFFEF3C7)

private val AppLightColors = lightColorScheme(
    primary = TealPrimary,
    onPrimary = Color.White,
    primaryContainer = TealContainer,
    onPrimaryContainer = OnTealContainer,
    secondary = Color(0xFF0369A1),
    onSecondary = Color.White,
    background = Color(0xFFF8FAFC),
    onBackground = Color(0xFF0F172A),
    surface = Color.White,
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFF1F5F9),
    onSurfaceVariant = Color(0xFF475569),
    error = AlarmRed
)

@Composable
fun JkBmsLoggerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AppLightColors,
        content = content
    )
}
