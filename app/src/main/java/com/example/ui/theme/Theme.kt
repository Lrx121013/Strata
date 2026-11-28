package com.example.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.example.data.model.ColorPaletteStyle
import com.example.data.model.ThemeMode

private val DarkConsoleScheme = darkColorScheme(
    primary = DarkConsolePrimary,
    onPrimary = DarkConsoleOnPrimary,
    primaryContainer = DarkConsolePrimaryContainer,
    onPrimaryContainer = DarkConsoleOnPrimaryContainer,
    secondary = DarkConsoleSecondary,
    onSecondary = DarkConsoleOnSecondary,
    secondaryContainer = DarkConsoleSecondaryContainer,
    onSecondaryContainer = DarkConsoleOnSecondaryContainer,
    tertiary = DarkConsoleTertiary,
    background = DarkConsoleBackground,
    onBackground = DarkConsoleOnBackground,
    surface = DarkConsoleSurface,
    onSurface = DarkConsoleOnSurface,
    surfaceVariant = DarkConsoleSurfaceVariant,
    onSurfaceVariant = DarkConsoleOnSurfaceVariant,
    surfaceContainerLow = DarkConsoleSurface,
    surfaceContainer = DarkConsoleSurfaceContainer,
    surfaceContainerHigh = DarkConsoleSurfaceVariant,
    outline = DarkConsoleOutline,
    outlineVariant = DarkConsoleOutlineVariant,
    error = StatusStopped
)

private val LightConsoleScheme = lightColorScheme(
    primary = LightConsolePrimary,
    onPrimary = LightConsoleOnPrimary,
    primaryContainer = LightConsolePrimaryContainer,
    onPrimaryContainer = LightConsoleOnPrimaryContainer,
    secondary = LightConsoleSecondary,
    onSecondary = LightConsoleOnSecondary,
    secondaryContainer = LightConsoleSecondaryContainer,
    onSecondaryContainer = LightConsoleOnSecondaryContainer,
    tertiary = LightConsoleTertiary,
    background = LightConsoleBackground,
    onBackground = LightConsoleOnBackground,
    surface = LightConsoleSurface,
    onSurface = LightConsoleOnSurface,
    surfaceVariant = LightConsoleSurfaceVariant,
    onSurfaceVariant = LightConsoleOnSurfaceVariant,
    surfaceContainerLow = LightConsoleSurface,
    surfaceContainer = LightConsoleSurfaceContainer,
    surfaceContainerHigh = LightConsoleSurfaceVariant,
    outline = LightConsoleOutline,
    outlineVariant = LightConsoleOutlineVariant,
    error = StatusStopped
)

val StrataShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun StrataTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    paletteStyle: ColorPaletteStyle = ColorPaletteStyle.DYNAMIC,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDarkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val context = LocalContext.current
    val colorScheme = when {
        paletteStyle == ColorPaletteStyle.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (useDarkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        useDarkTheme -> DarkConsoleScheme
        else -> LightConsoleScheme
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !useDarkTheme
            insetsController.isAppearanceLightNavigationBars = !useDarkTheme
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = StrataTypography,
        shapes = StrataShapes,
        content = content
    )
}
