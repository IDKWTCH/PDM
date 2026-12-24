package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val JetDmDarkColorScheme = darkColorScheme(
    primary = ElectricCyan,
    onPrimary = Color(0xFF021A24),
    primaryContainer = DeepCyanContainer,
    onPrimaryContainer = Color(0xFFB5F5FF),
    secondary = TurboEmerald,
    onSecondary = Color(0xFF022618),
    secondaryContainer = DeepEmeraldContainer,
    onSecondaryContainer = Color(0xFFA8FFE0),
    tertiary = ThrottleAmber,
    onTertiary = Color(0xFF2E1B00),
    tertiaryContainer = DeepAmberContainer,
    onTertiaryContainer = Color(0xFFFFE5A6),
    error = SignalCrimson,
    onError = Color(0xFF3A0412),
    errorContainer = DeepCrimsonContainer,
    onErrorContainer = Color(0xFFFFBCC8),
    background = ObsidianBg,
    onBackground = TextPrimaryDark,
    surface = GlassFill,
    onSurface = TextPrimaryDark,
    surfaceVariant = GlassFillSoft,
    onSurfaceVariant = TextSecondaryDark,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = GlassFill,
    surfaceContainerHigh = GlassFillElevated,
    outline = ObsidianOutline,
    outlineVariant = GlassBorderSubtle
)

private val JetDmLightColorScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = Color.White,
    primaryContainer = LightPrimaryContainer,
    onPrimaryContainer = Color(0xFF002630),
    secondary = LightSecondary,
    onSecondary = Color.White,
    secondaryContainer = LightSecondaryContainer,
    onSecondaryContainer = Color(0xFF002914),
    tertiary = Color(0xFFB26A00),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE5B4),
    onTertiaryContainer = Color(0xFF331D00),
    error = Color(0xFFC62828),
    onError = Color.White,
    background = LightBg,
    onBackground = TextPrimaryLight,
    surface = LightSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = TextSecondaryLight,
    outline = LightOutline
)

val JetDmShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

@Composable
fun JetDmTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) JetDmDarkColorScheme else JetDmLightColorScheme,
        typography = JetDmTypography,
        shapes = JetDmShapes,
        content = content
    )
}
