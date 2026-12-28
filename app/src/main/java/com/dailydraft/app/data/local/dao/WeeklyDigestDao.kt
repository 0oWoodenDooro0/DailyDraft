package com.dailydraft.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.dailydraft.app.data.local.entity.WeeklyMistakeDigestEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface WeeklyDigestDao {

    @Query("SELECT * FROM weekly_digests ORDER BY created_at DESC, id DESC")
    fun observeAllDigests(): Flow<List<WeeklyMistakeDigestEntity>>

    @Query("SELECT * FROM weekly_digests ORDER BY created_at DESC, id DESC")
    suspend fun getAllDigests(): List<WeeklyMistakeDigestEntity>

    @Query("SELECT * FROM weekly_digests ORDER BY created_at DESC, id DESC LIMIT 1")
    suspend fun getLatestDigest(): WeeklyMistakeDigestEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDigest(digest: WeeklyMistakeDigestEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDigests(digests: List<WeeklyMistakeDigestEntity>)

    @Query("DELETE FROM weekly_digests")
    suspend fun deleteAllDigests()
}
