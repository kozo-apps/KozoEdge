package com.kozo.kozoedge.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape

private val KozoDarkColors = darkColorScheme(
    primary = Color(0xFF8AB4F8),
    onPrimary = Color(0xFF0A1D3B),
    primaryContainer = Color(0xFF1F3354),
    onPrimaryContainer = Color(0xFFD8E6FF),
    secondary = Color(0xFFA78BFA),
    onSecondary = Color(0xFF23114E),
    secondaryContainer = Color(0xFF2C2F3A),
    onSecondaryContainer = Color(0xFFE9ECF5),
    tertiary = Color(0xFF5DD39E),
    onTertiary = Color(0xFF003824),
    tertiaryContainer = Color(0xFF133A2C),
    onTertiaryContainer = Color(0xFFC2F5DC),
    background = Color(0xFF0E0F13),
    onBackground = Color(0xFFF1F3F8),
    surface = Color(0xFF14161B),
    onSurface = Color(0xFFF1F3F8),
    surfaceVariant = Color(0xFF20232B),
    onSurfaceVariant = Color(0xFFB3BAC8),
    surfaceContainerLowest = Color(0xFF0B0C10),
    surfaceContainerLow = Color(0xFF14161B),
    surfaceContainer = Color(0xFF191C23),
    surfaceContainerHigh = Color(0xFF21252E),
    surfaceContainerHighest = Color(0xFF2A2F3A),
    outline = Color(0xFF3A404E),
    outlineVariant = Color(0xFF292E3A),
    error = Color(0xFFF28B82),
    errorContainer = Color(0xFF4C1F22),
    onErrorContainer = Color(0xFFFFD8D6),
)

private val KozoLightColors = lightColorScheme(
    primary = Color(0xFF1A56DB),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE2ECFF),
    onPrimaryContainer = Color(0xFF0F2C66),
    secondary = Color(0xFF6D28D9),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE7EAF2),
    onSecondaryContainer = Color(0xFF1F2937),
    tertiary = Color(0xFF059669),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFD5F5E7),
    onTertiaryContainer = Color(0xFF064E3B),
    background = Color(0xFFF6F7FA),
    onBackground = Color(0xFF111318),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF111318),
    surfaceVariant = Color(0xFFECEFF5),
    onSurfaceVariant = Color(0xFF525A6A),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF8F9FC),
    surfaceContainer = Color(0xFFF1F3F8),
    surfaceContainerHigh = Color(0xFFEAEEF5),
    surfaceContainerHighest = Color(0xFFE2E6EF),
    outline = Color(0xFFCBD2DF),
    outlineVariant = Color(0xFFE0E5EE),
    error = Color(0xFFDC2626),
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D),
)

private val KozoShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp),
)

@Composable
fun KozoEdgeTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> KozoDarkColors
        else -> KozoLightColors
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography(),
        shapes = KozoShapes,
        content = content,
    )
}
