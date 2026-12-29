package com.dailydraft.app.domain.repository

import com.dailydraft.app.domain.digest.WeeklyMistakeDigest
import kotlinx.coroutines.flow.Flow

interface WeeklyDigestRepository {
    fun observeAllDigests(): Flow<List<WeeklyMistakeDigest>>

    suspend fun getAllDigests(): List<WeeklyMistakeDigest>

    suspend fun getLatestDigest(): WeeklyMistakeDigest?

    suspend fun saveDigest(digest: WeeklyMistakeDigest): WeeklyMistakeDigest

    suspend fun deleteAllDigests()
}
