package com.example.game

enum class EnemyCatalogSource {
    BUILTIN_FALLBACK,
    ASSET_JSON
}

data class EnemySpec(
    val id: String,
    val archetype: EnemyArchetype,
    val displayName: String,
    val element: ElementType,
    val baseHp: Int,
    val moveSpeed: Float,
    val radius: Float,
    val attackDamage: Int,
    val attackRange: Float,
    val windUpSec: Float,
    val cooldownSec: Float,
    val shardReward: Int,
    val isMiniBoss: Boolean = false,
    val isBoss: Boolean = false,
    val bossId: String? = null,
    val rewardSigil: ElementType? = null,
    val unlocksStrongElement: ElementType? = null
)

interface EnemyRegistry {
    val allEnemies: List<EnemySpec>
    fun get(archetype: EnemyArchetype): EnemySpec
    fun findById(id: String): EnemySpec?
    fun findByBossId(bossId: String): EnemySpec?
    fun requiredMiniBossId(element: ElementType): String?
}

class MapEnemyRegistry(
    enemies: List<EnemySpec>
) : EnemyRegistry {
    override val allEnemies: List<EnemySpec> = enemies.toList()
    private val byArchetype: Map<EnemyArchetype, EnemySpec>
    private val byId: Map<String, EnemySpec>
    private val byBossId: Map<String, EnemySpec>
    private val miniBossIdByUnlockedElement: Map<ElementType, String>

    init {
        require(allEnemies.isNotEmpty()) {
            "EnemyRegistry must not be empty."
        }
        val archetypeMap = LinkedHashMap<EnemyArchetype, EnemySpec>(allEnemies.size)
        val idMap = LinkedHashMap<String, EnemySpec>(allEnemies.size)
        val bossMap = LinkedHashMap<String, EnemySpec>()
        val unlockMap = LinkedHashMap<ElementType, String>()

        for (spec in allEnemies) {
            require(spec.id.isNotBlank()) { "Enemy id must not be blank." }
            require(spec.displayName.isNotBlank()) {
                "Enemy '${spec.id}' displayName must not be blank."
            }
            require(spec.baseHp > 0) {
                "Enemy '${spec.id}' baseHp must be > 0."
            }
            require(spec.moveSpeed.isFinite() && spec.moveSpeed > 0f) {
                "Enemy '${spec.id}' moveSpeed must be > 0."
            }
            require(spec.radius.isFinite() && spec.radius > 0f) {
                "Enemy '${spec.id}' radius must be > 0."
            }
            require(spec.attackDamage > 0) {
                "Enemy '${spec.id}' attackDamage must be > 0."
            }
            require(spec.attackRange.isFinite() && spec.attackRange > 0f) {
                "Enemy '${spec.id}' attackRange must be > 0."
            }
            require(spec.windUpSec.isFinite() && spec.windUpSec > 0f) {
                "Enemy '${spec.id}' windUpSec must be > 0."
            }
            require(spec.cooldownSec.isFinite() && spec.cooldownSec > 0f) {
                "Enemy '${spec.id}' cooldownSec must be > 0."
            }
            require(spec.shardReward >= 0) {
                "Enemy '${spec.id}' shardReward must be >= 0."
            }
            require(!(spec.isMiniBoss && spec.isBoss)) {
                "Enemy '${spec.id}' cannot be both isMiniBoss and isBoss."
            }
            require(idMap.put(spec.id, spec) == null) {
                "Duplicate enemy id '${spec.id}'."
            }
            require(archetypeMap.put(spec.archetype, spec) == null) {
                "Duplicate enemy archetype '${spec.archetype.name}'."
            }

            val bossId = spec.bossId
            if (spec.isMiniBoss || spec.isBoss) {
                require(!bossId.isNullOrBlank()) {
                    "Enemy '${spec.id}' must define a non-blank bossId when isBoss or isMiniBoss is true."
                }
                require(bossMap.put(bossId, spec) == null) {
                    "Duplicate bossId '$bossId' in EnemyRegistry."
                }
            } else {
                require(bossId == null) {
                    "Non-boss enemy '${spec.id}' must not define bossId."
                }
            }

            if (spec.rewardSigil != null) {
                require(spec.isBoss) {
                    "Enemy '${spec.id}' must have isBoss = true to grant rewardSigil."
                }
            }
            val unlocksElement = spec.unlocksStrongElement
            if (unlocksElement != null) {
                require(spec.isMiniBoss) {
                    "Enemy '${spec.id}' must have isMiniBoss = true to set unlocksStrongElement."
                }
                require(unlocksElement != ElementType.NEUTRAL) {
                    "Enemy '${spec.id}' unlocksStrongElement must not be NEUTRAL."
                }
                require(unlockMap.put(unlocksElement, bossId!!) == null) {
                    "Duplicate unlocksStrongElement '${unlocksElement.name}' in EnemyRegistry."
                }
            }
        }

        for (archetype in EnemyArchetype.entries) {
            require(archetype in archetypeMap) {
                "Missing enemy definition for archetype '${archetype.name}'."
            }
        }

        byArchetype = archetypeMap
        byId = idMap
        byBossId = bossMap
        miniBossIdByUnlockedElement = unlockMap
    }

    override fun get(archetype: EnemyArchetype): EnemySpec = byArchetype.getValue(archetype)

    override fun findById(id: String): EnemySpec? = byId[id]

    override fun findByBossId(bossId: String): EnemySpec? = byBossId[bossId]

    override fun requiredMiniBossId(element: ElementType): String? =
        if (element == ElementType.NEUTRAL) null else miniBossIdByUnlockedElement[element]
}

object EnemyCatalog : EnemyRegistry {
    val builtinEnemies: List<EnemySpec> = EnemyArchetype.entries.map { archetype ->
        EnemySpec(
            id = archetype.name,
            archetype = archetype,
            displayName = archetype.displayName,
            element = archetype.element,
            baseHp = archetype.baseHp,
            moveSpeed = archetype.moveSpeed,
            radius = archetype.radius,
            attackDamage = archetype.attackDamage,
            attackRange = archetype.attackRange,
            windUpSec = archetype.windUpSec,
            cooldownSec = archetype.cooldownSec,
            shardReward = archetype.shardReward,
            isMiniBoss = archetype.isMiniBoss,
            isBoss = archetype.isBoss,
            bossId = archetype.bossId,
            rewardSigil = archetype.rewardSigil,
            unlocksStrongElement = archetype.unlocksStrongElement
        )
    }

    private val builtinRegistry: MapEnemyRegistry = MapEnemyRegistry(builtinEnemies)

    @Volatile
    private var activeRegistry: MapEnemyRegistry = builtinRegistry

    @Volatile
    var activeSource: EnemyCatalogSource = EnemyCatalogSource.BUILTIN_FALLBACK
        private set

    override val allEnemies: List<EnemySpec>
        get() = activeRegistry.allEnemies

    override fun get(archetype: EnemyArchetype): EnemySpec =
        activeRegistry.get(archetype)

    override fun findById(id: String): EnemySpec? =
        activeRegistry.findById(id)

    override fun findByBossId(bossId: String): EnemySpec? =
        activeRegistry.findByBossId(bossId)

    override fun requiredMiniBossId(element: ElementType): String? =
        activeRegistry.requiredMiniBossId(element)

    @Synchronized
    fun installLoadedEnemies(enemies: List<EnemySpec>) {
        activeRegistry = MapEnemyRegistry(enemies)
        activeSource = EnemyCatalogSource.ASSET_JSON
    }

    @Synchronized
    fun resetToFallback() {
        activeRegistry = builtinRegistry
        activeSource = EnemyCatalogSource.BUILTIN_FALLBACK
    }
}
