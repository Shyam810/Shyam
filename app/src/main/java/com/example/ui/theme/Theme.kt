package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val LightLavenderScheme = lightColorScheme(
    primary = LavenderPrimary,
    onPrimary = LavenderOnPrimary,
    primaryContainer = LavenderPrimarySoft,
    onPrimaryContainer = LavenderOnContainer,
    secondary = LavenderSecondary,
    onSecondary = Color.White,
    secondaryContainer = LavenderSecondaryContainer,
    onSecondaryContainer = LavenderOnSecondaryContainer,
    tertiary = LavenderTertiary,
    onTertiary = Color.White,
    tertiaryContainer = LavenderTertiaryContainer,
    onTertiaryContainer = LavenderOnTertiaryContainer,
    background = SurfaceMist,
    onBackground = InkPrimary,
    surface = SurfacePure,
    onSurface = InkPrimary,
    surfaceVariant = SurfaceVariantLav,
    onSurfaceVariant = InkSecondary,
    outline = OutlineLavender,
    outlineVariant = OutlineSoft,
    error = StatusRejectedFg,
    onError = Color.White,
    errorContainer = StatusRejectedBg,
    onErrorContainer = StatusRejectedFg,
    surfaceContainerLowest = SurfacePure,
    surfaceContainerLow = Color(0xFFFCFBFF),
    surfaceContainer = SurfaceMist,
    surfaceContainerHigh = Color(0xFFF1EDFD),
    surfaceContainerHighest = SurfaceVariantLav
)

private val DarkLavenderScheme = darkColorScheme(
    primary = DarkLavenderPrimary,
    onPrimary = Color(0xFF1D134B),
    primaryContainer = Color(0xFF3E3191),
    onPrimaryContainer = LavenderPrimarySoft,
    secondary = LavenderSecondary,
    onSecondary = Color(0xFF1D134B),
    secondaryContainer = DarkSurfaceHigh,
    onSecondaryContainer = DarkInk,
    tertiary = Color(0xFF5EEAD4),
    onTertiary = Color(0xFF042F2E),
    tertiaryContainer = Color(0xFF115E59),
    onTertiaryContainer = Color(0xFFCCFBF1),
    background = DarkSurface,
    onBackground = DarkInk,
    surface = DarkSurfaceContainer,
    onSurface = DarkInk,
    surfaceVariant = DarkSurfaceHigh,
    onSurfaceVariant = DarkInkSecondary,
    outline = DarkOutline,
    outlineVariant = Color(0xFF2D254D),
    error = Color(0xFFFCA5A5),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF7F1D1D),
    onErrorContainer = Color(0xFFFEE2E2)
)

val ShyamPrintShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun ShyamPrintTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkLavenderScheme else LightLavenderScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = ShyamPrintTypography,
        shapes = ShyamPrintShapes,
        content = content
    )
}
