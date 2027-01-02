package com.dailydraft.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.dailydraft.app.data.local.entity.VocabularyEntryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface VocabularyDao {
    @Query("SELECT * FROM vocabulary_entries ORDER BY updated_at DESC, normalized_word ASC")
    fun observeAllOrderByUpdatedDesc(): Flow<List<VocabularyEntryEntity>>

    @Query("SELECT * FROM vocabulary_entries ORDER BY updated_at DESC, normalized_word ASC")
    suspend fun getAllOrderByUpdatedDesc(): List<VocabularyEntryEntity>

    @Query("SELECT * FROM vocabulary_entries WHERE normalized_word = :normalizedWord LIMIT 1")
    suspend fun getByNormalizedWord(normalizedWord: String): VocabularyEntryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: VocabularyEntryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<VocabularyEntryEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAllAbort(entities: List<VocabularyEntryEntity>)

    @Query("DELETE FROM vocabulary_entries WHERE normalized_word = :normalizedWord")
    suspend fun deleteByNormalizedWord(normalizedWord: String)

    @Query("DELETE FROM vocabulary_entries")
    suspend fun deleteAll()
}
