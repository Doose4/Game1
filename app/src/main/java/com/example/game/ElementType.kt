package com.example.game

/**
 * Shared elemental affinity model retained across rooms, combat math, equipment, and UI.
 *
 * Effectiveness cycle: Water > Fire > Air > Earth > Water. Neutral has no weaknesses.
 */
enum class ElementType(
    val displayName: String,
    val virtue: String,
    val rangeProfile: String,
    val colorArgb: Long,
    val shortCode: String,
    val mechanicSummary: String
) {
    AIR(
        displayName = "Air",
        virtue = "Tranquility",
        rangeProfile = "Close · Mid · Far",
        colorArgb = GamePalette.AIR_YELLOW,
        shortCode = "AIR",
        mechanicSummary = "Beats Earth · Resisted by Fire"
    ),
    WATER(
        displayName = "Water",
        virtue = "Fluidity",
        rangeProfile = "Close · Mid · Far",
        colorArgb = GamePalette.WATER_BLUE,
        shortCode = "WTR",
        mechanicSummary = "Beats Fire · Resisted by Earth"
    ),
    FIRE(
        displayName = "Fire",
        virtue = "Passion",
        rangeProfile = "Close · Mid · Far",
        colorArgb = GamePalette.FIRE_RED,
        shortCode = "FIR",
        mechanicSummary = "Beats Air · Resisted by Water"
    ),
    EARTH(
        displayName = "Earth",
        virtue = "Stubbornness",
        rangeProfile = "Close · Mid · Far",
        colorArgb = GamePalette.EARTH_GREEN,
        shortCode = "ERT",
        mechanicSummary = "Beats Water · Resisted by Air"
    ),
    NEUTRAL(
        displayName = "Neutral",
        virtue = "Equilibrium",
        rangeProfile = "Strike · Slingshot · Composure",
        colorArgb = GamePalette.NEUTRAL_GRAY,
        shortCode = "NTR",
        mechanicSummary = "No elemental weaknesses or resistances"
    );

    fun effectivenessAgainst(defender: ElementType): Float = when {
        this == WATER && defender == FIRE -> 1.50f
        this == FIRE && defender == WATER -> 0.68f
        this == FIRE && defender == AIR -> 1.50f
        this == AIR && defender == FIRE -> 0.68f
        this == AIR && defender == EARTH -> 1.50f
        this == EARTH && defender == AIR -> 0.68f
        this == EARTH && defender == WATER -> 1.50f
        this == WATER && defender == EARTH -> 0.68f
        else -> 1.0f
    }
}
