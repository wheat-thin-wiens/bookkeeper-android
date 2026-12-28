package dev.bookkeeper.android.core.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val LightColors = lightColorScheme(
    primary = Color(0xFF4F5D3A),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD2E2B5),
    onPrimaryContainer = Color(0xFF101D03),
    secondary = Color(0xFF6B5B45),
    onSecondary = Color.White,
    background = Color(0xFFFAF8F3),
    surface = Color(0xFFFAF8F3),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFB6C69B),
    onPrimary = Color(0xFF233012),
    primaryContainer = Color(0xFF394625),
    onPrimaryContainer = Color(0xFFD2E2B5),
    secondary = Color(0xFFD7C4A8),
    onSecondary = Color(0xFF3A2E1D),
    background = Color(0xFF141310),
    surface = Color(0xFF141310),
)

@Composable
fun BookkeeperTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && darkTheme -> dynamicDarkColorScheme(context)
        dynamicColor && !darkTheme -> dynamicLightColorScheme(context)
        darkTheme -> DarkColors
        else -> LightColors
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content,
    )
}
