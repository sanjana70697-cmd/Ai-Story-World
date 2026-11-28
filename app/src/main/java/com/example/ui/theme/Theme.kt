package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val StoryWorldColorScheme = darkColorScheme(
    primary = MetallicGold,
    onPrimary = MatteBlack,
    primaryContainer = BrushedBronzeGold,
    onPrimaryContainer = WarmWhite,
    secondary = ChampagneGold,
    onSecondary = MatteBlack,
    secondaryContainer = ElevatedCharcoal,
    onSecondaryContainer = ChampagneGold,
    tertiary = BrushedBronzeGold,
    onTertiary = WarmWhite,
    background = MatteBlack,
    onBackground = WarmWhite,
    surface = ObsidianSurface,
    onSurface = WarmWhite,
    surfaceVariant = DarkCharcoal,
    onSurfaceVariant = SoftGrey,
    surfaceContainerLowest = MatteBlack,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = DarkCharcoal,
    surfaceContainerHigh = ElevatedCharcoal,
    surfaceContainerHighest = Color(0xFF282832),
    outline = CharcoalBorder,
    outlineVariant = GoldBorderGlow,
    error = CrimsonAlert,
    onError = MatteBlack
)

val StoryWorldShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun StoryWorldTheme(
    content: @Composable () -> Unit
) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = false
                controller.isAppearanceLightNavigationBars = false
            }
        }
    }

    MaterialTheme(
        colorScheme = StoryWorldColorScheme,
        typography = StoryWorldTypography,
        shapes = StoryWorldShapes,
        content = content
    )
}
