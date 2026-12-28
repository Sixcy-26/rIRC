package com.sixcy.randooomirc.ui.theme

import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val DarkColorScheme = darkColorScheme(
    primary = RircRed,
    onPrimary = RircWhite,
    primaryContainer = RircRedDark,
    onPrimaryContainer = RircWhite,
    secondary = RircNavy,
    onSecondary = RircWhite,
    secondaryContainer = RircNavy,
    onSecondaryContainer = RircOffWhite,
    background = RircNavyDark,
    onBackground = RircOffWhite,
    surface = RircNavyDark,
    onSurface = RircOffWhite,
    surfaceVariant = RircNavy,
    onSurfaceVariant = RircMuted,
    surfaceContainerLowest = RircNavyDark,
    surfaceContainerLow = RircNavyDark,
    surfaceContainer = RircNavy,
    surfaceContainerHigh = RircNavy,
    surfaceContainerHighest = Color(0xFF1A3C6B),
    outline = RircBorder,
    outlineVariant = RircBorder,
    error = RircRed,
    onError = RircWhite,
)

private val LightColorScheme = lightColorScheme(
    primary = RircRed,
    onPrimary = RircWhite,
    primaryContainer = RircRedDark,
    onPrimaryContainer = RircWhite,
    secondary = RircNavyDark,
    onSecondary = RircWhite,
    secondaryContainer = Color(0xFFDCE5F2),
    onSecondaryContainer = RircNavyDark,
    background = RircOffWhite,
    onBackground = RircNavyDark,
    surface = RircWhite,
    onSurface = RircNavyDark,
    surfaceVariant = Color(0xFFE6ECF5),
    onSurfaceVariant = Color(0xFF475569),
    surfaceContainerLowest = RircWhite,
    surfaceContainerLow = RircOffWhite,
    surfaceContainer = Color(0xFFEBF0F7),
    surfaceContainerHigh = Color(0xFFE2E9F2),
    surfaceContainerHighest = Color(0xFFD9E2EE),
    outline = Color(0xFF94A3B8),
    outlineVariant = Color(0xFFCBD5E1),
    error = RircRedDark,
    onError = RircWhite,
)

@Composable
fun RIRCTheme(
    // Identitas rIRC adalah konsol IRC gelap agar kontras konsisten di semua layar.
    darkTheme: Boolean = true,
    // Default false agar identitas warna rIRC tetap konsisten (bukan dynamic wallpaper).
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content,
    )
}