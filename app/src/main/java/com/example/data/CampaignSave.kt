package com.example.data

data class CampaignSave(
    val id: String = "primary",
    val heroName: String = "Wanderer",
    val currentZoneId: String = "TOWN_HAVEN",
    val aetherShards: Long = 0L,
    val vitalRank: Long = 0L,
    val hasteRank: Long = 0L,
    val powerRank: Long = 0L,
    val unlockedSigils: List<String> = emptyList(),
    val defeatedBosses: List<String> = emptyList(),
    val discoveredZones: List<String> = listOf("TOWN_HAVEN"),
    val discoveredLore: List<String> = emptyList(),
    val campaignCompleted: Boolean = false,
    val defeatsCount: Long = 0L
) {
    fun maxHp(): Int = 125 + (vitalRank.toInt() * 25)
    fun cooldownMultiplier(): Float = (1f - (hasteRank.toInt() * 0.055f)).coerceAtLeast(0.45f)
    fun potencyMultiplier(): Float = 1f + (powerRank.toInt() * 0.12f)
}
