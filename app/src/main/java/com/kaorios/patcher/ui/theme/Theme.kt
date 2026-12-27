package com.kaorios.patcher.ui.theme

import android.app.Activity
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.kaorios.patcher.data.settings.EditorPrefs
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.Colors
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.theme.defaultTextStyles

val LocalIsPatcherDarkTheme = compositionLocalOf { false }

/**
 * MIUIX / HyperOS reactive theme driven by [EditorPrefs.themeOverride].
 * Uses pure black (`#000000`) OLED background with `#1C1C1E` cards in dark mode,
 * and `#F7F7F7` background with `#FFFFFF` cards in light mode.
 */
@Composable
fun KaoriosPatcherTheme(
    content: @Composable () -> Unit
) {
    val ctx = LocalContext.current
    val prefs by remember(ctx) { EditorPrefs.flow(ctx) }.collectAsState(initial = EditorPrefs.Snapshot())
    val systemDark = isSystemInDarkTheme()
    val darkTheme = when (prefs.themeOverride) {
        "dark" -> true
        "light" -> false
        else -> systemDark
    }
    val mode = when (prefs.themeOverride) {
        "dark" -> ColorSchemeMode.Dark
        "light" -> ColorSchemeMode.Light
        else -> ColorSchemeMode.System
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !darkTheme
            insetsController.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    val controller = remember(mode) { ThemeController(mode) }
    val textStyles = remember { defaultTextStyles() }

    MiuixTheme(controller = controller, textStyles = textStyles) {
        val baseColors = MiuixTheme.colorScheme
        val colors = if (darkTheme) {
            baseColors.copy(
                primary = MiBlueDark,
                onPrimary = Color.White,
                background = HyperDarkBackground,
                onBackground = HyperDarkOnSurface,
                onBackgroundVariant = HyperDarkOnSurfaceSecondary,
                surface = HyperDarkSurface,
                onSurface = HyperDarkOnSurface,
                onSurfaceSecondary = HyperDarkOnSurfaceSecondary,
                surfaceVariant = HyperDarkSurfaceVariant,
                surfaceContainer = HyperDarkSurface,
                surfaceContainerHigh = HyperDarkSurfaceVariant,
                surfaceContainerHighest = Color(0xFF3A3A3C),
                dividerLine = HyperDarkDivider,
                error = HyperRed,
                onError = Color.White
            )
        } else {
            baseColors.copy(
                primary = MiBlue,
                onPrimary = Color.White,
                background = HyperLightBackground,
                onBackground = HyperLightOnSurface,
                onBackgroundVariant = HyperLightOnSurfaceSecondary,
                surface = HyperLightSurface,
                onSurface = HyperLightOnSurface,
                onSurfaceSecondary = HyperLightOnSurfaceSecondary,
                surfaceVariant = HyperLightSurfaceVariant,
                surfaceContainer = HyperLightSurface,
                surfaceContainerHigh = HyperLightBackground,
                surfaceContainerHighest = HyperLightSurfaceVariant,
                dividerLine = HyperLightDivider,
                error = HyperRed,
                onError = Color.White
            )
        }

        val indication = LocalIndication.current
        MiuixTheme(colors = colors, textStyles = textStyles) {
            val materialColors = remember(colors, darkTheme) { colors.toMaterialColors(darkTheme) }
            val materialTypography = remember(textStyles) { textStyles.toMaterialTypography() }
            CompositionLocalProvider(LocalIsPatcherDarkTheme provides darkTheme) {
                MaterialTheme(
                    colorScheme = materialColors,
                    typography = materialTypography
                ) {
                    CompositionLocalProvider(LocalIndication provides indication, content = content)
                }
            }
        }
    }
}

private fun Colors.toMaterialColors(dark: Boolean): ColorScheme {
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primary.copy(alpha = if (dark) 0.22f else 0.13f),
        onPrimaryContainer = primary,
        secondary = secondary,
        onSecondary = onSecondary,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer,
        tertiary = HyperCyan,
        onTertiary = Color.White,
        tertiaryContainer = HyperCyan.copy(alpha = if (dark) 0.22f else 0.13f),
        onTertiaryContainer = if (dark) Color(0xFF6CE5FF) else Color(0xFF007792),
        background = background,
        onBackground = onBackground,
        surface = surface,
        onSurface = onSurface,
        surfaceVariant = surfaceVariant,
        onSurfaceVariant = onSurfaceSecondary,
        surfaceTint = primary,
        surfaceBright = surfaceContainerHighest,
        surfaceDim = surfaceContainer,
        surfaceContainerLowest = if (dark) HyperDarkBackground else HyperLightSurface,
        surfaceContainerLow = background,
        surfaceContainer = surfaceContainer,
        surfaceContainerHigh = surfaceContainerHigh,
        surfaceContainerHighest = surfaceContainerHighest,
        inverseSurface = onSurface,
        inverseOnSurface = surface,
        inversePrimary = primaryVariant,
        outline = if (dark) Color(0x33FFFFFF) else Color(0x24000000),
        outlineVariant = dividerLine,
        scrim = windowDimming,
        error = error,
        onError = onError,
        errorContainer = if (dark) Color(0xFF3A1210) else Color(0xFFFEE4E2),
        onErrorContainer = if (dark) Color(0xFFFCA5A5) else Color(0xFFB42318)
    )
}
