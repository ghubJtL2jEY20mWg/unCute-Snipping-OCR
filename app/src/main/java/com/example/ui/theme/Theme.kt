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

private val DarkColors = darkColorScheme(
    primary = YellowBright,
    onPrimary = YellowOnBright,
    primaryContainer = YellowContainerDark,
    onPrimaryContainer = YellowContainerLight,
    secondary = YellowPrimary,
    onSecondary = YellowOnBright,
    background = SlateBgDark,
    onBackground = SlateTextDark,
    surface = SlateSurfaceDark,
    onSurface = SlateTextDark,
    surfaceVariant = SlateSurfaceHighDark,
    onSurfaceVariant = SlateMutedDark,
    outline = SlateOutlineDark,
    error = ErrorAccent
)

private val LightColors = lightColorScheme(
    primary = YellowPrimary,
    onPrimary = Color.White,
    primaryContainer = YellowContainerLight,
    onPrimaryContainer = YellowOnBright,
    secondary = YellowBright,
    onSecondary = YellowOnBright,
    background = SlateBgLight,
    onBackground = SlateTextLight,
    surface = SlateSurfaceLight,
    onSurface = SlateTextLight,
    surfaceVariant = SlateSurfaceHighLight,
    onSurfaceVariant = SlateMutedLight,
    outline = SlateOutlineLight,
    error = ErrorAccent
)

private val SnipShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(8.dp),
    large = RoundedCornerShape(10.dp)
)

@Composable
fun SnipTextTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colors = if (darkTheme) DarkColors else LightColors
    MaterialTheme(
        colorScheme = colors,
        typography = SnipTypography,
        shapes = SnipShapes,
        content = content
    )
}
