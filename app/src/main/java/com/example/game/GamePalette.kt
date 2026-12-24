package com.example.game

/**
 * Pure-Kotlin 32-bit ARGB color constants matching the game's theme pigments.
 *
 * Stored as [Long] hex literals (`0xAARRGGBBL`) so game models and content definitions
 * remain completely independent of Jetpack Compose and Android UI classes.
 */
object GamePalette {
    const val BURNISHED_GOLD: Long = 0xFFE5B85BL
    const val MUTED_STEEL: Long = 0xFF9BA6BFL

    const val AIR_YELLOW: Long = 0xFFFACC15L
    const val WATER_BLUE: Long = 0xFF2596FFL
    const val FIRE_RED: Long = 0xFFFF3B30L
    const val EARTH_GREEN: Long = 0xFF22C55EL
    const val NEUTRAL_GRAY: Long = 0xFF9CA3AFL

    const val CRIMSON_DANGER: Long = 0xFFEF4444L
    const val EMERALD_VITAL: Long = 0xFF10B981L
}
