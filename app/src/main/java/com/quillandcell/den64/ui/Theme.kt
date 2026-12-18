package com.quillandcell.den64.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb

/**
 * The Den family palette, shared with Cartridge Den so every Quill and Cell emulator looks and
 * feels the same. Fixed on purpose: no wallpaper-based dynamic colour, no light variant.
 */
object Den {
    val BG = Color(0xFF11152E)
    val SURFACE = Color(0xFF1B2148)
    val SURFACE_2 = Color(0xFF252C58)
    val LOGO_BG = Color(0xFF161B3D)
    val ACCENT = Color(0xFFE8B24A)
    val ACCENT_2 = Color(0xFF5EBCB2)
    val PATCH = Color(0xFF3FA39A)
    val TEXT = Color(0xFFF4F4F8)
    val TEXT_DIM = Color(0xFFA0A0B4)
    val ON_ACCENT = Color(0xFF11152E)
    val DANGER = Color(0xFFF87171)
    val PURPLE = Color(0xFFC98BDB)
    val CORAL = Color(0xFFF08A5D)
}

/** "More from the Den" (DenFamily, a View-based shared file) drawn in Den64's colours. */
val DenFamilyStyle = com.quillandcell.den64.den.DenFamily.Style(
    surface = Den.SURFACE.toArgb(),
    text = Den.TEXT.toArgb(),
    textDim = Den.TEXT_DIM.toArgb(),
    accent = Den.ACCENT.toArgb(),
    onAccent = Den.ON_ACCENT.toArgb(),
)

private val DenScheme = darkColorScheme(
    primary = Den.ACCENT,
    onPrimary = Den.ON_ACCENT,
    primaryContainer = Den.SURFACE_2,
    onPrimaryContainer = Den.ACCENT,
    secondary = Den.ACCENT_2,
    onSecondary = Den.ON_ACCENT,
    secondaryContainer = Den.SURFACE_2,
    onSecondaryContainer = Den.TEXT,
    tertiary = Den.PURPLE,
    background = Den.BG,
    onBackground = Den.TEXT,
    surface = Den.BG,
    onSurface = Den.TEXT,
    surfaceVariant = Den.SURFACE_2,
    onSurfaceVariant = Den.TEXT_DIM,
    surfaceContainerLowest = Den.BG,
    surfaceContainerLow = Den.SURFACE,
    surfaceContainer = Den.SURFACE,
    surfaceContainerHigh = Den.SURFACE,
    surfaceContainerHighest = Den.SURFACE_2,
    outline = Den.TEXT_DIM,
    outlineVariant = Den.SURFACE_2,
    error = Den.DANGER,
)

@Composable
fun Den64Theme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DenScheme, content = content)
}
