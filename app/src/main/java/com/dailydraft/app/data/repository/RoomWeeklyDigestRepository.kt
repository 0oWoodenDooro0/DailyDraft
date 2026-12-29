package com.dailydraft.app.data.repository

import com.dailydraft.app.data.local.dao.WeeklyDigestDao
import com.dailydraft.app.data.local.entity.WeeklyMistakeDigestEntity
import com.dailydraft.app.domain.digest.MistakePattern
import com.dailydraft.app.domain.digest.WeeklyMistakeDigest
import com.dailydraft.app.domain.repository.WeeklyDigestRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import javax.inject.Inject

class RoomWeeklyDigestRepository
    @Inject
    constructor(
        private val weeklyDigestDao: WeeklyDigestDao,
    ) : WeeklyDigestRepository {
        private val json =
            Json {
                ignoreUnknownKeys = true
                encodeDefaults = true
            }

        override fun observeAllDigests(): Flow<List<WeeklyMistakeDigest>> =
            weeklyDigestDao.observeAllDigests().map { entities -> entities.map { it.toDomain() } }

        override suspend fun getAllDigests(): List<WeeklyMistakeDigest> =
            weeklyDigestDao.getAllDigests().map { it.toDomain() }

        override suspend fun getLatestDigest(): WeeklyMistakeDigest? = weeklyDigestDao.getLatestDigest()?.toDomain()

        override suspend fun saveDigest(digest: WeeklyMistakeDigest): WeeklyMistakeDigest {
            val id = weeklyDigestDao.insertDigest(digest.toEntity())
            return digest.copy(id = id)
        }

        override suspend fun deleteAllDigests() {
            weeklyDigestDao.deleteAllDigests()
        }

        private fun WeeklyMistakeDigestEntity.toDomain(): WeeklyMistakeDigest =
            WeeklyMistakeDigest(
                id = id,
                windowStartMillis = windowStartMillis,
                windowEndMillis = windowEndMillis,
                sourceEntryCount = sourceEntryCount,
                sourceCorrectionCount = sourceCorrectionCount,
                isAiGenerated = isAiGenerated,
                modelId = modelId,
                patterns = json.decodeFromString<List<MistakePattern>>(patternsJson),
                createdAt = createdAt,
            )

        private fun WeeklyMistakeDigest.toEntity(): WeeklyMistakeDigestEntity =
            WeeklyMistakeDigestEntity(
                id = id,
                windowStartMillis = windowStartMillis,
                windowEndMillis = windowEndMillis,
                sourceEntryCount = sourceEntryCount,
                sourceCorrectionCount = sourceCorrectionCount,
                isAiGenerated = isAiGenerated,
                modelId = modelId,
                patternsJson = json.encodeToString(patterns),
                createdAt = createdAt,
            )
    }
