package com.fatcorn753.tabiato.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// アプリアイコンの深い藍 (#1B3A4B) とメッシュのミント (#4FC3A1) を軸にした配色。
private val DeepTeal = Color(0xFF1B3A4B)
private val TealPrimary = Color(0xFF1E6B5B)
private val MintAccent = Color(0xFF4FC3A1)
private val SoftMintContainer = Color(0xFFD2F3E8)
private val WarmAmber = Color(0xFFD97706)
private val WarmAmberContainer = Color(0xFFFEF3C7)

private val LightColors = lightColorScheme(
    primary = TealPrimary,
    onPrimary = Color.White,
    primaryContainer = SoftMintContainer,
    onPrimaryContainer = DeepTeal,
    secondary = DeepTeal,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD7E5EC),
    onSecondaryContainer = DeepTeal,
    tertiary = WarmAmber,
    onTertiary = Color.White,
    tertiaryContainer = WarmAmberContainer,
    onTertiaryContainer = Color(0xFF451A03),
    background = Color(0xFFF6F8F7),
    onBackground = Color(0xFF151D1B),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF151D1B),
    surfaceVariant = Color(0xFFE7EFEC),
    onSurfaceVariant = Color(0xFF40504B),
    outline = Color(0xFF70827C),
    outlineVariant = Color(0xFFC5D3CE),
)

private val DarkColors = darkColorScheme(
    primary = MintAccent,
    onPrimary = Color(0xFF00382B),
    primaryContainer = Color(0xFF0D4F41),
    onPrimaryContainer = SoftMintContainer,
    secondary = Color(0xFFA9C7D6),
    onSecondary = Color(0xFF102A37),
    secondaryContainer = DeepTeal,
    onSecondaryContainer = Color(0xFFD7E5EC),
    tertiary = Color(0xFFFBBF24),
    onTertiary = Color(0xFF451A03),
    tertiaryContainer = Color(0xFF6B3E07),
    onTertiaryContainer = WarmAmberContainer,
    background = Color(0xFF0F1514),
    onBackground = Color(0xFFE3EAE7),
    surface = Color(0xFF161E1C),
    onSurface = Color(0xFFE3EAE7),
    surfaceVariant = Color(0xFF23302D),
    onSurfaceVariant = Color(0xFFAEBFBA),
    outline = Color(0xFF7B8E88),
    outlineVariant = Color(0xFF33423E),
)

@Composable
fun TabiatoTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}
