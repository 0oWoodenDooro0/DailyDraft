package com.dailydraft.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.dailydraft.app.data.local.entity.CategoryDifficultyEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CategoryDifficultyDao {
    @Query("SELECT * FROM category_difficulty ORDER BY category ASC")
    fun observeAll(): Flow<List<CategoryDifficultyEntity>>

    @Query("SELECT * FROM category_difficulty ORDER BY category ASC")
    suspend fun getAll(): List<CategoryDifficultyEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: CategoryDifficultyEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<CategoryDifficultyEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAllAbort(entities: List<CategoryDifficultyEntity>)

    @Query("DELETE FROM category_difficulty")
    suspend fun deleteAll()
}
