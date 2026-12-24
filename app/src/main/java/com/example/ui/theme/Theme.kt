package com.example.ui.theme

import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val VeiledCompassColorScheme = darkColorScheme(
    primary = BurnishedGold,
    onPrimary = ObsidianVoid,
    primaryContainer = ObsidianElevated,
    onPrimaryContainer = ParchmentInk,
    secondary = AirYellow,
    onSecondary = ObsidianVoid,
    secondaryContainer = ObsidianSurface,
    onSecondaryContainer = AirYellow,
    tertiary = NeutralGray,
    onTertiary = ObsidianVoid,
    background = ObsidianVoid,
    onBackground = ParchmentInk,
    surface = ObsidianSurface,
    onSurface = ParchmentInk,
    surfaceVariant = ObsidianElevated,
    onSurfaceVariant = MutedSteel,
    outline = SlateBorder,
    error = CrimsonDanger,
    onError = ParchmentInk
)

// Sharp chiseled edges reflecting the "mirror of darkness" aesthetic
val VeiledCompassShapes = Shapes(
    extraSmall = CutCornerShape(4.dp),
    small = CutCornerShape(6.dp),
    medium = CutCornerShape(10.dp),
    large = CutCornerShape(14.dp),
    extraLarge = CutCornerShape(18.dp)
)

@Composable
fun VeiledCompassTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = VeiledCompassColorScheme,
        typography = VeiledCompassTypography,
        shapes = VeiledCompassShapes,
        content = content
    )
}
