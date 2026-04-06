package com.medlenssafe.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val DarkColors = darkColorScheme(
    primary = PrimaryTealDark,
    onPrimary = DarkNavy,
    secondary = PrimaryTeal,
    background = DarkNavy,
    onBackground = SurfaceLight,
    surface = SurfaceDark,
    onSurface = SurfaceLight,
    primaryContainer = Color(0xFF003D36),
    secondaryContainer = Color(0xFF1A3D38),
    surfaceContainerHigh = Color(0xFF1E252D),
    surfaceContainerHighest = Color(0xFF262E38),
    error = Color(0xFFCF6679),
)

private val LightColors = lightColorScheme(
    primary = PrimaryTeal,
    onPrimary = Color.White,
    secondary = PrimaryTealDark,
    background = Color(0xFFF5F8FA),
    onBackground = DarkNavy,
    surface = Color.White,
    onSurface = DarkNavy,
    primaryContainer = Color(0xFFB2DFDB),
    secondaryContainer = Color(0xFFE0F2F1),
    surfaceContainerHigh = Color(0xFFECF0F2),
    surfaceContainerHighest = Color(0xFFE3E8EB),
    error = Color(0xFFB00020),
)

@Composable
fun MedLensSafeTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColors
        else -> LightColors
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        content = content,
    )
}
