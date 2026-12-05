package com.pocketrdp.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColors = darkColorScheme(
    primary = Color(0xFF5EEAD4),
    onPrimary = Color(0xFF04201B),
    secondary = Color(0xFF94A3B8),
    background = Color(0xFF0F1115),
    onBackground = Color(0xFFE5E7EB),
    surface = Color(0xFF161A22),
    onSurface = Color(0xFFE5E7EB),
    surfaceVariant = Color(0xFF1E242E),
    onSurfaceVariant = Color(0xFFA8B3C4),
    error = Color(0xFFF87171)
)

@Composable
fun PocketRdpTheme(content: @Composable () -> Unit) {
    // 远程工具固定深色，避免横屏刺眼
    MaterialTheme(colorScheme = DarkColors, content = content)
}
