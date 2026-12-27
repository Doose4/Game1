package com.example.game

import com.example.data.CampaignSave
import com.example.game.combat.CombatDamageCalculator
import com.example.game.combat.CombatDamageDirection
import com.example.game.combat.CombatDamageResolutionConfig
import com.example.game.combat.CombatDamageResolver
import com.example.game.combat.DamageCalculator
import com.example.game.combat.DamageRandomSource
import com.example.game.combat.NeutralAbility
import com.example.game.movement.CollisionSystem
import com.example.game.progression.CharacterStatsCalculator
import com.example.game.progression.PermanentCharacterStats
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
    val isPlayerInStagnation: Boolean = false,
    val isLiveNeutralCombatActive: Boolean = false,
    val composureRemainingSec: Float = 0f,
    val neutralCastLockSec: Float = 0f,
    val trainingTargetRespawnSec: Float = 0f,
    val trainingPlayerHp: Int = DebugTrainingRoom.TRAINING_PLAYER_MAX_HP,
    val trainingPlayerMaxHp: Int = DebugTrainingRoom.TRAINING_PLAYER_MAX_HP,
    val activeTrainingEncounter: TrainingEncounter = TrainingEncounter.TRAINING_TARGET,
    val trainingDefeatResetSec: Float = 0f,
    val isTrainingEncounterComplete: Boolean = false,
    val trainingProgression: TrainingProgressionSummary? = null,
    val levelUpNoticeText: String? = null,
    val neutralLevelUpNoticeText: String? = null,
    val xpLevelUpEventId: Long = 0L
)

sealed interface EngineEvent {
    data class ZoneChanged(val newZone: String) : EngineEvent
    data class ShardsEarned(val amount: Int) : EngineEvent
    data class BossDefeated(
        val bossId: String,
        val rewardSigil: ElementType?,
        val unlockedStrongElement: ElementType?,
        val isMiniBoss: Boolean,
        val isFinalSovereign: Boolean
    ) : EngineEvent
    data class PlayerDefeated(val returnedToZone: String) : EngineEvent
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

class GameEngine @JvmOverloads constructor(
    initialSave: CampaignSave,
    private val spellRegistry: SpellRegistry = SpellCatalog,
    private val enemyRegistry: EnemyRegistry = EnemyCatalog,
    private val zoneRegistry: ZoneRegistry = WorldZones,
    initialDebugTrainingRoomEnabled: Boolean = false,
    neutralDamageRandomSource: DamageRandomSource? = null
) {
    private var debugTrainingRoomEnabled: Boolean = initialDebugTrainingRoomEnabled
    private var zone: ZoneDefinition = resolveRuntimeZone(
        zoneRegistry.get(zoneRegistry.parseOrDefault(initialSave.currentZoneId))
    )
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
    private var exitsPendingReentry: Set<String> = emptySet()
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
    private val neutralRng: DamageRandomSource =
        neutralDamageRandomSource ?: DamageRandomSource.fromRandom(rng)
    private val baseOpeningNeutralStats: PermanentCharacterStats =
        CharacterStatsCalculator.calculate(characterLevel = DebugTrainingRoom.NEUTRAL_PLAYER_CHAR_LEVEL)
    private var trainingTargetRespawnSec: Float = 0f
    private var neutralCastLockSec: Float = 0f
    private var composureRemainingSec: Float = 0f
    private var activeTrainingEncounter: TrainingEncounter = TrainingEncounter.TRAINING_TARGET
    private var trainingPlayerHp: Int = DebugTrainingRoom.TRAINING_PLAYER_MAX_HP
    private var trainingPlayerMaxHp: Int = DebugTrainingRoom.TRAINING_PLAYER_MAX_HP
    private var trainingDefeatResetSec: Float = 0f
    private var trainingEncounterComplete: Boolean = false
    private var trainingProgression: TrainingProgressionSession? = null
    private var levelUpNoticeText: String? = null
    private var neutralLevelUpNoticeText: String? = null
    private var levelUpNoticeTimerSec: Float = 0f
    private var lastXpLevelUpEventId: Long = 0L
    private var pendingTrainingClearOnWaveEnd: Boolean = false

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
        if (!input.x.isFinite() || !input.y.isFinite()) {
            moveInput = Vec2.Zero
            return
        }
        if (defeatHoldRemainingSec > 0f || (isLiveNeutralCombatActive() && trainingDefeatResetSec > 0f)) {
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
        spawnFloatingText("FULL HP", playerPos + Vec2(0f, -34f), GamePalette.EMERALD_VITAL)
        queuedEvents += EngineEvent.SoundTriggered(GameSoundEffect.HEAL)
        showBanner("Hearth warmth restores your vitality.", 2.2f)
    }

    fun isLiveNeutralCombatActive(): Boolean =
        debugTrainingRoomEnabled && zone.id == DebugTrainingRoom.ZONE_ID

    fun currentNeutralCombatStats(): PermanentCharacterStats {
        val baseStats = trainingProgression?.permanentStats ?: baseOpeningNeutralStats
        if (composureRemainingSec <= 0f) return baseStats
        return baseStats.copy(
            defenseHundredths = DebugTrainingRoom.applyComposureBonusHundredths(
                baseStats.defenseHundredths
            ),
            closeAttackHundredths = DebugTrainingRoom.applyComposureBonusHundredths(
                baseStats.closeAttackHundredths
            ),
            farAttackHundredths = DebugTrainingRoom.applyComposureBonusHundredths(
                baseStats.farAttackHundredths
            )
        )
    }

    fun castNeutralAbility(ability: NeutralAbility): Boolean {
        if (!isLiveNeutralCombatActive()) return false
        if (defeatHoldRemainingSec > 0f || trainingDefeatResetSec > 0f) return false
        if ((elementCooldowns[ElementType.NEUTRAL] ?: 0f) > 0f) return false

        return when (ability) {
            NeutralAbility.STRIKE -> castNeutralStrike()
            NeutralAbility.SLINGSHOT -> castNeutralSlingshot()
            NeutralAbility.COMPOSURE -> castNeutralComposure()
        }
    }

    private fun applySharedNeutralCooldown(durationSec: Float) {
        val existing = elementCooldowns[ElementType.NEUTRAL] ?: 0f
        if (durationSec > existing) {
            elementCooldowns[ElementType.NEUTRAL] = durationSec
            elementCooldownMax[ElementType.NEUTRAL] = durationSec
        }
    }

    private fun resolveNeutralAimDirection(aimRange: Float): Vec2 {
        if (kitingAutoAim) {
            val nearest = enemies
                .filter { it.hp > 0 && it.position.distanceTo(playerPos) <= aimRange }
                .minByOrNull { it.position.distanceTo(playerPos) }
            if (nearest != null) {
                playerFacing = (nearest.position - playerPos).normalized()
            }
        }
        return playerFacing.normalized()
    }

    private fun castNeutralStrike(): Boolean {
        val dir = resolveNeutralAimDirection(DebugTrainingRoom.STRIKE_REACH_UNITS + 70f)
        val stats = currentNeutralCombatStats()
        applySharedNeutralCooldown(DebugTrainingRoom.STRIKE_COOLDOWN_SEC)
        neutralCastLockSec = DebugTrainingRoom.STRIKE_CAST_LOCK_SEC
        queuedEvents += EngineEvent.SoundTriggered(GameSoundEffect.CAST_CLOSE)

        groundEffects += GroundEffectEntity(
            id = nextEntityId++,
            kind = GroundEffectKind.RECT_SLASH,
            element = ElementType.NEUTRAL,
            position = playerPos,
            facing = dir,
            radius = DebugTrainingRoom.STRIKE_REACH_UNITS,
            remainingSec = DebugTrainingRoom.STRIKE_VISUAL_DURATION_SEC,
            totalSec = DebugTrainingRoom.STRIKE_VISUAL_DURATION_SEC,
            damage = 0,
            fromPlayer = true,
            length = DebugTrainingRoom.STRIKE_REACH_UNITS,
            width = DebugTrainingRoom.STRIKE_WIDTH_UNITS
        )

        val hitIds = mutableSetOf<Int>()
        for (ei in enemies.indices) {
            val enemy = enemies[ei]
            if (enemy.hp <= 0 || enemy.id in hitIds) continue
            val inRect = CollisionSystem.intersectsOrientedRectCircle(
                origin = playerPos,
                direction = dir,
                reach = DebugTrainingRoom.STRIKE_REACH_UNITS,
                halfWidth = DebugTrainingRoom.STRIKE_HALF_WIDTH_UNITS,
                circleCenter = enemy.position,
                circleRadius = enemy.radius
            )
            if (!inRect) continue
            if (CollisionSystem.segmentIntersectsObstacle(playerPos, enemy.position, zone.obstacles)) {
                continue
            }
            hitIds += enemy.id
            applyNeutralTrainingDamage(
                index = ei,
                attackStatHundredths = stats.closeAttackHundredths,
                abilityPower = DebugTrainingRoom.STRIKE_POWER,
                events = queuedEvents
            )
            if (pendingTrainingClearOnWaveEnd) break
        }
        flushPendingTrainingClear()
        return true
    }

    private fun castNeutralSlingshot(): Boolean {
        val dir = resolveNeutralAimDirection(DebugTrainingRoom.SLINGSHOT_MAX_RANGE_UNITS)
        val stats = currentNeutralCombatStats()
        applySharedNeutralCooldown(DebugTrainingRoom.SLINGSHOT_COOLDOWN_SEC)
        neutralCastLockSec = DebugTrainingRoom.SLINGSHOT_CAST_LOCK_SEC
        queuedEvents += EngineEvent.SoundTriggered(GameSoundEffect.CAST_FAR)

        projectiles += ProjectileEntity(
            id = nextEntityId++,
            fromPlayer = true,
            element = ElementType.NEUTRAL,
            position = playerPos,
            velocity = dir * DebugTrainingRoom.SLINGSHOT_SPEED_UNITS_PER_SEC,
            radius = DebugTrainingRoom.SLINGSHOT_PROJECTILE_RADIUS,
            damage = 0,
            remainingDistance = DebugTrainingRoom.SLINGSHOT_MAX_RANGE_UNITS,
            piercing = false,
            statusEffect = SpellStatusEffect.NONE,
            aoeOnHitRadius = 0f,
            visual = ProjectileVisual.ORB,
            isNeutralTrainingProjectile = true,
            neutralAttackHundredths = stats.farAttackHundredths,
            neutralAbilityPower = DebugTrainingRoom.SLINGSHOT_POWER
        )
        return true
    }

    private fun castNeutralComposure(): Boolean {
        applySharedNeutralCooldown(DebugTrainingRoom.COMPOSURE_COOLDOWN_SEC)
        neutralCastLockSec = DebugTrainingRoom.COMPOSURE_CAST_LOCK_SEC
        composureRemainingSec = DebugTrainingRoom.COMPOSURE_DURATION_SEC
        spawnFloatingText("COMPOSURE", playerPos + Vec2(0f, -38f), GamePalette.NEUTRAL_GRAY)
        queuedEvents += EngineEvent.SoundTriggered(GameSoundEffect.HEAL)
        return true
    }

    fun selectTrainingEncounter(encounter: TrainingEncounter): Boolean {
        if (!isLiveNeutralCombatActive()) return false
        activeTrainingEncounter = encounter
        val banner = if (encounter == TrainingEncounter.OPENING_SEQUENCE) {
            TrainingProgressionSession.OPENING_WAVES.first().label
        } else {
            "${encounter.displayName} ready."
        }
        resetActiveTrainingEncounter(bannerText = banner, preserveSequenceProgress = false)
        return true
    }

    private fun spawnAndRegisterOpeningWave(session: TrainingProgressionSession) {
        session.clearActiveEnemyTracking()
        val spawns = TrainingCombat.spawnOpeningWave(session.waveIndex) { nextEntityId++ }
        spawns.forEach { spawn ->
            enemies += spawn.enemy
            session.registerEnemy(spawn.enemy.id, spawn.slotKey, spawn.rewardSpec)
        }
    }

    private fun clearLevelUpNotice() {
        levelUpNoticeText = null
        neutralLevelUpNoticeText = null
        levelUpNoticeTimerSec = 0f
    }

    private fun flushPendingTrainingClear() {
        if (!pendingTrainingClearOnWaveEnd) return
        pendingTrainingClearOnWaveEnd = false
        projectiles.clear()
        groundEffects.removeAll { it.kind == GroundEffectKind.SPELL_TELEGRAPH }
    }

    private fun resetActiveTrainingEncounter(
        bannerText: String,
        preserveSequenceProgress: Boolean = false
    ) {
        trainingTargetRespawnSec = 0f
        neutralCastLockSec = 0f
        globalCastLockSec = 0f
        composureRemainingSec = 0f
        wardRemainingSec = 0f
        hasteBuffSec = 0f
        elementCooldowns.remove(ElementType.NEUTRAL)
        elementCooldownMax.remove(ElementType.NEUTRAL)
        trainingDefeatResetSec = 0f
        trainingEncounterComplete = false
        pendingTrainingClearOnWaveEnd = false
        moveInput = Vec2.Zero
        playerPos = clampToZoneShape(DebugTrainingRoom.DEFAULT_SPAWN)
        playerFacing = DebugTrainingRoom.INITIAL_FACING
        projectiles.clear()
        groundEffects.clear()
        floatingTexts.clear()
        enemies.clear()

        if (activeTrainingEncounter == TrainingEncounter.OPENING_SEQUENCE) {
            val session = if (preserveSequenceProgress && trainingProgression != null) {
                trainingProgression!!.also { it.clearInterWaveTimer() }
            } else {
                clearLevelUpNotice()
                lastXpLevelUpEventId = 0L
                TrainingProgressionSession().also { trainingProgression = it }
            }
            trainingPlayerMaxHp = session.maxHpWhole
            trainingPlayerHp = trainingPlayerMaxHp
            spawnAndRegisterOpeningWave(session)
        } else {
            trainingProgression = null
            clearLevelUpNotice()
            lastXpLevelUpEventId = 0L
            trainingPlayerMaxHp = DebugTrainingRoom.TRAINING_PLAYER_MAX_HP
            trainingPlayerHp = trainingPlayerMaxHp
            enemies += TrainingCombat.spawnEncounter(activeTrainingEncounter) { nextEntityId++ }
        }
        showBanner(bannerText, 2.2f)
    }

    private fun clearTrainingCombatState() {
        trainingTargetRespawnSec = 0f
        neutralCastLockSec = 0f
        composureRemainingSec = 0f
        trainingProgression = null
        clearLevelUpNotice()
        lastXpLevelUpEventId = 0L
        trainingPlayerMaxHp = DebugTrainingRoom.TRAINING_PLAYER_MAX_HP
        trainingPlayerHp = trainingPlayerMaxHp
        trainingDefeatResetSec = 0f
        trainingEncounterComplete = false
        pendingTrainingClearOnWaveEnd = false
        activeTrainingEncounter = TrainingEncounter.TRAINING_TARGET
        elementCooldowns.remove(ElementType.NEUTRAL)
        elementCooldownMax.remove(ElementType.NEUTRAL)
    }

    fun setDebugTrainingRoomEnabled(enabled: Boolean): Boolean {
        if (debugTrainingRoomEnabled == enabled) return false
        debugTrainingRoomEnabled = enabled
        when {
            !enabled && zone.id == DebugTrainingRoom.ZONE_ID -> {
                val town = zoneRegistry.get(ZoneId.TOWN_HAVEN)
                loadZoneInternal(town, town.defaultSpawn, initialFacing = DebugTrainingRoom.INITIAL_FACING)
            }
            zone.id == ZoneId.TOWN_HAVEN.name -> {
                zone = resolveRuntimeZone(zoneRegistry.get(ZoneId.TOWN_HAVEN))
            }
        }
        return true
    }

    fun warpToZone(zoneId: String) {
        val resolvedId = zoneRegistry.findById(zoneId)?.id ?: zoneRegistry.parseOrDefault(zoneId)
        val target = resolveZoneDefinition(resolvedId)
        loadZoneInternal(target, target.defaultSpawn)
    }

    fun warpToZone(zoneId: ZoneId) = warpToZone(zoneId.name)

    fun tryEnterMirrorPortal(): Boolean {
        if (unlockedSigilElements.size < 4) {
            showBanner("Mirror Portal sealed — claim all 4 Sigils (${unlockedSigilElements.size}/4).", 2.8f)
            return false
        }
        val target = zoneRegistry.findById(ZoneId.FINAL_SANCTUM.name)
        if (target == null) {
            showBanner("Mirror Portal destination is unavailable.", 2.4f)
            return false
        }
        loadZoneInternal(target.id, target.defaultSpawn)
        queuedEvents += EngineEvent.ZoneChanged(target.id)
        return true
    }

    private fun specOf(enemyId: String): EnemySpec = enemyRegistry.get(enemyId)

    fun isStrongUnlocked(element: ElementType): Boolean {
        if (element == ElementType.NEUTRAL) return true
        val req = enemyRegistry.requiredMiniBossId(element) ?: return true
        return req in defeatedBossIds
    }

    fun castSpell(tier: SpellTier): Boolean = castSpell(selectedElement, tier)

    fun castSpell(element: ElementType, tier: SpellTier): Boolean {
        if (defeatHoldRemainingSec > 0f) return false
        selectedElement = element
        if (tier == SpellTier.STRONG && !isStrongUnlocked(element)) {
            showBanner("Defeat Stage-2 guardian to awaken ${element.displayName}'s Far spell!", 2.4f)
            return false
        }
        if ((elementCooldowns[element] ?: 0f) > 0f) return false

        val spec = spellRegistry.get(element, tier)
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
        val (fullCd, halfCd) = DamageCalculator.computeSpellCooldowns(spec.cooldownSec, hasteMultiplier)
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
        val effectiveStatus = if (
            DamageCalculator.shouldUpgradeNeutralToSunder(
                isNeutral = element == ElementType.NEUTRAL,
                neutralRank = neutralRank,
                hasBaseStatus = spec.statusEffect != SpellStatusEffect.NONE
            )
        ) {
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
                spawnFloatingText("HASTE!", playerPos + Vec2(0f, -38f), GamePalette.WATER_BLUE)
            }
            hasteBuffSec = max(hasteBuffSec, dur)
        }
        if (element == ElementType.EARTH && tier == SpellTier.STRONG) {
            wardRemainingSec = max(wardRemainingSec, 4.8f)
            spawnFloatingText("WARD!", playerPos + Vec2(0f, -38f), GamePalette.EARTH_GREEN)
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
                        damage = DamageCalculator.computeScaledSubDamage(effectiveDamage, 0.55f),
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
                    spawnFloatingText("WARD!", playerPos + Vec2(0f, -38f), GamePalette.EARTH_GREEN)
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
                    val splitDmg = DamageCalculator.computeScaledSubDamage(effectiveDamage, 0.55f)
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
                        val dmg = if (idx == 0) effectiveDamage else DamageCalculator.computeScaledSubDamage(effectiveDamage, 0.58f)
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

    private fun computePlayerSpellDamage(spec: SpellSpec, neutralRank: Int): Int =
        DamageCalculator.computePlayerSpellDamage(
            baseDamage = spec.baseDamage,
            isNeutral = spec.element == ElementType.NEUTRAL,
            neutralRank = neutralRank,
            potencyMultiplier = potencyMultiplier
        )

    private fun scaledRange(spec: SpellSpec, neutralRank: Int): Float =
        DamageCalculator.scaledRange(
            baseRangeUnits = spec.rangeUnits,
            isNeutral = spec.element == ElementType.NEUTRAL,
            neutralRank = neutralRank
        )

    private fun scaledRadius(spec: SpellSpec, neutralRank: Int): Float =
        DamageCalculator.scaledRadius(
            baseRadiusUnits = spec.radiusUnits,
            isNeutral = spec.element == ElementType.NEUTRAL,
            neutralRank = neutralRank
        )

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
                val respawnZoneId = zoneRegistry.parseOrDefault(ZoneId.TOWN_HAVEN.name)
                loadZoneInternal(respawnZoneId, zoneRegistry.get(respawnZoneId).defaultSpawn)
                showBanner("Awakened at Havenreach Hearth.", 2.8f)
                events += EngineEvent.PlayerDefeated(respawnZoneId)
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
        if (neutralCastLockSec > 0f) {
            neutralCastLockSec = max(0f, neutralCastLockSec - dt)
        }
        if (composureRemainingSec > 0f) {
            composureRemainingSec = max(0f, composureRemainingSec - dt)
        }
        if (levelUpNoticeTimerSec > 0f) {
            levelUpNoticeTimerSec = max(0f, levelUpNoticeTimerSec - dt)
            if (levelUpNoticeTimerSec <= 0f) {
                levelUpNoticeText = null
                neutralLevelUpNoticeText = null
            }
        }
        if (isLiveNeutralCombatActive() && trainingDefeatResetSec > 0f) {
            trainingDefeatResetSec = max(0f, trainingDefeatResetSec - dt)
            moveInput = Vec2.Zero
            if (trainingDefeatResetSec <= 0f) {
                val retrySession = trainingProgression
                if (retrySession != null) {
                    resetActiveTrainingEncounter(
                        bannerText = "Retrying ${retrySession.currentWave.label}",
                        preserveSequenceProgress = true
                    )
                } else {
                    resetActiveTrainingEncounter(bannerText = "${activeTrainingEncounter.displayName} reset.")
                }
            }
            return events
        }
        if (isLiveNeutralCombatActive()) {
            val session = trainingProgression
            if (session != null && session.interWaveTimerSec > 0f) {
                if (session.tickInterWave(dt)) {
                    projectiles.clear()
                    groundEffects.removeAll { it.kind == GroundEffectKind.SPELL_TELEGRAPH }
                    spawnAndRegisterOpeningWave(session)
                    showBanner(session.currentWave.label, 2.2f)
                }
            }
        }
        if (isLiveNeutralCombatActive() && trainingTargetRespawnSec > 0f) {
            trainingTargetRespawnSec = max(0f, trainingTargetRespawnSec - dt)
            if (trainingTargetRespawnSec <= 0f) {
                enemies.removeAll { it.isTrainingTarget }
                enemies += DebugTrainingRoom.createTrainingTarget(nextEntityId++)
            }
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
            val wasTraining = zone.id == DebugTrainingRoom.ZONE_ID
            val enteringTraining = debugTrainingRoomEnabled && exit.targetZone == DebugTrainingRoom.ZONE_ID
            val nextZone = resolveZoneDefinition(exit.targetZone)
            val initialFacing = when {
                enteringTraining -> DebugTrainingRoom.INITIAL_FACING
                wasTraining -> DebugTrainingRoom.TOWN_RETURN_FACING
                else -> null
            }
            loadZoneInternal(nextZone, exit.spawnPos, initialFacing = initialFacing)
            if (!enteringTraining && !wasTraining) {
                events += EngineEvent.ZoneChanged(nextZone.id)
            }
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
            if (pendingTrainingClearOnWaveEnd) break
            val p = projectiles[i]
            val delta = p.velocity * dt
            val traveled = delta.length()
            if (p.isNeutralTrainingProjectile) {
                val clampedTraveled = min(traveled, max(0f, p.remainingDistance))
                val stepEnd = if (traveled > 1e-6f) {
                    p.position + delta * (clampedTraveled / traveled)
                } else {
                    p.position
                }
                val obsT = CollisionSystem.segmentObstacleHitFraction(
                    start = p.position,
                    end = stepEnd,
                    obstacles = zone.obstacles,
                    padding = p.radius
                )
                var bestEnemyIdx = -1
                var bestEnemyT = Float.MAX_VALUE
                for (ei in enemies.indices) {
                    val enemy = enemies[ei]
                    if (enemy.hp <= 0 || enemy.id in p.hitEnemyIds) continue
                    val hitT = CollisionSystem.segmentCircleHitFraction(
                        start = p.position,
                        end = stepEnd,
                        circleCenter = enemy.position,
                        circleRadius = enemy.radius + p.radius
                    )
                    if (hitT != null && hitT < bestEnemyT) {
                        bestEnemyT = hitT
                        bestEnemyIdx = ei
                    }
                }
                if (bestEnemyIdx >= 0 && (obsT == null || bestEnemyT <= obsT)) {
                    applyNeutralTrainingDamage(
                        index = bestEnemyIdx,
                        attackStatHundredths = p.neutralAttackHundredths,
                        abilityPower = p.neutralAbilityPower,
                        events = events
                    )
                    if (pendingTrainingClearOnWaveEnd) break
                    toRemove += i
                    continue
                }
                if (obsT != null ||
                    isPointBlocked(stepEnd, 5f) ||
                    p.remainingDistance - traveled <= 0f
                ) {
                    toRemove += i
                    continue
                }
                projectiles[i] = p.copy(
                    position = stepEnd,
                    remainingDistance = p.remainingDistance - traveled
                )
                continue
            }

            val nextPos = p.position + delta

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
                    if (enemy.position.distanceTo(updated.position) <= enemy.radius + updated.radius) {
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
        if (pendingTrainingClearOnWaveEnd) {
            flushPendingTrainingClear()
        } else {
            for (idx in toRemove.sortedDescending()) {
                if (idx in projectiles.indices) {
                    projectiles.removeAt(idx)
                }
            }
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
            val selfDmg = DamageCalculator.computeScaledSubDamage(
                damage = damage,
                multiplier = 0.25f,
                minDamage = DamageCalculator.FIRE_EXPLOSION_SELF_BURN_MIN_DAMAGE
            )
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
                            val selfDmg = DamageCalculator.computeScaledSubDamage(
                                damage = eff.damage,
                                multiplier = 0.25f,
                                minDamage = DamageCalculator.FIRE_TELEGRAPH_SELF_BURN_MIN_DAMAGE
                            )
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
        if (isLiveNeutralCombatActive() && trainingDefeatResetSec > 0f) return
        for (i in enemies.indices) {
            var enemy = enemies[i]
            if (enemy.hp <= 0) continue
            if (enemy.isTrainingTarget) continue
            if (enemy.isTrainingEnemy) {
                updateTrainingEnemy(i, enemy, dt, events)
                if (trainingDefeatResetSec > 0f) return
                continue
            }

            if (enemy.burnTimer > 0f) {
                val prevTick = (enemy.burnTimer * 2f).toInt()
                val nextBurn = max(0f, enemy.burnTimer - dt)
                if ((nextBurn * 2f).toInt() != prevTick) {
                    enemy = enemy.copy(hp = max(0, enemy.hp - 6), burnTimer = nextBurn)
                    spawnFloatingText("6", enemy.position + Vec2(0f, -20f), GamePalette.FIRE_RED)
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

            val spec = specOf(enemy.enemyId)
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
                                position = moveWithCollision(enemy.position, enemy.radius, dir * (spec.moveSpeed * 0.45f * dt))
                            )
                        }
                    }
                }

                EnemyAiPhase.CHASE -> {
                    val toPlayer = (playerPos - enemy.position).normalized()
                    enemy = enemy.copy(facing = toPlayer)
                    if (distToPlayer <= spec.attackRange && cd <= 0f) {
                        val windUp = spec.windUpSec
                        enemy = enemy.copy(
                            phase = EnemyAiPhase.WIND_UP,
                            phaseTimer = windUp,
                            targetPos = playerPos
                        )
                        val telegraphRadius = if (spec.isBoss || spec.isMiniBoss) 72f else if (spec.attackRange > 140f) 46f else 54f
                        val telegraphPos = if (spec.attackRange > 140f) playerPos else enemy.position + (toPlayer * (spec.attackRange * 0.68f))
                        groundEffects += GroundEffectEntity(
                            id = nextEntityId++,
                            kind = GroundEffectKind.SPELL_TELEGRAPH,
                            element = spec.element,
                            position = telegraphPos,
                            radius = telegraphRadius,
                            remainingSec = windUp,
                            totalSec = windUp,
                            damage = spec.attackDamage,
                            fromPlayer = false
                        )
                    } else if (distToPlayer > spec.attackRange * 0.85f) {
                        val slowFactor = if (enemy.slowTimer > 0f) 0.50f else 1f
                        val step = toPlayer * (spec.moveSpeed * slowFactor * dt)
                        enemy = enemy.copy(
                            position = moveWithCollision(enemy.position, enemy.radius, step)
                        )
                    }
                }

                EnemyAiPhase.WIND_UP -> {
                    val rem = enemy.phaseTimer - dt
                    if (rem <= 0f) {
                        if (spec.attackRange > 145f) {
                            val dir = (enemy.targetPos - enemy.position).normalized()
                            projectiles += ProjectileEntity(
                                id = nextEntityId++,
                                fromPlayer = false,
                                element = spec.element,
                                position = enemy.position + (dir * 20f),
                                velocity = dir * 245f,
                                radius = if (spec.isBoss) 16f else 12f,
                                damage = spec.attackDamage,
                                remainingDistance = 300f
                            )
                        }
                        if (enemy.enemyId == EnemyArchetype.BOSS_HOLLOW_SOVEREIGN.name) {
                            enemy = enemy.copy(sovereignPhaseIndex = (enemy.sovereignPhaseIndex + 1) % 4)
                        }
                        enemy = enemy.copy(
                            phase = EnemyAiPhase.RECOVER,
                            phaseTimer = 0.55f,
                            attackCooldown = spec.cooldownSec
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
        applyTrainingEnemySeparation(dt)
    }

    private fun updateTrainingEnemy(
        index: Int,
        initial: EnemyEntity,
        dt: Float,
        events: MutableList<EngineEvent>
    ) {
        if (!isLiveNeutralCombatActive() || trainingDefeatResetSec > 0f) return
        val spec = TrainingCombat.specFor(initial.enemyId)
        var enemy = initial.copy(attackCooldown = max(0f, initial.attackCooldown - dt))
        val distToPlayer = enemy.position.distanceTo(playerPos)

        when (enemy.phase) {
            EnemyAiPhase.PATROL,
            EnemyAiPhase.CHASE -> {
                val toPlayer = (playerPos - enemy.position).normalized()
                enemy = enemy.copy(facing = toPlayer, phase = EnemyAiPhase.CHASE)
                if (distToPlayer <= spec.attackRange && enemy.attackCooldown <= 0f) {
                    val lockedEnemy = enemy.copy(
                        phase = EnemyAiPhase.WIND_UP,
                        phaseTimer = spec.windUpSec,
                        targetPos = playerPos,
                        trainingTrackTimerSec = spec.windUpTrackingSec,
                        attackCooldown = if (spec.intervalFromPrepStart) spec.attackIntervalSec else enemy.attackCooldown
                    )
                    enemy = lockedEnemy
                    groundEffects += GroundEffectEntity(
                        id = nextEntityId++,
                        kind = GroundEffectKind.SPELL_TELEGRAPH,
                        element = ElementType.NEUTRAL,
                        position = TrainingCombat.telegraphCenter(lockedEnemy, spec),
                        radius = spec.telegraphRadius,
                        remainingSec = spec.windUpSec,
                        totalSec = spec.windUpSec,
                        damage = 0,
                        fromPlayer = false,
                        ownerEnemyId = lockedEnemy.id
                    )
                } else if (distToPlayer > spec.attackRange * 0.85f) {
                    val approachDir = TrainingCombat.computeApproachDirection(enemy, playerPos, enemies)
                    val step = approachDir * (spec.moveSpeed * dt)
                    enemy = enemy.copy(
                        position = moveWithCollision(enemy.position, enemy.radius, step)
                    )
                }
            }

            EnemyAiPhase.WIND_UP -> {
                if (enemy.trainingTrackTimerSec > 0f) {
                    val nextTrack = max(0f, enemy.trainingTrackTimerSec - dt)
                    val trackedDir = (playerPos - enemy.position).normalized()
                    enemy = enemy.copy(
                        targetPos = playerPos,
                        facing = trackedDir,
                        trainingTrackTimerSec = nextTrack
                    )
                    val updatedCenter = TrainingCombat.telegraphCenter(enemy, spec)
                    for (gi in groundEffects.indices) {
                        val eff = groundEffects[gi]
                        if (eff.kind == GroundEffectKind.SPELL_TELEGRAPH && eff.ownerEnemyId == enemy.id) {
                            groundEffects[gi] = eff.copy(position = updatedCenter)
                        }
                    }
                }
                val rem = enemy.phaseTimer - dt
                if (rem <= 0f) {
                    val didHit = TrainingCombat.isPlayerInAttackHitZone(
                        enemy = enemy,
                        spec = spec,
                        playerPos = playerPos
                    )
                    if (spec.lungeDistance > 0f) {
                        val lungeDir = (enemy.targetPos - enemy.position).normalized()
                        val lungeDelta = lungeDir * min(spec.lungeDistance, enemy.position.distanceTo(enemy.targetPos))
                        enemy = enemy.copy(
                            position = moveWithCollision(enemy.position, enemy.radius, lungeDelta)
                        )
                    }
                    if (didHit) {
                        applyTrainingEnemyHitToPlayer(spec, events)
                    }
                    enemy = enemy.copy(
                        phase = EnemyAiPhase.RECOVER,
                        phaseTimer = spec.recoverySec,
                        trainingTrackTimerSec = 0f,
                        attackCooldown = if (spec.intervalFromPrepStart) enemy.attackCooldown else spec.attackIntervalSec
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

        enemies[index] = enemy
    }

    private fun applyTrainingEnemySeparation(dt: Float) {
        if (!isLiveNeutralCombatActive() || trainingDefeatResetSec > 0f) return
        val snapshot = enemies.toList()
        for (i in enemies.indices) {
            val enemy = enemies[i]
            val sepStep = TrainingCombat.computeSeparationStep(enemy, snapshot, dt)
            if (sepStep.x != 0f || sepStep.y != 0f) {
                enemies[i] = enemy.copy(
                    position = moveWithCollision(enemy.position, enemy.radius, sepStep)
                )
            }
        }
    }

    private fun applyTrainingEnemyHitToPlayer(
        spec: TrainingEnemySpec,
        events: MutableList<EngineEvent>
    ) {
        if (!isLiveNeutralCombatActive() || trainingDefeatResetSec > 0f) return
        val defenderStats = currentNeutralCombatStats()
        val (_, dmgLong) = TrainingCombat.resolveIncomingAttack(
            spec = spec,
            defenderDefenseHundredths = defenderStats.defenseHundredths,
            randomSource = neutralRng
        )
        trainingPlayerHp = max(0L, trainingPlayerHp.toLong() - dmgLong).toInt()
        screenShake = 4.5f
        spawnFloatingText("-$dmgLong", playerPos + Vec2(0f, -28f), GamePalette.CRIMSON_DANGER)

        if (trainingPlayerHp <= 0) {
            trainingDefeatResetSec = DebugTrainingRoom.TRAINING_DEFEAT_RESET_SEC
            moveInput = Vec2.Zero
            groundEffects.removeAll { it.kind == GroundEffectKind.SPELL_TELEGRAPH }
            val defeatBanner = if (trainingProgression != null) {
                "Defeated — retrying wave…"
            } else {
                "Defeated — resetting encounter…"
            }
            showBanner(defeatBanner, DebugTrainingRoom.TRAINING_DEFEAT_RESET_SEC)
            events += EngineEvent.SoundTriggered(GameSoundEffect.DEFEAT)
        } else {
            events += EngineEvent.SoundTriggered(GameSoundEffect.PLAYER_HURT)
        }
    }

    private fun spawnLairCorruptionHazard() {
        val boss = enemies.firstOrNull {
            it.enemyId == EnemyArchetype.BOSS_HOLLOW_SOVEREIGN.name && it.hp > 0
        }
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
                    position = moveWithCollision(enemy.position, enemy.radius, pull * pullDist)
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
            if (enemy.position.distanceTo(center) <= radius + enemy.radius) {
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
        val typeMult = element.effectivenessAgainst(enemy.element)
        val finalDmg = DamageCalculator.computeEnemyDamage(
            rawDamage = rawDamage,
            typeMultiplier = typeMult,
            inTyranny = inTyranny,
            isSundered = enemy.sunderTimer > 0f
        )
        val newHp = max(0, enemy.hp - finalDmg)

        var newPos = enemy.position
        var newSlow = enemy.slowTimer
        var newBurn = enemy.burnTimer
        var newStagger = enemy.staggerTimer
        var newSunder = enemy.sunderTimer

        when (statusEffect) {
            SpellStatusEffect.KNOCKBACK -> {
                val pushDir = (enemy.position - origin).normalized()
                val pushDist = if (enemy.isBoss || enemy.isMiniBoss) 16f else 38f
                newPos = moveWithCollision(enemy.position, enemy.radius, pushDir * pushDist)
            }
            SpellStatusEffect.WARD -> {
                val pushDir = (enemy.position - origin).normalized()
                val pushDist = if (enemy.isBoss || enemy.isMiniBoss) 16f else 36f
                newPos = moveWithCollision(enemy.position, enemy.radius, pushDir * pushDist)
                newSunder = max(newSunder, 3.8f)
            }
            SpellStatusEffect.SLOW -> newSlow = max(newSlow, 3.5f)
            SpellStatusEffect.BURN -> newBurn = max(newBurn, 3.2f)
            SpellStatusEffect.SUNDER -> newSunder = max(newSunder, 4.5f)
            SpellStatusEffect.STAGGER -> {
                newStagger = max(newStagger, if (enemy.isBoss) 0.8f else 1.5f)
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

        val (dmgLabel, labelColorArgb) = when {
            typeMult > 1.1f -> "WEAK! $finalDmg" to GamePalette.BURNISHED_GOLD
            typeMult < 0.9f -> "RESIST $finalDmg" to GamePalette.MUTED_STEEL
            else -> finalDmg.toString() to element.colorArgb
        }
        spawnFloatingText(dmgLabel, enemy.position + Vec2(0f, -24f), labelColorArgb)
        events?.add(EngineEvent.SoundTriggered(GameSoundEffect.HIT))

        if (newHp <= 0) {
            if (enemy.isTrainingTarget) {
                trainingTargetRespawnSec = DebugTrainingRoom.TRAINING_TARGET_RESPAWN_SEC
            } else {
                handleEnemyDeath(enemy, events)
            }
        }
    }

    private fun applyNeutralTrainingDamage(
        index: Int,
        attackStatHundredths: Long,
        abilityPower: Double,
        events: MutableList<EngineEvent>?
    ) {
        val enemy = enemies[index]
        if (enemy.hp <= 0) return

        val defenseHundredths = if (enemy.isTrainingEnemy) {
            TrainingCombat.specFor(enemy.enemyId).defenseHundredths
        } else {
            DebugTrainingRoom.TRAINING_TARGET_DEFENSE_HUNDREDTHS
        }
        val attackingElementLevel = trainingProgression?.neutralTrack?.level
            ?: DebugTrainingRoom.NEUTRAL_PLAYER_ELEMENT_LEVEL
        val rawResult = CombatDamageCalculator.calculateFromHundredths(
            attackStatHundredths = attackStatHundredths,
            defenseStatHundredths = defenseHundredths,
            abilityPower = abilityPower,
            effectiveness = DebugTrainingRoom.NEUTRAL_EFFECTIVENESS,
            attackingElementLevel = attackingElementLevel,
            direction = CombatDamageDirection.OUTGOING,
            earnedDefenseTrainingRanks = 0L
        )
        val resolution = CombatDamageResolver.resolve(
            damageResult = rawResult,
            randomSource = neutralRng,
            config = CombatDamageResolutionConfig.DEFAULT
        )
        val finalDmgLong = resolution.finalDamage
        val hpBefore = enemy.hp
        val newHpLong = max(0L, hpBefore.toLong() - finalDmgLong)
        val newHp = newHpLong.toInt()
        val updated = enemy.copy(hp = newHp)
        enemies[index] = updated
        trainingProgression?.recordDamage(enemy.id, ElementType.NEUTRAL, hpBefore, newHp)

        spawnFloatingText(finalDmgLong.toString(), enemy.position + Vec2(0f, -24f), ElementType.NEUTRAL.colorArgb)
        events?.add(EngineEvent.SoundTriggered(GameSoundEffect.HIT))

        if (newHpLong <= 0L) {
            when {
                updated.isTrainingTarget -> {
                    trainingTargetRespawnSec = DebugTrainingRoom.TRAINING_TARGET_RESPAWN_SEC
                }
                updated.isTrainingEnemy -> {
                    val session = trainingProgression
                    if (session != null) {
                        val outcome = session.onEnemyDefeated(updated.id, trainingPlayerHp)
                        trainingPlayerMaxHp = outcome.updatedMaxHp
                        trainingPlayerHp = outcome.updatedCurrentHp
                        if (outcome.xpLevelUpEventId > lastXpLevelUpEventId) {
                            lastXpLevelUpEventId = outcome.xpLevelUpEventId
                        }
                        if (outcome.characterLevelUpNotice != null || outcome.neutralLevelUpNotice != null) {
                            levelUpNoticeText = outcome.characterLevelUpNotice
                            neutralLevelUpNoticeText = outcome.neutralLevelUpNotice
                            levelUpNoticeTimerSec = TrainingProgressionSession.LEVEL_UP_NOTICE_DURATION_SEC
                        }
                    }
                    val anyAlive = enemies.any { it.isTrainingEnemy && it.hp > 0 }
                    if (!anyAlive) {
                        pendingTrainingClearOnWaveEnd = true
                        if (session != null) {
                            if (session.startInterWaveDelay()) {
                                showBanner(
                                    "Wave ${session.waveIndex + 1} cleared! Next wave incoming…",
                                    TrainingProgressionSession.INTER_WAVE_DELAY_SEC
                                )
                            } else {
                                trainingEncounterComplete = true
                                showBanner("Opening Sequence complete!", 3.6f)
                            }
                        } else {
                            trainingEncounterComplete = true
                            showBanner("Encounter cleared! Use the Encounters console to select again.", 3.6f)
                        }
                    }
                }
                else -> {
                    handleEnemyDeath(updated, events)
                }
            }
        }
    }

    private fun handleEnemyDeath(enemy: EnemyEntity, events: MutableList<EngineEvent>?) {
        val spec = specOf(enemy.enemyId)
        val shards = spec.shardReward
        spawnFloatingText("+$shards Shards", enemy.position + Vec2(0f, -42f), GamePalette.BURNISHED_GOLD)
        events?.add(EngineEvent.ShardsEarned(shards))

        val bossId = spec.bossId
        if ((spec.isBoss || spec.isMiniBoss) && bossId != null) {
            defeatedBossIds = defeatedBossIds + bossId
            val heal = min(playerMaxHp - playerHp, 45)
            if (heal > 0) playerHp += heal

            val unlockedElem = spec.unlocksStrongElement
            val rewardSigil = spec.rewardSigil
            if (rewardSigil != null) {
                unlockedSigilElements = unlockedSigilElements + rewardSigil
            }
            val isFinal = enemy.enemyId == EnemyArchetype.BOSS_HOLLOW_SOVEREIGN.name
            val msg = when {
                isFinal -> "Malakor falls. The warped mirror shatters into clear light."
                unlockedElem != null -> "${spec.displayName} defeated! ${unlockedElem.displayName} Far spell awakened!"
                rewardSigil != null -> "${spec.displayName} yields the ${rewardSigil.displayName} Sigil!"
                else -> "${spec.displayName} defeated!"
            }
            showBanner(msg, 3.6f)
            events?.add(EngineEvent.SoundTriggered(GameSoundEffect.BOSS_VICTORY))
            events?.add(
                EngineEvent.BossDefeated(
                    bossId = bossId,
                    rewardSigil = rewardSigil,
                    unlockedStrongElement = unlockedElem,
                    isMiniBoss = spec.isMiniBoss,
                    isFinalSovereign = isFinal
                )
            )
        }
    }

    private fun healPlayer(amount: Int) {
        val healed = min(playerMaxHp - playerHp, amount)
        if (healed > 0) {
            playerHp += healed
            spawnFloatingText("+$healed HP", playerPos + Vec2(0f, -32f), GamePalette.EMERALD_VITAL)
            queuedEvents += EngineEvent.SoundTriggered(GameSoundEffect.HEAL)
        }
    }

    private fun damagePlayer(rawDamage: Int, element: ElementType, label: String? = null) {
        if (zone.isSafeZone || defeatHoldRemainingSec > 0f) return
        val dmg = DamageCalculator.computePlayerIncomingDamage(rawDamage, hasWard = wardRemainingSec > 0f)
        playerHp = max(0, playerHp - dmg)
        screenShake = 5.5f
        val text = if (label != null) "$label -$dmg" else "-$dmg"
        spawnFloatingText(text, playerPos + Vec2(0f, -28f), GamePalette.CRIMSON_DANGER)

        if (playerHp <= 0) {
            defeatHoldRemainingSec = 1.55f
            moveInput = Vec2.Zero
            queuedEvents += EngineEvent.SoundTriggered(GameSoundEffect.DEFEAT)
        } else {
            queuedEvents += EngineEvent.SoundTriggered(GameSoundEffect.PLAYER_HURT)
        }
    }

    private fun resolveRuntimeZone(baseZone: ZoneDefinition): ZoneDefinition =
        if (debugTrainingRoomEnabled && baseZone.id == ZoneId.TOWN_HAVEN.name) {
            DebugTrainingRoom.applyTownNorthExitOverride(baseZone)
        } else {
            baseZone
        }

    private fun resolveZoneDefinition(zoneId: String): ZoneDefinition =
        if (debugTrainingRoomEnabled && zoneId == DebugTrainingRoom.ZONE_ID) {
            DebugTrainingRoom.createDefinition()
        } else {
            val base = zoneRegistry.findById(zoneId)
                ?: zoneRegistry.get(zoneRegistry.parseOrDefault(zoneId))
            resolveRuntimeZone(base)
        }

    private fun loadZoneInternal(zoneId: String, spawnPos: Vec2) {
        loadZoneInternal(resolveZoneDefinition(zoneId), spawnPos)
    }

    internal fun loadDebugTrainingZoneForTest(
        targetZone: ZoneDefinition,
        spawnPos: Vec2,
        initialFacing: Vec2? = null,
        extraEnemies: List<EnemyEntity> = emptyList()
    ) {
        loadZoneInternal(targetZone, spawnPos, initialFacing)
        if (extraEnemies.isNotEmpty()) {
            enemies.clear()
            enemies += extraEnemies
        }
    }

    private fun loadZoneInternal(
        targetZone: ZoneDefinition,
        spawnPos: Vec2,
        initialFacing: Vec2? = null
    ) {
        val wasTraining = zone.id == DebugTrainingRoom.ZONE_ID
        val enteringTraining = debugTrainingRoomEnabled && targetZone.id == DebugTrainingRoom.ZONE_ID
        if (wasTraining || enteringTraining) {
            clearTrainingCombatState()
        }
        zone = targetZone
        playerPos = clampToZoneShape(spawnPos)
        if (initialFacing != null) {
            playerFacing = initialFacing
        }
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

        if (enteringTraining) {
            enemies += DebugTrainingRoom.createTrainingTarget(nextEntityId++)
        }

        zone.enemySpawns.forEach { spawn ->
            val spawnSpec = specOf(spawn.enemyId)
            val skipBoss = (spawnSpec.isBoss || spawnSpec.isMiniBoss) &&
                spawnSpec.bossId != null &&
                spawnSpec.bossId in defeatedBossIds &&
                spawn.enemyId != EnemyArchetype.BOSS_HOLLOW_SOVEREIGN.name
            if (!skipBoss) {
                enemies += EnemyEntity(
                    id = nextEntityId++,
                    enemyId = spawn.enemyId,
                    position = spawn.position,
                    homePosition = spawn.position,
                    hp = spawnSpec.baseHp,
                    maxHp = spawnSpec.baseHp,
                    archetype = spawnSpec.archetype,
                    element = spawnSpec.element,
                    radius = spawnSpec.radius,
                    isMiniBoss = spawnSpec.isMiniBoss,
                    isBoss = spawnSpec.isBoss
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
                colorArgb = zone.particleColorArgb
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

    private fun moveWithCollision(pos: Vec2, radius: Float, delta: Vec2): Vec2 =
        CollisionSystem.moveWithCollision(
            pos = pos,
            radius = radius,
            delta = delta,
            walkableRects = zone.walkableRects,
            obstacles = zone.obstacles
        )

    private fun clampToZoneShape(pos: Vec2, margin: Float = CollisionSystem.DEFAULT_CLAMP_MARGIN): Vec2 =
        CollisionSystem.clampToZoneShape(
            pos = pos,
            worldWidth = zone.worldWidth,
            worldHeight = zone.worldHeight,
            walkableRects = zone.walkableRects,
            margin = margin
        )

    private fun isPointBlocked(pos: Vec2, radius: Float): Boolean =
        CollisionSystem.isPointBlocked(
            pos = pos,
            radius = radius,
            walkableRects = zone.walkableRects,
            obstacles = zone.obstacles
        )

    private fun findNearbyInteractable(): InteractableNode? =
        zone.interactables.firstOrNull { it.position.distanceTo(playerPos) <= it.radius + 14f }

    private fun showBanner(text: String, durationSec: Float) {
        activeBanner = text
        bannerTimerSec = durationSec
    }

    private fun spawnFloatingText(text: String, pos: Vec2, colorArgb: Long) {
        floatingTexts += FloatingText(
            id = nextEntityId++,
            text = text,
            position = pos,
            colorArgb = colorArgb,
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
            isPlayerInStagnation = inStag,
            isLiveNeutralCombatActive = isLiveNeutralCombatActive(),
            composureRemainingSec = composureRemainingSec,
            neutralCastLockSec = neutralCastLockSec,
            trainingTargetRespawnSec = trainingTargetRespawnSec,
            trainingPlayerHp = trainingPlayerHp,
            trainingPlayerMaxHp = trainingPlayerMaxHp,
            activeTrainingEncounter = activeTrainingEncounter,
            trainingDefeatResetSec = trainingDefeatResetSec,
            isTrainingEncounterComplete = trainingEncounterComplete,
            trainingProgression = trainingProgression?.toSummary(trainingPlayerHp),
            levelUpNoticeText = levelUpNoticeText,
            neutralLevelUpNoticeText = neutralLevelUpNoticeText,
            xpLevelUpEventId = lastXpLevelUpEventId
        )
    }
}
