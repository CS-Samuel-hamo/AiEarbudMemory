package com.aiearbudmemory.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val ColorScheme = lightColorScheme(
    primary = Color(0xFF176B5B),
    secondary = Color(0xFF6750A4),
    tertiary = Color(0xFF7D5260),
    surface = Color(0xFFFCFCFC),
    background = Color(0xFFF7F8FA)
)

@Composable
fun AiEarbudMemoryTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ColorScheme,
        typography = MaterialTheme.typography,
        content = content
    )
}

