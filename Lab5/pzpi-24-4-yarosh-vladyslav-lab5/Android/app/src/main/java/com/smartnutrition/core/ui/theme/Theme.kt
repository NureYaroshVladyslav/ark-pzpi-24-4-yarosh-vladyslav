package com.smartnutrition.core.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val LightColors = lightColorScheme(
    primary = Emerald,
    onPrimary = androidx.compose.ui.graphics.Color.White,
    secondary = Slate,
    background = AppBackground,
    surface = AppBackground,
    surfaceVariant = CardBackground,
    onBackground = MainText,
    onSurface = MainText,
    outline = BorderColor
)

private val DarkColors = darkColorScheme(
    primary = EmeraldLight,
    onPrimary = DarkBackground,
    secondary = androidx.compose.ui.graphics.Color(0xFF9CA3AF),
    background = DarkBackground,
    surface = DarkBackground,
    surfaceVariant = DarkCard,
    onBackground = androidx.compose.ui.graphics.Color(0xFFF9FAFB),
    onSurface = androidx.compose.ui.graphics.Color(0xFFF9FAFB),
    outline = androidx.compose.ui.graphics.Color(0xFF374151)
)

@Composable
fun SmartNutritionTheme(
    darkTheme: Boolean,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = SmartNutritionTypography,
        content = content
    )
}
