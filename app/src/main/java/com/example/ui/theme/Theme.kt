package com.example.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.example.domain.model.ThemeMode

private val MasarDarkColorScheme = darkColorScheme(
    primary = MasarPrimaryDark,
    onPrimary = MasarOnPrimaryDark,
    primaryContainer = MasarPrimaryContainerDark,
    onPrimaryContainer = MasarOnPrimaryContainerDark,
    secondary = MasarSecondaryDark,
    onSecondary = MasarOnSecondaryDark,
    secondaryContainer = MasarSecondaryContainerDark,
    onSecondaryContainer = MasarOnSecondaryContainerDark,
    tertiary = MasarTertiaryDark,
    onTertiary = MasarOnTertiaryDark,
    tertiaryContainer = MasarTertiaryContainerDark,
    onTertiaryContainer = MasarOnTertiaryContainerDark,
    background = MasarBackgroundDark,
    onBackground = MasarOnBackgroundDark,
    surface = MasarSurfaceDark,
    onSurface = MasarOnSurfaceDark,
    surfaceVariant = MasarSurfaceVariantDark,
    onSurfaceVariant = MasarOnSurfaceVariantDark,
    surfaceContainer = MasarSurfaceContainerDark,
    surfaceContainerHigh = MasarSurfaceContainerHighDark,
    outline = MasarOutlineDark
)

private val MasarLightColorScheme = lightColorScheme(
    primary = MasarPrimaryLight,
    onPrimary = MasarOnPrimaryLight,
    primaryContainer = MasarPrimaryContainerLight,
    onPrimaryContainer = MasarOnPrimaryContainerLight,
    secondary = MasarSecondaryLight,
    onSecondary = MasarOnSecondaryLight,
    secondaryContainer = MasarSecondaryContainerLight,
    onSecondaryContainer = MasarOnSecondaryContainerLight,
    tertiary = MasarTertiaryLight,
    onTertiary = MasarOnTertiaryLight,
    tertiaryContainer = MasarTertiaryContainerLight,
    onTertiaryContainer = MasarOnTertiaryContainerLight,
    background = MasarBackgroundLight,
    onBackground = MasarOnBackgroundLight,
    surface = MasarSurfaceLight,
    onSurface = MasarOnSurfaceLight,
    surfaceVariant = MasarSurfaceVariantLight,
    onSurfaceVariant = MasarOnSurfaceVariantLight,
    surfaceContainer = MasarSurfaceContainerLight,
    surfaceContainerHigh = MasarSurfaceContainerHighLight,
    outline = MasarOutlineLight
)

val MasarShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

val LocalMasarSemantics = staticCompositionLocalOf { LightMasarSemanticColors }

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun MasarTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }

    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> MasarDarkColorScheme
        else -> MasarLightColorScheme
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val activity = view.context.findActivity() ?: return@SideEffect
            val insetsController = WindowCompat.getInsetsController(activity.window, view)
            insetsController.isAppearanceLightStatusBars = !darkTheme
            insetsController.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    val semantics = if (darkTheme) DarkMasarSemanticColors else LightMasarSemanticColors

    // Enforce 100% Arabic RTL layout direction globally across Masar
    CompositionLocalProvider(
        LocalLayoutDirection provides LayoutDirection.Rtl,
        LocalMasarSemantics provides semantics
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = MasarTypography,
            shapes = MasarShapes,
            content = content
        )
    }
}
