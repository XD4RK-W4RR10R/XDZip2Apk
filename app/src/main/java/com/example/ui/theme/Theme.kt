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
    surfaceContainerLowest = Color(0xFF04070F),
    surfaceContainerLow = Color(0xFF0A1220),
    surfaceContainer = SlateSurface,
    surfaceContainerHigh = SlateElevated,
    surfaceContainerHighest = Color(0xFF263757),
    outline = SlateOutline,
    outlineVariant = ForgeGlassBorder,
    surfaceTint = ForgeEmerald,
    scrim = Color(0xFF02040A),
    inverseSurface = Color(0xFFE6EDF7),
    inverseOnSurface = Color(0xFF101A2A),
    inversePrimary = ForgeEmeraldDark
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
    tertiary = Color(0xFFB45309),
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
    outlineVariant = Color(0xFFDDD6BF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFBF8EF),
    surfaceContainer = LightSurface,
    surfaceContainerHigh = Color(0xFFF1ECDC),
    surfaceContainerHighest = Color(0xFFE9E2CC),
    surfaceTint = ForgeEmeraldLight,
    scrim = Color(0xFF101A2A)
)

// Asymmetric cut-corner radii: forged tiles with two clipped corners,
// a silhouette no stock Material theme uses.
val ApkForgeShapes = Shapes(
    extraSmall = RoundedCornerShape(topStart = 4.dp, topEnd = 12.dp, bottomEnd = 4.dp, bottomStart = 12.dp),
    small = RoundedCornerShape(topStart = 6.dp, topEnd = 16.dp, bottomEnd = 6.dp, bottomStart = 16.dp),
    medium = RoundedCornerShape(topStart = 8.dp, topEnd = 22.dp, bottomEnd = 8.dp, bottomStart = 22.dp),
    large = RoundedCornerShape(topStart = 10.dp, topEnd = 28.dp, bottomEnd = 10.dp, bottomStart = 28.dp),
    extraLarge = RoundedCornerShape(topStart = 14.dp, topEnd = 36.dp, bottomEnd = 14.dp, bottomStart = 36.dp)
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
