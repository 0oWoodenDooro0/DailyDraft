package com.dailydraft.app.data.repository

import com.dailydraft.app.data.local.dao.CategoryDifficultyDao
import com.dailydraft.app.data.local.mapper.CategoryDifficultyEntityMapper.toDomain
import com.dailydraft.app.data.local.mapper.CategoryDifficultyEntityMapper.toEntity
import com.dailydraft.app.domain.model.CategoryDifficulty
import com.dailydraft.app.domain.repository.CategoryDifficultyRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

class RoomCategoryDifficultyRepository
    @Inject
    constructor(
        private val categoryDifficultyDao: CategoryDifficultyDao,
    ) : CategoryDifficultyRepository {
        override fun observeAll(): Flow<List<CategoryDifficulty>> =
            categoryDifficultyDao.observeAll().map { entities -> entities.map { it.toDomain() } }

        override suspend fun getAll(): List<CategoryDifficulty> = categoryDifficultyDao.getAll().map { it.toDomain() }

        override suspend fun upsertAll(difficulties: List<CategoryDifficulty>) {
            categoryDifficultyDao.upsertAll(difficulties.map { it.toEntity() })
        }

        override suspend fun deleteAll() {
            categoryDifficultyDao.deleteAll()
        }
    }
