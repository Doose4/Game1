package com.example.game.combat

/**
 * Physical vertical gesture identities recognized on a combat key.
 *
 * Kept distinct from element-specific ability identities so the same gesture
 * recognition pipeline can map gestures differently per element or mode.
 */
enum class CombatKeyGesture {
    TAP,
    FLICK_UP,
    FLICK_DOWN
}

/**
 * Revised Neutral ability identities for the Gate A2.3a gesture preview.
 *
 * No damaging Mid ability exists in this revised Neutral design.
 */
enum class NeutralAbility(
    val displayName: String,
    val shortPreviewLabel: String
) {
    STRIKE(
        displayName = "Strike",
        shortPreviewLabel = "● STR"
    ),
    SLINGSHOT(
        displayName = "Slingshot",
        shortPreviewLabel = "▲ SLG"
    ),
    COMPOSURE(
        displayName = "Composure",
        shortPreviewLabel = "▼ CMP"
    )
}

/**
 * Single authoritative mapping from physical [CombatKeyGesture] to [NeutralAbility].
 */
object NeutralGestureMapping {
    fun abilityFor(gesture: CombatKeyGesture): NeutralAbility = when (gesture) {
        CombatKeyGesture.TAP -> NeutralAbility.STRIKE
        CombatKeyGesture.FLICK_UP -> NeutralAbility.SLINGSHOT
        CombatKeyGesture.FLICK_DOWN -> NeutralAbility.COMPOSURE
    }
}
