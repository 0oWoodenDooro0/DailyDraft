package com.dailydraft.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.dailydraft.app.data.local.entity.VocabularyItemEntity
import com.dailydraft.app.data.local.entity.VocabularyUsageEntity
import com.dailydraft.app.domain.model.MasteryStage
import kotlinx.coroutines.flow.Flow

@Dao
interface VocabularyDao {
    @Query("SELECT * FROM vocabulary_items ORDER BY created_at DESC, id DESC")
    fun observeAllItems(): Flow<List<VocabularyItemEntity>>

    @Query("SELECT * FROM vocabulary_items WHERE stage = :stage ORDER BY created_at DESC, id DESC")
    fun observeItemsByStage(stage: MasteryStage): Flow<List<VocabularyItemEntity>>

    @Query("SELECT * FROM vocabulary_items ORDER BY practice_count ASC, created_at ASC, id ASC")
    suspend fun getAllItemsOrderedByPractice(): List<VocabularyItemEntity>

    @Query("SELECT * FROM vocabulary_items ORDER BY created_at ASC, id ASC")
    suspend fun getAllItems(): List<VocabularyItemEntity>

    @Query("SELECT * FROM vocabulary_items WHERE id = :id")
    suspend fun getItemById(id: Long): VocabularyItemEntity?

    @Query("SELECT * FROM vocabulary_items WHERE normalized_expression = :normalizedExpression LIMIT 1")
    suspend fun getItemByNormalizedExpression(normalizedExpression: String): VocabularyItemEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertItemIgnore(item: VocabularyItemEntity): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertItems(items: List<VocabularyItemEntity>)

    @Query("UPDATE vocabulary_items SET stage = :stage WHERE id = :id")
    suspend fun updateStage(
        id: Long,
        stage: MasteryStage,
    )

    @Query(
        """
        UPDATE vocabulary_items
        SET practice_count = practice_count + 1,
            last_practiced_at = :practicedAt,
            stage = CASE WHEN stage = 'NEW' THEN 'PRACTICING' ELSE stage END
        WHERE id = :id
        """,
    )
    suspend fun recordPracticeAndPromoteIfNew(
        id: Long,
        practicedAt: Long,
    )

    @Query("DELETE FROM vocabulary_items WHERE id = :id")
    suspend fun deleteItemById(id: Long)

    @Query("DELETE FROM vocabulary_items")
    suspend fun deleteAllItems()

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertUsageIgnore(usage: VocabularyUsageEntity): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertUsages(usages: List<VocabularyUsageEntity>)

    @Query("DELETE FROM vocabulary_usage")
    suspend fun deleteAllUsages()

    @Transaction
    suspend fun recordUsageIfFirstForEntry(
        vocabItemId: Long,
        entryId: Long,
        practicedAt: Long,
    ): Boolean {
        val rowId =
            insertUsageIgnore(
                VocabularyUsageEntity(
                    vocabItemId = vocabItemId,
                    entryId = entryId,
                    detectedAt = practicedAt,
                ),
            )
        if (rowId == -1L) return false
        recordPracticeAndPromoteIfNew(id = vocabItemId, practicedAt = practicedAt)
        return true
    }

    @Query("SELECT * FROM vocabulary_usage ORDER BY vocab_item_id ASC, entry_id ASC")
    suspend fun getAllUsages(): List<VocabularyUsageEntity>

    @Query("SELECT * FROM vocabulary_usage WHERE entry_id = :entryId")
    suspend fun getUsagesForEntry(entryId: Long): List<VocabularyUsageEntity>

    @Query("SELECT * FROM vocabulary_usage WHERE vocab_item_id = :vocabItemId")
    suspend fun getUsagesForItem(vocabItemId: Long): List<VocabularyUsageEntity>
}
