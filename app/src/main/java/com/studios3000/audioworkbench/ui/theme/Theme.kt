package com.studios3000.audioworkbench.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// 3000 Studios premium dark palette.
val AwBackground = Color(0xFF080B16)
val AwPanel = Color(0xFF101728)
val AwPanelRaised = Color(0xFF182238)
val AwElectricBlue = Color(0xFF008CFF)
val AwPlasmaCyan = Color(0xFF00F5FF)
val AwNeonPurple = Color(0xFF9D4DFF)
val AwHotMagenta = Color(0xFFFF2DAA)
val AwCyberGreen = Color(0xFFB6FF42)
val AwAmber = Color(0xFFFFB000)
val AwDanger = Color(0xFFFF365E)
val AwText = Color(0xFFF4F8FF)
val AwMuted = Color(0xFF9AA7C2)
val AwBorder = Color(0xFF26314D)

private val AwColorScheme = darkColorScheme(
    primary = AwElectricBlue,
    onPrimary = Color.White,
    secondary = AwPlasmaCyan,
    onSecondary = Color(0xFF001018),
    tertiary = AwNeonPurple,
    onTertiary = Color.White,
    background = AwBackground,
    onBackground = AwText,
    surface = AwPanel,
    onSurface = AwText,
    surfaceVariant = AwPanelRaised,
    onSurfaceVariant = AwMuted,
    outline = AwBorder,
    error = AwDanger,
    onError = Color.White
)

@Composable
fun AudioWorkbenchTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = AwColorScheme, content = content)
}
