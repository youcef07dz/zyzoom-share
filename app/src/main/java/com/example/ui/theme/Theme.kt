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

private val DarkColorScheme = darkColorScheme(
    primary = ZyzoomBlueLight,
    onPrimary = Color(0xFF00245E),
    primaryContainer = ZyzoomBlueContainerDark,
    onPrimaryContainer = ZyzoomBlueContainer,
    secondary = ZyzoomEmeraldLight,
    onSecondary = Color(0xFF003828),
    secondaryContainer = ZyzoomEmeraldContainerDark,
    onSecondaryContainer = ZyzoomEmeraldContainer,
    tertiary = ZyzoomAmberLight,
    onTertiary = Color(0xFF471800),
    tertiaryContainer = ZyzoomAmberContainerDark,
    onTertiaryContainer = ZyzoomAmberContainer,
    background = DarkBackground,
    onBackground = DarkTextPrimary,
    surface = DarkSurface,
    onSurface = DarkTextPrimary,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkTextSecondary,
    outline = DarkOutline,
    error = StatusErrorDark,
    onError = Color(0xFF4A0000),
)

private val LightColorScheme = lightColorScheme(
    primary = ZyzoomBlue,
    onPrimary = Color.White,
    primaryContainer = ZyzoomBlueContainer,
    onPrimaryContainer = ZyzoomBlueDeep,
    secondary = ZyzoomEmerald,
    onSecondary = Color.White,
    secondaryContainer = ZyzoomEmeraldContainer,
    onSecondaryContainer = ZyzoomEmeraldDeep,
    tertiary = ZyzoomAmber,
    onTertiary = Color.White,
    tertiaryContainer = ZyzoomAmberContainer,
    onTertiaryContainer = ZyzoomAmberDeep,
    background = LightBackground,
    onBackground = LightTextPrimary,
    surface = LightSurface,
    onSurface = LightTextPrimary,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightTextSecondary,
    outline = LightOutline,
    error = StatusError,
    onError = Color.White,
)

val ZyzoomShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun ZyzoomShareTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    // Use intentional brand palette so SEND (blue), RECEIVE (emerald), and HTTP HOST (amber)
    // remain instantly recognizable across devices and Android versions.
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = ZyzoomTypography,
        shapes = ZyzoomShapes,
        content = content,
    )
}
