package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val MyCloudDarkColorScheme = darkColorScheme(
    primary = CloudSkyBlue,
    onPrimary = Color(0xFF06253D),
    primaryContainer = Color(0xFF143856),
    onPrimaryContainer = Color(0xFFD2ECFF),
    secondary = Color(0xFF70B5E8),
    onSecondary = Color(0xFF072338),
    secondaryContainer = Color(0xFF1B3246),
    onSecondaryContainer = Color(0xFFC8E4FA),
    tertiary = CategoryVideoColor,
    onTertiary = Color(0xFF241145),
    background = CloudDeepNavy,
    onBackground = Color(0xFFEAF2FA),
    surface = CloudSlateSurface,
    onSurface = Color(0xFFEAF2FA),
    surfaceVariant = CloudCardDark,
    onSurfaceVariant = Color(0xFF9FB4C7),
    surfaceContainerLow = CloudSlateSurface,
    surfaceContainer = CloudCardDark,
    surfaceContainerHigh = CloudCardElevatedDark,
    outline = CloudOutlineDark,
    outlineVariant = Color(0xFF203040),
    error = StatusErrorRed,
    onError = Color(0xFF3E0B0B),
)

private val MyCloudLightColorScheme = lightColorScheme(
    primary = CloudPrimaryLight,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6ECFF),
    onPrimaryContainer = Color(0xFF072A47),
    secondary = Color(0xFF2D7BB8),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE3F1FC),
    onSecondaryContainer = Color(0xFF0D2F4D),
    tertiary = Color(0xFF6D4AFF),
    onTertiary = Color.White,
    background = CloudLightBg,
    onBackground = Color(0xFF0F1B26),
    surface = CloudLightSurface,
    onSurface = Color(0xFF0F1B26),
    surfaceVariant = CloudLightSurfaceVariant,
    onSurfaceVariant = Color(0xFF4A6075),
    surfaceContainerLow = Color(0xFFF9FCFF),
    surfaceContainer = CloudLightSurface,
    surfaceContainerHigh = Color(0xFFEBF3FB),
    outline = CloudOutlineLight,
    outlineVariant = Color(0xFFDCE8F4),
    error = Color(0xFFD32F2F),
    onError = Color.White,
)

val MyCloudShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun MyCloudTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) MyCloudDarkColorScheme else MyCloudLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = MyCloudShapes,
        content = content,
    )
}
