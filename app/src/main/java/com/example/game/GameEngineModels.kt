package com.example.game

import com.example.game.combat.CombatKeyGesture
import com.example.game.combat.EarthAbility
import com.example.game.combat.TrainingAbilityPreset
import com.example.game.equipment.EquipmentChangePermission
import com.example.game.equipment.EquipmentLoadout
import com.example.game.environment.BreakableObjectState
import com.example.game.environment.ContextualInteractTarget
import com.example.game.environment.EnvironmentalAudioKind
import com.example.game.environment.EnvironmentalFeedbackKind
import com.example.game.environment.EnvironmentalObjectKind
import com.example.game.environment.MovableBoulderState
import com.example.game.environment.PressurePlateState
import com.example.game.environment.RewardLifecycleState
import com.example.game.environment.RewardRuntimeState
import com.example.game.environment.WildlifeCritterState

data class GameWorldFrame(
    val zone: ZoneDefinition,
    val playerPos: Vec2,
    val playerFacing: Vec2,
    val playerHp: Int,
    val playerMaxHp: Int,
    val selectedElement: ElementType,
    val elementCooldowns: Map<ElementType, Float>,
    val elementCooldownMax: Map<ElementType, Float>,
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
    val isPlayerMoving: Boolean = false,
    val isAdventureMode: Boolean = false,
    val isEncounterLocked: Boolean = false,
    val isEncounterWaveLocked: Boolean = false,
    val isDefeatPending: Boolean = false,
    val boulders: List<MovableBoulderState> = emptyList(),
    val breakables: List<BreakableObjectState> = emptyList(),
    val pressurePlates: List<PressurePlateState> = emptyList(),
    val rewards: List<RewardRuntimeState> = emptyList(),
    val environmentalPracticeIncludeHostile: Boolean = false,
    val contextualInteract: ContextualInteractTarget? = null,
    val activePhases: Set<String> = emptySet(),
    val wildlife: List<WildlifeCritterState> = emptyList(),
    val characterLevel: Int = 0
)

sealed interface EngineEvent {
    data class ZoneChanged(
        val newZone: String,
        val previousZone: String = "",
        val entranceId: String? = null,
        val dungeonId: String? = null,
        val sectionId: String? = null,
        val checkpointId: String? = null,
        val isLockedEncounter: Boolean = false,
        val isHometown: Boolean = false
    ) : EngineEvent
    data class ProductionEnemyDefeated(
        val roomId: String,
        val placementId: String,
        val enemyId: String,
        val characterXpUnits: Long,
        val elementXpUnitsByElement: Map<ElementType, Long>,
        val trainingStat: com.example.game.progression.TrainingStat?,
        val trainingPoints: Long,
        val actualHpAfter: Int,
        val resolvedPermanentState: com.example.data.AdventurePermanentState? = null
    ) : EngineEvent
    data class ProductionPlayerDefeated(
        val roomId: String,
        val defeatEventKey: String,
        val isOpeningDefeatExempt: Boolean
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
    data class EnvironmentalFeedback(
        val objectId: String,
        val kind: EnvironmentalFeedbackKind,
        val position: Vec2,
        val shakeIntensity: Float,
        val playSound: Boolean
    ) : EngineEvent
    data class EnvironmentalImpact(
        val boulderId: String,
        val isPlayer: Boolean,
        val enemyId: Int?,
        val damage: Int,
        val impactSpeed: Float,
        val sourceElement: ElementType?,
        val fromEnemy: Boolean
    ) : EngineEvent
    data class BreakableDestroyed(
        val breakableId: String,
        val kind: EnvironmentalObjectKind,
        val position: Vec2,
        val byPlayer: Boolean,
        val revealedRewardId: String?
    ) : EngineEvent
    data class PuzzleCompleted(
        val puzzleId: String,
        val revealedRewardId: String?
    ) : EngineEvent
    data class RewardCollected(
        val rewardId: String,
        val collectedAes: Long,
        val remainingAes: Long,
        val lifecycle: RewardLifecycleState,
        val previousRemainingAes: Long = remainingAes + collectedAes
    ) : EngineEvent
    data class EnvironmentalAudioTriggered(
        val kind: EnvironmentalAudioKind,
        val objectId: String,
        val isActive: Boolean = true
    ) : EngineEvent
    data class RewardRevealed(
        val rewardId: String
    ) : EngineEvent
}

enum class GameSoundEffect {
    CAST_CLOSE,
    CAST_MID,
    CAST_FAR,
    HIT,
    HEAL,
    PLAYER_HURT,
    BOSS_VICTORY,
    DEFEAT,
    BELL_CHIME,
    STONE_CLICK,
    BOULDER_SETTLE
}
