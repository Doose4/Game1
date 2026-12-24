package com.example.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

interface CampaignRepository {
    fun observePrimarySave(): Flow<CampaignSave?>
    suspend fun ensurePrimarySave(defaultHeroName: String): Result<CampaignSave>
    suspend fun saveProgress(save: CampaignSave): Result<Unit>
    suspend fun saveUpgrades(save: CampaignSave): Result<Unit>
    suspend fun resetCampaign(heroName: String): Result<Unit>

    companion object {
        const val PRIMARY_CAMPAIGN_ID = "primary"
    }
}

class RoomCampaignRepository(
    private val dao: CampaignDao
) : CampaignRepository {

    override fun observePrimarySave(): Flow<CampaignSave?> =
        dao.observeCampaign(CampaignRepository.PRIMARY_CAMPAIGN_ID).map { it?.toDomain() }

    override suspend fun ensurePrimarySave(defaultHeroName: String): Result<CampaignSave> {
        return try {
            val existing = dao.getCampaign(CampaignRepository.PRIMARY_CAMPAIGN_ID)
            if (existing != null) {
                Result.success(existing.toDomain())
            } else {
                val initial = CampaignSave(
                    id = CampaignRepository.PRIMARY_CAMPAIGN_ID,
                    heroName = defaultHeroName.trim().ifEmpty { "Wanderer" }.take(30),
                    currentZoneId = "TOWN_HAVEN",
                    discoveredZones = listOf("TOWN_HAVEN")
                )
                dao.upsertCampaign(CampaignEntity.fromDomain(initial))
                Result.success(initial)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun saveProgress(save: CampaignSave): Result<Unit> {
        return try {
            dao.upsertCampaign(CampaignEntity.fromDomain(save))
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun saveUpgrades(save: CampaignSave): Result<Unit> = saveProgress(save)

    override suspend fun resetCampaign(heroName: String): Result<Unit> {
        return try {
            val fresh = CampaignSave(
                id = CampaignRepository.PRIMARY_CAMPAIGN_ID,
                heroName = heroName.trim().ifEmpty { "Wanderer" }.take(30),
                currentZoneId = "TOWN_HAVEN",
                discoveredZones = listOf("TOWN_HAVEN")
            )
            dao.upsertCampaign(CampaignEntity.fromDomain(fresh))
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
