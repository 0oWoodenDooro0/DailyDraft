package com.dailydraft.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.dailydraft.app.data.local.entity.VocabularyUsageEntity

@Dao
interface VocabularyUsageDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertUsageIgnore(usage: VocabularyUsageEntity): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertUsages(usages: List<VocabularyUsageEntity>)

    @Query("DELETE FROM vocabulary_usage")
    suspend fun deleteAllUsages()

    @Query("SELECT * FROM vocabulary_usage ORDER BY vocab_item_id ASC, entry_id ASC")
    suspend fun getAllUsages(): List<VocabularyUsageEntity>

    @Query("SELECT * FROM vocabulary_usage WHERE entry_id = :entryId")
    suspend fun getUsagesForEntry(entryId: Long): List<VocabularyUsageEntity>

    @Query("SELECT * FROM vocabulary_usage WHERE vocab_item_id = :vocabItemId")
    suspend fun getUsagesForItem(vocabItemId: Long): List<VocabularyUsageEntity>
}
