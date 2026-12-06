package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.musicspeed.domain.model.AppThemeMode

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun MusicSpeedTheme(
    themeMode: AppThemeMode = AppThemeMode.BLACK,
    content: @Composable () -> Unit
) {
    val colorScheme = when (themeMode) {
        AppThemeMode.BLACK -> darkColorScheme(
            primary = PureBlackAccentBlue,
            onPrimary = Color(0xFF061B33),
            primaryContainer = PureBlackPlayButtonBg,
            onPrimaryContainer = Color.White,
            secondary = PureBlackAccentBlue,
            onSecondary = Color(0xFF061B33),
            background = PureBlackBg,
            onBackground = PureBlackOnBg,
            surface = PureBlackSurface,
            onSurface = PureBlackOnBg,
            surfaceVariant = PureBlackSurfaceVariant,
            onSurfaceVariant = PureBlackOnSurfaceVariant,
            surfaceContainerHigh = Color(0xFF191B1F),
            outline = PureBlackOutline,
            error = SemanticError,
            onError = Color.White
        )
        AppThemeMode.DARK_BLUE -> darkColorScheme(
            primary = DarkBlueAccentBlue,
            onPrimary = Color(0xFF04142B),
            primaryContainer = DarkBluePlayButtonBg,
            onPrimaryContainer = Color.White,
            secondary = DarkBlueAccentBlue,
            onSecondary = Color(0xFF04142B),
            background = DarkBlueBg,
            onBackground = DarkBlueOnBg,
            surface = DarkBlueSurface,
            onSurface = DarkBlueOnBg,
            surfaceVariant = DarkBlueSurfaceVariant,
            onSurfaceVariant = DarkBlueOnSurfaceVariant,
            surfaceContainerHigh = Color(0xFF102242),
            outline = DarkBlueOutline,
            error = SemanticError,
            onError = Color.White
        )
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = StudioTypography,
        shapes = AppShapes,
        content = content
    )
}
