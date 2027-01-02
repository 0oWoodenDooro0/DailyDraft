package com.dailydraft.app.domain.repository

import com.dailydraft.app.domain.model.CategoryDifficulty
import kotlinx.coroutines.flow.Flow

interface CategoryDifficultyRepository {
    fun observeAll(): Flow<List<CategoryDifficulty>>

    suspend fun getAll(): List<CategoryDifficulty>

    suspend fun upsertAll(difficulties: List<CategoryDifficulty>)

    suspend fun deleteAll()
}
