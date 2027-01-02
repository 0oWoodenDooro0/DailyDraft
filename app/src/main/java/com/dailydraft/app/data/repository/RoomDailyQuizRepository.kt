package com.dailydraft.app.data.repository

import com.dailydraft.app.data.local.dao.DailyQuizDao
import com.dailydraft.app.data.local.mapper.DailyQuizEntityMapper.toDomain
import com.dailydraft.app.data.local.mapper.DailyQuizEntityMapper.toEntity
import com.dailydraft.app.domain.model.DailyQuiz
import com.dailydraft.app.domain.repository.DailyQuizRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

class RoomDailyQuizRepository
    @Inject
    constructor(
        private val dailyQuizDao: DailyQuizDao,
    ) : DailyQuizRepository {
        override fun observeAll(): Flow<List<DailyQuiz>> =
            dailyQuizDao.observeAllOrderByDateDesc().map { entities -> entities.map { it.toDomain() } }

        override fun observeByDate(dateKey: String): Flow<DailyQuiz?> =
            dailyQuizDao.observeByDate(dateKey).map { it?.toDomain() }

        override suspend fun getAll(): List<DailyQuiz> = dailyQuizDao.getAllOrderByDateDesc().map { it.toDomain() }

        override suspend fun getByDate(dateKey: String): DailyQuiz? = dailyQuizDao.getByDate(dateKey)?.toDomain()

        override suspend fun upsert(quiz: DailyQuiz) {
            dailyQuizDao.upsert(quiz.toEntity())
        }

        override suspend fun deleteByDate(dateKey: String) {
            dailyQuizDao.deleteByDate(dateKey)
        }
    }
