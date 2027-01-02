package com.dailydraft.app.domain.repository

import com.dailydraft.app.domain.model.DailyQuiz
import kotlinx.coroutines.flow.Flow

interface DailyQuizRepository {
    fun observeAll(): Flow<List<DailyQuiz>>

    fun observeByDate(dateKey: String): Flow<DailyQuiz?>

    suspend fun getAll(): List<DailyQuiz>

    suspend fun getByDate(dateKey: String): DailyQuiz?

    suspend fun upsert(quiz: DailyQuiz)

    suspend fun deleteByDate(dateKey: String)
}
