package com.dailydraft.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.dailydraft.app.data.local.entity.DailyQuizEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DailyQuizDao {
    @Query("SELECT * FROM daily_quizzes ORDER BY date_key DESC")
    fun observeAllOrderByDateDesc(): Flow<List<DailyQuizEntity>>

    @Query("SELECT * FROM daily_quizzes WHERE date_key = :dateKey LIMIT 1")
    fun observeByDate(dateKey: String): Flow<DailyQuizEntity?>

    @Query("SELECT * FROM daily_quizzes WHERE date_key = :dateKey LIMIT 1")
    suspend fun getByDate(dateKey: String): DailyQuizEntity?

    @Query("SELECT * FROM daily_quizzes ORDER BY date_key DESC")
    suspend fun getAllOrderByDateDesc(): List<DailyQuizEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(quiz: DailyQuizEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAllAbort(quizzes: List<DailyQuizEntity>)

    @Query("DELETE FROM daily_quizzes WHERE date_key = :dateKey")
    suspend fun deleteByDate(dateKey: String)

    @Query("DELETE FROM daily_quizzes")
    suspend fun deleteAll()
}
