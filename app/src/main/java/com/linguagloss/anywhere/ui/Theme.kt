package com.linguagloss.anywhere.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

private val Light = lightColorScheme(
    primary = Color(0xFF1F6F5E), onPrimary = Color.White,
    primaryContainer = Color(0xFFC8EEE3), onPrimaryContainer = Color(0xFF00201A),
    secondary = Color(0xFF4A6360), onSecondary = Color.White,
    secondaryContainer = Color(0xFFCDE8E3), onSecondaryContainer = Color(0xFF05201C),
    background = Color(0xFFF5FAF8), onBackground = Color(0xFF171D1B),
    surface = Color(0xFFF5FAF8), onSurface = Color(0xFF171D1B),
    surfaceVariant = Color(0xFFDBE5E1), onSurfaceVariant = Color(0xFF3F4946),
    surfaceContainerHigh = Color(0xFFE3ECE8),
    outline = Color(0xFF6F7976), error = Color(0xFFBA1A1A),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF7CD6BE), onPrimary = Color(0xFF00382D),
    primaryContainer = Color(0xFF005143), onPrimaryContainer = Color(0xFFC8EEE3),
    secondary = Color(0xFFB1CCC7), onSecondary = Color(0xFF1C3531),
    secondaryContainer = Color(0xFF334B47), onSecondaryContainer = Color(0xFFCDE8E3),
    background = Color(0xFF0E1513), onBackground = Color(0xFFDEE4E1),
    surface = Color(0xFF0E1513), onSurface = Color(0xFFDEE4E1),
    surfaceVariant = Color(0xFF3F4946), onSurfaceVariant = Color(0xFFBFC9C5),
    surfaceContainerHigh = Color(0xFF1E2825),
    outline = Color(0xFF899390), error = Color(0xFFFFB4AB),
)

/**
 * Tema Material 3 (verde menta) claro/oscuro. La raíz es una [Surface]: así LocalContentColor
 * pasa a onBackground y NINGÚN texto queda negro sobre fondo oscuro. Los colores de la interfaz
 * salen siempre de MaterialTheme.colorScheme (nunca valores fijos).
 */
@Composable
fun LinguaGlossTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground,
            content = content,
        )
    }
}
