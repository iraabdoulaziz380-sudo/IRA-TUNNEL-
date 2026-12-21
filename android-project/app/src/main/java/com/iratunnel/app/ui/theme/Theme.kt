package com.iratunnel.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object IraColors {
    val DeepBlack = Color(0xFF04070D)
    val MidnightBlue = Color(0xFF08101E)
    val SurfaceDark = Color(0xFF0D1829)
    val SurfaceElevated = Color(0xFF122138)
    val BorderDark = Color(0xFF1C3254)
    val ElectricBlue = Color(0xFF1D6BFF)
    val CyanGlow = Color(0xFF00E5FF)
    val TextPrimary = Color(0xFFF0F6FC)
    val TextSecondary = Color(0xFF8FA7C6)
    val SuccessGreen = Color(0xFF16C784)
    val WarningAmber = Color(0xFFF59E0B)
    val DangerRed = Color(0xFFEF4444)
}

private val IraDarkScheme = darkColorScheme(
    primary = IraColors.ElectricBlue,
    onPrimary = Color.White,
    secondary = IraColors.CyanGlow,
    onSecondary = IraColors.DeepBlack,
    background = IraColors.DeepBlack,
    onBackground = IraColors.TextPrimary,
    surface = IraColors.MidnightBlue,
    onSurface = IraColors.TextPrimary,
    surfaceVariant = IraColors.SurfaceDark,
    onSurfaceVariant = IraColors.TextSecondary,
    outline = IraColors.BorderDark,
    error = IraColors.DangerRed,
    onError = Color.White
)

private val IraLightScheme = lightColorScheme(
    primary = IraColors.ElectricBlue,
    onPrimary = Color.White,
    secondary = Color(0xFF0099B8),
    onSecondary = Color.White,
    background = Color(0xFFF3F7FC),
    onBackground = Color(0xFF091322),
    surface = Color.White,
    onSurface = Color(0xFF091322),
    surfaceVariant = Color(0xFFE7EFFA),
    onSurfaceVariant = Color(0xFF475B75),
    outline = Color(0xFFCBD8EA),
    error = IraColors.DangerRed,
    onError = Color.White
)

@Composable
fun IraTunnelTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) IraDarkScheme else IraLightScheme,
        content = content
    )
}
