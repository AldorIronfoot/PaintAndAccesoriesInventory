package com.aldorironfoot.paintaccesoriesinventory.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val DarkColorScheme = darkColorScheme(
    primary = SteelBright,
    onPrimary = SteelInk,
    primaryContainer = SteelContainer,
    onPrimaryContainer = SteelPale,
    secondary = SlateBright,
    onSecondary = SlateInk,
    secondaryContainer = SlateContainer,
    onSecondaryContainer = SlatePale,
    tertiary = AquaBright,
    onTertiary = AquaInk,
    tertiaryContainer = AquaContainer,
    onTertiaryContainer = AquaPale,
    background = Nearly,
    onBackground = TextOnDark,
    surface = Nearly,
    onSurface = TextOnDark,
    surfaceVariant = NearlyVariant,
    onSurfaceVariant = TextOnDarkMuted,
    surfaceDim = NearlyDim,
    surfaceBright = NearlyVariant,
    surfaceContainerLowest = NearlyLowest,
    surfaceContainerLow = NearlyLow,
    surfaceContainer = NearlyContainer,
    surfaceContainerHigh = NearlyHigh,
    surfaceContainerHighest = NearlyHighest,
    inverseSurface = TextOnDark,
    inverseOnSurface = InverseSurfaceDark,
    outline = OutlineDark,
    outlineVariant = OutlineVariantDark,
    scrim = Color.Black,
    error = ErrorDark,
    onError = OnErrorDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark
)

private val LightColorScheme = lightColorScheme(
    primary = SteelDeep,
    onPrimary = Color.White,
    primaryContainer = SteelPale,
    onPrimaryContainer = SteelInkDeep,
    secondary = SlateDeep,
    onSecondary = Color.White,
    secondaryContainer = SlatePale,
    onSecondaryContainer = SlateInkDeep,
    tertiary = AquaDeep,
    onTertiary = Color.White,
    tertiaryContainer = AquaPale,
    onTertiaryContainer = AquaInkDeep,
    background = Mist,
    onBackground = TextOnLight,
    surface = Mist,
    onSurface = TextOnLight,
    surfaceVariant = MistVariant,
    onSurfaceVariant = TextOnLightMuted,
    surfaceDim = MistDim,
    surfaceBright = MistBright,
    surfaceContainerLowest = MistBright,
    surfaceContainerLow = MistLow,
    surfaceContainer = MistContainer,
    surfaceContainerHigh = MistHigh,
    surfaceContainerHighest = MistHighest,
    inverseSurface = InverseSurfaceLight,
    inverseOnSurface = MistLow,
    outline = OutlineLight,
    outlineVariant = OutlineVariantLight,
    scrim = Color.Black,
    error = ErrorLight,
    onError = Color.White,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight
)

@Composable
fun PaintAccesoriesInventoryTheme(
    // Follows the system. To make the app dark at all times regardless of the device
    // setting, change this default to true.
    darkTheme: Boolean = isSystemInDarkTheme(),
    // Off by default: dynamic colour replaces the palette with one derived from the user's
    // wallpaper, which would throw away the blues the app shares with its icon. Pass true
    // to hand the app back to the system palette.
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    // The activity draws edge to edge, so the status and navigation bars sit over app
    // content. Their icons are tinted from the window, not from the Compose theme, so they
    // have to be told which way this scheme goes or they end up dark on near-black.
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
