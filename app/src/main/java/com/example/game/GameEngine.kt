package com.example.game

import com.example.data.AdventurePermanentState
import com.example.data.AdventureResumeState
import com.example.data.CampaignSave
import com.example.game.combat.CombatDamageCalculator
import com.example.game.combat.CombatDamageDirection
import com.example.game.combat.CombatDamageResolutionConfig
import com.example.game.combat.CombatDamageResolver
import com.example.game.combat.DamageCalculator
import com.example.game.combat.CombatKeyGesture
import com.example.game.combat.DamageRandomSource
import com.example.game.combat.EarthAbility
import com.example.game.combat.EarthAbilitySpecs
import com.example.game.combat.EarthGestureMapping
import com.example.game.combat.EnemyAttackGeometry
import com.example.game.combat.EnemyAttackRuntimeState
import com.example.game.combat.EnemyAttackSpec
import com.example.game.combat.ActiveKnockback
import com.example.game.combat.EnemyKnockbackResolution
import com.example.game.combat.KnockbackConfig
import com.example.game.combat.KnockbackMath
import com.example.game.combat.LiveAbilityCooldownCalculator
import com.example.game.combat.MultiAttackEnemyCatalog
import com.example.game.combat.MultiAttackEnemyConfig
import com.example.game.combat.NeutralAbility
import com.example.game.combat.NeutralAbilitySpecs
import com.example.game.combat.NeutralGestureMapping
import com.example.game.combat.PendingLiveCast
import com.example.game.combat.PlayerKnockbackResolution
import com.example.game.combat.StoneguardState
import com.example.game.combat.TRAINING_CHARACTER_LEVEL_PRESETS
import com.example.game.combat.TrainingAbilityPreset
import com.example.game.combat.WallRecoveryInputBuffer
import com.example.game.equipment.DebugEquipmentCatalog
import com.example.game.equipment.EquipmentChangePermission
import com.example.game.equipment.EquipmentItem
import com.example.game.equipment.EquipmentLoadout
import com.example.game.equipment.EquipmentModifierResolver
import com.example.game.equipment.EquipmentPermissionEvaluator
import com.example.game.equipment.EquipmentSlot
import com.example.game.equipment.LiveBaseAbilitySpecs
import com.example.game.equipment.ResolvedAbilitySpec
import com.example.game.movement.CollisionSystem
import com.example.game.progression.CharacterStatsCalculator
import com.example.game.progression.ExperienceRewardCalculator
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
    val xpLevelUpEventId: Long = 0L,
    val stoneguardTempHp: Int = 0,
    val stoneguardRemainingSec: Float = 0f,
    val pendingLiveCastElement: ElementType? = null,
    val pendingLiveCastGesture: CombatKeyGesture? = null,
    val pendingLiveCastProgress: Float = 0f,
    val lastKnockbackTargetUnits: Float = 0f,
    val trainingCharacterLevelPreset: Int = 0,
    val trainingAbilityPreset: TrainingAbilityPreset = TrainingAbilityPreset.NEUTRAL_ONLY,
    val effectiveLiveCombatLoadout: CombatLoadout = CombatLoadout.initial(),
    val effectiveLiveElements: Set<ElementType> = setOf(ElementType.NEUTRAL),
    val unlockedEarthAbilities: Set<EarthAbility> = emptySet(),
    val isPlayerKnockedBack: Boolean = false,
    val playerStaggerRemainingSec: Float = 0f,
    val pendingWallRecoverySec: Float = 0f,
    val isTrainingRoomExitLocked: Boolean = false,
    val earthProgression: EarthProgressionSummary? = null,
    val enemyStoneguardTempHp: Int = 0,
    val enemyStoneguardRemainingSec: Float = 0f,
    val equipmentLoadout: EquipmentLoadout = EquipmentLoadout(),
    val equipmentPermission: EquipmentChangePermission = EquipmentChangePermission.ALLOWED,
    val characterXpProgress: Float = 0f,
    val simulationElapsedSec: Float = 0f,
    val isPlayerMoving: Boolean = false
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
    data class StoneguardBroken(val preHitKnockbackMultiplier: Float) : EngineEvent
    data class KnockbackTargetRecorded(
        val enemyId: Int,
        val element: ElementType,
        val targetUnits: Float
    ) : EngineEvent
    data class WallImpactOccurred(
        val isPlayer: Boolean,
        val enemyId: Int?,
        val damage: Int,
        val staggerSec: Float
    ) : EngineEvent
    data class WallRecoverySucceeded(val wallNormal: Vec2) : EngineEvent
    data class AttackInterrupted(
        val isPlayer: Boolean,
        val enemyId: Int?
    ) : EngineEvent
    data class PlayerDamaged(val amount: Int) : EngineEvent
    data class BossDoorLocked(val lockReason: String) : EngineEvent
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
    private var adventureRoomActive: Boolean = false
    private var adventurePermanentStats: PermanentCharacterStats? = null
    private var adventureNeutralLevel: Int = NeutralAbilitySpecs.BASELINE_ELEMENT_LEVEL
    private var adventureDefenseTrainingRanks: Long = 0L
    private var adventureCharacterXpProgress: Float = 0f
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
    private var liveCombatLoadout: CombatLoadout = CombatLoadout.initial()
    private var trainingCharacterLevelPreset: Int = 0
    private var trainingAbilityPreset: TrainingAbilityPreset = TrainingAbilityPreset.NEUTRAL_ONLY
    private var pendingLiveCast: PendingLiveCast? = null
    private var pendingLiveCastEffectId: Int? = null
    private val stoneguardState: StoneguardState = StoneguardState()
    private var lastKnockbackTargetUnits: Float = 0f
    private var knockbackConfig: KnockbackConfig = KnockbackConfig.DEFAULT
    private var trainingClockSec: Float = 0f
    private var playerKnockback: ActiveKnockback? = null
    private var trainingPlayerStaggerSec: Float = 0f
    private val wallRecoveryInputBuffer = WallRecoveryInputBuffer()
    private val enemyKnockbacks = mutableMapOf<Int, ActiveKnockback>()
    private var earthProgression: EarthProgressionSession? = null
    private val enemyAttackStates = mutableMapOf<Int, EnemyAttackRuntimeState>()
    private val cooldownScratchKeys = mutableListOf<ElementType>()
    private var cachedUnlockedStrongBossIds: Set<String>? = null
    private var cachedUnlockedStrongElements: Set<ElementType> = emptySet()
    private var lastExitLockedState: Boolean = false
    private var equipmentLoadout: EquipmentLoadout = EquipmentLoadout()
    private var simulationElapsedSec: Float = 0f
    private var isPlayerMovingThisTick: Boolean = false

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

    fun isTrainingRoomActive(): Boolean =
        debugTrainingRoomEnabled && zone.id == DebugTrainingRoom.ZONE_ID

    fun isAdventureRoomActive(): Boolean =
        adventureRoomActive && zone.id == OpeningAdventureRoom.ROOM_ID

    fun isLiveNeutralCombatActive(): Boolean =
        isAdventureRoomActive() || isTrainingRoomActive()

    fun isTrainingRoomExitLocked(): Boolean =
        isTrainingRoomActive() && enemies.any {
            it.hp > 0 && (
                it.enemyId == TrainingCombat.EARTH_TRAINER_ID ||
                    it.enemyId == TrainingCombat.EARTH_PEON_ID
                )
        }

    fun getEnemyAttackStateForTest(enemyId: Int): EnemyAttackRuntimeState? =
        enemyAttackStates[enemyId]

    /**
     * Loads the production opening room (13.1.01) directly from persisted adventure state.
     * Restores exact `actualHp` without auto-healing, clears all transient combat state,
     * and enables live Neutral Strike, Slingshot, and Composure outside DEBUG_TRAINING.
     */
    fun enterAdventureRoom(
        permanentState: AdventurePermanentState,
        resumeState: AdventureResumeState
    ) {
        clearTrainingCombatState()
        adventureRoomActive = true
        debugTrainingRoomEnabled = false
        val charLevel = com.example.game.progression.ExperienceCurve.levelForXpUnits(permanentState.characterXpUnits)
        val trainingRanks = permanentState.training.toDomain().toCharacterTrainingRanks()
        val stats = CharacterStatsCalculator.calculate(
            characterLevel = charLevel,
            trainingRanks = trainingRanks
        )
        adventurePermanentStats = stats
        adventureNeutralLevel = permanentState.elements
            .firstOrNull { it.element == ElementType.NEUTRAL && it.acquired }
            ?.let { com.example.game.progression.ExperienceCurve.levelForXpUnits(it.xpUnits) }
            ?: NeutralAbilitySpecs.BASELINE_ELEMENT_LEVEL
        adventureDefenseTrainingRanks = trainingRanks.defenseRanks
        adventureCharacterXpProgress = permanentState.characterTrack().progressRatio.toFloat().coerceIn(0f, 1f)

        val roomDef = OpeningAdventureRoom.createDefinition()
        loadZoneInternal(roomDef, roomDef.defaultSpawn, initialFacing = OpeningAdventureRoom.INITIAL_FACING)
        liveCombatLoadout = permanentState.combatLoadout
        equipmentLoadout = permanentState.equipmentLoadout
        val maxHp = stats.maxHpWhole.toInt().coerceAtLeast(1)
        val actualHp = permanentState.actualHp.toInt().coerceIn(0, maxHp)
        trainingPlayerMaxHp = maxHp
        trainingPlayerHp = actualHp
        playerMaxHp = maxHp
        playerHp = actualHp
        selectedElement = ElementType.NEUTRAL
        showBanner("${OpeningAdventureRoom.TITLE} (${resumeState.roomId})", 2.4f)
    }

    /**
     * Enters Training Grounds directly without going through Havenreach Square or any save.
     * Intended strictly for the isolated BuildConfig.DEBUG Training Grounds session.
     */
    fun enterStandaloneTrainingGrounds() {
        adventureRoomActive = false
        adventurePermanentStats = null
        adventureNeutralLevel = NeutralAbilitySpecs.BASELINE_ELEMENT_LEVEL
        adventureDefenseTrainingRanks = 0L
        adventureCharacterXpProgress = 0f
        debugTrainingRoomEnabled = true
        val trainingZone = DebugTrainingRoom.createDefinition()
        loadZoneInternal(
            trainingZone,
            DebugTrainingRoom.DEFAULT_SPAWN,
            initialFacing = DebugTrainingRoom.INITIAL_FACING
        )
        selectedElement = ElementType.NEUTRAL
    }

    fun currentNeutralCombatStats(): PermanentCharacterStats {
        val baseStats = if (isAdventureRoomActive()) {
            adventurePermanentStats ?: CharacterStatsCalculator.calculate(characterLevel = 0)
        } else when (activeTrainingEncounter) {
            TrainingEncounter.OPENING_SEQUENCE ->
                trainingProgression?.permanentStats ?: baseOpeningNeutralStats
            TrainingEncounter.EARTH_PROGRESSION ->
                earthProgression?.permanentStats
                    ?: CharacterStatsCalculator.calculate(characterLevel = EarthProgressionSession.START_CHARACTER_LEVEL)
            else -> CharacterStatsCalculator.calculate(characterLevel = trainingCharacterLevelPreset)
        }
        if (composureRemainingSec <= 0f) return baseStats
        return baseStats.copy(
            defenseHundredths = NeutralAbilitySpecs.applyComposureBonusHundredths(
                baseStats.defenseHundredths
            ),
            closeAttackHundredths = NeutralAbilitySpecs.applyComposureBonusHundredths(
                baseStats.closeAttackHundredths
            ),
            farAttackHundredths = NeutralAbilitySpecs.applyComposureBonusHundredths(
                baseStats.farAttackHundredths
            )
        )
    }

    fun effectiveTrainingAbilityPreset(): TrainingAbilityPreset = when (activeTrainingEncounter) {
        TrainingEncounter.OPENING_SEQUENCE -> TrainingAbilityPreset.NEUTRAL_ONLY
        TrainingEncounter.EARTH_PROGRESSION -> {
            val unlocked = earthProgression?.unlockedEarthAbilities.orEmpty()
            when {
                EarthAbility.BOULDER_TOSS in unlocked || EarthAbility.STONEGUARD in unlocked ->
                    TrainingAbilityPreset.EARTH_COMPLETE
                EarthAbility.STONEBREAKER in unlocked -> TrainingAbilityPreset.EARTH_TRAINER
                else -> TrainingAbilityPreset.NEUTRAL_ONLY
            }
        }
        else -> trainingAbilityPreset
    }

    fun liveCombatLoadout(): CombatLoadout = if (isAdventureRoomActive()) {
        liveCombatLoadout
    } else when (activeTrainingEncounter) {
        TrainingEncounter.OPENING_SEQUENCE -> CombatLoadout.initial()
        TrainingEncounter.EARTH_PROGRESSION -> earthProgression?.loadout ?: CombatLoadout.initial()
        else -> liveCombatLoadout
    }

    fun setLiveCombatLoadout(loadout: CombatLoadout) {
        liveCombatLoadout = loadout
    }

    fun setStoneguardTrainerMoveOverride(overrideFactor: Float?) {
        stoneguardState.trainerMoveMultiplierOverride = overrideFactor
    }

    private fun activeWeaponForCurrentMode(): EquipmentItem? {
        if (!isLiveNeutralCombatActive()) return null
        if (!isAdventureRoomActive() && activeTrainingEncounter == TrainingEncounter.OPENING_SEQUENCE) return null
        return equipmentLoadout.equippedWeapon()
    }

    fun equipmentLoadoutSnapshot(): EquipmentLoadout = equipmentLoadout

    fun evaluateEquipmentChangePermission(
        allowTrainingDummyException: Boolean = isTrainingRoomActive()
    ): EquipmentChangePermission {
        val dummyAllowed = allowTrainingDummyException && isTrainingRoomActive()
        val session = trainingProgression
        val isWaveLocked = isTrainingRoomActive() &&
            session != null &&
            (session.interWaveTimerSec > 0f || !trainingEncounterComplete)
        return EquipmentPermissionEvaluator.evaluate(
            enemies = enemies,
            allowTrainingDummyException = dummyAllowed,
            isEncounterWaveLocked = isWaveLocked,
            isAttackCommitted = pendingLiveCast != null,
            isDisplacementUnresolved = playerKnockback != null || trainingPlayerStaggerSec > 0f,
            isDefeated = defeatHoldRemainingSec > 0f || (isLiveNeutralCombatActive() && trainingDefeatResetSec > 0f)
        )
    }

    fun setSyntheticEquipmentOwned(item: EquipmentItem, owned: Boolean): EquipmentChangePermission {
        if (!debugTrainingRoomEnabled || isAdventureRoomActive()) {
            return EquipmentChangePermission(false, "Debug equipment is disabled.")
        }
        if (!owned && equipmentLoadout.isEquipped(item.id)) {
            val permission = evaluateEquipmentChangePermission()
            if (!permission.allowed) return permission
        }
        equipmentLoadout = equipmentLoadout.withOwned(item.id, owned)
        return EquipmentChangePermission.ALLOWED
    }

    fun equipItem(itemId: String): EquipmentChangePermission {
        if (!equipmentLoadout.isOwned(itemId)) {
            return EquipmentChangePermission(false, "Item is not owned.")
        }
        val item = DebugEquipmentCatalog.findById(itemId)
            ?: return EquipmentChangePermission(false, "Unknown equipment item.")
        val permission = evaluateEquipmentChangePermission()
        if (!permission.allowed) return permission
        equipmentLoadout = equipmentLoadout.withEquipped(item)
        return EquipmentChangePermission.ALLOWED
    }

    fun unequipSlot(slot: EquipmentSlot): EquipmentChangePermission {
        if (equipmentLoadout.equippedId(slot) == null) {
            return EquipmentChangePermission.ALLOWED
        }
        val permission = evaluateEquipmentChangePermission()
        if (!permission.allowed) return permission
        equipmentLoadout = equipmentLoadout.withoutSlot(slot)
        return EquipmentChangePermission.ALLOWED
    }

    fun previewResolvedAbility(
        element: ElementType,
        gesture: CombatKeyGesture,
        weapon: EquipmentItem?
    ): ResolvedAbilitySpec? {
        val base = LiveBaseAbilitySpecs.baseFor(element, gesture) ?: return null
        return EquipmentModifierResolver.resolveAbility(base, weapon)
    }

    fun setTrainingCharacterLevelPreset(level: Int): Boolean {
        if (!isLiveNeutralCombatActive()) return false
        if (level !in TRAINING_CHARACTER_LEVEL_PRESETS) return false
        trainingCharacterLevelPreset = level
        if (activeTrainingEncounter != TrainingEncounter.OPENING_SEQUENCE &&
            activeTrainingEncounter != TrainingEncounter.EARTH_PROGRESSION
        ) {
            resetActiveTrainingEncounter(
                bannerText = "${activeTrainingEncounter.displayName} · Lv $level ready.",
                preserveSequenceProgress = false
            )
        }
        return true
    }

    fun setTrainingAbilityPreset(preset: TrainingAbilityPreset): Boolean {
        if (!isLiveNeutralCombatActive()) return false
        trainingAbilityPreset = preset
        if (activeTrainingEncounter != TrainingEncounter.OPENING_SEQUENCE &&
            activeTrainingEncounter != TrainingEncounter.EARTH_PROGRESSION
        ) {
            liveCombatLoadout = preset.buildLoadout()
            resetActiveTrainingEncounter(
                bannerText = "${activeTrainingEncounter.displayName} · ${preset.displayName} ready.",
                preserveSequenceProgress = false
            )
        }
        return true
    }

    fun advanceEarthProgressionToPeon(): Boolean {
        if (!isLiveNeutralCombatActive()) return false
        if (activeTrainingEncounter != TrainingEncounter.EARTH_PROGRESSION) return false
        val session = earthProgression ?: return false
        if (!session.advanceToPeonTransition()) return false
        resetActiveTrainingEncounter(
            bannerText = "Lv 4 Well · Earth Peon ready.",
            preserveSequenceProgress = true
        )
        return true
    }

    fun spawnEarthProgressionPracticeTarget(): Boolean {
        if (!isLiveNeutralCombatActive()) return false
        if (activeTrainingEncounter != TrainingEncounter.EARTH_PROGRESSION) return false
        val session = earthProgression ?: return false
        if (session.stage != EarthProgressionStage.COMPLETE) return false
        enemyAttackStates.clear()
        clearKnockbackState()
        cancelPendingLiveCast()
        neutralCastLockSec = 0f
        globalCastLockSec = 0f
        elementCooldowns.remove(ElementType.NEUTRAL)
        elementCooldownMax.remove(ElementType.NEUTRAL)
        elementCooldowns.remove(ElementType.EARTH)
        elementCooldownMax.remove(ElementType.EARTH)
        projectiles.clear()
        groundEffects.clear()
        enemies.clear()
        trainingDefeatResetSec = 0f
        trainingEncounterComplete = false
        pendingTrainingClearOnWaveEnd = false
        trainingPlayerMaxHp = session.maxHpWhole
        trainingPlayerHp = trainingPlayerMaxHp
        playerPos = clampToZoneShape(DebugTrainingRoom.DEFAULT_SPAWN)
        playerFacing = DebugTrainingRoom.INITIAL_FACING
        enemies += DebugTrainingRoom.createTrainingTarget(nextEntityId++)
        showBanner("Practice target ready · acquired Earth abilities active.", 2.4f)
        return true
    }

    internal fun clearElementCooldownForTest(element: ElementType) {
        elementCooldowns.remove(element)
        elementCooldownMax.remove(element)
    }

    internal fun setNeutralLevelForTest(level: Int) {
        trainingProgression?.setNeutralLevelForTest(level)
    }

    internal fun setEarthLevelForTest(level: Int) {
        earthProgression?.setEarthLevelForTest(level)
    }

    internal fun setDefenseTrainingPointsForTest(rawPoints: Long) {
        trainingProgression?.setDefenseTrainingPointsForTest(rawPoints)
        earthProgression?.setDefenseTrainingPointsForTest(rawPoints)
    }

    internal fun triggerIncomingHitForTest(
        attackStatHundredths: Long,
        abilityPower: Double,
        attackingElementLevel: Int,
        knockbackUnits: Float,
        knockbackOrigin: Vec2
    ): List<EngineEvent> {
        val events = mutableListOf<EngineEvent>()
        applyIncomingTrainingDamageToPlayer(
            attackStatHundredths = attackStatHundredths,
            abilityPower = abilityPower,
            attackingElementLevel = attackingElementLevel,
            knockbackUnits = knockbackUnits,
            knockbackOrigin = knockbackOrigin,
            events = events
        )
        return events
    }

    internal fun pendingLiveCastAttackingElementLevelForTest(): Int? =
        pendingLiveCast?.attackingElementLevel

    internal fun applyEnemyKnockbackForTest(
        enemyId: Int,
        direction: Vec2,
        totalDistance: Float,
        sourceElement: ElementType?,
        wallImpactDamage: Int = knockbackConfig.wallImpactDamageHp
    ) {
        enemyKnockbacks[enemyId] = ActiveKnockback(
            direction = direction.normalized(),
            totalDistance = totalDistance,
            durationSec = knockbackConfig.durationSec,
            wallImpactDamage = wallImpactDamage,
            wallImpactStaggerSec = knockbackConfig.wallImpactStaggerSec,
            sourceElement = sourceElement
        )
    }

    internal fun trainingDamageLedgerForTest(enemyId: Int): com.example.game.progression.EnemyDamageLedger? =
        trainingProgression?.ledgerFor(enemyId)

    /**
     * Cleanly cancels an active windup cast without applying unreleased damage,
     * spawning a projectile, or consuming the attack's completed cooldown.
     * Unrelated element cooldowns are preserved.
     */
    fun cancelPendingLiveCast(): Boolean {
        if (pendingLiveCast == null) return false
        pendingLiveCastEffectId?.let { effId ->
            groundEffects.removeAll { it.id == effId }
        }
        pendingLiveCast = null
        pendingLiveCastEffectId = null
        return true
    }

    /**
     * Generalized live combat dispatch for any equipped element + physical gesture.
     * Enforces shared live cast lock and prevents simultaneous/interrupted pending attacks.
     * Returns `false` without mutating cooldowns or state for locked/unimplemented abilities.
     */
    fun castLiveAbility(element: ElementType, gesture: CombatKeyGesture): Boolean {
        if (!isLiveNeutralCombatActive()) return false
        if (defeatHoldRemainingSec > 0f || trainingDefeatResetSec > 0f) return false
        if (trainingPlayerStaggerSec > 0f || playerKnockback != null) return false
        val activeLoadout = liveCombatLoadout()
        if (!activeLoadout.isEquipped(element)) return false
        val gestureUnlocked = if (activeTrainingEncounter == TrainingEncounter.EARTH_PROGRESSION) {
            earthProgression?.isGestureUnlocked(element, gesture) == true
        } else {
            effectiveTrainingAbilityPreset().isGestureUnlocked(element, gesture)
        }
        if (!gestureUnlocked) return false
        if (pendingLiveCast != null) return false
        if (neutralCastLockSec > 0f) return false
        if ((elementCooldowns[element] ?: 0f) > 0f) return false

        return when (element) {
            ElementType.NEUTRAL -> castNeutralAbilityInternal(NeutralGestureMapping.abilityFor(gesture))
            ElementType.EARTH -> castEarthAbilityInternal(EarthGestureMapping.abilityFor(gesture))
            else -> false
        }
    }

    fun castNeutralAbility(ability: NeutralAbility): Boolean {
        if (!isLiveNeutralCombatActive()) return false
        if (defeatHoldRemainingSec > 0f || trainingDefeatResetSec > 0f) return false
        if (trainingPlayerStaggerSec > 0f || playerKnockback != null) return false
        if (pendingLiveCast != null) return false
        if (neutralCastLockSec > 0f) return false
        if ((elementCooldowns[ElementType.NEUTRAL] ?: 0f) > 0f) return false

        return castNeutralAbilityInternal(ability)
    }

    private fun castNeutralAbilityInternal(ability: NeutralAbility): Boolean = when (ability) {
        NeutralAbility.STRIKE -> castNeutralStrike()
        NeutralAbility.SLINGSHOT -> castNeutralSlingshot()
        NeutralAbility.COMPOSURE -> castNeutralComposure()
    }

    private fun castEarthAbilityInternal(ability: EarthAbility): Boolean = when (ability) {
        EarthAbility.STONEBREAKER -> startEarthStonebreakerWindUp()
        EarthAbility.BOULDER_TOSS -> startEarthBoulderTossWindUp()
        EarthAbility.STONEGUARD -> castEarthStoneguard()
    }

    private fun startEarthStonebreakerWindUp(): Boolean {
        val resolved = EquipmentModifierResolver.resolveAbility(
            base = LiveBaseAbilitySpecs.EARTH_STONEBREAKER,
            equippedWeapon = activeWeaponForCurrentMode()
        )
        val dir = resolveNeutralAimDirection(resolved.reachUnits + 70f)
        val stats = currentNeutralCombatStats()
        val castId = nextEntityId++
        val effectId = nextEntityId++
        pendingLiveCast = PendingLiveCast(
            id = castId,
            element = ElementType.EARTH,
            gesture = CombatKeyGesture.TAP,
            earthAbility = EarthAbility.STONEBREAKER,
            committedFacing = dir,
            remainingWindUpSec = resolved.windUpSec,
            totalWindUpSec = resolved.windUpSec,
            moveSpeedFactor = resolved.moveSpeedFactor,
            postReleaseCastLockSec = resolved.castLockSec,
            releaseCooldownSec = resolved.cooldownSec,
            attackStatHundredths = stats.closeAttackHundredths,
            abilityPower = resolved.power,
            attackingElementLevel = resolveLiveAttackingElementLevel(ElementType.EARTH),
            knockbackTargetUnits = resolved.knockbackUnits,
            reachUnits = resolved.reachUnits,
            widthUnits = resolved.widthUnits,
            impactVisualSec = resolved.impactVisualSec
        )
        pendingLiveCastEffectId = effectId
        groundEffects += GroundEffectEntity(
            id = effectId,
            kind = GroundEffectKind.RECT_PREP,
            element = ElementType.EARTH,
            position = playerPos,
            facing = dir,
            radius = resolved.reachUnits,
            remainingSec = resolved.windUpSec,
            totalSec = resolved.windUpSec,
            damage = 0,
            fromPlayer = true,
            length = resolved.reachUnits,
            width = resolved.widthUnits
        )
        return true
    }

    private fun startEarthBoulderTossWindUp(): Boolean {
        val dir = resolveNeutralAimDirection(EarthAbilitySpecs.BOULDER_TOSS_MAX_RANGE_UNITS)
        val stats = currentNeutralCombatStats()
        val castId = nextEntityId++
        val effectId = nextEntityId++
        pendingLiveCast = PendingLiveCast(
            id = castId,
            element = ElementType.EARTH,
            gesture = CombatKeyGesture.FLICK_UP,
            earthAbility = EarthAbility.BOULDER_TOSS,
            committedFacing = dir,
            remainingWindUpSec = EarthAbilitySpecs.BOULDER_TOSS_WINDUP_SEC,
            totalWindUpSec = EarthAbilitySpecs.BOULDER_TOSS_WINDUP_SEC,
            moveSpeedFactor = EarthAbilitySpecs.BOULDER_TOSS_WINDUP_MOVE_FACTOR,
            postReleaseCastLockSec = EarthAbilitySpecs.BOULDER_TOSS_CAST_LOCK_SEC,
            releaseCooldownSec = EarthAbilitySpecs.BOULDER_TOSS_COOLDOWN_SEC,
            attackStatHundredths = stats.farAttackHundredths,
            abilityPower = EarthAbilitySpecs.BOULDER_TOSS_POWER,
            attackingElementLevel = resolveLiveAttackingElementLevel(ElementType.EARTH),
            knockbackTargetUnits = EarthAbilitySpecs.BOULDER_TOSS_KNOCKBACK_TARGET_UNITS
        )
        pendingLiveCastEffectId = effectId
        groundEffects += GroundEffectEntity(
            id = effectId,
            kind = GroundEffectKind.SPELL_TELEGRAPH,
            element = ElementType.EARTH,
            position = playerPos + dir * 24f,
            facing = dir,
            radius = EarthAbilitySpecs.BOULDER_TOSS_RADIUS,
            remainingSec = EarthAbilitySpecs.BOULDER_TOSS_WINDUP_SEC,
            totalSec = EarthAbilitySpecs.BOULDER_TOSS_WINDUP_SEC,
            damage = 0,
            fromPlayer = true
        )
        return true
    }

    private fun castEarthStoneguard(): Boolean {
        if (stoneguardState.isActive) return false
        val granted = stoneguardState.activate(displayedMaxHp = trainingPlayerMaxHp)
        applySharedLiveCooldown(ElementType.EARTH, EarthAbilitySpecs.STONEGUARD_COOLDOWN_SEC)
        neutralCastLockSec = EarthAbilitySpecs.STONEGUARD_CAST_LOCK_SEC
        spawnFloatingText("GUARD +$granted", playerPos + Vec2(0f, -40f), GamePalette.EARTH_GREEN)
        queuedEvents += EngineEvent.SoundTriggered(GameSoundEffect.HEAL)
        return true
    }

    private fun releasePendingLiveCast(cast: PendingLiveCast, events: MutableList<EngineEvent>) {
        pendingLiveCastEffectId?.let { effId ->
            groundEffects.removeAll { it.id == effId }
        }
        pendingLiveCast = null
        pendingLiveCastEffectId = null
        applySharedLiveCooldown(cast.element, cast.releaseCooldownSec)
        neutralCastLockSec = cast.postReleaseCastLockSec

        when (cast.earthAbility) {
            EarthAbility.STONEBREAKER -> {
                val reach = if (cast.reachUnits > 0f) cast.reachUnits else EarthAbilitySpecs.STONEBREAKER_REACH_UNITS
                val width = if (cast.widthUnits > 0f) cast.widthUnits else EarthAbilitySpecs.STONEBREAKER_WIDTH_UNITS
                val halfWidth = width * 0.5f
                val visualSec = if (cast.impactVisualSec > 0f) {
                    cast.impactVisualSec
                } else {
                    EarthAbilitySpecs.STONEBREAKER_IMPACT_VISUAL_SEC
                }
                events += EngineEvent.SoundTriggered(GameSoundEffect.CAST_CLOSE)
                groundEffects += GroundEffectEntity(
                    id = nextEntityId++,
                    kind = GroundEffectKind.RECT_SLASH,
                    element = ElementType.EARTH,
                    position = playerPos,
                    facing = cast.committedFacing,
                    radius = reach,
                    remainingSec = visualSec,
                    totalSec = visualSec,
                    damage = 0,
                    fromPlayer = true,
                    length = reach,
                    width = width
                )
                lastKnockbackTargetUnits = cast.knockbackTargetUnits
                val hitIds = mutableSetOf<Int>()
                for (ei in enemies.indices) {
                    val enemy = enemies[ei]
                    if (enemy.hp <= 0 || enemy.id in hitIds) continue
                    val inRect = CollisionSystem.intersectsOrientedRectCircle(
                        origin = playerPos,
                        direction = cast.committedFacing,
                        reach = reach,
                        halfWidth = halfWidth,
                        circleCenter = enemy.position,
                        circleRadius = enemy.radius
                    )
                    if (!inRect) continue
                    if (CollisionSystem.segmentIntersectsObstacle(playerPos, enemy.position, zone.obstacles)) {
                        continue
                    }
                    hitIds += enemy.id
                    val kbDir = if (enemy.position.distanceTo(playerPos) > 0.001f) {
                        (enemy.position - playerPos).normalized()
                    } else {
                        cast.committedFacing.normalized()
                    }
                    applyLiveTrainingDamage(
                        index = ei,
                        attackStatHundredths = cast.attackStatHundredths,
                        abilityPower = cast.abilityPower,
                        attackElement = ElementType.EARTH,
                        attackingElementLevel = cast.attackingElementLevel,
                        effectiveness = EarthAbilitySpecs.EARTH_NEUTRAL_TARGET_EFFECTIVENESS,
                        knockbackTargetUnits = cast.knockbackTargetUnits,
                        knockbackDirection = kbDir,
                        events = events
                    )
                    if (pendingTrainingClearOnWaveEnd) break
                }
                flushPendingTrainingClear()
            }

            EarthAbility.BOULDER_TOSS -> {
                events += EngineEvent.SoundTriggered(GameSoundEffect.CAST_FAR)
                lastKnockbackTargetUnits = cast.knockbackTargetUnits
                projectiles += ProjectileEntity(
                    id = nextEntityId++,
                    fromPlayer = true,
                    element = ElementType.EARTH,
                    position = playerPos,
                    velocity = cast.committedFacing * EarthAbilitySpecs.BOULDER_TOSS_SPEED_UNITS_PER_SEC,
                    radius = EarthAbilitySpecs.BOULDER_TOSS_RADIUS,
                    damage = 0,
                    remainingDistance = EarthAbilitySpecs.BOULDER_TOSS_MAX_RANGE_UNITS,
                    piercing = false,
                    statusEffect = SpellStatusEffect.NONE,
                    aoeOnHitRadius = 0f,
                    visual = ProjectileVisual.BOULDER,
                    isNeutralTrainingProjectile = true,
                    neutralAttackHundredths = cast.attackStatHundredths,
                    neutralAbilityPower = cast.abilityPower,
                    liveAttackElement = ElementType.EARTH,
                    liveAttackElementLevel = cast.attackingElementLevel,
                    liveAttackEffectiveness = EarthAbilitySpecs.EARTH_NEUTRAL_TARGET_EFFECTIVENESS,
                    knockbackTargetUnits = cast.knockbackTargetUnits
                )
            }

            else -> Unit
        }
    }

    private fun applySharedLiveCooldown(activatedElement: ElementType, durationSec: Float) {
        LiveAbilityCooldownCalculator.applySharedCooldown(
            cooldowns = elementCooldowns,
            cooldownMax = elementCooldownMax,
            activatedElement = activatedElement,
            abilityCooldownSec = durationSec,
            equippedElements = liveCombatLoadout().equippedBySlot.values
        )
    }

    private fun applySharedNeutralCooldown(durationSec: Float) {
        applySharedLiveCooldown(ElementType.NEUTRAL, durationSec)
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
        val resolved = EquipmentModifierResolver.resolveAbility(
            base = LiveBaseAbilitySpecs.NEUTRAL_STRIKE,
            equippedWeapon = activeWeaponForCurrentMode()
        )
        val dir = resolveNeutralAimDirection(resolved.reachUnits + 70f)
        val stats = currentNeutralCombatStats()
        val attackingElementLevel = resolveLiveAttackingElementLevel(ElementType.NEUTRAL)
        applySharedNeutralCooldown(resolved.cooldownSec)
        neutralCastLockSec = resolved.castLockSec
        queuedEvents += EngineEvent.SoundTriggered(GameSoundEffect.CAST_CLOSE)

        groundEffects += GroundEffectEntity(
            id = nextEntityId++,
            kind = GroundEffectKind.RECT_SLASH,
            element = ElementType.NEUTRAL,
            position = playerPos,
            facing = dir,
            radius = resolved.reachUnits,
            remainingSec = resolved.impactVisualSec,
            totalSec = resolved.impactVisualSec,
            damage = 0,
            fromPlayer = true,
            length = resolved.reachUnits,
            width = resolved.widthUnits
        )
        if (resolved.knockbackUnits > 0f) {
            lastKnockbackTargetUnits = resolved.knockbackUnits
        }

        val hitIds = mutableSetOf<Int>()
        for (ei in enemies.indices) {
            val enemy = enemies[ei]
            if (enemy.hp <= 0 || enemy.id in hitIds) continue
            val inRect = CollisionSystem.intersectsOrientedRectCircle(
                origin = playerPos,
                direction = dir,
                reach = resolved.reachUnits,
                halfWidth = resolved.halfWidthUnits,
                circleCenter = enemy.position,
                circleRadius = enemy.radius
            )
            if (!inRect) continue
            if (CollisionSystem.segmentIntersectsObstacle(playerPos, enemy.position, zone.obstacles)) {
                continue
            }
            hitIds += enemy.id
            val kbDir = if (enemy.position.distanceTo(playerPos) > 0.001f) {
                (enemy.position - playerPos).normalized()
            } else {
                dir.normalized()
            }
            applyNeutralTrainingDamage(
                index = ei,
                attackStatHundredths = stats.closeAttackHundredths,
                abilityPower = resolved.power,
                attackingElementLevel = attackingElementLevel,
                knockbackTargetUnits = resolved.knockbackUnits,
                knockbackDirection = kbDir,
                events = queuedEvents
            )
            if (pendingTrainingClearOnWaveEnd) break
        }
        flushPendingTrainingClear()
        return true
    }

    private fun castNeutralSlingshot(): Boolean {
        val dir = resolveNeutralAimDirection(NeutralAbilitySpecs.SLINGSHOT_MAX_RANGE_UNITS)
        val stats = currentNeutralCombatStats()
        val attackingElementLevel = resolveLiveAttackingElementLevel(ElementType.NEUTRAL)
        applySharedNeutralCooldown(NeutralAbilitySpecs.SLINGSHOT_COOLDOWN_SEC)
        neutralCastLockSec = NeutralAbilitySpecs.SLINGSHOT_CAST_LOCK_SEC
        queuedEvents += EngineEvent.SoundTriggered(GameSoundEffect.CAST_FAR)

        projectiles += ProjectileEntity(
            id = nextEntityId++,
            fromPlayer = true,
            element = ElementType.NEUTRAL,
            position = playerPos,
            velocity = dir * NeutralAbilitySpecs.SLINGSHOT_SPEED_UNITS_PER_SEC,
            radius = NeutralAbilitySpecs.SLINGSHOT_PROJECTILE_RADIUS,
            damage = 0,
            remainingDistance = NeutralAbilitySpecs.SLINGSHOT_MAX_RANGE_UNITS,
            piercing = false,
            statusEffect = SpellStatusEffect.NONE,
            aoeOnHitRadius = 0f,
            visual = ProjectileVisual.ORB,
            isNeutralTrainingProjectile = true,
            neutralAttackHundredths = stats.farAttackHundredths,
            neutralAbilityPower = NeutralAbilitySpecs.SLINGSHOT_POWER,
            liveAttackElement = ElementType.NEUTRAL,
            liveAttackElementLevel = attackingElementLevel,
            liveAttackEffectiveness = NeutralAbilitySpecs.BASELINE_EFFECTIVENESS
        )
        return true
    }

    private fun resolveLiveAttackingElementLevel(element: ElementType): Int = when (element) {
        ElementType.NEUTRAL -> if (isAdventureRoomActive()) {
            adventureNeutralLevel
        } else {
            trainingProgression?.neutralTrack?.level ?: NeutralAbilitySpecs.BASELINE_ELEMENT_LEVEL
        }
        ElementType.EARTH -> earthProgression?.earthTrack?.level
            ?: EarthAbilitySpecs.EARTH_TEST_ELEMENT_LEVEL
        else -> NeutralAbilitySpecs.BASELINE_ELEMENT_LEVEL
    }

    private fun currentEarnedDefenseTrainingRanks(): Long = if (isAdventureRoomActive()) {
        adventureDefenseTrainingRanks
    } else when (activeTrainingEncounter) {
        TrainingEncounter.OPENING_SEQUENCE ->
            trainingProgression?.training?.toCharacterTrainingRanks()?.defenseRanks ?: 0L
        TrainingEncounter.EARTH_PROGRESSION ->
            earthProgression?.training?.toCharacterTrainingRanks()?.defenseRanks ?: 0L
        else -> 0L
    }

    private fun castNeutralComposure(): Boolean {
        applySharedNeutralCooldown(NeutralAbilitySpecs.COMPOSURE_COOLDOWN_SEC)
        neutralCastLockSec = NeutralAbilitySpecs.COMPOSURE_CAST_LOCK_SEC
        composureRemainingSec = NeutralAbilitySpecs.COMPOSURE_DURATION_SEC
        spawnFloatingText("COMPOSURE", playerPos + Vec2(0f, -38f), GamePalette.NEUTRAL_GRAY)
        queuedEvents += EngineEvent.SoundTriggered(GameSoundEffect.HEAL)
        return true
    }

    fun selectTrainingEncounter(encounter: TrainingEncounter): Boolean {
        if (!isTrainingRoomActive()) return false
        activeTrainingEncounter = encounter
        val banner = when (encounter) {
            TrainingEncounter.OPENING_SEQUENCE -> TrainingProgressionSession.OPENING_WAVES.first().label
            TrainingEncounter.EARTH_PROGRESSION -> EarthProgressionStage.TRAINER.label
            else -> "${encounter.displayName} ready."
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

    private fun removeEnemyTelegraphs(enemyId: Int? = null) {
        groundEffects.removeAll { eff ->
            val isEnemyTelegraph = eff.kind == GroundEffectKind.SPELL_TELEGRAPH ||
                (eff.kind == GroundEffectKind.RECT_PREP && !eff.fromPlayer)
            isEnemyTelegraph && (enemyId == null || eff.ownerEnemyId == enemyId)
        }
    }

    private fun flushPendingTrainingClear() {
        if (!pendingTrainingClearOnWaveEnd) return
        pendingTrainingClearOnWaveEnd = false
        projectiles.clear()
        removeEnemyTelegraphs(enemyId = null)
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
        cancelPendingLiveCast()
        stoneguardState.clear()
        clearKnockbackState()
        lastKnockbackTargetUnits = 0f
        elementCooldowns.remove(ElementType.NEUTRAL)
        elementCooldownMax.remove(ElementType.NEUTRAL)
        elementCooldowns.remove(ElementType.EARTH)
        elementCooldownMax.remove(ElementType.EARTH)
        trainingDefeatResetSec = 0f
        trainingEncounterComplete = false
        pendingTrainingClearOnWaveEnd = false
        moveInput = Vec2.Zero
        if (zone.id == DebugTrainingRoom.ZONE_ID) {
            val obstacles = if (activeTrainingEncounter == TrainingEncounter.KNOCKBACK_PRACTICE) {
                DebugTrainingRoom.createKnockbackPracticeObstacles()
            } else {
                emptyList()
            }
            zone = DebugTrainingRoom.createDefinition(obstacles = obstacles)
        }
        playerPos = clampToZoneShape(DebugTrainingRoom.DEFAULT_SPAWN)
        playerFacing = DebugTrainingRoom.INITIAL_FACING
        projectiles.clear()
        groundEffects.clear()
        floatingTexts.clear()
        enemies.clear()
        enemyAttackStates.clear()

        when (activeTrainingEncounter) {
            TrainingEncounter.OPENING_SEQUENCE -> {
                earthProgression = null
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
            }
            TrainingEncounter.EARTH_PROGRESSION -> {
                trainingProgression = null
                clearLevelUpNotice()
                lastXpLevelUpEventId = 0L
                val session = if (preserveSequenceProgress && earthProgression != null) {
                    earthProgression!!
                } else {
                    EarthProgressionSession().also { earthProgression = it }
                }
                trainingPlayerMaxHp = session.maxHpWhole
                trainingPlayerHp = trainingPlayerMaxHp
                when (session.stage) {
                    EarthProgressionStage.TRAINER -> {
                        enemies += TrainingCombat.createEnemy(
                            entityId = nextEntityId++,
                            spec = TrainingCombat.EARTH_TRAINER_SPEC,
                            position = TrainingCombat.EARTH_TRAINER_SPAWN
                        )
                    }
                    EarthProgressionStage.PEON -> {
                        enemies += TrainingCombat.createEnemy(
                            entityId = nextEntityId++,
                            spec = TrainingCombat.EARTH_PEON_SPEC,
                            position = TrainingCombat.EARTH_PEON_SPAWN
                        )
                    }
                    EarthProgressionStage.COMPLETE -> {
                        enemies += DebugTrainingRoom.createTrainingTarget(nextEntityId++)
                    }
                    EarthProgressionStage.AWAITING_PEON_TRANSITION -> Unit
                }
            }
            else -> {
                trainingProgression = null
                earthProgression = null
                clearLevelUpNotice()
                lastXpLevelUpEventId = 0L
                val stats = CharacterStatsCalculator.calculate(characterLevel = trainingCharacterLevelPreset)
                trainingPlayerMaxHp = stats.maxHpWhole.toInt()
                trainingPlayerHp = trainingPlayerMaxHp
                enemies += TrainingCombat.spawnEncounter(activeTrainingEncounter) { nextEntityId++ }
            }
        }
        syncExitLockTransitionEvent(lockReason = activeTrainingEncounter.displayName)
        showBanner(bannerText, 2.2f)
    }

    private fun syncExitLockTransitionEvent(lockReason: String) {
        val nowLocked = isTrainingRoomExitLocked()
        if (nowLocked && !lastExitLockedState) {
            queuedEvents += EngineEvent.BossDoorLocked(lockReason)
        }
        lastExitLockedState = nowLocked
    }

    private fun clearKnockbackState() {
        playerKnockback = null
        trainingPlayerStaggerSec = 0f
        wallRecoveryInputBuffer.clear()
        enemyKnockbacks.clear()
    }

    private fun clearTrainingCombatState() {
        trainingTargetRespawnSec = 0f
        neutralCastLockSec = 0f
        composureRemainingSec = 0f
        cancelPendingLiveCast()
        stoneguardState.clear()
        clearKnockbackState()
        enemyAttackStates.clear()
        trainingClockSec = 0f
        lastKnockbackTargetUnits = 0f
        trainingCharacterLevelPreset = 0
        trainingAbilityPreset = TrainingAbilityPreset.NEUTRAL_ONLY
        liveCombatLoadout = CombatLoadout.initial()
        trainingProgression = null
        earthProgression = null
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
        elementCooldowns.remove(ElementType.EARTH)
        elementCooldownMax.remove(ElementType.EARTH)
        equipmentLoadout = EquipmentLoadout()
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
        simulationElapsedSec += dt
        isPlayerMovingThisTick = false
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
        if (elementCooldowns.isNotEmpty()) {
            cooldownScratchKeys.clear()
            cooldownScratchKeys.addAll(elementCooldowns.keys)
            for (i in cooldownScratchKeys.indices) {
                val key = cooldownScratchKeys[i]
                val rem = (elementCooldowns[key] ?: 0f) - dt * cdTickRate
                if (rem <= 0f) {
                    elementCooldowns.remove(key)
                    elementCooldownMax.remove(key)
                } else {
                    elementCooldowns[key] = rem
                }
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
        if (isLiveNeutralCombatActive()) {
            trainingClockSec += dt
            wallRecoveryInputBuffer.record(trainingClockSec, moveInput)
            if (trainingPlayerStaggerSec > 0f) {
                trainingPlayerStaggerSec = max(0f, trainingPlayerStaggerSec - dt)
            }
            if (stoneguardState.isActive) {
                // Natural expiration clears shield with NO break event, interruption, or knockback.
                stoneguardState.tick(dt)
            }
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
                val retryEarth = earthProgression
                when {
                    retrySession != null -> resetActiveTrainingEncounter(
                        bannerText = "Retrying ${retrySession.currentWave.label}",
                        preserveSequenceProgress = true
                    )
                    retryEarth != null -> resetActiveTrainingEncounter(
                        bannerText = "Retrying ${retryEarth.stage.label}",
                        preserveSequenceProgress = true
                    )
                    else -> resetActiveTrainingEncounter(
                        bannerText = "${activeTrainingEncounter.displayName} reset."
                    )
                }
            }
            return events
        }
        if (isLiveNeutralCombatActive()) {
            val session = trainingProgression
            if (session != null && session.interWaveTimerSec > 0f) {
                if (session.tickInterWave(dt)) {
                    projectiles.clear()
                    removeEnemyTelegraphs(enemyId = null)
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
        val windUpMoveFactor = if (isLiveNeutralCombatActive()) (pendingLiveCast?.moveSpeedFactor ?: 1f) else 1f
        val stoneguardMoveFactor = if (isLiveNeutralCombatActive()) stoneguardState.moveSpeedMultiplier() else 1f
        val basePlayerSpeed = 272f * castFactor * hasteFactor * windUpMoveFactor * stoneguardMoveFactor
        if (isLiveNeutralCombatActive() && trainingPlayerStaggerSec > 0f) {
            // Staggered player cannot voluntarily move or advance casts.
        } else if (isLiveNeutralCombatActive() && playerKnockback != null) {
            advancePlayerKnockback(dt, basePlayerSpeed, events)
            if (trainingDefeatResetSec > 0f) return events
        } else if (moveInput.length() > 0.05f) {
            playerFacing = moveInput.normalized()
            val prevPos = playerPos
            val step = moveInput * (basePlayerSpeed * dt)
            playerPos = moveWithCollision(playerPos, 18f, step)
            isPlayerMovingThisTick = playerPos.distanceTo(prevPos) > 0.01f
        }

        if (isLiveNeutralCombatActive() && trainingPlayerStaggerSec <= 0f) {
            val activeCast = pendingLiveCast
            if (activeCast != null) {
                val remWindUp = activeCast.remainingWindUpSec - dt
                val effId = pendingLiveCastEffectId
                if (effId != null) {
                    val prepPos = if (activeCast.earthAbility == EarthAbility.BOULDER_TOSS) {
                        playerPos + activeCast.committedFacing * 24f
                    } else {
                        playerPos
                    }
                    for (gi in groundEffects.indices) {
                        if (groundEffects[gi].id == effId) {
                            groundEffects[gi] = groundEffects[gi].copy(
                                position = prepPos,
                                facing = activeCast.committedFacing
                            )
                            break
                        }
                    }
                }
                if (remWindUp <= 0f) {
                    releasePendingLiveCast(activeCast, events)
                } else {
                    pendingLiveCast = activeCast.copy(remainingWindUpSec = remWindUp)
                }
            }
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

        val exit = if (isTrainingRoomExitLocked()) {
            null
        } else {
            zone.exits.firstOrNull {
                it.targetZone !in exitsPendingReentry && it.position.distanceTo(playerPos) <= it.radius
            }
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

    private fun computeSweptProjectileStep(
        p: ProjectileEntity,
        delta: Vec2,
        traveled: Float
    ): Pair<Vec2, Float?> {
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
        return stepEnd to obsT
    }

    private fun updateProjectiles(dt: Float, events: MutableList<EngineEvent>) {
        val toRemove = mutableListOf<Int>()
        for (i in projectiles.indices) {
            if (pendingTrainingClearOnWaveEnd) break
            val p = projectiles[i]
            val delta = p.velocity * dt
            val traveled = delta.length()
            if (p.isNeutralTrainingProjectile) {
                val (stepEnd, obsT) = computeSweptProjectileStep(p, delta, traveled)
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
                    val projDir = if (traveled > 1e-4f) p.velocity.normalized() else Vec2(0f, -1f)
                    applyLiveTrainingDamage(
                        index = bestEnemyIdx,
                        attackStatHundredths = p.neutralAttackHundredths,
                        abilityPower = p.neutralAbilityPower,
                        attackElement = p.liveAttackElement,
                        attackingElementLevel = p.liveAttackElementLevel,
                        effectiveness = p.liveAttackEffectiveness,
                        knockbackTargetUnits = p.knockbackTargetUnits,
                        knockbackDirection = projDir,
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

            if (p.isEnemyTrainingProjectile) {
                val (stepEnd, obsT) = computeSweptProjectileStep(p, delta, traveled)
                val playerHitT = CollisionSystem.segmentCircleHitFraction(
                    start = p.position,
                    end = stepEnd,
                    circleCenter = playerPos,
                    circleRadius = TrainingCombat.PLAYER_COLLISION_RADIUS + p.radius
                )
                if (playerHitT != null && (obsT == null || playerHitT <= obsT)) {
                    applyIncomingTrainingDamageToPlayer(
                        attackStatHundredths = p.neutralAttackHundredths,
                        abilityPower = p.neutralAbilityPower,
                        attackingElementLevel = p.liveAttackElementLevel,
                        knockbackUnits = p.enemyProjectileKnockbackUnits,
                        knockbackOrigin = p.enemyProjectileOrigin,
                        events = events
                    )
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
            // toRemove is strictly ascending, so reverse iteration avoids sorting allocations.
            for (ri in toRemove.indices.reversed()) {
                val idx = toRemove[ri]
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
        val multiConfig = MultiAttackEnemyCatalog.configFor(initial.enemyId)
        if (multiConfig != null) {
            updateMultiAttackTrainingEnemy(index, initial, spec, multiConfig, dt, events)
            return
        }
        var enemy = initial.copy(attackCooldown = max(0f, initial.attackCooldown - dt))

        // Process active physical knockback displacement and wall impact before AI actions.
        if (advanceTrainingEnemyKnockback(index, enemy, dt, events)) return

        if (enemy.staggerTimer > 0f) {
            enemies[index] = enemy.copy(staggerTimer = max(0f, enemy.staggerTimer - dt))
            return
        }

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
                    val approachStep = TrainingCombat.computeWindUpApproachStep(
                        enemy = enemy,
                        spec = spec,
                        playerPos = playerPos,
                        dt = dt
                    )
                    val nextPos = if (approachStep.x != 0f || approachStep.y != 0f) {
                        moveWithCollision(enemy.position, enemy.radius, approachStep)
                    } else {
                        enemy.position
                    }
                    val nextTrack = max(0f, enemy.trainingTrackTimerSec - dt)
                    val trackedDir = (playerPos - nextPos).normalized()
                    enemy = enemy.copy(
                        position = nextPos,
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
                    val hitOrigin = enemy.position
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
                        applyTrainingEnemyHitToPlayer(spec, hitOrigin, events)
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

    private fun updateMultiAttackTrainingEnemy(
        index: Int,
        initial: EnemyEntity,
        spec: TrainingEnemySpec,
        config: MultiAttackEnemyConfig,
        dt: Float,
        events: MutableList<EngineEvent>
    ) {
        val state = enemyAttackStates.getOrPut(initial.id) {
            EnemyAttackRuntimeState(spec.initialDelaySec)
        }
        state.tickTimers(dt)
        var enemy = initial

        // Process active physical knockback displacement and wall impact before AI actions.
        if (advanceTrainingEnemyKnockback(index, enemy, dt, events)) return

        if (enemy.staggerTimer > 0f) {
            enemies[index] = enemy.copy(staggerTimer = max(0f, enemy.staggerTimer - dt))
            return
        }

        // Handle active Stumbling Rush committed charge motion.
        if (state.chargeActive) {
            val chargeSpec = config.attackById(state.activeAttackId)
            if (chargeSpec == null) {
                state.clearActiveAttack()
                enemies[index] = enemy.copy(phase = EnemyAiPhase.CHASE, activeAttackId = null)
                return
            }
            val stepDist = min(chargeSpec.chargeSpeed * dt, state.chargeRemainingDist)
            val hitOrigin = enemy.position
            val moveRes = moveWithCollisionDetailed(
                pos = enemy.position,
                radius = enemy.radius,
                delta = state.chargeDirection * stepDist,
                preferredDirection = state.chargeDirection
            )
            enemy = enemy.copy(position = moveRes.position)
            if (!state.chargeHasHitPlayer &&
                playerPos.distanceTo(enemy.position) <= enemy.radius + TrainingCombat.PLAYER_COLLISION_RADIUS + 4f
            ) {
                state.chargeHasHitPlayer = true
                applyIncomingTrainingDamageToPlayer(
                    attackStatHundredths = spec.closeAttackHundredths,
                    abilityPower = chargeSpec.power,
                    attackingElementLevel = spec.attackingElementLevel,
                    knockbackUnits = chargeSpec.knockbackUnits,
                    knockbackOrigin = hitOrigin,
                    events = events
                )
                if (trainingDefeatResetSec > 0f) {
                    enemies[index] = enemy
                    return
                }
            }
            val nextRem = state.chargeRemainingDist - stepDist
            if (moveRes.hitAny) {
                val (clampedHp, actualSelfDmg) = MultiAttackEnemyCatalog.resolveChargeWallImpactHp(
                    currentHp = enemy.hp,
                    chargeSpec = chargeSpec,
                    config = config
                )
                state.clearActiveAttack()
                state.startCooldown(chargeSpec)
                state.globalPaceTimerSec = spec.attackIntervalSec
                enemy = enemy.copy(
                    hp = clampedHp,
                    phase = EnemyAiPhase.RECOVER,
                    phaseTimer = chargeSpec.recoverySec,
                    staggerTimer = max(enemy.staggerTimer, chargeSpec.selfWallStaggerSec),
                    activeAttackId = null
                )
                val label = if (actualSelfDmg > 0) "STAGGER -$actualSelfDmg" else "STAGGER"
                spawnFloatingText(label, enemy.position + Vec2(0f, -34f), GamePalette.BURNISHED_GOLD)
                events += EngineEvent.WallImpactOccurred(
                    isPlayer = false,
                    enemyId = enemy.id,
                    damage = actualSelfDmg,
                    staggerSec = chargeSpec.selfWallStaggerSec
                )
            } else if (nextRem <= 0f) {
                state.clearActiveAttack()
                state.startCooldown(chargeSpec)
                state.globalPaceTimerSec = spec.attackIntervalSec
                enemy = enemy.copy(
                    phase = EnemyAiPhase.RECOVER,
                    phaseTimer = chargeSpec.recoverySec,
                    activeAttackId = null
                )
            } else {
                state.chargeRemainingDist = nextRem
            }
            enemies[index] = enemy
            return
        }

        val moveMult = state.stoneguard.moveSpeedMultiplier()
        val distToPlayer = enemy.position.distanceTo(playerPos)

        when (enemy.phase) {
            EnemyAiPhase.PATROL,
            EnemyAiPhase.CHASE -> {
                val toPlayer = (playerPos - enemy.position).normalized()
                enemy = enemy.copy(facing = toPlayer, phase = EnemyAiPhase.CHASE)
                val chosen = MultiAttackEnemyCatalog.selectNextAttack(config, state, distToPlayer)
                if (chosen != null) {
                    state.activeAttackId = chosen.id
                    enemy = enemy.copy(
                        phase = EnemyAiPhase.WIND_UP,
                        phaseTimer = chosen.windUpSec,
                        targetPos = playerPos,
                        trainingTrackTimerSec = chosen.trackingSec,
                        activeAttackId = chosen.id
                    )
                    spawnMultiAttackTelegraph(enemy, chosen)
                } else if (distToPlayer > 76f) {
                    val step = toPlayer * (spec.moveSpeed * moveMult * dt)
                    enemy = enemy.copy(
                        position = moveWithCollision(enemy.position, enemy.radius, step)
                    )
                }
            }

            EnemyAiPhase.WIND_UP -> {
                val atk = config.attackById(state.activeAttackId ?: enemy.activeAttackId)
                if (atk == null) {
                    removeEnemyTelegraphs(enemy.id)
                    state.clearActiveAttack()
                    enemies[index] = enemy.copy(phase = EnemyAiPhase.CHASE, activeAttackId = null)
                    return
                }
                if (enemy.trainingTrackTimerSec > 0f) {
                    var nextPos = enemy.position
                    val trackDelta = MultiAttackEnemyCatalog.computeWindUpTrackingDelta(
                        enemyPos = enemy.position,
                        playerPos = playerPos,
                        distToPlayer = distToPlayer,
                        moveSpeed = spec.moveSpeed,
                        moveMult = moveMult,
                        trackTimerSec = enemy.trainingTrackTimerSec,
                        dt = dt,
                        attack = atk
                    )
                    if (trackDelta.x != 0f || trackDelta.y != 0f) {
                        nextPos = moveWithCollision(enemy.position, enemy.radius, trackDelta)
                    }
                    val trackedDir = (playerPos - nextPos).normalized()
                    enemy = enemy.copy(
                        position = nextPos,
                        targetPos = playerPos,
                        facing = trackedDir,
                        trainingTrackTimerSec = max(0f, enemy.trainingTrackTimerSec - dt)
                    )
                    updateMultiAttackTelegraph(enemy, atk)
                }
                val rem = enemy.phaseTimer - dt
                if (rem <= 0f) {
                    removeEnemyTelegraphs(enemy.id)
                    when (atk.geometry) {
                        EnemyAttackGeometry.MELEE_RECT,
                        EnemyAttackGeometry.GROUND_CIRCLE -> {
                            val didHit = MultiAttackEnemyCatalog.doesInstantAttackHitPlayer(enemy, atk, playerPos)
                            if (didHit) {
                                applyIncomingTrainingDamageToPlayer(
                                    attackStatHundredths = if (atk.useFarAttackStat) spec.farAttackHundredths else spec.closeAttackHundredths,
                                    abilityPower = atk.power,
                                    attackingElementLevel = spec.attackingElementLevel,
                                    knockbackUnits = atk.knockbackUnits,
                                    knockbackOrigin = enemy.position,
                                    events = events
                                )
                            }
                            state.clearActiveAttack()
                            state.startCooldown(atk)
                            state.globalPaceTimerSec = spec.attackIntervalSec
                            enemy = enemy.copy(
                                phase = EnemyAiPhase.RECOVER,
                                phaseTimer = atk.recoverySec,
                                trainingTrackTimerSec = 0f,
                                activeAttackId = null
                            )
                        }
                        EnemyAttackGeometry.CHARGE_LINE -> {
                            state.chargeActive = true
                            state.chargeDirection = enemy.facing.normalized()
                            state.chargeRemainingDist = atk.reach
                            state.chargeHasHitPlayer = false
                            enemy = enemy.copy(trainingTrackTimerSec = 0f)
                        }
                        EnemyAttackGeometry.PROJECTILE -> {
                            val dir = enemy.facing.normalized()
                            projectiles += ProjectileEntity(
                                id = nextEntityId++,
                                fromPlayer = false,
                                element = ElementType.EARTH,
                                position = enemy.position,
                                velocity = dir * atk.projectileSpeed,
                                radius = atk.projectileRadius,
                                damage = 0,
                                remainingDistance = atk.projectileMaxRange,
                                piercing = false,
                                statusEffect = SpellStatusEffect.NONE,
                                aoeOnHitRadius = 0f,
                                visual = ProjectileVisual.BOULDER,
                                isEnemyTrainingProjectile = true,
                                neutralAttackHundredths = spec.farAttackHundredths,
                                neutralAbilityPower = atk.power,
                                liveAttackElement = ElementType.EARTH,
                                liveAttackElementLevel = spec.attackingElementLevel,
                                enemyProjectileKnockbackUnits = atk.knockbackUnits,
                                enemyProjectileOrigin = enemy.position
                            )
                            events += EngineEvent.SoundTriggered(GameSoundEffect.CAST_FAR)
                            state.clearActiveAttack()
                            state.startCooldown(atk)
                            state.globalPaceTimerSec = spec.attackIntervalSec
                            enemy = enemy.copy(
                                phase = EnemyAiPhase.RECOVER,
                                phaseTimer = atk.recoverySec,
                                trainingTrackTimerSec = 0f,
                                activeAttackId = null
                            )
                        }
                    }
                } else {
                    enemy = enemy.copy(phaseTimer = rem)
                }
            }

            EnemyAiPhase.RECOVER -> {
                val rem = enemy.phaseTimer - dt
                enemy = if (rem <= 0f) {
                    enemy.copy(phase = EnemyAiPhase.CHASE, phaseTimer = 0f, activeAttackId = null)
                } else {
                    enemy.copy(phaseTimer = rem)
                }
            }
        }

        enemies[index] = enemy
    }

    private fun spawnMultiAttackTelegraph(enemy: EnemyEntity, atk: EnemyAttackSpec) {
        groundEffects += MultiAttackEnemyCatalog.createTelegraphEffect(nextEntityId++, enemy, atk)
    }

    private fun updateMultiAttackTelegraph(enemy: EnemyEntity, atk: EnemyAttackSpec) {
        for (gi in groundEffects.indices) {
            val eff = groundEffects[gi]
            val updated = MultiAttackEnemyCatalog.updateTelegraphEffect(eff, enemy, atk)
            if (updated !== eff) groundEffects[gi] = updated
        }
    }

    private fun advanceTrainingEnemyKnockback(
        index: Int,
        initial: EnemyEntity,
        dt: Float,
        events: MutableList<EngineEvent>
    ): Boolean {
        val activeKb = enemyKnockbacks[initial.id] ?: return false
        var enemy = initial
        val (nextKb, kbStep) = activeKb.advanceDisplacement(dt)
        var hitAny = false
        var wallNormal = Vec2.Zero
        if (kbStep > 0f) {
            val moveRes = moveWithCollisionDetailed(
                pos = enemy.position,
                radius = enemy.radius,
                delta = activeKb.direction * kbStep,
                preferredDirection = activeKb.direction
            )
            enemy = enemy.copy(position = moveRes.position)
            hitAny = moveRes.hitAny
            wallNormal = moveRes.wallNormal
        }
        when (val resolution = KnockbackMath.resolveEnemyKnockbackStep(activeKb, nextKb, kbStep, hitAny, wallNormal, knockbackConfig)) {
            is EnemyKnockbackResolution.InProgress -> {
                if (kbStep > 0f) enemyKnockbacks[enemy.id] = resolution.nextKb
            }
            EnemyKnockbackResolution.Completed -> enemyKnockbacks.remove(enemy.id)
            is EnemyKnockbackResolution.WallImpact -> {
                enemyKnockbacks.remove(enemy.id)
                val hpBefore = enemy.hp
                val newHp = max(0, hpBefore - resolution.damage)
                if (activeKb.sourceElement != null) {
                    trainingProgression?.recordDamage(enemy.id, activeKb.sourceElement, hpBefore, newHp)
                } else {
                    trainingProgression?.recordUnattributedDamage(enemy.id, hpBefore, newHp)
                }
                enemy = enemy.copy(
                    hp = newHp,
                    staggerTimer = max(enemy.staggerTimer, resolution.staggerSec)
                )
                spawnFloatingText(
                    "WALL -${resolution.damage}",
                    enemy.position + Vec2(0f, -34f),
                    GamePalette.CRIMSON_DANGER
                )
                events += EngineEvent.WallImpactOccurred(
                    isPlayer = false,
                    enemyId = enemy.id,
                    damage = resolution.damage,
                    staggerSec = resolution.staggerSec
                )
                enemies[index] = enemy
                if (newHp <= 0) {
                    handleTrainingEnemyDefeated(enemy)
                    flushPendingTrainingClear()
                }
                return true
            }
        }
        enemies[index] = enemy
        return true
    }

    private fun applyTrainingEnemySeparation(dt: Float) {
        if (!isLiveNeutralCombatActive() || trainingDefeatResetSec > 0f) return
        if (enemies.size <= 1) return
        val snapshot = enemies.toList()
        for (i in enemies.indices) {
            val enemy = enemies[i]
            if (enemy.id in enemyKnockbacks) continue
            if (enemyAttackStates[enemy.id]?.chargeActive == true) continue
            val sepStep = TrainingCombat.computeSeparationStep(enemy, snapshot, dt)
            if (sepStep.x != 0f || sepStep.y != 0f) {
                enemies[i] = enemy.copy(
                    position = moveWithCollision(enemy.position, enemy.radius, sepStep)
                )
            }
        }
    }

    private fun advancePlayerKnockback(
        dt: Float,
        basePlayerSpeed: Float,
        events: MutableList<EngineEvent>
    ) {
        val activeKb = playerKnockback ?: return
        if (activeKb.wallContacted && !activeKb.wallPenaltyResolved) {
            if (KnockbackMath.isWithinTangentRecoveryAngle(moveInput, activeKb.wallNormal, knockbackConfig)) {
                playerKnockback = null
                events += EngineEvent.WallRecoverySucceeded(activeKb.wallNormal)
                spawnFloatingText("RECOVER", playerPos + Vec2(0f, -38f), GamePalette.EMERALD_VITAL)
                if (moveInput.length() > 0.05f) {
                    playerFacing = moveInput.normalized()
                    playerPos = moveWithCollision(playerPos, 18f, moveInput * (basePlayerSpeed * dt))
                }
                return
            }
            val remWait = activeKb.wallPenaltyWaitSec - dt
            if (remWait <= 0f) {
                playerKnockback = null
                applyPlayerWallImpactPenalty(activeKb, events)
            } else {
                playerKnockback = activeKb.copy(wallPenaltyWaitSec = remWait)
            }
            return
        }

        val (nextKb, kbStep) = activeKb.advanceDisplacement(dt)
        val controlStep = if (moveInput.length() > 0.05f) {
            moveInput * (basePlayerSpeed * knockbackConfig.playerControlFactor * dt)
        } else {
            Vec2.Zero
        }
        val moveRes = moveWithCollisionDetailed(
            pos = playerPos,
            radius = 18f,
            delta = activeKb.direction * kbStep + controlStep,
            preferredDirection = activeKb.direction
        )
        playerPos = moveRes.position

        when (
            val resolution = KnockbackMath.resolvePlayerKnockbackStep(
                nextKb = nextKb,
                hitAny = moveRes.hitAny,
                wallNormal = moveRes.wallNormal,
                trainingClockSec = trainingClockSec,
                recoveryBuffer = wallRecoveryInputBuffer,
                config = knockbackConfig
            )
        ) {
            is PlayerKnockbackResolution.Recovered -> {
                playerKnockback = null
                events += EngineEvent.WallRecoverySucceeded(resolution.wallNormal)
                spawnFloatingText("RECOVER", playerPos + Vec2(0f, -38f), GamePalette.EMERALD_VITAL)
            }
            is PlayerKnockbackResolution.EnterWallGrace -> playerKnockback = resolution.nextKb
            PlayerKnockbackResolution.Completed -> playerKnockback = null
            is PlayerKnockbackResolution.InProgress -> playerKnockback = resolution.nextKb
        }
    }

    private fun applyPlayerWallImpactPenalty(
        kb: ActiveKnockback,
        events: MutableList<EngineEvent>
    ) {
        trainingPlayerHp = max(0, trainingPlayerHp - kb.wallImpactDamage)
        trainingPlayerStaggerSec = max(trainingPlayerStaggerSec, kb.wallImpactStaggerSec)
        screenShake = max(screenShake, 4.0f)
        spawnFloatingText(
            "WALL -${kb.wallImpactDamage}",
            playerPos + Vec2(0f, -40f),
            GamePalette.CRIMSON_DANGER
        )
        if (cancelPendingLiveCast()) {
            events += EngineEvent.AttackInterrupted(isPlayer = true, enemyId = null)
        }
        events += EngineEvent.WallImpactOccurred(
            isPlayer = true,
            enemyId = null,
            damage = kb.wallImpactDamage,
            staggerSec = kb.wallImpactStaggerSec
        )
        if (kb.wallImpactDamage > 0) {
            events += EngineEvent.PlayerDamaged(kb.wallImpactDamage)
        }
        if (trainingPlayerHp <= 0) {
            triggerTrainingDefeatReset(events)
        } else {
            events += EngineEvent.SoundTriggered(GameSoundEffect.PLAYER_HURT)
        }
    }

    private fun triggerTrainingDefeatReset(events: MutableList<EngineEvent>) {
        trainingDefeatResetSec = DebugTrainingRoom.TRAINING_DEFEAT_RESET_SEC
        cancelPendingLiveCast()
        stoneguardState.clear()
        clearKnockbackState()
        enemyAttackStates.values.forEach { it.clearActiveAttack() }
        moveInput = Vec2.Zero
        removeEnemyTelegraphs(enemyId = null)
        val defeatBanner = when {
            trainingProgression != null -> "Defeated — retrying wave…"
            earthProgression != null -> "Defeated — retrying encounter…"
            else -> "Defeated — resetting encounter…"
        }
        showBanner(defeatBanner, DebugTrainingRoom.TRAINING_DEFEAT_RESET_SEC)
        events += EngineEvent.SoundTriggered(GameSoundEffect.DEFEAT)
    }

    private fun applyTrainingEnemyHitToPlayer(
        spec: TrainingEnemySpec,
        knockbackOrigin: Vec2,
        events: MutableList<EngineEvent>
    ) {
        applyIncomingTrainingDamageToPlayer(
            attackStatHundredths = spec.closeAttackHundredths,
            abilityPower = spec.closeAttackPower,
            attackingElementLevel = spec.attackingElementLevel,
            knockbackUnits = spec.knockbackUnits,
            knockbackOrigin = knockbackOrigin,
            events = events
        )
    }

    private fun applyIncomingTrainingDamageToPlayer(
        attackStatHundredths: Long,
        abilityPower: Double,
        attackingElementLevel: Int,
        knockbackUnits: Float,
        knockbackOrigin: Vec2,
        events: MutableList<EngineEvent>
    ) {
        if (!isLiveNeutralCombatActive() || trainingDefeatResetSec > 0f) return
        val defenderStats = currentNeutralCombatStats()
        val (_, dmgLong) = TrainingCombat.resolveIncomingAttack(
            attackStatHundredths = attackStatHundredths,
            abilityPower = abilityPower,
            attackingElementLevel = attackingElementLevel,
            defenderDefenseHundredths = defenderStats.defenseHundredths,
            randomSource = neutralRng,
            earnedDefenseTrainingRanks = currentEarnedDefenseTrainingRanks()
        )
        val hadShield = stoneguardState.isActive
        val absorbResult = stoneguardState.absorbDamage(dmgLong)
        val actualHpDamage = absorbResult.actualHpDamage
        if (absorbResult.absorbedDamage > 0) {
            spawnFloatingText(
                "GUARD -${absorbResult.absorbedDamage}",
                playerPos + Vec2(0f, -44f),
                GamePalette.EARTH_GREEN
            )
        }
        if (absorbResult.broke) {
            events += EngineEvent.StoneguardBroken(
                preHitKnockbackMultiplier = absorbResult.preHitKnockbackMultiplier
            )
        }
        if (actualHpDamage > 0L) {
            trainingPlayerHp = max(0L, trainingPlayerHp.toLong() - actualHpDamage).toInt()
            spawnFloatingText("-$actualHpDamage", playerPos + Vec2(0f, -28f), GamePalette.CRIMSON_DANGER)
            events += EngineEvent.PlayerDamaged(actualHpDamage.toInt())
        }
        screenShake = 4.5f

        val kbDistance = KnockbackMath.resolveIncomingPlayerKnockbackDistance(
            hitKnockbackUnits = knockbackUnits,
            shieldBroke = absorbResult.broke,
            preHitStoneguardKbMult = absorbResult.preHitKnockbackMultiplier,
            config = knockbackConfig
        )

        if (trainingPlayerHp <= 0) {
            triggerTrainingDefeatReset(events)
            return
        }

        // Surviving Stoneguard prevents interruption; shield break (even exact absorption) or unshielded knockback interrupts.
        val shouldInterrupt = absorbResult.broke || (!hadShield && kbDistance > 0f)
        if (shouldInterrupt && cancelPendingLiveCast()) {
            events += EngineEvent.AttackInterrupted(isPlayer = true, enemyId = null)
        }
        if (kbDistance > 0f) {
            val kbDir = if (playerPos.distanceTo(knockbackOrigin) > 0.001f) {
                (playerPos - knockbackOrigin).normalized()
            } else {
                Vec2(0f, 1f)
            }
            playerKnockback = ActiveKnockback(
                direction = kbDir,
                totalDistance = kbDistance,
                durationSec = knockbackConfig.durationSec,
                wallImpactDamage = knockbackConfig.wallImpactDamageHp,
                wallImpactStaggerSec = knockbackConfig.wallImpactStaggerSec
            )
        }
        events += EngineEvent.SoundTriggered(GameSoundEffect.PLAYER_HURT)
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
        attackingElementLevel: Int = resolveLiveAttackingElementLevel(ElementType.NEUTRAL),
        knockbackTargetUnits: Float = 0f,
        knockbackDirection: Vec2 = Vec2(0f, -1f),
        events: MutableList<EngineEvent>?
    ) {
        applyLiveTrainingDamage(
            index = index,
            attackStatHundredths = attackStatHundredths,
            abilityPower = abilityPower,
            attackElement = ElementType.NEUTRAL,
            attackingElementLevel = attackingElementLevel,
            effectiveness = NeutralAbilitySpecs.BASELINE_EFFECTIVENESS,
            knockbackTargetUnits = knockbackTargetUnits,
            knockbackDirection = knockbackDirection,
            events = events
        )
    }

    private fun handleTrainingEnemyDefeated(updated: EnemyEntity) {
        enemyKnockbacks.remove(updated.id)
        enemyAttackStates.remove(updated.id)
        removeEnemyTelegraphs(updated.id)
        val session = trainingProgression
        if (session != null) {
            val outcome = session.onEnemyDefeated(updated.id, trainingPlayerHp)
            trainingPlayerMaxHp = outcome.updatedMaxHp
            trainingPlayerHp = outcome.updatedCurrentHp
            val xpWhole = outcome.characterXpGainedUnits / ExperienceRewardCalculator.XP_UNITS_PER_WHOLE_XP
            if (xpWhole > 0L) {
                spawnFloatingText(
                    "+$xpWhole XP",
                    updated.position + Vec2(0f, -44f),
                    GamePalette.BURNISHED_GOLD
                )
            }
            if (outcome.xpLevelUpEventId > lastXpLevelUpEventId) {
                lastXpLevelUpEventId = outcome.xpLevelUpEventId
            }
            if (outcome.characterLevelUpNotice != null || outcome.neutralLevelUpNotice != null) {
                levelUpNoticeText = outcome.characterLevelUpNotice
                neutralLevelUpNoticeText = outcome.neutralLevelUpNotice
                levelUpNoticeTimerSec = TrainingProgressionSession.LEVEL_UP_NOTICE_DURATION_SEC
            }
        }
        val earthSession = earthProgression
        if (earthSession != null && activeTrainingEncounter == TrainingEncounter.EARTH_PROGRESSION) {
            pendingTrainingClearOnWaveEnd = true
            when (updated.enemyId) {
                TrainingCombat.EARTH_TRAINER_ID -> {
                    val (awarded, nextHp) = earthSession.onTrainerDefeated(trainingPlayerHp)
                    trainingPlayerMaxHp = earthSession.maxHpWhole
                    trainingPlayerHp = nextHp
                    trainingEncounterComplete = true
                    if (awarded) {
                        spawnFloatingText(
                            "+${EarthProgressionSession.TRAINER_CHARACTER_XP_WHOLE} XP",
                            updated.position + Vec2(0f, -48f),
                            GamePalette.BURNISHED_GOLD
                        )
                        showBanner(
                            "Trainer defeated! +${EarthProgressionSession.TRAINER_CHARACTER_XP_WHOLE} XP · Earth unlocked",
                            4.0f
                        )
                    }
                }
                TrainingCombat.EARTH_PEON_ID -> {
                    val (awarded, nextHp) = earthSession.onPeonDefeated()
                    trainingPlayerMaxHp = earthSession.maxHpWhole
                    trainingPlayerHp = nextHp
                    trainingEncounterComplete = true
                    if (awarded) {
                        showBanner(
                            "Peon defeated! Earth UP/DOWN & Crystal bonuses applied!",
                            4.0f
                        )
                    }
                }
            }
            lastExitLockedState = isTrainingRoomExitLocked()
            return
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

    private fun applyLiveTrainingDamage(
        index: Int,
        attackStatHundredths: Long,
        abilityPower: Double,
        attackElement: ElementType,
        attackingElementLevel: Int,
        effectiveness: Double,
        knockbackTargetUnits: Float,
        knockbackDirection: Vec2 = Vec2(0f, -1f),
        events: MutableList<EngineEvent>?
    ) {
        val enemy = enemies[index]
        if (enemy.hp <= 0) return

        val defenseHundredths = if (enemy.isTrainingEnemy) {
            TrainingCombat.specFor(enemy.enemyId).defenseHundredths
        } else {
            DebugTrainingRoom.TRAINING_TARGET_DEFENSE_HUNDREDTHS
        }
        val rawResult = CombatDamageCalculator.calculateFromHundredths(
            attackStatHundredths = attackStatHundredths,
            defenseStatHundredths = defenseHundredths,
            abilityPower = abilityPower,
            effectiveness = effectiveness,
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
        val multiConfig = MultiAttackEnemyCatalog.configFor(enemy.enemyId)
        val multiState = if (multiConfig != null) {
            val spec = TrainingCombat.specFor(enemy.enemyId)
            enemyAttackStates.getOrPut(enemy.id) { EnemyAttackRuntimeState(spec.initialDelaySec) }
        } else {
            null
        }

        var actualHpDamage = finalDmgLong
        var hadEnemyShield = false
        var enemyShieldBroke = false
        var enemyPreHitKbMult = 1f
        if (multiState != null && multiState.stoneguard.isActive) {
            hadEnemyShield = true
            val absorb = multiState.stoneguard.absorbDamage(finalDmgLong)
            actualHpDamage = absorb.actualHpDamage
            enemyShieldBroke = absorb.broke
            enemyPreHitKbMult = absorb.preHitKnockbackMultiplier
            if (absorb.absorbedDamage > 0) {
                spawnFloatingText(
                    "GUARD -${absorb.absorbedDamage}",
                    enemy.position + Vec2(0f, -44f),
                    GamePalette.EARTH_GREEN
                )
            }
            if (absorb.broke) {
                events?.add(EngineEvent.StoneguardBroken(absorb.preHitKnockbackMultiplier))
            }
        }

        val hpBefore = enemy.hp
        val newHpLong = max(0L, hpBefore.toLong() - actualHpDamage)
        val newHp = newHpLong.toInt()
        var updated = enemy.copy(hp = newHp)
        trainingProgression?.recordDamage(enemy.id, attackElement, hpBefore, newHp)

        // Trigger Earth Trainer uncontrolled Stoneguard once when dropping to <= 60% HP.
        if (multiConfig != null && multiState != null &&
            multiConfig.stoneguardTriggerHpFraction > 0f &&
            !multiState.stoneguardTriggered &&
            newHpLong > 0L
        ) {
            val threshold = (updated.maxHp * multiConfig.stoneguardTriggerHpFraction).toInt()
            if (newHpLong <= threshold) {
                multiState.stoneguardTriggered = true
                multiState.stoneguard.trainerMoveMultiplierOverride = multiConfig.stoneguardMoveOverride
                val granted = multiState.stoneguard.activate(displayedMaxHp = updated.maxHp)
                spawnFloatingText("STONEGUARD +$granted", enemy.position + Vec2(0f, -52f), GamePalette.EARTH_GREEN)
                showBanner("Earth Trainer raises an unstable Stoneguard!", 2.4f)
            }
        }

        val effectiveKb = if (hadEnemyShield && !enemyShieldBroke) {
            0f
        } else {
            KnockbackMath.resolveIncomingPlayerKnockbackDistance(
                hitKnockbackUnits = knockbackTargetUnits,
                shieldBroke = enemyShieldBroke,
                preHitStoneguardKbMult = enemyPreHitKbMult,
                config = knockbackConfig
            )
        }

        if (knockbackTargetUnits > 0f) {
            events?.add(
                EngineEvent.KnockbackTargetRecorded(
                    enemyId = enemy.id,
                    element = attackElement,
                    targetUnits = knockbackTargetUnits
                )
            )
        }
        val shouldInterrupt = enemyShieldBroke || (!hadEnemyShield && effectiveKb > 0f)
        if (newHpLong > 0L && updated.isTrainingEnemy && (effectiveKb > 0f || shouldInterrupt)) {
            val spec = TrainingCombat.specFor(updated.enemyId)
            if (effectiveKb > 0f) {
                enemyKnockbacks[updated.id] = ActiveKnockback(
                    direction = knockbackDirection.normalized(),
                    totalDistance = effectiveKb,
                    durationSec = knockbackConfig.durationSec,
                    wallImpactDamage = knockbackConfig.wallImpactDamageHp,
                    wallImpactStaggerSec = knockbackConfig.wallImpactStaggerSec,
                    sourceElement = attackElement
                )
            }
            val wasCharging = multiState?.chargeActive == true
            if (shouldInterrupt && (updated.phase == EnemyAiPhase.WIND_UP || wasCharging)) {
                removeEnemyTelegraphs(updated.id)
                multiState?.clearActiveAttack()
                updated = updated.copy(
                    phase = EnemyAiPhase.RECOVER,
                    phaseTimer = spec.recoverySec,
                    trainingTrackTimerSec = 0f,
                    staggerTimer = max(updated.staggerTimer, knockbackConfig.enemyStaggerSec),
                    attackCooldown = if (spec.intervalFromPrepStart) 0f else updated.attackCooldown,
                    activeAttackId = null
                )
                events?.add(EngineEvent.AttackInterrupted(isPlayer = false, enemyId = updated.id))
            }
        }
        enemies[index] = updated

        if (actualHpDamage > 0L || !hadEnemyShield) {
            spawnFloatingText(actualHpDamage.toString(), enemy.position + Vec2(0f, -24f), attackElement.colorArgb)
        }
        events?.add(EngineEvent.SoundTriggered(GameSoundEffect.HIT))

        if (newHpLong <= 0L) {
            when {
                updated.isTrainingTarget -> {
                    trainingTargetRespawnSec = DebugTrainingRoom.TRAINING_TARGET_RESPAWN_SEC
                }
                updated.isTrainingEnemy -> {
                    handleTrainingEnemyDefeated(updated)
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
        if (dmg > 0) {
            queuedEvents += EngineEvent.PlayerDamaged(dmg)
        }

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
        val savedEncounter = activeTrainingEncounter
        val savedEarthProg = earthProgression
        val savedLevel = trainingCharacterLevelPreset
        val savedPreset = trainingAbilityPreset
        val savedLoadout = liveCombatLoadout
        loadZoneInternal(targetZone, spawnPos, initialFacing)
        activeTrainingEncounter = savedEncounter
        earthProgression = savedEarthProg
        trainingCharacterLevelPreset = savedLevel
        trainingAbilityPreset = savedPreset
        liveCombatLoadout = savedLoadout
        val stats = if (savedEncounter == TrainingEncounter.EARTH_PROGRESSION && savedEarthProg != null) {
            savedEarthProg.permanentStats
        } else {
            CharacterStatsCalculator.calculate(characterLevel = savedLevel)
        }
        trainingPlayerMaxHp = stats.maxHpWhole.toInt()
        trainingPlayerHp = trainingPlayerMaxHp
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
        lastExitLockedState = isTrainingRoomExitLocked()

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

    private fun moveWithCollisionDetailed(
        pos: Vec2,
        radius: Float,
        delta: Vec2,
        preferredDirection: Vec2 = delta
    ): CollisionSystem.CollisionMoveResult =
        CollisionSystem.moveWithCollisionDetailed(
            pos = pos,
            radius = radius,
            delta = delta,
            walkableRects = zone.walkableRects,
            obstacles = zone.obstacles,
            preferredDirection = preferredDirection
        )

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
        if (floatingTexts.size >= MAX_FLOATING_TEXTS) {
            val evictIndex = floatingTexts.indexOfFirst { !it.text.endsWith(" XP") }
                .takeIf { it >= 0 } ?: 0
            floatingTexts.removeAt(evictIndex)
        }
        floatingTexts += FloatingText(
            id = nextEntityId++,
            text = text,
            position = pos,
            colorArgb = colorArgb,
            remainingSec = 0.9f
        )
    }

    private fun unlockedStrongElementsCached(): Set<ElementType> {
        if (cachedUnlockedStrongBossIds != defeatedBossIds) {
            cachedUnlockedStrongBossIds = defeatedBossIds
            cachedUnlockedStrongElements = ElementType.entries.filter { isStrongUnlocked(it) }.toSet()
        }
        return cachedUnlockedStrongElements
    }

    fun debugCharacterProgressionSnapshot(): DebugCharacterProgressionSnapshot =
        buildDebugCharacterProgressionSnapshot(
            isLiveNeutralCombatActive = isLiveNeutralCombatActive(),
            trainingProgression = trainingProgression,
            earthProgression = earthProgression,
            trainingCharacterLevelPreset = trainingCharacterLevelPreset,
            trainingAbilityPreset = trainingAbilityPreset,
            activeTrainingEncounter = activeTrainingEncounter,
            trainingPlayerHp = trainingPlayerHp,
            trainingPlayerMaxHp = trainingPlayerMaxHp,
            liveCombatStats = ::currentNeutralCombatStats,
            campaignZoneTitle = zone.title,
            campaignPlayerHp = playerHp,
            campaignPlayerMaxHp = playerMaxHp,
            unlockedSigilCount = unlockedSigilElements.size,
            neutralEvolutionRank = SpellCatalog.neutralEvolutionRank(defeatedBossIds)
        )

    fun snapshot(): GameWorldFrame {
        val inStag = groundEffects.any {
            it.kind == GroundEffectKind.LAIR_STAGNATION && it.position.distanceTo(playerPos) <= it.radius
        }
        val unlockedStrong = unlockedStrongElementsCached()
        val exitLocked = isTrainingRoomExitLocked()
        val livingEnemies = enemies.filter { it.hp > 0 }
        val activeEnemyGuard = livingEnemies
            .firstNotNullOfOrNull { enemyAttackStates[it.id]?.stoneguard?.takeIf { sg -> sg.isActive } }
        val effectiveElements = when {
            isAdventureRoomActive() -> liveCombatLoadout.equippedBySlot.values
                .toSet()
                .ifEmpty { setOf(ElementType.NEUTRAL) }
            activeTrainingEncounter == TrainingEncounter.EARTH_PROGRESSION ->
                earthProgression?.liveElements ?: setOf(ElementType.NEUTRAL)
            else -> effectiveTrainingAbilityPreset().liveElements()
        }
        val effectiveEarthAbilities = when {
            isAdventureRoomActive() -> emptySet()
            activeTrainingEncounter == TrainingEncounter.EARTH_PROGRESSION ->
                earthProgression?.unlockedEarthAbilities ?: emptySet()
            else -> effectiveTrainingAbilityPreset().unlockedEarthAbilities()
        }
        return GameWorldFrame(
            zone = zone,
            playerPos = playerPos,
            playerFacing = playerFacing,
            playerHp = playerHp,
            playerMaxHp = playerMaxHp,
            wardRemainingSec = wardRemainingSec,
            hasteRemainingSec = hasteBuffSec,
            selectedElement = selectedElement,
            elementCooldowns = if (elementCooldowns.isEmpty()) emptyMap() else elementCooldowns.toMap(),
            elementCooldownMax = if (elementCooldownMax.isEmpty()) emptyMap() else elementCooldownMax.toMap(),
            unlockedStrongElements = unlockedStrong,
            unlockedSigilElements = unlockedSigilElements,
            neutralEvolutionRank = SpellCatalog.neutralEvolutionRank(defeatedBossIds),
            unlockedSigilsCount = unlockedSigilElements.size,
            globalCastLockSec = globalCastLockSec,
            globalCastLockMaxSec = globalCastLockMaxSec,
            isDefeatOverlayActive = defeatHoldRemainingSec > 0f,
            defeatCountdownSec = defeatHoldRemainingSec,
            enemies = livingEnemies,
            projectiles = if (projectiles.isEmpty()) emptyList() else projectiles.toList(),
            groundEffects = if (groundEffects.isEmpty()) emptyList() else groundEffects.toList(),
            floatingTexts = if (floatingTexts.isEmpty()) emptyList() else floatingTexts.toList(),
            ambientParticles = ambientParticles.toList(),
            nearbyExit = if (exitLocked) null else zone.exits.firstOrNull { it.position.distanceTo(playerPos) <= it.radius + 12f },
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
            xpLevelUpEventId = lastXpLevelUpEventId,
            stoneguardTempHp = stoneguardState.tempHp,
            stoneguardRemainingSec = stoneguardState.remainingSec,
            pendingLiveCastElement = pendingLiveCast?.element,
            pendingLiveCastGesture = pendingLiveCast?.gesture,
            pendingLiveCastProgress = pendingLiveCast?.let { cast ->
                (1f - (cast.remainingWindUpSec / cast.totalWindUpSec.coerceAtLeast(0.001f))).coerceIn(0f, 1f)
            } ?: 0f,
            lastKnockbackTargetUnits = lastKnockbackTargetUnits,
            trainingCharacterLevelPreset = trainingCharacterLevelPreset,
            trainingAbilityPreset = trainingAbilityPreset,
            effectiveLiveCombatLoadout = liveCombatLoadout(),
            effectiveLiveElements = effectiveElements,
            unlockedEarthAbilities = effectiveEarthAbilities,
            isPlayerKnockedBack = playerKnockback != null,
            playerStaggerRemainingSec = trainingPlayerStaggerSec,
            pendingWallRecoverySec = playerKnockback
                ?.takeIf { it.wallContacted && !it.wallPenaltyResolved }
                ?.wallPenaltyWaitSec
                ?: 0f,
            isTrainingRoomExitLocked = exitLocked,
            earthProgression = earthProgression?.toSummary(trainingPlayerHp),
            enemyStoneguardTempHp = activeEnemyGuard?.tempHp ?: 0,
            enemyStoneguardRemainingSec = activeEnemyGuard?.remainingSec ?: 0f,
            equipmentLoadout = equipmentLoadout,
            equipmentPermission = evaluateEquipmentChangePermission(),
            characterXpProgress = when {
                isAdventureRoomActive() -> adventureCharacterXpProgress
                trainingProgression != null ->
                    trainingProgression!!.characterTrack.progressRatio.toFloat().coerceIn(0f, 1f)
                earthProgression != null ->
                    earthProgression!!.characterTrack.progressRatio.toFloat().coerceIn(0f, 1f)
                else -> 0f
            },
            simulationElapsedSec = simulationElapsedSec,
            isPlayerMoving = isPlayerMovingThisTick
        )
    }

    companion object {
        const val MAX_FLOATING_TEXTS: Int = 28
    }
}
