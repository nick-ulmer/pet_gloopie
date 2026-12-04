package com.example.pet_gloopie.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val GloopieDarkColorScheme = darkColorScheme(
    primary = AquaPrimary,
    onPrimary = Color(0xFF03233A),
    primaryContainer = AquaDeep,
    onPrimaryContainer = AquaSoft,
    secondary = CoralPrimo,
    onSecondary = Color(0xFF3F001D),
    secondaryContainer = Color(0xFF5D1333),
    onSecondaryContainer = CoralSoft,
    tertiary = SeafoamMint,
    onTertiary = Color(0xFF00382B),
    background = DeepOceanBg,
    onBackground = Color(0xFFF0F6FF),
    surface = OceanSurface,
    onSurface = Color(0xFFF0F6FF),
    surfaceVariant = OceanSurfaceVariant,
    onSurfaceVariant = Color(0xFFBBD0EC),
)

private val GloopieLightColorScheme = lightColorScheme(
    primary = Color(0xFF0077C2),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD0EEFF),
    onPrimaryContainer = Color(0xFF002642),
    secondary = Color(0xFFD63070),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFD8E6),
    onSecondaryContainer = Color(0xFF4A0020),
    tertiary = Color(0xFF00876C),
    background = Color(0xFFF3F9FF),
    onBackground = Color(0xFF0F1D2E),
    surface = Color.White,
    onSurface = Color(0xFF0F1D2E),
    surfaceVariant = Color(0xFFE3EEF9),
    onSurfaceVariant = Color(0xFF3E526B),
)

@Composable
fun Pet_gloopieTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) GloopieDarkColorScheme else GloopieLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content,
    )
}
