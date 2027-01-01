package com.example.game.combat

import com.example.game.ElementType
import com.example.game.EnemyAiPhase
import com.example.game.EnemyEntity
import com.example.game.EngineEvent
import com.example.game.GamePalette
import com.example.game.GameSoundEffect
import com.example.game.GroundEffectEntity
import com.example.game.GroundEffectKind
import com.example.game.ProjectileEntity
import com.example.game.ProjectileVisual
import com.example.game.TrainingCombat
import com.example.game.TrainingEnemySpec
import com.example.game.Vec2
import com.example.game.movement.CollisionSystem
import kotlin.math.max
import kotlin.math.min

/**
 * Cohesive enemy behavior, knockback advancement, and separation subsystem
 * for live combat encounters. Coordinates tightly with [com.example.game.GameEngine]
 * via explicit callbacks so simulation order remains centralized and deterministic.
 */
object TrainingEnemyUpdater {

    interface Host {
        val playerPos: Vec2
        val enemies: MutableList<EnemyEntity>
        val projectiles: MutableList<ProjectileEntity>
        val groundEffects: MutableList<GroundEffectEntity>
        val enemyAttackStates: MutableMap<Int, EnemyAttackRuntimeState>
        val enemyKnockbacks: MutableMap<Int, ActiveKnockback>
        val knockbackConfig: KnockbackConfig
        val isDefeatResetActive: Boolean

        fun allocateEntityId(): Int
        fun moveWithCollision(pos: Vec2, radius: Float, delta: Vec2): Vec2
        fun moveWithCollisionDetailed(
            pos: Vec2,
            radius: Float,
            delta: Vec2,
            preferredDirection: Vec2
        ): CollisionSystem.CollisionMoveResult
        fun removeEnemyTelegraphs(enemyId: Int?)
        fun spawnFloatingText(text: String, pos: Vec2, colorArgb: Long)
        fun recordEnemyWallDamage(enemyId: Int, sourceElement: ElementType?, hpBefore: Int, newHp: Int)
        fun onEnemyDefeated(enemy: EnemyEntity)
        fun flushPendingTrainingClear()
        fun applyIncomingHitToPlayer(
            attackStatHundredths: Long,
            abilityPower: Double,
            attackingElementLevel: Int,
            knockbackUnits: Float,
            knockbackOrigin: Vec2,
            events: MutableList<EngineEvent>
        )
        fun resolveEnemySpec(enemy: EnemyEntity): TrainingEnemySpec? =
            TrainingCombat.specFor(enemy.enemyId)
        fun onEnemyMeleeAttackEnvironment(
            enemy: EnemyEntity,
            origin: Vec2,
            direction: Vec2,
            reach: Float,
            halfWidth: Float,
            knockbackUnits: Float,
            events: MutableList<EngineEvent>
        ) {}
        fun onEnemyCircleAttackEnvironment(
            enemy: EnemyEntity,
            center: Vec2,
            radius: Float,
            knockbackUnits: Float,
            events: MutableList<EngineEvent>
        ) {}
    }

    fun updateEnemies(host: Host, dt: Float, events: MutableList<EngineEvent>) {
        if (host.isDefeatResetActive) return
        for (i in host.enemies.indices) {
            val enemy = host.enemies[i]
            if (enemy.hp <= 0 || enemy.isTrainingTarget) continue
            if (enemy.isHostileCombatant) {
                updateTrainingEnemy(host, i, enemy, dt, events)
                if (host.isDefeatResetActive) return
            }
        }
        applySeparation(host, dt)
    }

    private fun updateTrainingEnemy(
        host: Host,
        index: Int,
        initial: EnemyEntity,
        dt: Float,
        events: MutableList<EngineEvent>
    ) {
        if (host.isDefeatResetActive) return
        val spec = host.resolveEnemySpec(initial) ?: return
        val multiConfig = MultiAttackEnemyCatalog.configFor(initial.enemyId)
        if (multiConfig != null) {
            updateMultiAttackTrainingEnemy(host, index, initial, spec, multiConfig, dt, events)
            return
        }
        var enemy = initial.copy(attackCooldown = max(0f, initial.attackCooldown - dt))

        if (advanceKnockback(host, index, enemy, dt, events)) return

        if (enemy.staggerTimer > 0f) {
            host.enemies[index] = enemy.copy(staggerTimer = max(0f, enemy.staggerTimer - dt))
            return
        }

        val playerPos = host.playerPos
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
                    host.groundEffects += GroundEffectEntity(
                        id = host.allocateEntityId(),
                        kind = GroundEffectKind.TELEGRAPH,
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
                    val approachDir = TrainingCombat.computeApproachDirection(enemy, playerPos, host.enemies)
                    val step = approachDir * (spec.moveSpeed * dt)
                    enemy = enemy.copy(
                        position = host.moveWithCollision(enemy.position, enemy.radius, step)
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
                        host.moveWithCollision(enemy.position, enemy.radius, approachStep)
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
                    for (gi in host.groundEffects.indices) {
                        val eff = host.groundEffects[gi]
                        if (eff.kind == GroundEffectKind.TELEGRAPH && eff.ownerEnemyId == enemy.id) {
                            host.groundEffects[gi] = eff.copy(position = updatedCenter)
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
                            position = host.moveWithCollision(enemy.position, enemy.radius, lungeDelta)
                        )
                    }
                    host.onEnemyCircleAttackEnvironment(
                        enemy = enemy,
                        center = TrainingCombat.telegraphCenter(enemy, spec),
                        radius = spec.telegraphRadius,
                        knockbackUnits = spec.knockbackUnits,
                        events = events
                    )
                    if (didHit) {
                        host.applyIncomingHitToPlayer(
                            attackStatHundredths = spec.closeAttackHundredths,
                            abilityPower = spec.closeAttackPower,
                            attackingElementLevel = spec.attackingElementLevel,
                            knockbackUnits = spec.knockbackUnits,
                            knockbackOrigin = hitOrigin,
                            events = events
                        )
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

        host.enemies[index] = enemy
    }

    private fun updateMultiAttackTrainingEnemy(
        host: Host,
        index: Int,
        initial: EnemyEntity,
        spec: TrainingEnemySpec,
        config: MultiAttackEnemyConfig,
        dt: Float,
        events: MutableList<EngineEvent>
    ) {
        val state = host.enemyAttackStates.getOrPut(initial.id) {
            EnemyAttackRuntimeState(spec.initialDelaySec)
        }
        state.tickTimers(dt)
        var enemy = initial

        if (advanceKnockback(host, index, enemy, dt, events)) return

        if (enemy.staggerTimer > 0f) {
            host.enemies[index] = enemy.copy(staggerTimer = max(0f, enemy.staggerTimer - dt))
            return
        }

        val playerPos = host.playerPos

        if (state.chargeActive) {
            val chargeSpec = config.attackById(state.activeAttackId)
            if (chargeSpec == null) {
                state.clearActiveAttack()
                host.enemies[index] = enemy.copy(phase = EnemyAiPhase.CHASE, activeAttackId = null)
                return
            }
            val stepDist = min(chargeSpec.chargeSpeed * dt, state.chargeRemainingDist)
            val hitOrigin = enemy.position
            val moveRes = host.moveWithCollisionDetailed(
                pos = enemy.position,
                radius = enemy.radius,
                delta = state.chargeDirection * stepDist,
                preferredDirection = state.chargeDirection
            )
            enemy = enemy.copy(position = moveRes.position)
            host.onEnemyCircleAttackEnvironment(
                enemy = enemy,
                center = enemy.position,
                radius = enemy.radius + 4f,
                knockbackUnits = chargeSpec.knockbackUnits,
                events = events
            )
            if (!state.chargeHasHitPlayer &&
                playerPos.distanceTo(enemy.position) <= enemy.radius + TrainingCombat.PLAYER_COLLISION_RADIUS + 4f
            ) {
                state.chargeHasHitPlayer = true
                host.applyIncomingHitToPlayer(
                    attackStatHundredths = spec.closeAttackHundredths,
                    abilityPower = chargeSpec.power,
                    attackingElementLevel = spec.attackingElementLevel,
                    knockbackUnits = chargeSpec.knockbackUnits,
                    knockbackOrigin = hitOrigin,
                    events = events
                )
                if (host.isDefeatResetActive) {
                    host.enemies[index] = enemy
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
                host.spawnFloatingText(label, enemy.position + Vec2(0f, -34f), GamePalette.BURNISHED_GOLD)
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
            host.enemies[index] = enemy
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
                    host.groundEffects += MultiAttackEnemyCatalog.createTelegraphEffect(
                        host.allocateEntityId(), enemy, chosen
                    )
                } else if (distToPlayer > 76f) {
                    val step = toPlayer * (spec.moveSpeed * moveMult * dt)
                    enemy = enemy.copy(
                        position = host.moveWithCollision(enemy.position, enemy.radius, step)
                    )
                }
            }

            EnemyAiPhase.WIND_UP -> {
                val atk = config.attackById(state.activeAttackId ?: enemy.activeAttackId)
                if (atk == null) {
                    host.removeEnemyTelegraphs(enemy.id)
                    state.clearActiveAttack()
                    host.enemies[index] = enemy.copy(phase = EnemyAiPhase.CHASE, activeAttackId = null)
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
                        nextPos = host.moveWithCollision(enemy.position, enemy.radius, trackDelta)
                    }
                    val trackedDir = (playerPos - nextPos).normalized()
                    enemy = enemy.copy(
                        position = nextPos,
                        targetPos = playerPos,
                        facing = trackedDir,
                        trainingTrackTimerSec = max(0f, enemy.trainingTrackTimerSec - dt)
                    )
                    for (gi in host.groundEffects.indices) {
                        val eff = host.groundEffects[gi]
                        val updated = MultiAttackEnemyCatalog.updateTelegraphEffect(eff, enemy, atk)
                        if (updated !== eff) host.groundEffects[gi] = updated
                    }
                }
                val rem = enemy.phaseTimer - dt
                if (rem <= 0f) {
                    host.removeEnemyTelegraphs(enemy.id)
                    when (atk.geometry) {
                        EnemyAttackGeometry.MELEE_RECT,
                        EnemyAttackGeometry.GROUND_CIRCLE -> {
                            if (atk.geometry == EnemyAttackGeometry.MELEE_RECT) {
                                host.onEnemyMeleeAttackEnvironment(
                                    enemy = enemy,
                                    origin = enemy.position,
                                    direction = enemy.facing.normalized(),
                                    reach = atk.reach,
                                    halfWidth = atk.width * 0.5f,
                                    knockbackUnits = atk.knockbackUnits,
                                    events = events
                                )
                            } else {
                                host.onEnemyCircleAttackEnvironment(
                                    enemy = enemy,
                                    center = enemy.position,
                                    radius = atk.radius,
                                    knockbackUnits = atk.knockbackUnits,
                                    events = events
                                )
                            }
                            val didHit = MultiAttackEnemyCatalog.doesInstantAttackHitPlayer(enemy, atk, playerPos)
                            if (didHit) {
                                host.applyIncomingHitToPlayer(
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
                            host.projectiles += ProjectileEntity(
                                id = host.allocateEntityId(),
                                fromPlayer = false,
                                element = ElementType.EARTH,
                                position = enemy.position,
                                velocity = dir * atk.projectileSpeed,
                                radius = atk.projectileRadius,
                                damage = 0,
                                remainingDistance = atk.projectileMaxRange,
                                piercing = false,
                                aoeOnHitRadius = 0f,
                                visual = ProjectileVisual.BOULDER,
                                isEnemyTrainingProjectile = true,
                                neutralAttackHundredths = spec.farAttackHundredths,
                                neutralAbilityPower = atk.power,
                                liveAttackElement = ElementType.EARTH,
                                liveAttackElementLevel = spec.attackingElementLevel,
                                enemyProjectileKnockbackUnits = atk.knockbackUnits,
                                enemyProjectileOrigin = enemy.position,
                                sourceEnemyId = enemy.id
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

        host.enemies[index] = enemy
    }

    private fun advanceKnockback(
        host: Host,
        index: Int,
        initial: EnemyEntity,
        dt: Float,
        events: MutableList<EngineEvent>
    ): Boolean {
        val activeKb = host.enemyKnockbacks[initial.id] ?: return false
        var enemy = initial
        val (nextKb, kbStep) = activeKb.advanceDisplacement(dt)
        var hitAny = false
        var wallNormal = Vec2.Zero
        if (kbStep > 0f) {
            val moveRes = host.moveWithCollisionDetailed(
                pos = enemy.position,
                radius = enemy.radius,
                delta = activeKb.direction * kbStep,
                preferredDirection = activeKb.direction
            )
            enemy = enemy.copy(position = moveRes.position)
            hitAny = moveRes.hitAny
            wallNormal = moveRes.wallNormal
        }
        when (
            val resolution = KnockbackMath.resolveEnemyKnockbackStep(
                activeKb, nextKb, kbStep, hitAny, wallNormal, host.knockbackConfig
            )
        ) {
            is EnemyKnockbackResolution.InProgress -> {
                if (kbStep > 0f) host.enemyKnockbacks[enemy.id] = resolution.nextKb
            }
            EnemyKnockbackResolution.Completed -> host.enemyKnockbacks.remove(enemy.id)
            is EnemyKnockbackResolution.WallImpact -> {
                host.enemyKnockbacks.remove(enemy.id)
                val hpBefore = enemy.hp
                val newHp = max(0, hpBefore - resolution.damage)
                host.recordEnemyWallDamage(enemy.id, activeKb.sourceElement, hpBefore, newHp)
                enemy = enemy.copy(
                    hp = newHp,
                    staggerTimer = max(enemy.staggerTimer, resolution.staggerSec)
                )
                host.spawnFloatingText(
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
                host.enemies[index] = enemy
                if (newHp <= 0) {
                    host.onEnemyDefeated(enemy)
                    host.flushPendingTrainingClear()
                }
                return true
            }
        }
        host.enemies[index] = enemy
        return true
    }

    private fun applySeparation(host: Host, dt: Float) {
        if (host.isDefeatResetActive || host.enemies.size <= 1) return
        val snapshot = host.enemies.toList()
        for (i in host.enemies.indices) {
            val enemy = host.enemies[i]
            if (enemy.id in host.enemyKnockbacks) continue
            if (host.enemyAttackStates[enemy.id]?.chargeActive == true) continue
            val sepStep = TrainingCombat.computeSeparationStep(enemy, snapshot, dt)
            if (sepStep.x != 0f || sepStep.y != 0f) {
                host.enemies[i] = enemy.copy(
                    position = host.moveWithCollision(enemy.position, enemy.radius, sepStep)
                )
            }
        }
    }
}
