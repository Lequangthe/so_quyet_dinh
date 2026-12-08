package com.gv.soquyetdinh.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF0A7D5F),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD8F3E8),
    onPrimaryContainer = Color(0xFF00382A),
    secondaryContainer = Color(0xFFE8EEEC),
    onSecondaryContainer = Color(0xFF35403B),
    surface = Color(0xFFFFFFFF),
    background = Color(0xFFF3F6F4),
    surfaceVariant = Color(0xFFE8EEEC),
    outlineVariant = Color(0xFFDCE3DF)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF81CBB0),
    onPrimary = Color(0xFF00382A),
    primaryContainer = Color(0xFF00513F),
    onPrimaryContainer = Color(0xFF9DE8CE),
    surface = Color(0xFF101413),
    background = Color(0xFF101413)
)

@Composable
fun SqdTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content
    )
}