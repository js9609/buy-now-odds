package com.js9609.buynowodds.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class OddsColorPalette(
    val positive: Color,
    val positiveContainer: Color,
    val negative: Color,
    val negativeContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val neutral: Color,
    val neutralContainer: Color,
)

private val LightOddsPalette = OddsColorPalette(
    positive = Color(0xFF0A6E4B),
    positiveContainer = Color(0xFFE0F5EC),
    negative = Color(0xFFB3261E),
    negativeContainer = Color(0xFFFCE8E6),
    warning = Color(0xFF8C4F00),
    warningContainer = Color(0xFFFFF3DC),
    neutral = Color(0xFF3E4C5E),
    neutralContainer = Color(0xFFE9EEF5),
)

private val DarkOddsPalette = OddsColorPalette(
    positive = Color(0xFF6FE3B5),
    positiveContainer = Color(0xFF103528),
    negative = Color(0xFFFF9B96),
    negativeContainer = Color(0xFF3E191A),
    warning = Color(0xFFFFCA74),
    warningContainer = Color(0xFF3B290E),
    neutral = Color(0xFFCBD5E1),
    neutralContainer = Color(0xFF232E3E),
)

val LocalOddsColors = staticCompositionLocalOf { LightOddsPalette }

private val LightColors = lightColorScheme(
    primary = Color(0xFF1459D9),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE7FF),
    onPrimaryContainer = Color(0xFF0A2A66),
    secondary = Color(0xFF3E5673),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE2EBF6),
    onSecondaryContainer = Color(0xFF1C3048),
    surface = Color(0xFFF7F9FC),
    surfaceVariant = Color(0xFFE9EEF5),
    background = Color(0xFFF7F9FC),
    onSurface = Color(0xFF111827),
    onSurfaceVariant = Color(0xFF4B596B),
    outline = Color(0xFFCBD5E1),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF7AA7FF),
    onPrimary = Color(0xFF072356),
    primaryContainer = Color(0xFF1C3B78),
    onPrimaryContainer = Color(0xFFDCE7FF),
    secondary = Color(0xFFA7BCD6),
    onSecondary = Color(0xFF12263C),
    secondaryContainer = Color(0xFF1E3249),
    onSecondaryContainer = Color(0xFFD3E4F7),
    surface = Color(0xFF0F141C),
    surfaceVariant = Color(0xFF1B2330),
    background = Color(0xFF0F141C),
    onSurface = Color(0xFFF1F5F9),
    onSurfaceVariant = Color(0xFFA3B2C6),
    outline = Color(0xFF334155),
)

@Composable
fun BuyNowOddsTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val palette = if (darkTheme) DarkOddsPalette else LightOddsPalette
    CompositionLocalProvider(LocalOddsColors provides palette) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            content = content,
        )
    }
}
