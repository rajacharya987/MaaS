package com.wiperspace.maas.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val DarkColorScheme = darkColorScheme(
    primary = MaaSGreen,
    onPrimary = Color(0xFF000000),
    primaryContainer = MaaSGreenDark,
    onPrimaryContainer = MaaSGreen,
    secondary = MaaSBlue,
    onSecondary = MaaSWhite,
    background = MaaSBackground,
    onBackground = MaaSWhite,
    surface = MaaSSurface,
    onSurface = MaaSWhite,
    surfaceVariant = MaaSSurfaceElevated,
    onSurfaceVariant = MaaSTextMuted,
    outline = MaaSSurfaceBorder,
    error = MaaSCrimson,
    onError = MaaSWhite
)

@Composable
fun MaaSMobileTheme(
    content: @Composable () -> Unit
) {
    val colorScheme = DarkColorScheme
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = MaaSBackground.toArgb()
            window.navigationBarColor = MaaSBackground.toArgb()
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = false
            WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars = false
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}