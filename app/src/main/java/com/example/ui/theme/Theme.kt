package com.example.ui.theme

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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private val DarkColorScheme = darkColorScheme(
    primary = ForgeEmerald,
    onPrimary = Color(0xFF002114),
    primaryContainer = ForgeEmeraldContainer,
    onPrimaryContainer = ForgeEmeraldOnContainer,
    secondary = ForgeIndigo,
    onSecondary = Color.White,
    secondaryContainer = ForgeIndigoContainer,
    onSecondaryContainer = ForgeIndigoOnContainer,
    tertiary = ForgeAmber,
    onTertiary = Color(0xFF2B1A00),
    tertiaryContainer = ForgeAmberContainer,
    onTertiaryContainer = ForgeAmberOnContainer,
    error = ForgeCoral,
    onError = Color.White,
    errorContainer = ForgeCoralContainer,
    onErrorContainer = ForgeCoralOnContainer,
    background = ObsidianBg,
    onBackground = TextPrimaryDark,
    surface = SlateSurface,
    onSurface = TextPrimaryDark,
    surfaceVariant = SlateSurfaceVariant,
    onSurfaceVariant = TextSecondaryDark,
    surfaceContainerLowest = Color(0xFF070B14),
    surfaceContainerLow = Color(0xFF0D1526),
    surfaceContainer = SlateSurface,
    surfaceContainerHigh = SlateElevated,
    surfaceContainerHighest = Color(0xFF2C3A55),
    outline = SlateOutline,
    outlineVariant = Color(0xFF1E293B)
)

private val LightColorScheme = lightColorScheme(
    primary = ForgeEmeraldLight,
    onPrimary = Color.White,
    primaryContainer = ForgeEmeraldLightContainer,
    onPrimaryContainer = Color(0xFF064E3B),
    secondary = ForgeIndigoLight,
    onSecondary = Color.White,
    secondaryContainer = ForgeIndigoLightContainer,
    onSecondaryContainer = Color(0xFF1E1B4B),
    tertiary = Color(0xFFD97706),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFEF3C7),
    onTertiaryContainer = Color(0xFF78350F),
    error = Color(0xFFDC2626),
    onError = Color.White,
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D),
    background = LightBg,
    onBackground = TextPrimaryLight,
    surface = LightSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = TextSecondaryLight,
    outline = LightOutline,
    outlineVariant = Color(0xFFE2E8F0)
)

val ApkForgeShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun ApkForgeTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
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

    MaterialTheme(
        colorScheme = colorScheme,
        typography = ApkForgeTypography,
        shapes = ApkForgeShapes,
        content = content
    )
}
