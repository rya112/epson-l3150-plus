package io.github.rya112.l3150plus.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Light = lightColorScheme(
    primary = Color(0xFF0B4F5C), onPrimary = Color.White,
    primaryContainer = Color(0xFFCDE9EB), onPrimaryContainer = Color(0xFF062F37),
    secondaryContainer = Color(0xFFCDE9EB), onSecondaryContainer = Color(0xFF062F37),
    background = Color(0xFFEEF1F1), onBackground = Color(0xFF15201F),
    surface = Color(0xFFEEF1F1), onSurface = Color(0xFF15201F),
    surfaceVariant = Color(0xFFDDE4E4), onSurfaceVariant = Color(0xFF465352),
    surfaceContainer = Color.White, surfaceContainerHigh = Color.White, surfaceContainerLow = Color.White,
    outline = Color(0xFF7A8887), outlineVariant = Color(0xFFCBD4D3),
    error = Color(0xFFB3261E),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF8AD1D9), onPrimary = Color(0xFF05343D),
    primaryContainer = Color(0xFF174A54), onPrimaryContainer = Color(0xFFD5F2F4),
    secondaryContainer = Color(0xFF174A54), onSecondaryContainer = Color(0xFFD5F2F4),
    background = Color(0xFF0F1616), onBackground = Color(0xFFE2E9E8),
    surface = Color(0xFF0F1616), onSurface = Color(0xFFE2E9E8),
    surfaceVariant = Color(0xFF2B3636), onSurfaceVariant = Color(0xFFB5C2C1),
    surfaceContainer = Color(0xFF1A2323), surfaceContainerHigh = Color(0xFF223030), surfaceContainerLow = Color(0xFF1A2323),
    outline = Color(0xFF879594), outlineVariant = Color(0xFF374443),
)

@Composable
fun PlusTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}
