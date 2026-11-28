package com.example.docscanner.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val NpcInk = Color(0xFF121212)
val NpcCharcoal = Color(0xFF1E1E1E)
val NpcYellow = Color(0xFFFFC400)
val NpcCream = Color(0xFFFFF8E7)

private val NpcColors = darkColorScheme(
    primary = NpcYellow,
    onPrimary = NpcInk,
    secondary = NpcYellow,
    onSecondary = NpcInk,
    background = NpcInk,
    onBackground = NpcCream,
    surface = NpcCharcoal,
    onSurface = NpcCream,
    surfaceVariant = Color(0xFF2A2A2A),
    onSurfaceVariant = Color(0xFFCFC8B8)
)

@Composable
fun NpcTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = NpcColors, content = content)
}
