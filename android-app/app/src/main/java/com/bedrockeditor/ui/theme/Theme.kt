package com.bedrockeditor.ui.theme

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

private val FallbackDarkColors = darkColorScheme(
    primary = Color(0xFF4ADE80),
    onPrimary = Color(0xFF00391A),
    primaryContainer = Color(0xFF005228),
    onPrimaryContainer = Color(0xFFB9F6CA),
    secondary = Color(0xFF7DD3FC),
    onSecondary = Color(0xFF003549),
    secondaryContainer = Color(0xFF004D68),
    onSecondaryContainer = Color(0xFFC2E8FF),
    tertiary = Color(0xFFD8B4FE),
    onTertiary = Color(0xFF3E1966),
    tertiaryContainer = Color(0xFF56317F),
    onTertiaryContainer = Color(0xFFF2DAFF),
    background = Color(0xFF0E1412),
    onBackground = Color(0xFFE1E4E0),
    surface = Color(0xFF0E1412),
    onSurface = Color(0xFFE1E4E0),
    surfaceVariant = Color(0xFF202A26),
    onSurfaceVariant = Color(0xFFBFC9C2),
    outline = Color(0xFF404A45),
    error = Color(0xFFFFB4AB),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
)

private val FallbackLightColors = lightColorScheme(
    primary = Color(0xFF006D37),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF9CF6B4),
    onPrimaryContainer = Color(0xFF00210D),
    secondary = Color(0xFF00658B),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFC4E7FF),
    onSecondaryContainer = Color(0xFF001E2C),
    tertiary = Color(0xFF6E4898),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFF1DAFF),
    onTertiaryContainer = Color(0xFF28004E),
    background = Color(0xFFF6FBF6),
    onBackground = Color(0xFF181D19),
    surface = Color(0xFFF6FBF6),
    onSurface = Color(0xFF181D19),
    surfaceVariant = Color(0xFFDDE5DD),
    onSurfaceVariant = Color(0xFF414942),
    outline = Color(0xFF717972),
)

/**
 * Full Material 3 theme supporting Android 12+ Material You Dynamic Color with clean light/dark
 * tonal fallback palettes.
 */
@Composable
fun BedrockEditorTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> FallbackDarkColors
        else -> FallbackLightColors
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content,
    )
}
