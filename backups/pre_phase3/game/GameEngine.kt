package com.example.game

import androidx.compose.ui.graphics.Color
import com.example.data.CampaignSave
import com.example.ui.theme.BurnishedGold
import com.example.ui.theme.CrimsonDanger
import com.example.ui.theme.EarthGreen
import com.example.ui.theme.EmeraldVital
import com.example.ui.theme.FireRed
import com.example.ui.theme.MutedSteel
import com.example.ui.theme.WaterBlue
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

data class GameWorldFrame(
    val zone: ZoneDefinition,
    val playerPos: Vec2,
    val playerFacing: Vec2,
    val playerHp: Int,
    val playerMaxHp: Int,
    val wardRemainingSec: Float,
    val hasteRemainingSec: Float,
    val selectedElement: ElementType,
    val elementCooldowns: Map<ElementType, Float>,
    val elementCooldownMax: Map<ElementType, Float>,
    val unlockedStrongElements: Set<ElementType>,
    val unlockedSigilElements: Set<ElementType>,
    val neutralEvolutionRank: Int,
    val unlockedSigilsCount: Int,
    val globalCastLockSec: Float,
    val globalCastLockMaxSec: Float,
    val isDefeatOverlayActive: Boolean,
    val defeatCountdownSec: Float,
    val enemies: List<EnemyEntity>,
    val projectiles: List<ProjectileEntity>,
    val groundEffects: List<GroundEffectEntity>,
    val floatingTexts: List<FloatingText>,
    val ambientParticles: List<AmbientParticle>,
    val nearbyExit: ZoneExit?,
    val nearbyInteractable: InteractableNode?,
    val tappedEntityId: String?,
    val activeBanner: String?,
    val screenShake: Float,
    val isPlayerInStagnation: Boolean = false
)

sealed interface EngineEvent {
    data class ZoneChanged(val newZone: ZoneId) : EngineEvent
    data class ShardsEarned(val amount: Int) : EngineEvent
    data class BossDefeated(
        val bossId: String,
        val rewardSigil: ElementType?,
        val unlockedStrongElement: ElementType?,
        val isMiniBoss: Boolean,
        val isFinalSovereign: Boolean
    ) : EngineEvent
    data class PlayerDefeated(val returnedToZone: ZoneId) : EngineEvent
    data class InteractTriggered(val node: InteractableNode) : EngineEvent
    data class SoundTriggered(val sound: GameSoundEffect) : EngineEvent
}

enum class GameSoundEffect {
    CAST_CLOSE,
    CAST_MID,
    CAST_FAR,
    HIT,
    HEAL,
    PLAYER_HURT,
    BOSS_VICTORY,
    DEFEAT
}

class GameEngine(initialSave: CampaignSave) {
    private var zone: ZoneDefinition = WorldZones.get(WorldZones.parseOrDefault(initialSave.currentZoneId))
    private var playerPos: Vec2 = zone.defaultSpawn
    private var playerFacing: Vec2 = Vec2(0f, -1f)
    private var playerHp: Int = initialSave.maxHp()
    private var playerMaxHp: Int = initialSave.maxHp()
    private var hasteMultiplier: Float = initialSave.cooldownMultiplier()
    private var potencyMultiplier: Float = initialSave.potencyMultiplier()
    private var defeatedBossIds: Set<String> = initialSave.defeatedBosses.toSet()
    private var unlockedSigilElements: Set<ElementType> = parseSigils(initialSave.unlockedSigils)

    private var selectedElement: ElementType = ElementType.AIR
    private val elementCooldowns = mutableMapOf<ElementType, Float>()
    private val elementCooldownMax = mutableMapOf<ElementType, Float>()
    private var globalCastLockSec: Float = 0f
    private var globalCastLockMaxSec: Float = 0.01f
    private var wardRemainingSec: Float = 0f
    private var hasteBuffSec: Float = 0f
    private var exitsPendingReentry: Set<ZoneId> = emptySet()
    private var kitingAutoAim: Boolean = true
    private var defeatHoldRemainingSec: Float = 0f

    private var tappedEntityId: String? = null
    private var tappedEntityTimerSec: Float = 0f

    private var moveInput: Vec2 = Vec2.Zero
    private var nextEntityId: Int = 1

    private val enemies = mutableListOf<EnemyEntity>()
    private val projectiles = mutableListOf<ProjectileEntity>()
    private val groundEffects = mutableListOf<GroundEffectEntity>()
    private val floatingTexts = mutableListOf<FloatingText>()
    private val ambientParticles = mutableListOf<AmbientParticle>()
    private val queuedEvents = mutableListOf<EngineEvent>()

    private var activeBanner: String? = zone.title
    private var bannerTimerSec: Float = 2.6f
    private var screenShake: Float = 0f
    private var lairHazardTimer: Float = 4.2f

    private val rng = Random(42)

    init {
        loadZoneInternal(zone.id, zone.defaultSpawn)
    }

    private fun parseSigils(raw: List<String>): Set<ElementType> =
        raw.mapNotNull { name -> ElementType.entries.firstOrNull { it.name == name } }.toSet()

    fun syncFromSave(save: CampaignSave) {
        val prevMaxHp = playerMaxHp
        playerMaxHp = save.maxHp()
        if (playerMaxHp > prevMaxHp) {
            playerHp = min(playerMaxHp, playerHp + (playerMaxHp - prevMaxHp))
        } else {
            playerHp = min(playerMaxHp, playerHp)
        }
        hasteMultiplier = save.cooldownMultiplier()
        potencyMultiplier = save.potencyMultiplier()
        defeatedBossIds = defeatedBossIds + save.defeatedBosses
        unlockedSigilElements = unlockedSigilElements + parseSigils(save.unlockedSigils)
    }

    fun setMoveInput(input: Vec2) {
        if (defeatHoldRemainingSec > 0f) {
            moveInput = Vec2.Zero
            return
        }
        val len = input.length()
        moveInput = if (len > 1f) input.normalized() else input
    }

    fun selectElement(element: ElementType) {
        selectedElement = element
    }

    fun setKitingAutoAim(enabled: Boolean) {
        kitingAutoAim = enabled
    }

    fun revealTappedEntity(entityId: String?) {
        tappedEntityId = entityId
        tappedEntityTimerSec = if (entityId != null) 3.0f else 0f
    }

    fun healFullAtHearth() {
        playerHp = playerMaxHp
        spawnFloatingText("FULL HP", playerPos + Vec2(0f, -34f), EmeraldVital)
        queuedEvents += EngineEvent.SoundTriggered(GameSoundEffect.HEAL)
        showBanner("Hearth warmth restores your vitality.", 2.2f)
    }

    fun warpToZone(zoneId: ZoneId) {
        val target = WorldZones.get(zoneId)
        loadZoneInternal(zoneId, target.defaultSpawn)
    }

    fun tryEnterMirrorPortal(): Boolean {
        if (unlockedSigilElements.size < 4) {
            showBanner("Mirror Portal sealed — claim all 4 Sigils (${unlockedSigilElements.size}/4).", 2.8f)
            return false
        }
        val target = WorldZones.get(ZoneId.FINAL_SANCTUM)
        loadZoneInternal(ZoneId.FINAL_SANCTUM, target.defaultSpawn)
        queuedEvents += EngineEvent.ZoneChanged(ZoneId.FINAL_SANCTUM)
        return true
    }

    fun isStrongUnlocked(element: ElementType): Boolean =
        SpellCatalog.isStrongUnlocked(element, defeatedBossIds)

    fun castSpell(tier: SpellTier): Boolean = castSpell(selectedElement, tier)

    fun castSpell(element: ElementType, tier: SpellTier): Boolean {
        if (defeatHoldRemainingSec > 0f) return false
        selectedElement = element
        if (tier == SpellTier.STRONG && !isStrongUnlocked(element)) {
            showBanner("Defeat Stage-2 guardian to awaken ${element.displayName}'s Far spell!", 2.4f)
            return false
        }
        if ((elementCooldowns[element] ?: 0f) > 0f) return false

        val spec = SpellCatalog.get(element, tier)
        val neutralRank = SpellCatalog.neutralEvolutionRank(defeatedBossIds)

        // Smart aim: aim toward nearest enemy in range (always when kitingAutoAim is on, or when stationary)
        if (kitingAutoAim || moveInput.length() < 0.1f) {
            val aimRange = scaledRange(spec, neutralRank) + 70f
            val nearest = enemies
                .filter { it.hp > 0 && it.position.distanceTo(playerPos) <= aimRange }
                .minByOrNull { it.position.distanceTo(playerPos) }
            if (nearest != null) {
                playerFacing = (nearest.position - playerPos).normalized()
            }
        }

        // Universal half-cooldown on all other elements + full cooldown on cast element
        val fullCd = (spec.cooldownSec * hasteMultiplier).coerceAtLeast(0.45f)
        val halfCd = (fullCd * 0.5f).coerceAtLeast(0.22f)
        elementCooldowns[element] = fullCd
        elementCooldownMax[element] = fullCd
        for (other in ElementType.entries) {
            if (other != element) {
                val existing = elementCooldowns[other] ?: 0f
                if (halfCd > existing) {
                    elementCooldowns[other] = halfCd
                    elementCooldownMax[other] = halfCd
                }
            }
        }
        globalCastLockSec = spec.castLockSec
        globalCastLockMaxSec = spec.castLockSec

        queuedEvents += EngineEvent.SoundTriggered(
            when (tier) {
                SpellTier.FAST -> GameSoundEffect.CAST_CLOSE
                SpellTier.MEDIUM -> GameSoundEffect.CAST_MID
                SpellTier.STRONG -> GameSoundEffect.CAST_FAR
            }
        )

        val effectiveDamage = computePlayerSpellDamage(spec, neutralRank)
        val effectiveRange = scaledRange(spec, neutralRank)
        val effectiveRadius = scaledRadius(spec, neutralRank)
        val effectiveStatus = if (element == ElementType.NEUTRAL && neutralRank >= 2 && spec.statusEffect == SpellStatusEffect.NONE) {
            SpellStatusEffect.SUNDER
        } else {
            spec.statusEffect
        }

        // Element-specific caster buffs
        if (element == ElementType.WATER) {
            val dur = when (tier) {
                SpellTier.FAST -> 2.3f
                SpellTier.MEDIUM -> 3.1f
                SpellTier.STRONG -> 3.8f
            }
            if (hasteBuffSec <= 0.1f) {
                spawnFloatingText("HASTE!", playerPos + Vec2(0f, -38f), WaterBlue)
            }
            hasteBuffSec = max(hasteBuffSec, dur)
        }
        if (element == ElementType.EARTH && tier == SpellTier.STRONG) {
            wardRemainingSec = max(wardRemainingSec, 4.8f)
            spawnFloatingText("WARD!", playerPos + Vec2(0f, -38f), EarthGreen)
        }

        when (spec.delivery) {
            SpellDelivery.MELEE_ARC -> {
                val center = playerPos + (playerFacing * (effectiveRange * 0.52f))
                groundEffects += GroundEffectEntity(
                    id = nextEntityId++,
                    kind = GroundEffectKind.CLEAVE_ARC,
                    element = spec.element,
                    position = center,
                    facing = playerFacing,
                    radius = effectiveRadius,
                    remainingSec = 0.24f,
                    totalSec = 0.24f,
                    damage = effectiveDamage,
                    fromPlayer = true,
                    statusEffect = effectiveStatus
                )
                val hits = applyAreaDamage(
                    center = center,
                    radius = effectiveRadius,
                    damage = effectiveDamage,
                    element = spec.element,
                    statusEffect = effectiveStatus,
                    knockbackOrigin = playerPos,
                    events = queuedEvents
                )
                if (element == ElementType.AIR && hits > 0) {
                    healPlayer(6)
                }
                if (element == ElementType.NEUTRAL && neutralRank >= 4) {
                    // Twin follow-up slash at high Neutral rank
                    val secondCenter = playerPos + (playerFacing * (effectiveRange * 0.72f))
                    applyAreaDamage(
                        center = secondCenter,
                        radius = effectiveRadius * 0.9f,
                        damage = (effectiveDamage * 0.55f).toInt().coerceAtLeast(1),
                        element = ElementType.NEUTRAL,
                        statusEffect = SpellStatusEffect.SUNDER,
                        knockbackOrigin = playerPos,
                        events = queuedEvents
                    )
                }
            }

            SpellDelivery.RADIAL_AURA -> {
                groundEffects += GroundEffectEntity(
                    id = nextEntityId++,
                    kind = GroundEffectKind.RADIAL_BURST,
                    element = spec.element,
                    position = playerPos,
                    facing = playerFacing,
                    radius = effectiveRadius,
                    remainingSec = 0.34f,
                    totalSec = 0.34f,
                    damage = effectiveDamage,
                    fromPlayer = true,
                    statusEffect = effectiveStatus
                )
                if (effectiveStatus == SpellStatusEffect.WARD) {
                    wardRemainingSec = max(wardRemainingSec, 4.2f)
                    spawnFloatingText("WARD!", playerPos + Vec2(0f, -38f), EarthGreen)
                }
                applyAreaDamage(
                    center = playerPos,
                    radius = effectiveRadius,
                    damage = effectiveDamage,
                    element = spec.element,
                    statusEffect = effectiveStatus,
                    knockbackOrigin = playerPos,
                    events = queuedEvents
                )
                if (element == ElementType.AIR) {
                    healPlayer(13)
                }
                if (element == ElementType.NEUTRAL && neutralRank >= 4) {
                    val splitDmg = (effectiveDamage * 0.55f).toInt().coerceAtLeast(1)
                    groundEffects += GroundEffectEntity(
                        id = nextEntityId++,
                        kind = GroundEffectKind.RADIAL_BURST,
                        element = ElementType.NEUTRAL,
                        position = playerPos,
                        radius = effectiveRadius * 1.32f,
                        remainingSec = 0.44f,
                        totalSec = 0.44f,
                        damage = splitDmg,
                        fromPlayer = true
                    )
                    applyAreaDamage(
                        center = playerPos,
                        radius = effectiveRadius * 1.32f,
                        damage = splitDmg,
                        element = ElementType.NEUTRAL,
                        statusEffect = SpellStatusEffect.SUNDER,
                        knockbackOrigin = playerPos,
                        events = queuedEvents
                    )
                }
            }

            SpellDelivery.PROJECTILE -> {
                val spawnPos = playerPos + (playerFacing * 24f)
                projectiles += ProjectileEntity(
                    id = nextEntityId++,
                    fromPlayer = true,
                    element = spec.element,
                    position = spawnPos,
                    velocity = playerFacing * spec.projectileSpeed,
                    radius = effectiveRadius,
                    damage = effectiveDamage,
                    remainingDistance = effectiveRange,
                    piercing = spec.piercing,
                    statusEffect = effectiveStatus,
                    aoeOnHitRadius = spec.aoeOnHitRadius,
                    visual = spec.projectileVisual
                )
                if (element == ElementType.AIR) {
                    healPlayer(26)
                }
                if (spec.tier == SpellTier.STRONG) screenShake = 5.5f
            }

            SpellDelivery.TARGETED_AOE -> {
                // Mid-range off-character AoE (Fire Tap) or Far Singularity (Neutral Up)
                val targetEnemy = enemies
                    .filter { it.hp > 0 && it.position.distanceTo(playerPos) <= effectiveRange + 30f }
                    .minByOrNull { it.position.distanceTo(playerPos) }
                val targetPos = if (element == ElementType.FIRE && tier == SpellTier.MEDIUM) {
                    clampToZoneShape(playerPos + (playerFacing * 72f))
                } else {
                    targetEnemy?.position
                        ?: clampToZoneShape(playerPos + (playerFacing * min(effectiveRange * 0.72f, 200f)))
                }

                if (element == ElementType.NEUTRAL && tier == SpellTier.STRONG && neutralRank >= 4) {
                    val splitOffsets = listOf(Vec2.Zero, Vec2(-64f, 44f), Vec2(64f, 44f))
                    splitOffsets.forEachIndexed { idx, offset ->
                        val p = clampToZoneShape(targetPos + offset)
                        val dmg = if (idx == 0) effectiveDamage else (effectiveDamage * 0.58f).toInt().coerceAtLeast(1)
                        val rad = if (idx == 0) effectiveRadius else effectiveRadius * 0.72f
                        groundEffects += GroundEffectEntity(
                            id = nextEntityId++,
                            kind = GroundEffectKind.SPELL_TELEGRAPH,
                            element = ElementType.NEUTRAL,
                            position = p,
                            radius = rad,
                            remainingSec = 0.42f + idx * 0.08f,
                            totalSec = 0.42f + idx * 0.08f,
                            damage = dmg,
                            fromPlayer = true,
                            statusEffect = if (neutralRank >= 2) SpellStatusEffect.STAGGER else SpellStatusEffect.PULL,
                            triggered = false
                        )
                    }
                } else {
                    groundEffects += GroundEffectEntity(
                        id = nextEntityId++,
                        kind = GroundEffectKind.SPELL_TELEGRAPH,
                        element = spec.element,
                        position = targetPos,
                        radius = effectiveRadius,
                        remainingSec = if (element == ElementType.FIRE && tier == SpellTier.MEDIUM) 0.34f else 0.44f,
                        totalSec = if (element == ElementType.FIRE && tier == SpellTier.MEDIUM) 0.34f else 0.44f,
                        damage = effectiveDamage,
                        fromPlayer = true,
                        statusEffect = effectiveStatus,
                        triggered = false
                    )
                }
            }
        }

        return true
    }

    private fun computePlayerSpellDamage(spec: SpellSpec, neutralRank: Int): Int {
        val neutralMult = if (spec.element == ElementType.NEUTRAL) {
            when (neutralRank) {
                0 -> 1.0f
                1 -> 1.22f
                2 -> 1.35f
                3 -> 1.50f
                else -> 1.65f + (neutralRank - 4) * 0.12f
            }
        } else {
            1.0f
        }
        return (spec.baseDamage * potencyMultiplier * neutralMult).toInt().coerceAtLeast(1)
    }

    private fun scaledRange(spec: SpellSpec, neutralRank: Int): Float {
        if (spec.element != ElementType.NEUTRAL) return spec.rangeUnits
        val mult = when {
            neutralRank == 0 -> 1.0f
            neutralRank == 1 -> 1.18f
            neutralRank == 2 -> 1.24f
            else -> 1.32f
        }
        return spec.rangeUnits * mult
    }

    private fun scaledRadius(spec: SpellSpec, neutralRank: Int): Float {
        if (spec.element != ElementType.NEUTRAL) return spec.radiusUnits
        val mult = if (neutralRank < 3) 1.0f else 1.35f
        return spec.radiusUnits * mult
    }

    fun triggerNearbyInteract(): EngineEvent? {
        val node = findNearbyInteractable() ?: return null
        return EngineEvent.InteractTriggered(node)
    }

    fun tick(dtRaw: Float): List<EngineEvent> {
        val dt = dtRaw.coerceIn(0.001f, 0.05f)
        val events = mutableListOf<EngineEvent>()
        if (queuedEvents.isNotEmpty()) {
            events += queuedEvents
            queuedEvents.clear()
        }

        if (tappedEntityTimerSec > 0f) {
            tappedEntityTimerSec -= dt
            if (tappedEntityTimerSec <= 0f) tappedEntityId = null
        }

        if (screenShake > 0f) screenShake = max(0f, screenShake - dt * 28f)
        if (bannerTimerSec > 0f) {
            bannerTimerSec -= dt
            if (bannerTimerSec <= 0f) activeBanner = null
        }

        // Hold full-screen defeat overlay for ~1.5s before awakening in Havenreach Square
        if (defeatHoldRemainingSec > 0f) {
            defeatHoldRemainingSec -= dt
            if (defeatHoldRemainingSec <= 0f) {
                defeatHoldRemainingSec = 0f
                playerHp = playerMaxHp
                elementCooldowns.clear()
                elementCooldownMax.clear()
                globalCastLockSec = 0f
                wardRemainingSec = 0f
                hasteBuffSec = 0f
                moveInput = Vec2.Zero
                loadZoneInternal(ZoneId.TOWN_HAVEN, WorldZones.get(ZoneId.TOWN_HAVEN).defaultSpawn)
                showBanner("Awakened at Havenreach Hearth.", 2.8f)
                events += EngineEvent.PlayerDefeated(ZoneId.TOWN_HAVEN)
            }
            return events
        }

        if (wardRemainingSec > 0f) wardRemainingSec = max(0f, wardRemainingSec - dt)
        if (hasteBuffSec > 0f) hasteBuffSec = max(0f, hasteBuffSec - dt)

        val inStagnation = groundEffects.any {
            it.kind == GroundEffectKind.LAIR_STAGNATION &&
                it.position.distanceTo(playerPos) <= it.radius
        }

        val cdTickRate = if (inStagnation) 0.55f else 1f
        val keys = elementCooldowns.keys.toList()
        for (key in keys) {
            val rem = (elementCooldowns[key] ?: 0f) - dt * cdTickRate
            if (rem <= 0f) {
                elementCooldowns.remove(key)
                elementCooldownMax.remove(key)
            } else {
                elementCooldowns[key] = rem
            }
        }
        if (globalCastLockSec > 0f) {
            globalCastLockSec = max(0f, globalCastLockSec - dt)
        }

        val castFactor = if (globalCastLockSec > 0f) 0.58f else 1f
        val hasteFactor = if (hasteBuffSec > 0f) 1.32f else 1f
        if (moveInput.length() > 0.05f) {
            playerFacing = moveInput.normalized()
            val speed = 272f * castFactor * hasteFactor
            val step = moveInput * (speed * dt)
            playerPos = moveWithCollision(playerPos, 18f, step)
        }

        groundEffects.forEach { eff ->
            if (eff.kind == GroundEffectKind.LAIR_UNDERTOW && eff.position.distanceTo(playerPos) <= eff.radius) {
                val pullDir = (eff.position - playerPos).normalized()
                playerPos = moveWithCollision(playerPos, 18f, pullDir * (56f * dt))
            }
        }

        // Exits overlapping spawn remain disarmed until the player walks completely out of them
        if (exitsPendingReentry.isNotEmpty()) {
            exitsPendingReentry = exitsPendingReentry.filterTo(mutableSetOf()) { targetId ->
                val matching = zone.exits.firstOrNull { it.targetZone == targetId }
                matching != null && playerPos.distanceTo(matching.position) <= matching.radius + 14f
            }
        }

        val exit = zone.exits.firstOrNull {
            it.targetZone !in exitsPendingReentry && it.position.distanceTo(playerPos) <= it.radius
        }
        if (exit != null) {
            loadZoneInternal(exit.targetZone, exit.spawnPos)
            events += EngineEvent.ZoneChanged(exit.targetZone)
            return events
        }

        updateAmbientParticles(dt)

        if (zone.isLairCorruptionActive && enemies.any { it.hp > 0 }) {
            lairHazardTimer -= dt
            if (lairHazardTimer <= 0f) {
                lairHazardTimer = 5.8f
                spawnLairCorruptionHazard()
            }
        }

        updateProjectiles(dt, events)
        if (defeatHoldRemainingSec <= 0f) {
            updateGroundEffects(dt, events)
        }
        if (defeatHoldRemainingSec <= 0f) {
            updateEnemies(dt, events)
        }

        if (queuedEvents.isNotEmpty()) {
            events += queuedEvents
            queuedEvents.clear()
        }

        for (idx in floatingTexts.indices.reversed()) {
            val ft = floatingTexts[idx]
            val rem = ft.remainingSec - dt
            if (rem <= 0f) {
                floatingTexts.removeAt(idx)
            } else {
                floatingTexts[idx] = ft.copy(
                    remainingSec = rem,
                    position = ft.position + Vec2(0f, -24f * dt)
                )
            }
        }

        return events
    }

    private fun updateProjectiles(dt: Float, events: MutableList<EngineEvent>) {
        val toRemove = mutableListOf<Int>()
        for (i in projectiles.indices) {
            val p = projectiles[i]
            val delta = p.velocity * dt
            val nextPos = p.position + delta
            val traveled = delta.length()

            if (isPointBlocked(nextPos, 5f) || p.remainingDistance - traveled <= 0f) {
                if (p.fromPlayer && p.aoeOnHitRadius > 0f) {
                    triggerFireExplosion(p.position, p.aoeOnHitRadius, p.damage, events)
                }
                toRemove += i
                continue
            }

            var updated = p.copy(
                position = nextPos,
                remainingDistance = p.remainingDistance - traveled
            )

            if (p.fromPlayer) {
                var consumed = false
                for (ei in enemies.indices) {
                    val enemy = enemies[ei]
                    if (enemy.hp <= 0 || enemy.id in updated.hitEnemyIds) continue
                    if (enemy.position.distanceTo(updated.position) <= enemy.archetype.radius + updated.radius) {
                        if (updated.aoeOnHitRadius > 0f) {
                            triggerFireExplosion(updated.position, updated.aoeOnHitRadius, updated.damage, events)
                        } else {
                            damageEnemy(ei, updated.damage, updated.element, updated.statusEffect, updated.position, events)
                        }
                        updated = updated.copy(hitEnemyIds = updated.hitEnemyIds + enemy.id)
                        if (!updated.piercing) {
                            consumed = true
                            break
                        }
                    }
                }
                if (consumed) {
                    toRemove += i
                    continue
                }
            } else {
                if (playerPos.distanceTo(updated.position) <= 18f + updated.radius) {
                    damagePlayer(updated.damage, updated.element)
                    toRemove += i
                    continue
                }
            }
            projectiles[i] = updated
        }
        for (idx in toRemove.sortedDescending()) {
            projectiles.removeAt(idx)
        }
    }

    private fun triggerFireExplosion(center: Vec2, radius: Float, damage: Int, events: MutableList<EngineEvent>) {
        groundEffects += GroundEffectEntity(
            id = nextEntityId++,
            kind = GroundEffectKind.RADIAL_BURST,
            element = ElementType.FIRE,
            position = center,
            radius = radius,
            remainingSec = 0.30f,
            totalSec = 0.30f,
            fromPlayer = true
        )
        groundEffects += GroundEffectEntity(
            id = nextEntityId++,
            kind = GroundEffectKind.SCORCH_ZONE,
            element = ElementType.FIRE,
            position = center,
            radius = radius * 0.72f,
            remainingSec = 2.6f,
            totalSec = 2.6f,
            damage = max(6, damage / 5),
            fromPlayer = true
        )
        applyAreaDamage(
            center = center,
            radius = radius,
            damage = damage,
            element = ElementType.FIRE,
            statusEffect = SpellStatusEffect.BURN,
            knockbackOrigin = center,
            events = events
        )
        if (playerPos.distanceTo(center) <= radius) {
            val selfDmg = max(6, (damage * 0.25f).toInt())
            damagePlayer(selfDmg, ElementType.FIRE, label = "SELF-BURN")
        }
        screenShake = 6f
    }

    private fun updateGroundEffects(dt: Float, events: MutableList<EngineEvent>) {
        val toRemove = mutableListOf<Int>()
        val spawned = mutableListOf<GroundEffectEntity>()
        for (i in groundEffects.indices) {
            var eff = groundEffects[i]
            val rem = eff.remainingSec - dt

            if (eff.kind == GroundEffectKind.SPELL_TELEGRAPH && !eff.triggered && rem <= 0.04f) {
                eff = eff.copy(triggered = true)
                if (eff.fromPlayer) {
                    if (eff.statusEffect == SpellStatusEffect.PULL) {
                        pullEnemiesToward(eff.position, eff.radius + 36f, 38f)
                    }
                    applyAreaDamage(
                        center = eff.position,
                        radius = eff.radius,
                        damage = eff.damage,
                        element = eff.element,
                        statusEffect = eff.statusEffect,
                        knockbackOrigin = eff.position,
                        events = events
                    )
                    if (eff.element == ElementType.FIRE) {
                        if (playerPos.distanceTo(eff.position) <= eff.radius) {
                            val selfDmg = max(5, (eff.damage * 0.25f).toInt())
                            damagePlayer(selfDmg, ElementType.FIRE, label = "SELF-BURN")
                        }
                        spawned += GroundEffectEntity(
                            id = nextEntityId++,
                            kind = GroundEffectKind.SCORCH_ZONE,
                            element = ElementType.FIRE,
                            position = eff.position,
                            radius = eff.radius * 0.75f,
                            remainingSec = 2.2f,
                            totalSec = 2.2f,
                            damage = max(5, eff.damage / 5),
                            fromPlayer = true
                        )
                    }
                    spawned += GroundEffectEntity(
                        id = nextEntityId++,
                        kind = GroundEffectKind.RADIAL_BURST,
                        element = eff.element,
                        position = eff.position,
                        radius = eff.radius,
                        remainingSec = 0.28f,
                        totalSec = 0.28f,
                        fromPlayer = true
                    )
                    screenShake = 5.5f
                } else {
                    if (playerPos.distanceTo(eff.position) <= eff.radius + 12f) {
                        damagePlayer(eff.damage, eff.element)
                    }
                    spawned += GroundEffectEntity(
                        id = nextEntityId++,
                        kind = GroundEffectKind.RADIAL_BURST,
                        element = eff.element,
                        position = eff.position,
                        radius = eff.radius,
                        remainingSec = 0.26f,
                        totalSec = 0.26f,
                        fromPlayer = false
                    )
                }
            }

            if ((eff.kind == GroundEffectKind.SCORCH_ZONE || eff.kind == GroundEffectKind.LAIR_OBSESSION) &&
                ((eff.remainingSec * 2f).toInt() != (rem * 2f).toInt())
            ) {
                if (eff.kind == GroundEffectKind.SCORCH_ZONE && eff.fromPlayer) {
                    applyAreaDamage(eff.position, eff.radius, eff.damage, ElementType.FIRE, SpellStatusEffect.NONE, eff.position, events)
                    if (playerPos.distanceTo(eff.position) <= eff.radius) {
                        damagePlayer(max(3, eff.damage / 2), ElementType.FIRE, label = "SCORCH")
                    }
                } else if (eff.kind == GroundEffectKind.LAIR_OBSESSION) {
                    if (playerPos.distanceTo(eff.position) <= eff.radius) {
                        damagePlayer(8, ElementType.FIRE)
                    }
                    applyAreaDamage(eff.position, eff.radius, 6, ElementType.FIRE, SpellStatusEffect.NONE, eff.position, events)
                }
            }

            if (rem <= 0f) {
                toRemove += i
            } else {
                groundEffects[i] = eff.copy(remainingSec = rem)
            }
        }
        for (idx in toRemove.sortedDescending()) {
            groundEffects.removeAt(idx)
        }
        groundEffects += spawned
    }

    private fun updateEnemies(dt: Float, events: MutableList<EngineEvent>) {
        for (i in enemies.indices) {
            var enemy = enemies[i]
            if (enemy.hp <= 0) continue

            if (enemy.burnTimer > 0f) {
                val prevTick = (enemy.burnTimer * 2f).toInt()
                val nextBurn = max(0f, enemy.burnTimer - dt)
                if ((nextBurn * 2f).toInt() != prevTick) {
                    enemy = enemy.copy(hp = max(0, enemy.hp - 6), burnTimer = nextBurn)
                    spawnFloatingText("6", enemy.position + Vec2(0f, -20f), FireRed)
                    if (enemy.hp <= 0) {
                        handleEnemyDeath(enemy, events)
                        enemies[i] = enemy
                        continue
                    }
                } else {
                    enemy = enemy.copy(burnTimer = nextBurn)
                }
            }

            if (enemy.slowTimer > 0f) enemy = enemy.copy(slowTimer = max(0f, enemy.slowTimer - dt))
            if (enemy.sunderTimer > 0f) enemy = enemy.copy(sunderTimer = max(0f, enemy.sunderTimer - dt))
            if (enemy.staggerTimer > 0f) {
                enemy = enemy.copy(staggerTimer = max(0f, enemy.staggerTimer - dt))
                enemies[i] = enemy
                continue
            }

            val distToPlayer = enemy.position.distanceTo(playerPos)
            val cd = max(0f, enemy.attackCooldown - dt)
            enemy = enemy.copy(attackCooldown = cd)

            when (enemy.phase) {
                EnemyAiPhase.PATROL -> {
                    if (distToPlayer < 290f) {
                        enemy = enemy.copy(phase = EnemyAiPhase.CHASE)
                    } else {
                        val toHome = enemy.homePosition - enemy.position
                        if (toHome.length() > 32f) {
                            val dir = toHome.normalized()
                            enemy = enemy.copy(
                                facing = dir,
                                position = moveWithCollision(enemy.position, enemy.archetype.radius, dir * (enemy.archetype.moveSpeed * 0.45f * dt))
                            )
                        }
                    }
                }

                EnemyAiPhase.CHASE -> {
                    val toPlayer = (playerPos - enemy.position).normalized()
                    enemy = enemy.copy(facing = toPlayer)
                    if (distToPlayer <= enemy.archetype.attackRange && cd <= 0f) {
                        val windUp = enemy.archetype.windUpSec
                        enemy = enemy.copy(
                            phase = EnemyAiPhase.WIND_UP,
                            phaseTimer = windUp,
                            targetPos = playerPos
                        )
                        val telegraphRadius = if (enemy.archetype.isBoss || enemy.archetype.isMiniBoss) 72f else if (enemy.archetype.attackRange > 140f) 46f else 54f
                        val telegraphPos = if (enemy.archetype.attackRange > 140f) playerPos else enemy.position + (toPlayer * (enemy.archetype.attackRange * 0.68f))
                        groundEffects += GroundEffectEntity(
                            id = nextEntityId++,
                            kind = GroundEffectKind.SPELL_TELEGRAPH,
                            element = enemy.archetype.element,
                            position = telegraphPos,
                            radius = telegraphRadius,
                            remainingSec = windUp,
                            totalSec = windUp,
                            damage = enemy.archetype.attackDamage,
                            fromPlayer = false
                        )
                    } else if (distToPlayer > enemy.archetype.attackRange * 0.85f) {
                        val slowFactor = if (enemy.slowTimer > 0f) 0.50f else 1f
                        val step = toPlayer * (enemy.archetype.moveSpeed * slowFactor * dt)
                        enemy = enemy.copy(
                            position = moveWithCollision(enemy.position, enemy.archetype.radius, step)
                        )
                    }
                }

                EnemyAiPhase.WIND_UP -> {
                    val rem = enemy.phaseTimer - dt
                    if (rem <= 0f) {
                        if (enemy.archetype.attackRange > 145f) {
                            val dir = (enemy.targetPos - enemy.position).normalized()
                            projectiles += ProjectileEntity(
                                id = nextEntityId++,
                                fromPlayer = false,
                                element = enemy.archetype.element,
                                position = enemy.position + (dir * 20f),
                                velocity = dir * 245f,
                                radius = if (enemy.archetype.isBoss) 16f else 12f,
                                damage = enemy.archetype.attackDamage,
                                remainingDistance = 300f
                            )
                        }
                        if (enemy.archetype == EnemyArchetype.BOSS_HOLLOW_SOVEREIGN) {
                            enemy = enemy.copy(sovereignPhaseIndex = (enemy.sovereignPhaseIndex + 1) % 4)
                        }
                        enemy = enemy.copy(
                            phase = EnemyAiPhase.RECOVER,
                            phaseTimer = 0.55f,
                            attackCooldown = enemy.archetype.cooldownSec
                        )
                    } else {
                        enemy = enemy.copy(phaseTimer = rem)
                    }
                }

                EnemyAiPhase.RECOVER -> {
                    val rem = enemy.phaseTimer - dt
                    enemy = if (rem <= 0f) {
                        enemy.copy(phase = EnemyAiPhase.CHASE, phaseTimer = 0f)
                    } else {
                        enemy.copy(phaseTimer = rem)
                    }
                }
            }

            enemies[i] = enemy
        }
    }

    private fun spawnLairCorruptionHazard() {
        val boss = enemies.firstOrNull { it.archetype == EnemyArchetype.BOSS_HOLLOW_SOVEREIGN && it.hp > 0 }
        val mode = boss?.sovereignPhaseIndex ?: rng.nextInt(4)
        val offset = Vec2(rng.nextFloat() * 140f - 70f, rng.nextFloat() * 140f - 70f)
        val pos = clampToZoneShape(playerPos + offset)
        when (mode) {
            0 -> {
                groundEffects += GroundEffectEntity(
                    id = nextEntityId++,
                    kind = GroundEffectKind.LAIR_STAGNATION,
                    element = ElementType.AIR,
                    position = pos,
                    radius = 96f,
                    remainingSec = 4.4f,
                    totalSec = 4.4f,
                    fromPlayer = false
                )
                showBanner("Stillness hardens into apathy...", 2.0f)
            }
            1 -> {
                groundEffects += GroundEffectEntity(
                    id = nextEntityId++,
                    kind = GroundEffectKind.LAIR_UNDERTOW,
                    element = ElementType.WATER,
                    position = pos,
                    radius = 104f,
                    remainingSec = 4.2f,
                    totalSec = 4.2f,
                    fromPlayer = false
                )
                showBanner("Currents twist to pull the unwary...", 2.0f)
            }
            2 -> {
                groundEffects += GroundEffectEntity(
                    id = nextEntityId++,
                    kind = GroundEffectKind.LAIR_OBSESSION,
                    element = ElementType.FIRE,
                    position = pos,
                    radius = 90f,
                    remainingSec = 3.8f,
                    totalSec = 3.8f,
                    fromPlayer = false
                )
                showBanner("Passion unbridled devours all...", 2.0f)
            }
            else -> {
                groundEffects += GroundEffectEntity(
                    id = nextEntityId++,
                    kind = GroundEffectKind.LAIR_TYRANNY,
                    element = ElementType.EARTH,
                    position = boss?.position ?: pos,
                    radius = 110f,
                    remainingSec = 4.6f,
                    totalSec = 4.6f,
                    fromPlayer = false
                )
                showBanner("Stone refuses to yield...", 2.0f)
            }
        }
    }

    private fun pullEnemiesToward(center: Vec2, range: Float, pullDist: Float) {
        for (ei in enemies.indices) {
            val enemy = enemies[ei]
            if (enemy.hp > 0 && enemy.position.distanceTo(center) <= range) {
                val pull = (center - enemy.position).normalized()
                enemies[ei] = enemy.copy(
                    position = moveWithCollision(enemy.position, enemy.archetype.radius, pull * pullDist)
                )
            }
        }
    }

    private fun applyAreaDamage(
        center: Vec2,
        radius: Float,
        damage: Int,
        element: ElementType,
        statusEffect: SpellStatusEffect,
        knockbackOrigin: Vec2,
        events: MutableList<EngineEvent>? = null
    ): Int {
        var hits = 0
        for (ei in enemies.indices) {
            val enemy = enemies[ei]
            if (enemy.hp <= 0) continue
            if (enemy.position.distanceTo(center) <= radius + enemy.archetype.radius) {
                damageEnemy(ei, damage, element, statusEffect, knockbackOrigin, events)
                hits++
            }
        }
        return hits
    }

    private fun damageEnemy(
        index: Int,
        rawDamage: Int,
        element: ElementType,
        statusEffect: SpellStatusEffect,
        origin: Vec2,
        events: MutableList<EngineEvent>?
    ) {
        var enemy = enemies[index]
        if (enemy.hp <= 0) return

        val inTyranny = groundEffects.any {
            it.kind == GroundEffectKind.LAIR_TYRANNY && it.position.distanceTo(enemy.position) <= it.radius
        }
        val tyrannyMult = if (inTyranny) 0.58f else 1.0f
        val typeMult = element.effectivenessAgainst(enemy.archetype.element)
        val sunderMult = if (enemy.sunderTimer > 0f) 1.30f else 1.0f
        val finalDmg = max(1, (rawDamage * tyrannyMult * typeMult * sunderMult).toInt())
        val newHp = max(0, enemy.hp - finalDmg)

        var newPos = enemy.position
        var newSlow = enemy.slowTimer
        var newBurn = enemy.burnTimer
        var newStagger = enemy.staggerTimer
        var newSunder = enemy.sunderTimer

        when (statusEffect) {
            SpellStatusEffect.KNOCKBACK -> {
                val pushDir = (enemy.position - origin).normalized()
                val pushDist = if (enemy.archetype.isBoss || enemy.archetype.isMiniBoss) 16f else 38f
                newPos = moveWithCollision(enemy.position, enemy.archetype.radius, pushDir * pushDist)
            }
            SpellStatusEffect.WARD -> {
                val pushDir = (enemy.position - origin).normalized()
                val pushDist = if (enemy.archetype.isBoss || enemy.archetype.isMiniBoss) 16f else 36f
                newPos = moveWithCollision(enemy.position, enemy.archetype.radius, pushDir * pushDist)
                newSunder = max(newSunder, 3.8f)
            }
            SpellStatusEffect.SLOW -> newSlow = max(newSlow, 3.5f)
            SpellStatusEffect.BURN -> newBurn = max(newBurn, 3.2f)
            SpellStatusEffect.SUNDER -> newSunder = max(newSunder, 4.5f)
            SpellStatusEffect.STAGGER -> {
                newStagger = max(newStagger, if (enemy.archetype.isBoss) 0.8f else 1.5f)
                newSunder = max(newSunder, 4.5f)
            }
            else -> Unit
        }

        enemy = enemy.copy(
            hp = newHp,
            position = newPos,
            slowTimer = newSlow,
            burnTimer = newBurn,
            staggerTimer = newStagger,
            sunderTimer = newSunder,
            phase = if (enemy.phase == EnemyAiPhase.PATROL) EnemyAiPhase.CHASE else enemy.phase
        )
        enemies[index] = enemy

        val (dmgLabel, labelColor) = when {
            typeMult > 1.1f -> "WEAK! $finalDmg" to BurnishedGold
            typeMult < 0.9f -> "RESIST $finalDmg" to MutedSteel
            else -> finalDmg.toString() to element.color
        }
        spawnFloatingText(dmgLabel, enemy.position + Vec2(0f, -24f), labelColor)
        events?.add(EngineEvent.SoundTriggered(GameSoundEffect.HIT))

        if (newHp <= 0) {
            handleEnemyDeath(enemy, events)
        }
    }

    private fun handleEnemyDeath(enemy: EnemyEntity, events: MutableList<EngineEvent>?) {
        val shards = enemy.archetype.shardReward
        spawnFloatingText("+$shards Shards", enemy.position + Vec2(0f, -42f), BurnishedGold)
        events?.add(EngineEvent.ShardsEarned(shards))

        val bossId = enemy.archetype.bossId
        if ((enemy.archetype.isBoss || enemy.archetype.isMiniBoss) && bossId != null) {
            defeatedBossIds = defeatedBossIds + bossId
            val heal = min(playerMaxHp - playerHp, 45)
            if (heal > 0) playerHp += heal

            val unlockedElem = enemy.archetype.unlocksStrongElement
            val rewardSigil = enemy.archetype.rewardSigil
            if (rewardSigil != null) {
                unlockedSigilElements = unlockedSigilElements + rewardSigil
            }
            val isFinal = enemy.archetype == EnemyArchetype.BOSS_HOLLOW_SOVEREIGN
            val msg = when {
                isFinal -> "Malakor falls. The warped mirror shatters into clear light."
                unlockedElem != null -> "${enemy.archetype.displayName} defeated! ${unlockedElem.displayName} Far spell awakened!"
                rewardSigil != null -> "${enemy.archetype.displayName} yields the ${rewardSigil.displayName} Sigil!"
                else -> "${enemy.archetype.displayName} defeated!"
            }
            showBanner(msg, 3.6f)
            events?.add(EngineEvent.SoundTriggered(GameSoundEffect.BOSS_VICTORY))
            events?.add(
                EngineEvent.BossDefeated(
                    bossId = bossId,
                    rewardSigil = rewardSigil,
                    unlockedStrongElement = unlockedElem,
                    isMiniBoss = enemy.archetype.isMiniBoss,
                    isFinalSovereign = isFinal
                )
            )
        }
    }

    private fun healPlayer(amount: Int) {
        val healed = min(playerMaxHp - playerHp, amount)
        if (healed > 0) {
            playerHp += healed
            spawnFloatingText("+$healed HP", playerPos + Vec2(0f, -32f), EmeraldVital)
            queuedEvents += EngineEvent.SoundTriggered(GameSoundEffect.HEAL)
        }
    }

    private fun damagePlayer(rawDamage: Int, element: ElementType, label: String? = null) {
        if (zone.isSafeZone || defeatHoldRemainingSec > 0f) return
        val dmg = if (wardRemainingSec > 0f) max(1, (rawDamage * 0.60f).toInt()) else rawDamage
        playerHp = max(0, playerHp - dmg)
        screenShake = 5.5f
        val text = if (label != null) "$label -$dmg" else "-$dmg"
        spawnFloatingText(text, playerPos + Vec2(0f, -28f), CrimsonDanger)

        if (playerHp <= 0) {
            defeatHoldRemainingSec = 1.55f
            moveInput = Vec2.Zero
            queuedEvents += EngineEvent.SoundTriggered(GameSoundEffect.DEFEAT)
        } else {
            queuedEvents += EngineEvent.SoundTriggered(GameSoundEffect.PLAYER_HURT)
        }
    }

    private fun loadZoneInternal(zoneId: ZoneId, spawnPos: Vec2) {
        zone = WorldZones.get(zoneId)
        playerPos = clampToZoneShape(spawnPos)
        exitsPendingReentry = zone.exits
            .filter { it.position.distanceTo(playerPos) <= it.radius + 14f }
            .map { it.targetZone }
            .toSet()
        tappedEntityId = null
        tappedEntityTimerSec = 0f
        projectiles.clear()
        groundEffects.clear()
        floatingTexts.clear()
        enemies.clear()
        lairHazardTimer = 4.2f

        zone.enemySpawns.forEach { spawn ->
            val skipBoss = (spawn.archetype.isBoss || spawn.archetype.isMiniBoss) &&
                spawn.archetype.bossId != null &&
                spawn.archetype.bossId in defeatedBossIds &&
                spawn.archetype != EnemyArchetype.BOSS_HOLLOW_SOVEREIGN
            if (!skipBoss) {
                enemies += EnemyEntity(
                    id = nextEntityId++,
                    archetype = spawn.archetype,
                    position = spawn.position,
                    homePosition = spawn.position,
                    hp = spawn.archetype.baseHp,
                    maxHp = spawn.archetype.baseHp
                )
            }
        }

        ambientParticles.clear()
        repeat(24) {
            ambientParticles += AmbientParticle(
                position = Vec2(rng.nextFloat() * zone.worldWidth, rng.nextFloat() * zone.worldHeight),
                velocity = Vec2(rng.nextFloat() * 20f - 10f, rng.nextFloat() * 20f - 10f),
                size = 2f + rng.nextFloat() * 3f,
                alpha = 0.25f + rng.nextFloat() * 0.45f,
                color = zone.particleColor
            )
        }

        showBanner("${zone.title} — ${zone.virtueTheme}", 2.5f)
    }

    private fun updateAmbientParticles(dt: Float) {
        for (i in ambientParticles.indices) {
            val pt = ambientParticles[i]
            var nx = pt.position.x + pt.velocity.x * dt
            var ny = pt.position.y + pt.velocity.y * dt
            if (nx < 0f) nx += zone.worldWidth
            if (nx > zone.worldWidth) nx -= zone.worldWidth
            if (ny < 0f) ny += zone.worldHeight
            if (ny > zone.worldHeight) ny -= zone.worldHeight
            ambientParticles[i] = pt.copy(position = Vec2(nx, ny))
        }
    }

    private fun moveWithCollision(pos: Vec2, radius: Float, delta: Vec2): Vec2 {
        val tryX = Vec2(pos.x + delta.x, pos.y)
        val afterX = if (!isPointBlocked(tryX, radius)) tryX else pos
        val tryY = Vec2(afterX.x, afterX.y + delta.y)
        return if (!isPointBlocked(tryY, radius)) tryY else afterX
    }

    private fun clampToZoneShape(pos: Vec2, margin: Float = 26f): Vec2 {
        val clamped = Vec2(
            pos.x.coerceIn(margin, zone.worldWidth - margin),
            pos.y.coerceIn(margin, zone.worldHeight - margin)
        )
        if (isPointInsideWalkableShape(clamped, 8f)) return clamped
        val rect = zone.walkableRects.minByOrNull { r ->
            val cx = clamped.x.coerceIn(r.x + margin, r.x + r.width - margin)
            val cy = clamped.y.coerceIn(r.y + margin, r.y + r.height - margin)
            clamped.distanceTo(Vec2(cx, cy))
        } ?: return clamped
        return Vec2(
            clamped.x.coerceIn(rect.x + margin, rect.x + rect.width - margin),
            clamped.y.coerceIn(rect.y + margin, rect.y + rect.height - margin)
        )
    }

    private fun isPointInsideWalkableShape(pos: Vec2, radius: Float): Boolean {
        val samples = arrayOf(
            pos,
            Vec2(pos.x - radius, pos.y),
            Vec2(pos.x + radius, pos.y),
            Vec2(pos.x, pos.y - radius),
            Vec2(pos.x, pos.y + radius)
        )
        return samples.all { pt ->
            zone.walkableRects.any { rect -> rect.contains(pt, margin = 4f) }
        }
    }

    private fun isPointBlocked(pos: Vec2, radius: Float): Boolean {
        if (!isPointInsideWalkableShape(pos, radius)) return true
        for (obs in zone.obstacles) {
            val closestX = pos.x.coerceIn(obs.x, obs.x + obs.width)
            val closestY = pos.y.coerceIn(obs.y, obs.y + obs.height)
            val dx = pos.x - closestX
            val dy = pos.y - closestY
            if (dx * dx + dy * dy < radius * radius) return true
        }
        return false
    }

    private fun findNearbyInteractable(): InteractableNode? =
        zone.interactables.firstOrNull { it.position.distanceTo(playerPos) <= it.radius + 14f }

    private fun showBanner(text: String, durationSec: Float) {
        activeBanner = text
        bannerTimerSec = durationSec
    }

    private fun spawnFloatingText(text: String, pos: Vec2, color: Color) {
        floatingTexts += FloatingText(
            id = nextEntityId++,
            text = text,
            position = pos,
            color = color,
            remainingSec = 0.9f
        )
    }

    fun snapshot(): GameWorldFrame {
        val inStag = groundEffects.any {
            it.kind == GroundEffectKind.LAIR_STAGNATION && it.position.distanceTo(playerPos) <= it.radius
        }
        val unlockedStrong = ElementType.entries.filter { isStrongUnlocked(it) }.toSet()
        return GameWorldFrame(
            zone = zone,
            playerPos = playerPos,
            playerFacing = playerFacing,
            playerHp = playerHp,
            playerMaxHp = playerMaxHp,
            wardRemainingSec = wardRemainingSec,
            hasteRemainingSec = hasteBuffSec,
            selectedElement = selectedElement,
            elementCooldowns = elementCooldowns.toMap(),
            elementCooldownMax = elementCooldownMax.toMap(),
            unlockedStrongElements = unlockedStrong,
            unlockedSigilElements = unlockedSigilElements,
            neutralEvolutionRank = SpellCatalog.neutralEvolutionRank(defeatedBossIds),
            unlockedSigilsCount = unlockedSigilElements.size,
            globalCastLockSec = globalCastLockSec,
            globalCastLockMaxSec = globalCastLockMaxSec,
            isDefeatOverlayActive = defeatHoldRemainingSec > 0f,
            defeatCountdownSec = defeatHoldRemainingSec,
            enemies = enemies.filter { it.hp > 0 },
            projectiles = projectiles.toList(),
            groundEffects = groundEffects.toList(),
            floatingTexts = floatingTexts.toList(),
            ambientParticles = ambientParticles.toList(),
            nearbyExit = zone.exits.firstOrNull { it.position.distanceTo(playerPos) <= it.radius + 12f },
            nearbyInteractable = findNearbyInteractable(),
            tappedEntityId = tappedEntityId,
            activeBanner = activeBanner,
            screenShake = screenShake,
            isPlayerInStagnation = inStag
        )
    }
}
