package com.example.game.combat

/**
 * Shared production Neutral ability tuning constants and formulas.
 *
 * Extracted from [com.example.game.DebugTrainingRoom] so reusable combat specs,
 * equipment resolution, projectile defaults, and future campaign encounters
 * depend on production combat definitions instead of debug training infrastructure.
 */
object NeutralAbilitySpecs {
    // Baseline opening player combat stats for Neutral live combat.
    const val BASELINE_CHAR_LEVEL: Int = 0
    const val BASELINE_ELEMENT_LEVEL: Int = 1
    const val BASELINE_EFFECTIVENESS: Double = 1.0

    // Strike (NEUTRAL + TAP) — Close Attack, forward rectangle.
    const val STRIKE_POWER: Double = 0.32
    const val STRIKE_COOLDOWN_SEC: Float = 1.20f
    const val STRIKE_CAST_LOCK_SEC: Float = 0.12f
    const val STRIKE_REACH_UNITS: Float = 70f
    const val STRIKE_WIDTH_UNITS: Float = 48f
    const val STRIKE_HALF_WIDTH_UNITS: Float = STRIKE_WIDTH_UNITS / 2f
    const val STRIKE_VISUAL_DURATION_SEC: Float = 0.12f

    // Slingshot (NEUTRAL + FLICK_UP) — Far Attack, single non-piercing projectile.
    const val SLINGSHOT_POWER: Double = 0.32
    const val SLINGSHOT_COOLDOWN_SEC: Float = 1.50f
    const val SLINGSHOT_CAST_LOCK_SEC: Float = 0.18f
    const val SLINGSHOT_SPEED_UNITS_PER_SEC: Float = 600f
    const val SLINGSHOT_MAX_RANGE_UNITS: Float = 280f
    const val SLINGSHOT_PROJECTILE_RADIUS: Float = 8f

    // Composure (NEUTRAL + FLICK_DOWN) — +5% Close Attack, Far Attack, Defense for 4.0s.
    const val COMPOSURE_BONUS_PERCENT: Long = 5L
    const val COMPOSURE_DURATION_SEC: Float = 4.0f
    const val COMPOSURE_COOLDOWN_SEC: Float = 1.50f
    const val COMPOSURE_CAST_LOCK_SEC: Float = 0.00f

    fun applyComposureBonusHundredths(baseHundredths: Long): Long =
        Math.multiplyExact(baseHundredths, 100L + COMPOSURE_BONUS_PERCENT) / 100L
}
